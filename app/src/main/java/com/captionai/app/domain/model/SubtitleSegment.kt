package com.captionai.app.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class WordTiming(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

@Serializable
data class SubtitleSegment(
    val id: String = UUID.randomUUID().toString(),
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<WordTiming> = emptyList()
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}
