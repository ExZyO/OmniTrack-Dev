package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.LibraryDisplayMode
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.LibraryFastScroller
import com.omnitrack.app.ui.components.LibraryGroupCardModel
import com.omnitrack.app.ui.components.LibraryGroupGridCard
import com.omnitrack.app.ui.components.LibraryGroupListRow
import com.omnitrack.app.ui.components.MediaCard
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.util.AppLogger
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryPagerPageContent(
    pageIndex: Int,
    pageTab: LibraryGroupTab,
    libraryBaseKey: List<Any?>,
    unsearchedItemsByTabKey: Map<String, List<com.omnitrack.app.data.db.dto.MediaCardSummary>>,
    viewModel: HomeViewModel,
    uiState: HomeUiState,
    libSettings: ChimanewLibrarySettings,
    pageStatus: TrackingStatus,
    posterStyle: PosterCardStyle,
    perfSettings: com.omnitrack.app.data.preferences.PerformanceSettings,
    categoryAssignments: Map<Long, Set<Long>>,
    allLibraryGroups: List<com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    groupById: Map<Long, com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    groupIdsByMediaId: Map<Long, Set<Long>>,
    orderedMembersByGroupId: Map<Long, List<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>>,
    summaryById: Map<Long, com.omnitrack.app.data.db.dto.MediaCardSummary>,
    fanficNsfwMode: com.omnitrack.app.data.model.VnNsfwFilterMode,
    libFilters: HomeLibraryFilterState,
    modalState: HomeScreenUiModalState,
    pagerState: androidx.compose.foundation.pager.PagerState,
    resolvedCols: Int,
    isDense: Boolean,
    scrollerSortMode: String,
    tabGridStates: MutableMap<String, androidx.compose.foundation.lazy.grid.LazyGridState>,
    tabListStates: MutableMap<String, LazyListState>,
    combineBooksAndNovels: Boolean = false,
    pinnedMediaIds: Set<Long> = emptySet(),
    pinnedGroupIds: Set<Long> = emptySet(),
    onItemClick: (Long) -> Unit,
    onOpenGroupDetail: (Long) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val pageGridState = remember(pageTab.key) {
        tabGridStates.getOrPut(pageTab.key) { androidx.compose.foundation.lazy.grid.LazyGridState() }
    }
    val pageListState = remember(pageTab.key) {
        tabListStates.getOrPut(pageTab.key) { LazyListState() }
    }
    val prevSearchQueryHolder = remember(pageTab.key) { arrayOf(modalState.debouncedSearchQuery) }
    val prevFilterScrollKey = remember(pageTab.key) {
        arrayOf(
            "${libSettings.sortOption}|${libSettings.sortAscending}|${libFilters.randomShuffleNonce}|${libFilters.selectedBookCategory}|${libFilters.selectedBookFormat}|${libFilters.selectedNovelSubtype}|${libFilters.selectedMangaSubtype}"
        )
    }
    LaunchedEffect(
        modalState.debouncedSearchQuery,
        libSettings.sortOption,
        libSettings.sortAscending,
        libFilters.randomShuffleNonce,
        libFilters.selectedBookCategory,
        libFilters.selectedBookFormat,
        libFilters.selectedNovelSubtype,
        libFilters.selectedMangaSubtype,
        pageTab.key
    ) {
        val currentQuery = modalState.debouncedSearchQuery
        val currentFilterKey = "${libSettings.sortOption}|${libSettings.sortAscending}|${libFilters.randomShuffleNonce}|${libFilters.selectedBookCategory}|${libFilters.selectedBookFormat}|${libFilters.selectedNovelSubtype}|${libFilters.selectedMangaSubtype}"
        if (prevSearchQueryHolder[0] != currentQuery || prevFilterScrollKey[0] != currentFilterKey) {
            prevSearchQueryHolder[0] = currentQuery
            prevFilterScrollKey[0] = currentFilterKey
            pageGridState.scrollToItem(0)
            pageListState.scrollToItem(0)
        }
    }
    val displayedItems = if (modalState.debouncedSearchQuery.isBlank()) {
        unsearchedItemsByTabKey[pageTab.key]
            ?: viewModel.cachedLibraryUnsearchedItems[pageTab.key]
            ?: remember(pageTab.key, libraryBaseKey) {
                computeLibraryTabItems(
                    allSummaries = uiState.allMediaSummaries,
                    tab = pageTab,
                    selectedStatus = pageStatus,
                    searchQuery = "",
                    libSettings = libSettings,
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
                    randomShuffleNonce = libFilters.randomShuffleNonce
                )
            }
    } else {
        remember(pageTab.key, modalState.debouncedSearchQuery, libraryBaseKey) {
            computeLibraryTabItems(
                allSummaries = uiState.allMediaSummaries,
                tab = pageTab,
                selectedStatus = pageStatus,
                searchQuery = modalState.debouncedSearchQuery,
                libSettings = libSettings,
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
                randomShuffleNonce = libFilters.randomShuffleNonce
            )
        }
    }

    val (pageGroupModels, pageLooseItems) = remember(
        displayedItems,
        allLibraryGroups,
        orderedMembersByGroupId,
        groupIdsByMediaId,
        summaryById,
        modalState.debouncedSearchQuery,
        libSettings.filterGroupsOnly,
        libSettings.filterHideGroups,
        libSettings.sortOption,
        libSettings.sortAscending,
        pageStatus,
        libSettings.filterStarted,
        libSettings.filterCompleted,
        libSettings.filterUnread,
        libSettings.filterRated,
        libSettings.filterFavorite,
        libSettings.filterLocalEpubsOnly,
        libSettings.filterMediaTypes,
        libSettings.filterTrackers,
        libSettings.filterIncludeCategoryIds,
        libSettings.filterExcludeCategoryIds,
        pageTab.key,
        pinnedMediaIds,
        pinnedGroupIds
    ) {
        val isAllTab = pageTab.key == "ALL" || pageTab.key.endsWith("_ALL")
        val q = modalState.debouncedSearchQuery.trim().lowercase()
        val hasActiveFilter = pageStatus != TrackingStatus.ALL ||
            libSettings.filterStarted != TriStateFilter.OFF ||
            libSettings.filterCompleted != TriStateFilter.OFF ||
            libSettings.filterUnread != TriStateFilter.OFF ||
            libSettings.filterRated != TriStateFilter.OFF ||
            libSettings.filterFavorite != TriStateFilter.OFF ||
            libSettings.filterLocalEpubsOnly ||
            libSettings.filterMediaTypes.isNotEmpty() ||
            libSettings.filterTrackers.isNotEmpty() ||
            libSettings.filterIncludeCategoryIds.isNotEmpty() ||
            libSettings.filterExcludeCategoryIds.isNotEmpty()
        val visibleItemIds = displayedItems.mapTo(HashSet()) { it.id }
        // Category-scoped membership IDs so searching by group name never leaks groups
        // that contain zero entries belonging to the active category tab.
        val tabScopedItemIds = (unsearchedItemsByTabKey[pageTab.key] ?: displayedItems).mapTo(HashSet()) { it.id }

        val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
        fun collectAllMembers(gid: Long, seen: MutableSet<Long>, out: MutableList<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>) {
            if (!seen.add(gid)) return
            orderedMembersByGroupId[gid].orEmpty().forEach { out.add(it) }
            childrenByParent[gid].orEmpty().forEach { child -> collectAllMembers(child.id, seen, out) }
        }
        val hideGroupsFlat = libSettings.filterHideGroups ||
            (libSettings.filterFavorite == TriStateFilter.INCLUDE && !libSettings.filterGroupsOnly)
        val rawModels = if (hideGroupsFlat) emptyList() else allLibraryGroups.filter { it.parentGroupId == null }.mapNotNull { g ->
            val rawMembers = ArrayList<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>()
            collectAllMembers(g.id, HashSet(), rawMembers)
            val members = rawMembers.distinctBy { it.mediaId }
            val matchingMembersInTab = members.filter { it.mediaId in visibleItemIds }
            val hasAnyMemberInCategory = isAllTab || members.any { it.mediaId in tabScopedItemIds }
            val nameMatchesQuery = q.isNotEmpty() && g.name.lowercase().contains(q) && hasAnyMemberInCategory
            val showInTab = if (q.isNotEmpty()) {
                nameMatchesQuery || matchingMembersInTab.isNotEmpty()
            } else if (hasActiveFilter) {
                matchingMembersInTab.isNotEmpty()
            } else {
                matchingMembersInTab.isNotEmpty() || (isAllTab && members.isEmpty())
            }
            if (!showInTab) {
                null
            } else {
                val orderedCoverMembers = if (matchingMembersInTab.isNotEmpty() && (!isAllTab || hasActiveFilter || q.isNotEmpty())) matchingMembersInTab else members
                val customCover = g.customCoverPath?.takeIf { it.isNotBlank() }
                val previewSummaries = orderedCoverMembers.mapNotNull { m -> summaryById[m.mediaId] }.take(if (customCover != null) 5 else 4)
                val basePreviewItems = previewSummaries.map { s ->
                    com.omnitrack.app.ui.components.LibraryGroupPreviewItem(
                        coverUrl = com.omnitrack.app.data.artwork.ArtworkModelResolver.preferredCover(s).takeIf { it.isNotBlank() },
                        title = s.title,
                        author = s.bookAuthor,
                        mediaType = s.mediaType,
                        isCustomEntry = s.isCustomEntry,
                        localEpubUri = s.localEpubUri,
                        platform = s.platform,
                        fanficFandom = s.fanficPrimaryFandom,
                        fanficSiteCode = s.fanficSourceSite,
                        fanficRating = s.fanficRating,
                        fanficWordCount = s.fanficWordCount,
                        fanficIsCrossover = s.fanficIsCrossover
                    )
                }
                val previewItems = if (customCover != null) {
                    val customLead = com.omnitrack.app.ui.components.LibraryGroupPreviewItem(
                        coverUrl = customCover,
                        title = g.name,
                        mediaType = previewSummaries.firstOrNull()?.mediaType ?: MediaType.BOOK
                    )
                    (listOf(customLead) + basePreviewItems.filter { it.coverUrl != customCover }).take(4)
                } else {
                    basePreviewItems
                }
                val previewCovers = previewItems.mapNotNull { it.coverUrl }
                val countForTab = if (isAllTab && !hasActiveFilter && q.isEmpty()) members.size else matchingMembersInTab.size
                LibraryGroupCardModel(
                    groupId = g.id,
                    name = g.name,
                    itemCount = countForTab,
                    previewCoverUrls = previewCovers,
                    updatedAtMs = g.updatedAtMs,
                    previewItems = previewItems,
                    isPinned = g.id in pinnedGroupIds
                )
            }
        }
        val sortedModels = when (libSettings.sortOption) {
            LibrarySortOption.ALPHA -> if (libSettings.sortAscending) rawModels.sortedBy { it.name.lowercase() } else rawModels.sortedByDescending { it.name.lowercase() }
            LibrarySortOption.TOTAL -> if (libSettings.sortAscending) rawModels.sortedBy { it.itemCount } else rawModels.sortedByDescending { it.itemCount }
            else -> if (libSettings.sortAscending) rawModels.sortedBy { it.updatedAtMs } else rawModels.sortedByDescending { it.updatedAtMs }
        }
        val (pinnedGrps, unpinnedGrps) = sortedModels.partition { it.isPinned }
        val models = pinnedGrps + unpinnedGrps

        val rawLoose = when {
            libSettings.filterGroupsOnly -> emptyList()
            hideGroupsFlat -> displayedItems
            q.isNotEmpty() -> displayedItems
            else -> displayedItems.filter { groupIdsByMediaId[it.id].isNullOrEmpty() }
        }
        val (pinnedLoose, unpinnedLoose) = rawLoose.partition { it.id in pinnedMediaIds }
        val loose = pinnedLoose + unpinnedLoose
        models to loose
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!perfSettings.disableCardAnimations) {
                    Modifier.graphicsLayer {
                        val pageOffset = (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                        val kinematicScale = (1f - (abs(pageOffset) * 0.035f)).coerceIn(0.965f, 1f)
                        scaleX = kinematicScale
                        scaleY = kinematicScale
                    }
                } else Modifier
            )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (combineBooksAndNovels && pageTab.mediaTypeFilter == MediaType.BOOK) {
                val allSubKeys = listOf("BOOK", "LIGHT_NOVEL", "WEB_NOVEL")
                val activeSet = remember(libFilters.selectedBookCategory) {
                    if (libFilters.selectedBookCategory == "ALL") emptySet()
                    else libFilters.selectedBookCategory.split(",").filter { it.isNotBlank() && it != "ALL" }.toSet()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All",
                        "BOOK" to "Books",
                        "LIGHT_NOVEL" to "Light Novels",
                        "WEB_NOVEL" to "Web Novels"
                    ).forEach { (key, label) ->
                        val selected = if (key == "ALL") activeSet.isEmpty() else key in activeSet
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) AccentGold else Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    if (key == "ALL") {
                                        libFilters.selectedBookCategory = "ALL"
                                    } else {
                                        val next = if (key in activeSet) activeSet - key else activeSet + key
                                        libFilters.selectedBookCategory = if (next.isEmpty() || next.size == allSubKeys.size) {
                                            "ALL"
                                        } else {
                                            allSubKeys.filter { it in next }.joinToString(",")
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (selected) OnAccentColor else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        if (pageGroupModels.isEmpty() && pageLooseItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Icon(imageVector = Icons.Outlined.VideoLibrary, contentDescription = null, tint = TextMuted, modifier = Modifier.size(48.dp))
                    Text(
                        text = when {
                            modalState.searchQuery.isNotEmpty() -> "No results matching \"${modalState.searchQuery}\""
                            libSettings.filterGroupsOnly -> "No groups match this view"
                            uiState.allMediaSummaries.isEmpty() -> "Your library is empty"
                            else -> "No items in ${pageTab.label}"
                        },
                        color = TextPrimary.copy(alpha = 0.85f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (modalState.searchQuery.isEmpty() && uiState.allMediaSummaries.isEmpty()) {
                        Text(
                            text = "Add titles from Discover or import from a tracker in Settings",
                            color = TextMuted,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else if (libSettings.displayMode == LibraryDisplayMode.LIST) {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = pageListState,
                    contentPadding = PaddingValues(start = 16.dp, end = 20.dp, top = 6.dp, bottom = if (modalState.isLibraryMultiSelect) 128.dp else 112.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (pageGroupModels.isNotEmpty()) {
                        items(items = pageGroupModels, key = { "lib_grp_list_${it.groupId}" }, contentType = { "library_group_row" }) { grp ->
                            val isGrpSelected = grp.groupId in modalState.selectedGroupIds
                            LibraryGroupListRow(
                                group = grp,
                                style = libSettings.groupCardStyle,
                                isSelectionMode = modalState.isLibraryMultiSelect,
                                isSelected = isGrpSelected,
                                onClick = {
                                    if (modalState.isLibraryMultiSelect) {
                                        modalState.selectedGroupIds = if (isGrpSelected) {
                                            modalState.selectedGroupIds - grp.groupId
                                        } else {
                                            modalState.selectedGroupIds + grp.groupId
                                        }
                                    } else {
                                        focusManager.clearFocus(force = true)
                                        onOpenGroupDetail(grp.groupId)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    modalState.isLibraryMultiSelect = true
                                    modalState.selectedGroupIds = if (isGrpSelected) {
                                        modalState.selectedGroupIds - grp.groupId
                                    } else {
                                        modalState.selectedGroupIds + grp.groupId
                                    }
                                }
                            )
                        }
                    }
                    items(items = pageLooseItems, key = { "lib_list_${it.id}" }, contentType = { "library_list_row" }) { item ->
                        val isItemSelected = item.id in modalState.selectedLibraryIds
                        LibraryListRow(
                            item = item,
                            showQuickProgressButton = libSettings.showQuickContinue && !modalState.isLibraryMultiSelect,
                            showRemainingBadge = libSettings.showRemainingBadge,
                            showProgressBadge = libSettings.showProgressBadge,
                            showTypeBadge = libSettings.showTypeBadge,
                            showScoreBadge = libSettings.showScoreBadge,
                            isSelectionMode = modalState.isLibraryMultiSelect,
                            isSelected = isItemSelected,
                            isPinned = item.id in pinnedMediaIds,
                            groupBadgeLabel = if (modalState.debouncedSearchQuery.isNotBlank()) {
                                groupIdsByMediaId[item.id]?.mapNotNull { gid -> groupById[gid]?.name }?.takeIf { it.isNotEmpty() }?.joinToString(" • ")
                            } else null,
                            onClick = {
                                if (modalState.isLibraryMultiSelect) {
                                    modalState.selectedLibraryIds = if (isItemSelected) modalState.selectedLibraryIds - item.id else modalState.selectedLibraryIds + item.id
                                } else {
                                    focusManager.clearFocus(force = true)
                                    AppLogger.i("HomeScreen", "Tapped list item: ${item.title} (id: ${item.id})")
                                    com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder.setSiblings(pageLooseItems.map { it.id })
                                    onItemClick(item.id)
                                }
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                modalState.isLibraryMultiSelect = true
                                modalState.selectedLibraryIds = if (isItemSelected) modalState.selectedLibraryIds - item.id else modalState.selectedLibraryIds + item.id
                            },
                            onQuickProgress = {
                                AppLogger.i("HomeScreen", "+ progress tapped for: ${item.title}")
                                viewModel.incrementProgress(item)
                            }
                        )
                    }
                }
                LibraryFastScroller(items = pageLooseItems, sortMode = scrollerSortMode, listState = pageListState, columnsCount = 1, headerItemCount = pageGroupModels.size)
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    state = pageGridState,
                    columns = GridCells.Fixed(resolvedCols),
                    contentPadding = PaddingValues(
                        start = if (isDense) 12.dp else 14.dp,
                        end = if (isDense) 14.dp else 16.dp,
                        top = 6.dp,
                        bottom = if (modalState.isLibraryMultiSelect) 128.dp else 112.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (isDense) 7.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isDense) 10.dp else 14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (pageGroupModels.isNotEmpty()) {
                        itemsIndexed(items = pageGroupModels, key = { _, grp -> "lib_grp_grid_${grp.groupId}" }, contentType = { _, _ -> "library_group_card" }) { _, grp ->
                            val isGrpSelected = grp.groupId in modalState.selectedGroupIds
                            LibraryGroupGridCard(
                                group = grp,
                                style = libSettings.groupCardStyle,
                                isSelectionMode = modalState.isLibraryMultiSelect,
                                isSelected = isGrpSelected,
                                onClick = {
                                    if (modalState.isLibraryMultiSelect) {
                                        modalState.selectedGroupIds = if (isGrpSelected) {
                                            modalState.selectedGroupIds - grp.groupId
                                        } else {
                                            modalState.selectedGroupIds + grp.groupId
                                        }
                                    } else {
                                        focusManager.clearFocus(force = true)
                                        onOpenGroupDetail(grp.groupId)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    modalState.isLibraryMultiSelect = true
                                    modalState.selectedGroupIds = if (isGrpSelected) {
                                        modalState.selectedGroupIds - grp.groupId
                                    } else {
                                        modalState.selectedGroupIds + grp.groupId
                                    }
                                }
                            )
                        }
                    }
                    itemsIndexed(items = pageLooseItems, key = { _, item -> item.id }, contentType = { _, _ -> "library_grid_card" }) { _, item ->
                        val isItemSelected = item.id in modalState.selectedLibraryIds
                        MediaCard(
                            item = item,
                            isSelectionMode = modalState.isLibraryMultiSelect,
                            isSelected = isItemSelected,
                            cornerRadiusDp = if (isDense) minOf(posterStyle.cornerRadiusDp, 8) else posterStyle.cornerRadiusDp,
                            isLandscape = posterStyle.isLandscape,
                            hideLabels = posterStyle.hideLabels,
                            cardDepthEnabled = posterStyle.cardDepthEnabled && posterStyle.cardDepthPostersEnabled,
                            cardDepthEdgeStrength = posterStyle.cardDepthEdgeStrength.toFloat(),
                            cardDepthSheenStrength = posterStyle.cardDepthSheenStrength.toFloat(),
                            cardDepthEdgeCoverage = posterStyle.cardDepthEdgeCoverage.toFloat(),
                            badgeText = if (modalState.debouncedSearchQuery.isNotBlank()) {
                                groupIdsByMediaId[item.id]?.mapNotNull { gid -> groupById[gid]?.name }?.takeIf { it.isNotEmpty() }?.joinToString(" • ")
                            } else null,
                            showQuickProgressButton = libSettings.showQuickContinue && !modalState.isLibraryMultiSelect,
                            showLandscapeClearlogo = posterStyle.alwaysShowLandscapeClearlogo,
                            displayMode = libSettings.displayMode,
                            showRemainingBadge = libSettings.showRemainingBadge,
                            showProgressBadge = libSettings.showProgressBadge,
                            showTypeBadge = libSettings.showTypeBadge,
                            showScoreBadge = libSettings.showScoreBadge,
                            isDenseGrid = isDense,
                            isPinned = item.id in pinnedMediaIds,
                            onCardClick = {
                                if (modalState.isLibraryMultiSelect) {
                                    modalState.selectedLibraryIds = if (isItemSelected) modalState.selectedLibraryIds - item.id else modalState.selectedLibraryIds + item.id
                                } else {
                                    focusManager.clearFocus(force = true)
                                    AppLogger.i("HomeScreen", "Tapped card: ${item.title} (id: ${item.id})")
                                    com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder.setSiblings(pageLooseItems.map { it.id })
                                    onItemClick(item.id)
                                }
                            },
                            onCardLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                modalState.isLibraryMultiSelect = true
                                modalState.selectedLibraryIds = if (isItemSelected) modalState.selectedLibraryIds - item.id else modalState.selectedLibraryIds + item.id
                            },
                            onQuickProgress = {
                                AppLogger.i("HomeScreen", "+1 progress tapped for: ${item.title}")
                                viewModel.incrementProgress(item)
                            }
                        )
                    }
                }
                LibraryFastScroller(items = pageLooseItems, sortMode = scrollerSortMode, gridState = pageGridState, columnsCount = resolvedCols, headerItemCount = pageGroupModels.size)
            }
        }
            }
        }
    }
}

