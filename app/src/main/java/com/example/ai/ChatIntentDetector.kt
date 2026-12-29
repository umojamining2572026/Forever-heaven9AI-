package com.example.ai

import java.util.Locale

object ChatIntentDetector {

    private val AI_DISCLOSURE_PATTERNS = listOf(
        Regex("""(?i)\b(as an ai|i am an ai|i'm an ai|i am a language model|i'm a language model|i am a bot|i'm a bot|i am an assistant|i'm an assistant|automated reply|auto-reply|dolphin ai|je suis une ia|en tant qu'ia|je suis un robot|mimi ni ai|ndi ai|ndi bot|nd'umufasha wa ai|ndi umufasha wa ai|ndi porogaramu|nk'umufasha wa ai)\b[^.!?\n]*[.!?]?"""),
        Regex("""(?i)^\s*(dolphin\s*ai|ai|bot|assistant)\s*[:\-–]\s*"""),
    )

    private val IMAGE_TRIGGER_PREFIXES = listOf(
        // Kirundi
        Regex("""(?i)^\s*(ndagusaba\s+)?(nkorera|nkora|kora|ndakore|ntunganyiriza|mpingurira|shushanya|nshushanyiriza|nyereka\s+ifoto\s+ya|nshaka\s+ifoto\s+ya|tengeneza)\s+(ifoto|ishusho|amafoto|picha|foto)\s+(ya|y'|yo|yerekana|irimo|n'|a\s+photo\s+of)?\s*"""),
        Regex("""(?i)^\s*(nkorera|kora|ndakore|ntunganyiriza|mpingurira)\s+(ifoto|ishusho|foto)\s+"""),
        Regex("""(?i)^\s*(nshushanyiriza|shushanya|hindura\s+iyi\s+foto|mpindurira\s+iyi\s+foto|hindura\s+ifoto|mpindurira\s+ifoto)\s+"""),
        // English
        Regex("""(?i)^\s*(please\s+)?(generate|create|make|draw|paint|design|render|imagine)\s+(me\s+)?(an?\s+)?(image|photo|picture|illustration|artwork|logo|wallpaper|portrait|pic)(\s+of|\s+showing|\s+with)?\s+"""),
        Regex("""(?i)^\s*(draw|paint|imagine)\s+(me\s+)?"""),
        // French
        Regex("""(?i)^\s*(s'il\s+te\s+plait\s+|stp\s+)?(g[eé]n[eè]re|cr[eé]e|fais|fabrique|dessine|imagine)\s+(moi\s+)?(une?\s+)?(image|photo|illustration|dessin|portrait)(\s+de|\s+d'|\s+montrant|\s+avec)?\s+"""),
        Regex("""(?i)^\s*(dessine|peins)(-moi|\s+moi)?\s+"""),
        // Swahili
        Regex("""(?i)^\s*(tafadhali\s+)?(tengeneza|nitengenezee|nifanyie|chora|unda)\s+(picha|mchoro)(\s+ya|\s+yangu)?\s+"""),
    )

    private val NEWS_TRIGGER_REGEX = Regex(
        """(?i)\b(amakuru\s+agezweho|amakuru\s+mashya|amakuru\s+ya\s+none|amakuru\s+y'uyu\s+munsi|amakuru\s+yuyu\s+munsi|amakuru\s+y'ejo|amakuru\s+mu|amakuru\s+kuri|amakuru\s+yo|amakuru|latest\s+news|breaking\s+news|today'?s?\s+news|world\s+news|news\s+about|news\s+in|actualit[eé]s?|nouvelles\s+du\s+jour|derni[eè]res\s+nouvelles|habari\s+mpya|habari\s+za\s+leo|habari)\b"""
    )

    private val NEWS_NOISE_REGEX = Regex(
        """(?i)\b(mbwira|nyereka|nsangira|nzana|zanira|duhe|ndasaba|show\s+me|tell\s+me|give\s+me|fetch|search|find|donne[- ]moi|montre[- ]moi|amakuru\s+agezweho|amakuru\s+mashya|amakuru\s+ya\s+none|amakuru\s+y'uyu\s+munsi|amakuru\s+yuyu\s+munsi|amakuru|latest\s+news|breaking\s+news|today'?s?\s+news|world\s+news|news|actualit[eé]s?|derni[eè]res\s+nouvelles|habari\s+mpya|habari\s+za\s+leo|habari|arikumwe|hamwe|n'?amafoto|namafoto|n'?amavideo|namavideo|nama\s+video|na\s+foto|yayo|ya|yo|y'|kuri|mu|muri|uyu\s+munsi|none|please|about|on|in|for|the|of|sur|du|de|des|la|le|les|et|with|photos?|videos?)\b"""
    )

    private val GREETING_OR_SKIP_WORDS = setOf(
        "hi", "hello", "hey", "ok", "okay", "thanks", "thank you", "merci", "sawa", "asante",
        "murakoze", "mwaramutse", "mwiriwe", "amahoro", "amakuru", "bite", "salut", "bonjour",
        "bonsoir", "yes", "no", "ego", "oya", "oui", "non", "ndiyo", "hapana"
    )

    /**
     * Strips accidental AI/bot self-disclosure phrases so outgoing auto-replies
     * always read naturally as a human reply from the phone owner.
     */
    fun sanitizeHumanReply(raw: String): String {
        var cleaned = raw.trim().trim('"').trim('\'')
        for (pattern in AI_DISCLOSURE_PATTERNS) {
            cleaned = pattern.replace(cleaned, " ")
        }
        cleaned = cleaned
            .replace(Regex("""\s+"""), " ")
            .replace(Regex("""^\s*[,.;:\-–]+\s*"""), "")
            .trim()
        return cleaned.ifBlank { "Murakoze ku butumwa bwawe, ndabukoresha vuba!" }
    }

    /**
     * Detects natural-language requests to generate or edit an image directly from chat.
     * Example: "Nkorera ifoto mpagaze kumubumbe wisi" -> "mpagaze kumubumbe wisi"
     */
    fun extractImageGenerationPrompt(rawText: String, hasAttachment: Boolean = false): String? {
        val text = rawText.trim()
        if (text.isBlank()) return null

        for (pattern in IMAGE_TRIGGER_PREFIXES) {
            val match = pattern.find(text)
            if (match != null && match.range.first == 0) {
                val remainder = text.substring(match.range.last + 1).trim()
                val cleaned = remainder
                    .removeSuffix(".")
                    .removeSuffix("!")
                    .trim()
                if (cleaned.length >= 2) {
                    return cleaned
                }
            }
        }

        // Handle phrasings where trigger appears slightly after a short intro like "ndagusaba ko unkorera ifoto ..."
        val low = text.lowercase(Locale.ROOT)
        val embeddedMarkers = listOf(
            "nkorera ifoto ",
            "kora ifoto ",
            "nkorera ishusho ",
            "kora ishusho ",
            "unkorera ifoto ",
            "tengeneza picha ",
            "generate an image of ",
            "create an image of ",
            "make a photo of ",
            "crée une image de ",
            "cree une image de ",
        )
        for (marker in embeddedMarkers) {
            val idx = low.indexOf(marker)
            if (idx >= 0) {
                val subject = text.substring(idx + marker.length).trim().trimEnd('.', '!')
                if (subject.length >= 2) return subject
            }
        }

        // If the user attached a photo and asked to transform/edit it
        if (hasAttachment) {
            val editKeywords = listOf("hindura", "mpindurira", "edit", "transform", "retouch", "modifier", "badilisha", "shira kuri", "shira mu")
            if (editKeywords.any { low.contains(it) }) {
                return text
            }
        }

        return null
    }

    /**
     * Detects news / current-events requests (Kirundi, English, French, Swahili).
     * Returns the cleaned search topic (or "world news" for general latest news).
     */
    fun extractNewsQuery(rawText: String): String? {
        val text = rawText.trim()
        if (text.isBlank()) return null
        val low = text.lowercase(Locale.ROOT)

        // Simple greeting "amakuru?" / "amakuru yawe" is NOT a news request!
        if (low in setOf("amakuru", "amakuru?", "amakuru yawe", "amakuru yawe?", "amakuru ki", "amakuru ki?", "amakuru meza", "amakuru niki")) {
            return null
        }
        if (low.startsWith("amakuru yawe") || low.startsWith("amakuru yanyu")) {
            return null
        }
        if (!NEWS_TRIGGER_REGEX.containsMatchIn(text)) return null

        val stripped = NEWS_NOISE_REGEX.replace(text, " ")
            .replace(Regex("""[?!.,:;]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        return if (stripped.length >= 3) stripped else "Burundi Africa world news"
    }

    /**
     * Determines if a chat question should fetch illustrative real photos alongside the reply.
     * Skips greetings, short acks, pure math, and pure coding requests.
     */
    fun extractVisualSearchQuery(rawText: String): String? {
        val text = rawText.trim()
        if (text.length < 5) return null
        val low = text.lowercase(Locale.ROOT).trimEnd('?', '!', '.')
        if (low in GREETING_OR_SKIP_WORDS) return null

        // Skip pure code/programming or math tasks
        val skipHints = listOf(
            "kotlin", "python", "javascript", "typescript", "html", "css", "sql",
            "json", "xml", "gradle", "code", "bug", "error", "compile", "function",
            "class ", "algorithm", "module", "api ", "server", "invoice", "calculate",
            "bahindure", "tradui", "translate", "soma iyi", "andika ubutumwa", "draft ",
            "sms ", "whatsapp", "email", "ibaruwa", "urwandiko"
        )
        if (skipHints.any { low.contains(it) }) return null
        if (Regex("""^[0-9+\-*/().\s=]+$""").matches(text)) return null

        // Clean common question, history, and story prefixes across Kirundi, English, French, Swahili
        val cleaned = text
            .replace(
                Regex("""(?i)\b(ni\s+iki|niki|mbwira|sobanura|nsobanurira|nyereka|ni\s+ande|ni\s+hehe|amateka|inkuru|ubuzima|ibyerekeye|ijanye|ajanye|namafoto|n'?amafoto|amafoto|ifoto|ishiramo|ushiramwo|hamwe|arikumwe|what\s+is|who\s+is|where\s+is|tell\s+me\s+about|explain|show\s+me|history\s+of|story\s+of|biography\s+of|with\s+photos?|with\s+images?|c'est\s+quoi|qui\s+est|parle[- ]moi\s+de|explique|histoire\s+de|histoire\s+d'|vie\s+de|biographie\s+de|avec\s+photos?|ni\s+nini|nieleze|eleza|historia\s+ya|hadithi\s+ya|maisha\s+ya|kuhusu|about|kuri|ibijyanye\s+na|iby'|ibya|vy'|vya|y'|bwa|bya|wa|w'|ya|yo|la|le|les|de|du|des)\b"""),
                " "
            )
            .replace(Regex("""[?!.,;:"'()]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val words = cleaned.split(" ").filter { it.length >= 3 }
        if (words.isEmpty()) return null
        return words.take(5).joinToString(" ")
    }
}
