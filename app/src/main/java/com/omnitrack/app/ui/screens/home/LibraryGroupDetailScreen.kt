package com.omnitrack.app.ui.screens.home

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.LibraryDisplayMode
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.MultiSelectTopBar
import com.omnitrack.app.ui.screens.detail.components.powerampPullDownToBack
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

    val hasActiveFilters = remember(effectiveSettings) { hasActiveGroupFilters(effectiveSettings) }

    val childGroupModels = remember(
        childGroups,
        allGroups,
        allMemberships,
        homeUiState.allMediaSummaries,
        matchesGroupFilters,
        hasActiveFilters,
        debouncedSearchQuery,
        effectiveSettings.sortOption,
        effectiveSettings.sortAscending,
        pinnedGroupIds
    ) {
        buildChildGroupCardModels(
            childGroups = childGroups,
            allGroups = allGroups,
            allMemberships = allMemberships,
            allSummaries = homeUiState.allMediaSummaries,
            matchesGroupFilters = matchesGroupFilters,
            hasAnyNonSearchFilter = hasActiveFilters,
            debouncedSearchQuery = debouncedSearchQuery,
            sortOption = effectiveSettings.sortOption,
            sortAscending = effectiveSettings.sortAscending,
            pinnedGroupIds = pinnedGroupIds
        )
    }

    val availableMediaTypes = remember(memberItems, childGroups, allGroups, allMemberships, homeUiState.allMediaSummaries) {
        collectGroupAvailableMediaTypes(memberItems, childGroups, allGroups, allMemberships, homeUiState.allMediaSummaries)
    }

    val displayedMembers = remember(memberItems, matchesGroupFilters, effectiveSettings, randomShuffleNonce, pinnedMediaIds) {
        filterAndSortGroupMembers(
            memberItems = memberItems,
            matchesGroupFilters = matchesGroupFilters,
            sortOption = effectiveSettings.sortOption,
            sortAscending = effectiveSettings.sortAscending,
            randomShuffleNonce = randomShuffleNonce,
            pinnedMediaIds = pinnedMediaIds
        )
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

    val clearMultiSelect: () -> Unit = {
        isMultiSelect = false
        selectedIds = emptySet()
        selectedChildGroupIds = emptySet()
    }
    val resetGroupFilters: () -> Unit = {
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
    }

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
            isMultiSelect -> clearMultiSelect()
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
        if (effectiveDisplayMode != LibraryDisplayMode.LIST) !mainGridState.canScrollBackward
        else !mainListState.canScrollBackward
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
                    onExitMultiSelect = clearMultiSelect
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
                onResetFilters = resetGroupFilters,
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

        LibraryGroupDetailMultiSelectDock(
            visible = isMultiSelect,
            groupId = groupId,
            selectedIds = selectedIds,
            selectedChildGroupIds = selectedChildGroupIds,
            displayedMembers = displayedMembers,
            allMediaSummaries = homeUiState.allMediaSummaries,
            pinnedMediaIds = pinnedMediaIds,
            pinnedGroupIds = pinnedGroupIds,
            context = context,
            coroutineScope = coroutineScope,
            prefManager = prefManager,
            viewModel = viewModel,
            onClearMultiSelect = clearMultiSelect,
            onOpenCategories = { showMultiSelectCategoriesSheet = true },
            onMoveToGroup = { showBatchGroupsSheet = true },
            onOpenDetails = onItemClick,
            onCustomizeArtwork = { artworkPickerMediaId = it },
            onRequestBatchDelete = { showBatchDeleteConfirm = true },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    LibraryGroupDetailSheetsHost(
        group = group,
        groupId = groupId,
        effectiveSettings = effectiveSettings,
        hasCustomOverride = hasCustomOverride,
        availableMediaTypes = availableMediaTypes,
        selectedIds = selectedIds,
        allCategories = allCategories,
        categoryAssignments = categoryAssignments,
        allGroups = allGroups,
        allMemberships = allMemberships,
        allMediaSummaries = homeUiState.allMediaSummaries,
        memberItems = memberItems,
        childGroups = childGroups,
        showGroupOptionsSheet = showGroupOptionsSheet,
        showMultiSelectCategoriesSheet = showMultiSelectCategoriesSheet,
        showBatchGroupsSheet = showBatchGroupsSheet,
        artworkPickerMediaId = artworkPickerMediaId,
        showCoverPickerSheet = showCoverPickerSheet,
        context = context,
        coroutineScope = coroutineScope,
        prefManager = prefManager,
        viewModel = viewModel,
        onRandomShuffle = { randomShuffleNonce++ },
        onResetSearch = {
            searchQuery = ""
            debouncedSearchQuery = ""
        },
        onDismissGroupOptions = { showGroupOptionsSheet = false },
        onDismissMultiSelectCategories = { showMultiSelectCategoriesSheet = false },
        onNavigateToManageCategories = onNavigateToManageCategories,
        onDismissBatchGroups = { showBatchGroupsSheet = false },
        onClearMultiSelect = clearMultiSelect,
        onDismissArtworkPicker = { artworkPickerMediaId = null },
        onDismissCoverPicker = { showCoverPickerSheet = false }
    )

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
            clearMultiSelect()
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
            clearMultiSelect()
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
