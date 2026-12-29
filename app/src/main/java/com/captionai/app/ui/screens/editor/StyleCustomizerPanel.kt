package com.captionai.app.ui.screens.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.captionai.app.domain.model.CaptionFontFamily
import com.captionai.app.domain.model.CaptionPosition
import com.captionai.app.domain.model.CaptionPresetId
import com.captionai.app.domain.model.CaptionStyle
import com.captionai.app.domain.model.HighlightMode
import com.captionai.app.ui.theme.AccentCyan
import com.captionai.app.ui.theme.AccentViolet
import com.captionai.app.ui.theme.StudioBorder
import com.captionai.app.ui.theme.StudioSurface
import com.captionai.app.ui.theme.StudioSurfaceElevated
import com.captionai.app.ui.theme.TextPrimary
import com.captionai.app.ui.theme.TextSecondary

private val TextColorPalette = listOf(
    0xFFFFFFFFL, 0xFFF5F3EEL, 0xFFFFD60AL, 0xFF22D3EEL,
    0xFF34D399L, 0xFFFF5C77L, 0xFFA78BFAL, 0xFF111318L
)

private val BgColorPalette = listOf(
    0x00000000L, 0x99000000L, 0xCC0B0D14L, 0x991E1B4BL,
    0xCC7C5CFFL, 0xCCFFD60AL, 0xCC22D3EEL, 0xCCFFFFFFL
)

private val OutlineColorPalette = listOf(
    0xFF000000L, 0xFF111827L, 0xFFFFFFFFL, 0xFF7C5CFFL, 0xFFFF5C77L, 0xFF0E7490L
)

@Composable
fun PresetPickerPanel(
    currentStyle: CaptionStyle,
    onSelectPreset: (CaptionPresetId) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CaptionPresetId.entries.forEach { presetId ->
            val preset = CaptionStyle.forPreset(presetId)
            val isSelected = currentStyle.presetId == presetId
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectPreset(presetId) },
                shape = RoundedCornerShape(16.dp),
                color = if (isSelected) AccentViolet.copy(alpha = 0.16f) else StudioSurface,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) AccentViolet else StudioBorder
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(presetId.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(presetId.subtitle, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    PresetMiniPreview(preset = preset)
                }
            }
        }
    }
}

@Composable
private fun PresetMiniPreview(preset: CaptionStyle) {
    val bgColor = if (preset.backgroundColorArgb == 0L) StudioSurfaceElevated else Color(preset.backgroundColorArgb)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        when (preset.highlightMode) {
            HighlightMode.ACTIVE_WORD_POP -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "HELLO ",
                    color = Color(preset.textColorArgb),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(preset.highlightColorArgb))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        "WORLD",
                        color = Color(preset.highlightTextColorArgb),
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            HighlightMode.KARAOKE_FILL -> Row {
                Text(
                    "नमस्ते ",
                    color = Color(preset.highlightColorArgb),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    "AI",
                    color = Color(preset.textColorArgb),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge
                )
            }

            HighlightMode.NONE -> Text(
                "Sample",
                color = Color(preset.textColorArgb),
                fontWeight = if (preset.isBold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (preset.isItalic) FontStyle.Italic else FontStyle.Normal,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
fun StyleCustomizerPanel(
    style: CaptionStyle,
    onStyleChange: (CaptionStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Position
        Column {
            Text("Subtitle Position", style = MaterialTheme.typography.labelLarge)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionPosition.entries.forEach { pos ->
                    FilterChip(
                        selected = style.position == pos,
                        onClick = {
                            onStyleChange(style.copy(position = pos, verticalFraction = pos.verticalBias))
                        },
                        label = { Text(pos.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentViolet.copy(alpha = 0.25f),
                            selectedLabelColor = TextPrimary
                        )
                    )
                }
            }
            Slider(
                value = style.verticalFraction,
                onValueChange = { onStyleChange(style.copy(verticalFraction = it)) },
                valueRange = 0.08f..0.92f,
                colors = SliderDefaults.colors(thumbColor = AccentCyan, activeTrackColor = AccentViolet)
            )
        }

        // Font family
        Column {
            Text("Font Family", style = MaterialTheme.typography.labelLarge)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CaptionFontFamily.entries.forEach { family ->
                    FilterChip(
                        selected = style.fontFamily == family,
                        onClick = { onStyleChange(style.copy(fontFamily = family)) },
                        label = { Text(family.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentViolet.copy(alpha = 0.25f),
                            selectedLabelColor = TextPrimary
                        )
                    )
                }
            }
        }

        // Font size
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Font Size", style = MaterialTheme.typography.labelLarge)
                Text("${style.fontSizeSp.toInt()} sp", style = MaterialTheme.typography.bodySmall)
            }
            Slider(
                value = style.fontSizeSp,
                onValueChange = { onStyleChange(style.copy(fontSizeSp = it)) },
                valueRange = 14f..44f,
                colors = SliderDefaults.colors(thumbColor = AccentCyan, activeTrackColor = AccentViolet)
            )
        }

        // Bold / Italic / All Caps
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = style.isBold,
                onClick = { onStyleChange(style.copy(isBold = !style.isBold)) },
                leadingIcon = { Icon(Icons.Rounded.FormatBold, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("Bold") }
            )
            FilterChip(
                selected = style.isItalic,
                onClick = { onStyleChange(style.copy(isItalic = !style.isItalic)) },
                leadingIcon = { Icon(Icons.Rounded.FormatItalic, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("Italic") }
            )
            FilterChip(
                selected = style.isAllCaps,
                onClick = { onStyleChange(style.copy(isAllCaps = !style.isAllCaps)) },
                label = { Text("AA") }
            )
        }

        // Text color
        ColorSwatchRow(
            label = "Text Color",
            palette = TextColorPalette,
            selectedArgb = style.textColorArgb,
            onSelect = { onStyleChange(style.copy(textColorArgb = it)) }
        )

        // Highlight color (for Viral / Karaoke)
        if (style.highlightMode != HighlightMode.NONE) {
            ColorSwatchRow(
                label = "Active Word Highlight",
                palette = TextColorPalette,
                selectedArgb = style.highlightColorArgb,
                onSelect = { onStyleChange(style.copy(highlightColorArgb = it)) }
            )
        }

        // Background color
        ColorSwatchRow(
            label = "Background Box",
            palette = BgColorPalette,
            selectedArgb = style.backgroundColorArgb,
            onSelect = { onStyleChange(style.copy(backgroundColorArgb = it)) }
        )

        // Outline
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Outline Width", style = MaterialTheme.typography.labelLarge)
                Text("${style.outlineWidth.toInt()} px", style = MaterialTheme.typography.bodySmall)
            }
            Slider(
                value = style.outlineWidth,
                onValueChange = { onStyleChange(style.copy(outlineWidth = it)) },
                valueRange = 0f..12f,
                colors = SliderDefaults.colors(thumbColor = AccentCyan, activeTrackColor = AccentViolet)
            )
            ColorSwatchRow(
                label = "Outline Color",
                palette = OutlineColorPalette,
                selectedArgb = style.outlineColorArgb,
                onSelect = { onStyleChange(style.copy(outlineColorArgb = it)) }
            )
        }

        // Shadow toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Drop Shadow", style = MaterialTheme.typography.labelLarge)
                Text("Adds depth over bright backgrounds", style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = style.shadowEnabled,
                onCheckedChange = { onStyleChange(style.copy(shadowEnabled = it)) },
                colors = SwitchDefaults.colors(checkedTrackColor = AccentViolet)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ColorSwatchRow(
    label: String,
    palette: List<Long>,
    selectedArgb: Long,
    onSelect: (Long) -> Unit
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            palette.forEach { argb ->
                val isSelected = argb == selectedArgb
                val isTransparent = argb == 0L
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (isTransparent) StudioSurfaceElevated else Color(argb))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) AccentCyan else StudioBorder,
                            shape = CircleShape
                        )
                        .clickable { onSelect(argb) },
                    contentAlignment = Alignment.Center
                ) {
                    if (isTransparent && !isSelected) {
                        Text("∅", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
                    } else if (isSelected) {
                        val checkColor = if (argb == 0xFFFFFFFFL || argb == 0xFFF5F3EEL || argb == 0xFFFFD60AL) {
                            Color.Black
                        } else Color.White
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selected color",
                            tint = checkColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
