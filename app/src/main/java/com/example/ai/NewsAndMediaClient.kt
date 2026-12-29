package com.example.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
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

private data class NewsFeedSource(
    val name: String,
    val url: String,
    val isRegionalKirundi: Boolean = false,
)

class NewsAndMediaClient(
    private val backendClient: RenderBackendClient,
) {
    /**
     * Pulls real current news in parallel from MULTIPLE global & African news platforms
     * (BBC Gahuza, BBC Afrique, BBC World, RFI Afrique, France 24, Al Jazeera, Google News),
     * then explains the stories clearly in Kirundi (or preferredLanguage).
     */
    suspend fun fetchNewsWithMedia(
        query: String,
        preferredLanguage: String = "rn",
    ): NewsSearchResult = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim().ifBlank { "Burundi Africa world news" }
        val targetLang = preferredLanguage.ifBlank { "rn" }
        val langLabel = when (targetLang.lowercase(Locale.ROOT)) {
            "fr" -> "French"
            "en" -> "English"
            "sw" -> "Swahili"
            else -> "Kirundi"
        }

        // 1. Fetch live feeds from ALL platforms directly in parallel + optional Render /api/news
        val directArticles = fetchMultiSourceNews(cleanQuery, targetLang)
        val backendResult = if (directArticles.size < 4) {
            runCatching {
                val payload = JSONObject().apply {
                    put("query", cleanQuery)
                    put("language", targetLang)
                }
                val raw = backendClient.postJson(
                    endpointPath = RenderBackendClient.NEWS_ENDPOINT,
                    payload = payload,
                    readTimeoutMs = 18_000,
                )
                parseBackendNewsResponse(raw, cleanQuery)
            }.onFailure { err ->
                Log.w(TAG, "Backend /api/news unavailable, continuing with multi-source RSS", err)
            }.getOrNull()
        } else {
            null
        }

        val mergedArticles = (directArticles + backendResult?.media?.articles.orEmpty())
            .distinctBy { normalizeTitleKey(it.title) }
            .take(10)

        // 2. Enrich top articles with real HTTPS thumbnails
        val enrichedArticles = coroutineScope {
            mergedArticles.mapIndexed { idx, article ->
                async {
                    if (article.imageUrl.startsWith("https://") || idx >= 5) {
                        article
                    } else {
                        val thumb = fetchWikipediaThumbnailForQuery(
                            article.title.substringBefore(" - ").take(80),
                            targetLang,
                        )
                        if (!thumb.isNullOrBlank()) article.copy(imageUrl = thumb) else article
                    }
                }
            }.awaitAll()
        }

        val topicPhotos = fetchDirectPhotos(cleanQuery, targetLang, limit = 4)
        val articlePhotos = enrichedArticles.mapNotNull { a ->
            a.imageUrl.takeIf { it.startsWith("https://") }?.let { url ->
                WebPhotoItem(title = a.title, imageUrl = url, pageUrl = a.url, source = a.source)
            }
        }
        val combinedPhotos = (articlePhotos + topicPhotos + backendResult?.media?.images.orEmpty())
            .distinctBy { it.imageUrl }
            .take(8)
        val videoSearchUrl = buildYouTubeSearchUrl("$cleanQuery news")

        // 3. Always explain all multi-source headlines clearly in Kirundi (via Render /api/chat)
        val aiKirundiSummary = if (enrichedArticles.isNotEmpty()) {
            explainHeadlinesInLanguage(
                query = cleanQuery,
                articles = enrichedArticles.take(8),
                langLabel = langLabel,
            )
        } else {
            null
        }

        val usedSources = enrichedArticles.map { it.source }.filter { it.isNotBlank() }.distinct()
        val summary = when {
            !aiKirundiSummary.isNullOrBlank() -> aiKirundiSummary
            backendResult != null && backendResult.summary.isNotBlank() -> backendResult.summary
            enrichedArticles.isNotEmpty() -> buildString {
                val srcLabel = if (usedSources.isNotEmpty()) " (${usedSources.joinToString(", ")})" else ""
                appendLine("Amakuru agezweho avuye ku mbuga zitandukanye$srcLabel:")
                enrichedArticles.take(8).forEachIndexed { i, art ->
                    val src = if (art.source.isNotBlank()) " [${art.source}]" else ""
                    appendLine("${i + 1}. ${art.title}$src")
                }
                append("\nFyonda kuri \"Soma\" canke \"Video\" hasi kugira urabe inkuru yose, ifoto na video!")
            }.trim()
            else -> "Sinashoboye kuronka amakuru mashya kuri \"$cleanQuery\" ubu. Suzuma internet canke ufyonde kuri Video hasi."
        }

        NewsSearchResult(
            summary = summary,
            media = RichMediaPayload(
                images = combinedPhotos,
                articles = enrichedArticles,
                videoSearchUrl = videoSearchUrl,
                videoQuery = "$cleanQuery news",
            ),
            modelUsed = if (!aiKirundiSummary.isNullOrBlank()) "multi-source+kirundi-ai" else "multi-source-rss",
        )
    }

    private suspend fun explainHeadlinesInLanguage(
        query: String,
        articles: List<NewsArticleItem>,
        langLabel: String,
    ): String? = runCatching {
        val sourcesLine = articles.map { it.source }.filter { it.isNotBlank() }.distinct().joinToString(", ")
        val listBlock = articles.mapIndexed { idx, a ->
            "${idx + 1}. [${a.source.ifBlank { "News" }}] ${a.title} (${a.publishedAt})"
        }.joinToString("\n")
        val prompt = buildString {
            appendLine("Summarize and clearly EXPLAIN these REAL current news headlines strictly in natural $langLabel (Kirundi if requested).")
            appendLine("Sources gathered: $sourcesLine")
            appendLine("Topic: $query")
            appendLine("Rules:")
            appendLine("- Give 6 to 8 short numbered items.")
            appendLine("- For EACH item, name its source in brackets (e.g. [BBC Gahuza], [RFI], [France 24], [Al Jazeera], [BBC World], [Google News]) and explain what happened in simple, clear $langLabel.")
            appendLine("- Do NOT invent facts beyond what is written in the headlines.")
            appendLine("- NEVER say you are an AI or bot.")
            appendLine("Headlines:")
            append(listBlock)
        }
        val raw = backendClient.postJson(
            endpointPath = RenderBackendClient.CHAT_ENDPOINT,
            payload = JSONObject().apply {
                put("prompt", prompt)
                put(
                    "systemPrompt",
                    "You are a clear, trustworthy news anchor explaining world and African news in fluent $langLabel. Only state facts present in the provided headlines."
                )
                put("language", langLabel)
            },
            readTimeoutMs = 20_000,
        )
        ChatIntentDetector.sanitizeHumanReply(
            RenderBackendClient.extractTextFromResponse(raw)
        ).trim().takeIf { it.length >= 25 }
    }.onFailure { err ->
        Log.w(TAG, "Kirundi news explanation fallback to multi-source headlines", err)
    }.getOrNull()

    /**
     * Fetches real RSS feeds from multiple platforms in parallel and blends diverse sources.
     */
    private suspend fun fetchMultiSourceNews(
        query: String,
        preferredLanguage: String,
    ): List<NewsArticleItem> = coroutineScope {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val isGeneralQuery = isGeneralDailyNewsQuery(query)

        val sources = buildList {
            // 1. Targeted Google News searches (FR & EN)
            add(
                NewsFeedSource(
                    name = "Google News FR",
                    url = "https://news.google.com/rss/search?q=$encoded&hl=fr&gl=FR&ceid=FR:fr",
                )
            )
            add(
                NewsFeedSource(
                    name = "Google News EN",
                    url = "https://news.google.com/rss/search?q=$encoded&hl=en-US&gl=US&ceid=US:en",
                )
            )
            // 2. Trusted African, Regional Kirundi/Kinyarwanda, & Global News Platforms
            add(NewsFeedSource(name = "BBC Gahuza", url = "https://www.bbc.com/gahuza/index.xml", isRegionalKirundi = true))
            add(NewsFeedSource(name = "BBC Afrique", url = "https://www.bbc.com/afrique/index.xml"))
            add(NewsFeedSource(name = "RFI Afrique", url = "https://www.rfi.fr/fr/afrique/rss"))
            add(NewsFeedSource(name = "France 24", url = "https://www.france24.com/fr/rss"))
            add(NewsFeedSource(name = "BBC World", url = "https://feeds.bbci.co.uk/news/world/rss.xml"))
            add(NewsFeedSource(name = "Al Jazeera", url = "https://www.aljazeera.com/xml/rss/all.xml"))
        }

        val perSource = sources.map { source ->
            async {
                val items = parseRssFeed(source.url, source.name, maxItems = 5)
                source to items
            }
        }.awaitAll()

        val queryTokens = query.lowercase(Locale.ROOT)
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 4 && it !in GENERAL_NEWS_STOPWORDS }

        val ranked = mutableListOf<NewsArticleItem>()
        if (isGeneralQuery || queryTokens.isEmpty()) {
            // Round-robin pick from ALL platforms so user sees Burundi + Africa + World from every source!
            val buckets = perSource
                .sortedByDescending { it.first.isRegionalKirundi }
                .map { it.second.toMutableList() }
                .filter { it.isNotEmpty() }
            var round = 0
            while (ranked.size < 10 && round < 5) {
                for (bucket in buckets) {
                    if (bucket.isNotEmpty() && ranked.size < 10) {
                        ranked.add(bucket.removeAt(0))
                    }
                }
                round += 1
            }
        } else {
            // Topic search: prefer matching headlines first across all sources, then Google News results
            val all = perSource.flatMap { (src, items) ->
                items.map { item ->
                    val low = item.title.lowercase(Locale.ROOT)
                    val hits = queryTokens.count { low.contains(it) }
                    val boost = when {
                        src.name.startsWith("Google News") -> 2
                        src.isRegionalKirundi -> 2
                        else -> 0
                    }
                    Triple(hits + boost, item, hits)
                }
            }
            val matched = all
                .filter { it.third > 0 || it.second.source.startsWith("Google News") }
                .sortedByDescending { it.first }
                .map { it.second }
            ranked.addAll(matched.take(10))
            if (ranked.size < 4) {
                ranked.addAll(
                    all.sortedByDescending { it.first }
                        .map { it.second }
                        .take(8)
                )
            }
        }

        // Prioritize Kirundi/BBC Gahuza neatly while preserving multi-source diversity
        val seen = mutableSetOf<String>()
        ranked.filter { item -> seen.add(normalizeTitleKey(item.title)) }
            .sortedByDescending { if (preferredLanguage.lowercase(Locale.ROOT) == "rn" && it.source == "BBC Gahuza") 1 else 0 }
            .take(10)
    }

    private fun isGeneralDailyNewsQuery(query: String): Boolean {
        val low = query.lowercase(Locale.ROOT)
        return low.contains("burundi africa") ||
            low.contains("world news") ||
            low.contains("actualites aujourd") ||
            low.contains("habari leo") ||
            low.contains("amakuru") ||
            low.contains("today")
    }

    private fun normalizeTitleKey(raw: String): String =
        raw.substringBefore(" - ").lowercase(Locale.ROOT).replace(Regex("""[^a-z0-9]"""), "").take(48)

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

    private fun parseRssFeed(rssUrl: String, defaultSourceName: String, maxItems: Int): List<NewsArticleItem> {
        val xml = httpGetText(rssUrl) ?: return emptyList()
        val items = mutableListOf<NewsArticleItem>()
        val itemRegex = Regex("""<item[\s\S]*?>([\s\S]*?)</item>""")
        val titleRegex = Regex("""<title>(?:<!\[CDATA\[)?([\s\S]*?)(?:]]>)?</title>""")
        val linkRegex = Regex("""<link>(?:<!\[CDATA\[)?([\s\S]*?)(?:]]>)?</link>""")
        val pubDateRegex = Regex("""<pubDate>(?:<!\[CDATA\[)?([\s\S]*?)(?:]]>)?</pubDate>""")
        val sourceRegex = Regex("""<source[^>]*>(?:<!\[CDATA\[)?([\s\S]*?)(?:]]>)?</source>""")
        val mediaImgRegex = Regex("""(?:url|src)=["'](https://[^"']+\.(?:jpg|jpeg|png|webp)[^"']*)["']""", RegexOption.IGNORE_CASE)

        for (match in itemRegex.findAll(xml).take(maxItems)) {
            val block = match.groupValues[1]
            val titleRaw = decodeXmlEntities(titleRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            if (titleRaw.isBlank()) continue
            val link = decodeXmlEntities(linkRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            val pubDate = decodeXmlEntities(pubDateRegex.find(block)?.groupValues?.get(1).orEmpty())
                .trim().take(22)
            val parsedSource = decodeXmlEntities(sourceRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            val source = parsedSource.ifBlank { defaultSourceName }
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
        val primaryHost = if (preferredLanguage.lowercase(Locale.ROOT) == "fr") "fr.wikipedia.org" else "en.wikipedia.org"
        val primary = queryWikipediaPhotos(primaryHost, query, limit)
        val merged = primary.toMutableList()
        if (merged.size < limit && primaryHost != "en.wikipedia.org") {
            merged.addAll(queryWikipediaPhotos("en.wikipedia.org", query, limit))
        }
        if (merged.size < limit) {
            merged.addAll(queryWikimediaCommonsPhotos(query, limit))
        }
        return merged.distinctBy { it.imageUrl }.take(limit)
    }

    private fun fetchWikipediaThumbnailForQuery(query: String, preferredLanguage: String): String? {
        return fetchDirectPhotos(query, preferredLanguage, limit = 1).firstOrNull()?.imageUrl
    }

    private fun queryWikipediaPhotos(host: String, query: String, limit: Int): List<WebPhotoItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://$host/w/api.php?action=query&generator=search&gsrsearch=$encoded&gsrlimit=${limit.coerceAtLeast(4)}&prop=pageimages|info&inprop=url&piprop=thumbnail&pithumbsize=1024&format=json&origin=*"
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

    private fun queryWikimediaCommonsPhotos(query: String, limit: Int): List<WebPhotoItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$encoded&gsrlimit=${limit.coerceAtLeast(4)}&prop=imageinfo&iiprop=url|mime&iiurlwidth=1024&format=json&origin=*"
        val body = httpGetText(url) ?: return emptyList()
        return runCatching {
            val pagesObj = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
            val list = mutableListOf<WebPhotoItem>()
            val keys = pagesObj.keys()
            while (keys.hasNext()) {
                val page = pagesObj.optJSONObject(keys.next()) ?: continue
                val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                val mime = info.optString("mime").lowercase(Locale.ROOT)
                if (!mime.startsWith("image/jpeg") && !mime.startsWith("image/png") && !mime.startsWith("image/webp")) {
                    continue
                }
                val thumb = info.optString("thumburl").ifBlank { info.optString("url") }.trim()
                if (!thumb.startsWith("https://")) continue
                val rawTitle = page.optString("title").removePrefix("File:").substringBeforeLast('.').replace('_', ' ').trim()
                val pageUrl = info.optString("descriptionurl").trim()
                list.add(
                    WebPhotoItem(
                        title = rawTitle.take(80),
                        imageUrl = thumb,
                        pageUrl = pageUrl,
                        source = "Wikimedia Commons",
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
                setRequestProperty("Accept", "application/json, application/rss+xml, text/xml, application/xml")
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
        private val GENERAL_NEWS_STOPWORDS = setOf(
            "news", "today", "latest", "actualites", "actualite", "aujourd", "habari", "amakuru", "world", "africa",
        )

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
