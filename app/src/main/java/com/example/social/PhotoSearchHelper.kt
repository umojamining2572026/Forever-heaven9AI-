package com.example.social

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.ai.NewsAndMediaClient
import com.example.ai.RenderBackendClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class PhotoSearchMatchPhoto(
    val title: String,
    val imageUrl: String,
    val pageUrl: String,
    val source: String,
)

data class SocialSearchPlatformLink(
    val platform: String,
    val url: String,
)

data class PhotoSearchResult(
    val summary: String,
    val primaryQuery: String,
    val publicName: String,
    val visibleHints: List<String>,
    val searchQueries: List<String>,
    val relatedPhotos: List<PhotoSearchMatchPhoto>,
    val socialLinks: List<SocialSearchPlatformLink>,
)

object PhotoSearchHelper {
    private const val PHOTO_SEARCH_ENDPOINT = "/api/photo-search"

    /**
     * Copies & compresses the picked image into cache/photo_search so we can both
     * send it to the backend and share it cleanly via FileProvider to Google Lens.
     */
    suspend fun prepareSearchImageFile(context: Context, uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                "Ntivyakunze gusoma iyi foto."
            }
            var sampleSize = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sampleSize > 1024) sampleSize *= 2
            val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(
                    stream,
                    null,
                    BitmapFactory.Options().apply { inSampleSize = sampleSize },
                )
            } ?: throw IllegalStateException("Ntivyakunze gufungura iyi foto.")
            try {
                val dir = File(context.cacheDir, "photo_search").apply { mkdirs() }
                dir.listFiles()?.forEach { runCatching { it.delete() } }
                val outFile = File(dir, "lookup_${System.currentTimeMillis()}.jpg")
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos)
                }
                outFile
            } finally {
                bmp.recycle()
            }
        }
    }

    suspend fun runBackendPhotoSearch(
        backendClient: RenderBackendClient,
        imageFile: File?,
        hintQuery: String,
        language: String,
    ): Result<PhotoSearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base64 = if (imageFile != null && imageFile.exists()) {
                val bytes = imageFile.readBytes()
                val compressed = if (bytes.size > 1_800_000) {
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    val baos = ByteArrayOutputStream()
                    bmp?.compress(Bitmap.CompressFormat.JPEG, 72, baos)
                    bmp?.recycle()
                    baos.toByteArray()
                } else {
                    bytes
                }
                Base64.encodeToString(compressed, Base64.NO_WRAP)
            } else {
                ""
            }

            val payload = JSONObject().apply {
                if (base64.isNotBlank()) {
                    put("imageBase64", base64)
                    put("mimeType", "image/jpeg")
                }
                put("hintQuery", hintQuery.trim())
                put("language", language)
            }

            val raw = backendClient.postJson(
                endpointPath = PHOTO_SEARCH_ENDPOINT,
                payload = payload,
            )
            val json = JSONObject(raw)
            val hints = buildList {
                val arr = json.optJSONArray("visibleHints")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotBlank()) add(v)
                    }
                }
            }
            val queries = buildList {
                val arr = json.optJSONArray("searchQueries")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotBlank()) add(v)
                    }
                }
            }
            val photos = buildList {
                val arr = json.optJSONArray("relatedPhotos")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val img = obj.optString("imageUrl").trim()
                        if (img.startsWith("https://")) {
                            add(
                                PhotoSearchMatchPhoto(
                                    title = obj.optString("title").trim(),
                                    imageUrl = img,
                                    pageUrl = obj.optString("pageUrl").trim(),
                                    source = obj.optString("source").trim(),
                                )
                            )
                        }
                    }
                }
            }
            val links = buildList {
                val arr = json.optJSONArray("socialLinks")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val url = obj.optString("url").trim()
                        val platform = obj.optString("platform").trim()
                        if (url.isNotBlank() && platform.isNotBlank()) {
                            add(SocialSearchPlatformLink(platform = platform, url = url))
                        }
                    }
                }
            }

            val primaryQuery = json.optString("primaryQuery").trim().ifBlank { hintQuery.trim() }
            PhotoSearchResult(
                summary = json.optString("summary").trim(),
                primaryQuery = primaryQuery,
                publicName = json.optString("publicName").trim(),
                visibleHints = hints,
                searchQueries = queries,
                relatedPhotos = photos,
                socialLinks = links.ifEmpty { buildSocialLinksForQuery(primaryQuery) },
            )
        }
    }

    fun buildSocialLinksForQuery(rawQuery: String): List<SocialSearchPlatformLink> {
        val q = rawQuery.trim()
        if (q.isEmpty()) return emptyList()
        val enc = URLEncoder.encode(q, "UTF-8")
        val igEnc = URLEncoder.encode("site:instagram.com \"$q\"", "UTF-8")
        return listOf(
            SocialSearchPlatformLink("Facebook", "https://www.facebook.com/search/people/?q=$enc"),
            SocialSearchPlatformLink("Instagram", "https://www.google.com/search?q=$igEnc"),
            SocialSearchPlatformLink("X", "https://x.com/search?q=$enc&f=user"),
            SocialSearchPlatformLink("TikTok", "https://www.tiktok.com/search/user?q=$enc"),
            SocialSearchPlatformLink("LinkedIn", "https://www.linkedin.com/search/results/people/?keywords=$enc"),
            SocialSearchPlatformLink("YouTube", "https://www.youtube.com/results?search_query=$enc"),
            SocialSearchPlatformLink("Google Images", "https://www.google.com/search?tbm=isch&q=$enc"),
        )
    }

    /**
     * Shares the picked photo directly into Google Lens / Google visual search (or chooser fallback)
     * so users get real reverse-image lookup across the public web immediately with no backend required.
     */
    fun openInGoogleLens(context: Context, imageFile: File): Boolean {
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", imageFile)
        }.getOrNull() ?: return false

        val lensCandidates = listOf(
            "com.google.ar.lens",
            "com.google.android.googlequicksearchbox",
        )
        for (pkg in lensCandidates) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                setPackage(pkg)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Hitamwo Google Lens canke Search").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun openWhatsAppForQuery(context: Context, query: String): Boolean {
        val digits = query.filter { it.isDigit() }
        if (digits.length >= 7) {
            NewsAndMediaClient.openExternalUrl(context, "https://wa.me/$digits")
            return true
        }
        val launch = context.packageManager.getLaunchIntentForPackage("com.whatsapp")
            ?: context.packageManager.getLaunchIntentForPackage("com.whatsapp.w4b")
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching { context.startActivity(launch); true }.getOrDefault(false)
        }
        return false
    }

    fun openImoApp(context: Context): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage("com.imo.android.imoim")
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching { context.startActivity(launch); true }.getOrDefault(false)
        }
        return false
    }
}
