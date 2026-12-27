package com.example.overlay

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.AiImageGenerator
import com.example.ai.ChatIntentDetector
import com.example.ai.GeneratedImageAspect
import com.example.ai.NewsAndMediaClient
import com.example.ai.RenderBackendClient
import com.example.data.AppSettingsStore
import com.example.music.PhoneMusicRepository
import com.example.planner.AppCommandLauncher
import com.example.planner.PhoneSettingsController
import com.example.planner.SocialAppActionHelper
import com.example.social.SocialBackendClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

class DolphinOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var settingsStore: AppSettingsStore
    private lateinit var backendClient: RenderBackendClient
    private lateinit var imageGenerator: AiImageGenerator
    private lateinit var newsClient: NewsAndMediaClient
    private lateinit var socialClient: SocialBackendClient

    private var bubbleView: View? = null
    private var cardView: View? = null
    private var messageTextView: TextView? = null
    private var actionBtnView: Button? = null
    private var replyInputView: EditText? = null
    private var sendBtnView: Button? = null

    private var lastMessageText: String = "Mwaramutse! Ntegeka ico ushaka hano (settings, itara, volume, Wi-Fi, app, amakuru, ifoto...)."
    private var lastActionUrl: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        settingsStore = AppSettingsStore(applicationContext)
        backendClient = RenderBackendClient(settingsStore)
        imageGenerator = AiImageGenerator(backendClient)
        newsClient = NewsAndMediaClient(backendClient)
        socialClient = SocialBackendClient(backendClient)
        ensureNotificationChannel()
        startForegroundSafe()
        DolphinNotificationStore.setOverlayRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SHOW_MESSAGE -> {
                val msg = intent.getStringExtra(EXTRA_MESSAGE)?.takeIf { it.isNotBlank() }
                if (msg != null) lastMessageText = msg
                val autoExpand = intent.getBooleanExtra(EXTRA_EXPAND, true)
                if (Settings.canDrawOverlays(this)) {
                    ensureBubble()
                    if (autoExpand) showPopupCard()
                }
            }
            else -> {
                if (Settings.canDrawOverlays(this)) {
                    ensureBubble()
                    showPopupCard()
                } else {
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        removeBubble()
        removeCard()
        DolphinNotificationStore.setOverlayRunning(false)
        serviceScope.cancel()
    }

    private fun startForegroundSafe() {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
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
            .setContentTitle("Dolphin AI Floating Chat")
            .setContentText("Dolphin AI yiteguye kugufasha hejuru y'izindi porogaramu.")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Hagarika", stopIntent)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Dolphin Floating Overlay",
                NotificationManager.IMPORTANCE_LOW,
            )
            nm.createNotificationChannel(ch)
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun ensureBubble() {
        if (bubbleView != null) return
        val params = WindowManager.LayoutParams(
            dp(58),
            dp(58),
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 380
        }

        val root = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#2563EB"))
                setStroke(dp(2), Color.parseColor("#60A5FA"))
            }
            elevation = dp(8).toFloat()
        }
        val label = TextView(this).apply {
            text = "AI"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        root.addView(label, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        root.setOnTouchListener { _, event ->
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
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (cardView == null) showPopupCard() else removeCard()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }

        runCatching {
            windowManager.addView(root, params)
            bubbleView = root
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
            y = dp(48)
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#3A1F16"))
                setStroke(dp(2), Color.parseColor("#60A5FA"))
            }
            elevation = dp(12).toFloat()
        }

        // Header row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "Dolphin · Itegeko"
            setTextColor(Color.parseColor("#60A5FA"))
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val openAppBtn = Button(this).apply {
            text = "App"
            setTextColor(Color.parseColor("#F2DFD5"))
            textSize = 12f
            setBackgroundColor(Color.TRANSPARENT)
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
            setTextColor(Color.parseColor("#FF858F"))
            textSize = 12f
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { removeCard() }
        }
        header.addView(title)
        header.addView(openAppBtn)
        header.addView(closeBtn)
        card.addView(header)

        // Message body (scrollable)
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8); bottomMargin = dp(10) }
        }
        val msgView = TextView(this).apply {
            text = lastMessageText
            setTextColor(Color.parseColor("#FFF5F0"))
            textSize = 14f
            maxLines = 8
        }
        scroll.addView(msgView)
        card.addView(scroll)
        messageTextView = msgView

        // Dynamic action button (shown when a news video / article link is returned)
        val actionBtn = Button(this).apply {
            text = "Reba Video / Soma"
            setTextColor(Color.parseColor("#FFF8F3"))
            textSize = 12f
            visibility = if (lastActionUrl.isNotBlank()) View.VISIBLE else View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#1D4ED8"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48),
            ).apply { bottomMargin = dp(8) }
            setOnClickListener {
                if (lastActionUrl.isNotBlank()) {
                    NewsAndMediaClient.openExternalUrl(this@DolphinOverlayService, lastActionUrl)
                    removeCard()
                }
            }
        }
        card.addView(actionBtn)
        actionBtnView = actionBtn

        // Reply input row
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val replyInput = EditText(this).apply {
            hint = "Tegeka ico ushaka (settings, app, ifoto...)"
            setHintTextColor(Color.parseColor("#C9ADA0"))
            setTextColor(Color.WHITE)
            textSize = 13.5f
            maxLines = 3
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#5D3324"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    val prompt = text?.toString()?.trim().orEmpty()
                    if (prompt.isNotBlank()) sendQuickReply(prompt)
                    true
                } else false
            }
        }
        val sendBtn = Button(this).apply {
            text = "Kora"
            setTextColor(Color.parseColor("#FFF8F3"))
            textSize = 13f
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#2563EB"))
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)).apply {
                marginStart = dp(8)
            }
            setOnClickListener {
                val prompt = replyInput.text?.toString()?.trim().orEmpty()
                if (prompt.isNotBlank()) sendQuickReply(prompt)
            }
        }
        inputRow.addView(replyInput)
        inputRow.addView(sendBtn)
        card.addView(inputRow)

        val quickHint = TextView(this).apply {
            text = "Itara · Volume · Umuco · Wi-Fi · Bluetooth · App · Amakuru · Ifoto"
            setTextColor(Color.parseColor("#C9ADA0"))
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

    private fun updateBubbleReply(text: String, actionUrl: String = "") {
        lastMessageText = text
        lastActionUrl = actionUrl
        messageTextView?.text = text
        actionBtnView?.visibility = if (actionUrl.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun hideKeyboard(view: View?) {
        if (view == null) return
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }

    private fun sendQuickReply(prompt: String) {
        sendBtnView?.isEnabled = false
        replyInputView?.setText("")
        hideKeyboard(replyInputView)
        val previousContext = lastMessageText
        updateBubbleReply("Ndiriko ndabikora...")

        serviceScope.launch {
            try {
                // 1. Facebook news/updates & photo share guidance
                if (SocialAppActionHelper.isFacebookNewsCommand(prompt)) {
                    DolphinNotificationStore.hydrate(this@DolphinOverlayService)
                    val fbNotifs = DolphinNotificationStore.notifications.value.filter {
                        val key = it.appKey.lowercase()
                        val pkg = it.packageName.lowercase()
                        key == "facebook" || key == "messenger" || pkg.contains("facebook") || pkg.contains("orca")
                    }.take(4)
                    val sb = StringBuilder()
                    val analytics = runCatching { socialClient.fetchFacebookAnalytics().getOrNull() }.getOrNull()
                    if (analytics != null && analytics.connected) {
                        sb.append("${analytics.pageName}: ${analytics.followers} followers · ${analytics.likes} likes.\n")
                        analytics.recentPosts.take(2).forEach { post ->
                            sb.append("• ${post.message.ifBlank { "Post" }.take(80)}\n")
                        }
                    }
                    if (fbNotifs.isNotEmpty()) {
                        fbNotifs.forEach { n ->
                            sb.append("• ${n.senderTitle}: ${n.messageText.take(80)}\n")
                        }
                    } else if (sb.isEmpty()) {
                        sb.append("Nta butumwa bushasha bwa Facebook bubitswe ubu. Ndagufunguriye Facebook!")
                        SocialAppActionHelper.openFacebookApp(this@DolphinOverlayService)
                    }
                    updateBubbleReply(sb.toString().trim(), "https://m.facebook.com")
                    return@launch
                }

                // 2. WhatsApp voice/video call, WhatsApp message, and phone call by contact name
                val contactAction = SocialAppActionHelper.parseContactAction(prompt)
                if (contactAction != null) {
                    val callRes = SocialAppActionHelper.executeContactAction(this@DolphinOverlayService, contactAction)
                    updateBubbleReply(callRes.replyText)
                    return@launch
                }

                // 3. Device Settings, Hardware Controls & Dolphin In-App Settings
                if (PhoneSettingsController.looksLikeSettingsCommand(prompt)) {
                    val settingsRes = PhoneSettingsController.tryExecute(this@DolphinOverlayService, prompt, settingsStore)
                    if (settingsRes != null) {
                        updateBubbleReply(settingsRes.replyText, settingsRes.actionUrl)
                        return@launch
                    }
                }

                // 4. VidMate / Download, Installed Apps Launcher, Dialer, SMS, Camera, Apps List
                val isDownload = AppCommandLauncher.isDownloadOrVidmateCommand(prompt)
                if (isDownload || AppCommandLauncher.looksLikePhoneCommand(prompt)) {
                    val cmdRes = AppCommandLauncher.tryExecutePhoneCommand(this@DolphinOverlayService, prompt)
                    if (cmdRes != null) {
                        updateBubbleReply(cmdRes.replyText)
                        return@launch
                    }
                }

                // 3. Natural-language Image Generation right from the floating bubble (saved to Gallery!)
                val imgPrompt = ChatIntentDetector.extractImageGenerationPrompt(prompt)
                if (imgPrompt != null) {
                    updateBubbleReply("Ndiriko ndagukorera ifoto \"$imgPrompt\"...")
                    val generated = imageGenerator.generateOrEditImage(
                        context = this@DolphinOverlayService,
                        prompt = imgPrompt,
                        aspect = GeneratedImageAspect.entries.firstOrNull {
                            it.wireValue == settingsStore.current().defaultImageAspect
                        } ?: GeneratedImageAspect.SQUARE,
                    )
                    AiImageGenerator.saveToGallery(this@DolphinOverlayService, generated.filePath)
                    updateBubbleReply("Ifoto yakozwe kandi yabitswe muri Gallery (Pictures/DolphinAI)! Fyonda 'App' kugira uyirabe neza.")
                    return@launch
                }

                // 4. Music playback via YouTube search
                val musicQuery = PhoneMusicRepository.extractMusicQuery(prompt)
                if (musicQuery != null) {
                    val opened = PhoneMusicRepository.openOnYouTube(this@DolphinOverlayService, musicQuery)
                    updateBubbleReply(
                        if (opened) "Nafunguye indirimbo \"$musicQuery\" kuri YouTube."
                        else "Sinashoboye gufungura YouTube kuri \"$musicQuery\"."
                    )
                    return@launch
                }

                // 5. Live News with summary + Video/Article button
                val newsQuery = ChatIntentDetector.extractNewsQuery(prompt)
                if (newsQuery != null) {
                    val newsRes = newsClient.fetchNewsWithMedia(
                        query = newsQuery,
                        preferredLanguage = settingsStore.current().appLanguage,
                    )
                    val firstUrl = newsRes.media.videoSearchUrl
                        .ifBlank { newsRes.media.articles.firstOrNull()?.url.orEmpty() }
                    updateBubbleReply(
                        ChatIntentDetector.sanitizeHumanReply(newsRes.summary).take(600),
                        firstUrl,
                    )
                    return@launch
                }

                // 6. Fast natural-language chat reply (never discloses being AI/bot)
                val settings = settingsStore.current()
                val langName = when (settings.appLanguage.lowercase()) {
                    "fr" -> "French"
                    "en" -> "English"
                    "sw" -> "Swahili"
                    else -> "Kirundi"
                }
                val raw = backendClient.postJson(
                    endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                    payload = JSONObject().apply {
                        put("prompt", prompt)
                        put("model", settings.defaultAiModelId)
                        put("isAutoReply", true)
                        put(
                            "systemPrompt",
                            "You are replying directly and warmly for Delphine. NEVER say you are an AI, bot, or language model. Reply briefly and helpfully in $langName. Previous context: ${previousContext.take(240)}"
                        )
                    },
                )
                val reply = ChatIntentDetector.sanitizeHumanReply(
                    RenderBackendClient.extractTextFromResponse(raw).ifBlank { "Vyakiriwe." }
                )
                updateBubbleReply(reply)
            } catch (e: Exception) {
                updateBubbleReply("Ikosa: ${e.localizedMessage ?: "Suzuma internet canke Settings."}")
            } finally {
                sendBtnView?.isEnabled = true
            }
        }
    }

    private fun removeBubble() {
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
    }

    private fun removeCard() {
        cardView?.let { runCatching { windowManager.removeView(it) } }
        cardView = null
        messageTextView = null
        actionBtnView = null
        replyInputView = null
        sendBtnView = null
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    companion object {
        private const val CHANNEL_ID = "dolphin_overlay_channel"
        private const val NOTIF_ID = 8042
        const val ACTION_SHOW_MESSAGE = "com.example.overlay.SHOW_MESSAGE"
        const val ACTION_STOP = "com.example.overlay.STOP"
        const val EXTRA_MESSAGE = "extra_message"
        const val EXTRA_EXPAND = "extra_expand"
    }
}
