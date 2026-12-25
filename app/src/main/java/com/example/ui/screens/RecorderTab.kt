package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.media.RecordedMediaItem
import com.example.media.RecordedMediaKind
import com.example.media.VisibleAudioPlayer
import com.example.media.VisibleAudioRecorder
import com.example.media.VisibleMediaFiles
import com.example.planner.DailyPlannerNotifications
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun RecorderTab(
    audioBitrateKbps: Int = 96,
    sideButtonPressCount: Int,
    onSideButtonEnabledChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val recorder = remember(context) { VisibleAudioRecorder(context) }
    val player = remember { VisibleAudioPlayer() }

    var hasMic by remember { mutableStateOf(hasPermission(context, Manifest.permission.RECORD_AUDIO)) }
    var hasCamera by remember { mutableStateOf(hasPermission(context, Manifest.permission.CAMERA)) }
    var hasNotifications by remember { mutableStateOf(DailyPlannerNotifications.hasNotificationPermission(context)) }

    var isRecording by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableLongStateOf(0L) }
    var amplitudeLevel by remember { mutableFloatStateOf(0f) }
    var playingPath by remember { mutableStateOf<String?>(null) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var sideButtonEnabled by remember { mutableStateOf(true) }
    var lastHandledPressCount by remember { mutableIntStateOf(sideButtonPressCount) }
    var items by remember { mutableStateOf(VisibleMediaFiles.listAll(context)) }

    var pendingPhotoFile by remember { mutableStateOf<File?>(null) }
    var pendingVideoFile by remember { mutableStateOf<File?>(null) }
    var pendingCaptureAction by remember { mutableStateOf<String?>(null) } // "record", "photo", "video"

    fun refreshPermissions() {
        hasMic = hasPermission(context, Manifest.permission.RECORD_AUDIO)
        hasCamera = hasPermission(context, Manifest.permission.CAMERA)
        hasNotifications = DailyPlannerNotifications.hasNotificationPermission(context)
    }

    fun refreshItems() {
        items = VisibleMediaFiles.listAll(context)
    }

    fun startVisibleAudio() {
        player.stop()
        playingPath = null
        recorder.startRecording(bitRateBps = audioBitrateKbps * 1000)
            .onSuccess {
                isRecording = true
                recordingSeconds = 0L
                amplitudeLevel = 0f
                statusNotice = null
            }
            .onFailure { e ->
                isRecording = false
                statusNotice = "Ntivyakunze gutangura gufata amajwi: ${e.localizedMessage ?: "Ikosa"}"
            }
    }

    fun stopVisibleAudio() {
        if (!isRecording) return
        recorder.stopRecording()
            .onSuccess { file ->
                isRecording = false
                amplitudeLevel = 0f
                if (file != null) {
                    statusNotice = "Ijwi ryabitswe neza (${file.name})."
                }
                refreshItems()
            }
            .onFailure { e ->
                isRecording = false
                amplitudeLevel = 0f
                statusNotice = "Ikosa mu guhagarika ijwi: ${e.localizedMessage ?: "Gerageza ukundi"}"
            }
    }

    val photoCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { saved ->
        val file = pendingPhotoFile
        pendingPhotoFile = null
        if (saved && file != null && file.exists()) {
            statusNotice = "Ifoto yafashwe ikabikwa."
            refreshItems()
        } else {
            runCatching { file?.delete() }
        }
    }

    val videoCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo(),
    ) { saved ->
        val file = pendingVideoFile
        pendingVideoFile = null
        if (saved && file != null && file.exists()) {
            statusNotice = "Video yafashwe ikabikwa."
            refreshItems()
        } else {
            runCatching { file?.delete() }
        }
    }

    fun launchCameraPhoto() {
        val (file, uri) = VisibleMediaFiles.createCaptureUri(context, isVideo = false)
        pendingPhotoFile = file
        runCatching { photoCaptureLauncher.launch(uri) }
            .onFailure {
                pendingPhotoFile = null
                runCatching { file.delete() }
                statusNotice = "Ntivyakunze gufungura camera kuri iyi terefone."
            }
    }

    fun launchCameraVideo() {
        val (file, uri) = VisibleMediaFiles.createCaptureUri(context, isVideo = true)
        pendingVideoFile = file
        runCatching { videoCaptureLauncher.launch(uri) }
            .onFailure {
                pendingVideoFile = null
                runCatching { file.delete() }
                statusNotice = "Ntivyakunze gufungura video camera kuri iyi terefone."
            }
    }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        refreshPermissions()
        val pending = pendingCaptureAction
        pendingCaptureAction = null
        when (pending) {
            "record" -> if (hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
                startVisibleAudio()
            } else {
                statusNotice = "Emera Microphone kugira ufate amajwi."
            }
            "photo" -> if (hasPermission(context, Manifest.permission.CAMERA)) {
                launchCameraPhoto()
            } else {
                statusNotice = "Emera Camera kugira ufate ifoto."
            }
            "video" -> if (
                hasPermission(context, Manifest.permission.CAMERA) &&
                hasPermission(context, Manifest.permission.RECORD_AUDIO)
            ) {
                launchCameraVideo()
            } else {
                statusNotice = "Emera Camera na Microphone kugira ufate video."
            }
        }
    }

    fun requestAllNeededPermissions() {
        val list = buildList {
            if (!hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (!hasPermission(context, Manifest.permission.CAMERA)) {
                add(Manifest.permission.CAMERA)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !DailyPlannerNotifications.hasNotificationPermission(context)
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (list.isEmpty()) {
            statusNotice = "Uburenganzira bwose bukenewe bwamaze kwemerwa!"
            return
        }
        multiPermissionLauncher.launch(list.toTypedArray())
    }

    // Keep Activity informed whether side volume button should toggle recording while visible
    LaunchedEffect(sideButtonEnabled) {
        onSideButtonEnabledChange(sideButtonEnabled)
    }

    // Handle side volume button presses forwarded from MainActivity while this screen is visible
    LaunchedEffect(sideButtonPressCount) {
        if (sideButtonPressCount != lastHandledPressCount) {
            lastHandledPressCount = sideButtonPressCount
            if (sideButtonEnabled) {
                if (isRecording) {
                    stopVisibleAudio()
                } else if (hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
                    startVisibleAudio()
                } else {
                    pendingCaptureAction = "record"
                    multiPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                }
            }
        }
    }

    // Live timer + real mic amplitude bar while recording
    LaunchedEffect(isRecording) {
        val startMs = System.currentTimeMillis()
        while (isRecording) {
            recordingSeconds = (System.currentTimeMillis() - startMs) / 1000L
            amplitudeLevel = recorder.maxAmplitudeNormalized()
            delay(100L)
        }
    }

    // Refresh permissions on resume and stop recording cleanly if user leaves the app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    refreshPermissions()
                    refreshItems()
                }
                Lifecycle.Event.ON_STOP -> {
                    if (recorder.isRecording) {
                        recorder.stopRecording()
                        isRecording = false
                        amplitudeLevel = 0f
                        refreshItems()
                    }
                    player.stop()
                    playingPath = null
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            onSideButtonEnabledChange(false)
            lifecycleOwner.lifecycle.removeObserver(observer)
            recorder.release()
            player.stop()
        }
    }

    val allGranted = hasMic && hasCamera && hasNotifications

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Visible Audio Recorder Card
        item {
            val borderColor by animateColorAsState(
                targetValue = if (isRecording) Rose400 else Cyan400.copy(alpha = 0.35f),
                label = "recorderBorder",
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                if (isRecording) Rose900.copy(alpha = 0.75f) else Sapphire900.copy(alpha = 0.85f),
                                Obsidian850,
                            ),
                        ),
                        shape = RoundedCornerShape(20.dp),
                    )
                    .border(1.dp, borderColor, RoundedCornerShape(20.dp))
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    if (isRecording) Rose400.copy(alpha = 0.22f) else Cyan400.copy(alpha = 0.16f),
                                    CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isRecording) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = if (isRecording) Rose400 else Cyan400,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Voice Recorder & Camera",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (isRecording) {
                                    "IRIKO IRAFATA AMAJWI (bigaragara)"
                                } else {
                                    "Fata amajwi, ifoto canke video bigaragara"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isRecording) Rose400 else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isRecording) {
                            Surface(shape = RoundedCornerShape(999.dp), color = Rose400) {
                                Text(
                                    text = "REC",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Obsidian950,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    // Live timer & real mic amplitude bar
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = formatDuration(recordingSeconds),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.titleLarge,
                            color = if (isRecording) Rose400 else Cyan400,
                        )
                        LinearProgressIndicator(
                            progress = { if (isRecording) amplitudeLevel.coerceAtLeast(0.05f) else 0f },
                            color = if (isRecording) Rose400 else Cyan400,
                            trackColor = Obsidian800,
                            modifier = Modifier
                                .weight(1f)
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                        )
                    }

                    // Big Start/Stop Button
                    Button(
                        onClick = {
                            if (isRecording) {
                                stopVisibleAudio()
                            } else if (hasMic) {
                                startVisibleAudio()
                            } else {
                                pendingCaptureAction = "record"
                                multiPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecording) Rose400 else Emerald500,
                            contentColor = Obsidian950,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("toggle_voice_recording_button"),
                    ) {
                        Icon(
                            imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isRecording) "Hagarika & Bika ijwi" else "Tangura gufata amajwi")
                    }

                    // Quick Camera Photo & Video buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (hasCamera) {
                                    launchCameraPhoto()
                                } else {
                                    pendingCaptureAction = "photo"
                                    multiPermissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_camera_photo_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = Cyan400,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Ifoto", color = MaterialTheme.colorScheme.onSurface)
                        }
                        OutlinedButton(
                            onClick = {
                                if (hasCamera && hasMic) {
                                    launchCameraVideo()
                                } else {
                                    pendingCaptureAction = "video"
                                    multiPermissionLauncher.launch(
                                        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                    )
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_camera_video_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = Sapphire400,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Video", color = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    // Physical Side Volume Button Toggle
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Obsidian900.copy(alpha = 0.85f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Buto y'ijwi (iruhande)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Iyo iyi screen ifunguye, fyonda buto yo hejuru canke hepfo y'ijwi utangure canke uhagarike gufata amajwi.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = sideButtonEnabled,
                                onCheckedChange = { sideButtonEnabled = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Obsidian950,
                                    checkedTrackColor = Cyan400,
                                ),
                                modifier = Modifier.testTag("side_button_toggle"),
                            )
                        }
                    }
                }
            }
        }

        // Status notice banner if any
        if (!statusNotice.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Obsidian850,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                ) {
                    Text(
                        text = statusNotice.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Cyan400,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        // App Permissions Center Card (only what the app actually uses)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (allGranted) Emerald400.copy(alpha = 0.35f) else Amber400.copy(alpha = 0.35f),
                        RoundedCornerShape(18.dp),
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = if (allGranted) Emerald400 else Amber400,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Uburenganzira (Permissions) bw'iyi app",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    PermissionStatusRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "Notifications",
                        purpose = "Ikibazo co kumugoroba n'ivyo wibutswa mugitondo",
                        granted = hasNotifications,
                    )
                    PermissionStatusRow(
                        icon = Icons.Rounded.Mic,
                        title = "Microphone",
                        purpose = "Gufata amajwi bigaragara no gukoresha ijwi",
                        granted = hasMic,
                    )
                    PermissionStatusRow(
                        icon = Icons.Rounded.CameraAlt,
                        title = "Camera",
                        purpose = "Gufata ifoto na video bigaragara",
                        granted = hasCamera,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { requestAllNeededPermissions() },
                            enabled = !allGranted,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (allGranted) Emerald900 else Sapphire500,
                                contentColor = if (allGranted) Emerald400 else Color.White,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("request_all_permissions_button"),
                        ) {
                            Text(if (allGranted) "Vyose vyemewe" else "Emera vyose bikenewe")
                        }
                        OutlinedButton(
                            onClick = { openAppSettings(context) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("open_app_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Open app settings",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Text(
                        text = "Icitonderwa: Porogaramu isaba gusa uburenganzira ikeneye. Amafoto ya Gallery akoresha Android Photo Picker, SMS/WhatsApp/Call bigafunguka muri apps zavyo, nta permission irengereye isabwa.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Saved Recordings & Captures
        item {
            Text(
                text = "Amajwi n'amafoto wafashe (${items.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (items.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Obsidian850.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Nta jwi canke ifoto irafatwa. Fyonda hejuru canke ukoreshe buto y'ijwi iri iruhande.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        } else {
            items(items, key = { it.path }) { item ->
                val isPlaying = playingPath == item.path
                RecordedMediaCard(
                    item = item,
                    isPlaying = isPlaying,
                    onPlayToggle = {
                        when (item.kind) {
                            RecordedMediaKind.AUDIO -> {
                                if (isPlaying) {
                                    player.stop()
                                    playingPath = null
                                } else {
                                    player.play(item.path) {
                                        playingPath = null
                                    }.onSuccess {
                                        playingPath = item.path
                                    }.onFailure { e ->
                                        statusNotice = "Ntivyakunze kuvuza ijwi: ${e.localizedMessage ?: "Ikosa"}"
                                    }
                                }
                            }
                            RecordedMediaKind.PHOTO,
                            RecordedMediaKind.VIDEO -> {
                                VisibleMediaFiles.openExternal(context, item)
                            }
                        }
                    },
                    onShare = { VisibleMediaFiles.share(context, item) },
                    onDelete = {
                        if (playingPath == item.path) {
                            player.stop()
                            playingPath = null
                        }
                        VisibleMediaFiles.delete(item)
                        refreshItems()
                    },
                )
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    icon: ImageVector,
    title: String,
    purpose: String,
    granted: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (granted) Emerald400 else Amber400,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = purpose,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (granted) Emerald900 else Amber900,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (granted) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = Emerald400,
                        modifier = Modifier.size(12.dp),
                    )
                }
                Text(
                    text = if (granted) "Yemewe" else "Ntiremerwa",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) Emerald400 else Amber400,
                )
            }
        }
    }
}

@Composable
private fun RecordedMediaCard(
    item: RecordedMediaItem,
    isPlaying: Boolean,
    onPlayToggle: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val dateStr = remember(item.modifiedMs) {
        SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(item.modifiedMs))
    }
    val sizeKb = (item.sizeBytes / 1024L).coerceAtLeast(1L)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Obsidian850,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (item.kind == RecordedMediaKind.PHOTO) {
                AsyncImage(
                    model = File(item.path),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onPlayToggle() },
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(Obsidian800, RoundedCornerShape(10.dp))
                        .minimumInteractiveComponentSize()
                        .clickable { onPlayToggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (item.kind == RecordedMediaKind.VIDEO) {
                            Icons.Rounded.Videocam
                        } else {
                            Icons.Rounded.Mic
                        },
                        contentDescription = item.kind.label,
                        tint = if (item.kind == RecordedMediaKind.VIDEO) Sapphire400 else Cyan400,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${item.kind.label} · $dateStr · ${sizeKb}KB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(onClick = onPlayToggle) {
                Icon(
                    imageVector = when {
                        item.kind == RecordedMediaKind.AUDIO && isPlaying -> Icons.Rounded.Stop
                        item.kind == RecordedMediaKind.AUDIO -> Icons.Rounded.PlayArrow
                        else -> Icons.AutoMirrored.Rounded.OpenInNew
                    },
                    contentDescription = if (isPlaying) "Stop" else "Open",
                    tint = if (isPlaying) Rose400 else Emerald400,
                )
            }
            IconButton(onClick = onShare) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share",
                    tint = Sapphire400,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun formatDuration(seconds: Long): String {
    val mins = seconds / 60L
    val secs = seconds % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}
