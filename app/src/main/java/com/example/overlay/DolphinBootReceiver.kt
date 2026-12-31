package com.example.overlay

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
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
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED &&
            DolphinPermissionsHelper.isNotificationListenerEnabled(context)
        ) {
            val appCtx = context.applicationContext
            val pending = goAsync()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching {
                    if (!DolphinNotificationListener.isConnected()) {
                        DolphinNotificationListener.requestListenerRebind(appCtx)
                    }
                }.also {
                    pending.finish()
                }
            }, 3_000L)
        } else if (action == Intent.ACTION_BOOT_COMPLETED || action == ACTION_QUICKBOOT_POWERON) {
            val appCtx = context.applicationContext
            val pending = goAsync()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching {
                    DolphinPermissionsHelper.triggerWakeSocialCheck(appCtx, reason = "boot")
                }.also {
                    pending.finish()
                }
            }, 6_000L)
        }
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
    private const val KEEP_ALIVE_JOB_ID = 8191
    private const val DEFAULT_WATCHDOG_INTERVAL_MS = 10L * 60L * 1000L // 10 minutes
    private const val KEEP_ALIVE_JOB_PERIOD_MS = 15L * 60L * 1000L // Android minimum periodic interval
    private const val PREFS_NAME = "dolphin_keep_alive_prefs"
    private const val KEY_LAST_HEARTBEAT_MS = "last_heartbeat_ms"

    private fun isCredentialStorageUnlocked(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return true
        val um = context.getSystemService(UserManager::class.java) ?: return true
        return runCatching { um.isUserUnlocked }.getOrDefault(false)
    }

    fun markAlive(context: Context) {
        if (!isCredentialStorageUnlocked(context)) return
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_HEARTBEAT_MS, System.currentTimeMillis())
                .apply()
        }
    }

    fun lastHeartbeatMs(context: Context): Long {
        if (!isCredentialStorageUnlocked(context)) return 0L
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_HEARTBEAT_MS, 0L)
        }.getOrDefault(0L)
    }

    fun scheduleWatchdog(
        context: Context,
        delayMs: Long = DEFAULT_WATCHDOG_INTERVAL_MS,
    ) {
        val appContext = context.applicationContext
        if (!isCredentialStorageUnlocked(appContext)) return
        if (IntruderGuardStore.isEmergencyStopActive(appContext)) {
            cancelWatchdog(appContext)
            return
        }
        val settings = AppSettingsStore(appContext).current()
        if (!settings.proactiveOverlayEnabled && !settings.autoReplyWhileAwayEnabled) {
            cancelWatchdog(appContext)
            return
        }

        val am = appContext.getSystemService(AlarmManager::class.java)
        if (am != null) {
            val pi = watchdogPendingIntent(appContext)
            val triggerAt = System.currentTimeMillis() + delayMs.coerceAtLeast(3_000L)
            runCatching {
                am.cancel(pi)
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }.onFailure { err ->
                Log.w(TAG, "Failed to schedule keep-alive watchdog", err)
            }
        }
        scheduleKeepAliveJob(appContext)
    }

    fun scheduleKeepAliveJob(context: Context) {
        val appContext = context.applicationContext
        val js = appContext.getSystemService(android.app.job.JobScheduler::class.java) ?: return
        val alreadyScheduled = runCatching {
            js.allPendingJobs.any { it.id == KEEP_ALIVE_JOB_ID }
        }.getOrDefault(false)
        if (alreadyScheduled) return
        runCatching {
            val component = ComponentName(appContext, DolphinKeepAliveJobService::class.java)
            val jobInfo = android.app.job.JobInfo.Builder(KEEP_ALIVE_JOB_ID, component)
                .setPeriodic(KEEP_ALIVE_JOB_PERIOD_MS)
                .setPersisted(true)
                .build()
            js.schedule(jobInfo)
        }.onFailure { err ->
            Log.w(TAG, "Failed to schedule persisted keep-alive job", err)
        }
    }

    fun cancelWatchdog(context: Context) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(AlarmManager::class.java)
        if (am != null) {
            runCatching {
                am.cancel(watchdogPendingIntent(appContext))
            }
        }
        val js = appContext.getSystemService(android.app.job.JobScheduler::class.java)
        runCatching { js?.cancel(KEEP_ALIVE_JOB_ID) }
    }

    fun ensureRunning(context: Context) {
        val appContext = context.applicationContext
        if (!isCredentialStorageUnlocked(appContext)) {
            Log.i(TAG, "Device still locked (Direct Boot) — deferring DolphinAlwaysOnHelper startup")
            return
        }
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
            !DolphinNotificationListener.isConnected()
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
            // Retry cleanly without aggressive wakeups if Android blocked background FGS start
            Log.w(TAG, "Foreground service start deferred — retrying watchdog in 3 minutes")
            scheduleWatchdog(appContext, 3L * 60L * 1000L)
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
