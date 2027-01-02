package com.example.music

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.ai.RenderBackendClient
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "YouTubeSearchClient"
private const val TIMEOUT_MS = 10_000

data class YouTubeVideoItem(
    val videoId: String,
    val title: String,
    val channel: String = "YouTube",
    val durationText: String = "",
    val thumbnailUrl: String = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
) {
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$videoId"
}

/**
 * Searches real YouTube videos using either the Render backend (/api/youtube/search, which uses
 * YOUTUBE_API_KEY Data API v3 when configured) or YouTube's public search page ytInitialData.
 * Never fabricates or hardcodes video IDs.
 */
object YouTubeSearchClient {

    private val VIDEO_ID_REGEX = Regex("""^[A-Za-z0-9_-]{11}$""")

    fun isValidVideoId(videoId: String): Boolean = VIDEO_ID_REGEX.matches(videoId.trim())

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

    suspend fun searchVideos(
        query: String,
        backendClient: RenderBackendClient? = null,
        limit: Int = 6,
    ): List<YouTubeVideoItem> = withContext(Dispatchers.IO) {
        val cleanQuery = cleanYouTubeQuery(query)
        if (cleanQuery.length < 2) return@withContext emptyList()
        val safeLimit = limit.coerceIn(1, 10)

        // 1. Optional backend endpoint (uses official YOUTUBE_API_KEY when set on Render)
        if (backendClient != null) {
            val fromBackend = runCatching {
                val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
                val raw = backendClient.getJson(
                    endpointPath = "/api/youtube/search?q=$encoded&limit=$safeLimit",
                )
                parseVideosJsonArray(JSONObject(raw).optJSONArray("videos"), safeLimit)
            }.onFailure { err ->
                Log.w(TAG, "Backend /api/youtube/search unavailable, falling back to direct search", err)
            }.getOrNull()
            if (!fromBackend.isNullOrEmpty()) return@withContext fromBackend
        }

        // 2. Direct YouTube public search parser (no API key needed, real live video IDs)
        fetchDirectYouTubeSearch(cleanQuery, safeLimit)
    }

    private fun fetchDirectYouTubeSearch(query: String, limit: Int): List<YouTubeVideoItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://www.youtube.com/results?search_query=$encoded&hl=en"
        val html = httpGetHtml(url) ?: return emptyList()
        return parseYouTubeSearchHtml(html, limit)
    }

    /**
     * Parses real `videoRenderer` JSON items from YouTube search HTML (`ytInitialData`).
     */
    fun parseYouTubeSearchHtml(html: String, limit: Int = 6): List<YouTubeVideoItem> {
        if (html.isBlank()) return emptyList()
        val results = mutableListOf<YouTubeVideoItem>()
        val seenIds = mutableSetOf<String>()

        // Fast balanced extraction of ytInitialData JSON object when available
        val initialDataJson = extractYtInitialDataJson(html)
        if (initialDataJson != null) {
            runCatching {
                val root = JSONObject(initialDataJson)
                collectVideoRenderers(root, results, seenIds, limit)
            }
        }
        if (results.isNotEmpty()) return results.take(limit)

        // Lightweight fallback regex for videoRenderer blocks if YouTube changes outer wrapper
        val blockRegex = Regex(
            """"videoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})"[\s\S]{0,2200}?"title":\{"runs":\[\{"text":"((?:\\.|[^"\\])+)"\}\]""",
        )
        for (match in blockRegex.findAll(html)) {
            if (results.size >= limit) break
            val id = match.groupValues[1]
            if (!isValidVideoId(id) || !seenIds.add(id)) continue
            val title = unescapeJsonString(match.groupValues[2]).trim()
            if (title.isBlank()) continue
            results.add(
                YouTubeVideoItem(
                    videoId = id,
                    title = title,
                    channel = "YouTube",
                )
            )
        }
        return results.take(limit)
    }

    private fun extractYtInitialDataJson(html: String): String? {
        val markers = listOf("var ytInitialData = ", "window[\"ytInitialData\"] = ")
        for (marker in markers) {
            val startIdx = html.indexOf(marker)
            if (startIdx < 0) continue
            val jsonStart = html.indexOf('{', startIdx + marker.length)
            if (jsonStart < 0) continue
            var depth = 0
            var inString = false
            var escaped = false
            for (i in jsonStart until html.length) {
                val c = html[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (c == '\\' && inString) {
                    escaped = true
                    continue
                }
                if (c == '"') {
                    inString = !inString
                    continue
                }
                if (!inString) {
                    if (c == '{') depth++
                    else if (c == '}') {
                        depth--
                        if (depth == 0) {
                            return html.substring(jsonStart, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    private fun collectVideoRenderers(
        node: Any?,
        out: MutableList<YouTubeVideoItem>,
        seenIds: MutableSet<String>,
        limit: Int,
    ) {
        if (out.size >= limit || node == null) return
        when (node) {
            is JSONObject -> {
                val vr = node.optJSONObject("videoRenderer")
                if (vr != null) {
                    val id = vr.optString("videoId").trim()
                    if (isValidVideoId(id) && seenIds.add(id)) {
                        val title = extractRunsText(vr.optJSONObject("title"))
                        val channel = extractRunsText(vr.optJSONObject("ownerText"))
                            .ifBlank { extractRunsText(vr.optJSONObject("longBylineText")) }
                            .ifBlank { "YouTube" }
                        val duration = vr.optJSONObject("lengthText")?.optString("simpleText").orEmpty().trim()
                        if (title.isNotBlank()) {
                            out.add(
                                YouTubeVideoItem(
                                    videoId = id,
                                    title = title,
                                    channel = channel,
                                    durationText = duration,
                                )
                            )
                        }
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < limit) {
                    collectVideoRenderers(node.opt(keys.next()), out, seenIds, limit)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= limit) break
                    collectVideoRenderers(node.opt(i), out, seenIds, limit)
                }
            }
        }
    }

    private fun extractRunsText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText").trim()
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
        return sb.toString().trim()
    }

    private fun parseVideosJsonArray(arr: JSONArray?, limit: Int): List<YouTubeVideoItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<YouTubeVideoItem>()
        for (i in 0 until arr.length()) {
            if (out.size >= limit) break
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("videoId").trim()
            if (!isValidVideoId(id)) continue
            val title = o.optString("title").trim().ifBlank { "YouTube Video" }
            val channel = o.optString("channel").trim().ifBlank { "YouTube" }
            val duration = o.optString("durationText").trim()
            val thumb = o.optString("thumbnailUrl").trim()
                .takeIf { it.startsWith("https://") }
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            out.add(YouTubeVideoItem(id, title, channel, duration, thumb))
        }
        return out
    }

    private fun unescapeJsonString(raw: String): String =
        raw.replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\u0026", "&")
            .replace("\\/", "/")

    private fun httpGetHtml(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
                )
                setRequestProperty("Accept-Language", "en-US,en;q=0.9,fr;q=0.8")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (err: Exception) {
            Log.w(TAG, "Direct YouTube search failed", err)
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Builds the official YouTube IFrame Player embed HTML (uses youtube.com baseURL on WebView
     * to satisfy YouTube Referer requirements and avoid Error 153).
     */
    fun buildEmbedHtml(videoId: String): String {
        val safeId = if (isValidVideoId(videoId)) videoId else ""
        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
              <style>
                html, body {
                  margin: 0; padding: 0; width: 100%; height: 100%;
                  background: #020E2B; overflow: hidden;
                }
                #player {
                  position: absolute; inset: 0; width: 100%; height: 100%; border: 0;
                }
              </style>
            </head>
            <body>
              <div id="player"></div>
              <script src="https://www.youtube.com/iframe_api"></script>
              <script>
                var ytPlayer = null;
                function onYouTubeIframeAPIReady() {
                  ytPlayer = new YT.Player('player', {
                    width: '100%',
                    height: '100%',
                    videoId: '$safeId',
                    playerVars: {
                      autoplay: 1,
                      playsinline: 1,
                      rel: 0,
                      modestbranding: 1,
                      controls: 1,
                      fs: 0,
                      origin: 'https://www.youtube.com'
                    },
                    events: {
                      onReady: function(e) {
                        try { e.target.playVideo(); } catch (err) {}
                        if (window.DolphinYT && window.DolphinYT.onReady) {
                          window.DolphinYT.onReady();
                        }
                      },
                      onError: function(e) {
                        if (window.DolphinYT && window.DolphinYT.onError) {
                          window.DolphinYT.onError(String(e && e.data ? e.data : 'unknown'));
                        }
                      }
                    }
                  });
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    fun openVideoOnYouTube(context: Context, videoId: String): Boolean {
        if (!isValidVideoId(videoId)) return false
        val watchUri = Uri.parse("https://www.youtube.com/watch?v=$videoId")
        val appIntent = Intent(Intent.ACTION_VIEW, watchUri).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(appIntent); true }.getOrDefault(false)) {
            return true
        }
        val webIntent = Intent(Intent.ACTION_VIEW, watchUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(webIntent); true }.getOrDefault(false)
    }
}
