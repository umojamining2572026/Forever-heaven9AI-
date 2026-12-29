package com.example.auth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Play-policy-compliant, loud owner-authorized Anti-Theft siren alarm controller.
 * Uses Android's official ALARM audio stream, restores prior volume cleanly on stop,
 * and pulses vibration when permitted.
 */
object AntiTheftAlarmManager {
    const val ACTION_STOP_ALARM = "com.example.auth.ACTION_STOP_ANTI_THEFT_ALARM"

    private val _isAlarmPlaying = MutableStateFlow(false)
    val isAlarmPlaying: StateFlow<Boolean> = _isAlarmPlaying.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var previousAlarmVolume: Int? = null
    private var activeVibrator: Vibrator? = null

    @Synchronized
    fun startAlarm(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (_isAlarmPlaying.value) return true

        val audioManager = appCtx.getSystemService(AudioManager::class.java)
        if (audioManager != null) {
            runCatching {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                if (previousAlarmVolume == null) {
                    previousAlarmVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                }
                if (maxVol > 0) {
                    audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
                }
            }
        }

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val startedAudio = if (alarmUri != null) {
            runCatching {
                releasePlayer()
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(appCtx, alarmUri)
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = player
                true
            }.getOrDefault(false)
        } else {
            false
        }

        startVibration(appCtx)
        _isAlarmPlaying.value = startedAudio || activeVibrator != null
        return _isAlarmPlaying.value
    }

    @Synchronized
    fun stopAlarm(context: Context) {
        val appCtx = context.applicationContext
        releasePlayer()
        stopVibration()
        val priorVol = previousAlarmVolume
        if (priorVol != null) {
            val audioManager = appCtx.getSystemService(AudioManager::class.java)
            runCatching {
                audioManager?.setStreamVolume(AudioManager.STREAM_ALARM, priorVol, 0)
            }
            previousAlarmVolume = null
        }
        _isAlarmPlaying.value = false
    }

    private fun releasePlayer() {
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
    }

    private fun startVibration(context: Context) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return
        activeVibrator = vibrator
        val pattern = longArrayOf(0L, 600L, 300L, 600L, 300L)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, 0)
            }
        }
    }

    private fun stopVibration() {
        val vibrator = activeVibrator
        activeVibrator = null
        if (vibrator != null) {
            runCatching { vibrator.cancel() }
        }
    }
}

class AntiTheftAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AntiTheftAlarmManager.ACTION_STOP_ALARM) {
            AntiTheftAlarmManager.stopAlarm(context)
        }
    }
}
