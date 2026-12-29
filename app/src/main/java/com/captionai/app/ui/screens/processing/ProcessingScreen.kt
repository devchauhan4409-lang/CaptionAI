package com.captionai.app.ui.screens.processing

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.captionai.app.CaptionAiApp
import com.captionai.app.data.ModelDownloadState
import com.captionai.app.domain.model.Project
import com.captionai.app.domain.model.ProjectStatus
import com.captionai.app.engine.whisper.TranscriptionProgress
import com.captionai.app.ui.components.LocalThumbnailImage
import com.captionai.app.ui.components.formatFileSize
import com.captionai.app.ui.components.languageDisplayName
import com.captionai.app.ui.theme.AccentCyan
import com.captionai.app.ui.theme.AccentRed
import com.captionai.app.ui.theme.AccentViolet
import com.captionai.app.ui.theme.StudioBackground
import com.captionai.app.ui.theme.StudioBorder
import com.captionai.app.ui.theme.StudioSurface
import com.captionai.app.ui.theme.StudioSurfaceElevated
import com.captionai.app.ui.theme.TextMuted
import com.captionai.app.ui.theme.TextPrimary
import com.captionai.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException

@Composable
fun ProcessingScreen(
    app: CaptionAiApp,
    projectId: String,
    onCompleted: (projectId: String) -> Unit,
    onCancelToHome: () -> Unit
) {
    var project by remember { mutableStateOf<Project?>(null) }
    var progress by remember {
        mutableStateOf(
            TranscriptionProgress(
                fraction = 0.02f,
                stageTitle = "Preparing Project",
                stageDetail = "Loading project metadata..."
            )
        )
    }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    val dlState by app.modelManager.downloadState.collectAsStateWithLifecycle()

    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }

    LaunchedEffect(projectId, retryTrigger) {
        errorMessage = null
        val loaded = app.projectRepository.getById(projectId)
        if (loaded == null) {
            errorMessage = "Project could not be found."
            return@LaunchedEffect
        }
        project = loaded
        app.projectRepository.save(loaded.copy(status = ProjectStatus.TRANSCRIBING, lastError = null))

        try {
            val outcome = app.transcriptionEngine.transcribeProject(
                project = loaded,
                onProgress = { p -> mainHandler.post { progress = p } }
            )
            outcome.onSuccess { res ->
                val updated = loaded.copy(
                    segments = res.segments,
                    detectedLanguage = res.detectedLanguage,
                    musicMode = loaded.musicMode || res.usedMusicFallback,
                    status = ProjectStatus.READY,
                    lastError = res.warningMessage
                )
                app.projectRepository.save(updated)
                onCompleted(projectId)
            }.onFailure { err ->
                val msg = err.message ?: "Transcription failed."
                errorMessage = msg
                app.projectRepository.save(loaded.copy(status = ProjectStatus.ERROR, lastError = msg))
            }
        } catch (_: CancellationException) {
            app.projectRepository.save(loaded.copy(status = ProjectStatus.CANCELLED))
            onCancelToHome()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Stop cleanly if the user navigates away mid-transcription
        }
    }

    Scaffold(containerColor = StudioBackground) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.72f)
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(StudioSurface)
            ) {
                LocalThumbnailImage(
                    thumbnailPath = project?.video?.thumbnailPath,
                    contentDescription = project?.title,
                    modifier = Modifier.fillMaxSize()
                )
                val badgeLang = progress.detectedLanguage
                if (!badgeLang.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentCyan.copy(alpha = 0.85f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "Detected: ${languageDisplayName(badgeLang)}",
                            color = StudioBackground,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            if (errorMessage == null) {
                val displayFraction = when (val d = dlState) {
                    is ModelDownloadState.Downloading -> if (progress.stageTitle.contains("Download")) {
                        d.progress * 0.10f
                    } else progress.fraction
                    else -> progress.fraction
                }
                val displayDetail = when (val d = dlState) {
                    is ModelDownloadState.Downloading -> if (progress.stageTitle.contains("Download")) {
                        "Downloading model: ${formatFileSize(d.bytesDownloaded)} / ${formatFileSize(d.totalBytes)}"
                    } else progress.stageDetail
                    else -> progress.stageDetail
                }

                Text(
                    text = "${(displayFraction * 100).toInt()}%",
                    style = MaterialTheme.typography.displaySmall.copy(
                        color = AccentCyan,
                        fontWeight = FontWeight.ExtraBold
                    )
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = progress.stageTitle,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = displayDetail,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(20.dp))

                LinearProgressIndicator(
                    progress = { displayFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(50)),
                    color = AccentViolet,
                    trackColor = StudioSurfaceElevated,
                    strokeCap = StrokeCap.Round
                )

                if (progress.completedSegments > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "${progress.completedSegments} subtitle segments generated so far",
                        style = MaterialTheme.typography.labelLarge.copy(color = TextSecondary)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Processing stays 100% private on your device",
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Spacer(modifier = Modifier.height(32.dp))

                OutlinedButton(
                    onClick = {
                        app.transcriptionEngine.cancel()
                        onCancelToHome()
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, StudioBorder)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = TextPrimary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cancel Processing", color = TextPrimary)
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = AccentRed.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.38f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = AccentRed,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Processing failed", style = MaterialTheme.typography.titleMedium, color = AccentRed)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = errorMessage ?: "",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextPrimary),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = onCancelToHome,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StudioBorder)
                    ) {
                        Text("Go Home", color = TextPrimary)
                    }
                    Button(
                        onClick = { retryTrigger++ },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentViolet)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry")
                    }
                }
            }
        }
    }
}
