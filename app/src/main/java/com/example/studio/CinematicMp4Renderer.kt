package com.example.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RenderedMovie(
    val filePath: String,
    val shareUri: Uri,
    val galleryUri: Uri?,
)

object CinematicMp4Renderer {

    private const val WIDTH = 960
    private const val HEIGHT = 540
    private const val FPS = 15
    private const val BITRATE = 2_400_000
    private const val SCENE_SECONDS = 4
    private const val TRANSITION_FRAMES = 10
    private const val MIME_TYPE = MediaFormat.MIMETYPE_VIDEO_AVC

    suspend fun renderStoryToMp4(
        context: Context,
        projectId: String,
        title: String,
        scenes: List<StoryScene>,
        sceneSeconds: Float = SCENE_SECONDS.toFloat(),
        fps: Int = FPS,
        onProgress: (Float) -> Unit = {},
    ): RenderedMovie = withContext(Dispatchers.Default) {
        val validFps = fps.coerceIn(10, 30)
        val validSceneSeconds = sceneSeconds.coerceIn(1.5f, 10.0f)
        val validScenes = scenes.filter { it.imagePath.isNotBlank() && File(it.imagePath).exists() }
        require(validScenes.isNotEmpty()) { "Generate at least one scene image before rendering MP4." }

        val bitmaps = validScenes.map { scene ->
            decodeCenterCropBitmap(scene.imagePath, WIDTH + 120, HEIGHT + 68)
        }

        val moviesDir = File(context.filesDir, "movies").apply { mkdirs() }
        val outputFile = File(moviesDir, "${projectId}.mp4")
        if (outputFile.exists()) outputFile.delete()

        val format = MediaFormat.createVideoFormat(MIME_TYPE, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, validFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MIME_TYPE)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false

        val frameBitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val frameCanvas = Canvas(frameBitmap)
        val nextBitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val nextCanvas = Canvas(nextBitmap)
        val pixels = IntArray(WIDTH * HEIGHT)

        val framesPerScene = (validSceneSeconds * validFps).toInt().coerceAtLeast(validFps)
        val totalFrames = validScenes.size * framesPerScene
        val bufferInfo = MediaCodec.BufferInfo()

        var frameIndex = 0
        try {
            for (sceneIdx in validScenes.indices) {
                val scene = validScenes[sceneIdx]
                val currentSrc = bitmaps[sceneIdx]
                val hasNext = sceneIdx < validScenes.lastIndex
                val nextSrc = if (hasNext) bitmaps[sceneIdx + 1] else null

                for (localFrame in 0 until framesPerScene) {
                    val progress = localFrame.toFloat() / (framesPerScene - 1).coerceAtLeast(1)
                    drawCinematicSceneFrame(
                        canvas = frameCanvas,
                        source = currentSrc,
                        progress = progress,
                        zoomIn = sceneIdx % 2 == 0,
                        panRight = sceneIdx % 3 != 1,
                        subtitle = scene.narration,
                        filmTitle = if (sceneIdx == 0 && localFrame < validFps * 2) title else null,
                        fadeInAlpha = if (sceneIdx == 0 && localFrame < 10) localFrame / 10f else 1f,
                    )

                    if (hasNext && nextSrc != null && localFrame >= framesPerScene - TRANSITION_FRAMES) {
                        val blend = (localFrame - (framesPerScene - TRANSITION_FRAMES) + 1).toFloat() / TRANSITION_FRAMES
                        drawCinematicSceneFrame(
                            canvas = nextCanvas,
                            source = nextSrc,
                            progress = 0f,
                            zoomIn = (sceneIdx + 1) % 2 == 0,
                            panRight = (sceneIdx + 1) % 3 != 1,
                            subtitle = validScenes[sceneIdx + 1].narration,
                            filmTitle = null,
                            fadeInAlpha = 1f,
                        )
                        val alphaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            alpha = (blend.coerceIn(0f, 1f) * 255).toInt()
                        }
                        frameCanvas.drawBitmap(nextBitmap, 0f, 0f, alphaPaint)
                    }

                    val ptsUs = (frameIndex * 1_000_000L) / validFps
                    encodeBitmapFrame(encoder, frameBitmap, pixels, ptsUs)

                    val drainResult = drainEncoder(encoder, muxer, bufferInfo, trackIndex, muxerStarted, endOfStream = false)
                    trackIndex = drainResult.first
                    muxerStarted = drainResult.second

                    frameIndex++
                    if (frameIndex % 4 == 0 || frameIndex == totalFrames) {
                        onProgress(frameIndex.toFloat() / totalFrames.toFloat())
                    }
                }
            }

            // Signal EOS
            val eosIndex = encoder.dequeueInputBuffer(10_000L)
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

        val galleryUri = saveToMediaStore(context, outputFile, title)
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outputFile,
        )
        RenderedMovie(
            filePath = outputFile.absolutePath,
            shareUri = shareUri,
            galleryUri = galleryUri,
        )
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

    private fun drawCinematicSceneFrame(
        canvas: Canvas,
        source: Bitmap,
        progress: Float,
        zoomIn: Boolean,
        panRight: Boolean,
        subtitle: String,
        filmTitle: String?,
        fadeInAlpha: Float,
    ) {
        canvas.drawColor(Color.BLACK)

        // Smooth Ken Burns cinema motion
        val eased = progress * progress * (3f - 2f * progress)
        val scale = if (zoomIn) 1.0f + 0.08f * eased else 1.08f - 0.08f * eased
        val maxShiftX = (source.width - WIDTH).coerceAtLeast(0).toFloat()
        val panFactor = if (panRight) eased else (1f - eased)
        val drawW = WIDTH * scale
        val drawH = HEIGHT * scale
        val offsetX = (WIDTH - drawW) / 2f + (panFactor - 0.5f) * (maxShiftX * 0.25f)
        val offsetY = (HEIGHT - drawH) / 2f

        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (fadeInAlpha.coerceIn(0f, 1f) * 255).toInt()
        }
        canvas.drawBitmap(
            source,
            null,
            RectF(offsetX, offsetY, offsetX + drawW, offsetY + drawH),
            imagePaint,
        )

        // Subtle cinematic gradient for subtitle readability
        val gradientPaint = Paint().apply {
            shader = LinearGradient(
                0f,
                HEIGHT * 0.58f,
                0f,
                HEIGHT.toFloat(),
                Color.TRANSPARENT,
                Color.argb(215, 0, 0, 0),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, HEIGHT * 0.58f, WIDTH.toFloat(), HEIGHT.toFloat(), gradientPaint)

        // Cinematic widescreen letterbox bars (2.39:1 feel)
        val barH = 38f
        val barPaint = Paint().apply { color = Color.BLACK }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), barH, barPaint)
        canvas.drawRect(0f, HEIGHT - barH, WIDTH.toFloat(), HEIGHT.toFloat(), barPaint)

        // Optional opening film title card
        if (!filmTitle.isNullOrBlank()) {
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 36f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                setShadowLayer(12f, 0f, 4f, Color.BLACK)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(filmTitle.take(42), WIDTH / 2f, HEIGHT * 0.44f, titlePaint)
        }

        // Narration subtitle burned into lower third
        if (subtitle.isNotBlank()) {
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(245, 248, 255)
                textSize = 24f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(8f, 0f, 2f, Color.BLACK)
            }
            val layout = StaticLayout.Builder
                .obtain(subtitle, 0, subtitle.length, subPaint, WIDTH - 110)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(2)
                .build()
            canvas.save()
            val yPos = HEIGHT - barH - layout.height - 16f
            canvas.translate(55f, yPos)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun encodeBitmapFrame(
        encoder: MediaCodec,
        bitmap: Bitmap,
        pixels: IntArray,
        ptsUs: Long,
    ) {
        val inputIndex = encoder.dequeueInputBuffer(15_000L)
        if (inputIndex < 0) return

        bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        val inputImage: Image? = encoder.getInputImage(inputIndex)
        if (inputImage != null) {
            fillYuvImageFromArgb(inputImage, pixels, WIDTH, HEIGHT)
            val totalSize = encoder.getInputBuffer(inputIndex)?.capacity() ?: (WIDTH * HEIGHT * 3 / 2)
            encoder.queueInputBuffer(inputIndex, 0, totalSize, ptsUs, 0)
        } else {
            val buffer = encoder.getInputBuffer(inputIndex) ?: return
            buffer.clear()
            val nv12 = argbToNv12(pixels, WIDTH, HEIGHT)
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
                    if (++eosRetries > 100) break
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
