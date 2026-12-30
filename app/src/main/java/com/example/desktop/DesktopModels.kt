package com.example.desktop

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.util.Locale
import java.util.UUID

enum class DesktopWindowKind(val defaultTitle: String, val defaultWidthDp: Float, val defaultHeightDp: Float) {
    APPS("Apps Zose", 360f, 440f),
    TERMINAL("Dolphin Terminal", 360f, 400f),
    NOTEPAD("Notepad", 340f, 380f),
    CALCULATOR("Calculator", 310f, 420f),
    SYSTEM_INFO("System Status", 340f, 420f),
    FILES("Files", 350f, 400f),
    QUICK_WEB("Quick Browser", 350f, 360f),
}

data class DesktopWindowState(
    val id: String = UUID.randomUUID().toString(),
    val kind: DesktopWindowKind,
    val title: String = kind.defaultTitle,
    val xDp: Float = 16f,
    val yDp: Float = 24f,
    val widthDp: Float = kind.defaultWidthDp,
    val heightDp: Float = kind.defaultHeightDp,
    val isMinimized: Boolean = false,
    val isMaximized: Boolean = false,
    val zIndex: Int = 1,
)

sealed class TerminalCommand {
    data object Help : TerminalCommand()
    data object Apps : TerminalCommand()
    data object Battery : TerminalCommand()
    data object Storage : TerminalCommand()
    data object Ram : TerminalCommand()
    data object Gps : TerminalCommand()
    data object Clear : TerminalCommand()
    data object Exit : TerminalCommand()
    data class Youtube(val query: String) : TerminalCommand()
    data class OpenApp(val target: String) : TerminalCommand()
    data class Calc(val expression: String) : TerminalCommand()
    data class Agent(val raw: String) : TerminalCommand()
}

object DesktopCommandParser {

    private val DESKTOP_MODE_PHRASES = listOf(
        "computer mode",
        "desktop mode",
        "dolphin desktop",
        "hindura phone ibe nka computer",
        "hindura phone yose ibe nka computer",
        "hindura telefone ibe nka computer",
        "phone yose ibe nka computer",
        "mera nka computer",
        "nka computer",
        "nka ordinateur",
        "nka kompyuta",
        "mode ordinateur",
        "mode bureau",
        "mode desktop",
        "open desktop",
        "start desktop",
        "fungura computer",
        "fungura desktop",
        "turn phone into computer",
        "turn phone into a computer",
        "pc mode",
        "windows mode",
    )

    fun isDesktopModePrompt(raw: String): Boolean {
        val low = raw.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        return DESKTOP_MODE_PHRASES.any { low.contains(it) } ||
            (Regex("""\b(?:computer|ordinateur|kompyuta|desktop|pc)\b""").containsMatchIn(low) &&
                Regex("""\b(?:mode|hindura|turn|fungura|ugurura|open|switch|activate|shira|start|launch)\b""").containsMatchIn(low))
    }

    fun parseTerminalCommand(raw: String): TerminalCommand {
        val text = raw.trim()
        if (text.isBlank()) return TerminalCommand.Help
        val low = text.lowercase(Locale.ROOT)
        return when {
            low == "help" || low == "?" || low == "imfashanyo" -> TerminalCommand.Help
            low == "apps" || low == "ls apps" || low == "list apps" -> TerminalCommand.Apps
            low == "battery" || low == "batiri" || low == "power" -> TerminalCommand.Battery
            low == "storage" || low == "disk" || low == "df" || low == "ububiko" -> TerminalCommand.Storage
            low == "ram" || low == "memory" || low == "mem" -> TerminalCommand.Ram
            low == "gps" || low == "loc" || low == "location" || low == "aho ndi" -> TerminalCommand.Gps
            low == "clear" || low == "cls" || low == "futa" -> TerminalCommand.Clear
            low == "exit" || low == "quit" || low == "sohoka" -> TerminalCommand.Exit
            low.startsWith("youtube ") || low.startsWith("yt ") -> {
                val q = text.substringAfter(' ').trim()
                if (q.isBlank()) TerminalCommand.Help else TerminalCommand.Youtube(q)
            }
            low.startsWith("open ") || low.startsWith("start ") || low.startsWith("launch ") || low.startsWith("fungura ") -> {
                val target = text.substringAfter(' ').trim()
                if (target.isBlank()) TerminalCommand.Help else TerminalCommand.OpenApp(target)
            }
            low.startsWith("calc ") || low.startsWith("=") -> {
                val expr = if (low.startsWith("=")) text.drop(1).trim() else text.substringAfter(' ').trim()
                if (expr.isBlank()) TerminalCommand.Help else TerminalCommand.Calc(expr)
            }
            else -> TerminalCommand.Agent(text)
        }
    }

    fun normalizeWebUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
    }

    fun isSafeWebUrl(url: String): Boolean {
        val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return false
        return (scheme == "http" || scheme == "https") && !parsed.host.isNullOrBlank()
    }

    /**
     * Launches a real installed Android app. When [adjacent] is true on API 24+,
     * asks Android to open it in adjacent/split/desktop window mode when supported.
     */
    fun launchAppDesktopStyle(
        context: Context,
        packageName: String,
        adjacent: Boolean = true,
    ): Boolean {
        val pm = context.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(packageName) ?: return false
        if (adjacent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            )
            val adjOk = runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
            if (adjOk) return true
        }
        val fallback = pm.getLaunchIntentForPackage(packageName) ?: return false
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    fun openSystemUrl(context: Context, rawUrlOrQuery: String): Boolean {
        val url = normalizeWebUrl(rawUrlOrQuery)
        if (!isSafeWebUrl(url)) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openSettingsScreen(context: Context, action: String): Boolean {
        val primary = runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (primary) return true
        return runCatching {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    fun openDesktopActivity(context: Context): Boolean {
        return runCatching {
            val intent = Intent(context, DolphinDesktopActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

object DesktopPreferencesStore {
    private const val PREFS_NAME = "dolphin_desktop_prefs"
    private const val KEY_NOTEPAD = "notepad_text"
    private const val KEY_LANDSCAPE = "prefer_landscape"
    private const val KEY_PINNED_APPS = "pinned_apps"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadNotepadText(context: Context): String =
        prefs(context).getString(KEY_NOTEPAD, "") ?: ""

    fun saveNotepadText(context: Context, text: String) {
        prefs(context).edit().putString(KEY_NOTEPAD, text).apply()
    }

    fun isLandscapePreferred(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LANDSCAPE, false)

    fun setLandscapePreferred(context: Context, landscape: Boolean) {
        prefs(context).edit().putBoolean(KEY_LANDSCAPE, landscape).apply()
    }

    fun loadPinnedPackages(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_PINNED_APPS, emptySet())?.toSet() ?: emptySet()

    fun togglePinnedPackage(context: Context, packageName: String): Set<String> {
        val updated = loadPinnedPackages(context).toMutableSet()
        if (!updated.add(packageName)) {
            updated.remove(packageName)
        }
        prefs(context).edit().putStringSet(KEY_PINNED_APPS, updated).apply()
        return updated
    }
}
