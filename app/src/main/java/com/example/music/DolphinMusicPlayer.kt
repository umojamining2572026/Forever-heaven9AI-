package com.example.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MusicPlayerState(
    val currentSong: PhoneSong? = null,
    val queue: List<PhoneSong> = emptyList(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatOne: Boolean = false,
    val lastYouTubeFallback: String? = null,
    val errorMessage: String? = null,
)

class DolphinMusicPlayer(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var mediaPlayer: MediaPlayer? = null
    private var tickerJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null

    private val _state = MutableStateFlow(MusicPlayerState())
    val state: StateFlow<MusicPlayerState> = _state.asStateFlow()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_GAIN -> {
                mediaPlayer?.let { mp ->
                    if (!mp.isPlaying && _state.value.currentSong != null) {
                        runCatching { mp.setVolume(1f, 1f) }
                    }
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                runCatching { mediaPlayer?.setVolume(0.25f, 0.25f) }
            }
        }
    }

    fun playSong(song: PhoneSong, queue: List<PhoneSong> = listOf(song)) {
        val activeQueue = if (queue.isEmpty()) listOf(song) else queue
        stopMediaPlayerOnly()
        if (!requestAudioFocus()) {
            _state.value = _state.value.copy(errorMessage = "Audio focus ntiryabonetse ubu.")
            return
        }

        val player = MediaPlayer()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            player.setDataSource(appContext, song.contentUri)
            player.setOnPreparedListener { mp ->
                mp.start()
                val dur = mp.duration.toLong().coerceAtLeast(song.durationMs)
                _state.value = _state.value.copy(
                    currentSong = song,
                    queue = activeQueue,
                    isPlaying = true,
                    positionMs = 0L,
                    durationMs = dur,
                    lastYouTubeFallback = null,
                    errorMessage = null,
                )
                startProgressTicker()
            }
            player.setOnCompletionListener {
                if (_state.value.repeatOne) {
                    seekTo(0L)
                    runCatching { player.start() }
                    _state.value = _state.value.copy(isPlaying = true, positionMs = 0L)
                } else {
                    playNext()
                }
            }
            player.setOnErrorListener { _, _, _ ->
                _state.value = _state.value.copy(
                    isPlaying = false,
                    errorMessage = "Ntivyakunze kuvuza \"${song.title}\".",
                )
                true
            }
            mediaPlayer = player
            player.prepareAsync()
        } catch (e: Exception) {
            runCatching { player.release() }
            mediaPlayer = null
            _state.value = _state.value.copy(
                isPlaying = false,
                errorMessage = e.localizedMessage ?: "Ntivyakunze gufungura indirimbo.",
            )
        }
    }

    fun playPickedAudioUri(uri: Uri, displayName: String) {
        val song = PhoneSong(
            id = uri.hashCode().toLong(),
            title = displayName.substringBeforeLast('.').ifBlank { "Indirimbo watoye" },
            artist = "Kuri Phone",
            album = "",
            durationMs = 0L,
            contentUri = uri,
        )
        playSong(song, listOf(song))
    }

    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) {
            pause()
        } else if (requestAudioFocus()) {
            runCatching {
                mp.setVolume(1f, 1f)
                mp.start()
                _state.value = _state.value.copy(isPlaying = true)
                startProgressTicker()
            }
        }
    }

    fun pause() {
        mediaPlayer?.let { mp ->
            if (runCatching { mp.isPlaying }.getOrDefault(false)) {
                runCatching { mp.pause() }
            }
        }
        tickerJob?.cancel()
        _state.value = _state.value.copy(isPlaying = false)
    }

    fun playNext() {
        val st = _state.value
        val queue = st.queue
        if (queue.isEmpty()) {
            stop()
            return
        }
        val nextSong = if (st.shuffle && queue.size > 1) {
            queue.filterNot { it.id == st.currentSong?.id }.randomOrNull() ?: queue.first()
        } else {
            val idx = queue.indexOfFirst { it.id == st.currentSong?.id }
            val nextIdx = if (idx < 0) 0 else (idx + 1) % queue.size
            queue[nextIdx]
        }
        playSong(nextSong, queue)
    }

    fun playPrevious() {
        val st = _state.value
        val queue = st.queue
        if (queue.isEmpty()) return
        if (st.positionMs > 4_000L) {
            seekTo(0L)
            return
        }
        val idx = queue.indexOfFirst { it.id == st.currentSong?.id }
        val prevIdx = if (idx <= 0) queue.lastIndex else idx - 1
        playSong(queue[prevIdx], queue)
    }

    fun seekTo(positionMs: Long) {
        val mp = mediaPlayer ?: return
        val target = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
        runCatching {
            mp.seekTo(target.toInt())
            _state.value = _state.value.copy(positionMs = target)
        }
    }

    fun toggleShuffle() {
        _state.value = _state.value.copy(shuffle = !_state.value.shuffle)
    }

    fun toggleRepeatOne() {
        _state.value = _state.value.copy(repeatOne = !_state.value.repeatOne)
    }

    fun markYouTubeFallback(query: String) {
        _state.value = _state.value.copy(lastYouTubeFallback = query, errorMessage = null)
    }

    fun stop() {
        stopMediaPlayerOnly()
        abandonAudioFocus()
        _state.value = _state.value.copy(
            currentSong = null,
            isPlaying = false,
            positionMs = 0L,
            durationMs = 0L,
            errorMessage = null,
        )
    }

    fun release() {
        stop()
    }

    private fun stopMediaPlayerOnly() {
        tickerJob?.cancel()
        tickerJob = null
        mediaPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        mediaPlayer = null
    }

    private fun startProgressTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val mp = mediaPlayer ?: break
                val playing = runCatching { mp.isPlaying }.getOrDefault(false)
                if (!playing) break
                val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
                _state.value = _state.value.copy(positionMs = pos)
                delay(500L)
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { focusRequest = it }
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
    }
}
