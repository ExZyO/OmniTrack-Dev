package com.omnitrack.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DebugObservabilityTest {

    @Before
    fun setUp() {
        DebugBreadcrumbLog.clear()
        DebugHealthTelemetry.reset()
    }

    @Test
    fun breadcrumbRing_capsAt200AndFormatsCleanly() {
        repeat(240) { i ->
            DebugBreadcrumbLog.record(
                category = "NAV",
                screen = "Screen$i",
                action = "open",
                before = "prev",
                after = "next",
                nowMs = 1_000L + i
            )
        }
        val snap = DebugBreadcrumbLog.snapshot()
        assertEquals(DebugBreadcrumbLog.MAX_EVENTS, snap.size)
        assertEquals("Screen40", snap.first().screen)
        assertEquals("Screen239", snap.last().screen)
        val formatted = DebugBreadcrumbLog.formatBreadcrumbs(limit = 5)
        assertTrue(formatted.contains("BREADCRUMBS (LAST 5)"))
        assertTrue(formatted.contains("[OBS] cat=NAV screen=Screen239 action=open"))
    }

    @Test
    fun endpointTemplate_stripsIdsUuidsAndQueryValues() {
        val raw = "https://api.themoviedb.org/3/movie/12971/images?api_key=secret123&include_image_language=en,ja"
        assertEquals(
            "https://api.themoviedb.org/{id}/movie/{id}/images?api_key=*&include_image_language=*",
            DebugHealthTelemetry.toEndpointTemplate(raw)
        )
        val uuidUrl = "https://example.com/items/123e4567-e89b-12d3-a456-426614174000/detail"
        assertEquals(
            "https://example.com/items/{uuid}/detail",
            DebugHealthTelemetry.toEndpointTemplate(uuidUrl)
        )
    }

    @Test
    fun httpStatusBuckets_andBudgetChecks_reportBreachesAccurately() {
        DebugHealthTelemetry.recordHttpRequest("GET", "https://api.example.com/v1/books/10?q=secret", nowMs = 1_000L)
        DebugHealthTelemetry.recordHttpOutcome(200, 120L)
        val isDup = DebugHealthTelemetry.recordHttpRequest("GET", "https://api.example.com/v1/books/10?q=secret", nowMs = 1_500L)
        assertTrue(isDup)
        DebugHealthTelemetry.recordHttpOutcome(429, 9_500L)
        DebugHealthTelemetry.recordHttpOutcome(522, 4_000L)
        DebugHealthTelemetry.recordHttpOutcome(null, 500L)

        val snap = DebugHealthTelemetry.snapshot()
        assertEquals(1L, snap.http429Count)
        assertEquals(1L, snap.http5xxCount)
        assertEquals(1L, snap.httpErrCount)
        assertEquals(9_500L, snap.maxHttpDurationMs)
        assertTrue(snap.budgetBreaches.any { it.startsWith("http429=") })
        assertTrue(snap.budgetBreaches.any { it.startsWith("http5xx=") })
        assertTrue(snap.budgetBreaches.any { it.startsWith("maxHttpMs=") })

        val summary = DebugHealthTelemetry.formatSummary()
        assertTrue(summary.contains("BUDGETS: BREACH"))
        assertFalse(summary.contains("secret"))
        assertFalse(summary.contains("/10"))
    }
}
