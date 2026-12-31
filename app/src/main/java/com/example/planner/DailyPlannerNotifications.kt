package com.example.planner

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.DailyAction
import com.example.data.DailyActionType

object DailyPlannerNotifications {

    const val CHANNEL_EVENING = "fh8_evening_checkin"
    const val CHANNEL_DAILY_ACTIONS = "fh8_daily_actions"
    const val CHANNEL_LEARNING = "dolphin_learning_reminders"
    const val CHANNEL_WEATHER = "dolphin_weather_alerts"

    const val EXTRA_OPEN_PLANNER = "fh8_open_planner"
    const val EXTRA_OPEN_LEARN = "dolphin_open_learn"
    const val EXTRA_OPEN_WEATHER = "dolphin_open_weather"
    const val EXTRA_PLANNER_MODE = "fh8_planner_mode"
    const val MODE_EVENING = "evening"
    const val MODE_TODAY = "today"

    private const val NOTIF_ID_EVENING = 8001
    private const val NOTIF_ID_MORNING = 8002
    private const val NOTIF_ID_LEARNING = 8003
    private const val NOTIF_ID_WEATHER = 8004

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val eveningChannel = NotificationChannel(
            CHANNEL_EVENING,
            "Evening Planning Check-In",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Asks every evening what Dolphin AI should prepare for tomorrow."
        }

        val actionsChannel = NotificationChannel(
            CHANNEL_DAILY_ACTIONS,
            "Daily Scheduled Actions",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Morning kickoff and scheduled reminders for your planned phone tasks."
        }

        val learningChannel = NotificationChannel(
            CHANNEL_LEARNING,
            "Daily Learning & Practice",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Reminds you every day to study and run your live AI practice session."
        }

        val weatherChannel = NotificationChannel(
            CHANNEL_WEATHER,
            "Ikirere n'Imvura (Weather Alerts)",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts you before rain, storms, or major weather changes."
        }

        manager.createNotificationChannel(eveningChannel)
        manager.createNotificationChannel(actionsChannel)
        manager.createNotificationChannel(learningChannel)
        manager.createNotificationChannel(weatherChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    private fun openPlannerPendingIntent(context: Context, mode: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_PLANNER, true)
            putExtra(EXTRA_PLANNER_MODE, mode)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openLearnPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_LEARN, true)
        }
        return PendingIntent.getActivity(
            context,
            NOTIF_ID_LEARNING,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun showEveningCheckIn(context: Context) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val contentIntent = openPlannerPendingIntent(context, MODE_EVENING, NOTIF_ID_EVENING)
        val notification = NotificationCompat.Builder(context, CHANNEL_EVENING)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("Ejo nzokora iki kuri terefone yawe?")
            .setContentText("Fyonda hano ubwire Dolphin AI ibikorwa vy'ejo igutegurire vyose.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Ni umugoroba mwiza! Mbwira ibikorwa wifuza ko ejo ntegura canke nkwibutse kuri terefone yawe."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        notifySafely(context, NOTIF_ID_EVENING, notification)
    }

    fun showMorningKickoff(context: Context, totalCount: Int, aiCount: Int) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val body = if (totalCount > 0) {
            "Ufise ibikorwa $totalCount vy'uno munsi ($aiCount vya AI). Fyonda ubikurikirane."
        } else {
            "Ntacyo wateguye ejo. Fyonda wongere ibikorwa vy'uno munsi muri Dolphin AI."
        }
        val contentIntent = openPlannerPendingIntent(context, MODE_TODAY, NOTIF_ID_MORNING)
        val notification = NotificationCompat.Builder(context, CHANNEL_DAILY_ACTIONS)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("Bwakeye! Ibikorwa vy'uno munsi biratanguye")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        notifySafely(context, NOTIF_ID_MORNING, notification)
    }

    fun showLearningReminder(
        context: Context,
        subjectTitle: String,
        streakDays: Int,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val title = if (subjectTitle.isNotBlank()) {
            "Igihe ca Practice: $subjectTitle"
        } else {
            "Igihe co kwiga no gukora Practice!"
        }
        val body = if (streakDays > 0) {
            "Imisi ikurikirana: $streakDays! Fyonda hano Dolphin AI igukoreshe practice y'uno munsi."
        } else {
            "Fyonda hano utangure isomo na practice y'uno munsi na Dolphin AI — mwarimu wawe wa buri musi."
        }
        val contentIntent = openLearnPendingIntent(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_LEARNING)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .addAction(0, "Kora Practice", contentIntent)
            .build()

        notifySafely(context, NOTIF_ID_LEARNING, notification)
    }

    fun showWeatherAlertNotification(
        context: Context,
        title: String,
        body: String,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_WEATHER, true)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            NOTIF_ID_WEATHER,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_WEATHER)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .addAction(0, "Reba Ikirere", contentIntent)
            .build()

        notifySafely(context, NOTIF_ID_WEATHER, notification)
    }

    fun showActionReady(context: Context, action: DailyAction) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val notifId = 9000 + (action.id.hashCode() and 0x0FFF)
        val contentIntent = openPlannerPendingIntent(context, MODE_TODAY, notifId)
        val bodyText = action.aiResult.ifBlank { action.details }.ifBlank {
            "Igihe ca ${action.scheduledTime} cigeze."
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_DAILY_ACTIONS)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("${action.scheduledTime} · ${action.title}")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)

        val directIntent = PhoneActionLauncher.buildIntent(action)
        if (directIntent != null) {
            val actionPi = PendingIntent.getActivity(
                context,
                notifId + 10000,
                directIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                0,
                PhoneActionLauncher.actionButtonLabel(action.actionType),
                actionPi,
            )
        } else if (DailyActionType.fromWire(action.actionType) == DailyActionType.AI_TASK) {
            builder.addAction(0, "Reba muri App", contentIntent)
        }

        notifySafely(context, notifId, builder.build())
    }

    private fun notifySafely(context: Context, id: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently by the user.
        }
    }
}
