package com.omnitrack.app.data.cache

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCoverPreCacheTest {

    @Test
    fun collectMissingCoverTargets_skipsLocalCustomCachedAndDuplicates() {
        val items = listOf(
            MediaItemEntity(id = 1L, title = "Local Custom", mediaType = MediaType.BOOK, coverUrl = "https://example.com/a.jpg", customCoverPath = "/data/covers/custom/1.jpg"),
            MediaItemEntity(id = 2L, title = "Already Cached", mediaType = MediaType.MANGA, coverUrl = "https://example.com/cached.jpg"),
            MediaItemEntity(id = 3L, title = "Missing One", mediaType = MediaType.MANGA, coverUrl = "https://example.com/missing1.jpg"),
            MediaItemEntity(id = 4L, title = "Duplicate URL", mediaType = MediaType.MANGA, coverUrl = "https://example.com/missing1.jpg"),
            MediaItemEntity(id = 5L, title = "No Cover", mediaType = MediaType.BOOK, coverUrl = "")
        )
        val cachedUrls = setOf("https://example.com/cached.jpg")
        val (alreadyCached, missing) = CoverPreCacheLogic.collectMissingCoverTargets(items) { it in cachedUrls }

        assertEquals(2, alreadyCached) // Local custom + already cached
        assertEquals(1, missing.size) // Deduplicated missing1.jpg only
        assertEquals("Missing One", missing.first().title)
    }

    @Test
    fun isValidImagePayload_rejectsHtmlAndTinyBodies() {
        assertFalse(CoverPreCacheLogic.isValidImagePayload("text/html; charset=utf-8", 50_000L))
        assertFalse(CoverPreCacheLogic.isValidImagePayload("application/json", 1_000L))
        assertFalse(CoverPreCacheLogic.isValidImagePayload("image/jpeg", 64L))
        assertTrue(CoverPreCacheLogic.isValidImagePayload("image/webp", 18_432L))
        assertTrue(CoverPreCacheLogic.isValidImagePayload(null, 8_192L))
    }

    @Test
    fun classifyHttpError_producesReadableLabels() {
        assertEquals("Blocked by host (403)", CoverPreCacheLogic.classifyHttpError(403))
        assertEquals("Image missing (404)", CoverPreCacheLogic.classifyHttpError(404))
        assertEquals("Rate limited (429)", CoverPreCacheLogic.classifyHttpError(429))
        assertEquals("Host error (503)", CoverPreCacheLogic.classifyHttpError(503))
    }
}
