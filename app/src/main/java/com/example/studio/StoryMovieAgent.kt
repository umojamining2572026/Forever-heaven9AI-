package com.example.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.data.AgentModelOption
import com.example.data.StoryScene
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "StoryMovieAgent"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class StoryScriptResult(
    val title: String,
    val caption: String,
    val hashtags: String,
    val scenes: List<StoryScene>,
)

class StoryMovieAgent {

    private val scriptSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Compelling short movie title in the user's language"),
            "caption" to Schema.string(description = "Engaging social media post caption in the user's language"),
            "hashtags" to Schema.string(description = "Space-separated relevant hashtags, e.g. #Burundi #Cinema #Story"),
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "sceneNumber" to Schema.integer(description = "1-based scene number"),
                        "title" to Schema.string(description = "Short scene title in the user's language"),
                        "narration" to Schema.string(description = "Short cinematic voiceover subtitle line (max 110 chars) in the user's language"),
                        "cameraDirection" to Schema.string(description = "Camera shot/lens/lighting note in English"),
                        "visualPrompt" to Schema.string(description = "Photorealistic cinematic film still prompt in English with lighting, framing, textures, and mood. Zero text overlays."),
                    )
                ),
                description = "Exactly 4 dramatic cinematic scenes telling the complete story from opening hook to climax/ending.",
            ),
        )
    )

    private fun buildScriptModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = scriptSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
        )

    private val primaryScriptModel by lazy {
        buildScriptModel(AgentModelOption.HYDROGEN.modelId, ThinkingLevel.LOW)
    }

    private val fallbackScriptModel by lazy {
        buildScriptModel(AgentModelOption.FLASH_LITE.modelId, ThinkingLevel.MINIMAL)
    }

    private val sceneImageModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            },
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    suspend fun generateScreenplay(story: String, style: String): StoryScriptResult {
        val prompt = buildString {
            appendLine("You are an award-winning movie director and screenwriter.")
            appendLine("Turn the following story into a 4-scene cinematic short film storyboard.")
            appendLine("Visual Style: $style (ultra-realistic cinema photography, 35mm anamorphic lens, rich dramatic lighting, film color grading, zero text or logos in images).")
            appendLine("Write title, caption, scene titles, and narration in the SAME language as the user's story (Kirundi if Kirundi).")
            appendLine("Write cameraDirection and visualPrompt in detailed English for photorealistic image generation.")
            appendLine()
            appendLine("Story:")
            appendLine(story.trim())
        }

        val jsonText = try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                streamToString(primaryScriptModel, prompt)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary script model timed out; falling back", e)
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamToString(fallbackScriptModel, prompt)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary script model hit transient error; falling back", e)
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamToString(fallbackScriptModel, prompt)
            }
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("AI returned an empty screenplay.")
        }

        val obj = JSONObject(jsonText)
        val title = obj.optString("title").trim().ifBlank { "Forever Heaven Film" }
        val caption = obj.optString("caption").trim()
        val hashtags = obj.optString("hashtags").trim()
        val scenesArr = obj.getJSONArray("scenes")
        val scenes = (0 until scenesArr.length()).map { i ->
            val s = scenesArr.getJSONObject(i)
            StoryScene(
                sceneNumber = s.optInt("sceneNumber", i + 1),
                title = s.optString("title").trim().ifBlank { "Scene ${i + 1}" },
                narration = s.optString("narration").trim(),
                cameraDirection = s.optString("cameraDirection").trim(),
                visualPrompt = s.optString("visualPrompt").trim(),
                imagePath = "",
            )
        }
        if (scenes.isEmpty()) {
            throw IllegalStateException("Screenplay did not include any scenes.")
        }
        return StoryScriptResult(
            title = title,
            caption = caption,
            hashtags = hashtags,
            scenes = scenes.take(6),
        )
    }

    suspend fun generateScreenplayForPhotos(
        story: String,
        style: String,
        photoPaths: List<String>,
    ): StoryScriptResult {
        val previewBitmaps = withContext(Dispatchers.IO) {
            photoPaths.take(6).mapNotNull { decodeScaledBitmap(it, maxDimension = 768) }
        }
        try {
            val promptContent = content {
                previewBitmaps.forEachIndexed { idx, bmp ->
                    text("Photo ${idx + 1}:")
                    image(bmp)
                }
                text(
                    buildString {
                        appendLine("You are an award-winning movie director and screenwriter.")
                        appendLine("Look carefully at the ${photoPaths.size} photos provided by the user above in order.")
                        appendLine("Create EXACTLY ${photoPaths.size} cinematic scenes — one matching each photo in exact order (Photo 1 -> Scene 1, Photo 2 -> Scene 2, ...).")
                        appendLine("Visual Style mood: $style.")
                        appendLine("Write title, caption, scene titles, and narration in the SAME language as the user's story (Kirundi if Kirundi).")
                        appendLine("Make each narration line emotional, vivid, and cinematic (max 110 chars) so it reads like a real movie subtitle.")
                        if (story.isNotBlank()) {
                            appendLine()
                            appendLine("User Story / Context:")
                            appendLine(story.trim())
                        }
                    }
                )
            }

            val jsonText = try {
                withTimeout(PRIMARY_TIMEOUT_MS) {
                    streamContentToString(primaryScriptModel, promptContent)
                }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary multimodal script model timed out; falling back", e)
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    streamContentToString(fallbackScriptModel, promptContent)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientFailure(e)) throw e
                Log.w(TAG, "Primary multimodal script model hit transient error; falling back", e)
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    streamContentToString(fallbackScriptModel, promptContent)
                }
            }

            if (jsonText.isBlank()) {
                throw IllegalStateException("AI returned an empty screenplay.")
            }

            val obj = JSONObject(jsonText)
            val title = obj.optString("title").trim().ifBlank { "Forever Heaven Film" }
            val caption = obj.optString("caption").trim()
            val hashtags = obj.optString("hashtags").trim()
            val scenesArr = obj.getJSONArray("scenes")
            val scenes = photoPaths.mapIndexed { idx, path ->
                val s = scenesArr.optJSONObject(idx)
                StoryScene(
                    sceneNumber = idx + 1,
                    title = s?.optString("title")?.trim()?.ifBlank { "Scene ${idx + 1}" } ?: "Scene ${idx + 1}",
                    narration = s?.optString("narration")?.trim().orEmpty(),
                    cameraDirection = s?.optString("cameraDirection")?.trim().orEmpty(),
                    visualPrompt = s?.optString("visualPrompt")?.trim().orEmpty(),
                    imagePath = path,
                )
            }
            return StoryScriptResult(
                title = title,
                caption = caption,
                hashtags = hashtags,
                scenes = scenes,
            )
        } finally {
            previewBitmaps.forEach { it.recycle() }
        }
    }

    suspend fun importGalleryPhotos(
        context: Context,
        projectId: String,
        uris: List<Uri>,
    ): List<String> = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "story_frames/$projectId").apply { mkdirs() }
        val savedPaths = mutableListOf<String>()
        uris.take(6).forEachIndexed { idx, uri ->
            val bitmap = decodeScaledBitmapFromUri(context, uri, maxDimension = 1280) ?: return@forEachIndexed
            try {
                val outFile = File(dir, "scene_${idx + 1}.jpg")
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                }
                savedPaths.add(outFile.absolutePath)
            } finally {
                bitmap.recycle()
            }
        }
        savedPaths
    }

    private fun decodeScaledBitmapFromUri(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    private fun decodeScaledBitmap(path: String, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var inSampleSize = 1
        var longest = maxOf(width, height)
        while (longest / inSampleSize > maxDimension) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private suspend fun streamToString(model: GenerativeModel, prompt: String): String {
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            buffer.append(chunk.text.orEmpty())
        }
        return buffer.toString()
    }

    private suspend fun streamContentToString(model: GenerativeModel, content: Content): String {
        val buffer = StringBuilder()
        model.generateContentStream(content).collect { chunk ->
            buffer.append(chunk.text.orEmpty())
        }
        return buffer.toString()
    }

    suspend fun generateSceneImage(
        context: Context,
        projectId: String,
        scene: StoryScene,
        style: String,
    ): String {
        val fullPrompt = buildString {
            append(scene.visualPrompt.ifBlank { scene.narration })
            append(". Style: $style, live-action cinema still, shot on ARRI Alexa 35mm anamorphic lens, natural skin textures, volumetric lighting, shallow depth of field, movie color grading, 16:9 widescreen, no text, no watermarks, no subtitles.")
        }

        val bitmap: Bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
            val response = sceneImageModel.generateContent(fullPrompt)
            val part = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            part?.image
                ?: throw IllegalStateException("Scene ${scene.sceneNumber} returned no image.")
        }

        return withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "story_frames/$projectId").apply { mkdirs() }
            val outFile = File(dir, "scene_${scene.sceneNumber}.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            outFile.absolutePath
        }
    }
}
