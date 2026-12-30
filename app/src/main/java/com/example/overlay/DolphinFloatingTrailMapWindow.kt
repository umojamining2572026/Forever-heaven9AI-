package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.MainActivity
import com.example.location.DolphinLocationTrackingService
import com.example.location.LocationPoint
import com.example.location.LocationTrailStore
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Compact, draggable, 100% offline floating mini-map overlay window for Dolphin GPS.
 * Draws the user's real GPS route trail on a hardware-accelerated Canvas with zero internet required,
 * supporting + / - zoom buttons, pinch-to-zoom, drag-pan, fit-trail, and 12h session countdown.
 */
class DolphinFloatingTrailMapWindow(
    private val context: Context,
    private val windowManager: WindowManager,
) {
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var mapCanvas: OfflineTrailCanvasView? = null
    private var statusDot: View? = null
    private var timerText: TextView? = null
    private var metricsText: TextView? = null
    private var zoomBadge: TextView? = null
    private var toggleTrackBtn: TextView? = null
    private var scope: CoroutineScope? = null
    private var tickerJob: Job? = null

    fun show() {
        LocationTrailStore.hydrate(context)
        if (rootView != null) {
            refreshHeaderAndMetrics()
            mapCanvas?.invalidate()
            return
        }

        val widthPx = dp(276)
        val params = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(96)
        }
        layoutParams = params

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F0041336"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1.6f), Color.parseColor("#FFD54F"))
            }
            elevation = dp(12).toFloat()
        }

        // 1. Draggable Header Bar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(6), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60A255E"))
                cornerRadii = floatArrayOf(
                    dp(17).toFloat(), dp(17).toFloat(),
                    dp(17).toFloat(), dp(17).toFloat(),
                    0f, 0f, 0f, 0f,
                )
            }
        }
        attachDragListener(header, params)

        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FFD54F"))
            }
        }.also { statusDot = it }
        header.addView(dot, LinearLayout.LayoutParams(dp(9), dp(9)).apply {
            marginEnd = dp(6)
        })

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val titleTv = TextView(context).apply {
            text = "Dolphin GPS · Offline"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val timerTv = TextView(context).apply {
            text = "12h Offline · Iteguye"
            setTextColor(Color.parseColor("#FFE082"))
            textSize = 9.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }.also { timerText = it }
        titleCol.addView(titleTv)
        titleCol.addView(timerTv)
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val expandBtn = smallHeaderButton("↗", "#38BDF8") {
            runCatching {
                context.startActivity(
                    Intent(context, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(MainActivity.EXTRA_OPEN_LOCATION_TRACKER, true)
                    }
                )
            }
        }
        val closeBtn = smallHeaderButton("×", "#FB7185") { dismiss() }
        header.addView(expandBtn, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(4) })
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
        card.addView(header)

        // 2. Interactive 100% Offline Vector Mini-Map Canvas
        val mapContainer = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#041336"))
        }
        val canvas = OfflineTrailCanvasView(context) { newZoom ->
            zoomBadge?.text = "Z$newZoom"
        }.also { mapCanvas = it }
        mapContainer.addView(
            canvas,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(178)),
        )

        val compassChip = TextView(context).apply {
            text = "N"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFD54F"))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC041336"))
                setStroke(dp(1), Color.parseColor("#9938BDF8"))
            }
        }
        mapContainer.addView(
            compassChip,
            FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(6)
                marginEnd = dp(6)
            },
        )

        val offlineBadge = TextView(context).apply {
            text = "NO INTERNET OK"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 8.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC041336"))
                cornerRadius = dp(99).toFloat()
                setStroke(dp(1), Color.parseColor("#8834D399"))
            }
        }
        mapContainer.addView(
            offlineBadge,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                topMargin = dp(6)
                marginStart = dp(6)
            },
        )
        card.addView(mapContainer)

        // 3. Metrics + Zoom Controls Bar
        val metricsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(4))
        }
        val mText = TextView(context).apply {
            text = "Ahantu 0 · 0 m"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }.also { metricsText = it }
        metricsRow.addView(mText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val zBadge = TextView(context).apply {
            text = "Z${canvas.getZoomLevel()}"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }.also { zoomBadge = it }
        metricsRow.addView(zBadge)
        card.addView(metricsRow)

        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(8))
        }

        val minusBtn = pillButton("−", "#0F2B6B", "#FFFFFF", "#FFD54F") {
            mapCanvas?.changeZoom(-1)
        }
        val plusBtn = pillButton("+", "#0F2B6B", "#FFFFFF", "#FFD54F") {
            mapCanvas?.changeZoom(1)
        }
        val fitBtn = pillButton("◎", "#0F2B6B", "#38BDF8", "#38BDF8") {
            mapCanvas?.fitToTrail()
        }
        val toggleBtn = pillButton("Tangura", "#FFD54F", "#041336", "#FFD54F") {
            if (LocationTrailStore.isTracking.value) {
                DolphinLocationTrackingService.stop(context)
                Toast.makeText(context, "Dolphin GPS yahagaze.", Toast.LENGTH_SHORT).show()
            } else {
                val ok = DolphinLocationTrackingService.start(context)
                Toast.makeText(
                    context,
                    if (ok) "Dolphin yatangiye (12h Offline GPS)!" else "Emera uburenganzira bwa GPS muri app.",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            refreshHeaderAndMetrics()
        }.also { toggleTrackBtn = it }

        controlsRow.addView(minusBtn, LinearLayout.LayoutParams(dp(38), dp(34)).apply { marginEnd = dp(5) })
        controlsRow.addView(plusBtn, LinearLayout.LayoutParams(dp(38), dp(34)).apply { marginEnd = dp(5) })
        controlsRow.addView(fitBtn, LinearLayout.LayoutParams(dp(38), dp(34)).apply { marginEnd = dp(6) })
        controlsRow.addView(toggleBtn, LinearLayout.LayoutParams(0, dp(34), 1f))
        card.addView(controlsRow)

        rootView = card
        runCatching {
            windowManager.addView(card, params)
        }.onFailure {
            rootView = null
            return
        }

        startObserving()
        refreshHeaderAndMetrics()
    }

    private fun startObserving() {
        scope?.cancel()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch {
            LocationTrailStore.points.collectLatest { list ->
                mapCanvas?.setTrail(list)
                refreshHeaderAndMetrics()
            }
        }
        s.launch {
            LocationTrailStore.isTracking.collectLatest {
                refreshHeaderAndMetrics()
            }
        }
        tickerJob?.cancel()
        tickerJob = s.launch {
            while (true) {
                refreshHeaderAndMetrics()
                delay(20_000L)
            }
        }
    }

    private fun refreshHeaderAndMetrics() {
        val list = LocationTrailStore.points.value
        val tracking = LocationTrailStore.isTracking.value
        val remaining = LocationTrailStore.remainingSessionMs()
        val dist = LocationTrailStore.computeTotalDistanceMeters(list)

        (statusDot?.background as? GradientDrawable)?.setColor(
            Color.parseColor(if (tracking) "#34D399" else "#FFD54F")
        )
        timerText?.text = if (tracking && remaining > 0L) {
            "Irakora · Hasigaye ${LocationTrailStore.formatRemainingDuration(remaining)}"
        } else {
            "12h Offline GPS · Iteguye"
        }
        timerText?.setTextColor(Color.parseColor(if (tracking) "#6EE7B7" else "#FFE082"))
        metricsText?.text = "Ahantu ${list.size} · ${LocationTrailStore.formatDistance(dist)}"

        val btn = toggleTrackBtn ?: return
        btn.text = if (tracking) "Hagarika" else "Tangura"
        btn.setTextColor(Color.parseColor(if (tracking) "#FFFFFF" else "#041336"))
        btn.background = GradientDrawable().apply {
            setColor(Color.parseColor(if (tracking) "#9F1239" else "#FFD54F"))
            cornerRadius = dp(10).toFloat()
        }
    }

    fun dismiss() {
        tickerJob?.cancel()
        tickerJob = null
        scope?.cancel()
        scope = null
        rootView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        rootView = null
        mapCanvas = null
    }

    private fun smallHeaderButton(label: String, textColorHex: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(textColorHex))
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#331E3A8A"))
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { onClick() }
        }

    private fun pillButton(
        label: String,
        bgHex: String,
        textHex: String,
        strokeHex: String,
        onClick: () -> Unit,
    ): TextView =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(textHex))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
            setOnClickListener { onClick() }
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(handle: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    // Since gravity is TOP|END, moving right decreases x
                    params.x = (initialX - (event.rawX - touchX)).roundToInt().coerceAtLeast(0)
                    params.y = (initialY + (event.rawY - touchY)).roundToInt().coerceAtLeast(0)
                    rootView?.let { runCatching { windowManager.updateViewLayout(it, params) } }
                    true
                }
                else -> false
            }
        }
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

    /**
     * Pure native Android Canvas offline coordinate map view.
     * Supports zoom buttons, pinch-to-zoom, drag-pan, dynamic scale bar, radar grid, and gold route trail.
     */
    private class OfflineTrailCanvasView(
        context: Context,
        private val onZoomChanged: (Int) -> Unit,
    ) : View(context) {
        private var trail: List<LocationPoint> = emptyList()
        private var centerLat = -3.3822
        private var centerLng = 29.3644
        private var zoom = 15
        private var autoCenteredOnce = false

        private var lastTouchX = 0f
        private var lastTouchY = 0f
        private var isPanning = false
        private var pinchAccumulator = 1f

        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2A38BDF8")
            strokeWidth = 1.5f
            style = Paint.Style.STROKE
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#24FFD54F")
            strokeWidth = 1.5f
            style = Paint.Style.STROKE
        }
        private val glowTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#55FFD54F")
            strokeWidth = 12f
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD54F")
            strokeWidth = 5f
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        private val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#041336")
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        }
        private val scalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD54F")
            strokeWidth = 4f
        }
        private val path = Path()

        private val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    pinchAccumulator *= detector.scaleFactor
                    if (pinchAccumulator > 1.25f) {
                        changeZoom(1)
                        pinchAccumulator = 1f
                    } else if (pinchAccumulator < 0.78f) {
                        changeZoom(-1)
                        pinchAccumulator = 1f
                    }
                    return true
                }
            },
        )

        fun setTrail(points: List<LocationPoint>) {
            trail = points
            val latest = points.lastOrNull()
            if (latest != null && !autoCenteredOnce) {
                centerLat = latest.lat.coerceIn(-85.0, 85.0)
                centerLng = latest.lng.coerceIn(-180.0, 180.0)
                autoCenteredOnce = true
                if (points.size >= 2) fitToTrail() else {
                    zoom = 16
                    onZoomChanged(zoom)
                }
            }
            invalidate()
        }

        fun getZoomLevel(): Int = zoom

        fun changeZoom(delta: Int) {
            val next = (zoom + delta).coerceIn(3, 19)
            if (next != zoom) {
                zoom = next
                onZoomChanged(zoom)
                invalidate()
            }
        }

        fun fitToTrail() {
            val latest = trail.lastOrNull()
            if (latest == null) {
                zoom = 7
                onZoomChanged(zoom)
                invalidate()
                return
            }
            if (trail.size == 1) {
                centerLat = latest.lat.coerceIn(-85.0, 85.0)
                centerLng = latest.lng.coerceIn(-180.0, 180.0)
                zoom = 16
                onZoomChanged(zoom)
                invalidate()
                return
            }
            val minLa = trail.minOf { it.lat }
            val maxLa = trail.maxOf { it.lat }
            val minLo = trail.minOf { it.lng }
            val maxLo = trail.maxOf { it.lng }
            centerLat = ((minLa + maxLa) / 2.0).coerceIn(-85.0, 85.0)
            centerLng = ((minLo + maxLo) / 2.0).coerceIn(-180.0, 180.0)
            val span = max(maxLa - minLa, maxLo - minLo)
            zoom = when {
                span < 0.002 -> 17
                span < 0.008 -> 16
                span < 0.025 -> 14
                span < 0.08 -> 12
                span < 0.3 -> 10
                else -> 8
            }
            onZoomChanged(zoom)
            invalidate()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = event.x
                    lastTouchY = event.y
                    isPanning = true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isPanning && !scaleDetector.isInProgress) {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        lastTouchX = event.x
                        lastTouchY = event.y
                        val cx = lng2x(centerLng, zoom) - dx / 256.0
                        val cy = lat2y(centerLat, zoom) - dy / 256.0
                        centerLng = x2lng(cx, zoom).coerceIn(-180.0, 180.0)
                        centerLat = y2lat(cy, zoom).coerceIn(-85.0, 85.0)
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isPanning = false
                    pinchAccumulator = 1f
                }
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)
            val midX = w / 2f
            val midY = h / 2f

            // Background radial royal navy gradient
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    midX,
                    midY,
                    max(w, h) * 0.72f,
                    Color.parseColor("#0B2A6B"),
                    Color.parseColor("#030E29"),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w, h, bgPaint)

            // Grid lines + radar rings
            val step = 64f
            var gx = midX % step
            while (gx < w) {
                canvas.drawLine(gx, 0f, gx, h, gridPaint)
                gx += step
            }
            var gy = midY % step
            while (gy < h) {
                canvas.drawLine(0f, gy, w, gy, gridPaint)
                gy += step
            }
            canvas.drawCircle(midX, midY, step * 0.9f, ringPaint)
            canvas.drawCircle(midX, midY, step * 1.9f, ringPaint)
            canvas.drawCircle(midX, midY, step * 3.0f, ringPaint)

            val cx = lng2x(centerLng, zoom)
            val cy = lat2y(centerLat, zoom)

            if (trail.isNotEmpty()) {
                if (trail.size >= 2) {
                    path.reset()
                    trail.forEachIndexed { idx, p ->
                        val px = midX + ((lng2x(p.lng, zoom) - cx) * 256.0).toFloat()
                        val py = midY + ((lat2y(p.lat, zoom) - cy) * 256.0).toFloat()
                        if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    canvas.drawPath(path, glowTrailPaint)
                    canvas.drawPath(path, trailPaint)
                }

                trail.forEachIndexed { idx, p ->
                    val px = midX + ((lng2x(p.lng, zoom) - cx) * 256.0).toFloat()
                    val py = midY + ((lat2y(p.lat, zoom) - cy) * 256.0).toFloat()
                    val isLast = idx == trail.lastIndex
                    val isFirst = idx == 0 && trail.size > 1
                    if (isLast) {
                        dotFill.color = Color.parseColor("#4434D399")
                        canvas.drawCircle(px, py, 22f, dotFill)
                    }
                    dotFill.color = when {
                        isLast -> Color.parseColor("#34D399")
                        isFirst -> Color.parseColor("#38BDF8")
                        else -> Color.parseColor("#FFD54F")
                    }
                    val radius = if (isLast) 11f else if (isFirst) 8f else 5f
                    canvas.drawCircle(px, py, radius, dotFill)
                    canvas.drawCircle(px, py, radius, dotStroke)
                }

                val latest = trail.last()
                val coordLabel = String.format(Locale.US, "%.4f, %.4f", latest.lat, latest.lng)
                canvas.drawText(coordLabel, 14f, h - 16f, labelPaint)
            } else {
                val hint = "Fyonda Tangura (GPS)"
                val tw = labelPaint.measureText(hint)
                canvas.drawText(hint, midX - tw / 2f, midY + 8f, labelPaint)
            }

            // Dynamic scale bar (bottom-right)
            val mpp = 156543.03392 * cos(centerLat * PI / 180.0) / 2.0.pow(zoom.toDouble())
            val meters = mpp * 84.0
            val scaleTxt = if (meters >= 1000.0) {
                String.format(Locale.US, "%.1f km", meters / 1000.0)
            } else {
                String.format(Locale.US, "%d m", max(5, (meters / 5.0).roundToInt() * 5))
            }
            val barRight = w - 16f
            val barLeft = barRight - 84f
            val barY = h - 18f
            canvas.drawLine(barLeft, barY, barRight, barY, scalePaint)
            val stw = labelPaint.measureText(scaleTxt)
            canvas.drawText(scaleTxt, barRight - stw, barY - 8f, labelPaint)
        }

        private fun lng2x(lo: Double, z: Int): Double = ((lo + 180.0) / 360.0) * 2.0.pow(z.toDouble())
        private fun x2lng(x: Double, z: Int): Double = (x / 2.0.pow(z.toDouble())) * 360.0 - 180.0
        private fun lat2y(la: Double, z: Int): Double {
            val r = la.coerceIn(-85.0, 85.0) * PI / 180.0
            return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * 2.0.pow(z.toDouble())
        }
        private fun y2lat(y: Double, z: Int): Double {
            val n = PI - 2.0 * PI * y / 2.0.pow(z.toDouble())
            return 180.0 / PI * atan(0.5 * (exp(n) - exp(-n)))
        }
    }
}
