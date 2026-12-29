package com.captionai.app.engine.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Low-memory streaming audio extractor that decodes a video's audio track via
 * [MediaExtractor] + [MediaCodec], downmixes to mono, applies a 2-pole Butterworth
 * low-pass anti-aliasing filter before resampling to 16 kHz, and writes little-endian
 * float32 PCM samples directly to disk.
 *
 * Peak RAM stays under a few megabytes even for long 4K videos.
 */
object AudioExtractor {

    const val TARGET_SAMPLE_RATE = 16_000
    private const val ANTI_ALIAS_CUTOFF_HZ = 7_000.0

    data class ExtractedPcm(
        val file: File,
        val totalSamples: Long,
        val sampleRate: Int = TARGET_SAMPLE_RATE
    ) {
        val durationMs: Long get() = (totalSamples * 1000L) / sampleRate
    }

    data class AudioStats(
        val peak: Float,
        val rms: Float
    )

    /**
     * 2-pole Butterworth low-pass biquad filter used to remove treble/cymbal energy
     * above 7 kHz prior to downsampling music/songs from 44.1/48 kHz to 16 kHz.
     */
    class BiquadLowPassFilter(sampleRate: Int, cutoffHz: Double) {
        private val b0: Float
        private val b1: Float
        private val b2: Float
        private val a1: Float
        private val a2: Float
        private var z1 = 0f
        private var z2 = 0f

        init {
            val safeSr = sampleRate.toDouble().coerceAtLeast(16_000.0)
            val safeCutoff = cutoffHz.coerceIn(500.0, safeSr * 0.45)
            val omega = 2.0 * PI * safeCutoff / safeSr
            val sinW = sin(omega)
            val cosW = cos(omega)
            val alpha = sinW / (2.0 * 0.7071067811865476) // Butterworth Q = 1/sqrt(2)
            val a0 = 1.0 + alpha
            b0 = (((1.0 - cosW) * 0.5) / a0).toFloat()
            b1 = ((1.0 - cosW) / a0).toFloat()
            b2 = (((1.0 - cosW) * 0.5) / a0).toFloat()
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun process(input: Float): Float {
            val out = b0 * input + z1
            z1 = b1 * input - a1 * out + z2
            z2 = b2 * input - a2 * out
            return out
        }
    }

    fun computeAudioStats(samples: FloatArray): AudioStats {
        if (samples.isEmpty()) return AudioStats(0f, 0f)
        var peak = 0f
        var sumSq = 0.0
        for (s in samples) {
            val a = if (s < 0f) -s else s
            if (a > peak) peak = a
            sumSq += s.toDouble() * s.toDouble()
        }
        return AudioStats(peak = peak, rms = sqrt(sumSq / samples.size).toFloat())
    }

    /**
     * Gently boosts quiet vocal/song chunks without clipping so Whisper can hear lyrics clearly.
     * Dead silence (rms < 0.002) is left untouched to avoid amplifying background hiss.
     */
    fun normalizeChunkInPlace(samples: FloatArray, stats: AudioStats = computeAudioStats(samples)) {
        if (stats.rms < 0.002f || stats.peak <= 0.0001f) return
        val targetPeak = 0.85f
        val targetRms = 0.14f
        val desiredGain = minOf(targetPeak / stats.peak, targetRms / stats.rms)
        val gain = desiredGain.coerceIn(0.6f, 6.0f)
        if (gain in 0.92f..1.08f) return
        for (i in samples.indices) {
            samples[i] = (samples[i] * gain).coerceIn(-1f, 1f)
        }
    }

    suspend fun extractToPcm16kMonoFloat(
        context: Context,
        videoUri: Uri,
        outputFile: File,
        expectedDurationMs: Long,
        onProgress: (Float) -> Unit
    ): Result<ExtractedPcm> = withContext(Dispatchers.IO) {
        val requiredBytes = ((expectedDurationMs.coerceAtLeast(1_000L) / 1000L) * 64_000L) + 16L * 1024L * 1024L
        outputFile.parentFile?.mkdirs()
        try {
            val freeBytes = StatFs(outputFile.parentFile!!.absolutePath).availableBytes
            if (freeBytes in 1 until requiredBytes) {
                return@withContext Result.failure(
                    IllegalStateException("Insufficient storage space to extract audio track. Please free some space and retry.")
                )
            }
        } catch (_: Throwable) {
        }

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var rawOut: BufferedOutputStream? = null

        try {
            extractor.setDataSource(context, videoUri, null)

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }

            if (audioTrackIndex < 0 || inputFormat == null) {
                return@withContext Result.failure(
                    IllegalStateException("This video does not contain an audio track to transcribe.")
                )
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                expectedDurationMs * 1_000L
            }.coerceAtLeast(1_000L)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var sourceSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44_100
            var sourceChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            var lowPassFilter: BiquadLowPassFilter? = if (sourceSampleRate > TARGET_SAMPLE_RATE) {
                BiquadLowPassFilter(sourceSampleRate, ANTI_ALIAS_CUTOFF_HZ)
            } else null

            rawOut = BufferedOutputStream(FileOutputStream(outputFile), 64 * 1024)
            val writeBuf = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var totalWrittenSamples = 0L

            var srcPos = 0.0
            var prevSample = 0f
            var hasPrev = false
            var lastProgressEmit = 0L

            while (!outputDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inIdx, 0, sampleSize, extractor.sampleTime, 0
                            )
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            val newRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (newRate != sourceSampleRate) {
                                sourceSampleRate = newRate
                                lowPassFilter = if (sourceSampleRate > TARGET_SAMPLE_RATE) {
                                    BiquadLowPassFilter(sourceSampleRate, ANTI_ALIAS_CUTOFF_HZ)
                                } else null
                            }
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            sourceChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }

                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)

                            val mono = decodeToMonoFloat(outBuf, sourceChannels, pcmEncoding)
                            if (mono.isNotEmpty()) {
                                val step = sourceSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
                                if (sourceSampleRate == TARGET_SAMPLE_RATE) {
                                    for (s in mono) {
                                        writeBuf.putFloat(s.coerceIn(-1f, 1f))
                                        totalWrittenSamples++
                                        if (!writeBuf.hasRemaining()) {
                                            rawOut.write(writeBuf.array(), 0, writeBuf.position())
                                            writeBuf.clear()
                                        }
                                    }
                                } else {
                                    val filter = lowPassFilter
                                    var i = 0
                                    while (i < mono.size) {
                                        val raw = mono[i]
                                        val cur = filter?.process(raw) ?: raw
                                        if (!hasPrev) {
                                            prevSample = cur
                                            hasPrev = true
                                        }
                                        while (srcPos < 1.0) {
                                            val interp = prevSample + (cur - prevSample) * srcPos.toFloat()
                                            writeBuf.putFloat(interp.coerceIn(-1f, 1f))
                                            totalWrittenSamples++
                                            if (!writeBuf.hasRemaining()) {
                                                rawOut.write(writeBuf.array(), 0, writeBuf.position())
                                                writeBuf.clear()
                                            }
                                            srcPos += step
                                        }
                                        srcPos -= 1.0
                                        prevSample = cur
                                        i++
                                    }
                                }
                            }
                        }

                        codec.releaseOutputBuffer(outIdx, false)

                        val now = System.currentTimeMillis()
                        if (now - lastProgressEmit >= 120L) {
                            lastProgressEmit = now
                            val frac = (bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat())
                                .coerceIn(0f, 1f)
                            onProgress(frac)
                        }

                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (writeBuf.position() > 0) {
                rawOut.write(writeBuf.array(), 0, writeBuf.position())
                writeBuf.clear()
            }
            rawOut.flush()
            onProgress(1f)

            if (totalWrittenSamples == 0L) {
                outputFile.delete()
                return@withContext Result.failure(
                    IllegalStateException("Decoded audio track was empty or silent.")
                )
            }

            Result.success(ExtractedPcm(outputFile, totalWrittenSamples, TARGET_SAMPLE_RATE))
        } catch (ce: kotlinx.coroutines.CancellationException) {
            outputFile.delete()
            throw ce
        } catch (t: Throwable) {
            outputFile.delete()
            Result.failure(
                IllegalStateException("Failed to extract audio: ${t.message ?: "decoder error"}", t)
            )
        } finally {
            try { rawOut?.close() } catch (_: Throwable) {}
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    /**
     * Reads a bounded slice of float32 samples from the extracted raw PCM file.
     * Avoids holding the entire audio track in memory during Whisper transcription.
     */
    fun readFloatChunk(file: File, sampleOffset: Long, sampleCount: Int): FloatArray {
        val out = FloatArray(sampleCount)
        val byteBuffer = ByteBuffer.allocate(sampleCount * 4).order(ByteOrder.LITTLE_ENDIAN)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(sampleOffset * 4L)
            val dest = byteBuffer.array()
            var totalRead = 0
            while (totalRead < dest.size) {
                val n = raf.read(dest, totalRead, dest.size - totalRead)
                if (n <= 0) break
                totalRead += n
            }
            byteBuffer.limit(totalRead)
            byteBuffer.position(0)
            val floatsRead = totalRead / 4
            for (i in 0 until floatsRead) {
                out[i] = byteBuffer.getFloat()
            }
            return if (floatsRead == sampleCount) out else out.copyOf(floatsRead)
        }
    }

    private fun decodeToMonoFloat(
        buffer: ByteBuffer,
        channels: Int,
        pcmEncoding: Int
    ): FloatArray {
        val ch = channels.coerceAtLeast(1)
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val totalFloats = buffer.remaining() / 4
                val frames = totalFloats / ch
                val out = FloatArray(frames)
                for (f in 0 until frames) {
                    var sum = 0f
                    for (c in 0 until ch) sum += buffer.getFloat()
                    out[f] = sum / ch
                }
                out
            }

            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val totalSamples = buffer.remaining() / 3
                val frames = totalSamples / ch
                val out = FloatArray(frames)
                for (f in 0 until frames) {
                    var sum = 0f
                    for (c in 0 until ch) {
                        val b0 = buffer.get().toInt() and 0xFF
                        val b1 = buffer.get().toInt() and 0xFF
                        val b2 = buffer.get().toInt() // sign-extended MSB
                        val s24 = (b2 shl 16) or (b1 shl 8) or b0
                        sum += s24 / 8_388_608.0f
                    }
                    out[f] = sum / ch
                }
                out
            }

            AudioFormat.ENCODING_PCM_32BIT -> {
                val totalInts = buffer.remaining() / 4
                val frames = totalInts / ch
                val out = FloatArray(frames)
                for (f in 0 until frames) {
                    var sum = 0f
                    for (c in 0 until ch) sum += buffer.getInt() / 2_147_483_648.0f
                    out[f] = sum / ch
                }
                out
            }

            else -> {
                val totalShorts = buffer.remaining() / 2
                val frames = totalShorts / ch
                val out = FloatArray(frames)
                for (f in 0 until frames) {
                    var sum = 0f
                    for (c in 0 until ch) sum += buffer.getShort() / 32_768.0f
                    out[f] = sum / ch
                }
                out
            }
        }
    }
}
