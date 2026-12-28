package com.example.auth

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.provider.Settings
import androidx.core.content.ContextCompat

enum class BiometricStatus {
    READY,
    NOT_ENROLLED,
    UNAVAILABLE,
}

data class BiometricCheckResult(
    val status: BiometricStatus,
    val authenticators: Int = 0,
    val detail: String = "",
    val hasDeviceCredential: Boolean = false,
)

/**
 * Official, hardware-backed Android Face Unlock / Biometric helper (100% offline, zero stored selfies).
 * Improvements for cross-OEM reliability (Samsung, Tecno, Infinix, Xiaomi, Pixel, Android 9-16):
 * - Checks BIOMETRIC_WEAK (Face) and BIOMETRIC_STRONG (Fingerprint/Class-3 Face) separately before combining.
 * - Falls back safely to Activity context when looking up BiometricManager.
 * - Checks KeyguardManager.isDeviceSecure as diagnostic fallback for phones whose proprietary Face Lock
 *   isn't exposed to third-party apps via BiometricPrompt.
 * - Posts authenticate() on the window DecorView and sets setConfirmationRequired(false) on API 29+.
 * - Surfaces exact Kirundi error messages so failures never fail silently.
 */
object BiometricFaceLockHelper {

    fun inspect(context: Context): BiometricCheckResult {
        val activity = findActivity(context)
        val km = (activity ?: context.applicationContext).getSystemService(KeyguardManager::class.java)
        val hasDeviceCred = runCatching { km?.isDeviceSecure == true }.getOrDefault(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = context.getSystemService(BiometricManager::class.java)
                ?: context.applicationContext.getSystemService(BiometricManager::class.java)
                ?: return BiometricCheckResult(
                    status = BiometricStatus.UNAVAILABLE,
                    detail = "BiometricManager ntiboneka kuri iyi telefone.",
                    hasDeviceCredential = hasDeviceCred,
                )

            val weakCode = runCatching {
                bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)
            val strongCode = runCatching {
                bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)

            return when {
                weakCode == BiometricManager.BIOMETRIC_SUCCESS -> BiometricCheckResult(
                    status = BiometricStatus.READY,
                    authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK,
                    detail = "Face Lock / Biometric yiteguye (BIOMETRIC_WEAK).",
                    hasDeviceCredential = hasDeviceCred,
                )
                strongCode == BiometricManager.BIOMETRIC_SUCCESS -> BiometricCheckResult(
                    status = BiometricStatus.READY,
                    authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG,
                    detail = "Biometric ikomeye yiteguye (Fingerprint / Face).",
                    hasDeviceCredential = hasDeviceCred,
                )
                weakCode == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ||
                    strongCode == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricCheckResult(
                    status = BiometricStatus.NOT_ENROLLED,
                    detail = "Nta Face Lock canke urutoke bibitswe muri Android Settings.",
                    hasDeviceCredential = hasDeviceCred,
                )
                weakCode == BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ||
                    strongCode == BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricCheckResult(
                    status = BiometricStatus.UNAVAILABLE,
                    detail = "Camera / sensor ya Face Lock iri gukoreshwa canke ntiboneka ubu.",
                    hasDeviceCredential = hasDeviceCred,
                )
                weakCode == BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED ||
                    strongCode == BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> BiometricCheckResult(
                    status = BiometricStatus.UNAVAILABLE,
                    detail = "Android isaba security update kugira Face Lock ikore.",
                    hasDeviceCredential = hasDeviceCred,
                )
                hasDeviceCred -> BiometricCheckResult(
                    status = BiometricStatus.READY,
                    authenticators = BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                    detail = "Telefone ntirekurira app gukoresha Face Lock yayo yihariye, ariko irashobora gukoresha Lock Screen (PIN/Pattern/Face) ya telefone.",
                    hasDeviceCredential = true,
                )
                else -> BiometricCheckResult(
                    status = BiometricStatus.UNAVAILABLE,
                    detail = "Iyi telefone ntishigikiye BiometricPrompt kuri apps (code=$weakCode).",
                    hasDeviceCredential = false,
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bm = context.getSystemService(BiometricManager::class.java)
                ?: context.applicationContext.getSystemService(BiometricManager::class.java)
                ?: return BiometricCheckResult(BiometricStatus.UNAVAILABLE, detail = "BiometricManager ntiboneka.", hasDeviceCredential = hasDeviceCred)
            @Suppress("DEPRECATION")
            return when (val code = runCatching { bm.canAuthenticate() }.getOrDefault(-1)) {
                BiometricManager.BIOMETRIC_SUCCESS -> BiometricCheckResult(
                    status = BiometricStatus.READY,
                    detail = "Biometric yiteguye.",
                    hasDeviceCredential = hasDeviceCred,
                )
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricCheckResult(
                    status = BiometricStatus.NOT_ENROLLED,
                    detail = "Nta Face Lock canke urutoke bibitswe.",
                    hasDeviceCredential = hasDeviceCred,
                )
                else -> BiometricCheckResult(
                    status = if (hasDeviceCred) BiometricStatus.READY else BiometricStatus.UNAVAILABLE,
                    detail = "Biometric status code=$code",
                    hasDeviceCredential = hasDeviceCred,
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val pm = context.packageManager
            val hasBiometric = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) ||
                pm.hasSystemFeature("android.hardware.biometrics.face")
            return if (hasBiometric || hasDeviceCred) {
                BiometricCheckResult(BiometricStatus.READY, detail = "Biometric/Lock Screen irahari.", hasDeviceCredential = hasDeviceCred)
            } else {
                BiometricCheckResult(BiometricStatus.UNAVAILABLE, detail = "Ntiboneka kuri iyi telefone.")
            }
        }

        return BiometricCheckResult(
            status = if (hasDeviceCred) BiometricStatus.READY else BiometricStatus.UNAVAILABLE,
            detail = "Face Lock isaba Android 9+.",
            hasDeviceCredential = hasDeviceCred,
        )
    }

    fun checkStatus(context: Context): BiometricStatus = inspect(context).status

    fun openEnrollSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(
                    Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                        putExtra(
                            Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                            BiometricManager.Authenticators.BIOMETRIC_WEAK,
                        )
                    }
                )
                add(Intent(Settings.ACTION_BIOMETRIC_ENROLL))
            }
            add(Intent(Settings.ACTION_SECURITY_SETTINGS))
            add(Intent(Settings.ACTION_SETTINGS))
        }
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

    fun findActivity(context: Context): Activity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    /**
     * Launches the official Android Face Unlock / Biometric dialog (100% offline).
     * Automatically falls back to DEVICE_CREDENTIAL if the device's Face Lock isn't exposed as BIOMETRIC_WEAK/STRONG.
     */
    fun promptFaceOrBiometric(
        context: Context,
        title: String = "Face Lock · Dolphin AI",
        subtitle: String = "Emeza mu maso (canke urutoke) ko ari wewe nyene telefone.",
        negativeText: String = "Koresha PIN",
        onSuccess: () -> Unit,
        onError: (errorCode: Int, message: String) -> Unit,
    ): CancellationSignal? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError(-1, "Face Lock isaba Android 9+ — koresha PIN ya Dolphin AI.")
            return null
        }
        val activity = findActivity(context)
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onError(-2, "Ntivyashoboye gufungura Face Lock (Activity ntiboneka).")
            return null
        }

        val check = inspect(activity)
        if (check.status == BiometricStatus.NOT_ENROLLED) {
            onError(BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS, check.detail)
            return null
        }
        if (check.status == BiometricStatus.UNAVAILABLE) {
            onError(BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE, check.detail)
            return null
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val signal = CancellationSignal()
        val useDeviceCredOnly = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            check.authenticators == BiometricManager.Authenticators.DEVICE_CREDENTIAL

        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setConfirmationRequired(false)
        }

        if (useDeviceCredOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Note: Android forbids setNegativeButton when DEVICE_CREDENTIAL is included
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            builder.setNegativeButton(negativeText, executor) { _, _ ->
                onError(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "Wakoresheje PIN.")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && check.authenticators != 0) {
                builder.setAllowedAuthenticators(check.authenticators)
            }
        }

        val prompt = runCatching { builder.build() }.getOrElse { err ->
            onError(-3, "Face Lock yanze gutegurwa: ${err.localizedMessage ?: "error"}")
            return null
        }

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                super.onAuthenticationError(errorCode, errString)
                if (signal.isCanceled && errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED) return
                val friendly = when (errorCode) {
                    BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS ->
                        "Nta Face Lock irashirwa muri Settings ya telefone."
                    BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
                    BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                        "Face Lock ntiboneka kuri iyi telefone ubu."
                    BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
                    BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT ->
                        "Face Lock yafunzwe kanya gato kubera kugerageza kenshi — koresha PIN."
                    BiometricPrompt.BIOMETRIC_ERROR_CANCELED ->
                        "Face Lock yahagaritswe — fyonda akabuto ugerageze canke ukoreshe PIN."
                    BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ->
                        "Wakoresheje PIN."
                    else -> errString?.toString().orEmpty().ifBlank { "Face Lock yanze (code=$errorCode)." }
                }
                onError(errorCode, friendly)
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                onError(0, "Ntabwo yakumenye — subiramwo canke ukoreshe PIN.")
            }
        }

        // Post onto the window DecorView so authenticate() runs after the window has focus
        activity.window.decorView.post {
            if (activity.isFinishing || activity.isDestroyed || signal.isCanceled) return@post
            runCatching {
                prompt.authenticate(signal, executor, callback)
            }.onFailure { err ->
                onError(-4, "Face Lock yanze gufunguka: ${err.localizedMessage ?: "error"}")
            }
        }

        return signal
    }
}
