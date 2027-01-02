package com.omnitrack.app.data.reader.tts

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 1 golden cache-key & payload parity tests.
 * The exact golden vectors below are mirrored in `vm-tts-worker/tests/test_worker.py`
 * to prove byte-for-byte cache-key identity between Android and the Oracle VM worker.
 */
class VmTtsCacheKeyAndPayloadParityTest {

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Test
    fun fishGoldenCacheKeyVector_matchesDeterministicSha256() {
        val params = FishRequestParams(
            model = FishApiModelOption.S3_PRO_FREE,
            referenceId = "voice_ref_001",
            format = "opus",
            opusBitrate = 32000,
            mp3Bitrate = 128,
            temperature = 0.7f,
            topP = 0.8f,
            chunkLength = 200,
            normalize = true,
            language = "en",
            latency = "balanced",
            maxNewTokens = 1024,
            repetitionPenalty = 1.2f,
            minChunkLength = 50,
            conditionOnPreviousChunks = true,
            earlyStopThreshold = 1.0f
        )
        val key = TtsFishApiDiskCache.buildChunkCacheKey(
            params = params,
            orderedTexts = listOf("The lantern flickered in the corridor.")
        )
        assertEquals(64, key.length)
        assertEquals(
            "aadee349aca8652e80efba1a6370a00fd44058b873938291fc897765e263c489",
            key
        )
    }

    @Test
    fun modalGoldenCacheKeyVector_matchesDeterministicSha256() {
        val key = TtsModalDiskCache.buildWindowCacheKey(
            ttsUrl = "https://modal-example.invalid/tts/",
            voice = "narrator_warm",
            bitrateKbps = 32,
            temperature = 0.7f,
            topP = 0.8f,
            maxNewTokens = 1024,
            chunkTexts = listOf("First sentence.", "Second sentence.")
        )
        assertEquals(64, key.length)
        assertEquals(
            "0b75810616331627097dc57da0b1c13ded97aeab602b0c1db64337cae3e69353",
            key
        )
    }

    @Test
    fun workerBaseUrlValidation_enforcesHttpsOnlyAndNeverAllowsPlaintextHttp() {
        assertNull(VmTtsPayloadBuilder.validateWorkerBaseUrl("https://tts-worker.example.com"))
        assertNull(VmTtsPayloadBuilder.validateWorkerBaseUrl("https://tts.example.com/prefix/"))
        assertNotNull(VmTtsPayloadBuilder.validateWorkerBaseUrl("http://tts-worker.example.com"))
        assertNotNull(VmTtsPayloadBuilder.validateWorkerBaseUrl(""))
        assertNotNull(VmTtsPayloadBuilder.validateWorkerBaseUrl("https://bad host/tts"))
    }

    @Test
    fun fishAndModalPayloadBuilders_preserveOrderKeysHashesAndSanitizeVoiceDisplay() {
        val rawHexVoiceId = "7f92f8afb8ec43bf81429cc1c9199cb1"
        val fishParams = FishRequestParams(
            model = FishApiModelOption.S3_PRO,
            referenceId = rawHexVoiceId,
            format = "opus",
            opusBitrate = 32000,
            mp3Bitrate = 128,
            temperature = 0.7f,
            topP = 0.8f,
            chunkLength = 200,
            normalize = true,
            language = "",
            latency = "balanced",
            maxNewTokens = 1024,
            repetitionPenalty = 1.2f,
            minChunkLength = 50,
            conditionOnPreviousChunks = true,
            earlyStopThreshold = 1.0f
        )
        val fishPlan = FishPregenEstimator.prepareAndEstimate(
            bookId = "media:7",
            bookTitle = "Starfall",
            epubUri = "content://book/7",
            mediaId = 7L,
            scopeLabel = "Ch. 1",
            rawVoiceDisplay = rawHexVoiceId,
            params = fishParams,
            chapters = listOf(
                FishPregenPlannedChapterInput(
                    chapterIndex = 0,
                    chapterId = "idx:0:ch1.xhtml",
                    chapterTitle = "Chapter 1",
                    chunks = listOf(
                        FishPlannedChunk(0, "Alpha line.", listOf(0), listOf(11)),
                        FishPlannedChunk(1, "Beta line.", listOf(1), listOf(10))
                    )
                )
            ),
            isCachedFn = { _, _ -> false }
        )
        val fishBook = VmTtsPayloadBuilder.buildFishBookSubmission(
            plan = fishPlan,
            cachedOnPhoneKeys = setOf(fishPlan.payloadChunks.first().cacheKey)
        )
        assertEquals("Custom Voice", fishBook.voiceDisplay)
        assertFalse(fishBook.voiceDisplay.contains(rawHexVoiceId))
        assertEquals(2, fishBook.chapters.first().chunks.size)
        assertTrue(fishBook.chapters.first().chunks[0].alreadyCachedOnPhone)
        assertFalse(fishBook.chapters.first().chunks[1].alreadyCachedOnPhone)
        assertEquals(
            VmTtsPayloadBuilder.sha256Hex("Alpha line."),
            fishBook.chapters.first().chunks[0].textSha256
        )

        val modalParams = ModalPregenParamsSnapshot(voiceName = "narrator_warm")
        val modalPlan = ModalPregenEstimator.prepareAndEstimate(
            bookId = "media:8",
            bookTitle = "Nightwatch",
            epubUri = "content://book/8",
            mediaId = 8L,
            scopeLabel = "Ch. 1",
            ttsUrl = "https://modal-example.invalid/tts",
            params = modalParams,
            chapters = listOf(
                ModalPregenPlannedChapterInput(
                    chapterIndex = 0,
                    chapterId = "idx:0:ch1.xhtml",
                    chapterTitle = "Chapter 1",
                    windows = listOf(
                        ModalBatchWindow(
                            windowIndex = 0,
                            startPlanIndex = 0,
                            chunks = listOf(
                                ModalPlannedChunk(0, 0, "First sentence."),
                                ModalPlannedChunk(1, 1, "Second sentence.")
                            )
                        )
                    )
                )
            ),
            isCachedFn = { _, _ -> false }
        )
        val modalBook = VmTtsPayloadBuilder.buildModalBookSubmission(modalPlan)
        assertEquals(VmTtsUnitKind.MODAL_WINDOW.wireValue, modalBook.chapters.first().chunks.first().unitKind)
        assertEquals(listOf("First sentence.", "Second sentence."), modalBook.chapters.first().chunks.first().batchTexts)

        // Round-trip serialization check
        val batchReq = VmTtsCreateBatchRequest(
            engine = VmTtsEngine.MODAL_FISH.wireValue,
            confirmation = VmTtsConfirmationPayload(confirmedUncachedChunks = 1),
            books = listOf(modalBook)
        )
        val encoded = json.encodeToString(batchReq)
        val decoded = json.decodeFromString<VmTtsCreateBatchRequest>(encoded)
        assertEquals(batchReq, decoded)
    }
}
