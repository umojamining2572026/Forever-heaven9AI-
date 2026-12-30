package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.music.YouTubeSearchClient
import com.example.music.YouTubeVideoItem
import kotlin.math.roundToInt

/**
 * Compact, draggable floating mini-window that plays real YouTube songs/videos using the official
 * YouTube IFrame Player API. Includes prev/next result navigation, expand/shrink toggle, clean
 * embed-restricted fallback to the official YouTube app, and full WebView cleanup on dismiss.
 */
class DolphinFloatingYouTubeWindow(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var webView: WebView? = null
    private var playerContainer: FrameLayout? = null
    private var statusBanner: TextView? = null
    private var errorOverlay: LinearLayout? = null
    private var errorText: TextView? = null
    private var titleView: TextView? = null
    private var channelView: TextView? = null
    private var counterView: TextView? = null
    private var prevBtn: TextView? = null
    private var nextBtn: TextView? = null
    private var expandBtn: TextView? = null

    private var playlist: List<YouTubeVideoItem> = emptyList()
    private var currentIndex: Int = 0
    private var isExpanded: Boolean = false

    fun show(videos: List<YouTubeVideoItem>) {
        val cleanList = videos.filter { YouTubeSearchClient.isValidVideoId(it.videoId) }
        if (cleanList.isEmpty()) return
        playlist = cleanList
        currentIndex = 0

        if (rootView == null) {
            createWindow()
        }
        loadCurrentVideo()
    }

    /**
     * Updates the prev/next search queue without interrupting or reloading the currently playing video.
     */
    fun updatePlaylistKeepCurrent(videos: List<YouTubeVideoItem>) {
        val cleanList = videos.filter { YouTubeSearchClient.isValidVideoId(it.videoId) }
        if (cleanList.isEmpty() || rootView == null) return
        val activeId = currentVideo()?.videoId
        playlist = cleanList
        currentIndex = if (activeId != null) {
            cleanList.indexOfFirst { it.videoId == activeId }.takeIf { it >= 0 } ?: 0
        } else 0
        counterView?.text = "${currentIndex + 1}/${playlist.size}"
        val hasMany = playlist.size > 1
        prevBtn?.alpha = if (hasMany) 1f else 0.4f
        nextBtn?.alpha = if (hasMany) 1f else 0.4f
    }

    fun dismiss() {
        val wv = webView
        webView = null
        if (wv != null) {
            runCatching {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.onPause()
                wv.removeJavascriptInterface("DolphinYT")
                wv.destroy()
            }
        }
        rootView?.let { runCatching { windowManager.removeView(it) } }
        rootView = null
        layoutParams = null
        playerContainer = null
        statusBanner = null
        errorOverlay = null
        errorText = null
        titleView = null
        channelView = null
        counterView = null
        prevBtn = null
        nextBtn = null
        expandBtn = null
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createWindow() {
        val playerWidthDp = if (isExpanded) 336 else 284
        val playerHeightDp = (playerWidthDp * 9f / 16f).roundToInt()

        val params = WindowManager.LayoutParams(
            dp(playerWidthDp),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(92)
        }
        layoutParams = params

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F2041336"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1.6f), Color.parseColor("#FFD54F"))
            }
            elevation = dp(14).toFloat()
        }

        // 1. Draggable Header Bar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60A255E"))
                cornerRadii = floatArrayOf(
                    dp(15).toFloat(), dp(15).toFloat(),
                    dp(15).toFloat(), dp(15).toFloat(),
                    0f, 0f, 0f, 0f,
                )
            }
        }
        attachDragListener(header, params)

        val badge = TextView(context).apply {
            text = "▶"
            setTextColor(Color.parseColor("#FF4D4D"))
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, dp(6), 0)
        }
        header.addView(badge)

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleTv = TextView(context).apply {
            text = "Dolphin YouTube"
            setTextColor(Color.parseColor("#FFD54F"))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val channelTv = TextView(context).apply {
            text = "Iriko irashaka..."
            setTextColor(Color.parseColor("#BFD7FF"))
            textSize = 10.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(titleTv)
        titleCol.addView(channelTv)
        header.addView(titleCol)
        titleView = titleTv
        channelView = channelTv

        val resizeBtn = makeIconButton("⤢", "Expand or shrink") {
            toggleExpandedSize()
        }
        expandBtn = resizeBtn
        header.addView(resizeBtn)

        val closeBtn = makeIconButton("×", "Close YouTube player") {
            dismiss()
        }
        header.addView(closeBtn)
        card.addView(header)

        // 2. 16:9 YouTube Player Frame
        val frame = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#020E2B"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(playerHeightDp),
            )
        }
        playerContainer = frame

        val wv = WebView(context).apply {
            setBackgroundColor(Color.parseColor("#020E2B"))
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString().orEmpty()
                    if (url.startsWith("https://www.youtube.com/embed/") ||
                        url.startsWith("https://www.youtube-nocookie.com/embed/") ||
                        url.startsWith("https://m.youtube.com/")
                    ) {
                        return false
                    }
                    // Open external YouTube links cleanly in the official YouTube app/browser
                    currentVideo()?.let { YouTubeSearchClient.openVideoOnYouTube(context, it.videoId) }
                    return true
                }
            }
            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun onReady() {
                        mainHandler.post {
                            statusBanner?.visibility = View.GONE
                        }
                    }

                    @JavascriptInterface
                    fun onError(code: String) {
                        mainHandler.post {
                            showEmbedFallback(code)
                        }
                    }
                },
                "DolphinYT",
            )
        }
        frame.addView(wv)
        webView = wv

        val loadingTv = TextView(context).apply {
            text = "Iriko irategura YouTube..."
            setTextColor(Color.parseColor("#F0F6FF"))
            textSize = 11.5f
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#B0020E2B"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        frame.addView(loadingTv)
        statusBanner = loadingTv

        // Fallback overlay when a specific video blocks in-app embedding (Error 101 / 150 / 153)
        val errBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.parseColor("#F0041336"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        val errMsg = TextView(context).apply {
            text = "Iyi video ntiyemera kuvuzwa mukadirisha. Fyonda hasi uyifungure muri YouTube."
            setTextColor(Color.parseColor("#F0F6FF"))
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }
        errBox.addView(errMsg)
        errorText = errMsg

        val errBtnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        errBtnRow.addView(
            makePillButton("Fungura YouTube", "#0052CC", "#00E5FF") {
                currentVideo()?.let { YouTubeSearchClient.openVideoOnYouTube(context, it.videoId) }
            }
        )
        if (playlist.size > 1) {
            errBtnRow.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
            errBtnRow.addView(
                makePillButton("Ikurikira »", "#1A3A70", "#FFD54F") {
                    switchVideo(1)
                }
            )
        }
        errBox.addView(errBtnRow)
        frame.addView(errBox)
        errorOverlay = errBox
        card.addView(frame)

        // 3. Compact Bottom Control Bar (48dp touch targets)
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60A255E"))
                cornerRadii = floatArrayOf(
                    0f, 0f,
                    0f, 0f,
                    dp(15).toFloat(), dp(15).toFloat(),
                    dp(15).toFloat(), dp(15).toFloat(),
                )
            }
        }
        val prev = makeIconButton("«", "Previous song") { switchVideo(-1) }
        val counter = TextView(context).apply {
            text = "1/${playlist.size}"
            setTextColor(Color.parseColor("#FFD54F"))
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(4), 0)
        }
        val next = makeIconButton("»", "Next song") { switchVideo(1) }
        controls.addView(prev)
        controls.addView(counter)
        controls.addView(next)
        prevBtn = prev
        counterView = counter
        nextBtn = next

        controls.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })

        val openYtBtn = makePillButton("↗ YouTube", "#0A3A8A", "#00E5FF") {
            currentVideo()?.let { YouTubeSearchClient.openVideoOnYouTube(context, it.videoId) }
        }
        controls.addView(openYtBtn)
        card.addView(controls)

        runCatching {
            windowManager.addView(card, params)
            rootView = card
        }
    }

    private fun currentVideo(): YouTubeVideoItem? = playlist.getOrNull(currentIndex)

    private fun loadCurrentVideo() {
        val video = currentVideo() ?: return
        titleView?.text = video.title
        channelView?.text = buildString {
            append(video.channel.ifBlank { "YouTube" })
            if (video.durationText.isNotBlank()) append(" · ${video.durationText}")
        }
        counterView?.text = "${currentIndex + 1}/${playlist.size}"
        val hasMany = playlist.size > 1
        prevBtn?.alpha = if (hasMany) 1f else 0.4f
        nextBtn?.alpha = if (hasMany) 1f else 0.4f
        errorOverlay?.visibility = View.GONE
        statusBanner?.visibility = View.VISIBLE

        val html = YouTubeSearchClient.buildEmbedHtml(video.videoId)
        webView?.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "UTF-8", null)
    }

    private fun switchVideo(delta: Int) {
        if (playlist.size <= 1) return
        currentIndex = (currentIndex + delta + playlist.size) % playlist.size
        loadCurrentVideo()
    }

    private fun showEmbedFallback(code: String) {
        statusBanner?.visibility = View.GONE
        errorText?.text = when (code) {
            "101", "150" -> "Nyir'iyi ndirimbo ntiyemera ko ivuzwa mu kadirisha. Fyonda hasi uyifungure muri YouTube canke ujye ku yikurikira."
            else -> "Ntivyashobotse kuyivuza mu kadirisha (Error $code). Fyonda hasi uyifungure kuri YouTube."
        }
        errorOverlay?.visibility = View.VISIBLE
    }

    private fun toggleExpandedSize() {
        val root = rootView ?: return
        val params = layoutParams ?: return
        val frame = playerContainer ?: return
        isExpanded = !isExpanded
        val widthDp = if (isExpanded) 336 else 284
        val heightDp = (widthDp * 9f / 16f).roundToInt()
        params.width = dp(widthDp)
        frame.layoutParams = (frame.layoutParams as LinearLayout.LayoutParams).apply {
            height = dp(heightDp)
        }
        expandBtn?.text = if (isExpanded) "⤡" else "⤢"
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(handle: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).roundToInt()
                    params.y = (initialY + (event.rawY - touchY).roundToInt()).coerceAtLeast(dp(16))
                    rootView?.let { runCatching { windowManager.updateViewLayout(it, params) } }
                    true
                }
                else -> false
            }
        }
    }

    private fun makeIconButton(symbol: String, desc: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = symbol
            contentDescription = desc
            setTextColor(Color.parseColor("#F0F6FF"))
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            setOnClickListener { onClick() }
        }

    private fun makePillButton(label: String, bgHex: String, strokeHex: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#F0F6FF"))
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
            setOnClickListener { onClick() }
        }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).roundToInt()

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).roundToInt()
}
