package com.omnitrack.app.ui.screens.home

import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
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
import com.omnitrack.app.ui.components.LibraryGroupGridCard
import com.omnitrack.app.ui.components.LibraryGroupListRow
import com.omnitrack.app.ui.components.LibraryGroupPreviewItem
import com.omnitrack.app.ui.components.MediaCard
import com.omnitrack.app.ui.components.MultiSelectBottomActionDock
import com.omnitrack.app.ui.components.MultiSelectCategoriesSheet
import com.omnitrack.app.ui.components.MultiSelectTopBar
import com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder
import com.omnitrack.app.ui.screens.detail.components.powerampPullDownToBack
import com.omnitrack.app.ui.screens.home.views.GroupOptionsSheet
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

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
        perGroupViewSettings.containsKey(groupId)
    }
    val effectiveSettings = remember(perGroupViewSettings, groupGlobalDefaults, groupId) {
        perGroupViewSettings[groupId] ?: groupGlobalDefaults
    }
    val effectiveDisplayMode = effectiveSettings.resolvedDisplayMode()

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
                val previewSummaries = displayedSummaries.take(4)
                val previewItems = previewSummaries.map { s ->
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
                        LibraryDisplayMode.COMFORTABLE_GRID.name
                    } else {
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun LibraryGroupBodyContent(
    group: com.omnitrack.app.data.db.entity.LibraryGroupEntity?,
    groupId: Long,
    isReorderMode: Boolean,
    isMultiSelect: Boolean,
    memberItems: List<MediaCardSummary>,
    displayedMembers: List<MediaCardSummary>,
    childGroupModels: List<LibraryGroupCardModel>,
    selectedIds: Set<Long>,
    selectedChildGroupIds: Set<Long>,
    pinnedMediaIds: Set<Long>,
    effectiveSettings: com.omnitrack.app.data.preferences.GroupViewSettings,
    effectiveDisplayMode: LibraryDisplayMode,
    posterStyle: PosterCardStyle,
    libSettings: com.omnitrack.app.data.preferences.ChimanewLibrarySettings,
    mainGridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    mainListState: androidx.compose.foundation.lazy.LazyListState,
    viewModel: HomeViewModel,
    onShowAddEntries: () -> Unit,
    onShowNewSubgroup: () -> Unit,
    onResetFilters: () -> Unit,
    onCommitReorder: (List<Long>) -> Unit,
    onEnterMultiSelect: () -> Unit,
    onToggleSelectedId: (Long) -> Unit,
    onToggleSelectedChildGroupId: (Long) -> Unit,
    onGroupClick: (Long) -> Unit,
    onItemClick: (Long) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current

    when {
        group == null -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Group not found",
                    color = TextMuted,
                    fontSize = 14.sp
                )
            }
        }

        isReorderMode -> {
            GroupReorderList(
                items = memberItems,
                onCommitOrder = onCommitReorder
            )
        }

        displayedMembers.isEmpty() && childGroupModels.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = if (memberItems.isEmpty()) "This group has no entries yet"
                        else "No entries match your active filters",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (memberItems.isEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = onShowAddEntries,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Entries", fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = onShowNewSubgroup,
                                colors = ButtonDefaults.buttonColors(containerColor = DarkSurfaceElevated, contentColor = TextPrimary),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("New Subgroup", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Button(
                            onClick = onResetFilters,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Reset Filters", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        effectiveDisplayMode != LibraryDisplayMode.LIST -> {
            val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            val cols = if (isLandscape) {
                effectiveSettings.landscapeColumns.coerceIn(4, 8)
            } else {
                effectiveSettings.portraitColumns.coerceIn(2, 6)
            }
            val isDense = cols >= 5
            LazyVerticalGrid(
                state = mainGridState,
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(
                    start = if (isDense) 12.dp else 14.dp,
                    end = if (isDense) 12.dp else 14.dp,
                    top = 8.dp,
                    bottom = if (isMultiSelect) 112.dp else 20.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(if (isDense) 7.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (isDense) 10.dp else 14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (childGroupModels.isNotEmpty()) {
                    gridItemsIndexed(
                        items = childGroupModels,
                        key = { _, grp -> "subgrp_grid_${grp.groupId}" }
                    ) { _, grp ->
                        val isGrpSelected = grp.groupId in selectedChildGroupIds
                        LibraryGroupGridCard(
                            group = grp,
                            style = libSettings.groupCardStyle,
                            isSelectionMode = isMultiSelect,
                            isSelected = isGrpSelected,
                            onClick = {
                                if (isMultiSelect) onToggleSelectedChildGroupId(grp.groupId)
                                else onGroupClick(grp.groupId)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onEnterMultiSelect()
                                onToggleSelectedChildGroupId(grp.groupId)
                            }
                        )
                    }
                }
                gridItemsIndexed(
                    items = displayedMembers,
                    key = { _, it -> "grp_grid_${it.id}" }
                ) { _, item ->
                    val isItemSelected = item.id in selectedIds
                    MediaCard(
                        item = item,
                        isSelectionMode = isMultiSelect,
                        isSelected = isItemSelected,
                        cornerRadiusDp = if (isDense) minOf(posterStyle.cornerRadiusDp, 8) else posterStyle.cornerRadiusDp,
                        isLandscape = posterStyle.isLandscape,
                        hideLabels = posterStyle.hideLabels,
                        cardDepthEnabled = posterStyle.cardDepthEnabled && posterStyle.cardDepthPostersEnabled,
                        cardDepthEdgeStrength = posterStyle.cardDepthEdgeStrength.toFloat(),
                        cardDepthSheenStrength = posterStyle.cardDepthSheenStrength.toFloat(),
                        cardDepthEdgeCoverage = posterStyle.cardDepthEdgeCoverage.toFloat(),
                        showQuickProgressButton = effectiveSettings.showQuickContinue && !isMultiSelect,
                        showLandscapeClearlogo = posterStyle.alwaysShowLandscapeClearlogo,
                        showRemainingBadge = effectiveSettings.showRemainingBadge,
                        showTypeBadge = effectiveSettings.showTypeBadge,
                        showScoreBadge = effectiveSettings.showScoreBadge,
                        displayMode = effectiveDisplayMode,
                        isDenseGrid = isDense,
                        isPinned = item.id in pinnedMediaIds,
                        onCardClick = {
                            if (isMultiSelect) onToggleSelectedId(item.id)
                            else {
                                focusManager.clearFocus(force = true)
                                ActiveSiblingHolder.setSiblings(displayedMembers.map { it.id })
                                onItemClick(item.id)
                            }
                        },
                        onCardLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onEnterMultiSelect()
                            onToggleSelectedId(item.id)
                        },
                        onQuickProgress = { viewModel.incrementProgress(item) }
                    )
                }
            }
        }

        else -> {
            LazyColumn(
                state = mainListState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 6.dp,
                    bottom = if (isMultiSelect) 112.dp else 20.dp
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                if (childGroupModels.isNotEmpty()) {
                    items(
                        items = childGroupModels,
                        key = { "subgrp_list_${it.groupId}" }
                    ) { grp ->
                        val isGrpSelected = grp.groupId in selectedChildGroupIds
                        LibraryGroupListRow(
                            group = grp,
                            style = libSettings.groupCardStyle,
                            isSelectionMode = isMultiSelect,
                            isSelected = isGrpSelected,
                            onClick = {
                                if (isMultiSelect) onToggleSelectedChildGroupId(grp.groupId)
                                else onGroupClick(grp.groupId)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onEnterMultiSelect()
                                onToggleSelectedChildGroupId(grp.groupId)
                            }
                        )
                    }
                }
                items(
                    items = displayedMembers,
                    key = { "grp_row_${it.id}" }
                ) { item ->
                    val isItemSelected = item.id in selectedIds
                    GroupFullCoverListRow(
                        item = item,
                        showMediumLabel = effectiveSettings.showTypeBadge,
                        showScoreBadge = effectiveSettings.showScoreBadge,
                        showRemainingBadge = effectiveSettings.showRemainingBadge,
                        showQuickProgressButton = effectiveSettings.showQuickContinue && !isMultiSelect,
                        isSelectionMode = isMultiSelect,
                        isSelected = isItemSelected,
                        isPinned = item.id in pinnedMediaIds,
                        onClick = {
                            if (isMultiSelect) onToggleSelectedId(item.id)
                            else {
                                focusManager.clearFocus(force = true)
                                ActiveSiblingHolder.setSiblings(displayedMembers.map { it.id })
                                onItemClick(item.id)
                            }
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onEnterMultiSelect()
                            onToggleSelectedId(item.id)
                        },
                        onQuickProgress = { viewModel.incrementProgress(item) },
                        onRemoveFromGroup = {
                            viewModel.removeMediaFromGroup(groupId, item.id)
                            Toast.makeText(context, "Removed \"${item.title}\" from group", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryGroupTopBar(
    groupName: String?,
    hasGroup: Boolean,
    isGroupPinned: Boolean,
    isReorderMode: Boolean,
    displayedCount: Int,
    totalCount: Int,
    isSearchVisible: Boolean,
    hasActiveFilters: Boolean,
    effectiveDisplayMode: LibraryDisplayMode,
    showOverflowMenu: Boolean,
    onBackOrExitReorder: () -> Unit,
    onExitReorder: () -> Unit,
    onTitleRenameClick: () -> Unit,
    onToggleSearch: () -> Unit,
    onOpenGroupOptions: () -> Unit,
    onToggleDisplayMode: () -> Unit,
    onShowOverflowMenuChange: (Boolean) -> Unit,
    onAddEntries: () -> Unit,
    onCreateSubgroup: () -> Unit,
    onStartReorder: () -> Unit,
    onRenameGroup: () -> Unit,
    onTogglePinGroup: () -> Unit,
    onDeleteGroup: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onBackOrExitReorder),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = TextPrimary,
                modifier = Modifier.size(21.dp)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = hasGroup && !isReorderMode, onClick = onTitleRenameClick)
                .padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isGroupPinned) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = "Pinned",
                        tint = AccentGold,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = groupName ?: "Group",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 21.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Text(
                text = when {
                    isReorderMode -> "Drag handle or tap menu to reorder"
                    displayedCount != totalCount -> "$displayedCount of $totalCount entries"
                    totalCount == 1 -> "1 entry"
                    else -> "$totalCount entries"
                },
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isReorderMode) {
            TextButton(onClick = onExitReorder) {
                Text(
                    text = "Done",
                    color = AccentGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleSearch),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSearchVisible) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (isSearchVisible) "Close Search" else "Search Group",
                        tint = if (isSearchVisible) AccentGold else TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onOpenGroupOptions),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Group Filter, Sort & Display",
                        tint = if (hasActiveFilters) AccentGold else TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onToggleDisplayMode),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (effectiveDisplayMode != LibraryDisplayMode.LIST) Icons.Default.ViewAgenda else Icons.Default.GridView,
                        contentDescription = if (effectiveDisplayMode != LibraryDisplayMode.LIST) "Switch to Vertical View" else "Switch to Grid View",
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { onShowOverflowMenuChange(true) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Group Actions",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { onShowOverflowMenuChange(false) },
                        containerColor = DarkSurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("Add Entries", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Add, null, tint = AccentGold) },
                            onClick = onAddEntries
                        )
                        DropdownMenuItem(
                            text = { Text("New Subgroup", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Add, null, tint = AccentGold) },
                            onClick = onCreateSubgroup
                        )
                        if (totalCount > 1) {
                            DropdownMenuItem(
                                text = { Text("Reorder Entries", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Default.SwapVert, null, tint = AccentGold) },
                                onClick = onStartReorder
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (isGroupPinned) "Unpin Folder" else "Pin Folder to Top", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.PushPin, null, tint = AccentGold) },
                            onClick = onTogglePinGroup
                        )
                        DropdownMenuItem(
                            text = { Text("Rename Group", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Edit, null, tint = AccentGold) },
                            onClick = onRenameGroup
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Group", color = Color(0xFFFCA5A5)) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = Color(0xFFFCA5A5)) },
                            onClick = onDeleteGroup
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryGroupDialogsHost(
    groupId: Long?,
    groupName: String?,
    selectedIds: Set<Long>,
    selectedChildGroupIds: Set<Long>,
    allGroups: List<com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    allMemberships: List<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>,
    allLibrary: List<MediaCardSummary>,
    memberItems: List<MediaCardSummary>,
    showBatchDeleteConfirm: Boolean,
    onDismissBatchDelete: () -> Unit,
    onConfirmBatchDelete: (Set<Long>) -> Unit,
    onConfirmBatchDeleteGroups: (Set<Long>, Set<Long>, Boolean) -> Unit,
    showNewSubgroupDialog: Boolean,
    onDismissNewSubgroup: () -> Unit,
    onConfirmNewSubgroup: (Long, String) -> Unit,
    showRenameDialog: Boolean,
    onDismissRename: () -> Unit,
    onConfirmRename: (Long, String) -> Unit,
    showDeleteConfirm: Boolean,
    onDismissDelete: () -> Unit,
    onConfirmDelete: (Long) -> Unit,
    showAddEntriesSheet: Boolean,
    onDismissAddEntries: () -> Unit,
    onConfirmAddEntries: (Long, Set<Long>) -> Unit
) {
    if (showBatchDeleteConfirm && selectedChildGroupIds.isNotEmpty()) {
        val containedCount = remember(selectedChildGroupIds, allGroups, allMemberships) {
            val toVisit = ArrayDeque<Long>(selectedChildGroupIds)
            val allTargetGroupIds = HashSet<Long>(selectedChildGroupIds)
            while (toVisit.isNotEmpty()) {
                val cur = toVisit.removeFirst()
                allGroups.forEach { g ->
                    if (g.parentGroupId == cur && allTargetGroupIds.add(g.id)) {
                        toVisit.add(g.id)
                    }
                }
            }
            allMemberships.asSequence()
                .filter { it.groupId in allTargetGroupIds }
                .map { it.mediaId }
                .toSet()
                .size
        }
        AlertDialog(
            onDismissRequest = onDismissBatchDelete,
            containerColor = AmoledBlack,
            title = {
                Text(
                    if (selectedIds.isNotEmpty()) {
                        "Delete ${selectedChildGroupIds.size} Subgroup(s) & ${selectedIds.size} Item(s)?"
                    } else {
                        "Delete ${selectedChildGroupIds.size} Selected Subgroup(s)?"
                    },
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (containedCount > 0) {
                        "These subgroups contain $containedCount entries (including nested subgroups). Delete only the subgroups and keep entries in your Library, or delete everything inside too?"
                    } else {
                        "The selected subgroups are empty."
                    },
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.End
                ) {
                    TextButton(
                        onClick = { onConfirmBatchDeleteGroups(selectedChildGroupIds, selectedIds, false) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete Groups Only", color = AccentGold, fontWeight = FontWeight.Bold)
                    }
                    if (containedCount > 0) {
                        TextButton(
                            onClick = { onConfirmBatchDeleteGroups(selectedChildGroupIds, selectedIds, true) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Delete Groups & Entries ($containedCount)", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = onDismissBatchDelete, modifier = Modifier.fillMaxWidth()) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            }
        )
    } else if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = onDismissBatchDelete,
            containerColor = AmoledBlack,
            title = {
                Text("Delete ${selectedIds.size} Selected Items?", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "This permanently removes the selected entries and their local notes/history from your OmniTrack Library.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { onConfirmBatchDelete(selectedIds) }) {
                    Text("Delete", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissBatchDelete) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showNewSubgroupDialog && groupId != null) {
        var subNameInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismissNewSubgroup,
            containerColor = DarkSurface,
            title = { Text("New Subgroup", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = subNameInput,
                    onValueChange = { subNameInput = it },
                    singleLine = true,
                    placeholder = { Text("Subgroup name", color = TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentGold
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = subNameInput.trim().isNotBlank(),
                    onClick = { onConfirmNewSubgroup(groupId, subNameInput.trim()) }
                ) {
                    Text("Create", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissNewSubgroup) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showRenameDialog && groupId != null && groupName != null) {
        var nameInput by remember(groupName) { mutableStateOf(groupName) }
        AlertDialog(
            onDismissRequest = onDismissRename,
            containerColor = DarkSurface,
            title = { Text("Rename Group", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    placeholder = { Text("Group name", color = TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentGold
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = nameInput.trim().isNotBlank(),
                    onClick = { onConfirmRename(groupId, nameInput.trim()) }
                ) {
                    Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRename) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showDeleteConfirm && groupId != null && groupName != null) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            containerColor = DarkSurface,
            title = { Text("Delete \"$groupName\"?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Entries inside this group will stay safe in your main Library and won't be deleted.",
                    color = TextSecondary,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { onConfirmDelete(groupId) }) {
                    Text("Delete Group", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showAddEntriesSheet && groupId != null && groupName != null) {
        val currentMemberIds = remember(memberItems) { memberItems.map { it.id }.toSet() }
        AddEntriesToGroupSheet(
            groupName = groupName,
            allLibrary = allLibrary,
            alreadyInGroupIds = currentMemberIds,
            onAddSelected = { ids -> onConfirmAddEntries(groupId, ids) },
            onDismiss = onDismissAddEntries
        )
    }
}

@Composable
private fun GroupFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) AccentGold else TextSecondary,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupFullCoverListRow(
    item: MediaCardSummary,
    showMediumLabel: Boolean,
    showScoreBadge: Boolean,
    showRemainingBadge: Boolean,
    showQuickProgressButton: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    isPinned: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onQuickProgress: () -> Unit,
    onRemoveFromGroup: () -> Unit
) {
    var showRowMenu by remember { mutableStateOf(false) }
    val coverUrl = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl
    val hideTracker = com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current
    val hideUser = com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current
    val score = (if (!hideUser) item.userRating?.takeIf { it > 0f } else null)
        ?: (if (!hideTracker) (item.imdbScore ?: item.communityScore)?.takeIf { it > 0f } else null)
    val shortMediaLabel = when (item.mediaType) {
        MediaType.VISUAL_NOVEL -> "VN"
        MediaType.FANFICTION -> "Fanfic"
        MediaType.ANIME -> "Anime"
        MediaType.MANGA -> "Manga"
        MediaType.NOVEL -> "Novel"
        MediaType.BOOK -> "Book"
        MediaType.SHOW -> "Show"
        MediaType.MOVIE -> "Movie"
        MediaType.GAME -> "Game"
        MediaType.COMIC -> "Comic"
        else -> item.mediaType.displayName
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.background(AccentGold.copy(alpha = 0.12f)) else Modifier
            )
            .drawBehind {
                drawLine(
                    color = Color.White.copy(alpha = 0.08f),
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 0.6.dp.toPx()
                )
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(vertical = 10.dp, horizontal = if (isSelected) 4.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Full-sized poster cover on the left (no #1/#2 numbers, no white outlines)
        Box(
            modifier = Modifier
                .width(76.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(DarkSurfaceCard)
        ) {
            GroupMemberThumbnail(item = item)
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) AccentGold else AmoledBlack.copy(alpha = 0.72f))
                        .border(1.5.dp, if (isSelected) AccentGold else Color.White.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(Icons.Default.Check, null, tint = AmoledBlack, modifier = Modifier.size(13.dp))
                    }
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (showMediumLabel) {
                Text(
                    text = shortMediaLabel,
                    color = AccentGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isPinned) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = "Pinned",
                        tint = AccentGold,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = buildString {
                        append(item.status.labelFor(item.mediaType))
                        val prog = item.currentProgress.toInt()
                        val tot = item.totalProgress?.toInt()
                        if (tot != null && tot > 0) {
                            append("  •  $prog / $tot")
                        } else if (prog > 0) {
                            append("  •  $prog")
                        }
                    },
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (showRemainingBadge) {
                    val rem = ((item.totalProgress ?: 0.0) - item.currentProgress).toInt()
                    if (rem > 0 && item.mediaType != MediaType.GAME && item.mediaType != MediaType.VISUAL_NOVEL) {
                        Text(
                            text = "+$rem",
                            color = AccentGold,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            if (showScoreBadge && score != null && score > 0f) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = String.format(java.util.Locale.US, "%.1f", score),
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (showQuickProgressButton && item.mediaType != MediaType.GAME && item.mediaType != MediaType.VISUAL_NOVEL) {
            IconButton(
                onClick = onQuickProgress,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(AccentGold.copy(alpha = 0.16f))
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "+1 Progress",
                    tint = AccentGold,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        if (!isSelectionMode) {
        Box {
            IconButton(onClick = { showRowMenu = true }) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Entry Options",
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(
                expanded = showRowMenu,
                onDismissRequest = { showRowMenu = false },
                containerColor = DarkSurfaceElevated
            ) {
                DropdownMenuItem(
                    text = { Text("Remove from Group", color = TextPrimary) },
                    onClick = {
                        showRowMenu = false
                        onRemoveFromGroup()
                    }
                )
            }
        }
        }
    }
}

@Composable
private fun GroupReorderList(
    items: List<MediaCardSummary>,
    onCommitOrder: (List<Long>) -> Unit
) {
    val hapticFeedback = LocalHapticFeedback.current
    val currentItems = remember { mutableStateListOf<MediaCardSummary>() }
    var isDraggingAny by remember { mutableStateOf(false) }
    var pendingCommit by remember { mutableStateOf<List<Long>?>(null) }

    LaunchedEffect(items) {
        val loadedIds = items.map { it.id }
        val pending = pendingCommit
        if (pending != null && loadedIds == pending) {
            pendingCommit = null
        }
        if (!isDraggingAny && pendingCommit == null && currentItems.map { it.id } != loadedIds) {
            currentItems.clear()
            currentItems.addAll(items)
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIdx = currentItems.indexOfFirst { it.id == from.key }
        val toIdx = currentItems.indexOfFirst { it.id == to.key }
        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
            currentItems.apply { add(toIdx, removeAt(fromIdx)) }
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun commitCurrent() {
        val ids = currentItems.map { it.id }
        pendingCommit = ids
        onCommitOrder(ids)
    }

    LazyColumn(
        state = lazyListState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        itemsIndexed(
            items = currentItems,
            key = { _, item -> item.id }
        ) { idx, item ->
            var rowMenuExpanded by remember(item.id) { mutableStateOf(false) }

            ReorderableItem(reorderableState, key = item.id) { isDragging ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 10f else 1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isDragging) DarkSurfaceElevated else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (isDragging) AccentGold.copy(alpha = 0.65f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .drawBehind {
                            if (!isDragging) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.08f),
                                    start = Offset(0f, size.height),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = 0.8.dp.toPx()
                                )
                            }
                        }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(DarkSurfaceCard)
                    ) {
                        GroupMemberThumbnail(item = item)
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = item.title,
                            color = TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.status.labelFor(item.mediaType),
                            color = TextSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { rowMenuExpanded = true },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Move Options",
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = rowMenuExpanded,
                            onDismissRequest = { rowMenuExpanded = false },
                            containerColor = DarkSurfaceElevated
                        ) {
                            if (idx > 0) {
                                DropdownMenuItem(
                                    text = { Text("Move to Top", color = TextPrimary) },
                                    onClick = {
                                        rowMenuExpanded = false
                                        val moved = currentItems.removeAt(idx)
                                        currentItems.add(0, moved)
                                        commitCurrent()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Move Up", color = TextPrimary) },
                                    onClick = {
                                        rowMenuExpanded = false
                                        val moved = currentItems.removeAt(idx)
                                        currentItems.add(idx - 1, moved)
                                        commitCurrent()
                                    }
                                )
                            }
                            if (idx < currentItems.lastIndex) {
                                DropdownMenuItem(
                                    text = { Text("Move Down", color = TextPrimary) },
                                    onClick = {
                                        rowMenuExpanded = false
                                        val moved = currentItems.removeAt(idx)
                                        currentItems.add(idx + 1, moved)
                                        commitCurrent()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to Bottom", color = TextPrimary) },
                                    onClick = {
                                        rowMenuExpanded = false
                                        val moved = currentItems.removeAt(idx)
                                        currentItems.add(moved)
                                        commitCurrent()
                                    }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .draggableHandle(
                                onDragStarted = {
                                    isDraggingAny = true
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragStopped = {
                                    isDraggingAny = false
                                    commitCurrent()
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.DragHandle,
                            contentDescription = "Reorder",
                            tint = if (isDragging) AccentGold else TextSecondary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddEntriesToGroupSheet(
    groupName: String,
    allLibrary: List<MediaCardSummary>,
    alreadyInGroupIds: Set<Long>,
    onAddSelected: (Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var search by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }

    val candidates = remember(allLibrary, alreadyInGroupIds, search) {
        val q = search.trim().lowercase()
        allLibrary
            .filter { it.id !in alreadyInGroupIds }
            .filter { item ->
                if (q.isBlank()) {
                    true
                } else {
                    val titleMatches = item.title.lowercase().contains(q)
                    val nativeTitle = item.nativeTitle
                    val nativeTitleMatches = nativeTitle != null && nativeTitle.lowercase().contains(q)
                    val searchAliases = item.searchAliases
                    val aliasesMatch = searchAliases != null && searchAliases.lowercase().contains(q)
                    titleMatches || nativeTitleMatches || aliasesMatch
                }
            }
            .sortedByDescending { it.lastUpdated }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.2f))
                )
            }

            Text(
                text = "Add Entries to \"$groupName\"",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextSecondary)
                        }
                    }
                },
                placeholder = { Text("Search library entries...", color = TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentGold,
                    unfocusedBorderColor = GlassBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = AccentGold
                ),
                modifier = Modifier.fillMaxWidth()
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
            ) {
                items(candidates, key = { it.id }) { item ->
                    val checked = item.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(DarkSurfaceCard)
                        ) {
                            GroupMemberThumbnail(item = item)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.mediaType.displayName,
                                color = TextSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(if (checked) AccentGold else Color.Transparent)
                                .border(1.5.dp, if (checked) AccentGold else TextMuted, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (checked) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = AmoledBlack, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.08f), contentColor = TextPrimary),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Text("Cancel", fontWeight = FontWeight.SemiBold)
                }
                Button(
                    enabled = selectedIds.isNotEmpty(),
                    onClick = { onAddSelected(selectedIds) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Text("Add (${selectedIds.size})", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun GroupMemberThumbnail(
    item: MediaCardSummary,
    modifier: Modifier = Modifier
) {
    val preferred = com.omnitrack.app.data.artwork.ArtworkModelResolver.preferredCover(item)
    val model = remember(preferred) {
        com.omnitrack.app.data.artwork.ArtworkModelResolver.toCoilModel(preferred, preferGridThumbnail = true)
    }
    var failed by remember(model) { mutableStateOf(false) }

    if (model != null && !failed) {
        AsyncImage(
            model = model,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            onError = { failed = true },
            modifier = modifier.fillMaxSize()
        )
    } else if (item.mediaType == MediaType.FANFICTION) {
        com.omnitrack.app.ui.components.FanficTypographicCover(
            title = item.title,
            author = item.bookAuthor,
            primaryFandom = item.fanficPrimaryFandom,
            sourceSite = item.fanficSourceSite,
            ratingCode = item.fanficRating,
            wordCount = item.fanficWordCount,
            isCrossover = item.fanficIsCrossover,
            compact = true,
            modifier = modifier.fillMaxSize()
        )
    } else {
        com.omnitrack.app.ui.components.EditorialTypographicCover(
            title = item.title,
            author = item.bookAuthor,
            badgeLabel = com.omnitrack.app.ui.components.resolveEditorialCoverBadge(
                mediaType = item.mediaType,
                isCustomEntry = item.isCustomEntry,
                localEpubUri = item.localEpubUri,
                platform = item.platform
            ),
            footerLabel = item.mediaType.displayName,
            compact = true,
            mini = true,
            modifier = modifier.fillMaxSize()
        )
    }
}

private fun itemMatchesGroupSearch(item: MediaCardSummary, q: String): Boolean {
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

private fun evaluateGroupMemberFilter(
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
