package com.example.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Shared high-quality Text-to-Speech engine for Dolphin AI.
 * Selects the clearest installed neural/natural voice, strips markdown noise,
 * tunes warm pitch & natural cadence, and reports completion safely on the main thread.
 */
class DolphinVoiceEngine(
    context: Context,
    private val onUtteranceFinished: (String?) -> Unit = {},
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ready = false
    private var lastAppliedLang: String? = null
    private var pendingSpeak: (() -> Unit)? = null

    private var tts: TextToSpeech? = null

    init {
        val appContext = context.applicationContext
        var engine: TextToSpeech? = null
        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { onUtteranceFinished(utteranceId) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post { onUtteranceFinished(utteranceId) }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        mainHandler.post { onUtteranceFinished(utteranceId) }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        mainHandler.post { onUtteranceFinished(utteranceId) }
                    }
                })
                applyBestVoice(engine, lastAppliedLang ?: "fr")
                mainHandler.post {
                    pendingSpeak?.invoke()
                    pendingSpeak = null
                }
            }
        }
        tts = engine
    }

    fun speak(
        rawText: String,
        utteranceId: String,
        preferredLanguage: String = "rn",
        speechRate: Float = 0.94f,
        pitch: Float = 1.03f,
    ): Boolean {
        val cleaned = cleanTextForSpeech(rawText)
        if (cleaned.isBlank()) {
            mainHandler.post { onUtteranceFinished(utteranceId) }
            return false
        }

        val action: () -> Unit = {
            val engine = tts
            if (engine != null && ready) {
                val langKey = preferredLanguage.lowercase().trim()
                if (lastAppliedLang != langKey) {
                    applyBestVoice(engine, langKey)
                    lastAppliedLang = langKey
                }
                // Warm, natural human-like pitch (or custom per-character voice pitch) and cadence
                engine.setPitch(pitch.coerceIn(0.65f, 1.50f))
                val tunedRate = (speechRate * 0.94f).coerceIn(0.65f, 1.45f)
                engine.setSpeechRate(tunedRate)

                val result = engine.speak(
                    cleaned.take(3_600),
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    utteranceId,
                )
                if (result == TextToSpeech.ERROR) {
                    mainHandler.post { onUtteranceFinished(utteranceId) }
                }
            } else {
                mainHandler.post { onUtteranceFinished(utteranceId) }
            }
        }

        if (ready) {
            action()
        } else {
            pendingSpeak = action
        }
        return true
    }

    fun stop() {
        pendingSpeak = null
        runCatching { tts?.stop() }
    }

    fun release() {
        pendingSpeak = null
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ready = false
    }

    private fun applyBestVoice(engine: TextToSpeech?, preferredLang: String) {
        engine ?: return
        val candidateLocales = candidateLocalesFor(preferredLang)
        val installedVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())

        var bestVoice: Voice? = null
        var bestScore = -1

        for (voice in installedVoices) {
            val vLocale = voice.locale ?: continue
            val localeRank = localeMatchRank(vLocale, candidateLocales)
            if (localeRank <= 0) continue

            val qualityScore = when (voice.quality) {
                Voice.QUALITY_VERY_HIGH -> 100
                Voice.QUALITY_HIGH -> 75
                Voice.QUALITY_NORMAL -> 40
                Voice.QUALITY_LOW -> 15
                else -> 5
            }
            val nameLower = voice.name.lowercase()
            // Strongly prefer local neural/enhanced natural voices over older robotic ones
            val naturalBonus = when {
                "neural" in nameLower || "wavenet" in nameLower || "natural" in nameLower -> 35
                "network" in nameLower && !voice.isNetworkConnectionRequired -> 20
                "local" in nameLower -> 12
                else -> 0
            }
            // Prefer clear warm female/neutral assistant voices when available
            val assistantBonus = if (
                nameLower.contains("-fr") || nameLower.contains("sfb") ||
                nameLower.contains("sfg") || nameLower.contains("tpd") ||
                nameLower.contains("iol") || nameLower.contains("female")
            ) 6 else 0

            val networkPenalty = if (voice.isNetworkConnectionRequired) -25 else 0
            val score = localeRank * 10 + qualityScore + naturalBonus + assistantBonus + networkPenalty

            if (score > bestScore) {
                bestScore = score
                bestVoice = voice
            }
        }

        if (bestVoice != null) {
            val applied = runCatching { engine.setVoice(bestVoice) == TextToSpeech.SUCCESS }.getOrDefault(false)
            if (applied) return
        }

        // Fallback to best available Locale
        for (loc in candidateLocales) {
            val res = runCatching { engine.isLanguageAvailable(loc) }.getOrDefault(TextToSpeech.LANG_MISSING_DATA)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                runCatching { engine.language = loc }
                return
            }
        }
        runCatching { engine.language = Locale.getDefault() }
    }

    private fun candidateLocalesFor(lang: String): List<Locale> {
        val clean = lang.lowercase().trim()
        return when {
            clean.startsWith("fr") -> listOf(
                Locale.forLanguageTag("fr-FR"),
                Locale.forLanguageTag("fr-BE"),
                Locale.FRENCH,
                Locale.forLanguageTag("en-US"),
            )
            clean.startsWith("sw") -> listOf(
                Locale.forLanguageTag("sw-KE"),
                Locale.forLanguageTag("sw-TZ"),
                Locale.forLanguageTag("sw"),
                Locale.forLanguageTag("fr-FR"),
                Locale.forLanguageTag("en-GB"),
            )
            clean.startsWith("en") -> listOf(
                Locale.forLanguageTag("en-US"),
                Locale.forLanguageTag("en-GB"),
                Locale.ENGLISH,
            )
            // Android devices rarely ship native Kirundi (rn) TTS; French phonetic vowels match Kirundi best, then Swahili/English
            clean.startsWith("rn") || clean.contains("kirundi") -> listOf(
                Locale.forLanguageTag("rn-BI"),
                Locale.forLanguageTag("rn"),
                Locale.forLanguageTag("sw-KE"),
                Locale.forLanguageTag("sw"),
                Locale.forLanguageTag("fr-FR"),
                Locale.forLanguageTag("fr-BE"),
                Locale.forLanguageTag("en-GB"),
            )
            else -> listOf(
                Locale.getDefault(),
                Locale.forLanguageTag("fr-FR"),
                Locale.forLanguageTag("en-US"),
            )
        }
    }

    private fun localeMatchRank(voiceLocale: Locale, targets: List<Locale>): Int {
        for (i in targets.indices) {
            val target = targets[i]
            val priority = (targets.size - i) * 3
            if (
                voiceLocale.language.equals(target.language, ignoreCase = true) &&
                target.country.isNotBlank() &&
                voiceLocale.country.equals(target.country, ignoreCase = true)
            ) {
                return priority + 2
            }
            if (voiceLocale.language.equals(target.language, ignoreCase = true)) {
                return priority
            }
        }
        return 0
    }

    companion object {
        /**
         * Strips markdown syntax, URLs, code fences, bullets, and emoji pictographs
         * so Android TTS reads cleanly and naturally like a human voice.
         */
        fun cleanTextForSpeech(raw: String): String {
            return raw
                .replace(Regex("```[\\s\\S]*?```"), " ")
                .replace(Regex("`([^`]*)`"), "$1")
                .replace(Regex("https?://\\S+"), " ")
                .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
                .replace(Regex("\\*([^*]+)\\*"), "$1")
                .replace(Regex("__([^_]+)__"), "$1")
                .replace(Regex("_([^_]+)_"), "$1")
                .replace(Regex("^#{1,6}\\s*", RegexOption.MULTILINE), "")
                .replace(Regex("^\\s*[-*•]+\\s+", RegexOption.MULTILINE), "")
                .replace(Regex("[*_~#<>|\\[\\]{}]"), " ")
                .replace(Regex("[\\u2600-\\u27BF\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"), " ")
                .replace(Regex("\\s{2,}"), " ")
                .replace(Regex("\\s+([.,!?;:])"), "$1")
                .trim()
        }
    }
}
