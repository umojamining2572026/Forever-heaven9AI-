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
    private var lastVoiceKey: String? = null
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
                applyBestVoice(engine, lastVoiceKey ?: "en_female", preferFemale = true)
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
        preferredLanguage: String = "en",
        speechRate: Float = DEFAULT_SPEECH_RATE,
        pitch: Float = DEFAULT_FEMALE_PITCH,
    ): Boolean {
        val cleaned = cleanTextForSpeech(rawText)
        if (cleaned.isBlank()) {
            mainHandler.post { onUtteranceFinished(utteranceId) }
            return false
        }

        val action: () -> Unit = {
            val engine = tts
            if (engine != null && ready) {
                val langKey = preferredLanguage.lowercase(Locale.ROOT).trim()
                val looksEnglish = langKey.startsWith("en") || isMostlyEnglish(cleaned)
                val effectiveLang = if (looksEnglish) "en" else langKey
                val preferFemale = pitch >= 0.95f
                val voiceKey = "${effectiveLang}_${if (preferFemale) "f" else "m"}"

                if (lastVoiceKey != voiceKey) {
                    applyBestVoice(engine, effectiveLang, preferFemale = preferFemale)
                    lastVoiceKey = voiceKey
                }

                // Warm, natural female tone and careful, unhurried articulation
                val appliedPitch = if (preferFemale) {
                    pitch.coerceIn(0.98f, 1.15f)
                } else {
                    pitch.coerceIn(0.65f, 1.50f)
                }
                val articulationFactor = if (looksEnglish) 0.85f else 0.90f
                val tunedRate = (speechRate * articulationFactor).coerceIn(0.58f, 1.30f)

                engine.setPitch(appliedPitch)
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

    private fun applyBestVoice(
        engine: TextToSpeech?,
        preferredLang: String,
        preferFemale: Boolean,
    ) {
        engine ?: return
        val candidateLocales = candidateLocalesFor(preferredLang)
        val installedVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())

        var bestVoice: Voice? = null
        var bestScore = Int.MIN_VALUE

        for (voice in installedVoices) {
            val vLocale = voice.locale ?: continue
            val localeRank = localeMatchRank(vLocale, candidateLocales)
            if (localeRank <= 0) continue

            val qualityScore = when (voice.quality) {
                Voice.QUALITY_VERY_HIGH -> 100
                Voice.QUALITY_HIGH -> 78
                Voice.QUALITY_NORMAL -> 40
                Voice.QUALITY_LOW -> 10
                else -> 0
            }
            val nameLower = voice.name.lowercase(Locale.ROOT)
            val featuresLower = runCatching {
                voice.features?.joinToString(" ").orEmpty().lowercase(Locale.ROOT)
            }.getOrDefault("")
            val combined = "$nameLower $featuresLower"

            // Strongly prefer local neural/enhanced natural voices over older robotic ones
            val naturalBonus = when {
                "neural" in combined || "wavenet" in combined || "natural" in combined -> 35
                "network" in nameLower && !voice.isNetworkConnectionRequired -> 20
                "local" in nameLower -> 12
                else -> 0
            }

            val isFemale = isFemaleVoiceId(combined)
            val isMale = !isFemale && isMaleVoiceId(combined)
            val genderScore = if (preferFemale) {
                when {
                    isFemale -> 55
                    isMale -> -65
                    else -> 0
                }
            } else {
                when {
                    isMale -> 35
                    isFemale -> -20
                    else -> 0
                }
            }

            // Slight preference for clear neutral US/GB accents when speaking English
            val clarityAccentBonus = if (
                preferredLang.startsWith("en") &&
                (vLocale.country.equals("US", ignoreCase = true) || vLocale.country.equals("GB", ignoreCase = true))
            ) 14 else 0

            val networkPenalty = if (voice.isNetworkConnectionRequired) -28 else 0
            val score = localeRank * 10 + qualityScore + naturalBonus + genderScore + clarityAccentBonus + networkPenalty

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
        runCatching { engine.language = Locale.forLanguageTag("en-US") }
    }

    private fun isFemaleVoiceId(text: String): Boolean {
        if ("female" in text || "#female" in text) return true
        return FEMALE_VOICE_TOKENS.any { token -> Regex("(^|[-_#\\s])$token([-_#\\s]|$)").containsMatchIn(text) }
    }

    private fun isMaleVoiceId(text: String): Boolean {
        val withoutFemale = text.replace("female", "")
        if (Regex("(^|[-_#\\s])male([-_#\\s]|$)").containsMatchIn(withoutFemale)) return true
        return MALE_VOICE_TOKENS.any { token -> Regex("(^|[-_#\\s])$token([-_#\\s]|$)").containsMatchIn(withoutFemale) }
    }

    private fun candidateLocalesFor(lang: String): List<Locale> {
        val clean = lang.lowercase(Locale.ROOT).trim()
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
                Locale.forLanguageTag("en-GB"),
                Locale.forLanguageTag("en-US"),
            )
            clean.startsWith("en") -> listOf(
                Locale.forLanguageTag("en-US"),
                Locale.forLanguageTag("en-GB"),
                Locale.ENGLISH,
            )
            // Android devices rarely ship native Kirundi (rn) TTS; fallback cleanly
            clean.startsWith("rn") || clean.contains("kirundi") -> listOf(
                Locale.forLanguageTag("rn-BI"),
                Locale.forLanguageTag("rn"),
                Locale.forLanguageTag("sw-KE"),
                Locale.forLanguageTag("sw"),
                Locale.forLanguageTag("fr-FR"),
                Locale.forLanguageTag("en-GB"),
                Locale.forLanguageTag("en-US"),
            )
            else -> listOf(
                Locale.forLanguageTag("en-US"),
                Locale.forLanguageTag("en-GB"),
                Locale.getDefault(),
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
        const val DEFAULT_SPEECH_RATE = 0.86f
        const val DEFAULT_FEMALE_PITCH = 1.04f

        // Verified Google Speech Services & common OEM female voice identifiers
        private val FEMALE_VOICE_TOKENS = listOf(
            "sfg", "iob", "tpc", "tpf", "gba", "gbc", "fis", "sfb", "fra", "frb",
            "aria", "jenny", "zira", "samantha", "karen", "moira", "serena",
            "allison", "ava", "susan", "f00", "f01", "f02",
        )

        // Verified Google Speech Services & common OEM male voice identifiers
        private val MALE_VOICE_TOKENS = listOf(
            "iol", "iom", "tpd", "iog", "sfd", "rjs", "gbb", "gbd",
            "david", "mark", "daniel", "oliver", "m00", "m01", "m02",
        )

        private val ENGLISH_STOPWORDS = setOf(
            "the", "is", "are", "was", "were", "and", "for", "with", "that", "this",
            "from", "have", "has", "you", "your", "can", "will", "would", "should",
            "could", "what", "how", "why", "where", "when", "hello", "please", "thank",
            "thanks", "good", "morning", "afternoon", "evening", "welcome", "help",
            "today", "here", "ready", "lesson", "learn", "example", "because", "about",
            "just", "very", "make", "know", "take", "sure", "let", "speaking", "speak",
            "english", "clearly", "slowly",
        )

        /**
         * Detects when a message is predominantly written in English so we always route it
         * through the crisp female English voice even if app UI language is Kirundi/Swahili.
         */
        fun isMostlyEnglish(text: String): Boolean {
            val words = Regex("[a-zA-Z]+").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
            if (words.isEmpty()) return false
            val matches = words.count { it in ENGLISH_STOPWORDS }
            val distinctMatches = words.filter { it in ENGLISH_STOPWORDS }.toSet().size
            return (distinctMatches >= 2) || (words.size <= 6 && matches >= 1 && matches.toFloat() / words.size >= 0.25f)
        }

        /**
         * Strips markdown syntax, URLs, code fences, bullets, and emoji pictographs,
         * and normalizes punctuation so TTS pauses gently and speaks without rushing.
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
                .replace(Regex("[—–]+"), ", ")
                .replace(Regex(":\\s+"), ", ")
                .replace(Regex(";\\s*"), ". ")
                .replace(Regex("\\n+"), ". ")
                .replace(Regex("\\.{2,}"), ".")
                .replace(Regex("\\s{2,}"), " ")
                .replace(Regex("\\s+([.,!?;:])"), "$1")
                .replace(Regex(",\\s*\\."), ".")
                .replace(Regex("\\.\\s*\\."), ".")
                .trim()
        }
    }
}
