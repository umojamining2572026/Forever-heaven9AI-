package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.music.DolphinSongIdentifier
import com.example.music.SongIdentifyResult
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.music.MusicPlayerState
import com.example.music.PhoneMusicRepository
import com.example.music.PhoneSong
import com.example.music.RepeatMode
import com.example.music.SongSortMode
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900

@Composable
fun MusicPlayerTab(
    songs: List<PhoneSong>,
    songsLoading: Boolean,
    playerState: MusicPlayerState,
    onRefreshSongs: () -> Unit,
    onSearchAndPlay: (String) -> Unit,
    onPlaySong: (PhoneSong, List<PhoneSong>) -> Unit,
    onPlayPickedUri: (Uri, String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeatOne: () -> Unit,
    onStop: () -> Unit,
    onOpenYouTube: (String) -> Unit,
    onSetSpeed: (Float) -> Unit = {},
    onSetEqPreset: (String) -> Unit = {},
    onSetBassBoost: (Int) -> Unit = {},
    onSetSleepTimer: (Int) -> Unit = {},
    onToggleFavorite: (Long) -> Unit = {},
    onSetSortMode: (SongSortMode) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var showVlcDeck by remember { mutableStateOf(false) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var hasPermission by remember { mutableStateOf(PhoneMusicRepository.hasAudioPermission(context)) }
    var isRecordingSong by remember { mutableStateOf(false) }
    var isIdentifyingSong by remember { mutableStateOf(false) }
    var songCountdownSec by remember { mutableIntStateOf(0) }
    var identifyResult by remember { mutableStateOf<SongIdentifyResult?>(DolphinSongIdentifier.getLastResult(context)) }
    var hasPendingOfflineClip by remember { mutableStateOf(DolphinSongIdentifier.hasPendingOfflineClip(context)) }

    fun startFiveSecondSongIdentify() {
        if (isRecordingSong || isIdentifyingSong) return
        scope.launch {
            isRecordingSong = true
            isIdentifyingSong = false
            songCountdownSec = 5
            val res = DolphinSongIdentifier.recordFiveSecondsAndIdentify(
                context = context,
                onCountdownTick = { sec -> songCountdownSec = sec },
                onIdentifying = {
                    isRecordingSong = false
                    isIdentifyingSong = true
                },
            )
            isRecordingSong = false
            isIdentifyingSong = false
            songCountdownSec = 0
            identifyResult = res
            hasPendingOfflineClip = DolphinSongIdentifier.hasPendingOfflineClip(context)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startFiveSecondSongIdentify()
        } else {
            identifyResult = SongIdentifyResult(
                found = false,
                errorMessage = "Uburenganzira bwa Microphone burakenewe kugira mfate amasegonda 5 y'ururirimbo.",
            )
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted || PhoneMusicRepository.hasAudioPermission(context)
        if (hasPermission) onRefreshSongs()
    }

    val pickAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull().orEmpty().ifBlank { "Indirimbo" }
            onPlayPickedUri(uri, name)
        }
    }

    LaunchedEffect(Unit) {
        hasPermission = PhoneMusicRepository.hasAudioPermission(context)
        if (hasPermission && songs.isEmpty()) onRefreshSongs()
        if (DolphinSongIdentifier.hasPendingOfflineClip(context) && DolphinSongIdentifier.isOnline(context)) {
            isIdentifyingSong = true
            val pendingRes = DolphinSongIdentifier.tryIdentifyPendingIfOnline(context, postNotification = false)
            isIdentifyingSong = false
            if (pendingRes != null) {
                identifyResult = pendingRes
            }
            hasPendingOfflineClip = DolphinSongIdentifier.hasPendingOfflineClip(context)
        }
    }

    val displaySongs = remember(songs, query, favoritesOnly, playerState.favoriteSongIds, playerState.sortMode) {
        val base = PhoneMusicRepository.filterSongs(songs, query)
        val favFiltered = if (favoritesOnly) {
            base.filter { it.id in playerState.favoriteSongIds }
        } else {
            base
        }
        when (playerState.sortMode) {
            SongSortMode.TITLE -> favFiltered.sortedBy { it.title.lowercase() }
            SongSortMode.ARTIST -> favFiltered.sortedBy { it.artist.lowercase() }
            SongSortMode.DURATION -> favFiltered.sortedByDescending { it.durationMs }
            SongSortMode.RECENT -> favFiltered.sortedByDescending { it.dateAddedSec }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Tech-Blue VLC Header & Search Bar
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.verticalGradient(listOf(Sapphire900, Obsidian850)),
                        shape = RoundedCornerShape(20.dp),
                    )
                    .border(1.dp, Cyan400.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(Obsidian800, CircleShape)
                                .border(1.5.dp, Cyan400.copy(alpha = 0.85f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_dolphin_fish),
                                contentDescription = "Dolphin Music",
                                tint = Cyan400,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Dolphin Music",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Cyan400,
                            )
                            Text(
                                text = "VLC-style · Lock Screen · EQ · Bass · Speed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { showVlcDeck = !showVlcDeck },
                            modifier = Modifier.testTag("music_toggle_vlc_deck_button"),
                        ) {
                            Icon(
                                Icons.Rounded.Tune,
                                contentDescription = "Equalizer na Settings",
                                tint = if (showVlcDeck) Cyan400 else Sapphire400,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Rondera ururirimbo canke umuhanzi") },
                        placeholder = { Text("Andika izina ry'ururirimbo...") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Cyan400) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("music_search_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                if (query.isNotBlank()) onSearchAndPlay(query.trim())
                            },
                            enabled = query.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Sapphire400,
                                contentColor = Obsidian950,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("music_play_search_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Vuza", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = {
                                if (query.isNotBlank()) onOpenYouTube(query.trim())
                            },
                            enabled = query.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("music_youtube_button"),
                        ) {
                            Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("YouTube", color = Cyan400)
                        }
                    }

                    // 5-Second Song Recognition Button (Shazam-style, works offline -> auto-lookup on reconnect)
                    Button(
                        onClick = {
                            if (DolphinSongIdentifier.hasRecordPermission(context)) {
                                startFiveSecondSongIdentify()
                            } else {
                                micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        enabled = !isRecordingSong && !isIdentifyingSong,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecordingSong) Rose400 else Cyan400,
                            contentColor = Obsidian950,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("music_identify_5s_button"),
                    ) {
                        when {
                            isRecordingSong -> {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Ndi gufata amajwi... ${songCountdownSec}s", fontWeight = FontWeight.Bold)
                            }
                            isIdentifyingSong -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Obsidian950,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Ndiko ndarondera kuri internet...", fontWeight = FontWeight.Bold)
                            }
                            else -> {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Menya ururirimbo (5s)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (hasPendingOfflineClip && !isIdentifyingSong) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Obsidian800,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Amasegonda 5 yabitswe! Dolphin izorondera urwo ruririmbo yonyene niwahura na internet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Amber400,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    identifyResult?.let { res ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Obsidian800,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = 1.dp,
                                    color = if (res.found) Cyan400.copy(alpha = 0.7f) else Amber400.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(12.dp),
                                ),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = when {
                                            res.found -> "🎵 ${res.title}${if (res.artist.isNotBlank()) " — ${res.artist}" else ""}"
                                            res.savedOffline -> "Yabitswe kugira ironderwe online"
                                            else -> "Ntirwamenyekanye"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (res.found) Cyan400 else Amber400,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { identifyResult = null },
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Funga", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                val detail = res.summary.ifBlank { res.errorMessage.orEmpty() }
                                if (detail.isNotBlank()) {
                                    Text(
                                        text = detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                if (res.found && res.lyricsHint.isNotBlank()) {
                                    Text(
                                        text = "Amajambo: \"${res.lyricsHint}\"",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (res.found) {
                                    val searchTarget = res.youtubeQuery.ifBlank {
                                        listOf(res.title, res.artist).filter { it.isNotBlank() }.joinToString(" ")
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                query = res.title
                                                onSearchAndPlay(res.title)
                                            },
                                            modifier = Modifier.weight(1f).height(48.dp),
                                        ) {
                                            Text("Vuza kuri Phone", maxLines = 1)
                                        }
                                        Button(
                                            onClick = { onOpenYouTube(searchTarget) },
                                            colors = ButtonDefaults.buttonColors(containerColor = Sapphire400, contentColor = Obsidian950),
                                            modifier = Modifier.weight(1f).height(48.dp),
                                        ) {
                                            Text("YouTube", maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    playerState.lastYouTubeFallback?.let { ytQuery ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Obsidian800,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "\"$ytQuery\" ntiyabonetse muri phone — nafunguye YouTube.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Amber400,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    playerState.errorMessage?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Obsidian800,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = Rose400,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }
        }

        // 2. VLC-Style Now Playing Hero Card (Tech-Blue)
        playerState.currentSong?.let { song ->
            val isFav = song.id in playerState.favoriteSongIds
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            brush = Brush.verticalGradient(listOf(Sapphire900, Obsidian850)),
                            shape = RoundedCornerShape(22.dp),
                        )
                        .border(1.5.dp, Cyan400.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
                        .padding(16.dp)
                        .testTag("now_playing_card"),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Obsidian800,
                            ) {
                                Text(
                                    text = "${playerState.eqPreset} · ${playerState.playbackSpeed}x",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Cyan400,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            IconButton(
                                onClick = { onToggleFavorite(song.id) },
                                modifier = Modifier.testTag("music_now_playing_favorite"),
                            ) {
                                Icon(
                                    imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isFav) "Kura muri favorites" else "Shira muri favorites",
                                    tint = if (isFav) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        TechBlueVisualizerBars(
                            isPlaying = playerState.isPlaying,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (song.album.isNotBlank()) "${song.artist} · ${song.album}" else song.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = Cyan400,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        val maxDur = playerState.durationMs.coerceAtLeast(1L).toFloat()
                        Slider(
                            value = playerState.positionMs.toFloat().coerceIn(0f, maxDur),
                            onValueChange = { onSeekTo(it.toLong()) },
                            valueRange = 0f..maxDur,
                            colors = SliderDefaults.colors(
                                thumbColor = Cyan400,
                                activeTrackColor = Cyan400,
                                inactiveTrackColor = Obsidian800,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("music_seek_slider"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = PhoneMusicRepository.formatDuration(playerState.positionMs),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = Cyan400,
                            )
                            if (playerState.sleepTimerRemainingSec > 0) {
                                val min = playerState.sleepTimerRemainingSec / 60
                                val sec = playerState.sleepTimerRemainingSec % 60
                                Text(
                                    text = "Sleep ${String.format("%02d:%02d", min, sec)}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Sapphire400,
                                )
                            }
                            Text(
                                text = PhoneMusicRepository.formatDuration(playerState.durationMs),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = onToggleShuffle,
                                modifier = Modifier.testTag("music_shuffle_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = "Shuffle",
                                    tint = if (playerState.shuffle) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = onPrevious,
                                modifier = Modifier.testTag("music_prev_button"),
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Indirimbo ibanza", tint = Cyan400)
                            }
                            Surface(
                                shape = CircleShape,
                                color = Cyan400,
                                modifier = Modifier
                                    .size(58.dp)
                                    .clickable { onTogglePlayPause() }
                                    .testTag("music_play_pause_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (playerState.isPlaying) "Hagarika gato" else "Vuza",
                                        tint = Obsidian950,
                                        modifier = Modifier.size(32.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = onNext,
                                modifier = Modifier.testTag("music_next_button"),
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Indirimbo ikurikira", tint = Cyan400)
                            }
                            IconButton(
                                onClick = onToggleRepeatOne,
                                modifier = Modifier.testTag("music_repeat_button"),
                            ) {
                                Icon(
                                    imageVector = if (playerState.repeatMode == RepeatMode.ONE) {
                                        Icons.Rounded.RepeatOne
                                    } else {
                                        Icons.Rounded.Repeat
                                    },
                                    contentDescription = "Repeat: ${playerState.repeatMode.name}",
                                    tint = if (playerState.repeatMode == RepeatMode.OFF) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        Cyan400
                                    },
                                )
                            }
                            IconButton(
                                onClick = onStop,
                                modifier = Modifier.testTag("music_stop_button"),
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = "Hagarika", tint = Rose400)
                            }
                        }
                    }
                }
            }
        }

        // 3. Quick Audio FX Toggle Strip + Expandable VLC Deck
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = showVlcDeck,
                        onClick = { showVlcDeck = !showVlcDeck },
                        leadingIcon = {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text("EQ: ${playerState.eqPreset} · ${playerState.playbackSpeed}x")
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Sapphire900,
                            selectedLabelColor = Cyan400,
                        ),
                        modifier = Modifier.testTag("music_fx_chip"),
                    )
                    FilterChip(
                        selected = favoritesOnly,
                        onClick = { favoritesOnly = !favoritesOnly },
                        leadingIcon = {
                            Icon(
                                if (favoritesOnly) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Favorites (${playerState.favoriteSongIds.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Sapphire900,
                            selectedLabelColor = Cyan400,
                        ),
                        modifier = Modifier.testTag("music_favorites_filter_chip"),
                    )
                    SongSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = playerState.sortMode == mode,
                            onClick = { onSetSortMode(mode) },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Sapphire900,
                                selectedLabelColor = Cyan400,
                            ),
                            modifier = Modifier.testTag("music_sort_${mode.name.lowercase()}"),
                        )
                    }
                }

                AnimatedVisibility(visible = showVlcDeck) {
                    MusicPlayerVlcControlsDeck(
                        playerState = playerState,
                        onSelectSpeed = onSetSpeed,
                        onSelectEqPreset = onSetEqPreset,
                        onBassBoostChange = onSetBassBoost,
                        onSelectSleepMinutes = onSetSleepTimer,
                    )
                }
            }
        }

        // 4. Library Header & Permission / File Picker
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Sapphire400.copy(alpha = 0.28f), RoundedCornerShape(16.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (hasPermission) "Indirimbo za Phone (${displaySongs.size})" else "Uburenganzira bw'indirimbo",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (hasPermission) {
                            IconButton(
                                onClick = onRefreshSongs,
                                modifier = Modifier.testTag("refresh_songs_button"),
                            ) {
                                if (songsLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Cyan400)
                                } else {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = Cyan400)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!hasPermission) {
                            Button(
                                onClick = {
                                    audioPermissionLauncher.launch(PhoneMusicRepository.requiredAudioPermission())
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Sapphire400,
                                    contentColor = Obsidian950,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("grant_audio_permission_button"),
                            ) {
                                Text("Emera Indirimbo")
                            }
                        }
                        OutlinedButton(
                            onClick = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pick_audio_file_button"),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = Cyan400, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tora Indirimbo", color = Cyan400)
                        }
                    }
                }
            }
        }

        // 5. Phone Song Library List (Tech-Blue)
        if (hasPermission && displaySongs.isEmpty() && !songsLoading) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Obsidian850,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = when {
                            favoritesOnly -> "Nta ndirimbo ziri muri Favorites. Fyonda umutima ku ndirimbo ukunda."
                            query.isNotBlank() -> "\"$query\" ntiyabonetse muri phone. Fyonda YouTube hejuru kugira uyironke."
                            else -> "Nta ndirimbo zibonetse muri phone yawe."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(displaySongs.take(150), key = { it.id }) { song ->
                val isCurrent = playerState.currentSong?.id == song.id
                val isFav = song.id in playerState.favoriteSongIds
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCurrent) Sapphire900 else Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (isCurrent) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onPlaySong(song, displaySongs) }
                        .testTag("song_row_${song.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(Obsidian800, RoundedCornerShape(10.dp))
                                .border(
                                    1.dp,
                                    if (isCurrent) Cyan400.copy(alpha = 0.7f) else Sapphire400.copy(alpha = 0.25f),
                                    RoundedCornerShape(10.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isCurrent && playerState.isPlaying) {
                                    Icons.Rounded.GraphicEq
                                } else {
                                    Icons.Rounded.MusicNote
                                },
                                contentDescription = null,
                                tint = if (isCurrent) Cyan400 else Sapphire400,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isCurrent) Cyan400 else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = song.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = PhoneMusicRepository.formatDuration(song.durationMs),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isCurrent) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(
                            onClick = { onToggleFavorite(song.id) },
                            modifier = Modifier.testTag("song_fav_${song.id}"),
                        ) {
                            Icon(
                                imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Favorite",
                                tint = if (isFav) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
