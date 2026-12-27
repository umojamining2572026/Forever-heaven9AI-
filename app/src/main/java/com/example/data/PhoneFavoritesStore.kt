package com.example.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class PhoneFavoriteItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val command: String = "",
    val enabled: Boolean = true,
)

data class AppUsageEntry(
    val label: String,
    val packageName: String,
    val count: Int,
    val lastOpenedMs: Long,
)

/**
 * Tracks real phone activities/apps opened through Dolphin and stores the user's own
 * favorite phone reminders so Dolphin can warmly remind them without any fabricated data.
 */
object PhoneFavoritesStore {
    private const val PREFS_NAME = "dolphin_phone_favorites"
    private const val KEY_FAVORITES = "favorites_json"
    private const val KEY_USAGE = "app_usage_json"
    private const val KEY_REMINDERS_ENABLED = "favorites_reminders_enabled"
    private const val CHANNEL_ID = "dolphin_favorites_reminders"
    private const val NOTIF_ID = 8091

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isRemindersEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REMINDERS_ENABLED, true)

    fun setRemindersEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REMINDERS_ENABLED, enabled).apply()
    }

    fun getFavorites(context: Context): List<PhoneFavoriteItem> {
        val raw = prefs(context).getString(KEY_FAVORITES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isBlank()) continue
                    add(
                        PhoneFavoriteItem(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            title = title,
                            command = o.optString("command").trim(),
                            enabled = o.optBoolean("enabled", true),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addFavorite(context: Context, title: String, command: String = ""): List<PhoneFavoriteItem> {
        val clean = title.trim().take(60)
        if (clean.isBlank()) return getFavorites(context)
        val current = getFavorites(context).toMutableList()
        if (current.none { it.title.equals(clean, ignoreCase = true) }) {
            current.add(
                0,
                PhoneFavoriteItem(
                    title = clean,
                    command = command.trim().ifBlank { "fungura $clean" },
                    enabled = true,
                )
            )
        }
        saveFavorites(context, current)
        return current
    }

    fun toggleFavorite(context: Context, id: String): List<PhoneFavoriteItem> {
        val updated = getFavorites(context).map {
            if (it.id == id) it.copy(enabled = !it.enabled) else it
        }
        saveFavorites(context, updated)
        return updated
    }

    fun removeFavorite(context: Context, id: String): List<PhoneFavoriteItem> {
        val updated = getFavorites(context).filterNot { it.id == id }
        saveFavorites(context, updated)
        return updated
    }

    private fun saveFavorites(context: Context, list: List<PhoneFavoriteItem>) {
        val arr = JSONArray()
        list.take(25).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("command", item.command)
                    put("enabled", item.enabled)
                }
            )
        }
        prefs(context).edit().putString(KEY_FAVORITES, arr.toString()).apply()
    }

    fun recordAppUsage(context: Context, label: String, packageName: String) {
        val cleanLabel = label.trim()
        val cleanPkg = packageName.trim()
        if (cleanLabel.isBlank() || cleanPkg.isBlank()) return
        val existing = getTopUsage(context, limit = 30).toMutableList()
        val idx = existing.indexOfFirst { it.packageName == cleanPkg }
        val now = System.currentTimeMillis()
        if (idx >= 0) {
            val prev = existing[idx]
            existing[idx] = prev.copy(label = cleanLabel, count = prev.count + 1, lastOpenedMs = now)
        } else {
            existing.add(AppUsageEntry(cleanLabel, cleanPkg, count = 1, lastOpenedMs = now))
        }
        existing.sortByDescending { it.count }
        val arr = JSONArray()
        existing.take(20).forEach { u ->
            arr.put(
                JSONObject().apply {
                    put("label", u.label)
                    put("packageName", u.packageName)
                    put("count", u.count)
                    put("lastOpenedMs", u.lastOpenedMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_USAGE, arr.toString()).apply()
    }

    fun getTopUsage(context: Context, limit: Int = 5): List<AppUsageEntry> {
        val raw = prefs(context).getString(KEY_USAGE, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val label = o.optString("label").trim()
                    val pkg = o.optString("packageName").trim()
                    if (label.isBlank() || pkg.isBlank()) continue
                    add(
                        AppUsageEntry(
                            label = label,
                            packageName = pkg,
                            count = o.optInt("count", 1),
                            lastOpenedMs = o.optLong("lastOpenedMs", 0L),
                        )
                    )
                }
            }.sortedByDescending { it.count }.take(limit)
        }.getOrDefault(emptyList())
    }

    fun buildReminderMessage(context: Context): String? {
        if (!isRemindersEnabled(context)) return null
        val activeFavs = getFavorites(context).filter { it.enabled }.map { it.title }
        val topApps = getTopUsage(context, limit = 3).map { it.label }
        return when {
            activeFavs.isNotEmpty() && topApps.isNotEmpty() ->
                "Kwibutsa ivyo ukunda kuri telefone: ${activeFavs.take(3).joinToString(", ")}. Apps ukoresha cane: ${topApps.joinToString(", ")}."
            activeFavs.isNotEmpty() ->
                "Kwibutsa ivyo ukunda kuri telefone: ${activeFavs.take(4).joinToString(", ")}!"
            topApps.isNotEmpty() ->
                "Apps ukunda gukoresha kuri telefone: ${topApps.joinToString(", ")}. Ushaka ko ngufungurira imwe muri zo?"
            else -> null
        }
    }

    fun postReminderNotification(context: Context, customBody: String? = null): Boolean {
        val body = customBody?.takeIf { it.isNotBlank() }
            ?: buildReminderMessage(context)
            ?: "Shiramwo ivyo ukunda kuri telefone kugira ngume ndakwibutsa!"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Ivyo ukunda kuri telefone",
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            )
        }
        val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canPost) return false

        val openIntent = PendingIntent.getActivity(
            context,
            91,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("Dolphin · Ivyo ukunda kuri telefone")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, notif)
            true
        }.getOrDefault(false)
    }
}
