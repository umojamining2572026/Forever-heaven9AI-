package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Send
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learn.GradeResult
import com.example.learn.PracticeSession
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
fun LearnPracticeCard(
    session: PracticeSession,
    gradingOpenAnswer: Boolean,
    lastOpenGrade: GradeResult?,
    onGradeOpenAnswer: (questionIndex: Int, answerText: String) -> Unit,
    onClearOpenGrade: () -> Unit,
    onCompleteSession: (scorePercent: Int) -> Unit,
    onCloseSession: () -> Unit,
    lastAwardedXp: Int?,
) {
    var currentIndex by remember(session) { mutableIntStateOf(0) }
    var totalScorePoints by remember(session) { mutableIntStateOf(0) }
    var selectedOptionIndex by remember(session, currentIndex) { mutableStateOf<Int?>(null) }
    var openDraft by remember(session, currentIndex) { mutableStateOf("") }
    var finishedScore by remember(session) { mutableStateOf<Int?>(null) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, Cyan400.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            .testTag("practice_session_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.sessionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = Cyan400,
                    )
                    Text(
                        text = session.topic,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onCloseSession,
                    modifier = Modifier.testTag("close_practice_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Funga practice",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (finishedScore != null) {
                val pct = finishedScore ?: 0
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Sapphire900,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEvents,
                            contentDescription = null,
                            tint = if (pct >= 60) Emerald400 else Amber400,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = "Practice yaheze! $pct%",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (pct >= 60) Emerald400 else Amber400,
                            fontFamily = JetBrainsMonoFontFamily,
                        )
                        Text(
                            text = if (pct >= 75) {
                                "Vyiza cane cane! Uratera imbere rwose."
                            } else if (pct >= 50) {
                                "Wagerageje neza! Subira umenyereze ejo uzorushaho."
                            } else {
                                "Ntucike intege! Subira usome isomo hama wongere."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (lastAwardedXp != null) {
                            Text(
                                text = "+$lastAwardedXp XP · Umurongo w'imisi wavuguruwe!",
                                style = MaterialTheme.typography.labelLarge,
                                color = Cyan400,
                                fontFamily = JetBrainsMonoFontFamily,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = onCloseSession,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Emerald500,
                                contentColor = Obsidian950,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("finish_practice_button"),
                        ) {
                            Text("Subira ku Cirwa")
                        }
                    }
                }
                return@Column
            }

            val totalQ = session.questions.size
            val q = session.questions[currentIndex]
            val progress = (currentIndex + 1).toFloat() / totalQ.toFloat()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Ikibazo ${currentIndex + 1} / $totalQ",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = Sapphire400,
                )
                Text(
                    text = if (q.type == "mcq") "Hitamwo igisubizo" else "Andika igisubizo",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                color = Cyan400,
                trackColor = Obsidian800,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )

            Text(
                text = q.prompt,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            val canAdvance: Boolean
            val pointsForThisQuestion: Int

            if (q.type == "mcq") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    q.options.forEachIndexed { idx, opt ->
                        val picked = selectedOptionIndex
                        val isSelected = picked == idx
                        val isCorrect = idx == q.correctIndex
                        val bgColor = when {
                            picked == null -> Obsidian800
                            isCorrect -> Emerald500.copy(alpha = 0.22f)
                            isSelected && !isCorrect -> Rose400.copy(alpha = 0.22f)
                            else -> Obsidian800
                        }
                        val borderColor = when {
                            picked == null -> MaterialTheme.colorScheme.outlineVariant
                            isCorrect -> Emerald400
                            isSelected && !isCorrect -> Rose400
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = bgColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                                .clickable(enabled = picked == null) {
                                    selectedOptionIndex = idx
                                }
                                .testTag("practice_option_$idx"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .background(
                                            color = if (picked != null && isCorrect) Emerald400 else Obsidian850,
                                            shape = RoundedCornerShape(8.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = ('A' + idx).toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (picked != null && isCorrect) Obsidian950 else Cyan400,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = opt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                if (picked != null && isCorrect) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Vyukuri",
                                        tint = Emerald400,
                                        modifier = Modifier.size(18.dp),
                                    )
                                } else if (picked != null && isSelected && !isCorrect) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = "Si vyukuri",
                                        tint = Rose400,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (selectedOptionIndex != null && q.explanation.isNotBlank()) {
                    val right = selectedOptionIndex == q.correctIndex
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (right) Emerald500.copy(alpha = 0.14f) else Amber400.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = (if (right) "Vyiza cane! " else "Insiguro: ") + q.explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                canAdvance = selectedOptionIndex != null
                pointsForThisQuestion = if (selectedOptionIndex == q.correctIndex) 100 else 0
            } else {
                OutlinedTextField(
                    value = openDraft,
                    onValueChange = { openDraft = it },
                    label = { Text("Igisubizo cawe") },
                    placeholder = { Text("Andika igisubizo mu majambo yawe...") },
                    minLines = 2,
                    enabled = lastOpenGrade == null && !gradingOpenAnswer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("practice_open_answer_input"),
                )

                if (lastOpenGrade == null) {
                    Button(
                        onClick = {
                            if (openDraft.isNotBlank()) onGradeOpenAnswer(currentIndex, openDraft)
                        },
                        enabled = openDraft.isNotBlank() && !gradingOpenAnswer,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Sapphire400,
                            contentColor = Obsidian950,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("practice_grade_button"),
                    ) {
                        if (gradingOpenAnswer) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Obsidian950,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Dolphin AI iriko irakosora...")
                        } else {
                            Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Kosora na Dolphin AI")
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (lastOpenGrade.passed) Emerald500.copy(alpha = 0.16f) else Amber400.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Amanota: ${lastOpenGrade.score}%",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (lastOpenGrade.passed) Emerald400 else Amber400,
                            )
                            if (lastOpenGrade.feedback.isNotBlank()) {
                                Text(
                                    text = lastOpenGrade.feedback,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            if (lastOpenGrade.betterAnswer.isNotBlank()) {
                                Text(
                                    text = "Igisubizo ciza: ${lastOpenGrade.betterAnswer}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Cyan400,
                                )
                            }
                        }
                    }
                }

                canAdvance = lastOpenGrade != null
                pointsForThisQuestion = lastOpenGrade?.score ?: 0
            }

            if (canAdvance) {
                val isLast = currentIndex >= totalQ - 1
                OutlinedButton(
                    onClick = {
                        val updatedTotal = totalScorePoints + pointsForThisQuestion
                        onClearOpenGrade()
                        if (isLast) {
                            val avg = (updatedTotal.toFloat() / totalQ.toFloat()).toInt().coerceIn(0, 100)
                            finishedScore = avg
                            onCompleteSession(avg)
                        } else {
                            totalScorePoints = updatedTotal
                            currentIndex += 1
                            selectedOptionIndex = null
                            openDraft = ""
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("practice_next_button"),
                ) {
                    Text(
                        text = if (isLast) "Rangiza Practice & Bika Amanota" else "Ikibazo Gikurikira →",
                        color = Emerald400,
                    )
                }
            }
        }
    }
}
