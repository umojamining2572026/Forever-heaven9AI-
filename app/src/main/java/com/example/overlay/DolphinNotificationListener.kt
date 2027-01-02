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
import java.lang.ref.WeakReference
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
    private var lastServiceReviveMs = 0L
    private var lastCallMapKey = ""
    private var lastCallMapMs = 0L

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeInstanceRef = WeakReference(this)
        DolphinNotificationStore.hydrate(this)
        DolphinNotificationStore.setListenerConnected(true)
        Log.i(TAG, "NotificationListener connected — scanning active inbox")
        DolphinAlwaysOnHelper.scheduleWatchdog(this)
        DolphinAlwaysOnHelper.ensureRunning(this)
        // Scan already-waiting unread notifications right after rebind/start so no contact is missed
        serviceScope.launch {
            delay(500L)
            scanActiveNotificationsInternal()
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (activeInstanceRef?.get() === this) {
            activeInstanceRef = null
        }
        DolphinNotificationStore.setListenerConnected(false)
        Log.w(TAG, "NotificationListener disconnected — requesting rebind")
        runCatching {
            requestRebind(ComponentName(this, DolphinNotificationListener::class.java))
        }
        DolphinAlwaysOnHelper.scheduleWatchdog(this, 15_000L)
    }

    override fun onRebind(intent: android.content.Intent?) {
        super.onRebind(intent)
        activeInstanceRef = WeakReference(this)
        DolphinNotificationStore.hydrate(this)
        DolphinNotificationStore.setListenerConnected(true)
        Log.i(TAG, "NotificationListener rebound")
    }

    override fun onDestroy() {
        if (activeInstanceRef?.get() === this) {
            activeInstanceRef = null
            DolphinNotificationStore.setListenerConnected(false)
        }
        if (
            DolphinPermissionsHelper.isNotificationListenerEnabled(this) &&
            !IntruderGuardStore.isEmergencyStopActive(this)
        ) {
            runCatching {
                requestRebind(ComponentName(this, DolphinNotificationListener::class.java))
            }
            DolphinAlwaysOnHelper.scheduleWatchdog(this, 10_000L)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun scanActiveNotificationsInternal(captureNonReplyable: Boolean = false): Int {
        val pm = getSystemService(PowerManager::class.java)
        val scanWake = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DolphinAI:ActiveInboxScan")?.apply {
                setReferenceCounted(false)
                acquire(12_000L)
            }
        }.getOrNull()
        return try {
            val list = runCatching { activeNotifications?.toList().orEmpty() }.getOrDefault(emptyList())
            var processed = 0
            list.sortedBy { it.postTime }.forEach { sbn ->
                if (handleStatusBarNotification(sbn, fromActiveScan = true, captureNonReplyable = captureNonReplyable)) {
                    processed += 1
                }
            }
            Log.i(TAG, "Active notification scan checked ${list.size} items (captureNonReplyable=$captureNonReplyable), queued/handled $processed")
            processed
        } finally {
            runCatching { if (scanWake?.isHeld == true) scanWake.release() }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        sbn ?: return
        // Ensure instance reference & live status stay synced even if OS skipped onListenerConnected().
        if (activeInstanceRef?.get() !== this) {
            activeInstanceRef = WeakReference(this)
            DolphinNotificationStore.setListenerConnected(true)
        }
        runCatching {
            handleStatusBarNotification(sbn, fromActiveScan = false)
        }.onFailure { err ->
            Log.w(TAG, "Ignored malformed notification from ${sbn.packageName}: ${err.message}")
        }
    }

    private fun handleStatusBarNotification(
        sbn: StatusBarNotification,
        fromActiveScan: Boolean,
        captureNonReplyable: Boolean = false,
    ): Boolean {
        val nowCheck = System.currentTimeMillis()
        DolphinNotificationStore.hydrate(this)
        val isScreenInteractive = runCatching {
            getSystemService(PowerManager::class.java)?.isInteractive == true
        }.getOrDefault(true)
        if (!DolphinNotificationStore.overlayRunning.value && nowCheck - lastServiceReviveMs > 120_000L) {
            lastServiceReviveMs = nowCheck
            if (isScreenInteractive) {
                DolphinAlwaysOnHelper.ensureRunning(this)
            } else {
                // Avoid triggering Android 12-16 background FGS blocks when screen is off
                DolphinAlwaysOnHelper.scheduleWatchdog(this, 60_000L)
            }
        }
        val notification = sbn.notification ?: return false
        val pkg = sbn.packageName.orEmpty()
        if (pkg.isBlank() || pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return false

        val extras = notification.extras ?: return false
        val extracted = extractLatestMessage(extras)
        val selfDisplayName = extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim().orEmpty()
        val title = extracted.title.ifBlank {
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        }
        val text = extracted.text.ifBlank {
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    ?.lastOrNull { !it.isNullOrBlank() }?.toString()?.trim()
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        }

        // Detect incoming WhatsApp voice/video calls BEFORE FLAG_ONGOING_EVENT check
        if (!fromActiveScan && WhatsAppCallLocationHelper.isWhatsAppCallNotification(pkg, notification.category, title, text)) {
            val caller = title.ifBlank { "WhatsApp" }
            val key = "${pkg}_${caller.lowercase(Locale.ROOT)}"
            if (
                WhatsAppCallLocationHelper.isEnabled(this) &&
                DolphinPermissionsHelper.canDrawOverlays(this) &&
                !(key == lastCallMapKey && nowCheck - lastCallMapMs < 20_000L)
            ) {
                lastCallMapKey = key
                lastCallMapMs = nowCheck
                val isVideo = WhatsAppCallLocationHelper.isVideoCall(title, text)
                val appLabel = if (pkg.equals("com.whatsapp.w4b", ignoreCase = true)) "WhatsApp Business" else "WhatsApp"
                serviceScope.launch {
                    val point = WhatsAppCallLocationHelper.resolveCallMapLocation(this@DolphinNotificationListener, caller)
                    DolphinOverlayService.showIncomingCallMapPopup(
                        context = this@DolphinNotificationListener,
                        callerName = caller,
                        appLabel = appLabel,
                        packageName = pkg,
                        isVideo = isVideo,
                        point = point,
                    )
                }
            }
            return true
        }

        // Skip ongoing/service notifications (e.g. "WhatsApp Web is currently active")
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return false

        if (title.isBlank() && text.isBlank()) return false

        // Remember real GPS coordinates or Google Maps links sent via WhatsApp message
        if (WhatsAppCallLocationHelper.isWhatsAppPackage(pkg) && text.isNotBlank()) {
            WhatsAppCallLocationHelper.tryExtractAndSaveSharedLocation(this, title.ifBlank { "WhatsApp" }, text)
        }

        // Extract reply handle from this notification, sibling active notifications, or cached contact handle
        val directHandle = extractReplyAction(notification)
        val tentativeTitle = title.ifBlank { pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() } }
        val siblingHandle = if (directHandle == null) findSiblingReplyAction(sbn, tentativeTitle) else null
        // Ignore pure grouped summary headers that have no real reply action anywhere in their group
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0 && directHandle == null && siblingHandle == null) return false

        if (isNoisySystemMessage(text)) return false
        if (extracted.isOwnerSent || isSelfSentEcho(title, text, extracted.msgSender, selfDisplayName)) return false

        val appKey = classifySocialAppKey(pkg)
        val senderName = tentativeTitle
        if (DolphinNotificationStore.wasRecentlySentByUs(appKey, senderName, text)) {
            Log.d(TAG, "Skipping echo of our own reply for $senderName on $appKey")
            return false
        }

        val replyHandle = directHandle
            ?: siblingHandle
            ?: DolphinNotificationStore.getCachedReplyHandle(pkg, senderName)

        // When scanning existing active notifications, skip non-replyable items unless capturing for the all-social reconnect briefing
        val isSocialPkg = classifySocialAppKey(pkg) != "other" || MESSAGING_PACKAGES.any { pkg.contains(it, ignoreCase = true) }
        if (fromActiveScan && replyHandle == null && !(captureNonReplyable && isSocialPkg)) return false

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

        val combined = "$senderName $text".lowercase(Locale.ROOT)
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

        // If fromActiveScan, avoid re-auto-replying to already-handled items unless merely refreshing the inbox briefing
        if (fromActiveScan && !captureNonReplyable) {
            val alreadyHandled = DolphinNotificationStore.notifications.value.any {
                it.packageName == pkg &&
                    it.senderTitle.equals(senderName, ignoreCase = true) &&
                    it.messageText.equals(text.take(260), ignoreCase = true) &&
                    (it.wasAutoReplied || it.handled)
            }
            if (alreadyHandled) return false
        }

        val captured = CapturedNotification(
            id = "ntf_${UUID.randomUUID().toString().take(10)}",
            packageName = pkg,
            appLabel = appLabel,
            appKey = appKey,
            senderTitle = senderName,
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
        // Allow all configured social apps plus any other messaging app that provides a real reply button.
        // If user accidentally cleared allowedSocialApps completely, treat core apps as disabled and warn clearly.
        val appAllowed = appKey !in CORE_SOCIAL_APPS || settings.allowedSocialApps.contains(appKey)
        val emergencyStopped = IntruderGuardStore.isEmergencyStopActive(this)

        if (isMessagingApp || replyHandle != null) {
            DolphinNotificationStore.setLastIncomingSummary(
                "$appLabel · ${captured.senderTitle}: \"${captured.messageText.take(60)}\" (${if (replyHandle != null) "RemoteInput OK" else "Nta RemoteInput"})"
            )
        }

        Log.i(
            TAG,
            "Incoming app=$appKey($pkg) sender=${captured.senderTitle} autoReply=${settings.autoReplyWhileAwayEnabled} allowed=$appAllowed hasHandle=${replyHandle != null} scan=$fromActiveScan emergencyStop=$emergencyStopped"
        )

        when {
            emergencyStopped -> {
                val msg = "Yahagaze: Emergency Stop iracanye"
                DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, msg)
                DolphinNotificationStore.setAutoReplyDiagnostic(msg)
            }
            !settings.autoReplyWhileAwayEnabled -> {
                val msg = "Auto-reply irazimijwe muri Social"
                DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, msg)
                DolphinNotificationStore.setAutoReplyDiagnostic(msg)
            }
            !appAllowed -> {
                val msg = "$appLabel ntiremerewe muri Social (fyonda chip ya $appKey)"
                DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, msg)
                DolphinNotificationStore.setAutoReplyDiagnostic(msg)
            }
            replyHandle == null && isMessagingApp -> {
                val msg = "Notification ya $appLabel nta buto yo gusubiza ifise (reba Settings → Notifications → Preview/Reply)"
                DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, msg)
                DolphinNotificationStore.setAutoReplyDiagnostic(msg)
            }
        }

        val awayModeActive = com.example.data.BusinessStore.isAwayAutoRespondEnabled(this) && settings.autoReplyWhileAwayEnabled
        val isSensitiveReq = com.example.ai.AgentTaskRunner.isSensitiveCustomerRequest(text)

        if (isSensitiveReq) {
            val msg = "Igenzura: ${captured.senderTitle} yasabye igikorwa gikeneye kwemezwa n'umwami (refund/discount) — byarahagaritswe."
            DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, msg)
            DolphinNotificationStore.setAutoReplyDiagnostic(msg)
            if (!fromActiveScan && settings.proactiveOverlayEnabled && DolphinPermissionsHelper.canDrawOverlays(this)) {
                DolphinPermissionsHelper.showProactivePopup(
                    context = this,
                    message = "Escalation: ${captured.senderTitle} kuri $appLabel yasabye ibintu bisaba kwemezwa (refund/discount). Shyira ku mwami!",
                    actionLabel = "Fungura $appLabel",
                    targetPackage = captured.packageName,
                    notifId = captured.id,
                    notifSender = captured.senderTitle,
                    notifAppLabel = appLabel,
                )
            }
            return false
        }

        if (
            !emergencyStopped &&
            !captureNonReplyable &&
            awayModeActive &&
            appAllowed &&
            replyHandle != null &&
            text.isNotBlank()
        ) {
            // Suppress exact duplicate incoming notifications AND messages already auto-replied!
            if (DolphinNotificationStore.isSameIncomingAlreadyReplied(appKey, senderName, text)) {
                return false
            }
            if (!fromActiveScan && DolphinNotificationStore.isDuplicateIncoming(appKey, senderName, text)) {
                return false
            }
            if (DolphinNotificationStore.tryBeginAutoReply(appKey, captured.senderTitle, text)) {
                try {
                    launchAutoReplyJob(
                        captured = captured,
                        appLabel = appLabel,
                        appKey = appKey,
                        settingsStore = settingsStore,
                    )
                } catch (err: Throwable) {
                    DolphinNotificationStore.finishAutoReply(appKey, captured.senderTitle, succeeded = false)
                    DolphinNotificationStore.clearDuplicateIncoming(appKey, captured.senderTitle)
                    DolphinNotificationStore.setAutoReplyDiagnostic("Auto-reply launch error: ${err.javaClass.simpleName}")
                }
                return true
            } else {
                val waitMs = DolphinNotificationStore.remainingCooldownMs(appKey, captured.senderTitle)
                val inFlight = DolphinNotificationStore.isAutoReplyInFlight(appKey, captured.senderTitle)
                val msg = "Iri ku murongo wo gusubiza ${captured.senderTitle}..."
                DolphinNotificationStore.updateAutoReplyStatus(this, captured.id, msg)
                DolphinNotificationStore.setAutoReplyDiagnostic(msg)
                if (!inFlight && waitMs > 0L) {
                    scheduleFollowUpRetry(appKey, captured.senderTitle, settingsStore, waitMs + 250L)
                }
                return true
            }
        }

        if (fromActiveScan) return false

        val now = System.currentTimeMillis()
        if (
            isScreenInteractive &&
            settings.proactiveOverlayEnabled &&
            appAllowed &&
            (needsReply || isCommitment) &&
            DolphinPermissionsHelper.canDrawOverlays(this) &&
            now - lastAutoPopupMs > AUTO_POPUP_COOLDOWN_MS
        ) {
            lastAutoPopupMs = now
            val msg = if (needsReply) {
                "Delphine, ${captured.senderTitle} yakwandikiye kuri $appLabel: \"${captured.messageText.take(90)}\". Andika \"mubwire ...\" nmusubize!"
            } else {
                "Icirarane kuri $appLabel: ${captured.senderTitle} — \"${captured.messageText.take(90)}\"."
            }
            DolphinPermissionsHelper.showProactivePopup(
                context = this,
                message = msg,
                actionLabel = "Fungura $appLabel",
                targetPackage = captured.packageName,
                notifId = captured.id,
                notifSender = captured.senderTitle,
                notifAppLabel = appLabel,
            )
        }
        return needsReply
    }

    private fun scheduleFollowUpRetry(
        appKey: String,
        senderTitle: String,
        settingsStore: AppSettingsStore,
        delayMs: Long,
    ) {
        val pm = getSystemService(PowerManager::class.java)
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DolphinAI:AutoReplyRetryWake")?.apply {
                setReferenceCounted(false)
                acquire((delayMs + 5_000L).coerceAtMost(15_000L))
            }
        }.getOrNull()
        serviceScope.launch {
            try {
                delay(delayMs.coerceIn(350L, 4_000L))
                val latestPending = DolphinNotificationStore.notifications.value.firstOrNull {
                    it.appKey == appKey &&
                        it.senderTitle.equals(senderTitle, ignoreCase = true) &&
                        !it.wasAutoReplied &&
                        !DolphinNotificationStore.isSameIncomingAlreadyReplied(appKey, it.senderTitle, it.messageText) &&
                        DolphinNotificationStore.hasReplyHandle(it.id)
                }
                if (latestPending != null && DolphinNotificationStore.tryBeginAutoReply(appKey, latestPending.senderTitle, latestPending.messageText)) {
                    launchAutoReplyJob(
                        captured = latestPending,
                        appLabel = latestPending.appLabel,
                        appKey = latestPending.appKey,
                        settingsStore = settingsStore,
                    )
                }
            } finally {
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }
        }
    }

    private fun launchAutoReplyJob(
        captured: CapturedNotification,
        appLabel: String,
        appKey: String,
        settingsStore: AppSettingsStore,
    ) {
        val contactHistory = DolphinNotificationStore.getContactHistory(
            appKey = appKey,
            senderTitle = captured.senderTitle,
            excludeId = captured.id,
            maxTurns = 14,
            context = this,
        )
        // Acquire WakeLock IMMEDIATELY before coroutine launch so Doze cannot stall execution with screen off
        val pm = getSystemService(PowerManager::class.java)
        val wakeLock = runCatching {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DolphinAI:AutoReplyWake")?.apply {
                setReferenceCounted(false)
                acquire(35_000L)
            }
        }.getOrNull()
        serviceScope.launch {
            val settings = settingsStore.current()
            var sent = false
            var hasFollowUp = false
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
                    // If cached PendingIntent failed/expired, grab a fresh active notification handle for the same app/sender and retry once!
                    if (!sent) {
                        val freshHandle = findFreshActiveReplyHandle(captured.packageName, captured.senderTitle)
                        if (freshHandle != null) {
                            DolphinNotificationStore.record(this@DolphinNotificationListener, captured, freshHandle)
                            sent = DolphinNotificationStore.sendDirectReply(
                                context = this@DolphinNotificationListener,
                                notificationId = captured.id,
                                replyText = replyText,
                                autoReplied = true,
                            )
                        }
                    }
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
                        val interactiveNow = runCatching { pm?.isInteractive == true }.getOrDefault(false)
                        if (interactiveNow && settings.proactiveOverlayEnabled && DolphinPermissionsHelper.canDrawOverlays(this@DolphinNotificationListener)) {
                            DolphinPermissionsHelper.showProactivePopup(
                                context = this@DolphinNotificationListener,
                                message = "Nasubije ${captured.senderTitle} kuri $appLabel: \"$replyText\"\n(Andika \"mubwire ...\" ushaka kongera kumusubiza)",
                                actionLabel = "Fungura $appLabel",
                                targetPackage = captured.packageName,
                                notifId = captured.id,
                                notifSender = captured.senderTitle,
                                notifAppLabel = appLabel,
                            )
                        }
                    } else {
                        DolphinNotificationStore.updateAutoReplyStatus(
                            this@DolphinNotificationListener,
                            captured.id,
                            "PendingIntent yanze kohereza igisubizo muri $appLabel (subiza ubu canke fungura app)",
                        )
                    }
                }
            } finally {
                hasFollowUp = DolphinNotificationStore.finishAutoReply(appKey, captured.senderTitle, sent)
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }

            // Only reply to a genuinely DIFFERENT message that arrived from the same contact while replying.
            if (hasFollowUp) {
                delay(2_500L)
                val latestPending = DolphinNotificationStore.notifications.value.firstOrNull {
                    it.appKey == appKey &&
                        it.senderTitle.equals(captured.senderTitle, ignoreCase = true) &&
                        !it.wasAutoReplied &&
                        !it.messageText.equals(captured.messageText, ignoreCase = true) &&
                        !DolphinNotificationStore.isSameIncomingAlreadyReplied(appKey, it.senderTitle, it.messageText) &&
                        DolphinNotificationStore.hasReplyHandle(it.id)
                }
                if (latestPending != null && DolphinNotificationStore.tryBeginAutoReply(appKey, latestPending.senderTitle, latestPending.messageText)) {
                    launchAutoReplyJob(
                        captured = latestPending,
                        appLabel = latestPending.appLabel,
                        appKey = latestPending.appKey,
                        settingsStore = settingsStore,
                    )
                }
            }
        }
    }

    private fun findSiblingReplyAction(sbn: StatusBarNotification, senderTitle: String): ReplyActionHandle? {
        val active = runCatching { activeNotifications?.toList().orEmpty() }.getOrDefault(emptyList())
        val targetNorm = senderTitle.trim().lowercase(Locale.ROOT)
        val samePkg = active.filter { it.packageName == sbn.packageName && it.key != sbn.key }
        // 1. Prefer exact same sender title
        samePkg.firstOrNull { other ->
            val otherExtras = other.notification?.extras ?: return@firstOrNull false
            val otherTitle = extractLatestMessage(otherExtras).title
                .ifBlank { otherExtras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty() }
                .trim()
                .lowercase(Locale.ROOT)
            otherTitle == targetNorm && extractReplyAction(other.notification) != null
        }?.notification?.let { extractReplyAction(it) }?.let { return it }

        // 2. Fallback to exact same groupKey only when it's a single-sender notification
        if (!sbn.groupKey.isNullOrBlank()) {
            val grouped = samePkg.filter { it.groupKey == sbn.groupKey }
            if (grouped.size == 1) {
                grouped.first().notification?.let { extractReplyAction(it) }?.let { return it }
            }
        }
        return null
    }

    private data class ExtractedMessage(
        val title: String,
        val text: String,
        val msgSender: String = "",
        val isOwnerSent: Boolean = false,
    )

    /**
     * Reads Android MessagingStyle EXTRA_MESSAGES backwards so grouped/multi-message WhatsApp,
     * Messenger, Telegram, Instagram, and SMS notifications yield the REAL latest message
     * and properly flag self-sent echoes from the owner.
     */
    private fun extractLatestMessage(extras: Bundle): ExtractedMessage {
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val selfDisplay = extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim().orEmpty()
        @Suppress("DEPRECATION")
        val messagesParcel = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!messagesParcel.isNullOrEmpty()) {
            for (idx in messagesParcel.lastIndex downTo 0) {
                val msg = messagesParcel[idx] as? Bundle ?: continue
                val msgText = msg.getCharSequence("text")?.toString()?.trim().orEmpty()
                if (msgText.isBlank()) continue
                val msgSender = msg.getCharSequence("sender")?.toString()?.trim().orEmpty()
                    .ifBlank {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            @Suppress("DEPRECATION")
                            (msg.getParcelable<android.app.Person>("sender_person"))?.name?.toString()?.trim().orEmpty()
                        } else ""
                    }
                val lowSender = msgSender.lowercase(Locale.ROOT)
                val matchesSelf = selfDisplay.isNotBlank() && msgSender.equals(selfDisplay, ignoreCase = true)
                val isOwner = lowSender in OWNER_LABELS || matchesSelf
                val finalTitle = convTitle.ifBlank { msgSender }
                return ExtractedMessage(
                    title = finalTitle,
                    text = msgText,
                    msgSender = msgSender,
                    isOwnerSent = isOwner,
                )
            }
        }
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        return ExtractedMessage(title = title, text = text)
    }

    /**
     * Extracts real multi-turn conversation history from Android MessagingStyle notifications
     * (including messages previously sent by the owner) so auto-reply mirrors each contact's exact chat.
     */
    private fun extractConversationHistoryFromExtras(extras: Bundle, senderTitle: String): List<Pair<String, String>> {
        @Suppress("DEPRECATION")
        val messagesParcel = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return emptyList()
        val selfDisplay = extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)?.toString()?.trim().orEmpty()
        val turns = mutableListOf<Pair<String, String>>()
        for (raw in messagesParcel.takeLast(14)) {
            val msg = raw as? Bundle ?: continue
            val text = msg.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (text.isBlank()) continue
            val msgSender = msg.getCharSequence("sender")?.toString()?.trim().orEmpty()
                .ifBlank {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        @Suppress("DEPRECATION")
                        msg.getParcelable<android.app.Person>("sender_person")?.name?.toString()?.trim().orEmpty()
                    } else ""
                }
            val lowSender = msgSender.lowercase(Locale.ROOT)
            val isOwner = lowSender in OWNER_LABELS ||
                (selfDisplay.isNotBlank() && msgSender.equals(selfDisplay, ignoreCase = true))
            turns.add((if (isOwner) "model" else "user") to text.take(260))
        }
        return turns
    }

    private fun isSelfSentEcho(
        title: String,
        text: String,
        msgSender: String = "",
        selfDisplayName: String = "",
    ): Boolean {
        val lowTitle = title.lowercase(Locale.ROOT).trim()
        val lowText = text.lowercase(Locale.ROOT).trim()
        val lowSender = msgSender.lowercase(Locale.ROOT).trim()
        val lowSelf = selfDisplayName.lowercase(Locale.ROOT).trim()
        return lowSender in OWNER_LABELS ||
            (lowSelf.isNotBlank() && lowSender == lowSelf) ||
            (lowSender.isBlank() && lowTitle in OWNER_LABELS) ||
            lowText.startsWith("you:") ||
            lowText.startsWith("me:") ||
            lowText.startsWith("jewe:") ||
            lowText.startsWith("wewe:")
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
        val bizProfile = com.example.data.BusinessStore.getBusinessProfile(this)
        val bizContext = buildString {
            if (bizProfile.businessName.isNotBlank()) append("Business Name: ${bizProfile.businessName}\n")
            if (bizProfile.servicesSummary.isNotBlank()) append("Services offered: ${bizProfile.servicesSummary}\n")
            if (bizProfile.pricingFaq.isNotBlank()) append("Pricing & FAQ: ${bizProfile.pricingFaq}\n")
            if (bizProfile.workingHours.isNotBlank()) append("Working hours: ${bizProfile.workingHours}\n")
            if (bizProfile.tone.isNotBlank()) append("Communication tone: ${bizProfile.tone}\n")
            if (bizProfile.customAwayNote.isNotBlank()) append("Away note: ${bizProfile.customAwayNote}\n")
        }.trim()

        val memoryCtx = DolphinMemoryStore.buildContextPrompt(this, "$sender $message")
        val systemPrompt = buildString {
            append("You are replying directly on $appLabel messages AS Delphine herself (owner of this phone). NEVER say or hint that you are an AI, bot, assistant, or automated reply.\n")
            append("Contact: $sender.\n")
            append("STRICT STYLE & ACCURACY RULES:\n")
            append("- Write SHORT, warm, natural human texting: 1 short sentence (or 2 very short ones), strictly 4 to 20 words max.\n")
            append("- Sound like a real person chatting fast and naturally — never robotic, never formal, never a single dry word like 'Sawa', 'Ego', 'Ok', or 'Yes'.\n")
            append("- Reply in the EXACT SAME language $sender used (Kirundi, English, French, or Swahili; default to natural Kirundi if unclear). Keep spelling and grammar clean and accurate.\n")
            append("- Read the chat history carefully so your reply matches the exact topic and never repeats or contradicts earlier messages.\n")
            append("- ZERO GUESSING: NEVER invent prices, times, dates, locations, promises, names, or facts not present in the chat history, away note, or memory below.\n")
            append("- If you lack the exact info to answer accurately (price, exact time, location, decision, payment), politely say you will check and reply shortly.$extraNote\n")
            if (bizContext.isNotBlank()) {
                append("BUSINESS KNOWLEDGE & FAQ PROFILE:\n$bizContext\n")
            }
            if (memoryCtx.isNotBlank()) {
                append("Known context:\n").append(memoryCtx.take(550)).append("\n")
            }
            append("Output ONLY the ready-to-send message. No quotes, no markdown, no prefixes.")
        }
        val payload = JSONObject().apply {
            put("prompt", message)
            put("systemPrompt", systemPrompt)
            put("history", historyArray)
            put("isAutoReply", true)
            put("model", settingsStore.current().defaultAiModelId)
        }
        // Allow enough time + 1 quick transient retry for mobile radio waking from Doze with screen off
        for (attempt in 0..1) {
            try {
                val raw = backendClient.postJson(
                    endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                    payload = payload,
                    readTimeoutMs = if (attempt == 0) 14_000 else 12_000,
                )
                val extracted = RenderBackendClient.extractTextFromResponse(raw).trim().trim('"').take(260)
                val cleaned = trimToConciseHumanReply(ChatIntentDetector.sanitizeHumanReply(extracted))
                return if (cleaned.isBlank() || cleaned.equals("Vyakozwe.", ignoreCase = true) || cleaned.split(Regex("""\s+""")).size < 2) {
                    null
                } else {
                    cleaned
                }
            } catch (_: BackendNotConfiguredException) {
                return null
            } catch (err: Exception) {
                if (attempt == 0) {
                    delay(800L)
                } else {
                    Log.w(TAG, "Auto-reply backend call failed after retry; using short human fallback", err)
                }
            }
        }
        return null
    }

    /**
     * Context-aware short human fallback used only when Render backend is unreachable,
     * so contacts ALWAYS receive a brief, natural, accurate human reply (never guessing facts).
     */
    private fun buildHumanFallbackReply(
        incomingText: String,
        awayNote: String,
        preferredLang: String,
    ): String = buildConciseHumanFallback(incomingText, awayNote, preferredLang)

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

    private fun findFreshActiveReplyHandle(targetPkg: String, senderTitle: String): ReplyActionHandle? {
        val active = runCatching { activeNotifications?.toList().orEmpty() }.getOrDefault(emptyList())
        val targetNorm = senderTitle.trim().lowercase(Locale.ROOT)
        val samePkg = active.filter { it.packageName == targetPkg }
        samePkg.sortedByDescending { it.postTime }.firstOrNull { other ->
            val otherExtras = other.notification?.extras ?: return@firstOrNull false
            val otherTitle = extractLatestMessage(otherExtras).title
                .ifBlank { otherExtras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty() }
                .trim()
                .lowercase(Locale.ROOT)
            otherTitle == targetNorm && extractReplyAction(other.notification) != null
        }?.notification?.let { extractReplyAction(it) }?.let { return it }
        return null
    }

    private fun classifySocialAppKey(pkg: String): String {
        val lower = pkg.lowercase(Locale.ROOT)
        return when {
            "whatsapp" in lower -> "whatsapp"
            "orca" in lower || "messenger" in lower || "mlite" in lower -> "messenger"
            "facebook" in lower -> "facebook"
            "instagram" in lower -> "instagram"
            "telegram" in lower -> "telegram"
            "imo" in lower -> "imo"
            "musically" in lower || "tiktok" in lower -> "tiktok"
            "viber" in lower -> "viber"
            "snapchat" in lower -> "snapchat"
            "twitter" in lower || "x.android" in lower -> "twitter"
            "signal" in lower -> "signal"
            "linkedin" in lower -> "linkedin"
            "google.android.gm" in lower || "outlook" in lower || "email" in lower || "mail" in lower -> "email"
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
            lower.startsWith("backing up") ||
            lower == "missed voice call" ||
            Regex("""^\d+\s+new\s+messages?$""").matches(lower)
    }

    companion object {
        private const val TAG = "DolphinNotifListener"
        private const val AUTO_POPUP_COOLDOWN_MS = 45_000L
        @Volatile
        private var activeInstanceRef: WeakReference<DolphinNotificationListener>? = null

        private val CORE_SOCIAL_APPS = setOf("whatsapp", "messenger", "facebook", "instagram", "sms", "telegram")
        // Do NOT include owner's personal name here — contacts named Delphine must still receive replies!
        private val OWNER_LABELS = setOf("you", "me", "wewe", "jewe", "moi")

        private val MESSAGING_PACKAGES = listOf(
            "whatsapp",
            "orca",
            "mlite",
            "messaging",
            "mms",
            "telegram",
            "instagram",
            "facebook.katana",
            "facebook.lite",
            "musically", // TikTok
            "viber",
            "snapchat",
            "twitter",
            "linkedin",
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

        fun isConnected(): Boolean = activeInstanceRef?.get() != null

        internal fun trimToConciseHumanReply(raw: String, maxWords: Int = 26): String {
            val normalized = raw
                .replace(Regex("""[*_`#]+"""), "")
                .replace(Regex("""^\s*[-•]\s+"""), "")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trim('"', '\'')
            if (normalized.isBlank()) return ""

            // Deduplicate repeated identical sentences (e.g. "Amahoro! Amahoro!" -> "Amahoro!")
            val rawSentences = Regex("""[^.!?]+[.!?]*""").findAll(normalized)
                .map { it.value.trim() }
                .filter { it.isNotBlank() }
                .toList()
            val dedupedSentences = mutableListOf<String>()
            val seenNorm = mutableSetOf<String>()
            for (s in rawSentences) {
                val key = s.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
                if (key.isNotBlank() && seenNorm.add(key)) {
                    dedupedSentences.add(s)
                }
            }
            val cleaned = if (dedupedSentences.isNotEmpty()) dedupedSentences.joinToString(" ") else normalized
            val words = cleaned.split(" ")
            if (words.size <= maxWords) return cleaned

            // Prefer stopping cleanly at the end of the 1st or 2nd complete sentence within maxWords.
            val sentenceMatches = Regex("""[^.!?]+[.!?]+""").findAll(cleaned).map { it.value.trim() }.toList()
            if (sentenceMatches.isNotEmpty()) {
                val acc = StringBuilder()
                for (sentence in sentenceMatches) {
                    val candidate = if (acc.isEmpty()) sentence else "$acc $sentence"
                    if (candidate.split(" ").size <= maxWords) {
                        if (acc.isNotEmpty()) acc.append(' ')
                        acc.append(sentence)
                    } else {
                        break
                    }
                    if (sentenceMatches.indexOf(sentence) >= 1) break
                }
                if (acc.isNotEmpty()) return acc.toString().trim()
            }
            return words.take(maxWords).joinToString(" ").trimEnd(',', ';', ':', '-') + "."
        }

        internal fun buildConciseHumanFallback(
            incomingText: String,
            awayNote: String,
            preferredLang: String,
        ): String {
            val custom = awayNote.trim()
            if (custom.split(Regex("""\s+""")).size >= 4) return trimToConciseHumanReply(custom, maxWords = 24)

            val low = incomingText.lowercase(Locale.ROOT)
            val isGreeting = Regex("""\b(mwaramutse|bwakeye|mwiriwe|amahoro|amakuru|bite|umeze|hi|hello|hey|habari|mambo|bonjour|salut|bonsoir)\b""")
                .containsMatchIn(low)
            val isWhere = Regex("""\b(hehe|uri hehe|where are you|ou es-tu|où es-tu|uko wapi)\b""").containsMatchIn(low)
            val isThanks = Regex("""\b(murakoze|urakoze|thanks|thank you|merci|asante)\b""").containsMatchIn(low)
            val isQuestion = low.contains("?") ||
                Regex("""\b(hehe|ryari|kuki|angahe|gute|where|when|how much|price|pourquoi|combien|wapi|lini|ngapi)\b""")
                    .containsMatchIn(low)
            val looksKirundi = Regex("""\b(mwaramutse|bwakeye|mwiriwe|amahoro|amakuru|bite|umeze|murakoze|urakoze|hehe|ryari|kuki|angahe|ngomba|ndaba|ndashaka|canke|kandi|gute|ubutumwa)\b""")
                .containsMatchIn(low)
            val looksSwahili = Regex("""\b(habari|mambo|vipi|karibu|nisaidie|asante|wapi|lini|ngapi|sawa|salama)\b""").containsMatchIn(low)
            val looksFrench = Regex("""\b(bonjour|salut|bonsoir|merci|comment|ca va|ça va|où|ou es|quand|combien|appel|oui|non)\b""").containsMatchIn(low)
            val looksEnglish = Regex("""\b(hi|hello|hey|how are you|please|thanks|thank you|where|when|call|okay|price|need|help)\b""").containsMatchIn(low)

            return when {
                !looksKirundi && looksEnglish -> when {
                    isWhere -> "Stepped away briefly, I'll let you know soon."
                    isThanks -> "You're welcome! Let me know if you need anything."
                    isGreeting -> "Hey! I'm doing good, thanks. How are you?"
                    isQuestion -> "Let me check quickly and reply accurately in a bit."
                    else -> "Got your message! I'll reply properly in a moment."
                }
                !looksKirundi && looksSwahili -> when {
                    isWhere -> "Niko na shughuli kidogo, nitakwambia hivi karibuni."
                    isThanks -> "Asante sana! Kama kuna kingine niambie tu."
                    isGreeting -> "Habari! Niko salama, asante. Vipi wewe?"
                    isQuestion -> "Naliangalia kisha nikujibu vizuri hivi punde."
                    else -> "Nimepata ujumbe wako! Nitakujibu vizuri hivi punde."
                }
                !looksKirundi && looksFrench -> when {
                    isWhere -> "Je suis un peu occupé, je te dis ça vite."
                    isThanks -> "Avec plaisir ! Dis-moi si tu as besoin d'autre chose."
                    isGreeting -> "Salut ! Je vais bien, merci. Et toi ?"
                    isQuestion -> "Je vérifie et je te réponds vite."
                    else -> "Bien reçu ! Je te réponds dans un instant."
                }
                !looksKirundi && preferredLang.equals("en", ignoreCase = true) ->
                    "Got your message! I'll reply properly in a moment."
                !looksKirundi && preferredLang.equals("fr", ignoreCase = true) ->
                    "Bien reçu ! Je te réponds dans un instant."
                !looksKirundi && preferredLang.equals("sw", ignoreCase = true) ->
                    "Nimepata ujumbe wako! Nitakujibu vizuri hivi punde."
                else -> when {
                    isWhere -> "Ndahuze gato ubu, ndakubwira neza vuba."
                    isThanks -> "Ntaco, urakoze nawe! Niwagira ikindi umbwire."
                    isGreeting -> "Amahoro! Ndi neza, urakoze. Weho umeze gute?"
                    isQuestion -> "Ndaba akanya gato ndabisuzume, ndakwishura neza vuba."
                    else -> "Mbonye ubutumwa bwawe! Ndakwishura neza vuba."
                }
            }
        }

        /**
         * Immediately scans all active notifications so any waiting contacts get auto-replied right now.
         * Returns the number of items processed/queued, or -1 if Notification Access listener isn't connected.
         */
        fun triggerActiveInboxScan(captureNonReplyable: Boolean = false): Int {
            val instance = activeInstanceRef?.get() ?: return -1
            return instance.scanActiveNotificationsInternal(captureNonReplyable = captureNonReplyable)
        }

        fun requestListenerRebind(context: android.content.Context): Boolean {
            val appContext = context.applicationContext
            if (!DolphinPermissionsHelper.isNotificationListenerEnabled(appContext)) return false
            val component = ComponentName(appContext, DolphinNotificationListener::class.java)
            return runCatching {
                requestRebind(component)
                true
            }.onFailure { err ->
                Log.w(TAG, "requestRebind failed: ${err.message}")
            }.getOrDefault(false)
        }
    }
}
