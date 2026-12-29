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
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Low-memory streaming audio extractor that decodes a video's audio track via
 * [MediaExtractor] + [MediaCodec], downmixes to mono, resamples to 16 kHz,
 * and writes little-endian float32 PCM samples directly to disk.
 *
 * Peak RAM stays under a few megabytes even for long 4K videos.
 */
object AudioExtractor {

    const val TARGET_SAMPLE_RATE = 16_000

    data class ExtractedPcm(
        val file: File,
        val totalSamples: Long,
        val sampleRate: Int = TARGET_SAMPLE_RATE
    ) {
        val durationMs: Long get() = (totalSamples * 1000L) / sampleRate
    }

    suspend fun extractToPcm16kMonoFloat(
        context: Context,
        videoUri: Uri,
        outputFile: File,
        expectedDurationMs: Long,
        onProgress: (Float) -> Unit
    ): Result<ExtractedPcm> = withContext(Dispatchers.IO) {
        // Rough storage check: 16kHz * 4 bytes/sample = 64 KB/s + 16 MB safety margin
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

            var sourceSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var sourceChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            rawOut = BufferedOutputStream(FileOutputStream(outputFile), 64 * 1024)
            val writeBuf = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var totalWrittenSamples = 0L

            // Linear resampler state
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
                            sourceSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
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
                                    var i = 0
                                    while (i < mono.size) {
                                        val cur = mono[i]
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
            try {
                rawOut?.close()
            } catch (_: Throwable) {
            }
            try {
                codec?.stop()
            } catch (_: Throwable) {
            }
            try {
                codec?.release()
            } catch (_: Throwable) {
            }
            try {
                extractor.release()
            } catch (_: Throwable) {
            }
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
                    for (c in 0 until ch) {
                        sum += buffer.getFloat()
                    }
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
                    for (c in 0 until ch) {
                        sum += buffer.getShort() / 32768.0f
                    }
                    out[f] = sum / ch
                }
                out
            }
        }
    }
}
