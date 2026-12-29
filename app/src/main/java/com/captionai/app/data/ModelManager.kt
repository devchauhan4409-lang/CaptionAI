package com.captionai.app.data

import android.content.Context
import android.os.StatFs
import com.captionai.app.domain.model.WhisperModelCatalog
import com.captionai.app.domain.model.WhisperModelInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState
    data class Downloading(
        val modelId: String,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : ModelDownloadState {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Completed(val modelId: String, val path: String) : ModelDownloadState
    data class Failed(val modelId: String, val message: String) : ModelDownloadState
}

/**
 * Downloads and manages local multilingual Whisper GGML model binaries inside filesDir/models/.
 * Only model downloads ever touch the network — user videos never leave the device.
 */
class ModelManager(context: Context) {

    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }

    private val _downloadState = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    private val _downloadedModelIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedModelIds: StateFlow<Set<String>> = _downloadedModelIds.asStateFlow()

    @Volatile
    private var cancelRequested = false

    init {
        refreshDownloadedModels()
    }

    fun modelFile(model: WhisperModelInfo): File = File(modelsDir, model.fileName)

    fun isDownloaded(modelId: String): Boolean {
        val model = WhisperModelCatalog.findById(modelId)
        val file = modelFile(model)
        return file.exists() && file.length() > (model.sizeBytes * 9 / 10)
    }

    fun getLocalModelPath(modelId: String): String? {
        val model = WhisperModelCatalog.findById(modelId)
        val file = modelFile(model)
        return if (file.exists() && file.length() > (model.sizeBytes * 9 / 10)) file.absolutePath else null
    }

    fun getTotalModelsDiskUsageBytes(): Long =
        modelsDir.listFiles().orEmpty().sumOf { it.length() }

    fun getAvailableStorageBytes(): Long = try {
        val stat = StatFs(modelsDir.absolutePath)
        stat.availableBytes
    } catch (_: Throwable) {
        0L
    }

    fun refreshDownloadedModels() {
        _downloadedModelIds.value = WhisperModelCatalog.models
            .filter { isDownloaded(it.id) }
            .map { it.id }
            .toSet()
    }

    fun cancelDownload() {
        cancelRequested = true
    }

    fun deleteModel(modelId: String): Boolean {
        val model = WhisperModelCatalog.findById(modelId)
        val file = modelFile(model)
        val part = File(modelsDir, "${model.fileName}.part")
        part.delete()
        val deleted = !file.exists() || file.delete()
        refreshDownloadedModels()
        return deleted
    }

    suspend fun ensureModelDownloaded(modelId: String): Result<String> = withContext(Dispatchers.IO) {
        val model = WhisperModelCatalog.findById(modelId)
        val existing = getLocalModelPath(model.id)
        if (existing != null) {
            _downloadState.value = ModelDownloadState.Completed(model.id, existing)
            return@withContext Result.success(existing)
        }

        // Require model size + 128 MB headroom
        val freeBytes = getAvailableStorageBytes()
        val requiredBytes = model.sizeBytes + 128L * 1024L * 1024L
        if (freeBytes in 1 until requiredBytes) {
            val needMb = requiredBytes / (1024L * 1024L)
            val freeMb = freeBytes / (1024L * 1024L)
            val msg = "Not enough storage space to download ${model.displayName}. Need ~${needMb} MB free, have ${freeMb} MB."
            _downloadState.value = ModelDownloadState.Failed(model.id, msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        cancelRequested = false
        val targetFile = modelFile(model)
        val partFile = File(modelsDir, "${model.fileName}.part")
        var connection: HttpURLConnection? = null

        try {
            val existingPartBytes = if (partFile.exists()) partFile.length() else 0L
            var currentUrl = model.downloadUrl
            var redirects = 0
            while (redirects < 6) {
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "CaptionAI-Android/1.0")
                    if (existingPartBytes > 0L) {
                        setRequestProperty("Range", "bytes=$existingPartBytes-")
                    }
                }
                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == 307 || code == 308
                ) {
                    val location = connection.getHeaderField("Location")
                    connection.disconnect()
                    if (location.isNullOrBlank()) break
                    currentUrl = location
                    redirects++
                    continue
                }
                break
            }

            val conn = connection ?: error("Unable to open download connection")
            val responseCode = conn.responseCode
            val isResuming = responseCode == HttpURLConnection.HTTP_PARTIAL && existingPartBytes > 0L

            if (responseCode != HttpURLConnection.HTTP_OK && responseCode != HttpURLConnection.HTTP_PARTIAL) {
                throw IllegalStateException("Download server returned HTTP $responseCode. Please check your internet connection.")
            }

            val contentLength = conn.contentLengthLong
            val totalBytes = when {
                isResuming && contentLength > 0L -> existingPartBytes + contentLength
                contentLength > 0L -> contentLength
                else -> model.sizeBytes
            }

            var downloaded = if (isResuming) existingPartBytes else 0L
            _downloadState.value = ModelDownloadState.Downloading(model.id, downloaded, totalBytes)

            conn.inputStream.use { input ->
                FileOutputStream(partFile, isResuming).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var lastEmitMs = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        if (cancelRequested) {
                            throw CancellationException("Model download cancelled")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 120L || downloaded >= totalBytes) {
                            lastEmitMs = now
                            _downloadState.value = ModelDownloadState.Downloading(
                                modelId = model.id,
                                bytesDownloaded = downloaded,
                                totalBytes = totalBytes
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (partFile.length() < model.sizeBytes * 9 / 10) {
                throw IllegalStateException("Downloaded model file appears incomplete (${partFile.length()} bytes). Please retry.")
            }

            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            refreshDownloadedModels()
            _downloadState.value = ModelDownloadState.Completed(model.id, targetFile.absolutePath)
            Result.success(targetFile.absolutePath)
        } catch (ce: CancellationException) {
            _downloadState.value = ModelDownloadState.Idle
            throw ce
        } catch (t: Throwable) {
            val msg = t.message ?: "Failed to download model"
            _downloadState.value = ModelDownloadState.Failed(model.id, msg)
            Result.failure(t)
        } finally {
            connection?.disconnect()
        }
    }
}
