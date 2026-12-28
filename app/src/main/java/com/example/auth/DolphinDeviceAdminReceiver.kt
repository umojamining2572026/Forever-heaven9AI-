package com.example.auth

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserHandle
import android.provider.Settings
import com.example.overlay.DolphinOverlayService

/**
 * Official Android DeviceAdminReceiver using ONLY the minimal `<watch-login />` policy.
 * When explicitly enabled by the phone owner, alerts the owner with a high-priority notification
 * and optional spoken warning popup whenever someone enters a wrong phone lock-screen PIN.
 * Never performs covert/hidden camera capture.
 */
class DolphinDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onPasswordFailed(context: Context, intent: Intent) {
        handleFailedLockScreenAttempt(context)
    }

    override fun onPasswordFailed(context: Context, intent: Intent, user: UserHandle) {
        handleFailedLockScreenAttempt(context)
    }

    override fun onPasswordSucceeded(context: Context, intent: Intent) {
        IntruderGuardStore.resetFailedCount(context)
    }

    override fun onPasswordSucceeded(context: Context, intent: Intent, user: UserHandle) {
        IntruderGuardStore.resetFailedCount(context)
    }

    private fun handleFailedLockScreenAttempt(context: Context) {
        if (!IntruderGuardStore.isEnabled(context)) return
        val attempts = IntruderGuardStore.recordFailedAttempt(
            context = context,
            note = "PIN ya telefone (Lock Screen)",
            source = "lock_screen",
        )
        if (attempts <= 0) return

        val serviceIntent = Intent(context, DolphinOverlayService::class.java).apply {
            action = DolphinOverlayService.ACTION_SECURITY_WARNING
            putExtra(
                DolphinOverlayService.EXTRA_MESSAGE,
                "${IntruderGuardStore.BOSS_WARNING_SPEECH}\n(PIN ya telefone mbi · Inshuro $attempts)",
            )
            putExtra(DolphinOverlayService.EXTRA_SPEAK_WARNING, IntruderGuardStore.isSpeakWarningEnabled(context))
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        }
    }

    companion object {
        fun componentName(context: Context): ComponentName =
            ComponentName(context.applicationContext, DolphinDeviceAdminReceiver::class.java)

        fun isAdminActive(context: Context): Boolean {
            val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
            return runCatching { dpm.isAdminActive(componentName(context)) }.getOrDefault(false)
        }

        fun openEnableAdminPrompt(context: Context): Boolean {
            val addIntent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Emera Dolphin AI kugira ikumenyeshe mu buryo bwa Notification n'ijwi iyo umuntu ashyizemwo PIN mbi kuri telefone yawe.",
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(addIntent); true }.getOrDefault(false)) {
                return true
            }
            val fallback = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching { context.startActivity(fallback); true }.getOrDefault(false)
        }
    }
}
