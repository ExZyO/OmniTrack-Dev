package com.omnitrack.app.ui.screens.home

import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity

internal data class LibrarySelectionSummary(
    val selectedCardsCount: Int,
    val selectedContainedEntryCount: Int,
    val selectedTotalEntries: Int,
    val subtitle: String?
)

/**
 * Pure accounting helper for Library multi-select header counts and subtitles.
 * Walks nested group hierarchies with cycle protection, avoids double-counting items
 * selected both directly and via a parent group, and surfaces folded/filtered counts clearly.
 */
internal fun computeLibrarySelectionSummary(
    selectedLibraryIds: Set<Long>,
    selectedGroupIds: Set<Long>,
    allLibraryGroups: List<LibraryGroupEntity>,
    allLibraryGroupMemberships: List<LibraryGroupItemEntity>,
    looseItemIdsInTab: Set<Long>,
    uncollapsedItemIdsInTab: Set<Long>,
    topLevelGroupIdsInTab: Set<Long>,
    visibleGroupMemberIds: Set<Long>,
    activeTabFilteredCount: Int,
    allLibraryTotalCount: Int,
    isAllMediaTab: Boolean
): LibrarySelectionSummary {
    val containedEntryCount = if (selectedGroupIds.isEmpty()) 0 else {
        val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
        val membersByGroup = allLibraryGroupMemberships.groupBy { it.groupId }
        val visited = HashSet<Long>()
        val queue = ArrayDeque<Long>()
        selectedGroupIds.forEach { queue.add(it) }
        val contained = HashSet<Long>()
        while (queue.isNotEmpty()) {
            val gid = queue.removeFirst()
            if (!visited.add(gid)) continue
            membersByGroup[gid].orEmpty().forEach { contained.add(it.mediaId) }
            childrenByParent[gid].orEmpty().forEach { child ->
                if (child.id !in visited) queue.add(child.id)
            }
        }
        contained.count { it !in selectedLibraryIds }
    }

    val selectedCardsCount = selectedLibraryIds.size + selectedGroupIds.size
    val selectedTotalEntries = selectedLibraryIds.size + containedEntryCount
    val excludedFromTabCount = (activeTabFilteredCount - (looseItemIdsInTab.size + visibleGroupMemberIds.size)).coerceAtLeast(0)
    val collapsedExtrasCount = if (uncollapsedItemIdsInTab.isNotEmpty()) {
        (uncollapsedItemIdsInTab.size - looseItemIdsInTab.size).coerceAtLeast(0)
    } else 0
    val filteredOutCount = if (isAllMediaTab) {
        (allLibraryTotalCount - selectedTotalEntries).coerceAtLeast(0)
    } else 0

    val subtitle = if (selectedCardsCount == 0) {
        null
    } else {
        buildList {
            val gCount = selectedGroupIds.size
            val lCount = selectedLibraryIds.size
            if (gCount > 0) {
                add("$lCount item${if (lCount == 1) "" else "s"} + $gCount group${if (gCount == 1) "" else "s"}")
                add("$containedEntryCount inside")
            } else if (collapsedExtrasCount > 0 && lCount >= looseItemIdsInTab.size + collapsedExtrasCount) {
                add("includes $collapsedExtrasCount folded season${if (collapsedExtrasCount == 1) "" else "s"}")
            }
            if (gCount > 0 && selectedTotalEntries != selectedCardsCount) {
                add("$selectedTotalEntries total entries")
            }
            if (gCount > 0 && excludedFromTabCount > 0) {
                add("$excludedFromTabCount filtered")
            } else if (isAllMediaTab && filteredOutCount > 0 && selectedCardsCount >= looseItemIdsInTab.size + topLevelGroupIdsInTab.size) {
                add("$filteredOutCount hidden/filtered")
            }
        }.takeIf { it.isNotEmpty() }?.joinToString(" \u00B7 ")
    }

    return LibrarySelectionSummary(
        selectedCardsCount = selectedCardsCount,
        selectedContainedEntryCount = containedEntryCount,
        selectedTotalEntries = selectedTotalEntries,
        subtitle = subtitle
    )
}
