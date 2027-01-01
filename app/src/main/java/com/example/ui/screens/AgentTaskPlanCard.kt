package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AgentExecutionPhase
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskPriority
import com.example.ai.AgentTaskStatus
import com.example.ui.theme.Amber400
import com.example.ui.theme.Amber900
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald900
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentTaskPlanCard(
    plan: AgentTaskPlan,
    fallbackNumber: Int,
    isRetrying: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember(plan.id) { mutableStateOf(false) }

    val displayNumber = if (plan.taskNumber > 0) plan.taskNumber else fallbackNumber
    val totalSteps = plan.steps.size.coerceAtLeast(1)
    val completedSteps = plan.steps.count { it.status == AgentTaskStatus.COMPLETED }
    val pendingSteps = plan.steps.count {
        it.status == AgentTaskStatus.PENDING ||
            it.status == AgentTaskStatus.IN_PROGRESS ||
            it.status == AgentTaskStatus.PAUSED ||
            it.status == AgentTaskStatus.REQUIRES_AUTHORIZATION
    }
    val failedSteps = plan.steps.count {
        it.status == AgentTaskStatus.FAILED || it.status == AgentTaskStatus.CANCELLED
    }
    val progress = (completedSteps.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
    val activeStep = plan.steps.firstOrNull {
        it.status == AgentTaskStatus.IN_PROGRESS ||
            it.status == AgentTaskStatus.REQUIRES_AUTHORIZATION ||
            it.status == AgentTaskStatus.PENDING ||
            it.status == AgentTaskStatus.PAUSED
    } ?: plan.steps.lastOrNull()

    val (bg, fg, statusIcon) = agentStatusStyle(plan.overallStatus)
    val durationLabel = formatDurationMs(plan.executionTimeMs)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, fg.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
            .testTag("agent_plan_card_$displayNumber"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Sapphire900,
                    modifier = Modifier.border(1.dp, Sapphire400.copy(alpha = 0.4f), RoundedCornerShape(8.dp)),
                ) {
                    Text(
                        text = "#$displayNumber",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Sapphire400,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = plan.goal.ifBlank { "Autonomous task" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("agent_plan_expand_$displayNumber"),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Hide steps" else "Show steps",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = bg,
                        modifier = Modifier.border(1.dp, fg.copy(alpha = 0.4f), RoundedCornerShape(999.dp)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = plan.phase.displayLabel,
                                tint = fg,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = plan.phase.displayLabel.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = fg,
                            )
                        }
                    }
                    if (plan.priority != AgentTaskPriority.NORMAL) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Obsidian900,
                            modifier = Modifier.border(1.dp, Cyan400.copy(alpha = 0.4f), RoundedCornerShape(999.dp)),
                        ) {
                            Text(
                                text = plan.priority.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = Cyan400,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                Text(
                    text = "$completedSteps/${plan.steps.size} · $durationLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (plan.phaseDetail.isNotBlank() && plan.phaseDetail != plan.phase.displayLabel) {
                Text(
                    text = plan.phaseDetail,
                    style = MaterialTheme.typography.labelSmall,
                    color = Cyan400.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            LinearProgressIndicator(
                progress = { progress },
                color = fg,
                trackColor = Obsidian900,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Done: $completedSteps",
                    style = MaterialTheme.typography.labelSmall,
                    color = Emerald400,
                )
                Text(
                    text = "Pending: $pendingSteps",
                    style = MaterialTheme.typography.labelSmall,
                    color = Amber400,
                )
                Text(
                    text = "Failed: $failedSteps",
                    style = MaterialTheme.typography.labelSmall,
                    color = Rose400,
                )
                if (plan.attempts > 1) {
                    Text(
                        text = "Attempts: ${plan.attempts}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Cyan400,
                    )
                }
            }

            if (activeStep != null) {
                Text(
                    text = "Step ${activeStep.order}: ${activeStep.title}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Obsidian900)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    plan.steps.forEach { step ->
                        val (_, stepFg, stepIcon) = agentStatusStyle(step.status)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = stepIcon,
                                contentDescription = step.status.displayLabel,
                                tint = stepFg,
                                modifier = Modifier.padding(top = 2.dp).size(15.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${step.order}. ${step.title}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val detail = when {
                                    step.errorDetail.isNotBlank() -> step.errorDetail
                                    step.resultSummary.isNotBlank() -> step.resultSummary
                                    else -> step.status.displayLabel
                                }
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = stepFg.copy(alpha = 0.9f),
                                )
                            }
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (plan.overallStatus == AgentTaskStatus.PENDING || plan.overallStatus == AgentTaskStatus.IN_PROGRESS) {
                    TaskActionChip(
                        label = "Pause",
                        icon = Icons.Rounded.PauseCircle,
                        accent = Amber400,
                        tag = "agent_plan_pause_$displayNumber",
                        onClick = onPause,
                    )
                }
                if (plan.overallStatus == AgentTaskStatus.PAUSED) {
                    TaskActionChip(
                        label = "Resume",
                        icon = Icons.Rounded.PlayArrow,
                        accent = Sapphire400,
                        tag = "agent_plan_resume_$displayNumber",
                        onClick = onResume,
                    )
                }
                if (
                    plan.overallStatus == AgentTaskStatus.PENDING ||
                    plan.overallStatus == AgentTaskStatus.IN_PROGRESS ||
                    plan.overallStatus == AgentTaskStatus.PAUSED ||
                    plan.overallStatus == AgentTaskStatus.REQUIRES_AUTHORIZATION
                ) {
                    TaskActionChip(
                        label = "Cancel",
                        icon = Icons.Rounded.Cancel,
                        accent = Rose400,
                        tag = "agent_plan_cancel_$displayNumber",
                        onClick = onCancel,
                    )
                }
                TaskActionChip(
                    label = if (isRetrying) "Retrying..." else "Retry",
                    icon = Icons.Rounded.Refresh,
                    accent = Emerald400,
                    tag = "agent_plan_retry_$displayNumber",
                    enabled = !isRetrying,
                    onClick = onRetry,
                )
                TaskActionChip(
                    label = "Delete",
                    icon = Icons.Rounded.DeleteOutline,
                    accent = MaterialTheme.colorScheme.onSurfaceVariant,
                    tag = "agent_plan_delete_$displayNumber",
                    onClick = onDelete,
                )
            }
        }
    }
}

@Composable
private fun TaskActionChip(
    label: String,
    icon: ImageVector,
    accent: Color,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val alpha = if (enabled) 1f else 0.45f
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Obsidian900,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .border(1.dp, accent.copy(alpha = 0.4f * alpha), RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent.copy(alpha = alpha),
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(1.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accent.copy(alpha = alpha),
            )
        }
    }
}

private fun agentStatusStyle(status: AgentTaskStatus): Triple<Color, Color, ImageVector> = when (status) {
    AgentTaskStatus.COMPLETED -> Triple(Emerald900, Emerald400, Icons.Rounded.CheckCircle)
    AgentTaskStatus.IN_PROGRESS -> Triple(Sapphire900, Sapphire400, Icons.Rounded.PlayArrow)
    AgentTaskStatus.PAUSED -> Triple(Amber900, Amber400, Icons.Rounded.PauseCircle)
    AgentTaskStatus.CANCELLED -> Triple(Rose900, Rose400, Icons.Rounded.Cancel)
    AgentTaskStatus.FAILED -> Triple(Rose900, Rose400, Icons.Rounded.ErrorOutline)
    AgentTaskStatus.REQUIRES_AUTHORIZATION -> Triple(Amber900, Amber400, Icons.Rounded.Shield)
    AgentTaskStatus.PENDING -> Triple(Sapphire900, Sapphire400, Icons.Rounded.Schedule)
}

private fun formatDurationMs(ms: Long): String = when {
    ms <= 0L -> "—"
    ms < 1000L -> "${ms}ms"
    else -> String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)
}
