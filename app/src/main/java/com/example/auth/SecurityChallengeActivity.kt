package com.example.auth

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.ui.screens.SecurityChallengeOverlay
import com.example.ui.theme.DolphinLockTheme
import kotlinx.coroutines.delay

/**
 * Lock-screen-visible, 100% offline Security Challenge screen launched after a failed
 * phone Lock Screen PIN attempt (when the owner activated Device Admin).
 * - Strictly text-only questions (zero spoken warning / zero TTS).
 * - Shows the owner-authorized, VISIBLE front camera preview & captured proof photo.
 * - Saves encrypted timestamp + written answers + photo path locally offline.
 */
class SecurityChallengeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        enableEdgeToEdge()

        val initialAttempts = intent?.getIntExtra(EXTRA_FAILED_ATTEMPTS, 1)?.coerceAtLeast(1) ?: 1

        setContent {
            DolphinLockTheme {
                var cooldownSeconds by remember { mutableIntStateOf(if (initialAttempts >= 3) 20 else 0) }
                LaunchedEffect(cooldownSeconds) {
                    if (cooldownSeconds > 0) {
                        delay(1_000L)
                        cooldownSeconds -= 1
                    }
                }

                SecurityChallengeOverlay(
                    failedAttempts = initialAttempts,
                    cooldownSeconds = cooldownSeconds,
                    onSubmitAnswer = { who, why, contact, photoPath ->
                        val summary = buildString {
                            if (who.isNotBlank()) append("Izina: $who")
                            if (why.isNotBlank()) {
                                if (isNotEmpty()) append(" | ")
                                append("Impamvu: $why")
                            }
                            if (contact.isNotBlank()) {
                                if (isNotEmpty()) append(" | ")
                                append("Contact: $contact")
                            }
                        }
                        if (summary.isNotBlank()) {
                            IntruderGuardStore.attachNoteToLatestEvent(this@SecurityChallengeActivity, summary)
                        }
                        if (photoPath.isNotBlank()) {
                            IntruderGuardStore.attachPhotoToLatestEvent(this@SecurityChallengeActivity, photoPath)
                        }
                    },
                    onReturnToPin = {
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        const val EXTRA_FAILED_ATTEMPTS = "extra_failed_attempts"
    }
}
