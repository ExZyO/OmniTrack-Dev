package com.omnitrack.app.data.reader.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderTtsSyncTest {

    @Test
    fun effectiveWordMsSubtractsLeadingTrimmedSilenceCorrectly() {
        assertEquals(20L, TtsTimelineMath.effectiveWordMs(timingOffsetMs = 520L, leadingTrimmedMs = 500L))
        assertEquals(0L, TtsTimelineMath.effectiveWordMs(timingOffsetMs = 100L, leadingTrimmedMs = 500L))
        assertEquals(1250L, TtsTimelineMath.effectiveWordMs(timingOffsetMs = 1250L, leadingTrimmedMs = 0L))
    }

    @Test
    fun timelineSnapshotWaitsForPreviousChunkAndSilenceBeforeAdvancing() {
        val sr = 24_000
        val e0 = QueuedTtsTimelineEntry(
            segIndex = 0,
            startFrame = 0L,
            endAudioFrame = 24_000L, // 1000ms
            endWithSilenceFrame = 30_000L, // +250ms silence
            sampleRate = sr,
            leadingTrimmedMs = 200L,
            wordTimings = listOf(
                TtsWordTiming(offsetMs = 250L, durationMs = 200L, text = "Hello"),  // effective 50ms -> 1200 frames
                TtsWordTiming(offsetMs = 900L, durationMs = 200L, text = "world")   // effective 700ms -> 16800 frames
            )
        )
        val e1 = QueuedTtsTimelineEntry(
            segIndex = 1,
            startFrame = 30_000L,
            endAudioFrame = 54_000L,
            endWithSilenceFrame = 60_000L,
            sampleRate = sr,
            leadingTrimmedMs = 0L,
            wordTimings = listOf(
                TtsWordTiming(offsetMs = 0L, durationMs = 200L, text = "Next")
            )
        )
        val entries = listOf(e0, e1)

        // At 17000 frames (~708ms): still seg 0, last word "world" active (NOT jumped to seg 1!)
        val s0End = TtsTimelineMath.resolveSnapshot(entries, 17_000L)
        assertNotNull(s0End)
        assertEquals(0, s0End!!.entry.segIndex)
        assertEquals(1, s0End.activeWordIndex)

        // During trailing silence (26000 frames): STILL seg 0!
        val s0Silence = TtsTimelineMath.resolveSnapshot(entries, 26_000L)
        assertEquals(0, s0Silence!!.entry.segIndex)
        assertEquals(1, s0Silence.activeWordIndex)

        // At 30000 frames: cleanly switches to seg 1 word 0
        val s1Start = TtsTimelineMath.resolveSnapshot(entries, 30_000L)
        assertEquals(1, s1Start!!.entry.segIndex)
        assertEquals(0, s1Start.activeWordIndex)
    }

    @Test
    fun interpolateAudibleFrameUsesTimestampAndClampsMonotonic() {
        // 100ms elapsed since timestamp at 24kHz => +2400 frames
        val interp = TtsTimelineMath.interpolateAudibleFrame(
            hasTimestamp = true,
            tsFramePosition = 10_000L,
            tsNanoTime = 1_000_000_000L,
            nowNanoTime = 1_100_000_000L,
            sampleRate = 24_000,
            fallbackHeadFrame = 18_000L, // HAL head leads speaker on Bluetooth!
            lastMonotonicFrame = 12_000L
        )
        assertEquals(12_400L, interp)

        // Never regresses backward
        val clamped = TtsTimelineMath.interpolateAudibleFrame(
            hasTimestamp = true,
            tsFramePosition = 10_000L,
            tsNanoTime = 1_000_000_000L,
            nowNanoTime = 1_010_000_000L,
            sampleRate = 24_000,
            fallbackHeadFrame = 18_000L,
            lastMonotonicFrame = 12_400L
        )
        assertEquals(12_400L, clamped)

        // Falls back to playbackHeadPosition when timestamp unavailable
        val fallback = TtsTimelineMath.interpolateAudibleFrame(
            hasTimestamp = false,
            tsFramePosition = 0L,
            tsNanoTime = 0L,
            nowNanoTime = 1_100_000_000L,
            sampleRate = 24_000,
            fallbackHeadFrame = 15_000L,
            lastMonotonicFrame = 12_400L
        )
        assertEquals(15_000L, fallback)
    }

    @Test
    fun interpolateAudibleFrameAccountsForSpeedAndFutureTimestamp() {
        // 100ms at 48kHz, speed 1.5 => 7200 source frames, not 4800.
        assertEquals(17_200L, TtsTimelineMath.interpolateAudibleFrame(
            hasTimestamp = true, tsFramePosition = 10_000L,
            tsNanoTime = 1_000_000_000L, nowNanoTime = 1_100_000_000L,
            sampleRate = 48_000, fallbackHeadFrame = 17_000L,
            lastMonotonicFrame = 0L, playbackSpeed = 1.5f
        ))
        // Timestamp presented 100ms in future => audible head is before it.
        assertEquals(5_200L, TtsTimelineMath.interpolateAudibleFrame(
            hasTimestamp = true, tsFramePosition = 10_000L,
            tsNanoTime = 1_100_000_000L, nowNanoTime = 1_000_000_000L,
            sampleRate = 48_000, fallbackHeadFrame = 5_000L,
            lastMonotonicFrame = 0L, playbackSpeed = 1f
        ))
    }

    @Test
    fun interpolateAudibleFrameStaleHalTimestampFallsBackToHead() {
        // Stamped frame is >2s away from playbackHeadPosition (stall-corrected
        // HAL timestamp after underrun/pause): trust the head position.
        assertEquals(200_000L, TtsTimelineMath.interpolateAudibleFrame(
            hasTimestamp = true, tsFramePosition = 10_000L,
            tsNanoTime = 1_000_000_000L, nowNanoTime = 1_100_000_000L,
            sampleRate = 48_000, fallbackHeadFrame = 200_000L,
            lastMonotonicFrame = 0L, playbackSpeed = 1f
        ))
    }

    @Test
    fun matchWordRangeRespectsBoundariesQuotesHyphensAndNeverRewinds() {
        // "in" must NOT match inside "think"
        val inMatch = ReaderTtsSegmenter.matchWordRangeInSegment("I think in silence.", "in", 0)
        assertEquals(8..9, inMatch)

        // "a" must NOT match inside "was"
        val aMatch = ReaderTtsSegmenter.matchWordRangeInSegment("It was a dark night.", "a", 0)
        assertEquals(7..7, aMatch)

        // Straight apostrophe matches curly apostrophe 1:1
        val apoMatch = ReaderTtsSegmenter.matchWordRangeInSegment("He don\u2019t know.", "don't", 0)
        assertEquals(3..7, apoMatch)

        // Hyphen acts as non-alphanumeric word boundary
        val hypMatch = ReaderTtsSegmenter.matchWordRangeInSegment("She is well-known here.", "well", 0)
        assertEquals(7..10, hypMatch)

        // Punctuation stripped from needle
        val punctMatch = ReaderTtsSegmenter.matchWordRangeInSegment("Wait, what?", "\"what?\"", 0)
        assertEquals(6..9, punctMatch)

        // Unmatched word after cursor must NEVER rewind to index 0!
        val noRewind = ReaderTtsSegmenter.matchWordRangeInSegment("Mister Smith met Mr. Jones.", "Mister", 10)
        assertNull(noRewind)
    }
}
