package com.captionai.app

import com.captionai.app.domain.SubtitleOps
import com.captionai.app.domain.model.CaptionPresetId
import com.captionai.app.domain.model.CaptionStyle
import com.captionai.app.domain.model.HighlightMode
import com.captionai.app.domain.model.LanguageOption
import com.captionai.app.domain.model.Project
import com.captionai.app.domain.model.ProjectStatus
import com.captionai.app.domain.model.SubtitleSegment
import com.captionai.app.domain.model.VideoInfo
import com.captionai.app.domain.model.WhisperModelCatalog
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAndProjectTest {

    @Test
    fun mergeTokensToWords_handlesSplitDevanagariUtf8Bytes() {
        // "नमस्ते दुनिया" where "नम" and "स्ते" are split mid-UTF8 across tokens
        val fullWord1 = "नमस्ते".toByteArray(Charsets.UTF_8)
        val fullWord2 = " दुनिया".toByteArray(Charsets.UTF_8)

        val splitIdx = 4 // cuts right inside a 3-byte Devanagari code point
        val rawTokens = listOf(
            SubtitleOps.RawToken(0L, 200L, fullWord1.copyOfRange(0, splitIdx)),
            SubtitleOps.RawToken(200L, 500L, fullWord1.copyOfRange(splitIdx, fullWord1.size)),
            SubtitleOps.RawToken(500L, 1000L, fullWord2)
        )

        val words = SubtitleOps.mergeTokensToWords(rawTokens, 0L, 1200L)
        assertEquals(2, words.size)
        assertEquals("नमस्ते", words[0].text)
        assertEquals("दुनिया", words[1].text)
        assertEquals(0L, words[0].startMs)
        assertEquals(500L, words[0].endMs)
        assertEquals(500L, words[1].startMs)
        assertEquals(1000L, words[1].endMs)
    }

    @Test
    fun mergeTokensToWords_handlesMixedHinglish() {
        val tokens = listOf(
            SubtitleOps.RawToken(100L, 400L, "आज".toByteArray(Charsets.UTF_8)),
            SubtitleOps.RawToken(400L, 700L, " AI".toByteArray(Charsets.UTF_8)),
            SubtitleOps.RawToken(700L, 1100L, " video".toByteArray(Charsets.UTF_8)),
            SubtitleOps.RawToken(1100L, 1500L, " बनाते".toByteArray(Charsets.UTF_8)),
            SubtitleOps.RawToken(1500L, 1800L, " हैं".toByteArray(Charsets.UTF_8))
        )
        val words = SubtitleOps.mergeTokensToWords(tokens, 0L, 2000L)
        assertEquals(listOf("आज", "AI", "video", "बनाते", "हैं"), words.map { it.text })
    }

    @Test
    fun splitAndMergeSegment_preservesOrderAndTiming() {
        val seg = SubtitleSegment(
            id = "s1",
            startMs = 0L,
            endMs = 4000L,
            text = "Hello world from CaptionAI",
            words = SubtitleOps.buildWordsForText("Hello world from CaptionAI", 0L, 4000L)
        )

        val split = SubtitleOps.splitSegment(listOf(seg), "s1")
        assertEquals(2, split.size)
        assertEquals("Hello world", split[0].text)
        assertEquals("from CaptionAI", split[1].text)
        assertEquals(0L, split[0].startMs)
        assertEquals(split[0].endMs, split[1].startMs)
        assertEquals(4000L, split[1].endMs)

        val merged = SubtitleOps.mergeWithNext(split, split[0].id)
        assertEquals(1, merged.size)
        assertEquals("Hello world from CaptionAI", merged[0].text)
        assertEquals(0L, merged[0].startMs)
        assertEquals(4000L, merged[0].endMs)
    }

    @Test
    fun addUpdateDeleteSegment_worksAccurately() {
        val (added, newId) = SubtitleOps.addSegment(emptyList(), 2500L, 10_000L, "First line")
        assertEquals(1, added.size)

        val textUpdated = SubtitleOps.updateSegmentText(added, newId, "Updated हिंदी line")
        assertEquals("Updated हिंदी line", textUpdated[0].text)
        assertEquals(3, textUpdated[0].words.size)

        val timingUpdated = SubtitleOps.updateSegmentTiming(textUpdated, newId, 1000L, 3500L, 10_000L)
        assertEquals(1000L, timingUpdated[0].startMs)
        assertEquals(3500L, timingUpdated[0].endMs)

        // Ensure out-of-bounds end is clamped
        val clamped = SubtitleOps.updateSegmentTiming(timingUpdated, newId, 9900L, 15_000L, 10_000L)
        assertEquals(10_000L, clamped[0].endMs)

        val deleted = SubtitleOps.deleteSegment(clamped, newId)
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun activeSegmentAndWordIndex_matchesPlaybackTime() {
        val seg = SubtitleSegment(
            id = "s1",
            startMs = 1000L,
            endMs = 4000L,
            text = "one two three",
            words = SubtitleOps.buildWordsForText("one two three", 1000L, 4000L)
        )
        assertNull(SubtitleOps.activeSegmentAt(listOf(seg), 500L))
        assertNotNull(SubtitleOps.activeSegmentAt(listOf(seg), 2000L))
        assertEquals(0, SubtitleOps.activeWordIndex(seg, 1100L))
        assertEquals(1, SubtitleOps.activeWordIndex(seg, 2200L))
        assertEquals(2, SubtitleOps.activeWordIndex(seg, 3800L))
    }

    @Test
    fun srtFormatter_producesValidSubRipOutput() {
        val segments = listOf(
            SubtitleSegment(id = "1", startMs = 1_250L, endMs = 3_750L, text = "नमस्ते दोस्तों"),
            SubtitleSegment(id = "2", startMs = 4_000L, endMs = 6_500L, text = "Welcome to CaptionAI")
        )
        val srt = SubtitleOps.toSrt(segments)
        assertTrue(srt.contains("1\n00:00:01,250 --> 00:00:03,750\nनमस्ते दोस्तों"))
        assertTrue(srt.contains("2\n00:00:04,000 --> 00:00:06,500\nWelcome to CaptionAI"))
    }

    @Test
    fun allFivePresets_haveDistinctExpectedConfigurations() {
        val presets = CaptionPresetId.entries.map { CaptionStyle.forPreset(it) }
        assertEquals(5, presets.size)

        val viral = CaptionStyle.forPreset(CaptionPresetId.VIRAL)
        assertEquals(HighlightMode.ACTIVE_WORD_POP, viral.highlightMode)
        assertTrue(viral.isBold)

        val karaoke = CaptionStyle.forPreset(CaptionPresetId.KARAOKE)
        assertEquals(HighlightMode.KARAOKE_FILL, karaoke.highlightMode)

        val classic = CaptionStyle.forPreset(CaptionPresetId.CLASSIC)
        assertTrue(classic.outlineWidth > 0f)
        assertEquals(HighlightMode.NONE, classic.highlightMode)

        val cinematic = CaptionStyle.forPreset(CaptionPresetId.CINEMATIC)
        assertTrue(cinematic.isItalic)

        val minimal = CaptionStyle.forPreset(CaptionPresetId.MINIMAL)
        assertTrue(minimal.fontSizeSp < viral.fontSizeSp)
    }

    @Test
    fun projectJsonRoundTrip_preservesHindiAndStyleForCrashRecovery() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val original = Project(
            id = "proj-1",
            title = "Hindi Tech Reel",
            video = VideoInfo(
                uriString = "content://media/video/123",
                displayName = "reel.mp4",
                durationMs = 15_000L,
                width = 1080,
                height = 1920,
                rotationDegrees = 0,
                fileSizeBytes = 12_345_678L
            ),
            languageOption = LanguageOption.HINGLISH,
            detectedLanguage = "hi",
            segments = listOf(
                SubtitleSegment(
                    id = "seg-1",
                    startMs = 0L,
                    endMs = 2500L,
                    text = "नमस्ते दोस्तों, आज हम AI सीखेंगे",
                    words = SubtitleOps.buildWordsForText("नमस्ते दोस्तों, आज हम AI सीखेंगे", 0L, 2500L)
                )
            ),
            style = CaptionStyle.forPreset(CaptionPresetId.KARAOKE),
            status = ProjectStatus.READY
        )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<Project>(encoded)
        assertEquals(original, decoded)
        assertEquals("hi", decoded.detectedLanguage)
        assertEquals(CaptionPresetId.KARAOKE, decoded.style.presetId)
    }

    @Test
    fun whisperModelCatalog_containsOnlyMultilingualModels() {
        assertTrue(WhisperModelCatalog.models.isNotEmpty())
        WhisperModelCatalog.models.forEach { model ->
            assertTrue("Model ${model.fileName} must not be English-only .en", !model.fileName.contains(".en"))
            assertTrue(model.sizeBytes > 10_000_000L)
            assertTrue(model.downloadUrl.startsWith("https://"))
        }
        val defaultModel = WhisperModelCatalog.findById(WhisperModelCatalog.DEFAULT_MODEL_ID)
        assertEquals("small-q5_1", defaultModel.id)
    }

    @Test
    fun biquadLowPassFilter_attenuatesHighFrequencyAliasingEnergy() {
        val sr = 48_000
        val filterLow = com.captionai.app.engine.media.AudioExtractor.BiquadLowPassFilter(sr, 7_000.0)
        val filterHigh = com.captionai.app.engine.media.AudioExtractor.BiquadLowPassFilter(sr, 7_000.0)

        var lowPower = 0.0
        var highPower = 0.0
        val n = 2_000
        for (i in 0 until n) {
            val lowSample = kotlin.math.sin(2.0 * kotlin.math.PI * 1_000.0 * i / sr).toFloat()
            val highSample = kotlin.math.sin(2.0 * kotlin.math.PI * 18_000.0 * i / sr).toFloat()
            val yLow = filterLow.process(lowSample)
            val yHigh = filterHigh.process(highSample)
            if (i >= 400) {
                lowPower += yLow * yLow
                highPower += yHigh * yHigh
            }
        }
        assertTrue("1 kHz vocal tone should pass mostly intact", lowPower > highPower * 50.0)
    }

    @Test
    fun normalizeChunkInPlace_boostsQuietVocalsWithoutClippingAndSkipsSilence() {
        val quiet = FloatArray(1000) { i -> 0.02f * kotlin.math.sin(i * 0.1).toFloat() }
        val before = com.captionai.app.engine.media.AudioExtractor.computeAudioStats(quiet)
        com.captionai.app.engine.media.AudioExtractor.normalizeChunkInPlace(quiet, before)
        val after = com.captionai.app.engine.media.AudioExtractor.computeAudioStats(quiet)
        assertTrue("Quiet vocal chunk should be boosted", after.rms > before.rms * 3.0f)
        assertTrue("Normalized audio must never clip", after.peak <= 1.0f)

        val silence = FloatArray(1000) { 0.0005f }
        com.captionai.app.engine.media.AudioExtractor.normalizeChunkInPlace(silence)
        assertEquals(0.0005f, silence[0], 0.00001f)
    }

    @Test
    fun cleanTranscriptLine_stripsBlankPlaceholdersAndKeepsLyrics() {
        assertEquals("", com.captionai.app.engine.whisper.TranscriptionEngine.cleanTranscriptLine("[BLANK_AUDIO]"))
        assertEquals("", com.captionai.app.engine.whisper.TranscriptionEngine.cleanTranscriptLine("♪♪"))
        assertEquals(
            "तेरा मेरा रिश्ता पुराना",
            com.captionai.app.engine.whisper.TranscriptionEngine.cleanTranscriptLine("तेरा मेरा रिश्ता पुराना [BLANK_AUDIO]")
        )
    }
}
