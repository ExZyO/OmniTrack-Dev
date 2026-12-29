package com.omnitrack.app.data.chimanew

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.reader.CustomFontFolderLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChimanewMatchingSafetyTest {

    private fun sampleLibraryManga(
        id: Long,
        title: String,
        anilistId: Long? = null,
        malId: Long? = null,
        chimanewMangaId: Long? = null
    ) = MediaItemEntity(
        id = id,
        title = title,
        coverUrl = "",
        mediaType = MediaType.MANGA,
        anilistId = anilistId,
        malId = malId,
        chimanewMangaId = chimanewMangaId
    )

    private fun sampleParsed(
        chimanewId: Long,
        title: String,
        trackerIds: Map<Long, String> = emptyMap()
    ) = ChimanewBridgeManager.ParsedChimanewManga(
        chimanewMangaId = chimanewId,
        sourceId = 1L,
        sourceName = "MangaDex",
        title = title,
        coverUrl = "https://example.com/cover.jpg",
        highestChapterRead = 12.0,
        totalChapters = 50,
        categories = listOf("Reading"),
        trackerIds = trackerIds
    )

    @Test
    fun trackerIdAlwaysAutoLinksEvenWhenNameFallbackDisabled() {
        val lib = listOf(sampleLibraryManga(id = 10L, title = "Different Title", anilistId = 30002L))
        val parsed = sampleParsed(chimanewId = 99L, title = "Berserk", trackerIds = mapOf(2L to "30002"))
        val match = ChimanewBridgeManager.matchLibraryMangaForSafety(parsed, lib, allowNameFallback = false)
        assertNotNull(match)
        assertEquals(10L, match?.id)
    }

    @Test
    fun nameOnlyDoesNotAutoLinkByDefault() {
        val lib = listOf(sampleLibraryManga(id = 11L, title = "Berserk"))
        val parsed = sampleParsed(chimanewId = 100L, title = "Berserk", trackerIds = emptyMap())
        val match = ChimanewBridgeManager.matchLibraryMangaForSafety(parsed, lib, allowNameFallback = false)
        assertNull("Name-only match must remain manual when allowNameFallback=false", match)
    }

    @Test
    fun nameOnlyAutoLinksWhenExplicitlyOptedIn() {
        val lib = listOf(sampleLibraryManga(id = 11L, title = "Berserk"))
        val parsed = sampleParsed(chimanewId = 100L, title = "Berserk", trackerIds = emptyMap())
        val match = ChimanewBridgeManager.matchLibraryMangaForSafety(parsed, lib, allowNameFallback = true)
        assertNotNull(match)
        assertEquals(11L, match?.id)
    }

    @Test
    fun customFontFileNameParserExtractsFamilyAndWeights() {
        val (fam1, b1, i1) = CustomFontFolderLoader.parseFontStyleFromFileName("Literata-BoldItalic.ttf")
        assertEquals("Literata", fam1)
        assertEquals(true, b1)
        assertEquals(true, i1)

        val (fam2, b2, i2) = CustomFontFolderLoader.parseFontStyleFromFileName("Bookerly_Regular.otf")
        assertEquals("Bookerly", fam2)
        assertEquals(false, b2)
        assertEquals(false, i2)
    }
}
