package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettings
import com.example.overlay.CapturedNotification
import com.example.overlay.DolphinNotificationListener
import com.example.overlay.DolphinNotificationStore
import com.example.overlay.DolphinPermissionsHelper
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald500
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900
import kotlinx.coroutines.launch

private val SOCIAL_APP_OPTIONS = listOf(
    "whatsapp" to "WhatsApp",
    "messenger" to "Messenger",
    "facebook" to "Facebook",
    "instagram" to "Instagram",
    "sms" to "SMS",
    "telegram" to "Telegram",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SocialControlCard(
    appSettings: AppSettings,
    notificationAccessGranted: Boolean,
    overlayGranted: Boolean,
    batteryUnrestricted: Boolean = false,
    contactsGranted: Boolean = false,
    writeSettingsGranted: Boolean = false,
    installedAppsCount: Int = 0,
    onRequestContactsPermission: () -> Unit = {},
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val listenerConnected by DolphinNotificationStore.listenerConnected.collectAsState()
    val overlayRunning by DolphinNotificationStore.overlayRunning.collectAsState()
    val activeHandles by DolphinNotificationStore.activeReplyHandlesCount.collectAsState()
    val lastDiagnostic by DolphinNotificationStore.lastAutoReplyDiagnostic.collectAsState()
    val lastIncoming by DolphinNotificationStore.lastIncomingSummary.collectAsState()
    val emergencyStopped = remember(notificationAccessGranted, listenerConnected) {
        IntruderGuardStore.isEmergencyStopActive(context)
    }
    var awayNoteDraft by remember(appSettings.awayReplyNote) {
        mutableStateOf(appSettings.awayReplyNote)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Emerald400.copy(alpha = 0.4f), RoundedCornerShape(18.dp)),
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
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = Emerald400,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kugenzura Imbuga (Facebook, WhatsApp, n'izindi)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Ha Dolphin uburenganzira bwo kubona ubutumwa no kubusubiza mugihe udahari.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Permission Rows
            PermissionRow(
                icon = Icons.Rounded.NotificationsActive,
                title = "Uburenganzira bw'Ubutumwa (Notifications)",
                granted = notificationAccessGranted,
                buttonTag = "grant_notification_access_button",
                onClick = { DolphinPermissionsHelper.openNotificationListenerSettings(context) },
            )
            PermissionRow(
                icon = Icons.Rounded.Layers,
                title = "Icadirishya kireremba (Floating Overlay)",
                granted = overlayGranted,
                buttonTag = "grant_overlay_permission_button",
                onClick = { DolphinPermissionsHelper.openOverlayPermissionSettings(context) },
            )
            PermissionRow(
                icon = Icons.Rounded.BatteryChargingFull,
                title = "Gukora Skrini Izimije (Battery Unrestricted)",
                granted = batteryUnrestricted,
                buttonTag = "grant_battery_unrestricted_button",
                onClick = { DolphinPermissionsHelper.openBatteryOptimizationSettings(context) },
            )
            PermissionRow(
                icon = Icons.Rounded.Contacts,
                title = "Contacts (Guhamagara kuri WhatsApp)",
                granted = contactsGranted,
                buttonTag = "grant_contacts_permission_button",
                onClick = onRequestContactsPermission,
            )
            PermissionRow(
                icon = Icons.Rounded.Brightness6,
                title = "Guhindura Settings za Phone (Umuco / Volume)",
                granted = writeSettingsGranted,
                buttonTag = "grant_write_settings_button",
                onClick = { DolphinPermissionsHelper.openSystemWriteSettings(context) },
            )

            // Installed phone apps launchable summary
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Obsidian800,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Apps,
                        contentDescription = null,
                        tint = Cyan400,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Applications zo muri phone zishobora gufungurwa: $installedAppsCount",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Vuga muri chat ngo \"fungura WhatsApp\" canke \"genda kuri vidmate download <indirimbo>\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Master Auto-Reply Switch
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Obsidian800,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Subiza mugihe ntahari (Auto-Reply)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (appSettings.autoReplyWhileAwayEnabled) {
                                "IRAKORA — AI irasubiza ubutumwa buciye kuri RemoteInput."
                            } else {
                                "IRAHAGAZE — Yishurira wewe gusa canke ufate Tegura na AI."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (appSettings.autoReplyWhileAwayEnabled) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = appSettings.autoReplyWhileAwayEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(autoReplyWhileAwayEnabled = enabled) }
                            onShowMessage(
                                if (enabled) {
                                    "Auto-Reply yashizweko! Suzuma ko Notification Access yemerewe."
                                } else {
                                    "Auto-Reply yahagaritswe."
                                }
                            )
                        },
                        modifier = Modifier.testTag("auto_reply_away_switch"),
                    )
                }
            }

            if (!batteryUnrestricted) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Amber400.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = Amber400,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Telefone irazimya app mugihe uyisohotsemwo! Emera Battery Unrestricted / Autostart kugira ikore 24/7.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Amber400,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { DolphinPermissionsHelper.openAutoStartOrBatterySettings(context) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("social_fix_autostart_button"),
                        ) {
                            Text("Emera 24/7", color = Cyan400)
                        }
                    }
                }
            }

            // Live Auto-Reply Diagnostics Panel (shows exact reason if replies aren't sending)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Obsidian800,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (notificationAccessGranted && listenerConnected && !emergencyStopped && appSettings.autoReplyWhileAwayEnabled) {
                            Cyan400.copy(alpha = 0.45f)
                        } else {
                            Amber400.copy(alpha = 0.6f)
                        },
                        RoundedCornerShape(14.dp),
                    )
                    .testTag("auto_reply_diagnostics_panel"),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Isuzuma rya Auto-Reply (Live Status)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Cyan400,
                    )
                    Text(
                        text = buildString {
                            append("Listener: ${if (listenerConnected) "IHUZA ✓" else "YAVUYEKO ✕"}")
                            append(" · 24/7 Service: ${if (overlayRunning) "IRAKORA ✓" else "IRAHAGAZE"}")
                            append(" · Handles: $activeHandles")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (listenerConnected && overlayRunning) Emerald400 else Amber400,
                    )
                    if (emergencyStopped) {
                        Text(
                            text = "Emergency Stop IRACANYE — Auto-reply ntishobora gukora! Zimya Emergency Stop muri Owner Dashboard.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Rose400,
                        )
                    }
                    if (appSettings.allowedSocialApps.isEmpty()) {
                        Text(
                            text = "Nta mbuga zemerewe! Fyonda chips za WhatsApp, Messenger, Facebook canke SMS hasi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Amber400,
                        )
                    }
                    if (lastIncoming.isNotBlank()) {
                        Text(
                            text = "Ubuheruka: $lastIncoming",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = "Impamvu / Status: $lastDiagnostic",
                        style = MaterialTheme.typography.bodySmall,
                        color = Cyan400,
                    )
                    val actionScope = rememberCoroutineScope()
                    var rebinding by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            enabled = !rebinding,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                            onClick = {
                                if (!notificationAccessGranted) {
                                    DolphinPermissionsHelper.openNotificationListenerSettings(context)
                                } else {
                                    rebinding = true
                                    actionScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                        DolphinNotificationListener.requestListenerRebind(context)
                                        var connected = DolphinNotificationListener.isConnected()
                                        var tries = 0
                                        while (!connected && tries < 15) {
                                            kotlinx.coroutines.delay(400L)
                                            connected = DolphinNotificationListener.isConnected()
                                            tries += 1
                                        }
                                        val scanCount = if (connected) {
                                            DolphinNotificationListener.triggerActiveInboxScan()
                                        } else {
                                            -1
                                        }
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            rebinding = false
                                            if (connected) {
                                                val note = if (scanCount > 0) {
                                                    "Listener yahujije ✓ — abanywanyi $scanCount batangiye gusubizwa!"
                                                } else {
                                                    "Listener yahujije neza ✓ — irindiriye ubutumwa bushasha."
                                                }
                                                onShowMessage(note)
                                            } else {
                                                onShowMessage(
                                                    "Android yanze guhuza ubwayo — zimya \"Dolphin AI Notification Tracker\" hama uyicane hano."
                                                )
                                                DolphinPermissionsHelper.openNotificationListenerSettings(context)
                                            }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("rebind_listener_button"),
                        ) {
                            Text(
                                text = when {
                                    !notificationAccessGranted -> "Emera Access"
                                    rebinding -> "Irindiriye..."
                                    else -> "Huza"
                                },
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        if (appSettings.autoReplyWhileAwayEnabled && notificationAccessGranted) {
                            Button(
                                enabled = !rebinding,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                                onClick = {
                                    actionScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                        var count = DolphinNotificationListener.triggerActiveInboxScan()
                                        if (count < 0) {
                                            // Automatically attempt a quick rebind & retry once before asking user.
                                            DolphinNotificationListener.requestListenerRebind(context)
                                            var tries = 0
                                            while (!DolphinNotificationListener.isConnected() && tries < 7) {
                                                kotlinx.coroutines.delay(350L)
                                                tries += 1
                                            }
                                            count = DolphinNotificationListener.triggerActiveInboxScan()
                                        }
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            when {
                                                count < 0 -> {
                                                    onShowMessage(
                                                        "Android yanze guhuza Listener — zimya \"Dolphin AI Notification Tracker\" hama uyicane hano."
                                                    )
                                                    DolphinPermissionsHelper.openNotificationListenerSettings(context)
                                                }
                                                count == 0 -> onShowMessage("Listener irahuza ✓ — nta butumwa bushasha bufise buto yo gusubiza bubonetse ubu.")
                                                else -> onShowMessage("Nsuzumye notifications: abanywanyi $count batangiye gusubizwa!")
                                            }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Sapphire900,
                                    contentColor = Cyan400,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("scan_auto_reply_inbox_button"),
                            ) {
                                Text(
                                    text = "Subiza Bose",
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    if (!notificationAccessGranted) {
                        Text(
                            text = "Inama (Android 13–15): Niba toggle ya Dolphin AI ifunze, genda Settings → Apps → Dolphin AI → (⋮) → Allow restricted settings.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Amber400,
                        )
                    } else if (!listenerConnected) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Inama: Inyuma yo kuvugurura app canke battery killer (Tecno/Infinix/Xiaomi/Samsung), zimya \"Dolphin AI Notification Tracker\" wongere uyicane muri Notification Access.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Amber400,
                            )
                            TextButton(
                                onClick = { DolphinPermissionsHelper.openAutoStartOrBatterySettings(context) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_autostart_battery_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BatteryChargingFull,
                                    contentDescription = "Auto-start / Battery",
                                    tint = Cyan400,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Fungura Auto-start / Battery",
                                    color = Cyan400,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            // Per-app Toggles
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Imbuga zemerewe kugenzurwa:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SOCIAL_APP_OPTIONS.forEach { (key, label) ->
                        val selected = key in appSettings.allowedSocialApps
                        FilterChip(
                            selected = selected,
                            onClick = {
                                onUpdateSettings { current ->
                                    val next = if (key in current.allowedSocialApps) {
                                        current.allowedSocialApps - key
                                    } else {
                                        current.allowedSocialApps + key
                                    }
                                    current.copy(allowedSocialApps = next)
                                }
                            },
                            label = { Text(label) },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "$label iremerewe",
                                        tint = Cyan400,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Sapphire900,
                                selectedLabelColor = Cyan400,
                            ),
                            modifier = Modifier.testTag("social_app_chip_$key"),
                        )
                    }
                }
            }

            // Optional Away Note
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = awayNoteDraft,
                    onValueChange = { if (it.length <= 180) awayNoteDraft = it },
                    label = { Text("Ubutumwa bwo kumenyesha (Away Note)") },
                    placeholder = { Text("Akarorero: Ndahuze gato, ndakwandikira inyuma y'isaha...") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("away_reply_note_input"),
                )
                Button(
                    onClick = {
                        onUpdateSettings { it.copy(awayReplyNote = awayNoteDraft.trim()) }
                        onShowMessage("Ubutumwa bwo kumenyesha bwabitswe.")
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Sapphire400,
                        contentColor = Obsidian950,
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("save_away_note_button"),
                ) {
                    Text("Bika")
                }
            }

            // Transparent Android boundary note
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Obsidian800,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Icyitonderwa: Dolphin AI ikora amasaha 24/7 — iyo ugeze kuri internet ihita ikuramutsa yonyene. Ubu ifise ubudirisha bubiri bureremba: **AI** (kwandika) na **Mic** (vuga gusa ikabikora ubwonyene). Yishura ubutumwa bwa WhatsApp/Messenger/Instagram/SMS/Telegram yikoresheje (n'aho server yoba iriko iravyuka, irarungika igisubizo gisanzwe c'umuntu).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    buttonTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Obsidian800,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) Emerald400 else Amber400,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (granted) "Emerewe" else "Ntiratemerwa",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (granted) Emerald400 else Amber400,
                )
            }
            OutlinedButton(
                onClick = onClick,
                modifier = Modifier
                    .height(48.dp)
                    .testTag(buttonTag),
            ) {
                Text(if (granted) "Fungura" else "Emera")
            }
        }
    }
}

@Composable
fun SocialInboxNotificationRow(
    item: CapturedNotification,
    onDraftSocialReply: suspend (appLabel: String, sender: String, message: String) -> Result<String>,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val canReplyNow = item.canDirectReply || DolphinNotificationStore.hasReplyHandle(item.id)
    var expanded by remember(item.id) { mutableStateOf(false) }
    var replyDraft by remember(item.id) { mutableStateOf("") }
    var drafting by remember(item.id) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Obsidian800,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${item.senderTitle} · ${item.appLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (item.handled) MaterialTheme.colorScheme.onSurfaceVariant else Cyan400,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (item.wasAutoReplied) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Emerald500.copy(alpha = 0.2f),
                            ) {
                                Text(
                                    text = "Yasubijwe na AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Emerald400,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = item.messageText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                    )
                    if (item.lastReplyText.isNotBlank()) {
                        Text(
                            text = "Igisubizo: \"${item.lastReplyText}\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = Emerald400,
                            maxLines = 2,
                        )
                    }
                    if (item.autoReplyStatus.isNotBlank()) {
                        Text(
                            text = item.autoReplyStatus,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.wasAutoReplied) Emerald400 else Cyan400,
                            maxLines = 2,
                        )
                    }
                }
                if (canReplyNow) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reply_toggle_${item.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Reply,
                            contentDescription = "Subiza",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Subiza")
                    }
                }
                if (!item.handled) {
                    IconButton(
                        onClick = { DolphinNotificationStore.markHandled(context, item.id) },
                        modifier = Modifier.testTag("mark_handled_${item.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Byakozwe",
                            tint = Emerald400,
                        )
                    }
                }
            }

            if (expanded && canReplyNow) {
                OutlinedTextField(
                    value = replyDraft,
                    onValueChange = { replyDraft = it },
                    label = { Text("Andika igisubizo kuri ${item.appLabel}") },
                    placeholder = { Text("Igisubizo cawe canke fyonda Tegura na AI...") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reply_draft_input_${item.id}"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            if (drafting) return@OutlinedButton
                            scope.launch {
                                drafting = true
                                try {
                                    onDraftSocialReply(item.appLabel, item.senderTitle, item.messageText)
                                        .onSuccess { draft -> replyDraft = draft }
                                        .onFailure { err ->
                                            onShowMessage(err.localizedMessage ?: "AI ntiyashoboye gutegura igisubizo.")
                                        }
                                } finally {
                                    drafting = false
                                }
                            }
                        },
                        enabled = !drafting,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("ai_draft_reply_${item.id}"),
                    ) {
                        if (drafting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Cyan400,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tegura na AI")
                        }
                    }
                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            val sent = DolphinNotificationStore.sendDirectReply(
                                context = context,
                                notificationId = item.id,
                                replyText = replyDraft,
                                autoReplied = false,
                            )
                            if (sent) {
                                onShowMessage("Igisubizo carungitswe kuri ${item.appLabel}!")
                                replyDraft = ""
                                expanded = false
                            } else {
                                onShowMessage("Ntivyakunze kurungika (ubutumwa bwararenze igihe canke nta RemoteInput).")
                            }
                        },
                        enabled = replyDraft.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Emerald500,
                            contentColor = Obsidian950,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("send_direct_reply_${item.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Rungika")
                    }
                }
            }
        }
    }
}
