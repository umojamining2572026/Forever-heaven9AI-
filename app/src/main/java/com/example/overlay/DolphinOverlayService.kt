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
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.RenderBackendClient
import com.example.data.AppSettingsStore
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

    private var bubbleView: View? = null
    private var cardView: View? = null
    private var messageTextView: TextView? = null
    private var replyInputView: EditText? = null
    private var sendBtnView: Button? = null

    private var lastMessageText: String = "Mwaramutse Delphine! Ndi Dolphin AI — mbwira ico ushaka ko ngufasha ubu."

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        settingsStore = AppSettingsStore(applicationContext)
        backendClient = RenderBackendClient(settingsStore)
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
            text = "Dolphin AI · Proactive"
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

        // Reply input row
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val replyInput = EditText(this).apply {
            hint = "Ishura Dolphin AI..."
            setHintTextColor(Color.parseColor("#C9ADA0"))
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#5D3324"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sendBtn = Button(this).apply {
            text = "Ohereza"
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
        replyInputView = replyInput
        sendBtnView = sendBtn

        runCatching {
            windowManager.addView(card, params)
            cardView = card
        }
    }

    private fun sendQuickReply(prompt: String) {
        sendBtnView?.isEnabled = false
        replyInputView?.setText("")
        val previousContext = lastMessageText
        lastMessageText = "Dolphin AI iriko iriyumvira..."
        messageTextView?.text = lastMessageText

        serviceScope.launch {
            try {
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
                        put(
                            "systemPrompt",
                            "You are replying directly and warmly for Delphine. NEVER say you are an AI, bot, or language model. Reply briefly and helpfully in $langName. Previous context: ${previousContext.take(240)}"
                        )
                    },
                )
                val reply = RenderBackendClient.extractTextFromResponse(raw)
                    .ifBlank { "Vyakiriwe." }
                lastMessageText = reply
                messageTextView?.text = reply
            } catch (e: Exception) {
                lastMessageText = "Ikosa: ${e.localizedMessage ?: "Suza Render Backend URL muri Settings."}"
                messageTextView?.text = lastMessageText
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
