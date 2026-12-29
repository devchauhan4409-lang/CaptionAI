package com.captionai.app.domain.model

import kotlinx.serialization.Serializable

/**
 * Multilingual Whisper GGML models hosted on the official ggerganov/whisper.cpp Hugging Face repo.
 * All listed models are strictly multilingual (never English-only `.en`).
 * Byte sizes verified against HTTP Content-Length headers.
 */
@Serializable
data class WhisperModelInfo(
    val id: String,
    val fileName: String,
    val displayName: String,
    val description: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val recommendedRamGb: Int,
    val hindiQualityRating: String,
    val isDefault: Boolean = false
) {
    val sizeMb: Long get() = (sizeBytes + (1024L * 1024L - 1L)) / (1024L * 1024L)
}

object WhisperModelCatalog {
    private const val HF_BASE = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main"

    const val DEFAULT_MODEL_ID = "small-q5_1"

    val models: List<WhisperModelInfo> = listOf(
        WhisperModelInfo(
            id = "tiny",
            fileName = "ggml-tiny.bin",
            displayName = "Tiny Multilingual",
            description = "Fastest on any phone. Good for clear English; basic Hindi accuracy.",
            sizeBytes = 77_691_713L,
            downloadUrl = "$HF_BASE/ggml-tiny.bin",
            recommendedRamGb = 4,
            hindiQualityRating = "Basic"
        ),
        WhisperModelInfo(
            id = "base-q5_1",
            fileName = "ggml-base-q5_1.bin",
            displayName = "Base Q5_1 Multilingual",
            description = "Compact quantized model with fast speed and modest storage footprint.",
            sizeBytes = 59_707_625L,
            downloadUrl = "$HF_BASE/ggml-base-q5_1.bin",
            recommendedRamGb = 4,
            hindiQualityRating = "Fair"
        ),
        WhisperModelInfo(
            id = "base",
            fileName = "ggml-base.bin",
            displayName = "Base Multilingual",
            description = "Balanced speed and accuracy for English and simple Hindi speech.",
            sizeBytes = 147_951_465L,
            downloadUrl = "$HF_BASE/ggml-base.bin",
            recommendedRamGb = 6,
            hindiQualityRating = "Good"
        ),
        WhisperModelInfo(
            id = "small-q5_1",
            fileName = "ggml-small-q5_1.bin",
            displayName = "Small Q5_1 (Recommended)",
            description = "Best balance for 8 GB RAM phones. Strong Hindi, English & Hinglish accuracy in 182 MB.",
            sizeBytes = 190_085_487L,
            downloadUrl = "$HF_BASE/ggml-small-q5_1.bin",
            recommendedRamGb = 8,
            hindiQualityRating = "Great",
            isDefault = true
        ),
        WhisperModelInfo(
            id = "small",
            fileName = "ggml-small.bin",
            displayName = "Small Multilingual (Full)",
            description = "Highest accuracy among phone-friendly models. Slower inference and larger download.",
            sizeBytes = 487_601_967L,
            downloadUrl = "$HF_BASE/ggml-small.bin",
            recommendedRamGb = 8,
            hindiQualityRating = "Best"
        )
    )

    fun findById(id: String): WhisperModelInfo =
        models.firstOrNull { it.id == id } ?: models.first { it.isDefault }
}
