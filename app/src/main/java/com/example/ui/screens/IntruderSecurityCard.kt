package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.audio.DolphinVoiceEngine
import com.example.auth.DolphinDeviceAdminReceiver
import com.example.auth.IntruderEvent
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettings
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Rose400
import com.example.ui.theme.Rose900
import com.example.ui.theme.Sapphire900
import java.io.File

@Composable
fun IntruderSecurityCard(
    settings: AppSettings,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var enabled by remember { mutableStateOf(IntruderGuardStore.isEnabled(context)) }
    var speakWarning by remember { mutableStateOf(IntruderGuardStore.isSpeakWarningEnabled(context)) }
    var cameraEnabled by remember { mutableStateOf(IntruderGuardStore.isSecurityCameraEnabled(context)) }
    var emergencyStop by remember { mutableStateOf(IntruderGuardStore.isEmergencyStopActive(context)) }
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var lockScreenAdminActive by remember { mutableStateOf(DolphinDeviceAdminReceiver.isAdminActive(context)) }
    var events by remember { mutableStateOf<List<IntruderEvent>>(emptyList()) }
    var securityPhotos by remember { mutableStateOf<List<File>>(emptyList()) }
    var testStatus by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPerm = granted
        if (granted) {
            cameraEnabled = true
            IntruderGuardStore.setSecurityCameraEnabled(context, true)
            testStatus = "Camera y'umutekano (igaragara) yemejwe!"
        } else {
            cameraEnabled = false
            IntruderGuardStore.setSecurityCameraEnabled(context, false)
            testStatus = "Uruhusha rwa Camera rwanzwe."
        }
    }

    val voiceEngine = remember(context) { DolphinVoiceEngine(context.applicationContext) }
    DisposableEffect(voiceEngine) {
        onDispose { voiceEngine.release() }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                lockScreenAdminActive = DolphinDeviceAdminReceiver.isAdminActive(context)
                hasCameraPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                events = IntruderGuardStore.getEvents(context)
                securityPhotos = IntruderGuardStore.listSecurityPhotos(context)
                emergencyStop = IntruderGuardStore.isEmergencyStopActive(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        events = IntruderGuardStore.getEvents(context)
        securityPhotos = IntruderGuardStore.listSecurityPhotos(context)
        lockScreenAdminActive = DolphinDeviceAdminReceiver.isAdminActive(context)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Rose400.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = Rose400, modifier = Modifier.size(24.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Umutekano wa PIN (Security Guard)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Ikora 100% na offline: ifunga akadirisha k'ibibazo muri Dolphin AI, ikavuga ijwi ryo gucyaha, ikandika isaha (encrypted), kandi igafata ifoto igaragara igihe wayemeye.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Emergency Stop Kill-Switch
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (emergencyStop) Rose900 else Obsidian800,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (emergencyStop) Rose400 else MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(12.dp),
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (emergencyStop) Rose400 else Emerald400,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (emergencyStop) "EMERGENCY STOP: IRAHAGAZE" else "Emergency Stop (Hagarika vyose)",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (emergencyStop) Rose400 else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (emergencyStop) {
                                "Auto-reply na automation vyahagaritswe."
                            } else {
                                "Fyonda kugira uhagarike ibikorwa vyose vyikora."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = emergencyStop,
                        onCheckedChange = {
                            emergencyStop = it
                            IntruderGuardStore.setEmergencyStopActive(context, it)
                        },
                        modifier = Modifier.testTag("emergency_stop_switch"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Gucunga PIN (Notifications & Encrypted Log)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        IntruderGuardStore.setEnabled(context, it)
                    },
                    modifier = Modifier.testTag("intruder_guard_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Vuga: \"Ndabivuga kwa boss wanje ko wakoze kuri phone\"",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = speakWarning,
                    onCheckedChange = {
                        speakWarning = it
                        IntruderGuardStore.setSpeakWarningEnabled(context, it)
                    },
                    modifier = Modifier.testTag("intruder_voice_switch"),
                )
            }

            // Authorized VISIBLE Front Security Camera toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.CameraFront, contentDescription = null, tint = Cyan400, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Camera y'Umutekano (Igaragara)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        if (cameraEnabled && hasCameraPerm) {
                            "Emerewe — izokerekana preview n'ifoto yafashwe kuri PIN mbi."
                        } else {
                            "Ifotora igihe PIN mbi ishyizwemwo, ikerekana ifoto kuri ekran."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cameraEnabled && hasCameraPerm) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = cameraEnabled && hasCameraPerm,
                    onCheckedChange = { turnOn ->
                        if (turnOn && !hasCameraPerm) {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            cameraEnabled = turnOn
                            IntruderGuardStore.setSecurityCameraEnabled(context, turnOn)
                        }
                    },
                    modifier = Modifier.testTag("intruder_camera_switch"),
                )
            }

            // Official Android Lock-Screen PIN Watch (Device Admin <watch-login />)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Obsidian800,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PIN ya Telefone (Lock Screen)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (lockScreenAdminActive) {
                                "Emerewe — Notification n'ijwi bizokora iyo PIN ya telefone ishyizwemwo nabi."
                            } else {
                                "Ntiremerewe — fyonda Emera kugira ikore no kuri PIN ya telefone."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (lockScreenAdminActive) Emerald400 else Amber400,
                        )
                    }
                    OutlinedButton(
                        onClick = { DolphinDeviceAdminReceiver.openEnableAdminPrompt(context) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("enable_lockscreen_guard_button"),
                    ) {
                        Text(if (lockScreenAdminActive) "Reba" else "Emera")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val notified = IntruderGuardStore.postAlertNotification(
                            context,
                            attempts = 1,
                            note = "Test y'umutekano",
                        )
                        if (speakWarning) {
                            voiceEngine.speakWithSettings(
                                rawText = IntruderGuardStore.BOSS_WARNING_SPEECH,
                                utteranceId = "security_test_${System.currentTimeMillis()}",
                                settings = settings,
                                fallbackLanguage = "rn",
                            )
                        }
                        testStatus = if (notified) {
                            "Notification y'igerageza yarungitswe kandi ijwi ryavuzwe!"
                        } else {
                            "Ijwi ryavuzwe. Emera Notifications kugira ubone ubutumwa."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("intruder_test_button"),
                ) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp), tint = Cyan400)
                    Spacer(Modifier.width(6.dp))
                    Text("Gerageza", color = Cyan400)
                }
                if (events.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            IntruderGuardStore.clearEvents(context)
                            events = emptyList()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("intruder_clear_log_button"),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Siba", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Siba")
                    }
                }
            }

            if (!testStatus.isNullOrBlank()) {
                Text(
                    text = testStatus.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Cyan400,
                )
            }

            // Saved authorized security photos gallery
            if (securityPhotos.isNotEmpty()) {
                Text(
                    text = "Amafoto y'umutekano yabitswe (${securityPhotos.size}):",
                    style = MaterialTheme.typography.labelMedium,
                    color = Cyan400,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    securityPhotos.take(4).forEach { file ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Obsidian800,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = "Ifoto y'umutekano",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { IntruderGuardStore.shareSecurityPhoto(context, file) },
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Sangira", tint = Cyan400, modifier = Modifier.size(20.dp))
                                }
                                IconButton(
                                    onClick = {
                                        IntruderGuardStore.deleteSecurityPhoto(file)
                                        securityPhotos = IntruderGuardStore.listSecurityPhotos(context)
                                    },
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (events.isNotEmpty()) {
                Text(
                    text = "Ibihe biheruka habaye PIN mbi (${events.size}):",
                    style = MaterialTheme.typography.labelMedium,
                    color = Rose400,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    events.take(6).forEach { ev ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Obsidian800,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${ev.formattedTime()} · Inshuro ${ev.attempts} (${if (ev.source == "lock_screen") "Lock Screen" else "App PIN"})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (ev.note.isNotBlank()) {
                                    Text(
                                        text = "Inyishu: \"${ev.note}\"",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Amber400,
                                    )
                                }
                                if (ev.photoPath.isNotBlank()) {
                                    Text(
                                        text = "Ifoto yafashwe: ${File(ev.photoPath).name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Emerald400,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = "Ukwirinda mu muco: Camera y'umutekano ikora gusa uyemeye kandi yerekana preview n'ifoto yafashwe imbere y'ukoresha. Android ntirekurira app guhindura canke gufunga burundu ekran ya Home/Lock Screen y'isisteme, ariko muri Dolphin AI ikora 100% offline.",
                style = MaterialTheme.typography.labelSmall,
                color = Amber400.copy(alpha = 0.9f),
            )
        }
    }
}
