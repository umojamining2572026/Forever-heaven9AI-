package com.example.auth

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.MainActivity
import com.example.R
import java.io.File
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
    val photoPath: String = "",
    val source: String = "app_pin",
) {
    fun formattedTime(): String {
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
        return fmt.format(Date(timestampMs))
    }
}

data class TrustedEntry(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val role: String,
    val active: Boolean = true,
    val addedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Transparent, Play-policy-compliant Security Guard store for AI Dolphin.
 * Works 100% offline:
 * - Logs failed PIN attempts with exact timestamps and optional AES-GCM encrypted notes.
 * - Stores owner-authorized, visibly captured security photos inside app-private storage.
 * - Tracks trusted users/devices and an instant Emergency Stop kill-switch.
 * - Alerts the owner via high-priority notification.
 */
object IntruderGuardStore {
    private const val PREFS_NAME = "dolphin_intruder_guard"
    private const val KEY_ENABLED = "guard_enabled"
    private const val KEY_SPEAK_WARNING = "speak_warning"
    private const val KEY_CAMERA_ENABLED = "security_camera_enabled"
    private const val KEY_EMERGENCY_STOP = "emergency_stop_active"
    private const val KEY_AUTO_LOCK_5MIN = "auto_lock_5min_enabled"
    private const val KEY_FACE_LOCK_ENABLED = "face_lock_enabled"
    private const val KEY_ANTI_THEFT_MODE = "anti_theft_mode_enabled"
    private const val KEY_ANTI_THEFT_ALARM = "anti_theft_alarm_enabled"
    private const val KEY_ANTI_THEFT_THRESHOLD = "anti_theft_threshold"
    private const val KEY_EMERGENCY_CONTACT_PHONE = "emergency_contact_phone"
    private const val KEY_FAILED_COUNT = "failed_count"
    private const val KEY_EVENTS_JSON = "events_json"
    private const val KEY_TRUSTED_USERS_JSON = "trusted_users_json"
    private const val KEY_TRUSTED_DEVICES_JSON = "trusted_devices_json"
    private const val CHANNEL_ID = "dolphin_security_alerts"
    private const val NOTIF_ID = 8199

    const val BOSS_WARNING_SPEECH =
        "Ndabivuga kwa boss wanje ko wakoze kuri phone! Uri nde? Kubera iki uri gukora kuri iyi telefone?"

    const val ENGLISH_WARNING_MESSAGE =
        "Hello. I am AI DOLPHIN, the personal assistant of this phone's owner. Please identify yourself. Your activity may be reported to my owner."

    const val BOSS_WARNING_ACK_SPEECH =
        "Urakoze. Ndabibwiye nyene telefone kandi vyose vyabitswe — subiza telefone nyeneyo!"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun securityCapturesDir(context: Context): File =
        File(context.applicationContext.filesDir, "security_captures").apply { mkdirs() }

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isSpeakWarningEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SPEAK_WARNING, false)

    fun setSpeakWarningEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SPEAK_WARNING, enabled).apply()
    }

    fun isSecurityCameraEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CAMERA_ENABLED, false)

    fun setSecurityCameraEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CAMERA_ENABLED, enabled).apply()
    }

    fun isEmergencyStopActive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EMERGENCY_STOP, false)

    fun setEmergencyStopActive(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean(KEY_EMERGENCY_STOP, active).apply()
    }

    fun isAutoLock5MinEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_LOCK_5MIN, false)

    fun setAutoLock5MinEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_LOCK_5MIN, enabled).apply()
    }

    fun isFaceLockEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FACE_LOCK_ENABLED, false)

    fun setFaceLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FACE_LOCK_ENABLED, enabled).apply()
    }

    fun isAntiTheftModeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ANTI_THEFT_MODE, false)

    fun setAntiTheftModeEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ANTI_THEFT_MODE, enabled).apply()
    }

    fun isAntiTheftAlarmEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ANTI_THEFT_ALARM, true)

    fun setAntiTheftAlarmEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ANTI_THEFT_ALARM, enabled).apply()
    }

    fun getAntiTheftThreshold(context: Context): Int =
        prefs(context).getInt(KEY_ANTI_THEFT_THRESHOLD, 2).coerceIn(1, 5)

    fun setAntiTheftThreshold(context: Context, threshold: Int) {
        prefs(context).edit().putInt(KEY_ANTI_THEFT_THRESHOLD, threshold.coerceIn(1, 5)).apply()
    }

    fun getEmergencyContactPhone(context: Context): String =
        prefs(context).getString(KEY_EMERGENCY_CONTACT_PHONE, "").orEmpty().trim()

    fun setEmergencyContactPhone(context: Context, phone: String) {
        val clean = phone.trim().replace(Regex("[^+0-9]"), "").take(20)
        prefs(context).edit().putString(KEY_EMERGENCY_CONTACT_PHONE, clean).apply()
    }

    /**
     * Builds an authorized SMS composer intent so the owner explicitly confirms sending
     * an emergency theft alert (never sends covert background SMS).
     */
    fun buildEmergencySmsIntent(context: Context, phone: String, attempts: Int): Intent? {
        val cleanPhone = phone.trim().replace(Regex("[^+0-9]"), "")
        if (cleanPhone.isBlank()) return null
        val message = "ALERT · Dolphin AI Anti-Theft: Someone tried to unlock my phone ($attempts failed attempt(s)). Please contact me immediately."
        return Intent(Intent.ACTION_SENDTO).apply {
            data = android.net.Uri.parse("smsto:$cleanPhone")
            putExtra("sms_body", message)
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun getFailedCount(context: Context): Int =
        prefs(context).getInt(KEY_FAILED_COUNT, 0)

    fun resetFailedCount(context: Context) {
        prefs(context).edit().putInt(KEY_FAILED_COUNT, 0).apply()
    }

    fun recordFailedAttempt(
        context: Context,
        note: String = "",
        photoPath: String = "",
        source: String = "app_pin",
    ): Int {
        if (!isEnabled(context)) return 0
        val next = getFailedCount(context) + 1
        prefs(context).edit().putInt(KEY_FAILED_COUNT, next).apply()

        val events = getEvents(context).toMutableList()
        events.add(
            0,
            IntruderEvent(
                timestampMs = System.currentTimeMillis(),
                attempts = next,
                note = note.trim().take(320),
                photoPath = photoPath.trim(),
                source = source,
            )
        )
        saveEvents(context, events)
        postAlertNotification(context, attempts = next, note = note, hasPhoto = photoPath.isNotBlank())
        return next
    }

    fun attachNoteToLatestEvent(context: Context, note: String) {
        val clean = note.trim().take(320)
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
        postAlertNotification(
            context,
            attempts = events[0].attempts,
            note = clean,
            hasPhoto = events[0].photoPath.isNotBlank(),
        )
    }

    fun attachPhotoToLatestEvent(context: Context, photoPath: String) {
        val clean = photoPath.trim()
        if (clean.isBlank()) return
        val events = getEvents(context).toMutableList()
        if (events.isNotEmpty()) {
            events[0] = events[0].copy(photoPath = clean)
        } else {
            events.add(
                0,
                IntruderEvent(
                    timestampMs = System.currentTimeMillis(),
                    attempts = getFailedCount(context).coerceAtLeast(1),
                    note = "Ifoto y'umutekano yafashwe",
                    photoPath = clean,
                )
            )
        }
        saveEvents(context, events)
        postAlertNotification(context, attempts = events[0].attempts, note = events[0].note, hasPhoto = true)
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
                            note = SecurityCryptoHelper.decrypt(o.optString("note").trim()),
                            photoPath = o.optString("photoPath").trim(),
                            source = o.optString("source").ifBlank { "app_pin" },
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun listSecurityPhotos(context: Context): List<File> =
        securityCapturesDir(context).listFiles()
            .orEmpty()
            .filter { it.isFile && it.length() > 0L && it.extension.lowercase(Locale.ROOT) in setOf("jpg", "jpeg", "png") }
            .sortedByDescending { it.lastModified() }

    fun deleteSecurityPhoto(file: File): Boolean =
        runCatching { file.delete() }.getOrDefault(false)

    fun shareSecurityPhoto(context: Context, file: File): Boolean {
        if (!file.exists()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            }
            val chooser = Intent.createChooser(intent, "Sangira ifoto y'umutekano").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun clearEvents(context: Context) {
        prefs(context).edit().remove(KEY_EVENTS_JSON).putInt(KEY_FAILED_COUNT, 0).apply()
    }

    private fun saveEvents(context: Context, list: List<IntruderEvent>) {
        val arr = JSONArray()
        list.take(40).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("timestampMs", e.timestampMs)
                    put("attempts", e.attempts)
                    put("note", SecurityCryptoHelper.encrypt(e.note))
                    put("photoPath", e.photoPath)
                    put("source", e.source)
                }
            )
        }
        prefs(context).edit().putString(KEY_EVENTS_JSON, arr.toString()).apply()
    }

    // Trusted Users & Trusted Devices Management
    fun getTrustedUsers(context: Context): List<TrustedEntry> = loadTrustedList(context, KEY_TRUSTED_USERS_JSON)
    fun getTrustedDevices(context: Context): List<TrustedEntry> = loadTrustedList(context, KEY_TRUSTED_DEVICES_JSON)

    fun addTrustedUser(context: Context, name: String, role: String): List<TrustedEntry> =
        addTrustedEntry(context, KEY_TRUSTED_USERS_JSON, name, role)

    fun addTrustedDevice(context: Context, name: String, role: String): List<TrustedEntry> =
        addTrustedEntry(context, KEY_TRUSTED_DEVICES_JSON, name, role)

    fun toggleTrustedUser(context: Context, id: String): List<TrustedEntry> =
        toggleTrustedEntry(context, KEY_TRUSTED_USERS_JSON, id)

    fun toggleTrustedDevice(context: Context, id: String): List<TrustedEntry> =
        toggleTrustedEntry(context, KEY_TRUSTED_DEVICES_JSON, id)

    fun removeTrustedUser(context: Context, id: String): List<TrustedEntry> =
        removeTrustedEntry(context, KEY_TRUSTED_USERS_JSON, id)

    fun removeTrustedDevice(context: Context, id: String): List<TrustedEntry> =
        removeTrustedEntry(context, KEY_TRUSTED_DEVICES_JSON, id)

    private fun loadTrustedList(context: Context, key: String): List<TrustedEntry> {
        val raw = prefs(context).getString(key, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isBlank()) continue
                    add(
                        TrustedEntry(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = name,
                            role = o.optString("role").ifBlank { "Trusted" },
                            active = o.optBoolean("active", true),
                            addedAtMs = o.optLong("addedAtMs", System.currentTimeMillis()),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun addTrustedEntry(context: Context, key: String, name: String, role: String): List<TrustedEntry> {
        val cleanName = name.trim().take(80)
        if (cleanName.isBlank()) return loadTrustedList(context, key)
        val list = loadTrustedList(context, key).toMutableList()
        list.add(0, TrustedEntry(name = cleanName, role = role.trim().ifBlank { "Trusted" }.take(60)))
        saveTrustedList(context, key, list)
        return list
    }

    private fun toggleTrustedEntry(context: Context, key: String, id: String): List<TrustedEntry> {
        val list = loadTrustedList(context, key).map {
            if (it.id == id) it.copy(active = !it.active) else it
        }
        saveTrustedList(context, key, list)
        return list
    }

    private fun removeTrustedEntry(context: Context, key: String, id: String): List<TrustedEntry> {
        val list = loadTrustedList(context, key).filterNot { it.id == id }
        saveTrustedList(context, key, list)
        return list
    }

    private fun saveTrustedList(context: Context, key: String, list: List<TrustedEntry>) {
        val arr = JSONArray()
        list.take(30).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("role", item.role)
                    put("active", item.active)
                    put("addedAtMs", item.addedAtMs)
                }
            )
        }
        prefs(context).edit().putString(key, arr.toString()).apply()
    }

    fun postAlertNotification(
        context: Context,
        attempts: Int,
        note: String = "",
        hasPhoto: Boolean = false,
    ): Boolean {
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
            append("Hariho umuntu yagerageje gufungura telefone na PIN mbi (inshuro $attempts).")
            if (hasPhoto) append("\nIfoto y'umutekano yafashwe kandi yabitswe.")
            if (note.isNotBlank()) append("\nInyishu yatanze: \"$note\"")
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
            .setContentTitle("AI Dolphin · Umuntu yagerageje phone yawe!")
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

    /**
     * Posts a high-priority, silent full-screen alert notification launching [SecurityChallengeActivity]
     * after a failed phone Lock Screen PIN attempt. Works 100% offline.
     */
    fun postFullScreenChallengeNotification(context: Context, attempts: Int): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Umutekano wa Telefone (Alerts)",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    setSound(null, null)
                    enableVibration(true)
                }
            )
        }
        val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canPost) return false

        val challengeIntent = Intent(context, SecurityChallengeActivity::class.java).apply {
            putExtra(SecurityChallengeActivity.EXTRA_FAILED_ATTEMPTS, attempts)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            101,
            challengeIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val body = "PIN ya telefone mbi (inshuro $attempts). Fyonda canke subiza ibibazo mu nyandiko — ifoto irafashwe igihe wayemeye."
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("Dolphin AI · PIN Mbi!")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .setSilent(true)
            .setAutoCancel(true)
            .build()

        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID + 1, notif)
            true
        }.getOrDefault(false)
    }

    /**
     * Posts an urgent Anti-Theft alarm notification with a direct Stop Alarm action button.
     */
    fun postAlarmNotification(context: Context, attempts: Int): Boolean {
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

        val stopIntent = Intent(context, AntiTheftAlarmReceiver::class.java).apply {
            action = AntiTheftAlarmManager.ACTION_STOP_ALARM
        }
        val stopPi = PendingIntent.getBroadcast(
            context,
            102,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val openPi = PendingIntent.getActivity(
            context,
            103,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("ANTI-THEFT ALARM · Dolphin AI")
            .setContentText("Suspicious unlock detected ($attempts failed attempt(s)). Tap Stop Alarm to silence.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_notification_fh, "Stop Alarm", stopPi)
            .build()

        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID + 2, notif)
            true
        }.getOrDefault(false)
    }
}
