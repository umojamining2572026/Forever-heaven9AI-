package com.example.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "NewsAndMediaClient"
private const val DIRECT_TIMEOUT_MS = 10_000

data class NewsSearchResult(
    val summary: String,
    val media: RichMediaPayload,
    val modelUsed: String,
)

class NewsAndMediaClient(
    private val backendClient: RenderBackendClient,
) {
    /**
     * Fetches real current news with photos and video search links.
     * Uses Render `/api/news` first, and gracefully falls back to direct public Google News RSS
     * + Wikipedia thumbnails if the backend hasn't been redeployed yet.
     */
    suspend fun fetchNewsWithMedia(
        query: String,
        preferredLanguage: String = "rn",
    ): NewsSearchResult = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim().ifBlank { "Burundi Africa world news" }
        val backendResult = runCatching {
            val payload = JSONObject().apply {
                put("query", cleanQuery)
                put("language", preferredLanguage)
            }
            val raw = backendClient.postJson(
                endpointPath = RenderBackendClient.NEWS_ENDPOINT,
                payload = payload,
                readTimeoutMs = 22_000,
            )
            parseBackendNewsResponse(raw, cleanQuery)
        }.onFailure { err ->
            Log.w(TAG, "Backend /api/news unavailable, using direct RSS/media fallback", err)
        }.getOrNull()

        if (backendResult != null && (backendResult.media.articles.isNotEmpty() || backendResult.summary.isNotBlank())) {
            return@withContext backendResult
        }

        // Direct fallback: real Google News RSS + real Wikipedia photo thumbnails
        val articles = fetchGoogleNewsRss(cleanQuery, preferredLanguage)
        val enrichedArticles = coroutineScope {
            articles.take(6).mapIndexed { idx, article ->
                async {
                    if (article.imageUrl.startsWith("https://") || idx >= 4) {
                        article
                    } else {
                        val thumb = fetchWikipediaThumbnailForQuery(
                            article.title.substringBefore(" - ").take(80),
                            preferredLanguage,
                        )
                        if (!thumb.isNullOrBlank()) article.copy(imageUrl = thumb) else article
                    }
                }
            }.awaitAll()
        }

        val topicPhotos = fetchDirectPhotos(cleanQuery, preferredLanguage, limit = 4)
        val articlePhotos = enrichedArticles.mapNotNull { a ->
            a.imageUrl.takeIf { it.startsWith("https://") }?.let { url ->
                WebPhotoItem(title = a.title, imageUrl = url, pageUrl = a.url, source = a.source)
            }
        }
        val combinedPhotos = (articlePhotos + topicPhotos).distinctBy { it.imageUrl }.take(6)
        val videoSearchUrl = buildYouTubeSearchUrl("$cleanQuery news")

        val summary = if (enrichedArticles.isNotEmpty()) {
            buildString {
                appendLine("Aya ni amakuru agezweho kuri \"$cleanQuery\":")
                enrichedArticles.take(5).forEachIndexed { i, art ->
                    val src = if (art.source.isNotBlank()) " (${art.source})" else ""
                    appendLine("${i + 1}. ${art.title}$src")
                }
                append("\nFyonda kuri \"Soma\" canke \"Video\" hasi kugira urabe ifoto, inkuru yose na video!")
            }.trim()
        } else {
            "Sinashoboye kuronka amakuru mashya kuri \"$cleanQuery\" ubu. Suzuma internet canke ufyonde kuri Video hasi."
        }

        NewsSearchResult(
            summary = summary,
            media = RichMediaPayload(
                images = combinedPhotos,
                articles = enrichedArticles,
                videoSearchUrl = videoSearchUrl,
                videoQuery = "$cleanQuery news",
            ),
            modelUsed = "live-news-rss",
        )
    }

    /**
     * Fetches real illustrative HTTPS photos for any question or topic.
     */
    suspend fun fetchRelatedPhotos(
        query: String,
        preferredLanguage: String = "rn",
        limit: Int = 3,
    ): List<WebPhotoItem> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 3) return@withContext emptyList()

        val fromBackend = runCatching {
            val payload = JSONObject().apply {
                put("query", cleanQuery)
                put("language", preferredLanguage)
                put("limit", limit)
            }
            val raw = backendClient.postJson(
                endpointPath = RenderBackendClient.MEDIA_SEARCH_ENDPOINT,
                payload = payload,
                readTimeoutMs = 6_000,
            )
            parseImagesArray(JSONObject(raw).optJSONArray("images"))
        }.getOrNull()

        if (!fromBackend.isNullOrEmpty()) return@withContext fromBackend.take(limit)

        fetchDirectPhotos(cleanQuery, preferredLanguage, limit = limit)
    }

    private fun parseBackendNewsResponse(raw: String, fallbackQuery: String): NewsSearchResult {
        val obj = JSONObject(raw)
        val summary = obj.optString("summary").trim()
        val images = parseImagesArray(obj.optJSONArray("images"))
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
                videoUrl = o.optString("videoUrl").trim().ifBlank { buildYouTubeSearchUrl(title) },
            )
        }
        val videoSearchUrl = obj.optString("videoSearchUrl").trim()
            .ifBlank { buildYouTubeSearchUrl("$fallbackQuery news") }
        val modelUsed = obj.optString("model").trim().ifBlank { "live-news" }
        return NewsSearchResult(
            summary = summary,
            media = RichMediaPayload(
                images = images,
                articles = articles,
                videoSearchUrl = videoSearchUrl,
                videoQuery = fallbackQuery,
            ),
            modelUsed = modelUsed,
        )
    }

    private fun fetchGoogleNewsRss(query: String, preferredLanguage: String): List<NewsArticleItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val (hl, gl, ceid) = when (preferredLanguage.lowercase()) {
            "fr", "rn" -> Triple("fr", "FR", "FR:fr")
            else -> Triple("en-US", "US", "US:en")
        }
        val rssUrl = "https://news.google.com/rss/search?q=$encoded&hl=$hl&gl=$gl&ceid=$ceid"
        val xml = httpGetText(rssUrl) ?: return emptyList()

        val items = mutableListOf<NewsArticleItem>()
        val itemRegex = Regex("""<item>([\s\S]*?)</item>""")
        val titleRegex = Regex("""<title>(?:<!\[CDATA\[)?([\s\S]*?)(?:]]>)?</title>""")
        val linkRegex = Regex("""<link>([\s\S]*?)</link>""")
        val pubDateRegex = Regex("""<pubDate>([\s\S]*?)</pubDate>""")
        val sourceRegex = Regex("""<source[^>]*>([\s\S]*?)</source>""")
        val mediaImgRegex = Regex("""(?:url|src)=["'](https://[^"']+\.(?:jpg|jpeg|png|webp)[^"']*)["']""", RegexOption.IGNORE_CASE)

        for (match in itemRegex.findAll(xml).take(6)) {
            val block = match.groupValues[1]
            val titleRaw = decodeXmlEntities(titleRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            if (titleRaw.isBlank()) continue
            val link = decodeXmlEntities(linkRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            val pubDate = decodeXmlEntities(pubDateRegex.find(block)?.groupValues?.get(1).orEmpty())
                .trim().take(22)
            val source = decodeXmlEntities(sourceRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            val imageUrl = mediaImgRegex.find(block)?.groupValues?.get(1).orEmpty().trim()
            items.add(
                NewsArticleItem(
                    title = titleRaw,
                    source = source,
                    publishedAt = pubDate,
                    url = link,
                    imageUrl = imageUrl,
                    videoUrl = buildYouTubeSearchUrl(titleRaw.substringBefore(" - ")),
                )
            )
        }
        return items
    }

    private fun fetchDirectPhotos(query: String, preferredLanguage: String, limit: Int): List<WebPhotoItem> {
        val langHost = if (preferredLanguage.lowercase() == "fr") "fr.wikipedia.org" else "en.wikipedia.org"
        val results = queryWikipediaPhotos(langHost, query, limit)
        if (results.isNotEmpty() || langHost == "en.wikipedia.org") return results
        return queryWikipediaPhotos("en.wikipedia.org", query, limit)
    }

    private fun fetchWikipediaThumbnailForQuery(query: String, preferredLanguage: String): String? {
        return fetchDirectPhotos(query, preferredLanguage, limit = 1).firstOrNull()?.imageUrl
    }

    private fun queryWikipediaPhotos(host: String, query: String, limit: Int): List<WebPhotoItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://$host/w/api.php?action=query&generator=search&gsrsearch=$encoded&gsrlimit=$limit&prop=pageimages|info&inprop=url&piprop=thumbnail&pithumbsize=720&format=json&origin=*"
        val body = httpGetText(url) ?: return emptyList()
        return runCatching {
            val pagesObj = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
            val list = mutableListOf<WebPhotoItem>()
            val keys = pagesObj.keys()
            while (keys.hasNext()) {
                val page = pagesObj.optJSONObject(keys.next()) ?: continue
                val thumb = page.optJSONObject("thumbnail")?.optString("source").orEmpty().trim()
                if (!thumb.startsWith("https://")) continue
                val title = page.optString("title").trim()
                val fullUrl = page.optString("fullurl").trim()
                list.add(
                    WebPhotoItem(
                        title = title,
                        imageUrl = thumb,
                        pageUrl = fullUrl,
                        source = "Wikipedia",
                    )
                )
            }
            list.take(limit)
        }.getOrDefault(emptyList())
    }

    private fun httpGetText(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = DIRECT_TIMEOUT_MS
                readTimeout = DIRECT_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "DolphinApp/1.0 (Android)")
                setRequestProperty("Accept", "application/json, application/rss+xml, text/xml")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeXmlEntities(raw: String): String =
        raw.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")

    companion object {
        fun parseImagesArray(arr: JSONArray?): List<WebPhotoItem> {
            if (arr == null) return emptyList()
            val out = mutableListOf<WebPhotoItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("imageUrl").ifBlank { o.optString("url") }.trim()
                if (!url.startsWith("https://")) continue
                out.add(
                    WebPhotoItem(
                        title = o.optString("title").trim(),
                        imageUrl = url,
                        pageUrl = o.optString("pageUrl").trim(),
                        source = o.optString("source").trim(),
                    )
                )
            }
            return out
        }

        fun buildYouTubeSearchUrl(query: String): String {
            val encoded = URLEncoder.encode(query.trim().ifBlank { "latest news" }, "UTF-8")
            return "https://www.youtube.com/results?search_query=$encoded"
        }

        fun openExternalUrl(context: Context, rawUrl: String): Boolean {
            val clean = rawUrl.trim()
            if (!clean.startsWith("https://") && !clean.startsWith("http://")) return false
            return runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}
