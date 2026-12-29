package com.captionai.app.ui.screens.export

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.captionai.app.CaptionAiApp
import com.captionai.app.domain.model.Project
import com.captionai.app.domain.model.ProjectStatus
import com.captionai.app.engine.media.VideoExportEvent
import com.captionai.app.engine.media.VideoExporter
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    app: CaptionAiApp,
    projectId: String,
    onBackToEditor: () -> Unit,
    onGoHome: () -> Unit
) {
    val context = LocalContext.current

    var project by remember { mutableStateOf<Project?>(null) }
    var progressPercent by remember { mutableIntStateOf(0) }
    var stageLabel by remember { mutableStateOf("Preparing Media3 export...") }
    var exportedUri by remember { mutableStateOf<Uri?>(null) }
    var exportedDisplayPath by remember { mutableStateOf<String?>(null) }
    var exportedSizeBytes by remember { mutableStateOf(0L) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryCount by remember { mutableIntStateOf(0) }
    var isExporting by remember { mutableStateOf(true) }

    LaunchedEffect(projectId, retryCount) {
        isExporting = true
        errorMessage = null
        exportedUri = null
        progressPercent = 0

        val loaded = app.projectRepository.getById(projectId)
        if (loaded == null) {
            isExporting = false
            errorMessage = "Project could not be loaded for export."
            return@LaunchedEffect
        }
        project = loaded

        app.videoExporter.exportProject(loaded).collect { event ->
            when (event) {
                is VideoExportEvent.Progress -> {
                    progressPercent = event.percent
                    stageLabel = event.stage
                }

                is VideoExportEvent.Success -> {
                    isExporting = false
                    progressPercent = 100
                    exportedUri = event.contentUri
                    exportedDisplayPath = event.displayPath
                    exportedSizeBytes = event.fileSizeBytes
                    app.projectRepository.save(
                        loaded.copy(
                            status = ProjectStatus.EXPORTED,
                            exportedUriString = event.contentUri.toString(),
                            exportedDisplayPath = event.displayPath
                        )
                    )
                }

                is VideoExportEvent.Error -> {
                    isExporting = false
                    errorMessage = event.message
                }

                VideoExportEvent.Cancelled -> {
                    isExporting = false
                    onBackToEditor()
                }
            }
        }
    }

    val previewPlayer = remember(exportedUri) {
        val uri = exportedUri ?: return@remember null
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
        }
    }

    DisposableEffect(previewPlayer) {
        onDispose {
            previewPlayer?.release()
        }
    }

    Scaffold(
        containerColor = StudioBackground,
        topBar = {
            TopAppBar(
                title = { Text(if (exportedUri != null) "Export Complete" else "Exporting Video") },
                navigationIcon = {
                    IconButton(onClick = {
                        if (isExporting) app.videoExporter.cancelExport()
                        onBackToEditor()
                    }) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            when {
                isExporting -> {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(132.dp)) {
                        CircularProgressIndicator(
                            progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxSize(),
                            color = AccentCyan,
                            trackColor = StudioSurfaceElevated,
                            strokeWidth = 8.dp,
                            strokeCap = StrokeCap.Round
                        )
                        Text(
                            text = "$progressPercent%",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                color = TextPrimary,
                                fontWeight = FontWeight.ExtraBold
                            )
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(stageLabel, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Embedding styled subtitles into MP4 video frames while preserving original audio & aspect ratio.",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    LinearProgressIndicator(
                        progress = { (progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50)),
                        color = AccentViolet,
                        trackColor = StudioSurfaceElevated,
                        strokeCap = StrokeCap.Round
                    )
                    Spacer(modifier = Modifier.height(32.dp))
                    OutlinedButton(
                        onClick = {
                            app.videoExporter.cancelExport()
                            onBackToEditor()
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, StudioBorder)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, tint = TextPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cancel Export", color = TextPrimary)
                    }
                }

                errorMessage != null -> {
                    Surface(
                        color = AccentRed.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = AccentRed, modifier = Modifier.size(36.dp))
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Export failed", style = MaterialTheme.typography.titleLarge, color = AccentRed)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(errorMessage ?: "", style = MaterialTheme.typography.bodySmall.copy(color = TextPrimary), textAlign = TextAlign.Center)
                        }
                    }
                    Spacer(modifier = Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onBackToEditor, shape = RoundedCornerShape(12.dp)) {
                            Text("Back to Editor", color = TextPrimary)
                        }
                        Button(
                            onClick = { retryCount++ },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentViolet)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                }

                exportedUri != null -> {
                    val uri = exportedUri!!
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(AccentGreen.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(20.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Saved to gallery!", style = MaterialTheme.typography.titleLarge, color = AccentGreen)
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Completed video preview player
                    val ratio = project?.video?.aspectRatio?.coerceIn(0.45f, 2.2f) ?: (9f / 16f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .aspectRatio(ratio)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black)
                        ) {
                            if (previewPlayer != null) {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            useController = true
                                            player = previewPlayer
                                            layoutParams = FrameLayout.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Surface(
                        color = StudioSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = exportedDisplayPath ?: "Movies/CaptionAI/",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = "MP4 • Embedded captions • Original audio • ${formatFileSize(exportedSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = {
                            val share = VideoExporter.createShareIntent(uri)
                            context.startActivity(Intent.createChooser(share, "Share captioned video"))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentViolet)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Share Video", fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onBackToEditor,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioBorder)
                        ) {
                            Text("Edit Again", color = TextPrimary)
                        }
                        OutlinedButton(
                            onClick = onGoHome,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StudioBorder)
                        ) {
                            Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(18.dp), tint = TextPrimary)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Home", color = TextPrimary)
                        }
                    }
                }
            }
        }
    }
}
