package com.example.planner

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.data.DolphinMemoryStore
import com.example.overlay.DolphinNotificationStore
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class ContactActionKind {
    WHATSAPP_VOICE_CALL,
    WHATSAPP_VIDEO_CALL,
    WHATSAPP_MESSAGE,
    FACEBOOK_MESSAGE,
    MESSENGER_MESSAGE,
    PHONE_CALL,
}

data class ParsedContactAction(
    val kind: ContactActionKind,
    val targetQuery: String,
    val messageBody: String = "",
)

data class ContactActionResult(
    val handled: Boolean,
    val replyText: String,
    val needsContactsPermission: Boolean = false,
    val actionUrl: String = "",
    val didSendDirect: Boolean = false,
    val shouldNotifyConfirmation: Boolean = false,
)

data class DeviceContact(
    val contactId: String,
    val displayName: String,
    val phoneNumber: String,
)

/**
 * Supports Kirundi, English, and Swahili commands for:
 * - WhatsApp voice/video calling & messaging by contact name (with fuzzy matching, e.g., l<->r)
 * - Normal phone calling by contact name
 * - Facebook photo upload/share handoff (profile photo or post)
 * - Facebook feed/updates intent detection
 */
object SocialAppActionHelper {

    private const val WA_PKG = "com.whatsapp"
    private const val WA_BIZ_PKG = "com.whatsapp.w4b"
    private const val FB_PKG = "com.facebook.katana"
    private const val FB_LITE_PKG = "com.facebook.lite"
    private const val MESSENGER_PKG = "com.facebook.orca"
    private const val MESSENGER_LITE_PKG = "com.facebook.mlite"

    private const val WA_VOIP_MIME = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
    private const val WA_VIDEO_MIME = "vnd.android.cursor.item/vnd.com.whatsapp.video.call"

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun isFacebookNewsCommand(rawText: String): Boolean {
        val low = rawText.trim().lowercase(Locale.ROOT)
        if (!low.contains("facebook") && !low.contains(" fb")) return false
        val cues = listOf(
            "amakuru", "ibiriho", "ahari", "biriho", "news", "updates", "what's on", "whats on",
            "feed", "posts", "notifications", "habari", "yanje", "yangu", "check my facebook",
            "reka ndabe", "nyereka amakuru", "ubwire amakuru", "niambie habari", "nipe habari",
        )
        return cues.any { low.contains(it) }
    }

    /**
     * Detects read/check requests about incoming WhatsApp messages/notifications on the phone,
     * such as "mbwira ibintu biri kuri Whatsapp yanje", while excluding general "how does WhatsApp work" questions.
     */
    fun isWhatsAppInboxReadCommand(rawText: String): Boolean {
        val text = rawText.trim()
        if (text.isBlank()) return false
        val low = text.lowercase(Locale.ROOT)
        val mentionsWa = low.contains("whatsapp") || low.contains("watsap") || low.contains("whatsap") || low.contains("wasap")
        if (!mentionsWa) return false
        // Sending/replying/calling a specific person belongs to parseContactAction
        if (parseContactAction(text) != null) return false

        val readCues = listOf(
            "ibintu biri", "biri kuri", "biri muri", "ubutumwa", "banyandikiye", "yanyandikiye",
            "reka ndabe", "nyereka", "soma", "notifications", "messages", "inbox", "chats",
            "unread", "check", "read", "yanje", "yangu", "my whatsapp", "mon whatsapp", "ujumbe",
            "habari", "zije", "raje",
        )
        return readCues.any { low.contains(it) }
    }

    fun isFacebookPhotoShareCommand(rawText: String): Boolean {
        val low = rawText.trim().lowercase(Locale.ROOT)
        if (!low.contains("facebook") && !low.contains(" fb")) return false
        if (com.example.ai.PhoneAiAgentExecutor.isFacebookPhotosFetchCommand(rawText)) return false
        val photoCues = listOf(
            "ifoto", "iyifoto", "iyi foto", "profile", "profil", "photo", "picture", "image",
            "picha", "post this", "upload", "shira kuri", "uyishire", "weka", "share to facebook",
        )
        return photoCues.any { low.contains(it) }
    }

    fun sharePhotoToFacebook(context: Context, imageUri: Uri, caption: String = ""): ContactActionResult {
        val cleanCaption = caption.trim()
        val pm = context.packageManager
        val targetPkg = listOf(FB_PKG, FB_LITE_PKG).firstOrNull { pkg ->
            pm.getLaunchIntentForPackage(pkg) != null
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            if (cleanCaption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, cleanCaption)
            clipData = ClipData.newRawUri("Facebook Photo", imageUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (targetPkg != null) setPackage(targetPkg)
        }

        val opened = runCatching {
            context.startActivity(shareIntent)
            true
        }.getOrDefault(false) || runCatching {
            val chooser = Intent.createChooser(
                Intent(shareIntent).apply { setPackage(null) },
                "Shira ifoto kuri Facebook",
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)

        return if (opened) {
            ContactActionResult(
                handled = true,
                replyText = "Nafunguye ifoto yawe muri Facebook! Kubera umutekano wa Meta/Android, fyonda rimwe kuri **Use as profile picture / Post** imbere muri Facebook kugira wemeze."
            )
        } else {
            ContactActionResult(
                handled = true,
                replyText = "Sinashoboye gufungura Facebook. Suzuma ko Facebook iri kuri iyi telefone."
            )
        }
    }

    fun openFacebookApp(context: Context): Boolean {
        val pm = context.packageManager
        for (pkg in listOf(FB_PKG, FB_LITE_PKG)) {
            val intent = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent != null && runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }
        return runCatching {
            val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://m.facebook.com")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(web)
            true
        }.getOrDefault(false)
    }

    /**
     * Parses Kirundi, French, English, and Swahili voice/text commands for WhatsApp,
     * Facebook, Messenger messages/calls, and normal phone calls.
     */
    fun parseContactAction(rawText: String): ParsedContactAction? {
        val text = rawText.trim()
        if (text.isBlank()) return null
        val low = text.lowercase(Locale.ROOT)

        val mentionsWhatsapp = low.contains("whatsapp") || low.contains("watsap") || low.contains("whatsap") || low.contains("wasap")
        val mentionsMessenger = low.contains("messenger") || low.contains("mesenger") || low.contains("messenja")
        val mentionsFacebook = low.contains("facebook") || low.contains("face book") || Regex("""\bfb\b""").containsMatchIn(low)
        val isVideo = Regex("""\bvideo\b""").containsMatchIn(low)
        val isMessageVerb = Regex(
            """\b(andikira|andikire|andikite|wandikire|wandikite|wandikira|mwandikire|umwandikire|mumwandikire|ndamwandikire|nyandikira|nyandikire|rundikira|rungikira|umurungikire|ndungikira|runkikira|mwandikie|andikia|subiza|musubize|umwishure|ishura|ishure|reply|repondre|répondre|repond|jibu|mjibu|message|msg|text|dm|inbox|chat|ecris|écris)\b|tuma ubutumwa|send message|tuma ujumbe|write to|envoie un message|envoie message"""
        ).containsMatchIn(low)
        val isCallVerb = Regex(
            """\b(ntelephone|ntelefone|nterefone|terefona|telefone|telephone|hamagara|mpamagarire|mumpamagarire|duhamagare|call|dial|ring|piga|mpigie|pigia)\b|simu kwa"""
        ).containsMatchIn(low)

        if (!isCallVerb && !isMessageVerb) return null

        // Extract optional message body after ';' / ':' / ' - ' or keywords like "ngo " / "umubwire " / "saying " / "dis-lui "
        var mainPart = text
        var messageBody = ""
        if (isMessageVerb) {
            val punctSplit = Regex("""\s*;\s*|\s*:\s*|\s+-\s+""").find(text)
            if (punctSplit != null) {
                mainPart = text.substring(0, punctSplit.range.first).trim()
                messageBody = text.substring(punctSplit.range.last + 1)
                    .replace(Regex("""(?i)^(?:umubwire\s+ngo|ubwire\s+ngo|ngo|umubwire|ubwire|saying|that|kuwa|kwamba|akisema|mwambie|dis[- ]lui|msg|message)\s+"""), "")
                    .replace(Regex("""(?i)\s+(?:hama|hanyuma|maze|ugaca|igaca)\s+(?:unsubize|impa|umpa|ubwire|umbwire).*$"""), "")
                    .trim('"', '\'')
                    .trim()
            } else {
                val bodySplit = Regex(
                    """(?i)\s+(?:umubwire\s+ngo|ubwire\s+ngo|ngo|umubwire|ubwire|saying|that|kuwa|kwamba|akisema|mwambie|dis[- ]lui|msg|message)\s+"""
                ).find(text)
                if (bodySplit != null) {
                    mainPart = text.substring(0, bodySplit.range.first).trim()
                    messageBody = text.substring(bodySplit.range.last + 1)
                        .replace(Regex("""(?i)\s+(?:hama|hanyuma|maze|ugaca|igaca)\s+(?:unsubize|impa|umpa|ubwire|umbwire).*$"""), "")
                        .trim('"', '\'')
                        .trim()
                }
            }
        }

        // Remove known command verbs, Kirundi phrases ("ja kuri", "wandikire", "hamagara", "bwira"), platform names, and filler words
        var target = mainPart
            .replace(Regex("""(?i)\b(ja\s+kuri|jya\s+kuri|genda\s+kuri|va\s+kuri|go\s+to|navigate\s+to)\s+"""), " ")
            .replace(
                Regex(
                    """(?i)\b(ja|jya|genda|go|va|kuri|ku|muri|mu|kwa|wa|na|yanje|yangu|yacu|yawe|mon|ma|mes|my|uyu|uno|uyo|urya|nawe|mwijwi|face\s*book|facebook|fb|messenger|mesenger|messenja|whatsapp|watsap|whatsap|wasap|ntelephone|ntelefone|nterefone|terefona|telefone|telephone|mumpamagarire|mpamagarire|hamagara|duhamagare|call|dial|ring|video|voice|audio|piga|mpigie|pigia|simu|andikira|andikire|andikite|wandikire|wandikite|wandikira|mwandikire|umwandikire|mumwandikire|ndamwandikire|nyandikira|nyandikire|rundikira|rungikira|umurungikire|ndungikira|runkikira|mwandikie|andikia|subiza|musubize|umwishure|ishura|ishure|reply|repondre|répondre|repond|jibu|mjibu|bwira|mbwira|umbwire|ubwire|umubwire|mwambie|dis[- ]lui|tuma|ubutumwa|ujumbe|message|msg|text|dm|inbox|chat|send|write|ecris|écris|envoie|to|for|inshuti|umuntu|umunywanyi|open|fungura|ugurura|fungua|gaca|igaca|ugaca|ubikora|ibikora|maze|unsubize|impa|inyishu|ko|yabikoze|ngo|please|tafadhali|ndagusaba|kora|on|via|using|with)\b"""
                ),
                " "
            )
            .replace(Regex("""[?!.,;:"']+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val kind = when {
            mentionsMessenger && isMessageVerb -> ContactActionKind.MESSENGER_MESSAGE
            mentionsFacebook && isMessageVerb -> ContactActionKind.FACEBOOK_MESSAGE
            mentionsWhatsapp && isMessageVerb -> ContactActionKind.WHATSAPP_MESSAGE
            mentionsWhatsapp && isVideo -> ContactActionKind.WHATSAPP_VIDEO_CALL
            mentionsWhatsapp -> ContactActionKind.WHATSAPP_VOICE_CALL
            isMessageVerb -> ContactActionKind.WHATSAPP_MESSAGE
            isCallVerb -> ContactActionKind.PHONE_CALL
            else -> return null
        }

        // For Facebook/Messenger, allow empty targetQuery (e.g. "genda kuri Facebook wandikite uyu" -> latest contact)
        if (target.length < 2 && kind != ContactActionKind.FACEBOOK_MESSAGE && kind != ContactActionKind.MESSENGER_MESSAGE) {
            return null
        }
        if (target.length < 2) target = ""

        return ParsedContactAction(
            kind = kind,
            targetQuery = target,
            messageBody = messageBody,
        )
    }

    fun executeContactAction(context: Context, action: ParsedContactAction): ContactActionResult {
        if (action.kind == ContactActionKind.FACEBOOK_MESSAGE || action.kind == ContactActionKind.MESSENGER_MESSAGE) {
            return executeFacebookOrMessengerMessage(context, action)
        }

        // For WhatsApp / generic reply messages, try REAL background RemoteInput send FIRST
        // (covers WhatsApp, WhatsApp Business, Facebook, Messenger, Instagram, Telegram, SMS even without Contacts permission!)
        if (action.kind == ContactActionKind.WHATSAPP_MESSAGE) {
            DolphinNotificationStore.hydrate(context)
            val liveNotif = DolphinNotificationStore.findBestReplyTargetForContact(
                appKeys = setOf("whatsapp", "messenger", "facebook", "telegram", "instagram", "sms"),
                queryName = action.targetQuery,
                requireLiveHandle = true,
            )
            if (liveNotif != null && action.messageBody.isNotBlank()) {
                val sent = DolphinNotificationStore.sendDirectReply(
                    context = context,
                    notificationId = liveNotif.id,
                    replyText = action.messageBody,
                    autoReplied = false,
                )
                if (sent) {
                    DolphinMemoryStore.recordConversationMemory(
                        context = context,
                        userText = "Subiza ${liveNotif.senderTitle} kuri ${liveNotif.appLabel}: ${action.messageBody}",
                        assistantText = "Nabikoze! Narungikiye ubutumwa kwa ${liveNotif.senderTitle} kuri ${liveNotif.appLabel}.",
                    )
                    return ContactActionResult(
                        handled = true,
                        didSendDirect = true,
                        shouldNotifyConfirmation = true,
                        replyText = "Nabikoze! Nasubije **${liveNotif.senderTitle}** kuri **${liveNotif.appLabel}**: \"${action.messageBody}\".",
                    )
                }
            }
        }

        // Direct phone digits require zero Contacts permission
        val digitsOnly = action.targetQuery.filter { it.isDigit() || it == '+' }
        val looksLikeNumber = digitsOnly.length >= 6 && digitsOnly.count { it.isDigit() } >= 6

        if (looksLikeNumber) {
            return executeWithPhoneNumber(
                context = context,
                displayName = digitsOnly,
                phoneNumber = digitsOnly,
                contactId = null,
                action = action,
            )
        }

        if (!hasContactsPermission(context)) {
            // Even without Contacts permission, check if this person recently messaged on WhatsApp/Facebook
            if (action.kind == ContactActionKind.WHATSAPP_MESSAGE) {
                DolphinNotificationStore.hydrate(context)
                val recent = DolphinNotificationStore.findBestReplyTargetForContact(
                    appKeys = setOf("whatsapp", "messenger", "facebook", "telegram", "instagram", "sms"),
                    queryName = action.targetQuery,
                    requireLiveHandle = false,
                )
                if (recent != null) {
                    val opened = openPackageApp(context, recent.packageName)
                    return ContactActionResult(
                        handled = true,
                        shouldNotifyConfirmation = false,
                        replyText = if (opened) {
                            "Nafunguye **${recent.appLabel}** kuri **${recent.senderTitle}**. Emera Contacts kugira nshobore gufungura chat ubwonyene."
                        } else {
                            "Nabonye **${recent.senderTitle}** kuri **${recent.appLabel}**, ariko sinashoboye gufungura app."
                        },
                    )
                }
            }
            return ContactActionResult(
                handled = true,
                replyText = "Kugira mpamagare canke nandikire \"${action.targetQuery}\" mu mazina y'abantu bawe, emera uruhusha rwa **Contacts**.",
                needsContactsPermission = true,
            )
        }

        val match = findBestContact(context, action.targetQuery)
        if (match == null) {
            // Fallback: If contact is not found in Android Contacts, fall back to opening WhatsApp
            // and using WhatsApp's in-app search bar to find targetQuery and send messageBody
            if (action.kind == ContactActionKind.WHATSAPP_MESSAGE ||
                action.kind == ContactActionKind.WHATSAPP_VOICE_CALL ||
                action.kind == ContactActionKind.WHATSAPP_VIDEO_CALL
            ) {
                return executeWhatsAppSearchFallback(context, action)
            }
            return ContactActionResult(
                handled = true,
                replyText = "Sinabonye izina \"${action.targetQuery}\" muri Contacts zawe. Reba neza uko ryanditse canke uvuge inomero ya telefone."
            )
        }

        return executeWithPhoneNumber(
            context = context,
            displayName = match.displayName,
            phoneNumber = match.phoneNumber,
            contactId = match.contactId,
            action = action,
        )
    }

    /**
     * Fallback when contact is not found in Android Contacts:
     * Opens WhatsApp, stages the message body in clipboard, and triggers in-app search via accessibility.
     */
    private fun executeWhatsAppSearchFallback(context: Context, action: ParsedContactAction): ContactActionResult {
        val targetName = action.targetQuery
        val body = action.messageBody

        if (body.isNotBlank()) {
            runCatching {
                val cm = context.getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Dolphin WhatsApp Message", body))
            }
        }

        val pm = context.packageManager
        val waPkg = listOf(WA_PKG, WA_BIZ_PKG).firstOrNull { pm.getLaunchIntentForPackage(it) != null }
        val openIntent = waPkg?.let { pm.getLaunchIntentForPackage(it) }?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = openIntent?.let {
            runCatching { context.startActivity(it); true }.getOrDefault(false)
        } ?: false

        if (opened && com.example.agent.DolphinAccessibilityService.isRunning()) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                kotlinx.coroutines.delay(800)
                val searchClicked = com.example.agent.DolphinAccessibilityService.clickVisibleControl("Search") ||
                    com.example.agent.DolphinAccessibilityService.clickVisibleControl("Rechercher") ||
                    com.example.agent.DolphinAccessibilityService.clickVisibleControl("Rondera") ||
                    com.example.agent.DolphinAccessibilityService.clickVisibleControl("Shaka")
                if (searchClicked) {
                    kotlinx.coroutines.delay(400)
                    com.example.agent.DolphinAccessibilityService.typeText(targetName)
                    kotlinx.coroutines.delay(600)
                    val contactClicked = com.example.agent.DolphinAccessibilityService.clickVisibleControl(targetName)
                    if (contactClicked && body.isNotBlank()) {
                        kotlinx.coroutines.delay(400)
                        com.example.agent.DolphinAccessibilityService.typeText(body)
                        kotlinx.coroutines.delay(300)
                        com.example.agent.DolphinAccessibilityService.clickVisibleControl("Send") ||
                            com.example.agent.DolphinAccessibilityService.clickVisibleControl("Envoyer") ||
                            com.example.agent.DolphinAccessibilityService.clickVisibleControl("Tuma") ||
                            com.example.agent.DolphinAccessibilityService.pressImeEnter()
                    }
                }
            }
        }

        val replyMsg = if (opened) {
            if (body.isNotBlank()) {
                "Sinabonye \"$targetName\" muri Contacts za telefone, ariko nafunguye WhatsApp nshakisha \"$targetName\" mu bashakiro bwa WhatsApp kugira ndungike: \"$body\"!"
            } else {
                "Sinabonye \"$targetName\" muri Contacts za telefone, ariko nafunguye WhatsApp nshakisha \"$targetName\" mu bashakiro bwa WhatsApp!"
            }
        } else {
            "Sinabonye izina \"$targetName\" muri Contacts zawe kandi sinashoboye gufungura WhatsApp. Suzuma ko WhatsApp iri kuri iyi telefone."
        }

        return ContactActionResult(
            handled = true,
            replyText = replyMsg,
            actionUrl = "https://wa.me/",
            shouldNotifyConfirmation = false,
        )
    }

    /**
     * Fallback invoked when the user says "fungura Zerubaber" / "genda kuri Zerubaber"
     * and no installed app matches that name — checks social notifications & Contacts instead!
     */
    fun tryOpenContactOrNotificationTarget(context: Context, rawText: String): ContactActionResult? {
        val cleaned = rawText.trim()
            .replace(
                Regex("""(?i)^(?:genda\s+kuri|fungura\s+app\s+ya|fungura|ugurura|fungua|open\s+app|open|ouvre|go\s+to|launch|start)\s+"""),
                ""
            )
            .replace(
                Regex("""(?i)\s+(?:kuri|muri|on|in|dans)\s+(?:whatsapp(?:\s+business)?|watsap|whatsap|wasap|facebook|fb|messenger|instagram|telegram)\s*$"""),
                ""
            )
            .replace(Regex("""[?!.,;:"']+"""), " ")
            .trim()
        if (cleaned.length < 2) return null

        DolphinNotificationStore.hydrate(context)
        val matchedNotif = DolphinNotificationStore.findBestReplyTargetForContact(
            appKeys = setOf("whatsapp", "messenger", "facebook", "telegram", "instagram", "sms"),
            queryName = cleaned,
            requireLiveHandle = false,
        )
        if (matchedNotif != null) {
            val opened = openPackageApp(context, matchedNotif.packageName)
            if (opened) {
                return ContactActionResult(
                    handled = true,
                    replyText = "Nabonye **${matchedNotif.senderTitle}** kuri **${matchedNotif.appLabel}** — ndagufunguriye! Kugira nmusubize ubwo nyene, vuga ngo: \"Subiza ${matchedNotif.senderTitle} ngo [ubutumwa bwawe]\"."
                )
            }
        }

        if (hasContactsPermission(context)) {
            val contact = findBestContact(context, cleaned)
            if (contact != null) {
                val waDigits = contact.phoneNumber.filter { it.isDigit() || it == '+' }.removePrefix("+")
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?phone=$waDigits"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                if (ok) {
                    return ContactActionResult(
                        handled = true,
                        replyText = "Nabonye **${contact.displayName}** muri Contacts zawe — ndagufunguriye WhatsApp yiwe!"
                    )
                }
            }
        }
        return null
    }

    private fun openPackageApp(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    private fun executeFacebookOrMessengerMessage(
        context: Context,
        action: ParsedContactAction,
    ): ContactActionResult {
        DolphinNotificationStore.hydrate(context)
        val isMessenger = action.kind == ContactActionKind.MESSENGER_MESSAGE
        val appLabel = if (isMessenger) "Messenger" else "Facebook"
        val fbApps = setOf("facebook", "messenger")

        // 1. Try REAL background send via active RemoteInput notification action!
        val liveTarget = DolphinNotificationStore.findBestReplyTargetForContact(
            appKeys = fbApps,
            queryName = action.targetQuery,
            requireLiveHandle = true,
        )
        if (liveTarget != null && action.messageBody.isNotBlank()) {
            val sent = DolphinNotificationStore.sendDirectReply(
                context = context,
                notificationId = liveTarget.id,
                replyText = action.messageBody,
                autoReplied = false,
            )
            if (sent) {
                DolphinMemoryStore.recordConversationMemory(
                    context = context,
                    userText = "Andikira ${liveTarget.senderTitle} kuri ${liveTarget.appLabel}: ${action.messageBody}",
                    assistantText = "Nabikoze! Narungikiye ubutumwa kwa ${liveTarget.senderTitle} kuri ${liveTarget.appLabel}.",
                )
                return ContactActionResult(
                    handled = true,
                    didSendDirect = true,
                    shouldNotifyConfirmation = true,
                    replyText = "Nabikoze! Narungikiye ubutumwa kuri **${liveTarget.appLabel}** kwa **${liveTarget.senderTitle}**: \"${action.messageBody}\".",
                )
            }
        }

        // 2. Copy message text (if provided) so user can paste in 1 tap when direct-reply isn't open
        val copied = if (action.messageBody.isNotBlank()) {
            runCatching {
                val cm = context.getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Dolphin Facebook Message", action.messageBody))
                true
            }.getOrDefault(false)
        } else false

        val recentKnown = liveTarget ?: DolphinNotificationStore.findBestReplyTargetForContact(
            appKeys = fbApps,
            queryName = action.targetQuery,
            requireLiveHandle = false,
        )
        val displayTarget = action.targetQuery.ifBlank { recentKnown?.senderTitle.orEmpty() }
        val searchUrl = if (action.targetQuery.isNotBlank()) {
            "https://m.facebook.com/search/people/?q=${URLEncoder.encode(action.targetQuery, "UTF-8")}"
        } else {
            "https://m.facebook.com/messages/"
        }

        val opened = if (action.targetQuery.isNotBlank() && !isMessenger) {
            openFacebookSearchOrApp(context, searchUrl)
        } else {
            openMessengerOrFacebookApp(context, preferMessenger = isMessenger || recentKnown?.appKey == "messenger", fallbackUrl = searchUrl)
        }

        val replyMsg = when {
            !opened -> "Sinashoboye gufungura $appLabel. Suzuma ko Facebook canke Messenger iri kuri iyi telefone."
            displayTarget.isNotBlank() && copied ->
                "Nafunguye $appLabel kuri **$displayTarget** kandi nakopiye ubutumwa (\"${action.messageBody}\"). Fyonda **Paste → Send** kugira ubutumwa bugende!"
            displayTarget.isNotBlank() && liveTarget != null && action.messageBody.isBlank() ->
                "Nabonye **$displayTarget** kuri ${liveTarget.appLabel}! Kugira nkamwandikire ubwo nyene, vuga ngo: \"Genda kuri Facebook wandikire $displayTarget ngo [ubutumwa bwawe]\"."
            displayTarget.isNotBlank() ->
                "Nafunguye $appLabel kuri **$displayTarget**. Hitamwo izina ryiwe maze wandike ubutumwa!"
            copied ->
                "Nafunguye $appLabel kandi nakopiye ubutumwa (\"${action.messageBody}\"). Hitamwo uwo ushaka kwandikira ufyonde **Paste → Send**!"
            else ->
                "Nafunguye $appLabel! Kugira nkorere ubutumwa ubwo nyene, vuga izina n'ubutumwa (urugero: \"Genda kuri Facebook wandikire Jean ngo mwaramutse\")."
        }

        return ContactActionResult(
            handled = true,
            didSendDirect = false,
            shouldNotifyConfirmation = true,
            actionUrl = searchUrl,
            replyText = replyMsg,
        )
    }

    private fun openFacebookSearchOrApp(context: Context, searchUrl: String): Boolean {
        val fbDeepLink = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("fb://facewebmodal/f?href=${URLEncoder.encode(searchUrl, "UTF-8")}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(fbDeepLink); true }.getOrDefault(false)) return true
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(webIntent); true }.getOrDefault(false)) return true
        return openFacebookApp(context)
    }

    private fun openMessengerOrFacebookApp(
        context: Context,
        preferMessenger: Boolean,
        fallbackUrl: String,
    ): Boolean {
        val pm = context.packageManager
        val order = if (preferMessenger) {
            listOf(MESSENGER_PKG, MESSENGER_LITE_PKG, FB_PKG, FB_LITE_PKG)
        } else {
            listOf(FB_PKG, FB_LITE_PKG, MESSENGER_PKG, MESSENGER_LITE_PKG)
        }
        for (pkg in order) {
            val intent = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent != null && runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            true
        }.getOrDefault(false)
    }

    private fun executeWithPhoneNumber(
        context: Context,
        displayName: String,
        phoneNumber: String,
        contactId: String?,
        action: ParsedContactAction,
    ): ContactActionResult {
        val cleanDigits = phoneNumber.filter { it.isDigit() || it == '+' }
        val waDigits = cleanDigits.removePrefix("+")

        return when (action.kind) {
            ContactActionKind.WHATSAPP_VOICE_CALL, ContactActionKind.WHATSAPP_VIDEO_CALL -> {
                val isVideo = action.kind == ContactActionKind.WHATSAPP_VIDEO_CALL
                val targetMime = if (isVideo) WA_VIDEO_MIME else WA_VOIP_MIME
                val directCallUri = if (contactId != null && hasContactsPermission(context)) {
                    findWhatsAppDataUri(context, contactId, targetMime)
                } else null

                if (directCallUri != null) {
                    val callIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(directCallUri, targetMime)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val ok = runCatching {
                        context.startActivity(callIntent)
                        true
                    }.getOrDefault(false)
                    if (ok) {
                        val callLabel = if (isVideo) "video call" else "guhamagara"
                        return ContactActionResult(
                            handled = true,
                            replyText = "Ndiriko ngufungurira $callLabel kuri WhatsApp na **$displayName**!"
                        )
                    }
                }

                // Fallback: open exact WhatsApp chat for that person (1 tap to call)
                val chatIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?phone=$waDigits"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val openedWa = runCatching { context.startActivity(chatIntent); true }.getOrDefault(false)
                if (openedWa) {
                    ContactActionResult(
                        handled = true,
                        replyText = "Nafunguye WhatsApp ya **$displayName** ($cleanDigits). Fyonda akamenyetso ka telefone hejuru kugira umuhamagare!"
                    )
                } else {
                    openDialer(context, displayName, cleanDigits)
                }
            }

            ContactActionKind.WHATSAPP_MESSAGE -> {
                val encodedMsg = if (action.messageBody.isNotBlank()) {
                    "&text=${URLEncoder.encode(action.messageBody, "UTF-8")}"
                } else ""
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?phone=$waDigits$encodedMsg"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                ContactActionResult(
                    handled = true,
                    replyText = if (ok) {
                        "Nafunguye ubutumwa bwa WhatsApp kuri **$displayName**${if (action.messageBody.isNotBlank()) " hamwe n'ubutumwa \"${action.messageBody}\"" else ""}. Fyonda Send kugira wemeze!"
                    } else {
                        "Sinashoboye gufungura WhatsApp kuri **$displayName**."
                    }
                )
            }

            ContactActionKind.PHONE_CALL -> openDialer(context, displayName, cleanDigits)
            ContactActionKind.FACEBOOK_MESSAGE,
            ContactActionKind.MESSENGER_MESSAGE -> executeFacebookOrMessengerMessage(context, action)
        }
    }

    private fun openDialer(context: Context, displayName: String, digits: String): ContactActionResult {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
        return ContactActionResult(
            handled = true,
            replyText = if (ok) {
                "Nafunguye aho uhamagarira **$displayName** ($digits). Fyonda buto yo guhamagara kugira wemeze!"
            } else {
                "Sinashoboye gufungura telephone dialer."
            }
        )
    }

    private fun findWhatsAppDataUri(context: Context, contactId: String, mimeType: String): Uri? {
        return runCatching {
            val projection = arrayOf(ContactsContract.Data._ID)
            val selection = "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?"
            val args = arrayOf(contactId, mimeType)
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                selection,
                args,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val dataId = cursor.getLong(0)
                    Uri.withAppendedPath(ContactsContract.Data.CONTENT_URI, dataId.toString())
                } else null
            }
        }.getOrNull()
    }

    private fun findBestContact(context: Context, queryRaw: String): DeviceContact? {
        val normQuery = normalizeForSpeechMatch(queryRaw)
        if (normQuery.isBlank()) return null

        val candidates = mutableListOf<DeviceContact>()
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    val cid = cursor.getString(idIdx)?.trim().orEmpty()
                    if (name.isNotBlank() && num.isNotBlank()) {
                        candidates.add(DeviceContact(cid, name, num))
                    }
                }
            }
        }
        if (candidates.isEmpty()) return null

        var bestContact: DeviceContact? = null
        var bestScore = Int.MAX_VALUE

        for (c in candidates) {
            val normName = normalizeForSpeechMatch(c.displayName)
            val score = when {
                normName == normQuery -> 0
                normName.startsWith(normQuery) || normQuery.startsWith(normName) -> 1
                normName.contains(normQuery) -> 2
                else -> {
                    // Check word-by-word distance too (e.g., "zerubaber" vs "Zerubabel Niyonzima")
                    val wordDist = normName.split(" ")
                        .filter { it.length >= 3 }
                        .minOfOrNull { levenshtein(normQuery, it) } ?: 99
                    val fullDist = levenshtein(normQuery, normName)
                    val d = minOf(wordDist, fullDist)
                    val maxAllowed = (normQuery.length / 3).coerceAtLeast(2)
                    if (d <= maxAllowed) 3 + d else 999
                }
            }
            if (score < bestScore) {
                bestScore = score
                bestContact = c
            }
        }

        return if (bestScore < 999) bestContact else null
    }

    /**
     * Normalizes accents and common Kirundi/Bantu speech-to-text confusions (l<->r, b<->v).
     */
    private fun normalizeForSpeechMatch(raw: String): String {
        val noAccents = Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
        return noAccents
            .replace('l', 'r')
            .replace(Regex("""[^a-z0-9\s]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }
}
