package com.captionai.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val CaptionAiDarkColors = darkColorScheme(
    primary = AccentViolet,
    onPrimary = TextPrimary,
    primaryContainer = StudioSurfaceHigh,
    onPrimaryContainer = AccentVioletLight,
    secondary = AccentCyan,
    onSecondary = StudioBackground,
    tertiary = AccentGold,
    background = StudioBackground,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = StudioBorder,
    error = AccentRed,
    onError = TextPrimary
)

@Composable
fun CaptionAiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CaptionAiDarkColors,
        typography = CaptionAiTypography,
        content = content
    )
}
