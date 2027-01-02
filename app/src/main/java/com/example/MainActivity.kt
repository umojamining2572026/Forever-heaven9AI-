package com.example

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.ForeverHeavenAgent
import com.example.ai.RenderBackendClient
import com.example.data.NetworkMonitor
import com.example.data.PlannerPreferencesStore
import com.example.data.WorkspaceRepository
import com.example.data.local.LocalWorkspaceDatabase
import com.example.planner.DailyPlannerNotifications
import com.example.planner.DailyPlannerScheduler
import com.example.ui.WorkspaceViewModel
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.MainWorkspaceScreen
import com.example.ui.theme.DolphinLockTheme
import com.example.ui.theme.ForeverHeavenTheme

import android.view.KeyEvent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettingsStore
import com.example.diagnostics.PerformanceMonitor
import com.example.learn.LearningStore
import com.example.overlay.DolphinAlwaysOnHelper
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var openPlannerRequested by mutableStateOf(false)
    private var openLearnRequested by mutableStateOf(false)
    private var openLocationTrackerRequested by mutableStateOf(false)
    private var openSocialRequested by mutableStateOf(false)
    private var sideButtonPressCount by mutableIntStateOf(0)
    private var recorderSideButtonActive = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { /* Permissions state is automatically checked when the map overlay or Settings screen refreshes */ }

    private var lastEnsureRunningMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        PerformanceMonitor.markAppCreateStart()
        installCrashRecorder()
        super.onCreate(savedInstanceState)

        // STEP 1: Ensure notification channels & daily check-in + learning practice schedules are registered.
        runCatching { DailyPlannerNotifications.ensureChannels(this) }
        runCatching { DailyPlannerScheduler.syncDailySchedules(this, PlannerPreferencesStore(this).current()) }
        runCatching {
            val learnReminder = LearningStore(this).current().reminder
            if (learnReminder.enabled) {
                DailyPlannerScheduler.scheduleLearningReminder(this, learnReminder.hour, learnReminder.minute)
            }
        }
        runCatching {
            if (com.example.nature.WeatherForecastClient.isAlertsEnabled(this)) {
                DailyPlannerScheduler.scheduleWeatherCheck(this, intervalHours = 3L)
            }
        }
        ensureOverlayRunningThrottled()
        openPlannerRequested = intent?.getBooleanExtra(DailyPlannerNotifications.EXTRA_OPEN_PLANNER, false) == true
        openLearnRequested = intent?.getBooleanExtra(DailyPlannerNotifications.EXTRA_OPEN_LEARN, false) == true ||
            intent?.getBooleanExtra(DailyPlannerNotifications.EXTRA_OPEN_WEATHER, false) == true
        openLocationTrackerRequested = intent?.getBooleanExtra(EXTRA_OPEN_LOCATION_TRACKER, false) == true
        openSocialRequested = intent?.getBooleanExtra(EXTRA_OPEN_SOCIAL, false) == true
        handleLocationPermissionIntent(intent)

        // STEP 3: Enable edge-to-edge rendering.
        enableEdgeToEdge()

        // STEP 4: Render PIN-gated Compose root.
        setContent {
            ForeverHeavenTheme {
                val appSettingsStore = remember { AppSettingsStore(applicationContext) }
                AppContent(
                    appSettingsStore = appSettingsStore,
                    openPlannerOnLaunch = openPlannerRequested,
                    onPlannerLaunchHandled = { openPlannerRequested = false },
                    openLearnOnLaunch = openLearnRequested,
                    onLearnLaunchHandled = { openLearnRequested = false },
                    openLocationTrackerOnLaunch = openLocationTrackerRequested,
                    onLocationTrackerLaunchHandled = { openLocationTrackerRequested = false },
                    openSocialOnLaunch = openSocialRequested,
                    onSocialLaunchHandled = { openSocialRequested = false },
                    sideButtonPressCount = sideButtonPressCount,
                    onRecorderSideButtonActive = { active -> recorderSideButtonActive = active },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ensureOverlayRunningThrottled()
    }

    private fun ensureOverlayRunningThrottled() {
        val now = System.currentTimeMillis()
        if (now - lastEnsureRunningMs < 30_000L) return
        lastEnsureRunningMs = now
        runCatching { DolphinAlwaysOnHelper.ensureRunning(this) }
        runCatching {
            if (!com.example.overlay.DolphinNotificationListener.isConnected()) {
                com.example.overlay.DolphinNotificationListener.requestListenerRebind(this)
            }
        }
    }

    private fun installCrashRecorder() {
        if (crashRecorderInstalled) return
        crashRecorderInstalled = true
        val appCtx = applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val msg = "${thread.name}: ${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}"
                PerformanceMonitor.recordModuleIssue(appCtx, "Crash", msg)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        const val EXTRA_OPEN_LOCATION_TRACKER = "extra_open_location_tracker"
        const val EXTRA_OPEN_SOCIAL = "extra_open_social"

        @Volatile
        private var crashRecorderInstalled = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(DailyPlannerNotifications.EXTRA_OPEN_PLANNER, false)) {
            openPlannerRequested = true
        }
        if (intent.getBooleanExtra(DailyPlannerNotifications.EXTRA_OPEN_LEARN, false) ||
            intent.getBooleanExtra(DailyPlannerNotifications.EXTRA_OPEN_WEATHER, false)
        ) {
            openLearnRequested = true
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_LOCATION_TRACKER, false)) {
            openLocationTrackerRequested = true
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_SOCIAL, false)) {
            openSocialRequested = true
        }
        handleLocationPermissionIntent(intent)
    }

    private fun handleLocationPermissionIntent(intent: Intent?) {
        if (intent?.action == com.example.overlay.WhatsAppCallLocationHelper.ACTION_REQUEST_LOCATION_PERMISSION) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                ),
            )
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (
            recorderSideButtonActive &&
            event?.repeatCount == 0 &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            sideButtonPressCount += 1
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
private fun AppContent(
    appSettingsStore: AppSettingsStore,
    openPlannerOnLaunch: Boolean,
    onPlannerLaunchHandled: () -> Unit,
    openLearnOnLaunch: Boolean,
    onLearnLaunchHandled: () -> Unit,
    openLocationTrackerOnLaunch: Boolean,
    onLocationTrackerLaunchHandled: () -> Unit,
    openSocialOnLaunch: Boolean,
    onSocialLaunchHandled: () -> Unit,
    sideButtonPressCount: Int,
    onRecorderSideButtonActive: (Boolean) -> Unit,
) {
    var isUnlocked by rememberSaveable { mutableStateOf(false) }
    var requireCheckInChallenge by rememberSaveable { mutableStateOf(false) }
    val appSettings by appSettingsStore.settings.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(Unit) {
        PerformanceMonitor.markFirstFrameReady(ctx)
    }

    LaunchedEffect(isUnlocked) {
        if (!isUnlocked) {
            onRecorderSideButtonActive(false)
            return@LaunchedEffect
        }
        val unlockedAtMs = System.currentTimeMillis()
        while (isUnlocked) {
            delay(15_000L)
            if (
                IntruderGuardStore.isAutoLock5MinEnabled(ctx) &&
                System.currentTimeMillis() - unlockedAtMs >= 5L * 60L * 1000L
            ) {
                onRecorderSideButtonActive(false)
                requireCheckInChallenge = true
                isUnlocked = false
                break
            }
        }
    }

    if (!isUnlocked) {
        DolphinLockTheme {
            AuthScreen(
                customPhotoPath = appSettings.customPhotoPath,
                startWithCheckInChallenge = requireCheckInChallenge,
                onUnlocked = {
                    requireCheckInChallenge = false
                    isUnlocked = true
                },
            )
        }
    } else {
        val viewModel: WorkspaceViewModel = viewModel(
            factory = viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY]) {
                        "APPLICATION_KEY missing from CreationExtras"
                    }
                    val db = LocalWorkspaceDatabase.getInstance(app)
                    val repository = WorkspaceRepository(dao = db.dao())
                    val backendClient = RenderBackendClient(settingsStore = appSettingsStore)
                    val agent = ForeverHeavenAgent(repository = repository, backendClient = backendClient, context = app)
                    val networkMonitor = NetworkMonitor(context = app)
                    val prefsStore = PlannerPreferencesStore(context = app)
                    WorkspaceViewModel(
                        appContext = app,
                        repository = repository,
                        agent = agent,
                        backendClient = backendClient,
                        networkMonitor = networkMonitor,
                        prefsStore = prefsStore,
                        appSettingsStore = appSettingsStore,
                    )
                }
            }
        )
        MainWorkspaceScreen(
            viewModel = viewModel,
            onLockApp = {
                onRecorderSideButtonActive(false)
                isUnlocked = false
            },
            openPlannerOnLaunch = openPlannerOnLaunch,
            onPlannerLaunchHandled = onPlannerLaunchHandled,
            openLearnOnLaunch = openLearnOnLaunch,
            onLearnLaunchHandled = onLearnLaunchHandled,
            openLocationTrackerOnLaunch = openLocationTrackerOnLaunch,
            onLocationTrackerLaunchHandled = onLocationTrackerLaunchHandled,
            openSocialOnLaunch = openSocialOnLaunch,
            onSocialLaunchHandled = onSocialLaunchHandled,
            sideButtonPressCount = sideButtonPressCount,
            onRecorderSideButtonActive = onRecorderSideButtonActive,
        )
    }
}
