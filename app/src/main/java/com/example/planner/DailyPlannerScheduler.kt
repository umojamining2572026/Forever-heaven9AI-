package com.example.planner

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.data.DailyAction
import com.example.data.PlannerPreferences
import java.util.Calendar
import java.util.Locale

object DailyPlannerScheduler {

    const val ACTION_EVENING_CHECKIN = "com.example.action.EVENING_CHECKIN"
    const val ACTION_MORNING_KICKOFF = "com.example.action.MORNING_KICKOFF"
    const val ACTION_RUN_DAILY_ACTION = "com.example.action.RUN_DAILY_ACTION"
    const val ACTION_LEARNING_REMINDER = "com.example.action.LEARNING_REMINDER"
    const val ACTION_WEATHER_CHECK = "com.example.action.WEATHER_CHECK"
    const val EXTRA_DAILY_ACTION_ID = "extra_daily_action_id"

    private const val REQ_EVENING = 7101
    private const val REQ_MORNING = 7102
    private const val REQ_LEARNING = 7103
    private const val REQ_WEATHER = 7104

    fun syncDailySchedules(context: Context, prefs: PlannerPreferences) {
        if (prefs.eveningEnabled) {
            scheduleEveningCheckIn(context, prefs.eveningHour, prefs.eveningMinute)
        } else {
            cancelAlarm(context, ACTION_EVENING_CHECKIN, REQ_EVENING)
        }

        if (prefs.morningEnabled) {
            scheduleMorningKickoff(context, prefs.morningHour, prefs.morningMinute)
        } else {
            cancelAlarm(context, ACTION_MORNING_KICKOFF, REQ_MORNING)
        }
    }

    fun scheduleEveningCheckIn(context: Context, hour: Int, minute: Int) {
        val triggerMs = computeNextOccurrenceMs(hour, minute)
        scheduleWakeup(context, ACTION_EVENING_CHECKIN, REQ_EVENING, triggerMs)
    }

    fun scheduleMorningKickoff(context: Context, hour: Int, minute: Int) {
        val triggerMs = computeNextOccurrenceMs(hour, minute)
        scheduleWakeup(context, ACTION_MORNING_KICKOFF, REQ_MORNING, triggerMs)
    }

    fun scheduleLearningReminder(context: Context, hour: Int, minute: Int) {
        val triggerMs = computeNextOccurrenceMs(hour, minute)
        scheduleWakeup(context, ACTION_LEARNING_REMINDER, REQ_LEARNING, triggerMs)
    }

    fun cancelLearningReminder(context: Context) {
        cancelAlarm(context, ACTION_LEARNING_REMINDER, REQ_LEARNING)
    }

    fun scheduleWeatherCheck(context: Context, intervalHours: Long = 3L) {
        val triggerMs = System.currentTimeMillis() + intervalHours.coerceIn(1L, 12L) * 60L * 60L * 1000L
        scheduleWakeup(context, ACTION_WEATHER_CHECK, REQ_WEATHER, triggerMs)
    }

    fun cancelWeatherCheck(context: Context) {
        cancelAlarm(context, ACTION_WEATHER_CHECK, REQ_WEATHER)
    }

    fun scheduleAction(context: Context, action: DailyAction) {
        val now = System.currentTimeMillis()
        if (action.scheduledForMs <= now + 5_000L) return
        val reqCode = requestCodeForAction(action.id)
        val intent = Intent(context, DailyPlannerReceiver::class.java).apply {
            this.action = ACTION_RUN_DAILY_ACTION
            putExtra(EXTRA_DAILY_ACTION_ID, action.id)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, action.scheduledForMs, pi)
        }
    }

    fun cancelAction(context: Context, actionId: String) {
        val reqCode = requestCodeForAction(actionId)
        val intent = Intent(context, DailyPlannerReceiver::class.java).apply {
            this.action = ACTION_RUN_DAILY_ACTION
            putExtra(EXTRA_DAILY_ACTION_ID, actionId)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    private fun scheduleWakeup(
        context: Context,
        intentAction: String,
        requestCode: Int,
        triggerAtMs: Long,
    ) {
        val intent = Intent(context, DailyPlannerReceiver::class.java).apply {
            action = intentAction
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        }
    }

    private fun cancelAlarm(context: Context, intentAction: String, requestCode: Int) {
        val intent = Intent(context, DailyPlannerReceiver::class.java).apply {
            action = intentAction
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    private fun requestCodeForAction(actionId: String): Int =
        12_000 + (actionId.hashCode() and 0x7FFF)

    fun computeNextOccurrenceMs(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (target.timeInMillis <= now.timeInMillis + 15_000L) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        return target.timeInMillis
    }

    fun computeTomorrowAtMs(timeHHmm: String): Long {
        val (hour, minute) = parseTime(timeHHmm)
        return Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun todayBoundsMs(): Pair<Long, Long> {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val end = (start.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 1)
        }
        return start.timeInMillis to end.timeInMillis
    }

    fun formatTime(hour: Int, minute: Int): String =
        String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    fun parseTime(raw: String): Pair<Int, Int> {
        val parts = raw.trim().split(":")
        val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 8
        val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return h to m
    }
}
