package com.captionai.app.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.captionai.app.CaptionAiApp
import com.captionai.app.data.AppSettings
import com.captionai.app.data.ModelDownloadState
import com.captionai.app.domain.model.LanguageOption
import com.captionai.app.domain.model.WhisperModelCatalog
import com.captionai.app.engine.whisper.WhisperBridge
import com.captionai.app.ui.components.formatFileSize
import com.captionai.app.ui.theme.AccentCyan
import com.captionai.app.ui.theme.AccentGreen
import com.captionai.app.ui.theme.AccentRed
import com.captionai.app.ui.theme.AccentViolet
import com.captionai.app.ui.theme.StudioBackground
import com.captionai.app.ui.theme.StudioBorder
import com.captionai.app.ui.theme.StudioSurface
import com.captionai.app.ui.theme.StudioSurfaceElevated
import com.captionai.app.ui.theme.TextPrimary
import com.captionai.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    app: CaptionAiApp,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by app.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val downloadedIds by app.modelManager.downloadedModelIds.collectAsStateWithLifecycle()
    val dlState by app.modelManager.downloadState.collectAsStateWithLifecycle()

    val nativeVersion = remember {
        try {
            WhisperBridge().getVersion()
        } catch (_: Throwable) {
            "Unavailable"
        }
    }
    val freeStorage = remember(downloadedIds) { app.modelManager.getAvailableStorageBytes() }
    val modelsUsage = remember(downloadedIds) { app.modelManager.getTotalModelsDiskUsageBytes() }

    Scaffold(
        containerColor = StudioBackground,
        topBar = {
            TopAppBar(
                title = { Text("Settings & AI Models") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StudioBackground,
                    titleContentColor = TextPrimary,
                    navigationIconContentColor = TextPrimary
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Storage & Privacy summary
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Privacy & On-Device Engine", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "All video decoding, Whisper transcription, subtitle editing, and Media3 MP4 export run 100% locally. No account, no tracking, no video uploads.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "whisper.cpp: $nativeVersion • Models used: ${formatFileSize(modelsUsage)} • Free space: ${formatFileSize(freeStorage)}",
                            style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan)
                        )
                    }
                }
            }

            // Default language
            item {
                Text("Default Language", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LanguageOption.entries.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { option ->
                                FilterChip(
                                    selected = settings.defaultLanguage == option,
                                    onClick = { scope.launch { app.settingsRepository.setDefaultLanguage(option) } },
                                    label = { Text(option.displayName) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // CPU Threads
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Whisper CPU Threads", style = MaterialTheme.typography.titleMedium)
                            Text("${settings.cpuThreads} threads", style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan))
                        }
                        Text(
                            "Recommended: 4 threads for smooth speed without overheating on 8 GB RAM phones.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Slider(
                            value = settings.cpuThreads.toFloat(),
                            onValueChange = { scope.launch { app.settingsRepository.setCpuThreads(it.toInt()) } },
                            valueRange = 1f..8f,
                            steps = 6,
                            colors = SliderDefaults.colors(thumbColor = AccentCyan, activeTrackColor = AccentViolet)
                        )
                    }
                }
            }

            item {
                Text("Multilingual Whisper Models", style = MaterialTheme.typography.titleMedium)
            }

            items(WhisperModelCatalog.models, key = { it.id }) { model ->
                val isDownloaded = downloadedIds.contains(model.id)
                val isDefault = settings.defaultModelId == model.id
                val activeDownload = (dlState as? ModelDownloadState.Downloading)?.takeIf { it.modelId == model.id }
                val failedDownload = (dlState as? ModelDownloadState.Failed)?.takeIf { it.modelId == model.id }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StudioSurface,
                    border = BorderStroke(
                        width = if (isDefault) 1.5.dp else 1.dp,
                        color = if (isDefault) AccentViolet else StudioBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(model.displayName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${model.sizeMb} MB • Hindi: ${model.hindiQualityRating} • ${model.recommendedRamGb} GB+ RAM",
                                    style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan)
                                )
                            }
                            if (isDownloaded) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Downloaded", tint = AccentGreen)
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(model.description, style = MaterialTheme.typography.bodySmall)

                        if (activeDownload != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { activeDownload.progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = AccentCyan,
                                trackColor = StudioSurfaceElevated,
                                strokeCap = StrokeCap.Round
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${formatFileSize(activeDownload.bytesDownloaded)} / ${formatFileSize(activeDownload.totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                OutlinedButton(
                                    onClick = { app.modelManager.cancelDownload() },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Cancel", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                }
                            }
                        } else {
                            if (failedDownload != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(failedDownload.message, style = MaterialTheme.typography.labelSmall.copy(color = AccentRed))
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!isDownloaded) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                app.modelManager.ensureModelDownloaded(model.id)
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentViolet),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Download", style = MaterialTheme.typography.labelLarge)
                                    }
                                } else {
                                    if (!isDefault) {
                                        OutlinedButton(
                                            onClick = { scope.launch { app.settingsRepository.setDefaultModelId(model.id) } },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text("Set Default", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                        }
                                    } else {
                                        Text(
                                            "Default model",
                                            color = AccentGreen,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    IconButton(onClick = { app.modelManager.deleteModel(model.id) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete model", tint = AccentRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}
