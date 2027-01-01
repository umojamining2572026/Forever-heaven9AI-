package com.example.overlay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.data.AppSettingsStore
import java.util.Locale

/**
 * Invisible, isolated singleInstance Activity (empty taskAffinity) launched from the floating Mic bubble.
 * - Never brings MainActivity to the foreground.
 * - Uses SpeechRecognizer directly (no full-screen Google modal) to listen continuously for up to
 *   60 seconds, combining multi-pause sentences until the user finishes speaking or taps the Mic bubble again.
 * - Immediately forwards the complete spoken command to [DolphinOverlayService] to execute.
 */
class DolphinVoiceCommandActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private val accumulated = StringBuilder()
    private var lastPartial = ""
    private var sessionStartMs = 0L
    private var lastActivityMs = 0L
    private var finishedSession = false
    private var restarting = false
    private var overlayStateCleared = false

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            if (finishedSession) return
            val now = System.currentTimeMillis()
            val totalElapsed = now - sessionStartMs
            val silenceElapsed = now - lastActivityMs
            val hasSpeech = accumulated.isNotBlank() || lastPartial.isNotBlank()

            val hitMaxDuration = totalElapsed >= MAX_LISTEN_MS
            val hitPostSpeechSilence = hasSpeech && silenceElapsed >= SILENCE_AFTER_SPEECH_MS
            val hitInitialSilence = !hasSpeech && silenceElapsed >= SILENCE_NO_SPEECH_MS

            if (hitMaxDuration || hitPostSpeechSilence || hitInitialSilence) {
                finalizeAndExecute()
            } else {
                handler.postDelayed(this, WATCHDOG_TICK_MS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeInstance = this

        if (!hasRecordAudioPermission()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                REQ_RECORD_AUDIO,
            )
            return
        }

        beginContinuousSession()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Tapping Mic bubble while listening stops immediately and runs what was heard
        if (intent?.action == ACTION_FINISH_NOW) {
            finalizeAndExecute()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD_AUDIO) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                beginContinuousSession()
            } else {
                Toast.makeText(
                    this,
                    "Emera uruhusha rwa Microphone kugira uvuge amategeko.",
                    Toast.LENGTH_LONG,
                ).show()
                finishCleanly()
            }
        }
    }

    private fun beginContinuousSession() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(
                this,
                "Speech recognition ntiboneka kuri iyi telefone.",
                Toast.LENGTH_LONG,
            ).show()
            finishCleanly()
            return
        }

        sessionStartMs = System.currentTimeMillis()
        lastActivityMs = sessionStartMs
        accumulated.clear()
        lastPartial = ""
        finishedSession = false

        isListeningNow = true
        overlayStateCleared = false
        // Only pulse the floating Mic bubble; do NOT pop open text card or write spoken words.
        DolphinPermissionsHelper.updateVoiceStateInOverlay(
            applicationContext,
            listening = true,
            transcript = "",
        )

        handler.removeCallbacks(watchdogRunnable)
        handler.postDelayed(watchdogRunnable, WATCHDOG_TICK_MS)

        startRecognizerCycle()
    }

    private fun startRecognizerCycle() {
        if (finishedSession || restarting) return
        restarting = true
        handler.post {
            restarting = false
            if (finishedSession) return@post

            destroyRecognizer()
            val recognizer = runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull()
            if (recognizer == null) {
                finalizeAndExecute()
                return@post
            }
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit

                override fun onBeginningOfSpeech() {
                    lastActivityMs = System.currentTimeMillis()
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (rmsdB > 4.5f) {
                        lastActivityMs = System.currentTimeMillis()
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() = Unit

                override fun onError(error: Int) {
                    if (finishedSession) return
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                    ) {
                        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                            handler.postDelayed({ startRecognizerCycle() }, 350L)
                            return
                        }
                        finalizeAndExecute()
                        return
                    }
                    // For NO_MATCH / SPEECH_TIMEOUT / CLIENT / AUDIO glitch — keep listening until silence timeout or 60s
                    val now = System.currentTimeMillis()
                    if (now - sessionStartMs < MAX_LISTEN_MS &&
                        now - lastActivityMs < currentSilenceLimitMs()
                    ) {
                        handler.postDelayed({ startRecognizerCycle() }, 220L)
                    } else {
                        finalizeAndExecute()
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (finishedSession) return
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (spoken.isNotBlank()) {
                        appendPhrase(spoken)
                        lastPartial = ""
                        lastActivityMs = System.currentTimeMillis()
                        // Execute immediately as soon as the user finishes their phrase!
                        finalizeAndExecute()
                        return
                    }

                    val now = System.currentTimeMillis()
                    if (now - sessionStartMs < MAX_LISTEN_MS &&
                        now - lastActivityMs < currentSilenceLimitMs()
                    ) {
                        handler.postDelayed({ startRecognizerCycle() }, 180L)
                    } else {
                        finalizeAndExecute()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (finishedSession) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        lastPartial = partial
                        lastActivityMs = System.currentTimeMillis()
                        DolphinPermissionsHelper.updateVoiceStateInOverlay(
                            applicationContext,
                            listening = true,
                            transcript = partial,
                        )
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val lang = AppSettingsStore(applicationContext).current().appLanguage.lowercase(Locale.ROOT)
            val speechLang = when (lang) {
                "sw" -> "sw-KE"
                "fr" -> "fr-FR"
                "en" -> "en-US"
                else -> null
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_400L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 900L)
                if (speechLang != null) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLang)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, speechLang)
                }
            }
            runCatching { recognizer.startListening(intent) }.onFailure {
                finalizeAndExecute()
            }
        }
    }

    private fun currentSilenceLimitMs(): Long =
        if (accumulated.isNotBlank() || lastPartial.isNotBlank()) SILENCE_AFTER_SPEECH_MS else SILENCE_NO_SPEECH_MS

    private fun appendPhrase(phrase: String) {
        val clean = phrase.trim()
        if (clean.isEmpty()) return
        if (accumulated.isNotEmpty() && !accumulated.endsWith(" ")) {
            accumulated.append(" ")
        }
        accumulated.append(clean)
    }

    private fun buildFullTranscript(): String {
        val base = accumulated.toString().trim()
        val tail = lastPartial.trim()
        return when {
            base.isEmpty() -> tail
            tail.isEmpty() -> base
            base.endsWith(tail, ignoreCase = true) -> base
            else -> "$base $tail"
        }
    }

    private fun finalizeAndExecute() {
        if (finishedSession) return
        finishedSession = true
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        isListeningNow = false

        val finalCommand = buildFullTranscript().trim()
        if (!overlayStateCleared) {
            overlayStateCleared = true
            DolphinPermissionsHelper.updateVoiceStateInOverlay(applicationContext, listening = false)
        }
        if (finalCommand.isNotBlank()) {
            DolphinPermissionsHelper.executeVoiceCommandInOverlay(applicationContext, finalCommand)
        } else {
            Toast.makeText(
                applicationContext,
                "Sinumvise ico uvuze — fyonda Mic usubire uvuge.",
                Toast.LENGTH_SHORT,
            ).show()
        }
        finishCleanly()
    }

    private fun destroyRecognizer() {
        speechRecognizer?.let { rec ->
            runCatching { rec.stopListening() }
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
        speechRecognizer = null
    }

    override fun onDestroy() {
        finishedSession = true
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        isListeningNow = false
        if (activeInstance === this) activeInstance = null
        if (!overlayStateCleared) {
            overlayStateCleared = true
            DolphinPermissionsHelper.updateVoiceStateInOverlay(applicationContext, listening = false)
        }
        super.onDestroy()
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun finishCleanly() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        const val ACTION_FINISH_NOW = "com.example.overlay.VOICE_FINISH_NOW"
        private const val REQ_RECORD_AUDIO = 9101
        private const val MAX_LISTEN_MS = 30_000L // Safety ceiling for long natural sentences
        private const val SILENCE_AFTER_SPEECH_MS = 2_200L // Execute automatically 2.2s after last word
        private const val SILENCE_NO_SPEECH_MS = 12_000L // Wait 12s if user hasn't started speaking yet
        private const val WATCHDOG_TICK_MS = 350L

        @Volatile
        var isListeningNow: Boolean = false
            private set

        @Volatile
        private var activeInstance: DolphinVoiceCommandActivity? = null

        fun stopAndExecuteNow() {
            activeInstance?.let { act ->
                act.handler.post { act.finalizeAndExecute() }
            }
        }
    }
}
