package com.example.overlay

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

object DolphinPermissionsHelper {
    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun canWriteSystemSettings(context: Context): Boolean = Settings.System.canWrite(context)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Opens the official one-tap "Allow unrestricted battery" dialog first, then falls back cleanly
     * through system battery list -> App Info -> Settings so it works across Samsung, Tecno, Infinix,
     * Xiaomi, Pixel, and Android 7–16+.
     */
    fun openBatteryOptimizationSettings(context: Context) {
        if (isIgnoringBatteryOptimizations(context)) {
            Toast.makeText(
                context,
                "Byamaze kwemererwa (Battery Unrestricted)!",
                Toast.LENGTH_SHORT,
            ).show()
            // Still let user inspect App Info if they tapped "Fungura"
            openAppDetailsSettings(context)
            return
        }

        val candidates = listOf(
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}"),
            ),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
            Intent(Settings.ACTION_SETTINGS),
        )

        for ((index, intent) in candidates.withIndex()) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) {
                if (index >= 1) {
                    Toast.makeText(
                        context,
                        "Toranya Dolphin AI → Battery → Unrestricted.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                return
            }
        }
        Toast.makeText(
            context,
            "Fungura Settings → Apps → Dolphin AI → Battery → Unrestricted.",
            Toast.LENGTH_LONG,
        ).show()
    }

    /**
     * Opens OEM "Auto-start / Background running" settings on Tecno/Infinix (HiOS/XOS),
     * Xiaomi (MIUI/HyperOS), Oppo/Realme, Vivo, Huawei, or falls back to Unrestricted Battery settings.
     */
    fun openAutoStartOrBatterySettings(context: Context) {
        val oemCandidates = listOf(
            ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
            ComponentName("com.transsion.phonemaster", "com.transsion.phonemaster.autostart.AutoStartActivity"),
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
        )
        for (cn in oemCandidates) {
            val intent = Intent().apply {
                component = cn
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                Toast.makeText(
                    context,
                    "Emerera Dolphin AI muri Auto-start / Background kugira ntihagarare.",
                    Toast.LENGTH_LONG,
                ).show()
                return
            }
        }
        openBatteryOptimizationSettings(context)
    }

    fun openSystemWriteSettings(context: Context) {
        val candidates = listOf(
            Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
            Intent(Settings.ACTION_SETTINGS),
        )
        launchFirstAvailable(context, candidates)
    }

    fun openAppDetailsSettings(context: Context) {
        val candidates = listOf(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
            Intent(Settings.ACTION_SETTINGS),
        )
        launchFirstAvailable(context, candidates)
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ).orEmpty()
        val expected = ComponentName(context, DolphinNotificationListener::class.java)
        return matchesNotificationListenerEntry(enabled, expected)
    }

    internal fun matchesNotificationListenerEntry(enabledSetting: String, expected: ComponentName): Boolean {
        if (enabledSetting.isBlank()) return false
        val full = expected.flattenToString()
        val short = expected.flattenToShortString()
        return enabledSetting.split(':').any { raw ->
            val entry = raw.trim()
            if (entry.isEmpty()) return@any false
            if (entry.equals(full, ignoreCase = true) || entry.equals(short, ignoreCase = true)) return@any true
            val parsed = ComponentName.unflattenFromString(entry)
            parsed != null &&
                parsed.packageName.equals(expected.packageName, ignoreCase = true) &&
                parsed.className.equals(expected.className, ignoreCase = true)
        }
    }

    fun openOverlayPermissionSettings(context: Context) {
        val candidates = listOf(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ),
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
            Intent(Settings.ACTION_SETTINGS),
        )
        launchFirstAvailable(context, candidates)
    }

    fun openNotificationListenerSettings(context: Context) {
        val candidates = listOf(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
            Intent(Settings.ACTION_SETTINGS),
        )
        launchFirstAvailable(context, candidates)
    }

    private fun launchFirstAvailable(context: Context, intents: List<Intent>) {
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return
        }
    }

    fun startOverlay(
        context: Context,
        initialMessage: String? = null,
        expand: Boolean = true,
        actionUrl: String = "",
        actionLabel: String = "",
        targetPackage: String = "",
        openSocialTab: Boolean = false,
        openNotifSettings: Boolean = false,
        notifId: String = "",
        notifSender: String = "",
        notifAppLabel: String = "",
    ) {
        if (!canDrawOverlays(context)) return
        val intent = Intent(context, DolphinOverlayService::class.java).apply {
            action = DolphinOverlayService.ACTION_SHOW_MESSAGE
            if (!initialMessage.isNullOrBlank()) putExtra(DolphinOverlayService.EXTRA_MESSAGE, initialMessage)
            putExtra(DolphinOverlayService.EXTRA_EXPAND, expand)
            putExtra(DolphinOverlayService.EXTRA_ACTION_URL, actionUrl)
            putExtra(DolphinOverlayService.EXTRA_ACTION_LABEL, actionLabel)
            putExtra(DolphinOverlayService.EXTRA_TARGET_PKG, targetPackage)
            putExtra(DolphinOverlayService.EXTRA_OPEN_SOCIAL_TAB, openSocialTab)
            putExtra(DolphinOverlayService.EXTRA_OPEN_NOTIF_SETTINGS, openNotifSettings)
            putExtra(DolphinOverlayService.EXTRA_NOTIF_ID, notifId)
            putExtra(DolphinOverlayService.EXTRA_NOTIF_SENDER, notifSender)
            putExtra(DolphinOverlayService.EXTRA_NOTIF_APP_LABEL, notifAppLabel)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onFailure {
            runCatching { context.startService(intent) }
        }
    }

    fun startAlwaysOnService(context: Context): Boolean {
        val intent = Intent(context, DolphinOverlayService::class.java).apply {
            action = DolphinOverlayService.ACTION_KEEP_ALIVE
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true
        }.getOrElse { err ->
            android.util.Log.w("DolphinPermissions", "startAlwaysOnService blocked or failed: ${err.message}")
            false
        }
    }

    fun executeVoiceCommandInOverlay(context: Context, spokenText: String) {
        val clean = spokenText.trim()
        if (clean.isEmpty()) return
        val intent = Intent(context, DolphinOverlayService::class.java).apply {
            action = DolphinOverlayService.ACTION_EXECUTE_VOICE_COMMAND
            putExtra(DolphinOverlayService.EXTRA_VOICE_TEXT, clean)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onFailure {
            runCatching { context.startService(intent) }
        }
    }

    fun updateVoiceStateInOverlay(context: Context, listening: Boolean, transcript: String = "") {
        // Avoid crashing on Android 8+ by calling startService when overlay service is stopped
        if (!DolphinNotificationStore.overlayRunning.value && !canDrawOverlays(context)) return
        val intent = Intent(context, DolphinOverlayService::class.java).apply {
            action = DolphinOverlayService.ACTION_VOICE_STATE
            putExtra(DolphinOverlayService.EXTRA_VOICE_LISTENING, listening)
            putExtra(DolphinOverlayService.EXTRA_VOICE_TEXT, transcript)
        }
        runCatching {
            if (DolphinNotificationStore.overlayRunning.value) {
                context.startService(intent)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    fun openVoiceWindowInOverlay(context: Context, listening: Boolean = false) {
        if (!canDrawOverlays(context)) return
        val intent = Intent(context, DolphinOverlayService::class.java).apply {
            action = DolphinOverlayService.ACTION_OPEN_VOICE_WINDOW
            putExtra(DolphinOverlayService.EXTRA_VOICE_LISTENING, listening)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onFailure {
            runCatching { context.startService(intent) }
        }
    }

    fun triggerWifiNewsNow(context: Context) {
        val intent = Intent(context, DolphinOverlayService::class.java).apply {
            action = DolphinOverlayService.ACTION_WIFI_NEWS_NOW
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onFailure {
            runCatching { context.startService(intent) }
        }
    }

    fun triggerWakeSocialCheck(context: Context, reason: String = "boot") {
        val intent = Intent(context, DolphinOverlayService::class.java).apply {
            action = DolphinOverlayService.ACTION_WAKE_CHECK_SOCIAL
            putExtra(DolphinOverlayService.EXTRA_WAKE_REASON, reason)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onFailure {
            runCatching { context.startService(intent) }
        }
    }

    fun showProactivePopup(
        context: Context,
        message: String,
        actionUrl: String = "",
        actionLabel: String = "",
        targetPackage: String = "",
        openSocialTab: Boolean = false,
        openNotifSettings: Boolean = false,
        notifId: String = "",
        notifSender: String = "",
        notifAppLabel: String = "",
    ) {
        startOverlay(
            context = context,
            initialMessage = message,
            expand = true,
            actionUrl = actionUrl,
            actionLabel = actionLabel,
            targetPackage = targetPackage,
            openSocialTab = openSocialTab,
            openNotifSettings = openNotifSettings,
            notifId = notifId,
            notifSender = notifSender,
            notifAppLabel = notifAppLabel,
        )
    }

    fun stopOverlay(context: Context) {
        context.stopService(Intent(context, DolphinOverlayService::class.java))
    }
}
