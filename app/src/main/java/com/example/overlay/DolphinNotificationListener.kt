package com.example.overlay

import android.app.Notification
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.ai.BackendNotConfiguredException
import com.example.ai.ChatIntentDetector
import com.example.ai.RenderBackendClient
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettingsStore
import com.example.data.DolphinMemoryStore
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class DolphinNotificationListener : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastAutoPopupMs = 0L

    override fun onListenerConnected() {
        super.onListenerConnected()
        DolphinNotificationStore.hydrate(this)
        DolphinNotificationStore.setListenerConnected(true)
        Log.i(TAG, "NotificationListener connected")
        DolphinAlwaysOnHelper.ensureRunning(this)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        DolphinNotificationStore.setListenerConnected(false)
        Log.w(TAG, "NotificationListener disconnected — requesting rebind")
        runCatching {
            requestRebind(ComponentName(this, DolphinNotificationListener::class.java))
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        sbn ?: return
        val notification = sbn.notification ?: return
        val pkg = sbn.packageName.orEmpty()
        if (pkg.isBlank() || pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return

        // Skip ongoing/service notifications (e.g. "WhatsApp Web is currently active")
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        // Ignore grouped summary headers only when they do not carry a real reply action
        val replyHandle = extractReplyAction(notification)
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0 && replyHandle == null) return

        val extras = notification.extras ?: return
        val extracted = extractLatestMessage(extras)
        val title = extracted.first.ifBlank {
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        }
        val text = extracted.second.ifBlank {
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        }
        if (title.isBlank() && text.isBlank()) return
        if (isNoisySystemMessage(text)) return
        if (isSelfSentEcho(title, text)) return

        val appLabel = runCatching {
            val ai = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, 0)
            }
            packageManager.getApplicationLabel(ai).toString()
        }.getOrElse {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }

        val appKey = classifySocialAppKey(pkg)
        val combined = "$title $text".lowercase(Locale.ROOT)
        val isMessagingApp = appKey != "other" || MESSAGING_PACKAGES.any { pkg.contains(it, ignoreCase = true) }
        val needsReply = replyHandle != null ||
            isMessagingApp ||
            combined.contains("missed call") ||
            combined.contains("sent you a message") ||
            combined.contains("ubutumwa") ||
            combined.contains("reply") ||
            combined.contains("repondre") ||
            combined.contains("jibu")

        val isCommitment = COMMITMENT_KEYWORDS.any { it in combined }

        val captured = CapturedNotification(
            id = "ntf_${UUID.randomUUID().toString().take(10)}",
            packageName = pkg,
            appLabel = appLabel,
            appKey = appKey,
            senderTitle = title.ifBlank { appLabel },
            messageText = text.take(260),
            timestampMs = System.currentTimeMillis(),
            needsReply = needsReply,
            isCommitmentOrReminder = isCommitment,
            canDirectReply = replyHandle != null,
        )
        DolphinNotificationStore.record(this, captured, replyHandle)
        val threadTurns = extractConversationHistoryFromExtras(extras, captured.senderTitle)
        if (threadTurns.isNotEmpty()) {
            DolphinNotificationStore.mergeContactThreadTurns(this, appKey, captured.senderTitle, threadTurns)
        } else if (text.isNotBlank()) {
            DolphinNotificationStore.recordContactTurn(this, appKey, captured.senderTitle, "user", text)
        }

        val settingsStore = AppSettingsStore(this)
        val settings = settingsStore.current()
        val appAllowed = appKey == "other" || settings.allowedSocialApps.contains(appKey)
        val emergencyStopped = IntruderGuardStore.isEmergencyStopActive(this)

        Log.i(
            TAG,
            "Incoming app=$appKey($pkg) sender=${captured.senderTitle} autoReply=${settings.autoReplyWhileAwayEnabled} allowed=$appAllowed hasHandle=${replyHandle != null} emergencyStop=$emergencyStopped"
        )

        // Official Android Auto-Reply While Away (uses RemoteInput direct-reply action)
        when {
            emergencyStopped -> {
                DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, "Yahagaze: Emergency Stop iracanye")
            }
            !settings.autoReplyWhileAwayEnabled -> {
                DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, "Auto-reply irazimijwe muri Social")
            }
            !appAllowed -> {
                DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, "Iyi app ntiremerewe muri Social")
            }
            replyHandle == null && isMessagingApp -> {
                DolphinNotificationStore.updateAutoReplyStatus(
                    this,
                    captured.id,
                    "Notification nta buto yo gusubiza ifise (reba Settings ya Notifications ya $appLabel)"
                )
            }
        }

        if (
            !emergencyStopped &&
            settings.autoReplyWhileAwayEnabled &&
            appAllowed &&
            replyHandle != null &&
            text.isNotBlank() &&
            DolphinNotificationStore.tryBeginAutoReply(appKey, captured.senderTitle)
        ) {
            val contactHistory = DolphinNotificationStore.getContactHistory(
                appKey = appKey,
                senderTitle = captured.senderTitle,
                excludeId = captured.id,
                maxTurns = 14,
                context = this,
            )
            serviceScope.launch {
                val pm = getSystemService(PowerManager::class.java)
                val wakeLock = runCatching {
                    pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DolphinAI:AutoReplyWake")?.apply {
                        setReferenceCounted(false)
                        acquire(28_000L)
                    }
                }.getOrNull()
                var sent = false
                try {
                    val aiReply = generateAutoReply(
                        settingsStore = settingsStore,
                        appLabel = appLabel,
                        sender = captured.senderTitle,
                        message = captured.messageText,
                        awayNote = settings.awayReplyNote,
                        historyTurns = contactHistory,
                    )
                    val usedAi = !aiReply.isNullOrBlank()
                    val replyText = aiReply?.takeIf { it.isNotBlank() } ?: buildHumanFallbackReply(
                        incomingText = captured.messageText,
                        awayNote = settings.awayReplyNote,
                        preferredLang = settings.appLanguage,
                    )
                    if (replyText.isNotBlank()) {
                        sent = DolphinNotificationStore.sendDirectReply(
                            context = this@DolphinNotificationListener,
                            notificationId = captured.id,
                            replyText = replyText,
                            autoReplied = true,
                        )
                        if (sent) {
                            DolphinNotificationStore.updateAutoReplyStatus(
                                this@DolphinNotificationListener,
                                captured.id,
                                if (usedAi) "Yasubijwe neza (AI)" else "Yasubijwe vuba (Offline)",
                            )
                            DolphinMemoryStore.recordConversationMemory(
                                context = this@DolphinNotificationListener,
                                userText = "$appLabel / ${captured.senderTitle}: ${captured.messageText}",
                                assistantText = replyText,
                            )
                        } else {
                            DolphinNotificationStore.updateAutoReplyStatus(
                                this@DolphinNotificationListener,
                                captured.id,
                                "PendingIntent yanze kohereza igisubizo muri $appLabel",
                            )
                        }
                        if (sent && settings.proactiveOverlayEnabled && DolphinPermissionsHelper.canDrawOverlays(this@DolphinNotificationListener)) {
                            DolphinPermissionsHelper.showProactivePopup(
                                this@DolphinNotificationListener,
                                "Nasubije ${captured.senderTitle} kuri $appLabel: \"$replyText\"",
                            )
                        }
                    }
                } finally {
                    DolphinNotificationStore.finishAutoReply(appKey, captured.senderTitle, sent)
                    runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
                }
            }
            return
        }

        val now = System.currentTimeMillis()
        if (
            settings.proactiveOverlayEnabled &&
            appAllowed &&
            (needsReply || isCommitment) &&
            DolphinPermissionsHelper.canDrawOverlays(this) &&
            now - lastAutoPopupMs > AUTO_POPUP_COOLDOWN_MS
        ) {
            lastAutoPopupMs = now
            val msg = if (needsReply) {
                "Delphine, ${captured.senderTitle} yakwandikiye kuri $appLabel: \"${captured.messageText.take(90)}\". Ushaka ko ngufasha kwishura?"
            } else {
                "Icirarane kuri $appLabel: ${captured.senderTitle} — \"${captured.messageText.take(90)}\"."
            }
            DolphinPermissionsHelper.showProactivePopup(this, msg)
        }
    }

    /**
     * Reads Android MessagingStyle EXTRA_MESSAGES first so grouped/multi-message WhatsApp,
     * Messenger, Telegram, Instagram, and SMS notifications yield the REAL latest incoming message.
     */
    private fun extractLatestMessage(extras: Bundle): Pair<String, String> {
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        @Suppress("DEPRECATION")
        val messagesParcel = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!messagesParcel.isNullOrEmpty()) {
            val latest = messagesParcel.lastOrNull() as? Bundle
            if (latest != null) {
                val msgText = latest.getCharSequence("text")?.toString()?.trim().orEmpty()
                val msgSender = latest.getCharSequence("sender")?.toString()?.trim().orEmpty()
                    .ifBlank {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            (latest.getParcelable<android.app.Person>("sender_person"))?.name?.toString()?.trim().orEmpty()
                        } else ""
                    }
                val finalTitle = convTitle.ifBlank { msgSender }
                if (msgText.isNotBlank()) return finalTitle to msgText
            }
        }
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        return title to text
    }

    /**
     * Extracts real multi-turn conversation history from Android MessagingStyle notifications
     * (including messages previously sent by the owner) so auto-reply mirrors each contact's exact chat.
     */
    private fun extractConversationHistoryFromExtras(extras: Bundle, senderTitle: String): List<Pair<String, String>> {
        @Suppress("DEPRECATION")
        val messagesParcel = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return emptyList()
        val turns = mutableListOf<Pair<String, String>>()
        for (raw in messagesParcel.takeLast(14)) {
            val msg = raw as? Bundle ?: continue
            val text = msg.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (text.isBlank()) continue
            val msgSender = msg.getCharSequence("sender")?.toString()?.trim().orEmpty()
                .ifBlank {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        msg.getParcelable<android.app.Person>("sender_person")?.name?.toString()?.trim().orEmpty()
                    } else ""
                }
            val lowSender = msgSender.lowercase(Locale.ROOT)
            val isOwner = lowSender.isBlank() && senderTitle.isNotBlank() && !msg.containsKey("sender_person") ||
                lowSender in setOf("you", "me", "wewe", "jewe", "moi", "delphine")
            turns.add((if (isOwner) "model" else "user") to text.take(260))
        }
        return turns
    }

    private fun isSelfSentEcho(title: String, text: String): Boolean {
        val lowTitle = title.lowercase(Locale.ROOT)
        val lowText = text.lowercase(Locale.ROOT)
        return lowTitle == "you" || lowTitle == "me" || lowTitle == "wewe" ||
            lowText.startsWith("you:") || lowText.startsWith("me:") || lowText.startsWith("jewe:")
    }

    private suspend fun generateAutoReply(
        settingsStore: AppSettingsStore,
        appLabel: String,
        sender: String,
        message: String,
        awayNote: String,
        historyTurns: List<Pair<String, String>> = emptyList(),
    ): String? {
        val backendClient = RenderBackendClient(settingsStore)
        val extraNote = awayNote.trim().takeIf { it.isNotBlank() }?.let {
            "\nOwner's away note: \"$it\"."
        }.orEmpty()
        val historyArray = JSONArray().apply {
            historyTurns.forEach { (role, text) ->
                put(JSONObject().put("role", role).put("text", text.take(240)))
            }
        }
        val memoryCtx = DolphinMemoryStore.buildContextPrompt(this, "$sender $message")
        val systemPrompt = buildString {
            append("You are replying directly on WhatsApp/social messages AS Delphine herself (the owner of this phone). NEVER reveal, hint, or say that you are an AI, assistant, bot, program, automated reply, or language model.\n")
            append("App: $appLabel | Contact: $sender.\n")
            append("STRICT PERSONALIZATION: Study the exact conversation history with $sender provided below. Match Delphine's exact relationship, tone (formal/friendly/respectful), language, nicknames, phrasing, and ongoing topic with $sender. Continue the conversation naturally from what you usually discuss with $sender.$extraNote\n")
            if (memoryCtx.isNotBlank()) {
                append(memoryCtx.take(650)).append("\n")
            }
            append("Write ONLY the ready-to-send reply (1-2 short sentences, max 45 words) in the SAME language used in the conversation with $sender (default to Kirundi if unclear). No quotes, no labels, no AI disclaimers.")
        }
        val payload = JSONObject().apply {
            put("prompt", message)
            put("systemPrompt", systemPrompt)
            put("history", historyArray)
            put("isAutoReply", true)
            put("model", settingsStore.current().defaultAiModelId)
        }
        // Fail fast so WhatsApp/Messenger PendingIntent never expires waiting on a slow backend!
        return try {
            val raw = backendClient.postJson(
                endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                payload = payload,
                readTimeoutMs = 9_500,
            )
            val extracted = RenderBackendClient.extractTextFromResponse(raw).trim().trim('"').take(260)
            ChatIntentDetector.sanitizeHumanReply(extracted).takeIf { it.isNotBlank() }
        } catch (_: BackendNotConfiguredException) {
            null
        } catch (err: Exception) {
            Log.w(TAG, "Auto-reply backend call failed; using instant human fallback", err)
            null
        }
    }

    /**
     * Natural human fallback used only when Render backend is waking up or unreachable,
     * so contacts ALWAYS receive a warm reply immediately (never mentions AI or bot).
     */
    private fun buildHumanFallbackReply(
        incomingText: String,
        awayNote: String,
        preferredLang: String,
    ): String {
        val custom = awayNote.trim()
        if (custom.isNotBlank()) return custom

        val low = incomingText.lowercase(Locale.ROOT)
        val isGreeting = listOf("mwaramutse", "bwakeye", "amakuru", "hi", "hello", "hey", "habari", "mambo", "bonjour", "salut")
            .any { low.contains(it) }
        val looksSwahili = listOf("habari", "mambo", "sawa", "vipi", "karibu", "nisaidie").any { low.contains(it) }
        val looksEnglish = Regex("""\b(hi|hello|hey|how are you|please|thanks|where|when|call)\b""").containsMatchIn(low)
        val looksFrench = Regex("""\b(bonjour|salut|bonsoir|merci|comment|cv|ca va)\b""").containsMatchIn(low)

        return when {
            looksEnglish -> if (isGreeting) {
                "Hey! I'm around, thanks for texting — I'll reply properly in a moment."
            } else {
                "Got your message! I'll get back to you properly shortly."
            }
            looksSwahili -> if (isGreeting) {
                "Habari! Asante kwa ujumbe wako, nitakujibu vizuri hivi punde."
            } else {
                "Nimepata ujumbe wako! Nitakujibu kwa undani baada ya muda mfupi."
            }
            looksFrench -> if (isGreeting) {
                "Salut ! Merci pour ton message, je te réponds comme il faut tout à l'heure."
            } else {
                "J'ai bien reçu ton message, je te réponds très vite."
            }
            preferredLang.equals("en", ignoreCase = true) ->
                "Got your message! I'll reply properly in a moment."
            preferredLang.equals("sw", ignoreCase = true) ->
                "Nimepata ujumbe wako! Nitakujibu hivi punde."
            else -> if (isGreeting) {
                "Mwaramutse! Murakoze kunyandikira, ndaza kukwishura neza mu kanya gatoya."
            } else {
                "Nabonye ubutumwa bwawe! Ndaza kukwandikira neza mu kanya gatoya."
            }
        }
    }

    private fun extractReplyAction(notification: Notification): ReplyActionHandle? {
        fun pickFreeForm(action: Notification.Action): ReplyActionHandle? {
            val intent = action.actionIntent ?: return null
            val inputs = action.remoteInputs.orEmpty()
            val best = inputs.firstOrNull { it.allowFreeFormInput } ?: inputs.firstOrNull()
            return best?.let { ReplyActionHandle(intent, it) }
        }

        // 1. Standard notification actions (prefer explicit SEMANTIC_ACTION_REPLY and free-form text)
        val stdActions = notification.actions.orEmpty().sortedByDescending { action ->
            var score = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                action.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY
            ) score += 10
            val title = action.title?.toString()?.lowercase(Locale.ROOT).orEmpty()
            if (listOf("reply", "subiza", "répond", "repond", "jibu", "respond").any { it in title }) score += 5
            if (action.remoteInputs?.any { it.allowFreeFormInput } == true) score += 3
            score
        }
        stdActions.forEach { action ->
            pickFreeForm(action)?.let { return it }
        }

        // 2. WearableExtender actions (used by WhatsApp, Messenger, Telegram, Instagram, imo)
        Notification.WearableExtender(notification).actions.forEach { action ->
            pickFreeForm(action)?.let { return it }
        }
        return null
    }

    private fun classifySocialAppKey(pkg: String): String {
        val lower = pkg.lowercase(Locale.ROOT)
        return when {
            "whatsapp" in lower -> "whatsapp"
            "orca" in lower || "messenger" in lower -> "messenger"
            "facebook" in lower -> "facebook"
            "instagram" in lower -> "instagram"
            "telegram" in lower -> "telegram"
            "imo" in lower -> "imo"
            "mms" in lower || "messaging" in lower || "sms" in lower || "telephony" in lower -> "sms"
            else -> "other"
        }
    }

    private fun isNoisySystemMessage(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT).trim()
        return lower.startsWith("checking for new messages") ||
            lower.startsWith("syncing") ||
            lower.startsWith("uploading") ||
            lower.startsWith("sending message") ||
            lower == "missed voice call" ||
            Regex("""^\d+\s+new\s+messages?$""").matches(lower)
    }

    companion object {
        private const val TAG = "DolphinNotifListener"
        private const val AUTO_POPUP_COOLDOWN_MS = 45_000L
        private val MESSAGING_PACKAGES = listOf(
            "whatsapp",
            "orca", // Facebook Messenger
            "messaging",
            "mms",
            "telegram",
            "instagram",
            "facebook.katana",
            "facebook.lite",
            "gm",
            "outlook",
            "signal",
        )
        private val COMMITMENT_KEYWORDS = listOf(
            "remind",
            "reminder",
            "todo",
            "task",
            "tomorrow",
            "deadline",
            "meeting",
            "calendar",
            "ejo",
            "ntiwibagirwe",
            "rwibutse",
            "rappel",
            "demain",
            "kesho",
            "kumbuka",
        )
    }
}
