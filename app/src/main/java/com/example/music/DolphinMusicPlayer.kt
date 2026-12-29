package com.example.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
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

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}

enum class SongSortMode(val label: String) {
    TITLE("Izina"),
    ARTIST("Umuhanzi"),
    DURATION("Umwanya"),
    RECENT("Nshasha"),
}

data class MusicPlayerState(
    val currentSong: PhoneSong? = null,
    val queue: List<PhoneSong> = emptyList(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.ALL,
    val playbackSpeed: Float = 1.0f,
    val eqPreset: String = "Normal",
    val bassBoostPercent: Int = 0,
    val sleepTimerMinutes: Int = 0,
    val sleepTimerRemainingSec: Int = 0,
    val favoriteSongIds: Set<Long> = emptySet(),
    val sortMode: SongSortMode = SongSortMode.TITLE,
    val lastYouTubeFallback: String? = null,
    val errorMessage: String? = null,
) {
    val repeatOne: Boolean get() = repeatMode == RepeatMode.ONE
}

class DolphinMusicPlayer(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var mediaPlayer: MediaPlayer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var tickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var focusRequest: AudioFocusRequest? = null

    private val _state = MutableStateFlow(
        MusicPlayerState(
            favoriteSongIds = loadFavorites(),
            eqPreset = prefs.getString(KEY_EQ_PRESET, "Normal") ?: "Normal",
            bassBoostPercent = prefs.getInt(KEY_BASS_BOOST, 0).coerceIn(0, 100),
        )
    )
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
                applySpeedToPlayer(mp, _state.value.playbackSpeed)
                mp.start()
                attachAudioEffects(mp.audioSessionId)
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
                DolphinMusicService.sync(appContext, isPlayingOrActive = true)
            }
            player.setOnCompletionListener {
                when (_state.value.repeatMode) {
                    RepeatMode.ONE -> {
                        seekTo(0L)
                        runCatching { player.start() }
                        _state.value = _state.value.copy(isPlaying = true, positionMs = 0L)
                    }
                    RepeatMode.ALL -> playNext()
                    RepeatMode.OFF -> {
                        val st = _state.value
                        val idx = st.queue.indexOfFirst { it.id == st.currentSong?.id }
                        if (st.shuffle || (idx >= 0 && idx < st.queue.lastIndex)) {
                            playNext()
                        } else {
                            pause()
                            seekTo(0L)
                        }
                    }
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
                applySpeedToPlayer(mp, _state.value.playbackSpeed)
                mp.start()
                _state.value = _state.value.copy(isPlaying = true)
                startProgressTicker()
                DolphinMusicService.sync(appContext, isPlayingOrActive = true)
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
        if (_state.value.currentSong != null) {
            DolphinMusicService.sync(appContext, isPlayingOrActive = true)
        }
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

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _state.value = _state.value.copy(repeatMode = next)
    }

    fun toggleRepeatOne() {
        cycleRepeatMode()
    }

    fun setPlaybackSpeed(speed: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        _state.value = _state.value.copy(playbackSpeed = safeSpeed)
        mediaPlayer?.let { mp ->
            val wasPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
            applySpeedToPlayer(mp, safeSpeed)
            if (!wasPlaying) {
                runCatching { if (mp.isPlaying) mp.pause() }
            }
        }
    }

    fun setEqPreset(preset: String) {
        val safePreset = if (preset in EQ_PRESETS) preset else "Normal"
        val autoBass = when (safePreset) {
            "Bass Boost" -> 80
            "Rock" -> 50
            "Pop" -> 35
            else -> _state.value.bassBoostPercent
        }
        prefs.edit()
            .putString(KEY_EQ_PRESET, safePreset)
            .putInt(KEY_BASS_BOOST, autoBass)
            .apply()
        _state.value = _state.value.copy(eqPreset = safePreset, bassBoostPercent = autoBass)
        applyEqualizerPreset(safePreset)
        applyBassBoost(autoBass)
    }

    fun setBassBoostPercent(percent: Int) {
        val safe = percent.coerceIn(0, 100)
        prefs.edit().putInt(KEY_BASS_BOOST, safe).apply()
        _state.value = _state.value.copy(bassBoostPercent = safe)
        applyBassBoost(safe)
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        if (minutes <= 0) {
            _state.value = _state.value.copy(sleepTimerMinutes = 0, sleepTimerRemainingSec = 0)
            return
        }
        val totalSec = minutes * 60
        _state.value = _state.value.copy(sleepTimerMinutes = minutes, sleepTimerRemainingSec = totalSec)
        sleepTimerJob = scope.launch {
            var remaining = totalSec
            while (isActive && remaining > 0) {
                delay(1_000L)
                remaining -= 1
                _state.value = _state.value.copy(sleepTimerRemainingSec = remaining)
            }
            if (isActive && remaining <= 0) {
                pause()
                _state.value = _state.value.copy(sleepTimerMinutes = 0, sleepTimerRemainingSec = 0)
            }
        }
    }

    fun toggleFavorite(songId: Long) {
        val current = _state.value.favoriteSongIds
        val updated = if (songId in current) current - songId else current + songId
        saveFavorites(updated)
        _state.value = _state.value.copy(favoriteSongIds = updated)
    }

    fun setSortMode(mode: SongSortMode) {
        _state.value = _state.value.copy(sortMode = mode)
    }

    fun markYouTubeFallback(query: String) {
        _state.value = _state.value.copy(lastYouTubeFallback = query, errorMessage = null)
    }

    fun stop() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        stopMediaPlayerOnly()
        abandonAudioFocus()
        _state.value = _state.value.copy(
            currentSong = null,
            isPlaying = false,
            positionMs = 0L,
            durationMs = 0L,
            sleepTimerMinutes = 0,
            sleepTimerRemainingSec = 0,
            errorMessage = null,
        )
        DolphinMusicService.sync(appContext, isPlayingOrActive = false)
    }

    fun release() {
        stop()
    }

    private fun applySpeedToPlayer(mp: MediaPlayer, speed: Float) {
        runCatching {
            val params = mp.playbackParams
            params.speed = speed
            mp.playbackParams = params
        }
    }

    private fun attachAudioEffects(sessionId: Int) {
        releaseAudioEffects()
        runCatching {
            equalizer = Equalizer(0, sessionId).apply { enabled = true }
            applyEqualizerPreset(_state.value.eqPreset)
        }
        runCatching {
            bassBoost = BassBoost(0, sessionId).apply { enabled = true }
            applyBassBoost(_state.value.bassBoostPercent)
        }
    }

    private fun applyEqualizerPreset(presetName: String) {
        val eq = equalizer ?: return
        runCatching {
            val bands = eq.numberOfBands.toInt()
            val minLevel = eq.bandLevelRange[0].toInt()
            val maxLevel = eq.bandLevelRange[1].toInt()
            val curve = when (presetName) {
                "Bass Boost" -> listOf(0.85f, 0.55f, 0.1f, 0.0f, 0.1f)
                "Vocal" -> listOf(-0.25f, 0.15f, 0.65f, 0.55f, 0.2f)
                "Rock" -> listOf(0.6f, 0.3f, -0.15f, 0.4f, 0.65f)
                "Jazz" -> listOf(0.35f, 0.2f, 0.0f, 0.35f, 0.45f)
                "Pop" -> listOf(0.25f, 0.45f, 0.3f, 0.25f, 0.5f)
                else -> listOf(0f, 0f, 0f, 0f, 0f)
            }
            for (b in 0 until bands) {
                val factor = curve.getOrElse(b) { curve.last() }
                val level = if (factor >= 0f) (maxLevel * factor).toInt() else (-minLevel * factor).toInt()
                eq.setBandLevel(b.toShort(), level.coerceIn(minLevel, maxLevel).toShort())
            }
        }
    }

    private fun applyBassBoost(percent: Int) {
        val bb = bassBoost ?: return
        runCatching {
            val strength = (percent * 10).coerceIn(0, 1000).toShort()
            if (bb.strengthSupported) {
                bb.setStrength(strength)
            }
            bb.enabled = percent > 0
        }
    }

    private fun releaseAudioEffects() {
        equalizer?.let { runCatching { it.release() } }
        equalizer = null
        bassBoost?.let { runCatching { it.release() } }
        bassBoost = null
    }

    private fun stopMediaPlayerOnly() {
        tickerJob?.cancel()
        tickerJob = null
        releaseAudioEffects()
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
                delay(400L)
            }
        }
    }

    private fun loadFavorites(): Set<Long> =
        prefs.getStringSet(KEY_FAVORITES, null)
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            .orEmpty()

    private fun saveFavorites(ids: Set<Long>) {
        prefs.edit()
            .putStringSet(KEY_FAVORITES, ids.map { it.toString() }.toSet())
            .apply()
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

    companion object {
        private const val PREFS_NAME = "dolphin_music_player_prefs"
        private const val KEY_FAVORITES = "favorite_song_ids"
        private const val KEY_EQ_PRESET = "eq_preset"
        private const val KEY_BASS_BOOST = "bass_boost_percent"

        val EQ_PRESETS = listOf("Normal", "Bass Boost", "Vocal", "Rock", "Jazz", "Pop")
        val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val SLEEP_OPTIONS = listOf(0, 15, 30, 60)
    }
}
