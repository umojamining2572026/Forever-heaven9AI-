package com.example.media

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "VisibleMediaHelper"

enum class RecordedMediaKind(val label: String, val mimeType: String) {
    AUDIO("Ijwi", "audio/mp4"),
    PHOTO("Ifoto", "image/jpeg"),
    VIDEO("Video", "video/mp4"),
}

data class RecordedMediaItem(
    val path: String,
    val name: String,
    val kind: RecordedMediaKind,
    val sizeBytes: Long,
    val modifiedMs: Long,
)

class VisibleAudioRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var activeOutputFile: File? = null

    val isRecording: Boolean
        get() = recorder != null

    fun startRecording(bitRateBps: Int = 96_000): Result<File> {
        if (recorder != null) {
            return Result.failure(IllegalStateException("Ifata-majwi ririko rirakora."))
        }
        return try {
            val dir = VisibleMediaFiles.voiceMemosDir(context)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(dir, "fh8_voice_$stamp.m4a")
            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(bitRateBps.coerceIn(32_000, 256_000))
                setAudioSamplingRate(44_100)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            activeOutputFile = outFile
            Result.success(outFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start audio recording", e)
            cleanupFailed()
            Result.failure(e)
        }
    }

    fun maxAmplitudeNormalized(): Float {
        val amp = try {
            recorder?.maxAmplitude ?: 0
        } catch (_: Exception) {
            0
        }
        return (amp / 16_000f).coerceIn(0f, 1f)
    }

    fun stopRecording(): Result<File?> {
        val active = recorder ?: return Result.success(null)
        val outFile = activeOutputFile
        recorder = null
        activeOutputFile = null
        return try {
            active.stop()
            active.release()
            Result.success(outFile?.takeIf { it.exists() && it.length() > 0L })
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping audio recorder cleanly", e)
            runCatching { active.release() }
            runCatching { outFile?.delete() }
            Result.failure(e)
        }
    }

    fun release() {
        val active = recorder ?: return
        val outFile = activeOutputFile
        recorder = null
        activeOutputFile = null
        runCatching { active.stop() }
        runCatching { active.release() }
        if (outFile != null && (!outFile.exists() || outFile.length() == 0L)) {
            runCatching { outFile.delete() }
        }
    }

    private fun cleanupFailed() {
        runCatching { recorder?.release() }
        recorder = null
        runCatching { activeOutputFile?.delete() }
        activeOutputFile = null
    }
}

class VisibleAudioPlayer {
    private var player: MediaPlayer? = null
    var activePath: String? = null
        private set

    fun play(path: String, onCompleted: () -> Unit): Result<Unit> {
        stop()
        return try {
            val mp = MediaPlayer().apply {
                setDataSource(path)
                setOnCompletionListener {
                    stop()
                    onCompleted()
                }
                prepare()
                start()
            }
            player = mp
            activePath = path
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed playing audio memo", e)
            stop()
            Result.failure(e)
        }
    }

    fun stop() {
        activePath = null
        val mp = player ?: return
        player = null
        runCatching { if (mp.isPlaying) mp.stop() }
        runCatching { mp.release() }
    }
}

object VisibleMediaFiles {
    fun voiceMemosDir(context: Context): File =
        File(context.filesDir, "voice_memos").apply { mkdirs() }

    fun capturedMediaDir(context: Context): File =
        File(context.filesDir, "captured_media").apply { mkdirs() }

    fun createCaptureUri(context: Context, isVideo: Boolean): Pair<File, Uri> {
        val dir = capturedMediaDir(context)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val ext = if (isVideo) "mp4" else "jpg"
        val prefix = if (isVideo) "fh8_video" else "fh8_photo"
        val file = File(dir, "${prefix}_$stamp.$ext")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    fun listAll(context: Context): List<RecordedMediaItem> {
        val audio = voiceMemosDir(context).listFiles()
            .orEmpty()
            .filter { it.isFile && it.length() > 0L }
            .map {
                RecordedMediaItem(
                    path = it.absolutePath,
                    name = it.name,
                    kind = RecordedMediaKind.AUDIO,
                    sizeBytes = it.length(),
                    modifiedMs = it.lastModified(),
                )
            }
        val media = capturedMediaDir(context).listFiles()
            .orEmpty()
            .filter { it.isFile && it.length() > 0L }
            .map { file ->
                val kind = if (file.extension.equals("mp4", ignoreCase = true)) {
                    RecordedMediaKind.VIDEO
                } else {
                    RecordedMediaKind.PHOTO
                }
                RecordedMediaItem(
                    path = file.absolutePath,
                    name = file.name,
                    kind = kind,
                    sizeBytes = file.length(),
                    modifiedMs = file.lastModified(),
                )
            }
        return (audio + media).sortedByDescending { it.modifiedMs }
    }

    fun share(context: Context, item: RecordedMediaItem): Boolean {
        val file = File(item.path)
        if (!file.exists()) return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.kind.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, item.name, uri)
        }
        val chooser = Intent.createChooser(intent, "Sangira ${item.kind.label}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun openExternal(context: Context, item: RecordedMediaItem): Boolean {
        val file = File(item.path)
        if (!file.exists()) return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.kind.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun delete(item: RecordedMediaItem): Boolean =
        runCatching { File(item.path).delete() }.getOrDefault(false)
}
