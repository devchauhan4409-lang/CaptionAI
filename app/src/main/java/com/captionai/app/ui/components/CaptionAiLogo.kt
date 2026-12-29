package com.captionai.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.captionai.app.ui.theme.AccentCyan
import com.captionai.app.ui.theme.AccentViolet
import com.captionai.app.ui.theme.TextPrimary

@Composable
fun CaptionAiLogo(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 34.dp else 44.dp)
                .clip(RoundedCornerShape(if (compact) 10.dp else 13.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(AccentViolet, AccentCyan)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.ClosedCaption,
                contentDescription = "CaptionAI logo",
                tint = TextPrimary,
                modifier = Modifier.size(if (compact) 21.dp else 27.dp)
            )
        }
        Spacer(modifier = Modifier.width(if (compact) 10.dp else 12.dp))
        Column {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.Bold)) {
                        append("Caption")
                    }
                    withStyle(SpanStyle(color = AccentCyan, fontWeight = FontWeight.ExtraBold)) {
                        append("AI")
                    }
                },
                fontSize = if (compact) 19.sp else 23.sp,
                letterSpacing = (-0.5).sp
            )
            if (!compact) {
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "Local Hindi & English Subtitles",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
fun PrivacyPill(
    label: String = "100% On-Device",
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(AccentCyan.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = AccentCyan,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
        )
    }
}
