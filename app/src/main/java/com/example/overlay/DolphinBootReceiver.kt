package com.example.overlay

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.util.Log
import com.example.data.AppSettingsStore

/**
 * Restarts Dolphin AI's 24/7 always-on service and rebinds the notification listener
 * automatically after device reboot or app update without requiring the user to open the app.
 */
class DolphinBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        Log.i(TAG, "Received $action — ensuring Dolphin always-on service is running")
        DolphinAlwaysOnHelper.ensureRunning(context)
    }

    companion object {
        private const val TAG = "DolphinBootReceiver"
    }
}

object DolphinAlwaysOnHelper {
    private const val TAG = "DolphinAlwaysOnHelper"

    fun ensureRunning(context: Context) {
        val appContext = context.applicationContext
        val settings = AppSettingsStore(appContext).current()
        if (!settings.proactiveOverlayEnabled && !settings.autoReplyWhileAwayEnabled) return

        if (DolphinPermissionsHelper.isNotificationListenerEnabled(appContext)) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(appContext, DolphinNotificationListener::class.java)
                )
            }.onFailure { err ->
                Log.w(TAG, "NotificationListener rebind request skipped", err)
            }
        }

        // Start foreground always-on service (shows both floating bubbles if overlay is granted,
        // and monitors internet reconnects to greet the user automatically).
        runCatching {
            DolphinPermissionsHelper.startAlwaysOnService(appContext)
        }.onFailure { err ->
            Log.w(TAG, "Could not start always-on service from background context", err)
        }
    }
}
