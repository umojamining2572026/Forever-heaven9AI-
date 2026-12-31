package com.example.agent

import java.util.Locale

sealed class PlannedScreenAction {
    data class Click(val label: String) : PlannedScreenAction()
    data class TypeText(val text: String) : PlannedScreenAction()
    data object ScrollDown : PlannedScreenAction()
    data object ScrollUp : PlannedScreenAction()
    data object Back : PlannedScreenAction()
    data object Home : PlannedScreenAction()
    data object Notifications : PlannedScreenAction()
    data object Recents : PlannedScreenAction()
}

/**
 * Bridges Dolphin Eyes (visible screen snapshot from AccessibilityService) with the AI brain
 * so the owner can ask natural questions about whatever app is open OR ask Dolphin to tap,
 * scroll, type, or navigate based on the real controls currently visible on screen.
 */
object DolphinScreenAgent {

    private val ACTION_TAG_REGEX = Regex(
        """\[\s*ACTION\s*:\s*([A-Z_]+)(?:\s*\|\s*([^\]]*))?\s*]""",
        RegexOption.IGNORE_CASE,
    )

    private val SCREEN_CONTEXT_CUES = listOf(
        // Kirundi
        "ekrani", "ikiri kuri", "ibiri kuri", "ibiri hano", "kuri iyi page", "kuri ino page",
        "uri kubona", "urabona iki", "soma hano", "raba hano", "raba ekrani", "soma ekrani",
        "mfasha hano", "sobanura ibiri", "mpindurira ibiri", "buto ziboneka", "iri kuri phone",
        "soma iyi message", "soma ubu butumwa", "soma iki kiyago", "ishura iki",
        // English
        "on my screen", "on this screen", "on screen", "this page", "read the screen",
        "read screen", "look at my screen", "what do you see", "what's here", "whats here",
        "describe this screen", "explain this screen", "help me with this screen",
        "click the ", "tap the ", "press the ", "hit the ", "select the ",
        // French
        "sur mon écran", "sur mon ecran", "cet écran", "cet ecran", "cette page",
        "lis l'écran", "lis lecran", "regarde l'écran", "regarde mon écran", "que vois-tu",
        "décris l'écran", "decris lecran", "clique sur ", "appuie sur ",
        // Swahili
        "kwenye skrini", "ukurasa huu", "soma skrini", "angalia skrini", "unaona nini",
        "bonyeza ", "elezea skrini",
    )

    fun isScreenContextRequest(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        return SCREEN_CONTEXT_CUES.any { low.contains(it) } ||
            DolphinAccessibilityService.isEyesOrHandsCommand(rawPrompt)
    }

    fun extractScreenAction(aiResponse: String): PlannedScreenAction? {
        val match = ACTION_TAG_REGEX.find(aiResponse) ?: return null
        val kind = match.groupValues[1].trim().uppercase(Locale.ROOT)
        val arg = match.groupValues.getOrNull(2)?.trim().orEmpty()
        return when (kind) {
            "CLICK", "TAP" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.Click(it) }
            "TYPE", "INPUT" -> arg.takeIf { it.isNotBlank() }?.let { PlannedScreenAction.TypeText(it) }
            "SCROLL_DOWN" -> PlannedScreenAction.ScrollDown
            "SCROLL_UP" -> PlannedScreenAction.ScrollUp
            "BACK" -> PlannedScreenAction.Back
            "HOME" -> PlannedScreenAction.Home
            "NOTIFICATIONS" -> PlannedScreenAction.Notifications
            "RECENTS" -> PlannedScreenAction.Recents
            else -> null
        }
    }

    fun stripActionTags(aiResponse: String): String =
        aiResponse.replace(ACTION_TAG_REGEX, "").trim()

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
        appendLine("If the owner is asking you to tap, type, scroll, or navigate on this screen, perform ONE matching action by appending EXACTLY ONE tag at the very end of your reply:")
        appendLine("  [ACTION:CLICK|<exact visible control label>]")
        appendLine("  [ACTION:TYPE|<text to type>]")
        appendLine("  [ACTION:SCROLL_DOWN]  or  [ACTION:SCROLL_UP]")
        appendLine("  [ACTION:BACK]  or  [ACTION:HOME]  or  [ACTION:RECENTS]  or  [ACTION:NOTIFICATIONS]")
        appendLine("Never invent controls that are not listed above. Never ask to send money, delete data, or enter passwords without owner confirmation.")
        appendLine("If the owner is only asking a question or chatting about the screen, answer naturally with NO action tag.")
    }.trim()

    /**
     * Executes a single AI-planned action via [DolphinAccessibilityService] and returns a truthful status line.
     */
    fun executePlannedAction(action: PlannedScreenAction): Pair<Boolean, String> = when (action) {
        is PlannedScreenAction.Click -> {
            val ok = DolphinAccessibilityService.clickVisibleControl(action.label)
            ok to if (ok) "Nafyondeye \"${action.label}\" kuri ekrani." else "Sinabonye buto yitwa \"${action.label}\" kuri ekrani."
        }
        is PlannedScreenAction.TypeText -> {
            val ok = DolphinAccessibilityService.typeText(action.text)
            ok to if (ok) "Nanditse \"${action.text.take(60)}\" kuri ekrani." else "Sinabonye ahantu ho kwandika kuri ekrani."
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
    }
}
