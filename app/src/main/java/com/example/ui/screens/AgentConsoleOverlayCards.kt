package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AgentClarifierAndLearner
import com.example.ai.AgentExecutionPhase
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskStatus
import com.example.ai.AgentToolId
import com.example.ai.AgentToolRegistry
import com.example.ai.ClarificationPrompt
import com.example.ai.PendingConfirmationRequest
import com.example.ai.ToolRiskLevel
import com.example.auth.AgentExecutionLogStore
import com.example.ui.theme.Amber400
import com.example.ui.theme.Amber900
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald900
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val LIVE_PIPELINE_PHASES = listOf(
    AgentExecutionPhase.WAITING,
    AgentExecutionPhase.PLANNING,
    AgentExecutionPhase.EXECUTING,
    AgentExecutionPhase.VERIFYING,
)

@Composable
fun AutonomousPhaseProgressBanner(
    plan: AgentTaskPlan,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeIdx = LIVE_PIPELINE_PHASES.indexOf(plan.phase)
    val completedSteps = plan.steps.count { it.status == AgentTaskStatus.COMPLETED }
    val totalSteps = plan.steps.size.coerceAtLeast(1)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Obsidian850,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, Cyan400.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .testTag("autonomous_phase_banner"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = "Autonomous task progress",
                    tint = Cyan400,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${plan.phase.displayLabel} · ${plan.priority.label}",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Cyan400,
                        maxLines = 1,
                    )
                    Text(
                        text = plan.phaseDetail.ifBlank { plan.goal },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("agent_phase_cancel_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cancel,
                        contentDescription = "Cancel autonomous task",
                        tint = Rose400,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Cancel",
                        style = MaterialTheme.typography.labelSmall,
                        color = Rose400,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LIVE_PIPELINE_PHASES.forEachIndexed { idx, phase ->
                    val reached = activeIdx >= idx || plan.phase == AgentExecutionPhase.COMPLETED
                    val isCurrent = plan.phase == phase
                    val fg = when {
                        isCurrent -> Cyan400
                        reached -> Emerald400
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isCurrent) Sapphire900 else Obsidian900,
                        modifier = Modifier
                            .weight(1f)
                            .border(1.dp, fg.copy(alpha = if (isCurrent) 0.7f else 0.25f), RoundedCornerShape(999.dp)),
                    ) {
                        Text(
                            text = phase.displayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { (completedSteps.toFloat() / totalSteps.toFloat()).coerceIn(0.08f, 1f) },
                color = Cyan400,
                trackColor = Obsidian900,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClarificationPromptCard(
    prompt: ClarificationPrompt,
    onPickSuggestion: (String) -> Unit,
    onSubmitReply: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var replyText by remember(prompt.originalPrompt) { mutableStateOf("") }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Obsidian850,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, Amber400.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .testTag("clarification_prompt_card"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                    contentDescription = "Clarification question",
                    tint = Amber400,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Dolphin Clarifier",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Amber400,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("clarification_dismiss_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss clarification",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = prompt.question,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (prompt.suggestedReplies.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    prompt.suggestedReplies.forEachIndexed { idx, chip ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Obsidian900,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .border(1.dp, Cyan400.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                .clickable { onPickSuggestion(chip) }
                                .testTag("clarification_chip_$idx"),
                        ) {
                            Text(
                                text = chip,
                                style = MaterialTheme.typography.labelMedium,
                                color = Cyan400,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = replyText,
                    onValueChange = { replyText = it },
                    placeholder = { Text("Andika inyishu...", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("clarification_reply_input"),
                )
                Button(
                    onClick = { if (replyText.isNotBlank()) onSubmitReply(replyText.trim()) },
                    enabled = replyText.isNotBlank(),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("clarification_submit_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send clarification",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SecurityConfirmationCard(
    request: PendingConfirmationRequest,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Amber900.copy(alpha = 0.42f),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, Amber400.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
            .testTag("security_confirmation_card"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = "Confirmation required",
                    tint = Amber400,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Confirm Action · ${request.toolId.title}",
                    style = MaterialTheme.typography.titleSmall,
                    color = Amber400,
                )
            }
            Text(
                text = request.stepTitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
            )
            Text(
                text = request.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("confirm_deny_button"),
                ) {
                    Text("Deny", color = Rose400)
                }
                Button(
                    onClick = onApprove,
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire500),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("confirm_approve_button"),
                ) {
                    Text("Approve & Run")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolRegistryAndAuditSheet(
    isOnline: Boolean,
    renderUrl: String,
    onSelectToolStarter: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableIntStateOf(0) }
    val tools = remember(isOnline, renderUrl) {
        AgentToolRegistry.inspectAllTools(context, isOnline, renderUrl)
    }
    val toolStats = remember { AgentClarifierAndLearner.getAllToolStats(context) }
    var logs by remember { mutableStateOf(AgentExecutionLogStore.loadAll(context)) }
    val formatter = remember { SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Obsidian900,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 16.dp),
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
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = "Tools and security audit",
                        tint = Cyan400,
                    )
                    Text(
                        text = "Modular Tools & Audit Logs",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_tools_sheet_button"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close tools sheet", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("Tools (${tools.size})" to 0, "Audit Logs (${logs.size})" to 1).forEach { (label, idx) ->
                    val selected = activeTab == idx
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) Sapphire900 else Obsidian850,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .border(
                                1.dp,
                                if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable { activeTab = idx }
                            .testTag("tools_sheet_tab_$idx"),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (activeTab == 0) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                ) {
                    items(tools, key = { it.descriptor.id.wireId }) { item ->
                        val desc = item.descriptor
                        val stat = toolStats[desc.id.wireId]
                        val statusColor = if (item.connected) Emerald400 else Amber400
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Obsidian850,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, statusColor.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelectToolStarter(starterForTool(desc.id))
                                    onDismiss()
                                }
                                .testTag("tool_row_${desc.id.wireId}"),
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
                                        text = desc.titleIfAvailable(),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (item.connected) Emerald900 else Amber900,
                                    ) {
                                        Text(
                                            text = if (item.connected) "Connected" else "Action needed",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = statusColor,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = desc.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "${desc.riskLevel.label} · ${item.reason}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor,
                                        maxLines = 2,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (stat != null) {
                                        Text(
                                            text = "${stat.successRatePercent}% ok",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Cyan400,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = Emerald400, modifier = Modifier.size(16.dp))
                        Text("Encrypted AES-GCM Audit Trail", style = MaterialTheme.typography.labelMedium, color = Emerald400)
                    }
                    if (logs.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                AgentExecutionLogStore.clearAll(context)
                                logs = emptyList()
                            },
                            modifier = Modifier.testTag("clear_audit_logs_button"),
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = Rose400, modifier = Modifier.size(16.dp))
                            Text("Clear", color = Rose400, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
                if (logs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Nta bikorwa birandikwa muri Security Log ubu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    ) {
                        items(logs, key = { it.id }) { entry ->
                            val isOk = entry.outcome == "completed" || entry.outcome == "opened_composer" || entry.outcome == "authorized"
                            val accent = if (isOk) Emerald400 else Rose400
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Obsidian850,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, Obsidian800, RoundedCornerShape(10.dp)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${entry.toolId} · ${entry.outcome.uppercase()}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = accent,
                                        )
                                        Text(
                                            text = formatter.format(Date(entry.timestampMs)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = entry.stepTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (entry.detail.isNotBlank()) {
                                        Text(
                                            text = entry.detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

private fun com.example.ai.AgentToolDescriptor.titleIfAvailable(): String = id.title

private fun starterForTool(toolId: AgentToolId): String = when (toolId) {
    AgentToolId.WEB_RESEARCH -> "Amakuru agezweho y'uyu munsi"
    AgentToolId.FILE_MANAGER -> "Check my uploaded safe files and storage"
    AgentToolId.IMAGE_ANALYSIS -> "Sobanura iyi foto neza"
    AgentToolId.IMAGE_GENERATION -> "Nkorera ifoto ya Dolphin AI futuristic"
    AgentToolId.DOCUMENT_CREATOR -> "Kora raporo nshasha y'ibikorwa vy'uyu munsi"
    AgentToolId.PDF_PROCESSOR -> "Prepare a PDF summary of today's plan"
    AgentToolId.CALENDAR_REMINDER -> "Shyiraho gahunda mu kalindari: Inama ejo 9:00"
    AgentToolId.EMAIL_OPERATIONS -> "Prepare an email to partner@example.com subject Project Update"
    AgentToolId.PHONE_FUNCTIONS -> "Check battery and phone storage status"
    AgentToolId.APP_NAVIGATION -> "Fungura WhatsApp"
    AgentToolId.CAMERA_MIC -> "Start voice recognition command"
    AgentToolId.MINERAL_ANALYSIS -> "Suzuma ubwoko bw'iri buye (mineral analysis)"
    AgentToolId.PRODUCTIVITY_TOOLS -> "Bara 12500 * 4 hanyuma wibuke umugambi wanje"
    AgentToolId.SCREEN_CONTROL -> "Take a screenshot of my screen now"
}
