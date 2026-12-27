package com.example.overlay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.data.AppSettingsStore
import java.util.Locale

/**
 * Translucent helper Activity launched when the user taps the floating Voice ("Mic") bubble.
 * Runs speech recognition safely inside an Activity (avoiding Android 14+ background FGS mic blocks)
 * and immediately forwards the spoken words back to [DolphinOverlayService] to execute automatically.
 */
class DolphinVoiceCommandActivity : Activity() {

    private var launchedRecognizer = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            launchedRecognizer = savedInstanceState.getBoolean(KEY_LAUNCHED, false)
        }

        if (!hasRecordAudioPermission()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQ_RECORD_AUDIO,
            )
            return
        }

        if (!launchedRecognizer) {
            launchSpeechRecognizer()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LAUNCHED, launchedRecognizer)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_AUDIO) {
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            if (granted) {
                launchSpeechRecognizer()
            } else {
                Toast.makeText(
                    this,
                    "Emera uruhusha rwa Microphone kugira uvuge amategeko.",
                    Toast.LENGTH_LONG,
                ).show()
                finishNoAnim()
            }
        }
    }

    private fun launchSpeechRecognizer() {
        launchedRecognizer = true
        val lang = AppSettingsStore(applicationContext).current().appLanguage.lowercase(Locale.ROOT)
        val speechLang = when (lang) {
            "sw" -> "sw-KE"
            "fr" -> "fr-FR"
            "en" -> "en-US"
            else -> null // Device default handles Kirundi / mixed speech cleanly
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            if (speechLang != null) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, speechLang)
            }
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Vuga / Speak / Ongea...")
        }
        val started = runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_SPEECH)
            true
        }.getOrDefault(false)

        if (!started) {
            Toast.makeText(
                this,
                "Ntivyakunze gufungura microphone kuri iyi telefone.",
                Toast.LENGTH_LONG,
            ).show()
            finishNoAnim()
        }
    }

    @Deprecated("Required for lightweight framework Activity without AppCompat overhead")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SPEECH) {
            val spoken = if (resultCode == RESULT_OK) {
                data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    ?.trim()
            } else null

            if (!spoken.isNullOrBlank()) {
                DolphinPermissionsHelper.executeVoiceCommandInOverlay(applicationContext, spoken)
            }
            finishNoAnim()
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun finishNoAnim() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val REQ_RECORD_AUDIO = 9101
        private const val REQ_SPEECH = 9102
        private const val KEY_LAUNCHED = "launched_recognizer"
    }
}
