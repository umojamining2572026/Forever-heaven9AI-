package com.example.social

import com.example.ai.RenderBackendClient
import com.example.ai.WebPhotoItem
import org.json.JSONObject

data class FacebookPhotosResult(
    val connected: Boolean = false,
    val photos: List<WebPhotoItem> = emptyList(),
    val message: String = "",
)

data class FacebookPageStatus(
    val connected: Boolean = false,
    val pageId: String = "",
    val pageName: String = "",
    val followers: Int = 0,
    val message: String = "",
)

data class FacebookPostSummary(
    val id: String,
    val message: String,
    val createdTime: String,
    val likes: Int,
    val comments: Int,
    val shares: Int,
)

data class FacebookAnalytics(
    val connected: Boolean = false,
    val pageName: String = "",
    val followers: Int = 0,
    val likes: Int = 0,
    val comments: Int = 0,
    val shares: Int = 0,
    val views: Int = 0,
    val recentPosts: List<FacebookPostSummary> = emptyList(),
)

data class ServerLogItem(
    val id: String,
    val timestamp: String,
    val category: String,
    val summary: String,
    val status: String,
)

data class AdminDashboardSnapshot(
    val ownerName: String = "Delphine",
    val autonomousMode: Boolean = true,
    val totalChatsHandled: Int = 0,
    val totalMediaGenerated: Int = 0,
    val totalSocialPosts: Int = 0,
    val logs: List<ServerLogItem> = emptyList(),
)

class SocialBackendClient(
    private val backendClient: RenderBackendClient,
) {
    suspend fun fetchFacebookStatus(): Result<FacebookPageStatus> = runCatching {
        val raw = backendClient.getJson("/api/social/facebook/status")
        val obj = JSONObject(raw)
        FacebookPageStatus(
            connected = obj.optBoolean("connected"),
            pageId = obj.optString("pageId"),
            pageName = obj.optString("pageName"),
            followers = obj.optInt("followers"),
            message = obj.optString("message").ifBlank { obj.optString("error") },
        )
    }

    suspend fun fetchFacebookAnalytics(): Result<FacebookAnalytics> = runCatching {
        val raw = backendClient.getJson("/api/social/facebook/analytics")
        val obj = JSONObject(raw)
        val postsArr = obj.optJSONArray("recentPosts")
        val posts = if (postsArr != null) {
            (0 until postsArr.length()).mapNotNull { i ->
                val p = postsArr.optJSONObject(i) ?: return@mapNotNull null
                FacebookPostSummary(
                    id = p.optString("id"),
                    message = p.optString("message"),
                    createdTime = p.optString("createdTime"),
                    likes = p.optInt("likes"),
                    comments = p.optInt("comments"),
                    shares = p.optInt("shares"),
                )
            }
        } else emptyList()
        FacebookAnalytics(
            connected = obj.optBoolean("connected"),
            pageName = obj.optString("pageName"),
            followers = obj.optInt("followers"),
            likes = obj.optInt("likes"),
            comments = obj.optInt("comments"),
            shares = obj.optInt("shares"),
            views = obj.optInt("views"),
            recentPosts = posts,
        )
    }

    suspend fun fetchFacebookPhotos(limit: Int = 2): Result<FacebookPhotosResult> = runCatching {
        val safeLimit = limit.coerceIn(1, 10)
        val raw = backendClient.getJson("/api/social/facebook/photos?limit=$safeLimit")
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("photos")
        val photos = if (arr != null) {
            (0 until arr.length()).mapNotNull { i ->
                val p = arr.optJSONObject(i) ?: return@mapNotNull null
                val imageUrl = p.optString("imageUrl").trim()
                if (!imageUrl.startsWith("https://")) return@mapNotNull null
                WebPhotoItem(
                    title = p.optString("title").trim().ifBlank { "Facebook Page Photo" },
                    imageUrl = imageUrl,
                    pageUrl = p.optString("pageUrl").trim(),
                    source = p.optString("source").trim().ifBlank { "Facebook Page" },
                )
            }
        } else {
            emptyList()
        }
        FacebookPhotosResult(
            connected = obj.optBoolean("connected"),
            photos = photos,
            message = obj.optString("message").ifBlank { obj.optString("error") },
        )
    }

    suspend fun publishToFacebook(message: String, videoUrl: String = ""): Result<String> = runCatching {
        val payload = JSONObject().apply {
            put("message", message.trim())
            if (videoUrl.isNotBlank()) put("videoUrl", videoUrl.trim())
        }
        val raw = backendClient.postJson("/api/social/facebook/post", payload)
        val obj = JSONObject(raw)
        obj.optString("postId").ifBlank { "Published" }
    }

    suspend fun fetchAdminSnapshot(): Result<AdminDashboardSnapshot> = runCatching {
        val raw = backendClient.getJson("/api/admin/logs")
        val obj = JSONObject(raw)
        val logsArr = obj.optJSONArray("logs")
        val logs = if (logsArr != null) {
            (0 until logsArr.length()).mapNotNull { i ->
                val item = logsArr.optJSONObject(i) ?: return@mapNotNull null
                ServerLogItem(
                    id = item.optString("id"),
                    timestamp = item.optString("timestamp"),
                    category = item.optString("category"),
                    summary = item.optString("summary"),
                    status = item.optString("status"),
                )
            }
        } else emptyList()
        AdminDashboardSnapshot(
            ownerName = obj.optString("ownerName", "Delphine"),
            autonomousMode = obj.optBoolean("autonomousMode", true),
            totalChatsHandled = obj.optInt("totalChatsHandled"),
            totalMediaGenerated = obj.optInt("totalMediaGenerated"),
            totalSocialPosts = obj.optInt("totalSocialPosts"),
            logs = logs,
        )
    }

    suspend fun setAutonomousMode(enabled: Boolean): Result<Boolean> = runCatching {
        val raw = backendClient.postJson(
            "/api/autonomous/status",
            JSONObject().put("autonomousMode", enabled),
        )
        JSONObject(raw).optBoolean("autonomousMode", enabled)
    }

    /**
     * Multi-platform social publisher that requires explicit owner approval and reports
     * the exact truthful status per platform without fabricating confirmations.
     */
    suspend fun publishToAllPlatforms(
        message: String,
        imageUrl: String = "",
        videoUrl: String = "",
        link: String = "",
        platforms: List<String> = listOf("facebook", "instagram", "x", "youtube", "linkedin"),
        ownerApproved: Boolean = false,
    ): MultiPublishReport {
        val cleanPlatforms = platforms.map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct()
        if (!ownerApproved) {
            return MultiPublishReport(
                overallStatus = "requires_authorization",
                message = "Owner approval is required before publishing to external platforms.",
                results = cleanPlatforms.map { platform ->
                    PlatformPublishResult(
                        platform = platform,
                        status = "requires_authorization",
                        reason = "Awaiting explicit owner approval before publishing.",
                    )
                },
            )
        }
        val payload = JSONObject().apply {
            put("message", message.trim())
            put("ownerApproved", true)
            if (imageUrl.isNotBlank()) put("imageUrl", imageUrl.trim())
            if (videoUrl.isNotBlank()) put("videoUrl", videoUrl.trim())
            if (link.isNotBlank()) put("link", link.trim())
            put("platforms", org.json.JSONArray(cleanPlatforms))
        }
        return runCatching {
            val raw = backendClient.postJson("/api/social/publish", payload, readTimeoutMs = 40_000)
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("results")
            val parsedResults = if (arr != null) {
                (0 until arr.length()).mapNotNull { i ->
                    val item = arr.optJSONObject(i) ?: return@mapNotNull null
                    PlatformPublishResult(
                        platform = item.optString("platform"),
                        status = item.optString("status", "failed"),
                        postId = item.optString("postId"),
                        reason = item.optString("reason").ifBlank { item.optString("error") },
                    )
                }
            } else {
                emptyList()
            }
            MultiPublishReport(
                overallStatus = obj.optString("overallStatus", "failed"),
                message = obj.optString("message"),
                results = parsedResults,
            )
        }.getOrElse { err ->
            val errMsg = err.localizedMessage ?: "Backend unreachable"
            MultiPublishReport(
                overallStatus = "failed",
                message = "Could not verify publication because the server request failed: $errMsg",
                results = cleanPlatforms.map { platform ->
                    PlatformPublishResult(
                        platform = platform,
                        status = "failed",
                        reason = errMsg,
                    )
                },
            )
        }
    }
}

data class PlatformPublishResult(
    val platform: String,
    val status: String,
    val postId: String = "",
    val reason: String = "",
)

data class MultiPublishReport(
    val overallStatus: String,
    val message: String,
    val results: List<PlatformPublishResult>,
)

