package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.ai.GeneratedImageAspect
import com.example.ui.WorkspaceViewModel
import java.io.File
import com.example.ui.theme.Amber400
import com.example.ui.theme.Amber900
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald900
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Sapphire400
import com.example.ui.theme.Sapphire900

enum class WorkspaceTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    CONSOLE(R.string.tab_console, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_console"),
    STUDIO(R.string.tab_studio, Icons.Rounded.Movie, Icons.Outlined.Movie, "nav_studio"),
    PLAN(R.string.tab_plan, Icons.Rounded.Bedtime, Icons.Outlined.Bedtime, "nav_plan"),
    MODULES(R.string.tab_modules, Icons.Rounded.Code, Icons.Outlined.Code, "nav_modules"),
    CONTACTS(R.string.tab_contacts, Icons.Rounded.People, Icons.Outlined.People, "nav_contacts"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainWorkspaceScreen(
    viewModel: WorkspaceViewModel,
    onLockApp: () -> Unit,
    openPlannerOnLaunch: Boolean = false,
    onPlannerLaunchHandled: () -> Unit = {},
    sideButtonPressCount: Int = 0,
    onRecorderSideButtonActive: (Boolean) -> Unit = {},
) {

    var activeTab by rememberSaveable {
        mutableStateOf(if (openPlannerOnLaunch) WorkspaceTab.PLAN else WorkspaceTab.CONSOLE)
    }
    var studioSubTab by rememberSaveable { mutableStateOf(0) } // 0 = Filme MP4, 1 = Recorder & Permissions
    var planSubTab by rememberSaveable { mutableStateOf(0) } // 0 = Evening Plan, 1 = Tasks
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(activeTab, studioSubTab, showSettings) {
        if (showSettings || activeTab != WorkspaceTab.STUDIO || studioSubTab != 1) {
            onRecorderSideButtonActive(false)
        }
    }

    LaunchedEffect(openPlannerOnLaunch) {
        if (openPlannerOnLaunch) {
            activeTab = WorkspaceTab.PLAN
            planSubTab = 0
            onPlannerLaunchHandled()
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
    val imageGenerating by viewModel.imageGenerating.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val backendTestStatus by viewModel.backendTestStatus.collectAsStateWithLifecycle()
    val backendTesting by viewModel.backendTesting.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()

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

    val topBarLogoModel: Any = if (appSettings.customPhotoPath.isNotBlank() && File(appSettings.customPhotoPath).exists()) {
        File(appSettings.customPhotoPath)
    } else {
        R.drawable.ic_fh_custom_cover
    }

    val iconPreviewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.ic_fh_custom_cover)
    } else null

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Obsidian950)) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = Obsidian950,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Obsidian900,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AsyncImage(
                                model = topBarLogoModel,
                                contentDescription = stringResource(R.string.app_name),
                                placeholder = iconPreviewPainter,
                                error = iconPreviewPainter,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, Sapphire400.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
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
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = if (isOnline) {
                                            stringResource(R.string.status_online)
                                        } else {
                                            stringResource(R.string.status_offline)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isOnline) Emerald400 else Amber400,
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        Surface(
                            shape = CircleShape,
                            color = if (isOnline) Emerald900 else Amber900,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .size(10.dp),
                        ) {}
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
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = Obsidian900,
                        tonalElevation = 0.dp,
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
                                    selectedIconColor = Sapphire400,
                                    selectedTextColor = Sapphire400,
                                    indicatorColor = Sapphire900,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(tab.testTag),
                            )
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
                                    selectedIconColor = Sapphire400,
                                    selectedTextColor = Sapphire400,
                                    indicatorColor = Sapphire900,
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

                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = {
                        fadeIn(tween(animDurationMs)) togetherWith fadeOut(tween(animDurationMs))
                    },
                    label = "workspaceTabTransition",
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { currentTab ->
                    when (currentTab) {
                        WorkspaceTab.CONSOLE -> ConsoleTab(
                            conversationsState = conversationsState,
                            activeConversationId = activeConversationId,
                            messagesState = activeMessagesState,
                            selectedModel = selectedModel,
                            isOnline = isOnline,
                            agentThinking = agentThinking,
                            imageGenerating = imageGenerating,
                            ttsSpeechRate = appSettings.ttsSpeechRate,
                            defaultImageAspect = defaultAspect,
                            onSelectModel = viewModel::selectModel,
                            onSelectConversation = viewModel::selectConversation,
                            onNewSession = viewModel::createNewSession,
                            onDeleteConversation = viewModel::deleteConversation,
                            onSendPrompt = viewModel::sendAiPrompt,
                            onGenerateImage = viewModel::generateChatImage,
                            onSaveImageToGallery = viewModel::saveGeneratedImageToGallery,
                        )

                        WorkspaceTab.STUDIO -> Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Obsidian900)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf("Filme MP4" to 0, "Recorder & Perms" to 1).forEach { (label, idx) ->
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
                                            )
                                        }
                                    }
                                }
                            }
                            if (studioSubTab == 0) {
                                StoryStudioTab(
                                    projectsState = storyProjectsState,
                                    pipelineState = studioPipeline,
                                    onCreateFilm = viewModel::createStoryFilm,
                                    onAttachPhotosAndRender = viewModel::attachGalleryPhotosAndRender,
                                    onRenderProjectMp4 = viewModel::renderExistingProjectMp4,
                                    onUpdateStats = viewModel::updateStorySocialStats,
                                    onDeleteProject = viewModel::deleteStoryProject,
                                    onClearError = viewModel::clearStudioError,
                                )
                            } else {
                                RecorderTab(
                                    audioBitrateKbps = appSettings.audioBitrateKbps,
                                    sideButtonPressCount = sideButtonPressCount,
                                    onSideButtonEnabledChange = onRecorderSideButtonActive,
                                )
                            }
                        }

                        WorkspaceTab.PLAN -> Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Obsidian900)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf("Ejo (Plan)" to 0, "Tasks" to 1).forEach { (label, idx) ->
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
                                            )
                                        }
                                    }
                                }
                            }
                            if (planSubTab == 0) {
                                DailyPlannerTab(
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
                            } else {
                                TasksTab(
                                    tasksState = tasksState,
                                    onCycleStatus = viewModel::cycleTaskStatus,
                                    onDeleteTask = viewModel::deleteTask,
                                    onCreateTask = viewModel::createManualTask,
                                )
                            }
                        }

                        WorkspaceTab.MODULES -> ModulesTab(
                            modulesState = modulesState,
                            onDeleteModule = viewModel::deleteModule,
                        )

                        WorkspaceTab.CONTACTS -> ContactsTab(
                            currentUserId = viewModel.currentUserId,
                            userProfileState = userProfileState,
                            directChatsState = directChatsState,
                            activeChatId = activeDirectChatId,
                            activeDirectMessagesState = activeDirectMessagesState,
                            contactSearchState = contactSearchState,
                            phoneSaving = phoneSaving,
                            onRegisterMyPhone = viewModel::registerMyPhone,
                            onAddOrOpenContact = viewModel::searchOrAddContact,
                            onSelectChat = viewModel::selectDirectChat,
                            onSendDirectMessage = viewModel::sendDirectMessage,
                        )
                    }
                }
            }
        }
    }
}
