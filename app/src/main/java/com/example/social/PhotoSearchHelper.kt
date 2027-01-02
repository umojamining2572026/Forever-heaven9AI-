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
import java.net.HttpURLConnection
import java.net.URL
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

    /**
     * Downloads an image directly into the user's phone Gallery (Pictures/DolphinAI)
     * and triggers MediaScannerConnection so the photo appears immediately in Gallery apps.
     */
    suspend fun downloadImageToGallery(
        context: Context,
        imageUrl: String,
        title: String = "photo",
    ): File? = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL(imageUrl.trim())
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:120.0) Gecko/120.0 Firefox/120.0")
                setRequestProperty("Accept", "image/*,*/*;q=0.8")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) return@withContext null

            val picturesDir = runCatching {
                android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)
            }.getOrNull()?.takeIf { it.exists() || it.mkdirs() }
                ?: context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES)
                ?: File(context.filesDir, "Pictures")
            val dolphinDir = File(picturesDir, "DolphinAI").apply { mkdirs() }
            val safeTitle = title.replace(Regex("""[^a-zA-Z0-9_-]"""), "_").take(30).ifBlank { "photo" }
            val ext = when {
                imageUrl.contains(".png", ignoreCase = true) -> "png"
                imageUrl.contains(".webp", ignoreCase = true) -> "webp"
                else -> "jpg"
            }
            val outFile = File(dolphinDir, "${safeTitle}_${System.currentTimeMillis()}.$ext")
            FileOutputStream(outFile).use { it.write(bytes) }

            android.media.MediaScannerConnection.scanFile(
                context,
                arrayOf(outFile.absolutePath),
                arrayOf("image/$ext"),
                null,
            )
            outFile
        }.getOrNull()
    }

    /**
     * Searches the web or direct URL for matching high-resolution photos.
     */
    suspend fun searchWebPhotos(
        queryOrUrl: String,
        limit: Int = 4,
    ): List<com.example.ai.WebPhotoItem> = withContext(Dispatchers.IO) {
        val clean = queryOrUrl.trim()
        if (clean.isBlank()) return@withContext emptyList()

        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            val isDirectImage = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif").any { clean.contains(it, ignoreCase = true) }
            if (isDirectImage) {
                return@withContext listOf(
                    com.example.ai.WebPhotoItem(
                        title = "Web Photo",
                        imageUrl = clean,
                        pageUrl = clean,
                        source = "Direct URL",
                    )
                )
            }
            val pageImages = extractImagesFromWebPage(clean, limit)
            if (pageImages.isNotEmpty()) return@withContext pageImages
            return@withContext listOf(
                com.example.ai.WebPhotoItem(
                    title = "Web Link",
                    imageUrl = clean,
                    pageUrl = clean,
                    source = "Web Link",
                )
            )
        }

        val results = mutableListOf<com.example.ai.WebPhotoItem>()
        val commonsPhotos = queryWikimediaCommons(clean, limit)
        results.addAll(commonsPhotos)

        if (results.size < limit) {
            val wikiPhotos = queryWikipediaPhotos(clean, limit - results.size)
            results.addAll(wikiPhotos)
        }

        results.take(limit)
    }

    /**
     * Searches web photos and automatically downloads them into Pictures/DolphinAI.
     */
    suspend fun searchAndDownloadWebPhotos(
        context: Context,
        queryOrUrl: String,
        count: Int = 4,
    ): Pair<List<com.example.ai.WebPhotoItem>, List<File>> = withContext(Dispatchers.IO) {
        val photos = searchWebPhotos(queryOrUrl, count)
        val downloadedFiles = mutableListOf<File>()
        for (photo in photos) {
            val file = downloadImageToGallery(context, photo.imageUrl, photo.title)
            if (file != null) {
                downloadedFiles.add(file)
            }
        }
        photos to downloadedFiles
    }

    private fun extractImagesFromWebPage(pageUrl: String, limit: Int): List<com.example.ai.WebPhotoItem> {
        return runCatching {
            val conn = (URL(pageUrl).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:120.0) Gecko/120.0 Firefox/120.0")
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val html = conn.inputStream.bufferedReader().use { it.readText() }

            val found = mutableListOf<com.example.ai.WebPhotoItem>()
            val ogRegex = Regex("""<meta\s+property=["']og:image["']\s+content=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
            val twitterRegex = Regex("""<meta\s+name=["']twitter:image["']\s+content=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
            ogRegex.find(html)?.groupValues?.get(1)?.let { imgUrl ->
                found.add(com.example.ai.WebPhotoItem(title = "Web Photo", imageUrl = imgUrl, pageUrl = pageUrl, source = "Web Media"))
            }
            twitterRegex.find(html)?.groupValues?.get(1)?.let { imgUrl ->
                if (found.none { it.imageUrl == imgUrl }) {
                    found.add(com.example.ai.WebPhotoItem(title = "Social Photo", imageUrl = imgUrl, pageUrl = pageUrl, source = "Social Media"))
                }
            }
            val imgRegex = Regex("""<img[^>]+src=["'](https?://[^"']+\.(?:jpg|jpeg|png|webp))["']""", RegexOption.IGNORE_CASE)
            imgRegex.findAll(html).forEach { m ->
                val src = m.groupValues[1]
                if (found.none { it.imageUrl == src } && !src.contains("icon", ignoreCase = true) && !src.contains("logo", ignoreCase = true)) {
                    found.add(com.example.ai.WebPhotoItem(title = "Page Photo", imageUrl = src, pageUrl = pageUrl, source = "Webpage"))
                }
            }
            found.take(limit)
        }.getOrDefault(emptyList())
    }

    private fun queryWikimediaCommons(query: String, limit: Int): List<com.example.ai.WebPhotoItem> {
        return runCatching {
            val enc = URLEncoder.encode(query.trim(), "UTF-8")
            val searchLimit = (limit * 3).coerceIn(6, 12)
            val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$enc&gsrlimit=$searchLimit&prop=imageinfo&iiprop=url|mime&iiurlwidth=1280&format=json&origin=*"
            val conn = (URL(url).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "DolphinAI/1.0 (Android)")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val pagesObj = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
            val list = mutableListOf<com.example.ai.WebPhotoItem>()
            val keys = pagesObj.keys()
            while (keys.hasNext()) {
                val page = pagesObj.optJSONObject(keys.next()) ?: continue
                val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                val mime = info.optString("mime").lowercase(java.util.Locale.ROOT)
                if (!mime.startsWith("image/jpeg") && !mime.startsWith("image/png") && !mime.startsWith("image/webp")) continue
                val thumb = info.optString("thumburl").ifBlank { info.optString("url") }.trim()
                val rawTitle = page.optString("title").removePrefix("File:").substringBeforeLast('.').replace('_', ' ').trim()
                val pageUrl = info.optString("descriptionurl").trim()
                if (thumb.startsWith("https://")) {
                    list.add(
                        com.example.ai.WebPhotoItem(
                            title = rawTitle.take(80),
                            imageUrl = thumb,
                            pageUrl = pageUrl.ifBlank { thumb },
                            source = "Wikimedia Commons",
                        )
                    )
                }
            }
            list.take(limit)
        }.getOrDefault(emptyList())
    }

    /**
     * Finds local photos stored on the device's external storage / MediaStore.
     */
    fun findDevicePhotos(context: Context, limit: Int = 4): List<com.example.ai.WebPhotoItem> {
        val list = mutableListOf<com.example.ai.WebPhotoItem>()
        runCatching {
            val projection = arrayOf(
                android.provider.MediaStore.Images.Media._ID,
                android.provider.MediaStore.Images.Media.DISPLAY_NAME,
            )
            val sortOrder = "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC"
            context.contentResolver.query(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media.DISPLAY_NAME)
                while (cursor.moveToNext() && list.size < limit) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "Gallery Photo"
                    val contentUri = android.content.ContentUris.withAppendedId(
                        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id,
                    )
                    list.add(
                        com.example.ai.WebPhotoItem(
                            title = name,
                            imageUrl = contentUri.toString(),
                            pageUrl = contentUri.toString(),
                            source = "Gallery",
                        )
                    )
                }
            }
        }
        return list
    }

    private fun queryWikipediaPhotos(query: String, limit: Int): List<com.example.ai.WebPhotoItem> {
        return runCatching {
            val cleanQuery = query.trim()
            val enc = URLEncoder.encode(cleanQuery, "UTF-8")
            val url = "https://en.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=$enc&gsrlimit=$limit&prop=pageimages&pithumbsize=1024&format=json&origin=*"
            val conn = (URL(url).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "DolphinAI/1.0 (Android)")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val pagesObj = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
            val list = mutableListOf<com.example.ai.WebPhotoItem>()
            val keys = pagesObj.keys()
            val allowSpider = cleanQuery.contains("spider", ignoreCase = true)
            while (keys.hasNext()) {
                val page = pagesObj.optJSONObject(keys.next()) ?: continue
                val thumb = page.optJSONObject("thumbnail")?.optString("source").orEmpty().trim()
                val title = page.optString("title").trim()
                // Filter out unrelated "spider bite" or placeholder cards unless user queried for spider
                if (!allowSpider && title.contains("spider bite", ignoreCase = true)) continue
                if (thumb.startsWith("https://")) {
                    list.add(
                        com.example.ai.WebPhotoItem(
                            title = title,
                            imageUrl = thumb,
                            pageUrl = "https://en.wikipedia.org/wiki/${URLEncoder.encode(title.replace(' ', '_'), "UTF-8")}",
                            source = "Wikipedia",
                        )
                    )
                }
            }
            list.take(limit)
        }.getOrDefault(emptyList())
    }
}
