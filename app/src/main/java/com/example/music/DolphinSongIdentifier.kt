package com.example.music

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.RenderBackendClient
import com.example.data.AppSettingsStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class SongIdentifyResult(
    val found: Boolean,
    val title: String = "",
    val artist: String = "",
    val confidence: String = "low",
    val lyricsHint: String = "",
    val summary: String = "",
    val youtubeQuery: String = "",
    val savedOffline: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * 5-second microphone song identifier (Shazam-style):
 * - Captures 5 seconds of tiny M4A/AAC audio (~40 KB).
 * - When online, immediately identifies via RenderBackendClient (/api/music/identify).
 * - When offline, stores the clip locally and automatically identifies once internet reconnects.
 */
object DolphinSongIdentifier {

    private const val TAG = "DolphinSongIdentifier"
    private const val PREFS_NAME = "dolphin_pending_song_id_prefs"
    private const val KEY_PENDING_CLIP_PATH = "pending_clip_path"
    private const val KEY_LAST_RESULT_JSON = "last_result_json"
    private const val CLIP_DURATION_MS = 5_000L
    private const val RESULT_CHANNEL_ID = "dolphin_music_identify_channel"
    private const val RESULT_NOTIF_ID = 9056

    @Volatile
    private var inFlight = false

    fun hasRecordPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun hasPendingOfflineClip(context: Context): Boolean {
        val path = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PENDING_CLIP_PATH, "")
            .orEmpty()
        return path.isNotBlank() && File(path).exists() && File(path).length() > 500L
    }

    fun clearPendingClip(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_PENDING_CLIP_PATH, "").orEmpty()
        if (path.isNotBlank()) {
            runCatching { File(path).delete() }
        }
        prefs.edit().remove(KEY_PENDING_CLIP_PATH).apply()
    }

    fun savePendingClip(context: Context, file: File) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PENDING_CLIP_PATH, file.absolutePath).apply()
    }

    fun getLastResult(context: Context): SongIdentifyResult? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_RESULT_JSON, "")
            .orEmpty()
        if (raw.isBlank()) return null
        return runCatching { parseIdentifyResponse(raw) }.getOrNull()
    }

    fun saveLastResult(context: Context, result: SongIdentifyResult) {
        val json = JSONObject().apply {
            put("found", result.found)
            put("title", result.title)
            put("artist", result.artist)
            put("confidence", result.confidence)
            put("lyricsHint", result.lyricsHint)
            put("summary", result.summary)
            put("youtubeQuery", result.youtubeQuery)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_RESULT_JSON, json.toString()).apply()
    }

    /**
     * Records a 5-second audio snippet, then identifies it immediately if online
     * or saves it to auto-identify when internet reconnects.
     */
    suspend fun recordFiveSecondsAndIdentify(
        context: Context,
        onCountdownTick: (secondsRemaining: Int) -> Unit,
        onIdentifying: () -> Unit,
    ): SongIdentifyResult {
        if (!hasRecordPermission(context)) {
            return SongIdentifyResult(
                found = false,
                errorMessage = "Banza wemere uburenganzira bwa Microphone kugira ndumve ururirimbo.",
            )
        }
        val clipFile = File(context.filesDir, "dolphin_song_clip_${System.currentTimeMillis()}.m4a")
        val recordedOk = recordClip(context, clipFile, onCountdownTick)
        if (!recordedOk || !clipFile.exists() || clipFile.length() < 500L) {
            runCatching { clipFile.delete() }
            return SongIdentifyResult(
                found = false,
                errorMessage = "Ntivyashoboye gufata amajwi y'amasegonda 5. Gerageza wegereze microphone.",
            )
        }

        if (!isOnline(context)) {
            // Keep clip queued so Dolphin automatically identifies it once back online!
            clearPendingClip(context)
            savePendingClip(context, clipFile)
            val offlineResult = SongIdentifyResult(
                found = false,
                savedOffline = true,
                summary = "Amasegonda 5 y'ururirimbo yabitswe! Niwahura na internet Dolphin izoca irurondera yimenye urwarirwo.",
            )
            return offlineResult
        }

        onIdentifying()
        val result = identifyClipFile(context, clipFile)
        runCatching { clipFile.delete() }
        if (result.errorMessage == null) {
            clearPendingClip(context)
            saveLastResult(context, result)
        }
        return result
    }

    /**
     * Called automatically when internet reconnects or when opening the Music tab.
     */
    suspend fun tryIdentifyPendingIfOnline(
        context: Context,
        postNotification: Boolean = true,
    ): SongIdentifyResult? {
        if (inFlight || !isOnline(context) || !hasPendingOfflineClip(context)) return null
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_PENDING_CLIP_PATH, "").orEmpty()
        val file = File(path)
        if (!file.exists()) {
            clearPendingClip(context)
            return null
        }
        inFlight = true
        return try {
            val result = identifyClipFile(context, file)
            clearPendingClip(context)
            if (result.errorMessage == null) {
                saveLastResult(context, result)
            }
            if (postNotification) {
                postResultNotification(context, result)
            }
            result
        } finally {
            inFlight = false
        }
    }

    private suspend fun recordClip(
        context: Context,
        outFile: File,
        onCountdownTick: (Int) -> Unit,
    ): Boolean {
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioEncodingBitRate(64_000)
            recorder.setAudioSamplingRate(22_050)
            recorder.setOutputFile(outFile.absolutePath)
            recorder.prepare()
            recorder.start()

            val totalSecs = (CLIP_DURATION_MS / 1_000L).toInt()
            for (sec in totalSecs downTo 1) {
                onCountdownTick(sec)
                delay(1_000L)
            }
            runCatching { recorder.stop() }
            true
        } catch (err: Throwable) {
            Log.e(TAG, "5s audio recording failed", err)
            false
        } finally {
            runCatching { recorder.release() }
        }
    }

    suspend fun identifyClipFile(context: Context, file: File): SongIdentifyResult = withContext(Dispatchers.IO) {
        try {
            val bytes = file.readBytes()
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val settingsStore = AppSettingsStore(context.applicationContext)
            val lang = settingsStore.current().appLanguage.ifBlank { "rn" }
            val client = RenderBackendClient(settingsStore)
            val payload = JSONObject().apply {
                put("audioBase64", b64)
                put("mimeType", "audio/mp4")
                put("language", lang)
            }
            val rawResponse = client.postJson(
                endpointPath = RenderBackendClient.MUSIC_IDENTIFY_ENDPOINT,
                payload = payload,
                readTimeoutMs = 30_000,
            )
            parseIdentifyResponse(rawResponse)
        } catch (err: Throwable) {
            Log.w(TAG, "Song identification request failed", err)
            SongIdentifyResult(
                found = false,
                errorMessage = err.localizedMessage ?: "Ntivyashoboye kurondera ururirimbo kuri internet.",
            )
        }
    }

    fun parseIdentifyResponse(rawJson: String): SongIdentifyResult {
        val obj = JSONObject(rawJson)
        val found = obj.optBoolean("found", false)
        val title = obj.optString("title", "").trim()
        val artist = obj.optString("artist", "").trim()
        val confidence = obj.optString("confidence", "low").trim()
        val lyricsHint = obj.optString("lyricsHint", "").trim()
        val summary = obj.optString("summary", "").trim()
        val youtubeQuery = obj.optString("youtubeQuery", "").trim()
        val errMsg = obj.optString("error", "").trim().takeIf { it.isNotBlank() && !found }
        return SongIdentifyResult(
            found = found && title.isNotBlank(),
            title = title,
            artist = artist,
            confidence = confidence,
            lyricsHint = lyricsHint,
            summary = summary,
            youtubeQuery = youtubeQuery,
            errorMessage = errMsg,
        )
    }

    private fun postResultNotification(context: Context, result: SongIdentifyResult) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    RESULT_CHANNEL_ID,
                    "Dolphin Music Identifier",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    lockscreenVisibility = NotificationManager.IMPORTANCE_HIGH
                },
            )
        }
        val title = if (result.found) {
            "Dolphin Music · Yabonetse!"
        } else {
            "Dolphin Music · Kurondera"
        }
        val body = if (result.found) {
            "${result.title}${if (result.artist.isNotBlank()) " — ${result.artist}" else ""}"
        } else {
            result.summary.ifBlank { result.errorMessage.orEmpty() }.ifBlank { "Ntivyashoboye kumenya ururirimbo." }
        }
        val pi = PendingIntent.getActivity(
            context,
            44,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notif = NotificationCompat.Builder(context, RESULT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dolphin_fish)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(RESULT_NOTIF_ID, notif) }
    }
}
