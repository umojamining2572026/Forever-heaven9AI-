package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.auth.AntiTheftAlarmManager
import com.example.auth.IntruderGuardStore
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire900

@Composable
fun AntiTheftSection(
    onStatusMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var antiTheftEnabled by remember { mutableStateOf(IntruderGuardStore.isAntiTheftModeEnabled(context)) }
    var alarmEnabled by remember { mutableStateOf(IntruderGuardStore.isAntiTheftAlarmEnabled(context)) }
    var threshold by remember { mutableIntStateOf(IntruderGuardStore.getAntiTheftThreshold(context)) }
    var emergencyPhone by remember { mutableStateOf(IntruderGuardStore.getEmergencyContactPhone(context)) }
    val isAlarmPlaying by AntiTheftAlarmManager.isAlarmPlaying.collectAsState()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isAlarmPlaying) Rose900 else Obsidian800,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                when {
                    isAlarmPlaying -> Rose400
                    antiTheftEnabled -> Emerald400.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
                RoundedCornerShape(14.dp),
            ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Rounded.Shield,
                    contentDescription = "Anti-Theft Mode",
                    tint = if (antiTheftEnabled) Emerald400 else Rose400,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Anti-Theft Mode & Siren Alarm",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (antiTheftEnabled) {
                            "Active — siren sounds after $threshold failed lock-screen attempt(s)."
                        } else {
                            "Triggers a loud alarm siren and emergency alert after repeated failed unlocks."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (antiTheftEnabled) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = antiTheftEnabled,
                    onCheckedChange = { enabled ->
                        antiTheftEnabled = enabled
                        IntruderGuardStore.setAntiTheftModeEnabled(context, enabled)
                        onStatusMessage(
                            if (enabled) "Anti-Theft Mode enabled (threshold: $threshold attempts)."
                            else "Anti-Theft Mode disabled."
                        )
                    },
                    modifier = Modifier.testTag("anti_theft_mode_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Loud Alarm Siren (ALARM stream)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = alarmEnabled,
                    onCheckedChange = { enabled ->
                        alarmEnabled = enabled
                        IntruderGuardStore.setAntiTheftAlarmEnabled(context, enabled)
                    },
                    modifier = Modifier.testTag("anti_theft_alarm_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Trigger after:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                listOf(1, 2, 3).forEach { count ->
                    FilterChip(
                        selected = threshold == count,
                        onClick = {
                            threshold = count
                            IntruderGuardStore.setAntiTheftThreshold(context, count)
                        },
                        label = { Text("$count×") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("anti_theft_threshold_$count"),
                    )
                }
            }

            OutlinedTextField(
                value = emergencyPhone,
                onValueChange = { emergencyPhone = it },
                label = { Text("Emergency contact phone") },
                placeholder = { Text("+257...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("anti_theft_emergency_phone_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        IntruderGuardStore.setEmergencyContactPhone(context, emergencyPhone)
                        val saved = IntruderGuardStore.getEmergencyContactPhone(context)
                        emergencyPhone = saved
                        onStatusMessage(
                            if (saved.isNotBlank()) "Emergency contact saved: $saved"
                            else "Emergency contact cleared."
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("anti_theft_save_contact_button"),
                ) {
                    Text("Save Contact")
                }

                OutlinedButton(
                    onClick = {
                        val intent = IntruderGuardStore.buildEmergencySmsIntent(
                            context = context,
                            phone = emergencyPhone,
                            attempts = IntruderGuardStore.getFailedCount(context).coerceAtLeast(1),
                        )
                        if (intent == null) {
                            onStatusMessage("Enter an emergency phone number first.")
                        } else {
                            val opened = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                            onStatusMessage(
                                if (opened) "Emergency SMS draft opened for confirmation."
                                else "No SMS app available on this device."
                            )
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("anti_theft_emergency_sms_button"),
                ) {
                    Icon(Icons.Rounded.Sms, contentDescription = "Emergency SMS", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Alert SMS")
                }
            }

            Button(
                onClick = {
                    if (isAlarmPlaying) {
                        AntiTheftAlarmManager.stopAlarm(context)
                        onStatusMessage("Anti-Theft siren stopped and alarm volume restored.")
                    } else {
                        val started = AntiTheftAlarmManager.startAlarm(context)
                        if (started) {
                            IntruderGuardStore.postAlarmNotification(context, attempts = threshold)
                            onStatusMessage("Test siren playing! Tap Stop Alarm to silence.")
                        } else {
                            onStatusMessage("Could not start alarm sound on this device.")
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isAlarmPlaying) Rose400 else Sapphire900,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("anti_theft_siren_toggle_button"),
            ) {
                Icon(
                    imageVector = if (isAlarmPlaying) Icons.AutoMirrored.Rounded.VolumeOff else Icons.Rounded.Campaign,
                    contentDescription = if (isAlarmPlaying) "Stop Alarm" else "Test Siren",
                    tint = if (isAlarmPlaying) Obsidian800 else Cyan400,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isAlarmPlaying) "Stop Alarm Siren" else "Test Siren Alarm",
                    color = if (isAlarmPlaying) Obsidian800 else Cyan400,
                )
            }

            Text(
                text = "Note: Anti-Theft never bypasses Android privacy indicators or takes covert background photos. Emergency SMS always opens your SMS app for confirmation.",
                style = MaterialTheme.typography.labelSmall,
                color = Amber400.copy(alpha = 0.9f),
            )
        }
    }
}
