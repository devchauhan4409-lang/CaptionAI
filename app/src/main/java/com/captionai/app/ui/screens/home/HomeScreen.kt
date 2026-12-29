package com.captionai.app.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.captionai.app.CaptionAiApp
import com.captionai.app.domain.SubtitleOps
import com.captionai.app.domain.model.Project
import com.captionai.app.domain.model.ProjectStatus
import com.captionai.app.ui.components.CaptionAiLogo
import com.captionai.app.ui.components.LocalThumbnailImage
import com.captionai.app.ui.components.PrivacyPill
import com.captionai.app.ui.components.languageDisplayName
import com.captionai.app.ui.theme.AccentCyan
import com.captionai.app.ui.theme.AccentGreen
import com.captionai.app.ui.theme.AccentRed
import com.captionai.app.ui.theme.AccentViolet
import com.captionai.app.ui.theme.StudioBackground
import com.captionai.app.ui.theme.StudioBorder
import com.captionai.app.ui.theme.StudioSurface
import com.captionai.app.ui.theme.StudioSurfaceElevated
import com.captionai.app.ui.theme.TextMuted
import com.captionai.app.ui.theme.TextPrimary
import com.captionai.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    app: CaptionAiApp,
    onNewProject: () -> Unit,
    onOpenProject: (Project) -> Unit,
    onOpenSettings: () -> Unit
) {
    val projects by app.projectRepository.projects.collectAsStateWithLifecycle()
    val downloadedModels by app.modelManager.downloadedModelIds.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var projectToDelete by remember { mutableStateOf<Project?>(null) }

    Scaffold(
        containerColor = StudioBackground,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 48.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                CaptionAiLogo(compact = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrivacyPill()
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = TextSecondary
                        )
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                HeroNewProjectCard(
                    hasDownloadedModel = downloadedModels.isNotEmpty(),
                    onNewProject = onNewProject,
                    onOpenSettings = onOpenSettings
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Projects",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "${projects.size} saved locally",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            if (projects.isEmpty()) {
                item {
                    EmptyProjectsCard(onNewProject = onNewProject)
                }
            } else {
                items(projects, key = { it.id }) { project ->
                    ProjectRowCard(
                        project = project,
                        onClick = { onOpenProject(project) },
                        onDelete = { projectToDelete = project }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    projectToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            containerColor = StudioSurfaceElevated,
            title = { Text("Delete project?", color = TextPrimary) },
            text = {
                Text(
                    "\"${target.title}\" and its subtitles will be removed from CaptionAI. Your original video file will not be deleted.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch { app.projectRepository.delete(target.id) }
                        projectToDelete = null
                    }
                ) {
                    Text("Delete", color = AccentRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { projectToDelete = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun HeroNewProjectCard(
    hasDownloadedModel: Boolean,
    onNewProject: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF1F1845),
                        Color(0xFF12182B),
                        Color(0xFF0E2331)
                    )
                )
            )
            .padding(22.dp)
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = AccentCyan,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "WHISPER.CPP • HINDI & ENGLISH",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Auto-caption videos privately on your phone",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Detect speech, edit timed Hindi, English or Hinglish subtitles, style them, and export MP4 with permanently embedded captions.",
                style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary)
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onNewProject,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentViolet),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Project", fontWeight = FontWeight.SemiBold)
                }

                if (!hasDownloadedModel) {
                    TextButton(onClick = onOpenSettings) {
                        Text("Download model", color = AccentCyan)
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "No login • No cloud upload • Works offline after model download",
                    style = MaterialTheme.typography.labelSmall.copy(color = TextMuted)
                )
            }
        }
    }
}

@Composable
private fun EmptyProjectsCard(onNewProject: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onNewProject() },
        shape = RoundedCornerShape(20.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 36.dp, horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(AccentViolet.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MovieCreation,
                    contentDescription = null,
                    tint = AccentViolet,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text("No projects yet", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "Tap New Project to pick a video and generate Hindi or English subtitles locally.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun ProjectRowCard(
    project: Project,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val dateText = remember(project.updatedAtMs) {
        SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(project.updatedAtMs))
    }
    val statusColor = when (project.status) {
        ProjectStatus.EXPORTED -> AccentGreen
        ProjectStatus.READY -> AccentCyan
        ProjectStatus.ERROR -> AccentRed
        ProjectStatus.TRANSCRIBING -> AccentViolet
        else -> TextMuted
    }
    val statusLabel = when (project.status) {
        ProjectStatus.EXPORTED -> "Exported"
        ProjectStatus.READY -> "${project.segments.size} cues"
        ProjectStatus.ERROR -> "Retry"
        ProjectStatus.CANCELLED -> "Cancelled"
        ProjectStatus.TRANSCRIBING -> "Processing"
        ProjectStatus.DRAFT -> "Draft"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(72.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                LocalThumbnailImage(
                    thumbnailPath = project.video.thumbnailPath,
                    contentDescription = project.title,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = SubtitleOps.formatDisplayTime(project.video.durationMs),
                        color = TextPrimary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "${project.video.resolutionLabel} • ${languageDisplayName(project.detectedLanguage ?: project.languageOption.whisperCode)} • $dateText",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = statusLabel,
                        color = statusColor,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete project",
                    tint = TextMuted
                )
            }
        }
    }
}
