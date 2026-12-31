package com.example.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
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
        excludeArticleKeys: Set<String> = emptySet(),
        maxArticles: Int = 10,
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
        val directArticles = fetchMultiSourceNews(cleanQuery, targetLang, excludeArticleKeys)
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

        val mergedPool = (directArticles + backendResult?.media?.articles.orEmpty())
        val preferKirundi = targetLang.equals("rn", ignoreCase = true) || targetLang.equals("auto", ignoreCase = true) || targetLang.isBlank()
        val mergedArticles = selectFreshVariedArticles(
            candidates = mergedPool,
            seenKeys = excludeArticleKeys,
            limit = maxArticles.coerceIn(1, 12),
            preferKirundiSources = preferKirundi,
        )

        // 2. Fetch strictly topic-relevant photos (never blind Wikipedia guesses on full news headlines!)
        val topicPhotos = fetchDirectPhotos(cleanQuery, targetLang, limit = 4)
        val articlePhotos = mergedArticles.mapNotNull { a ->
            a.imageUrl.takeIf { isValidNewsPhotoUrl(it) }?.let { url ->
                WebPhotoItem(title = a.title, imageUrl = url, pageUrl = a.url, source = a.source)
            }
        }
        val filteredBackendPhotos = backendResult?.media?.images.orEmpty()
            .filter { isRelevantPhoto(cleanQuery, it.title, it.imageUrl) }

        // Assign real article thumbnails where present; leave unrelated headlines without fake photos
        val enrichedArticles = mergedArticles.map { article ->
            if (isValidNewsPhotoUrl(article.imageUrl)) {
                article
            } else {
                val matchThumb = topicPhotos.firstOrNull { isRelevantPhoto(article.title.substringBefore(" - "), it.title, it.imageUrl) }?.imageUrl
                if (!matchThumb.isNullOrBlank()) article.copy(imageUrl = matchThumb) else article
            }
        }

        // Prefer real RSS photos from matching articles first, then strictly relevant topic photos
        val combinedPhotos = (articlePhotos + topicPhotos + filteredBackendPhotos)
            .distinctBy { it.imageUrl }
            .take(6)
        val cleanVideoQuery = cleanQuery.trim()
        val videoSearchUrl = buildYouTubeSearchUrl(if (isGeneralDailyNewsQuery(cleanVideoQuery)) "$cleanVideoQuery news" else cleanVideoQuery)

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
            appendLine("- Focus STRICTLY on headlines that relate to the topic \"$query\". If a headline is unrelated, skip it.")
            appendLine("- Give up to 6 short numbered items (fewer if fewer relevant headlines exist).")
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
        excludeArticleKeys: Set<String> = emptySet(),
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
            // 2. Trusted Burundi, African, Regional Kirundi/Kinyarwanda, & Global News Platforms
            add(NewsFeedSource(name = "BBC Gahuza", url = "https://www.bbc.com/gahuza/index.xml", isRegionalKirundi = true))
            add(NewsFeedSource(name = "Iwacu Burundi", url = "https://www.iwacu-burundi.org/feed/", isRegionalKirundi = true))
            add(NewsFeedSource(name = "BBC Afrique", url = "https://www.bbc.com/afrique/index.xml"))
            add(NewsFeedSource(name = "RFI Afrique", url = "https://www.rfi.fr/fr/afrique/rss"))
            add(NewsFeedSource(name = "France 24", url = "https://www.france24.com/fr/rss"))
            add(NewsFeedSource(name = "France 24 EN", url = "https://www.france24.com/en/rss"))
            add(NewsFeedSource(name = "DW Africa", url = "https://rss.dw.com/xml/rss-en-africa"))
            add(NewsFeedSource(name = "Africanews", url = "https://www.africanews.com/feed/"))
            add(NewsFeedSource(name = "BBC World", url = "https://feeds.bbci.co.uk/news/world/rss.xml"))
            add(NewsFeedSource(name = "Al Jazeera", url = "https://www.aljazeera.com/xml/rss/all.xml"))
        }

        val perSource = sources.map { source ->
            async {
                val items = parseRssFeed(source.url, source.name, maxItems = 18)
                source to items
            }
        }.awaitAll()

        val queryTokens = extractTopicTokens(query)

        if (isGeneralQuery || queryTokens.isEmpty()) {
            val allItems = perSource.flatMap { it.second }
            val preferKirundi = preferredLanguage.equals("rn", ignoreCase = true) || preferredLanguage.equals("auto", ignoreCase = true) || preferredLanguage.isBlank()
            selectFreshVariedArticles(
                candidates = allItems,
                seenKeys = excludeArticleKeys,
                limit = 16,
                preferKirundiSources = preferKirundi,
            )
        } else {
            // Topic search: keep ONLY articles that genuinely match the requested topic or came from targeted Google News!
            // NEVER pad with random unrelated front-page headlines or force unmatched BBC Gahuza items to #1.
            val scored = perSource.flatMap { (src, items) ->
                items.map { item ->
                    val low = item.title.lowercase(Locale.ROOT)
                    val hits = queryTokens.count { token -> low.contains(token) }
                    val isTargeted = src.name.startsWith("Google News")
                    val priorityScore = (hits * 10) + (if (isTargeted) 4 else 0) + (if (src.isRegionalKirundi && hits > 0) 3 else 0)
                    Triple(priorityScore, item, hits)
                }
            }
            val matched = scored
                .filter { (_, item, hits) -> hits > 0 || item.source.startsWith("Google News") }
                .sortedWith(
                    compareByDescending<Triple<Int, NewsArticleItem, Int>> { it.third }
                        .thenByDescending { it.first }
                )
                .map { it.second }
            val seen = mutableSetOf<String>()
            matched.filter { item ->
                val key = articleDedupeKey(item)
                !excludeArticleKeys.contains(key) && seen.add(normalizeTitleKey(item.title))
            }.take(12)
        }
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
                .filter { isRelevantPhoto(cleanQuery, it.title, it.imageUrl) }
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
        val mediaImgRegex = Regex("""<(?:media:thumbnail|media:content|enclosure)[^>]*url=["'](https://[^"']+)["']""", RegexOption.IGNORE_CASE)
        val htmlImgRegex = Regex("""src=["'](https://[^"']+\.(?:jpg|jpeg|png|webp)[^"']*)["']""", RegexOption.IGNORE_CASE)

        for (match in itemRegex.findAll(xml).take(maxItems)) {
            val block = match.groupValues[1]
            val titleRaw = decodeXmlEntities(titleRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            if (titleRaw.isBlank()) continue
            val link = decodeXmlEntities(linkRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            val pubDate = decodeXmlEntities(pubDateRegex.find(block)?.groupValues?.get(1).orEmpty())
                .trim().take(32)
            val parsedSource = decodeXmlEntities(sourceRegex.find(block)?.groupValues?.get(1).orEmpty()).trim()
            val source = parsedSource.ifBlank { defaultSourceName }
            val rawMediaImg = mediaImgRegex.findAll(block)
                .map { decodeXmlEntities(it.groupValues[1]).trim() }
                .firstOrNull { isValidNewsPhotoUrl(it) }
                ?: htmlImgRegex.findAll(block)
                    .map { decodeXmlEntities(it.groupValues[1]).trim() }
                    .firstOrNull { isValidNewsPhotoUrl(it) }
                .orEmpty()
            items.add(
                NewsArticleItem(
                    title = titleRaw,
                    source = source,
                    publishedAt = pubDate,
                    url = link,
                    imageUrl = rawMediaImg,
                    videoUrl = buildYouTubeSearchUrl(titleRaw.substringBefore(" - ")),
                )
            )
        }
        return items
    }

    private fun fetchDirectPhotos(query: String, preferredLanguage: String, limit: Int): List<WebPhotoItem> {
        val clean = query.trim()
        if (clean.length < 3) return emptyList()
        val primaryHost = if (preferredLanguage.lowercase(Locale.ROOT) == "fr") "fr.wikipedia.org" else "en.wikipedia.org"
        val primary = queryWikipediaPhotos(primaryHost, clean, limit)
        val merged = primary.toMutableList()
        if (merged.size < limit && primaryHost != "en.wikipedia.org") {
            merged.addAll(queryWikipediaPhotos("en.wikipedia.org", clean, limit))
        }
        if (merged.size < limit) {
            merged.addAll(queryWikimediaCommonsPhotos(clean, limit))
        }
        return merged
            .distinctBy { it.imageUrl }
            .sortedByDescending { relevanceScore(clean, it.title) }
            .take(limit)
    }

    private fun queryWikipediaPhotos(host: String, query: String, limit: Int): List<WebPhotoItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val searchLimit = (limit * 3).coerceIn(6, 12)
        val url = "https://$host/w/api.php?action=query&generator=search&gsrsearch=$encoded&gsrlimit=$searchLimit&prop=pageimages|info&inprop=url&piprop=thumbnail&pithumbsize=1024&format=json&origin=*"
        val body = httpGetText(url) ?: return emptyList()
        return runCatching {
            val pagesObj = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
            val list = mutableListOf<Pair<Int, WebPhotoItem>>()
            val keys = pagesObj.keys()
            while (keys.hasNext()) {
                val page = pagesObj.optJSONObject(keys.next()) ?: continue
                val thumb = page.optJSONObject("thumbnail")?.optString("source").orEmpty().trim()
                val title = page.optString("title").trim()
                if (!isRelevantPhoto(query, title, thumb)) continue
                val fullUrl = page.optString("fullurl").trim()
                list.add(
                    relevanceScore(query, title) to WebPhotoItem(
                        title = title,
                        imageUrl = thumb,
                        pageUrl = fullUrl,
                        source = "Wikipedia",
                    )
                )
            }
            list.sortedByDescending { it.first }.map { it.second }.take(limit)
        }.getOrDefault(emptyList())
    }

    private fun queryWikimediaCommonsPhotos(query: String, limit: Int): List<WebPhotoItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val searchLimit = (limit * 3).coerceIn(6, 12)
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$encoded&gsrlimit=$searchLimit&prop=imageinfo&iiprop=url|mime&iiurlwidth=1024&format=json&origin=*"
        val body = httpGetText(url) ?: return emptyList()
        return runCatching {
            val pagesObj = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
            val list = mutableListOf<Pair<Int, WebPhotoItem>>()
            val keys = pagesObj.keys()
            while (keys.hasNext()) {
                val page = pagesObj.optJSONObject(keys.next()) ?: continue
                val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                val mime = info.optString("mime").lowercase(Locale.ROOT)
                if (!mime.startsWith("image/jpeg") && !mime.startsWith("image/png") && !mime.startsWith("image/webp")) {
                    continue
                }
                val thumb = info.optString("thumburl").ifBlank { info.optString("url") }.trim()
                val rawTitle = page.optString("title").removePrefix("File:").substringBeforeLast('.').replace('_', ' ').trim()
                if (!isRelevantPhoto(query, rawTitle, thumb)) continue
                val pageUrl = info.optString("descriptionurl").trim()
                list.add(
                    relevanceScore(query, rawTitle) to WebPhotoItem(
                        title = rawTitle.take(80),
                        imageUrl = thumb,
                        pageUrl = pageUrl,
                        source = "Wikimedia Commons",
                    )
                )
            }
            list.sortedByDescending { it.first }.map { it.second }.take(limit)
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
                useCaches = false
                setRequestProperty("User-Agent", "DolphinApp/1.0 (Android)")
                setRequestProperty("Accept", "application/json, application/rss+xml, text/xml, application/xml")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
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
            "news", "today", "latest", "actualites", "actualite", "aujourd", "habari", "amakuru", "inkuru",
            "world", "the", "and", "for", "from", "with", "about", "that", "this", "what", "who",
            "des", "les", "une", "sur", "dans", "pour", "avec", "par", "qui", "que",
            "kuri", "muri", "hamwe", "ya", "yo", "wa", "na", "mu", "ku", "vya", "rya", "rwa",
            "photo", "photos", "image", "images", "amafoto", "ifoto", "video",
        )

        private val JUNK_IMAGE_PATTERNS = listOf(
            ".svg", "commons-logo", "wikimedia-logo", "wiki-logo", "wikinews", "disambig",
            "question_book", "coat_of_arms", "coat of arms", "emblem", "seal_of", "signature",
            "flag_of", "flag of", "drapeau", "pictogram", "icon", "logo", "placeholder",
            "blank", "1x1", "pixel", "sprite", "avatar", "chart", "graph", "diagram",
            "location_map", "locator_map", "relief_map", "blank_map",
        )

        fun extractTopicTokens(rawQuery: String): List<String> =
            rawQuery.lowercase(Locale.ROOT)
                .split(Regex("""[^a-z0-9]+"""))
                .filter { it.length >= 3 && it !in GENERAL_NEWS_STOPWORDS }
                .distinct()

        fun isValidNewsPhotoUrl(url: String): Boolean {
            val clean = url.trim()
            if (!clean.startsWith("https://")) return false
            val low = clean.lowercase(Locale.ROOT)
            if (low.endsWith(".svg") || low.contains(".svg/")) return false
            if (listOf("1x1", "pixel", "sprite", "placeholder", "favicon", "commons-logo").any { low.contains(it) }) {
                return false
            }
            return true
        }

        fun relevanceScore(query: String, candidateTitle: String): Int {
            val tokens = extractTopicTokens(query)
            if (tokens.isEmpty()) return 0
            val lowTitle = candidateTitle.lowercase(Locale.ROOT)
            val hits = tokens.count { token ->
                Regex("""\b${Regex.escape(token)}""").containsMatchIn(lowTitle)
            }
            val exactBonus = if (lowTitle.trim() == query.trim().lowercase(Locale.ROOT)) 5 else 0
            return hits * 10 + exactBonus
        }

        fun isRelevantPhoto(query: String, candidateTitle: String, imageUrl: String): Boolean {
            if (!isValidNewsPhotoUrl(imageUrl)) return false
            val combined = "${candidateTitle.lowercase(Locale.ROOT)} ${imageUrl.lowercase(Locale.ROOT)}"
            if (JUNK_IMAGE_PATTERNS.any { combined.contains(it) }) return false
            val tokens = extractTopicTokens(query)
            if (tokens.isEmpty()) return true
            return relevanceScore(query, candidateTitle) >= 10
        }

        /**
         * Chooses the best primary link for the floating bubble's action button so tapping
         * it always opens the exact matched article (or a clean YouTube search for the topic).
         */
        fun resolvePrimaryAction(media: RichMediaPayload): Pair<String, String> {
            val firstArticleUrl = media.articles.firstOrNull {
                it.url.startsWith("https://") || it.url.startsWith("http://")
            }?.url.orEmpty()
            if (firstArticleUrl.isNotBlank()) {
                return firstArticleUrl to "Soma Inkuru"
            }
            val ytUrl = media.videoSearchUrl.takeIf { it.startsWith("https://") }.orEmpty()
            if (ytUrl.isNotBlank()) {
                return ytUrl to "Reba kuri YouTube"
            }
            return "" to ""
        }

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

        /**
         * Stable deduplication key for a news article combining normalized headline and clean URL path.
         */
        fun articleDedupeKey(article: NewsArticleItem): String {
            val normTitle = article.title
                .substringBefore(" - ")
                .lowercase(Locale.ROOT)
                .replace(Regex("""[^a-z0-9]"""), "")
                .take(64)
            if (normTitle.length >= 12) return "t:$normTitle"
            val cleanUrl = article.url.substringBefore('?').substringBefore('#').trim().lowercase(Locale.ROOT)
            if (cleanUrl.isNotBlank()) return "u:${cleanUrl.take(120)}"
            return "t:$normTitle"
        }

        /**
         * Parses standard RSS RFC-822 / ISO-8601 date strings into epoch millis for fresh-first sorting.
         */
        fun parseRssPubDateMillis(raw: String): Long {
            val s = raw.trim()
            if (s.isBlank()) return 0L
            val patterns = listOf(
                "EEE, dd MMM yyyy HH:mm:ss Z",
                "EEE, dd MMM yyyy HH:mm:ss z",
                "dd MMM yyyy HH:mm:ss Z",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ssZ",
                "yyyy-MM-dd'T'HH:mm:ss",
            )
            for (p in patterns) {
                val parsed = runCatching {
                    SimpleDateFormat(p, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                        isLenient = true
                    }.parse(s)?.time
                }.getOrNull()
                if (parsed != null && parsed > 0L) return parsed
            }
            return 0L
        }

        /**
         * Filters out previously notified/seen stories, sorts each source newest-first,
         * and round-robins across distinct news outlets so notifications always bring
         * multiple fresh, varied stories instead of repeating a single headline.
         */
        fun selectFreshVariedArticles(
            candidates: List<NewsArticleItem>,
            seenKeys: Set<String>,
            limit: Int = 6,
            preferKirundiSources: Boolean = false,
        ): List<NewsArticleItem> {
            if (candidates.isEmpty() || limit <= 0) return emptyList()
            val localSeen = HashSet<String>(seenKeys)
            val bySource = LinkedHashMap<String, MutableList<NewsArticleItem>>()
            for (art in candidates) {
                if (art.title.isBlank()) continue
                val key = articleDedupeKey(art)
                if (!localSeen.add(key)) continue
                val bucketKey = art.source.trim().lowercase(Locale.ROOT).ifBlank { "general" }
                bySource.getOrPut(bucketKey) { mutableListOf() }.add(art)
            }
            fun isKirundiBucket(list: List<NewsArticleItem>): Boolean {
                val src = list.firstOrNull()?.source?.lowercase(Locale.ROOT).orEmpty()
                return src.contains("gahuza") || src.contains("iwacu") || src.contains("burundi")
            }
            // Sort each source bucket newest first, putting Kirundi/Burundi sources first when requested
            val buckets = bySource.values.map { list ->
                list.sortedByDescending { parseRssPubDateMillis(it.publishedAt) }.toMutableList()
            }.sortedWith(
                compareByDescending<MutableList<NewsArticleItem>> { preferKirundiSources && isKirundiBucket(it) }
                    .thenByDescending { bucket -> bucket.firstOrNull()?.let { parseRssPubDateMillis(it.publishedAt) } ?: 0L }
            )
            val result = mutableListOf<NewsArticleItem>()
            var round = 0
            while (result.size < limit && round < 20) {
                var addedAny = false
                for (bucket in buckets) {
                    if (round < bucket.size && result.size < limit) {
                        result.add(bucket[round])
                        addedAny = true
                    }
                }
                if (!addedAny) break
                round += 1
            }
            return result
        }
    }
}

/**
 * Persists recently notified news article keys and digest hashes so Dolphin never repeats
 * the same news notification over and over.
 */
object SeenNewsHistoryStore {
    private const val PREFS_NAME = "dolphin_seen_news_history"
    private const val KEY_SEEN_LIST = "seen_article_keys_csv"
    private const val KEY_LAST_SOCIAL_DIGEST = "last_social_digest_hash"
    private const val KEY_LAST_NEWS_QUERY_IDX = "last_news_query_idx"
    private const val KEY_LAST_NEWS_NOTIF_MS = "last_news_notif_ms"
    private const val MAX_SEEN_KEYS = 120

    private val GENERAL_QUERIES = listOf(
        "Burundi Africa breaking news today",
        "East Africa world latest news today",
        "Afrique actualites aujourd'hui",
        "World technology science economy news today",
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSeenKeys(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_SEEN_LIST, "").orEmpty()
        if (raw.isBlank()) return emptySet()
        return raw.split('\n').map { it.trim() }.filter { it.isNotBlank() }.toSet()
    }

    fun markSeen(context: Context, articles: List<NewsArticleItem>) {
        if (articles.isEmpty()) return
        val existing = prefs(context).getString(KEY_SEEN_LIST, "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toMutableList()
        val existingSet = existing.toHashSet()
        for (art in articles) {
            val key = NewsAndMediaClient.articleDedupeKey(art)
            if (existingSet.add(key)) {
                existing.add(key)
            }
        }
        val trimmed = if (existing.size > MAX_SEEN_KEYS) {
            existing.takeLast(MAX_SEEN_KEYS)
        } else {
            existing
        }
        prefs(context).edit()
            .putString(KEY_SEEN_LIST, trimmed.joinToString("\n"))
            .putLong(KEY_LAST_NEWS_NOTIF_MS, System.currentTimeMillis())
            .apply()
    }

    fun nextRotatedQuery(context: Context, preferredLanguage: String): String {
        val p = prefs(context)
        val idx = p.getInt(KEY_LAST_NEWS_QUERY_IDX, 0)
        p.edit().putInt(KEY_LAST_NEWS_QUERY_IDX, (idx + 1) % GENERAL_QUERIES.size).apply()
        return when (preferredLanguage.lowercase(Locale.ROOT)) {
            "fr" -> listOf(
                "Burundi Afrique actualites aujourd'hui",
                "Afrique de l'Est monde dernieres nouvelles",
                "Actualites internationales du jour",
                "Economie technologie sante Afrique",
            )[idx % 4]
            "sw" -> listOf(
                "Burundi Afrika habari za leo",
                "Afrika Mashariki habari mpya",
                "Habari za dunia leo",
                "Teknolojia uchumi Afrika leo",
            )[idx % 4]
            else -> GENERAL_QUERIES[idx % GENERAL_QUERIES.size]
        }
    }

    fun shouldPostSocialDigest(context: Context, digestText: String, force: Boolean): Boolean {
        if (force) return true
        val trimmed = digestText.trim()
        if (trimmed.isBlank()) return false
        val hash = trimmed.hashCode().toString()
        val p = prefs(context)
        val prev = p.getString(KEY_LAST_SOCIAL_DIGEST, "").orEmpty()
        if (hash == prev) return false
        p.edit().putString(KEY_LAST_SOCIAL_DIGEST, hash).apply()
        return true
    }

    fun clearForTest(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
