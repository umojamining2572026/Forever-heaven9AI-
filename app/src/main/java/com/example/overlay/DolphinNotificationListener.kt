package com.example.overlay

import android.app.Notification
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.ai.RenderBackendClient
import com.example.data.AppSettingsStore
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
            serviceScope.launch {
                val replyText = generateAutoReply(
                    settingsStore = settingsStore,
                    appLabel = appLabel,
                    sender = captured.senderTitle,
                    message = captured.messageText,
                    awayNote = settings.awayReplyNote,
                )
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
    ): String? {
        val backendClient = RenderBackendClient(settingsStore)
        val extraNote = awayNote.trim().takeIf { it.isNotBlank() }?.let {
            "\nOwner's away note: \"$it\"."
        }.orEmpty()
        val prompt = buildString {
            append("You are Dolphin AI replying automatically on behalf of Delphine while she is away from her phone.\n")
            append("App: $appLabel | Sender: $sender\n")
            append("Incoming message: \"$message\"$extraNote\n")
            append("Write ONLY a polite, warm, natural 1-sentence reply (max 28 words) in the SAME language as the incoming message (default to Kirundi if unclear). Do not include quotes or prefixes.")
        }
        return runCatching {
            val payload = JSONObject().apply {
                put("prompt", prompt)
                put("model", settingsStore.current().defaultAiModelId)
            }
            val raw = backendClient.postJson(RenderBackendClient.CHAT_ENDPOINT, payload, readTimeoutMs = 20_000)
            RenderBackendClient.extractTextFromResponse(raw).trim().trim('"').take(220)
        }.onFailure { err ->
            Log.w(TAG, "Auto-reply AI request failed", err)
        }.getOrNull()?.takeIf { it.isNotBlank() }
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
