package com.example.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.ai.RenderBackendClient
import com.example.data.AgentModelOption
import com.example.data.StoryScene
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val SCRIPT_TIMEOUT_MS = 45_000L
private const val IMAGE_TIMEOUT_MS = 90_000L

data class StoryScriptResult(
    val title: String,
    val caption: String,
    val hashtags: String,
    val scenes: List<StoryScene>,
)

class StoryMovieAgent(
    private val backendClient: RenderBackendClient,
) {
    suspend fun generateScreenplay(
        story: String,
        style: String,
        language: String = "Kirundi",
        directorName: String = "Delphine",
        characters: List<CastCharacter> = emptyList(),
    ): StoryScriptResult {
        val payload = JSONObject().apply {
            put("story", story.trim())
            put("style", style)
            put("language", language)
            put("directorName", directorName)
            put("model", AgentModelOption.FLASH_LITE.modelId)
            put("characters", encodeCharacters(characters))
        }

        val rawResponse = withTimeout(SCRIPT_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.STUDIO_SCRIPT_ENDPOINT,
                payload = payload,
                readTimeoutMs = 45_000,
            )
        }

        val obj = parseScriptJsonObject(rawResponse)
        val title = obj.optString("title").trim().ifBlank { "ROG AI Film" }
        val caption = obj.optString("caption").trim()
        val hashtags = obj.optString("hashtags").trim()
        val scenesArr = obj.optJSONArray("scenes")
            ?: throw IllegalStateException("Screenplay did not include any scenes.")
        val scenes = (0 until scenesArr.length()).map { i ->
            val s = scenesArr.getJSONObject(i)
            StoryScene(
                sceneNumber = s.optInt("sceneNumber", i + 1),
                title = s.optString("title").trim().ifBlank { "Scene ${i + 1}" },
                narration = s.optString("narration").trim(),
                cameraDirection = s.optString("cameraDirection").trim(),
                visualPrompt = s.optString("visualPrompt").trim(),
                imagePath = "",
                speaker = s.optString("speaker").trim(),
                location = s.optString("location").trim(),
                emotion = s.optString("emotion").trim().ifBlank { "calm" },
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
        language: String = "Kirundi",
        directorName: String = "Delphine",
        characters: List<CastCharacter> = emptyList(),
    ): StoryScriptResult {
        val encodedPhotos = withContext(Dispatchers.IO) {
            photoPaths.take(6).mapNotNull { path ->
                val bmp = decodeScaledBitmap(path, maxDimension = 768) ?: return@mapNotNull null
                try {
                    RenderBackendClient.bitmapToBase64Jpeg(bmp, quality = 78)
                } finally {
                    bmp.recycle()
                }
            }
        }

        val payload = JSONObject().apply {
            put("story", story.trim())
            put("style", style)
            put("language", language)
            put("directorName", directorName)
            put("model", AgentModelOption.FLASH_LITE.modelId)
            put("photoCount", photoPaths.size)
            put("photosBase64", JSONArray(encodedPhotos))
            put("characters", encodeCharacters(characters))
        }

        val rawResponse = withTimeout(SCRIPT_TIMEOUT_MS) {
            backendClient.postJson(
                endpointPath = RenderBackendClient.STUDIO_SCRIPT_ENDPOINT,
                payload = payload,
                readTimeoutMs = 45_000,
            )
        }

        val obj = parseScriptJsonObject(rawResponse)
        val title = obj.optString("title").trim().ifBlank { "ROG AI Film" }
        val caption = obj.optString("caption").trim()
        val hashtags = obj.optString("hashtags").trim()
        val scenesArr = obj.optJSONArray("scenes") ?: JSONArray()
        val scenes = photoPaths.mapIndexed { idx, path ->
            val s = scenesArr.optJSONObject(idx)
            StoryScene(
                sceneNumber = idx + 1,
                title = s?.optString("title")?.trim()?.ifBlank { "Scene ${idx + 1}" } ?: "Scene ${idx + 1}",
                narration = s?.optString("narration")?.trim().orEmpty(),
                cameraDirection = s?.optString("cameraDirection")?.trim().orEmpty(),
                visualPrompt = s?.optString("visualPrompt")?.trim().orEmpty(),
                imagePath = path,
                speaker = s?.optString("speaker")?.trim().orEmpty(),
                location = s?.optString("location")?.trim().orEmpty(),
                emotion = s?.optString("emotion")?.trim().orEmpty().ifBlank { "calm" },
            )
        }
        return StoryScriptResult(
            title = title,
            caption = caption,
            hashtags = hashtags,
            scenes = scenes,
        )
    }

    private fun encodeCharacters(characters: List<CastCharacter>): JSONArray {
        val arr = JSONArray()
        characters.take(8).forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("name", c.name)
                    put("isLead", c.isLead)
                    put("voiceGender", c.voiceGender.wireValue)
                    put("emotion", c.emotion.wireValue)
                    put("traitNotes", c.traitNotes)
                }
            )
        }
        return arr
    }

    private fun parseScriptJsonObject(rawBody: String): JSONObject {
        val trimmed = rawBody.trim()
        val direct = runCatching { JSONObject(trimmed) }.getOrNull()
        if (direct != null && direct.has("scenes")) return direct
        val extracted = RenderBackendClient.extractTextFromResponse(trimmed)
        val start = extracted.indexOf('{')
        val end = extracted.lastIndexOf('}')
        if (start != -1 && end > start) {
            return JSONObject(extracted.substring(start, end + 1))
        }
        throw IllegalStateException("Server returned an invalid screenplay response.")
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

        val payload = JSONObject().apply {
            put("projectId", projectId)
            put("sceneNumber", scene.sceneNumber)
            put("prompt", fullPrompt)
            put("style", style)
            put("aspectRatio", "16:9")
        }

        val bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
            try {
                val rawResponse = backendClient.postJson(
                    endpointPath = RenderBackendClient.STUDIO_SCENE_IMAGE_ENDPOINT,
                    payload = payload,
                    readTimeoutMs = RenderBackendClient.getImageReadTimeoutMs(),
                )
                backendClient.resolveBitmapFromResponse(rawResponse).first
            } catch (backendErr: Exception) {
                val msg = backendErr.message.orEmpty().lowercase()
                val isDeprecatedModel404 = ("404" in msg || "not_found" in msg || "is not found" in msg) &&
                    fullPrompt.isNotBlank()
                if (!isDeprecatedModel404) throw backendErr
                val encoded = java.net.URLEncoder.encode("$fullPrompt, $style, cinematic movie frame, no text", "UTF-8")
                backendClient.fetchImageBitmap("https://image.pollinations.ai/prompt/$encoded?width=1280&height=720&nologo=true")
            }
        }

        return withContext(Dispatchers.IO) {
            try {
                val dir = File(context.filesDir, "story_frames/$projectId").apply { mkdirs() }
                val outFile = File(dir, "scene_${scene.sceneNumber}.jpg")
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                }
                outFile.absolutePath
            } finally {
                bitmap.recycle()
            }
        }
    }
}
