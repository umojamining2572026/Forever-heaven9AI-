package com.example.ui.screens

import android.Manifest
import android.os.Build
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DailyAction
import com.example.data.DailyActionStatus
import com.example.data.DailyActionType
import com.example.data.PlannerPreferences
import com.example.data.UiState
import com.example.planner.DailyPlannerNotifications
import com.example.planner.DailyPlannerScheduler
import com.example.planner.PhoneActionLauncher
import com.example.ui.theme.Amber400
import com.example.ui.theme.Amber900
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald500
import com.example.ui.theme.Emerald900
import com.example.ui.theme.JetBrainsMonoFontFamily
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailyPlannerTab(
    actionsState: UiState<List<DailyAction>>,
    prefs: PlannerPreferences,
    planningInProgress: Boolean,
    executingActionId: String?,
    onSubmitEveningPlan: (String) -> Unit,
    onUpdateSchedule: (PlannerPreferences) -> Unit,
    onTestEveningNotification: () -> Unit,
    onRunActionNow: (DailyAction) -> Unit,
    onToggleDone: (DailyAction) -> Unit,
    onDeleteAction: (String) -> Unit,
) {
    val context = LocalContext.current
    var hasNotifPermission by remember {
        mutableStateOf(DailyPlannerNotifications.hasNotificationPermission(context))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
    }

    var eveningInput by remember { mutableStateOf("") }
    var editingEveningTime by remember { mutableStateOf(false) }
    var editingMorningTime by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950)
            .imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Notification Permission Card (Android 13+)
        if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Amber900.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Amber400.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = Amber400,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Emera Notifications",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Bishobora gutuma ikubaza buri mugoroba ikanakwibutsa ejo igihe cigeze.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Amber400,
                                contentColor = Obsidian950,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("enable_notifications_button"),
                        ) {
                            Text("Emera")
                        }
                    }
                }
            }
        }

        // Evening Check-In Hero Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(Sapphire900.copy(alpha = 0.85f), Obsidian850),
                        ),
                        shape = RoundedCornerShape(20.dp),
                    )
                    .border(1.dp, Sapphire400.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(Sapphire500.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bedtime,
                                contentDescription = null,
                                tint = Cyan400,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.evening_checkin_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.evening_checkin_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = eveningInput,
                        onValueChange = { eveningInput = it },
                        placeholder = {
                            Text("Akarorero: Saa 08:00 andikira SMS +25779123456 umubaze ko inama ikiriho. Saa 10:00 ntegure raporo ya AI.")
                        },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Cyan400,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedContainerColor = Obsidian950.copy(alpha = 0.9f),
                            unfocusedContainerColor = Obsidian950.copy(alpha = 0.7f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("evening_plan_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                val text = eveningInput.trim()
                                if (text.isNotEmpty()) {
                                    onSubmitEveningPlan(text)
                                    eveningInput = ""
                                }
                            },
                            enabled = !planningInProgress && eveningInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Emerald500,
                                contentColor = Obsidian950,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("submit_evening_plan_button"),
                        ) {
                            if (planningInProgress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Obsidian950,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Iriko irategura...")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.plan_tomorrow_button))
                            }
                        }
                    }

                    Text(
                        text = "Ibituma umutekano ukomera: ku butumwa bwa SMS, WhatsApp canke guhamagara, porogaramu igutegurira ubutumwa bwose ikakwibutsa ku gihe; wewe ufyonda gusa rimwe kuri Send.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Daily Reminder Schedule Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsNone,
                            contentDescription = null,
                            tint = Sapphire400,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.daily_reminders_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    ScheduleRow(
                        icon = Icons.Rounded.Bedtime,
                        accent = Cyan400,
                        label = "Ikibazo co kumugoroba",
                        timeLabel = DailyPlannerScheduler.formatTime(prefs.eveningHour, prefs.eveningMinute),
                        checked = prefs.eveningEnabled,
                        onTimeClick = { editingEveningTime = true },
                        onToggle = { enabled ->
                            onUpdateSchedule(prefs.copy(eveningEnabled = enabled))
                        },
                        switchTestTag = "evening_reminder_switch",
                        timeTestTag = "evening_time_button",
                    )

                    ScheduleRow(
                        icon = Icons.Rounded.WbSunny,
                        accent = Amber400,
                        label = "Gutangura mugitondo",
                        timeLabel = DailyPlannerScheduler.formatTime(prefs.morningHour, prefs.morningMinute),
                        checked = prefs.morningEnabled,
                        onTimeClick = { editingMorningTime = true },
                        onToggle = { enabled ->
                            onUpdateSchedule(prefs.copy(morningEnabled = enabled))
                        },
                        switchTestTag = "morning_reminder_switch",
                        timeTestTag = "morning_time_button",
                    )

                    OutlinedButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onTestEveningNotification()
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("test_evening_notification_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Gerageza ubutumwa bwo kumugoroba ubu")
                    }
                }
            }
        }

        // Scheduled Actions Header
        item {
            Text(
                text = "Ibikorwa vyategekanijwe",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        when (actionsState) {
            is UiState.Loading -> item {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Sapphire400)
                }
            }

            is UiState.Error -> item {
                Text(
                    text = actionsState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Rose400,
                )
            }

            is UiState.Success -> {
                val actions = actionsState.data
                if (actions.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Obsidian850.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(24.dp)
                                    .widthIn(max = 380.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp),
                                )
                                Text(
                                    text = "Nta bikorwa vy'ejo birabikwa",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Andika hejuru ibikorwa ushaka ejo, Forever Heaven 8 AI irabitegura ikanakwibutsa ku gihe.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(actions, key = { it.id }) { action ->
                        DailyActionCard(
                            action = action,
                            isExecuting = executingActionId == action.id,
                            onRunNow = { onRunActionNow(action) },
                            onToggleDone = { onToggleDone(action) },
                            onDelete = { onDeleteAction(action.id) },
                        )
                    }
                }
            }
        }
    }

    if (editingEveningTime) {
        ScheduleTimePickerDialog(
            title = "Igihe co kumugoroba",
            initialHour = prefs.eveningHour,
            initialMinute = prefs.eveningMinute,
            onDismiss = { editingEveningTime = false },
            onConfirm = { h, m ->
                onUpdateSchedule(prefs.copy(eveningHour = h, eveningMinute = m))
                editingEveningTime = false
            },
        )
    }

    if (editingMorningTime) {
        ScheduleTimePickerDialog(
            title = "Igihe co mugitondo",
            initialHour = prefs.morningHour,
            initialMinute = prefs.morningMinute,
            onDismiss = { editingMorningTime = false },
            onConfirm = { h, m ->
                onUpdateSchedule(prefs.copy(morningHour = h, morningMinute = m))
                editingMorningTime = false
            },
        )
    }
}

@Composable
private fun ScheduleRow(
    icon: ImageVector,
    accent: Color,
    label: String,
    timeLabel: String,
    checked: Boolean,
    onTimeClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    switchTestTag: String,
    timeTestTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Obsidian800,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                .clickable { onTimeClick() }
                .testTag(timeTestTag),
        ) {
            Text(
                text = timeLabel,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Obsidian950,
                checkedTrackColor = accent,
            ),
            modifier = Modifier.testTag(switchTestTag),
        )
    }
}

@Composable
private fun DailyActionCard(
    action: DailyAction,
    isExecuting: Boolean,
    onRunNow: () -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit,
) {
    val type = DailyActionType.fromWire(action.actionType)
    val status = DailyActionStatus.fromWire(action.status)

    val (typeIcon, typeColor) = when (type) {
        DailyActionType.AI_TASK -> Icons.Rounded.AutoAwesome to Sapphire400
        DailyActionType.SMS_DRAFT -> Icons.Rounded.Sms to Emerald400
        DailyActionType.WHATSAPP_DRAFT -> Icons.Rounded.Sms to Emerald400
        DailyActionType.CALL_REMINDER -> Icons.Rounded.Call to Cyan400
        DailyActionType.OPEN_URL -> Icons.AutoMirrored.Rounded.OpenInNew to Amber400
        DailyActionType.NOTE_REMINDER -> Icons.Rounded.Schedule to Amber400
    }

    val (statusBg, statusFg) = when (status) {
        DailyActionStatus.COMPLETED -> Emerald900 to Emerald400
        DailyActionStatus.READY -> Sapphire900 to Cyan400
        DailyActionStatus.RUNNING -> Sapphire900 to Sapphire400
        DailyActionStatus.FAILED -> Rose900 to Rose400
        DailyActionStatus.SCHEDULED -> Amber900 to Amber400
    }

    val dateLabel = remember(action.scheduledForMs) {
        if (action.scheduledForMs > 0L) {
            SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(action.scheduledForMs))
        } else {
            ""
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Obsidian800,
                ) {
                    Text(
                        text = if (dateLabel.isNotBlank()) "$dateLabel · ${action.scheduledTime}" else action.scheduledTime,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = Cyan400,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusBg,
                ) {
                    Text(
                        text = status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    imageVector = typeIcon,
                    contentDescription = type.label,
                    tint = typeColor,
                    modifier = Modifier.size(18.dp),
                )
            }

            Text(
                text = action.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (action.target.isNotBlank()) {
                Text(
                    text = action.target,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = Emerald400,
                )
            }

            if (action.details.isNotBlank()) {
                Text(
                    text = action.details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (action.aiResult.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian900,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Emerald400.copy(alpha = 0.25f), RoundedCornerShape(12.dp)),
                ) {
                    Text(
                        text = action.aiResult,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRunNow,
                    enabled = !isExecuting,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (type == DailyActionType.AI_TASK) Sapphire500 else Emerald500,
                        contentColor = if (type == DailyActionType.AI_TASK) Color.White else Obsidian950,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("run_daily_action_${action.id}"),
                ) {
                    if (isExecuting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color.White,
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Iriko irakora...")
                    } else {
                        Text(PhoneActionLauncher.actionButtonLabel(action.actionType))
                    }
                }

                IconButton(
                    onClick = onToggleDone,
                    modifier = Modifier.testTag("toggle_done_action_${action.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Mark done",
                        tint = if (status == DailyActionStatus.COMPLETED) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_action_${action.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete scheduled action",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleTimePickerDialog(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Obsidian900,
        title = { Text(title) },
        text = {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = state)
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(state.hour, state.minute) }) {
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
