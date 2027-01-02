package com.omnitrack.app.ui.screens.home

import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySelectionAccountingTest {

    @Test
    fun nestedGroupsAndDirectOverlap_deduplicatesEntriesAndHandlesCycles() {
        val groups = listOf(
            LibraryGroupEntity(id = 10L, name = "Root", parentGroupId = 20L), // cyclic parent to prove loop safety
            LibraryGroupEntity(id = 20L, name = "Child", parentGroupId = 10L),
            LibraryGroupEntity(id = 30L, name = "Grandchild", parentGroupId = 20L)
        )
        val memberships = listOf(
            LibraryGroupItemEntity(groupId = 10L, mediaId = 1L),
            LibraryGroupItemEntity(groupId = 20L, mediaId = 2L),
            LibraryGroupItemEntity(groupId = 30L, mediaId = 3L),
            LibraryGroupItemEntity(groupId = 30L, mediaId = 1L) // duplicate membership across nested groups
        )

        // Direct item 1L + 99L plus Root group (contains 1L, 2L, 3L) -> 2L & 3L are newly contained (2 inside)
        val summary = computeLibrarySelectionSummary(
            selectedLibraryIds = setOf(1L, 99L),
            selectedGroupIds = setOf(10L),
            allLibraryGroups = groups,
            allLibraryGroupMemberships = memberships,
            looseItemIdsInTab = setOf(1L, 99L),
            uncollapsedItemIdsInTab = emptySet(),
            topLevelGroupIdsInTab = setOf(10L),
            visibleGroupMemberIds = setOf(1L, 2L, 3L),
            activeTabFilteredCount = 5,
            allLibraryTotalCount = 10,
            isAllMediaTab = true
        )

        assertEquals(3, summary.selectedCardsCount)
        assertEquals(2, summary.selectedContainedEntryCount)
        assertEquals(4, summary.selectedTotalEntries)
        val sub = summary.subtitle
        assertNotNull(sub)
        assertTrue(sub!!.contains("2 items + 1 group"))
        assertTrue(sub.contains("2 inside"))
        assertTrue(sub.contains("4 total entries"))
        assertTrue(sub.contains("6 hidden/filtered"))
    }

    @Test
    fun emptySelection_returnsZeroCountsAndNullSubtitle() {
        val summary = computeLibrarySelectionSummary(
            selectedLibraryIds = emptySet(),
            selectedGroupIds = emptySet(),
            allLibraryGroups = emptyList(),
            allLibraryGroupMemberships = emptyList(),
            looseItemIdsInTab = setOf(1L, 2L),
            uncollapsedItemIdsInTab = emptySet(),
            topLevelGroupIdsInTab = emptySet(),
            visibleGroupMemberIds = emptySet(),
            activeTabFilteredCount = 2,
            allLibraryTotalCount = 2,
            isAllMediaTab = true
        )
        assertEquals(0, summary.selectedCardsCount)
        assertEquals(0, summary.selectedTotalEntries)
        assertNull(summary.subtitle)
    }

    @Test
    fun foldedSeasonsSelection_reportsFoldedSeasonCountInSubtitle() {
        val summary = computeLibrarySelectionSummary(
            selectedLibraryIds = setOf(1L, 2L, 3L, 4L),
            selectedGroupIds = emptySet(),
            allLibraryGroups = emptyList(),
            allLibraryGroupMemberships = emptyList(),
            looseItemIdsInTab = setOf(1L, 2L),
            uncollapsedItemIdsInTab = setOf(1L, 2L, 3L, 4L),
            topLevelGroupIdsInTab = emptySet(),
            visibleGroupMemberIds = emptySet(),
            activeTabFilteredCount = 4,
            allLibraryTotalCount = 4,
            isAllMediaTab = false
        )
        assertEquals(4, summary.selectedCardsCount)
        assertEquals("includes 2 folded seasons", summary.subtitle)
    }
}
