package com.example.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class KnowledgeItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val content: String,
    val sourceLabel: String = "Local Note / User Provided",
    val sourceUrl: String = "",
    val savedAtMs: Long = System.currentTimeMillis(),
) {
    fun freshnessLabel(): String {
        val ageDays = ((System.currentTimeMillis() - savedAtMs) / (1000L * 60 * 60 * 24)).coerceAtLeast(0L)
        return when {
            ageDays == 0L -> "Gishasha (Uyu musi)"
            ageDays <= 7L -> "Igihe c'ubu (iminsi $ageDays)"
            ageDays <= 30L -> "C'indwi zishize (iminsi $ageDays)"
            else -> "Gikuru (iminsi $ageDays)"
        }
    }

    fun formattedDate(): String =
        SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(savedAtMs))
}

/**
 * Searchable local knowledge and research library.
 * Stores real user-saved documents, verified source URLs, and summaries with timestamps.
 * Never invents citations or claims web searches occurred when they did not.
 */
object KnowledgeLibraryStore {
    private const val PREFS_NAME = "dolphin_knowledge_library"
    private const val KEY_ITEMS = "knowledge_items_json"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAll(context: Context): List<KnowledgeItem> {
        val raw = prefs(context).getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    val content = o.optString("content").trim()
                    if (title.isBlank() && content.isBlank()) continue
                    add(
                        KnowledgeItem(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            title = title.ifBlank { content.take(40) },
                            content = content,
                            sourceLabel = o.optString("sourceLabel").ifBlank { "Local" },
                            sourceUrl = o.optString("sourceUrl").trim(),
                            savedAtMs = o.optLong("savedAtMs", System.currentTimeMillis()),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun search(context: Context, query: String): List<KnowledgeItem> {
        val q = query.trim().lowercase(Locale.ROOT)
        val all = getAll(context)
        if (q.isBlank()) return all
        return all.filter {
            it.title.lowercase(Locale.ROOT).contains(q) ||
                it.content.lowercase(Locale.ROOT).contains(q) ||
                it.sourceLabel.lowercase(Locale.ROOT).contains(q) ||
                it.sourceUrl.lowercase(Locale.ROOT).contains(q)
        }
    }

    fun add(
        context: Context,
        title: String,
        content: String,
        sourceLabel: String = "Local Note / Document",
        sourceUrl: String = "",
    ): List<KnowledgeItem> {
        val cleanContent = content.trim().take(6000)
        val cleanTitle = title.trim().ifBlank { cleanContent.take(50) }.take(120)
        if (cleanContent.isBlank() && cleanTitle.isBlank()) return getAll(context)
        val safeUrl = sourceUrl.trim().let {
            if (it.startsWith("https://") || it.startsWith("http://")) it.take(500) else ""
        }
        val list = getAll(context).toMutableList()
        list.add(
            0,
            KnowledgeItem(
                title = cleanTitle,
                content = cleanContent,
                sourceLabel = sourceLabel.trim().ifBlank { "Local" }.take(60),
                sourceUrl = safeUrl,
            )
        )
        save(context, list)
        return list
    }

    fun delete(context: Context, id: String): List<KnowledgeItem> {
        val list = getAll(context).filterNot { it.id == id }
        save(context, list)
        return list
    }

    private fun save(context: Context, list: List<KnowledgeItem>) {
        val arr = JSONArray()
        list.take(150).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("content", item.content)
                    put("sourceLabel", item.sourceLabel)
                    put("sourceUrl", item.sourceUrl)
                    put("savedAtMs", item.savedAtMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_ITEMS, arr.toString()).apply()
    }
}
