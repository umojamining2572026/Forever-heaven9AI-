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

    override fun onDestroy() {
        if (activeInstanceRef?.get() === this) {
            activeInstanceRef = null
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

        if (
            !emergencyStopped &&
            !captureNonReplyable &&
            settings.autoReplyWhileAwayEnabled &&
            appAllowed &&
            replyHandle != null &&
            text.isNotBlank()
        ) {
            // Suppress exact duplicate incoming notifications only for messages actively eligible for auto-reply
            if (!fromActiveScan && DolphinNotificationStore.isDuplicateIncoming(appKey, senderName, text)) {
                return false
            }
            if (DolphinNotificationStore.tryBeginAutoReply(appKey, captured.senderTitle)) {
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
                "Delphine, ${captured.senderTitle} yakwandikiye kuri $appLabel: \"${captured.messageText.take(90)}\". Ushaka ko ngufasha kwishura?"
            } else {
                "Icirarane kuri $appLabel: ${captured.senderTitle} — \"${captured.messageText.take(90)}\"."
            }
            DolphinPermissionsHelper.showProactivePopup(this, msg)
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
                        DolphinNotificationStore.hasReplyHandle(it.id)
                }
                if (latestPending != null && DolphinNotificationStore.tryBeginAutoReply(appKey, latestPending.senderTitle)) {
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
                                this@DolphinNotificationListener,
                                "Nasubije ${captured.senderTitle} kuri $appLabel: \"$replyText\"",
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

            // If another message arrived from the same contact while replying, process it too!
            if (hasFollowUp) {
                delay(1_200L)
                val latestPending = DolphinNotificationStore.notifications.value.firstOrNull {
                    it.appKey == appKey &&
                        it.senderTitle.equals(captured.senderTitle, ignoreCase = true) &&
                        !it.wasAutoReplied &&
                        DolphinNotificationStore.hasReplyHandle(it.id)
                }
                if (latestPending != null && DolphinNotificationStore.tryBeginAutoReply(appKey, latestPending.senderTitle)) {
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
        val memoryCtx = DolphinMemoryStore.buildContextPrompt(this, "$sender $message")
        val systemPrompt = buildString {
            append("You are replying directly on WhatsApp/social messages AS Delphine herself (the owner of this phone). NEVER reveal, hint, or say that you are an AI, assistant, bot, program, automated reply, or language model.\n")
            append("App: $appLabel | Contact: $sender.\n")
            append("HUMAN CONVERSATION STYLE (CRITICAL):\n")
            append("- NEVER reply with a single word like 'Sawa', 'Ego', 'Ok', 'Yes', 'Merci', or 'Vyakozwe'.\n")
            append("- Talk naturally like a real human having an ongoing, warm conversation with $sender.\n")
            append("- Read the full conversation history below, understand what $sender just said or asked, respond directly to it, and keep the conversation flowing naturally (acknowledge what they said, answer thoughtfully, and ask a gentle follow-up question when natural).\n")
            append("- Write 2 to 3 natural, friendly sentences (around 15 to 75 words) in the SAME language $sender uses (default to natural Kirundi if unclear).$extraNote\n")
            if (memoryCtx.isNotBlank()) {
                append(memoryCtx.take(650)).append("\n")
            }
            append("Write ONLY the ready-to-send WhatsApp message. No quotes, no labels, no AI disclaimers.")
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
                val extracted = RenderBackendClient.extractTextFromResponse(raw).trim().trim('"').take(500)
                val cleaned = ChatIntentDetector.sanitizeHumanReply(extracted)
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
                    Log.w(TAG, "Auto-reply backend call failed after retry; using natural conversational fallback", err)
                }
            }
        }
        return null
    }

    /**
     * Context-aware conversational human fallback used only when Render backend is unreachable,
     * so contacts ALWAYS receive a natural multi-word human reply (never a lone word or AI mention).
     */
    private fun buildHumanFallbackReply(
        incomingText: String,
        awayNote: String,
        preferredLang: String,
    ): String {
        val custom = awayNote.trim()
        if (custom.split(Regex("""\s+""")).size >= 4) return custom

        val low = incomingText.lowercase(Locale.ROOT)
        val isGreeting = listOf("mwaramutse", "bwakeye", "mwiriwe", "amakuru", "bite", "hi", "hello", "hey", "habari", "mambo", "bonjour", "salut")
            .any { low.contains(it) }
        val isQuestion = low.contains("?") ||
            listOf("hehe", "ryari", "kuki", "angahe", "umeze gute", "where", "when", "how much", "price", "pourquoi", "ou es", "combien", "wapi", "lini", "ngapi")
                .any { low.contains(it) }
        val isWhere = listOf("hehe", "uri hehe", "where are you", "ou es-tu", "où es-tu", "uko wapi").any { low.contains(it) }
        val isThanks = listOf("murakoze", "urakoze", "thanks", "thank you", "merci", "asante").any { low.contains(it) }
        val looksSwahili = listOf("habari", "mambo", "sawa", "vipi", "karibu", "nisaidie", "asante", "wapi").any { low.contains(it) }
        val looksEnglish = Regex("""\b(hi|hello|hey|how are you|please|thanks|where|when|call|ok|okay|price|need)\b""").containsMatchIn(low)
        val looksFrench = Regex("""\b(bonjour|salut|bonsoir|merci|comment|cv|ca va|où|quand|combien|appel)\b""").containsMatchIn(low)

        return when {
            looksEnglish -> when {
                isWhere -> "Hey! I'm a little busy right now and stepping around — let me know if it's urgent and I'll share my exact spot or call you right back."
                isThanks -> "You're very welcome! Let me know if there's anything else you need me to check for you."
                isGreeting -> "Hey! I'm doing well, thanks for checking in. How are things going on your side today?"
                isQuestion -> "Good question! Give me just a quick moment to check and I'll give you a full answer right away."
                else -> "Hey, I got your message! I'm tied up for just a few minutes, tell me a bit more and I'll reply properly right away."
            }
            looksSwahili -> when {
                isWhere -> "Habari! Niko na shughuli kidogo sasa hivi — niambie kama ni jambo la haraka nikushirikishe nilipo au nikupigie."
                isThanks -> "Asante sana nawe! Kama kuna kingine unachohitaji niambie tu."
                isGreeting -> "Habari! Niko salama kabisa, asante kwa kuuliza. Vipi hali yako huko?"
                isQuestion -> "Swali zuri sana! Nipe dakika chache tu niliangalie vizuri kisha nikujibu kikamilifu."
                else -> "Nimepata ujumbe wako! Niko na shughuli kidogo kwa muda mfupi, niambie zaidi nitakujibu vizuri hivi punde."
            }
            looksFrench -> when {
                isWhere -> "Salut ! Je suis un peu occupé pour le moment — dis-moi si c'est urgent et je te partage ma position ou je te rappelle tout de suite."
                isThanks -> "Avec grand plaisir ! Dis-moi s'il y a autre chose que je peux regarder pour toi."
                isGreeting -> "Salut ! Je vais bien, merci de prendre des nouvelles. Comment ça se passe de ton côté ?"
                isQuestion -> "Bonne question ! Laisse-moi juste un petit instant pour vérifier et je te réponds en détail."
                else -> "J'ai bien reçu ton message ! Je suis occupé quelques minutes, dis-moi en plus et je te réponds comme il faut juste après."
            }
            preferredLang.equals("en", ignoreCase = true) ->
                "Hey, I got your message! Give me a quick moment and I'll write you back properly — how are things on your side?"
            preferredLang.equals("sw", ignoreCase = true) ->
                "Nimepata ujumbe wako! Nipe dakika chache tu nikujibu vizuri — vipi hali yako huko?"
            else -> when {
                isWhere -> "Mwiriwe! Ndi muvy'akazi kanya gato, ariko mbwira nimba ari ivyihutirwa ndagusangire aho ndi canke nguterefone vuba."
                isThanks -> "Ntaco! Urakoze nawe kandi niwagira ikindi ukeneye ntutine kumbwira."
                isGreeting -> "Amahoro! Ndi neza cane, urakoze kumbaza. Weho amakuru yawe uyu musi ni gute?"
                isQuestion -> "Ikibazo ciza cane! Ndaba umwanya muto gato ndabisuzume neza hama ndaguhe inyishu yuzuye."
                else -> "Mbonye ubutumwa bwawe! Ndi muvy'akazi akanya gato, ariko nyigirira ico ukeneye cose ndakwishura neza vuba cane."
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
