package com.example.overlay

import android.app.Notification
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.ai.ChatIntentDetector
import com.example.ai.RenderBackendClient
import com.example.data.AppSettingsStore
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
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        DolphinNotificationStore.setListenerConnected(false)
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

        // Ignore grouped summary notifications so we only process real messages
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        if (isNoisySystemMessage(text)) return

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
        val combined = "$title $text".lowercase()
        val isMessagingApp = appKey != "other" || MESSAGING_PACKAGES.any { pkg.contains(it, ignoreCase = true) }
        val replyHandle = extractReplyAction(notification)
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
            messageText = text.take(240),
            timestampMs = System.currentTimeMillis(),
            needsReply = needsReply,
            isCommitmentOrReminder = isCommitment,
            canDirectReply = replyHandle != null,
        )
        DolphinNotificationStore.record(this, captured, replyHandle)

        val settingsStore = AppSettingsStore(this)
        val settings = settingsStore.current()
        val appAllowed = appKey == "other" || settings.allowedSocialApps.contains(appKey)

        // Official Android Auto-Reply While Away (uses RemoteInput direct-reply action)
        if (
            settings.autoReplyWhileAwayEnabled &&
            appAllowed &&
            replyHandle != null &&
            text.isNotBlank() &&
            DolphinNotificationStore.canAutoReplySender(appKey, captured.senderTitle)
        ) {
            val contactHistory = DolphinNotificationStore.getContactHistory(
                appKey = appKey,
                senderTitle = captured.senderTitle,
                excludeId = captured.id,
                maxTurns = 6,
            )
            serviceScope.launch {
                val pm = getSystemService(PowerManager::class.java)
                val wakeLock = runCatching {
                    pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DolphinAI:AutoReplyWake")?.apply {
                        setReferenceCounted(false)
                        acquire(25_000L)
                    }
                }.getOrNull()
                try {
                    val replyText = generateAutoReply(
                        settingsStore = settingsStore,
                        appLabel = appLabel,
                        sender = captured.senderTitle,
                        message = captured.messageText,
                        awayNote = settings.awayReplyNote,
                        historyTurns = contactHistory,
                    ) ?: settings.awayReplyNote.trim().takeIf { it.isNotBlank() }
                    if (!replyText.isNullOrBlank()) {
                        val sent = DolphinNotificationStore.sendDirectReply(
                            context = this@DolphinNotificationListener,
                            notificationId = captured.id,
                            replyText = replyText,
                            autoReplied = true,
                        )
                        if (sent && settings.proactiveOverlayEnabled && DolphinPermissionsHelper.canDrawOverlays(this@DolphinNotificationListener)) {
                            DolphinPermissionsHelper.showProactivePopup(
                                this@DolphinNotificationListener,
                                "Nasubije ${captured.senderTitle} kuri $appLabel: \"$replyText\"",
                            )
                        }
                    }
                } finally {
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
        val systemPrompt = buildString {
            append("You are replying directly on WhatsApp/social messages AS Delphine herself (the owner of this phone). NEVER reveal, hint, or say that you are an AI, assistant, bot, program, automated reply, or language model.\n")
            append("App: $appLabel | Contact: $sender.\n")
            append("ALWAYS answer EVERY question clearly, warmly, and naturally in first person (\"je\", \"I\", \"nd-\", \"ni...\") following the conversation history with $sender so the tone and context match seamlessly.$extraNote\n")
            append("Write ONLY the ready-to-send reply (1-2 short sentences, max 40 words) in the SAME language as the incoming message (default to Kirundi if unclear). No quotes, no labels, no AI disclaimers.")
        }
        val payload = JSONObject().apply {
            put("prompt", message)
            put("systemPrompt", systemPrompt)
            put("history", historyArray)
            put("isAutoReply", true)
            put("model", settingsStore.current().defaultAiModelId)
        }
        repeat(2) { attempt ->
            val result = runCatching {
                val raw = backendClient.postJson(RenderBackendClient.CHAT_ENDPOINT, payload, readTimeoutMs = 14_000)
                val extracted = RenderBackendClient.extractTextFromResponse(raw).trim().trim('"').take(260)
                ChatIntentDetector.sanitizeHumanReply(extracted)
            }.onFailure { err ->
                Log.w(TAG, "Auto-reply attempt ${attempt + 1} failed", err)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            if (result != null) return result
            if (attempt == 0) delay(350)
        }
        return null
    }

    private fun extractReplyAction(notification: Notification): ReplyActionHandle? {
        // Check standard notification actions first
        notification.actions?.forEach { action ->
            val remoteInput = action.remoteInputs?.firstOrNull()
            if (remoteInput != null && action.actionIntent != null) {
                return ReplyActionHandle(action.actionIntent, remoteInput)
            }
        }
        // Check WearableExtender actions (used by WhatsApp, Messenger, Telegram, etc.)
        val wearableActions = Notification.WearableExtender(notification).actions
        wearableActions.forEach { action ->
            val remoteInput = action.remoteInputs?.firstOrNull()
            if (remoteInput != null && action.actionIntent != null) {
                return ReplyActionHandle(action.actionIntent, remoteInput)
            }
        }
        return null
    }

    private fun classifySocialAppKey(pkg: String): String {
        val lower = pkg.lowercase()
        return when {
            "whatsapp" in lower -> "whatsapp"
            "orca" in lower || "messenger" in lower -> "messenger"
            "facebook" in lower -> "facebook"
            "instagram" in lower -> "instagram"
            "telegram" in lower -> "telegram"
            "mms" in lower || "messaging" in lower || "sms" in lower || "telephony" in lower -> "sms"
            else -> "other"
        }
    }

    private fun isNoisySystemMessage(text: String): Boolean {
        val lower = text.lowercase()
        return lower.startsWith("checking for new messages") ||
            lower.startsWith("syncing") ||
            lower.startsWith("uploading") ||
            lower.startsWith("sending message") ||
            lower.contains("new messages from") ||
            lower == "missed voice call"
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
