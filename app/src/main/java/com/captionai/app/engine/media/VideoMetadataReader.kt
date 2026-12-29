package com.captionai.app.engine.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.captionai.app.domain.model.VideoInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts video metadata and a downscaled JPEG thumbnail using [MediaMetadataRetriever]
 * without loading the full video into RAM.
 */
object VideoMetadataReader {

    suspend fun readVideoInfo(
        context: Context,
        uri: Uri,
        thumbnailOutputFile: File
    ): Result<VideoInfo> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            val (displayName, fileSizeBytes) = queryDisplayNameAndSize(context, uri)
            val mimeType = context.contentResolver.getType(uri) ?: "video/mp4"

            retriever.setDataSource(context, uri)

            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0

            val thumbnailPath = saveThumbnail(retriever, durationMs, thumbnailOutputFile)

            if (durationMs <= 0L) {
                return@withContext Result.failure(
                    IllegalArgumentException("Could not read video duration. The format may be unsupported on this device.")
                )
            }

            Result.success(
                VideoInfo(
                    uriString = uri.toString(),
                    displayName = displayName,
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    rotationDegrees = rotation,
                    fileSizeBytes = fileSizeBytes,
                    mimeType = mimeType,
                    thumbnailPath = thumbnailPath
                )
            )
        } catch (t: Throwable) {
            Result.failure(
                IllegalStateException("Unable to inspect selected video: ${t.message ?: "unsupported format"}", t)
            )
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun saveThumbnail(
        retriever: MediaMetadataRetriever,
        durationMs: Long,
        outputFile: File
    ): String? {
        return try {
            val frameTimeUs = (minOf(durationMs / 4L, 1_500L)).coerceAtLeast(0L) * 1_000L
            val rawBitmap = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L)
                ?: return null

            val maxDim = 720
            val scale = minOf(
                1f,
                maxDim.toFloat() / maxOf(rawBitmap.width, rawBitmap.height).coerceAtLeast(1)
            )
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    rawBitmap,
                    (rawBitmap.width * scale).toInt().coerceAtLeast(1),
                    (rawBitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also {
                    if (it !== rawBitmap) rawBitmap.recycle()
                }
            } else {
                rawBitmap
            }

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            scaled.recycle()
            outputFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "video.mp4"
        var size = 0L
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return name to size
    }
}
