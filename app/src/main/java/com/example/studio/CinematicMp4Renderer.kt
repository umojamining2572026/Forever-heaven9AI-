package com.example.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.data.StoryScene
import java.io.File
import java.io.FileInputStream
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class VideoAspectPreset(
    val wireValue: String,
    val label: String,
    val width: Int,
    val height: Int,
    val useLetterbox: Boolean,
) {
    CINEMA_16_9("16:9", "16:9 Cinema", 1280, 720, true),
    REELS_9_16("9:16", "9:16 Reels", 720, 1280, false),
    SQUARE_1_1("1:1", "1:1 Square", 720, 720, false);

    companion object {
        fun fromWire(value: String?): VideoAspectPreset =
            entries.firstOrNull { it.wireValue == value } ?: CINEMA_16_9
    }
}

data class RenderedMovie(
    val filePath: String,
    val shareUri: Uri,
    val galleryUri: Uri?,
)

object CinematicMp4Renderer {

    private const val DEFAULT_FPS = 24
    private const val DEFAULT_SCENE_SECONDS = 4.2f
    private const val TITLE_CARD_SECONDS = 2.2f
    private const val END_CARD_SECONDS = 2.0f
    private const val MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC

    private data class BokehParticle(
        val seedX: Float,
        val seedY: Float,
        val radius: Float,
        val speedY: Float,
        val driftX: Float,
        val phase: Float,
        val warm: Boolean,
    )

    private val BOKEH_PARTICLES: List<BokehParticle> = List(18) { i ->
        val f = (i + 1).toFloat()
        BokehParticle(
            seedX = ((i * 53 + 17) % 100) / 100f,
            seedY = ((i * 71 + 11) % 100) / 100f,
            radius = 2.5f + (i % 5) * 1.9f,
            speedY = 0.045f + (i % 4) * 0.022f,
            driftX = 0.015f + (i % 3) * 0.01f,
            phase = f * 1.17f,
            warm = i % 3 != 0,
        )
    }

    suspend fun renderStoryToMp4(
        context: Context,
        projectId: String,
        title: String,
        scenes: List<StoryScene>,
        style: String = "Hollywood Realistic",
        sceneSeconds: Float = DEFAULT_SCENE_SECONDS,
        fps: Int = DEFAULT_FPS,
        aspectPreset: VideoAspectPreset = VideoAspectPreset.CINEMA_16_9,
        soundtrackMood: SoundtrackMood = SoundtrackMood.EPIC_DRAMA,
        directorName: String = "Delphine",
        showRogWatermark: Boolean = true,
        showSubtitles: Boolean = true,
        onProgress: (Float) -> Unit = {},
    ): RenderedMovie = withContext(Dispatchers.Default) {
        val validFps = fps.coerceIn(15, 30)
        val validSceneSeconds = sceneSeconds.coerceIn(2.0f, 10.0f)
        val validScenes = scenes.filter { it.imagePath.isNotBlank() && File(it.imagePath).exists() }
        require(validScenes.isNotEmpty()) { "Generate or pick at least one scene image before rendering MP4." }

        val width = aspectPreset.width
        val height = aspectPreset.height
        val bitrate = if (width * height >= 1280 * 720) 4_200_000 else 3_200_000
        val colorFilter = buildColorGradeFilter(style)
        val accentColor = accentColorForStyle(style)

        val bitmaps = validScenes.map { scene ->
            decodeCenterCropBitmap(scene.imagePath, width + 180, height + 120)
        }

        val moviesDir = File(context.filesDir, "movies").apply { mkdirs() }
        val videoOnlyFile = File(context.cacheDir, "vonly_${projectId}_${System.currentTimeMillis()}.mp4")
        val finalOutputFile = File(moviesDir, "${projectId}.mp4")
        if (videoOnlyFile.exists()) videoOnlyFile.delete()
        if (finalOutputFile.exists()) finalOutputFile.delete()

        val titleFrames = (TITLE_CARD_SECONDS * validFps).toInt().coerceAtLeast(validFps)
        val endFrames = (END_CARD_SECONDS * validFps).toInt().coerceAtLeast(validFps)
        val framesPerScene = (validSceneSeconds * validFps).toInt().coerceAtLeast(validFps)
        val transitionFrames = (validFps * 0.58f).toInt().coerceIn(8, framesPerScene / 3)
        val totalFrames = titleFrames + validScenes.size * framesPerScene + endFrames
        val totalDurationSec = totalFrames.toFloat() / validFps.toFloat()

        val format = MediaFormat.createVideoFormat(MIME_TYPE, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, validFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MIME_TYPE)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(videoOnlyFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false

        val frameBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBitmap)
        val nextBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val nextCanvas = Canvas(nextBitmap)
        val pixels = IntArray(width * height)
        val bufferInfo = MediaCodec.BufferInfo()

        val vignettePaint = createVignettePaint(width, height)
        val barH = if (aspectPreset.useLetterbox) height * 0.088f else 0f

        var frameIndex = 0
        try {
            // 1. Opening Cinema Title Card
            for (local in 0 until titleFrames) {
                val p = local.toFloat() / (titleFrames - 1).coerceAtLeast(1)
                drawOpeningTitleCard(
                    canvas = frameCanvas,
                    width = width,
                    height = height,
                    barH = barH,
                    title = title,
                    styleLabel = style,
                    accentColor = accentColor,
                    progress = p,
                )
                encodeAndDrain(encoder, muxer, frameBitmap, pixels, bufferInfo, (frameIndex * 1_000_000L) / validFps, trackIndex, muxerStarted)
                    .let {
                        trackIndex = it.first
                        muxerStarted = it.second
                    }
                frameIndex++
                if (frameIndex % 6 == 0) {
                    onProgress((frameIndex.toFloat() / totalFrames.toFloat()) * 0.86f)
                }
            }

            // 2. Main Cinema Scenes with Color Grading, Vignette, Bokeh, Dynamic Camera & Transitions
            for (sceneIdx in validScenes.indices) {
                val scene = validScenes[sceneIdx]
                val currentSrc = bitmaps[sceneIdx]
                val hasNext = sceneIdx < validScenes.lastIndex
                val nextSrc = if (hasNext) bitmaps[sceneIdx + 1] else null
                val globalTimeBase = frameIndex.toFloat() / validFps.toFloat()

                for (local in 0 until framesPerScene) {
                    val progress = local.toFloat() / (framesPerScene - 1).coerceAtLeast(1)
                    val sceneTime = globalTimeBase + local.toFloat() / validFps.toFloat()

                    // Smooth opening fade on Scene 1 and gentle fade-to-black at end of last scene
                    val fadeIn = if (sceneIdx == 0 && local < validFps / 2) local / (validFps / 2f) else 1f
                    val fadeOut = if (!hasNext && local >= framesPerScene - validFps / 2) {
                        ((framesPerScene - 1 - local).toFloat() / (validFps / 2f)).coerceIn(0f, 1f)
                    } else 1f

                    val sceneSubtitle = if (!showSubtitles) {
                        ""
                    } else if (scene.speaker.isNotBlank() && scene.narration.isNotBlank()) {
                        "${scene.speaker.uppercase()}: ${scene.narration}"
                    } else {
                        scene.narration
                    }

                    drawCinematicSceneFrame(
                        canvas = frameCanvas,
                        width = width,
                        height = height,
                        barH = barH,
                        source = currentSrc,
                        colorFilter = colorFilter,
                        vignettePaint = vignettePaint,
                        accentColor = accentColor,
                        progress = progress,
                        sceneTimeSec = sceneTime,
                        motionMode = sceneIdx % 6,
                        chapterLabel = "SCENE ${sceneIdx + 1} OF ${validScenes.size}" + (if (scene.location.isNotBlank()) " · ${scene.location.uppercase().take(22)}" else ""),
                        subtitle = sceneSubtitle,
                        frameAlpha = minOf(fadeIn, fadeOut),
                        localSeconds = local.toFloat() / validFps.toFloat(),
                        sceneDurationSec = validSceneSeconds,
                        showRogWatermark = showRogWatermark,
                    )

                    if (hasNext && nextSrc != null && local >= framesPerScene - transitionFrames) {
                        val t = (local - (framesPerScene - transitionFrames) + 1).toFloat() / transitionFrames.toFloat()
                        val easedT = t * t * (3f - 2f * t)
                        val transitionType = sceneIdx % 3
                        val nextScene = validScenes[sceneIdx + 1]
                        val nextSubtitle = if (!showSubtitles) {
                            ""
                        } else if (nextScene.speaker.isNotBlank() && nextScene.narration.isNotBlank()) {
                            "${nextScene.speaker.uppercase()}: ${nextScene.narration}"
                        } else {
                            nextScene.narration
                        }

                        when (transitionType) {
                            1 -> {
                                // Dramatic Dip-to-Black movie cut
                                val blackAlpha = if (easedT < 0.5f) easedT * 2f else (1f - easedT) * 2f
                                if (easedT >= 0.5f) {
                                    drawCinematicSceneFrame(
                                        canvas = frameCanvas,
                                        width = width,
                                        height = height,
                                        barH = barH,
                                        source = nextSrc,
                                        colorFilter = colorFilter,
                                        vignettePaint = vignettePaint,
                                        accentColor = accentColor,
                                        progress = 0f,
                                        sceneTimeSec = sceneTime,
                                        motionMode = (sceneIdx + 1) % 6,
                                        chapterLabel = "SCENE ${sceneIdx + 2} OF ${validScenes.size}" + (if (nextScene.location.isNotBlank()) " · ${nextScene.location.uppercase().take(22)}" else ""),
                                        subtitle = nextSubtitle,
                                        frameAlpha = 1f,
                                        localSeconds = 0f,
                                        sceneDurationSec = validSceneSeconds,
                                        showRogWatermark = showRogWatermark,
                                    )
                                }
                                frameCanvas.drawColor(Color.argb((blackAlpha.coerceIn(0f, 1f) * 255).toInt(), 0, 0, 0))
                            }
                            else -> {
                                // Smooth Cross-Dissolve + soft cinematic Light Leak sweep
                                drawCinematicSceneFrame(
                                    canvas = nextCanvas,
                                    width = width,
                                    height = height,
                                    barH = barH,
                                    source = nextSrc,
                                    colorFilter = colorFilter,
                                    vignettePaint = vignettePaint,
                                    accentColor = accentColor,
                                    progress = 0f,
                                    sceneTimeSec = sceneTime,
                                    motionMode = (sceneIdx + 1) % 6,
                                    chapterLabel = "SCENE ${sceneIdx + 2} OF ${validScenes.size}" + (if (nextScene.location.isNotBlank()) " · ${nextScene.location.uppercase().take(22)}" else ""),
                                    subtitle = nextSubtitle,
                                    frameAlpha = 1f,
                                    localSeconds = 0f,
                                    sceneDurationSec = validSceneSeconds,
                                    showRogWatermark = showRogWatermark,
                                )
                                val blendPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    alpha = (easedT.coerceIn(0f, 1f) * 255).toInt()
                                }
                                frameCanvas.drawBitmap(nextBitmap, 0f, 0f, blendPaint)
                                drawLightLeakSweep(frameCanvas, width, height, easedT, accentColor)
                            }
                        }

                        // Keep crisp letterbox bars on top of transition effects
                        drawLetterboxBars(frameCanvas, width, height, barH)
                    }

                    encodeAndDrain(encoder, muxer, frameBitmap, pixels, bufferInfo, (frameIndex * 1_000_000L) / validFps, trackIndex, muxerStarted)
                        .let {
                            trackIndex = it.first
                            muxerStarted = it.second
                        }
                    frameIndex++
                    if (frameIndex % 6 == 0 || frameIndex == totalFrames) {
                        onProgress((frameIndex.toFloat() / totalFrames.toFloat()) * 0.86f)
                    }
                }
            }

            // 3. Closing Credits Card
            for (local in 0 until endFrames) {
                val p = local.toFloat() / (endFrames - 1).coerceAtLeast(1)
                drawEndCreditsCard(
                    canvas = frameCanvas,
                    width = width,
                    height = height,
                    barH = barH,
                    title = title,
                    directorName = directorName,
                    accentColor = accentColor,
                    progress = p,
                )
                encodeAndDrain(encoder, muxer, frameBitmap, pixels, bufferInfo, (frameIndex * 1_000_000L) / validFps, trackIndex, muxerStarted)
                    .let {
                        trackIndex = it.first
                        muxerStarted = it.second
                    }
                frameIndex++
                if (frameIndex % 6 == 0 || frameIndex == totalFrames) {
                    onProgress((frameIndex.toFloat() / totalFrames.toFloat()) * 0.86f)
                }
            }

            // Signal EOS
            val eosIndex = encoder.dequeueInputBuffer(15_000L)
            if (eosIndex >= 0) {
                encoder.queueInputBuffer(
                    eosIndex,
                    0,
                    0,
                    (frameIndex * 1_000_000L) / validFps,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
            }
            val finalDrain = drainEncoder(encoder, muxer, bufferInfo, trackIndex, muxerStarted, endOfStream = true)
            trackIndex = finalDrain.first
            muxerStarted = finalDrain.second
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
            frameBitmap.recycle()
            nextBitmap.recycle()
            bitmaps.forEach { it.recycle() }
        }

        // 4. Optional Built-in Cinematic Soundtrack Synthesis & Lossless Mux
        onProgress(0.90f)
        var muxedWithAudio = false
        var tempAudioFile: File? = null
        if (soundtrackMood != SoundtrackMood.SILENT) {
            tempAudioFile = CinemaAudioTrackBuilder.generateSoundtrackM4a(
                context = context,
                projectId = projectId,
                mood = soundtrackMood,
                durationSeconds = totalDurationSec,
            )
            onProgress(0.95f)
            if (tempAudioFile != null && tempAudioFile.exists()) {
                muxedWithAudio = CinemaAudioTrackBuilder.muxVideoAndAudio(
                    videoFile = videoOnlyFile,
                    audioFile = tempAudioFile,
                    outputFile = finalOutputFile,
                )
            }
        }
        tempAudioFile?.delete()

        if (!muxedWithAudio || !finalOutputFile.exists() || finalOutputFile.length() == 0L) {
            if (finalOutputFile.exists()) finalOutputFile.delete()
            videoOnlyFile.copyTo(finalOutputFile, overwrite = true)
        }
        videoOnlyFile.delete()

        onProgress(0.99f)
        val galleryUri = saveToMediaStore(context, finalOutputFile, title)
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            finalOutputFile,
        )
        onProgress(1f)
        RenderedMovie(
            filePath = finalOutputFile.absolutePath,
            shareUri = shareUri,
            galleryUri = galleryUri,
        )
    }

    private fun encodeAndDrain(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        frameBitmap: Bitmap,
        pixels: IntArray,
        bufferInfo: MediaCodec.BufferInfo,
        ptsUs: Long,
        trackIndex: Int,
        muxerStarted: Boolean,
    ): Pair<Int, Boolean> {
        encodeBitmapFrame(encoder, frameBitmap, pixels, ptsUs)
        return drainEncoder(encoder, muxer, bufferInfo, trackIndex, muxerStarted, endOfStream = false)
    }

    private fun accentColorForStyle(style: String): Int = when {
        style.contains("African", ignoreCase = true) -> Color.rgb(245, 179, 66)
        style.contains("Sci-Fi", ignoreCase = true) -> Color.rgb(56, 217, 255)
        style.contains("Noir", ignoreCase = true) -> Color.rgb(220, 224, 232)
        style.contains("Doc", ignoreCase = true) -> Color.rgb(125, 211, 180)
        else -> Color.rgb(245, 198, 108) // Hollywood gold
    }

    private fun buildColorGradeFilter(style: String): ColorMatrixColorFilter {
        val matrix = ColorMatrix()
        when {
            style.contains("Noir", ignoreCase = true) -> {
                val bw = ColorMatrix().apply { setSaturation(0f) }
                val contrast = ColorMatrix(
                    floatArrayOf(
                        1.26f, 0f, 0f, 0f, -24f,
                        0f, 1.26f, 0f, 0f, -24f,
                        0f, 0f, 1.26f, 0f, -24f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
                matrix.postConcat(bw)
                matrix.postConcat(contrast)
            }
            style.contains("African", ignoreCase = true) -> {
                // Warm golden-hour richness & deep lush shadows
                val sat = ColorMatrix().apply { setSaturation(1.16f) }
                val warm = ColorMatrix(
                    floatArrayOf(
                        1.10f, 0f, 0f, 0f, 8f,
                        0f, 1.03f, 0f, 0f, 2f,
                        0f, 0f, 0.90f, 0f, -6f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
                matrix.postConcat(sat)
                matrix.postConcat(warm)
            }
            style.contains("Sci-Fi", ignoreCase = true) -> {
                // Moody cyan-tinted high-contrast thriller look
                val sat = ColorMatrix().apply { setSaturation(0.92f) }
                val cool = ColorMatrix(
                    floatArrayOf(
                        0.92f, 0f, 0f, 0f, -8f,
                        0f, 1.06f, 0f, 0f, 0f,
                        0f, 0f, 1.20f, 0f, 10f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
                matrix.postConcat(sat)
                matrix.postConcat(cool)
            }
            style.contains("Doc", ignoreCase = true) -> {
                // Natural crisp film stock
                val sat = ColorMatrix().apply { setSaturation(0.84f) }
                val clean = ColorMatrix(
                    floatArrayOf(
                        1.04f, 0f, 0f, 0f, -4f,
                        0f, 1.04f, 0f, 0f, -4f,
                        0f, 0f, 1.04f, 0f, -4f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
                matrix.postConcat(sat)
                matrix.postConcat(clean)
            }
            else -> {
                // Hollywood Realistic: subtle teal-and-orange blockbuster contrast
                val sat = ColorMatrix().apply { setSaturation(1.08f) }
                val cinema = ColorMatrix(
                    floatArrayOf(
                        1.09f, 0f, 0f, 0f, -4f,
                        0f, 1.03f, 0f, 0f, -2f,
                        0f, 0f, 1.08f, 0f, 6f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
                matrix.postConcat(sat)
                matrix.postConcat(cinema)
            }
        }
        return ColorMatrixColorFilter(matrix)
    }

    private fun createVignettePaint(width: Int, height: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val radius = maxOf(width, height) * 0.72f
        shader = RadialGradient(
            width / 2f,
            height / 2f,
            radius,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(40, 0, 0, 0),
                Color.argb(165, 0, 0, 0),
            ),
            floatArrayOf(0.45f, 0.76f, 1.0f),
            Shader.TileMode.CLAMP,
        )
    }

    private fun drawOpeningTitleCard(
        canvas: Canvas,
        width: Int,
        height: Int,
        barH: Float,
        title: String,
        styleLabel: String,
        accentColor: Int,
        progress: Float,
    ) {
        canvas.drawColor(Color.rgb(5, 8, 16))
        val glowAlpha = (sin(progress * PI).toFloat() * 72f).toInt().coerceIn(0, 90)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                width / 2f,
                height / 2f,
                maxOf(width, height) * 0.55f,
                Color.argb(glowAlpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)

        val fade = when {
            progress < 0.25f -> progress / 0.25f
            progress > 0.78f -> (1f - progress) / 0.22f
            else -> 1f
        }.coerceIn(0f, 1f)
        val alphaInt = (fade * 255).toInt()
        val scale = 0.94f + 0.08f * progress

        canvas.save()
        canvas.scale(scale, scale, width / 2f, height / 2f)

        val minDim = minOf(width, height).toFloat()
        val studioPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alphaInt, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            textSize = minDim * 0.030f
            letterSpacing = 0.22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "ROG AI FILM STUDIO  ·  ${styleLabel.uppercase()}",
            width / 2f,
            height * 0.39f,
            studioPaint,
        )

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alphaInt, 250, 252, 255)
            textSize = minDim * 0.072f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            setShadowLayer(18f, 0f, 6f, Color.BLACK)
        }
        val titleText = title.trim().ifBlank { "ROG AI Film" }.take(56)
        val layout = StaticLayout.Builder
            .obtain(titleText, 0, titleText.length, titlePaint, (width * 0.78f).toInt())
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .build()
        canvas.save()
        canvas.translate(width * 0.11f, height * 0.44f)
        layout.draw(canvas)
        canvas.restore()

        val lineWidth = width * 0.34f * (0.35f + 0.65f * progress).coerceAtMost(1f)
        val lineY = height * 0.46f + layout.height + 16f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((fade * 220).toInt(), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            strokeWidth = 3f
        }
        canvas.drawLine(width / 2f - lineWidth / 2f, lineY, width / 2f + lineWidth / 2f, lineY, linePaint)

        canvas.restore()
        drawLetterboxBars(canvas, width, height, barH)
    }

    private fun drawEndCreditsCard(
        canvas: Canvas,
        width: Int,
        height: Int,
        barH: Float,
        title: String,
        directorName: String,
        accentColor: Int,
        progress: Float,
    ) {
        canvas.drawColor(Color.rgb(4, 6, 12))
        val fade = when {
            progress < 0.25f -> progress / 0.25f
            progress > 0.72f -> (1f - progress) / 0.28f
            else -> 1f
        }.coerceIn(0f, 1f)
        val alphaInt = (fade * 255).toInt()
        val minDim = minOf(width, height).toFloat()

        val endPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alphaInt, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            textSize = minDim * 0.068f
            letterSpacing = 0.26f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("THE END", width / 2f, height * 0.44f, endPaint)

        val creditPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((fade * 225).toInt(), 235, 240, 248)
            textSize = minDim * 0.032f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Directed by $directorName", width / 2f, height * 0.54f, creditPaint)

        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((fade * 170).toInt(), 160, 178, 200)
            textSize = minDim * 0.025f
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${title.take(36)}  ·  ROG AI FILM STUDIO", width / 2f, height * 0.61f, subPaint)

        drawLetterboxBars(canvas, width, height, barH)
    }

    private fun drawCinematicSceneFrame(
        canvas: Canvas,
        width: Int,
        height: Int,
        barH: Float,
        source: Bitmap,
        colorFilter: ColorMatrixColorFilter,
        vignettePaint: Paint,
        accentColor: Int,
        progress: Float,
        sceneTimeSec: Float,
        motionMode: Int,
        chapterLabel: String,
        subtitle: String,
        frameAlpha: Float,
        localSeconds: Float,
        sceneDurationSec: Float,
        showRogWatermark: Boolean = true,
    ) {
        canvas.drawColor(Color.BLACK)

        // Smooth S-curve Ken Burns with 6 varied camera moves
        val eased = progress * progress * (3f - 2f * progress)
        val extraW = (source.width - width).coerceAtLeast(0).toFloat()
        val extraH = (source.height - height).coerceAtLeast(0).toFloat()

        val scale: Float
        val panX: Float
        val panY: Float
        when (motionMode) {
            0 -> { // Slow Dolly Zoom In
                scale = 1.01f + 0.11f * eased
                panX = (eased - 0.5f) * extraW * 0.25f
                panY = 0f
            }
            1 -> { // Slow Dolly Zoom Out
                scale = 1.12f - 0.10f * eased
                panX = (0.5f - eased) * extraW * 0.25f
                panY = 0f
            }
            2 -> { // Smooth Pan Right
                scale = 1.07f
                panX = (eased - 0.5f) * extraW * 0.55f
                panY = (eased - 0.5f) * extraH * 0.12f
            }
            3 -> { // Smooth Pan Left
                scale = 1.07f
                panX = (0.5f - eased) * extraW * 0.55f
                panY = (0.5f - eased) * extraH * 0.12f
            }
            4 -> { // Crane Tilt Up
                scale = 1.08f
                panX = 0f
                panY = (0.5f - eased) * extraH * 0.45f
            }
            else -> { // Crane Tilt Down + gentle zoom
                scale = 1.04f + 0.06f * eased
                panX = (eased - 0.5f) * extraW * 0.18f
                panY = (eased - 0.5f) * extraH * 0.45f
            }
        }

        val drawW = width * scale
        val drawH = height * scale
        val offsetX = (width - drawW) / 2f + panX
        val offsetY = (height - drawH) / 2f + panY

        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.colorFilter = colorFilter
            alpha = (frameAlpha.coerceIn(0f, 1f) * 255).toInt()
        }
        canvas.drawBitmap(source, null, RectF(offsetX, offsetY, offsetX + drawW, offsetY + drawH), imagePaint)

        // Subtle animated atmospheric bokeh / dust motes
        drawAtmosphericBokeh(canvas, width, height, sceneTimeSec, accentColor, frameAlpha)

        // Cinema lens vignette
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignettePaint)

        // Bottom readability scrim
        val scrimPaint = Paint().apply {
            shader = LinearGradient(
                0f,
                height * 0.56f,
                0f,
                height.toFloat(),
                Color.TRANSPARENT,
                Color.argb(205, 0, 0, 0),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, height * 0.56f, width.toFloat(), height.toFloat(), scrimPaint)

        // Widescreen cinema letterbox bars (only in 16:9 cinema preset)
        drawLetterboxBars(canvas, width, height, barH)

        // Fading chapter badge (first 1.8s of scene)
        if (localSeconds < 1.8f) {
            val badgeFade = when {
                localSeconds < 0.35f -> localSeconds / 0.35f
                localSeconds > 1.3f -> (1.8f - localSeconds) / 0.5f
                else -> 1f
            }.coerceIn(0f, 1f) * frameAlpha
            val minDim = minOf(width, height).toFloat()
            val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((badgeFade * 225).toInt(), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                textSize = minDim * 0.024f
                letterSpacing = 0.16f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(6f, 0f, 2f, Color.BLACK)
            }
            canvas.drawText(chapterLabel, width * 0.045f, barH + minDim * 0.055f, badgePaint)
        }

        // Translucent ROG Film Studio brand badge (top-right)
        if (showRogWatermark) {
            val minDim = minOf(width, height).toFloat()
            val rogText = "ROG"
            val rogPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((frameAlpha * 230).toInt(), 255, 248, 243)
                textSize = minDim * 0.028f
                letterSpacing = 0.2f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val textW = rogPaint.measureText(rogText)
            val padX = minDim * 0.020f
            val padY = minDim * 0.011f
            val badgeRight = width * 0.96f
            val badgeTop = barH + minDim * 0.028f
            val rect = RectF(
                badgeRight - textW - padX * 2f,
                badgeTop,
                badgeRight,
                badgeTop + rogPaint.textSize + padY * 1.4f,
            )
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((frameAlpha * 140).toInt(), 58, 31, 22)
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = Color.argb((frameAlpha * 190).toInt(), Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            }
            canvas.drawRoundRect(rect, 10f, 10f, bgPaint)
            canvas.drawRoundRect(rect, 10f, 10f, borderPaint)
            canvas.drawText(rogText, rect.left + padX, rect.bottom - padY * 0.65f, rogPaint)
        }

        // Narration subtitle with soft translucent pill + fade in/out
        if (subtitle.isNotBlank()) {
            val subFade = when {
                localSeconds < 0.35f -> localSeconds / 0.35f
                localSeconds > sceneDurationSec - 0.45f -> (sceneDurationSec - localSeconds) / 0.45f
                else -> 1f
            }.coerceIn(0f, 1f) * frameAlpha

            if (subFade > 0.04f) {
                val minDim = minOf(width, height).toFloat()
                val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((subFade * 248).toInt(), 248, 250, 255)
                    textSize = minDim * 0.036f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    setShadowLayer(6f, 0f, 2f, Color.BLACK)
                }
                val maxTextW = (width * 0.80f).toInt()
                val layout = StaticLayout.Builder
                    .obtain(subtitle, 0, subtitle.length, subPaint, maxTextW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(2)
                    .build()

                val textLeft = (width - maxTextW) / 2f
                val bottomMargin = if (barH > 0f) barH + minDim * 0.028f else height * 0.075f
                val topY = height - bottomMargin - layout.height

                var widestLine = 0f
                for (ln in 0 until layout.lineCount) {
                    widestLine = maxOf(widestLine, layout.getLineWidth(ln))
                }
                val pillPadX = minDim * 0.032f
                val pillPadY = minDim * 0.015f
                val pillRect = RectF(
                    (width / 2f - widestLine / 2f - pillPadX).coerceAtLeast(width * 0.04f),
                    topY - pillPadY,
                    (width / 2f + widestLine / 2f + pillPadX).coerceAtMost(width * 0.96f),
                    topY + layout.height + pillPadY,
                )
                val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((subFade * 145).toInt(), 5, 8, 16)
                }
                canvas.drawRoundRect(pillRect, 18f, 18f, pillPaint)

                canvas.save()
                canvas.translate(textLeft, topY)
                layout.draw(canvas)
                canvas.restore()
            }
        }
    }

    private fun drawAtmosphericBokeh(
        canvas: Canvas,
        width: Int,
        height: Int,
        timeSec: Float,
        accentColor: Int,
        frameAlpha: Float,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (p in BOKEH_PARTICLES) {
            val yFrac = ((p.seedY - timeSec * p.speedY) % 1f + 1f) % 1f
            val xFrac = (p.seedX + sin(timeSec * 0.65f + p.phase) * p.driftX).coerceIn(0f, 1f)
            val twinkle = (0.35f + 0.65f * (0.5f + 0.5f * sin(timeSec * 1.9f + p.phase)))
            val alpha = (twinkle * 42f * frameAlpha).toInt().coerceIn(0, 68)
            paint.color = if (p.warm) {
                Color.argb(alpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            } else {
                Color.argb(alpha, 235, 244, 255)
            }
            canvas.drawCircle(xFrac * width, yFrac * height, p.radius, paint)
        }
    }

    private fun drawLightLeakSweep(
        canvas: Canvas,
        width: Int,
        height: Int,
        t: Float,
        accentColor: Int,
    ) {
        val intensity = sin(t * PI).toFloat().coerceIn(0f, 1f)
        val alpha = (intensity * 105f).toInt()
        if (alpha <= 2) return
        val centerX = width * (0.15f + 0.70f * t)
        val leakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                centerX,
                height * 0.42f,
                maxOf(width, height) * 0.58f,
                Color.argb(alpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), leakPaint)
    }

    private fun drawLetterboxBars(canvas: Canvas, width: Int, height: Int, barH: Float) {
        if (barH <= 0f) return
        val barPaint = Paint().apply { color = Color.BLACK }
        canvas.drawRect(0f, 0f, width.toFloat(), barH, barPaint)
        canvas.drawRect(0f, height - barH, width.toFloat(), height.toFloat(), barPaint)
    }

    private fun decodeCenterCropBitmap(path: String, reqW: Int, reqH: Int): Bitmap {
        val raw = BitmapFactory.decodeFile(path)
            ?: throw IllegalStateException("Could not read scene image file.")
        val targetAspect = reqW.toFloat() / reqH.toFloat()
        val srcAspect = raw.width.toFloat() / raw.height.toFloat()

        val cropRect = if (srcAspect > targetAspect) {
            val cropW = (raw.height * targetAspect).toInt()
            val x = (raw.width - cropW) / 2
            Rect(x, 0, x + cropW, raw.height)
        } else {
            val cropH = (raw.width / targetAspect).toInt()
            val y = (raw.height - cropH) / 2
            Rect(0, y, raw.width, y + cropH)
        }

        val out = Bitmap.createBitmap(reqW, reqH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(raw, cropRect, Rect(0, 0, reqW, reqH), paint)
        if (raw !== out) raw.recycle()
        return out
    }

    private fun encodeBitmapFrame(
        encoder: MediaCodec,
        bitmap: Bitmap,
        pixels: IntArray,
        ptsUs: Long,
    ) {
        val inputIndex = encoder.dequeueInputBuffer(15_000L)
        if (inputIndex < 0) return

        val w = bitmap.width
        val h = bitmap.height
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val inputImage: Image? = encoder.getInputImage(inputIndex)
        if (inputImage != null) {
            fillYuvImageFromArgb(inputImage, pixels, w, h)
            val totalSize = encoder.getInputBuffer(inputIndex)?.capacity() ?: (w * h * 3 / 2)
            encoder.queueInputBuffer(inputIndex, 0, totalSize, ptsUs, 0)
        } else {
            val buffer = encoder.getInputBuffer(inputIndex) ?: return
            buffer.clear()
            val nv12 = argbToNv12(pixels, w, h)
            buffer.put(nv12)
            encoder.queueInputBuffer(inputIndex, 0, nv12.size, ptsUs, 0)
        }
    }

    private fun fillYuvImageFromArgb(image: Image, argb: IntArray, width: Int, height: Int) {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        for (j in 0 until height) {
            for (i in 0 until width) {
                val c = argb[j * width + i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF

                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBuf.put(j * yRowStride + i * yPixelStride, y.coerceIn(0, 255).toByte())

                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    val uvRow = j / 2
                    val uvCol = i / 2
                    uBuf.put(uvRow * uRowStride + uvCol * uPixelStride, u.coerceIn(0, 255).toByte())
                    vBuf.put(uvRow * vRowStride + uvCol * vPixelStride, v.coerceIn(0, 255).toByte())
                }
            }
        }
    }

    private fun argbToNv12(argb: IntArray, width: Int, height: Int): ByteArray {
        val frameSize = width * height
        val yuv = ByteArray(frameSize * 3 / 2)
        var yIndex = 0
        var uvIndex = frameSize
        for (j in 0 until height) {
            for (i in 0 until width) {
                val c = argb[j * width + i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yuv[yIndex++] = y.coerceIn(0, 255).toByte()
                if ((j and 1) == 0 && (i and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    yuv[uvIndex++] = u.coerceIn(0, 255).toByte()
                    yuv[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        return yuv
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        currentTrackIndex: Int,
        currentMuxerStarted: Boolean,
        endOfStream: Boolean,
    ): Pair<Int, Boolean> {
        var trackIndex = currentTrackIndex
        var muxerStarted = currentMuxerStarted

        var eosRetries = 0
        while (true) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                    if (++eosRetries > 120) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outIndex)
                    if (encodedData != null && bufferInfo.size > 0 && muxerStarted) {
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                        }
                    }
                    encoder.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
        return trackIndex to muxerStarted
    }

    private fun saveToMediaStore(context: Context, sourceFile: File, title: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val safeName = title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "film" }.take(32)
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "dolphin_${safeName}_${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/DolphinAI")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            val outStream = resolver.openOutputStream(uri)
            if (outStream == null) {
                resolver.delete(uri, null, null)
                return null
            }
            outStream.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        }.getOrNull()
    }
}
