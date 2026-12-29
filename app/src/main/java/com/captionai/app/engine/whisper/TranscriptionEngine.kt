package com.captionai.app.engine.whisper

import android.content.Context
import android.net.Uri
import android.util.Log
import com.captionai.app.data.ModelDownloadState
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
    val detectedLanguage: String
)

/**
 * Coordinates on-device Whisper transcription in bounded memory chunks:
 * 1. Ensures selected multilingual model is downloaded locally
 * 2. Streams video audio track to a temporary 16 kHz mono float32 PCM file
 * 3. Runs whisper.cpp in 45-second windows (~2.9 MB float buffer per chunk)
 * 4. Merges token-level UTF-8 bytes into word timings safe for Devanagari & English
 * 5. Supports prompt cancellation and frees native resources in finally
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

            // Stage 2: Extract audio stream to disk (10% .. 24%)
            onProgress(
                TranscriptionProgress(
                    fraction = 0.10f,
                    stageTitle = "Extracting Audio",
                    stageDetail = "Decoding speech track locally at 16 kHz mono..."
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
                    stageDetail = "Initializing ${modelInfo.displayName} on ${settings.cpuThreads} CPU threads..."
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

                if (!bridge.isMultilingual()) {
                    Log.w(TAG, "Loaded model is not multilingual; Hindi accuracy may be limited")
                }

                // Stage 4: Chunked transcription (28% .. 98%)
                val chunkSamples = CHUNK_SECONDS * AudioExtractor.TARGET_SAMPLE_RATE
                val totalSamples = pcm.totalSamples
                val totalChunks = ((totalSamples + chunkSamples - 1) / chunkSamples).toInt().coerceAtLeast(1)

                val allSegments = mutableListOf<SubtitleSegment>()
                var resolvedLang = if (project.languageOption == LanguageOption.AUTO) {
                    "auto"
                } else {
                    project.languageOption.whisperCode
                }
                var detectedLangLabel = project.languageOption.whisperCode

                for (chunkIdx in 0 until totalChunks) {
                    coroutineContext.ensureActive()
                    if (cancelRequested) throw CancellationException("Cancelled by user")

                    val offsetSamples = chunkIdx.toLong() * chunkSamples.toLong()
                    val count = minOf(chunkSamples.toLong(), totalSamples - offsetSamples).toInt()
                    if (count <= 0) break

                    val chunkOffsetMs = (offsetSamples * 1000L) / AudioExtractor.TARGET_SAMPLE_RATE
                    val samples = AudioExtractor.readFloatChunk(pcm.file, offsetSamples, count)

                    val chunkBaseProgress = 0.28f + (chunkIdx.toFloat() / totalChunks.toFloat()) * 0.70f
                    val chunkSpan = 0.70f / totalChunks.toFloat()

                    val result = bridge.transcribe(
                        audioSamples = samples,
                        threads = settings.cpuThreads,
                        languageCode = resolvedLang,
                        initialPrompt = project.languageOption.initialPrompt,
                        detectLanguageOnly = false,
                        progressListener = object : ProgressListener {
                            override fun onProgress(percent: Int) {
                                val p = (percent.coerceIn(0, 100)) / 100f
                                onProgress(
                                    TranscriptionProgress(
                                        fraction = (chunkBaseProgress + p * chunkSpan).coerceIn(0.28f, 0.98f),
                                        stageTitle = "Transcribing Speech",
                                        stageDetail = if (totalChunks > 1) {
                                            "Segment ${chunkIdx + 1} of $totalChunks • ${percent.coerceIn(0, 100)}%"
                                        } else {
                                            "Recognizing speech locally • ${percent.coerceIn(0, 100)}%"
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

                    if (chunkIdx == 0 && result.detectedLanguage.isNotBlank() && result.detectedLanguage != "unknown") {
                        detectedLangLabel = result.detectedLanguage
                    }

                    for (nativeSeg in result.segments) {
                        val text = String(nativeSeg.textUtf8, StandardCharsets.UTF_8).trim()
                        if (text.isEmpty()) continue

                        val startMs = (chunkOffsetMs + nativeSeg.startMs).coerceIn(0L, project.video.durationMs.coerceAtLeast(1_000L))
                        val endMs = (chunkOffsetMs + nativeSeg.endMs)
                            .coerceIn(startMs + 200L, maxOf(startMs + 200L, project.video.durationMs))

                        val rawTokens = nativeSeg.tokens.map { tok ->
                            SubtitleOps.RawToken(
                                startMs = chunkOffsetMs + tok.startMs,
                                endMs = chunkOffsetMs + tok.endMs,
                                bytes = tok.textUtf8
                            )
                        }
                        val mergedWords = SubtitleOps.mergeTokensToWords(rawTokens, startMs, endMs)
                            .ifEmpty { SubtitleOps.buildWordsForText(text, startMs, endMs) }

                        allSegments.add(
                            SubtitleSegment(
                                id = UUID.randomUUID().toString(),
                                startMs = startMs,
                                endMs = endMs,
                                text = text,
                                words = mergedWords
                            )
                        )
                    }
                }

                onProgress(
                    TranscriptionProgress(
                        fraction = 1f,
                        stageTitle = "Finishing",
                        stageDetail = "Saved ${allSegments.size} subtitle segments",
                        detectedLanguage = detectedLangLabel.takeIf { it != "auto" && it != "unknown" },
                        completedSegments = allSegments.size
                    )
                )

                Result.success(
                    TranscriptionOutcome(
                        segments = allSegments.sortedBy { it.startMs },
                        detectedLanguage = detectedLangLabel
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
            try {
                tempPcm.delete()
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        private const val TAG = "TranscriptionEngine"
        private const val CHUNK_SECONDS = 45
    }
}
