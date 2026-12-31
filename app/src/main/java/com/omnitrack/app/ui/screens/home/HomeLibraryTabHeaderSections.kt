package com.omnitrack.app.ui.screens.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.MultiSelectTopBar
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.FilterActiveYellow
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import com.omnitrack.app.util.DebugBreadcrumbLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun buildActiveSubFilterPills(
    activeMediaTabType: MediaType?,
    activeNovelTabSplit: Boolean,
    libFilters: HomeLibraryFilterState
): List<Pair<String, () -> Unit>> = buildList {
    when (activeMediaTabType) {
        MediaType.MANGA -> {
            if (libFilters.selectedMangaSubtype != "ALL") {
                val activeSubtypes = libFilters.selectedMangaSubtype.split(",")
                    .map { it.trim().uppercase() }
                    .filter { it.isNotEmpty() && it != "ALL" }
                activeSubtypes.forEach { stKey ->
                    add(stKey.lowercase().replaceFirstChar { it.uppercase() } to {
                        val remaining = activeSubtypes.filter { it != stKey }
                        libFilters.selectedMangaSubtype = if (remaining.isEmpty()) "ALL" else remaining.joinToString(",")
                    })
                }
            }
        }
        MediaType.NOVEL -> {
            if (!activeNovelTabSplit && libFilters.selectedNovelSubtype != "ALL") {
                add((if (libFilters.selectedNovelSubtype == "LIGHT_NOVEL") "Light Novel" else "Web Novel") to {
                    libFilters.selectedNovelSubtype = "ALL"
                })
            }
        }
        MediaType.VISUAL_NOVEL -> {
            if (libFilters.selectedVnOriginSubtype != "ALL") add(libFilters.selectedVnOriginSubtype to { libFilters.selectedVnOriginSubtype = "ALL" })
            if (libFilters.selectedVnLengthSubtype != "ALL") add(libFilters.selectedVnLengthSubtype to { libFilters.selectedVnLengthSubtype = "ALL" })
        }
        MediaType.GAME -> {
            if (libFilters.selectedGamePlatform != "ALL") add(libFilters.selectedGamePlatform to { libFilters.selectedGamePlatform = "ALL" })
            if (libFilters.selectedGameCompletion != "ALL") add(libFilters.selectedGameCompletion to { libFilters.selectedGameCompletion = "ALL" })
        }
        MediaType.BOOK -> {
            if (libFilters.selectedBookFormat != "ALL") add(libFilters.selectedBookFormat to { libFilters.selectedBookFormat = "ALL" })
            if (libFilters.selectedBookCategory != "ALL") {
                val activeCats = libFilters.selectedBookCategory.split(",").filter { it.isNotBlank() && it != "ALL" }
                activeCats.forEach { catKey ->
                    val niceLabel = when (catKey) {
                        "BOOK" -> "Books"
                        "LIGHT_NOVEL" -> "Light Novels"
                        "WEB_NOVEL" -> "Web Novels"
                        else -> catKey
                    }
                    add(niceLabel to {
                        val remaining = activeCats.filter { it != catKey }
                        libFilters.selectedBookCategory = if (remaining.isEmpty()) "ALL" else remaining.joinToString(",")
                    })
                }
            }
        }
        MediaType.COMIC -> {
            if (libFilters.selectedComicPublisher != "ALL") add(libFilters.selectedComicPublisher to { libFilters.selectedComicPublisher = "ALL" })
            if (libFilters.selectedComicFormat != "ALL") add(libFilters.selectedComicFormat.replace("_", " ") to { libFilters.selectedComicFormat = "ALL" })
        }
        MediaType.FANFICTION -> {
            libFilters.selectedFanficSites.sorted().forEach { site ->
                add(site to { libFilters.selectedFanficSitesRaw = (libFilters.selectedFanficSites - site).joinToString(",") })
            }
            if (libFilters.selectedFanficRating != "ALL") add("Rated ${libFilters.selectedFanficRating}" to { libFilters.selectedFanficRating = "ALL" })
            if (libFilters.selectedFanficStatus != "ALL") add(libFilters.selectedFanficStatus to { libFilters.selectedFanficStatus = "ALL" })
            if (libFilters.selectedFanficMinWords > 0) add("${libFilters.selectedFanficMinWords / 1000}k+ words" to { libFilters.selectedFanficMinWords = 0 })
            if (libFilters.fanficCrossoverOnly) add("Crossovers" to { libFilters.fanficCrossoverOnly = false })
            if (libFilters.fanficTagFilter.isNotBlank()) add("#${libFilters.fanficTagFilter.trim()}" to { libFilters.fanficTagFilter = "" })
        }
        else -> {
            if (libFilters.selectedMangaSubtype != "ALL") {
                val activeSubtypes = libFilters.selectedMangaSubtype.split(",")
                    .map { it.trim().uppercase() }
                    .filter { it.isNotEmpty() && it != "ALL" }
                activeSubtypes.forEach { stKey ->
                    add("Manga: ${stKey.lowercase().replaceFirstChar { it.uppercase() }}" to {
                        val remaining = activeSubtypes.filter { it != stKey }
                        libFilters.selectedMangaSubtype = if (remaining.isEmpty()) "ALL" else remaining.joinToString(",")
                    })
                }
            }
            if (libFilters.selectedNovelSubtype != "ALL") add((if (libFilters.selectedNovelSubtype == "LIGHT_NOVEL") "Novel: Light" else "Novel: Web") to { libFilters.selectedNovelSubtype = "ALL" })
            if (libFilters.selectedVnOriginSubtype != "ALL") add("VN: ${libFilters.selectedVnOriginSubtype}" to { libFilters.selectedVnOriginSubtype = "ALL" })
            if (libFilters.selectedVnLengthSubtype != "ALL") add("VN: ${libFilters.selectedVnLengthSubtype}" to { libFilters.selectedVnLengthSubtype = "ALL" })
            if (libFilters.selectedGamePlatform != "ALL") add("Game: ${libFilters.selectedGamePlatform}" to { libFilters.selectedGamePlatform = "ALL" })
            if (libFilters.selectedGameCompletion != "ALL") add("Game: ${libFilters.selectedGameCompletion}" to { libFilters.selectedGameCompletion = "ALL" })
            if (libFilters.selectedBookFormat != "ALL") add("Book: ${libFilters.selectedBookFormat}" to { libFilters.selectedBookFormat = "ALL" })
            if (libFilters.selectedBookCategory != "ALL") add("Book: Filtered" to { libFilters.selectedBookCategory = "ALL" })
            if (libFilters.selectedComicPublisher != "ALL") add("Comic: ${libFilters.selectedComicPublisher}" to { libFilters.selectedComicPublisher = "ALL" })
            if (libFilters.selectedComicFormat != "ALL") add("Comic: ${libFilters.selectedComicFormat.replace("_", " ")}" to { libFilters.selectedComicFormat = "ALL" })
            libFilters.selectedFanficSites.sorted().forEach { site ->
                add("Fanfic: $site" to { libFilters.selectedFanficSitesRaw = (libFilters.selectedFanficSites - site).joinToString(",") })
            }
            if (libFilters.selectedFanficRating != "ALL") add("Fanfic: ${libFilters.selectedFanficRating}" to { libFilters.selectedFanficRating = "ALL" })
            if (libFilters.selectedFanficStatus != "ALL") add("Fanfic: ${libFilters.selectedFanficStatus}" to { libFilters.selectedFanficStatus = "ALL" })
            if (libFilters.selectedFanficMinWords > 0) add("Fanfic: ${libFilters.selectedFanficMinWords / 1000}k+" to { libFilters.selectedFanficMinWords = 0 })
            if (libFilters.fanficCrossoverOnly) add("Fanfic: Crossovers" to { libFilters.fanficCrossoverOnly = false })
            if (libFilters.fanficTagFilter.isNotBlank()) add("Fanfic: #${libFilters.fanficTagFilter.trim()}" to { libFilters.fanficTagFilter = "" })
        }
    }
}

@Composable
internal fun LibraryMultiSelectTopBarHost(
    activeTab: LibraryGroupTab?,
    activeTabFilteredItems: List<MediaCardSummary>,
    unsearchedItemsByTabKey: Map<String, List<MediaCardSummary>>,
    allMediaSummaries: List<MediaCardSummary>,
    activeTabEffectiveSettings: ChimanewLibrarySettings,
    activeTabEffectiveStatus: TrackingStatus,
    allLibraryGroups: List<LibraryGroupEntity>,
    allLibraryGroupMemberships: List<LibraryGroupItemEntity>,
    categoryAssignments: Map<Long, Set<Long>>,
    fanficNsfwMode: VnNsfwFilterMode,
    libFilters: HomeLibraryFilterState,
    combineBooksAndNovels: Boolean,
    modalState: HomeScreenUiModalState
) {
    val hideGroupsFlat = activeTabEffectiveSettings.filterHideGroups ||
        (activeTabEffectiveSettings.filterFavorite == TriStateFilter.INCLUDE && !activeTabEffectiveSettings.filterGroupsOnly)
    val topLevelGroupIdsInTab = if (hideGroupsFlat) emptySet() else remember(activeTabFilteredItems, allLibraryGroups, allLibraryGroupMemberships, modalState.debouncedSearchQuery, activeTab?.key) {
        val visibleIds = activeTabFilteredItems.mapTo(HashSet()) { it.id }
        val q = modalState.debouncedSearchQuery.trim().lowercase()
        val isAllTab = activeTab?.key == "ALL" || activeTab?.key?.endsWith("_ALL") == true
        val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
        val membersByGroup = allLibraryGroupMemberships.groupBy { it.groupId }
        fun hasMatchOrEmpty(gid: Long, seen: MutableSet<Long>): Pair<Boolean, Boolean> {
            if (!seen.add(gid)) return false to false
            var anyMember = false
            var anyMatch = false
            membersByGroup[gid].orEmpty().forEach { m ->
                anyMember = true
                if (m.mediaId in visibleIds) anyMatch = true
            }
            childrenByParent[gid].orEmpty().forEach { child ->
                val (cHas, cMatch) = hasMatchOrEmpty(child.id, seen)
                if (cHas) anyMember = true
                if (cMatch) anyMatch = true
            }
            return anyMember to anyMatch
        }
        val tabAllIds = (unsearchedItemsByTabKey[activeTab?.key] ?: activeTabFilteredItems).mapTo(HashSet()) { it.id }
        allLibraryGroups.filter { it.parentGroupId == null }.filter { g ->
            val (hasAny, hasMatch) = hasMatchOrEmpty(g.id, HashSet())
            val hasAnyInTab = isAllTab || run {
                var found = false
                val seenCheck = HashSet<Long>()
                val qCheck = ArrayDeque<Long>()
                qCheck.add(g.id)
                while (qCheck.isNotEmpty() && !found) {
                    val cid = qCheck.removeFirst()
                    if (!seenCheck.add(cid)) continue
                    if (membersByGroup[cid].orEmpty().any { it.mediaId in tabAllIds }) found = true
                    else childrenByParent[cid].orEmpty().forEach { qCheck.add(it.id) }
                }
                found
            }
            val nameMatch = q.isNotEmpty() && g.name.lowercase().contains(q) && hasAnyInTab
            if (q.isNotEmpty()) nameMatch || hasMatch else hasMatch || (isAllTab && !hasAny)
        }.map { it.id }.toSet()
    }
    val visibleGroupMemberIds = remember(topLevelGroupIdsInTab, allLibraryGroups, allLibraryGroupMemberships) {
        if (topLevelGroupIdsInTab.isEmpty()) emptySet() else {
            val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
            val membersByGroup = allLibraryGroupMemberships.groupBy { it.groupId }
            val visited = HashSet<Long>()
            val queue = ArrayDeque<Long>()
            topLevelGroupIdsInTab.forEach { queue.add(it) }
            val ids = HashSet<Long>()
            while (queue.isNotEmpty()) {
                val gid = queue.removeFirst()
                if (!visited.add(gid)) continue
                membersByGroup[gid].orEmpty().forEach { ids.add(it.mediaId) }
                childrenByParent[gid].orEmpty().forEach { child ->
                    if (child.id !in visited) queue.add(child.id)
                }
            }
            ids
        }
    }
    val looseItemIdsInTab = remember(
        activeTabFilteredItems,
        visibleGroupMemberIds,
        modalState.debouncedSearchQuery,
        activeTabEffectiveSettings.filterGroupsOnly,
        hideGroupsFlat
    ) {
        when {
            activeTabEffectiveSettings.filterGroupsOnly -> emptySet()
            hideGroupsFlat -> activeTabFilteredItems.map { it.id }.toSet()
            modalState.debouncedSearchQuery.isNotBlank() -> activeTabFilteredItems.map { it.id }.toSet()
            else -> activeTabFilteredItems.filter { it.id !in visibleGroupMemberIds }.map { it.id }.toSet()
        }
    }
    val uncollapsedItemIdsInTab = remember(
        activeTabEffectiveSettings.groupAnimeSeasonsInLibrary,
        activeTab,
        allMediaSummaries,
        activeTabEffectiveStatus,
        modalState.debouncedSearchQuery,
        activeTabEffectiveSettings,
        categoryAssignments,
        fanficNsfwMode,
        libFilters.selectedMangaSubtype,
        libFilters.selectedNovelSubtype,
        libFilters.selectedVnOriginSubtype,
        libFilters.selectedVnLengthSubtype,
        libFilters.selectedGamePlatform,
        libFilters.selectedGameCompletion,
        libFilters.selectedBookFormat,
        libFilters.selectedBookCategory,
        combineBooksAndNovels,
        libFilters.selectedComicPublisher,
        libFilters.selectedComicFormat,
        libFilters.selectedFanficSites,
        libFilters.selectedFanficRating,
        libFilters.selectedFanficStatus,
        libFilters.selectedFanficMinWords,
        libFilters.fanficCrossoverOnly,
        libFilters.fanficTagFilter,
        visibleGroupMemberIds,
        hideGroupsFlat
    ) {
        if (!activeTabEffectiveSettings.groupAnimeSeasonsInLibrary || activeTab == null) {
            emptySet()
        } else {
            val flat = computeLibraryTabItems(
                allSummaries = allMediaSummaries,
                tab = activeTab,
                selectedStatus = activeTabEffectiveStatus,
                searchQuery = modalState.debouncedSearchQuery,
                libSettings = activeTabEffectiveSettings.copy(groupAnimeSeasonsInLibrary = false),
                categoryAssignments = categoryAssignments,
                fanficNsfwMode = fanficNsfwMode,
                selectedMangaSubtype = libFilters.selectedMangaSubtype,
                selectedNovelSubtype = libFilters.selectedNovelSubtype,
                selectedVnOriginSubtype = libFilters.selectedVnOriginSubtype,
                selectedVnLengthSubtype = libFilters.selectedVnLengthSubtype,
                selectedGamePlatform = libFilters.selectedGamePlatform,
                selectedGameCompletion = libFilters.selectedGameCompletion,
                selectedBookFormat = libFilters.selectedBookFormat,
                selectedBookCategory = libFilters.selectedBookCategory,
                combineBooksAndNovels = combineBooksAndNovels,
                selectedComicPublisher = libFilters.selectedComicPublisher,
                selectedComicFormat = libFilters.selectedComicFormat,
                selectedFanficSites = libFilters.selectedFanficSites,
                selectedFanficRating = libFilters.selectedFanficRating,
                selectedFanficStatus = libFilters.selectedFanficStatus,
                selectedFanficMinWords = libFilters.selectedFanficMinWords,
                fanficCrossoverOnly = libFilters.fanficCrossoverOnly,
                fanficTagFilter = libFilters.fanficTagFilter,
                sort = false
            )
            when {
                activeTabEffectiveSettings.filterGroupsOnly -> emptySet()
                hideGroupsFlat -> flat.map { it.id }.toSet()
                modalState.debouncedSearchQuery.isNotBlank() -> flat.map { it.id }.toSet()
                else -> flat.filter { it.id !in visibleGroupMemberIds }.map { it.id }.toSet()
            }
        }
    }
    val selectedContainedEntryCount = remember(
        modalState.selectedGroupIds,
        modalState.selectedLibraryIds,
        allLibraryGroups,
        allLibraryGroupMemberships
    ) {
        if (modalState.selectedGroupIds.isEmpty()) 0 else {
            val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
            val membersByGroup = allLibraryGroupMemberships.groupBy { it.groupId }
            val visited = HashSet<Long>()
            val queue = ArrayDeque<Long>()
            modalState.selectedGroupIds.forEach { queue.add(it) }
            val contained = HashSet<Long>()
            while (queue.isNotEmpty()) {
                val gid = queue.removeFirst()
                if (!visited.add(gid)) continue
                membersByGroup[gid].orEmpty().forEach { contained.add(it.mediaId) }
                childrenByParent[gid].orEmpty().forEach { child ->
                    if (child.id !in visited) queue.add(child.id)
                }
            }
            contained.count { it !in modalState.selectedLibraryIds }
        }
    }
    val selectedCardsCount = modalState.selectedLibraryIds.size + modalState.selectedGroupIds.size
    val selectedTotalEntries = modalState.selectedLibraryIds.size + selectedContainedEntryCount
    val excludedFromTabCount = (activeTabFilteredItems.size - (looseItemIdsInTab.size + visibleGroupMemberIds.size)).coerceAtLeast(0)
    val collapsedExtrasCount = if (uncollapsedItemIdsInTab.isNotEmpty()) {
        (uncollapsedItemIdsInTab.size - looseItemIdsInTab.size).coerceAtLeast(0)
    } else 0
    val filteredOutCount = if (activeTab?.mediaTypeFilter == MediaType.ALL) {
        (allMediaSummaries.size - selectedTotalEntries).coerceAtLeast(0)
    } else 0
    val selectionSubtitle = remember(
        selectedCardsCount,
        modalState.selectedGroupIds.size,
        modalState.selectedLibraryIds.size,
        selectedContainedEntryCount,
        collapsedExtrasCount,
        excludedFromTabCount,
        filteredOutCount
    ) {
        if (selectedCardsCount == 0) null
        else buildList {
            val gCount = modalState.selectedGroupIds.size
            val lCount = modalState.selectedLibraryIds.size
            if (gCount > 0) {
                add("$lCount item${if (lCount == 1) "" else "s"} + $gCount group${if (gCount == 1) "" else "s"}")
                add("$selectedContainedEntryCount inside")
            } else if (collapsedExtrasCount > 0 && lCount >= looseItemIdsInTab.size + collapsedExtrasCount) {
                add("includes $collapsedExtrasCount folded season${if (collapsedExtrasCount == 1) "" else "s"}")
            }
            if (gCount > 0 && selectedTotalEntries != selectedCardsCount) {
                add("$selectedTotalEntries total entries")
            }
            if (gCount > 0 && excludedFromTabCount > 0) {
                add("$excludedFromTabCount filtered")
            } else if (activeTab?.mediaTypeFilter == MediaType.ALL && filteredOutCount > 0 && selectedCardsCount >= looseItemIdsInTab.size + topLevelGroupIdsInTab.size) {
                add("$filteredOutCount hidden/filtered")
            }
        }.takeIf { it.isNotEmpty() }?.joinToString(" \u00B7 ")
    }
    MultiSelectTopBar(
        selectedCount = selectedCardsCount,
        totalCount = looseItemIdsInTab.size + topLevelGroupIdsInTab.size,
        subtitle = selectionSubtitle,
        onSelectAll = {
            val nextLibraryIds = if (uncollapsedItemIdsInTab.isNotEmpty()) {
                looseItemIdsInTab + uncollapsedItemIdsInTab
            } else {
                looseItemIdsInTab
            }
            modalState.selectedLibraryIds = nextLibraryIds
            modalState.selectedGroupIds = topLevelGroupIdsInTab
            DebugBreadcrumbLog.record(
                category = "SELECT",
                screen = "Library",
                action = "select_all",
                after = "items=${nextLibraryIds.size}_groups=${topLevelGroupIdsInTab.size}",
                detail = "tabAll=${activeTabFilteredItems.size}_libAll=${allMediaSummaries.size}"
            )
        },
        onInvertSelection = {
            modalState.selectedLibraryIds = (modalState.selectedLibraryIds - looseItemIdsInTab) + (looseItemIdsInTab - modalState.selectedLibraryIds)
            modalState.selectedGroupIds = (modalState.selectedGroupIds - topLevelGroupIdsInTab) + (topLevelGroupIdsInTab - modalState.selectedGroupIds)
        },
        onClearSelection = {
            modalState.selectedLibraryIds = emptySet()
            modalState.selectedGroupIds = emptySet()
        },
        onExitMultiSelect = {
            modalState.isLibraryMultiSelect = false
            modalState.selectedLibraryIds = emptySet()
            modalState.selectedGroupIds = emptySet()
        }
    )
}

@Composable
internal fun LibraryTopActionHeader(
    totalTrackedCount: Int,
    selectedMediaType: MediaType,
    hasActiveChimanewFilters: Boolean,
    isSearchVisible: Boolean,
    dynamicTabs: List<LibraryGroupTab>,
    pagerState: PagerState,
    tabGridStates: MutableMap<String, LazyGridState>,
    tabListStates: MutableMap<String, LazyListState>,
    coroutineScope: CoroutineScope,
    focusManager: FocusManager,
    modalState: HomeScreenUiModalState,
    onOpenLocalBookPicker: () -> Unit,
    isScanningNewEntries: Boolean = false,
    onScanLibraryForNewEntries: () -> Unit = {},
    onCancelScanLibraryForNewEntries: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = "Library",
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                color = TextPrimary,
                letterSpacing = (-0.5).sp
            )
            Text(
                text = "$totalTrackedCount titles tracked",
                fontSize = 12.sp,
                color = TextSecondary,
                letterSpacing = 0.2.sp
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // Incremental scan: only local-book files not already in the Library are
            // added/linked. While running, the spinner button cancels the scan.
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .semantics {
                        contentDescription = if (isScanningNewEntries) {
                            "Cancel Library Scan"
                        } else {
                            "Scan Library for New Entries"
                        }
                    }
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isScanningNewEntries) AccentGold.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable {
                        if (isScanningNewEntries) {
                            onCancelScanLibraryForNewEntries()
                        } else {
                            onScanLibraryForNewEntries()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isScanningNewEntries) {
                    CircularProgressIndicator(
                        color = AccentGold,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null, // parent Box semantics owns the label (TalkBack once)
                        tint = AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenLocalBookPicker),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = "Add Local Books",
                    tint = AccentGold,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        if (selectedMediaType == MediaType.FANFICTION) {
                            modalState.fanficImportInitialTab = 0
                            modalState.fanficImportInitialUrl = ""
                            modalState.showFanficImportSheet = true
                        } else {
                            modalState.customEntryInitTitle = ""
                            modalState.customEntryInitType = if (selectedMediaType == MediaType.ALL) MediaType.NOVEL else selectedMediaType
                            modalState.showCustomEntrySheet = true
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Add Custom Entry", tint = AccentGold, modifier = Modifier.size(20.dp))
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Transparent)
                    .clickable { modalState.showLibraryFilterSheet = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = "Library Settings",
                    tint = if (hasActiveChimanewFilters) FilterActiveYellow else AccentGold,
                    modifier = Modifier.size(21.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSearchVisible) AccentGold.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable {
                        val activeKey = dynamicTabs.getOrNull(pagerState.currentPage)?.key
                        if (activeKey != null) {
                            tabGridStates[activeKey]?.let { gs -> coroutineScope.launch { gs.animateScrollToItem(0) } }
                            tabListStates[activeKey]?.let { ls -> coroutineScope.launch { ls.animateScrollToItem(0) } }
                        }
                        val nextVisible = !modalState.isSearchVisible
                        if (!nextVisible) {
                            focusManager.clearFocus(force = true)
                            modalState.searchQuery = ""
                        } else {
                            modalState.searchFocusTrigger++
                        }
                        modalState.isSearchVisible = nextVisible
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSearchVisible) Icons.Default.Close else Icons.Default.Search,
                    contentDescription = "Search",
                    tint = if (isSearchVisible) AccentGold else TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
internal fun LibraryActiveSubFilterRow(
    visible: Boolean,
    activeSubFilterPills: List<Pair<String, () -> Unit>>,
    activeMediaTabType: MediaType?,
    libFilters: HomeLibraryFilterState
) {
    AnimatedVisibility(visible = visible) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 3.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            activeSubFilterPills.forEach { (label, onClear) ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(AccentGold.copy(alpha = 0.16f))
                        .clickable(onClick = onClear)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(text = label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Remove filter", tint = AccentGold, modifier = Modifier.size(12.dp))
                }
            }
            Text(
                text = "Clear",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary,
                modifier = Modifier
                    .clickable {
                        when (activeMediaTabType) {
                            MediaType.MANGA -> libFilters.selectedMangaSubtype = "ALL"
                            MediaType.NOVEL -> libFilters.selectedNovelSubtype = "ALL"
                            MediaType.VISUAL_NOVEL -> {
                                libFilters.selectedVnOriginSubtype = "ALL"
                                libFilters.selectedVnLengthSubtype = "ALL"
                            }
                            MediaType.GAME -> {
                                libFilters.selectedGamePlatform = "ALL"
                                libFilters.selectedGameCompletion = "ALL"
                            }
                            MediaType.BOOK -> {
                                libFilters.selectedBookFormat = "ALL"
                                libFilters.selectedBookCategory = "ALL"
                            }
                            MediaType.COMIC -> {
                                libFilters.selectedComicPublisher = "ALL"
                                libFilters.selectedComicFormat = "ALL"
                            }
                            MediaType.FANFICTION -> {
                                libFilters.selectedFanficSitesRaw = ""
                                libFilters.selectedFanficRating = "ALL"
                                libFilters.selectedFanficStatus = "ALL"
                                libFilters.selectedFanficMinWords = 0
                                libFilters.fanficCrossoverOnly = false
                                libFilters.fanficTagFilter = ""
                            }
                            else -> activeSubFilterPills.forEach { it.second() }
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}
