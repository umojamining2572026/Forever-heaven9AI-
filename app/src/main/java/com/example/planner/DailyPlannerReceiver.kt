package com.example.planner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.AppSettingsStore
import com.example.data.DailyActionStatus
import com.example.data.DailyActionType
import com.example.data.PlannerPreferencesStore
import com.example.data.WorkspaceRepository
import com.example.data.local.LocalWorkspaceDatabase
import com.example.learn.LearningStore
import com.example.nature.WeatherForecastClient
import com.example.overlay.DolphinPermissionsHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DailyPlannerReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val prefsStore = PlannerPreferencesStore(appContext)
        val prefs = prefsStore.current()

        when (intent.action) {
            DailyPlannerScheduler.ACTION_EVENING_CHECKIN -> {
                DailyPlannerNotifications.showEveningCheckIn(appContext)
                if (prefs.eveningEnabled) {
                    DailyPlannerScheduler.scheduleEveningCheckIn(
                        appContext,
                        prefs.eveningHour,
                        prefs.eveningMinute,
                    )
                }
            }

            DailyPlannerScheduler.ACTION_MORNING_KICKOFF -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repo = WorkspaceRepository(LocalWorkspaceDatabase.getInstance(appContext).dao())
                        val (startMs, endMs) = DailyPlannerScheduler.todayBoundsMs()
                        val todayActions = repo.listDailyActionsInRange(startMs, endMs)
                        val aiCount = todayActions.count {
                            DailyActionType.fromWire(it.actionType) == DailyActionType.AI_TASK
                        }
                        DailyPlannerNotifications.showMorningKickoff(
                            context = appContext,
                            totalCount = todayActions.size,
                            aiCount = aiCount,
                        )
                        todayActions
                            .filter { DailyActionStatus.fromWire(it.status) == DailyActionStatus.SCHEDULED }
                            .forEach { DailyPlannerScheduler.scheduleAction(appContext, it) }
                        if (prefs.morningEnabled) {
                            DailyPlannerScheduler.scheduleMorningKickoff(
                                appContext,
                                prefs.morningHour,
                                prefs.morningMinute,
                            )
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            DailyPlannerScheduler.ACTION_RUN_DAILY_ACTION -> {
                val actionId = intent.getStringExtra(DailyPlannerScheduler.EXTRA_DAILY_ACTION_ID) ?: return
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repo = WorkspaceRepository(LocalWorkspaceDatabase.getInstance(appContext).dao())
                        val action = repo.getDailyAction(actionId) ?: return@launch
                        val currentStatus = DailyActionStatus.fromWire(action.status)
                        if (currentStatus == DailyActionStatus.COMPLETED) return@launch

                        repo.updateDailyActionStatus(action.id, DailyActionStatus.READY)
                        DailyPlannerNotifications.showActionReady(
                            appContext,
                            action.copy(status = DailyActionStatus.READY.wireValue),
                        )
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            DailyPlannerScheduler.ACTION_LEARNING_REMINDER -> {
                val learningState = LearningStore(appContext).current()
                val activeCourse = learningState.courses.firstOrNull { it.id == learningState.activeCourseId }
                    ?: learningState.courses.firstOrNull()
                val subjectTitle = activeCourse?.topic.orEmpty()
                DailyPlannerNotifications.showLearningReminder(
                    context = appContext,
                    subjectTitle = subjectTitle,
                    streakDays = learningState.streakDays,
                )
                val settings = AppSettingsStore(appContext).current()
                if (settings.proactiveOverlayEnabled && DolphinPermissionsHelper.canDrawOverlays(appContext)) {
                    val overlayMsg = if (subjectTitle.isNotBlank()) {
                        "Igihe ca Practice Delphine! Uyu munsi twige kandi dukore practice ya \"$subjectTitle\" (imisi ikurikirana: ${learningState.streakDays})."
                    } else {
                        "Igihe co kwiga Delphine! Fungura Dolphin AI → Kwiga utangure icirwa na practice y'uno munsi."
                    }
                    DolphinPermissionsHelper.showProactivePopup(appContext, overlayMsg)
                }
                if (learningState.reminder.enabled) {
                    DailyPlannerScheduler.scheduleLearningReminder(
                        appContext,
                        learningState.reminder.hour,
                        learningState.reminder.minute,
                    )
                }
            }

            DailyPlannerScheduler.ACTION_WEATHER_CHECK -> {
                if (!WeatherForecastClient.isAlertsEnabled(appContext)) return
                val currentHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                // Restrict news/weather notifications to morning only (mu gatondo gusa: 5 AM to 11 AM)
                if (currentHour !in 5..11) {
                    if (WeatherForecastClient.isAlertsEnabled(appContext)) {
                        DailyPlannerScheduler.scheduleWeatherCheck(appContext, intervalHours = 3L)
                    }
                    return
                }
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val res = WeatherForecastClient.refreshSavedOrGps(appContext, preferGps = true).getOrNull()
                        if (res != null) {
                            val (latest, previous) = res
                            val alert = WeatherForecastClient.detectWeatherChangeAlert(latest, previous)
                            if (alert != null && WeatherForecastClient.shouldSendAlert(appContext, alert.signature)) {
                                WeatherForecastClient.markAlertSent(appContext, alert.signature)
                                DailyPlannerNotifications.showWeatherAlertNotification(
                                    context = appContext,
                                    title = alert.title,
                                    body = alert.body,
                                )
                                val settings = AppSettingsStore(appContext).current()
                                if (alert.isUrgentRainOrStorm && settings.proactiveOverlayEnabled && DolphinPermissionsHelper.canDrawOverlays(appContext)) {
                                    DolphinPermissionsHelper.showProactivePopup(appContext, "${alert.title}\n${alert.body}")
                                }
                            }
                        }
                    } finally {
                        if (WeatherForecastClient.isAlertsEnabled(appContext)) {
                            DailyPlannerScheduler.scheduleWeatherCheck(appContext, intervalHours = 3L)
                        }
                        pendingResult.finish()
                    }
                }
            }

            Intent.ACTION_BOOT_COMPLETED -> {
                DailyPlannerScheduler.syncDailySchedules(appContext, prefs)
                if (WeatherForecastClient.isAlertsEnabled(appContext)) {
                    DailyPlannerScheduler.scheduleWeatherCheck(appContext, intervalHours = 3L)
                }
                val learnPrefs = LearningStore(appContext).current().reminder
                if (learnPrefs.enabled) {
                    DailyPlannerScheduler.scheduleLearningReminder(appContext, learnPrefs.hour, learnPrefs.minute)
                }
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repo = WorkspaceRepository(LocalWorkspaceDatabase.getInstance(appContext).dao())
                        val now = System.currentTimeMillis()
                        val futureEnd = now + 14L * 24L * 60L * 60L * 1000L
                        val upcoming = repo.listDailyActionsInRange(now, futureEnd)
                        upcoming
                            .filter { DailyActionStatus.fromWire(it.status) == DailyActionStatus.SCHEDULED }
                            .forEach { DailyPlannerScheduler.scheduleAction(appContext, it) }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
