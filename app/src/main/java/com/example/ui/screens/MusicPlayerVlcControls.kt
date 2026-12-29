package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.music.DolphinMusicPlayer
import com.example.music.MusicPlayerState
import com.example.ui.theme.Cyan400
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900

/**
 * Animated tech-blue equalizer visualizer inspired by VLC media players.
 */
@Composable
fun TechBlueVisualizerBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "music_visualizer")
    val barFactors = (0 until 12).map { index ->
        val animated by transition.animateFloat(
            initialValue = 0.2f + (index % 3) * 0.1f,
            targetValue = 0.95f - (index % 4) * 0.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 360 + (index % 5) * 95,
                    easing = FastOutSlowInEasing,
                ),
                repeatMode = AnimRepeatMode.Reverse,
            ),
            label = "bar_$index",
        )
        if (isPlaying) animated else 0.18f + (index % 3) * 0.08f
    }

    Row(
        modifier = modifier.height(34.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom,
    ) {
        barFactors.forEach { factor ->
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height((34f * factor).dp.coerceAtLeast(6.dp))
                    .background(
                        brush = Brush.verticalGradient(listOf(Cyan400, Sapphire400)),
                        shape = RoundedCornerShape(3.dp),
                    ),
            )
        }
    }
}

/**
 * Expandable VLC-style audio control deck: Equalizer presets, Bass Boost,
 * Playback Speed, and Sleep Timer in Dolphin's tech-blue palette.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MusicPlayerVlcControlsDeck(
    playerState: MusicPlayerState,
    onSelectSpeed: (Float) -> Unit,
    onSelectEqPreset: (String) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onSelectSleepMinutes: (Int) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Sapphire400.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .testTag("music_vlc_deck"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Equalizer Presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Equalizer (VLC Audio FX)",
                    style = MaterialTheme.typography.labelLarge,
                    color = Cyan400,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DolphinMusicPlayer.EQ_PRESETS.forEach { preset ->
                        val selected = playerState.eqPreset == preset
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectEqPreset(preset) },
                            label = { Text(preset) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Sapphire900,
                                selectedLabelColor = Cyan400,
                            ),
                            modifier = Modifier.testTag("music_eq_$preset"),
                        )
                    }
                }
            }

            // Bass Boost Slider
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Bass Boost",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${playerState.bassBoostPercent}%",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelMedium,
                        color = Cyan400,
                    )
                }
                Slider(
                    value = playerState.bassBoostPercent.toFloat(),
                    onValueChange = { onBassBoostChange(it.toInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = Cyan400,
                        activeTrackColor = Sapphire400,
                        inactiveTrackColor = Obsidian800,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("music_bass_slider"),
                )
            }

            // Playback Speed
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Umuvuduko (Playback Speed)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DolphinMusicPlayer.SPEED_OPTIONS.forEach { speed ->
                        val selected = kotlin.math.abs(playerState.playbackSpeed - speed) < 0.01f
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectSpeed(speed) },
                            label = { Text("${speed}x", fontFamily = JetBrainsMonoFontFamily) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Sapphire900,
                                selectedLabelColor = Cyan400,
                            ),
                            modifier = Modifier.testTag("music_speed_$speed"),
                        )
                    }
                }
            }

            // Sleep Timer
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Sleep Timer (Kuzimya yonyene)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (playerState.sleepTimerRemainingSec > 0) {
                        val min = playerState.sleepTimerRemainingSec / 60
                        val sec = playerState.sleepTimerRemainingSec % 60
                        Text(
                            text = String.format("%02d:%02d", min, sec),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = Cyan400,
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DolphinMusicPlayer.SLEEP_OPTIONS.forEach { mins ->
                        val selected = playerState.sleepTimerMinutes == mins
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectSleepMinutes(mins) },
                            label = { Text(if (mins == 0) "Off" else "${mins}m") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Sapphire900,
                                selectedLabelColor = Cyan400,
                            ),
                            modifier = Modifier.testTag("music_sleep_$mins"),
                        )
                    }
                }
            }
        }
    }
}
