package com.omnitrack.app.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DebugHealthTelemetryTest {

    @Before
    fun setUp() {
        DebugHealthTelemetry.reset()
        DebugHealthTelemetry.logCallback = null
    }

    @After
    fun tearDown() {
        DebugHealthTelemetry.reset()
        DebugHealthTelemetry.logCallback = null
    }

    @Test
    fun artworkCacheHitRatesAndSlowErrorsCalculateAccurately() {
        val logs = CopyOnWriteArrayList<String>()
        DebugHealthTelemetry.logCallback = { level, tag, msg -> logs.add("$level/$tag:$msg") }

        DebugHealthTelemetry.recordArtworkLoad(DebugHealthTelemetry.ArtworkSource.MEMORY_CACHE, "https://img/a.jpg", 4L)
        DebugHealthTelemetry.recordArtworkLoad(DebugHealthTelemetry.ArtworkSource.MEMORY, "https://img/b.jpg", 6L)
        DebugHealthTelemetry.recordArtworkLoad(DebugHealthTelemetry.ArtworkSource.DISK, "https://img/c.jpg", 20L)
        DebugHealthTelemetry.recordArtworkLoad(DebugHealthTelemetry.ArtworkSource.NETWORK, "https://img/d.jpg", 410L)
        DebugHealthTelemetry.recordArtworkLoad(
            DebugHealthTelemetry.ArtworkSource.ERROR,
            "https://img/e.jpg",
            100L,
            errorDetail = "SocketTimeoutException"
        )

        val snap = DebugHealthTelemetry.snapshot()
        assertEquals(2L, snap.memoryHits)
        assertEquals(1L, snap.diskHits)
        assertEquals(1L, snap.networkHits)
        assertEquals(1L, snap.artworkErrors)
        assertEquals(1L, snap.slowArtworkLoads)
        assertEquals(50.0, snap.ramHitPercent, 0.01)
        assertEquals(75.0, snap.localHitPercent, 0.01)
        assertEquals(108.0, snap.avgArtworkDurationMs, 0.01)
        assertTrue(logs.any { it.contains("[ART-SLOW]") && it.contains("https://img/d.jpg") })
        assertTrue(logs.any { it.contains("[ART-ERR]") && it.contains("SocketTimeoutException") })
    }

    @Test
    fun duplicateHttpDetectorFlagsRepeatsWithinWindowOnly() {
        val logs = CopyOnWriteArrayList<String>()
        DebugHealthTelemetry.logCallback = { level, tag, msg -> logs.add("$level/$tag:$msg") }

        val url = "https://api.example.com/v1/title/123"
        assertFalse(DebugHealthTelemetry.recordHttpRequest("GET", url, nowMs = 10_000L))
        assertTrue(DebugHealthTelemetry.recordHttpRequest("GET", url, nowMs = 10_450L))
        assertTrue(DebugHealthTelemetry.recordHttpRequest("GET", url, nowMs = 12_450L))
        // Outside the 2,000ms window from the previous hit at 12,450ms
        assertFalse(DebugHealthTelemetry.recordHttpRequest("GET", url, nowMs = 15_000L))
        // Different HTTP method on the same URL is not a duplicate
        assertFalse(DebugHealthTelemetry.recordHttpRequest("POST", url, nowMs = 15_100L))
        // GraphQL POST endpoints multiplex distinct queries onto one URL and should not trigger false duplicate alerts
        assertFalse(DebugHealthTelemetry.recordHttpRequest("POST", "https://graphql.anilist.co/", nowMs = 15_200L))
        assertFalse(DebugHealthTelemetry.recordHttpRequest("POST", "https://graphql.anilist.co/", nowMs = 15_300L))

        val snap = DebugHealthTelemetry.snapshot()
        assertEquals(7L, snap.totalHttpRequests)
        assertEquals(2L, snap.duplicateHttpRequests)
        assertEquals(1, snap.topDuplicateUrls.size)
        assertEquals(2, snap.topDuplicateUrls.first().second)
        assertEquals(2, logs.count { it.contains("[DUP-HTTP]") })
    }

    @Test
    fun silentErrorsAndSummaryFormattingWorkAndResetCleanly() {
        DebugHealthTelemetry.recordSilentError("CoverSync", "Malformed payload")
        DebugHealthTelemetry.recordArtworkLoad(DebugHealthTelemetry.ArtworkSource.MEMORY_CACHE, "local://1", 2L)
        DebugHealthTelemetry.recordHttpRequest("GET", "https://api.example.com/a", nowMs = 1_000L)
        DebugHealthTelemetry.recordHttpRequest("GET", "https://api.example.com/a", nowMs = 1_200L)

        assertTrue(DebugHealthTelemetry.hasActivity())
        val summary = DebugHealthTelemetry.formatSummary()
        assertTrue(summary.contains("BACKGROUND HEALTH SUMMARY"))
        assertTrue(summary.contains("RAM=1 (100.0%)"))
        assertTrue(summary.contains("Duplicates(<=2000ms)=1"))
        assertTrue(summary.contains("SilentErrors=1"))
        assertTrue(summary.contains("[CoverSync] Malformed payload"))

        DebugHealthTelemetry.reset()
        assertFalse(DebugHealthTelemetry.hasActivity())
        val cleared = DebugHealthTelemetry.snapshot()
        assertEquals(0L, cleared.totalArtworkLoads)
        assertEquals(0L, cleared.totalHttpRequests)
        assertEquals(0L, cleared.silentErrors)
    }

    @Test
    fun concurrentRecordingIsThreadSafeAndExact() {
        val threads = 6
        val perThread = 200
        val pool = Executors.newFixedThreadPool(threads)
        val latch = CountDownLatch(threads)
        try {
            repeat(threads) { t ->
                pool.submit {
                    try {
                        repeat(perThread) { i ->
                            DebugHealthTelemetry.recordArtworkLoad(
                                DebugHealthTelemetry.ArtworkSource.MEMORY_CACHE,
                                "https://img/$t/$i.jpg",
                                1L
                            )
                            DebugHealthTelemetry.recordHttpRequest(
                                "GET",
                                "https://api.example.com/$t/$i",
                                nowMs = 100_000L + i
                            )
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(10, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }

        val snap = DebugHealthTelemetry.snapshot()
        assertEquals((threads * perThread).toLong(), snap.memoryHits)
        assertEquals((threads * perThread).toLong(), snap.totalHttpRequests)
        assertEquals(0L, snap.duplicateHttpRequests)
    }

    @Test
    fun summaryCheckpointAutoFiresAndRespectsMinInterval() {
        val logs = CopyOnWriteArrayList<String>()
        DebugHealthTelemetry.logCallback = { level, tag, msg -> logs.add("$level/$tag:$msg") }

        repeat(25) { i ->
            DebugHealthTelemetry.recordArtworkLoad(
                DebugHealthTelemetry.ArtworkSource.MEMORY_CACHE,
                "https://img/$i.jpg",
                2L
            )
        }
        assertTrue(logs.any { it.contains("[HEALTH-SNAPSHOT:auto-25]") })
        assertTrue(logs.any { it.contains("Artwork Cache: total=25") })
        assertTrue(logs.any { it.contains("HTTP Activity: total=0") })

        val countAfterAuto = logs.size
        // Rate-limited within 5,000ms window
        assertFalse(
            DebugHealthTelemetry.emitSummaryCheckpoint(
                reason = "too-soon",
                nowMs = System.currentTimeMillis() + 500L,
                minIntervalMs = 5_000L
            )
        )
        assertEquals(countAfterAuto, logs.size)

        // Forced flush on app background (minIntervalMs = 0L) always logs immediately
        assertTrue(
            DebugHealthTelemetry.emitSummaryCheckpoint(
                reason = "app-background",
                minIntervalMs = 0L
            )
        )
        assertTrue(logs.any { it.contains("[HEALTH-SNAPSHOT:app-background]") })
    }
}
