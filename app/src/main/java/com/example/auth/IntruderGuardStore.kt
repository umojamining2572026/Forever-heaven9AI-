package com.example.auth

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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class IntruderEvent(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long,
    val attempts: Int,
    val note: String = "",
) {
    fun formattedTime(): String {
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
        return fmt.format(Date(timestampMs))
    }
}

/**
 * Transparent, Play-policy-compliant anti-intrusion guard for Dolphin AI's PIN screen.
 * Logs failed PIN attempts with exact timestamps, records optional caller-written answers
 * to the security challenge question, and alerts the owner immediately via notification.
 * Never performs covert/hidden camera spying.
 */
object IntruderGuardStore {
    private const val PREFS_NAME = "dolphin_intruder_guard"
    private const val KEY_ENABLED = "guard_enabled"
    private const val KEY_SPEAK_WARNING = "speak_warning"
    private const val KEY_FAILED_COUNT = "failed_count"
    private const val KEY_EVENTS_JSON = "events_json"
    private const val CHANNEL_ID = "dolphin_security_alerts"
    private const val NOTIF_ID = 8199

    const val BOSS_WARNING_SPEECH =
        "Ndabiga ko ukoze kuri phone ya bosi wanje! Uri nde? Kubera iki uri gukora kuri iyi telefone?"

    const val BOSS_WARNING_ACK_SPEECH =
        "Urakoze. Ndabibwiye nyene telefone — subiza telefone nyeneyo!"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isSpeakWarningEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPEAK_WARNING, true)

    fun setSpeakWarningEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPEAK_WARNING, enabled).apply()
    }

    fun getFailedCount(context: Context): Int =
        prefs(context).getInt(KEY_FAILED_COUNT, 0)

    fun resetFailedCount(context: Context) {
        prefs(context).edit().putInt(KEY_FAILED_COUNT, 0).apply()
    }

    fun recordFailedAttempt(context: Context, note: String = ""): Int {
        if (!isEnabled(context)) return 0
        val next = getFailedCount(context) + 1
        prefs(context).edit().putInt(KEY_FAILED_COUNT, next).apply()

        val events = getEvents(context).toMutableList()
        events.add(
            0,
            IntruderEvent(
                timestampMs = System.currentTimeMillis(),
                attempts = next,
                note = note.trim().take(200),
            )
        )
        saveEvents(context, events)
        postAlertNotification(context, attempts = next, note = note)
        return next
    }

    fun attachNoteToLatestEvent(context: Context, note: String) {
        val clean = note.trim().take(200)
        if (clean.isBlank()) return
        val events = getEvents(context).toMutableList()
        if (events.isNotEmpty()) {
            val latest = events[0]
            events[0] = latest.copy(note = clean)
        } else {
            events.add(
                0,
                IntruderEvent(
                    timestampMs = System.currentTimeMillis(),
                    attempts = getFailedCount(context).coerceAtLeast(1),
                    note = clean,
                )
            )
        }
        saveEvents(context, events)
        postAlertNotification(context, attempts = events[0].attempts, note = clean)
    }

    fun getEvents(context: Context): List<IntruderEvent> {
        val raw = prefs(context).getString(KEY_EVENTS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        IntruderEvent(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            timestampMs = o.optLong("timestampMs", 0L),
                            attempts = o.optInt("attempts", 1),
                            note = o.optString("note").trim(),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun clearEvents(context: Context) {
        prefs(context).edit().remove(KEY_EVENTS_JSON).putInt(KEY_FAILED_COUNT, 0).apply()
    }

    private fun saveEvents(context: Context, list: List<IntruderEvent>) {
        val arr = JSONArray()
        list.take(30).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("timestampMs", e.timestampMs)
                    put("attempts", e.attempts)
                    put("note", e.note)
                }
            )
        }
        prefs(context).edit().putString(KEY_EVENTS_JSON, arr.toString()).apply()
    }

    fun postAlertNotification(context: Context, attempts: Int, note: String = ""): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Umutekano wa Telefone (Alerts)",
                    NotificationManager.IMPORTANCE_HIGH,
                )
            )
        }
        val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canPost) return false

        val body = buildString {
            append("Hariho umuntu yagerageje gufungura Dolphin AI na PIN mbi (inshuro $attempts).")
            if (note.isNotBlank()) {
                append("\nInyishu yatanze: \"$note\"")
            }
        }
        val openIntent = PendingIntent.getActivity(
            context,
            99,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("Hariho umuntu yagerageje phone yawe!")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, notif)
            true
        }.getOrDefault(false)
    }
}
