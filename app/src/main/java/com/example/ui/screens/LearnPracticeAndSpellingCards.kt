package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.learn.LearningCourse
import com.example.learn.LearningState
import com.example.learn.SpellingWord
import com.example.learn.StarterCurriculumLibrary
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
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun TwoHourPracticeTimerCard(
    learningState: LearningState,
    onStartOrResume: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(learningState.practiceTimerRunning, learningState.practiceTimerEndMs) {
        while (learningState.practiceTimerRunning) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val remainingMs = if (learningState.practiceTimerRunning && learningState.practiceTimerEndMs > 0L) {
        (learningState.practiceTimerEndMs - nowMs).coerceAtLeast(0L)
    } else {
        learningState.practicePausedRemainingMs.coerceIn(0L, LearningState.TWO_HOURS_MS)
    }
    val elapsedMs = (LearningState.TWO_HOURS_MS - remainingMs).coerceIn(0L, LearningState.TWO_HOURS_MS)
    val elapsedMinutes = (elapsedMs / 60_000L).toInt()
    val progress = (elapsedMs.toFloat() / LearningState.TWO_HOURS_MS.toFloat()).coerceIn(0f, 1f)

    val phaseText = when {
        remainingMs <= 0L -> "Washoje Practice y'amasaha 2! Komera cane!"
        elapsedMinutes < 30 -> "Icyiciro 1/4 (0–30 min): Soma ivyigwa vyose"
        elapsedMinutes < 60 -> "Icyiciro 2/4 (30–60 min): Kwandika amajambo (Spelling)"
        elapsedMinutes < 90 -> "Icyiciro 3/4 (60–90 min): Kora Quiz Practice"
        else -> "Icyiciro 4/4 (90–120 min): Subiramwo ivyo wibeshemwo"
    }

    val totalSec = remainingMs / 1_000L
    val hours = totalSec / 3_600L
    val mins = (totalSec % 3_600L) / 60L
    val secs = totalSec % 60L
    val formatted = String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Cyan400.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = Cyan400, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Practice y'Amasaha 2 (120 min)",
                        style = MaterialTheme.typography.titleSmall,
                        color = Cyan400,
                    )
                }
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = if (learningState.practiceTimerRunning) Emerald400 else Amber400,
                )
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(6.dp)),
                color = Emerald400,
                trackColor = Obsidian800,
            )

            Text(
                text = phaseText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        if (learningState.practiceTimerRunning) onPause() else onStartOrResume()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (learningState.practiceTimerRunning) Amber400 else Emerald500,
                        contentColor = Obsidian950,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("two_hour_timer_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (learningState.practiceTimerRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (learningState.practiceTimerRunning) "Hagarika gato"
                        else if (elapsedMs > 0L && remainingMs > 0L) "Komeza"
                        else "Tangura Amasaha 2",
                        maxLines = 1,
                    )
                }
                OutlinedButton(
                    onClick = onReset,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("two_hour_timer_reset_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Tangura bundi busha", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
fun WordSpellingTrainerCard(
    course: LearningCourse,
    loadingWords: Boolean,
    onSpeakWord: (key: String, text: String, language: String) -> Unit,
    onGenerateMoreWords: (LearningCourse) -> Unit,
    onRecordSpellingResult: (courseId: String, correct: Boolean) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val wordList = remember(course.id, course.spellingWords) {
        course.spellingWords.ifEmpty { StarterCurriculumLibrary.buildDefaultSpellingWords(course.language) }
    }
    var index by remember(course.id, wordList.size) { mutableIntStateOf(0) }
    val currentWord: SpellingWord = wordList[index.coerceIn(0, (wordList.size - 1).coerceAtLeast(0))]

    var draft by remember(course.id, index) { mutableStateOf("") }
    var hideWord by remember(course.id) { mutableStateOf(false) }
    var feedback by remember(course.id, index) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var correctStreak by remember(course.id) { mutableIntStateOf(0) }

    fun checkSpelling() {
        val typed = draft.trim()
        if (typed.isBlank()) return
        keyboard?.hide()
        focusManager.clearFocus()
        val expected = currentWord.word.trim()
        val isMatch = typed.equals(expected, ignoreCase = true)
        if (isMatch) {
            correctStreak += 1
            feedback = true to "Vyiza cane! Wanditse neza \"$expected\"! (Streak: $correctStreak)"
        } else {
            correctStreak = 0
            val hint = buildLetterMismatchHint(typed, expected)
            feedback = false to "Hafi! Wanditse \"$typed\" — iciza ni \"$expected\" (${currentWord.syllables}). $hint"
        }
        onRecordSpellingResult(course.id, isMatch)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Sapphire400.copy(alpha = 0.5f), RoundedCornerShape(18.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = Sapphire400, modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            text = "Kwandika Ijambo (Spelling)",
                            style = MaterialTheme.typography.titleSmall,
                            color = Cyan400,
                        )
                        Text(
                            text = "Ijambo ${index + 1}/${wordList.size} · Imyitozo yo kwandika neza",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = { hideWord = !hideWord },
                    modifier = Modifier.testTag("spelling_toggle_hide_button"),
                ) {
                    Icon(
                        imageVector = if (hideWord) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = if (hideWord) "Erekana ijambo" else "Hisha ijambo",
                        tint = Cyan400,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Sapphire900,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (hideWord) {
                                "• ".repeat(currentWord.word.length.coerceAtLeast(3)).trim()
                            } else {
                                currentWord.word
                            },
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = Cyan400,
                        )
                        IconButton(
                            onClick = { onSpeakWord("spell_${course.id}_$index", currentWord.word, currentWord.language) },
                            modifier = Modifier.testTag("spelling_speak_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Umva ijambo",
                                tint = Emerald400,
                            )
                        }
                    }
                    Text(
                        text = "Insiguro (Kirundi): ${currentWord.meaningKirundi}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (!hideWord) {
                        Text(
                            text = "Imigabane: ${currentWord.syllables}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Amber400,
                        )
                    }
                    if (currentWord.exampleSentence.isNotBlank() && !hideWord) {
                        Text(
                            text = "Akarorero: \"${currentWord.exampleSentence}\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft,
                onValueChange = {
                    draft = it
                    feedback = null
                },
                label = { Text("Andika iri jambo hano") },
                placeholder = { Text("Andika neza buri nyuguti...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { checkSpelling() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spelling_input"),
            )

            feedback?.let { (ok, msg) ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (ok) Emerald500.copy(alpha = 0.16f) else Rose400.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (ok) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Emerald400, modifier = Modifier.size(18.dp))
                        }
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ok) Emerald400 else Rose400,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { checkSpelling() },
                    enabled = draft.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire400, contentColor = Obsidian950),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("spelling_check_button"),
                ) {
                    Text("Suzuma")
                }
                OutlinedButton(
                    onClick = {
                        index = (index + 1) % wordList.size
                        draft = ""
                        feedback = null
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("spelling_next_button"),
                ) {
                    Text("Ijambo rikurikira", maxLines = 1)
                }
            }

            OutlinedButton(
                onClick = { onGenerateMoreWords(course) },
                enabled = !loadingWords,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("spelling_generate_more_button"),
            ) {
                if (loadingWords) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Cyan400)
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Cyan400, modifier = Modifier.size(16.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("Amajambo 8 mashasha na AI", color = Cyan400)
            }
        }
    }
}

private fun buildLetterMismatchHint(typed: String, expected: String): String {
    val maxLen = minOf(typed.length, expected.length)
    for (i in 0 until maxLen) {
        if (!typed[i].equals(expected[i], ignoreCase = true)) {
            return "Ikosa ryatanguriye ku nyuguti ya ${i + 1} ('${typed[i]}' → '${expected[i]}')."
        }
    }
    return if (typed.length < expected.length) {
        "Habuzemwo inyuguti ${expected.length - typed.length}."
    } else {
        "Harimwo inyuguti zirenga (${typed.length - expected.length})."
    }
}
