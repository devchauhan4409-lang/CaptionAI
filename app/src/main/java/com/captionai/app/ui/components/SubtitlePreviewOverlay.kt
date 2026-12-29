package com.captionai.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.captionai.app.domain.model.CaptionStyle
import com.captionai.app.domain.model.SubtitleSegment
import com.captionai.app.engine.media.SubtitleCanvasRenderer

/**
 * Live Compose overlay delegating directly to [SubtitleCanvasRenderer] so preview
 * captions match exported Media3 video frames pixel-for-pixel.
 */
@Composable
fun SubtitlePreviewOverlay(
    segment: SubtitleSegment?,
    style: CaptionStyle,
    positionMs: Long,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (segment == null || segment.text.isBlank()) return@Canvas
        drawIntoCanvas { canvas ->
            SubtitleCanvasRenderer.drawSubtitle(
                canvas = canvas.nativeCanvas,
                canvasWidth = size.width.toInt(),
                canvasHeight = size.height.toInt(),
                segment = segment,
                style = style,
                positionMs = positionMs
            )
        }
    }
}
