package com.captionai.app.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class LanguageOption(
    val displayName: String,
    val nativeLabel: String,
    val whisperCode: String,
    val initialPrompt: String?
) {
    AUTO(
        displayName = "Auto Detect",
        nativeLabel = "Detect speech automatically",
        whisperCode = "auto",
        initialPrompt = null
    ),
    HINDI(
        displayName = "Hindi",
        nativeLabel = "हिन्दी (Devanagari)",
        whisperCode = "hi",
        initialPrompt = "नमस्ते, यह हिंदी वीडियो है।"
    ),
    ENGLISH(
        displayName = "English",
        nativeLabel = "English",
        whisperCode = "en",
        initialPrompt = null
    ),
    HINGLISH(
        displayName = "Hindi-English Mix",
        nativeLabel = "Hinglish / Code-switched",
        whisperCode = "hi",
        initialPrompt = "Namaste, aaj hum baat karenge about technology, video editing, और AI के बारे में।"
    )
}

@Serializable
enum class ProjectStatus {
    DRAFT,
    TRANSCRIBING,
    READY,
    EXPORTED,
    ERROR,
    CANCELLED
}

@Serializable
data class VideoInfo(
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int = 0,
    val fileSizeBytes: Long = 0L,
    val mimeType: String = "video/mp4",
    val thumbnailPath: String? = null
) {
    val displayWidth: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width

    val displayHeight: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height

    val aspectRatio: Float
        get() {
            val w = displayWidth.coerceAtLeast(1)
            val h = displayHeight.coerceAtLeast(1)
            return w.toFloat() / h.toFloat()
        }

    val resolutionLabel: String
        get() = if (displayWidth > 0 && displayHeight > 0) "${displayWidth}x${displayHeight}" else "Unknown"
}

@Serializable
data class Project(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val video: VideoInfo,
    val languageOption: LanguageOption = LanguageOption.AUTO,
    val detectedLanguage: String? = null,
    val modelId: String = WhisperModelCatalog.DEFAULT_MODEL_ID,
    val musicMode: Boolean = false,
    val segments: List<SubtitleSegment> = emptyList(),
    val style: CaptionStyle = CaptionStyle.forPreset(CaptionPresetId.VIRAL),
    val status: ProjectStatus = ProjectStatus.DRAFT,
    val exportedUriString: String? = null,
    val exportedDisplayPath: String? = null,
    val lastError: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)
