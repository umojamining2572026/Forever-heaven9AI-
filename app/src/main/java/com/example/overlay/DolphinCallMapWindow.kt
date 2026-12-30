package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.MainActivity
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CallMapPopupPayload(
    val callerName: String,
    val appLabel: String,
    val packageName: String,
    val isVideo: Boolean,
    val point: GeoPointInfo,
)

/**
 * Floating draggable Royal Blue + Radiant Gold mini-map window (akadirisha gato)
 * triggered on incoming WhatsApp calls or manual preview from Settings.
 */
class DolphinCallMapWindow(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private var rootView: View? = null
    private var webView: WebView? = null
    private var statusPillView: TextView? = null
    private var satelliteMode: Boolean = true
    private var currentPayload: CallMapPopupPayload? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pollJob: Job? = null

    fun show(payload: CallMapPopupPayload) {
        if (!Settings.canDrawOverlays(context)) return
        dismiss()

        currentPayload = payload
        satelliteMode = WhatsAppCallLocationHelper.isSatelliteDefault(context)

        val dp = context.resources.displayMetrics.density
        fun d(v: Int): Int = (v * dp).roundToInt()

        val widthPx = minOf(d(312), (context.resources.displayMetrics.widthPixels * 0.92f).roundToInt())
        val params = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = d(78)
        }

        val cardBg = GradientDrawable().apply {
            setColor(Color.parseColor("#EE061945"))
            cornerRadius = d(18).toFloat()
            setStroke(d(2), Color.parseColor("#FFD54F"))
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(d(10), d(10), d(10), d(10))
            elevation = d(10).toFloat()
        }

        // 1. Draggable Header Row
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d(4), d(2), d(2), d(6))
        }

        val callBadge = if (payload.isVideo) "📹" else "📞"
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = TextView(context).apply {
            text = "$callBadge ${payload.callerName.ifBlank { "WhatsApp Call" }}"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subTv = TextView(context).apply {
            text = "${payload.appLabel} · ${if (payload.isVideo) "Video call" else "Voice call"}"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
        }
        titleCol.addView(titleTv)
        titleCol.addView(subTv)

        val closeBtn = TextView(context).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#44FF5252"))
                cornerRadius = d(20).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(d(36), d(36))
            setOnClickListener { dismiss() }
        }

        header.addView(titleCol)
        header.addView(closeBtn)
        container.addView(header)

        // Allow dragging mini-map by its header
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        header.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).roundToInt()
                    params.y = (initialY + (event.rawY - initialTouchY).roundToInt()).coerceAtLeast(0)
                    runCatching { windowManager.updateViewLayout(container, params) }
                    true
                }
                else -> false
            }
        }

        // 2. Honest location status pill
        val statusColor = when {
            payload.point.isSharedPin -> "#34D399"
            payload.point.isApproximate -> "#FFD54F"
            else -> "#7DD3FC"
        }
        val statusPill = TextView(context).apply {
            text = payload.point.sourceLabel
            setTextColor(Color.parseColor(statusColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(d(8), d(5), d(8), d(5))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#66041336"))
                cornerRadius = d(10).toFloat()
                setStroke(1, Color.parseColor(statusColor))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = d(8) }
        }
        statusPillView = statusPill
        container.addView(statusPill)

        // 3. Embedded interactive Satellite / Map WebView
        val mapHolder = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                d(172),
            ).apply { bottomMargin = d(8) }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#041336"))
                cornerRadius = d(12).toFloat()
                setStroke(d(1), Color.parseColor("#2B7BF7"))
            }
            clipToOutline = true
        }

        val wv = createMapWebView(payload)
        webView = wv
        mapHolder.addView(
            wv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        container.addView(mapHolder)

        // 4. Action Buttons Row: Satellite/Map | Google Maps | Saba GPS
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        lateinit var toggleSatBtn: Button
        toggleSatBtn = makeSmallButton(
            label = if (satelliteMode) "Map" else "Satellite",
            bgHex = "#1E3A8A",
            borderHex = "#FFD54F",
            textHex = "#FFD54F",
        ) {
            satelliteMode = !satelliteMode
            WhatsAppCallLocationHelper.setSatelliteDefault(context, satelliteMode)
            toggleSatBtn.text = if (satelliteMode) "Map" else "Satellite"
            reloadMapHtml()
        }

        val openMapsBtn = makeSmallButton(
            label = "Google Maps",
            bgHex = "#2B7BF7",
            borderHex = "#7DD3FC",
            textHex = "#FFFFFF",
        ) {
            val active = currentPayload ?: payload
            val ok = WhatsAppCallLocationHelper.openGoogleMaps(
                context = context,
                lat = active.point.latitude,
                lng = active.point.longitude,
                label = active.callerName,
                satellite = satelliteMode,
                zoom = active.point.zoom,
            )
            if (!ok) {
                Toast.makeText(context, "Ntivyashoboye gufungura Google Maps.", Toast.LENGTH_SHORT).show()
            }
        }

        lateinit var linkGpsBtn: Button
        linkGpsBtn = makeSmallButton(
            label = "Link GPS",
            bgHex = "#FFD54F",
            borderHex = "#FFF8E1",
            textHex = "#041336",
        ) {
            sendAutoLocationLink(payload, linkGpsBtn)
        }

        val btnLp = {
            LinearLayout.LayoutParams(0, d(42), 1f).apply {
                marginEnd = d(4)
            }
        }
        btnRow.addView(toggleSatBtn, btnLp())
        btnRow.addView(openMapsBtn, btnLp())
        btnRow.addView(
            linkGpsBtn,
            LinearLayout.LayoutParams(0, d(42), 1f),
        )
        container.addView(btnRow)

        // 5. Optional foreground GPS permission shortcut if missing
        if (!WhatsAppCallLocationHelper.hasLocationPermission(context)) {
            val permBtn = Button(context).apply {
                text = "Emera uburenganzira bwa GPS (Satellite)"
                isAllCaps = false
                setTextColor(Color.parseColor("#041336"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FFD54F"))
                    cornerRadius = d(10).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    d(38),
                ).apply { topMargin = d(6) }
                setOnClickListener {
                    val intent = Intent(context, MainActivity::class.java).apply {
                        action = WhatsAppCallLocationHelper.ACTION_REQUEST_LOCATION_PERMISSION
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    runCatching { context.startActivity(intent) }
                    dismiss()
                }
            }
            container.addView(permBtn)
        }

        val added = runCatching {
            windowManager.addView(container, params)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to show WhatsApp call mini-map overlay", err)
        }.getOrDefault(false)

        if (added) {
            rootView = container
        } else {
            runCatching { wv.destroy() }
            webView = null
        }
    }

    private fun makeSmallButton(
        label: String,
        bgHex: String,
        borderHex: String,
        textHex: String,
        onClick: () -> Unit,
    ): Button {
        val dp = context.resources.displayMetrics.density
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding((4 * dp).roundToInt(), 0, (4 * dp).roundToInt(), 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = (10 * dp)
                setStroke((1 * dp).roundToInt(), Color.parseColor(borderHex))
            }
            setOnClickListener { onClick() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createMapWebView(payload: CallMapPopupPayload): WebView =
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            setBackgroundColor(Color.parseColor("#041336"))
            loadDataWithBaseURL(
                "https://dolphin.local/",
                WhatsAppCallLocationHelper.buildMiniMapHtml(
                    lat = payload.point.latitude,
                    lng = payload.point.longitude,
                    zoom = payload.point.zoom,
                    label = payload.callerName.ifBlank { "Map" },
                    satellite = satelliteMode,
                ),
                "text/html",
                "UTF-8",
                null,
            )
        }

    private fun reloadMapHtml() {
        val p = currentPayload ?: return
        webView?.loadDataWithBaseURL(
            "https://dolphin.local/",
            WhatsAppCallLocationHelper.buildMiniMapHtml(
                lat = p.point.latitude,
                lng = p.point.longitude,
                zoom = p.point.zoom,
                label = p.callerName.ifBlank { "Map" },
                satellite = satelliteMode,
            ),
            "text/html",
            "UTF-8",
            null,
        )
    }

    private fun updateStatusPill(message: String, colorHex: String) {
        val pill = statusPillView ?: return
        val dp = context.resources.displayMetrics.density
        pill.text = message
        pill.setTextColor(Color.parseColor(colorHex))
        pill.background = GradientDrawable().apply {
            setColor(Color.parseColor("#66041336"))
            cornerRadius = 10 * dp
            setStroke(1, Color.parseColor(colorHex))
        }
    }

    private fun sendAutoLocationLink(payload: CallMapPopupPayload, button: Button) {
        val callerDisplay = payload.callerName.ifBlank { "mugenzanje" }
        button.isEnabled = false
        button.text = "Ndakora..."
        updateStatusPill("Ndi gukora link ya GPS ya $callerDisplay...", "#FFD54F")

        pollJob?.cancel()
        pollJob = scope.launch {
            val session = withContext(Dispatchers.IO) {
                WhatsAppCallLocationHelper.createLocationShareLink(context, callerDisplay)
            }
            if (!isActive || rootView == null) return@launch
            button.isEnabled = true
            button.text = "Link GPS"

            if (session == null) {
                requestLocationViaWhatsApp(payload)
                updateStatusPill(
                    "Link ntiyakozwe (raba internet/Render). Nasavye Share Location kuri WhatsApp.",
                    "#FCA5A5",
                )
                return@launch
            }

            val linkMessage = "Mwiriwe $callerDisplay, fyonda kuri iyi link kugira ndabone aho uri kuri Dolphin Map (Satellite): ${session.url}"
            val sentDirect = sendViaDirectReplyOrShare(payload, linkMessage)
            updateStatusPill(
                "Link yarungitswe! Ndindiriye $callerDisplay ayifyonde...",
                "#FFD54F",
            )
            val toastText = if (sentDirect) {
                "Link ya GPS yarungikiwe $callerDisplay kuri WhatsApp!"
            } else {
                "Hitamwo $callerDisplay muri WhatsApp kugira urungike link."
            }
            Toast.makeText(context, toastText, Toast.LENGTH_LONG).show()

            // Poll every 3 seconds until caller taps "Sangira aho ndi ubu" and approves GPS (max ~15 min)
            val maxAttempts = 300
            for (attempt in 1..maxAttempts) {
                delay(POLL_INTERVAL_MS)
                if (!isActive || rootView == null) return@launch
                if (System.currentTimeMillis() > session.expiresAtMs) {
                    updateStatusPill("Link ya GPS yararangiye. Fyonda 'Link GPS' uyisubire.", "#FCA5A5")
                    return@launch
                }
                val sharedPoint = withContext(Dispatchers.IO) {
                    WhatsAppCallLocationHelper.pollLocationShareStatus(context, session.token, callerDisplay)
                }
                if (sharedPoint != null && isActive && rootView != null) {
                    WhatsAppCallLocationHelper.saveSharedPin(context, payload.callerName, sharedPoint)
                    currentPayload = (currentPayload ?: payload).copy(point = sharedPoint)
                    updateStatusPill(sharedPoint.sourceLabel, "#34D399")
                    reloadMapHtml()
                    Toast.makeText(context, "Yemejwe! Nabonye aho $callerDisplay ari ubu!", Toast.LENGTH_LONG).show()
                    return@launch
                }
            }
        }
    }

    private fun sendViaDirectReplyOrShare(payload: CallMapPopupPayload, message: String): Boolean {
        val recentItem = DolphinNotificationStore.notifications.value.firstOrNull {
            it.packageName == payload.packageName &&
                it.senderTitle.equals(payload.callerName, ignoreCase = true) &&
                it.canDirectReply
        }
        val directSent = recentItem != null && DolphinNotificationStore.sendDirectReply(
            context = context,
            notificationId = recentItem.id,
            replyText = message,
            autoReplied = false,
        )
        if (directSent) return true

        val targetPkg = listOf(payload.packageName, "com.whatsapp", "com.whatsapp.w4b")
            .firstOrNull { pkg ->
                WhatsAppCallLocationHelper.isWhatsAppPackage(pkg) &&
                    context.packageManager.getLaunchIntentForPackage(pkg) != null
            }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            if (targetPkg != null) setPackage(targetPkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching { context.startActivity(shareIntent); true }.getOrDefault(false)
        if (!opened) {
            val chooser = Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                },
                "Rungika link ya GPS",
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(chooser) }
        }
        return false
    }

    private fun requestLocationViaWhatsApp(payload: CallMapPopupPayload) {
        val message = "Ndakwinginze unyandikire canke unsangire aho uri (Share Location) kuri WhatsApp."
        val recentItem = DolphinNotificationStore.notifications.value.firstOrNull {
            it.packageName == payload.packageName &&
                it.senderTitle.equals(payload.callerName, ignoreCase = true) &&
                it.canDirectReply
        }
        val sent = recentItem != null && DolphinNotificationStore.sendDirectReply(
            context = context,
            notificationId = recentItem.id,
            replyText = message,
            autoReplied = false,
        )
        if (sent) {
            Toast.makeText(context, "Nasavye ${payload.callerName} aho ari kuri WhatsApp!", Toast.LENGTH_SHORT).show()
        } else {
            val launch = context.packageManager.getLaunchIntentForPackage(payload.packageName)
                ?: context.packageManager.getLaunchIntentForPackage("com.whatsapp")
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(launch) }
                Toast.makeText(context, "Funguye WhatsApp kugira usabe ${payload.callerName} aho ari.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Nta WhatsApp ibonetse kuri iyi telefone.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun dismiss() {
        pollJob?.cancel()
        pollJob = null
        rootView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        rootView = null
        statusPillView = null
        webView?.let { wv ->
            runCatching {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.destroy()
            }
        }
        webView = null
        currentPayload = null
    }

    companion object {
        private const val TAG = "DolphinCallMapWindow"
        private const val POLL_INTERVAL_MS = 3_000L
    }
}
