package com.example.ai

import java.util.Locale

private data class CachedAiEntry(
    val text: String,
    val modelUsed: String,
    val cachedAtMs: Long,
)

/**
 * Bounded in-memory LRU cache for reusable, deterministic AI responses.
 * Automatically skips time-sensitive, personal, image, and multi-turn queries.
 */
object AiResponseCache {
    private const val MAX_ENTRIES = 60
    private const val TTL_MS = 10 * 60 * 1000L

    private val NON_CACHEABLE_MARKERS = listOf(
        "today", "now", "news", "weather", "latest", "current", "price", "time", "date",
        "ubu", "none", "amakuru", "isaha", "itariki", "aujourd'hui", "maintenant",
        "remember", "wibuka", "my ", "yanje", "wanje", "zanje", "battery", "storage",
    )

    private val lock = Any()
    private val map = object : LinkedHashMap<String, CachedAiEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedAiEntry>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    var hits: Int = 0
        private set
    var misses: Int = 0
        private set

    fun isCacheable(prompt: String, hasImage: Boolean, historySize: Int): Boolean {
        if (hasImage || historySize > 2) return false
        val clean = prompt.trim()
        if (clean.length < 8 || clean.length > 260) return false
        val low = clean.lowercase(Locale.ROOT)
        return NON_CACHEABLE_MARKERS.none { low.contains(it) }
    }

    private fun buildKey(prompt: String, language: String, modelId: String): String =
        "${language.lowercase(Locale.ROOT)}|$modelId|${prompt.trim().lowercase(Locale.ROOT)}"

    fun get(prompt: String, language: String, modelId: String): Pair<String, String>? = synchronized(lock) {
        val key = buildKey(prompt, language, modelId)
        val entry = map[key]
        if (entry == null) {
            misses += 1
            return null
        }
        if (System.currentTimeMillis() - entry.cachedAtMs > TTL_MS) {
            map.remove(key)
            misses += 1
            return null
        }
        hits += 1
        return entry.text to entry.modelUsed
    }

    fun put(prompt: String, language: String, modelId: String, text: String, modelUsed: String) = synchronized(lock) {
        if (text.isBlank()) return
        map[buildKey(prompt, language, modelId)] = CachedAiEntry(
            text = text,
            modelUsed = modelUsed,
            cachedAtMs = System.currentTimeMillis(),
        )
    }

    fun size(): Int = synchronized(lock) { map.size }

    fun clear() = synchronized(lock) {
        map.clear()
        hits = 0
        misses = 0
    }
}
