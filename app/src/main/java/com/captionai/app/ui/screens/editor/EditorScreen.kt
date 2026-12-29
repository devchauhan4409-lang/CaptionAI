package com.captionai.app.ui.screens.editor

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.captionai.app.CaptionAiApp
import com.captionai.app.domain.SubtitleOps
import com.captionai.app.domain.model.CaptionStyle
import com.captionai.app.domain.model.Project
import com.captionai.app.domain.model.SubtitleSegment
import com.captionai.app.ui.components.SubtitlePreviewOverlay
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    app: CaptionAiApp,
    projectId: String,
    onBack: () -> Unit,
    onExport: (projectId: String) -> Unit,
    onRetryMusicMode: (projectId: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var project by remember { mutableStateOf<Project?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedSegmentId by remember { mutableStateOf<String?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }

    LaunchedEffect(projectId) {
        val loaded = app.projectRepository.getById(projectId)
        project = loaded
        selectedSegmentId = loaded?.segments?.firstOrNull()?.id
        isLoading = false
    }

    val currentProject = project
    val exoPlayer = remember(currentProject?.video?.uriString) {
        val uriStr = currentProject?.video?.uriString ?: return@remember null
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(uriStr)))
            prepare()
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exoPlayer?.addListener(listener)
        onDispose {
            exoPlayer?.removeListener(listener)
            exoPlayer?.release()
        }
    }

    // High-frequency position polling while playing for smooth Viral/Karaoke word highlighting
    LaunchedEffect(exoPlayer, isPlaying) {
        while (exoPlayer != null) {
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            delay(if (isPlaying) 33L else 120L)
        }
    }

    fun persistUpdate(updated: Project) {
        project = updated
        scope.launch {
            app.projectRepository.save(updated)
        }
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceIn(0L, currentProject?.video?.durationMs ?: ms)
        currentPosMs = clamped
        exoPlayer?.seekTo(clamped)
    }

    Scaffold(
        containerColor = StudioBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = currentProject?.title ?: "Editor",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        currentProject?.let {
                            Text(
                                text = "${it.segments.size} segments • ${it.style.presetId.displayName}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (currentProject != null && currentProject.segments.isNotEmpty()) {
                        IconButton(onClick = {
                            val srt = SubtitleOps.toSrt(currentProject.segments)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "${currentProject.title}.srt")
                                putExtra(Intent.EXTRA_TEXT, srt)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Share SRT subtitles"))
                        }) {
                            Icon(Icons.Rounded.Subtitles, contentDescription = "Share SRT", tint = TextSecondary)
                        }
                    }
                    Button(
                        onClick = {
                            currentProject?.let { p ->
                                scope.launch {
                                    app.projectRepository.save(p)
                                    exoPlayer?.pause()
                                    onExport(p.id)
                                }
                            }
                        },
                        enabled = currentProject != null && currentProject.segments.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentViolet),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export", style = MaterialTheme.typography.labelLarge)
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
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = AccentViolet)
            }
            return@Scaffold
        }

        if (currentProject == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("Project not found.", color = TextSecondary)
            }
            return@Scaffold
        }

        val activeSeg = SubtitleOps.activeSegmentAt(currentProject.segments, currentPosMs)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 1. Video Preview + WYSIWYG Subtitle Overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.42f)
                    .background(Color.Black)
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val videoRatio = currentProject.video.aspectRatio.coerceIn(0.45f, 2.4f)
                Box(
                    modifier = Modifier
                        .aspectRatio(videoRatio)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black)
                        .clickable {
                            exoPlayer?.let { p ->
                                if (p.isPlaying) p.pause() else p.play()
                            }
                        }
                ) {
                    if (exoPlayer != null) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = false
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                }
                            },
                            update = { view ->
                                if (view.player !== exoPlayer) {
                                    view.player = exoPlayer
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Live WYSIWYG subtitle overlay matching Media3 Transformer export
                    SubtitlePreviewOverlay(
                        segment = activeSeg,
                        style = currentProject.style,
                        positionMs = currentPosMs,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // 2. Transport Controls + Interactive Timeline
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioSurface)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${SubtitleOps.formatTimestampPrecise(currentPosMs)} / ${SubtitleOps.formatDisplayTime(currentProject.video.durationMs)}",
                        style = MaterialTheme.typography.labelLarge.copy(color = AccentCyan)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { seekTo(currentPosMs - 5_000L) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Replay5, contentDescription = "Back 5s", tint = TextPrimary)
                        }
                        IconButton(
                            onClick = {
                                exoPlayer?.let { p ->
                                    if (p.isPlaying) p.pause() else p.play()
                                }
                            },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AccentViolet)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = TextPrimary
                            )
                        }
                        IconButton(onClick = { seekTo(currentPosMs + 5_000L) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Forward5, contentDescription = "Forward 5s", tint = TextPrimary)
                        }
                    }
                    TextButton(
                        onClick = {
                            val (updatedSegs, newId) = SubtitleOps.addSegment(
                                segments = currentProject.segments,
                                atPositionMs = currentPosMs,
                                maxDurationMs = currentProject.video.durationMs
                            )
                            selectedSegmentId = newId
                            persistUpdate(currentProject.copy(segments = updatedSegs))
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentCyan)
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Add", color = AccentCyan, style = MaterialTheme.typography.labelLarge)
                    }
                }

                TimelineBar(
                    segments = currentProject.segments,
                    durationMs = currentProject.video.durationMs,
                    positionMs = currentPosMs,
                    selectedSegmentId = selectedSegmentId ?: activeSeg?.id,
                    onSeek = ::seekTo
                )
            }

            // 3. Editor Tabs: Captions | Presets | Customize
            val tabs = listOf("Captions", "Presets", "Customize")
            SecondaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = StudioSurface,
                contentColor = AccentCyan,
                indicator = {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(selectedTab),
                        color = AccentCyan
                    )
                }
            ) {
                tabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = {
                            Text(
                                label,
                                color = if (selectedTab == idx) AccentCyan else TextSecondary,
                                fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    )
                }
            }

            // 4. Tab Content
            Box(modifier = Modifier.weight(0.46f)) {
                when (selectedTab) {
                    0 -> CaptionSegmentsList(
                        segments = currentProject.segments,
                        selectedId = selectedSegmentId ?: activeSeg?.id,
                        maxDurationMs = currentProject.video.durationMs,
                        emptyWarning = currentProject.lastError,
                        onRetryMusicMode = {
                            scope.launch {
                                app.projectRepository.save(currentProject.copy(musicMode = true, lastError = null))
                                exoPlayer?.pause()
                                onRetryMusicMode(currentProject.id)
                            }
                        },
                        onSelect = { seg ->
                            selectedSegmentId = seg.id
                            seekTo(seg.startMs)
                        },
                        onTextChange = { segId, newText ->
                            persistUpdate(
                                currentProject.copy(
                                    segments = SubtitleOps.updateSegmentText(currentProject.segments, segId, newText)
                                )
                            )
                        },
                        onTimingChange = { segId, start, end ->
                            persistUpdate(
                                currentProject.copy(
                                    segments = SubtitleOps.updateSegmentTiming(
                                        currentProject.segments,
                                        segId,
                                        start,
                                        end,
                                        currentProject.video.durationMs
                                    )
                                )
                            )
                        },
                        onSplit = { segId ->
                            persistUpdate(
                                currentProject.copy(
                                    segments = SubtitleOps.splitSegment(currentProject.segments, segId)
                                )
                            )
                        },
                        onMergeNext = { segId ->
                            persistUpdate(
                                currentProject.copy(
                                    segments = SubtitleOps.mergeWithNext(currentProject.segments, segId)
                                )
                            )
                        },
                        onDelete = { segId ->
                            val updated = SubtitleOps.deleteSegment(currentProject.segments, segId)
                            if (selectedSegmentId == segId) selectedSegmentId = updated.firstOrNull()?.id
                            persistUpdate(currentProject.copy(segments = updated))
                        }
                    )

                    1 -> PresetPickerPanel(
                        currentStyle = currentProject.style,
                        onSelectPreset = { presetId ->
                            val newStyle = CaptionStyle.forPreset(presetId)
                            persistUpdate(currentProject.copy(style = newStyle))
                        }
                    )

                    2 -> StyleCustomizerPanel(
                        style = currentProject.style,
                        onStyleChange = { newStyle ->
                            persistUpdate(currentProject.copy(style = newStyle))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptionSegmentsList(
    segments: List<SubtitleSegment>,
    selectedId: String?,
    maxDurationMs: Long,
    emptyWarning: String?,
    onRetryMusicMode: () -> Unit,
    onSelect: (SubtitleSegment) -> Unit,
    onTextChange: (String, String) -> Unit,
    onTimingChange: (String, Long, Long) -> Unit,
    onSplit: (String) -> Unit,
    onMergeNext: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    if (segments.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = emptyWarning ?: "No subtitles were detected for this video.",
                style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onRetryMusicMode,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
            ) {
                Text(
                    "Retry in Music / Lyrics Mode",
                    color = StudioBackground,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Or tap + Add above to write captions manually.",
                style = MaterialTheme.typography.labelSmall.copy(color = TextMuted)
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(segments, key = { _, seg -> seg.id }) { index, seg ->
            val isSelected = seg.id == selectedId
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(seg) },
                shape = RoundedCornerShape(14.dp),
                color = if (isSelected) StudioSurfaceElevated else StudioSurface,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) AccentCyan else StudioBorder
                )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "#${index + 1}  ${SubtitleOps.formatTimestampPrecise(seg.startMs)} → ${SubtitleOps.formatTimestampPrecise(seg.endMs)}",
                            style = MaterialTheme.typography.labelLarge.copy(
                                color = if (isSelected) AccentCyan else TextSecondary
                            )
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = { onSplit(seg.id) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.CallSplit, contentDescription = "Split", tint = TextSecondary, modifier = Modifier.size(17.dp))
                            }
                            if (index < segments.lastIndex) {
                                IconButton(
                                    onClick = { onMergeNext(seg.id) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.MergeType, contentDescription = "Merge next", tint = TextSecondary, modifier = Modifier.size(17.dp))
                                }
                            }
                            IconButton(
                                onClick = { onDelete(seg.id) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = AccentRed, modifier = Modifier.size(17.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    OutlinedTextField(
                        value = seg.text,
                        onValueChange = { onTextChange(seg.id, it) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        singleLine = false,
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentViolet,
                            unfocusedBorderColor = StudioBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = AccentCyan
                        ),
                        shape = RoundedCornerShape(10.dp)
                    )

                    if (isSelected) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TimingNudgeGroup(
                                label = "Start",
                                timeLabel = SubtitleOps.formatTimestampPrecise(seg.startMs),
                                onMinus = { onTimingChange(seg.id, seg.startMs - 100L, seg.endMs) },
                                onPlus = { onTimingChange(seg.id, seg.startMs + 100L, seg.endMs) }
                            )
                            TimingNudgeGroup(
                                label = "End",
                                timeLabel = SubtitleOps.formatTimestampPrecise(seg.endMs),
                                onMinus = { onTimingChange(seg.id, seg.startMs, seg.endMs - 100L) },
                                onPlus = {
                                    onTimingChange(
                                        seg.id,
                                        seg.startMs,
                                        (seg.endMs + 100L).coerceAtMost(maxDurationMs)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
private fun TimingNudgeGroup(
    label: String,
    timeLabel: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label ", style = MaterialTheme.typography.labelSmall)
        Surface(
            modifier = Modifier.clickable { onMinus() },
            shape = RoundedCornerShape(6.dp),
            color = StudioBackground,
            border = BorderStroke(1.dp, StudioBorder)
        ) {
            Text(
                "-0.1s",
                style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
        Text(
            text = " $timeLabel ",
            style = MaterialTheme.typography.labelSmall.copy(color = AccentCyan, fontWeight = FontWeight.Bold)
        )
        Surface(
            modifier = Modifier.clickable { onPlus() },
            shape = RoundedCornerShape(6.dp),
            color = StudioBackground,
            border = BorderStroke(1.dp, StudioBorder)
        ) {
            Text(
                "+0.1s",
                style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}
