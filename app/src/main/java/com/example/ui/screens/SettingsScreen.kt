package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.ai.GeneratedImageAspect
import com.example.overlay.DolphinNotificationStore
import com.example.overlay.DolphinPermissionsHelper
import com.example.data.AgentModelOption
import com.example.data.AppSettings
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald500
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onClose: () -> Unit,
    onPickCustomPhoto: (Uri) -> Unit,
    onResetCustomPhoto: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onResetAll: () -> Unit,
    backendTestStatus: String? = null,
    backendTesting: Boolean = false,
    onTestBackendUrl: (String) -> Unit = {},
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var backendUrlDraft by remember(settings.renderBackendUrl) { mutableStateOf(settings.renderBackendUrl) }
    var apiTokenDraft by remember(settings.renderApiToken) { mutableStateOf(settings.renderApiToken) }
    var canOverlay by remember { mutableStateOf(DolphinPermissionsHelper.canDrawOverlays(context)) }
    var notifAccess by remember { mutableStateOf(DolphinPermissionsHelper.isNotificationListenerEnabled(context)) }
    val overlayRunning by DolphinNotificationStore.overlayRunning.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canOverlay = DolphinPermissionsHelper.canDrawOverlays(context)
                notifAccess = DolphinPermissionsHelper.isNotificationListenerEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) onPickCustomPhoto(uri)
    }

    val coverModel: Any = if (settings.customPhotoPath.isNotBlank() && File(settings.customPhotoPath).exists()) {
        File(settings.customPhotoPath)
    } else {
        R.drawable.ic_fh_custom_cover
    }
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.ic_fh_custom_cover)
    } else null

    Scaffold(
        containerColor = Obsidian950,
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Obsidian900,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                title = {
                    Text(
                        text = "Settings & Umuvuduko",
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // One-tap batch permissions grant & checklist
            item(key = "grant_all_permissions") {
                GrantAllPermissionsCard()
            }

            // -1. Dolphin Floating Chat Overlay & Notification Listener Setup
            item(key = "overlay_notifications") {
                SettingsSectionCard(
                    icon = Icons.Rounded.ChatBubble,
                    title = "Dolphin Floating Chat & Notifications",
                    subtitle = "Akadirisha gato kagaragara hejuru y'izindi porogaramu hamwe na Notification Listener yibutsa ubutumwa butarisurwa.",
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Display over other apps", style = MaterialTheme.typography.labelLarge)
                            Text(
                                if (canOverlay) "Granted ✔" else "Not granted — tap to enable",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (canOverlay) Emerald400 else Rose400,
                            )
                        }
                        OutlinedButton(
                            onClick = { DolphinPermissionsHelper.openOverlayPermissionSettings(context) },
                            modifier = Modifier.height(48.dp).testTag("grant_overlay_button"),
                        ) {
                            Text(if (canOverlay) "Manage" else "Enable")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Notification Listener", style = MaterialTheme.typography.labelLarge)
                            Text(
                                if (notifAccess) "Granted ✔" else "Not granted — tap to enable",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (notifAccess) Emerald400 else Rose400,
                            )
                        }
                        OutlinedButton(
                            onClick = { DolphinPermissionsHelper.openNotificationListenerSettings(context) },
                            modifier = Modifier.height(48.dp).testTag("grant_notification_listener_button"),
                        ) {
                            Text(if (notifAccess) "Manage" else "Enable")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Proactive popup alerts", style = MaterialTheme.typography.labelLarge)
                        Switch(
                            checked = settings.proactiveOverlayEnabled,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(proactiveOverlayEnabled = enabled) } },
                            modifier = Modifier.testTag("proactive_overlay_switch"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Amakuru yikora kuri Wi-Fi", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "Iyo ugeze kuri Wi-Fi, Dolphin irakwitanga ikakubwira amakuru agezweho utarayibaza.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.autoWifiNewsBriefingEnabled,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(autoWifiNewsBriefingEnabled = enabled) } },
                            modifier = Modifier.testTag("auto_wifi_news_switch"),
                        )
                    }
                    OutlinedButton(
                        onClick = { DolphinPermissionsHelper.triggerWifiNewsNow(context) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("test_wifi_news_now_button"),
                    ) {
                        Text("Gerageza Amakuru ya Wi-Fi ubu")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                if (DolphinPermissionsHelper.canDrawOverlays(context)) {
                                    val digest = DolphinNotificationStore.buildProactiveDigest()
                                        ?: "Mwaramutse Delphine! Ndi Dolphin AI — mbwira ico ushaka ko ngufasha."
                                    DolphinPermissionsHelper.startOverlay(context, digest, expand = true)
                                } else {
                                    DolphinPermissionsHelper.openOverlayPermissionSettings(context)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Obsidian950),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("launch_overlay_button"),
                        ) {
                            Text(if (overlayRunning) "Show Popup" else "Start Overlay")
                        }
                        if (overlayRunning) {
                            OutlinedButton(
                                onClick = { DolphinPermissionsHelper.stopOverlay(context) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("stop_overlay_button"),
                            ) {
                                Text("Hagarika", color = Rose400)
                            }
                        }
                    }
                }
            }

            // -0.5 Multi-Language Selector
            item(key = "language_selector") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Language,
                    title = "Ururimi (Language)",
                    subtitle = "Hitamwo ururimi ukunda gukoresha na Dolphin AI.",
                ) {
                    OptionChipRow(
                        options = listOf(
                            Triple("rn", "Kirundi", "RN"),
                            Triple("fr", "Français", "FR"),
                            Triple("en", "English", "EN"),
                            Triple("sw", "Kiswahili", "SW"),
                        ),
                        selectedKey = settings.appLanguage,
                        tagPrefix = "app_lang",
                        onSelect = { code -> onUpdateSettings { it.copy(appLanguage = code) } },
                    )
                }
            }

            // 0. Render Backend URL (HTTPS POST AI Server)
            item(key = "render_backend_url") {
                SettingsSectionCard(
                    icon = Icons.Rounded.CloudDone,
                    title = "Render Backend URL (AI Server)",
                    subtitle = "App irungika AI chat, studio na amafoto biciye kuri HTTPS POST kuri server yawe ya Render ikoresha GEMINI_API_KEY.",
                ) {
                    OutlinedTextField(
                        value = backendUrlDraft,
                        onValueChange = { backendUrlDraft = it },
                        label = { Text("HTTPS Backend URL") },
                        placeholder = { Text("https://forever-heaven9ai.onrender.com") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("render_backend_url_input"),
                    )
                    OutlinedTextField(
                        value = apiTokenDraft,
                        onValueChange = { apiTokenDraft = it },
                        label = { Text("API Token (DOLPHIN_API_TOKEN - Optional)") },
                        placeholder = { Text("Bearer token yashizwe kuri Render") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("render_api_token_input"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                val cleaned = backendUrlDraft.trim().trimEnd('/')
                                val cleanedToken = apiTokenDraft.trim()
                                backendUrlDraft = cleaned
                                apiTokenDraft = cleanedToken
                                onUpdateSettings { it.copy(renderBackendUrl = cleaned, renderApiToken = cleanedToken) }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Emerald500,
                                contentColor = Obsidian950,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_backend_url_button"),
                        ) {
                            Text("Bika URL")
                        }
                        OutlinedButton(
                            onClick = {
                                val cleaned = backendUrlDraft.trim().trimEnd('/')
                                val cleanedToken = apiTokenDraft.trim()
                                backendUrlDraft = cleaned
                                apiTokenDraft = cleanedToken
                                onUpdateSettings { it.copy(renderBackendUrl = cleaned, renderApiToken = cleanedToken) }
                                onTestBackendUrl(cleaned)
                            },
                            enabled = !backendTesting,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("test_backend_url_button"),
                        ) {
                            if (backendTesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Cyan400,
                                )
                            } else {
                                Text("Suzuma (Test)")
                            }
                        }
                    }
                    if (!backendTestStatus.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Obsidian800,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = backendTestStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (backendTestStatus.contains("HTTP 2") || backendTestStatus.contains("irakora neza")) Emerald400 else Rose400,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }

            // 1. App Face / Cover Photo Card
            item(key = "app_cover_photo") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(Sapphire900.copy(alpha = 0.85f), Obsidian850),
                            ),
                            shape = RoundedCornerShape(20.dp),
                        )
                        .border(1.dp, Cyan400.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                        .padding(16.dp),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            AsyncImage(
                                model = coverModel,
                                contentDescription = "Current app photo",
                                placeholder = previewPainter,
                                error = previewPainter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(86.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .border(2.dp, Cyan400.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                                    .testTag("settings_app_photo_preview"),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Ifoto y'imbere (App Photo)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Iyi foto iraboneka kuri PIN screen no hejuru muri app. Ushobora kuyihindura igihe cose ushaka.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Emerald500,
                                    contentColor = Obsidian950,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("change_app_photo_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Hindura ifoto")
                            }
                            if (settings.customPhotoPath.isNotBlank()) {
                                OutlinedButton(
                                    onClick = onResetCustomPhoto,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("reset_app_photo_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Reset photo",
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Iya mbere")
                                }
                            }
                        }
                    }
                }
            }

            // 2. AI Speed & Model Selector
            item(key = "ai_speed_selector") {
                SettingsSectionCard(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Umuvuduko wa AI (Response Speed)",
                    subtitle = "Hitamwo nimba AI isubiza vuba cane canke yiyumvira cane.",
                ) {
                    val speedOptions = listOf(
                        Triple(AgentModelOption.FLASH_LITE.modelId, "Vuba cane", "Flash-Lite"),
                        Triple(AgentModelOption.HYDROGEN.modelId, "Bisanzwe", "Hydrogen"),
                        Triple(AgentModelOption.FLASH.modelId, "Kinini", "3.8 Flash"),
                    )
                    OptionChipRow(
                        options = speedOptions,
                        selectedKey = settings.defaultAiModelId,
                        tagPrefix = "ai_speed",
                        onSelect = { id -> onUpdateSettings { it.copy(defaultAiModelId = id) } },
                    )
                }
            }

            // 3. Full Global Voice Settings
            item(key = "voice_settings") {
                VoiceSettingsCard(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings,
                )
            }

            // 3b. Transparent Anti-Intrusion PIN Security & Alert Log
            item(key = "intruder_security") {
                IntruderSecurityCard(
                    settings = settings,
                )
            }

            // 3c. Google Maps & Satellite Mini-Map for WhatsApp Calls
            item(key = "whatsapp_call_map") {
                WhatsAppCallMapCard()
            }

            // 4. Story-to-Film MP4 Video Speed
            item(key = "video_speed") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Movie,
                    title = "Umuvuduko wa Filme MP4",
                    subtitle = "Gabanya umwanya wa buri gice kugira filme ikore vuba kandi yihute.",
                ) {
                    SpeedSliderRow(
                        label = "Umwanya wa buri gice",
                        valueText = String.format(Locale.US, "%.1f s", settings.videoSceneSeconds),
                        value = settings.videoSceneSeconds,
                        range = 2.0f..8.0f,
                        testTag = "video_scene_seconds_slider",
                        onValueChange = { v -> onUpdateSettings { it.copy(videoSceneSeconds = v) } },
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Umubare w'amafoto kw'isegonda (FPS)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OptionChipRow(
                        options = listOf(
                            Triple("12", "12 FPS", "Vuba"),
                            Triple("15", "15 FPS", "Bisanzwe"),
                            Triple("24", "24 FPS", "Cinema"),
                        ),
                        selectedKey = settings.videoFps.toString(),
                        tagPrefix = "video_fps",
                        onSelect = { raw ->
                            val fps = raw.toIntOrNull() ?: 15
                            onUpdateSettings { it.copy(videoFps = fps) }
                        },
                    )
                }
            }

            // 5. Audio Recorder Speed / Quality
            item(key = "audio_bitrate") {
                SettingsSectionCard(
                    icon = Icons.Rounded.GraphicEq,
                    title = "Umuvuduko n'ubwiza bw'ijwi (Recorder)",
                    subtitle = "Bitrate ntoya irabika vuba kandi igafata umwanya muto.",
                ) {
                    OptionChipRow(
                        options = listOf(
                            Triple("64", "64 kbps", "Vuba"),
                            Triple("96", "96 kbps", "Bisanzwe"),
                            Triple("192", "192 kbps", "HD"),
                        ),
                        selectedKey = settings.audioBitrateKbps.toString(),
                        tagPrefix = "audio_bitrate",
                        onSelect = { raw ->
                            val kbps = raw.toIntOrNull() ?: 96
                            onUpdateSettings { it.copy(audioBitrateKbps = kbps) }
                        },
                    )
                }
            }

            // 6. UI Animation Speed
            item(key = "ui_animation_speed") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Speed,
                    title = "Umuvuduko wa Animations",
                    subtitle = "Hindura uko screens zihinduka muri porogaramu.",
                ) {
                    val animKey = when {
                        settings.animationSpeedFactor <= 0.7f -> "0.5"
                        settings.animationSpeedFactor >= 1.3f -> "1.5"
                        else -> "1.0"
                    }
                    OptionChipRow(
                        options = listOf(
                            Triple("0.5", "Vuba", "0.5x"),
                            Triple("1.0", "Bisanzwe", "1.0x"),
                            Triple("1.5", "Buhoro", "1.5x"),
                        ),
                        selectedKey = animKey,
                        tagPrefix = "anim_speed",
                        onSelect = { raw ->
                            onUpdateSettings { it.copy(animationSpeedFactor = raw.toFloatOrNull() ?: 1.0f) }
                        },
                    )
                }
            }

            // 7. Default AI Image Aspect Ratio
            item(key = "image_aspect_ratio") {
                SettingsSectionCard(
                    icon = Icons.Rounded.Image,
                    title = "Ingero y'Ifoto AI",
                    subtitle = "Ingero izohora yitorera iyo ukoresheje « Ifoto AI ».",
                ) {
                    OptionChipRow(
                        options = GeneratedImageAspect.entries.map {
                            Triple(it.wireValue, it.label, "")
                        },
                        selectedKey = settings.defaultImageAspect,
                        tagPrefix = "default_aspect",
                        onSelect = { aspect -> onUpdateSettings { it.copy(defaultImageAspect = aspect) } },
                    )
                }
            }

            // Reset all
            item(key = "reset_all_settings") {
                OutlinedButton(
                    onClick = onResetAll,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("reset_all_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = Rose400,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Subiza settings zose ku ntangiriro", color = Rose400)
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(Sapphire500.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Cyan400,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun SpeedSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    testTag: String,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(shape = RoundedCornerShape(8.dp), color = Obsidian800) {
                Text(
                    text = valueText,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelLarge,
                    color = Emerald400,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Cyan400,
                activeTrackColor = Sapphire400,
                inactiveTrackColor = Obsidian800,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun OptionChipRow(
    options: List<Triple<String, String, String>>,
    selectedKey: String,
    tagPrefix: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (key, label, sub) ->
            val selected = selectedKey == key
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) Sapphire900 else Obsidian800,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .border(
                        1.dp,
                        if (selected) Cyan400 else MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(12.dp),
                    )
                    .clickable { onSelect(key) }
                    .testTag("${tagPrefix}_${key.lowercase().replace('.', '_').replace(':', '_')}"),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) Cyan400 else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    if (sub.isNotBlank()) {
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) Sapphire400 else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
