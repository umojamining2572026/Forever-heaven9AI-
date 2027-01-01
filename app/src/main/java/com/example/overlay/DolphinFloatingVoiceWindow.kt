package com.example.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/**
 * Compact floating Voice Agent window separate from the floating text chat card.
 * Allows opening, minimizing back to the floating Mic orb, closing, switching speech
 * languages (Auto / Kirundi / English / French), speaking commands, and interrupting/cancelling
 * running autonomous tasks cleanly.
 */
class DolphinFloatingVoiceWindow(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onStartOrStopListening: () -> Unit,
    private val onCancelTaskAndSpeech: () -> Unit,
    private val onMinimizeToBubble: () -> Unit,
    private val onCloseWindow: () -> Unit,
    private val onLanguageSelected: (String) -> Unit,
) {
    private var rootView: View? = null
    private var statusBadgeView: TextView? = null
    private var transcriptView: TextView? = null
    private var micActionBtn: Button? = null
    private var langButtons: Map<String, Button> = emptyMap()
    private var currentLangCode: String = "auto"
    private var isListeningState: Boolean = false

    val isShowing: Boolean
        get() = rootView != null

    fun show(
        initialLangCode: String = "auto",
        listening: Boolean = false,
        statusText: String = "Ready · Vuga mu Kirundi, EN, canke FR",
        transcript: String = "",
    ) {
        currentLangCode = initialLangCode.ifBlank { "auto" }
        isListeningState = listening
        if (rootView != null) {
            updateState(listening, statusText, transcript)
            return
        }

        val widthPx = minOf(context.resources.displayMetrics.widthPixels - dp(36), dp(340)).coerceAtLeast(dp(250))
        val params = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(92)
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            elevation = dp(14).toFloat()
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                orientation = GradientDrawable.Orientation.TL_BR
                colors = intArrayOf(Color.parseColor("#04142E"), Color.parseColor("#0C1E42"))
                setStroke(dp(2), Color.parseColor("#00E5FF"))
            }
        }

        // Draggable Header with Minimize & Close buttons
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(context).apply {
            text = "DOLPHIN VOICE"
            setTextColor(Color.parseColor("#00E5FF"))
            textSize = 13f
            letterSpacing = 0.08f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val minBtn = Button(context).apply {
            text = "−"
            contentDescription = "Minimize voice window"
            setTextColor(Color.parseColor("#BAE6FD"))
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
            setOnClickListener {
                dismiss()
                onMinimizeToBubble()
            }
        }
        val closeBtn = Button(context).apply {
            text = "✕"
            contentDescription = "Close voice window"
            setTextColor(Color.parseColor("#FB7185"))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(48)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
            setOnClickListener {
                dismiss()
                onCloseWindow()
            }
        }
        header.addView(titleView)
        header.addView(minBtn)
        header.addView(closeBtn)
        attachDragHandle(header, container, params)
        container.addView(header)

        // Language selector row: Auto / Kirundi / English / French
        val langRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4); bottomMargin = dp(6) }
        }
        val createdLangBtns = linkedMapOf<String, Button>()
        listOf("auto" to "Auto", "rn" to "Kirundi", "en" to "EN", "fr" to "FR").forEach { (code, label) ->
            val btn = Button(context).apply {
                text = label
                isAllCaps = false
                textSize = 11f
                minWidth = 0
                minimumWidth = 0
                minHeight = dp(48)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    marginEnd = if (code != "fr") dp(4) else 0
                }
                setOnClickListener {
                    currentLangCode = code
                    refreshLangChips()
                    onLanguageSelected(code)
                }
            }
            createdLangBtns[code] = btn
            langRow.addView(btn)
        }
        langButtons = createdLangBtns
        refreshLangChips()
        container.addView(langRow)

        val statusView = TextView(context).apply {
            text = statusText
            setTextColor(Color.parseColor("#34D399"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(4) }
        }
        statusBadgeView = statusView
        container.addView(statusView)

        val transcriptTv = TextView(context).apply {
            text = transcript.ifBlank { "Fyonda Vuga canke uvuge 'Stop / Hagarika' kugira uhagarike igikorwa." }
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12.5f
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#0A1A38"))
                setStroke(dp(1), Color.parseColor("#1E3A6D"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) }
        }
        transcriptView = transcriptTv
        container.addView(transcriptTv)

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val speakBtn = Button(context).apply {
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { onStartOrStopListening() }
        }
        micActionBtn = speakBtn

        val cancelBtn = Button(context).apply {
            text = "Hagarika"
            contentDescription = "Interrupt or cancel active task and voice"
            isAllCaps = false
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFE4E6"))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#881337"))
                setStroke(dp(1), Color.parseColor("#FB7185"))
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
            setPadding(dp(14), dp(4), dp(14), dp(4))
            setOnClickListener { onCancelTaskAndSpeech() }
        }
        actionsRow.addView(speakBtn)
        actionsRow.addView(cancelBtn)
        container.addView(actionsRow)

        updateState(listening, statusText, transcript)

        runCatching {
            windowManager.addView(container, params)
            rootView = container
        }
    }

    fun updateState(
        listening: Boolean,
        statusText: String? = null,
        transcript: String? = null,
    ) {
        isListeningState = listening
        statusBadgeView?.apply {
            text = statusText ?: if (listening) "Listening (En / Rn / Fr)..." else "Voice Agent Ready"
            setTextColor(if (listening) Color.parseColor("#FBBF24") else Color.parseColor("#34D399"))
        }
        if (!transcript.isNullOrBlank()) {
            transcriptView?.text = transcript
        }
        micActionBtn?.apply {
            text = if (listening) "⏹ Ohereza" else "🎙 Vuga"
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(if (listening) Color.parseColor("#B45309") else Color.parseColor("#0284C7"))
                setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
        }
    }

    fun dismiss() {
        rootView?.let { runCatching { windowManager.removeView(it) } }
        rootView = null
        statusBadgeView = null
        transcriptView = null
        micActionBtn = null
        langButtons = emptyMap()
    }

    private fun refreshLangChips() {
        val selected = currentLangCode.lowercase(Locale.ROOT)
        langButtons.forEach { (code, btn) ->
            val isActive = selected == code
            btn.setTextColor(if (isActive) Color.parseColor("#00E5FF") else Color.parseColor("#94A3B8"))
            btn.background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(if (isActive) Color.parseColor("#0F2957") else Color.parseColor("#0A1936"))
                setStroke(dp(1), Color.parseColor(if (isActive) "#00E5FF" else "#1E3A6D"))
            }
        }
    }

    private fun attachDragHandle(
        handle: View,
        targetView: View,
        params: WindowManager.LayoutParams,
    ) {
        var initX = 0
        var initY = 0
        var downX = 0f
        var downY = 0f
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    downX = event.rawX
                    downY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX + (event.rawX - downX).toInt()
                    params.y = initY + (event.rawY - downY).toInt()
                    runCatching { windowManager.updateViewLayout(targetView, params) }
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
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()
}
