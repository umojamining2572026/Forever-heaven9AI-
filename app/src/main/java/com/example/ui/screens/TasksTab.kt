package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AgentTaskPlan
import com.example.ai.AgentTaskPriority
import com.example.ai.AgentTaskRunner
import com.example.ai.AgentTaskStatus
import com.example.ai.AutonomousTaskManager
import com.example.ai.PhoneAiAgentExecutor
import com.example.data.AppSettingsStore
import com.example.data.AutomationTask
import com.example.data.TaskStatus
import com.example.data.UiState
import kotlinx.coroutines.launch
import com.example.ui.theme.Amber400
import com.example.ui.theme.Amber900
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald900
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900

@Composable
fun TasksTab(
    tasksState: UiState<List<AutomationTask>>,
    onCycleStatus: (AutomationTask) -> Unit,
    onDeleteTask: (String) -> Unit,
    onCreateTask: (String, String) -> Unit,
    onOpenReports: () -> Unit = {},
    onLaunchMultiTask: (String, AgentTaskPriority) -> Unit = { _, _ -> },
    onResumeAgentPlan: (String) -> Unit = {},
    renderBackendUrl: String = "",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsStore = remember(context) { AppSettingsStore(context) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showPriorityGoalDialog by remember { mutableStateOf(false) }
    var showToolsAuditSheet by remember { mutableStateOf(false) }
    val agentPlans by AutonomousTaskManager.plans.collectAsStateWithLifecycle()
    val activeAgentPlan by AutonomousTaskManager.activePlan.collectAsStateWithLifecycle()
    var retryingPlanId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        AutonomousTaskManager.refreshFromDisk(context)
    }

    fun isOnlineNow(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950)
    ) {
        when (tasksState) {
            is UiState.Loading -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Sapphire400,
            )

            is UiState.Error -> ErrorNotice(
                message = tasksState.message,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )

            is UiState.Success -> {
                val tasks = tasksState.data
                val counts = remember(tasks) {
                    tasks.groupingBy { TaskStatus.fromWire(it.status) }.eachCount()
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    // ROG Agent Pipeline Checklist Header (matches PDF Reference Page 4)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Obsidian850,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                            .border(1.dp, Emerald400.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Agent Tasks · DOLPHIN AI 10", style = MaterialTheme.typography.titleSmall, color = Color.White)
                            listOf(
                                "Understanding your request",
                                "Planning the task",
                                "Executing with tools",
                                "Checking results & verification",
                                "Generating report",
                            ).forEach { stage ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Emerald400, modifier = Modifier.size(16.dp))
                                    Text(stage, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = onOpenReports,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).testTag("tasks_view_report_button"),
                                ) {
                                    Text("Export PDF", maxLines = 1)
                                }
                                Button(
                                    onClick = { showPriorityGoalDialog = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).testTag("tasks_priority_goal_button"),
                                ) {
                                    Text("Queue Goal", maxLines = 1)
                                }
                            }
                            activeAgentPlan?.let { live ->
                                AutonomousPhaseProgressBanner(
                                    plan = live,
                                    onCancel = { AutonomousTaskManager.cancelTask(context, live.id) },
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }

                    // Status summary metrics
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SummaryMetricCard(
                            label = "Queued",
                            count = counts[TaskStatus.QUEUED] ?: 0,
                            accent = Amber400,
                            container = Amber900,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricCard(
                            label = "Running",
                            count = counts[TaskStatus.RUNNING] ?: 0,
                            accent = Sapphire400,
                            container = Sapphire900,
                            modifier = Modifier.weight(1f),
                        )
                        SummaryMetricCard(
                            label = "Done",
                            count = counts[TaskStatus.COMPLETED] ?: 0,
                            accent = Emerald400,
                            container = Emerald900,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        item(key = "agent_plans_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SmartToy,
                                        contentDescription = "Autonomous AI tasks",
                                        tint = Sapphire400,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = "AI Agent Tasks (${agentPlans.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    IconButton(
                                        onClick = { showToolsAuditSheet = true },
                                        modifier = Modifier.testTag("tasks_tools_audit_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Build,
                                            contentDescription = "Tools and security audit logs",
                                            tint = Cyan400,
                                        )
                                    }
                                    IconButton(
                                        onClick = { AutonomousTaskManager.refreshFromDisk(context) },
                                        modifier = Modifier.testTag("refresh_agent_tasks_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Refresh AI Agent tasks",
                                            tint = Sapphire400,
                                        )
                                    }
                                }
                            }
                        }

                        if (agentPlans.isEmpty()) {
                            item(key = "agent_plans_empty") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Obsidian850,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                                ) {
                                    Text(
                                        text = "No autonomous agent runs yet. Commands from Chat, Voice, or Floating Dolphin appear here with numbered steps, execution time, and Pause/Resume/Cancel/Retry controls.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }
                            }
                        } else {
                            items(agentPlans.indices.toList(), key = { idx -> agentPlans[idx].id }) { idx ->
                                val plan = agentPlans[idx]
                                val fallbackNum = agentPlans.size - idx
                                AgentTaskPlanCard(
                                    plan = plan,
                                    fallbackNumber = fallbackNum,
                                    isRetrying = retryingPlanId == plan.id,
                                    onPause = {
                                        AgentTaskRunner.updatePlanStatus(context, plan.id, AgentTaskStatus.PAUSED)
                                        AutonomousTaskManager.refreshFromDisk(context)
                                    },
                                    onResume = {
                                        onResumeAgentPlan(plan.id)
                                        AutonomousTaskManager.refreshFromDisk(context)
                                    },
                                    onCancel = {
                                        AutonomousTaskManager.cancelTask(context, plan.id)
                                    },
                                    onRetry = {
                                        if (retryingPlanId == null) {
                                            retryingPlanId = plan.id
                                            scope.launch {
                                                try {
                                                    val online = isOnlineNow()
                                                    val runAutonomous = online &&
                                                        com.example.agent.DolphinAccessibilityService.isRunning() &&
                                                        (plan.plannerSource == "autonomous_screen_agent" ||
                                                            com.example.planner.PhoneSettingsController.wantsScreenToggleFollowThrough(plan.goal))
                                                    if (runAutonomous) {
                                                        val backendClient = com.example.ai.RenderBackendClient(settingsStore)
                                                        com.example.agent.DolphinAutonomousLoop.runGoal(
                                                            context = context,
                                                            goal = plan.goal,
                                                            settingsStore = settingsStore,
                                                            backendClient = backendClient,
                                                            languageDirective = settingsStore.current().appLanguage,
                                                            isCancelled = { false },
                                                            onProgress = { _, _, _ -> },
                                                        )
                                                    } else {
                                                        PhoneAiAgentExecutor.executePhoneGoal(
                                                            context = context,
                                                            rawPrompt = plan.goal,
                                                            settingsStore = settingsStore,
                                                            socialClient = null,
                                                            isOnline = online,
                                                            language = settingsStore.current().appLanguage,
                                                        )
                                                    }
                                                } finally {
                                                    AutonomousTaskManager.refreshFromDisk(context)
                                                    retryingPlanId = null
                                                }
                                            }
                                        }
                                    },
                                    onDelete = {
                                        AgentTaskRunner.deletePlan(context, plan.id)
                                        AutonomousTaskManager.refreshFromDisk(context)
                                    },
                                )
                            }
                        }

                        item(key = "manual_tasks_header") {
                            Text(
                                text = "Manual Tasks (${tasks.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                            )
                        }

                        if (tasks.isEmpty()) {
                            item(key = "manual_tasks_empty") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp, horizontal = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Emerald900),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.TaskAlt,
                                            contentDescription = null,
                                            tint = Emerald400,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.empty_tasks_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                    Text(
                                        text = stringResource(R.string.empty_tasks_body),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            items(tasks, key = { it.id }) { task ->
                                TaskCard(
                                    task = task,
                                    onCycleStatus = { onCycleStatus(task) },
                                    onDelete = { onDeleteTask(task.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            containerColor = Sapphire500,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_task_fab"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "Add task",
            )
        }
    }

    if (showAddDialog) {
        AddTaskDialog(
            onDismiss = { showAddDialog = false },
            onSave = { title, details ->
                onCreateTask(title, details)
                showAddDialog = false
            },
        )
    }

    if (showPriorityGoalDialog) {
        QueuePriorityAgentGoalDialog(
            onDismiss = { showPriorityGoalDialog = false },
            onLaunch = { goal, priority ->
                onLaunchMultiTask(goal, priority)
                showPriorityGoalDialog = false
            },
        )
    }

    if (showToolsAuditSheet) {
        ToolRegistryAndAuditSheet(
            isOnline = isOnlineNow(),
            renderUrl = renderBackendUrl,
            onSelectToolStarter = { starter ->
                showToolsAuditSheet = false
                onLaunchMultiTask(starter, AgentTaskPriority.NORMAL)
            },
            onDismiss = { showToolsAuditSheet = false },
        )
    }
}

@Composable
private fun QueuePriorityAgentGoalDialog(
    onDismiss: () -> Unit,
    onLaunch: (String, AgentTaskPriority) -> Unit,
) {
    var goal by remember { mutableStateOf("") }
    var selectedPriority by remember { mutableStateOf(AgentTaskPriority.HIGH) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian900,
        title = {
            Text("Queue Autonomous AI Goal", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    label = { Text("Goal (e.g. Check battery & news)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("priority_goal_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AgentTaskPriority.entries.forEach { priority ->
                        val selected = selectedPriority == priority
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) Sapphire900 else Obsidian850,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .border(
                                    1.dp,
                                    if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(999.dp),
                                )
                                .clickable { selectedPriority = priority }
                                .testTag("priority_chip_${priority.name.lowercase()}"),
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = priority.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onLaunch(goal.trim(), selectedPriority) },
                enabled = goal.isNotBlank(),
                modifier = Modifier.testTag("confirm_queue_goal_button"),
            ) {
                Text("Run Goal")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun SummaryMetricCard(
    label: String,
    count: Int,
    accent: Color,
    container: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = container.copy(alpha = 0.65f),
        modifier = modifier.border(1.dp, accent.copy(alpha = 0.3f), RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.headlineMedium,
                color = accent,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accent.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun TaskCard(
    task: AutomationTask,
    onCycleStatus: () -> Unit,
    onDelete: () -> Unit,
) {
    val status = TaskStatus.fromWire(task.status)
    val (bg, fg, icon) = when (status) {
        TaskStatus.COMPLETED -> Triple(Emerald900, Emerald400, Icons.Rounded.CheckCircle)
        TaskStatus.RUNNING -> Triple(Sapphire900, Sapphire400, Icons.Rounded.PlayCircle)
        TaskStatus.FAILED -> Triple(Rose900, Rose400, Icons.Rounded.ErrorOutline)
        TaskStatus.QUEUED -> Triple(Amber900, Amber400, Icons.Rounded.Schedule)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (task.details.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = task.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = bg,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .border(1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                        .clickable { onCycleStatus() }
                        .testTag("task_status_chip_${task.id}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = status.label,
                            tint = fg,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "${status.label} · Tap to advance",
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                        )
                    }
                }
            }

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete task",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun AddTaskDialog(
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var details by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian900,
        title = {
            Text(
                text = "New Automation Task",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Task Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_task_title_input"),
                )
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    label = { Text("Details") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("new_task_details_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, details) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("confirm_add_task_button"),
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}
