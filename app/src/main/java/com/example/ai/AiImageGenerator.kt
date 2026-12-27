package com.example.ai

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiImageGenerator"
private const val IMAGE_TIMEOUT_MS = 90_000L

enum class GeneratedImageAspect(val wireValue: String, val label: String) {
    SQUARE("1:1", "1:1"),
    LANDSCAPE("16:9", "16:9"),
    PORTRAIT("9:16", "9:16"),
}

data class GeneratedImageResult(
    val filePath: String,
    val modelUsed: String,
    val caption: String,
)

class AiImageGenerator(
    private val backendClient: RenderBackendClient,
) {
    suspend fun generateOrEditImage(
        context: Context,
        prompt: String,
        aspect: GeneratedImageAspect = GeneratedImageAspect.SQUARE,
        sourceImage: Bitmap? = null,
    ): GeneratedImageResult {
        val cleanPrompt = prompt.trim()
        val finalPrompt = if (sourceImage != null) {
            cleanPrompt.ifBlank { "Enhance this photo naturally with balanced lighting and crisp detail." }
        } else {
            cleanPrompt
        }

        val payload = JSONObject().apply {
            put("prompt", finalPrompt)
            put("aspectRatio", aspect.wireValue)
            if (sourceImage != null) {
                put("sourceImageBase64", RenderBackendClient.bitmapToBase64Jpeg(sourceImage, quality = 85))
                put("sourceImageMimeType", "image/jpeg")
            }
        }

        val (bitmap, metaObj, fallbackModel) = withTimeout(IMAGE_TIMEOUT_MS) {
            try {
                val rawResponse = backendClient.postJson(
                    endpointPath = RenderBackendClient.IMAGE_ENDPOINT,
                    payload = payload,
                    readTimeoutMs = RenderBackendClient.getImageReadTimeoutMs(),
                )
                val (bmp, meta) = backendClient.resolveBitmapFromResponse(rawResponse)
                Triple(bmp, meta, null)
            } catch (backendErr: Exception) {
                val msg = backendErr.message.orEmpty().lowercase()
                val isDeprecatedModel404 = ("404" in msg || "not_found" in msg || "is not found" in msg) &&
                    sourceImage == null && finalPrompt.isNotBlank()
                if (!isDeprecatedModel404) throw backendErr

                Log.w(TAG, "Render image model returned 404; trying fallback generator", backendErr)
                val (w, h) = when (aspect) {
                    GeneratedImageAspect.LANDSCAPE -> 1280 to 720
                    GeneratedImageAspect.PORTRAIT -> 720 to 1280
                    GeneratedImageAspect.SQUARE -> 1024 to 1024
                }
                val encoded = java.net.URLEncoder.encode(finalPrompt, "UTF-8")
                val fallbackUrl = "https://image.pollinations.ai/prompt/$encoded?width=$w&height=$h&nologo=true"
                val fallbackBmp = backendClient.fetchImageBitmap(fallbackUrl)
                Triple(fallbackBmp, null, "image-fallback")
            }
        }

        val filePath = withContext(Dispatchers.IO) {
            try {
                val dir = File(context.filesDir, "ai_images").apply { mkdirs() }
                val outFile = File(dir, "dolphin_${UUID.randomUUID().toString().take(12)}.jpg")
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                }
                outFile.absolutePath
            } finally {
                bitmap.recycle()
            }
        }

        val serverCaption = metaObj?.optString("caption")?.trim().orEmpty()
        val caption = serverCaption.ifBlank {
            if (sourceImage != null) {
                "Ifoto yawe yahinduwe (${aspect.label})."
            } else {
                "Ifoto yawe yakozwe (${aspect.label})."
            }
        }
        val modelUsed = fallbackModel
            ?: metaObj?.optString("model")?.trim().orEmpty().ifBlank { "render-gemini-image" }
        return GeneratedImageResult(
            filePath = filePath,
            modelUsed = modelUsed,
            caption = caption,
        )
    }

    companion object {
        fun saveToGallery(context: Context, imagePath: String): Result<Uri> {
            val file = File(imagePath)
            if (!file.exists()) {
                return Result.failure(IllegalStateException("Ifoto ntiyabonetse kuri terefone."))
            }
            return try {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            "${Environment.DIRECTORY_PICTURES}/DolphinAI",
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(IllegalStateException("Ntivyakunze kubika ifoto muri Gallery."))
                val outputStream = resolver.openOutputStream(uri)
                if (outputStream == null) {
                    resolver.delete(uri, null, null)
                    return Result.failure(IllegalStateException("Ntivyakunze kwandika ifoto muri Gallery."))
                }
                outputStream.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                Result.success(uri)
            } catch (e: Exception) {
                Log.e(TAG, "Failed saving generated image to gallery", e)
                Result.failure(e)
            }
        }

        fun shareImage(context: Context, imagePath: String, caption: String = ""): Boolean {
            val file = File(imagePath)
            if (!file.exists()) return false
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newUri(context.contentResolver, "Dolphin AI Image", uri)
            }
            val chooser = Intent.createChooser(intent, "Sangira ifoto ya AI").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching {
                context.startActivity(chooser)
                true
            }.getOrDefault(false)
        }
    }
}
