package com.omnitrack.app.data.reader.tts

import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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

        assertFalse(FishApiProtocol.isOpusSupported(26))
        assertFalse(FishApiProtocol.isOpusSupported(28))
        assertTrue(FishApiProtocol.isOpusSupported(29))
        assertEquals("mp3", FishApiProtocol.resolveEffectiveFormat("opus", sdkInt = 28))
        assertEquals("opus", FishApiProtocol.resolveEffectiveFormat("opus", sdkInt = 29))
        assertEquals("mp3", FishApiProtocol.resolveEffectiveFormat("mp3", sdkInt = 34))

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

        assertNotEquals(fishS2, TtsFishApiDiskCache.buildChunkCacheKey(sampleParams(model = FishApiModelOption.S2_PRO, temperature = 0.9f), texts))
        assertNotEquals(fishS2, TtsFishApiDiskCache.buildChunkCacheKey(sampleParams(model = FishApiModelOption.S2_PRO, chunkLength = 200), texts))

        val s3A = TtsFishApiDiskCache.buildChunkCacheKey(
            sampleParams(model = FishApiModelOption.S3_PRO, temperature = 0.2f, topP = 0.3f, chunkLength = 150),
            texts
        )
        val s3B = TtsFishApiDiskCache.buildChunkCacheKey(
            sampleParams(model = FishApiModelOption.S3_PRO, temperature = 0.95f, topP = 0.95f, chunkLength = 300),
            texts
        )
        assertEquals(s3A, s3B)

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
            cache.put(keys[0], FishCachedChunk("opus", 2000L, fakeOggBytes("0")))
            assertFalse(keys.all { cache.peekMeta(it, "opus") != null })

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
        val samples = ShortArray(sr * 4) { i ->
            val t = i.toFloat() / sr
            if (t < 1.2f || t >= 1.8f) 8_000 else 0
        }
        val offsets = FishApiProtocol.detectSegmentStartOffsets(samples, sr, 1, listOf(100, 100))
        assertEquals(2, offsets.size)
        assertEquals(0L, offsets[0])
        assertTrue(kotlin.math.abs(offsets[1] - (sr * 18L / 10L)) <= sr / 50L)
        val base = QueuedTtsTimelineEntry(10, 1_000L, 1_000L + sr * 4L, 1_000L + sr * 4L, sr, 0L, emptyList())
        val entries = FishApiProtocol.buildSegmentTimelineEntries(base, listOf(10, 11), listOf(100, 100), offsets)
        assertEquals(1_000L + offsets[1], entries[1].startFrame)
        assertEquals(entries[1].startFrame, entries[0].endAudioFrame)
    }

    @Test
    fun segmentOffsetsTinyPcmFallsBackWithoutCrash() {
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
        val slice = FishApiProtocol.resolveSegmentSliceFrame(
            segmentStartOffsets = listOf(0L, sr * 2L, sr * 4L),
            segmentCharWeights = listOf(100, 100, 100),
            totalFrames = sr * 6L,
            targetPosition = 2,
            sampleRate = sr
        )
        assertEquals(sr * 4L - sr * 80L / 1000L, slice)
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
        val tailSlice = FishApiProtocol.resolveSegmentSliceFrame(
            segmentStartOffsets = listOf(0L, sr * 4L - sr / 10L),
            segmentCharWeights = listOf(300, 10),
            totalFrames = sr * 4L,
            targetPosition = 1,
            sampleRate = sr
        )
        assertEquals(sr * 4L - sr / 4L, tailSlice)
        val tinySlice = FishApiProtocol.resolveSegmentSliceFrame(
            emptyList(), listOf(10, 10), 2L, 1, sr
        )
        assertEquals(1L, tinySlice)
    }

    @Test
    fun headerParsingHandlesPresentAbsentMalformedAnd429ErrorCode() {
        val present = FishApiClient.parseRateLimitHeaders("5", "2", "concurrency_exceeded", "7")
        assertEquals(5, present.limit)
        assertEquals(2, present.current)
        assertEquals("concurrency_exceeded", present.errorCode)
        assertEquals(7_000L, present.retryAfterMs)

        val absent = FishApiClient.parseRateLimitHeaders(null, null, null, null)
        assertNull(absent.limit)
        assertNull(absent.current)
        assertNull(absent.errorCode)
        assertNull(absent.retryAfterMs)

        val malformed = FishApiClient.parseRateLimitHeaders("abc", "-3", "  ", "-5")
        assertNull(malformed.limit)
        assertNull(malformed.current)
        assertNull(malformed.errorCode)
        assertNull(malformed.retryAfterMs)

        val zeroLimit = FishApiClient.parseRateLimitHeaders("0", "0", null, "120")
        assertNull(zeroLimit.limit)
        assertEquals(0, zeroLimit.current)
        assertEquals(60_000L, zeroLimit.retryAfterMs) // clamped to 60s max

        val ex = FishApiException(
            userMessage = FishApiProtocol.mapHttpError(429, "concurrency_exceeded"),
            httpCode = 429,
            reason = "concurrency_exceeded",
            errorCode = "concurrency_exceeded",
            retryAfterMs = 5_000L
        )
        assertEquals(429, ex.httpCode)
        assertEquals("concurrency_exceeded", ex.errorCode)
        assertEquals(5_000L, ex.retryAfterMs)
    }

    @Test
    fun adaptiveGateCapsFromHeaderDropsOn429StepsUpAfter6CleanAndOrdersPriority() = runBlocking {
        val clock = AtomicLong(10_000L)
        val gate = FishAdaptiveConcurrencyGate(
            initialLimit = 3,
            hardCap = 4,
            stepUpCleanTarget = 6,
            clockMs = { clock.get() },
            delayFn = { ms -> clock.addAndGet(ms) },
            jitterFraction = { 0.0 }
        )
        assertEquals(3, gate.currentConcurrencyLimit())

        // Header says 5 -> cap = min(4, 5-1) = 4
        gate.recordSuccess(rateLimitLimit = 5, rateLimitCurrent = 1)
        assertEquals(4, gate.maxConcurrencyCap())
        assertEquals(4, gate.currentConcurrencyLimit())

        // Header says 20 -> still hard-capped at 4
        gate.recordSuccess(rateLimitLimit = 20, rateLimitCurrent = 1)
        assertEquals(4, gate.maxConcurrencyCap())

        // Header says 3 -> cap = min(4, 3-1) = 2
        gate.recordSuccess(rateLimitLimit = 3, rateLimitCurrent = 1)
        assertEquals(2, gate.maxConcurrencyCap())
        assertEquals(2, gate.currentConcurrencyLimit())

        // Restore header limit = 5 -> cap = 4
        gate.recordSuccess(rateLimitLimit = 5, rateLimitCurrent = 1)
        assertEquals(4, gate.currentConcurrencyLimit())

        // 429 drops concurrency 4 -> 3 with 5s cooldown, then 3 -> 2 with 15s cooldown
        val c1 = gate.recordRateLimit429("concurrency_exceeded", null)
        assertEquals(5_000L, c1)
        assertEquals(3, gate.currentConcurrencyLimit())
        assertEquals(5_000L, gate.remainingCooldownMs())

        clock.addAndGet(5_000L)
        val c2 = gate.recordRateLimit429("concurrency_exceeded", null)
        assertEquals(15_000L, c2)
        assertEquals(2, gate.currentConcurrencyLimit())

        // 5 clean completions stay at 2; 6th clean completion steps up 2 -> 3
        clock.addAndGet(15_000L)
        repeat(5) { gate.recordSuccess(5, 1) }
        assertEquals(2, gate.currentConcurrencyLimit())
        gate.recordSuccess(5, 1)
        assertEquals(3, gate.currentConcurrencyLimit())

        // 6 more clean completions step up 3 -> 4
        repeat(6) { gate.recordSuccess(5, 1) }
        assertEquals(4, gate.currentConcurrencyLimit())

        // Priority ordering: hold the single slot, queue PREGEN, LIVE_LOOKAHEAD, LIVE_PLAYHEAD
        val prioGate = FishAdaptiveConcurrencyGate(
            initialLimit = 1,
            hardCap = 1,
            clockMs = { clock.get() },
            delayFn = { ms -> clock.addAndGet(ms) },
            jitterFraction = { 0.0 }
        )
        val holderEntered = CompletableDeferred<Unit>()
        val releaseHolder = CompletableDeferred<Unit>()
        val order = CopyOnWriteArrayList<String>()

        val holderJob = launch(Dispatchers.Default) {
            prioGate.withPermit(FishFetchPriority.LIVE_PLAYHEAD) {
                holderEntered.complete(Unit)
                releaseHolder.await()
            }
        }
        holderEntered.await()

        val pregenJob = launch(Dispatchers.Default) {
            prioGate.withPermit(FishFetchPriority.PREGEN) { order.add("PREGEN") }
        }
        delay(25L)
        val lookaheadJob = launch(Dispatchers.Default) {
            prioGate.withPermit(FishFetchPriority.LIVE_LOOKAHEAD) { order.add("LIVE_LOOKAHEAD") }
        }
        delay(25L)
        val playheadJob = launch(Dispatchers.Default) {
            prioGate.withPermit(FishFetchPriority.LIVE_PLAYHEAD) { order.add("LIVE_PLAYHEAD") }
        }
        delay(25L)

        releaseHolder.complete(Unit)
        holderJob.join()
        playheadJob.join()
        lookaheadJob.join()
        pregenJob.join()

        assertEquals(listOf("LIVE_PLAYHEAD", "LIVE_LOOKAHEAD", "PREGEN"), order)
    }

    @Test
    fun singleFlightDeduplicatesConcurrentCallersAndSurvivesSingleWaiterCancel() = runBlocking {
        val fetcherScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val sf = SharedSingleFlightMap<String, String>(fetcherScope, Dispatchers.Default)
            val networkCalls = AtomicInteger(0)
            val entered = CompletableDeferred<Unit>()
            val releaseWork = CompletableDeferred<Unit>()
            val sharedCancelled = AtomicBoolean(false)

            val callerA = async(Dispatchers.Default) {
                sf.awaitOrStart("chunk_k1") {
                    networkCalls.incrementAndGet()
                    entered.complete(Unit)
                    try {
                        releaseWork.await()
                        "audio_ok"
                    } catch (ce: CancellationException) {
                        sharedCancelled.set(true)
                        throw ce
                    }
                }
            }
            entered.await()

            val callerB = async(Dispatchers.Default) {
                sf.awaitOrStart("chunk_k1") {
                    networkCalls.incrementAndGet()
                    "duplicate_must_not_run"
                }
            }
            delay(25L)

            // Cancelling callerA must NOT cancel the shared fetch while callerB is still awaiting it
            callerA.cancel()
            delay(25L)
            assertFalse("Shared fetch must stay alive for callerB", sharedCancelled.get())

            releaseWork.complete(Unit)
            assertEquals("audio_ok", callerB.await())
            assertEquals(1, networkCalls.get())
            assertEquals(0, sf.activeCount())

            // Solo waiter cancelling DOES cancel the shared fetch cleanly
            val soloEntered = CompletableDeferred<Unit>()
            val soloCancelled = CompletableDeferred<Unit>()
            val soloCaller = launch(Dispatchers.Default) {
                sf.awaitOrStart("chunk_solo") {
                    soloEntered.complete(Unit)
                    try {
                        CompletableDeferred<Unit>().await()
                        "never"
                    } catch (ce: CancellationException) {
                        soloCancelled.complete(Unit)
                        throw ce
                    }
                }
            }
            soloEntered.await()
            soloCaller.cancel()
            soloCancelled.await()
            assertEquals(0, sf.activeCount())
        } finally {
            fetcherScope.cancel()
        }
    }
}
