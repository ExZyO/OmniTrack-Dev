package com.omnitrack.app.data.reader.tts

import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ModalTtsIntegrationTest {

    private fun fakeOggBytes(payload: String = "opus-frame"): ByteArray {
        val tail = payload.toByteArray(Charsets.UTF_8)
        return byteArrayOf(0x4F, 0x67, 0x67, 0x53) + tail
    }

    private fun fakeOggB64(payload: String = "opus-frame"): String =
        Base64.getEncoder().encodeToString(fakeOggBytes(payload))

    @Test
    fun sanitizeAndValidateApiKeyUrlsHttpsOnlyAndVoiceNames() {
        assertEquals("abc123_XYZ", ModalTtsProtocol.sanitizeApiKey("\ufeff  Bearer abc123_XYZ\u200b "))
        assertNull(ModalTtsProtocol.validateApiKey("abc123_XYZ-+=/."))
        assertNotNull(ModalTtsProtocol.validateApiKey(""))
        assertNotNull(ModalTtsProtocol.validateApiKey("has space"))
        assertNotNull(ModalTtsProtocol.validateApiKey("x".repeat(201)))

        assertEquals("https://example.modal.run", ModalTtsProtocol.normalizeBaseUrl(" https://example.modal.run/// "))
        assertNull(ModalTtsProtocol.validateUrl("https://example.modal.run", "TTS URL"))
        assertNull(ModalTtsProtocol.validateUrl("HTTPS://example.modal.run/", "TTS URL"))

        // Plain HTTP (including localhost) and malformed hosts MUST be rejected
        val httpErr = ModalTtsProtocol.validateUrl("http://example.modal.run", "TTS URL")
        assertNotNull(httpErr)
        assertTrue(httpErr!!.contains("https://", ignoreCase = true))
        assertNotNull(ModalTtsProtocol.validateUrl("http://127.0.0.1:8000", "TTS URL"))
        assertNotNull(ModalTtsProtocol.validateUrl("http://localhost:8000", "Voices URL"))
        assertNotNull(ModalTtsProtocol.validateUrl("example.modal.run", "TTS URL"))
        assertNotNull(ModalTtsProtocol.validateUrl("https://", "TTS URL"))
        assertNotNull(ModalTtsProtocol.validateUrl("https:///voices", "Voices URL"))
        assertNotNull(ModalTtsProtocol.validateUrl("https://bad host.modal.run", "TTS URL"))

        assertNull(ModalTtsProtocol.validateVoiceName("voice_01-Main"))
        assertNotNull(ModalTtsProtocol.validateVoiceName(""))
        assertNotNull(ModalTtsProtocol.validateVoiceName("../escape"))
        assertNotNull(ModalTtsProtocol.validateVoiceName("has space"))
    }

    @Test
    fun plannerSplitsOversizedSegmentsPreservingParentIndexAndBuildsWindows() {
        val longSentence = List(30) { idx -> "Sentence number $idx ends cleanly right here." }.joinToString(" ")
        assertTrue(longSentence.length > 1000)

        val segs = listOf(
            TtsSegment(0, 0, 0, 12, "Short intro.", "Short intro."),
            TtsSegment(1, 1, 0, longSentence.length, longSentence, longSentence),
            TtsSegment(2, 2, 0, 10, "Final bit.", "Final bit.")
        )
        val planned = ModalTtsBatchPlanner.planSegments(segs, maxChunkChars = 350)
        assertTrue(planned.size > 4)
        assertTrue(planned.all { it.text.length <= 350 })
        assertEquals(0, planned.first().parentSegmentIndex)
        assertEquals(2, planned.last().parentSegmentIndex)
        val middle = planned.subList(1, planned.lastIndex)
        assertTrue(middle.all { it.parentSegmentIndex == 1 })
        assertEquals(1, ModalTtsBatchPlanner.findFirstPlanIndexForSegment(planned, 1))
        assertEquals(planned.lastIndex, ModalTtsBatchPlanner.findFirstPlanIndexForSegment(planned, 2))

        val manySegs = (0 until 130).map { i ->
            TtsSegment(i, i, 0, 10, "Line $i.", "Line $i.")
        }
        val manyPlanned = ModalTtsBatchPlanner.planSegments(manySegs)
        val windows = ModalTtsBatchPlanner.buildWindows(manyPlanned, windowSize = 64)
        assertEquals(3, windows.size)
        assertEquals(64, windows[0].chunks.size)
        assertEquals(0, windows[0].startPlanIndex)
        assertEquals(64, windows[1].chunks.size)
        assertEquals(64, windows[1].startPlanIndex)
        assertEquals(2, windows[2].chunks.size)
        assertEquals(128, windows[2].startPlanIndex)
    }

    @Test
    fun validateBatchResponseAcceptsCompleteValidOggAndRejectsCorruptOrPartial() {
        val texts = listOf("First line.", "Second line.")
        val validResp = ModalBatchResponse(
            voice = "v1",
            codec = "opus",
            chunks = listOf(
                ModalBatchChunkDto(index = 1, durationMs = 2400L, audioB64 = fakeOggB64("two")),
                ModalBatchChunkDto(index = 0, durationMs = 1900L, audioB64 = fakeOggB64("one"))
            )
        )
        val validated = ModalTtsProtocol.validateBatchResponse(validResp, texts)
        assertEquals(2, validated.size)
        assertEquals(0, validated[0].index)
        assertEquals(1900L, validated[0].durationMs)
        assertTrue(ModalTtsProtocol.isOggHeader(validated[0].oggBytes))
        assertEquals(1, validated[1].index)

        assertThrowsModal {
            ModalTtsProtocol.validateBatchResponse(
                validResp.copy(chunks = listOf(validResp.chunks[0])),
                texts
            )
        }
        assertThrowsModal {
            ModalTtsProtocol.validateBatchResponse(
                validResp.copy(chunks = listOf(validResp.chunks[1], validResp.chunks[1])),
                texts
            )
        }
        assertThrowsModal {
            val badB64 = Base64.getEncoder().encodeToString("NOT_OGG_DATA".toByteArray())
            ModalTtsProtocol.validateBatchResponse(
                validResp.copy(
                    chunks = listOf(
                        ModalBatchChunkDto(0, 1000L, badB64),
                        validResp.chunks[0]
                    )
                ),
                texts
            )
        }
        assertThrowsModal {
            ModalTtsProtocol.validateBatchResponse(
                validResp.copy(
                    chunks = listOf(
                        ModalBatchChunkDto(0, 0L, fakeOggB64()),
                        validResp.chunks[0]
                    )
                ),
                texts
            )
        }
    }

    @Test
    fun mapHttpErrorsCoverAllExpectedStatusCodes() {
        assertTrue(ModalTtsProtocol.mapHttpError(401, null).contains("API key", ignoreCase = true))
        assertTrue(ModalTtsProtocol.mapHttpError(403, null).contains("API key", ignoreCase = true))
        assertTrue(ModalTtsProtocol.mapHttpError(404, null).contains("voice", ignoreCase = true))
        assertTrue(ModalTtsProtocol.mapHttpError(409, null).contains("exists", ignoreCase = true))
        assertTrue(ModalTtsProtocol.mapHttpError(413, null).contains("12 MB", ignoreCase = true))
        assertTrue(ModalTtsProtocol.mapHttpError(502, null).contains("failed", ignoreCase = true))
        assertEquals("Server error (500): boom", ModalTtsProtocol.mapHttpError(500, "boom"))
    }

    @Test
    fun memoryBufferInvalidatesOnSettingsChangeAndCapsWindowCount() {
        val texts = listOf("Line one.")
        val keyVoiceA = TtsModalDiskCache.buildWindowCacheKey(
            "https://a.modal.run", "voice_a", 32, 0.7f, 0.8f, 1024, texts
        )
        val keyVoiceB = TtsModalDiskCache.buildWindowCacheKey(
            "https://a.modal.run", "voice_b", 32, 0.7f, 0.8f, 1024, texts
        )
        val buf = ModalWindowMemoryBuffer(maxWindows = 2)

        assertTrue(buf.syncSessionFingerprint("fp_voice_a"))
        buf.put(keyVoiceA, windowIndex = 0, chunks = listOf(ModalValidatedChunk(0, 1000L, fakeOggBytes("a"))), activeWindowIndex = 0)
        assertNotNull(buf.get(keyVoiceA))
        assertNull(buf.get(keyVoiceB))

        // Voice/settings change flips fingerprint and clears stale windows
        assertTrue(buf.syncSessionFingerprint("fp_voice_b"))
        assertNull(buf.get(keyVoiceA))
        assertEquals(0, buf.size())

        // Bounded retention: inserting 3 windows while active=0 keeps only 2 closest (0 and 1), evicting 2
        buf.put("k0", 0, listOf(ModalValidatedChunk(0, 1000L, fakeOggBytes("0"))), activeWindowIndex = 0)
        buf.put("k1", 1, listOf(ModalValidatedChunk(0, 1000L, fakeOggBytes("1"))), activeWindowIndex = 0)
        buf.put("k2", 2, listOf(ModalValidatedChunk(0, 1000L, fakeOggBytes("2"))), activeWindowIndex = 0)
        assertEquals(2, buf.size())
        assertNotNull(buf.get("k0"))
        assertNotNull(buf.get("k1"))
        assertNull(buf.get("k2"))
    }

    @Test
    fun diskCacheKeyInvalidatesOnServerVoiceBitrateOrTextAndNeverUsesApiKey() {
        val texts = listOf("Alpha.", "Beta.")
        val base = TtsModalDiskCache.buildWindowCacheKey(
            ttsUrl = "https://a.modal.run",
            voice = "narrator_a",
            bitrateKbps = 32,
            temperature = 0.7f,
            topP = 0.8f,
            maxNewTokens = 1024,
            chunkTexts = texts
        )
        val sameWithSlash = TtsModalDiskCache.buildWindowCacheKey(
            ttsUrl = "https://a.modal.run/",
            voice = "narrator_a",
            bitrateKbps = 32,
            temperature = 0.7f,
            topP = 0.8f,
            maxNewTokens = 1024,
            chunkTexts = texts
        )
        assertEquals(base, sameWithSlash)

        assertNotEquals(
            base,
            TtsModalDiskCache.buildWindowCacheKey("https://b.modal.run", "narrator_a", 32, 0.7f, 0.8f, 1024, texts)
        )
        assertNotEquals(
            base,
            TtsModalDiskCache.buildWindowCacheKey("https://a.modal.run", "narrator_b", 32, 0.7f, 0.8f, 1024, texts)
        )
        assertNotEquals(
            base,
            TtsModalDiskCache.buildWindowCacheKey("https://a.modal.run", "narrator_a", 48, 0.7f, 0.8f, 1024, texts)
        )
        assertNotEquals(
            base,
            TtsModalDiskCache.buildWindowCacheKey("https://a.modal.run", "narrator_a", 32, 0.9f, 0.8f, 1024, texts)
        )
        assertNotEquals(
            base,
            TtsModalDiskCache.buildWindowCacheKey("https://a.modal.run", "narrator_a", 32, 0.7f, 0.8f, 1024, listOf("Alpha.", "Gamma."))
        )
    }

    @Test
    fun diskCacheRoundTripPeekMetaAtomicWriteAndLruEviction() {
        val dir = Files.createTempDirectory("modal_tts_cache_test").toFile()
        try {
            val payloadA = fakeOggBytes("A".repeat(400))
            val payloadB = fakeOggBytes("B".repeat(400))
            val payloadC = fakeOggBytes("C".repeat(400))
            val cache = TtsModalDiskCache(dir, maxBytes = 1050L)

            val bytesA = cache.put("winA", listOf(ModalValidatedChunk(0, 1200L, payloadA)))
            assertTrue(bytesA > 400L)
            cache.put("winB", listOf(ModalValidatedChunk(0, 1500L, payloadB)))

            val metaA = cache.peekMeta("winA", expectedChunkCount = 1)
            assertNotNull(metaA)
            assertEquals(1200L, metaA!!.chunkDurationsMs[0])
            assertEquals(bytesA, metaA.fileBytes)
            assertNull(cache.peekMeta("winA", expectedChunkCount = 2))

            val hitA = cache.get("winA", expectedChunkCount = 1)
            assertNotNull(hitA)
            assertArrayEquals(payloadA, hitA!![0].oggBytes)

            // Accessing winA bumped its recency, so adding winC evicts winB
            cache.put("winC", listOf(ModalValidatedChunk(0, 1800L, payloadC)))
            assertNotNull(cache.get("winA", expectedChunkCount = 1))
            assertNull(cache.get("winB", expectedChunkCount = 1))
            assertNotNull(cache.get("winC", expectedChunkCount = 1))
            assertTrue(cache.currentTotalBytes() <= 1050L)
            assertFalse(dir.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun singleFlightMapIdentitySafeRemovalPreservesNewerSameKeyDeferred() = runTest {
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val map = SingleFlightMap<String, String>()
            val starts = AtomicInteger(0)
            val oldEntered = CompletableDeferred<Unit>()
            val releaseOldCleanup = CompletableDeferred<Unit>()
            val releaseNew = CompletableDeferred<Unit>()

            // 1. Old deferred enters block and holds NonCancellable cleanup so it finishes AFTER new deferred is inserted
            val oldDeferred = map.getOrStart("win_k", testScope, Dispatchers.Default) {
                starts.incrementAndGet()
                try {
                    oldEntered.complete(Unit)
                    CompletableDeferred<Unit>().await()
                    "old"
                } finally {
                    withContext(NonCancellable) {
                        releaseOldCleanup.await()
                    }
                }
            }
            oldEntered.await()

            // 2. Cancel old & clear map, then insert new deferred for the EXACT same key
            map.cancelAndClear()
            val newDeferred = map.getOrStart("win_k", testScope, Dispatchers.Default) {
                starts.incrementAndGet()
                releaseNew.await()
                "new"
            }
            assertTrue(map.containsKey("win_k"))

            // 3. Let old cancelled deferred finish and trigger its invokeOnCompletion removal
            releaseOldCleanup.complete(Unit)
            runCatching { oldDeferred.await() }

            // 4. Newer deferred MUST still be registered (single-flight intact, no duplicate start)
            assertTrue(map.containsKey("win_k"))
            val joined = map.getOrStart("win_k", testScope, Dispatchers.Default) {
                starts.incrementAndGet()
                "duplicate_must_not_run"
            }
            assertSame(newDeferred, joined)
            assertEquals(2, starts.get())

            // 5. Completing new deferred removes its own entry cleanly
            releaseNew.complete(Unit)
            assertEquals("new", newDeferred.await())
            assertFalse(map.containsKey("win_k"))
            assertEquals(0, map.size())

            // 6. Exception path also removes its own entry so retries succeed
            val failing = map.getOrStart("win_err", testScope, Dispatchers.Default) {
                throw IllegalStateException("boom")
            }
            runCatching { failing.await() }
            assertFalse(map.containsKey("win_err"))
        } finally {
            testScope.cancel()
        }
    }

    @Test
    fun sprintCoordinatorCoversMissingEarlierWindowAfterSeekBack() {
        val coord = ModalSprintCoordinator()

        // Started at window 5, sprinting from 6 (window 6 currently in flight)
        coord.markCovered(5)
        coord.requestCoverageFrom(6)
        assertEquals(6, coord.nextUncoveredWindow(totalWindows = 8))

        // User seeks back to cached window 3 while window 6 is still in flight; window 4 is missing
        coord.markCovered(3)
        coord.requestCoverageFrom(4)

        // Window 6 finishes -> next uncovered MUST be 4 (not 7!)
        coord.markCovered(6)
        assertEquals(4, coord.nextUncoveredWindow(totalWindows = 8))

        // Window 4 finishes -> window 5 & 6 already covered -> jumps straight to 7
        coord.markCovered(4)
        assertEquals(7, coord.nextUncoveredWindow(totalWindows = 8))

        // Window 7 finishes -> sprint complete
        coord.markCovered(7)
        assertNull(coord.nextUncoveredWindow(totalWindows = 8))

        // Seeking back even earlier to cached window 0 still covers missing 1 and 2
        coord.markCovered(0)
        coord.requestCoverageFrom(1)
        assertEquals(1, coord.nextUncoveredWindow(totalWindows = 8))
        coord.markCovered(1)
        assertEquals(2, coord.nextUncoveredWindow(totalWindows = 8))
        coord.markCovered(2)
        assertNull(coord.nextUncoveredWindow(totalWindows = 8))
    }

    private fun assertThrowsModal(block: () -> Unit) {
        try {
            block()
            fail("Expected ModalTtsException")
        } catch (_: ModalTtsException) {
            // expected
        }
    }
}
