package com.example.planner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.DailyActionStatus
import com.example.data.DailyActionType
import com.example.data.PlannerPreferencesStore
import com.example.data.WorkspaceRepository
import com.example.data.local.LocalWorkspaceDatabase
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

            Intent.ACTION_BOOT_COMPLETED -> {
                DailyPlannerScheduler.syncDailySchedules(appContext, prefs)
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
