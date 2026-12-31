package com.example.agent

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityNodeInfo
import java.lang.ref.WeakReference
import java.util.Locale

data class VisibleScreenSnapshot(
    val packageName: String,
    val visibleTexts: List<String>,
    val clickableLabels: List<String>,
    val editableHints: List<String>,
) {
    fun toCompactSummary(): String = buildString {
        append("App iri imbere: ${packageName.ifBlank { "unknown" }}.")
        if (clickableLabels.isNotEmpty()) {
            append("\nButo ziboneka: ${clickableLabels.take(10).joinToString(", ")}.")
        }
        if (visibleTexts.isNotEmpty()) {
            append("\nAmagambo aboneka: ${visibleTexts.take(12).joinToString(" | ").take(360)}")
        }
        if (editableHints.isNotEmpty()) {
            append("\nAhantu ho kwandika: ${editableHints.take(4).joinToString(", ")}.")
        }
    }
}

/**
 * Opt-in Accessibility engine implementing Dolphin Eyes (visible screen understanding)
 * and Dolphin Hands (tapping, scrolling, typing, navigation, and real UI state verification).
 *
 * Strictly privacy-safe: never runs silently in the background to record screens, never reads
 * password fields, and only executes when explicitly invoked by the owner's command.
 */
class DolphinAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {
        // Intentionally lightweight: we inspect the screen ONLY on explicit owner commands.
    }

    override fun onInterrupt() {
        // No continuous feedback active.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instanceRef?.get() === this) instanceRef = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instanceRef?.get() === this) instanceRef = null
        super.onDestroy()
    }

    private fun captureVisibleScreen(): VisibleScreenSnapshot? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val texts = LinkedHashSet<String>()
        val clickables = LinkedHashSet<String>()
        val editables = LinkedHashSet<String>()

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || texts.size > 40) return
            if (node.isPassword) return // Never inspect password inputs!
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            val label = t.ifBlank { d }
            if (label.isNotBlank() && label.length <= 80) {
                if (node.isClickable && clickables.size < 20) {
                    clickables.add(label)
                } else if (texts.size < 30) {
                    texts.add(label)
                }
            }
            if (node.isEditable && editables.size < 8) {
                val hint = node.hintText?.toString()?.trim().orEmpty().ifBlank { label.ifBlank { "Text field" } }
                editables.add(hint.take(40))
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
        )
    }

    private fun clickByLabelInternal(targetLabel: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val needle = targetLabel.trim().lowercase(Locale.ROOT)
        if (needle.isBlank()) return false

        fun findAndClick(node: AccessibilityNodeInfo?, depth: Int): Boolean {
            if (node == null || depth > 16) return false
            if (!node.isPassword) {
                val t = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val d = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val matches = (t == needle || d == needle || (needle.length >= 3 && (t.contains(needle) || d.contains(needle))))
                if (matches) {
                    var candidate: AccessibilityNodeInfo? = node
                    var steps = 0
                    while (candidate != null && steps < 5) {
                        if (candidate.isClickable) {
                            return candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        }
                        candidate = candidate.parent
                        steps += 1
                    }
                }
            }
            for (i in 0 until node.childCount) {
                if (findAndClick(node.getChild(i), depth + 1)) return true
            }
            return false
        }
        return findAndClick(root, 0)
    }

    private fun scrollInternal(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD

        fun findScrollable(node: AccessibilityNodeInfo?, depth: Int): Boolean {
            if (node == null || depth > 14) return false
            if (node.isScrollable) {
                return node.performAction(action)
            }
            for (i in 0 until node.childCount) {
                if (findScrollable(node.getChild(i), depth + 1)) return true
            }
            return false
        }
        return findScrollable(root, 0)
    }

    private fun typeTextInternal(text: String, fieldHint: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val hintNeedle = fieldHint.trim().lowercase(Locale.ROOT)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }

        fun tryNode(node: AccessibilityNodeInfo?, depth: Int): Boolean {
            if (node == null || depth > 16) return false
            if (node.isEditable && !node.isPassword) {
                val hint = node.hintText?.toString()?.lowercase(Locale.ROOT).orEmpty()
                val label = node.contentDescription?.toString()?.lowercase(Locale.ROOT).orEmpty()
                val matchesHint = hintNeedle.isBlank() || hint.contains(hintNeedle) || label.contains(hintNeedle)
                if (matchesHint || node.isFocused) {
                    node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                }
            }
            for (i in 0 until node.childCount) {
                if (tryNode(node.getChild(i), depth + 1)) return true
            }
            return false
        }
        return tryNode(root, 0)
    }

    private fun readToggleStateInternal(label: String): Boolean? {
        val root = rootInActiveWindow ?: return null
        val needle = label.trim().lowercase(Locale.ROOT)

        fun scan(node: AccessibilityNodeInfo?, depth: Int): Boolean? {
            if (node == null || depth > 16) return null
            if (node.isCheckable) {
                val text = node.text?.toString()?.lowercase(Locale.ROOT).orEmpty()
                val desc = node.contentDescription?.toString()?.lowercase(Locale.ROOT).orEmpty()
                val parentText = node.parent?.let { p ->
                    (0 until p.childCount).joinToString(" ") { idx ->
                        p.getChild(idx)?.text?.toString().orEmpty()
                    }.lowercase(Locale.ROOT)
                }.orEmpty()
                if (needle.isBlank() || text.contains(needle) || desc.contains(needle) || parentText.contains(needle)) {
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
            val expected = ComponentName(context, DolphinAccessibilityService::class.java).flattenToString()
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) {
                val s = splitter.next()
                if (s.equals(expected, ignoreCase = true)) return true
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

        fun scrollScreen(forward: Boolean): Boolean = instanceRef?.get()?.scrollInternal(forward) == true

        fun typeText(text: String, fieldHint: String = ""): Boolean =
            instanceRef?.get()?.typeTextInternal(text, fieldHint) == true

        fun readToggleState(label: String): Boolean? = instanceRef?.get()?.readToggleStateInternal(label)

        fun performBack(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_BACK) == true

        fun performHome(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_HOME) == true

        fun performRecents(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_RECENTS) == true

        fun openNotifications(): Boolean = instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) == true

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
                listOf("soma ekrani", "read screen", "what is on my screen", "what's on screen", "lis l'écran", "lis lecran", "soma skrini", "iri kuri ekrani").any { low.contains(it) } ->
                    EyesHandsCommand.ReadScreen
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
                low.startsWith("fyonda ") || low.startsWith("click ") || low.startsWith("tap ") || low.startsWith("clique ") || low.startsWith("bonyeza ") -> {
                    val label = text.substringAfter(' ').trim().trim('"', '\'')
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
