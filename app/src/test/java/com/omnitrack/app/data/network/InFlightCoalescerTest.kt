package com.omnitrack.app.data.network

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InFlightCoalescerTest {

    @Test
    fun concurrentCallsForSameKey_executeUpstreamOnceAndShareResult() = runBlocking {
        val coalescer = InFlightCoalescer<String>()
        val calls = AtomicInteger(0)

        val results = (1..8).map {
            async {
                coalescer.getOrPut("tmdb_images_movie_42") {
                    calls.incrementAndGet()
                    delay(60L)
                    "shared-result"
                }
            }
        }.awaitAll()

        assertEquals(1, calls.get())
        assertTrue(results.all { it == "shared-result" })
        assertEquals(0, coalescer.activeCount())
    }

    @Test
    fun differentKeys_runIndependently_andSequentialCallsRefetch() = runBlocking {
        val coalescer = InFlightCoalescer<Int>()
        val calls = AtomicInteger(0)

        val firstPair = listOf(
            async { coalescer.getOrPut("k1") { delay(40L); calls.incrementAndGet() } },
            async { coalescer.getOrPut("k2") { delay(40L); calls.incrementAndGet() } }
        ).awaitAll()
        assertEquals(2, calls.get())
        assertEquals(setOf(1, 2), firstPair.toSet())

        val third = coalescer.getOrPut("k1") { calls.incrementAndGet() }
        assertEquals(3, third)
        assertEquals(0, coalescer.activeCount())
    }

    @Test
    fun failingLeader_propagatesErrorAndClearsInFlightSlot() = runBlocking {
        val coalescer = InFlightCoalescer<String>()
        var threw = false
        try {
            coalescer.getOrPut("bad") { throw IllegalStateException("boom") }
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(0, coalescer.activeCount())
        assertEquals("recovered", coalescer.getOrPut("bad") { "recovered" })
    }
}
