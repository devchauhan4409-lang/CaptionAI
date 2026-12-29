package com.captionai.app.engine.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.captionai.app.domain.SubtitleOps
import com.captionai.app.domain.model.CaptionStyle
import com.captionai.app.domain.model.HighlightMode
import com.captionai.app.domain.model.SubtitleSegment

/**
 * Dynamic Media3 [BitmapOverlay] that burns timed subtitles into every video frame
 * during [androidx.media3.transformer.Transformer] export.
 *
 * Uses a single reusable offscreen bitmap and frame-state caching so frames sharing
 * the same active subtitle word incur zero redundant Canvas redraws.
 */
@OptIn(UnstableApi::class)
class SubtitleBitmapOverlay(
    private val segments: List<SubtitleSegment>,
    private val style: CaptionStyle,
    videoWidth: Int,
    videoHeight: Int
) : BitmapOverlay() {

    private val overlayWidth: Int
    private val overlayHeight: Int
    private val bitmap: Bitmap
    private val canvas: Canvas
    private val transparentBitmap: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
        eraseColor(Color.TRANSPARENT)
    }

    private var lastCacheKey: String? = null
    private var lastBitmap: Bitmap = transparentBitmap

    private val overlaySettings = StaticOverlaySettings.Builder()
        .setScale(1f, 1f)
        .setAlphaScale(1f)
        .build()

    init {
        val safeW = videoWidth.coerceAtLeast(16)
        val safeH = videoHeight.coerceAtLeast(16)
        // Cap overlay texture at 1920px max edge while keeping exact video aspect ratio
        val maxEdge = 1920f
        val scale = minOf(1f, maxEdge / maxOf(safeW, safeH).toFloat())
        overlayWidth = (safeW * scale).toInt().coerceAtLeast(16)
        overlayHeight = (safeH * scale).toInt().coerceAtLeast(16)

        bitmap = Bitmap.createBitmap(overlayWidth, overlayHeight, Bitmap.Config.ARGB_8888)
        canvas = Canvas(bitmap)
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val positionMs = presentationTimeUs / 1_000L
        val activeSegment = SubtitleOps.activeSegmentAt(segments, positionMs)

        if (activeSegment == null || activeSegment.text.isBlank()) {
            lastCacheKey = "__empty__"
            lastBitmap = transparentBitmap
            return transparentBitmap
        }

        val wordIdx = if (style.highlightMode != HighlightMode.NONE) {
            SubtitleOps.activeWordIndex(activeSegment, positionMs)
        } else {
            -1
        }

        val key = "${activeSegment.id}#$wordIdx"
        if (key == lastCacheKey) {
            return lastBitmap
        }

        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        SubtitleCanvasRenderer.drawSubtitle(
            canvas = canvas,
            canvasWidth = overlayWidth,
            canvasHeight = overlayHeight,
            segment = activeSegment,
            style = style,
            positionMs = positionMs
        )

        lastCacheKey = key
        lastBitmap = bitmap
        return bitmap
    }

    override fun getOverlaySettings(presentationTimeUs: Long): StaticOverlaySettings = overlaySettings

    override fun release() {
        super.release()
        if (!bitmap.isRecycled) bitmap.recycle()
        if (!transparentBitmap.isRecycled) transparentBitmap.recycle()
    }
}
