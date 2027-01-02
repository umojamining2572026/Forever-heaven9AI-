package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Cloud
import android.content.Intent
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.overlay.DolphinNotificationStore
import com.example.overlay.DolphinPermissionsHelper
import com.example.overlay.DolphinVoiceCommandActivity
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.ai.GeneratedImageAspect
import com.example.ui.WorkspaceViewModel
import com.example.ui.components.MiniMusicPlayerBar
import java.io.File
import com.example.ui.theme.Amber400
import com.example.ui.theme.Amber900
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald900
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire500
import com.example.ui.theme.Sapphire900
import com.example.ui.theme.Slate50

enum class WorkspaceTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    WEATHER(R.string.tab_weather, Icons.Rounded.Cloud, Icons.Outlined.Cloud, "nav_weather"),
    CONSOLE(R.string.tab_console, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_console"),
    STUDIO(R.string.tab_studio, Icons.Rounded.Movie, Icons.Outlined.Movie, "nav_studio"),
    SOCIAL(R.string.tab_social, Icons.Rounded.Public, Icons.Outlined.Public, "nav_social"),
    PLAN(R.string.tab_plan, Icons.Rounded.Bedtime, Icons.Outlined.Bedtime, "nav_plan"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainWorkspaceScreen(
    viewModel: WorkspaceViewModel,
    onLockApp: () -> Unit,
    openPlannerOnLaunch: Boolean = false,
    onPlannerLaunchHandled: () -> Unit = {},
    openLearnOnLaunch: Boolean = false,
    onLearnLaunchHandled: () -> Unit = {},
    openLocationTrackerOnLaunch: Boolean = false,
    onLocationTrackerLaunchHandled: () -> Unit = {},
    openSocialOnLaunch: Boolean = false,
    onSocialLaunchHandled: () -> Unit = {},
    sideButtonPressCount: Int = 0,
    onRecorderSideButtonActive: (Boolean) -> Unit = {},
) {

    val context = LocalContext.current
    var activeTab by rememberSaveable {
        mutableStateOf(
            when {
                openLearnOnLaunch -> WorkspaceTab.WEATHER
                openPlannerOnLaunch -> WorkspaceTab.PLAN
                openSocialOnLaunch -> WorkspaceTab.SOCIAL
                else -> WorkspaceTab.CONSOLE
            }
        )
    }
    var studioSubTab by rememberSaveable { mutableStateOf(0) } // 0 = AI Video, 1 = Indirimbo, 2 = Recorder
    var planSubTab by rememberSaveable { mutableStateOf(0) } // 0 = Ejo, 1 = Tasks, 2 = Mods
    var showHomeGrid by rememberSaveable {
        mutableStateOf(!openLearnOnLaunch && !openPlannerOnLaunch && !openSocialOnLaunch)
    }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showOwnerDashboard by rememberSaveable { mutableStateOf(false) }
    var dashboardInitialSection by rememberSaveable { mutableIntStateOf(0) }
    var showCapabilityCenter by rememberSaveable { mutableStateOf(false) }
    var capabilityInitialTab by rememberSaveable { mutableIntStateOf(0) }
    var showPhoneMenu by rememberSaveable { mutableStateOf(false) }
    var showLocationTracker by rememberSaveable { mutableStateOf(false) }
    var showImageStudio by rememberSaveable { mutableStateOf(false) }
    var showPdfTools by rememberSaveable { mutableStateOf(false) }
    var showReports by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(activeTab, studioSubTab, showSettings) {
        if (showSettings || activeTab != WorkspaceTab.STUDIO || studioSubTab != 2) {
            onRecorderSideButtonActive(false)
        }
    }

    LaunchedEffect(openPlannerOnLaunch) {
        if (openPlannerOnLaunch) {
            showHomeGrid = false
            activeTab = WorkspaceTab.PLAN
            planSubTab = 0
            onPlannerLaunchHandled()
        }
    }

    LaunchedEffect(openLearnOnLaunch) {
        if (openLearnOnLaunch) {
            showHomeGrid = false
            activeTab = WorkspaceTab.WEATHER
            onLearnLaunchHandled()
        }
    }

    LaunchedEffect(openLocationTrackerOnLaunch) {
        if (openLocationTrackerOnLaunch) {
            showLocationTracker = true
            onLocationTrackerLaunchHandled()
        }
    }

    LaunchedEffect(openSocialOnLaunch) {
        if (openSocialOnLaunch) {
            showHomeGrid = false
            activeTab = WorkspaceTab.SOCIAL
            onSocialLaunchHandled()
        }
    }

    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val selectedModel by viewModel.selectedModel.collectAsStateWithLifecycle()
    val userProfileState by viewModel.userProfile.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversations.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val activeMessagesState by viewModel.activeMessages.collectAsStateWithLifecycle()
    val modulesState by viewModel.modules.collectAsStateWithLifecycle()
    val tasksState by viewModel.tasks.collectAsStateWithLifecycle()
    val dailyActionsState by viewModel.dailyActions.collectAsStateWithLifecycle()
    val plannerPrefs by viewModel.plannerPrefs.collectAsStateWithLifecycle()
    val planningInProgress by viewModel.planningInProgress.collectAsStateWithLifecycle()
    val executingActionId by viewModel.executingActionId.collectAsStateWithLifecycle()
    val storyProjectsState by viewModel.storyProjects.collectAsStateWithLifecycle()
    val studioPipeline by viewModel.studioPipeline.collectAsStateWithLifecycle()
    val directChatsState by viewModel.directChats.collectAsStateWithLifecycle()
    val activeDirectChatId by viewModel.activeDirectChatId.collectAsStateWithLifecycle()
    val activeDirectMessagesState by viewModel.activeDirectMessages.collectAsStateWithLifecycle()
    val contactSearchState by viewModel.contactSearchState.collectAsStateWithLifecycle()
    val phoneSaving by viewModel.phoneSaving.collectAsStateWithLifecycle()
    val agentThinking by viewModel.agentThinking.collectAsStateWithLifecycle()
    val streamingMessageText by viewModel.streamingMessageText.collectAsStateWithLifecycle()
    val imageGenerating by viewModel.imageGenerating.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val backendTestStatus by viewModel.backendTestStatus.collectAsStateWithLifecycle()
    val backendTesting by viewModel.backendTesting.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val requestContactsEvent by viewModel.requestContactsPermissionEvent.collectAsStateWithLifecycle()
    val learningState by viewModel.learningState.collectAsStateWithLifecycle()
    val learningLessonLoading by viewModel.learningLessonLoading.collectAsStateWithLifecycle()
    val learningQuizLoading by viewModel.learningQuizLoading.collectAsStateWithLifecycle()
    val learningGrading by viewModel.learningGrading.collectAsStateWithLifecycle()
    val learningTutorLoading by viewModel.learningTutorLoading.collectAsStateWithLifecycle()
    val activePractice by viewModel.activePractice.collectAsStateWithLifecycle()
    val lastOpenGrade by viewModel.lastOpenGrade.collectAsStateWithLifecycle()
    val lastAwardedXp by viewModel.lastAwardedXp.collectAsStateWithLifecycle()
    val tutorReply by viewModel.tutorReply.collectAsStateWithLifecycle()
    val musicPlayerState by viewModel.musicPlayerState.collectAsStateWithLifecycle()
    val phoneSongs by viewModel.phoneSongs.collectAsStateWithLifecycle()
    val phoneSongsLoading by viewModel.phoneSongsLoading.collectAsStateWithLifecycle()
    val activeAgentPlan by viewModel.activeAgentPlan.collectAsStateWithLifecycle()
    val pendingTaskConfirmation by viewModel.pendingTaskConfirmation.collectAsStateWithLifecycle()
    val pendingClarification by viewModel.pendingClarification.collectAsStateWithLifecycle()

    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBanner()
    }

    if (showSettings) {
        SettingsScreen(
            settings = appSettings,
            onClose = { showSettings = false },
            onPickCustomPhoto = viewModel::setCustomAppPhoto,
            onResetCustomPhoto = viewModel::resetCustomAppPhoto,
            onUpdateSettings = viewModel::updateAppSettings,
            onResetAll = viewModel::resetAllAppSettings,
            backendTestStatus = backendTestStatus,
            backendTesting = backendTesting,
            onTestBackendUrl = viewModel::testRenderBackendUrl,
        )
        return
    }

    fun routeDestination(dest: PhoneMenuDestination) {
        when (dest) {
            PhoneMenuDestination.DOLPHIN_AI -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.CONSOLE
            }
            PhoneMenuDestination.WEATHER_STONE -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.WEATHER
            }
            PhoneMenuDestination.VOICE_BUBBLE -> {
                if (DolphinPermissionsHelper.canDrawOverlays(context)) {
                    DolphinPermissionsHelper.openVoiceWindowInOverlay(context, listening = true)
                }
                runCatching {
                    context.startActivity(
                        Intent(context, DolphinVoiceCommandActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                }
            }
            PhoneMenuDestination.OVERLAY_CHAT -> {
                if (DolphinPermissionsHelper.canDrawOverlays(context)) {
                    val digest = DolphinNotificationStore.buildProactiveDigest()
                        ?: "Mwaramutse! Ndi DOLPHIN AI 10 (ROG) — mbwira ico ushaka ko ngufasha."
                    DolphinPermissionsHelper.startOverlay(context, digest, expand = true)
                } else {
                    DolphinPermissionsHelper.openOverlayPermissionSettings(context)
                }
            }
            PhoneMenuDestination.VIDEO_STUDIO -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.STUDIO
                studioSubTab = 0
            }
            PhoneMenuDestination.MUSIC -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.STUDIO
                studioSubTab = 1
            }
            PhoneMenuDestination.RECORDER -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.STUDIO
                studioSubTab = 2
            }
            PhoneMenuDestination.SOCIAL -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.SOCIAL
            }
            PhoneMenuDestination.PHOTO_SEARCH -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.SOCIAL
                viewModel.showInfoBanner("Manuka hasi muri Social ubone igice 'Rondera n'Ifoto'.")
            }
            PhoneMenuDestination.PLANNER -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.PLAN
                planSubTab = 0
            }
            PhoneMenuDestination.TASKS -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.PLAN
                planSubTab = 1
            }
            PhoneMenuDestination.MODULES -> {
                showHomeGrid = false
                activeTab = WorkspaceTab.PLAN
                planSubTab = 2
            }
            PhoneMenuDestination.DIAGNOSTICS -> {
                dashboardInitialSection = 0
                showOwnerDashboard = true
            }
            PhoneMenuDestination.BUSINESS -> {
                dashboardInitialSection = 1
                showOwnerDashboard = true
            }
            PhoneMenuDestination.MEMORY -> {
                dashboardInitialSection = 2
                showOwnerDashboard = true
            }
            PhoneMenuDestination.AUTOMATE -> {
                dashboardInitialSection = 3
                showOwnerDashboard = true
            }
            PhoneMenuDestination.SECURITY -> {
                showSettings = true
                viewModel.showInfoBanner("Security Guard na PIN Camera biri muri Settings.")
            }
            PhoneMenuDestination.SETTINGS -> showSettings = true
            PhoneMenuDestination.AI_BRAIN -> {
                capabilityInitialTab = 0
                showCapabilityCenter = true
            }
            PhoneMenuDestination.SPEED_CENTER -> {
                capabilityInitialTab = 1
                showCapabilityCenter = true
            }
            PhoneMenuDestination.KNOWLEDGE -> {
                capabilityInitialTab = 2
                showCapabilityCenter = true
            }
            PhoneMenuDestination.BACKUP -> {
                capabilityInitialTab = 3
                showCapabilityCenter = true
            }
            PhoneMenuDestination.PRIVACY -> {
                capabilityInitialTab = 4
                showCapabilityCenter = true
            }
            PhoneMenuDestination.DEVELOPER -> {
                capabilityInitialTab = 5
                showCapabilityCenter = true
            }
            PhoneMenuDestination.MY_LOCATION -> {
                showLocationTracker = true
            }
            PhoneMenuDestination.IMAGE_STUDIO -> {
                showImageStudio = true
            }
            PhoneMenuDestination.PDF_TOOLS -> {
                showPdfTools = true
            }
            PhoneMenuDestination.REPORTS -> {
                showReports = true
            }
        }
    }

    // PhoneMenuScreen is now rendered as an animated slide-over drawer overlay
    // right over the Home Dashboard (and inner workspace) to match the user's exact photo!

    if (showLocationTracker) {
        LocationTrackerScreen(onClose = { showLocationTracker = false })
        return
    }

    if (showCapabilityCenter) {
        CapabilityCenterScreen(
            settings = appSettings,
            initialTab = capabilityInitialTab,
            onUpdateSettings = viewModel::updateAppSettings,
            onClose = { showCapabilityCenter = false },
        )
        return
    }

    if (showOwnerDashboard) {
        OwnerDashboardScreen(
            settings = appSettings,
            backendClient = viewModel.backendClient,
            initialSection = dashboardInitialSection,
            onClose = { showOwnerDashboard = false },
        )
        return
    }

    if (showImageStudio) {
        val defaultImgAspect = GeneratedImageAspect.entries.firstOrNull {
            it.wireValue == appSettings.defaultImageAspect
        } ?: GeneratedImageAspect.SQUARE
        ImageStudioScreen(
            backendClient = viewModel.backendClient,
            defaultAspect = defaultImgAspect,
            onClose = { showImageStudio = false },
            onOpenSettings = {
                showImageStudio = false
                showSettings = true
            },
            onOpenVideoStudio = {
                showImageStudio = false
                showHomeGrid = false
                activeTab = WorkspaceTab.STUDIO
                studioSubTab = 0
            },
        )
        return
    }

    if (showPdfTools) {
        PdfToolsScreen(
            backendClient = viewModel.backendClient,
            appLanguage = appSettings.appLanguage,
            onClose = { showPdfTools = false },
            onOpenSettings = {
                showPdfTools = false
                showSettings = true
            },
        )
        return
    }

    if (showReports) {
        ReportsScreen(
            backendClient = viewModel.backendClient,
            onClose = { showReports = false },
        )
        return
    }

    if (showHomeGrid) {
        val pendingCount = (tasksState as? com.example.data.UiState.Success)
            ?.data
            ?.count { !it.status.equals("done", ignoreCase = true) && !it.status.equals("completed", ignoreCase = true) }
            ?: 0

        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = Color(0xFF01081F),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    // EXACT glowing cyan-framed bottom bar with raised protruding circular ROG Crown orb!
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF010923))
                            .navigationBarsPadding()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.verticalGradient(listOf(Color(0xFF06256B), Color(0xFF021038)))
                                )
                                .border(
                                    width = 1.6.dp,
                                    brush = Brush.horizontalGradient(listOf(Color(0xFF38E8FF), Color(0xFF00A6FF), Color(0xFF38E8FF))),
                                    shape = RoundedCornerShape(18.dp),
                                )
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            @Composable
                            fun bottomSlot(label: String, icon: ImageVector, selected: Boolean, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = modifier
                                        .fillMaxHeight()
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(13.dp))
                                        .then(
                                            if (selected) {
                                                Modifier
                                                    .background(
                                                        Brush.verticalGradient(listOf(Color(0xFF0088FF), Color(0xFF0047AB))),
                                                        RoundedCornerShape(13.dp),
                                                    )
                                                    .border(1.3.dp, Color(0xFF6CF2FF), RoundedCornerShape(13.dp))
                                            } else Modifier
                                        )
                                        .clickable { onClick() }
                                        .testTag(tag),
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = label,
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        Text(
                                            text = label,
                                            color = Color.White,
                                            fontSize = 9.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            bottomSlot("Home", Icons.Rounded.Home, true, "studio_nav_home", Modifier.weight(1f)) {}
                            bottomSlot("History", Icons.Rounded.History, false, "studio_nav_history", Modifier.weight(1f)) {
                                showReports = true
                            }
                            // Reserve space for protruding centered ROG Crown Orb
                            Spacer(modifier = Modifier.width(74.dp))
                            bottomSlot("Notifications", Icons.Rounded.Notifications, false, "studio_nav_notifications", Modifier.weight(1f)) {
                                showHomeGrid = false
                                activeTab = WorkspaceTab.SOCIAL
                            }
                            bottomSlot("Account", Icons.Rounded.Person, false, "studio_nav_account", Modifier.weight(1f)) {
                                showSettings = true
                            }
                        }

                        // Raised double-ring glowing ROG Crown Orb protruding right above the bar!
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .size(70.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(listOf(Color(0xFF0E5AE0), Color(0xFF041C59), Color(0xFF020E30)))
                                )
                                .border(2.5.dp, Color(0xFF5CF2FF), CircleShape)
                                .padding(4.dp)
                                .border(1.4.dp, Color(0xFF0099FF), CircleShape)
                                .clickable {
                                    showHomeGrid = false
                                    activeTab = WorkspaceTab.CONSOLE
                                }
                                .testTag("studio_nav_rog_orb"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                RogGoldCrown(modifier = Modifier.size(width = 28.dp, height = 16.dp))
                                Text(
                                    text = "ROG",
                                    color = Color(0xFFFFD54F),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontStyle = FontStyle.Italic,
                                    maxLines = 1,
                                    lineHeight = 16.sp,
                                )
                            }
                        }
                    }
                },
            ) { homePadding ->
                Box(modifier = Modifier.fillMaxSize().padding(homePadding)) {
                    StudioAiHomeScreen(
                        isOnline = isOnline,
                        onSelect = ::routeDestination,
                        onMicClick = { routeDestination(PhoneMenuDestination.VOICE_BUBBLE) },
                        onLockClick = onLockApp,
                        customPhotoPath = appSettings.customPhotoPath,
                        renderConfigured = viewModel.backendClient.activeBaseUrl().startsWith("https://"),
                        pendingTaskCount = pendingCount,
                        onOpenMenu = { showPhoneMenu = true },
                    )
                }
            }

            // Slide-over Drawer Menu hovering right over the live Home Dashboard (matches photo!)
            AnimatedVisibility(
                visible = showPhoneMenu,
                enter = slideInHorizontally(tween(260)) { -it } + fadeIn(tween(200)),
                exit = slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(180)),
            ) {
                PhoneMenuScreen(
                    onClose = { showPhoneMenu = false },
                    onSelect = { dest ->
                        showPhoneMenu = false
                        routeDestination(dest)
                    },
                    customPhotoPath = appSettings.customPhotoPath,
                    onLockClick = {
                        showPhoneMenu = false
                        onLockApp()
                    },
                )
            }
        }
        return
    }

    val topBarLogoModel: Any = if (appSettings.customPhotoPath.isNotBlank() && File(appSettings.customPhotoPath).exists()) {
        File(appSettings.customPhotoPath)
    } else {
        R.drawable.ic_fh_custom_cover
    }

    val iconPreviewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.ic_fh_custom_cover)
    } else null

    BackHandler(enabled = !showHomeGrid) {
        showHomeGrid = true
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Obsidian950)) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = if (activeTab == WorkspaceTab.CONSOLE) com.example.ui.theme.GptCanvas else Obsidian950,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                if (activeTab != WorkspaceTab.CONSOLE || useRail) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Obsidian900,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = { showHomeGrid = true },
                            modifier = Modifier.testTag("back_to_home_grid_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Home,
                                contentDescription = "Home",
                                tint = Cyan400,
                            )
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AsyncImage(
                                model = topBarLogoModel,
                                contentDescription = stringResource(R.string.app_name),
                                placeholder = iconPreviewPainter,
                                error = iconPreviewPainter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .border(1.dp, Sapphire400.copy(alpha = 0.4f), RoundedCornerShape(9.dp)),
                            )
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                                        contentDescription = null,
                                        tint = if (isOnline) Emerald400 else Amber400,
                                        modifier = Modifier.size(11.dp),
                                    )
                                    Text(
                                        text = if (isOnline) "Online" else "Offline",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isOnline) Emerald400 else Amber400,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                if (DolphinPermissionsHelper.canDrawOverlays(context)) {
                                    val digest = DolphinNotificationStore.buildProactiveDigest()
                                        ?: "Mwaramutse! Ndi DOLPHIN AI 10 (ROG) — mbwira ico ushaka ko ngufasha."
                                    DolphinPermissionsHelper.startOverlay(context, digest, expand = true)
                                } else {
                                    DolphinPermissionsHelper.openOverlayPermissionSettings(context)
                                }
                            },
                            modifier = Modifier.testTag("launch_overlay_topbar_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChatBubbleOutline,
                                contentDescription = "Launch Dolphin Floating Chat",
                                tint = Sapphire400,
                            )
                        }
                        IconButton(
                            onClick = { showPhoneMenu = true },
                            modifier = Modifier.testTag("open_phone_menu_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = "Menu ya Dolphin",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (useRail) {
                            IconButton(
                                onClick = { showSettings = true },
                                modifier = Modifier.testTag("open_settings_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        IconButton(
                            onClick = onLockApp,
                            modifier = Modifier.testTag("lock_app_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = stringResource(R.string.lock_app),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
                }
            },
            bottomBar = {
                if (!useRail && activeTab != WorkspaceTab.CONSOLE) {
                    Column(modifier = Modifier.fillMaxWidth().background(Obsidian950)) {
                        if (musicPlayerState.currentSong != null) {
                            MiniMusicPlayerBar(
                                playerState = musicPlayerState,
                                onOpenMusicTab = {
                                    activeTab = WorkspaceTab.STUDIO
                                    studioSubTab = 1
                                },
                                onTogglePlayPause = viewModel::toggleMusicPlayPause,
                                onNext = viewModel::playNextSong,
                                onStop = viewModel::stopMusic,
                            )
                        }
                        NavigationBar(
                            containerColor = Obsidian900,
                            tonalElevation = 0.dp,
                            modifier = Modifier.border(
                                width = 1.dp,
                                brush = Brush.horizontalGradient(
                                    listOf(Sapphire900, Cyan400.copy(alpha = 0.55f), Sapphire900)
                                ),
                                shape = RoundedCornerShape(0.dp),
                            ),
                        ) {
                            WorkspaceTab.entries.forEach { tab ->
                                val selected = activeTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { activeTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes),
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes), maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = Slate50,
                                        selectedTextColor = Sapphire400,
                                        indicatorColor = Sapphire500,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.testTag(tab.testTag),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = Obsidian900,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        Spacer(modifier = Modifier.weight(0.1f))
                        WorkspaceTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = Slate50,
                                    selectedTextColor = Sapphire400,
                                    indicatorColor = Sapphire500,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.width(1.dp).fillMaxHeight().background(Obsidian850))
                }

                val animDurationMs = (220f * appSettings.animationSpeedFactor).toInt().coerceIn(80, 450)
                val defaultAspect = GeneratedImageAspect.entries.firstOrNull {
                    it.wireValue == appSettings.defaultImageAspect
                } ?: GeneratedImageAspect.SQUARE

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (activeTab != WorkspaceTab.CONSOLE) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.5.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Sapphire900, Cyan400.copy(alpha = 0.7f), Sapphire500, Sapphire900)
                                    )
                                )
                        )
                    }
                    AnimatedContent(
                        targetState = activeTab,
                        transitionSpec = {
                            fadeIn(tween(animDurationMs)) togetherWith fadeOut(tween(animDurationMs))
                        },
                        label = "workspaceTabTransition",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) { currentTab ->
                    when (currentTab) {
                        WorkspaceTab.WEATHER -> WeatherAndStoneScreen(
                            backendClient = viewModel.backendClient,
                            defaultLanguage = appSettings.appLanguage,
                            ttsSpeechRate = appSettings.ttsSpeechRate,
                            ttsPitch = appSettings.ttsPitch,
                            voiceLanguageCode = appSettings.voiceLanguageCode,
                            voiceGenderPref = appSettings.voiceGenderPref,
                            voiceName = appSettings.voiceName,
                            isOnline = isOnline,
                            onShowMessage = { msg -> viewModel.showInfoBanner(msg) },
                        )

                        WorkspaceTab.CONSOLE -> ConsoleTab(
                            conversationsState = conversationsState,
                            activeConversationId = activeConversationId,
                            messagesState = activeMessagesState,
                            selectedModel = selectedModel,
                            isOnline = isOnline,
                            agentThinking = agentThinking,
                            streamingMessageText = streamingMessageText,
                            imageGenerating = imageGenerating,
                            ttsSpeechRate = appSettings.ttsSpeechRate,
                            ttsPitch = appSettings.ttsPitch,
                            voiceLanguageCode = appSettings.voiceLanguageCode,
                            voiceGenderPref = appSettings.voiceGenderPref,
                            voiceName = appSettings.voiceName,
                            preferredLanguage = appSettings.appLanguage,
                            defaultImageAspect = defaultAspect,
                            onSelectModel = viewModel::selectModel,
                            onSelectConversation = viewModel::selectConversation,
                            onNewSession = viewModel::createNewSession,
                            onDeleteConversation = viewModel::deleteConversation,
                            onSendPrompt = viewModel::sendAiPrompt,
                            onGenerateImage = viewModel::generateChatImage,
                            onSaveImageToGallery = viewModel::saveGeneratedImageToGallery,
                            requestContactsEvent = requestContactsEvent,
                            onContactsPermissionResult = viewModel::onContactsPermissionResult,
                            activeAgentPlan = activeAgentPlan,
                            pendingConfirmation = pendingTaskConfirmation,
                            pendingClarification = pendingClarification,
                            renderBackendUrl = appSettings.renderBackendUrl,
                            onCancelActiveTask = viewModel::stopAutonomousPhoneTask,
                            onStopGeneration = viewModel::stopChatGeneration,
                            onRegenerateMessage = viewModel::regenerateMessage,
                            onOpenHome = { showHomeGrid = true },
                            onOpenSettings = { showSettings = true },
                            onApproveConfirmation = { viewModel.respondToPendingConfirmation(true) },
                            onDenyConfirmation = { viewModel.respondToPendingConfirmation(false) },
                            onSubmitClarification = viewModel::submitClarificationReply,
                            onDismissClarification = viewModel::dismissClarification,
                        )

                        WorkspaceTab.STUDIO -> Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Obsidian900)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("AI Video" to 0, "Indirimbo" to 1, "Recorder" to 2).forEach { (label, idx) ->
                                    val selected = studioSubTab == idx
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) Sapphire900 else Obsidian850,
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .border(
                                                1.dp,
                                                if (selected) Sapphire400 else MaterialTheme.colorScheme.outlineVariant,
                                                RoundedCornerShape(10.dp),
                                            )
                                            .clickable { studioSubTab = idx }
                                            .testTag("studio_subtab_$idx"),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 10.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) Sapphire400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                            when (studioSubTab) {
                                0 -> StoryStudioTab(
                                    projectsState = storyProjectsState,
                                    pipelineState = studioPipeline,
                                    onCreateFilm = viewModel::createStoryFilm,
                                    onAttachPhotosAndRender = viewModel::attachGalleryPhotosAndRender,
                                    onRenderProjectMp4 = viewModel::renderExistingProjectMp4,
                                    onEditAndRerenderProject = viewModel::updateAndRerenderProject,
                                    onUpdateStats = viewModel::updateStorySocialStats,
                                    onDeleteProject = viewModel::deleteStoryProject,
                                    onClearError = viewModel::clearStudioError,
                                )
                                1 -> MusicPlayerTab(
                                    songs = phoneSongs,
                                    songsLoading = phoneSongsLoading,
                                    playerState = musicPlayerState,
                                    onRefreshSongs = viewModel::refreshPhoneSongs,
                                    onSearchAndPlay = viewModel::searchAndPlaySong,
                                    onPlaySong = viewModel::playSong,
                                    onPlayPickedUri = viewModel::playPickedAudioUri,
                                    onTogglePlayPause = viewModel::toggleMusicPlayPause,
                                    onNext = viewModel::playNextSong,
                                    onPrevious = viewModel::playPreviousSong,
                                    onSeekTo = viewModel::seekMusicTo,
                                    onToggleShuffle = viewModel::toggleMusicShuffle,
                                    onToggleRepeatOne = viewModel::toggleMusicRepeatOne,
                                    onStop = viewModel::stopMusic,
                                    onOpenYouTube = viewModel::openSongOnYouTube,
                                    onSetSpeed = viewModel::setMusicPlaybackSpeed,
                                    onSetEqPreset = viewModel::setMusicEqPreset,
                                    onSetBassBoost = viewModel::setMusicBassBoost,
                                    onSetSleepTimer = viewModel::setMusicSleepTimer,
                                    onToggleFavorite = viewModel::toggleMusicFavorite,
                                    onSetSortMode = viewModel::setMusicSortMode,
                                )
                                else -> RecorderTab(
                                    audioBitrateKbps = appSettings.audioBitrateKbps,
                                    sideButtonPressCount = sideButtonPressCount,
                                    onSideButtonEnabledChange = onRecorderSideButtonActive,
                                )
                            }
                        }

                        WorkspaceTab.SOCIAL -> SocialAnalyticsTab(
                            socialClient = viewModel.socialClient,
                            backendClient = viewModel.backendClient,
                            isOnline = isOnline,
                            appSettings = appSettings,
                            onUpdateSettings = viewModel::updateAppSettings,
                            onDraftSocialReply = viewModel::draftSocialReply,
                            onShowMessage = { msg -> viewModel.showInfoBanner(msg) },
                        )

                        WorkspaceTab.PLAN -> Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Obsidian900)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("Ejo" to 0, "Tasks" to 1, "Mods" to 2).forEach { (label, idx) ->
                                    val selected = planSubTab == idx
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) Sapphire900 else Obsidian850,
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .border(
                                                1.dp,
                                                if (selected) Sapphire400 else MaterialTheme.colorScheme.outlineVariant,
                                                RoundedCornerShape(10.dp),
                                            )
                                            .clickable { planSubTab = idx }
                                            .testTag("plan_subtab_$idx"),
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 10.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) Sapphire400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                            when (planSubTab) {
                                0 -> DailyPlannerTab(
                                    actionsState = dailyActionsState,
                                    prefs = plannerPrefs,
                                    planningInProgress = planningInProgress,
                                    executingActionId = executingActionId,
                                    onSubmitEveningPlan = viewModel::submitEveningPlan,
                                    onUpdateSchedule = viewModel::updatePlannerSchedule,
                                    onTestEveningNotification = viewModel::sendTestEveningNotification,
                                    onRunActionNow = viewModel::runDailyActionNow,
                                    onToggleDone = viewModel::toggleDailyActionDone,
                                    onDeleteAction = viewModel::deleteDailyAction,
                                )
                                1 -> TasksTab(
                                    tasksState = tasksState,
                                    onCycleStatus = viewModel::cycleTaskStatus,
                                    onDeleteTask = viewModel::deleteTask,
                                    onCreateTask = viewModel::createManualTask,
                                    onOpenReports = { showReports = true },
                                    onLaunchMultiTask = viewModel::launchMultiTaskGoal,
                                    onResumeAgentPlan = viewModel::resumeAgentPlan,
                                    renderBackendUrl = appSettings.renderBackendUrl,
                                )
                                else -> ModulesTab(
                                    modulesState = modulesState,
                                    onDeleteModule = viewModel::deleteModule,
                                    onOpenDiagnostics = {
                                        dashboardInitialSection = 0
                                        showOwnerDashboard = true
                                    },
                                    onOpenAiChat = {
                                        showHomeGrid = false
                                        activeTab = WorkspaceTab.CONSOLE
                                    },
                                )
                            }
                        }
                    }
                }
                    if (useRail && musicPlayerState.currentSong != null) {
                        MiniMusicPlayerBar(
                            playerState = musicPlayerState,
                            onOpenMusicTab = {
                                activeTab = WorkspaceTab.STUDIO
                                studioSubTab = 1
                            },
                            onTogglePlayPause = viewModel::toggleMusicPlayPause,
                            onNext = viewModel::playNextSong,
                            onStop = viewModel::stopMusic,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showPhoneMenu,
            enter = slideInHorizontally(tween(260)) { -it } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(180)),
        ) {
            PhoneMenuScreen(
                onClose = { showPhoneMenu = false },
                onSelect = { dest ->
                    showPhoneMenu = false
                    routeDestination(dest)
                },
                customPhotoPath = appSettings.customPhotoPath,
                onLockClick = {
                    showPhoneMenu = false
                    onLockApp()
                },
            )
        }
    }
}
