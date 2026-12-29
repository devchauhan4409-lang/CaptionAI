package com.captionai.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class CaptionPresetId(val displayName: String, val subtitle: String) {
    CLASSIC("Classic", "White text with crisp black outline"),
    VIRAL("Viral", "Bold pop with active-word highlight"),
    CINEMATIC("Cinematic", "Clean minimal film captions"),
    MINIMAL("Minimal", "Simple compact subtitles"),
    KARAOKE("Karaoke", "Smooth word-by-word highlight")
}

@Serializable
enum class CaptionFontFamily(val displayName: String) {
    SANS_SERIF("Sans Serif"),
    DISPLAY_BOLD("Impact Sans"),
    SERIF("Serif"),
    MONOSPACE("Monospace"),
    ROUNDED("Rounded")
}

@Serializable
enum class CaptionPosition(val displayName: String, val verticalBias: Float) {
    TOP("Top", 0.14f),
    CENTER("Center", 0.50f),
    BOTTOM("Bottom", 0.84f)
}

@Serializable
enum class HighlightMode {
    NONE,
    ACTIVE_WORD_POP,
    KARAOKE_FILL
}

@Serializable
data class CaptionStyle(
    val presetId: CaptionPresetId = CaptionPresetId.VIRAL,
    val position: CaptionPosition = CaptionPosition.BOTTOM,
    /** Normalized vertical position 0.08 (top) .. 0.92 (bottom) for fine-grained dragging/slider */
    val verticalFraction: Float = 0.82f,
    val fontFamily: CaptionFontFamily = CaptionFontFamily.DISPLAY_BOLD,
    /** Font size relative to a 1080p reference frame height (sp-like scale) */
    val fontSizeSp: Float = 26f,
    /** ARGB packed Long colors for clean kotlinx.serialization across JVM/Android */
    val textColorArgb: Long = 0xFFFFFFFFL,
    val highlightColorArgb: Long = 0xFFFFD60AL,
    val highlightTextColorArgb: Long = 0xFF0A0B0FL,
    val backgroundColorArgb: Long = 0x00000000L,
    val outlineColorArgb: Long = 0xFF000000L,
    val outlineWidth: Float = 4f,
    val shadowEnabled: Boolean = true,
    val shadowColorArgb: Long = 0xCC000000L,
    val isBold: Boolean = true,
    val isItalic: Boolean = false,
    val isAllCaps: Boolean = false,
    val maxLines: Int = 2,
    val highlightMode: HighlightMode = HighlightMode.ACTIVE_WORD_POP,
    val cornerRadiusDp: Float = 10f,
    val backgroundPaddingDp: Float = 8f,
    val letterSpacingEm: Float = 0.0f
) {
    companion object {
        fun forPreset(presetId: CaptionPresetId): CaptionStyle = when (presetId) {
            CaptionPresetId.CLASSIC -> CaptionStyle(
                presetId = CaptionPresetId.CLASSIC,
                position = CaptionPosition.BOTTOM,
                verticalFraction = 0.86f,
                fontFamily = CaptionFontFamily.SANS_SERIF,
                fontSizeSp = 22f,
                textColorArgb = 0xFFFFFFFFL,
                highlightColorArgb = 0xFFFFFFFFL,
                highlightTextColorArgb = 0xFFFFFFFFL,
                backgroundColorArgb = 0x00000000L,
                outlineColorArgb = 0xFF000000L,
                outlineWidth = 5f,
                shadowEnabled = true,
                shadowColorArgb = 0xCC000000L,
                isBold = false,
                isItalic = false,
                isAllCaps = false,
                highlightMode = HighlightMode.NONE,
                cornerRadiusDp = 0f,
                backgroundPaddingDp = 4f
            )

            CaptionPresetId.VIRAL -> CaptionStyle(
                presetId = CaptionPresetId.VIRAL,
                position = CaptionPosition.CENTER,
                verticalFraction = 0.72f,
                fontFamily = CaptionFontFamily.DISPLAY_BOLD,
                fontSizeSp = 30f,
                textColorArgb = 0xFFFFFFFFL,
                highlightColorArgb = 0xFFFFD60AL,
                highlightTextColorArgb = 0xFF0B0C10L,
                backgroundColorArgb = 0x00000000L,
                outlineColorArgb = 0xFF000000L,
                outlineWidth = 7f,
                shadowEnabled = true,
                shadowColorArgb = 0xE6000000L,
                isBold = true,
                isItalic = false,
                isAllCaps = false,
                highlightMode = HighlightMode.ACTIVE_WORD_POP,
                cornerRadiusDp = 10f,
                backgroundPaddingDp = 6f,
                letterSpacingEm = 0.02f
            )

            CaptionPresetId.CINEMATIC -> CaptionStyle(
                presetId = CaptionPresetId.CINEMATIC,
                position = CaptionPosition.BOTTOM,
                verticalFraction = 0.86f,
                fontFamily = CaptionFontFamily.SERIF,
                fontSizeSp = 20f,
                textColorArgb = 0xFFF5F3EEL,
                highlightColorArgb = 0xFFF5F3EEL,
                highlightTextColorArgb = 0xFF000000L,
                backgroundColorArgb = 0x66000000L,
                outlineColorArgb = 0x00000000L,
                outlineWidth = 0f,
                shadowEnabled = true,
                shadowColorArgb = 0xB3000000L,
                isBold = false,
                isItalic = true,
                isAllCaps = false,
                highlightMode = HighlightMode.NONE,
                cornerRadiusDp = 6f,
                backgroundPaddingDp = 8f,
                letterSpacingEm = 0.04f
            )

            CaptionPresetId.MINIMAL -> CaptionStyle(
                presetId = CaptionPresetId.MINIMAL,
                position = CaptionPosition.BOTTOM,
                verticalFraction = 0.88f,
                fontFamily = CaptionFontFamily.SANS_SERIF,
                fontSizeSp = 17f,
                textColorArgb = 0xFFF2F2F7L,
                highlightColorArgb = 0xFFFFFFFFL,
                highlightTextColorArgb = 0xFF000000L,
                backgroundColorArgb = 0x99101218L,
                outlineColorArgb = 0x00000000L,
                outlineWidth = 0f,
                shadowEnabled = false,
                shadowColorArgb = 0x00000000L,
                isBold = false,
                isItalic = false,
                isAllCaps = false,
                highlightMode = HighlightMode.NONE,
                cornerRadiusDp = 8f,
                backgroundPaddingDp = 7f
            )

            CaptionPresetId.KARAOKE -> CaptionStyle(
                presetId = CaptionPresetId.KARAOKE,
                position = CaptionPosition.BOTTOM,
                verticalFraction = 0.78f,
                fontFamily = CaptionFontFamily.ROUNDED,
                fontSizeSp = 27f,
                textColorArgb = 0xB8FFFFFFL,
                highlightColorArgb = 0xFF22D3EEL,
                highlightTextColorArgb = 0xFF22D3EEL,
                backgroundColorArgb = 0x800B0D14L,
                outlineColorArgb = 0xFF000000L,
                outlineWidth = 4f,
                shadowEnabled = true,
                shadowColorArgb = 0xCC000000L,
                isBold = true,
                isItalic = false,
                isAllCaps = false,
                highlightMode = HighlightMode.KARAOKE_FILL,
                cornerRadiusDp = 12f,
                backgroundPaddingDp = 9f
            )
        }

        val allPresets: List<CaptionStyle> = CaptionPresetId.entries.map { forPreset(it) }
    }
}
