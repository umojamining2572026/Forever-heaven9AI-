package com.example.ai

import java.util.Locale

object ChatIntentDetector {

    private val AI_DISCLOSURE_PATTERNS = listOf(
        Regex("""(?i)\b(as an ai|i am an ai|i'm an ai|i am a language model|i'm a language model|i am a bot|i'm a bot|i am an assistant|i'm an assistant|automated reply|auto-reply|dolphin ai|je suis une ia|en tant qu'ia|je suis un robot|mimi ni ai|ndi ai|ndi bot|nd'umufasha wa ai|ndi umufasha wa ai|ndi porogaramu|nk'umufasha wa ai)\b[^.!?\n]*[.!?]?"""),
        Regex("""(?i)^\s*(dolphin\s*ai|ai|bot|assistant)\s*[:\-–]\s*"""),
    )

    private val IMAGE_TRIGGER_PREFIXES = listOf(
        // Kirundi
        Regex("""(?i)^\s*(ndagusaba\s+)?(nkorera|nkora|kora|ndakore|ntunganyiriza|mpingurira|shushanya|nshushanyiriza|impa|mpa|umpa|nzana|zanira|duhe|nyereka|nshaka|tengeneza)\s+(ifoto|ishusho|amafoto|picha|foto)\s+(?:(?:ya|y'|yo|yu|yerekana|irimo|n'|a\s+photo\s+of)\s+|y(?=[aeiou]))?"""),
        Regex("""(?i)^\s*(nkorera|kora|ndakore|ntunganyiriza|mpingurira|impa|mpa|umpa|nzana|zanira|duhe)\s+(ifoto|ishusho|foto)\s+"""),
        Regex("""(?i)^\s*(nshushanyiriza|shushanya|hindura\s+iyi\s+foto|mpindurira\s+iyi\s+foto|hindura\s+ifoto|mpindurira\s+ifoto)\s+"""),
        // English
        Regex("""(?i)^\s*(please\s+)?(generate|create|make|draw|paint|design|render|imagine|give\s+me|show\s+me)\s+(me\s+)?(an?\s+)?(image|photo|picture|illustration|artwork|logo|wallpaper|portrait|pic)(\s+of|\s+showing|\s+with)?\s+"""),
        Regex("""(?i)^\s*(draw|paint|imagine)\s+(me\s+)?"""),
        // French
        Regex("""(?i)^\s*(s'il\s+te\s+plait\s+|stp\s+)?(g[eé]n[eè]re|cr[eé]e|fais|fabrique|dessine|imagine|donne|montre)(-moi|\s+moi)?\s+(une?\s+)?(image|photo|illustration|dessin|portrait)(\s+de|\s+d'|\s+montrant|\s+avec)?\s+"""),
        Regex("""(?i)^\s*(dessine|peins)(-moi|\s+moi)?\s+"""),
        // Swahili
        Regex("""(?i)^\s*(tafadhali\s+)?(tengeneza|nitengenezee|nifanyie|chora|unda|nipe|nionyeshe)\s+(picha|mchoro)(\s+ya|\s+yangu)?\s+"""),
    )

    private val NEWS_TRIGGER_REGEX = Regex(
        """(?i)\b(amakuru\s+agezweho|amakuru\s+mashya|amakuru\s+ya\s+none|amakuru\s+y'uyu\s+munsi|amakuru\s+yuyu\s+munsi|amakuru\s+y'ejo|amakuru\s+mu|amakuru\s+kuri|amakuru\s+yo|amakuru|inkuru\s+nshya|inkuru\s+ishasha|inkuru\s+zagezweho|inkuru\s+z'uyu\s+munsi|inkuru\s+ya|inkuru\s+kuri|inkuru\s+mu|latest\s+news|breaking\s+news|today'?s?\s+news|world\s+news|news\s+about|news\s+in|actualit[eé]s?|nouvelles\s+du\s+jour|derni[eè]res\s+nouvelles|habari\s+mpya|habari\s+za\s+leo|habari)\b"""
    )

    private val NEWS_NOISE_REGEX = Regex(
        """(?i)\b(ndagusaba|mbwira|umbwire|mbwire|nyereka|nsangira|nzana|zanira|unzanire|nzanire|mpere|duhe|ndasaba|nshaka|ndabe|urabe|ndabire|kuraba|show\s+me|tell\s+me|give\s+me|fetch|search|find|donne[- ]moi|montre[- ]moi|amakuru\s+agezweho|amakuru\s+mashya|amakuru\s+ya\s+none|amakuru\s+y'uyu\s+munsi|amakuru\s+yuyu\s+munsi|amakuru|inkuru\s+nshya|inkuru\s+ishasha|inkuru\s+zagezweho|inkuru\s+z'uyu\s+munsi|inkuru|latest\s+news|breaking\s+news|today'?s?\s+news|world\s+news|news|actualit[eé]s?|derni[eè]res\s+nouvelles|habari\s+mpya|habari\s+za\s+leo|habari|arikumwe|hamwe|n'?amafoto|namafoto|n'?amavideo|namavideo|nama\s+video|na\s+foto|amafoto|ifoto|ajanye|ijanye|bijanye|vyerekeye|ibyerekeye|vyabaye|biriho|agezweho|mashya|yayo|ya|yo|y'|za|z'|rya|rwa|vya|vy'|bw'|by'|kwa|kuri|mu|muri|uyu\s+munsi|none|ubu|ejo|canke|please|about|on|in|for|the|of|sur|du|de|des|la|le|les|et|with|photos?|videos?|na|no|ku|ko|ngo)\b"""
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
                    return normalizeVisualTopic(cleaned)
                }
            }
        }

        // Handle phrasings where trigger appears slightly after a short intro like "ndagusaba ko unkorera ifoto ..."
        val low = text.lowercase(Locale.ROOT)
        val embeddedMarkers = listOf(
            "nkorera ifoto ",
            "kora ifoto ",
            "impa ifoto ",
            "mpa ifoto ",
            "nzana ifoto ",
            "nkorera ishusho ",
            "kora ishusho ",
            "unkorera ifoto ",
            "tengeneza picha ",
            "nipe picha ",
            "generate an image of ",
            "create an image of ",
            "make a photo of ",
            "give me a photo of ",
            "crée une image de ",
            "cree une image de ",
        )
        for (marker in embeddedMarkers) {
            val idx = low.indexOf(marker)
            if (idx >= 0) {
                val subject = text.substring(idx + marker.length)
                    .replace(Regex("""(?i)^(?:(?:ya|y'|yo|yu)\s+|y(?=[aeiou]))"""), "")
                    .trim()
                    .trimEnd('.', '!')
                if (subject.length >= 2) return normalizeVisualTopic(subject)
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
        // Historical / biography / general story queries like "inkuru y'ubuzima bwa Nelson Mandela" belong to AI chat + visual search, not breaking RSS news
        val isHistoryOrBio = listOf("amateka", "ubuzima bwa", "history of", "biography", "histoire de", "biographie", "historia ya", "maisha ya")
            .any { low.contains(it) }
        if (isHistoryOrBio && !low.contains("amakuru") && !low.contains("news") && !low.contains("actualit")) {
            return null
        }
        if (!NEWS_TRIGGER_REGEX.containsMatchIn(text)) return null

        val stripped = NEWS_NOISE_REGEX.replace(text, " ")
            .replace(Regex("""[?!.,:;]+"""), " ")
            .replace(Regex("""\b[a-zA-Z]{1,2}\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        return if (stripped.length >= 3) normalizeVisualTopic(stripped) else "Burundi Africa world news"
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

        // Skip pure code/programming, math tasks, or messaging/contact commands
        val skipHints = listOf(
            "kotlin", "python", "javascript", "typescript", "html", "css", "sql",
            "json", "xml", "gradle", "code", "bug", "error", "compile", "function",
            "class ", "algorithm", "module", "api ", "server", "invoice", "calculate",
            "bahindure", "tradui", "translate", "soma iyi", "andika ubutumwa", "draft ",
            "sms ", "whatsapp", "email", "ibaruwa", "urwandiko", "wandikire ", "andikire ",
            "hamagara ", "bite wewe",
        )
        if (skipHints.any { low.contains(it) }) return null
        if (Regex("""^[0-9+\-*/().\s=]+$""").matches(text)) return null

        // Clean common question, history, story prefixes, and Kirundi greetings across Kirundi, English, French, Swahili
        val cleaned = text
            .replace(
                Regex("""(?i)\b(ni\s+iki|niki|ndagusaba|mbwira|umbwire|mbwire|bwira|sobanura|nsobanurira|nyereka|impa|mpa|umpa|nzana|zanira|unzanire|nzanire|duhe|nshaka|ndabe|urabe|kuraba|ni\s+ande|ni\s+hehe|amateka|inkuru|ubuzima|ibyerekeye|vyerekeye|ijanye|ajanye|bijanye|namafoto|n'?amafoto|amafoto|ifoto|ishiramo|ushiramwo|hamwe|arikumwe|bite\s+wewe|bite|uraho|umeze|umeze\s+gute|mwaramutse|mwiriwe|bwakeye|amahoro|amakuru|what\s+is|who\s+is|where\s+is|tell\s+me\s+about|explain|show\s+me|give\s+me|history\s+of|story\s+of|biography\s+of|with\s+photos?|with\s+images?|c'est\s+quoi|qui\s+est|parle[- ]moi\s+de|explique|histoire\s+de|histoire\s+d'|vie\s+de|biographie\s+de|avec\s+photos?|ni\s+nini|nieleze|eleza|historia\s+ya|hadithi\s+ya|maisha\s+ya|kuhusu|about|kuri|ibijyanye\s+na|iby'|ibya|vy'|vya|y'|bw'|by'|bwa|bya|rya|rwa|wa|w'|ya|yo|yu|za|z'|ku|mu|muri|na|no|ngo|ko|kuko|ubu|none|ejo|canke|ariko|gusa|la|le|les|de|du|des|et|the|for|and|from)\b"""),
                " "
            )
            .replace(Regex("""(?i)\by(?=(?:ubuzima|amateka|umubumbe|isi|ukwezi|izuba|inyenyeri|ikiyaga|afrika|afurika|amerika|iburundi|irwanda)\b)"""), "")
            .replace(Regex("""[?!.,;:"'()]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val words = cleaned.split(" ").filter { it.length >= 3 }
        if (words.isEmpty()) return null
        val queryCandidate = words.take(5).joinToString(" ")
        // Prevent pure greeting or noise tokens from querying Wikipedia/Wikimedia (e.g. "bite" returning "Spider bite")
        if (queryCandidate.equals("bite", ignoreCase = true) || queryCandidate.equals("wewe", ignoreCase = true)) {
            return null
        }
        return normalizeVisualTopic(queryCandidate)
    }

    /**
     * Strips Kirundi/French/English command prefixes ("ja kuri", "wandikire", "hamagara", "bwira")
     * from a recipient name string so the contact name is strictly the person's name (e.g. "Nade UTI").
     */
    fun stripContactCommandPrefixes(raw: String): String {
        return raw.trim()
            .replace(Regex("""(?i)\b(ja\s+kuri|jya\s+kuri|genda\s+kuri|va\s+kuri|go\s+to|navigate\s+to)\s+"""), " ")
            .replace(
                Regex("""(?i)\b(ja|jya|genda|go|va|kuri|ku|muri|mu|kwa|wa|na|yanje|yangu|yawe|yacu|mon|ma|mes|my|uyu|uno|uyo|urya|nawe|mwijwi|whatsapp|watsap|whatsap|wasap|facebook|fb|messenger|mesenger|messenja|wandikire|wandikite|wandikira|andikire|andikira|andikite|mwandikire|umwandikire|mumwandikire|ndamwandikire|nyandikira|nyandikire|rundikira|rungikira|umurungikire|ndungikira|subiza|musubize|ishura|ishure|reply|repondre|répondre|repond|jibu|mjibu|bwira|mbwira|umbwire|ubwire|umubwire|dis[- ]lui|mwambie|hamagara|mpamagarire|mumpamagarire|duhamagare|call|dial|ring|piga|mpigie|pigia|tuma|ubutumwa|ujumbe|message|msg|text|dm|inbox|chat|send|write|ecris|écris|envoie|to|for|inshuti|umuntu|umunywanyi|open|fungura|ugurura|fungua|please|tafadhali|ndagusaba|kora|on|via|using|with)\b"""),
                " "
            )
            .replace(Regex("""[?!.,;:"']+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun cleanYouTubeQuery(raw: String): String {
        var cleaned = raw.trim()
            .replace(Regex("""(?i)\b(genda\s+kuri|fungura|open|ouvre|go\s+to|kuri\s+youtube|muri\s+youtube|youtube)\b"""), " ")
            .replace(Regex("""(?i)\b(ururirimbo\s+rwa|ururirimbo\s+rwo|ururimbo\s+rwa|ururimbo\s+rwo|indirimbo\s+ya|indirimbo\s+y['']|akaririmbo\s+ka|akaririmbo\s+ko|song\s+of|music\s+by)\b"""), " ")
            .replace(Regex("""(?i)\b(ndonderera|curanga|shira|shirira|zana|zanira|rondera|shaka|play|search|find|bring|listen\s+to|ecoute|écoute)\b"""), " ")
            .replace(Regex("""[",.:;!?]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.equals("diamond", ignoreCase = true)) {
            cleaned = "Diamond Platnumz"
        }
        return cleaned.ifBlank { raw }
    }

    /**
     * Maps common Kirundi celestial/nature nouns so Wikipedia/Wikimedia & image generators
     * return crisp, accurate imagery instead of literal unknown tokens.
     */
    fun normalizeVisualTopic(raw: String): String {
        val trimmed = raw.trim()
        val low = trimmed.lowercase(Locale.ROOT)
            .replace("'", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return when (low) {
            "umubumbe wisi", "umubumbe w isi", "yumubumbe wisi", "umubumbe isi", "isi", "wisi", "w isi" -> "Planet Earth"
            "ukwezi" -> "Moon"
            "izuba" -> "Sun"
            "inyenyeri" -> "Stars galaxy"
            "ikiyaga tanganyika", "tanganyika" -> "Lake Tanganyika"
            else -> trimmed
        }
    }
}
