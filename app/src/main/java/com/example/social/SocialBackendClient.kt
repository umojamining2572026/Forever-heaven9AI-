package com.example.social

import com.example.ai.RenderBackendClient
import org.json.JSONObject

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
}
