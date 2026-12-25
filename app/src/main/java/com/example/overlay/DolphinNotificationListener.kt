package com.example.overlay

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.data.AppSettingsStore
import java.util.UUID

class DolphinNotificationListener : NotificationListenerService() {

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

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        sbn ?: return
        val pkg = sbn.packageName.orEmpty()
        if (pkg.isBlank() || pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        val appLabel = runCatching {
            val ai = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, 0)
            }
            packageManager.getApplicationLabel(ai).toString()
        }.getOrElse {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }

        val combined = "$title $text".lowercase()
        val isMessagingApp = MESSAGING_PACKAGES.any { pkg.contains(it, ignoreCase = true) }
        val needsReply = isMessagingApp ||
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
            senderTitle = title.ifBlank { appLabel },
            messageText = text.take(240),
            timestampMs = System.currentTimeMillis(),
            needsReply = needsReply,
            isCommitmentOrReminder = isCommitment,
        )
        DolphinNotificationStore.record(this, captured)

        val settings = AppSettingsStore(this).current()
        val now = System.currentTimeMillis()
        if (
            settings.proactiveOverlayEnabled &&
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

    companion object {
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
