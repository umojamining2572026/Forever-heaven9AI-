package com.example.overlay

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.util.Log
import com.example.auth.IntruderGuardStore
import com.example.data.AppSettingsStore

/**
 * Keeps Dolphin AI alive 24/7 across device reboots, app updates, Doze windows,
 * and unexpected OEM RAM-manager kills without requiring the user to open the app.
 */
class DolphinBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val allowed = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == ACTION_QUICKBOOT_POWERON ||
            action == DolphinAlwaysOnHelper.ACTION_WATCHDOG_TICK
        if (!allowed) return

        Log.i(TAG, "Received $action — checking Dolphin 24/7 watchdog")
        DolphinAlwaysOnHelper.ensureRunning(context)
    }

    companion object {
        private const val TAG = "DolphinBootReceiver"
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }
}

object DolphinAlwaysOnHelper {
    private const val TAG = "DolphinAlwaysOnHelper"
    const val ACTION_WATCHDOG_TICK = "com.example.overlay.ACTION_WATCHDOG_TICK"
    private const val WATCHDOG_REQUEST_CODE = 8190
    private const val DEFAULT_WATCHDOG_INTERVAL_MS = 10L * 60L * 1000L // 10 minutes
    private const val PREFS_NAME = "dolphin_keep_alive_prefs"
    private const val KEY_LAST_HEARTBEAT_MS = "last_heartbeat_ms"

    fun markAlive(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_HEARTBEAT_MS, System.currentTimeMillis())
            .apply()
    }

    fun lastHeartbeatMs(context: Context): Long =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_HEARTBEAT_MS, 0L)

    fun scheduleWatchdog(
        context: Context,
        delayMs: Long = DEFAULT_WATCHDOG_INTERVAL_MS,
    ) {
        val appContext = context.applicationContext
        if (IntruderGuardStore.isEmergencyStopActive(appContext)) {
            cancelWatchdog(appContext)
            return
        }
        val settings = AppSettingsStore(appContext).current()
        if (!settings.proactiveOverlayEnabled && !settings.autoReplyWhileAwayEnabled) {
            cancelWatchdog(appContext)
            return
        }

        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        val pi = watchdogPendingIntent(appContext)
        val triggerAt = System.currentTimeMillis() + delayMs.coerceAtLeast(3_000L)
        runCatching {
            am.cancel(pi)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }.onFailure { err ->
            Log.w(TAG, "Failed to schedule keep-alive watchdog", err)
        }
    }

    fun cancelWatchdog(context: Context) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            am.cancel(watchdogPendingIntent(appContext))
        }
    }

    fun ensureRunning(context: Context) {
        val appContext = context.applicationContext
        if (IntruderGuardStore.isEmergencyStopActive(appContext)) {
            cancelWatchdog(appContext)
            return
        }
        val settings = AppSettingsStore(appContext).current()
        if (!settings.proactiveOverlayEnabled && !settings.autoReplyWhileAwayEnabled) {
            cancelWatchdog(appContext)
            return
        }

        markAlive(appContext)
        scheduleWatchdog(appContext, DEFAULT_WATCHDOG_INTERVAL_MS)

        if (
            DolphinPermissionsHelper.isNotificationListenerEnabled(appContext) &&
            !DolphinNotificationStore.listenerConnected.value
        ) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(appContext, DolphinNotificationListener::class.java)
                )
            }.onFailure { err ->
                Log.w(TAG, "NotificationListener rebind request skipped", err)
            }
        }

        val started = DolphinPermissionsHelper.startAlwaysOnService(appContext)
        if (!started) {
            // Retry sooner if Android temporarily blocked background foreground-service start
            Log.w(TAG, "Foreground service start deferred — retrying watchdog soon")
            scheduleWatchdog(appContext, 60_000L)
        }
    }

    private fun watchdogPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, DolphinBootReceiver::class.java).apply {
            action = ACTION_WATCHDOG_TICK
        }
        return PendingIntent.getBroadcast(
            context,
            WATCHDOG_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
