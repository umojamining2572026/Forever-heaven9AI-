package com.example.ai

import android.content.Context
import com.example.data.DolphinMemoryStore
import java.util.Locale
import org.json.JSONObject

data class ClarificationPrompt(
    val originalPrompt: String,
    val question: String,
    val suggestedReplies: List<String>,
    val language: String,
)

data class ToolLearningStats(
    val toolId: String,
    val successes: Int,
    val failures: Int,
    val lastRecoveryHint: String,
    val updatedAtMs: Long,
) {
    val successRatePercent: Int
        get() {
            val total = successes + failures
            return if (total <= 0) 100 else ((successes * 100) / total)
        }
}

/**
 * Provides pre-execution ambiguity detection (asking only necessary clarifying questions)
 * and adaptive learning from real task execution outcomes.
 */
object AgentClarifierAndLearner {
    private const val PREFS_NAME = "dolphin_agent_learning"
    private const val KEY_TOOL_STATS = "tool_stats_json_v1"

    private val PERSISTENT_RULE_PATTERNS = listOf(
        Regex("""(?i)\b(always|never|from now on|remember to|buri gihe|ntuze|kuva ubu|wibuke|toujours|jamais|désormais|desormais)\b"""),
    )

    private val VAGUE_STANDALONE = setOf(
        "do it", "run it", "start", "fix it", "check", "send", "help", "continue",
        "bikore", "kora", "tangura", "raba", "rungika", "fais-le", "lance", "commence", "envoie",
    )

    fun detectLanguageHint(text: String): String {
        val low = text.lowercase(Locale.ROOT)
        val frHits = listOf("bonjour", "merci", "s'il", "courriel", "envoyer", "ouvrir", "supprimer", "rappeler", "calendrier", "téléphone", "aujourd'hui", "demain")
            .count { low.contains(it) }
        val rnHits = listOf("mwaramutse", "mwiriwe", "amakuru", "ndagusaba", "kora", "fungura", "rungika", "andikira", "siba", "terefone", "ifoto", "ejo", "ubu")
            .count { low.contains(it) }
        return when {
            rnHits > frHits && rnHits > 0 -> "rn"
            frHits > rnHits && frHits > 0 -> "fr"
            else -> "en"
        }
    }

    /**
     * Checks if an instruction is genuinely underspecified so Dolphin asks 1 short
     * clarifying question instead of guessing blindly. Clear requests return null.
     */
    fun analyzeClarificationNeed(
        prompt: String,
        hasAttachment: Boolean = false,
        preferredLanguage: String = "auto",
    ): ClarificationPrompt? {
        val clean = prompt.trim()
        if (clean.isEmpty()) return null
        val low = clean.lowercase(Locale.ROOT)
        val lang = if (preferredLanguage in setOf("en", "rn", "fr")) preferredLanguage else detectLanguageHint(clean)

        // Persist explicit owner behavioral instructions into long-term memory
        // without blocking execution.
        if (clean.length >= 12 && PERSISTENT_RULE_PATTERNS.any { it.containsMatchIn(low) }) {
            return null
        }

        if (low in VAGUE_STANDALONE) {
            val q = when (lang) {
                "rn" -> "Ni igiki nyaco wipfuza ko nkora ubu (nk'ukurungika ubutumwa, gukora raporo, canke kugenzura terefone)?"
                "fr" -> "Quelle action précise souhaitez-vous que j'exécute maintenant (message, rapport, ou téléphone) ?"
                else -> "What exact task should I execute right now (send a message, build a report, or control an app)?"
            }
            return ClarificationPrompt(
                originalPrompt = clean,
                question = q,
                suggestedReplies = when (lang) {
                    "rn" -> listOf("Raba WhatsApp", "Kora raporo PDF", "Fungura Settings")
                    "fr" -> listOf("Vérifier WhatsApp", "Créer un rapport PDF", "Ouvrir Paramètres")
                    else -> listOf("Check notifications", "Create PDF summary", "Open Settings")
                },
                language = lang,
            )
        }

        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }

        // 1. Ambiguous message send without recipient or content
        val asksMessageSend = words.size <= 5 && listOf(
            "send message", "send a message", "send whatsapp", "text someone",
            "rungika ubutumwa", "andika ubutumwa", "envoyer un message", "envoyer whatsapp",
        ).any { low == it || low.startsWith("$it ") && !low.contains(" to ") && !low.contains(" kuri ") && !low.contains(" à ") }
        if (asksMessageSend) {
            val q = when (lang) {
                "rn" -> "Ushaka ndungikire nde ubu butumwa kandi nandikemwo iki?"
                "fr" -> "À qui dois-je envoyer ce message et quel texte écrire ?"
                else -> "Who should receive the message and what should it say?"
            }
            return ClarificationPrompt(
                originalPrompt = clean,
                question = q,
                suggestedReplies = emptyList(),
                language = lang,
            )
        }

        // 2. Ambiguous email send without address/subject
        val asksEmailWithoutTarget = words.size <= 4 && !low.contains("@") && listOf(
            "send email", "send an email", "write email", "email someone",
            "rungika email", "envoyer un email", "écrire un mail",
        ).any { low.contains(it) }
        if (asksEmailWithoutTarget) {
            val q = when (lang) {
                "rn" -> "Shiramwo aderese ya email (example@domain.com) n'ico nandika."
                "fr" -> "Quelle est l'adresse e-mail du destinataire et l'objet du message ?"
                else -> "What recipient email address and subject should I prepare?"
            }
            return ClarificationPrompt(
                originalPrompt = clean,
                question = q,
                suggestedReplies = emptyList(),
                language = lang,
            )
        }

        // 3. Ambiguous delete / wipe command without specific target
        val asksAmbiguousDelete = words.size <= 3 && !hasAttachment && listOf(
            "delete", "remove", "erase", "wipe", "siba", "kuraho", "supprimer",
        ).any { low == it || low == "$it it" || low == "$it file" || low == "$it that" }
        if (asksAmbiguousDelete) {
            val q = when (lang) {
                "rn" -> "Ni ikihe kintu nyaco ushaka ko nsiba? (Ntabwo nsiba ikintu ntarabimenya neza.)"
                "fr" -> "Quel élément exact voulez-vous supprimer ?"
                else -> "Which exact item or file do you want removed?"
            }
            return ClarificationPrompt(
                originalPrompt = clean,
                question = q,
                suggestedReplies = emptyList(),
                language = lang,
            )
        }

        // 4. Calendar/reminder missing both title and timing
        val asksVagueReminder = words.size <= 3 && listOf(
            "add event", "schedule", "remind me", "set reminder", "shyiraho gahunda", "ajoute un rappel", "planifier",
        ).any { low == it }
        if (asksVagueReminder) {
            val q = when (lang) {
                "rn" -> "Iyo gahunda yitwa gute kandi izoba ryari?"
                "fr" -> "Quel est le titre du rappel et pour quelle heure ?"
                else -> "What is the event title and when should I schedule it?"
            }
            return ClarificationPrompt(
                originalPrompt = clean,
                question = q,
                suggestedReplies = when (lang) {
                    "rn" -> listOf("Inama ejo 9:00", "Kwibutsa mu masaha 2")
                    "fr" -> listOf("Réunion demain à 9h", "Rappel dans 2 heures")
                    else -> listOf("Meeting tomorrow at 9 AM", "Reminder in 2 hours")
                },
                language = lang,
            )
        }

        return null
    }

    fun capturePersistentInstructionIfPresent(context: Context, prompt: String) {
        val clean = prompt.trim()
        if (clean.length < 12) return
        val low = clean.lowercase(Locale.ROOT)
        if (PERSISTENT_RULE_PATTERNS.any { it.containsMatchIn(low) }) {
            DolphinMemoryStore.recordUserInstruction(context, clean)
        }
    }

    fun recordToolOutcome(
        context: Context,
        toolId: String,
        success: Boolean,
        recoveryHint: String = "",
    ) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val root = runCatching {
            JSONObject(prefs.getString(KEY_TOOL_STATS, "{}") ?: "{}")
        }.getOrDefault(JSONObject())

        val prev = root.optJSONObject(toolId) ?: JSONObject()
        val okCount = prev.optInt("successes", 0) + if (success) 1 else 0
        val failCount = prev.optInt("failures", 0) + if (success) 0 else 1
        val hint = recoveryHint.trim().ifBlank { prev.optString("lastRecoveryHint", "") }.take(180)

        root.put(
            toolId,
            JSONObject().apply {
                put("successes", okCount)
                put("failures", failCount)
                put("lastRecoveryHint", hint)
                put("updatedAtMs", System.currentTimeMillis())
            },
        )
        prefs.edit().putString(KEY_TOOL_STATS, root.toString()).apply()
    }

    fun getAllToolStats(context: Context): Map<String, ToolLearningStats> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val root = runCatching {
            JSONObject(prefs.getString(KEY_TOOL_STATS, "{}") ?: "{}")
        }.getOrNull() ?: return emptyMap()

        val out = linkedMapOf<String, ToolLearningStats>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val o = root.optJSONObject(id) ?: continue
            out[id] = ToolLearningStats(
                toolId = id,
                successes = o.optInt("successes", 0),
                failures = o.optInt("failures", 0),
                lastRecoveryHint = o.optString("lastRecoveryHint"),
                updatedAtMs = o.optLong("updatedAtMs", 0L),
            )
        }
        return out
    }

    fun buildLearnedAdaptationNote(context: Context, toolId: String): String {
        val stat = getAllToolStats(context)[toolId] ?: return ""
        return buildString {
            append("Learned telemetry [$toolId]: ${stat.successRatePercent}% reliability (${stat.successes} ok / ${stat.failures} fail).")
            if (stat.lastRecoveryHint.isNotBlank()) {
                append(" Recovery note: ${stat.lastRecoveryHint}")
            }
        }
    }
}
