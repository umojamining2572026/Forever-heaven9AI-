package com.example.overlay

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.AiImageGenerator
import com.example.ai.BackendNotConfiguredException
import com.example.ai.ChatIntentDetector
import com.example.ai.GeneratedImageAspect
import com.example.ai.NewsAndMediaClient
import com.example.ai.PhoneAiAgentExecutor
import com.example.ai.RenderBackendClient
import com.example.ai.SeenNewsHistoryStore
import com.example.audio.DolphinVoiceEngine
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettingsStore
import com.example.data.DolphinMemoryStore
import com.example.data.PhoneFavoritesStore
import com.example.music.PhoneMusicRepository
import com.example.music.YouTubeSearchClient
import com.example.music.YouTubeVideoItem
import com.example.social.SocialBackendClient
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

class DolphinOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private lateinit var settingsStore: AppSettingsStore
    private lateinit var backendClient: RenderBackendClient
    private lateinit var imageGenerator: AiImageGenerator
    private lateinit var newsClient: NewsAndMediaClient
    private lateinit var socialClient: SocialBackendClient

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallbackRegistered = false
    private var wasOffline = false
    private var wasOnWifi = false
    private var voiceEngine: DolphinVoiceEngine? = null

    // Two floating bubbles: Text ("AI") + Voice ("Mic")
    private var textBubbleView: View? = null
    private var voiceBubbleView: View? = null
    private var cardView: View? = null
    private var messageTextView: TextView? = null
    private var actionBtnView: Button? = null
    private var actionsContainerView: LinearLayout? = null
    private var replyInputView: EditText? = null
    private var sendBtnView: Button? = null
    private var expandBtnView: Button? = null
    private var callMapWindow: DolphinCallMapWindow? = null
    private var trailMapWindow: DolphinFloatingTrailMapWindow? = null
    private var youtubeWindow: DolphinFloatingYouTubeWindow? = null
    private var voiceWindow: DolphinFloatingVoiceWindow? = null

    private data class MiniCardAction(
        val label: String,
        val url: String = "",
        val targetPackage: String = "",
        val openSocialTab: Boolean = false,
        val openNotifSettings: Boolean = false,
        val openAccessibilitySettings: Boolean = false,
    )

    private var lastMessageText: String = "Mwaramutse! Ntegeka ico ushaka hano canke fyonda akadirisha k'ijwi."
    private var lastActionUrl: String = ""
    private var lastActionLabel: String = "Soma Inkuru"
    private var lastActions: List<MiniCardAction> = emptyList()
    private var cardExpanded: Boolean = false
    private val miniHistory = ArrayDeque<Pair<String, String>>()
    private var pendingUnlockPopupMessage: String? = null
    private var pendingUnlockActionUrl: String = ""
    private var pendingUnlockActionLabel: String = "Soma Inkuru"
    private var pendingUnlockActions: List<MiniCardAction> = emptyList()
    private var lastPopupNotifId: String = ""
    private var lastPopupNotifSender: String = ""
    private var lastPopupNotifAppLabel: String = ""
    private var lastPopupNotifPkg: String = ""
    private var screenReceiverRegistered = false
    private var stoppedByUser = false
    private var heartbeatStarted = false
    @Volatile
    private var autonomousLoopCancelRequested = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_USER_PRESENT -> {
                    // Phone just unlocked after PIN/biometric: restore floating bubbles + any pending briefing immediately!
                    rebindListenerIfNeeded()
                    if (Settings.canDrawOverlays(this@DolphinOverlayService) && settingsStore.current().proactiveOverlayEnabled) {
                        ensureBubbles()
                    }
                    val pending = pendingUnlockPopupMessage
                    if (!pending.isNullOrBlank()) {
                        lastMessageText = pending
                        lastActionUrl = pendingUnlockActionUrl
                        lastActionLabel = pendingUnlockActionLabel
                        lastActions = pendingUnlockActions
                        pendingUnlockPopupMessage = null
                        pendingUnlockActionUrl = ""
                        pendingUnlockActionLabel = "Soma Inkuru"
                        pendingUnlockActions = emptyList()
                        if (Settings.canDrawOverlays(this@DolphinOverlayService) && settingsStore.current().proactiveOverlayEnabled) {
                            showPopupCard()
                        }
                    } else {
                        runPhoneWakeSocialCheck(reason = "unlock", force = false)
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    rebindListenerIfNeeded()
                    DolphinAlwaysOnHelper.markAlive(applicationContext)
                }
                Intent.ACTION_SCREEN_OFF -> {
                    // Keep listener & service alive behind the lock screen and schedule Doze-safe watchdog
                    rebindListenerIfNeeded()
                    DolphinAlwaysOnHelper.markAlive(applicationContext)
                    DolphinAlwaysOnHelper.scheduleWatchdog(applicationContext, 3L * 60L * 1000L)
                }
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post { handleNetworkTransition(isOnlineNow = true, isWifiNow = isOnWifi()) }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val wifiNow = validated && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            mainHandler.post { handleNetworkTransition(isOnlineNow = validated, isWifiNow = wifiNow) }
        }

        override fun onLost(network: Network) {
            mainHandler.post {
                val online = hasActiveInternet()
                if (!online) wasOffline = true
                if (!isOnWifi()) wasOnWifi = false
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        settingsStore = AppSettingsStore(applicationContext)
        backendClient = RenderBackendClient(settingsStore)
        imageGenerator = AiImageGenerator(backendClient)
        newsClient = NewsAndMediaClient(backendClient)
        socialClient = SocialBackendClient(backendClient)
        connectivityManager = getSystemService(ConnectivityManager::class.java)
        wasOffline = !hasActiveInternet()
        wasOnWifi = isOnWifi()

        ensureNotificationChannels()
        startForegroundSafe()
        registerNetworkMonitor()
        registerScreenStateReceiver()
        initTtsSafe()
        DolphinNotificationStore.setOverlayRunning(true)
        DolphinAlwaysOnHelper.markAlive(this)
        DolphinAlwaysOnHelper.scheduleWatchdog(this)
        startHeartbeatLoop()
        runCatching { DolphinNotificationStore.hydrate(this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always ensure foreground state on every start/START_STICKY restart to prevent Android 8+ crashes
        startForegroundSafe()
        DolphinNotificationStore.setOverlayRunning(true)
        DolphinAlwaysOnHelper.markAlive(this)
        DolphinAlwaysOnHelper.scheduleWatchdog(this)
        rebindListenerIfNeeded()
        when (intent?.action) {
            ACTION_STOP -> {
                stoppedByUser = true
                DolphinAlwaysOnHelper.cancelWatchdog(this)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_KEEP_ALIVE -> {
                if (Settings.canDrawOverlays(this) && settingsStore.current().proactiveOverlayEnabled) {
                    ensureBubbles()
                }
                if (hasActiveInternet() && shouldSendOnlineGreeting()) {
                    postOnlineGreeting(reason = if (isOnWifi()) "wifi_startup" else "startup", includeWifiNews = isOnWifi())
                }
            }

            ACTION_WIFI_NEWS_NOW -> {
                if (Settings.canDrawOverlays(this)) {
                    ensureBubbles()
                }
                if (hasActiveInternet()) {
                    postOnlineGreeting(reason = "manual_test", includeWifiNews = true)
                } else {
                    val offlineMsg = "Nta Wi-Fi canke internet iriho ubu. Niwayifungura nzokwihutira kukubwira amakuru agezweho!"
                    postGreetingNotification("Dolphin AI · Wi-Fi", offlineMsg, "")
                    if (Settings.canDrawOverlays(this)) {
                        lastMessageText = offlineMsg
                        lastActionUrl = ""
                        lastActionLabel = ""
                        lastActions = emptyList()
                        showPopupCard()
                    }
                }
            }

            ACTION_WAKE_CHECK_SOCIAL -> {
                val reason = intent.getStringExtra(EXTRA_WAKE_REASON).orEmpty().ifBlank { "boot" }
                if (Settings.canDrawOverlays(this) && settingsStore.current().proactiveOverlayEnabled) {
                    ensureBubbles()
                }
                runPhoneWakeSocialCheck(reason = reason, force = (reason == "boot" || reason == "manual"))
            }

            ACTION_VOICE_STATE -> {
                val listening = intent.getBooleanExtra(EXTRA_VOICE_LISTENING, false)
                val transcript = intent.getStringExtra(EXTRA_VOICE_TEXT)?.trim().orEmpty()
                if (listening) {
                    // Interrupt any active speech immediately when the owner taps the Voice bubble.
                    voiceEngine?.stop()
                }
                if (Settings.canDrawOverlays(this)) {
                    ensureBubbles()
                    if (voiceWindow?.isShowing == true || listening) {
                        openOrUpdateVoiceWindow(
                            listening = listening,
                            statusText = if (listening) "Listening (En / Rn / Fr)..." else "Voice Agent Ready",
                            transcript = transcript.ifBlank { null },
                        )
                    }
                }
                setVoiceBubbleListening(listening)
            }

            ACTION_OPEN_VOICE_WINDOW -> {
                if (Settings.canDrawOverlays(this)) {
                    ensureBubbles()
                    openOrUpdateVoiceWindow(
                        listening = DolphinVoiceCommandActivity.isListeningNow,
                        statusText = "Dolphin Voice · En / Rn / Fr",
                        transcript = null,
                    )
                }
            }

            ACTION_EXECUTE_VOICE_COMMAND -> {
                val spoken = intent.getStringExtra(EXTRA_VOICE_TEXT)?.trim().orEmpty()
                setVoiceBubbleListening(false)
                if (Settings.canDrawOverlays(this)) {
                    ensureBubbles()
                }
                if (spoken.isNotBlank()) {
                    if (DolphinVoiceEngine.isVoiceCancellationCommand(spoken)) {
                        cancelAllOngoingAgentWork(spoken)
                    } else {
                        if (Settings.canDrawOverlays(this)) {
                            openOrUpdateVoiceWindow(
                                listening = false,
                                statusText = "Executing voice command...",
                                transcript = "Wewe: $spoken",
                            )
                        }
                        // Understand EVERYTHING spoken — commands, screen reading, OR natural conversation —
                        // show the reply cleanly and answer aloud.
                        val settings = AppSettingsStore(this).current()
                        val shouldSpeak = settings.speakCommandReplies
                        sendQuickReply(
                            rawPrompt = spoken,
                            speakResult = shouldSpeak,
                            silentVoice = !shouldSpeak,
                            forceSpeak = false,
                            showUserLine = true,
                        )
                    }
                }
            }

            ACTION_SECURITY_WARNING -> {
                val warnMsg = intent.getStringExtra(EXTRA_MESSAGE)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Ndabivuga kwa boss wanje ko wakoze kuri phone! Uri nde? Kubera iki uri gukora kuri iyi telefone?"
                lastMessageText = warnMsg
                lastActionUrl = ""
                if (Settings.canDrawOverlays(this)) {
                    ensureBubbles()
                    showPopupCard()
                }
                // Silent text-only security warning (no speaking voice)
            }

            ACTION_SHOW_CALL_MAP -> {
                if (Settings.canDrawOverlays(this)) {
                    val caller = intent.getStringExtra(EXTRA_CALLER_NAME).orEmpty().ifBlank { "WhatsApp" }
                    val appLabel = intent.getStringExtra(EXTRA_CALL_APP_LABEL).orEmpty().ifBlank { "WhatsApp" }
                    val pkg = intent.getStringExtra(EXTRA_CALL_PKG).orEmpty().ifBlank { "com.whatsapp" }
                    val isVideo = intent.getBooleanExtra(EXTRA_CALL_IS_VIDEO, false)
                    val lat = intent.getDoubleExtra(EXTRA_MAP_LAT, -3.3822)
                    val lng = intent.getDoubleExtra(EXTRA_MAP_LNG, 29.3644)
                    val zoom = intent.getIntExtra(EXTRA_MAP_ZOOM, 6)
                    val sourceLabel = intent.getStringExtra(EXTRA_MAP_SOURCE_LABEL).orEmpty()
                    val isApprox = intent.getBooleanExtra(EXTRA_MAP_IS_APPROX, true)
                    val isShared = intent.getBooleanExtra(EXTRA_MAP_IS_SHARED, false)
                    val win = callMapWindow ?: DolphinCallMapWindow(this, windowManager).also { callMapWindow = it }
                    win.show(
                        CallMapPopupPayload(
                            callerName = caller,
                            appLabel = appLabel,
                            packageName = pkg,
                            isVideo = isVideo,
                            point = GeoPointInfo(
                                latitude = lat,
                                longitude = lng,
                                zoom = zoom,
                                sourceLabel = sourceLabel,
                                isApproximate = isApprox,
                                isSharedPin = isShared,
                            ),
                        )
                    )
                }
            }

            ACTION_SHOW_TRAIL_MAP -> {
                if (Settings.canDrawOverlays(this)) {
                    val win = trailMapWindow ?: DolphinFloatingTrailMapWindow(this, windowManager).also { trailMapWindow = it }
                    win.show()
                }
            }

            ACTION_HIDE_TRAIL_MAP -> {
                trailMapWindow?.dismiss()
            }

            ACTION_SHOW_YOUTUBE_PLAYER -> {
                val query = intent.getStringExtra(EXTRA_YT_QUERY).orEmpty().trim()
                val presetId = intent.getStringExtra(EXTRA_YT_VIDEO_ID).orEmpty().trim()
                val presetTitle = intent.getStringExtra(EXTRA_YT_TITLE).orEmpty().trim()
                val presetChannel = intent.getStringExtra(EXTRA_YT_CHANNEL).orEmpty().trim()
                if (Settings.canDrawOverlays(this)) {
                    openYouTubeMiniPlayer(query, presetId, presetTitle, presetChannel)
                } else if (YouTubeSearchClient.isValidVideoId(presetId)) {
                    YouTubeSearchClient.openVideoOnYouTube(this, presetId)
                } else if (query.isNotBlank()) {
                    PhoneMusicRepository.openOnYouTube(this, query)
                }
            }

            ACTION_HIDE_YOUTUBE_PLAYER -> {
                youtubeWindow?.dismiss()
            }

            ACTION_SHOW_MESSAGE -> {
                val msg = intent.getStringExtra(EXTRA_MESSAGE)?.takeIf { it.isNotBlank() }
                if (msg != null) lastMessageText = msg
                val actionUrl = intent.getStringExtra(EXTRA_ACTION_URL).orEmpty().trim()
                val actionLabel = intent.getStringExtra(EXTRA_ACTION_LABEL).orEmpty().trim()
                val targetPkg = intent.getStringExtra(EXTRA_TARGET_PKG).orEmpty().trim()
                val openSocialTab = intent.getBooleanExtra(EXTRA_OPEN_SOCIAL_TAB, false)
                val openNotifSettings = intent.getBooleanExtra(EXTRA_OPEN_NOTIF_SETTINGS, false)
                val notifId = intent.getStringExtra(EXTRA_NOTIF_ID).orEmpty().trim()
                val notifSender = intent.getStringExtra(EXTRA_NOTIF_SENDER).orEmpty().trim()
                val notifAppLabel = intent.getStringExtra(EXTRA_NOTIF_APP_LABEL).orEmpty().trim()
                if (notifId.isNotBlank()) {
                    lastPopupNotifId = notifId
                    lastPopupNotifSender = notifSender
                    lastPopupNotifAppLabel = notifAppLabel
                    lastPopupNotifPkg = targetPkg
                }
                // Always replace (or clear!) prior action buttons so tapping never opens an old unrelated item.
                lastActionUrl = actionUrl
                lastActionLabel = actionLabel.ifBlank {
                    when {
                        actionUrl.isNotBlank() -> "Soma Inkuru"
                        targetPkg.isNotBlank() -> "Fungura App"
                        openNotifSettings -> "Emera Notification Access"
                        openSocialTab -> "Reba Social"
                        else -> ""
                    }
                }
                lastActions = if (actionUrl.isNotBlank() || targetPkg.isNotBlank() || openSocialTab || openNotifSettings) {
                    listOf(
                        MiniCardAction(
                            label = lastActionLabel,
                            url = actionUrl,
                            targetPackage = targetPkg,
                            openSocialTab = openSocialTab,
                            openNotifSettings = openNotifSettings,
                        )
                    )
                } else {
                    emptyList()
                }
                val autoExpand = intent.getBooleanExtra(EXTRA_EXPAND, true)
                if (Settings.canDrawOverlays(this)) {
                    ensureBubbles()
                    if (autoExpand) showPopupCard()
                }
            }

            else -> {
                if (Settings.canDrawOverlays(this)) {
                    ensureBubbles()
                    if (intent != null) showPopupCard()
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (stoppedByUser) return
        val settings = settingsStore.current()
        if (IntruderGuardStore.isEmergencyStopActive(this)) return
        if (!settings.proactiveOverlayEnabled && !settings.autoReplyWhileAwayEnabled) return

        // Schedule quick recovery via BroadcastReceiver watchdog (more reliable across Android 12-16)
        DolphinAlwaysOnHelper.scheduleWatchdog(applicationContext, 4_000L)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached (type=$fgsType) — rescheduling keep-alive watchdog")
        if (!stoppedByUser && !IntruderGuardStore.isEmergencyStopActive(applicationContext)) {
            DolphinAlwaysOnHelper.scheduleWatchdog(applicationContext, 5_000L)
        }
        stopSelf(startId)
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterNetworkMonitor()
        unregisterScreenStateReceiver()
        voiceEngine?.release()
        voiceEngine = null
        removeBubbles()
        removeCard()
        callMapWindow?.dismiss()
        callMapWindow = null
        trailMapWindow?.dismiss()
        youtubeWindow?.dismiss()
        voiceWindow?.dismiss()
        voiceWindow = null
        trailMapWindow = null
        DolphinNotificationStore.setOverlayRunning(false)
        if (!stoppedByUser && !IntruderGuardStore.isEmergencyStopActive(applicationContext)) {
            val settings = settingsStore.current()
            if (settings.proactiveOverlayEnabled || settings.autoReplyWhileAwayEnabled) {
                Log.w(TAG, "DolphinOverlayService destroyed unexpectedly — scheduling watchdog restart")
                DolphinAlwaysOnHelper.scheduleWatchdog(applicationContext, 4_000L)
            }
        }
        serviceScope.cancel()
    }

    private fun startHeartbeatLoop() {
        if (heartbeatStarted) return
        heartbeatStarted = true
        serviceScope.launch(Dispatchers.Default) {
            while (true) {
                kotlinx.coroutines.delay(2L * 60L * 1000L)
                if (stoppedByUser || IntruderGuardStore.isEmergencyStopActive(applicationContext)) break
                DolphinAlwaysOnHelper.markAlive(applicationContext)
                DolphinAlwaysOnHelper.scheduleWatchdog(applicationContext)
                rebindListenerIfNeeded()
                if (
                    settingsStore.current().autoReplyWhileAwayEnabled &&
                    DolphinNotificationStore.listenerConnected.value
                ) {
                    runCatching { DolphinNotificationListener.triggerActiveInboxScan(captureNonReplyable = false) }
                }
                if (!networkCallbackRegistered) {
                    mainHandler.post { registerNetworkMonitor() }
                }
            }
        }
    }

    private fun rebindListenerIfNeeded() {
        if (
            DolphinPermissionsHelper.isNotificationListenerEnabled(applicationContext) &&
            !DolphinNotificationListener.isConnected()
        ) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(applicationContext, DolphinNotificationListener::class.java)
                )
            }
        }
    }

    private fun initTtsSafe() {
        runCatching {
            voiceEngine = DolphinVoiceEngine(applicationContext)
        }
    }

    private fun speakShort(rawText: String, forceSpeak: Boolean = false) {
        val settings = settingsStore.current()
        if (!forceSpeak && !settings.speakCommandReplies) return
        val clean = rawText.take(420).trim()
        if (clean.isEmpty()) return
        voiceEngine?.speakWithSettings(
            rawText = clean,
            utteranceId = "dolphin_overlay_${System.currentTimeMillis()}",
            settings = settings,
            fallbackLanguage = settings.appLanguage,
        )
    }

    private fun hasActiveInternet(): Boolean = runCatching {
        val cm = connectivityManager ?: return@runCatching false
        val active = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    private fun isOnWifi(): Boolean = runCatching {
        val cm = connectivityManager ?: return@runCatching false
        val active = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)

    private fun registerNetworkMonitor() {
        if (networkCallbackRegistered) return
        val cm = connectivityManager ?: return
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, networkCallback)
            networkCallbackRegistered = true
        }.onFailure { err ->
            Log.w(TAG, "Failed to register network callback", err)
        }
    }

    private fun unregisterNetworkMonitor() {
        if (!networkCallbackRegistered) return
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
        networkCallbackRegistered = false
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenReceiverRegistered = true
        }.onFailure { err ->
            Log.w(TAG, "Failed to register screen state receiver", err)
        }
    }

    private fun unregisterScreenStateReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(screenStateReceiver) }
        screenReceiverRegistered = false
    }

    private fun isDeviceLocked(): Boolean =
        runCatching { getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true }.getOrDefault(false)

    private fun handleNetworkTransition(isOnlineNow: Boolean, isWifiNow: Boolean) {
        if (!isOnlineNow) {
            wasOffline = true
            wasOnWifi = false
            return
        }
        val cameOnline = wasOffline
        val justConnectedWifi = !wasOnWifi && isWifiNow
        wasOffline = false
        wasOnWifi = isWifiNow

        // Trigger proactive ALL-social briefing IMMEDIATELY whenever internet turns ON (Wi-Fi OR Mobile Data)!
        if ((cameOnline || justConnectedWifi) && shouldSendOnlineGreeting(forceOnReconnect = cameOnline)) {
            val includeNews = isWifiNow && settingsStore.current().autoWifiNewsBriefingEnabled
            postOnlineGreeting(
                reason = if (justConnectedWifi) "wifi_connect" else "network_reconnect",
                includeWifiNews = includeNews,
            )
        }
    }

    private fun shouldSendOnlineGreeting(forceOnReconnect: Boolean = false): Boolean {
        val prefs = getSharedPreferences(PREFS_GREETING, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_GREETING_MS, 0L)
        val now = System.currentTimeMillis()
        // Prevent duplicate/flicker spam: 2 min on network reconnect, 5 min on keep-alive.
        val minGapMs = if (forceOnReconnect) 2 * 60 * 1000L else GREETING_COOLDOWN_MS
        if (now - last < minGapMs) return false
        prefs.edit().putLong(KEY_LAST_GREETING_MS, now).apply()
        return true
    }

    private fun postOnlineGreeting(reason: String, includeWifiNews: Boolean = false) {
        Log.i(TAG, "Network connected ($reason, includeWifiNews=$includeWifiNews) — proactive greeting")
        if (IntruderGuardStore.isEmergencyStopActive(this)) return

        if (DolphinPermissionsHelper.isNotificationListenerEnabled(this)) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(this, DolphinNotificationListener::class.java)
                )
            }
        }
        runCatching { DolphinNotificationStore.hydrate(this) }
        // Refresh ALL waiting social notifications (including already-read/non-replyable Facebook & WhatsApp alerts)
        runCatching { DolphinNotificationListener.triggerActiveInboxScan(captureNonReplyable = true) }
        // Auto-identify any queued 5-second song clip captured while offline
        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                com.example.music.DolphinSongIdentifier.tryIdentifyPendingIfOnline(
                    context = applicationContext,
                    postNotification = true,
                )
            }
        }

        val settings = settingsStore.current()
        val lang = settings.appLanguage.lowercase(Locale.ROOT)
        val pendingCount = DolphinNotificationStore.notifications.value.count { it.needsReply && !it.handled }
        val allSocialBriefing = DolphinNotificationStore.buildAllSocialBriefing(
            context = this,
            maxPerApp = 3,
            maxTotal = 10,
        )
        val baseGreeting = when (lang) {
            "en" -> if (pendingCount > 0) {
                "Online! You have $pendingCount unreplied message(s). Here's everything on your social apps:"
            } else {
                "Online! Here's everything recent across your social apps:"
            }
            "fr" -> if (pendingCount > 0) {
                "En ligne ! $pendingCount message(s) en attente. Voici tout ce qui est sur vos réseaux :"
            } else {
                "En ligne ! Voici les dernières activités sur vos réseaux :"
            }
            "sw" -> if (pendingCount > 0) {
                "Mtandaoni! Una ujumbe $pendingCount ambao haujajibiwa. Haya ndiyo yote yaliyo kwenye mitandao yako:"
            } else {
                "Mtandaoni! Haya ndiyo yaliyopo kwenye mitandao yako:"
            }
            else -> if (pendingCount > 0) {
                "Wageze kuri rezo! Ufise ubutumwa ($pendingCount) butarisurwa. Dore vyose biri ku mbuga zawe (naho woba waragiyeko):"
            } else if (allSocialBriefing.isNotBlank()) {
                "Wageze kuri rezo! Dore vyose biri ku mbuga zawe (naho woba waragiyeko):"
            } else {
                "Mwaramutse! Nageze kuri rezo kandi niteguye kugufasha. Fyonda akadirisha k'ijwi canke k'ukwandika!"
            }
        }
        val favReminder = PhoneFavoritesStore.buildReminderMessage(this)
        val initialGreeting = buildString {
            append(baseGreeting)
            if (allSocialBriefing.isNotBlank()) {
                append("\n\n")
                append(allSocialBriefing)
            }
            if (favReminder != null) {
                append("\n\n")
                append(favReminder)
            }
        }

        val isManualRequest = reason == "manual_test"
        val hasNewSocialDigest = allSocialBriefing.isNotBlank() &&
            SeenNewsHistoryStore.shouldPostSocialDigest(this, allSocialBriefing, force = isManualRequest)

        // Only post the immediate social notification immediately if there is genuinely NEW social activity
        // (or the user tapped manually) — prevents repeating the same greeting every reconnect!
        if (hasNewSocialDigest) {
            val immediateTitle = if (pendingCount > 0) "Dolphin AI · Ku mbuga zawe ($pendingCount)" else "Dolphin AI · Ku mbuga zawe"
            val socialActions = listOf(MiniCardAction(label = "Reba Social", openSocialTab = true))
            postGreetingNotification(
                title = immediateTitle,
                message = initialGreeting,
                actionUrl = "",
                openSocialTab = true,
                actionLabel = "Reba Social",
            )
            if (isDeviceLocked()) {
                pendingUnlockPopupMessage = initialGreeting
                pendingUnlockActionUrl = ""
                pendingUnlockActionLabel = "Reba Social"
                pendingUnlockActions = socialActions
            } else if (Settings.canDrawOverlays(this) && settings.proactiveOverlayEnabled) {
                ensureBubbles()
                lastMessageText = initialGreeting
                lastActionUrl = ""
                lastActionLabel = "Reba Social"
                lastActions = socialActions
                showPopupCard()
            }
        }

        // Refresh after async inbox scan finishes AND fetch ONLY fresh, unseen, varied news stories in Kirundi!
        serviceScope.launch {
            kotlinx.coroutines.delay(900L)
            val refreshedBriefing = DolphinNotificationStore.buildAllSocialBriefing(
                context = this@DolphinOverlayService,
                maxPerApp = 3,
                maxTotal = 10,
            )
            val socialChanged = refreshedBriefing.isNotBlank() &&
                refreshedBriefing != allSocialBriefing &&
                SeenNewsHistoryStore.shouldPostSocialDigest(this@DolphinOverlayService, refreshedBriefing, force = false)

            var newsBlock = ""
            var actionUrl = ""
            var actionLabel = ""
            var newsActions: List<MiniCardAction> = emptyList()
            var freshArticleCount = 0
            if (includeWifiNews && settings.autoWifiNewsBriefingEnabled) {
                val seenKeys = SeenNewsHistoryStore.loadSeenKeys(this@DolphinOverlayService)
                // Always fetch and summarize automatic news briefings in Kirundi as requested by the owner.
                val newsLang = "rn"
                val newsQuery = SeenNewsHistoryStore.nextRotatedQuery(this@DolphinOverlayService, newsLang)
                val newsRes = runCatching {
                    newsClient.fetchNewsWithMedia(
                        query = newsQuery,
                        preferredLanguage = newsLang,
                        excludeArticleKeys = seenKeys,
                        maxArticles = 6,
                    )
                }.getOrNull()
                val freshArticles = newsRes?.media?.articles.orEmpty().take(5)
                if (freshArticles.isNotEmpty()) {
                    freshArticleCount = freshArticles.size
                    SeenNewsHistoryStore.markSeen(this@DolphinOverlayService, freshArticles)
                    val summaryText = newsRes?.summary?.trim().orEmpty()
                    val hasKirundiAiSummary = newsRes?.modelUsed?.contains("kirundi-ai") == true ||
                        (summaryText.isNotBlank() &&
                            !summaryText.startsWith("Amakuru agezweho avuye") &&
                            !summaryText.startsWith("Sinashoboye kuronka"))
                    newsBlock = if (hasKirundiAiSummary && summaryText.isNotBlank()) {
                        summaryText.take(900)
                    } else {
                        buildString {
                            appendLine("(AI ntirashobora gusobanura ubu — amakuru avuye ku binyamakuru:)")
                            freshArticles.forEachIndexed { idx, art ->
                                val src = if (art.source.isNotBlank()) " [${art.source}]" else ""
                                appendLine("${idx + 1}. ${art.title}$src")
                            }
                        }.trim()
                    }
                    newsActions = freshArticles
                        .filter { it.url.startsWith("https://") || it.url.startsWith("http://") }
                        .take(4)
                        .mapIndexed { idx, art ->
                            val shortSrc = if (art.source.isNotBlank()) "[${art.source}] " else ""
                            val shortTitle = art.title.substringBefore(" - ").trim().take(34)
                            MiniCardAction(
                                label = "${idx + 1}. Soma: $shortSrc$shortTitle",
                                url = art.url,
                            )
                        }
                    val firstAction = newsActions.firstOrNull()
                    if (firstAction != null) {
                        actionUrl = firstAction.url
                        actionLabel = firstAction.label
                    }
                }
            }

            // Never spam identical/already-shown news notifications!
            if (freshArticleCount == 0 && !socialChanged) {
                if (isManualRequest && includeWifiNews) {
                    val noFreshMsg = "Nta nkuru nshasha zidasubirwa zibonetse ubu — izigezweho wari wamaze kuzibona! Subira ugerageze mu kanya."
                    postGreetingNotification("Dolphin AI · Amakuru", noFreshMsg, "")
                    if (!isDeviceLocked() && Settings.canDrawOverlays(this@DolphinOverlayService) && settings.proactiveOverlayEnabled) {
                        ensureBubbles()
                        lastMessageText = noFreshMsg
                        lastActionUrl = ""
                        lastActionLabel = ""
                        lastActions = emptyList()
                        showPopupCard()
                    }
                }
                return@launch
            }

            val finalMessage = buildString {
                if (freshArticleCount > 0) {
                    appendLine("🆕 Amakuru mashasha ($freshArticleCount) mu Kirundi:")
                    append(newsBlock)
                }
                if (socialChanged) {
                    if (isNotEmpty()) append("\n\n")
                    append(refreshedBriefing)
                }
                if (favReminder != null && socialChanged) {
                    append("\n\n")
                    append(favReminder)
                }
            }.trim()

            val notifTitle = if (freshArticleCount > 0) {
                "Dolphin AI · Amakuru mashasha ($freshArticleCount)"
            } else {
                "Dolphin AI · Ubutumwa bushasha"
            }

            val resolvedActions = when {
                newsActions.isNotEmpty() -> newsActions
                socialChanged -> listOf(MiniCardAction(label = "Reba Social", openSocialTab = true))
                else -> emptyList()
            }
            val openSocialFallback = newsActions.isEmpty() && socialChanged

            postGreetingNotification(
                title = notifTitle,
                message = finalMessage,
                actionUrl = actionUrl,
                openSocialTab = openSocialFallback,
                actionLabel = actionLabel.ifBlank { if (openSocialFallback) "Reba Social" else "" },
                notificationId = if (freshArticleCount > 0) {
                    NEWS_NOTIF_BASE_ID + ((System.currentTimeMillis() / 1000L) % 50L).toInt()
                } else {
                    GREETING_NOTIF_ID
                },
            )

            if (isDeviceLocked()) {
                pendingUnlockPopupMessage = finalMessage
                pendingUnlockActionUrl = actionUrl
                pendingUnlockActionLabel = actionLabel
                pendingUnlockActions = resolvedActions
            } else if (Settings.canDrawOverlays(this@DolphinOverlayService) && settings.proactiveOverlayEnabled) {
                ensureBubbles()
                lastMessageText = finalMessage
                lastActionUrl = actionUrl
                lastActionLabel = actionLabel
                lastActions = resolvedActions
                showPopupCard()
            }
        }
    }

    /**
     * Automatically checks ALL social apps (WhatsApp, Messenger, Facebook, Instagram, SMS, Telegram)
     * whenever the user turns on / unlocks the phone: replies to waiting replyable messages,
     * OR explicitly notifies the user that no new messages are currently visible.
     */
    private fun runPhoneWakeSocialCheck(reason: String, force: Boolean = false) {
        if (IntruderGuardStore.isEmergencyStopActive(this)) return
        val prefs = getSharedPreferences(PREFS_GREETING, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(KEY_LAST_WAKE_CHECK_MS, 0L) < WAKE_CHECK_COOLDOWN_MS) {
            return
        }
        prefs.edit().putLong(KEY_LAST_WAKE_CHECK_MS, now).apply()

        serviceScope.launch(Dispatchers.IO) {
            val accessGranted = DolphinPermissionsHelper.isNotificationListenerEnabled(applicationContext)
            if (!accessGranted) {
                val msg = "Sinashoboye gusuzuma ubutumwa bwa WhatsApp/Facebook kuko uruhusha rwa Notification Access rutaraboneka."
                val actions = listOf(MiniCardAction(label = "Emera Notification Access", openNotifSettings = true))
                mainHandler.post {
                    postGreetingNotification(
                        title = "Dolphin AI · Suzuma Imbuga",
                        message = msg,
                        actionUrl = "",
                        openNotifSettings = true,
                        actionLabel = "Emera Access",
                        notificationId = WAKE_CHECK_NOTIF_ID,
                    )
                    if (!isDeviceLocked() && Settings.canDrawOverlays(this@DolphinOverlayService) && settingsStore.current().proactiveOverlayEnabled) {
                        ensureBubbles()
                        lastMessageText = msg
                        lastActionUrl = ""
                        lastActionLabel = "Emera Notification Access"
                        lastActions = actions
                        showPopupCard()
                    }
                }
                return@launch
            }

            if (!DolphinNotificationListener.isConnected()) {
                DolphinNotificationListener.requestListenerRebind(applicationContext)
                var tries = 0
                while (!DolphinNotificationListener.isConnected() && tries < 6) {
                    kotlinx.coroutines.delay(450L)
                    tries += 1
                }
            }

            if (!DolphinNotificationListener.isConnected()) {
                val msg = "Sinashoboye gusuzuma imbuga zawe ($reason) kuko Listener yavuyeko. Zimya \"Dolphin AI Notification Tracker\" wongere uyicane."
                val actions = listOf(MiniCardAction(label = "Emera Notification Access", openNotifSettings = true))
                mainHandler.post {
                    postGreetingNotification(
                        title = "Dolphin AI · Listener Yavuyeko",
                        message = msg,
                        actionUrl = "",
                        openNotifSettings = true,
                        actionLabel = "Huza Listener",
                        notificationId = WAKE_CHECK_NOTIF_ID,
                    )
                    if (!isDeviceLocked() && Settings.canDrawOverlays(this@DolphinOverlayService) && settingsStore.current().proactiveOverlayEnabled) {
                        ensureBubbles()
                        lastMessageText = msg
                        lastActionUrl = ""
                        lastActionLabel = "Emera Notification Access"
                        lastActions = actions
                        showPopupCard()
                    }
                }
                return@launch
            }

            DolphinNotificationStore.hydrate(applicationContext)
            val beforeRepliedCount = DolphinNotificationStore.notifications.value.count { it.wasAutoReplied }
            // 1. Trigger auto-reply for any waiting replyable notifications across all social apps.
            val queuedReplies = DolphinNotificationListener.triggerActiveInboxScan(captureNonReplyable = false)
            kotlinx.coroutines.delay(1_200L)
            // 2. Also capture non-replyable social alerts (e.g. Facebook/Instagram notifications without RemoteInput).
            val socialAlerts = DolphinNotificationListener.triggerActiveInboxScan(captureNonReplyable = true)
            val afterList = DolphinNotificationStore.notifications.value
            val newlyReplied = (afterList.count { it.wasAutoReplied } - beforeRepliedCount).coerceAtLeast(0)
            val activeUnreplied = afterList.filter { it.needsReply && !it.handled && !it.wasAutoReplied }
            val recentSocial = DolphinNotificationStore.buildAllSocialBriefing(
                context = applicationContext,
                maxPerApp = 2,
                maxTotal = 6,
            )

            val hasAnything = queuedReplies > 0 || socialAlerts > 0 || newlyReplied > 0 || activeUnreplied.isNotEmpty()
            val message: String
            val title: String
            val actions: List<MiniCardAction>
            var notifTargetPkg = ""
            var notifOpenSocial = false

            if (hasAnything && (recentSocial.isNotBlank() || newlyReplied > 0 || activeUnreplied.isNotEmpty())) {
                val newest = activeUnreplied.maxByOrNull { it.timestampMs }
                    ?: afterList.filter { it.appKey != "other" }.maxByOrNull { it.timestampMs }
                title = if (activeUnreplied.isNotEmpty()) {
                    "Dolphin AI · Ubutumwa (${activeUnreplied.size})"
                } else {
                    "Dolphin AI · Nasuzumye imbuga zawe"
                }
                message = buildString {
                    append("Nasuzumye imbuga zawe (WhatsApp, Messenger, Facebook, Instagram, SMS, Telegram).")
                    if (newlyReplied > 0) append(" Naciye nishura ubutumwa $newlyReplied!")
                    else if (queuedReplies > 0) append(" Ndi gusubiza ubutumwa $queuedReplies...")
                    if (recentSocial.isNotBlank()) {
                        append("\n\n")
                        append(recentSocial)
                    }
                }.trim()
                if (newest != null && newest.packageName.isNotBlank()) {
                    notifTargetPkg = newest.packageName
                    actions = listOf(
                        MiniCardAction(label = "Fungura ${newest.appLabel.ifBlank { "App" }}", targetPackage = newest.packageName),
                        MiniCardAction(label = "Reba Social", openSocialTab = true),
                    )
                } else {
                    notifOpenSocial = true
                    actions = listOf(MiniCardAction(label = "Reba Social", openSocialTab = true))
                }
            } else {
                title = "Dolphin AI · Nta butumwa bushasha"
                message = "Nasuzumye imbuga zawe zose (WhatsApp, Messenger, Facebook, Instagram, SMS, Telegram) — nta butumwa bushasha buraboneka ubu."
                notifOpenSocial = true
                actions = listOf(MiniCardAction(label = "Reba Social", openSocialTab = true))
            }

            mainHandler.post {
                postGreetingNotification(
                    title = title,
                    message = message,
                    actionUrl = "",
                    targetPackage = notifTargetPkg,
                    openSocialTab = notifOpenSocial,
                    actionLabel = actions.firstOrNull()?.label.orEmpty(),
                    notificationId = WAKE_CHECK_NOTIF_ID,
                )
                if (isDeviceLocked()) {
                    pendingUnlockPopupMessage = message
                    pendingUnlockActionUrl = ""
                    pendingUnlockActionLabel = actions.firstOrNull()?.label.orEmpty()
                    pendingUnlockActions = actions
                } else if (Settings.canDrawOverlays(this@DolphinOverlayService) && settingsStore.current().proactiveOverlayEnabled) {
                    ensureBubbles()
                    lastMessageText = message
                    lastActionUrl = ""
                    lastActionLabel = actions.firstOrNull()?.label.orEmpty()
                    lastActions = actions
                    showPopupCard()
                }
            }
        }
    }

    private fun postGreetingNotification(
        title: String,
        message: String,
        actionUrl: String,
        notificationId: Int = GREETING_NOTIF_ID,
        targetPackage: String = "",
        openSocialTab: Boolean = false,
        openNotifSettings: Boolean = false,
        actionLabel: String = "",
    ) {
        val canPostNotif = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canPostNotif) return

        val targetIntent: Intent = when {
            actionUrl.startsWith("https://") || actionUrl.startsWith("http://") -> {
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(actionUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            targetPackage.isNotBlank() -> {
                packageManager.getLaunchIntentForPackage(targetPackage)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                } ?: Intent(this, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_OPEN_SOCIAL, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            }
            openNotifSettings -> {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            openSocialTab -> {
                Intent(this, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_OPEN_SOCIAL, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            }
            else -> {
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            }
        }

        val contentIntent = PendingIntent.getActivity(
            this,
            notificationId,
            targetIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(this, GREETING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent)
        if (actionLabel.isNotBlank()) {
            builder.addAction(0, actionLabel.take(28), contentIntent)
        }
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(notificationId, builder.build())
        }
    }

    private fun startForegroundSafe() {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val voiceIntent = PendingIntent.getActivity(
            this,
            3,
            Intent(this, DolphinVoiceCommandActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DolphinOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("Dolphin AI (24/7 Active)")
            .setContentText("Irakora amasaha yose — text, ijwi, na auto-reply.")
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .addAction(0, "Vuga (Mic)", voiceIntent)
            .addAction(0, "Hagarika", stopIntent)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }.onFailure { err ->
            Log.w(TAG, "Typed startForeground failed, trying plain fallback", err)
            runCatching { startForeground(NOTIF_ID, notif) }
                .onFailure { fallbackErr ->
                    Log.e(TAG, "Fallback startForeground failed — stopping service safely", fallbackErr)
                    runCatching {
                        com.example.diagnostics.PerformanceMonitor.recordModuleIssue(
                            applicationContext,
                            "OverlayService",
                            "startForeground failed: ${fallbackErr.javaClass.simpleName}: ${fallbackErr.message}",
                        )
                    }
                    stopSelf()
                }
        }
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Dolphin Always-On Overlay",
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    GREETING_CHANNEL_ID,
                    "Dolphin Online Greeting",
                    NotificationManager.IMPORTANCE_HIGH,
                )
            )
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun ensureBubbles() {
        ensureTextBubble()
        ensureVoiceBubble()
    }

    private fun ensureTextBubble() {
        if (textBubbleView != null) return
        val savedPos = loadBubblePosition(KEY_TEXT_BUBBLE_X, KEY_TEXT_BUBBLE_Y, defaultX = 24, defaultY = 360)
        val params = WindowManager.LayoutParams(
            dp(60),
            dp(60),
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedPos.first
            y = savedPos.second
        }

        val root = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                orientation = GradientDrawable.Orientation.TL_BR
                colors = intArrayOf(Color.parseColor("#00E5FF"), Color.parseColor("#7C3AED"), Color.parseColor("#EC4899"))
            }
            setPadding(dp(2), dp(2), dp(2), dp(2))
            elevation = dp(12).toFloat()
            contentDescription = "Open Dolphin text command popup"
        }

        val orbImage = ImageView(this).apply {
            setImageResource(com.example.R.drawable.img_dolphin_orb)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
        }
        root.addView(orbImage, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Glowing neon green online dot (top-right)
        val onlineDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#00F090"))
                setStroke(dp(1), Color.parseColor("#030816"))
            }
        }
        val dotParams = FrameLayout.LayoutParams(dp(12), dp(12), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(2)
            marginEnd = dp(2)
        }
        root.addView(onlineDot, dotParams)

        attachDraggableClick(
            view = root,
            params = params,
            onPositionSaved = { x, y -> saveBubblePosition(KEY_TEXT_BUBBLE_X, KEY_TEXT_BUBBLE_Y, x, y) },
        ) {
            if (cardView == null) showPopupCard() else removeCard()
        }

        runCatching {
            windowManager.addView(root, params)
            textBubbleView = root
        }
    }

    private fun ensureVoiceBubble() {
        if (voiceBubbleView != null) return
        val savedPos = loadBubblePosition(KEY_VOICE_BUBBLE_X, KEY_VOICE_BUBBLE_Y, defaultX = 24, defaultY = 360 + dp(68))
        val params = WindowManager.LayoutParams(
            dp(56),
            dp(56),
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedPos.first
            y = savedPos.second
        }

        val root = FrameLayout(this).apply {
            background = buildVoiceBubbleDrawable(DolphinVoiceCommandActivity.isListeningNow)
            elevation = dp(8).toFloat()
            contentDescription = if (DolphinVoiceCommandActivity.isListeningNow) {
                "Stop listening and run command"
            } else {
                "Speak voice command to Dolphin"
            }
        }
        val micIcon = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            setColorFilter(Color.WHITE)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        root.addView(micIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        attachDraggableClick(
            view = root,
            params = params,
            onPositionSaved = { x, y -> saveBubblePosition(KEY_VOICE_BUBBLE_X, KEY_VOICE_BUBBLE_Y, x, y) },
        ) {
            triggerOrStopVoiceCommand()
        }

        runCatching {
            windowManager.addView(root, params)
            voiceBubbleView = root
        }
    }

    private fun buildVoiceBubbleDrawable(listening: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            orientation = GradientDrawable.Orientation.TL_BR
            if (listening) {
                colors = intArrayOf(Color.parseColor("#FF4D6D"), Color.parseColor("#9F1239"))
                setStroke(dp(2), Color.parseColor("#FCA5A5"))
            } else {
                colors = intArrayOf(Color.parseColor("#00E5FF"), Color.parseColor("#4F46E5"))
                setStroke(dp(2), Color.parseColor("#A5F3FC"))
            }
        }

    private fun setVoiceBubbleListening(listening: Boolean) {
        voiceBubbleView?.let { bubble ->
            bubble.background = buildVoiceBubbleDrawable(listening)
            bubble.contentDescription = if (listening) {
                "Stop listening and run command"
            } else {
                "Speak voice command to Dolphin"
            }
        }
    }

    private fun triggerOrStopVoiceCommand() {
        if (DolphinVoiceCommandActivity.isListeningNow) {
            DolphinVoiceCommandActivity.stopAndExecuteNow()
        } else {
            if (Settings.canDrawOverlays(this)) {
                openOrUpdateVoiceWindow(
                    listening = false,
                    statusText = "Voice Window · Tap Vuga",
                    transcript = null,
                )
            }
            val voiceIntent = Intent(this@DolphinOverlayService, DolphinVoiceCommandActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            runCatching { startActivity(voiceIntent) }
        }
    }

    private fun openOrUpdateVoiceWindow(
        listening: Boolean,
        statusText: String? = null,
        transcript: String? = null,
    ) {
        if (!Settings.canDrawOverlays(this)) return
        val existing = voiceWindow ?: DolphinFloatingVoiceWindow(
            context = this,
            windowManager = windowManager,
            onStartOrStopListening = { triggerOrStopVoiceCommand() },
            onCancelTaskAndSpeech = { cancelAllOngoingAgentWork("Cancel button tapped") },
            onMinimizeToBubble = { setVoiceBubbleListening(DolphinVoiceCommandActivity.isListeningNow) },
            onCloseWindow = {
                DolphinVoiceCommandActivity.stopAndExecuteNow()
                voiceEngine?.stop()
            },
            onLanguageSelected = { code ->
                settingsStore.update { it.copy(appLanguage = code) }
            },
        ).also { voiceWindow = it }

        if (existing.isShowing) {
            existing.updateState(listening, statusText, transcript)
        } else {
            existing.show(
                initialLangCode = settingsStore.current().appLanguage,
                listening = listening,
                statusText = statusText ?: "Dolphin Voice · En / Rn / Fr",
                transcript = transcript.orEmpty(),
            )
        }
    }

    private fun cancelAllOngoingAgentWork(triggerPhrase: String) {
        autonomousLoopCancelRequested = true
        voiceEngine?.stop()
        if (DolphinVoiceCommandActivity.isListeningNow) {
            DolphinVoiceCommandActivity.stopAndExecuteNow()
        }
        val cancelledCount = com.example.ai.AutonomousTaskManager.cancelAllActiveTasks(
            context = applicationContext,
            reason = "Voice interruption: $triggerPhrase",
        )
        val confirmMsg = if (cancelledCount > 0) {
            "Ibikorwa ($cancelledCount) n'ijwi vyahagaritswe."
        } else {
            "Ijwi n'ibikorwa vyahagaritswe."
        }
        if (voiceWindow?.isShowing == true) {
            voiceWindow?.updateState(
                listening = false,
                statusText = "Cancelled",
                transcript = confirmMsg,
            )
        }
        speakShort(confirmMsg, forceSpeak = true)
    }

    private fun loadBubblePosition(
        keyX: String,
        keyY: String,
        defaultX: Int,
        defaultY: Int,
    ): Pair<Int, Int> {
        val prefs = getSharedPreferences(PREFS_BUBBLE_POS, Context.MODE_PRIVATE)
        val rawX = prefs.getInt(keyX, defaultX)
        val rawY = prefs.getInt(keyY, defaultY)
        val maxX = (resources.displayMetrics.widthPixels - dp(56)).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - dp(56)).coerceAtLeast(0)
        return rawX.coerceIn(0, maxX) to rawY.coerceIn(0, maxY)
    }

    private fun saveBubblePosition(keyX: String, keyY: String, x: Int, y: Int) {
        val maxX = (resources.displayMetrics.widthPixels - dp(56)).coerceAtLeast(0)
        val maxY = (resources.displayMetrics.heightPixels - dp(56)).coerceAtLeast(0)
        getSharedPreferences(PREFS_BUBBLE_POS, Context.MODE_PRIVATE)
            .edit()
            .putInt(keyX, x.coerceIn(0, maxX))
            .putInt(keyY, y.coerceIn(0, maxY))
            .apply()
    }

    private fun attachDraggableClick(
        view: View,
        params: WindowManager.LayoutParams,
        onPositionSaved: ((Int, Int) -> Unit)? = null,
        onClick: () -> Unit,
    ) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        onPositionSaved?.invoke(params.x, params.y)
                    } else {
                        onClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun showPopupCard() {
        removeCard()
        val maxWidth = minOf(resources.displayMetrics.widthPixels - dp(32), dp(480)).coerceAtLeast(dp(260))
        val params = WindowManager.LayoutParams(
            maxWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(76)
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                orientation = GradientDrawable.Orientation.TL_BR
                colors = intArrayOf(Color.parseColor("#07142E"), Color.parseColor("#111738"))
                setStroke(dp(2), Color.parseColor("#00E5FF"))
            }
            elevation = dp(16).toFloat()
        }

        // Header row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "DOLPHIN 🐬"
            setTextColor(Color.parseColor("#00E5FF"))
            textSize = 14f
            letterSpacing = 0.08f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(4)
            }
        }
        val stopSpeakBtn = Button(this).apply {
            text = "⏹"
            contentDescription = "Hagarika ijwi canke ibikorwa vyikora"
            setTextColor(Color.parseColor("#FBBF24"))
            textSize = 13f
            isAllCaps = false
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
            setOnClickListener {
                autonomousLoopCancelRequested = true
                voiceEngine?.stop()
            }
        }
        val expandBtn = Button(this).apply {
            text = if (cardExpanded) "−" else "+"
            contentDescription = if (cardExpanded) "Pfunga akadirisha" else "Agura akadirisha"
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
            setOnClickListener {
                cardExpanded = !cardExpanded
                text = if (cardExpanded) "−" else "+"
                contentDescription = if (cardExpanded) "Pfunga akadirisha" else "Agura akadirisha"
                messageTextView?.maxLines = if (cardExpanded) 16 else 6
                messageTextView?.text = formatMiniCardText()
            }
        }
        val micHeaderBtn = Button(this).apply {
            text = "Vuga"
            setTextColor(Color.parseColor("#BAE6FD"))
            textSize = 12f
            isAllCaps = false
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
            setOnClickListener {
                voiceEngine?.stop()
                triggerOrStopVoiceCommand()
            }
        }
        val openAppBtn = Button(this).apply {
            text = "App"
            setTextColor(Color.parseColor("#D5E4F7"))
            textSize = 12f
            isAllCaps = false
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
            setOnClickListener {
                val launch = Intent(this@DolphinOverlayService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                runCatching { startActivity(launch) }
                removeCard()
            }
        }
        val closeBtn = Button(this).apply {
            text = "Funga"
            setTextColor(Color.parseColor("#FF4D6D"))
            textSize = 12f
            isAllCaps = false
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
            setOnClickListener { removeCard() }
        }
        header.addView(title)
        header.addView(stopSpeakBtn)
        header.addView(expandBtn)
        header.addView(micHeaderBtn)
        header.addView(openAppBtn)
        header.addView(closeBtn)
        card.addView(header)
        expandBtnView = expandBtn

        // Message body (scrollable)
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8); bottomMargin = dp(10) }
        }
        val msgView = TextView(this).apply {
            text = formatMiniCardText()
            setTextColor(Color.parseColor("#F0F6FF"))
            textSize = 14f
            maxLines = if (cardExpanded) 16 else 6
        }
        scroll.addView(msgView)
        card.addView(scroll)
        messageTextView = msgView

        // Dynamic exact action buttons (1 button per story/app — never stale or misleading)
        val actionsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        card.addView(actionsContainer)
        actionsContainerView = actionsContainer
        actionBtnView = null
        refreshActionButtons()

        // Reply input row
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val replyInput = EditText(this).apply {
            hint = "Andika itegeko canke fyonda Vuga..."
            setHintTextColor(Color.parseColor("#7AA2D6"))
            setTextColor(Color.parseColor("#F0F6FF"))
            textSize = 13.5f
            maxLines = 3
            setHorizontallyScrolling(false)
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            imeOptions = EditorInfo.IME_ACTION_SEND
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#132647"))
                setStroke(dp(1), Color.parseColor("#234785"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                requestFocus()
                showKeyboard(this)
            }
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP) {
                    v.requestFocus()
                    showKeyboard(v)
                }
                false
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    val prompt = text?.toString()?.trim().orEmpty()
                    if (prompt.isNotBlank()) sendQuickReply(prompt, speakResult = false)
                    true
                } else false
            }
        }
        val sendBtn = Button(this).apply {
            text = "Kora"
            setTextColor(Color.parseColor("#F0F6FF"))
            textSize = 13f
            isAllCaps = false
            maxLines = 1
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(16), dp(4), dp(16), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
                colors = intArrayOf(Color.parseColor("#0066FF"), Color.parseColor("#7C3AED"))
                setStroke(dp(1), Color.parseColor("#00E5FF"))
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)).apply {
                marginStart = dp(8)
            }
            setOnClickListener {
                val prompt = replyInput.text?.toString()?.trim().orEmpty()
                if (prompt.isNotBlank()) sendQuickReply(prompt, speakResult = false)
            }
        }
        inputRow.addView(replyInput)
        inputRow.addView(sendBtn)
        card.addView(inputRow)

        val quickHint = TextView(this).apply {
            text = "Ganira canke tegeka · Mic = Vuga igusubize · ⏹ = Hagarika · + = Ikiyago"
            setTextColor(Color.parseColor("#7AA2D6"))
            textSize = 10.5f
            setPadding(dp(2), dp(6), dp(2), 0)
        }
        card.addView(quickHint)

        replyInputView = replyInput
        sendBtnView = sendBtn

        runCatching {
            windowManager.addView(card, params)
            cardView = card
        }
    }

    private fun recordMiniTurn(userPrompt: String, replyText: String) {
        val cleanPrompt = userPrompt.trim().take(120)
        val cleanReply = replyText.trim().take(260)
        if (cleanPrompt.isBlank() || cleanReply.isBlank()) return
        miniHistory.addLast(cleanPrompt to cleanReply)
        while (miniHistory.size > 6) {
            miniHistory.removeFirst()
        }
    }

    private fun formatMiniCardText(): String {
        if (!cardExpanded || miniHistory.isEmpty()) return lastMessageText
        return buildString {
            appendLine(lastMessageText)
            appendLine()
            appendLine("— Ikiyago giheruka —")
            miniHistory.takeLast(5).forEach { (u, a) ->
                appendLine("Wewe: $u")
                appendLine("Dolphin: $a")
                appendLine()
            }
        }.trim()
    }

    private fun ensurePopupCardOpen() {
        if (cardView == null && Settings.canDrawOverlays(this)) {
            showPopupCard()
        }
    }

    private fun executeMiniCardAction(action: MiniCardAction) {
        when {
            action.url.startsWith("https://") || action.url.startsWith("http://") -> {
                NewsAndMediaClient.openExternalUrl(this, action.url)
                removeCard()
            }
            action.targetPackage.isNotBlank() -> {
                val launch = packageManager.getLaunchIntentForPackage(action.targetPackage)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                }
                if (launch != null) {
                    runCatching { startActivity(launch) }
                } else {
                    val openSocial = Intent(this, MainActivity::class.java).apply {
                        putExtra(MainActivity.EXTRA_OPEN_SOCIAL, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    runCatching { startActivity(openSocial) }
                }
                removeCard()
            }
            action.openNotifSettings -> {
                DolphinPermissionsHelper.openNotificationListenerSettings(this)
                removeCard()
            }
            action.openAccessibilitySettings -> {
                com.example.agent.DolphinAccessibilityService.openAccessibilitySettings(this)
                removeCard()
            }
            action.openSocialTab -> {
                val openSocial = Intent(this, MainActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_OPEN_SOCIAL, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                runCatching { startActivity(openSocial) }
                removeCard()
            }
        }
    }

    private fun refreshActionButtons() {
        val container = actionsContainerView ?: return
        container.removeAllViews()
        if (lastActions.isEmpty()) {
            container.visibility = View.GONE
            actionBtnView = null
            return
        }
        container.visibility = View.VISIBLE
        lastActions.take(4).forEach { act ->
            val btn = Button(this).apply {
                text = act.label
                setTextColor(Color.parseColor("#F0F6FF"))
                textSize = 11.5f
                isAllCaps = false
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.parseColor("#0052CC"))
                    setStroke(dp(1), Color.parseColor("#00E5FF"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(48),
                ).apply { bottomMargin = dp(6) }
                setOnClickListener { executeMiniCardAction(act) }
            }
            container.addView(btn)
            if (actionBtnView == null) actionBtnView = btn
        }
    }

    private fun updateBubbleReply(
        text: String,
        actionUrl: String = "",
        speak: Boolean = false,
        forceSpeak: Boolean = false,
        actionLabel: String = "Soma Inkuru",
        extraActions: List<MiniCardAction> = emptyList(),
    ) {
        lastMessageText = text
        lastActionUrl = actionUrl
        lastActionLabel = actionLabel
        lastActions = when {
            extraActions.isNotEmpty() -> extraActions
            actionUrl.isNotBlank() -> listOf(MiniCardAction(label = actionLabel.ifBlank { "Soma Inkuru" }, url = actionUrl))
            else -> emptyList()
        }
        ensurePopupCardOpen()
        messageTextView?.text = formatMiniCardText()
        refreshActionButtons()
        if (speak) speakShort(text, forceSpeak = forceSpeak)
    }

    private fun showKeyboard(view: View?) {
        if (view == null) return
        view.post {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(view, 0)
        }
    }

    private fun hideKeyboard(view: View?) {
        if (view == null) return
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }

    private fun sendQuickReply(
        rawPrompt: String,
        speakResult: Boolean,
        silentVoice: Boolean = false,
        forceSpeak: Boolean = false,
        showUserLine: Boolean = false,
    ) {
        val prompt = rawPrompt
            .trim()
            .replace(Regex("""^(?:hey|ok|hello|mwaramutse)\s+dolphin[,:\s]*""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { rawPrompt.trim() }
        if (IntruderGuardStore.isEmergencyStopActive(this)) {
            if (!silentVoice) {
                updateBubbleReply(
                    "Emergency Stop iracanye — ibikorwa vyikora vyahagaritswe. Genda muri Owner Dashboard kugira usubize system gukora.",
                    speak = speakResult,
                    forceSpeak = forceSpeak,
                )
            }
            return
        }
        // Reset stop flag on every new owner instruction.
        autonomousLoopCancelRequested = false
        // Snapshot the real underlying app screen BEFORE we show or update our own overlay card!
        val isScreenReq = com.example.agent.DolphinScreenAgent.isScreenContextRequest(prompt)
        val isAutoGoal = com.example.agent.DolphinScreenAgent.isMultiStepAutonomousGoal(prompt)
        val directMechanicalAction = com.example.agent.DolphinAccessibilityService.parseEyesOrHandsAction(prompt)
        val screenSnapshotBeforeCard = if (com.example.agent.DolphinAccessibilityService.isRunning()) {
            com.example.agent.DolphinAccessibilityService.readVisibleScreen()
        } else {
            null
        }
        // Capture real previous context BEFORE replacing message text with the loading status!
        val rawPrev = lastMessageText.trim()
        val previousContext = if (
            rawPrev.startsWith("Ndiriko ndabikora") ||
            rawPrev.startsWith("Ndiriko ndagukorera") ||
            rawPrev.startsWith("Ndiriko ndiyumvira") ||
            rawPrev.startsWith("Mwaramutse! Ntegeka") ||
            rawPrev.startsWith("Wewe:") ||
            rawPrev.startsWith("Ikosa:")
        ) {
            ""
        } else {
            rawPrev
        }
        if (!silentVoice) {
            ensurePopupCardOpen()
            sendBtnView?.isEnabled = false
            replyInputView?.setText("")
            hideKeyboard(replyInputView)
            val isAgent = PhoneAiAgentExecutor.isPhoneRelatedCommand(prompt) && !isScreenReq
            val progressText = when {
                showUserLine -> "Wewe: $prompt\n⏳ Ndiriko ndiyumvira..."
                isAgent -> {
                    val nextNum = (com.example.ai.AgentTaskRunner.loadPlans(this).maxOfOrNull { it.taskNumber } ?: 0) + 1
                    "⏳ #$nextNum Ndiriko ndabikora..."
                }
                else -> "Ndiriko ndiyumvira..."
            }
            updateBubbleReply(progressText, speak = false)
        }

        serviceScope.launch {
            try {
                // 0. Direct follow-up reply from the floating notification card ("mubwire ...", "tell him ...", "dis-lui ...", "mwambie ...")
                val followUpBody = parseFollowUpReplyInstruction(prompt)
                if (followUpBody != null) {
                    DolphinNotificationStore.hydrate(this@DolphinOverlayService)
                    val target = DolphinNotificationStore.notifications.value.firstOrNull {
                        lastPopupNotifId.isNotBlank() && it.id == lastPopupNotifId
                    } ?: DolphinNotificationStore.notifications.value.firstOrNull {
                        lastPopupNotifSender.isNotBlank() &&
                            it.senderTitle.equals(lastPopupNotifSender, ignoreCase = true) &&
                            DolphinNotificationStore.hasReplyHandle(it.id)
                    } ?: DolphinNotificationStore.notifications.value
                        .filter { DolphinNotificationStore.hasReplyHandle(it.id) }
                        .maxByOrNull { it.timestampMs }
                        ?: DolphinNotificationStore.notifications.value.maxByOrNull { it.timestampMs }

                    if (target != null) {
                        val polishedReply = if (hasActiveInternet()) {
                            runCatching {
                                val raw = kotlinx.coroutines.withContext(Dispatchers.IO) {
                                    backendClient.postJson(
                                        endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                                        payload = JSONObject().apply {
                                            put("prompt", "Write the exact short natural message Delphine wants to send to ${target.senderTitle}: \"$followUpBody\"")
                                            put("model", settingsStore.current().defaultAiModelId)
                                            put("isAutoReply", true)
                                            put(
                                                "systemPrompt",
                                                "You are writing a direct WhatsApp/chat message AS Delphine to ${target.senderTitle} (${target.appLabel}). " +
                                                    "Keep Delphine's exact meaning faithfully in 1 short natural human sentence (4 to 22 words). " +
                                                    "Match the language Delphine wrote in. Output ONLY the ready-to-send message, no quotes or explanations."
                                            )
                                        },
                                        readTimeoutMs = 10_000,
                                    )
                                }
                                val cleaned = DolphinNotificationListener.trimToConciseHumanReply(
                                    RenderBackendClient.extractTextFromResponse(raw).trim(),
                                    maxWords = 24,
                                )
                                cleaned.takeIf { it.isNotBlank() }
                            }.getOrNull() ?: followUpBody
                        } else {
                            followUpBody
                        }
                        val sentOk = DolphinNotificationStore.sendDirectReply(
                            context = this@DolphinOverlayService,
                            notificationId = target.id,
                            replyText = polishedReply,
                            autoReplied = false,
                        )
                        if (sentOk) {
                            val okMsg = "Nasubije ${target.senderTitle} kuri ${target.appLabel}: \"$polishedReply\""
                            recordMiniTurn(prompt, okMsg)
                            if (!silentVoice) {
                                updateBubbleReply(
                                    text = okMsg,
                                    speak = speakResult,
                                    forceSpeak = forceSpeak,
                                    extraActions = listOf(
                                        MiniCardAction(
                                            label = "Fungura ${target.appLabel}",
                                            targetPackage = target.packageName,
                                        )
                                    ),
                                )
                            }
                            return@launch
                        }
                        // If notification handle expired, use AI hands-free screen agent or open chat with text ready!
                        if (com.example.agent.DolphinAccessibilityService.isRunning() && hasActiveInternet()) {
                            val goal = "Open ${target.appLabel}, open chat with ${target.senderTitle}, type \"$polishedReply\", and tap Send."
                            val runRes = com.example.agent.DolphinAutonomousLoop.runGoal(
                                context = this@DolphinOverlayService,
                                goal = goal,
                                settingsStore = settingsStore,
                                backendClient = backendClient,
                                languageDirective = "natural Kirundi",
                                isCancelled = { autonomousLoopCancelRequested },
                                onProgress = { _, _, statusText ->
                                    if (!silentVoice) mainHandler.post { updateBubbleReply(statusText, speak = false) }
                                },
                            )
                            recordMiniTurn(prompt, runRes.summary)
                            if (!silentVoice) {
                                updateBubbleReply(runRes.summary, speak = speakResult, forceSpeak = forceSpeak)
                            }
                            return@launch
                        }
                        // Copy to clipboard + open the app so owner can tap Send in 1 second!
                        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        cb?.setPrimaryClip(android.content.ClipData.newPlainText("Dolphin Reply", polishedReply))
                        packageManager.getLaunchIntentForPackage(target.packageName)?.apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }?.let { runCatching { startActivity(it) } }
                        val fallbackMsg = "Notification ya ${target.senderTitle} yararenze igihe — nafunguye ${target.appLabel} nashira ubutumwa \"$polishedReply\" muri clipboard (paste hama wohereze)."
                        recordMiniTurn(prompt, fallbackMsg)
                        if (!silentVoice) {
                            updateBubbleReply(
                                text = fallbackMsg,
                                speak = speakResult,
                                forceSpeak = forceSpeak,
                                extraActions = listOf(
                                    MiniCardAction(
                                        label = "Fungura ${target.appLabel}",
                                        targetPackage = target.packageName,
                                    )
                                ),
                            )
                        }
                        return@launch
                    }
                }

                // 1. Direct instant Accessibility hands actions (Back/Home/Recents/Notifications/Scroll/Click/Type)
                //    NOT ReadScreen — ReadScreen flows to the AI screen brain below when online so Dolphin
                //    truly explains what's on the screen and answers naturally instead of dumping raw labels.
                val isDirectHandsOnly = directMechanicalAction != null &&
                    directMechanicalAction !is com.example.agent.DolphinAccessibilityService.Companion.EyesHandsCommand.ReadScreen
                if (isDirectHandsOnly || (!isScreenReq && PhoneAiAgentExecutor.isPhoneRelatedCommand(prompt))) {
                    val agentResult = PhoneAiAgentExecutor.executePhoneGoal(
                        context = this@DolphinOverlayService,
                        rawPrompt = prompt,
                        settingsStore = settingsStore,
                        socialClient = socialClient,
                        isOnline = hasActiveInternet(),
                        language = settingsStore.current().appLanguage,
                    )
                    // If PhoneAiAgentExecutor didn't actually handle a real tool (single unhandled local_agent step),
                    // fall through cleanly to full conversational AI instead of giving a robotic refusal!
                    val wasUnhandledLocal = agentResult.toolCalls == listOf("local_agent") &&
                        agentResult.plan.overallStatus == com.example.ai.AgentTaskStatus.FAILED
                    val needsToggleFollowThrough =
                        com.example.planner.PhoneSettingsController.wantsScreenToggleFollowThrough(prompt) &&
                            com.example.agent.DolphinAccessibilityService.isRunning() &&
                            hasActiveInternet()
                    if (needsToggleFollowThrough) {
                        kotlinx.coroutines.delay(950L)
                        val langDir = when (settingsStore.current().appLanguage.lowercase(Locale.ROOT)) {
                            "fr" -> "French (unless the user spoke/wrote in another language, then match their language)"
                            "en" -> "English (unless the user spoke/wrote in another language, then match their language)"
                            "sw" -> "Swahili (unless the user spoke/wrote in another language, then match their language)"
                            "auto" -> "the exact same language the user just spoke/wrote in (default to Kirundi if unclear)"
                            else -> "natural Kirundi (unless the user spoke/wrote in another language, then match their language)"
                        }
                        val runResult = com.example.agent.DolphinAutonomousLoop.runGoal(
                            context = this@DolphinOverlayService,
                            goal = prompt,
                            settingsStore = settingsStore,
                            backendClient = backendClient,
                            languageDirective = langDir,
                            isCancelled = { autonomousLoopCancelRequested },
                            onProgress = { _, _, statusText ->
                                if (!silentVoice) {
                                    mainHandler.post { updateBubbleReply(statusText, speak = false) }
                                }
                            },
                        )
                        recordMiniTurn(prompt, runResult.summary)
                        if (!silentVoice) {
                            DolphinMemoryStore.recordConversationMemory(
                                context = this@DolphinOverlayService,
                                userText = prompt,
                                assistantText = runResult.summary,
                            )
                            val displayText = if (showUserLine) "Wewe: $prompt\n\n${runResult.summary}" else runResult.summary
                            updateBubbleReply(displayText, speak = speakResult, forceSpeak = forceSpeak)
                        }
                        return@launch
                    }
                    if (!wasUnhandledLocal) {
                        if (agentResult.shouldNotifyConfirmation) {
                            val title = if (agentResult.didSendDirect) "Dolphin AI · Byarungitswe" else "Dolphin AI · Facebook / Messenger"
                            postActionConfirmationNotification(title, agentResult.replyText, agentResult.actionUrl)
                        }
                        recordMiniTurn(prompt, agentResult.replyText)
                        if (!silentVoice) {
                            DolphinMemoryStore.recordConversationMemory(
                                context = this@DolphinOverlayService,
                                userText = prompt,
                                assistantText = agentResult.replyText,
                            )
                            val displayText = if (showUserLine) "Wewe: $prompt\n\n${agentResult.replyText}" else agentResult.replyText
                            updateBubbleReply(displayText, agentResult.actionUrl, speak = speakResult, forceSpeak = forceSpeak)
                        }
                        return@launch
                    }
                }

                // 2. Explicit screen question or hands-free multi-step goal when Accessibility Eyes & Hands isn't enabled yet
                if ((isScreenReq || isAutoGoal) && !com.example.agent.DolphinAccessibilityService.isRunning()) {
                    val enabledInSettings = com.example.agent.DolphinAccessibilityService.isEnabledInSettings(this@DolphinOverlayService)
                    val gateMsg = if (enabledInSettings) {
                        "Dolphin AI Eyes & Hands iracanye ariko serivisi ntirafata — fyonda buto iri hasi uyizimye hama uyicane kugira isome ekrani kandi ikore ubwayo."
                    } else {
                        "Kugira Dolphin isome ekrani kandi ifyonde kumabuto ubwayo utarinze gukora kuri phone, fyonda buto iri hasi ucane \"Dolphin AI Eyes & Hands\" muri Accessibility Settings."
                    }
                    recordMiniTurn(prompt, gateMsg)
                    if (!silentVoice) {
                        updateBubbleReply(
                            text = gateMsg,
                            speak = speakResult,
                            forceSpeak = forceSpeak,
                            extraActions = listOf(
                                MiniCardAction(
                                    label = "Fungura Accessibility",
                                    openAccessibilitySettings = true,
                                )
                            ),
                        )
                    }
                    return@launch
                }

                // 3. Natural-language Image Generation right from the floating bubble (saved to Gallery!)
                val imgPrompt = ChatIntentDetector.extractImageGenerationPrompt(prompt)
                if (imgPrompt != null) {
                    if (!silentVoice) {
                        updateBubbleReply("Ndiriko ndagukorera ifoto...")
                    }
                    val generated = imageGenerator.generateOrEditImage(
                        context = this@DolphinOverlayService,
                        prompt = imgPrompt,
                        aspect = GeneratedImageAspect.entries.firstOrNull {
                            it.wireValue == settingsStore.current().defaultImageAspect
                        } ?: GeneratedImageAspect.SQUARE,
                    )
                    AiImageGenerator.saveToGallery(this@DolphinOverlayService, generated.filePath)
                    val doneMsg = "Ifoto yakozwe kandi yabitswe muri Gallery (Pictures/DolphinAI)! Fyonda 'App' kugira uyirabe neza."
                    recordMiniTurn(prompt, doneMsg)
                    if (!silentVoice) {
                        updateBubbleReply(doneMsg, speak = speakResult, forceSpeak = forceSpeak)
                    }
                    return@launch
                }

                // 4. Real YouTube search & floating mini-window playback
                val musicQuery = PhoneMusicRepository.extractMusicQuery(prompt)
                if (musicQuery != null) {
                    val videos = YouTubeSearchClient.searchVideos(
                        query = musicQuery,
                        backendClient = backendClient,
                        limit = 6,
                    )
                    val top = videos.firstOrNull()
                    if (top != null && Settings.canDrawOverlays(this@DolphinOverlayService)) {
                        val win = youtubeWindow ?: DolphinFloatingYouTubeWindow(this@DolphinOverlayService, windowManager)
                            .also { youtubeWindow = it }
                        win.show(videos)
                        val msg = "Nakuzaniye \"${top.title}\" (${top.channel}) mu kadirisha ka YouTube!"
                        recordMiniTurn(prompt, msg)
                        if (!silentVoice) {
                            updateBubbleReply(
                                text = msg,
                                actionUrl = top.watchUrl,
                                speak = speakResult,
                                forceSpeak = forceSpeak,
                                actionLabel = "Fungura YouTube",
                            )
                        }
                    } else if (top != null) {
                        YouTubeSearchClient.openVideoOnYouTube(this@DolphinOverlayService, top.videoId)
                        val msg = "Nafunguye \"${top.title}\" kuri YouTube. Emera 'Display over other apps' kugira ivugire mu kadirisha gato."
                        recordMiniTurn(prompt, msg)
                        if (!silentVoice) {
                            updateBubbleReply(
                                text = msg,
                                actionUrl = top.watchUrl,
                                speak = speakResult,
                                forceSpeak = forceSpeak,
                                actionLabel = "Fungura YouTube",
                            )
                        }
                    } else {
                        val opened = PhoneMusicRepository.openOnYouTube(this@DolphinOverlayService, musicQuery)
                        val msg = if (opened) "Sinashoboye kuyizana mu kadirisha ubu, naciye nkuronderera \"$musicQuery\" kuri YouTube."
                        else "Sinashoboye kuronka \"$musicQuery\" kuri YouTube ubu. Suzuma internet."
                        recordMiniTurn(prompt, msg)
                        if (!silentVoice) {
                            updateBubbleReply(text = msg, speak = speakResult, forceSpeak = forceSpeak)
                        }
                    }
                    return@launch
                }

                // 5. Live News / Stories in Kirundi with exact per-article buttons
                val newsQuery = ChatIntentDetector.extractNewsQuery(prompt)
                if (newsQuery != null) {
                    val newsRes = newsClient.fetchNewsWithMedia(
                        query = newsQuery,
                        preferredLanguage = "rn",
                    )
                    val articleActions = newsRes.media.articles
                        .filter { it.url.startsWith("https://") || it.url.startsWith("http://") }
                        .take(3)
                        .mapIndexed { idx, art ->
                            val src = if (art.source.isNotBlank()) "[${art.source}] " else ""
                            MiniCardAction(
                                label = "${idx + 1}. Soma: $src${art.title.substringBefore(" - ").trim().take(34)}",
                                url = art.url,
                            )
                        }
                    val (actionUrl, actionLabel) = if (articleActions.isNotEmpty()) {
                        articleActions.first().url to articleActions.first().label
                    } else {
                        NewsAndMediaClient.resolvePrimaryAction(newsRes.media)
                    }
                    val cleanSummary = newsRes.summary.trim().let { full ->
                        if (full.length <= 700) full
                        else full.substring(0, 700).substringBeforeLast('\n').ifBlank { full.take(700) }
                    }
                    recordMiniTurn(prompt, cleanSummary)
                    if (!silentVoice) {
                        updateBubbleReply(
                            text = cleanSummary,
                            actionUrl = actionUrl,
                            speak = speakResult,
                            forceSpeak = forceSpeak,
                            actionLabel = actionLabel.ifBlank { "Soma Inkuru" },
                            extraActions = articleActions,
                        )
                    }
                    return@launch
                }

                // 6. Full intelligent natural conversation + optional live screen understanding & action execution!
                val settings = settingsStore.current()
                val langDirective = when (settings.appLanguage.lowercase(Locale.ROOT)) {
                    "fr" -> "French (unless the user spoke/wrote in another language, then match their language)"
                    "en" -> "English (unless the user spoke/wrote in another language, then match their language)"
                    "sw" -> "Swahili (unless the user spoke/wrote in another language, then match their language)"
                    "auto" -> "the exact same language the user just spoke/wrote in (default to Kirundi if unclear)"
                    else -> "natural Kirundi (unless the user spoke/wrote in another language, then match their language)"
                }

                // 5b. Explicit multi-step hands-free screen automation (Observe -> Decide -> Tap -> Verify loop)
                if (isAutoGoal && com.example.agent.DolphinAccessibilityService.isRunning() && hasActiveInternet()) {
                    val runResult = com.example.agent.DolphinAutonomousLoop.runGoal(
                        context = this@DolphinOverlayService,
                        goal = prompt,
                        settingsStore = settingsStore,
                        backendClient = backendClient,
                        languageDirective = langDirective,
                        isCancelled = { autonomousLoopCancelRequested },
                        onProgress = { _, _, statusText ->
                            if (!silentVoice) {
                                mainHandler.post { updateBubbleReply(statusText, speak = false) }
                            }
                        },
                    )
                    recordMiniTurn(prompt, runResult.summary)
                    if (!silentVoice) {
                        DolphinMemoryStore.recordConversationMemory(
                            context = this@DolphinOverlayService,
                            userText = prompt,
                            assistantText = runResult.summary,
                        )
                        val displayText = if (showUserLine) "Wewe: $prompt\n\n${runResult.summary}" else runResult.summary
                        updateBubbleReply(displayText, speak = speakResult, forceSpeak = forceSpeak)
                    }
                    return@launch
                }

                val memoryContext = DolphinMemoryStore.buildContextPrompt(this@DolphinOverlayService, prompt)
                val historyContext = if (miniHistory.isNotEmpty()) {
                    buildString {
                        appendLine("Recent conversation in floating Dolphin window:")
                        miniHistory.takeLast(6).forEach { (u, a) ->
                            appendLine("Owner: $u")
                            appendLine("Dolphin: $a")
                        }
                    }.trim()
                } else if (previousContext.isNotBlank()) {
                    "Recent bubble message: ${previousContext.take(260)}"
                } else {
                    ""
                }
                val activeSnapshot = screenSnapshotBeforeCard
                val raw = backendClient.postJson(
                    endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                    payload = JSONObject().apply {
                        put("prompt", prompt)
                        put("model", settings.defaultAiModelId)
                        put("isAutoReply", false)
                        put(
                            "systemPrompt",
                            buildString {
                                append("You are Dolphin, Delphine's intelligent, warm, natural personal AI assistant inside a compact floating window. ")
                                append("You understand EVERYTHING: casual chat, questions, advice, follow-ups, reading the visible screen, and performing allowed phone screen actions. ")
                                append("Respond naturally, accurately, and concisely in $langDirective. ")
                                append("Do NOT fabricate news, facts, or stories. If unsure about a current fact, say so honestly.")
                                if (activeSnapshot != null && (isScreenReq || activeSnapshot.visibleTexts.isNotEmpty() || activeSnapshot.clickableLabels.isNotEmpty())) {
                                    append("\n\n")
                                    append(com.example.agent.DolphinScreenAgent.buildScreenPromptContext(activeSnapshot))
                                }
                                if (historyContext.isNotBlank()) {
                                    append("\n\n")
                                    append(historyContext.take(1100))
                                }
                                if (memoryContext.isNotBlank()) {
                                    append("\n\n")
                                    append(memoryContext.take(600))
                                }
                            }
                        )
                    },
                )
                val rawReply = RenderBackendClient.extractTextFromResponse(raw).trim()
                    .ifBlank { "Sinashoboye kuronka igisubizo ubu. Subira ugerageze." }
                val plannedAction = if (activeSnapshot != null) {
                    com.example.agent.DolphinScreenAgent.extractScreenAction(rawReply)
                } else {
                    null
                }
                val cleanReply = com.example.agent.DolphinScreenAgent.stripActionTags(rawReply)
                val finalReply = if (
                    com.example.agent.DolphinScreenAgent.isInteractiveUiAction(plannedAction) &&
                    com.example.agent.DolphinAccessibilityService.isRunning()
                ) {
                    val runResult = com.example.agent.DolphinAutonomousLoop.runGoal(
                        context = this@DolphinOverlayService,
                        goal = prompt,
                        settingsStore = settingsStore,
                        backendClient = backendClient,
                        languageDirective = langDirective,
                        initialAction = plannedAction,
                        initialNote = cleanReply,
                        isCancelled = { autonomousLoopCancelRequested },
                        onProgress = { _, _, statusText ->
                            if (!silentVoice) {
                                mainHandler.post { updateBubbleReply(statusText, speak = false) }
                            }
                        },
                    )
                    runResult.summary
                } else if (plannedAction is com.example.agent.PlannedScreenAction.NeedConfirm) {
                    plannedAction.question.ifBlank { cleanReply }
                } else if (plannedAction is com.example.agent.PlannedScreenAction.Done) {
                    plannedAction.summary.ifBlank { cleanReply }
                } else if (plannedAction != null) {
                    val (_, actionNote) = com.example.agent.DolphinScreenAgent.executePlannedAction(plannedAction)
                    if (cleanReply.isNotBlank()) "$cleanReply\n\n• $actionNote" else actionNote
                } else {
                    cleanReply.ifBlank { rawReply }
                }
                recordMiniTurn(prompt, finalReply)
                if (!silentVoice) {
                    DolphinMemoryStore.recordConversationMemory(
                        context = this@DolphinOverlayService,
                        userText = prompt,
                        assistantText = finalReply,
                    )
                    val displayText = if (showUserLine) "Wewe: $prompt\n\n$finalReply" else finalReply
                    updateBubbleReply(displayText, speak = speakResult, forceSpeak = forceSpeak)
                }
            } catch (_: BackendNotConfiguredException) {
                val fallback = if (isScreenReq && screenSnapshotBeforeCard != null) {
                    screenSnapshotBeforeCard.toCompactSummary()
                } else {
                    "Andika link ya server muri Settings → Render Backend URL kugira tuganire kuri buri kimwe cose canke ukore amafoto. Ariko amategeko ya telefone n'ugusoma ekrani birakora ubu!"
                }
                recordMiniTurn(prompt, fallback)
                if (!silentVoice) {
                    updateBubbleReply(fallback, speak = speakResult, forceSpeak = forceSpeak)
                }
            } catch (e: Exception) {
                // Even if offline/network fails, still truthfully return what Dolphin Eyes sees on screen!
                val fallback = if (isScreenReq && screenSnapshotBeforeCard != null) {
                    screenSnapshotBeforeCard.toCompactSummary()
                } else {
                    "Ikosa: ${e.localizedMessage ?: "Suzuma internet canke Settings."}"
                }
                if (!silentVoice) {
                    updateBubbleReply(fallback, speak = isScreenReq && screenSnapshotBeforeCard != null && speakResult, forceSpeak = forceSpeak)
                }
            } finally {
                if (!silentVoice) {
                    sendBtnView?.isEnabled = true
                }
            }
        }
    }



    private fun removeBubbles() {
        textBubbleView?.let { runCatching { windowManager.removeView(it) } }
        textBubbleView = null
        voiceBubbleView?.let { runCatching { windowManager.removeView(it) } }
        voiceBubbleView = null
    }

    private fun removeCard() {
        cardView?.let { runCatching { windowManager.removeView(it) } }
        cardView = null
        messageTextView = null
        actionBtnView = null
        actionsContainerView = null
        replyInputView = null
        sendBtnView = null
        expandBtnView = null
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun postActionConfirmationNotification(title: String, message: String, actionUrl: String) {
        val canPostNotif = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canPostNotif) return
        val contentIntent = if (actionUrl.startsWith("https://") || actionUrl.startsWith("http://")) {
            PendingIntent.getActivity(
                this,
                7,
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(actionUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        } else {
            PendingIntent.getActivity(
                this,
                8,
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val notif = NotificationCompat.Builder(this, GREETING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(ACTION_CONFIRM_NOTIF_ID, notif)
        }
    }

    private fun openYouTubeMiniPlayer(
        query: String,
        presetId: String = "",
        presetTitle: String = "",
        presetChannel: String = "",
    ) {
        if (YouTubeSearchClient.isValidVideoId(presetId)) {
            val presetItem = YouTubeVideoItem(
                videoId = presetId,
                title = presetTitle.ifBlank { query.ifBlank { "YouTube" } },
                channel = presetChannel.ifBlank { "YouTube" },
            )
            val win = youtubeWindow ?: DolphinFloatingYouTubeWindow(this, windowManager).also { youtubeWindow = it }
            win.show(listOf(presetItem))
        }
        if (query.length >= 2) {
            serviceScope.launch {
                val results = YouTubeSearchClient.searchVideos(
                    query = query,
                    backendClient = backendClient,
                    limit = 6,
                )
                if (results.isNotEmpty() && Settings.canDrawOverlays(this@DolphinOverlayService)) {
                    val merged = if (YouTubeSearchClient.isValidVideoId(presetId)) {
                        val first = results.firstOrNull { it.videoId == presetId }
                            ?: YouTubeVideoItem(presetId, presetTitle.ifBlank { query }, presetChannel.ifBlank { "YouTube" })
                        listOf(first) + results.filterNot { it.videoId == presetId }
                    } else {
                        results
                    }
                    val win = youtubeWindow ?: DolphinFloatingYouTubeWindow(this@DolphinOverlayService, windowManager)
                        .also { youtubeWindow = it }
                    if (YouTubeSearchClient.isValidVideoId(presetId)) {
                        win.updatePlaylistKeepCurrent(merged)
                    } else {
                        win.show(merged)
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "DolphinOverlayService"
        private const val CHANNEL_ID = "dolphin_overlay_channel"
        private const val GREETING_CHANNEL_ID = "dolphin_online_greeting_channel"
        private const val NOTIF_ID = 8042
        private const val GREETING_NOTIF_ID = 8043
        private const val ACTION_CONFIRM_NOTIF_ID = 8044
        private const val WAKE_CHECK_NOTIF_ID = 8045
        private const val NEWS_NOTIF_BASE_ID = 8200
        private const val PREFS_GREETING = "dolphin_online_greeting_prefs"
        private const val KEY_LAST_GREETING_MS = "last_greeting_ms"
        private const val KEY_LAST_WAKE_CHECK_MS = "last_wake_check_ms"
        private const val GREETING_COOLDOWN_MS = 5 * 60 * 1000L
        private const val WAKE_CHECK_COOLDOWN_MS = 10 * 60 * 1000L
        private const val PREFS_BUBBLE_POS = "dolphin_bubble_positions"
        private const val KEY_TEXT_BUBBLE_X = "text_bubble_x"
        private const val KEY_TEXT_BUBBLE_Y = "text_bubble_y"
        private const val KEY_VOICE_BUBBLE_X = "voice_bubble_x"
        private const val KEY_VOICE_BUBBLE_Y = "voice_bubble_y"

        const val ACTION_SHOW_MESSAGE = "com.example.overlay.SHOW_MESSAGE"
        const val ACTION_KEEP_ALIVE = "com.example.overlay.KEEP_ALIVE"
        const val ACTION_WIFI_NEWS_NOW = "com.example.overlay.WIFI_NEWS_NOW"
        const val ACTION_WAKE_CHECK_SOCIAL = "com.example.overlay.WAKE_CHECK_SOCIAL"
        const val ACTION_EXECUTE_VOICE_COMMAND = "com.example.overlay.EXECUTE_VOICE_COMMAND"
        const val ACTION_VOICE_STATE = "com.example.overlay.VOICE_STATE"
        const val ACTION_SECURITY_WARNING = "com.example.overlay.SECURITY_WARNING"
        const val ACTION_SHOW_CALL_MAP = "com.example.overlay.SHOW_CALL_MAP"
        const val ACTION_SHOW_TRAIL_MAP = "com.example.overlay.SHOW_TRAIL_MAP"
        const val ACTION_HIDE_TRAIL_MAP = "com.example.overlay.HIDE_TRAIL_MAP"
        const val ACTION_SHOW_YOUTUBE_PLAYER = "com.example.overlay.SHOW_YOUTUBE_PLAYER"
        const val ACTION_HIDE_YOUTUBE_PLAYER = "com.example.overlay.HIDE_YOUTUBE_PLAYER"
        const val ACTION_OPEN_VOICE_WINDOW = "com.example.overlay.OPEN_VOICE_WINDOW"
        const val ACTION_STOP = "com.example.overlay.STOP"
        const val EXTRA_MESSAGE = "extra_message"
        const val EXTRA_EXPAND = "extra_expand"
        const val EXTRA_ACTION_URL = "extra_action_url"
        const val EXTRA_ACTION_LABEL = "extra_action_label"
        const val EXTRA_TARGET_PKG = "extra_target_pkg"
        const val EXTRA_OPEN_SOCIAL_TAB = "extra_open_social_tab"
        const val EXTRA_OPEN_NOTIF_SETTINGS = "extra_open_notif_settings"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
        const val EXTRA_NOTIF_SENDER = "extra_notif_sender"
        const val EXTRA_NOTIF_APP_LABEL = "extra_notif_app_label"

        internal fun parseFollowUpReplyInstruction(rawPrompt: String): String? {
            val trimmed = rawPrompt.trim()
            if (trimmed.isBlank()) return null
            val patterns = listOf(
                Regex("""^(?:mubwire|umubwire|musubize|umwishure|mwishure|mvugire|omubwire)\s+(?:ngo\s+|ko\s+)?(.+)$""", RegexOption.IGNORE_CASE),
                Regex("""^(?:subiza\s+uyu|andikira\s+uyu)\s+(?:ngo\s+|ko\s+)?(.+)$""", RegexOption.IGNORE_CASE),
                Regex("""^(?:tell\s+him|tell\s+her|tell\s+them|reply\s+to\s+him|reply\s+to\s+her|reply\s+saying|say\s+to\s+him|say\s+to\s+her)\s+(?:that\s+|to\s+)?(.+)$""", RegexOption.IGNORE_CASE),
                Regex("""^(?:dis[- ]lui|r[ée]ponds[- ]lui|[ée]cris[- ]lui)\s+(?:que\s+|de\s+)?(.+)$""", RegexOption.IGNORE_CASE),
                Regex("""^(?:mwambie|mjibu)\s+(?:kuwa\s+|kwamba\s+)?(.+)$""", RegexOption.IGNORE_CASE),
            )
            for (rx in patterns) {
                val match = rx.find(trimmed) ?: continue
                val body = match.groupValues.getOrNull(1)?.trim().orEmpty()
                    .trim('"', '\'', ' ')
                if (body.isNotBlank()) return body
            }
            return null
        }
        const val EXTRA_WAKE_REASON = "extra_wake_reason"
        const val EXTRA_VOICE_TEXT = "extra_voice_text"
        const val EXTRA_VOICE_LISTENING = "extra_voice_listening"
        const val EXTRA_SPEAK_WARNING = "extra_speak_warning"
        const val EXTRA_CALLER_NAME = "extra_caller_name"
        const val EXTRA_CALL_APP_LABEL = "extra_call_app_label"
        const val EXTRA_CALL_PKG = "extra_call_pkg"
        const val EXTRA_CALL_IS_VIDEO = "extra_call_is_video"
        const val EXTRA_MAP_LAT = "extra_map_lat"
        const val EXTRA_MAP_LNG = "extra_map_lng"
        const val EXTRA_MAP_ZOOM = "extra_map_zoom"
        const val EXTRA_MAP_SOURCE_LABEL = "extra_map_source_label"
        const val EXTRA_MAP_IS_APPROX = "extra_map_is_approx"
        const val EXTRA_MAP_IS_SHARED = "extra_map_is_shared"
        const val EXTRA_YT_QUERY = "extra_yt_query"
        const val EXTRA_YT_VIDEO_ID = "extra_yt_video_id"
        const val EXTRA_YT_TITLE = "extra_yt_title"
        const val EXTRA_YT_CHANNEL = "extra_yt_channel"

        fun showIncomingCallMapPopup(
            context: Context,
            callerName: String,
            appLabel: String,
            packageName: String,
            isVideo: Boolean,
            point: GeoPointInfo,
        ) {
            val intent = Intent(context, DolphinOverlayService::class.java).apply {
                action = ACTION_SHOW_CALL_MAP
                putExtra(EXTRA_CALLER_NAME, callerName)
                putExtra(EXTRA_CALL_APP_LABEL, appLabel)
                putExtra(EXTRA_CALL_PKG, packageName)
                putExtra(EXTRA_CALL_IS_VIDEO, isVideo)
                putExtra(EXTRA_MAP_LAT, point.latitude)
                putExtra(EXTRA_MAP_LNG, point.longitude)
                putExtra(EXTRA_MAP_ZOOM, point.zoom)
                putExtra(EXTRA_MAP_SOURCE_LABEL, point.sourceLabel)
                putExtra(EXTRA_MAP_IS_APPROX, point.isApproximate)
                putExtra(EXTRA_MAP_IS_SHARED, point.isSharedPin)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun showFloatingTrailMapPopup(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, DolphinOverlayService::class.java).apply {
                action = ACTION_SHOW_TRAIL_MAP
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun hideFloatingTrailMapPopup(context: Context) {
            val intent = Intent(context, DolphinOverlayService::class.java).apply {
                action = ACTION_HIDE_TRAIL_MAP
            }
            runCatching {
                if (DolphinNotificationStore.overlayRunning.value) {
                    context.startService(intent)
                }
            }
        }

        fun showYouTubeMiniPlayer(
            context: Context,
            query: String,
            videoId: String = "",
            title: String = "",
            channel: String = "",
        ): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, DolphinOverlayService::class.java).apply {
                action = ACTION_SHOW_YOUTUBE_PLAYER
                putExtra(EXTRA_YT_QUERY, query)
                if (videoId.isNotBlank()) putExtra(EXTRA_YT_VIDEO_ID, videoId)
                if (title.isNotBlank()) putExtra(EXTRA_YT_TITLE, title)
                if (channel.isNotBlank()) putExtra(EXTRA_YT_CHANNEL, channel)
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }
    }
}
