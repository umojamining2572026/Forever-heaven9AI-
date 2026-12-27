package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.RenderBackendClient
import com.example.data.AppSettings
import com.example.overlay.DolphinNotificationStore
import com.example.overlay.DolphinPermissionsHelper
import com.example.planner.AppCommandLauncher
import com.example.planner.SocialAppActionHelper
import com.example.social.AdminDashboardSnapshot
import com.example.social.FacebookAnalytics
import com.example.social.FacebookPageStatus
import com.example.social.SocialBackendClient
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
import kotlinx.coroutines.launch

@Composable
fun SocialAnalyticsTab(
    socialClient: SocialBackendClient,
    backendClient: RenderBackendClient,
    isOnline: Boolean,
    appSettings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onDraftSocialReply: suspend (appLabel: String, sender: String, message: String) -> Result<String>,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var notificationAccessGranted by remember {
        mutableStateOf(DolphinPermissionsHelper.isNotificationListenerEnabled(context))
    }
    var overlayGranted by remember {
        mutableStateOf(DolphinPermissionsHelper.canDrawOverlays(context))
    }
    var batteryUnrestricted by remember {
        mutableStateOf(DolphinPermissionsHelper.isIgnoringBatteryOptimizations(context))
    }
    var contactsGranted by remember {
        mutableStateOf(SocialAppActionHelper.hasContactsPermission(context))
    }
    var writeSettingsGranted by remember {
        mutableStateOf(DolphinPermissionsHelper.canWriteSystemSettings(context))
    }
    var installedAppsCount by remember {
        mutableStateOf(AppCommandLauncher.listInstalledApps(context).size)
    }

    val contactsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        contactsGranted = granted
        onShowMessage(
            if (granted) "Uruhusha rwa Contacts rwemerewe!"
            else "Uruhusha rwa Contacts rwanse."
        )
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationAccessGranted = DolphinPermissionsHelper.isNotificationListenerEnabled(context)
                overlayGranted = DolphinPermissionsHelper.canDrawOverlays(context)
                batteryUnrestricted = DolphinPermissionsHelper.isIgnoringBatteryOptimizations(context)
                contactsGranted = SocialAppActionHelper.hasContactsPermission(context)
                writeSettingsGranted = DolphinPermissionsHelper.canWriteSystemSettings(context)
                installedAppsCount = AppCommandLauncher.listInstalledApps(context).size
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var fbStatus by remember { mutableStateOf<FacebookPageStatus?>(null) }
    var fbAnalytics by remember { mutableStateOf<FacebookAnalytics?>(null) }
    var adminSnapshot by remember { mutableStateOf<AdminDashboardSnapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var publishing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var postMessage by remember { mutableStateOf("") }
    var postVideoUrl by remember { mutableStateOf("") }

    val notifications by DolphinNotificationStore.notifications.collectAsStateWithLifecycle()

    fun refreshAll() {
        if (loading) return
        scope.launch {
            loading = true
            errorMsg = null
            try {
                val statusResult = socialClient.fetchFacebookStatus()
                val latestStatus = statusResult.getOrNull()
                if (latestStatus != null) {
                    fbStatus = latestStatus
                } else {
                    errorMsg = statusResult.exceptionOrNull()?.localizedMessage
                }
                if (latestStatus?.connected == true) {
                    socialClient.fetchFacebookAnalytics()
                        .onSuccess { fbAnalytics = it }
                        .onFailure { errorMsg = it.localizedMessage }
                }
                socialClient.fetchAdminSnapshot()
                    .onSuccess { adminSnapshot = it }
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        DolphinNotificationStore.hydrate(context)
    }

    LaunchedEffect(isOnline) {
        if (isOnline) refreshAll()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian950),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 0. Social Apps Permissions & Auto-Reply Control Center
        item {
            SocialControlCard(
                appSettings = appSettings,
                notificationAccessGranted = notificationAccessGranted,
                overlayGranted = overlayGranted,
                batteryUnrestricted = batteryUnrestricted,
                contactsGranted = contactsGranted,
                writeSettingsGranted = writeSettingsGranted,
                installedAppsCount = installedAppsCount,
                onRequestContactsPermission = {
                    if (contactsGranted) {
                        onShowMessage("Uruhusha rwa Contacts rwamaze kwemererwa!")
                    } else {
                        contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
                    }
                },
                onUpdateSettings = onUpdateSettings,
                onShowMessage = onShowMessage,
            )
        }

        // 0b. Photo & Social People Search (Google Lens + Cross-Platform Lookup)
        item {
            PhotoSearchCard(
                backendClient = backendClient,
                appSettings = appSettings,
                onShowMessage = onShowMessage,
            )
        }

        // 0c. Kirundi Phone Helper & Personalized Favorites Reminders
        item {
            PhoneFavoritesAndHelperCard(
                onShowMessage = onShowMessage,
            )
        }

        // 1. Autonomous Mode ("Run While Away")
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Cyan400.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoMode,
                        contentDescription = null,
                        tint = Emerald400,
                        modifier = Modifier.size(28.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Autonomous Mode (Run While Away)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (adminSnapshot?.autonomousMode != false) {
                                "ACTIVE — Render server replies 24/7 even when Delphine is away."
                            } else {
                                "PAUSED — Automatic server replies are paused."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (adminSnapshot?.autonomousMode != false) Emerald400 else Amber400,
                        )
                    }
                    Switch(
                        checked = adminSnapshot?.autonomousMode ?: true,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                socialClient.setAutonomousMode(enabled)
                                    .onSuccess { state ->
                                        adminSnapshot = (adminSnapshot ?: AdminDashboardSnapshot()).copy(autonomousMode = state)
                                        onShowMessage(if (state) "Autonomous Mode: ACTIVE" else "Autonomous Mode: PAUSED")
                                    }
                                    .onFailure { onShowMessage(it.localizedMessage ?: "Failed updating mode") }
                            }
                        },
                        modifier = Modifier.testTag("autonomous_mode_switch"),
                    )
                }
            }
        }

        // 2. Facebook Page Setup Wizard & Connection Status
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Public, contentDescription = null, tint = Sapphire400)
                            Text("Facebook Page Manager", style = MaterialTheme.typography.titleMedium)
                        }
                        IconButton(onClick = { refreshAll() }, modifier = Modifier.testTag("refresh_social_button")) {
                            if (loading) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Cyan400)
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = Cyan400)
                            }
                        }
                    }

                    val status = fbStatus
                    if (status?.connected == true) {
                        Surface(shape = RoundedCornerShape(12.dp), color = Sapphire900, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Connected: ${status.pageName}", style = MaterialTheme.typography.titleSmall, color = Emerald400)
                                Text(
                                    "Page ID: ${status.pageId} · ${status.followers} followers",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Setup Wizard: Kugira uhuze paji yawe ya Facebook na Dolphin AI, shira izi variables kuri Render server yawe:\n• FB_PAGE_ID\n• FB_ACCESS_TOKEN\n• GEMINI_API_KEY\nHanyuma fyonda Refresh hejuru.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        errorMsg?.takeIf { it.isNotBlank() }?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = Rose400,
                            )
                        }
                    }
                }
            }
        }

        // 3. Real-Time Facebook Analytics
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Analytics, contentDescription = null, tint = Cyan400)
                        Text("Facebook Analytics (Real-Time)", style = MaterialTheme.typography.titleSmall)
                    }
                    val analytics = fbAnalytics
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatChip("Likes", analytics?.likes?.toString() ?: "—", Modifier.weight(1f))
                        StatChip("Comments", analytics?.comments?.toString() ?: "—", Modifier.weight(1f))
                        StatChip("Shares", analytics?.shares?.toString() ?: "—", Modifier.weight(1f))
                        StatChip("Followers", analytics?.followers?.toString() ?: "—", Modifier.weight(1f))
                    }
                    if (analytics == null || !analytics.connected) {
                        Text(
                            text = "Real Facebook metrics appear here as soon as FB_PAGE_ID and FB_ACCESS_TOKEN are set on Render.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 4. Publish Post / Video to Facebook Page
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Publish to Facebook Page", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = postMessage,
                        onValueChange = { postMessage = it },
                        label = { Text("Caption / Message") },
                        placeholder = { Text("Andika ubutumwa bwo gushira kuri Facebook...") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("fb_post_caption_input"),
                    )
                    OutlinedTextField(
                        value = postVideoUrl,
                        onValueChange = { postVideoUrl = it },
                        label = { Text("Video HTTPS URL (Optional)") },
                        placeholder = { Text("https://.../video.mp4") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("fb_post_video_url_input"),
                    )
                    Button(
                        onClick = {
                            if (postMessage.isBlank() && postVideoUrl.isBlank()) {
                                onShowMessage("Andika ubutumwa canke link ya video.")
                                return@Button
                            }
                            scope.launch {
                                publishing = true
                                try {
                                    socialClient.publishToFacebook(postMessage, postVideoUrl)
                                        .onSuccess { postId ->
                                            val notice = "Byashizwe kuri Facebook Page! (ID: $postId)"
                                            onShowMessage(notice)
                                            postMessage = ""
                                            postVideoUrl = ""
                                            if (DolphinPermissionsHelper.canDrawOverlays(context)) {
                                                DolphinPermissionsHelper.showProactivePopup(context, notice)
                                            }
                                            refreshAll()
                                        }
                                        .onFailure { onShowMessage(it.localizedMessage ?: "Publish failed") }
                                } finally {
                                    publishing = false
                                }
                            }
                        },
                        enabled = !publishing,
                        colors = ButtonDefaults.buttonColors(containerColor = Emerald500, contentColor = Obsidian950),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("fb_publish_button"),
                    ) {
                        if (publishing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Obsidian950)
                        } else {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Publish Now")
                        }
                    }
                }
            }
        }

        // 5. Activity Tracker & Unreplied Alerts
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = Amber400)
                            Text("Ubutumwa & Auto-Reply (${notifications.count { !it.handled }})", style = MaterialTheme.typography.titleSmall)
                        }
                        if (notifications.isNotEmpty()) {
                            IconButton(
                                onClick = { DolphinNotificationStore.clearAll(context) },
                                modifier = Modifier.testTag("clear_notifications_button"),
                            ) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear", tint = Rose400)
                            }
                        }
                    }

                    if (notifications.isEmpty()) {
                        Text(
                            text = if (notificationAccessGranted) {
                                "Notification Listener irakora. Ubutumwa bwinjiye kuri WhatsApp, Messenger, Facebook, Instagram, SMS na Telegram buzohita buboneka hano."
                            } else {
                                "Emera Uburenganzira bw'Ubutumwa hejuru kugira Dolphin AI ikwereke ubutumwa kandi igufashe kubusubiza."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        notifications.take(15).forEach { n ->
                            SocialInboxNotificationRow(
                                item = n,
                                onDraftSocialReply = onDraftSocialReply,
                                onShowMessage = onShowMessage,
                            )
                        }
                    }
                }
            }
        }

        // 6. Delphine's Admin Dashboard (Live Server Logs)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Obsidian850,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Sapphire400.copy(alpha = 0.4f), RoundedCornerShape(18.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, tint = Sapphire400)
                        Text("Delphine Admin Dashboard", style = MaterialTheme.typography.titleSmall)
                    }
                    val snap = adminSnapshot
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatChip("Chats", snap?.totalChatsHandled?.toString() ?: "—", Modifier.weight(1f))
                        StatChip("Media", snap?.totalMediaGenerated?.toString() ?: "—", Modifier.weight(1f))
                        StatChip("Posts", snap?.totalSocialPosts?.toString() ?: "—", Modifier.weight(1f))
                    }
                    if (snap != null && snap.logs.isNotEmpty()) {
                        snap.logs.take(10).forEach { log ->
                            Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(
                                        text = "[${log.category.uppercase()}] ${log.timestamp.take(19)}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (log.status == "error") Rose400 else Cyan400,
                                    )
                                    Text(
                                        text = log.summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { refreshAll() },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text("Load Live Server Logs")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(12.dp), color = Obsidian800, modifier = modifier) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Cyan400,
                fontFamily = JetBrainsMonoFontFamily,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
