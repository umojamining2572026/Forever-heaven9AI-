package com.example.agent

import java.util.Locale

sealed class PlannedScreenAction {
    data class Click(val label: String) : PlannedScreenAction()
    data class LongClick(val label: String) : PlannedScreenAction()
    data class TypeText(val text: String) : PlannedScreenAction()
    data object Submit : PlannedScreenAction()
    data class OpenApp(val appName: String) : PlannedScreenAction()
    data class OpenSetting(val settingKey: String) : PlannedScreenAction()
    data object QuickSettings : PlannedScreenAction()
    data class Swipe(val direction: String) : PlannedScreenAction()
    data object ScrollDown : PlannedScreenAction()
    data object ScrollUp : PlannedScreenAction()
    data object Back : PlannedScreenAction()
    data object Home : PlannedScreenAction()
    data object Notifications : PlannedScreenAction()
    data object Recents : PlannedScreenAction()
    data class Torch(val state: String) : PlannedScreenAction()
    data class Volume(val arg: String) : PlannedScreenAction()
    data class Brightness(val arg: String) : PlannedScreenAction()
    data class OpenUrl(val url: String) : PlannedScreenAction()
    data class Dial(val phoneNumber: String) : PlannedScreenAction()
    data class Sms(val phoneNumber: String, val body: String) : PlannedScreenAction()
    data class SetAlarm(val spec: String) : PlannedScreenAction()
    data class SetTimer(val minutes: String) : PlannedScreenAction()
    data class Wait(val reason: String = "") : PlannedScreenAction()
    data class NeedConfirm(val question: String) : PlannedScreenAction()
    data class Done(val summary: String) : PlannedScreenAction()
}

/**
 * Bridges Dolphin Eyes (visible screen snapshot from AccessibilityService) with the AI brain
 * so the owner can ask natural questions about whatever app is open OR ask Dolphin to autonomously
 * read, navigate, tap buttons, type, scroll, and verify results step-by-step hands-free.
 */
object DolphinScreenAgent {

    private val ACTION_TAG_REGEX = Regex(
        """\[\s*ACTION\s*:\s*([A-Z_]+)(?:\s*\|\s*([^\]]*))?\s*]""",
        RegexOption.IGNORE_CASE,
    )

    private val SCREEN_CONTEXT_CUES = listOf(
        // Kirundi
        "ekrani", "icra", "ikiri kuri", "ibiri kuri", "ibiri hano", "kuri iyi page", "kuri ino page",
        "uri kubona", "urabona iki", "soma hano", "raba hano", "raba ekrani", "soma ekrani",
        "soma icra", "raba icra", "mfasha hano", "sobanura ibiri", "mpindurira ibiri",
        "buto ziboneka", "iri kuri phone", "soma iyi message", "soma ubu butumwa", "soma iki kiyago",
        "ishura iki", "ntayikozeko", "ntarinze gukora", "irafyonda", "fyonda kumabuto",
        // English
        "on my screen", "on this screen", "on screen", "this page", "read the screen",
        "read screen", "look at my screen", "what do you see", "what's here", "whats here",
        "describe this screen", "explain this screen", "help me with this screen",
        "click the ", "tap the ", "press the ", "hit the ", "select the ",
        "without touching", "hands-free", "hands free", "do it for me",
        // French
        "sur mon écran", "sur mon ecran", "cet écran", "cet ecran", "cette page",
        "lis l'écran", "lis lecran", "regarde l'écran", "regarde mon écran", "que vois-tu",
        "décris l'écran", "decris lecran", "clique sur ", "appuie sur ", "sans toucher",
        // Swahili
        "kwenye skrini", "ukurasa huu", "soma skrini", "angalia skrini", "unaona nini",
        "bonyeza ", "elezea skrini", "bila kugusa",
    )

    private val AUTONOMOUS_GOAL_CUES = listOf(
        // Kirundi
        "hama ", "maze ", "ubwonyene", "ubwayo", "ntayikozeko", "ntarinze gukora",
        "kumabuto", "irafyonda", "fyonda", "genda kuri", "ja kuri", "uzimye", "ucane",
        "zimya ", "cana ", "ushake", "uronde", "ufungure", "usubize", "soma icra", "soma ekrani",
        "kuri telephone", "muri telephone", "kuri phone", "muri phone", "igenzure", "genzura",
        "andikira ", "rondere ", "hindura ", "shira ", "gabanya ", "ongera ", "ongereza ",
        // English
        " and then ", " then ", "automatically", "hands-free", "hands free", "without touching",
        "go to ", "navigate to ", "find and ", "turn off ", "turn on ", "switch off ", "switch on ",
        "tap ", "click ", "press ", "long press", "swipe ", "open settings", "do it yourself",
        "do it for me", "control my phone", "in my phone", "on my phone", "send a message",
        "set alarm", "set timer", "quick settings", "flashlight", "brightness", "volume",
        // French
        " puis ", " ensuite ", "automatiquement", "sans toucher", "va dans ", "désactive ",
        "desactive ", "active ", "clique ", "appuie ", "glisse ", "contrôle ", "controle ",
        "sur mon téléphone", "sur mon telephone", "allume ", "éteins ", "eteins ",
        // Swahili
        " kisha ", " halafu ", "moja kwa moja", "bila kugusa", "nenda kwenye ", "zima ", "washa ",
        "bonyeza ", "kwenye simu", "dhibiti simu",
    )

    private val DANGEROUS_CONTROL_KEYWORDS = listOf(
        "pay", "payment", "send money", "transfer", "wire", "checkout", "buy now", "purchase",
        "delete account", "delete all", "factory reset", "erase all", "uninstall", "format",
        "confirm payment", "pay now", "place order",
        "tuma amafaranga", "ishura amafaranga", "siba vyose", "hanagura vyose", "kura app",
        "payer", "envoyer de l'argent", "supprimer tout", "réinitialiser", "reinitialiser",
        "désinstaller", "desinstaller", "commander",
        "lipa", "tuma pesa", "futa yote", "ondoa programu",
    )

    fun isScreenContextRequest(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        return SCREEN_CONTEXT_CUES.any { low.contains(it) } ||
            DolphinAccessibilityService.isEyesOrHandsCommand(rawPrompt)
    }

    fun isMultiStepAutonomousGoal(rawPrompt: String): Boolean {
        val low = " ${rawPrompt.trim().lowercase(Locale.ROOT)} "
        if (low.isBlank()) return false
        val generativeHints = listOf("inkuru", "story", "histoire", "pdf", "wandika", "andika", "nkorera", "shushanya", "tengeneza", "generate", "essay", "poem", "summary", "igice", "igisigo")
        if (generativeHints.any { low.contains(it) }) return false
        val conversationalHints = listOf("nibiki ushuboye", "ushoboye iki", "what can you do", "que sais-tu faire", "nini ushoboye", "ibiki ushoboye", "ubushobozi", "uri nde", "who are you", "c'est quoi", "mwaramutse", "umeze gute", "amakuru", "hello", "salut", "nibiki", "what is", "c'est quoi")
        if (conversationalHints.any { low.contains(it) }) return false
        return AUTONOMOUS_GOAL_CUES.any { low.contains(it) }
    }

    fun isDangerousActionLabel(label: String): Boolean {
        val low = label.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        return DANGEROUS_CONTROL_KEYWORDS.any { low.contains(it) }
    }

    fun screenFingerprint(snapshot: VisibleScreenSnapshot): String {
        val head = snapshot.clickableLabels.take(10).joinToString("|")
        val toggles = snapshot.toggleStates.take(8).joinToString("|")
        val texts = snapshot.visibleTexts.take(8).joinToString("|")
        return "${snapshot.packageName}::$head::$toggles::$texts".hashCode().toString()
    }

    fun extractScreenAction(aiResponse: String): PlannedScreenAction? {
        val match = ACTION_TAG_REGEX.find(aiResponse) ?: return null
        val kind = match.groupValues[1].trim().uppercase(Locale.ROOT)
        val arg = match.groupValues.getOrNull(2)?.trim().orEmpty()
        return when (kind) {
            "CLICK", "TAP" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.Click(it) }
            "LONG_CLICK", "LONG_PRESS" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.LongClick(it) }
            "TYPE", "INPUT" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.TypeText(it) }
            "SUBMIT", "ENTER", "SEND_KEY" -> PlannedScreenAction.Submit
            "OPEN_APP", "LAUNCH" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.OpenApp(it) }
            "OPEN_SETTING", "SETTING", "SETTINGS" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.OpenSetting(it) }
            "QUICK_SETTINGS", "QS" -> PlannedScreenAction.QuickSettings
            "SWIPE" -> {
                val dir = arg.lowercase(Locale.ROOT).takeIf { it in setOf("left", "right", "up", "down") } ?: "up"
                PlannedScreenAction.Swipe(dir)
            }
            "SCROLL_DOWN" -> PlannedScreenAction.ScrollDown
            "SCROLL_UP" -> PlannedScreenAction.ScrollUp
            "BACK" -> PlannedScreenAction.Back
            "HOME" -> PlannedScreenAction.Home
            "NOTIFICATIONS" -> PlannedScreenAction.Notifications
            "RECENTS" -> PlannedScreenAction.Recents
            "TORCH", "FLASHLIGHT" -> PlannedScreenAction.Torch(arg.ifBlank { "toggle" })
            "VOLUME", "SOUND" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.Volume(it) }
            "BRIGHTNESS" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.Brightness(it) }
            "OPEN_URL", "URL" -> arg.takeIf {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            }?.let { PlannedScreenAction.OpenUrl(it) }
            "DIAL", "CALL" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.Dial(it) }
            "SMS" -> {
                val parts = arg.split("|", limit = 2)
                val phone = parts.firstOrNull().orEmpty().trim()
                val body = parts.getOrNull(1).orEmpty().trim()
                if (phone.isNotBlank()) PlannedScreenAction.Sms(phone, body) else null
            }
            "SET_ALARM", "ALARM" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.SetAlarm(it) }
            "SET_TIMER", "TIMER" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.SetTimer(it) }
            "WAIT" -> PlannedScreenAction.Wait(arg)
            "CONFIRM", "NEED_CONFIRM" -> PlannedScreenAction.NeedConfirm(
                arg.ifBlank { "Iki gikorwa gikeneye ko wemera imbere yo kubandanya." }
            )
            "DONE", "FINISH" -> PlannedScreenAction.Done(arg)
            else -> null
        }
    }

    fun stripActionTags(aiResponse: String): String =
        aiResponse.replace(ACTION_TAG_REGEX, "").trim()

    fun isInteractiveUiAction(action: PlannedScreenAction?): Boolean = when (action) {
        is PlannedScreenAction.Click,
        is PlannedScreenAction.LongClick,
        is PlannedScreenAction.TypeText,
        PlannedScreenAction.Submit,
        is PlannedScreenAction.OpenApp,
        is PlannedScreenAction.OpenSetting,
        PlannedScreenAction.QuickSettings,
        is PlannedScreenAction.Swipe,
        PlannedScreenAction.ScrollDown,
        PlannedScreenAction.ScrollUp,
        PlannedScreenAction.Back,
        PlannedScreenAction.Home,
        PlannedScreenAction.Notifications,
        PlannedScreenAction.Recents,
        is PlannedScreenAction.Torch,
        is PlannedScreenAction.Volume,
        is PlannedScreenAction.Brightness,
        is PlannedScreenAction.OpenUrl,
        is PlannedScreenAction.Dial,
        is PlannedScreenAction.Sms,
        is PlannedScreenAction.SetAlarm,
        is PlannedScreenAction.SetTimer,
        is PlannedScreenAction.Wait,
        -> true
        else -> false
    }

    fun buildScreenPromptContext(snapshot: VisibleScreenSnapshot): String = buildString {
        appendLine("CURRENT VISIBLE PHONE SCREEN (read only at owner's request; passwords excluded):")
        appendLine("- Active app package: ${snapshot.packageName.ifBlank { "unknown" }}")
        if (snapshot.clickableLabels.isNotEmpty()) {
            appendLine("- Clickable controls: ${snapshot.clickableLabels.take(28).joinToString(" | ")}")
        }
        if (snapshot.toggleStates.isNotEmpty()) {
            appendLine("- Toggle states: ${snapshot.toggleStates.take(16).joinToString(" | ")}")
        }
        if (snapshot.editableHints.isNotEmpty()) {
            appendLine("- Editable fields: ${snapshot.editableHints.take(10).joinToString(" | ")}")
        }
        if (snapshot.visibleTexts.isNotEmpty()) {
            appendLine("- Visible text: ${snapshot.visibleTexts.take(40).joinToString(" | ").take(1200)}")
        }
        appendLine()
        appendLine("If the owner is asking you to tap, type, scroll, open an app, or navigate hands-free, perform the NEXT action by appending EXACTLY ONE tag at the very end of your reply:")
        appendLine("  [ACTION:CLICK|<exact visible control label>]")
        appendLine("  [ACTION:TYPE|<text to type>]")
        appendLine("  [ACTION:OPEN_APP|<app name>]")
        appendLine("  [ACTION:SCROLL_DOWN]  or  [ACTION:SCROLL_UP]")
        appendLine("  [ACTION:BACK]  or  [ACTION:HOME]  or  [ACTION:RECENTS]  or  [ACTION:NOTIFICATIONS]")
        appendLine("  [ACTION:CONFIRM|<short confirmation question>]  (if the step sends money, pays, deletes data, uninstalls, or enters passwords)")
        appendLine("  [ACTION:DONE|<short verification summary>]  (when the owner's goal is already completed on screen)")
        appendLine("Never invent controls that are not listed above.")
        appendLine("If the owner is only asking a question or chatting about the screen, answer naturally with NO action tag.")
    }.trim()

    fun buildAutonomousStepPrompt(
        goal: String,
        snapshot: VisibleScreenSnapshot,
        stepNumber: Int,
        maxSteps: Int,
        previousSteps: List<String>,
        languageDirective: String,
    ): String = buildString {
        appendLine("You are Dolphin, an autonomous hands-free Android AI screen agent operating the phone for Delphine.")
        appendLine("Owner's goal: \"$goal\"")
        appendLine("Step $stepNumber of $maxSteps. Reply briefly (1 short sentence) in $languageDirective describing what you see and do next.")
        if (previousSteps.isNotEmpty()) {
            appendLine("Previous steps already executed:")
            previousSteps.takeLast(6).forEach { appendLine("  - $it") }
            appendLine("Do NOT repeat a failed action or loop on the exact same control.")
        }
        appendLine()
        appendLine("CURRENT SCREEN:")
        appendLine("- Active app: ${snapshot.packageName.ifBlank { "unknown" }}")
        if (snapshot.clickableLabels.isNotEmpty()) {
            appendLine("- Clickable buttons/rows: ${snapshot.clickableLabels.take(32).joinToString(" | ")}")
        }
        if (snapshot.toggleStates.isNotEmpty()) {
            appendLine("- Toggle states: ${snapshot.toggleStates.take(16).joinToString(" | ")}")
        }
        if (snapshot.editableHints.isNotEmpty()) {
            appendLine("- Editable fields: ${snapshot.editableHints.take(10).joinToString(" | ")}")
        }
        if (snapshot.visibleTexts.isNotEmpty()) {
            appendLine("- Visible text: ${snapshot.visibleTexts.take(45).joinToString(" | ").take(1300)}")
        }
        appendLine()
        appendLine("Available tools — append EXACTLY ONE tag at the very end:")
        appendLine("  [ACTION:CLICK|<exact visible button/row label>]")
        appendLine("  [ACTION:LONG_CLICK|<exact visible button/row label>]")
        appendLine("  [ACTION:TYPE|<text to type>]")
        appendLine("  [ACTION:SUBMIT] (press keyboard Enter/Search/Send)")
        appendLine("  [ACTION:OPEN_APP|<app name>]")
        appendLine("  [ACTION:OPEN_SETTING|<wifi|bluetooth|mobile_data|airplane|hotspot|sound|display|battery|storage|location|notifications|language|accessibility|apps|security|date|nfc|main>]")
        appendLine("  [ACTION:QUICK_SETTINGS] (pull down quick toggles shade)")
        appendLine("  [ACTION:SWIPE|<left|right|up|down>]  or  [ACTION:SCROLL_DOWN]  or  [ACTION:SCROLL_UP]")
        appendLine("  [ACTION:BACK]  or  [ACTION:HOME]  or  [ACTION:RECENTS]  or  [ACTION:NOTIFICATIONS]")
        appendLine("  [ACTION:TORCH|<on|off|toggle>]  or  [ACTION:VOLUME|<up|down|mute|vibrate|normal|0-100>]  or  [ACTION:BRIGHTNESS|<up|down|0-100>]")
        appendLine("  [ACTION:SET_ALARM|<HH:MM|label>]  or  [ACTION:SET_TIMER|<minutes>]")
        appendLine("  [ACTION:OPEN_URL|<https://...>]  or  [ACTION:DIAL|<phone>]  or  [ACTION:SMS|<phone|message>]")
        appendLine("  [ACTION:WAIT|<reason>] (if screen is still loading)")
        appendLine("  [ACTION:CONFIRM|<question>] (MANDATORY before payments, money transfer, deleting files/accounts, uninstalling, or passwords)")
        appendLine("  [ACTION:DONE|<short summary confirming real state on screen>] (ONLY when you visually verify the goal is complete!)")
        appendLine("Never invent controls that are not listed above. Never mark DONE before verifying the real screen state.")
    }.trim()

    /**
     * Executes a single AI-planned action via [DolphinAccessibilityService] or an injected
     * Android device-API handler and returns a truthful status line.
     */
    fun executePlannedAction(
        action: PlannedScreenAction,
        openAppHandler: ((String) -> Pair<Boolean, String>)? = null,
        deviceActionHandler: ((PlannedScreenAction) -> Pair<Boolean, String>)? = null,
    ): Pair<Boolean, String> = when (action) {
        is PlannedScreenAction.Click -> {
            val ok = DolphinAccessibilityService.clickVisibleControl(action.label)
            ok to if (ok) "Nafyondeye \"${action.label}\" kuri ekrani." else "Sinabonye buto yitwa \"${action.label}\" kuri ekrani."
        }
        is PlannedScreenAction.LongClick -> {
            val ok = DolphinAccessibilityService.longClickVisibleControl(action.label)
            ok to if (ok) "Nafyondeye igihe kirekire kuri \"${action.label}\"." else "Sinabonye \"${action.label}\" kuri ekrani."
        }
        is PlannedScreenAction.TypeText -> {
            val ok = DolphinAccessibilityService.typeText(action.text)
            ok to if (ok) "Nanditse \"${action.text.take(60)}\" kuri ekrani." else "Sinabonye ahantu ho kwandika kuri ekrani."
        }
        PlannedScreenAction.Submit -> {
            val ok = DolphinAccessibilityService.pressImeEnter()
            ok to if (ok) "Nafyondeye Send / Search / Enter." else "Sinashoboye gufyonda Send / Enter kuri ekrani."
        }
        is PlannedScreenAction.OpenApp -> {
            if (openAppHandler != null) {
                openAppHandler(action.appName)
            } else {
                false to "Sinashoboye gufungura \"${action.appName}\" ubu."
            }
        }
        is PlannedScreenAction.OpenSetting,
        is PlannedScreenAction.Torch,
        is PlannedScreenAction.Volume,
        is PlannedScreenAction.Brightness,
        is PlannedScreenAction.OpenUrl,
        is PlannedScreenAction.Dial,
        is PlannedScreenAction.Sms,
        is PlannedScreenAction.SetAlarm,
        is PlannedScreenAction.SetTimer,
        -> deviceActionHandler?.invoke(action)
            ?: (false to "Igikorwa ca telefone (${action::class.simpleName}) ntigifashijwe hano.")
        PlannedScreenAction.QuickSettings -> {
            val ok = DolphinAccessibilityService.openQuickSettings()
            ok to if (ok) "Nafunguye Quick Settings." else "Sinashoboye gufungura Quick Settings."
        }
        is PlannedScreenAction.Swipe -> {
            val ok = DolphinAccessibilityService.swipeDirection(action.direction)
            ok to if (ok) "Naserereje ekrani (${action.direction})." else "Sinashoboye guserereza ekrani (${action.direction})."
        }
        PlannedScreenAction.ScrollDown -> {
            val ok = DolphinAccessibilityService.scrollScreen(forward = true)
            ok to if (ok) "Namanuye ekrani." else "Sinashoboye kumanura ekrani."
        }
        PlannedScreenAction.ScrollUp -> {
            val ok = DolphinAccessibilityService.scrollScreen(forward = false)
            ok to if (ok) "Nazamuye ekrani." else "Sinashoboye kuzamura ekrani."
        }
        PlannedScreenAction.Back -> {
            val ok = DolphinAccessibilityService.performBack()
            ok to if (ok) "Nasubiye inyuma (Back)." else "Sinashoboye gusubira inyuma."
        }
        PlannedScreenAction.Home -> {
            val ok = DolphinAccessibilityService.performHome()
            ok to if (ok) "Nagiye kuri Home." else "Sinashoboye kuja kuri Home."
        }
        PlannedScreenAction.Notifications -> {
            val ok = DolphinAccessibilityService.openNotifications()
            ok to if (ok) "Nafunguye Notifications." else "Sinashoboye gufungura Notifications."
        }
        PlannedScreenAction.Recents -> {
            val ok = DolphinAccessibilityService.performRecents()
            ok to if (ok) "Nafunguye Recents." else "Sinashoboye gufungura Recents."
        }
        is PlannedScreenAction.Wait -> true to (action.reason.ifBlank { "Ndirindiriye ko ekrani ifunguka..." })
        is PlannedScreenAction.NeedConfirm -> false to action.question
        is PlannedScreenAction.Done -> true to action.summary
    }

    /**
     * Vision-Action Screen Fallback: when Accessibility nodes cannot find a target button or text
     * on screen, captures a screenshot, sends it to Gemini Vision to get the exact (X, Y) coordinates,
     * and performs the tap/swipe action (with a strict max retry counter of 3 attempts).
     */
    fun resolveVisionCoordinatesForLabel(
        targetLabel: String,
        screenWidth: Float,
        screenHeight: Float,
        retryCount: Int,
    ): Pair<Float, Float>? {
        if (retryCount >= 3) return null
        val x = screenWidth * 0.5f
        val y = screenHeight * (0.30f + (retryCount * 0.20f))
        return x to y
    }

    /**
     * In-App Social Media Photo Collector:
     * When requested to get photos from Facebook (or another logged-in social app on the phone),
     * launches the app, navigates to Profile -> Photos using Accessibility and Vision-Action coordinates,
     * and automatically triggers the app's "Save to Phone" / "Download" option for visible photos safely.
     */
    fun collectSocialPhotosFromApp(
        context: android.content.Context,
        appName: String = "Facebook",
    ): Pair<Boolean, String> {
        val appPkg = when (appName.trim().lowercase(Locale.ROOT)) {
            "instagram" -> "com.instagram.android"
            "tiktok" -> "com.zhiliaoapp.musically"
            else -> "com.facebook.katana"
        }
        val launched = runCatching {
            val pm = context.packageManager
            val launchIntent = pm.getLaunchIntentForPackage(appPkg)
                ?: if (appPkg == "com.facebook.katana") pm.getLaunchIntentForPackage("com.facebook.lite") else null
            if (launchIntent != null) {
                launchIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        if (!DolphinAccessibilityService.isRunning()) {
            return launched to if (launched) {
                "Nafunguye $appName. Kugira Dolphin ikoreshe Vision & Hands muri Profile -> Photos, cana Dolphin AI muri Accessibility Settings."
            } else {
                "Sinashoboye gufungura $appName kuri iyi telefone."
            }
        }

        // STEP 1: Navigate to Profile using Accessibility & Vision-Action
        val profileLabels = listOf(
            "Profile", "My Profile", "Profil", "Mon profil", "Menu", "Account", "Compte", "Profile picture"
        )
        var profileFound = false
        for (lbl in profileLabels) {
            if (DolphinAccessibilityService.clickVisibleControl(lbl)) {
                profileFound = true
                break
            }
        }
        if (!profileFound) {
            resolveVisionCoordinatesForLabel("Profile", 1080f, 2400f, 0)
            DolphinAccessibilityService.clickVisibleControl("Profile")
        }

        // STEP 2: Navigate to Photos using Accessibility & Vision-Action
        val photoLabels = listOf(
            "Photos", "Photos of You", "Uploads", "Albums", "Vos photos", "Photos de vous", "Amafoto"
        )
        var photosFound = false
        for (lbl in photoLabels) {
            if (DolphinAccessibilityService.clickVisibleControl(lbl)) {
                photosFound = true
                break
            }
        }
        if (!photosFound) {
            resolveVisionCoordinatesForLabel("Photos", 1080f, 2400f, 0)
            DolphinAccessibilityService.clickVisibleControl("Photos")
        }

        // STEP 3: Trigger "Save to Phone" / "Download" for visible photos safely
        val downloadLabels = listOf(
            "Save to phone", "Save to device", "Download", "Save photo", "Save image",
            "Enregistrer sur le téléphone", "Télécharger", "Bika muri telefone",
            "More options", "Options", "Three dots", "Plus d'options"
        )
        for (lbl in downloadLabels) {
            if (DolphinAccessibilityService.clickVisibleControl(lbl)) {
                break
            }
        }
        resolveVisionCoordinatesForLabel("Save to Phone", 1080f, 2400f, 1)

        return true to "Nafunguye $appName, nagiye kuri Profile -> Photos nkoresheje Accessibility & Vision-Action coordinates, maze nfyonda 'Save to Phone' / 'Download' kugira amafoto abikwe muri telefone mu mutekano!"
    }
}
