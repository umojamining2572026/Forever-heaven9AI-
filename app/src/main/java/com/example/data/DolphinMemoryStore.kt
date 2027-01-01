package com.example.data

import android.content.Context
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class MemoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val category: String = "Preference", // Preference | Personal | Business | Project | Context
    val content: String,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Owner-approved long-term memory store for AI Dolphin.
 * Supports viewing, adding, editing, deleting, and disabling memory completely.
 * Actively blocks saving passwords, PINs, API keys, or secrets.
 */
object DolphinMemoryStore {
    private const val PREFS_NAME = "dolphin_approved_memory"
    private const val KEY_ENABLED = "memory_enabled"
    private const val KEY_ITEMS_JSON = "memory_items_json"

    private val BLOCKED_SECRET_PATTERNS = listOf(
        "password", "passcode", "api_key", "apikey", "secret_key", "private key",
        "access_token", "refresh_token", "ijambo banga", "mot de passe", "pin code", "cvv",
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    private val SECRET_TOKEN_REGEX = Regex("(?i)\\b(?:sk-[a-z0-9]{16,}|ghp_[a-z0-9]{20,}|aiza[0-9a-z_-]{20,})\\b")

    fun containsSensitiveSecret(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        return BLOCKED_SECRET_PATTERNS.any { low.contains(it) } || SECRET_TOKEN_REGEX.containsMatchIn(text)
    }

    fun getAll(context: Context): List<MemoryEntry> {
        val raw = prefs(context).getString(KEY_ITEMS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val content = o.optString("content").trim()
                    if (content.isBlank()) continue
                    add(
                        MemoryEntry(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            category = o.optString("category").ifBlank { "Preference" },
                            content = content,
                            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun add(context: Context, category: String, content: String): Result<List<MemoryEntry>> {
        val clean = content.trim().take(360)
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Andika amakuru yo kubika."))
        if (containsSensitiveSecret(clean)) {
            return Result.failure(
                IllegalArgumentException("Umutekano: Ntibirekurwa kubika passwords, PIN, canke API keys muri Memory.")
            )
        }
        val list = getAll(context).toMutableList()
        list.add(0, MemoryEntry(category = category.ifBlank { "Preference" }, content = clean))
        save(context, list)
        return Result.success(list)
    }

    fun update(context: Context, id: String, content: String): Result<List<MemoryEntry>> {
        val clean = content.trim().take(360)
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Amakuru ntashobora kuba ubusa."))
        if (containsSensitiveSecret(clean)) {
            return Result.failure(
                IllegalArgumentException("Umutekano: Ntibirekurwa kubika passwords, PIN, canke API keys muri Memory.")
            )
        }
        val list = getAll(context).map {
            if (it.id == id) it.copy(content = clean, updatedAtMs = System.currentTimeMillis()) else it
        }
        save(context, list)
        return Result.success(list)
    }

    fun delete(context: Context, id: String): List<MemoryEntry> {
        val list = getAll(context).filterNot { it.id == id }
        save(context, list)
        return list
    }

    fun clearAll(context: Context) {
        prefs(context).edit().remove(KEY_ITEMS_JSON).apply()
    }

    fun recordConversationMemory(
        context: Context,
        userText: String,
        assistantText: String,
    ) {
        if (!isEnabled(context)) return
        val u = userText.trim().take(180)
        val a = assistantText.trim().take(200)
        if (u.length < 4 || a.isBlank()) return
        if (containsSensitiveSecret(u) || containsSensitiveSecret(a)) return

        val low = u.lowercase(Locale.ROOT)
        val isTrivial = low in setOf("hi", "hey", "ok", "okay", "sawa", "yego", "oya", "bye", "thanks", "murakoze")
        if (isTrivial) return

        val entryText = "Wabajije: \"$u\" -> Igisubizo: \"$a\""
        val list = getAll(context).toMutableList()
        if (list.firstOrNull()?.content == entryText) return
        list.add(0, MemoryEntry(category = "Conversation", content = entryText))

        saveTrimmed(context, list)
    }

    fun recordUserInstruction(context: Context, instruction: String) {
        if (!isEnabled(context)) return
        val clean = instruction.trim().take(280)
        if (clean.length < 6 || containsSensitiveSecret(clean)) return
        val list = getAll(context).toMutableList()
        if (list.any { it.category == "Instruction" && it.content.equals(clean, ignoreCase = true) }) return
        list.add(0, MemoryEntry(category = "Instruction", content = clean))
        saveTrimmed(context, list)
    }

    fun recordTaskResult(context: Context, goal: String, statusLabel: String, summary: String) {
        if (!isEnabled(context)) return
        val g = goal.trim().take(120)
        val s = summary.trim().take(200)
        if (g.isBlank() || containsSensitiveSecret(g) || containsSensitiveSecret(s)) return
        val entryText = "[$statusLabel] $g -> $s".take(340)
        val list = getAll(context).toMutableList()
        if (list.firstOrNull()?.content == entryText) return
        list.add(0, MemoryEntry(category = "TaskResult", content = entryText))
        saveTrimmed(context, list)
    }

    fun recordLearnedRule(context: Context, rule: String) {
        if (!isEnabled(context)) return
        val clean = rule.trim().take(260)
        if (clean.length < 6 || containsSensitiveSecret(clean)) return
        val list = getAll(context).toMutableList()
        if (list.any { it.category == "LearnedRule" && it.content.equals(clean, ignoreCase = true) }) return
        list.add(0, MemoryEntry(category = "LearnedRule", content = clean))
        saveTrimmed(context, list)
    }

    fun findResumableContext(context: Context, query: String): List<MemoryEntry> {
        if (!isEnabled(context)) return emptyList()
        val tokens = query.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .toSet()
        return getAll(context)
            .filter { it.category == "Project" || it.category == "TaskResult" || it.category == "Instruction" }
            .let { candidates ->
                if (tokens.isEmpty()) candidates.take(4)
                else candidates.sortedByDescending { entry ->
                    val low = entry.content.lowercase(Locale.ROOT)
                    tokens.count { low.contains(it) }
                }.take(5)
            }
    }

    private fun saveTrimmed(context: Context, list: List<MemoryEntry>) {
        val approved = list.filter { it.category != "Conversation" && it.category != "TaskResult" }.take(80)
        val taskResults = list.filter { it.category == "TaskResult" }.take(30)
        val convos = list.filter { it.category == "Conversation" }.take(50)
        save(context, approved + taskResults + convos)
    }

    fun search(context: Context, query: String, category: String? = null): List<MemoryEntry> {
        val q = query.trim().lowercase(Locale.ROOT)
        return getAll(context).filter { entry ->
            val catOk = category.isNullOrBlank() || category == "All" || entry.category.equals(category, ignoreCase = true)
            val qOk = q.isBlank() ||
                entry.content.lowercase(Locale.ROOT).contains(q) ||
                entry.category.lowercase(Locale.ROOT).contains(q)
            catOk && qOk
        }
    }

    fun exportJson(context: Context): String {
        val arr = JSONArray()
        getAll(context).forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("category", m.category)
                    put("content", m.content)
                    put("updatedAtMs", m.updatedAtMs)
                }
            )
        }
        return JSONObject().apply {
            put("exportedAtMs", System.currentTimeMillis())
            put("count", arr.length())
            put("items", arr)
        }.toString(2)
    }

    fun buildContextPrompt(context: Context, query: String = ""): String {
        if (!isEnabled(context)) return ""
        val items = getAll(context)
        if (items.isEmpty()) return ""

        val queryTokens = query.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .toSet()

        fun score(entry: MemoryEntry): Int {
            if (queryTokens.isEmpty()) return 0
            val text = entry.content.lowercase(Locale.ROOT)
            return queryTokens.count { text.contains(it) }
        }

        val approved = items.filter { it.category != "Conversation" && it.category != "TaskResult" }
            .sortedWith(compareByDescending<MemoryEntry> { score(it) }.thenByDescending { it.updatedAtMs })
            .take(12)

        val recentTaskResults = items.filter { it.category == "TaskResult" }
            .sortedWith(compareByDescending<MemoryEntry> { score(it) }.thenByDescending { it.updatedAtMs })
            .take(5)

        val recentConvos = items.filter { it.category == "Conversation" }
            .let { list ->
                if (queryTokens.isEmpty()) list.take(6)
                else {
                    val relevant = list.filter { score(it) > 0 }.sortedByDescending { score(it) }.take(4)
                    val newest = list.take(4)
                    (relevant + newest).distinctBy { it.id }.take(8)
                }
            }

        return buildString {
            if (approved.isNotEmpty()) {
                appendLine("Owner-approved facts, instructions & learned rules (ALWAYS follow these):")
                approved.forEach { appendLine("- [${it.category}] ${it.content}") }
            }
            if (recentTaskResults.isNotEmpty()) {
                appendLine("Previous task execution results (use for continuity & recovery):")
                recentTaskResults.forEach { appendLine("- ${it.content}") }
            }
            if (recentConvos.isNotEmpty()) {
                appendLine("Relevant conversation memory (remember and follow everything discussed):")
                recentConvos.forEach { appendLine("- ${it.content}") }
            }
        }.trim()
    }

    private fun save(context: Context, list: List<MemoryEntry>) {
        val arr = JSONArray()
        list.take(160).forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("category", m.category)
                    put("content", m.content)
                    put("updatedAtMs", m.updatedAtMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_ITEMS_JSON, arr.toString()).apply()
    }
}
