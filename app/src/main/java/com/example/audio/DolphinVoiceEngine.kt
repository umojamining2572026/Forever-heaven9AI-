package com.example.audio

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.AppSettings
import java.util.Locale

data class InstalledVoiceInfo(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val languageLabel: String,
    val qualityLabel: String,
    val isFemaleHint: Boolean?,
    val isNetworkRequired: Boolean,
)

/**
 * Shared Text-to-Speech engine supporting ANY world language installed on the device,
 * user-selected voice model, gender preference (auto/female/male), custom pitch, and speed.
 */
class DolphinVoiceEngine(
    context: Context,
    private val onReady: () -> Unit = {},
    private val onUtteranceFinished: (String?) -> Unit = {},
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ready = false
    private var lastVoiceSignature: String? = null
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
                mainHandler.post {
                    onReady()
                    pendingSpeak?.invoke()
                    pendingSpeak = null
                }
            }
        }
        tts = engine
    }

    fun isReady(): Boolean = ready

    /**
     * Lists all languages currently installed in the device's TTS engine, merged cleanly
     * with our curated list of major world languages so users can pick any language globally.
     */
    fun getAllSelectableLanguages(): List<Pair<String, String>> {
        val map = LinkedHashMap<String, String>()
        map["auto"] = "Auto (Ikurikira ururimi)"
        WORLD_VOICE_LANGUAGES.forEach { (code, label) ->
            map[code] = label
        }
        val engine = tts
        if (engine != null && ready) {
            val voices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
            voices
                .mapNotNull { it.locale }
                .distinctBy { it.toLanguageTag() }
                .sortedBy { it.getDisplayName(Locale.ENGLISH) }
                .forEach { loc ->
                    val tag = loc.toLanguageTag()
                    if (tag.isNotBlank() && !map.containsKey(tag)) {
                        val display = loc.getDisplayName(Locale.ENGLISH).ifBlank { tag }
                        map[tag] = display
                    }
                }
        }
        return map.entries.map { it.key to it.value }
    }

    /**
     * Returns actual installed Android TTS voices, optionally filtered by BCP-47 language tag.
     */
    fun listInstalledVoices(filterLanguageTag: String? = null): List<InstalledVoiceInfo> {
        val engine = tts
        if (engine == null || !ready) return emptyList()
        val filter = filterLanguageTag?.trim()?.takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
        val filterLocale = filter?.let { Locale.forLanguageTag(it) }
        val voices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())

        return voices
            .filter { voice ->
                val vLoc = voice.locale ?: return@filter false
                if (filterLocale == null) return@filter true
                vLoc.language.equals(filterLocale.language, ignoreCase = true)
            }
            .map { voice ->
                val vLoc = voice.locale ?: Locale.ENGLISH
                val combined = "${voice.name} ${runCatching { voice.features?.joinToString(" ").orEmpty() }.getOrDefault("")}"
                    .lowercase(Locale.ROOT)
                val female = when {
                    isFemaleVoiceId(combined) -> true
                    isMaleVoiceId(combined) -> false
                    else -> null
                }
                val genderTag = when (female) {
                    true -> "Umukobwa"
                    false -> "Umuhungu"
                    null -> "Ijwi"
                }
                val qualityLabel = when (voice.quality) {
                    Voice.QUALITY_VERY_HIGH -> "HD+"
                    Voice.QUALITY_HIGH -> "HD"
                    Voice.QUALITY_NORMAL -> "Normal"
                    else -> "Basic"
                }
                val langLabel = vLoc.getDisplayName(Locale.ENGLISH).ifBlank { vLoc.toLanguageTag() }
                val shortCode = voice.name.substringAfterLast("-").take(12)
                val netTag = if (voice.isNetworkConnectionRequired) " · Online" else ""
                InstalledVoiceInfo(
                    name = voice.name,
                    displayLabel = "$genderTag ($shortCode) · $qualityLabel$netTag",
                    localeTag = vLoc.toLanguageTag(),
                    languageLabel = langLabel,
                    qualityLabel = qualityLabel,
                    isFemaleHint = female,
                    isNetworkRequired = voice.isNetworkConnectionRequired,
                )
            }
            .sortedWith(
                compareByDescending<InstalledVoiceInfo> { !it.isNetworkRequired }
                    .thenBy { it.languageLabel }
                    .thenByDescending { it.qualityLabel }
                    .thenBy { it.displayLabel }
            )
    }

    fun speakWithSettings(
        rawText: String,
        utteranceId: String,
        settings: AppSettings,
        fallbackLanguage: String = settings.appLanguage,
    ): Boolean {
        return speak(
            rawText = rawText,
            utteranceId = utteranceId,
            preferredLanguage = fallbackLanguage,
            speechRate = settings.ttsSpeechRate,
            pitch = settings.ttsPitch,
            voiceLanguageOverride = settings.voiceLanguageCode,
            voiceGenderPref = settings.voiceGenderPref,
            selectedVoiceName = settings.voiceName,
        )
    }

    fun speak(
        rawText: String,
        utteranceId: String,
        preferredLanguage: String = "en",
        speechRate: Float = DEFAULT_SPEECH_RATE,
        pitch: Float = DEFAULT_FEMALE_PITCH,
        voiceLanguageOverride: String = "auto",
        voiceGenderPref: String = "female",
        selectedVoiceName: String = "",
    ): Boolean {
        val cleaned = cleanTextForSpeech(rawText)
        if (cleaned.isBlank()) {
            mainHandler.post { onUtteranceFinished(utteranceId) }
            return false
        }

        val action: () -> Unit = {
            val engine = tts
            if (engine != null && ready) {
                val cleanOverride = voiceLanguageOverride.trim()
                val useExplicitLang = cleanOverride.isNotBlank() && !cleanOverride.equals("auto", ignoreCase = true)
                val langKey = preferredLanguage.lowercase(Locale.ROOT).trim()
                val looksEnglish = !useExplicitLang && (langKey.startsWith("en") || isMostlyEnglish(cleaned))
                val looksFrench = !useExplicitLang && !looksEnglish && (langKey.startsWith("fr") || isMostlyFrench(cleaned))
                val effectiveLang = when {
                    useExplicitLang -> cleanOverride
                    looksEnglish -> "en-US"
                    looksFrench -> "fr-FR"
                    else -> langKey
                }
                val genderMode = voiceGenderPref.lowercase(Locale.ROOT).trim().ifBlank { "auto" }
                val signature = "${effectiveLang}|${genderMode}|${selectedVoiceName.trim()}"

                if (lastVoiceSignature != signature) {
                    applyBestVoice(
                        engine = engine,
                        preferredLang = effectiveLang,
                        genderPref = genderMode,
                        selectedVoiceName = selectedVoiceName.trim(),
                    )
                    lastVoiceSignature = signature
                }

                // Respect exact user slider values cleanly
                val appliedPitch = pitch.coerceIn(0.60f, 1.50f)
                val appliedRate = speechRate.coerceIn(0.40f, 2.00f)

                engine.setPitch(appliedPitch)
                engine.setSpeechRate(appliedRate)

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
        genderPref: String,
        selectedVoiceName: String,
    ) {
        engine ?: return
        val installedVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())

        // 1. Honor exact voice chosen by user in Settings
        if (selectedVoiceName.isNotBlank()) {
            val exact = installedVoices.firstOrNull { it.name == selectedVoiceName }
            if (exact != null) {
                val applied = runCatching { engine.setVoice(exact) == TextToSpeech.SUCCESS }.getOrDefault(false)
                if (applied) return
            }
        }

        val candidateLocales = candidateLocalesFor(preferredLang)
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

            val naturalBonus = when {
                "neural" in combined || "wavenet" in combined || "natural" in combined -> 35
                "network" in nameLower && !voice.isNetworkConnectionRequired -> 20
                "local" in nameLower -> 12
                else -> 0
            }

            val isFemale = isFemaleVoiceId(combined)
            val isMale = !isFemale && isMaleVoiceId(combined)
            val genderScore = when (genderPref) {
                "female" -> when {
                    isFemale -> 60
                    isMale -> -70
                    else -> 0
                }
                "male" -> when {
                    isMale -> 60
                    isFemale -> -70
                    else -> 0
                }
                else -> 0
            }

            val networkPenalty = if (voice.isNetworkConnectionRequired) -25 else 0
            val score = localeRank * 10 + qualityScore + naturalBonus + genderScore + networkPenalty

            if (score > bestScore) {
                bestScore = score
                bestVoice = voice
            }
        }

        if (bestVoice != null) {
            val applied = runCatching { engine.setVoice(bestVoice) == TextToSpeech.SUCCESS }.getOrDefault(false)
            if (applied) return
        }

        for (loc in candidateLocales) {
            val res = runCatching { engine.isLanguageAvailable(loc) }.getOrDefault(TextToSpeech.LANG_MISSING_DATA)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                runCatching { engine.language = loc }
                return
            }
        }
        runCatching { engine.language = Locale.forLanguageTag(preferredLang) }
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
        val clean = lang.trim()
        val lower = clean.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("rn") || lower.contains("kirundi") -> listOf(
                Locale.forLanguageTag("rn-BI"),
                Locale.forLanguageTag("rn"),
                Locale.forLanguageTag("sw-KE"),
                Locale.forLanguageTag("fr-FR"),
                Locale.forLanguageTag("en-US"),
            )
            lower.startsWith("rw") -> listOf(
                Locale.forLanguageTag("rw-RW"),
                Locale.forLanguageTag("rw"),
                Locale.forLanguageTag("sw-KE"),
                Locale.forLanguageTag("fr-FR"),
                Locale.forLanguageTag("en-US"),
            )
            lower.startsWith("sw") -> listOf(
                Locale.forLanguageTag("sw-KE"),
                Locale.forLanguageTag("sw-TZ"),
                Locale.forLanguageTag("sw"),
                Locale.forLanguageTag("en-GB"),
                Locale.forLanguageTag("en-US"),
            )
            lower.startsWith("en-gb") -> listOf(
                Locale.forLanguageTag("en-GB"),
                Locale.forLanguageTag("en-US"),
                Locale.ENGLISH,
            )
            lower.startsWith("en") -> listOf(
                Locale.forLanguageTag("en-US"),
                Locale.forLanguageTag("en-GB"),
                Locale.ENGLISH,
            )
            lower.startsWith("fr") -> listOf(
                Locale.forLanguageTag("fr-FR"),
                Locale.forLanguageTag("fr-BE"),
                Locale.forLanguageTag("fr-CA"),
                Locale.FRENCH,
            )
            else -> {
                val explicit = Locale.forLanguageTag(clean)
                val base = Locale(explicit.language)
                listOf(explicit, base, Locale.forLanguageTag("en-US"))
            }
        }
    }

    private fun localeMatchRank(voiceLocale: Locale, targets: List<Locale>): Int {
        for (i in targets.indices) {
            val target = targets[i]
            val priority = (targets.size - i) * 4
            if (
                voiceLocale.language.equals(target.language, ignoreCase = true) &&
                target.country.isNotBlank() &&
                voiceLocale.country.equals(target.country, ignoreCase = true)
            ) {
                return priority + 3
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

        val WORLD_VOICE_LANGUAGES: List<Pair<String, String>> = listOf(
            "en-US" to "English (US)",
            "en-GB" to "English (UK)",
            "rn-BI" to "Kirundi (Burundi)",
            "rw-RW" to "Kinyarwanda (Rwanda)",
            "sw-KE" to "Kiswahili (East Africa)",
            "fr-FR" to "Français (France)",
            "es-ES" to "Español (Spanish)",
            "pt-BR" to "Português (Brasil)",
            "pt-PT" to "Português (Portugal)",
            "ar-SA" to "العربية (Arabic)",
            "hi-IN" to "हिन्दी (Hindi)",
            "zh-CN" to "中文 (Chinese Simplified)",
            "zh-TW" to "中文 (Traditional)",
            "ja-JP" to "日本語 (Japanese)",
            "ko-KR" to "한국어 (Korean)",
            "de-DE" to "Deutsch (German)",
            "it-IT" to "Italiano (Italian)",
            "nl-NL" to "Nederlands (Dutch)",
            "ru-RU" to "Русский (Russian)",
            "tr-TR" to "Türkçe (Turkish)",
            "am-ET" to "አማርኛ (Amharic)",
            "so-SO" to "Soomaali (Somali)",
            "lg-UG" to "Luganda (Uganda)",
            "ha-NG" to "Hausa",
            "yo-NG" to "Yorùbá",
            "ig-NG" to "Igbo",
            "zu-ZA" to "isiZulu",
            "af-ZA" to "Afrikaans",
            "id-ID" to "Bahasa Indonesia",
            "ms-MY" to "Bahasa Melayu",
            "fil-PH" to "Filipino / Tagalog",
            "vi-VN" to "Tiếng Việt (Vietnamese)",
            "th-TH" to "ไทย (Thai)",
            "bn-BD" to "বাংলা (Bengali)",
            "ur-PK" to "اردو (Urdu)",
            "ta-IN" to "தமிழ் (Tamil)",
            "te-IN" to "తెలుగు (Telugu)",
            "fa-IR" to "فارسی (Persian)",
            "he-IL" to "עברית (Hebrew)",
            "pl-PL" to "Polski (Polish)",
            "uk-UA" to "Українська (Ukrainian)",
            "el-GR" to "Ελληνικά (Greek)",
            "sv-SE" to "Svenska (Swedish)",
            "nb-NO" to "Norsk (Norwegian)",
            "da-DK" to "Dansk (Danish)",
            "fi-FI" to "Suomi (Finnish)",
            "cs-CZ" to "Čeština (Czech)",
            "ro-RO" to "Română (Romanian)",
            "hu-HU" to "Magyar (Hungarian)",
        )

        fun sampleSentenceFor(langCode: String): String {
            val l = langCode.lowercase(Locale.ROOT)
            return when {
                l.startsWith("fr") -> "Bonjour ! Je parle lentement et clairement pour que chaque mot soit facile à comprendre."
                l.startsWith("sw") -> "Habari! Ninazungumza polepole na kwa uwazi ili kila neno lieleweke vizuri."
                l.startsWith("rn") -> "Mwaramutse! Ndiriko ndavuga buhoro kandi neza kugira ngo wumve ijambo ryose."
                l.startsWith("rw") -> "Muraho! Ndi kuvuga buhoro kandi neza kugira ngo wumve neza buri jambo."
                l.startsWith("es") -> "¡Hola! Estoy hablando despacio y con claridad para que cada palabra sea fácil de entender."
                l.startsWith("pt") -> "Olá! Estou falando devagar e com clareza para que cada palavra seja fácil de entender."
                l.startsWith("ar") -> "مرحباً! أنا أتحدث ببطء ووضوح حتى تكون كل كلمة سهلة الفهم."
                l.startsWith("hi") -> "नमस्ते! मैं धीरे और साफ बोल रही हूँ ताकि हर शब्द आसानी से समझ आए।"
                l.startsWith("zh") -> "你好！我正在缓慢而清晰地说话，让每一个字都容易听懂。"
                l.startsWith("ja") -> "こんにちは！一つ一つの言葉が分かりやすいように、ゆっくりはっきり話しています。"
                l.startsWith("ko") -> "안녕하세요! 모든 단어를 쉽게 이해할 수 있도록 천천히 또박또박 말하고 있습니다."
                l.startsWith("de") -> "Hallo! Ich spreche langsam und deutlich, damit jedes Wort leicht zu verstehen ist."
                l.startsWith("it") -> "Ciao! Sto parlando lentamente e chiaramente così ogni parola è facile da capire."
                l.startsWith("ru") -> "Привет! Я говорю медленно и чётко, чтобы каждое слово было легко понять."
                l.startsWith("tr") -> "Merhaba! Her kelimenin kolay anlaşılması için yavaş ve net konuşuyorum."
                else -> "Hello! I am speaking slowly and clearly so every single word is easy to understand."
            }
        }

        fun openSystemTtsSettings(context: Context) {
            val candidates = listOf(
                Intent("com.android.settings.TTS_SETTINGS"),
                Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),
                Intent(android.provider.Settings.ACTION_SETTINGS),
            )
            for (intent in candidates) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val ok = runCatching {
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (ok) return
            }
        }

        private val FEMALE_VOICE_TOKENS = listOf(
            "sfg", "iob", "tpc", "tpf", "gba", "gbc", "fis", "sfb", "fra", "frb",
            "aria", "jenny", "zira", "samantha", "karen", "moira", "serena",
            "allison", "ava", "susan", "f00", "f01", "f02",
        )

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

        private val FRENCH_STOPWORDS = setOf(
            "bonjour", "bonsoir", "salut", "merci", "oui", "non", "avec", "pour",
            "dans", "sur", "est", "sont", "cette", "cet", "c'est", "vous", "nous",
            "votre", "notre", "comment", "pourquoi", "quand", "aujourd'hui", "demain",
            "maintenant", "téléphone", "message", "rapide", "travail", "parler",
        )

        private val VOICE_CANCEL_EXACT = setOf(
            "stop", "cancel", "abort", "stop task", "cancel task", "stop everything",
            "hagarika", "reka", "rekura", "bihagarike", "hagarika vyose",
            "arrête", "arrete", "arrêter", "arreter", "annuler", "annule", "stoppe",
        )

        fun isMostlyEnglish(text: String): Boolean {
            val words = Regex("[a-zA-Z]+").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
            if (words.isEmpty()) return false
            val matches = words.count { it in ENGLISH_STOPWORDS }
            val distinctMatches = words.filter { it in ENGLISH_STOPWORDS }.toSet().size
            return (distinctMatches >= 2) || (words.size <= 6 && matches >= 1 && matches.toFloat() / words.size >= 0.25f)
        }

        fun isMostlyFrench(text: String): Boolean {
            val words = Regex("[\\p{L}']+").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
            if (words.isEmpty()) return false
            val matches = words.count { it in FRENCH_STOPWORDS }
            val distinctMatches = words.filter { it in FRENCH_STOPWORDS }.toSet().size
            return (distinctMatches >= 2) || (words.size <= 6 && matches >= 1 && matches.toFloat() / words.size >= 0.25f)
        }

        fun isVoiceCancellationCommand(text: String): Boolean {
            val clean = text.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?')
            if (clean.isBlank()) return false
            if (clean in VOICE_CANCEL_EXACT) return true
            return listOf("stop ", "cancel ", "hagarika ", "arrête ", "arrete ", "annule ", "annuler ")
                .any { clean.startsWith(it) && clean.length <= 36 }
        }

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
