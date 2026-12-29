package com.omnitrack.app.ui.screens.home

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.LibraryDisplayMode
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.AddToLibraryOrganizeSheet
import com.omnitrack.app.ui.components.ArtworkPickerBottomSheet
import com.omnitrack.app.ui.components.LibraryGroupCardModel
import com.omnitrack.app.ui.components.LibraryGroupPreviewItem
import com.omnitrack.app.ui.components.MultiSelectBottomActionDock
import com.omnitrack.app.ui.components.MultiSelectCategoriesSheet
import com.omnitrack.app.ui.components.MultiSelectTopBar
import com.omnitrack.app.ui.screens.detail.components.powerampPullDownToBack
import com.omnitrack.app.ui.screens.home.views.GroupOptionsSheet
import com.omnitrack.app.ui.theme.AmoledBlack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryGroupDetailScreen(
    groupId: Long,
    viewModel: HomeViewModel,
    onBack: () -> Unit,
    onItemClick: (Long) -> Unit,
    onGroupClick: (Long) -> Unit = {},
    onNavigateToManageCategories: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val prefManager = remember(context) {
        (context.applicationContext as OmniTrackApplication).preferenceManager
    }

    val allGroups by viewModel.allLibraryGroups.collectAsState()
    val allMemberships by viewModel.allLibraryGroupMemberships.collectAsState()
    val allCategories by viewModel.allCategories.collectAsState()
    val categoryAssignments by prefManager.categoryAssignments.collectAsState(initial = PreferenceManager.cachedCategoryAssignments)
    val homeUiState by viewModel.uiState.collectAsState()
    val groupGlobalDefaults by prefManager.groupGlobalDefaults.collectAsState(
        initial = PreferenceManager.cachedGroupGlobalDefaults
    )
    val perGroupViewSettings by prefManager.perGroupViewSettings.collectAsState(
        initial = PreferenceManager.cachedPerGroupViewSettings
    )
    val posterStyle by prefManager.posterCardStyle.collectAsState(initial = PosterCardStyle())
    val libSettings by prefManager.chimanewLibrarySettings.collectAsState(initial = PreferenceManager.cachedChimanewLibrarySettings)
    val pinnedMediaIds by prefManager.pinnedMediaIds.collectAsState(initial = PreferenceManager.cachedPinnedMediaIds)
    val pinnedGroupIds by prefManager.pinnedGroupIds.collectAsState(initial = PreferenceManager.cachedPinnedGroupIds)
    val isCurrentGroupPinned = groupId in pinnedGroupIds

    val hasCustomOverride = remember(perGroupViewSettings, groupId) {
        perGroupViewSettings[groupId]?.overridesDisplayLayout == true
    }
    val effectiveSettings = remember(perGroupViewSettings, groupGlobalDefaults, groupId) {
        perGroupViewSettings[groupId]?.resolveWithGlobalDefaults(groupGlobalDefaults) ?: groupGlobalDefaults
    }
    val effectiveDisplayMode = effectiveSettings.resolvedDisplayMode()
    var lastNonListDisplayMode by rememberSaveable(groupId) {
        mutableStateOf(
            if (effectiveDisplayMode == LibraryDisplayMode.LIST) LibraryDisplayMode.COMFORTABLE_GRID.name
            else effectiveDisplayMode.name
        )
    }
    LaunchedEffect(effectiveDisplayMode) {
        if (effectiveDisplayMode != LibraryDisplayMode.LIST) {
            lastNonListDisplayMode = effectiveDisplayMode.name
        }
    }

    val group = remember(allGroups, groupId) { allGroups.firstOrNull { it.id == groupId } }
    val childGroups = remember(allGroups, groupId) {
        allGroups.filter { it.parentGroupId == groupId }.sortedBy { it.name.lowercase() }
    }
    val memberItems = remember(homeUiState.allMediaSummaries, allMemberships, groupId) {
        val summaryById = homeUiState.allMediaSummaries.associateBy { it.id }
        allMemberships
            .filter { it.groupId == groupId }
            .sortedWith(compareBy({ it.sortOrder }, { it.addedAtMs }))
            .mapNotNull { m -> summaryById[m.mediaId] }
    }

    var isSearchVisible by rememberSaveable(groupId) { mutableStateOf(false) }
    var searchFocusTrigger by remember { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable(groupId) { mutableStateOf("") }
    var debouncedSearchQuery by rememberSaveable(groupId) { mutableStateOf("") }
    var randomShuffleNonce by rememberSaveable(groupId) { mutableIntStateOf(0) }

    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(searchQuery) {
        if (searchQuery == debouncedSearchQuery) return@LaunchedEffect
        delay(if (searchQuery.isBlank()) 45L else 120L)
        debouncedSearchQuery = searchQuery
    }
    LaunchedEffect(searchFocusTrigger) {
        if (searchFocusTrigger > 0 && isSearchVisible) {
            delay(120)
            try {
                searchFocusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    val matchesGroupFilters: (MediaCardSummary, Boolean) -> Boolean = remember(effectiveSettings, debouncedSearchQuery) {
        val statusFilter = runCatching { TrackingStatus.valueOf(effectiveSettings.selectedStatus) }
            .getOrDefault(TrackingStatus.ALL)
        val fStarted = TriStateFilter.fromName(effectiveSettings.filterStarted)
        val fCompleted = TriStateFilter.fromName(effectiveSettings.filterCompleted)
        val fUnread = TriStateFilter.fromName(effectiveSettings.filterUnread)
        val fRated = TriStateFilter.fromName(effectiveSettings.filterRated)
        val fFavorite = TriStateFilter.fromName(effectiveSettings.filterFavorite)
        val q = debouncedSearchQuery.trim()
        val mediaTypes = effectiveSettings.filterMediaTypes
        val trackers = effectiveSettings.filterTrackers
        { item: MediaCardSummary, includeSearch: Boolean ->
            evaluateGroupMemberFilter(
                item = item,
                includeSearch = includeSearch,
                q = q,
                statusFilter = statusFilter,
                filterMediaTypes = mediaTypes,
                filterTrackers = trackers,
                fStarted = fStarted,
                fCompleted = fCompleted,
                fUnread = fUnread,
                fRated = fRated,
                fFavorite = fFavorite
            )
        }
    }

    val hasAnyNonSearchFilter = remember(effectiveSettings) {
        effectiveSettings.selectedStatus != TrackingStatus.ALL.name ||
            effectiveSettings.filterMediaTypes.isNotEmpty() ||
            effectiveSettings.filterTrackers.isNotEmpty() ||
            effectiveSettings.filterStarted != TriStateFilter.OFF.name ||
            effectiveSettings.filterCompleted != TriStateFilter.OFF.name ||
            effectiveSettings.filterUnread != TriStateFilter.OFF.name ||
            effectiveSettings.filterRated != TriStateFilter.OFF.name ||
            effectiveSettings.filterFavorite != TriStateFilter.OFF.name
    }

    val childGroupModels = remember(
        childGroups,
        allGroups,
        allMemberships,
        homeUiState.allMediaSummaries,
        matchesGroupFilters,
        hasAnyNonSearchFilter,
        debouncedSearchQuery,
        effectiveSettings.sortOption,
        effectiveSettings.sortAscending,
        pinnedGroupIds
    ) {
        if (childGroups.isEmpty()) emptyList()
        else {
            val summaryById = homeUiState.allMediaSummaries.associateBy { it.id }
            val membersByGid = allMemberships.groupBy { it.groupId }
            val childrenByParent = allGroups.groupBy { it.parentGroupId }
            val q = debouncedSearchQuery.trim()
            val filterActive = hasAnyNonSearchFilter || q.isNotBlank()
            val models = childGroups.mapNotNull { cg ->
                val collectedIds = ArrayList<Long>()
                val seen = HashSet<Long>()
                val queue = ArrayDeque<Long>()
                queue.add(cg.id)
                while (queue.isNotEmpty()) {
                    val gid = queue.removeFirst()
                    if (!seen.add(gid)) continue
                    membersByGid[gid].orEmpty().sortedBy { it.sortOrder }.forEach { collectedIds.add(it.mediaId) }
                    childrenByParent[gid].orEmpty().forEach { child ->
                        if (child.id !in seen) queue.add(child.id)
                    }
                }
                val distinctIds = collectedIds.distinct()
                val allSummaries = distinctIds.mapNotNull { summaryById[it] }
                val matchingSummaries = if (filterActive) {
                    allSummaries.filter { matchesGroupFilters(it, true) }
                } else {
                    allSummaries
                }
                val nameMatches = q.isNotBlank() && cg.name.contains(q, ignoreCase = true)
                if (filterActive && matchingSummaries.isEmpty() && !nameMatches) {
                    return@mapNotNull null
                }
                val displayedSummaries = if (filterActive && matchingSummaries.isNotEmpty()) matchingSummaries else allSummaries
                val customSubCover = cg.customCoverPath?.takeIf { it.isNotBlank() }
                val previewSummaries = displayedSummaries.take(if (customSubCover != null) 5 else 4)
                val basePreviewItems = previewSummaries.map { s ->
                    LibraryGroupPreviewItem(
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
                val previewItems = if (customSubCover != null) {
                    val lead = LibraryGroupPreviewItem(
                        coverUrl = customSubCover,
                        title = cg.name,
                        mediaType = previewSummaries.firstOrNull()?.mediaType ?: MediaType.BOOK
                    )
                    (listOf(lead) + basePreviewItems.filter { it.coverUrl != customSubCover }).take(4)
                } else {
                    basePreviewItems
                }
                LibraryGroupCardModel(
                    groupId = cg.id,
                    name = cg.name,
                    itemCount = if (filterActive && matchingSummaries.isNotEmpty()) matchingSummaries.size else if (filterActive && nameMatches) allSummaries.size else distinctIds.size,
                    previewCoverUrls = previewItems.mapNotNull { it.coverUrl },
                    updatedAtMs = cg.updatedAtMs,
                    previewItems = previewItems,
                    isPinned = cg.id in pinnedGroupIds
                )
            }
            val asc = effectiveSettings.sortAscending
            val sortedModels = when (effectiveSettings.sortOption) {
                LibrarySortOption.RECENT.name -> if (asc) models.sortedBy { it.updatedAtMs } else models.sortedByDescending { it.updatedAtMs }
                LibrarySortOption.ALPHA.name, "CUSTOM_ORDER" -> if (asc) models.sortedBy { it.name.lowercase() } else models.sortedByDescending { it.name.lowercase() }
                else -> models
            }
            val (pinnedSub, unpinnedSub) = sortedModels.partition { it.isPinned }
            pinnedSub + unpinnedSub
        }
    }

    val availableMediaTypes = remember(memberItems, childGroups, allGroups, allMemberships, homeUiState.allMediaSummaries) {
        val summaryById = homeUiState.allMediaSummaries.associateBy { it.id }
        val membersByGid = allMemberships.groupBy { it.groupId }
        val childrenByParent = allGroups.groupBy { it.parentGroupId }
        val types = LinkedHashSet<MediaType>()
        memberItems.forEach { types.add(it.mediaType) }
        val seen = HashSet<Long>()
        val queue = ArrayDeque<Long>()
        childGroups.forEach { queue.add(it.id) }
        while (queue.isNotEmpty()) {
            val gid = queue.removeFirst()
            if (!seen.add(gid)) continue
            membersByGid[gid].orEmpty().forEach { m -> summaryById[m.mediaId]?.mediaType?.let { types.add(it) } }
            childrenByParent[gid].orEmpty().forEach { child ->
                if (child.id !in seen) queue.add(child.id)
            }
        }
        types.toList()
    }

    val displayedMembers = remember(memberItems, matchesGroupFilters, effectiveSettings, randomShuffleNonce, pinnedMediaIds) {
        val filtered = memberItems.filter { item -> matchesGroupFilters(item, true) }

        val asc = effectiveSettings.sortAscending
        val sorted = when (effectiveSettings.sortOption) {
            "CUSTOM_ORDER" -> if (asc) filtered else filtered.reversed()
            else -> when (LibrarySortOption.fromName(effectiveSettings.sortOption)) {
                LibrarySortOption.ALPHA -> {
                    val base = filtered.sortedBy { it.title.lowercase() }
                    if (asc) base else base.reversed()
                }
                LibrarySortOption.COMMUNITY_RATING -> {
                    if (asc) {
                        filtered.sortedWith(compareBy<MediaCardSummary> { primaryCommunityRating(it) }.thenByDescending { it.lastUpdated })
                    } else {
                        filtered.sortedWith(compareByDescending<MediaCardSummary> { primaryCommunityRating(it) }.thenByDescending { it.lastUpdated })
                    }
                }
                LibrarySortOption.MY_RATING -> {
                    val rated = filtered.filter { (it.userRating ?: 0f) > 0f }
                    val unrated = filtered.filter { (it.userRating ?: 0f) <= 0f }
                    val sortedRated = if (asc) {
                        rated.sortedWith(compareBy<MediaCardSummary> { it.userRating ?: 0f }.thenByDescending { it.lastUpdated })
                    } else {
                        rated.sortedWith(compareByDescending<MediaCardSummary> { it.userRating ?: 0f }.thenByDescending { it.lastUpdated })
                    }
                    sortedRated + unrated.sortedByDescending { it.lastUpdated }
                }
                LibrarySortOption.TOTAL -> {
                    if (asc) filtered.sortedBy { it.totalProgress ?: 0.0 }
                    else filtered.sortedByDescending { it.totalProgress ?: 0.0 }
                }
                LibrarySortOption.REMAINING -> {
                    val rem: (MediaCardSummary) -> Double = {
                        val tot = it.totalProgress ?: 0.0
                        if (tot > it.currentProgress) tot - it.currentProgress else 0.0
                    }
                    if (asc) filtered.sortedBy(rem) else filtered.sortedByDescending(rem)
                }
                LibrarySortOption.PROGRESS -> {
                    val frac: (MediaCardSummary) -> Double = {
                        val tot = it.totalProgress ?: 0.0
                        if (tot > 0.0) (it.currentProgress / tot).coerceIn(0.0, 1.0) else 0.0
                    }
                    if (asc) filtered.sortedBy(frac) else filtered.sortedByDescending(frac)
                }
                LibrarySortOption.RANDOM -> {
                    val seed = randomShuffleNonce.toLong() * 31337L + filtered.size.toLong() * 1337L + if (asc) 1L else 2L
                    filtered.shuffled(java.util.Random(seed))
                }
                LibrarySortOption.RECENT -> {
                    if (asc) filtered.sortedBy { it.lastUpdated } else filtered.sortedByDescending { it.lastUpdated }
                }
            }
        }
        val (pinnedEntries, unpinnedEntries) = sorted.partition { it.id in pinnedMediaIds }
        pinnedEntries + unpinnedEntries
    }

    val hasActiveFilters = remember(effectiveSettings) {
        effectiveSettings.selectedStatus != TrackingStatus.ALL.name ||
            effectiveSettings.filterStarted != TriStateFilter.OFF.name ||
            effectiveSettings.filterCompleted != TriStateFilter.OFF.name ||
            effectiveSettings.filterUnread != TriStateFilter.OFF.name ||
            effectiveSettings.filterRated != TriStateFilter.OFF.name ||
            effectiveSettings.filterFavorite != TriStateFilter.OFF.name ||
            effectiveSettings.filterMediaTypes.isNotEmpty() ||
            effectiveSettings.filterTrackers.isNotEmpty()
    }

    var isReorderMode by remember { mutableStateOf(false) }
    var isMultiSelect by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    var selectedChildGroupIds by remember { mutableStateOf(emptySet<Long>()) }
    var showGroupOptionsSheet by remember { mutableStateOf(false) }
    var showMultiSelectCategoriesSheet by remember { mutableStateOf(false) }
    var showBatchGroupsSheet by remember { mutableStateOf(false) }
    var artworkPickerMediaId by remember { mutableStateOf<Long?>(null) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showCoverPickerSheet by remember { mutableStateOf(false) }
    var showNewSubgroupDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAddEntriesSheet by remember { mutableStateOf(false) }

    LaunchedEffect(memberItems, childGroups) {
        val valid = memberItems.mapTo(HashSet()) { it.id }
        val trimmed = selectedIds.intersect(valid)
        if (trimmed != selectedIds) selectedIds = trimmed
        val validChildGroups = childGroups.mapTo(HashSet()) { it.id }
        val trimmedGroups = selectedChildGroupIds.intersect(validChildGroups)
        if (trimmedGroups != selectedChildGroupIds) selectedChildGroupIds = trimmedGroups
        if (trimmed.isEmpty() && trimmedGroups.isEmpty() && isMultiSelect) isMultiSelect = false
    }

    BackHandler(enabled = isMultiSelect || isReorderMode || isSearchVisible) {
        when {
            isMultiSelect -> {
                isMultiSelect = false
                selectedIds = emptySet()
                selectedChildGroupIds = emptySet()
            }
            isReorderMode -> isReorderMode = false
            isSearchVisible -> {
                focusManager.clearFocus(force = true)
                searchQuery = ""
                isSearchVisible = false
            }
        }
    }

    val mainGridState = rememberLazyGridState()
    val mainListState = rememberLazyListState()
    val prevGroupSortKey = remember(groupId) {
        arrayOf("${effectiveSettings.sortOption}|${effectiveSettings.sortAscending}|$randomShuffleNonce|$debouncedSearchQuery")
    }
    LaunchedEffect(
        effectiveSettings.sortOption,
        effectiveSettings.sortAscending,
        randomShuffleNonce,
        debouncedSearchQuery,
        groupId
    ) {
        val nextKey = "${effectiveSettings.sortOption}|${effectiveSettings.sortAscending}|$randomShuffleNonce|$debouncedSearchQuery"
        if (prevGroupSortKey[0] != nextKey) {
            prevGroupSortKey[0] = nextKey
            mainGridState.scrollToItem(0)
            mainListState.scrollToItem(0)
        }
    }
    val isMainContentAtTop = {
        if (effectiveDisplayMode != LibraryDisplayMode.LIST) {
            !mainGridState.canScrollBackward
        } else {
            !mainListState.canScrollBackward
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .powerampPullDownToBack(
                isAtTop = { !isMultiSelect && !isReorderMode && !isSearchVisible && isMainContentAtTop() },
                onBack = onBack
            )
            .background(AmoledBlack)
            .statusBarsPadding()
            .imePadding()
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (!isMultiSelect) Modifier.navigationBarsPadding() else Modifier)
    ) {
        // Header (or Multi-Select Top Bar)
        if (isMultiSelect) {
            MultiSelectTopBar(
                selectedCount = selectedIds.size + selectedChildGroupIds.size,
                totalCount = displayedMembers.size + childGroupModels.size,
                onSelectAll = {
                    selectedIds = displayedMembers.map { it.id }.toSet()
                    selectedChildGroupIds = childGroupModels.map { it.groupId }.toSet()
                },
                onInvertSelection = {
                    val allIds = displayedMembers.map { it.id }.toSet()
                    selectedIds = (selectedIds - allIds) + (allIds - selectedIds)
                    val allGids = childGroupModels.map { it.groupId }.toSet()
                    selectedChildGroupIds = (selectedChildGroupIds - allGids) + (allGids - selectedChildGroupIds)
                },
                onClearSelection = {
                    selectedIds = emptySet()
                    selectedChildGroupIds = emptySet()
                },
                onExitMultiSelect = {
                    isMultiSelect = false
                    selectedIds = emptySet()
                    selectedChildGroupIds = emptySet()
                }
            )
        } else {
            LibraryGroupTopBar(
                groupName = group?.name,
                hasGroup = group != null,
                isGroupPinned = isCurrentGroupPinned,
                isReorderMode = isReorderMode,
                displayedCount = displayedMembers.size,
                totalCount = memberItems.size,
                isSearchVisible = isSearchVisible,
                hasActiveFilters = hasActiveFilters,
                effectiveDisplayMode = effectiveDisplayMode,
                showOverflowMenu = showOverflowMenu,
                onBackOrExitReorder = { if (isReorderMode) isReorderMode = false else onBack() },
                onExitReorder = { isReorderMode = false },
                onTitleRenameClick = { showRenameDialog = true },
                onToggleSearch = {
                    val next = !isSearchVisible
                    if (!next) {
                        focusManager.clearFocus(force = true)
                        searchQuery = ""
                    } else {
                        searchFocusTrigger++
                    }
                    isSearchVisible = next
                },
                onOpenGroupOptions = { showGroupOptionsSheet = true },
                onToggleDisplayMode = {
                    val nextMode = if (effectiveDisplayMode == LibraryDisplayMode.LIST) {
                        lastNonListDisplayMode
                    } else {
                        lastNonListDisplayMode = effectiveDisplayMode.name
                        LibraryDisplayMode.LIST.name
                    }
                    coroutineScope.launch {
                        prefManager.updatePerGroupSettings(groupId) { it.copy(displayMode = nextMode) }
                    }
                },
                onShowOverflowMenuChange = { showOverflowMenu = it },
                onAddEntries = {
                    showOverflowMenu = false
                    showAddEntriesSheet = true
                },
                onCreateSubgroup = {
                    showOverflowMenu = false
                    showNewSubgroupDialog = true
                },
                onStartReorder = {
                    showOverflowMenu = false
                    isReorderMode = true
                },
                onChangeCover = {
                    showOverflowMenu = false
                    showCoverPickerSheet = true
                },
                onRenameGroup = {
                    showOverflowMenu = false
                    showRenameDialog = true
                },
                onTogglePinGroup = {
                    showOverflowMenu = false
                    coroutineScope.launch {
                        val nowPinned = prefManager.togglePinSelection(emptySet(), setOf(groupId))
                        Toast.makeText(
                            context,
                            if (nowPinned) "Pinned folder to top" else "Unpinned folder",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onDeleteGroup = {
                    showOverflowMenu = false
                    showDeleteConfirm = true
                }
            )
        }

        AnimatedVisibility(visible = isSearchVisible && !isMultiSelect && !isReorderMode) {
            IsolatedLibrarySearchBar(
                externalQuery = searchQuery,
                focusRequester = searchFocusRequester,
                onQueryChange = { searchQuery = it }
            )
        }

        LibraryGroupBodyContent(
            group = group,
            groupId = groupId,
            isReorderMode = isReorderMode,
            isMultiSelect = isMultiSelect,
            memberItems = memberItems,
            displayedMembers = displayedMembers,
            childGroupModels = childGroupModels,
            selectedIds = selectedIds,
            selectedChildGroupIds = selectedChildGroupIds,
            pinnedMediaIds = pinnedMediaIds,
            effectiveSettings = effectiveSettings,
            effectiveDisplayMode = effectiveDisplayMode,
            posterStyle = posterStyle,
            libSettings = libSettings,
            mainGridState = mainGridState,
            mainListState = mainListState,
            viewModel = viewModel,
            onShowAddEntries = { showAddEntriesSheet = true },
            onShowNewSubgroup = { showNewSubgroupDialog = true },
            onResetFilters = {
                searchQuery = ""
                debouncedSearchQuery = ""
                coroutineScope.launch {
                    prefManager.updatePerGroupSettings(groupId) { cur ->
                        cur.copy(
                            selectedStatus = TrackingStatus.ALL.name,
                            filterStarted = TriStateFilter.OFF.name,
                            filterCompleted = TriStateFilter.OFF.name,
                            filterUnread = TriStateFilter.OFF.name,
                            filterRated = TriStateFilter.OFF.name,
                            filterFavorite = TriStateFilter.OFF.name,
                            filterMediaTypes = emptySet(),
                            filterTrackers = emptySet()
                        )
                    }
                }
            },
            onCommitReorder = { orderedIds ->
                viewModel.reorderLibraryGroupMembers(groupId, orderedIds)
                if (effectiveSettings.sortOption != "CUSTOM_ORDER" || !effectiveSettings.sortAscending) {
                    coroutineScope.launch {
                        prefManager.updatePerGroupSettings(groupId) { cur ->
                            cur.copy(sortOption = "CUSTOM_ORDER", sortAscending = true)
                        }
                    }
                }
            },
            onEnterMultiSelect = { isMultiSelect = true },
            onToggleSelectedId = { id ->
                selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
            },
            onToggleSelectedChildGroupId = { gid ->
                selectedChildGroupIds = if (gid in selectedChildGroupIds) selectedChildGroupIds - gid else selectedChildGroupIds + gid
            },
            onGroupClick = onGroupClick,
            onItemClick = onItemClick
        )
    }

    val singleSelectedType = remember(selectedIds, displayedMembers) {
        if (selectedIds.size != 1) null
        else displayedMembers.firstOrNull { it.id in selectedIds }?.mediaType
    }

    AnimatedVisibility(
        visible = isMultiSelect,
        enter = fadeIn(animationSpec = tween(160)) + slideInVertically(initialOffsetY = { it / 2 }),
        exit = fadeOut(animationSpec = tween(160)),
        modifier = Modifier.align(Alignment.BottomCenter)
    ) {
        val allSelectedPinned = (selectedIds.isNotEmpty() || selectedChildGroupIds.isNotEmpty()) &&
            selectedIds.all { it in pinnedMediaIds } &&
            selectedChildGroupIds.all { it in pinnedGroupIds }
        MultiSelectBottomActionDock(
            selectedCount = selectedIds.size + selectedChildGroupIds.size,
            singleMediaType = singleSelectedType,
            groupsOnlyMode = selectedChildGroupIds.isNotEmpty() && selectedIds.isEmpty(),
            isSelectionPinned = allSelectedPinned,
            onTogglePin = {
                val mIds = selectedIds
                val gIds = selectedChildGroupIds
                coroutineScope.launch {
                    val nowPinned = prefManager.togglePinSelection(mIds, gIds)
                    Toast.makeText(
                        context,
                        if (nowPinned) "Pinned to top" else "Unpinned",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                isMultiSelect = false
                selectedIds = emptySet()
                selectedChildGroupIds = emptySet()
            },
            onOpenCategories = { showMultiSelectCategoriesSheet = true },
            onMoveToGroup = { showBatchGroupsSheet = true },
            onRemoveFromGroup = {
                val ids = selectedIds.toList()
                viewModel.removeMediaListFromGroup(groupId, ids)
                Toast.makeText(context, "Removed ${ids.size} entries from group", Toast.LENGTH_SHORT).show()
                isMultiSelect = false
                selectedIds = emptySet()
            },
            onOpenDetails = {
                val singleId = selectedIds.firstOrNull()
                if (singleId != null && selectedIds.size == 1) {
                    isMultiSelect = false
                    selectedIds = emptySet()
                    onItemClick(singleId)
                }
            },
            onCustomizeArtwork = {
                val singleId = selectedIds.firstOrNull()
                if (singleId != null && selectedIds.size == 1) {
                    isMultiSelect = false
                    selectedIds = emptySet()
                    artworkPickerMediaId = singleId
                }
            },
            onMarkCompleted = {
                val ids = selectedIds
                viewModel.batchMarkCompleted(ids)
                Toast.makeText(context, "Marked ${ids.size} items completed", Toast.LENGTH_SHORT).show()
                isMultiSelect = false
                selectedIds = emptySet()
            },
            onMarkUnread = {
                val ids = selectedIds
                viewModel.batchMarkUnread(ids)
                Toast.makeText(context, "Reset ${ids.size} items to unread (0)", Toast.LENGTH_SHORT).show()
                isMultiSelect = false
                selectedIds = emptySet()
            },
            onIncrementProgress = {
                val ids = selectedIds
                val targets = homeUiState.allMediaSummaries.filter { it.id in ids }
                viewModel.batchIncrementProgress(targets)
                Toast.makeText(context, "Incremented progress on ${targets.size} items", Toast.LENGTH_SHORT).show()
            },
            onSetStatus = { st ->
                val ids = selectedIds
                viewModel.batchSetStatus(ids, st)
                Toast.makeText(context, "Updated ${ids.size} items to ${st.labelFor(singleSelectedType)}", Toast.LENGTH_SHORT).show()
                isMultiSelect = false
                selectedIds = emptySet()
            },
            onSyncTrackers = {
                val ids = selectedIds
                Toast.makeText(context, "Syncing ${ids.size} items...", Toast.LENGTH_SHORT).show()
                viewModel.batchSyncToTrackers(ids) { count ->
                    Toast.makeText(context, "Synced $count / ${ids.size} items to trackers", Toast.LENGTH_SHORT).show()
                }
                isMultiSelect = false
                selectedIds = emptySet()
            },
            onDeleteSelected = {
                if (selectedIds.isNotEmpty() || selectedChildGroupIds.isNotEmpty()) showBatchDeleteConfirm = true
            }
        )
    }
    }

    if (showGroupOptionsSheet && group != null) {
        GroupOptionsSheet(
            groupName = group.name,
            settings = effectiveSettings,
            hasCustomOverride = hasCustomOverride,
            availableMediaTypes = availableMediaTypes,
            onUpdateSettings = { transform ->
                coroutineScope.launch { prefManager.updatePerGroupSettings(groupId, transform) }
            },
            onSelectSort = { key, asc ->
                if (key == LibrarySortOption.RANDOM.name) randomShuffleNonce++
                coroutineScope.launch {
                    prefManager.updatePerGroupSettings(groupId) { it.copy(sortOption = key, sortAscending = asc) }
                }
            },
            onResetFilters = {
                searchQuery = ""
                debouncedSearchQuery = ""
                coroutineScope.launch {
                    prefManager.updatePerGroupSettings(groupId) { cur ->
                        cur.copy(
                            selectedStatus = TrackingStatus.ALL.name,
                            filterStarted = TriStateFilter.OFF.name,
                            filterCompleted = TriStateFilter.OFF.name,
                            filterUnread = TriStateFilter.OFF.name,
                            filterRated = TriStateFilter.OFF.name,
                            filterFavorite = TriStateFilter.OFF.name,
                            filterMediaTypes = emptySet(),
                            filterTrackers = emptySet()
                        )
                    }
                }
            },
            onSetAsGlobalDefault = {
                coroutineScope.launch {
                    prefManager.applyGroupSettingsAsGlobalDefault(effectiveSettings)
                    Toast.makeText(context, "Applied as default view for all groups", Toast.LENGTH_SHORT).show()
                }
            },
            onResetToDefault = {
                coroutineScope.launch {
                    prefManager.resetPerGroupSettings(groupId)
                    Toast.makeText(context, "Reset to global group default", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showGroupOptionsSheet = false }
        )
    }

    if (showMultiSelectCategoriesSheet && selectedIds.isNotEmpty()) {
        MultiSelectCategoriesSheet(
            selectedMediaIds = selectedIds,
            categories = allCategories,
            categoryAssignments = categoryAssignments,
            onCreateCategory = { name -> viewModel.createCategory(name) },
            onCreateCategoryWithId = { name, onId -> viewModel.createCategory(name, onId) },
            onApplyChanges = { addIds, removeIds ->
                val targetIds = selectedIds
                coroutineScope.launch {
                    prefManager.assignCategoriesToMediaBatch(targetIds, addIds, removeIds)
                }
                Toast.makeText(context, "Updated categories for ${targetIds.size} items", Toast.LENGTH_SHORT).show()
            },
            onOpenManageCategories = {
                showMultiSelectCategoriesSheet = false
                onNavigateToManageCategories()
            },
            onDismiss = { showMultiSelectCategoriesSheet = false }
        )
    }

    if (showBatchGroupsSheet && selectedIds.isNotEmpty()) {
        val batchTargetIds = selectedIds.toList()
        val commonGroupIds = remember(batchTargetIds, allMemberships) {
            val map = allMemberships.groupBy({ it.mediaId }, { it.groupId }).mapValues { it.value.toSet() }
            batchTargetIds.map { map[it].orEmpty() }.reduceOrNull { acc, set -> acc.intersect(set) } ?: emptySet()
        }
        AddToLibraryOrganizeSheet(
            entryTitle = "${batchTargetIds.size} selected entries",
            showCategoriesSection = false,
            showGroupSection = true,
            categories = emptyList(),
            initialCategoryIds = emptySet(),
            groups = allGroups,
            initialGroupIds = commonGroupIds,
            dismissLabel = "Cancel",
            onCreateCategory = { _, _ -> },
            onCreateGroup = { name, cb -> viewModel.createLibraryGroup(name, cb) },
            onConfirm = { _, chosenGroupIds ->
                val addIds = chosenGroupIds - commonGroupIds
                val removeIds = if (chosenGroupIds.isEmpty()) {
                    allGroups.map { it.id }.toSet()
                } else {
                    commonGroupIds - chosenGroupIds
                }
                viewModel.updateBatchMediaGroups(batchTargetIds, addIds, removeIds)
                Toast.makeText(context, "Updated groups for ${batchTargetIds.size} entries", Toast.LENGTH_SHORT).show()
                showBatchGroupsSheet = false
                isMultiSelect = false
                selectedIds = emptySet()
            },
            onDismiss = { showBatchGroupsSheet = false }
        )
    }

    val targetArtMediaId = artworkPickerMediaId
    if (targetArtMediaId != null) {
        val artItemState by remember(targetArtMediaId) {
            viewModel.observeMediaById(targetArtMediaId)
        }.collectAsState(initial = null)
        val artItem = artItemState
        if (artItem != null) {
            val losslessCover = remember(artItem.customCoverPath, artItem.coverUrl) {
                LosslessCoverMapper.toLosslessUrl(artItem.customCoverPath ?: artItem.coverUrl)
            }
            ArtworkPickerBottomSheet(
                title = if (artItem.mediaType == MediaType.FANFICTION) {
                    artItem.fanficPrimaryFandom?.takeIf { it.isNotBlank() } ?: artItem.title
                } else artItem.title,
                mediaType = artItem.mediaType,
                currentCoverUrl = losslessCover,
                currentBannerUrl = artItem.bannerUrl,
                currentCustomBannerPath = artItem.customBannerPath,
                mediaId = artItem.id,
                currentRole = artItem.artworkRole,
                anilistId = artItem.anilistId,
                malId = artItem.malId,
                mangadexId = artItem.mangadexId,
                nativeTitle = artItem.nativeTitle,
                originCountry = artItem.originCountry,
                defaultCoverUrl = artItem.coverUrl,
                vndbId = artItem.vndbId,
                steamAppId = artItem.steamAppId,
                openLibraryId = artItem.openLibraryId,
                bookAuthor = artItem.bookAuthor,
                initialExcludedSources = remember(artItem.excludedArtSources) {
                    artItem.excludedArtSources
                        ?.split(",")
                        ?.map { it.trim().uppercase() }
                        ?.filter { it.isNotBlank() }
                        ?.toSet()
                        ?: emptySet()
                },
                onExcludedSourcesChanged = { excluded ->
                    viewModel.updateItemExcludedArtSources(artItem.id, excluded)
                },
                currentBannerFocalX = artItem.bannerFocalX,
                currentBannerFocalY = artItem.bannerFocalY,
                currentBannerZoom = artItem.bannerZoom,
                onBannerFramingChanged = { fx, fy, z ->
                    viewModel.updateItemBannerFraming(artItem.id, fx, fy, z)
                },
                onDismiss = { artworkPickerMediaId = null },
                onCoverSelected = { newUrl ->
                    if (newUrl.startsWith("/") || newUrl.startsWith("file:") || newUrl.startsWith("content:")) {
                        viewModel.updateItemCustomCoverPath(artItem.id, newUrl)
                    } else {
                        viewModel.updateItemCover(artItem.id, newUrl)
                    }
                },
                onBannerSelected = { newBanner ->
                    if (newBanner == "NONE") {
                        viewModel.toggleItemDisableBanner(artItem.id)
                    } else if (newBanner.startsWith("/") || newBanner.startsWith("file:")) {
                        viewModel.updateItemCustomBannerPath(artItem.id, newBanner)
                    } else {
                        viewModel.updateItemBanner(artItem.id, newBanner)
                    }
                },
                onResetCover = { viewModel.resetItemCover(artItem.id) },
                onResetBanner = { viewModel.resetItemBanner(artItem.id) },
                onRoleSelected = { newRole -> viewModel.updateItemArtworkRole(artItem.id, newRole) }
            )
        }
    }

    if (showCoverPickerSheet && group != null) {
        val allGroupEntries = remember(memberItems, childGroups, allMemberships, homeUiState.allMediaSummaries) {
            val summaryMap = homeUiState.allMediaSummaries.associateBy { it.id }
            val ids = LinkedHashSet<Long>()
            memberItems.forEach { ids.add(it.id) }
            val byParent = allGroups.groupBy { it.parentGroupId }
            val byGid = allMemberships.groupBy { it.groupId }
            val q = ArrayDeque<Long>()
            childGroups.forEach { q.add(it.id) }
            val seen = HashSet<Long>()
            while (q.isNotEmpty()) {
                val cid = q.removeFirst()
                if (!seen.add(cid)) continue
                byGid[cid].orEmpty().forEach { ids.add(it.mediaId) }
                byParent[cid].orEmpty().forEach { q.add(it.id) }
            }
            ids.mapNotNull { summaryMap[it] }
        }
        GroupCoverPickerSheet(
            groupId = group.id,
            groupName = group.name,
            currentCustomCover = group.customCoverPath,
            memberEntries = allGroupEntries,
            onSelectCover = { chosen ->
                viewModel.updateLibraryGroupCover(group.id, chosen)
                Toast.makeText(
                    context,
                    if (chosen == null) "Reset to automatic cover" else "Group cover updated",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showCoverPickerSheet = false }
        )
    }

    LibraryGroupDialogsHost(
        groupId = group?.id,
        groupName = group?.name,
        selectedIds = selectedIds,
        selectedChildGroupIds = selectedChildGroupIds,
        allGroups = allGroups,
        allMemberships = allMemberships,
        allLibrary = homeUiState.allMediaSummaries,
        memberItems = memberItems,
        showBatchDeleteConfirm = showBatchDeleteConfirm,
        onDismissBatchDelete = { showBatchDeleteConfirm = false },
        onConfirmBatchDelete = { ids ->
            showBatchDeleteConfirm = false
            viewModel.batchDeleteItems(ids)
            Toast.makeText(context, "Deleted ${ids.size} items", Toast.LENGTH_SHORT).show()
            isMultiSelect = false
            selectedIds = emptySet()
            selectedChildGroupIds = emptySet()
        },
        onConfirmBatchDeleteGroups = { gIds, looseIds, deleteEntries ->
            showBatchDeleteConfirm = false
            viewModel.batchDeleteGroups(gIds, looseIds, deleteContainedMedia = deleteEntries)
            val msg = if (deleteEntries) {
                "Deleted ${gIds.size} subgroup(s) & entries inside"
            } else if (looseIds.isNotEmpty()) {
                "Deleted ${gIds.size} subgroup(s) & ${looseIds.size} item(s)"
            } else {
                "Deleted ${gIds.size} subgroup(s)"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            isMultiSelect = false
            selectedIds = emptySet()
            selectedChildGroupIds = emptySet()
        },
        showNewSubgroupDialog = showNewSubgroupDialog,
        onDismissNewSubgroup = { showNewSubgroupDialog = false },
        onConfirmNewSubgroup = { parentId, subName ->
            showNewSubgroupDialog = false
            viewModel.createLibraryGroup(
                name = subName,
                onCreated = {
                    Toast.makeText(context, "Created subgroup \"$subName\"", Toast.LENGTH_SHORT).show()
                },
                parentGroupId = parentId
            )
        },
        showRenameDialog = showRenameDialog,
        onDismissRename = { showRenameDialog = false },
        onConfirmRename = { gId, newName ->
            viewModel.renameLibraryGroup(gId, newName)
            showRenameDialog = false
        },
        showDeleteConfirm = showDeleteConfirm,
        onDismissDelete = { showDeleteConfirm = false },
        onConfirmDelete = { gId ->
            showDeleteConfirm = false
            viewModel.deleteLibraryGroup(gId)
            onBack()
        },
        showAddEntriesSheet = showAddEntriesSheet,
        onDismissAddEntries = { showAddEntriesSheet = false },
        onConfirmAddEntries = { gId, ids ->
            if (ids.isNotEmpty()) {
                viewModel.updateBatchMediaGroups(
                    mediaIds = ids.toList(),
                    addGroupIds = setOf(gId),
                    removeGroupIds = emptySet()
                )
            }
            showAddEntriesSheet = false
        }
    )
}

internal fun itemMatchesGroupSearch(item: MediaCardSummary, q: String): Boolean {
    if (item.title.contains(q, ignoreCase = true)) return true
    val fields = arrayOf(
        item.nativeTitle,
        item.searchAliases,
        item.bookAuthor,
        item.studioOrNetwork,
        item.comicPublisher,
        item.fanficPrimaryFandom,
        item.fanficTagsSearch,
        item.fanficSourceSite
    )
    for (f in fields) {
        if (f != null && f.contains(q, ignoreCase = true)) return true
    }
    return false
}

internal fun evaluateGroupMemberFilter(
    item: MediaCardSummary,
    includeSearch: Boolean,
    q: String,
    statusFilter: TrackingStatus,
    filterMediaTypes: Set<String>,
    filterTrackers: Set<String>,
    fStarted: TriStateFilter,
    fCompleted: TriStateFilter,
    fUnread: TriStateFilter,
    fRated: TriStateFilter,
    fFavorite: TriStateFilter
): Boolean {
    if (statusFilter != TrackingStatus.ALL && item.status != statusFilter) return false
    if (filterMediaTypes.isNotEmpty() && item.mediaType.name !in filterMediaTypes) return false
    if (filterTrackers.isNotEmpty() && filterTrackers.none { itemMatchesTrackerKey(item, it) }) return false
    val isStarted = item.currentProgress > 0.0 || item.playtimeHours > 0.0 || item.status == TrackingStatus.IN_PROGRESS
    if (fStarted == TriStateFilter.INCLUDE && !isStarted) return false
    if (fStarted == TriStateFilter.EXCLUDE && isStarted) return false
    val isCompleted = item.status == TrackingStatus.COMPLETED
    if (fCompleted == TriStateFilter.INCLUDE && !isCompleted) return false
    if (fCompleted == TriStateFilter.EXCLUDE && isCompleted) return false
    val hasUnreadLeft = (item.totalProgress != null && item.totalProgress > item.currentProgress) ||
        (item.status != TrackingStatus.COMPLETED && item.currentProgress == 0.0)
    if (fUnread == TriStateFilter.INCLUDE && !hasUnreadLeft) return false
    if (fUnread == TriStateFilter.EXCLUDE && hasUnreadLeft) return false
    val isRated = (item.userRating ?: 0f) > 0f
    if (fRated == TriStateFilter.INCLUDE && !isRated) return false
    if (fRated == TriStateFilter.EXCLUDE && isRated) return false
    if (fFavorite == TriStateFilter.INCLUDE && !item.isFavorite) return false
    if (fFavorite == TriStateFilter.EXCLUDE && item.isFavorite) return false
    if (includeSearch && q.isNotBlank() && !itemMatchesGroupSearch(item, q)) return false
    return true
}
