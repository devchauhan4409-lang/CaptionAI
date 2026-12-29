package com.captionai.app.ui.screens.upload

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.captionai.app.CaptionAiApp
import com.captionai.app.data.AppSettings
import com.captionai.app.domain.SubtitleOps
import com.captionai.app.domain.model.LanguageOption
import com.captionai.app.domain.model.Project
import com.captionai.app.domain.model.ProjectStatus
import com.captionai.app.domain.model.VideoInfo
import com.captionai.app.domain.model.WhisperModelCatalog
import com.captionai.app.engine.media.VideoMetadataReader
import com.captionai.app.ui.components.LocalThumbnailImage
import com.captionai.app.ui.components.formatFileSize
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
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(
    app: CaptionAiApp,
    onBack: () -> Unit,
    onStartProcessing: (projectId: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by app.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val downloadedModels by app.modelManager.downloadedModelIds.collectAsStateWithLifecycle()

    var pendingProjectId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var selectedVideo by remember { mutableStateOf<VideoInfo?>(null) }
    var selectedLanguage by remember { mutableStateOf(settings.defaultLanguage) }
    var selectedModelId by remember { mutableStateOf(settings.defaultModelId) }
    var musicMode by remember { mutableStateOf(false) }
    var isInspecting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings.defaultModelId, settings.defaultLanguage) {
        if (selectedVideo == null) {
            selectedLanguage = settings.defaultLanguage
            selectedModelId = settings.defaultModelId
        }
    }

    fun handlePickedUri(uri: Uri?) {
        if (uri == null) return
        // Try to persist read permission so projects remain reopenable after app restart
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Throwable) {
            // Photo Picker URIs may be non-persistable depending on OS version; safely ignore
        }

        scope.launch {
            isInspecting = true
            errorMessage = null
            val thumbFile = app.projectRepository.thumbnailFileFor(pendingProjectId)
            val result = VideoMetadataReader.readVideoInfo(context, uri, thumbFile)
            result.onSuccess { info ->
                selectedVideo = info
            }.onFailure { err ->
                errorMessage = err.message ?: "Could not read selected video."
                selectedVideo = null
            }
            isInspecting = false
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = ::handlePickedUri
    )

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = ::handlePickedUri
    )

    Scaffold(
        containerColor = StudioBackground,
        topBar = {
            TopAppBar(
                title = { Text("New Caption Project") },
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
        },
        bottomBar = {
            val video = selectedVideo
            if (video != null) {
                Surface(
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioBorder)
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                val title = video.displayName.substringBeforeLast('.').ifBlank { "Untitled Video" }
                                val project = Project(
                                    id = pendingProjectId,
                                    title = title,
                                    video = video,
                                    languageOption = selectedLanguage,
                                    modelId = selectedModelId,
                                    musicMode = musicMode,
                                    status = ProjectStatus.DRAFT
                                )
                                app.projectRepository.save(project)
                                onStartProcessing(project.id)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp)
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentViolet)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Generate Captions",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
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
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                if (isInspecting) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = StudioSurface,
                        border = BorderStroke(1.dp, StudioBorder)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(color = AccentViolet)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Reading video metadata...", color = TextSecondary)
                        }
                    }
                } else {
                    val video = selectedVideo
                    if (video == null) {
                        VideoPickerEmptyCard(
                            onPickFromGallery = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            onPickFromFiles = {
                                safLauncher.launch(arrayOf("video/mp4", "video/quicktime", "video/*"))
                            }
                        )
                    } else {
                        SelectedVideoInfoCard(
                            video = video,
                            onChangeVideo = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            }
                        )
                    }
                }
            }

            errorMessage?.let { msg ->
                item {
                    Surface(
                        color = AccentRed.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = msg,
                            color = AccentRed,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            item {
                Text("Spoken Language", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LanguageOption.entries.forEach { option ->
                        val isSelected = selectedLanguage == option
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedLanguage = option },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) AccentViolet.copy(alpha = 0.16f) else StudioSurface,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) AccentViolet else StudioBorder
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(option.displayName, style = MaterialTheme.typography.titleMedium)
                                    Text(option.nativeLabel, style = MaterialTheme.typography.bodySmall)
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = AccentViolet
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = if (musicMode) AccentCyan.copy(alpha = 0.12f) else StudioSurface,
                    border = BorderStroke(
                        width = if (musicMode) 1.5.dp else 1.dp,
                        color = if (musicMode) AccentCyan else StudioBorder
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = if (musicMode) AccentCyan else TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    "Songs & Background Music",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    "Boosts lyric detection when music or beats play over vocals",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = musicMode,
                            onCheckedChange = { musicMode = it },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = AccentCyan,
                                checkedThumbColor = StudioBackground
                            )
                        )
                    }
                }
            }

            item {
                Text("Whisper Multilingual Model", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Downloaded once and stored locally. No videos ever leave your device.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WhisperModelCatalog.models.forEach { model ->
                        val isSelected = selectedModelId == model.id
                        val isLocal = downloadedModels.contains(model.id)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedModelId = model.id },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) AccentCyan.copy(alpha = 0.12f) else StudioSurface,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) AccentCyan else StudioBorder
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = model.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${model.sizeMb} MB • Hindi: ${model.hindiQualityRating} • ${model.description}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                if (isLocal) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Downloaded",
                                        tint = AccentGreen,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDownload,
                                        contentDescription = "Will download",
                                        tint = TextMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun VideoPickerEmptyCard(
    onPickFromGallery: () -> Unit,
    onPickFromFiles: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(AccentViolet.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.VideoLibrary,
                    contentDescription = null,
                    tint = AccentViolet,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text("Select a video with speech", style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "Supports MP4, MOV and other Android-supported formats. Large files are streamed with low memory usage.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPickFromGallery,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentViolet)
                ) {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Photo Picker")
                }
                OutlinedButton(
                    onClick = onPickFromFiles,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, StudioBorder)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Browse Files", color = TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun SelectedVideoInfoCard(
    video: VideoInfo,
    onChangeVideo: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                LocalThumbnailImage(
                    thumbnailPath = video.thumbnailPath,
                    contentDescription = video.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioBackground.copy(alpha = 0.78f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = SubtitleOps.formatDisplayTime(video.durationMs),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetaChip(video.resolutionLabel)
                        MetaChip(SubtitleOps.formatDisplayTime(video.durationMs))
                        MetaChip(formatFileSize(video.fileSizeBytes))
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onChangeVideo,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, StudioBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Change", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun MetaChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(StudioSurfaceElevated)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelSmall)
    }
}
