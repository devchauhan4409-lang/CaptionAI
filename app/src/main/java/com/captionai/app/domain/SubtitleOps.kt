package com.captionai.app.domain

import com.captionai.app.domain.model.SubtitleSegment
import com.captionai.app.domain.model.WordTiming
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Pure domain operations for subtitle timing, word grouping, segment editing, and SRT export.
 * Fully unit-testable on the JVM with no Android dependencies.
 */
object SubtitleOps {

    const val MIN_SEGMENT_DURATION_MS = 250L

    data class RawToken(
        val startMs: Long,
        val endMs: Long,
        val bytes: ByteArray
    )

    /**
     * Groups subword Whisper tokens (which may split multi-byte UTF-8 Devanagari characters
     * across adjacent tokens) into complete whitespace-delimited [WordTiming] entries.
     */
    fun mergeTokensToWords(
        tokens: List<RawToken>,
        segmentStartMs: Long,
        segmentEndMs: Long
    ): List<WordTiming> {
        if (tokens.isEmpty()) return emptyList()

        val result = mutableListOf<WordTiming>()
        var currentBytes = ByteArrayOutputStream()
        var wordStart = -1L
        var wordEnd = -1L

        fun flush() {
            if (currentBytes.size() == 0) return
            val word = String(currentBytes.toByteArray(), StandardCharsets.UTF_8).trim()
            if (word.isNotEmpty()) {
                val safeStart = wordStart.coerceIn(segmentStartMs, segmentEndMs)
                val safeEnd = wordEnd.coerceIn(safeStart, segmentEndMs)
                result.add(WordTiming(text = word, startMs = safeStart, endMs = safeEnd))
            }
            currentBytes = ByteArrayOutputStream()
            wordStart = -1L
            wordEnd = -1L
        }

        for (tok in tokens) {
            if (tok.bytes.isEmpty()) continue
            val startsWithWhitespace = isAsciiWhitespace(tok.bytes[0])
            if (startsWithWhitespace && currentBytes.size() > 0) {
                flush()
            }

            // Split inside token if it contains embedded spaces (rare but possible)
            var idx = 0
            while (idx < tok.bytes.size) {
                val b = tok.bytes[idx]
                if (isAsciiWhitespace(b)) {
                    flush()
                    idx++
                    continue
                }
                if (wordStart < 0L) wordStart = tok.startMs
                wordEnd = maxOf(wordEnd, tok.endMs)
                currentBytes.write(b.toInt())
                idx++
            }
        }
        flush()

        return ensureMonotonicWordTimings(result, segmentStartMs, segmentEndMs)
    }

    private fun isAsciiWhitespace(b: Byte): Boolean =
        b == ' '.code.toByte() || b == '\t'.code.toByte() || b == '\n'.code.toByte() || b == '\r'.code.toByte()

    /**
     * Ensures word timings stay within [segmentStartMs, segmentEndMs] and never collapse to 0ms
     * when Whisper assigns identical timestamps to consecutive tokens.
     */
    fun ensureMonotonicWordTimings(
        words: List<WordTiming>,
        segmentStartMs: Long,
        segmentEndMs: Long
    ): List<WordTiming> {
        if (words.isEmpty()) return emptyList()
        val safeSegEnd = maxOf(segmentStartMs + words.size * 10L, segmentEndMs)
        val totalSpan = (safeSegEnd - segmentStartMs).coerceAtLeast(1L)

        // Detect degenerate timestamps (all collapsed) and redistribute smoothly
        val uniqueStarts = words.map { it.startMs }.toSet().size
        if (words.size > 1 && uniqueStarts <= 1) {
            return distributeWordsEvenly(words.map { it.text }, segmentStartMs, safeSegEnd)
        }

        var cursor = segmentStartMs
        return words.mapIndexed { index, word ->
            val start = word.startMs.coerceIn(cursor, safeSegEnd)
            val remaining = words.size - index
            val fallbackEnd = start + (totalSpan / words.size).coerceAtLeast(60L)
            val rawEnd = if (word.endMs > start) word.endMs else fallbackEnd
            val maxAllowedEnd = if (remaining == 1) safeSegEnd else safeSegEnd
            val end = rawEnd.coerceIn(start, maxAllowedEnd)
            cursor = end
            word.copy(startMs = start, endMs = end)
        }
    }

    /**
     * Distributes word timings across [startMs, endMs] proportional to character length.
     * Used after manual text edits so Viral & Karaoke styles stay accurately synced.
     */
    fun distributeWordsEvenly(
        words: List<String>,
        startMs: Long,
        endMs: Long
    ): List<WordTiming> {
        val cleaned = words.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return emptyList()
        val safeEnd = maxOf(startMs + 100L, endMs)
        val duration = (safeEnd - startMs).coerceAtLeast(1L)
        val weights = cleaned.map { it.length.coerceAtLeast(1).toLong() }
        val totalWeight = weights.sum().coerceAtLeast(1L)

        var cursor = startMs
        return cleaned.mapIndexed { index, word ->
            val wordEnd = if (index == cleaned.lastIndex) {
                safeEnd
            } else {
                val slice = (duration * weights[index]) / totalWeight
                (cursor + slice.coerceAtLeast(1L)).coerceAtMost(safeEnd)
            }
            val timing = WordTiming(text = word, startMs = cursor, endMs = maxOf(cursor, wordEnd))
            cursor = timing.endMs
            timing
        }
    }

    fun buildWordsForText(text: String, startMs: Long, endMs: Long): List<WordTiming> {
        val parts = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return distributeWordsEvenly(parts, startMs, endMs)
    }

    fun activeSegmentAt(segments: List<SubtitleSegment>, positionMs: Long): SubtitleSegment? {
        if (segments.isEmpty()) return null
        return segments.firstOrNull { positionMs in it.startMs..it.endMs }
    }

    fun activeWordIndex(segment: SubtitleSegment, positionMs: Long): Int {
        val words = segment.words
        if (words.isEmpty()) return -1
        if (positionMs < words.first().startMs) return 0
        for (i in words.indices) {
            val w = words[i]
            if (positionMs >= w.startMs && positionMs < w.endMs) return i
        }
        return words.lastIndex
    }

    fun updateSegmentText(
        segments: List<SubtitleSegment>,
        segmentId: String,
        newText: String
    ): List<SubtitleSegment> = segments.map { seg ->
        if (seg.id != segmentId) seg
        else seg.copy(
            text = newText,
            words = buildWordsForText(newText, seg.startMs, seg.endMs)
        )
    }

    fun updateSegmentTiming(
        segments: List<SubtitleSegment>,
        segmentId: String,
        newStartMs: Long,
        newEndMs: Long,
        maxDurationMs: Long
    ): List<SubtitleSegment> {
        val clampedMax = maxDurationMs.coerceAtLeast(MIN_SEGMENT_DURATION_MS)
        return segments.map { seg ->
            if (seg.id != segmentId) seg
            else {
                val start = newStartMs.coerceIn(0L, (clampedMax - MIN_SEGMENT_DURATION_MS).coerceAtLeast(0L))
                val end = newEndMs.coerceIn(start + MIN_SEGMENT_DURATION_MS, clampedMax)
                seg.copy(
                    startMs = start,
                    endMs = end,
                    words = if (seg.words.isEmpty()) {
                        buildWordsForText(seg.text, start, end)
                    } else {
                        remapWordTimings(seg, start, end)
                    }
                )
            }
        }.sortedBy { it.startMs }
    }

    private fun remapWordTimings(seg: SubtitleSegment, newStart: Long, newEnd: Long): List<WordTiming> {
        val oldDur = (seg.endMs - seg.startMs).coerceAtLeast(1L)
        val newDur = (newEnd - newStart).coerceAtLeast(1L)
        return seg.words.map { w ->
            val sRatio = ((w.startMs - seg.startMs).toDouble() / oldDur).coerceIn(0.0, 1.0)
            val eRatio = ((w.endMs - seg.startMs).toDouble() / oldDur).coerceIn(sRatio, 1.0)
            WordTiming(
                text = w.text,
                startMs = newStart + (sRatio * newDur).toLong(),
                endMs = newStart + (eRatio * newDur).toLong()
            )
        }
    }

    fun addSegment(
        segments: List<SubtitleSegment>,
        atPositionMs: Long,
        maxDurationMs: Long,
        defaultText: String = "New subtitle"
    ): Pair<List<SubtitleSegment>, String> {
        val safeMax = maxDurationMs.coerceAtLeast(2_000L)
        val start = atPositionMs.coerceIn(0L, (safeMax - 1_000L).coerceAtLeast(0L))
        val end = (start + 2_000L).coerceAtMost(safeMax)
        val id = UUID.randomUUID().toString()
        val created = SubtitleSegment(
            id = id,
            startMs = start,
            endMs = end,
            text = defaultText,
            words = buildWordsForText(defaultText, start, end)
        )
        return (segments + created).sortedBy { it.startMs } to id
    }

    fun deleteSegment(
        segments: List<SubtitleSegment>,
        segmentId: String
    ): List<SubtitleSegment> = segments.filterNot { it.id == segmentId }

    /**
     * Splits a segment into two segments at its midpoint (word boundary when possible).
     */
    fun splitSegment(
        segments: List<SubtitleSegment>,
        segmentId: String
    ): List<SubtitleSegment> {
        val idx = segments.indexOfFirst { it.id == segmentId }
        if (idx < 0) return segments
        val seg = segments[idx]
        if (seg.durationMs < MIN_SEGMENT_DURATION_MS * 2) return segments

        val tokens = seg.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val midTime = seg.startMs + seg.durationMs / 2L

        val (firstText, secondText, splitTime) = if (tokens.size >= 2) {
            val splitIdx = tokens.size / 2
            val t1 = tokens.subList(0, splitIdx).joinToString(" ")
            val t2 = tokens.subList(splitIdx, tokens.size).joinToString(" ")
            val timeFromWords = if (seg.words.size == tokens.size) {
                seg.words[splitIdx].startMs.coerceIn(
                    seg.startMs + MIN_SEGMENT_DURATION_MS,
                    seg.endMs - MIN_SEGMENT_DURATION_MS
                )
            } else midTime
            Triple(t1, t2, timeFromWords)
        } else {
            Triple(seg.text, seg.text, midTime)
        }

        val first = SubtitleSegment(
            id = seg.id,
            startMs = seg.startMs,
            endMs = splitTime,
            text = firstText,
            words = buildWordsForText(firstText, seg.startMs, splitTime)
        )
        val second = SubtitleSegment(
            id = UUID.randomUUID().toString(),
            startMs = splitTime,
            endMs = seg.endMs,
            text = secondText,
            words = buildWordsForText(secondText, splitTime, seg.endMs)
        )

        return segments.toMutableList().apply {
            removeAt(idx)
            add(idx, second)
            add(idx, first)
        }
    }

    /**
     * Merges a segment with the next segment in time order.
     */
    fun mergeWithNext(
        segments: List<SubtitleSegment>,
        segmentId: String
    ): List<SubtitleSegment> {
        val sorted = segments.sortedBy { it.startMs }
        val idx = sorted.indexOfFirst { it.id == segmentId }
        if (idx < 0 || idx >= sorted.lastIndex) return sorted
        val a = sorted[idx]
        val b = sorted[idx + 1]
        val mergedText = listOf(a.text.trim(), b.text.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        val merged = SubtitleSegment(
            id = a.id,
            startMs = a.startMs,
            endMs = maxOf(a.endMs, b.endMs),
            text = mergedText,
            words = buildWordsForText(mergedText, a.startMs, maxOf(a.endMs, b.endMs))
        )
        return sorted.toMutableList().apply {
            removeAt(idx + 1)
            set(idx, merged)
        }
    }

    /**
     * Formats segments as standard SubRip (.srt) text.
     */
    fun toSrt(segments: List<SubtitleSegment>): String = buildString {
        segments.sortedBy { it.startMs }.forEachIndexed { i, seg ->
            append(i + 1).append('\n')
            append(formatSrtTime(seg.startMs))
                .append(" --> ")
                .append(formatSrtTime(seg.endMs))
                .append('\n')
            append(seg.text.trim()).append("\n\n")
        }
    }

    fun formatSrtTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return "%02d:%02d:%02d,%03d".format(hours, minutes, seconds, millis)
    }

    fun formatDisplayTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalSeconds = safe / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    fun formatTimestampPrecise(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val minutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1000L
        val tenths = (safe % 1000L) / 100L
        return "%02d:%02d.%d".format(minutes, seconds, tenths)
    }
}
