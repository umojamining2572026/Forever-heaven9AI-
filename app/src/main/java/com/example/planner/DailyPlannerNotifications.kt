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

    const val EXTRA_OPEN_PLANNER = "fh8_open_planner"
    const val EXTRA_PLANNER_MODE = "fh8_planner_mode"
    const val MODE_EVENING = "evening"
    const val MODE_TODAY = "today"

    private const val NOTIF_ID_EVENING = 8001
    private const val NOTIF_ID_MORNING = 8002

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val eveningChannel = NotificationChannel(
            CHANNEL_EVENING,
            "Evening Planning Check-In",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Asks every evening what Forever Heaven 8 AI should prepare for tomorrow."
        }

        val actionsChannel = NotificationChannel(
            CHANNEL_DAILY_ACTIONS,
            "Daily Scheduled Actions",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Morning kickoff and scheduled reminders for your planned phone tasks."
        }

        manager.createNotificationChannel(eveningChannel)
        manager.createNotificationChannel(actionsChannel)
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

    fun showEveningCheckIn(context: Context) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val contentIntent = openPlannerPendingIntent(context, MODE_EVENING, NOTIF_ID_EVENING)
        val notification = NotificationCompat.Builder(context, CHANNEL_EVENING)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle("Ejo nzokora iki kuri terefone yawe?")
            .setContentText("Fyonda hano ubwire Forever Heaven 8 AI ibikorwa vy'ejo igutegurire vyose.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "Ni umugoroba mwiza! Mbwira ibikorwa wifuza ko ejo ntegura canke nkwibutse kuri terefone yawe."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_EVENING, notification)
        }
    }

    fun showMorningKickoff(context: Context, totalCount: Int, aiCount: Int) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val body = if (totalCount > 0) {
            "Ufise ibikorwa $totalCount vy'uno munsi ($aiCount vya AI). Fyonda ubikurikirane."
        } else {
            "Ntacyo wateguye ejo. Fyonda wongere ibikorwa vy'uno munsi muri Forever Heaven 8 AI."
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

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_MORNING, notification)
        }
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

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }
}
