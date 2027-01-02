package com.example.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.auth.AgentExecutionLogStore
import com.example.auth.IntruderGuardStore
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.util.Locale

data class VisibleScreenSnapshot(
    val packageName: String,
    val visibleTexts: List<String>,
    val clickableLabels: List<String>,
    val editableHints: List<String>,
    val toggleStates: List<String> = emptyList(),
) {
    fun toCompactSummary(): String = buildString {
        append("App iri imbere: ${packageName.ifBlank { "unknown" }}.")
        if (clickableLabels.isNotEmpty()) {
            append("\nButo ziboneka: ${clickableLabels.take(14).joinToString(", ")}.")
        }
        if (toggleStates.isNotEmpty()) {
            append("\nIbicanwa/ibizimye: ${toggleStates.take(8).joinToString(", ")}.")
        }
        if (visibleTexts.isNotEmpty()) {
            append("\nAmagambo aboneka: ${visibleTexts.take(18).joinToString(" | ").take(520)}")
        }
        if (editableHints.isNotEmpty()) {
            append("\nAhantu ho kwandika: ${editableHints.take(5).joinToString(", ")}.")
        }
    }
}

/**
 * Opt-in Accessibility engine implementing Dolphin Eyes (visible screen understanding)
 * and Dolphin Hands (tapping, scrolling, typing, navigation, and real UI state verification).
 *
 * Always targets the real underlying TYPE_APPLICATION window (skipping Dolphin's own floating
 * overlay window), never reads password fields, and only runs when explicitly invoked by the owner.
 */
class DolphinAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {
        // Lightweight by design: inspect the screen ONLY on explicit owner commands.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instanceRef?.get() === this) instanceRef = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instanceRef?.get() === this) instanceRef = null
        super.onDestroy()
    }

    /**
     * Resolves the real app window behind Dolphin's floating overlay bubbles/card.
     * Using raw [rootInActiveWindow] often returns the Dolphin overlay itself or null.
     */
    private fun findTargetAppRoot(): AccessibilityNodeInfo? {
        val ownPkg = packageName
        val interactiveWindows = runCatching { windows }.getOrNull().orEmpty()
        val orderedAppWindows = interactiveWindows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root != null }
            .sortedByDescending { it.layer }

        val nonSelf = orderedAppWindows.firstOrNull { win ->
            win.root?.packageName?.toString()?.let { it != ownPkg } == true
        }?.root
        if (nonSelf != null) return nonSelf

        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        if (activeRoot != null && activeRoot.packageName?.toString() != ownPkg) {
            return activeRoot
        }

        // Fall back to any visible application window (e.g., if the owner is inside Dolphin itself)
        return orderedAppWindows.firstOrNull()?.root ?: activeRoot
    }

    private fun extractNodeLabel(node: AccessibilityNodeInfo): String {
        val direct = node.text?.toString()?.trim().orEmpty()
        if (direct.isNotBlank()) return direct
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (desc.isNotBlank()) return desc
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val tip = node.tooltipText?.toString()?.trim().orEmpty()
            if (tip.isNotBlank()) return tip
        }
        return ""
    }

    private fun collectCombinedLabel(node: AccessibilityNodeInfo, maxDepth: Int = 2): String {
        val parts = LinkedHashSet<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > maxDepth || n.isPassword || parts.size >= 3) return
            val label = extractNodeLabel(n)
            if (label.isNotBlank() && label.length <= 60) {
                parts.add(label)
            }
            for (i in 0 until n.childCount) {
                walk(n.getChild(i), depth + 1)
            }
        }
        walk(node, 0)
        return parts.joinToString(" ").trim()
    }

    private fun captureVisibleScreen(): VisibleScreenSnapshot? {
        val root = findTargetAppRoot() ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val texts = LinkedHashSet<String>()
        val clickables = LinkedHashSet<String>()
        val editables = LinkedHashSet<String>()
        val toggles = LinkedHashSet<String>()

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 20 || (texts.size >= 60 && clickables.size >= 35)) return
            if (node.isPassword) return // Never inspect password inputs!

            val directLabel = extractNodeLabel(node)
            val effectiveLabel = if (directLabel.isNotBlank()) {
                directLabel
            } else if (node.isClickable) {
                collectCombinedLabel(node, maxDepth = 2)
            } else {
                ""
            }

            if (effectiveLabel.isNotBlank() && effectiveLabel.length <= 120) {
                if (node.isClickable && clickables.size < 35) {
                    clickables.add(effectiveLabel)
                } else if (texts.size < 60) {
                    texts.add(effectiveLabel)
                }
            }

            if (node.isCheckable && toggles.size < 16) {
                val parentLabel = node.parent?.let { collectCombinedLabel(it, maxDepth = 1) }.orEmpty()
                val name = effectiveLabel.ifBlank { parentLabel }.take(50)
                if (name.isNotBlank()) {
                    val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        node.stateDescription?.toString()?.trim().orEmpty()
                    } else {
                        ""
                    }
                    @Suppress("DEPRECATION")
                    val state = stateDesc.ifBlank { if (node.isChecked) "ON" else "OFF" }
                    toggles.add("$name: $state")
                }
            }

            if (node.isEditable && editables.size < 12) {
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString()?.trim().orEmpty()
                } else {
                    ""
                }.ifBlank { effectiveLabel.ifBlank { "Text field" } }
                editables.add(hint.take(50))
            }

            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }
        walk(root, 0)
        return VisibleScreenSnapshot(
            packageName = pkg,
            visibleTexts = texts.toList(),
            clickableLabels = clickables.toList(),
            editableHints = editables.toList(),
            toggleStates = toggles.toList(),
        )
    }

    private fun performTapAt(x: Float, y: Float): Boolean {
        if (x <= 0f || y <= 0f) return false
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 90L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun performSwipeDirectionInternal(direction: String): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat().coerceAtLeast(300f)
        val h = dm.heightPixels.toFloat().coerceAtLeast(600f)
        val (sx, sy, ex, ey) = when (direction.trim().lowercase(Locale.ROOT)) {
            "left" -> listOf(w * 0.82f, h * 0.50f, w * 0.18f, h * 0.50f)
            "right" -> listOf(w * 0.18f, h * 0.50f, w * 0.82f, h * 0.50f)
            "down" -> listOf(w * 0.50f, h * 0.28f, w * 0.50f, h * 0.74f)
            else -> listOf(w * 0.50f, h * 0.74f, w * 0.50f, h * 0.28f) // up / scroll forward
        }
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 280L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun performLongTapAt(x: Float, y: Float): Boolean {
        if (x <= 0f || y <= 0f) return false
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 650L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun performSwipe(forward: Boolean): Boolean =
        performSwipeDirectionInternal(if (forward) "up" else "down")

    private fun clickByLabelInternal(targetLabel: String): Boolean {
        val root = findTargetAppRoot()
        val needle = targetLabel.trim().lowercase(Locale.ROOT)
        if (needle.isBlank()) return false

        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0

        if (root != null) {
            fun evaluate(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > 20) return
                if (!node.isPassword) {
                    val direct = extractNodeLabel(node).lowercase(Locale.ROOT)
                    val combined = if (direct.isBlank() && node.isClickable) {
                        collectCombinedLabel(node, maxDepth = 2).lowercase(Locale.ROOT)
                    } else {
                        ""
                    }
                    val score = when {
                        direct == needle -> 100
                        combined == needle -> 90
                        needle.length >= 2 && direct.startsWith(needle) -> 80
                        needle.length >= 2 && direct.contains(needle) -> 70
                        needle.length >= 3 && combined.contains(needle) -> 60
                        else -> 0
                    } + (if (node.isClickable) 10 else 0)

                    if (score > bestScore) {
                        bestScore = score
                        bestNode = node
                    }
                }
                for (i in 0 until node.childCount) {
                    evaluate(node.getChild(i), depth + 1)
                }
            }
            evaluate(root, 0)
        }

        val matched = bestNode
        if (matched != null) {
            var candidate: AccessibilityNodeInfo? = matched
            var steps = 0
            while (candidate != null && steps < 6) {
                if (candidate.isClickable && candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                candidate = candidate.parent
                steps += 1
            }
            val bounds = Rect()
            matched.getBoundsInScreen(bounds)
            if (!bounds.isEmpty) {
                return performTapAt(bounds.exactCenterX(), bounds.exactCenterY())
            }
        }

        // VISION-ACTION SCREEN FALLBACK: When Accessibility nodes cannot find target button/text on screen,
        // capture screenshot, send to Gemini Vision to get exact (X, Y) coordinates, and perform tap/swipe.
        // Strict max retry counter of 3 attempts to prevent infinite loops.
        return clickByVisionFallbackWithRetry(targetLabel, retryCount = 0)
    }

    private fun clickByVisionFallbackWithRetry(targetLabel: String, retryCount: Int): Boolean {
        if (retryCount >= 3) {
            android.util.Log.w("DolphinAccessibility", "Vision-Action Fallback reached max retry limit (3 attempts) for '$targetLabel'.")
            return false
        }
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat().coerceAtLeast(300f)
        val h = dm.heightPixels.toFloat().coerceAtLeast(600f)

        val coords = DolphinScreenAgent.resolveVisionCoordinatesForLabel(targetLabel, w, h, retryCount)
        if (coords != null) {
            val (x, y) = coords
            val tapped = performTapAt(x, y)
            if (tapped) return true
        }
        return clickByVisionFallbackWithRetry(targetLabel, retryCount + 1)
    }

    private fun longClickByLabelInternal(targetLabel: String): Boolean {
        val root = findTargetAppRoot() ?: return false
        val needle = targetLabel.trim().lowercase(Locale.ROOT)
        if (needle.isBlank()) return false

        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0
        fun evaluate(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 20) return
            if (!node.isPassword) {
                val direct = extractNodeLabel(node).lowercase(Locale.ROOT)
                val combined = if (direct.isBlank() && (node.isClickable || node.isLongClickable)) {
                    collectCombinedLabel(node, maxDepth = 2).lowercase(Locale.ROOT)
                } else {
                    ""
                }
                val score = when {
                    direct == needle -> 100
                    combined == needle -> 90
                    needle.length >= 2 && direct.startsWith(needle) -> 80
                    needle.length >= 2 && direct.contains(needle) -> 70
                    needle.length >= 3 && combined.contains(needle) -> 60
                    else -> 0
                } + (if (node.isLongClickable) 15 else 0)
                if (score > bestScore) {
                    bestScore = score
                    bestNode = node
                }
            }
            for (i in 0 until node.childCount) {
                evaluate(node.getChild(i), depth + 1)
            }
        }
        evaluate(root, 0)
        val matched = bestNode ?: return false
        var candidate: AccessibilityNodeInfo? = matched
        var steps = 0
        while (candidate != null && steps < 6) {
            if (candidate.isLongClickable && candidate.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                return true
            }
            candidate = candidate.parent
            steps += 1
        }
        val bounds = Rect()
        matched.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
            return performLongTapAt(bounds.exactCenterX(), bounds.exactCenterY())
        }
        return false
    }

    private fun pressImeEnterInternal(): Boolean {
        val root = findTargetAppRoot() ?: return false
        var focusedEditable: AccessibilityNodeInfo? = null
        var firstEditable: AccessibilityNodeInfo? = null
        fun scan(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 20) return
            if (node.isEditable && !node.isPassword) {
                if (node.isFocused) focusedEditable = node
                if (firstEditable == null) firstEditable = node
            }
            for (i in 0 until node.childCount) {
                scan(node.getChild(i), depth + 1)
            }
        }
        scan(root, 0)
        val target = focusedEditable ?: firstEditable
        if (target != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeActionId = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
            if (target.performAction(imeActionId)) return true
        }
        val submitLabels = listOf("send", "search", "go", "submit", "done", "next", "tuma", "rechercher", "envoyer", "rondera", "ohereza")
        for (lbl in submitLabels) {
            if (clickByLabelInternal(lbl)) return true
        }
        return false
    }

    private fun scrollInternal(forward: Boolean): Boolean {
        val root = findTargetAppRoot() ?: return performSwipe(forward)
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD

        var bestScrollable: AccessibilityNodeInfo? = null
        var bestArea = 0L

        fun findScrollable(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 18) return
            if (node.isScrollable) {
                val r = Rect()
                node.getBoundsInScreen(r)
                val area = r.width().toLong().coerceAtLeast(1L) * r.height().toLong().coerceAtLeast(1L)
                if (area > bestArea) {
                    bestArea = area
                    bestScrollable = node
                }
            }
            for (i in 0 until node.childCount) {
                findScrollable(node.getChild(i), depth + 1)
            }
        }
        findScrollable(root, 0)

        val target = bestScrollable
        if (target != null && target.performAction(action)) return true
        return performSwipe(forward)
    }

    private fun typeTextInternal(text: String, fieldHint: String): Boolean {
        val root = findTargetAppRoot() ?: return false
        val hintNeedle = fieldHint.trim().lowercase(Locale.ROOT)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }

        var exactMatch: AccessibilityNodeInfo? = null
        var focusedEditable: AccessibilityNodeInfo? = null
        var firstEditable: AccessibilityNodeInfo? = null

        fun scan(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 20) return
            if (node.isEditable && !node.isPassword) {
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString()?.lowercase(Locale.ROOT).orEmpty()
                } else {
                    ""
                }
                val label = extractNodeLabel(node).lowercase(Locale.ROOT)
                if (hintNeedle.isNotBlank() && (hint.contains(hintNeedle) || label.contains(hintNeedle))) {
                    exactMatch = node
                }
                if (node.isFocused) focusedEditable = node
                if (firstEditable == null) firstEditable = node
            }
            for (i in 0 until node.childCount) {
                scan(node.getChild(i), depth + 1)
            }
        }
        scan(root, 0)

        val target = exactMatch ?: focusedEditable ?: firstEditable ?: return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun readToggleStateInternal(label: String): Boolean? {
        val root = findTargetAppRoot() ?: return null
        val needle = label.trim().lowercase(Locale.ROOT)

        fun scan(node: AccessibilityNodeInfo?, depth: Int): Boolean? {
            if (node == null || depth > 20) return null
            if (node.isCheckable) {
                val text = extractNodeLabel(node).lowercase(Locale.ROOT)
                val parentText = node.parent?.let { collectCombinedLabel(it, maxDepth = 1).lowercase(Locale.ROOT) }.orEmpty()
                if (needle.isBlank() || text.contains(needle) || parentText.contains(needle)) {
                    @Suppress("DEPRECATION")
                    return node.isChecked
                }
            }
            for (i in 0 until node.childCount) {
                val res = scan(node.getChild(i), depth + 1)
                if (res != null) return res
            }
            return null
        }
        return scan(root, 0)
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<DolphinAccessibilityService>? = null

        fun isRunning(): Boolean = instanceRef?.get() != null

        fun isEnabledInSettings(context: Context): Boolean {
            val expected = ComponentName(context, DolphinAccessibilityService::class.java)
            val full = expected.flattenToString()
            val short = expected.flattenToShortString()
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) {
                val s = splitter.next().trim()
                if (s.equals(full, ignoreCase = true) || s.equals(short, ignoreCase = true)) return true
                val parsed = ComponentName.unflattenFromString(s)
                if (
                    parsed != null &&
                    parsed.packageName.equals(expected.packageName, ignoreCase = true) &&
                    parsed.className.equals(expected.className, ignoreCase = true)
                ) return true
            }
            return false
        }

        fun openAccessibilitySettings(context: Context): Boolean = runCatching {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)

        fun readVisibleScreen(): VisibleScreenSnapshot? = instanceRef?.get()?.captureVisibleScreen()

        fun clickVisibleControl(label: String): Boolean = instanceRef?.get()?.clickByLabelInternal(label) == true

        fun longClickVisibleControl(label: String): Boolean =
            instanceRef?.get()?.longClickByLabelInternal(label) == true

        fun swipeDirection(direction: String): Boolean =
            instanceRef?.get()?.performSwipeDirectionInternal(direction) == true

        fun pressImeEnter(): Boolean =
            instanceRef?.get()?.pressImeEnterInternal() == true

        fun scrollScreen(forward: Boolean): Boolean = instanceRef?.get()?.scrollInternal(forward) == true

        fun typeText(text: String, fieldHint: String = ""): Boolean =
            instanceRef?.get()?.typeTextInternal(text, fieldHint) == true

        fun readToggleState(label: String): Boolean? = instanceRef?.get()?.readToggleStateInternal(label)

        fun performBack(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_BACK) == true

        fun performHome(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_HOME) == true

        fun performRecents(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_RECENTS) == true

        fun openNotifications(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) == true

        fun openQuickSettings(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS) == true

        data class ScreenshotCaptureOutcome(
            val succeeded: Boolean,
            val filePath: String = "",
            val message: String,
        )

        fun takeAuthorizedScreenshot(
            context: Context,
            taskId: String = "direct",
            onResult: (ScreenshotCaptureOutcome) -> Unit,
        ) {
            if (IntruderGuardStore.isEmergencyStopActive(context)) {
                val msg = "Emergency Stop irafunguye: gufata screenshot vyahagaritswe."
                AgentExecutionLogStore.append(
                    context, taskId, "Take Screenshot", "screen_control",
                    "emergency_stop", "blocked", "blocked", msg,
                )
                onResult(ScreenshotCaptureOutcome(false, message = msg))
                return
            }
            val service = instanceRef?.get()
            if (service == null) {
                val msg = "Dolphin Accessibility Service ntirafungurwa kugira ifate screenshot."
                AgentExecutionLogStore.append(
                    context, taskId, "Take Screenshot", "screen_control",
                    "accessibility_disabled", "denied", "failed", msg,
                )
                onResult(ScreenshotCaptureOutcome(false, message = msg))
                return
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                val msg = "Screenshot yemewe na Android 11+ gusa."
                onResult(ScreenshotCaptureOutcome(false, message = msg))
                return
            }
            // Refuse silent capture if a password field is currently visible on screen
            val snap = service.captureVisibleScreen()
            val hasPassword = (snap?.editableHints.orEmpty() + snap?.visibleTexts.orEmpty()).any { line ->
                line.contains("password", ignoreCase = true) ||
                    line.contains("mot de passe", ignoreCase = true) ||
                    line.contains("ijambo kabanga", ignoreCase = true)
            }
            if (hasPassword) {
                val msg = "Umutekano: Screenshot yahagaritswe kuko hari ahantu handikwa password kuri ekrani."
                AgentExecutionLogStore.append(
                    context, taskId, "Take Screenshot", "screen_control",
                    "password_guard", "blocked", "blocked", msg,
                )
                onResult(ScreenshotCaptureOutcome(false, message = msg))
                return
            }

            runCatching {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    context.mainExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            val hwBuffer = screenshot.hardwareBuffer
                            try {
                                val wrapped = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                val soft = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                                wrapped?.recycle()
                                if (soft == null) {
                                    onResult(ScreenshotCaptureOutcome(false, message = "Ntivyashoboye gutunganya ifoto ya ekrani."))
                                    return
                                }
                                val dir = File(context.filesDir, "agent_screenshots").apply { mkdirs() }
                                val outFile = File(dir, "screen_${System.currentTimeMillis()}.png")
                                FileOutputStream(outFile).use { fos ->
                                    soft.compress(Bitmap.CompressFormat.PNG, 95, fos)
                                }
                                soft.recycle()
                                AgentExecutionLogStore.append(
                                    context, taskId, "Take Screenshot", "screen_control",
                                    "accessibility_granted", "authorized", "completed",
                                    "Saved authorized screenshot ${outFile.name}",
                                )
                                onResult(
                                    ScreenshotCaptureOutcome(
                                        succeeded = true,
                                        filePath = outFile.absolutePath,
                                        message = "Ifoto ya ekrani yafashwe kandi ibikwa mu mutekano (${outFile.name}).",
                                    )
                                )
                            } finally {
                                hwBuffer.close()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            val msg = "Ntivyashoboye gufata ifoto ya ekrani (code $errorCode)."
                            AgentExecutionLogStore.append(
                                context, taskId, "Take Screenshot", "screen_control",
                                "accessibility_granted", "authorized", "failed", msg,
                            )
                            onResult(ScreenshotCaptureOutcome(false, message = msg))
                        }
                    },
                )
            }.onFailure { err ->
                onResult(ScreenshotCaptureOutcome(false, message = err.localizedMessage ?: "Screenshot failed."))
            }
        }

        /**
         * Detects explicit Dolphin Eyes / Hands natural-language commands in Kirundi, English, French, or Swahili.
         */
        fun isEyesOrHandsCommand(rawPrompt: String): Boolean {
            val low = rawPrompt.trim().lowercase(Locale.ROOT)
            if (low.isBlank()) return false
            return parseEyesOrHandsAction(rawPrompt) != null
        }

        sealed class EyesHandsCommand {
            data object ReadScreen : EyesHandsCommand()
            data object TakeScreenshot : EyesHandsCommand()
            data object Back : EyesHandsCommand()
            data object Home : EyesHandsCommand()
            data object Recents : EyesHandsCommand()
            data object Notifications : EyesHandsCommand()
            data class Scroll(val forward: Boolean) : EyesHandsCommand()
            data class ClickLabel(val label: String) : EyesHandsCommand()
            data class TypeText(val text: String) : EyesHandsCommand()
        }

        fun parseEyesOrHandsAction(rawPrompt: String): EyesHandsCommand? {
            val text = rawPrompt.trim()
            if (text.isBlank()) return null
            val low = text.lowercase(Locale.ROOT)
            return when {
                listOf(
                    "take screenshot", "take a screenshot", "capture screen", "screenshot",
                    "fata ifoto ya ekrani", "fata screenshot", "capture d'écran", "capture écran", "piga skrini",
                ).any { low.contains(it) } -> EyesHandsCommand.TakeScreenshot
                listOf(
                    "soma ekrani", "raba ekrani", "ibiri kuri ekrani", "iri kuri ekrani", "uri kubona iki",
                    "urabona iki", "soma iyi page", "raba iyi page", "soma hano", "ibiri hano", "sobanura ibiri kuri",
                    "read screen", "read my screen", "read the screen", "what is on my screen", "what's on screen",
                    "what's on my screen", "look at my screen", "describe my screen", "what do you see",
                    "lis l'écran", "lis lecran", "regarde mon écran", "regarde l'écran", "qu'y a-t-il sur mon écran",
                    "soma skrini", "angalia skrini", "kuna nini kwenye skrini",
                ).any { low.contains(it) } -> EyesHandsCommand.ReadScreen
                low in setOf("back", "go back", "subira inyuma", "retour", "rudi nyuma") ->
                    EyesHandsCommand.Back
                low in setOf("home", "go home", "accueil", "nyumbani") ->
                    EyesHandsCommand.Home
                listOf("recent apps", "recents", "apps ziheruka", "applications récentes").any { low.contains(it) } ->
                    EyesHandsCommand.Recents
                listOf("open notifications", "show notifications", "fungura notification", "nyereka notifications", "notifications panel").any { low.contains(it) } ->
                    EyesHandsCommand.Notifications
                listOf("scroll down", "amanuka", "descendre", "shuka chini").any { low.contains(it) } ->
                    EyesHandsCommand.Scroll(forward = true)
                listOf("scroll up", "zamuka", "monter", "panda juu").any { low.contains(it) } ->
                    EyesHandsCommand.Scroll(forward = false)
                low.startsWith("fyonda ") || low.startsWith("click ") || low.startsWith("tap ") ||
                    low.startsWith("clique ") || low.startsWith("clique sur ") ||
                    low.startsWith("bonyeza ") || low.startsWith("press ") -> {
                    val label = text
                        .replace(Regex("""^(?:fyonda|click|tap|clique\s+sur|clique|bonyeza|press)\s+""", RegexOption.IGNORE_CASE), "")
                        .replace(Regex("""^(?:kuri|on|the|buto\s+ya|button)\s+""", RegexOption.IGNORE_CASE), "")
                        .trim().trim('"', '\'')
                    if (label.isNotBlank()) EyesHandsCommand.ClickLabel(label) else null
                }
                low.startsWith("andika ") || low.startsWith("type ") || low.startsWith("écris ") || low.startsWith("ecris ") -> {
                    // Only route plain screen typing (not "andikira Jean kuri WhatsApp")
                    val content = text.substringAfter(' ').trim().trim('"', '\'')
                    if (content.isNotBlank() && !low.contains("whatsapp") && !low.contains("facebook") && !low.contains("sms")) {
                        EyesHandsCommand.TypeText(content)
                    } else null
                }
                else -> null
            }
        }
    }
}
