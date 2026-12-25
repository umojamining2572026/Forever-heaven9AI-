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
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val TAG = "AiImageGenerator"
private const val IMAGE_TIMEOUT_MS = 60_000L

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

class AiImageGenerator {

    private fun buildModel(aspect: GeneratedImageAspect): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = when (aspect) {
                    GeneratedImageAspect.SQUARE -> ImageConfig.builder()
                        .setAspectRatio(AspectRatio.SQUARE_1x1)
                        .setImageSize(ImageSize.SIZE_1K)
                        .build()
                    GeneratedImageAspect.LANDSCAPE -> ImageConfig.builder()
                        .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                        .setImageSize(ImageSize.SIZE_1K)
                        .build()
                    GeneratedImageAspect.PORTRAIT -> ImageConfig.builder()
                        .setAspectRatio(AspectRatio.PORTRAIT_9x16)
                        .setImageSize(ImageSize.SIZE_1K)
                        .build()
                }
            },
        )

    private val squareModel by lazy { buildModel(GeneratedImageAspect.SQUARE) }
    private val landscapeModel by lazy { buildModel(GeneratedImageAspect.LANDSCAPE) }
    private val portraitModel by lazy { buildModel(GeneratedImageAspect.PORTRAIT) }

    private fun modelFor(aspect: GeneratedImageAspect): GenerativeModel = when (aspect) {
        GeneratedImageAspect.SQUARE -> squareModel
        GeneratedImageAspect.LANDSCAPE -> landscapeModel
        GeneratedImageAspect.PORTRAIT -> portraitModel
    }

    suspend fun generateOrEditImage(
        context: Context,
        prompt: String,
        aspect: GeneratedImageAspect = GeneratedImageAspect.SQUARE,
        sourceImage: Bitmap? = null,
    ): GeneratedImageResult {
        val model = modelFor(aspect)
        val cleanPrompt = prompt.trim()
        val finalPrompt = if (sourceImage != null) {
            cleanPrompt.ifBlank { "Enhance this photo naturally with balanced lighting and crisp detail." }
        } else {
            cleanPrompt
        }

        val bitmap: Bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
            val response = if (sourceImage != null) {
                model.generateContent(
                    content {
                        image(sourceImage)
                        text(finalPrompt)
                    }
                )
            } else {
                model.generateContent(finalPrompt)
            }
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            imagePart?.image
                ?: throw IllegalStateException("AI ntiyagarukanye ifoto. Gerageza ukundi gusobanura.")
        }

        val filePath = withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "ai_images").apply { mkdirs() }
            val outFile = File(dir, "fh8_${UUID.randomUUID().toString().take(12)}.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            outFile.absolutePath
        }

        val caption = if (sourceImage != null) {
            "Ifoto yawe yahinduwe na AI (${aspect.label})."
        } else {
            "Ifoto yawe yakozwe na AI (${aspect.label})."
        }
        return GeneratedImageResult(
            filePath = filePath,
            modelUsed = "gemini-nano-banana-2.1",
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
                            "${Environment.DIRECTORY_PICTURES}/ForeverHeaven8",
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(IllegalStateException("Ntivyakunze kubika ifoto muri Gallery."))
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                } ?: return Result.failure(IllegalStateException("Ntivyakunze kwandika ifoto muri Gallery."))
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
                clipData = ClipData.newUri(context.contentResolver, "Forever Heaven 8 AI Image", uri)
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
