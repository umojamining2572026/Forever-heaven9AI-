package com.example.studio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin

enum class SoundtrackMood(val wireValue: String, val label: String) {
    EPIC_DRAMA("epic_drama", "Epic Drama"),
    EMOTIONAL("emotional", "Emotional"),
    AFRICAN_WARMTH("african_warmth", "African Warmth"),
    SUSPENSE("suspense", "Suspense"),
    SILENT("silent", "Silent");

    companion object {
        fun fromWire(value: String?): SoundtrackMood =
            entries.firstOrNull { it.wireValue == value } ?: EPIC_DRAMA
    }
}

object CinemaAudioTrackBuilder {

    private const val SAMPLE_RATE = 44_100
    private const val CHANNEL_COUNT = 1
    private const val BITRATE = 96_000
    private const val MIME_AAC = MediaFormat.MIMETYPE_AUDIO_AAC

    private data class MoodScore(
        val chordsHz: List<DoubleArray>,
        val chordSeconds: Double,
        val pulseStrength: Double,
        val bellMelodyHz: DoubleArray,
        val lowPassAlpha: Double,
        val masterGain: Double,
    )

    private fun moodScoreFor(mood: SoundtrackMood): MoodScore = when (mood) {
        SoundtrackMood.EPIC_DRAMA -> MoodScore(
            chordsHz = listOf(
                doubleArrayOf(110.0, 164.81, 220.0, 261.63), // Am
                doubleArrayOf(87.31, 130.81, 174.61, 220.0), // F
                doubleArrayOf(130.81, 196.0, 261.63, 329.63), // C
                doubleArrayOf(98.0, 146.83, 196.0, 246.94), // G
            ),
            chordSeconds = 4.0,
            pulseStrength = 0.24,
            bellMelodyHz = doubleArrayOf(440.0, 523.25, 392.0, 329.63),
            lowPassAlpha = 0.14,
            masterGain = 0.42,
        )
        SoundtrackMood.EMOTIONAL -> MoodScore(
            chordsHz = listOf(
                doubleArrayOf(130.81, 196.0, 261.63, 329.63), // C
                doubleArrayOf(123.47, 196.0, 246.94, 293.66), // G/B
                doubleArrayOf(110.0, 164.81, 220.0, 261.63), // Am
                doubleArrayOf(87.31, 130.81, 174.61, 220.0), // F
            ),
            chordSeconds = 4.5,
            pulseStrength = 0.06,
            bellMelodyHz = doubleArrayOf(523.25, 493.88, 440.0, 349.23),
            lowPassAlpha = 0.10,
            masterGain = 0.36,
        )
        SoundtrackMood.AFRICAN_WARMTH -> MoodScore(
            chordsHz = listOf(
                doubleArrayOf(146.83, 220.0, 293.66, 369.99), // D
                doubleArrayOf(110.0, 164.81, 220.0, 277.18), // A
                doubleArrayOf(123.47, 185.0, 246.94, 293.66), // Bm
                doubleArrayOf(98.0, 146.83, 196.0, 246.94), // G
            ),
            chordSeconds = 3.5,
            pulseStrength = 0.16,
            bellMelodyHz = doubleArrayOf(587.33, 440.0, 493.88, 554.37, 392.0, 440.0),
            lowPassAlpha = 0.18,
            masterGain = 0.38,
        )
        SoundtrackMood.SUSPENSE -> MoodScore(
            chordsHz = listOf(
                doubleArrayOf(65.41, 130.81, 155.56, 196.0), // Cm
                doubleArrayOf(103.83, 155.56, 207.65, 261.63), // Ab
                doubleArrayOf(87.31, 130.81, 174.61, 207.65), // Fm
                doubleArrayOf(98.0, 146.83, 196.0, 246.94), // G
            ),
            chordSeconds = 4.0,
            pulseStrength = 0.28,
            bellMelodyHz = doubleArrayOf(311.13, 293.66, 261.63, 246.94),
            lowPassAlpha = 0.09,
            masterGain = 0.40,
        )
        SoundtrackMood.SILENT -> throw IllegalArgumentException("Silent mood does not synthesize audio.")
    }

    /**
     * Synthesizes a cinematic ambient score into an AAC .m4a file matching [durationSeconds].
     * Returns null if AAC encoding fails on the device.
     */
    fun generateSoundtrackM4a(
        context: Context,
        projectId: String,
        mood: SoundtrackMood,
        durationSeconds: Float,
    ): File? {
        if (mood == SoundtrackMood.SILENT || durationSeconds <= 0.5f) return null
        val outFile = File(context.cacheDir, "score_${projectId}_${System.currentTimeMillis()}.m4a")
        if (outFile.exists()) outFile.delete()

        val score = moodScoreFor(mood)
        val totalSamples = (durationSeconds * SAMPLE_RATE).toLong().coerceAtLeast(SAMPLE_RATE.toLong())

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return runCatching {
            val format = MediaFormat.createAudioFormat(MIME_AAC, SAMPLE_RATE, CHANNEL_COUNT).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }

            codec = MediaCodec.createEncoderByType(MIME_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            val encoder = codec ?: return null

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val mMuxer = muxer ?: return null
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()

            val chunkSamples = 1024
            val pcmBytes = ByteArray(chunkSamples * 2)
            var sampleOffset = 0L
            var lpState = 0.0
            var inputDone = false
            var eosRetries = 0

            while (true) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val remaining = totalSamples - sampleOffset
                            if (remaining <= 0L) {
                                val eosPtsUs = (sampleOffset * 1_000_000L) / SAMPLE_RATE
                                encoder.queueInputBuffer(
                                    inIdx, 0, 0, eosPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val count = minOf(chunkSamples.toLong(), remaining).toInt()
                                val maxBytes = minOf(count * 2, inBuf.capacity())
                                val actualCount = maxBytes / 2

                                for (i in 0 until actualCount) {
                                    val idx = sampleOffset + i
                                    val t = idx.toDouble() / SAMPLE_RATE.toDouble()
                                    val rawSample = synthesizeSample(t, durationSeconds.toDouble(), score)
                                    lpState += score.lowPassAlpha * (rawSample - lpState)
                                    val clamped = (lpState * 32_767.0).toInt().coerceIn(-32_767, 32_767)
                                    pcmBytes[i * 2] = (clamped and 0xFF).toByte()
                                    pcmBytes[i * 2 + 1] = ((clamped shr 8) and 0xFF).toByte()
                                }
                                inBuf.put(pcmBytes, 0, actualCount * 2)
                                val ptsUs = (sampleOffset * 1_000_000L) / SAMPLE_RATE
                                encoder.queueInputBuffer(inIdx, 0, actualCount * 2, ptsUs, 0)
                                sampleOffset += actualCount
                            }
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, if (inputDone) 10_000L else 0L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && ++eosRetries > 200) {
                            break
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = mMuxer.addTrack(encoder.outputFormat)
                            mMuxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 && muxerStarted) {
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                mMuxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                            }
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            }

            if (outFile.exists() && outFile.length() > 1000L) outFile else null
        }.getOrNull().also {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun synthesizeSample(t: Double, totalDuration: Double, score: MoodScore): Double {
        val chordIdx = ((t / score.chordSeconds).toInt()) % score.chordsHz.size
        val localChordT = t % score.chordSeconds
        val chord = score.chordsHz[chordIdx]

        // Smooth swelling pad envelope across each chord
        val attack = (localChordT / 0.9).coerceIn(0.0, 1.0)
        val release = ((score.chordSeconds - localChordT) / 0.9).coerceIn(0.0, 1.0)
        val padEnv = 0.55 + 0.45 * (attack * release)

        var pad = 0.0
        for (k in chord.indices) {
            val f = chord[k]
            val detune = if (k % 2 == 0) 1.002 else 0.998
            pad += sin(2.0 * PI * f * t) * 0.55
            pad += sin(2.0 * PI * f * detune * t) * 0.30
            if (k == 0) {
                pad += sin(2.0 * PI * (f * 0.5) * t) * 0.40
            }
        }
        pad = (pad / chord.size.toDouble()) * padEnv

        // Subtle cinematic heartbeat pulse every ~0.85s
        val pulsePeriod = 0.85
        val pulseT = t % pulsePeriod
        val pulseEnv = kotlin.math.exp(-pulseT * 10.0)
        val pulse = sin(2.0 * PI * 58.0 * pulseT) * pulseEnv * score.pulseStrength

        // Gentle soft bell/kalimba motif every 1.75s
        val bellStep = 1.75
        val bellIdx = ((t / bellStep).toInt()) % score.bellMelodyHz.size
        val bellT = t % bellStep
        val bellEnv = kotlin.math.exp(-bellT * 3.4) * (bellT / 0.03).coerceIn(0.0, 1.0)
        val bellFreq = score.bellMelodyHz[bellIdx]
        val bell = (sin(2.0 * PI * bellFreq * t) + 0.25 * sin(2.0 * PI * bellFreq * 2.0 * t)) * bellEnv * 0.16

        // Opening fade-in (1.8s) & closing fade-out (2.4s)
        val fadeIn = (t / 1.8).coerceIn(0.0, 1.0)
        val fadeOut = ((totalDuration - t) / 2.4).coerceIn(0.0, 1.0)
        val masterEnv = fadeIn * fadeOut * score.masterGain

        return ((pad + pulse + bell) * masterEnv).coerceIn(-0.98, 0.98)
    }

    /**
     * Losslessly combines a video-only MP4 and an AAC .m4a file into [outputFile].
     * Returns true on success.
     */
    fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File): Boolean {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        return try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val vTrackSrc = findTrack(videoExtractor, "video/") ?: return false
            val aTrackSrc = findTrack(audioExtractor, "audio/") ?: return false

            videoExtractor.selectTrack(vTrackSrc)
            audioExtractor.selectTrack(aTrackSrc)

            val vFormat = videoExtractor.getTrackFormat(vTrackSrc)
            val aFormat = audioExtractor.getTrackFormat(aTrackSrc)

            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstVideoTrack = muxer.addTrack(vFormat)
            val dstAudioTrack = muxer.addTrack(aFormat)
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()

            copySamples(videoExtractor, muxer, dstVideoTrack, buffer, info)
            copySamples(audioExtractor, muxer, dstAudioTrack, buffer, info)
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return i
        }
        return null
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        trackIndex: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
    ) {
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
            info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(trackIndex, buffer, info)
            extractor.advance()
        }
    }
}
