package com.example.ai

import org.json.JSONArray
import org.json.JSONObject

const val RICH_MEDIA_BLOCK_LANGUAGE = "__dolphin_rich_media__"

data class WebPhotoItem(
    val title: String = "",
    val imageUrl: String = "",
    val pageUrl: String = "",
    val source: String = "",
)

data class NewsArticleItem(
    val title: String = "",
    val source: String = "",
    val publishedAt: String = "",
    val url: String = "",
    val imageUrl: String = "",
    val videoUrl: String = "",
)

data class RichMediaPayload(
    val images: List<WebPhotoItem> = emptyList(),
    val articles: List<NewsArticleItem> = emptyList(),
    val videoSearchUrl: String = "",
    val videoQuery: String = "",
) {
    fun isEmpty(): Boolean = images.isEmpty() && articles.isEmpty() && videoSearchUrl.isBlank()

    fun toCodeBlockMap(): Map<String, String> {
        val obj = JSONObject().apply {
            put("videoSearchUrl", videoSearchUrl)
            put("videoQuery", videoQuery)
            put(
                "images",
                JSONArray().apply {
                    images.take(8).forEach { img ->
                        put(
                            JSONObject()
                                .put("title", img.title)
                                .put("imageUrl", img.imageUrl)
                                .put("pageUrl", img.pageUrl)
                                .put("source", img.source)
                        )
                    }
                }
            )
            put(
                "articles",
                JSONArray().apply {
                    articles.take(8).forEach { a ->
                        put(
                            JSONObject()
                                .put("title", a.title)
                                .put("source", a.source)
                                .put("publishedAt", a.publishedAt)
                                .put("url", a.url)
                                .put("imageUrl", a.imageUrl)
                                .put("videoUrl", a.videoUrl)
                        )
                    }
                }
            )
        }
        return mapOf(
            "language" to RICH_MEDIA_BLOCK_LANGUAGE,
            "code" to obj.toString(),
        )
    }

    companion object {
        fun fromCodeBlocks(codeBlocks: List<Map<String, String>>): RichMediaPayload? {
            val raw = codeBlocks.firstOrNull { it["language"] == RICH_MEDIA_BLOCK_LANGUAGE }?.get("code")
                ?.takeIf { it.isNotBlank() } ?: return null
            return runCatching {
                val obj = JSONObject(raw)
                val imagesArr = obj.optJSONArray("images") ?: JSONArray()
                val images = (0 until imagesArr.length()).mapNotNull { i ->
                    val o = imagesArr.optJSONObject(i) ?: return@mapNotNull null
                    val imageUrl = o.optString("imageUrl").trim()
                    if (!imageUrl.startsWith("https://")) return@mapNotNull null
                    WebPhotoItem(
                        title = o.optString("title").trim(),
                        imageUrl = imageUrl,
                        pageUrl = o.optString("pageUrl").trim(),
                        source = o.optString("source").trim(),
                    )
                }
                val articlesArr = obj.optJSONArray("articles") ?: JSONArray()
                val articles = (0 until articlesArr.length()).mapNotNull { i ->
                    val o = articlesArr.optJSONObject(i) ?: return@mapNotNull null
                    val title = o.optString("title").trim()
                    if (title.isBlank()) return@mapNotNull null
                    NewsArticleItem(
                        title = title,
                        source = o.optString("source").trim(),
                        publishedAt = o.optString("publishedAt").trim(),
                        url = o.optString("url").trim(),
                        imageUrl = o.optString("imageUrl").trim(),
                        videoUrl = o.optString("videoUrl").trim(),
                    )
                }
                RichMediaPayload(
                    images = images,
                    articles = articles,
                    videoSearchUrl = obj.optString("videoSearchUrl").trim(),
                    videoQuery = obj.optString("videoQuery").trim(),
                ).takeIf { !it.isEmpty() }
            }.getOrNull()
        }
    }
}
