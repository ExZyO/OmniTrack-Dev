package com.omnitrack.app.ui

import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.CategoryLibraryFilterState
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.data.reader.treeNaturalSortKey
import com.omnitrack.app.ui.screens.detail.components.buildFanficReadingTimeSubtitle
import com.omnitrack.app.ui.screens.home.HomeLibraryFilterState
import com.omnitrack.app.ui.screens.home.buildActiveSubFilterPills
import com.omnitrack.app.ui.screens.home.overlayTabFilters
import com.omnitrack.app.ui.screens.home.resolveTabStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave3SplitParityTest {

    @Test
    fun treeNaturalSortKey_ordersVolumesNumerically() {
        val sorted = listOf("Vol 10.epub", "Vol 2.epub", "Vol 1.epub", "Vol 20.epub")
            .sortedBy(::treeNaturalSortKey)
        assertEquals(listOf("Vol 1.epub", "Vol 2.epub", "Vol 10.epub", "Vol 20.epub"), sorted)
    }

    @Test
    fun overlayTabFilters_andResolveTabStatus_applyPerTabStateCleanly() {
        val base = ChimanewLibrarySettings(showTabItemCounts = false, filterHideGroups = false)
        val tabFilter = CategoryLibraryFilterState(
            selectedStatus = TrackingStatus.COMPLETED.name,
            filterFavorite = TriStateFilter.INCLUDE,
            filterHideGroups = true
        )
        val overlaid = overlayTabFilters(base, tabFilter)
        assertEquals(TriStateFilter.INCLUDE, overlaid.filterFavorite)
        assertTrue(overlaid.filterHideGroups)
        assertEquals(false, overlaid.showTabItemCounts)
        assertEquals(TrackingStatus.COMPLETED, resolveTabStatus(tabFilter))
        assertEquals(TrackingStatus.ALL, resolveTabStatus(CategoryLibraryFilterState(selectedStatus = "BOGUS"), TrackingStatus.ALL))
    }

    @Test
    fun buildActiveSubFilterPills_handlesMultiSelectMangaAndClearsSingleSubtype() {
        val state = HomeLibraryFilterState().apply {
            selectedMangaSubtype = "MANGA,MANHWA"
        }
        val pills = buildActiveSubFilterPills(MediaType.MANGA, activeNovelTabSplit = false, libFilters = state)
        assertEquals(listOf("Manga", "Manhwa"), pills.map { it.first })
        pills.first().second()
        assertEquals("MANHWA", state.selectedMangaSubtype)
    }

    @Test
    fun buildFanficReadingTimeSubtitle_reportsPercentWordsAndTimeLeftOrCaughtUp() {
        val reading = buildFanficReadingTimeSubtitle(
            curChInt = 5,
            totChInt = 10,
            progressFraction = 0.5f,
            totalWords = 50_000,
            wordsReadEstimate = 25_000
        )
        assertTrue(reading.contains("50%"))
        assertTrue(reading.contains("left"))

        val caughtUp = buildFanficReadingTimeSubtitle(
            curChInt = 10,
            totChInt = 10,
            progressFraction = 1f,
            totalWords = 50_000,
            wordsReadEstimate = 50_000
        )
        assertTrue(caughtUp.contains("Caught up"))
    }
}
