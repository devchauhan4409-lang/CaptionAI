package com.captionai.app.engine.media

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.captionai.app.domain.SubtitleOps
import com.captionai.app.domain.model.CaptionFontFamily
import com.captionai.app.domain.model.CaptionStyle
import com.captionai.app.domain.model.HighlightMode
import com.captionai.app.domain.model.SubtitleSegment
import kotlin.math.ceil

/**
 * Shared high-quality Canvas subtitle renderer used by BOTH:
 * - The live Jetpack Compose Editor preview
 * - The Media3 Transformer BitmapOverlay video exporter
 *
 * Rendering both paths with identical math guarantees WYSIWYG parity across
 * portrait (9:16), square (1:1), and landscape (16:9) videos, including complex
 * Devanagari (Hindi) script shaping.
 */
object SubtitleCanvasRenderer {

    private data class WordBox(
        val text: String,
        val width: Float,
        val x: Float,
        val y: Float,
        val lineIndex: Int,
        val wordIndex: Int
    )

    fun resolveTypeface(family: CaptionFontFamily, isBold: Boolean, isItalic: Boolean): Typeface {
        val style = when {
            isBold && isItalic -> Typeface.BOLD_ITALIC
            isBold -> Typeface.BOLD
            isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val base = when (family) {
            CaptionFontFamily.SANS_SERIF -> Typeface.SANS_SERIF
            CaptionFontFamily.DISPLAY_BOLD -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            CaptionFontFamily.SERIF -> Typeface.SERIF
            CaptionFontFamily.MONOSPACE -> Typeface.MONOSPACE
            CaptionFontFamily.ROUNDED -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        return Typeface.create(base, style)
    }

    /**
     * Draws [segment] onto [canvas] of dimensions ([canvasWidth], [canvasHeight]) at [positionMs].
     */
    fun drawSubtitle(
        canvas: Canvas,
        canvasWidth: Int,
        canvasHeight: Int,
        segment: SubtitleSegment,
        style: CaptionStyle,
        positionMs: Long
    ) {
        if (canvasWidth <= 0 || canvasHeight <= 0) return
        val rawText = segment.text.trim()
        if (rawText.isEmpty()) return

        // Scale relative to min(width, height) so portrait and landscape look balanced
        val refScale = minOf(canvasWidth, canvasHeight) / 540f
        val textSizePx = (style.fontSizeSp * refScale).coerceAtLeast(12f)
        val outlinePx = (style.outlineWidth * refScale * 0.85f).coerceAtLeast(0f)
        val padPx = style.backgroundPaddingDp * refScale
        val cornerPx = style.cornerRadiusDp * refScale
        val maxContentWidth = (canvasWidth * 0.88f - padPx * 2f).coerceAtLeast(80f)

        val typeface = resolveTypeface(style.fontFamily, style.isBold, style.isItalic)

        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSizePx
            this.color = style.textColorArgb.toInt()
            this.letterSpacing = style.letterSpacingEm
            this.style = Paint.Style.FILL
            if (style.shadowEnabled) {
                setShadowLayer(
                    3.5f * refScale,
                    0f,
                    2f * refScale,
                    style.shadowColorArgb.toInt()
                )
            }
        }

        val strokePaint = TextPaint(fillPaint).apply {
            this.style = Paint.Style.STROKE
            this.strokeJoin = Paint.Join.ROUND
            this.strokeCap = Paint.Cap.ROUND
            this.strokeWidth = outlinePx
            this.color = style.outlineColorArgb.toInt()
            clearShadowLayer()
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
            this.color = style.backgroundColorArgb.toInt()
        }

        val highlightPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
            this.color = style.highlightColorArgb.toInt()
        }

        val activeWordIdx = if (style.highlightMode != HighlightMode.NONE) {
            SubtitleOps.activeWordIndex(segment, positionMs)
        } else {
            -1
        }

        val hasWords = segment.words.isNotEmpty() && style.highlightMode != HighlightMode.NONE
        val displayWords = if (hasWords) {
            segment.words.map { w -> if (style.isAllCaps) w.text.uppercase() else w.text }
        } else {
            emptyList()
        }

        if (hasWords && displayWords.isNotEmpty()) {
            drawWordHighlightedBlock(
                canvas = canvas,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                words = displayWords,
                activeWordIdx = activeWordIdx,
                style = style,
                fillPaint = fillPaint,
                strokePaint = strokePaint,
                bgPaint = bgPaint,
                highlightPillPaint = highlightPillPaint,
                maxContentWidth = maxContentWidth,
                padPx = padPx,
                cornerPx = cornerPx,
                refScale = refScale
            )
        } else {
            val displayText = if (style.isAllCaps) rawText.uppercase() else rawText
            drawStaticLayoutBlock(
                canvas = canvas,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                text = displayText,
                style = style,
                fillPaint = fillPaint,
                strokePaint = strokePaint,
                bgPaint = bgPaint,
                maxContentWidth = maxContentWidth,
                padPx = padPx,
                cornerPx = cornerPx
            )
        }
    }

    private fun drawStaticLayoutBlock(
        canvas: Canvas,
        canvasWidth: Int,
        canvasHeight: Int,
        text: String,
        style: CaptionStyle,
        fillPaint: TextPaint,
        strokePaint: TextPaint,
        bgPaint: Paint,
        maxContentWidth: Float,
        padPx: Float,
        cornerPx: Float
    ) {
        val layoutWidth = ceil(maxContentWidth).toInt().coerceAtLeast(1)
        val layout = buildStaticLayout(text, fillPaint, layoutWidth)

        // Compute tight bounding width of actual rendered lines for compact pill box
        var widestLine = 0f
        for (i in 0 until layout.lineCount) {
            widestLine = maxOf(widestLine, layout.getLineWidth(i))
        }

        val blockWidth = widestLine + padPx * 2f
        val blockHeight = layout.height + padPx * 2f
        val centerY = canvasHeight * style.verticalFraction.coerceIn(0.08f, 0.92f)
        val top = (centerY - blockHeight / 2f).coerceIn(8f, (canvasHeight - blockHeight - 8f).coerceAtLeast(8f))
        val left = (canvasWidth - blockWidth) / 2f

        if (Color.alpha(bgPaint.color) > 0) {
            val rect = RectF(left, top, left + blockWidth, top + blockHeight)
            canvas.drawRoundRect(rect, cornerPx, cornerPx, bgPaint)
        }

        val textOriginX = (canvasWidth - layoutWidth) / 2f
        val textOriginY = top + padPx

        canvas.save()
        canvas.translate(textOriginX, textOriginY)

        if (strokePaint.strokeWidth > 0.2f && Color.alpha(strokePaint.color) > 0) {
            val strokeLayout = buildStaticLayout(text, strokePaint, layoutWidth)
            strokeLayout.draw(canvas)
        }

        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawWordHighlightedBlock(
        canvas: Canvas,
        canvasWidth: Int,
        canvasHeight: Int,
        words: List<String>,
        activeWordIdx: Int,
        style: CaptionStyle,
        fillPaint: TextPaint,
        strokePaint: TextPaint,
        bgPaint: Paint,
        highlightPillPaint: Paint,
        maxContentWidth: Float,
        padPx: Float,
        cornerPx: Float,
        refScale: Float
    ) {
        val spaceWidth = fillPaint.measureText(" ") * 1.15f
        val fm = fillPaint.fontMetrics
        val lineHeight = (fm.descent - fm.ascent) * 1.24f
        val baselineOffset = -fm.ascent

        // Wrap words into lines
        val lines = mutableListOf<MutableList<Pair<Int, String>>>()
        val lineWidths = mutableListOf<Float>()
        var currentLine = mutableListOf<Pair<Int, String>>()
        var currentWidth = 0f

        for (i in words.indices) {
            val w = words[i]
            val measured = fillPaint.measureText(w)
            val needed = if (currentLine.isEmpty()) measured else currentWidth + spaceWidth + measured
            if (currentLine.isNotEmpty() && needed > maxContentWidth) {
                lines.add(currentLine)
                lineWidths.add(currentWidth)
                currentLine = mutableListOf()
                currentWidth = 0f
            }
            currentLine.add(i to w)
            currentWidth = if (currentLine.size == 1) measured else currentWidth + spaceWidth + measured
        }
        if (currentLine.isNotEmpty()) {
            lines.add(currentLine)
            lineWidths.add(currentWidth)
        }

        val widestLine = lineWidths.maxOrNull() ?: 0f
        val totalTextHeight = lines.size * lineHeight
        val blockWidth = widestLine + padPx * 2f
        val blockHeight = totalTextHeight + padPx * 2f

        val centerY = canvasHeight * style.verticalFraction.coerceIn(0.08f, 0.92f)
        val top = (centerY - blockHeight / 2f).coerceIn(8f, (canvasHeight - blockHeight - 8f).coerceAtLeast(8f))
        val left = (canvasWidth - blockWidth) / 2f

        // Background box
        if (Color.alpha(bgPaint.color) > 0) {
            val rect = RectF(left, top, left + blockWidth, top + blockHeight)
            canvas.drawRoundRect(rect, cornerPx, cornerPx, bgPaint)
        }

        // Compute positioned word boxes
        val boxes = mutableListOf<WordBox>()
        lines.forEachIndexed { lineIdx, line ->
            val lw = lineWidths[lineIdx]
            var cursorX = (canvasWidth - lw) / 2f
            val lineY = top + padPx + lineIdx * lineHeight + baselineOffset
            line.forEach { (wordIdx, wordText) ->
                val ww = fillPaint.measureText(wordText)
                boxes.add(WordBox(wordText, ww, cursorX, lineY, lineIdx, wordIdx))
                cursorX += ww + spaceWidth
            }
        }

        val baseTextColor = style.textColorArgb.toInt()
        val highlightColor = style.highlightColorArgb.toInt()
        val highlightTextColor = style.highlightTextColorArgb.toInt()
        val pillPadH = 5f * refScale
        val pillPadV = 2.5f * refScale
        val pillRadius = (style.cornerRadiusDp.coerceAtLeast(6f)) * refScale

        // Pass 1: Active word pill background for Viral mode
        if (style.highlightMode == HighlightMode.ACTIVE_WORD_POP) {
            boxes.firstOrNull { it.wordIndex == activeWordIdx }?.let { wb ->
                val pillRect = RectF(
                    wb.x - pillPadH,
                    wb.y + fm.ascent - pillPadV,
                    wb.x + wb.width + pillPadH,
                    wb.y + fm.descent + pillPadV
                )
                canvas.drawRoundRect(pillRect, pillRadius, pillRadius, highlightPillPaint)
            }
        }

        // Pass 2: Draw words with stroke + fill
        boxes.forEach { wb ->
            val isActive = wb.wordIndex == activeWordIdx
            val isPastOrActive = wb.wordIndex <= activeWordIdx

            when (style.highlightMode) {
                HighlightMode.ACTIVE_WORD_POP -> {
                    if (isActive) {
                        fillPaint.color = highlightTextColor
                        fillPaint.clearShadowLayer()
                        canvas.drawText(wb.text, wb.x, wb.y, fillPaint)
                    } else {
                        if (strokePaint.strokeWidth > 0.2f && Color.alpha(strokePaint.color) > 0) {
                            canvas.drawText(wb.text, wb.x, wb.y, strokePaint)
                        }
                        fillPaint.color = baseTextColor
                        if (style.shadowEnabled) {
                            fillPaint.setShadowLayer(
                                3.5f * refScale, 0f, 2f * refScale, style.shadowColorArgb.toInt()
                            )
                        }
                        canvas.drawText(wb.text, wb.x, wb.y, fillPaint)
                    }
                }

                HighlightMode.KARAOKE_FILL -> {
                    if (strokePaint.strokeWidth > 0.2f && Color.alpha(strokePaint.color) > 0) {
                        canvas.drawText(wb.text, wb.x, wb.y, strokePaint)
                    }
                    fillPaint.color = if (isPastOrActive) highlightColor else baseTextColor
                    if (style.shadowEnabled) {
                        fillPaint.setShadowLayer(
                            if (isActive) 6f * refScale else 3f * refScale,
                            0f,
                            if (isActive) 0f else 1.5f * refScale,
                            if (isActive) highlightColor else style.shadowColorArgb.toInt()
                        )
                    }
                    canvas.drawText(wb.text, wb.x, wb.y, fillPaint)
                }

                HighlightMode.NONE -> {
                    if (strokePaint.strokeWidth > 0.2f && Color.alpha(strokePaint.color) > 0) {
                        canvas.drawText(wb.text, wb.x, wb.y, strokePaint)
                    }
                    fillPaint.color = baseTextColor
                    canvas.drawText(wb.text, wb.x, wb.y, fillPaint)
                }
            }
        }
    }

    private fun buildStaticLayout(text: String, paint: TextPaint, width: Int): StaticLayout {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.18f)
                .setIncludePad(false)
                .build()
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(text, paint, width, Layout.Alignment.ALIGN_CENTER, 1.18f, 0f, false)
        }
    }
}
