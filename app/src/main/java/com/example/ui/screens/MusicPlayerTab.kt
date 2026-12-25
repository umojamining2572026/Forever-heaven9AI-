package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald500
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
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var hasPermission by remember { mutableStateOf(PhoneMusicRepository.hasAudioPermission(context)) }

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
    }

    val filteredSongs = remember(songs, query) {
        PhoneMusicRepository.filterSongs(songs, query)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Search & Play / YouTube Auto-Fallback Bar
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.verticalGradient(listOf(Sapphire900, Obsidian850)),
                        shape = RoundedCornerShape(20.dp),
                    )
                    .border(1.dp, Cyan400.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Cyan400, modifier = Modifier.size(26.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Indirimbo (Phone & YouTube)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Andika izina ry'ururirimbo: iraruva muri phone, itarufise iraruhereza kuri YouTube.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Izina ry'ururirimbo canke umuhanzi") },
                        placeholder = { Text("Andika ururirimbo...") },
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
                                containerColor = Emerald500,
                                contentColor = Obsidian950,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("music_play_search_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Vuza")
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
                            Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = Rose400, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("YouTube", color = Rose400)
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

        // 2. Now Playing Full Card
        playerState.currentSong?.let { song ->
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, Emerald400.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                        .testTag("now_playing_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .background(Sapphire900, CircleShape)
                                .border(2.dp, Cyan400.copy(alpha = 0.6f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = Cyan400,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = Cyan400,
                            maxLines = 1,
                        )

                        val maxDur = playerState.durationMs.coerceAtLeast(1L).toFloat()
                        Slider(
                            value = playerState.positionMs.toFloat().coerceIn(0f, maxDur),
                            onValueChange = { onSeekTo(it.toLong()) },
                            valueRange = 0f..maxDur,
                            colors = SliderDefaults.colors(
                                thumbColor = Emerald400,
                                activeTrackColor = Emerald400,
                                inactiveTrackColor = Obsidian800,
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("music_seek_slider"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = PhoneMusicRepository.formatDuration(playerState.positionMs),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                            IconButton(onClick = onToggleShuffle, modifier = Modifier.testTag("music_shuffle_button")) {
                                Icon(
                                    imageVector = Icons.Rounded.Shuffle,
                                    contentDescription = "Shuffle",
                                    tint = if (playerState.shuffle) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = onPrevious, modifier = Modifier.testTag("music_prev_button")) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Cyan400)
                            }
                            Surface(
                                shape = CircleShape,
                                color = Emerald500,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clickable { onTogglePlayPause() }
                                    .testTag("music_play_pause_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                        tint = Obsidian950,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }
                            IconButton(onClick = onNext, modifier = Modifier.testTag("music_next_button")) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Cyan400)
                            }
                            IconButton(onClick = onToggleRepeatOne, modifier = Modifier.testTag("music_repeat_button")) {
                                Icon(
                                    imageVector = Icons.Rounded.RepeatOne,
                                    contentDescription = "Repeat",
                                    tint = if (playerState.repeatOne) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = onStop, modifier = Modifier.testTag("music_stop_button")) {
                                Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = Rose400)
                            }
                        }
                    }
                }
            }
        }

        // 3. Permission / Manual Audio Picker Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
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
                            text = if (hasPermission) "Indirimbo ziri muri Phone (${filteredSongs.size})" else "Uburenganzira bw'indirimbo",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (hasPermission) {
                            IconButton(onClick = onRefreshSongs, modifier = Modifier.testTag("refresh_songs_button")) {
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
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tora Indirimbo")
                        }
                    }
                }
            }
        }

        // 4. Phone Song Library List
        if (hasPermission && filteredSongs.isEmpty() && !songsLoading) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Obsidian850,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (query.isNotBlank()) {
                            "\"$query\" ntiyabonetse muri phone. Fyonda YouTube hejuru kugira uyironke."
                        } else {
                            "Nta ndirimbo zibonetse muri phone yawe."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(filteredSongs.take(120), key = { it.id }) { song ->
                val isCurrent = playerState.currentSong?.id == song.id
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCurrent) Sapphire900 else Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (isCurrent) Emerald400 else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onPlaySong(song, filteredSongs) }
                        .testTag("song_row_${song.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(Obsidian800, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isCurrent && playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = if (isCurrent) Emerald400 else Cyan400,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isCurrent) Emerald400 else MaterialTheme.colorScheme.onSurface,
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
