package com.example.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Shared singleton holder so WorkspaceViewModel and the lock-screen Dolphin Music
 * background service control the exact same VLC-style player instance.
 */
object DolphinMusicPlayerHolder {
    @Volatile
    private var instance: DolphinMusicPlayer? = null

    fun get(context: Context): DolphinMusicPlayer {
        val existing = instance
        if (existing != null) return existing
        return synchronized(this) {
            instance ?: DolphinMusicPlayer(context.applicationContext).also { instance = it }
        }
    }
}

/**
 * Background mediaPlayback foreground service showing the public lock-screen widget
 * titled "Dolphin Music" with a leaping dolphin fish icon and Prev / Play-Pause / Next / Stop controls.
 * Works right on top of the PIN lock screen (VISIBILITY_PUBLIC + MediaStyle + MediaSession).
 */
class DolphinMusicService : Service() {

    private var mediaSession: MediaSession? = null
    private var dolphinArtwork: Bitmap? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        dolphinArtwork = buildDolphinArtworkBitmap()
        val player = DolphinMusicPlayerHolder.get(this)
        mediaSession = MediaSession(this, "DolphinMusic").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (!player.state.value.isPlaying) player.togglePlayPause()
                }

                override fun onPause() {
                    if (player.state.value.isPlaying) player.togglePlayPause()
                }

                override fun onSkipToNext() {
                    player.playNext()
                }

                override fun onSkipToPrevious() {
                    player.playPrevious()
                }

                override fun onSeekTo(pos: Long) {
                    player.seekTo(pos)
                }

                override fun onStop() {
                    player.stop()
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val player = DolphinMusicPlayerHolder.get(this)
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> player.togglePlayPause()
            ACTION_PREV -> player.playPrevious()
            ACTION_NEXT -> player.playNext()
            ACTION_STOP -> {
                player.stop()
                // Enter foreground briefly if started via startForegroundService, then remove cleanly
                ensureForegroundPlaceholder()
                stopForegroundCleanly()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val state = player.state.value
        val song = state.currentSong
        if (song == null) {
            ensureForegroundPlaceholder()
            stopForegroundCleanly()
            stopSelf()
            return START_NOT_STICKY
        }

        updateMediaSession(state, song)
        val notification = buildLockScreenNotification(state, song)
        startForegroundCompat(notification)
        return START_NOT_STICKY
    }

    private fun ensureForegroundPlaceholder() {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notif = builder
            .setSmallIcon(R.drawable.ic_dolphin_fish)
            .setContentTitle("Dolphin Music")
            .setContentText("Hagaritswe")
            .setOnlyAlertOnce(true)
            .build()
        startForegroundCompat(notif)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            }.onFailure {
                runCatching { startForeground(NOTIF_ID, notification) }
            }
        } else {
            runCatching { startForeground(NOTIF_ID, notification) }
        }
    }

    override fun onDestroy() {
        mediaSession?.let {
            runCatching {
                it.isActive = false
                it.release()
            }
        }
        mediaSession = null
        // Do not explicitly recycle dolphinArtwork; the system notification may still draw it briefly
        dolphinArtwork = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateMediaSession(state: MusicPlayerState, song: PhoneSong) {
        val session = mediaSession ?: return
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, song.artist.ifBlank { "Dolphin Music" })
            .putString(MediaMetadata.METADATA_KEY_ALBUM, "Dolphin Music")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs.coerceAtLeast(0L))
            .apply {
                dolphinArtwork?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
            }
            .build()
        session.setMetadata(metadata)

        val pbState = if (state.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(pbState, state.positionMs.coerceAtLeast(0L), state.playbackSpeed)
                .build(),
        )
    }

    private fun buildLockScreenNotification(state: MusicPlayerState, song: PhoneSong): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val prevAction = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_previous),
            "Iyambere",
            servicePendingIntent(ACTION_PREV, 1),
        ).build()

        val playPauseAction = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(
                this,
                if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            ),
            if (state.isPlaying) "Hagarika" else "Vuza",
            servicePendingIntent(ACTION_PLAY_PAUSE, 2),
        ).build()

        val nextAction = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_next),
            "Ikurikira",
            servicePendingIntent(ACTION_NEXT, 3),
        ).build()

        val stopAction = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Funga",
            servicePendingIntent(ACTION_STOP, 4),
        ).build()

        val style = Notification.MediaStyle()
            .setMediaSession(mediaSession?.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder
            .setSmallIcon(R.drawable.ic_dolphin_fish)
            .setLargeIcon(dolphinArtwork)
            .setContentTitle(song.title)
            .setContentText(song.artist.ifBlank { "Dolphin Music" })
            .setSubText("Dolphin Music")
            .setContentIntent(openAppIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .setColor(Color.parseColor("#2B7BF7"))
            .setStyle(style)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(stopAction)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setColorized(true)
        }
        return builder.build()
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, DolphinMusicService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun stopForegroundCleanly() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        runCatching {
            getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Dolphin Music",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Lock-screen & background controls for Dolphin Music player."
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildDolphinArtworkBitmap(): Bitmap {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                Color.parseColor("#0B3DB8"),
                Color.parseColor("#041336"),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

        // Radiant gold halo ring behind the dolphin fish
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = Color.parseColor("#FFD54F")
        }
        canvas.drawCircle(size / 2f, size / 2f, 94f, ringPaint)

        val drawable = ContextCompat.getDrawable(this, R.drawable.ic_dolphin_fish)?.mutate()
        if (drawable != null) {
            drawable.setTint(Color.parseColor("#FFD54F"))
            val pad = 54
            drawable.setBounds(pad, pad, size - pad, size - pad)
            drawable.draw(canvas)
        }
        return bmp
    }

    companion object {
        private const val CHANNEL_ID = "dolphin_music_lockscreen_channel"
        private const val NOTIF_ID = 9055

        const val ACTION_SYNC = "com.example.music.ACTION_SYNC"
        const val ACTION_PLAY_PAUSE = "com.example.music.ACTION_PLAY_PAUSE"
        const val ACTION_PREV = "com.example.music.ACTION_PREV"
        const val ACTION_NEXT = "com.example.music.ACTION_NEXT"
        const val ACTION_STOP = "com.example.music.ACTION_STOP"

        fun sync(context: Context, isPlayingOrActive: Boolean) {
            val intent = Intent(context, DolphinMusicService::class.java).apply {
                action = if (isPlayingOrActive) ACTION_SYNC else ACTION_STOP
            }
            runCatching {
                if (isPlayingOrActive) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.stopService(intent)
                }
            }
        }
    }
}
