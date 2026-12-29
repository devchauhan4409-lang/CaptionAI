package com.captionai.app.engine.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.captionai.app.domain.model.Project
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface VideoExportEvent {
    data class Progress(val percent: Int, val stage: String) : VideoExportEvent
    data class Success(val contentUri: Uri, val displayPath: String, val fileSizeBytes: Long) : VideoExportEvent
    data class Error(val message: String) : VideoExportEvent
    data object Cancelled : VideoExportEvent
}

/**
 * Exports MP4 videos with subtitles permanently burned into every frame using
 * AndroidX Media3 [Transformer] and [OverlayEffect], preserving original audio
 * and aspect ratio, then saving to Movies/CaptionAI.
 */
@OptIn(UnstableApi::class)
class VideoExporter(private val context: Context) {

    private var activeTransformer: Transformer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun exportProject(project: Project): Flow<VideoExportEvent> = callbackFlow {
        val exportsCacheDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = project.title
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(36)
            .ifBlank { "captionai_video" }
        val outputFileName = "${safeTitle}_${timeStamp}.mp4"
        val tempOutputFile = File(exportsCacheDir, outputFileName)

        // Check available storage (rough estimate: source size + 100 MB safety margin)
        val estimatedNeeded = maxOf(project.video.fileSizeBytes, 50L * 1024L * 1024L) + 100L * 1024L * 1024L
        try {
            val freeBytes = StatFs(exportsCacheDir.absolutePath).availableBytes
            if (freeBytes in 1 until estimatedNeeded) {
                val needMb = estimatedNeeded / (1024L * 1024L)
                val freeMb = freeBytes / (1024L * 1024L)
                trySend(
                    VideoExportEvent.Error(
                        "Not enough storage space to export. Need ~${needMb} MB free, have ${freeMb} MB."
                    )
                )
                close()
                return@callbackFlow
            }
        } catch (_: Throwable) {
        }

        if (tempOutputFile.exists()) tempOutputFile.delete()

        val videoW = project.video.displayWidth.takeIf { it > 0 } ?: 1080
        val videoH = project.video.displayHeight.takeIf { it > 0 } ?: 1920

        val subtitleOverlay = SubtitleBitmapOverlay(
            segments = project.segments,
            style = project.style,
            videoWidth = videoW,
            videoHeight = videoH
        )
        val overlayEffect = OverlayEffect(listOf(subtitleOverlay))

        val mediaItem = MediaItem.fromUri(Uri.parse(project.video.uriString))
        val editedMediaItem = EditedMediaItem.Builder(mediaItem)
            .setEffects(
                androidx.media3.transformer.Effects(
                    emptyList(),
                    listOf<Effect>(overlayEffect)
                )
            )
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setEnableFallback(true)
            .build()

        val progressHolder = ProgressHolder()
        var finished = false
        val progressRunnable = object : Runnable {
            override fun run() {
                if (finished) return
                val t = activeTransformer ?: return
                val state = t.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    trySend(
                        VideoExportEvent.Progress(
                            percent = progressHolder.progress.coerceIn(0, 99),
                            stage = "Burning subtitles into frames..."
                        )
                    )
                } else {
                    trySend(
                        VideoExportEvent.Progress(
                            percent = 0,
                            stage = "Preparing video encoder..."
                        )
                    )
                }
                mainHandler.postDelayed(this, 180L)
            }
        }

        val listener = object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                finished = true
                mainHandler.removeCallbacks(progressRunnable)
                trySend(VideoExportEvent.Progress(99, "Saving to Movies/CaptionAI..."))

                Thread {
                    try {
                        val saved = saveToMoviesGallery(tempOutputFile, outputFileName)
                        val fileSize = tempOutputFile.length()
                        tempOutputFile.delete()
                        trySend(
                            VideoExportEvent.Success(
                                contentUri = saved.first,
                                displayPath = saved.second,
                                fileSizeBytes = fileSize
                            )
                        )
                    } catch (t: Throwable) {
                        Log.e(TAG, "Failed saving exported video to Movies/CaptionAI", t)
                        trySend(
                            VideoExportEvent.Error(
                                "Export rendered, but saving to Movies/CaptionAI failed: ${t.message}"
                            )
                        )
                    } finally {
                        activeTransformer = null
                        close()
                    }
                }.start()
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException
            ) {
                finished = true
                mainHandler.removeCallbacks(progressRunnable)
                tempOutputFile.delete()
                activeTransformer = null
                Log.e(TAG, "Media3 Transformer export error", exportException)
                val friendly = when (exportException.errorCode) {
                    ExportException.ERROR_CODE_ENCODER_INIT_FAILED ->
                        "Video encoder could not initialize for this resolution. Try a shorter or 1080p clip."
                    ExportException.ERROR_CODE_DECODER_INIT_FAILED ->
                        "This device could not decode the input video format."
                    ExportException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                        "Original video file could not be opened. Re-select the video and try again."
                    else -> exportException.localizedMessage ?: "Export failed (${exportException.errorCodeName})."
                }
                trySend(VideoExportEvent.Error(friendly))
                close()
            }
        }

        mainHandler.post {
            try {
                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(listener)
                    .build()

                activeTransformer = transformer
                trySend(VideoExportEvent.Progress(1, "Starting Media3 export..."))
                transformer.start(editedMediaItem, tempOutputFile.absolutePath)
                mainHandler.postDelayed(progressRunnable, 200L)
            } catch (t: Throwable) {
                finished = true
                tempOutputFile.delete()
                activeTransformer = null
                trySend(VideoExportEvent.Error("Could not start export: ${t.message}"))
                close()
            }
        }

        awaitClose {
            if (!finished) {
                finished = true
                mainHandler.removeCallbacks(progressRunnable)
                mainHandler.post {
                    try {
                        activeTransformer?.cancel()
                    } catch (_: Throwable) {
                    }
                    activeTransformer = null
                    tempOutputFile.delete()
                }
            }
        }
    }

    fun cancelExport() {
        mainHandler.post {
            try {
                activeTransformer?.cancel()
            } catch (_: Throwable) {
            }
            activeTransformer = null
        }
    }

    private fun saveToMoviesGallery(sourceFile: File, displayName: String): Pair<Uri, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativePath = "${Environment.DIRECTORY_MOVIES}/CaptionAI"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore rejected new video entry.")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("Unable to open MediaStore output stream.")

                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                return uri to "Movies/CaptionAI/$displayName"
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val moviesDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "CaptionAI"
            ).apply { mkdirs() }
            val destFile = File(moviesDir, displayName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf("video/mp4"),
                null
            )
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                destFile
            )
            return contentUri to "Movies/CaptionAI/$displayName"
        }
    }

    companion object {
        private const val TAG = "VideoExporter"

        fun createShareIntent(uri: Uri): Intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
