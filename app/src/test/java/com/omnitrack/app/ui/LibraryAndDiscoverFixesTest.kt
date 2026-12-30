package com.omnitrack.app.ui

import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.screens.home.views.buildDynamicDiscoverQuickChips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryAndDiscoverFixesTest {

    private fun searchItem(title: String, type: MediaType) = SearchResultItem(
        title = title,
        coverUrl = "",
        mediaType = type,
        sourceProvider = "Test"
    )

    private fun cardSummary(id: Long, title: String, type: MediaType) = MediaCardSummary(
        id = id,
        title = title,
        coverUrl = "",
        mediaType = type
    )

    @Test
    fun dynamicQuickChips_onAll_interleavesAcrossCategoriesWithoutHardcodedTitles() {
        val shelves = listOf(
            searchItem("Alpha Anime", MediaType.ANIME),
            searchItem("Beta Anime", MediaType.ANIME),
            searchItem("Gamma Novel", MediaType.NOVEL),
            searchItem("Delta Game", MediaType.GAME)
        )
        val chips = buildDynamicDiscoverQuickChips(MediaType.ALL, shelves, emptyList(), maxChips = 4)
        assertEquals(listOf("Alpha Anime", "Gamma Novel", "Delta Game", "Beta Anime"), chips)
        assertFalse(chips.any { it.contains("Hundred Reigns", ignoreCase = true) })
    }

    @Test
    fun dynamicQuickChips_fallsBackToLibraryAndDeduplicates() {
        val shelves = listOf(searchItem("Live Pick", MediaType.MANGA))
        val library = listOf(
            cardSummary(1L, "live pick", MediaType.MANGA),
            cardSummary(2L, "Saved Manga - Vol 1", MediaType.MANGA)
        )
        val chips = buildDynamicDiscoverQuickChips(MediaType.MANGA, shelves, library, maxChips = 4)
        assertEquals(listOf("Live Pick", "Saved Manga"), chips)
        assertTrue(chips.size == 2)
    }
}
