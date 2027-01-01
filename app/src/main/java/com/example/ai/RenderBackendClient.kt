package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.data.AppSettingsStore
import java.io.ByteArrayOutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "RenderBackendClient"
private const val DEFAULT_CONNECT_TIMEOUT_MS = 12_000
private const val DEFAULT_READ_TIMEOUT_MS = 28_000
private const val IMAGE_READ_TIMEOUT_MS = 75_000

class BackendNotConfiguredException(message: String) : IllegalStateException(message)

class BackendHttpException(val statusCode: Int, message: String) : RuntimeException(message)

data class StreamChatResult(
    val text: String,
    val modelUsed: String,
    val firstTokenMs: Long,
    val totalLatencyMs: Long,
)

class RenderBackendClient(
    private val settingsStore: AppSettingsStore,
) {
    fun activeBaseUrl(): String {
        val fromSettings = settingsStore.current().renderBackendUrl.trim().trimEnd('/')
        if (fromSettings.isNotBlank()) return fromSettings
        return BuildConfig.RENDER_BACKEND_URL.trim().trimEnd('/')
    }

    fun requireValidHttpsBaseUrl(overrideUrl: String? = null): String {
        val raw = (overrideUrl ?: activeBaseUrl()).trim().trimEnd('/')
        if (raw.isBlank()) {
            throw BackendNotConfiguredException(
                "Render Backend URL nta yashizwemwo. Genda muri Settings → Render Backend URL ushiremwo link yawe (https://forever-heaven9ai.onrender.com)."
            )
        }
        val uri = runCatching { URI(raw) }.getOrNull()
        if (uri == null || uri.scheme?.lowercase() != "https" || uri.host.isNullOrBlank()) {
            throw BackendNotConfiguredException(
                "Render Backend URL itegerezwa gutangura na https:// (urugero: https://forever-heaven9ai.onrender.com)."
            )
        }
        return raw
    }

    private fun applyAuthHeader(conn: HttpURLConnection) {
        val token = settingsStore.current().renderApiToken.trim()
        if (token.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer $token")
        }
    }

    private suspend fun <T> withTransientNetworkRetry(block: suspend () -> T): T {
        return try {
            block()
        } catch (e: Exception) {
            if (e is UnknownHostException || e is ConnectException) {
                delay(650L)
                block()
            } else {
                throw e
            }
        }
    }

    suspend fun postJson(
        endpointPath: String,
        payload: JSONObject,
        readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    ): String = withContext(Dispatchers.IO) {
        withTransientNetworkRetry {
        val baseUrl = requireValidHttpsBaseUrl()
        val path = if (endpointPath.startsWith("/")) endpointPath else "/$endpointPath"
        val targetUrl = "$baseUrl$path"

        val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = DEFAULT_CONNECT_TIMEOUT_MS
            readTimeout = readTimeoutMs
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Connection", "keep-alive")
            applyAuthHeader(this)
        }

        try {
            val bytes = payload.toString().toByteArray(Charsets.UTF_8)
            conn.outputStream.use { os ->
                os.write(bytes)
                os.flush()
            }

            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (status !in 200..299) {
                val parsedError = extractErrorMessage(body) ?: body.take(240).ifBlank { "HTTP $status" }
                Log.w(TAG, "POST $path failed with HTTP $status: $parsedError")
                throw BackendHttpException(status, "Server yagarukanye ikosa ($status): $parsedError")
            }
            body
        } finally {
            conn.disconnect()
        }
        }
    }

    suspend fun postChatStream(
        payload: JSONObject,
        readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
        onDelta: (accumulatedText: String) -> Unit,
    ): StreamChatResult = withContext(Dispatchers.IO) {
        withTransientNetworkRetry {
        val baseUrl = requireValidHttpsBaseUrl()
        val targetUrl = "$baseUrl$STREAM_CHAT_ENDPOINT"
        val startMs = android.os.SystemClock.elapsedRealtime()
        var firstTokenMs = 0L
        var modelUsed = payload.optString("model")
        val accumulated = StringBuilder()

        val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = DEFAULT_CONNECT_TIMEOUT_MS
            readTimeout = readTimeoutMs
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Cache-Control", "no-cache")
            applyAuthHeader(this)
        }

        try {
            val bytes = payload.toString().toByteArray(Charsets.UTF_8)
            conn.outputStream.use { os ->
                os.write(bytes)
                os.flush()
            }
            val status = conn.responseCode
            if (status !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw BackendHttpException(status, "Stream HTTP $status: ${errBody.take(180)}")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val trimmed = line?.trim().orEmpty()
                    if (!trimmed.startsWith("data:")) continue
                    val dataStr = trimmed.removePrefix("data:").trim()
                    if (dataStr.isBlank() || dataStr == "[DONE]") continue
                    val obj = runCatching { JSONObject(dataStr) }.getOrNull() ?: continue
                    val err = obj.optString("error")
                    if (err.isNotBlank()) throw IllegalStateException(err)
                    val delta = obj.optString("delta")
                    if (delta.isNotEmpty()) {
                        if (firstTokenMs == 0L) {
                            firstTokenMs = (android.os.SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
                        }
                        accumulated.append(delta)
                        onDelta(accumulated.toString())
                    }
                    if (obj.optBoolean("done", false)) {
                        val srvModel = obj.optString("model")
                        if (srvModel.isNotBlank()) modelUsed = srvModel
                        val finalText = obj.optString("text")
                        if (finalText.isNotBlank() && accumulated.isEmpty()) {
                            accumulated.append(finalText)
                            onDelta(finalText)
                        }
                        break
                    }
                }
            }
            val totalMs = (android.os.SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
            StreamChatResult(
                text = accumulated.toString(),
                modelUsed = modelUsed,
                firstTokenMs = firstTokenMs,
                totalLatencyMs = totalMs,
            )
        } finally {
            conn.disconnect()
        }
        }
    }

    suspend fun getJson(
        endpointPath: String,
        readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    ): String = withContext(Dispatchers.IO) {
        withTransientNetworkRetry {
        val baseUrl = requireValidHttpsBaseUrl()
        val path = if (endpointPath.startsWith("/")) endpointPath else "/$endpointPath"
        val targetUrl = "$baseUrl$path"

        val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = DEFAULT_CONNECT_TIMEOUT_MS
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            applyAuthHeader(this)
        }

        try {
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (status !in 200..299) {
                val parsedError = extractErrorMessage(body) ?: body.take(240).ifBlank { "HTTP $status" }
                Log.w(TAG, "GET $path failed with HTTP $status: $parsedError")
                throw BackendHttpException(status, "Server yagarukanye ikosa ($status): $parsedError")
            }
            body
        } finally {
            conn.disconnect()
        }
        }
    }

    suspend fun checkHealth(overrideUrl: String? = null): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = requireValidHttpsBaseUrl(overrideUrl)
            val candidates = listOf("$baseUrl/health", baseUrl)
            var lastError: String? = null
            for (target in candidates) {
                val conn = (URL(target).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 15_000
                    setRequestProperty("Accept", "application/json, text/plain")
                    applyAuthHeader(this)
                }
                try {
                    val code = conn.responseCode
                    if (code in 200..399) {
                        return@runCatching "Server irakora neza (HTTP $code) kuri $target"
                    }
                    lastError = "HTTP $code kuri $target"
                } catch (e: Exception) {
                    lastError = e.localizedMessage ?: e.javaClass.simpleName
                } finally {
                    conn.disconnect()
                }
            }
            throw IllegalStateException("Ntivyakunze guhura na server: ${lastError ?: "Unknown error"}")
        }
    }

    suspend fun fetchImageBitmap(imageUrl: String): Bitmap = withContext(Dispatchers.IO) {
        val uri = runCatching { URI(imageUrl.trim()) }.getOrNull()
        require(uri != null && uri.scheme?.lowercase() == "https" && !uri.host.isNullOrBlank()) {
            "Image URL returned by server must use https://"
        }
        val conn = (URL(imageUrl.trim()).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = DEFAULT_CONNECT_TIMEOUT_MS
            readTimeout = IMAGE_READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "DolphinApp/1.0 (Android)")
            setRequestProperty("Accept", "image/*")
        }
        try {
            val status = conn.responseCode
            if (status !in 200..299) {
                throw BackendHttpException(status, "Ntivyakunze kumanura ifoto (HTTP $status).")
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalStateException("Ntivyakunze gusoma ifoto yavuye kuri server.")
        } finally {
            conn.disconnect()
        }
    }

    suspend fun resolveBitmapFromResponse(rawBody: String): Pair<Bitmap, JSONObject?> {
        val trimmed = rawBody.trim()
        val obj = runCatching { JSONObject(trimmed) }.getOrNull()
        if (obj != null) {
            val b64 = obj.optString("imageBase64")
                .ifBlank { obj.optString("image_base64") }
                .ifBlank { obj.optString("image") }
                .ifBlank { obj.optString("dataUrl") }
                .ifBlank { obj.optString("data_url") }
            if (b64.isNotBlank()) {
                val bmp = decodeBase64Bitmap(b64)
                if (bmp != null) return bmp to obj
            }

            // Also support raw Gemini REST-style candidate inlineData response if server forwards it
            val candidates = obj.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        val inline = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                        val data = inline?.optString("data").orEmpty()
                        if (data.isNotBlank()) {
                            val bmp = decodeBase64Bitmap(data)
                            if (bmp != null) return bmp to obj
                        }
                    }
                }
            }

            val imageUrl = obj.optString("imageUrl")
                .ifBlank { obj.optString("image_url") }
                .ifBlank { obj.optString("url") }
            if (imageUrl.isNotBlank()) {
                return fetchImageBitmap(imageUrl) to obj
            }

            val errorMsg = extractErrorMessage(trimmed)
            if (!errorMsg.isNullOrBlank()) {
                throw IllegalStateException(errorMsg)
            }
        }
        throw IllegalStateException("Server ntiyagarukanye ifoto (imageBase64, dataUrl, canke imageUrl).")
    }

    companion object {
        const val CHAT_ENDPOINT = "/api/chat"
        const val STREAM_CHAT_ENDPOINT = "/api/chat/stream"
        const val IMAGE_ENDPOINT = "/api/image"
        const val NEWS_ENDPOINT = "/api/news"
        const val MEDIA_SEARCH_ENDPOINT = "/api/media/search"
        const val PLANNER_ENDPOINT = "/api/planner"
        const val STUDIO_SCRIPT_ENDPOINT = "/api/studio/script"
        const val STUDIO_SCENE_IMAGE_ENDPOINT = "/api/studio/scene-image"
        const val LEARN_LESSON_ENDPOINT = "/api/learn/lesson"
        const val LEARN_QUIZ_ENDPOINT = "/api/learn/quiz"
        const val LEARN_GRADE_ENDPOINT = "/api/learn/grade"
        const val MUSIC_IDENTIFY_ENDPOINT = "/api/music/identify"
        const val LOCATION_SHARE_CREATE_ENDPOINT = "/api/location-share/create"
        const val LOCATION_SHARE_STATUS_PREFIX = "/api/location-share/"

        fun bitmapToBase64Jpeg(bitmap: Bitmap, quality: Int = 85): String {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(50, 95), out)
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        fun decodeBase64Bitmap(raw: String): Bitmap? {
            val payload = raw.substringAfter("base64,", raw).trim()
            if (payload.isEmpty()) return null
            return runCatching {
                val bytes = Base64.decode(payload, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }

        fun extractTextFromResponse(rawBody: String): String {
            val trimmed = rawBody.trim()
            val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return trimmed
            val direct = obj.optString("text")
                .ifBlank { obj.optString("reply") }
                .ifBlank { obj.optString("output") }
                .ifBlank { obj.optString("response") }
                .ifBlank { obj.optString("message") }
            if (direct.isNotBlank()) return direct.trim()

            // Support raw Gemini REST-style candidates array if proxied directly by Render
            val candidates = obj.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                if (parts != null) {
                    val sb = StringBuilder()
                    for (i in 0 until parts.length()) {
                        val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                        if (t.isNotBlank()) sb.append(t)
                    }
                    if (sb.isNotBlank()) return sb.toString().trim()
                }
            }
            return ""
        }

        fun extractErrorMessage(rawBody: String): String? {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty()) return null
            val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
            val err: Any? = obj.opt("error")
            return when (err) {
                is String -> err.takeIf { it.isNotBlank() }
                is JSONObject -> err.optString("message").takeIf { it.isNotBlank() }
                null -> obj.optString("message").takeIf { it.isNotBlank() }
                else -> obj.optString("message").takeIf { it.isNotBlank() }
            }
        }

        fun extractJsonArrayFromResponse(rawBody: String, preferredKey: String): JSONArray? {
            val trimmed = rawBody.trim()
            runCatching { JSONArray(trimmed) }.getOrNull()?.let { return it }
            val obj = runCatching { JSONObject(trimmed) }.getOrNull()
            if (obj != null) {
                obj.optJSONArray(preferredKey)?.let { return it }
                val nestedText = extractTextFromResponse(trimmed)
                val start = nestedText.indexOf('[')
                val end = nestedText.lastIndexOf(']')
                if (start != -1 && end > start) {
                    runCatching { JSONArray(nestedText.substring(start, end + 1)) }.getOrNull()?.let { return it }
                }
            }
            return null
        }

        fun getImageReadTimeoutMs(): Int = IMAGE_READ_TIMEOUT_MS
    }
}
