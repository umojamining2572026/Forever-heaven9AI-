package com.example.auth

import android.app.Activity
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import android.provider.Settings

/**
 * Official Android DeviceAdminReceiver using ONLY the minimal `<watch-login />` policy.
 * When explicitly enabled by the phone owner:
 * - Works 100% offline with zero internet required.
 * - Records the failed phone Lock Screen PIN attempt (AES-GCM encrypted).
 * - Posts a high-priority full-screen notification opening [SecurityChallengeActivity]
 *   with strictly WRITTEN questions (silent, no spoken warning) and the owner-authorized
 *   visible front-camera proof capture.
 * - Avoids calling startForegroundService from background (which crashes on Android 12+).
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
        val appCtx = context.applicationContext
        if (!IntruderGuardStore.isEnabled(appCtx)) return
        val attempts = IntruderGuardStore.recordFailedAttempt(
            context = appCtx,
            note = "PIN ya telefone (Lock Screen)",
            source = "lock_screen",
        )
        if (attempts <= 0) return

        // Post high-priority full-screen notification that launches SecurityChallengeActivity
        // (works 100% offline and avoids ForegroundServiceStartNotAllowedException crashes).
        IntruderGuardStore.postFullScreenChallengeNotification(appCtx, attempts = attempts)

        // Trigger owner-authorized loud Anti-Theft alarm siren when theft threshold is reached.
        if (IntruderGuardStore.isAntiTheftModeEnabled(appCtx) &&
            IntruderGuardStore.isAntiTheftAlarmEnabled(appCtx) &&
            attempts >= IntruderGuardStore.getAntiTheftThreshold(appCtx)
        ) {
            AntiTheftAlarmManager.startAlarm(appCtx)
            IntruderGuardStore.postAlarmNotification(appCtx, attempts = attempts)
        }

        // Best-effort direct launch for devices permitting overlay/background launch from DeviceAdmin.
        val challengeIntent = Intent(appCtx, SecurityChallengeActivity::class.java).apply {
            putExtra(SecurityChallengeActivity.EXTRA_FAILED_ATTEMPTS, attempts)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        runCatching { appCtx.startActivity(challengeIntent) }
    }

    companion object {
        fun componentName(context: Context): ComponentName =
            ComponentName(context.applicationContext, DolphinDeviceAdminReceiver::class.java)

        fun isAdminActive(context: Context): Boolean {
            val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
            return runCatching { dpm.isAdminActive(componentName(context)) }.getOrDefault(false)
        }

        fun createEnableAdminIntent(context: Context): Intent =
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Emera Dolphin AI kugira ikore 100% offline kuri PIN ya telefone: ikamenyesha nyene telefone, ikafotora ifoto igaragara igihe wayemeye, ikanabaza ibibazo mu nyandiko gusa.",
                )
            }

        /**
         * Opens the official Device Admin activation prompt cleanly (no NEW_TASK flag when called from Activity).
         */
        fun openEnableAdminPrompt(context: Context): Boolean {
            val addIntent = createEnableAdminIntent(context).apply {
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            if (runCatching { context.startActivity(addIntent); true }.getOrDefault(false)) {
                return true
            }
            return openDeviceAdminSettingsFallback(context)
        }

        /**
         * Fallback straight to Android's Device Admin Apps list for OEM ROMs (Samsung, Tecno, Infinix, Xiaomi)
         * that block direct ACTION_ADD_DEVICE_ADMIN popups.
         */
        fun openDeviceAdminSettingsFallback(context: Context): Boolean {
            val candidates = listOf(
                Intent().apply {
                    component = ComponentName("com.android.settings", "com.android.settings.DeviceAdminSettings")
                },
                Intent(Settings.ACTION_SECURITY_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
            for (intent in candidates) {
                if (context !is Activity) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                    return true
                }
            }
            return false
        }
    }
}
