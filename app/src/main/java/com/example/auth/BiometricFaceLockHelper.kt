package com.example.auth

import android.app.Activity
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

/**
 * Official, hardware-backed Android Face Unlock / Biometric helper (100% offline, zero stored selfies).
 * Uses native platform [BiometricPrompt] so no extra Gradle dependency or FragmentActivity rewrite is needed.
 */
object BiometricFaceLockHelper {

    fun checkStatus(context: Context): BiometricStatus {
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = appCtx.getSystemService(BiometricManager::class.java) ?: return BiometricStatus.UNAVAILABLE
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            return when (bm.canAuthenticate(authenticators)) {
                BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatus.READY
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricStatus.NOT_ENROLLED
                else -> BiometricStatus.UNAVAILABLE
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bm = appCtx.getSystemService(BiometricManager::class.java) ?: return BiometricStatus.UNAVAILABLE
            @Suppress("DEPRECATION")
            return when (bm.canAuthenticate()) {
                BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatus.READY
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricStatus.NOT_ENROLLED
                else -> BiometricStatus.UNAVAILABLE
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val pm = appCtx.packageManager
            val hasBiometric = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) ||
                pm.hasSystemFeature("android.hardware.biometrics.face")
            return if (hasBiometric) BiometricStatus.READY else BiometricStatus.UNAVAILABLE
        }
        return BiometricStatus.UNAVAILABLE
    }

    fun openEnrollSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(
                    Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                        putExtra(
                            Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                BiometricManager.Authenticators.BIOMETRIC_WEAK,
                        )
                    }
                )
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
     * Returns a CancellationSignal the caller may cancel on dispose, or null if unsupported.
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
            onError(-1, "Face Lock isaba Android 9+.")
            return null
        }
        val activity = findActivity(context)
        if (activity == null) {
            onError(-2, "Ntivyashoboye gufungura Face Lock.")
            return null
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val signal = CancellationSignal()

        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButton(negativeText, executor) { _, _ ->
                onError(BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED, "Wakoresheje PIN.")
            }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
        }

        return runCatching {
            builder.build().authenticate(
                signal,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        super.onAuthenticationSucceeded(result)
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        super.onAuthenticationError(errorCode, errString)
                        onError(errorCode, errString?.toString().orEmpty())
                    }

                    override fun onAuthenticationFailed() {
                        super.onAuthenticationFailed()
                        onError(0, "Ntabwo yakumenye — subiramwo canke ukoreshe PIN.")
                    }
                },
            )
            signal
        }.getOrElse { err ->
            onError(-3, err.localizedMessage ?: "Ikosa rya Face Lock.")
            null
        }
    }
}
