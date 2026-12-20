package com.omnitrack.app.data.reader.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTtsReliabilityTest {

    @Test
    fun circuitBreakerDropsToOneAfterThreeFailuresAndRecoversOnSuccess() {
        val cb = EdgeTtsCircuitBreaker(normalWorkers = 2, failThreshold = 3, cooldownMs = 1_500L)
        assertEquals(2, cb.maxAllowedWorkers(1_000L))
        cb.recordFailure(1_000L)
        cb.recordFailure(1_100L)
        assertEquals(2, cb.maxAllowedWorkers(1_200L))
        cb.recordFailure(1_300L)
        assertEquals(1, cb.maxAllowedWorkers(1_300L))
        assertTrue(cb.remainingCooldownMs(1_500L) > 0L)
        cb.recordSuccess()
        assertEquals(2, cb.maxAllowedWorkers(1_600L))
        assertEquals(0L, cb.remainingCooldownMs(1_600L))
    }

    @Test
    fun prioritySelectorFetchesPlayHeadAloneBeforeAheadAndPrevBackfill() {
        // Cold start: playIdx=22 missing -> MUST select 22
        assertEquals(
            22,
            ReaderTtsBufferPolicy.selectNextPriorityMissingChunk(
                playIdx = 22,
                winEnd = 34,
                prevStart = 15,
                cachedKeys = emptySet(),
                inFlightKeys = emptySet(),
                isPlayHeadReady = false
            )
        )
        // While playIdx=22 is in flight and NOT ready -> return null so worker 2 doesn't steal bandwidth
        assertNull(
            ReaderTtsBufferPolicy.selectNextPriorityMissingChunk(
                playIdx = 22,
                winEnd = 34,
                prevStart = 15,
                cachedKeys = emptySet(),
                inFlightKeys = setOf(22),
                isPlayHeadReady = false
            )
        )
        // Once 22 is ready -> strictly ascending ahead
        assertEquals(
            23,
            ReaderTtsBufferPolicy.selectNextPriorityMissingChunk(
                playIdx = 22,
                winEnd = 34,
                prevStart = 15,
                cachedKeys = setOf(22),
                inFlightKeys = emptySet(),
                isPlayHeadReady = true
            )
        )
        // 23 in flight -> picks 24
        assertEquals(
            24,
            ReaderTtsBufferPolicy.selectNextPriorityMissingChunk(
                playIdx = 22,
                winEnd = 34,
                prevStart = 15,
                cachedKeys = setOf(22),
                inFlightKeys = setOf(23),
                isPlayHeadReady = true
            )
        )
        // When all ahead chunks are ready -> backfill prevStart..playIdx-1 descending
        val allAhead = (22..34).toSet()
        assertEquals(
            21,
            ReaderTtsBufferPolicy.selectNextPriorityMissingChunk(
                playIdx = 22,
                winEnd = 34,
                prevStart = 15,
                cachedKeys = allAhead,
                inFlightKeys = emptySet(),
                isPlayHeadReady = true
            )
        )
    }
}
