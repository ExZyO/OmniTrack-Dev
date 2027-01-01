package com.omnitrack.app.data.reader.tts

import java.nio.file.Files
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FishApiIntegrationTest {

    @OptIn(ExperimentalSerializationApi::class)
    private val wireJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun fakeOggBytes(payload: String = "opus-stream"): ByteArray =
        byteArrayOf(0x4F, 0x67, 0x67, 0x53) + payload.toByteArray(Charsets.UTF_8)

    private fun fakeMp3Bytes(payload: String = "mp3-frames"): ByteArray =
        byteArrayOf(0x49, 0x44, 0x33, 0x04) + payload.toByteArray(Charsets.UTF_8)

    private fun sampleParams(
        model: FishApiModelOption = FishApiModelOption.S3_PRO_FREE,
        refId: String = "6436c3cc61bb42b893b851b724e18a1e",
        format: String = "opus",
        opusBitrate: Int = 32000,
        temperature: Float = 0.7f,
        topP: Float = 0.7f,
        chunkLength: Int = 300,
        latency: String = "balanced",
        normalize: Boolean = true,
        language: String = ""
    ) = FishRequestParams(
        model = model,
        referenceId = refId,
        format = format,
        opusBitrate = opusBitrate,
        mp3Bitrate = 128,
        temperature = temperature,
        topP = topP,
        chunkLength = chunkLength,
        normalize = normalize,
        language = language,
        latency = latency,
        maxNewTokens = 1024,
        repetitionPenalty = 1.2f,
        minChunkLength = 50,
        conditionOnPreviousChunks = true,
        earlyStopThreshold = 1.0f
    )

    @Test
    fun s3OmitsManagedTuningFieldsWhileS2SendsThemAndFreeOmitsLatency() {
        val freeReq = FishApiProtocol.buildTtsRequest(
            "Hello world.",
            sampleParams(model = FishApiModelOption.S3_PRO_FREE, temperature = 0.9f, topP = 0.9f, chunkLength = 200, latency = "low")
        )
        val freeJson = wireJson.encodeToString(freeReq)
        assertFalse(freeJson.contains("\"temperature\""))
        assertFalse(freeJson.contains("\"top_p\""))
        assertFalse(freeJson.contains("\"chunk_length\""))
        assertFalse(freeJson.contains("\"latency\""))

        val s3PaidReq = FishApiProtocol.buildTtsRequest(
            "Hello world.",
            sampleParams(model = FishApiModelOption.S3_PRO, temperature = 0.9f, topP = 0.9f, chunkLength = 200, latency = "normal")
        )
        val s3PaidJson = wireJson.encodeToString(s3PaidReq)
        assertFalse(s3PaidJson.contains("\"temperature\""))
        assertFalse(s3PaidJson.contains("\"top_p\""))
        assertFalse(s3PaidJson.contains("\"chunk_length\""))
        assertTrue(s3PaidJson.contains("\"latency\":\"normal\""))

        val s2Req = FishApiProtocol.buildTtsRequest(
            "Hello world.",
            sampleParams(model = FishApiModelOption.S2_PRO, temperature = 0.8f, topP = 0.85f, chunkLength = 250, latency = "low")
        )
        val s2Json = wireJson.encodeToString(s2Req)
        assertTrue(s2Json.contains("\"temperature\""))
        assertTrue(s2Json.contains("\"top_p\""))
        assertTrue(s2Json.contains("\"chunk_length\":250"))
        assertTrue(s2Json.contains("\"latency\":\"low\""))
    }

    @Test
    fun protocolValidatesModelsApi26OpusFallbackVoiceStatesAndContainers() {
        assertEquals(FishApiModelOption.S3_PRO_FREE, FishApiModelOption.DEFAULT)
        for (badModel in listOf("", "s1", "s2.1-pro-free", "unknown-model")) {
            try {
                FishApiProtocol.requireAllowedModel(badModel)
                fail("Expected rejection for model '$badModel'")
            } catch (_: FishApiException) {
                // expected
            }
        }

        // API 26-28 forces MP3; API 29+ allows Opus
        assertFalse(FishApiProtocol.isOpusSupported(26))
        assertFalse(FishApiProtocol.isOpusSupported(28))
        assertTrue(FishApiProtocol.isOpusSupported(29))
        assertEquals("mp3", FishApiProtocol.resolveEffectiveFormat("opus", sdkInt = 28))
        assertEquals("opus", FishApiProtocol.resolveEffectiveFormat("opus", sdkInt = 29))
        assertEquals("mp3", FishApiProtocol.resolveEffectiveFormat("mp3", sdkInt = 34))

        // Non-trained workspace voices must not be selectable; manual IDs and trained voices are
        assertTrue(FishApiProtocol.isVoiceSelectable(FishApiVoiceRecord("id1", "Ready", state = "trained", isManual = false)))
        assertFalse(FishApiProtocol.isVoiceSelectable(FishApiVoiceRecord("id2", "Pending", state = "training", isManual = false)))
        assertFalse(FishApiProtocol.isVoiceSelectable(FishApiVoiceRecord("id3", "Broken", state = "failed", isManual = false)))
        assertFalse(FishApiProtocol.isVoiceSelectable(FishApiVoiceRecord("id4", "New", state = "created", isManual = false)))
        assertTrue(FishApiProtocol.isVoiceSelectable(FishApiVoiceRecord("id5", "Public", state = "manual", isManual = true)))

        assertTrue(FishApiProtocol.isValidContainer(fakeOggBytes(), "opus"))
        assertFalse(FishApiProtocol.isValidContainer(fakeMp3Bytes(), "opus"))
        assertTrue(FishApiProtocol.isValidContainer(fakeMp3Bytes(), "mp3"))
        assertEquals(1000L, FishApiProtocol.computePcmDurationMs(48_000, 48_000, 1))
    }

    @Test
    fun errorMappingUsesStatusAndReasonNeverMessage() {
        assertTrue(FishApiProtocol.mapHttpError(401, null).contains("API key", ignoreCase = true))
        val err402 = FishApiProtocol.mapHttpError(402, "insufficient_balance")
        assertTrue(err402.contains("credit", ignoreCase = true))
        assertTrue(err402.contains("insufficient_balance"))
        assertTrue(FishApiProtocol.mapHttpError(429, null).contains("rate limit", ignoreCase = true))
        assertTrue(FishApiProtocol.mapHttpError(503, null).contains("503"))
    }

    @Test
    fun cacheKeySeparatesModalVsFishAndNormalizesS3ManagedTuning() {
        val texts = listOf("The river was frozen.")
        val fishS2 = TtsFishApiDiskCache.buildChunkCacheKey(sampleParams(model = FishApiModelOption.S2_PRO), texts)
        val modalKey = TtsModalDiskCache.buildWindowCacheKey(
            ttsUrl = "https://api.fish.audio",
            voice = "6436c3cc61bb42b893b851b724e18a1e",
            bitrateKbps = 32,
            temperature = 0.7f,
            topP = 0.7f,
            maxNewTokens = 1024,
            chunkTexts = texts
        )
        assertNotEquals(modalKey, fishS2)

        // S2 invalidates on temperature/top_p/chunk_length
        assertNotEquals(fishS2, TtsFishApiDiskCache.buildChunkCacheKey(sampleParams(model = FishApiModelOption.S2_PRO, temperature = 0.9f), texts))
        assertNotEquals(fishS2, TtsFishApiDiskCache.buildChunkCacheKey(sampleParams(model = FishApiModelOption.S2_PRO, chunkLength = 200), texts))

        // S3 ignores temperature/top_p/chunk_length in cache key so slider noise never causes regeneration
        val s3A = TtsFishApiDiskCache.buildChunkCacheKey(
            sampleParams(model = FishApiModelOption.S3_PRO, temperature = 0.2f, topP = 0.3f, chunkLength = 150),
            texts
        )
        val s3B = TtsFishApiDiskCache.buildChunkCacheKey(
            sampleParams(model = FishApiModelOption.S3_PRO, temperature = 0.95f, topP = 0.95f, chunkLength = 300),
            texts
        )
        assertEquals(s3A, s3B)

        // S3 paid STILL invalidates on latency, while s3-pro-free normalizes latency
        assertNotEquals(
            s3A,
            TtsFishApiDiskCache.buildChunkCacheKey(sampleParams(model = FishApiModelOption.S3_PRO, latency = "low"), texts)
        )
        val s3FreeLow = TtsFishApiDiskCache.buildChunkCacheKey(sampleParams(model = FishApiModelOption.S3_PRO_FREE, latency = "low"), texts)
        val s3FreeNorm = TtsFishApiDiskCache.buildChunkCacheKey(sampleParams(model = FishApiModelOption.S3_PRO_FREE, latency = "normal"), texts)
        assertEquals(s3FreeLow, s3FreeNorm)
    }

    @Test
    fun initialPrefetchRangeAndDiskCacheCoverFullLookaheadConfirmationRule() {
        assertEquals(0..4, FishApiChunkPlanner.initialPrefetchRange(startPlanIdx = 0, totalChunks = 12, lookaheadChunks = 4))
        assertEquals(2..4, FishApiChunkPlanner.initialPrefetchRange(startPlanIdx = 2, totalChunks = 5, lookaheadChunks = 4))
        assertEquals(0..0, FishApiChunkPlanner.initialPrefetchRange(startPlanIdx = 0, totalChunks = 1, lookaheadChunks = 4))

        val dir = Files.createTempDirectory("fish_api_cache_range_test").toFile()
        try {
            val cache = TtsFishApiDiskCache(dir, maxBytes = 10_000L)
            val params = sampleParams()
            val keys = (0..4).map { i ->
                TtsFishApiDiskCache.buildChunkCacheKey(params, listOf("Chunk $i."))
            }

            // Cache only chunk 0 -> full range 0..4 is NOT cached (confirmation MUST trigger)
            cache.put(keys[0], FishCachedChunk("opus", 2000L, fakeOggBytes("0")))
            val rangeAllCachedPartial = keys.all { cache.peekMeta(it, "opus") != null }
            assertFalse(rangeAllCachedPartial)

            // Cache remaining 1..4 -> full range 0..4 IS cached (instant start allowed)
            for (i in 1..4) {
                cache.put(keys[i], FishCachedChunk("opus", 2000L, fakeOggBytes("$i")))
            }
            assertTrue(keys.all { cache.peekMeta(it, "opus") != null })
            assertArrayEquals(fakeOggBytes("2"), cache.get(keys[2], "opus")!!.audioBytes)
            assertFalse(dir.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun voiceManagementValidators() {
        assertEquals("private", FishApiProtocol.normalizeVisibility(null))
        assertEquals("private", FishApiProtocol.normalizeVisibility("bogus"))
        assertEquals("unlist", FishApiProtocol.normalizeVisibility(" UNLIST "))
        assertEquals("public", FishApiProtocol.normalizeVisibility("public"))
        assertTrue(FishApiProtocol.validateVoiceTitle("  ") != null)
        assertTrue(FishApiProtocol.validateVoiceTitle("x".repeat(101)) != null)
        assertEquals(null, FishApiProtocol.validateVoiceTitle("Messmer"))
        assertEquals(listOf("narrator", "Fantasy"), FishApiProtocol.parseVoiceTags(" narrator, Fantasy, narrator,, "))
        assertEquals(10, FishApiProtocol.parseVoiceTags((1..15).joinToString(",") { "t$it" }).size)
    }

    @Test
    fun segmentOffsetsSnapToActualPauseOnsetNotCharProportion() {
        val sr = 48_000
        // 4s chunk, equal char weights => proportional boundary at 2s, but actual
        // speech: seg1 ends 1.2s, pause until 1.8s, seg2 onset 1.8s.
        val samples = ShortArray(sr * 4) { i ->
            val t = i.toFloat() / sr
            if (t < 1.2f || t >= 1.8f) 8_000 else 0
        }
        val offsets = FishApiProtocol.detectSegmentStartOffsets(samples, sr, 1, listOf(100, 100))
        assertEquals(2, offsets.size)
        assertEquals(0L, offsets[0])
        // Onset within one 20ms window of 1.8s, well before proportional 2.0s.
        assertTrue(kotlin.math.abs(offsets[1] - (sr * 18L / 10L)) <= sr / 50L)
        val base = QueuedTtsTimelineEntry(10, 1_000L, 1_000L + sr * 4L, 1_000L + sr * 4L, sr, 0L, emptyList())
        val entries = FishApiProtocol.buildSegmentTimelineEntries(base, listOf(10, 11), listOf(100, 100), offsets)
        assertEquals(1_000L + offsets[1], entries[1].startFrame)
        assertEquals(entries[1].startFrame, entries[0].endAudioFrame)
    }

    @Test
    fun segmentOffsetsTinyPcmFallsBackWithoutCrash() {
        // Fewer frames than segments: empty offsets => proportional fallback.
        val offsets = FishApiProtocol.detectSegmentStartOffsets(
            ShortArray(2) { 8_000 }, 48_000, 1, listOf(10, 10, 10)
        )
        assertTrue(offsets.isEmpty())
        val base = QueuedTtsTimelineEntry(1, 0L, 2L, 2L, 48_000, 0L, emptyList())
        val entries = FishApiProtocol.buildSegmentTimelineEntries(base, listOf(1, 2, 3), listOf(10, 10, 10), offsets)
        assertEquals(3, entries.size)
    }

    @Test
    fun segmentOffsetsThreeSegmentsEarlyPauseDoesNotCollapseMiddle() {
        val sr = 48_000
        // 9s, 3 equal segments. Speech 0-1s, dramatic pause 1-3.5s, then speech.
        // Segment 1 onset snaps to ~3.5s; segment 2 must re-anchor from the
        // remaining audio (~6.25s), not collapse to one frame after segment 1.
        val samples = ShortArray(sr * 9) { i ->
            val t = i.toFloat() / sr
            if (t < 1.0f || t >= 3.5f) 8_000 else 0
        }
        val offsets = FishApiProtocol.detectSegmentStartOffsets(samples, sr, 1, listOf(100, 100, 100))
        assertEquals(3, offsets.size)
        assertEquals(0L, offsets[0])
        assertTrue(kotlin.math.abs(offsets[1] - (sr * 35L / 10L)) <= sr / 50L)
        assertTrue("middle segment collapsed: $offsets", offsets[2] - offsets[1] > sr.toLong())
        assertTrue(offsets[2] < sr * 9L)
    }

    @Test
    fun segmentOffsetsHandlesPauseSpanningBoundaryAndIgnoresTrailingSilence() {
        val sr = 48_000
        // 4s, equal weights => expected 2.0s, radius 0.9s => searchStart=1.1s, searchEnd=2.9s.
        // Real 160ms pause starts at 1.02s (before searchStart) and ends at 1.18s (inside window);
        // trailing silence 2.6s..4.0s must not be mistaken for a speech onset.
        val samples = ShortArray(sr * 4) { i ->
            val t = i.toFloat() / sr
            when {
                t < 1.02f -> 8_000
                t < 1.18f -> 0
                t < 2.60f -> 8_000
                else -> 0
            }
        }
        val offsets = FishApiProtocol.detectSegmentStartOffsets(samples, sr, 1, listOf(100, 100))
        assertEquals(2, offsets.size)
        assertTrue(kotlin.math.abs(offsets[1] - (sr * 118L / 100L)) <= sr / 50L)
    }

    @Test
    fun seekSliceStartsAtTargetSentenceInsideMergedChunk() {
        val sr = 48_000
        // 6s chunk, 3 sentences, onsets at 0s/2s/4s. Seeking to sentence 3
        // must slice near 4s (minus 80ms backoff), never replay from 0.
        val slice = FishApiProtocol.resolveSegmentSliceFrame(
            segmentStartOffsets = listOf(0L, sr * 2L, sr * 4L),
            segmentCharWeights = listOf(100, 100, 100),
            totalFrames = sr * 6L,
            targetPosition = 2,
            sampleRate = sr
        )
        assertEquals(sr * 4L - sr * 80L / 1000L, slice)
        // First sentence: no slice. Missing offsets: proportional fallback.
        assertEquals(
            0L,
            FishApiProtocol.resolveSegmentSliceFrame(
                listOf(0L, sr * 2L), listOf(100, 100), sr * 4L, 0, sr
            )
        )
        val proportional = FishApiProtocol.resolveSegmentSliceFrame(
            emptyList(), listOf(100, 100), sr * 4L, 1, sr
        )
        assertEquals(sr * 2L - sr * 80L / 1000L, proportional)
        // Short final sentence (<250ms): preserves at least 250ms tail without crossing prevOnset.
        val tailSlice = FishApiProtocol.resolveSegmentSliceFrame(
            segmentStartOffsets = listOf(0L, sr * 4L - sr / 10L),
            segmentCharWeights = listOf(300, 10),
            totalFrames = sr * 4L,
            targetPosition = 1,
            sampleRate = sr
        )
        assertEquals(sr * 4L - sr / 4L, tailSlice)
        // Ultra-short chunk never throws or exceeds totalFrames - 1.
        val tinySlice = FishApiProtocol.resolveSegmentSliceFrame(
            emptyList(), listOf(10, 10), 2L, 1, sr
        )
        assertEquals(1L, tinySlice)
    }
}
