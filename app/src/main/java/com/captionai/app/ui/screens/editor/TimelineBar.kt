package com.captionai.app.ui.screens.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.captionai.app.domain.model.SubtitleSegment
import com.captionai.app.ui.theme.AccentCyan
import com.captionai.app.ui.theme.AccentViolet
import com.captionai.app.ui.theme.StudioSurfaceElevated
import com.captionai.app.ui.theme.StudioSurfaceHigh
import com.captionai.app.ui.theme.TextPrimary

@Composable
fun TimelineBar(
    segments: List<SubtitleSegment>,
    durationMs: Long,
    positionMs: Long,
    selectedSegmentId: String?,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(1L)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(StudioSurfaceElevated)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .pointerInput(safeDuration) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeek((frac * safeDuration).toLong())
                }
            }
            .pointerInput(safeDuration) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeek((frac * safeDuration).toLong())
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Subtle track ticks
            val tickCount = 12
            for (i in 0..tickCount) {
                val x = (i.toFloat() / tickCount) * w
                drawLine(
                    color = StudioSurfaceHigh,
                    start = Offset(x, 0f),
                    end = Offset(x, h * 0.25f),
                    strokeWidth = 1.5f
                )
            }

            // Subtitle segments
            val trackTop = h * 0.28f
            val trackHeight = h * 0.56f
            segments.forEach { seg ->
                val startX = (seg.startMs.toFloat() / safeDuration) * w
                val endX = (seg.endMs.toFloat() / safeDuration) * w
                val barW = (endX - startX).coerceAtLeast(4f)
                val isSelected = seg.id == selectedSegmentId
                drawRoundRect(
                    color = if (isSelected) AccentCyan else AccentViolet.copy(alpha = 0.72f),
                    topLeft = Offset(startX, trackTop),
                    size = Size(barW, trackHeight),
                    cornerRadius = CornerRadius(6f, 6f)
                )
            }

            // Playhead needle
            val headX = ((positionMs.toFloat() / safeDuration) * w).coerceIn(0f, w)
            drawLine(
                color = TextPrimary,
                start = Offset(headX, 0f),
                end = Offset(headX, h),
                strokeWidth = 3f
            )
            drawCircle(
                color = TextPrimary,
                radius = 5.5f,
                center = Offset(headX, 5f)
            )
        }
    }
}
