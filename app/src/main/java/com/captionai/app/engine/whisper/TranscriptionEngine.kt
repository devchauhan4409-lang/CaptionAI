package com.captionai.app.engine.whisper

import android.content.Context
import android.net.Uri
import android.util.Log
import com.captionai.app.data.ModelManager
import com.captionai.app.data.SettingsRepository
import com.captionai.app.domain.SubtitleOps
import com.captionai.app.domain.model.LanguageOption
import com.captionai.app.domain.model.Project
import com.captionai.app.domain.model.SubtitleSegment
import com.captionai.app.domain.model.WhisperModelCatalog
import com.captionai.app.engine.media.AudioExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class TranscriptionProgress(
    val fraction: Float,
    val stageTitle: String,
    val stageDetail: String,
    val detectedLanguage: String? = null,
    val completedSegments: Int = 0
)

data class TranscriptionOutcome(
    val segments: List<SubtitleSegment>,
    val detectedLanguage: String,
    val warningMessage: String? = null,
    val usedMusicFallback: Boolean = false
)

/**
 * Coordinates on-device Whisper transcription in 30-second bounded memory chunks
 * (matching Whisper's native encoder receptive field, ~1.92 MB per chunk):
 * 1. Ensures selected multilingual model is downloaded locally
 * 2. Streams video audio track to a temporary anti-aliased 16 kHz mono float32 PCM file
 * 3. Normalizes quiet vocal/song chunks gently without clipping
 * 4. Automatically retries audible chunks that return 0 segments in aggressive Music/Lyrics mode
 * 5. Merges token-level UTF-8 bytes into word timings safe for Devanagari & English
 * 6. Supports prompt cancellation and frees native resources in finally
 */
class TranscriptionEngine(
    private val context: Context,
    private val modelManager: ModelManager,
    private val settingsRepository: SettingsRepository
) {
    @Volatile
    private var activeBridge: WhisperBridge? = null

    @Volatile
    private var cancelRequested = false

    fun cancel() {
        cancelRequested = true
        modelManager.cancelDownload()
        activeBridge?.requestAbort()
    }

    suspend fun transcribeProject(
        project: Project,
        onProgress: (TranscriptionProgress) -> Unit
    ): Result<TranscriptionOutcome> = withContext(Dispatchers.Default) {
        cancelRequested = false
        val tempPcm = File(context.cacheDir, "audio_${project.id}.pcm")

        try {
            if (!WhisperBridge.isNativeLibraryAvailable()) {
                val err = WhisperBridge.lastLoadError()?.message ?: "native library missing"
                return@withContext Result.failure(
                    IllegalStateException("Whisper native engine could not load on this device ($err).")
                )
            }

            val modelInfo = WhisperModelCatalog.findById(project.modelId)
            val settings = settingsRepository.settings.first()

            // Stage 1: Ensure multilingual model exists locally (0% .. 10%)
            var localModelPath = modelManager.getLocalModelPath(modelInfo.id)
            if (localModelPath == null) {
                onProgress(
                    TranscriptionProgress(
                        fraction = 0.01f,
                        stageTitle = "Downloading AI Model",
                        stageDetail = "${modelInfo.displayName} (${modelInfo.sizeMb} MB, one-time download)"
                    )
                )

                val dlResult = modelManager.ensureModelDownloaded(modelInfo.id)
                localModelPath = dlResult.getOrElse { err ->
                    return@withContext Result.failure(err)
                }
            }

            coroutineContext.ensureActive()
            if (cancelRequested) throw CancellationException("Cancelled by user")

            // Stage 2: Extract anti-aliased audio stream to disk (10% .. 24%)
            onProgress(
                TranscriptionProgress(
                    fraction = 0.10f,
                    stageTitle = "Extracting Audio",
                    stageDetail = "Decoding audio locally at 16 kHz mono..."
                )
            )

            val pcm = AudioExtractor.extractToPcm16kMonoFloat(
                context = context,
                videoUri = Uri.parse(project.video.uriString),
                outputFile = tempPcm,
                expectedDurationMs = project.video.durationMs,
                onProgress = { frac ->
                    onProgress(
                        TranscriptionProgress(
                            fraction = 0.10f + frac * 0.14f,
                            stageTitle = "Extracting Audio",
                            stageDetail = "Preparing audio stream ${(frac * 100).toInt()}%"
                        )
                    )
                }
            ).getOrElse { err ->
                return@withContext Result.failure(err)
            }

            coroutineContext.ensureActive()
            if (cancelRequested) throw CancellationException("Cancelled by user")

            // Stage 3: Load Whisper model into native memory (24% .. 28%)
            onProgress(
                TranscriptionProgress(
                    fraction = 0.25f,
                    stageTitle = "Loading Whisper Engine",
                    stageDetail = if (project.musicMode) {
                        "Initializing ${modelInfo.displayName} (Music / Lyrics mode)..."
                    } else {
                        "Initializing ${modelInfo.displayName} on ${settings.cpuThreads} CPU threads..."
                    }
                )
            )

            val bridge = WhisperBridge()
            activeBridge = bridge
            try {
                if (!bridge.loadModel(localModelPath)) {
                    return@withContext Result.failure(
                        IllegalStateException("Failed to load Whisper model file. It may be corrupted — try re-downloading in Settings.")
                    )
                }

                // Stage 4: Chunked 30s transcription (28% .. 98%)
                val chunkSamples = CHUNK_SECONDS * AudioExtractor.TARGET_SAMPLE_RATE
                val totalSamples = pcm.totalSamples
                val totalChunks = ((totalSamples + chunkSamples - 1) / chunkSamples).toInt().coerceAtLeast(1)

                val allSegments = mutableListOf<SubtitleSegment>()
                val resolvedLang = if (project.languageOption == LanguageOption.AUTO) {
                    "auto"
                } else {
                    project.languageOption.whisperCode
                }
                var detectedLangLabel = project.languageOption.whisperCode
                var usedMusicFallback = project.musicMode
                var audibleChunkCount = 0
                var maxRms = 0f

                for (chunkIdx in 0 until totalChunks) {
                    coroutineContext.ensureActive()
                    if (cancelRequested) throw CancellationException("Cancelled by user")

                    val offsetSamples = chunkIdx.toLong() * chunkSamples.toLong()
                    val count = minOf(chunkSamples.toLong(), totalSamples - offsetSamples).toInt()
                    if (count <= 0) break

                    val chunkOffsetMs = (offsetSamples * 1000L) / AudioExtractor.TARGET_SAMPLE_RATE
                    val samples = AudioExtractor.readFloatChunk(pcm.file, offsetSamples, count)

                    val stats = AudioExtractor.computeAudioStats(samples)
                    if (stats.rms > maxRms) maxRms = stats.rms
                    if (stats.rms > 0.004f) {
                        audibleChunkCount++
                        AudioExtractor.normalizeChunkInPlace(samples, stats)
                    } else {
                        Log.i(TAG, "Chunk $chunkIdx appears silent (rms=${stats.rms})")
                    }

                    val chunkBaseProgress = 0.28f + (chunkIdx.toFloat() / totalChunks.toFloat()) * 0.70f
                    val chunkSpan = 0.70f / totalChunks.toFloat()

                    val primaryPrompt = if (project.musicMode) null else project.languageOption.initialPrompt

                    var result = bridge.transcribe(
                        audioSamples = samples,
                        threads = settings.cpuThreads,
                        languageCode = resolvedLang,
                        initialPrompt = primaryPrompt,
                        detectLanguageOnly = false,
                        musicMode = project.musicMode,
                        progressListener = object : ProgressListener {
                            override fun onProgress(percent: Int) {
                                val p = (percent.coerceIn(0, 100)) / 100f
                                onProgress(
                                    TranscriptionProgress(
                                        fraction = (chunkBaseProgress + p * chunkSpan).coerceIn(0.28f, 0.98f),
                                        stageTitle = if (project.musicMode) "Transcribing Lyrics / Speech" else "Transcribing Speech",
                                        stageDetail = if (totalChunks > 1) {
                                            "Part ${chunkIdx + 1} of $totalChunks • ${percent.coerceIn(0, 100)}%"
                                        } else {
                                            "Recognizing audio locally • ${percent.coerceIn(0, 100)}%"
                                        },
                                        detectedLanguage = detectedLangLabel.takeIf { it != "auto" && it != "unknown" },
                                        completedSegments = allSegments.size
                                    )
                                )
                            }
                        }
                    ) ?: throw IllegalStateException("Whisper engine returned an empty result.")

                    if (result.aborted || cancelRequested) {
                        throw CancellationException("Transcription cancelled")
                    }
                    if (result.statusCode != 0) {
                        throw IllegalStateException("Whisper decoding failed with error code ${result.statusCode}.")
                    }

                    var chunkSegments = extractCleanSegments(
                        result = result,
                        chunkOffsetMs = chunkOffsetMs,
                        maxDurationMs = project.video.durationMs
                    )

                    // Automatic 2nd-pass fallback for songs / loud background music
                    if (chunkSegments.isEmpty() && !project.musicMode && stats.rms > 0.004f) {
                        Log.i(TAG, "Chunk $chunkIdx returned 0 segments despite rms=${stats.rms}; retrying in Music/Lyrics mode")
                        usedMusicFallback = true
                        onProgress(
                            TranscriptionProgress(
                                fraction = chunkBaseProgress.coerceIn(0.28f, 0.98f),
                                stageTitle = "Retrying in Music / Lyrics Mode",
                                stageDetail = "Strong background music detected — boosting lyric detection...",
                                detectedLanguage = detectedLangLabel.takeIf { it != "auto" && it != "unknown" },
                                completedSegments = allSegments.size
                            )
                        )

                        val retryResult = bridge.transcribe(
                            audioSamples = samples,
                            threads = settings.cpuThreads,
                            languageCode = resolvedLang,
                            initialPrompt = null,
                            detectLanguageOnly = false,
                            musicMode = true,
                            progressListener = null
                        )
                        if (retryResult != null && !retryResult.aborted && retryResult.statusCode == 0) {
                            result = retryResult
                            chunkSegments = extractCleanSegments(
                                result = retryResult,
                                chunkOffsetMs = chunkOffsetMs,
                                maxDurationMs = project.video.durationMs
                            )
                        }
                    }

                    if (chunkIdx == 0 && result.detectedLanguage.isNotBlank() && result.detectedLanguage != "unknown") {
                        detectedLangLabel = result.detectedLanguage
                    }

                    allSegments.addAll(chunkSegments)
                }

                val warning = if (allSegments.isEmpty()) {
                    when {
                        audibleChunkCount == 0 ->
                            "No audible speech or singing was detected (audio appears silent, max RMS=${"%.4f".format(maxRms)})."
                        else ->
                            "No lyrics or speech could be extracted over the background music. Try selecting the song's exact language (Hindi or English), enabling Music / Lyrics Mode, or switching to Small (Full) in Settings."
                    }
                } else null

                onProgress(
                    TranscriptionProgress(
                        fraction = 1f,
                        stageTitle = if (allSegments.isEmpty()) "No Captions Detected" else "Finishing",
                        stageDetail = if (allSegments.isEmpty()) {
                            "Check audio volume, language, or try Music / Lyrics Mode"
                        } else {
                            "Saved ${allSegments.size} subtitle segments"
                        },
                        detectedLanguage = detectedLangLabel.takeIf { it != "auto" && it != "unknown" },
                        completedSegments = allSegments.size
                    )
                )

                Result.success(
                    TranscriptionOutcome(
                        segments = allSegments.sortedBy { it.startMs },
                        detectedLanguage = detectedLangLabel,
                        warningMessage = warning,
                        usedMusicFallback = usedMusicFallback
                    )
                )
            } finally {
                activeBridge = null
                bridge.close()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.e(TAG, "Transcription failed", t)
            Result.failure(t)
        } finally {
            try { tempPcm.delete() } catch (_: Throwable) {}
        }
    }

    private fun extractCleanSegments(
        result: NativeTranscriptionResult,
        chunkOffsetMs: Long,
        maxDurationMs: Long
    ): List<SubtitleSegment> {
        val out = mutableListOf<SubtitleSegment>()
        for (nativeSeg in result.segments) {
            val rawText = String(nativeSeg.textUtf8, StandardCharsets.UTF_8).trim()
            val cleaned = cleanTranscriptLine(rawText)
            if (cleaned.isEmpty()) continue

            val startMs = (chunkOffsetMs + nativeSeg.startMs).coerceIn(0L, maxDurationMs.coerceAtLeast(1_000L))
            val endMs = (chunkOffsetMs + nativeSeg.endMs)
                .coerceIn(startMs + 200L, maxOf(startMs + 200L, maxDurationMs))

            val rawTokens = nativeSeg.tokens.map { tok ->
                SubtitleOps.RawToken(
                    startMs = chunkOffsetMs + tok.startMs,
                    endMs = chunkOffsetMs + tok.endMs,
                    bytes = tok.textUtf8
                )
            }
            val mergedWords = SubtitleOps.mergeTokensToWords(rawTokens, startMs, endMs)
                .filter { cleanTranscriptLine(it.text).isNotEmpty() }
                .ifEmpty { SubtitleOps.buildWordsForText(cleaned, startMs, endMs) }

            out.add(
                SubtitleSegment(
                    id = UUID.randomUUID().toString(),
                    startMs = startMs,
                    endMs = endMs,
                    text = cleaned,
                    words = mergedWords
                )
            )
        }
        return out
    }

    companion object {
        private const val TAG = "TranscriptionEngine"
        private const val CHUNK_SECONDS = 30

        private val BLANK_PLACEHOLDER_REGEX = Regex(
            "^\\s*(\\[BLANK_AUDIO]|\\(BLANK_AUDIO\\)|\\[SILENCE]|\\[NOISE]|\\(silence\\)|♪+|♫+)\\s*$",
            RegexOption.IGNORE_CASE
        )

        fun cleanTranscriptLine(text: String): String {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return ""
            if (BLANK_PLACEHOLDER_REGEX.matches(trimmed)) return ""
            return trimmed
                .replace(Regex("\\[BLANK_AUDIO]", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+"), " ")
                .trim()
        }
    }
}
