package com.omnitrack.app.ui.screens.home

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.GroupViewSettings
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.AddToLibraryOrganizeSheet
import com.omnitrack.app.ui.components.ArtworkPickerBottomSheet
import com.omnitrack.app.ui.components.MultiSelectBottomActionDock
import com.omnitrack.app.ui.components.MultiSelectCategoriesSheet
import com.omnitrack.app.ui.screens.home.views.GroupOptionsSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun LibraryGroupDetailMultiSelectDock(
    visible: Boolean,
    groupId: Long,
    selectedIds: Set<Long>,
    selectedChildGroupIds: Set<Long>,
    displayedMembers: List<MediaCardSummary>,
    allMediaSummaries: List<MediaCardSummary>,
    pinnedMediaIds: Set<Long>,
    pinnedGroupIds: Set<Long>,
    context: Context,
    coroutineScope: CoroutineScope,
    prefManager: PreferenceManager,
    viewModel: HomeViewModel,
    onClearMultiSelect: () -> Unit,
    onOpenCategories: () -> Unit,
    onMoveToGroup: () -> Unit,
    onOpenDetails: (Long) -> Unit,
    onCustomizeArtwork: (Long) -> Unit,
    onRequestBatchDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val singleSelectedType = remember(selectedIds, displayedMembers) {
        if (selectedIds.size != 1) null
        else displayedMembers.firstOrNull { it.id in selectedIds }?.mediaType
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(160)) + slideInVertically(initialOffsetY = { it / 2 }),
        exit = fadeOut(animationSpec = tween(160)),
        modifier = modifier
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
                onClearMultiSelect()
            },
            onOpenCategories = onOpenCategories,
            onMoveToGroup = onMoveToGroup,
            onRemoveFromGroup = {
                val ids = selectedIds.toList()
                viewModel.removeMediaListFromGroup(groupId, ids)
                Toast.makeText(context, "Removed ${ids.size} entries from group", Toast.LENGTH_SHORT).show()
                onClearMultiSelect()
            },
            onOpenDetails = {
                val singleId = selectedIds.firstOrNull()
                if (singleId != null && selectedIds.size == 1) {
                    onClearMultiSelect()
                    onOpenDetails(singleId)
                }
            },
            onCustomizeArtwork = {
                val singleId = selectedIds.firstOrNull()
                if (singleId != null && selectedIds.size == 1) {
                    onClearMultiSelect()
                    onCustomizeArtwork(singleId)
                }
            },
            onMarkCompleted = {
                val ids = selectedIds
                viewModel.batchMarkCompleted(ids)
                Toast.makeText(context, "Marked ${ids.size} items completed", Toast.LENGTH_SHORT).show()
                onClearMultiSelect()
            },
            onMarkUnread = {
                val ids = selectedIds
                viewModel.batchMarkUnread(ids)
                Toast.makeText(context, "Reset ${ids.size} items to unread (0)", Toast.LENGTH_SHORT).show()
                onClearMultiSelect()
            },
            onIncrementProgress = {
                val ids = selectedIds
                val targets = allMediaSummaries.filter { it.id in ids }
                viewModel.batchIncrementProgress(targets)
                Toast.makeText(context, "Incremented progress on ${targets.size} items", Toast.LENGTH_SHORT).show()
            },
            onSetStatus = { st ->
                val ids = selectedIds
                viewModel.batchSetStatus(ids, st)
                Toast.makeText(context, "Updated ${ids.size} items to ${st.labelFor(singleSelectedType)}", Toast.LENGTH_SHORT).show()
                onClearMultiSelect()
            },
            onSyncTrackers = {
                val ids = selectedIds
                Toast.makeText(context, "Syncing ${ids.size} items...", Toast.LENGTH_SHORT).show()
                viewModel.batchSyncToTrackers(ids) { count ->
                    Toast.makeText(context, "Synced $count / ${ids.size} items to trackers", Toast.LENGTH_SHORT).show()
                }
                onClearMultiSelect()
            },
            onDeleteSelected = {
                if (selectedIds.isNotEmpty() || selectedChildGroupIds.isNotEmpty()) onRequestBatchDelete()
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryGroupDetailSheetsHost(
    group: LibraryGroupEntity?,
    groupId: Long,
    effectiveSettings: GroupViewSettings,
    hasCustomOverride: Boolean,
    availableMediaTypes: List<MediaType>,
    selectedIds: Set<Long>,
    allCategories: List<CategoryEntity>,
    categoryAssignments: Map<Long, Set<Long>>,
    allGroups: List<LibraryGroupEntity>,
    allMemberships: List<LibraryGroupItemEntity>,
    allMediaSummaries: List<MediaCardSummary>,
    memberItems: List<MediaCardSummary>,
    childGroups: List<LibraryGroupEntity>,
    showGroupOptionsSheet: Boolean,
    showMultiSelectCategoriesSheet: Boolean,
    showBatchGroupsSheet: Boolean,
    artworkPickerMediaId: Long?,
    showCoverPickerSheet: Boolean,
    context: Context,
    coroutineScope: CoroutineScope,
    prefManager: PreferenceManager,
    viewModel: HomeViewModel,
    onRandomShuffle: () -> Unit,
    onResetSearch: () -> Unit,
    onDismissGroupOptions: () -> Unit,
    onDismissMultiSelectCategories: () -> Unit,
    onNavigateToManageCategories: () -> Unit,
    onDismissBatchGroups: () -> Unit,
    onClearMultiSelect: () -> Unit,
    onDismissArtworkPicker: () -> Unit,
    onDismissCoverPicker: () -> Unit
) {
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
                if (key == LibrarySortOption.RANDOM.name) onRandomShuffle()
                coroutineScope.launch {
                    prefManager.updatePerGroupSettings(groupId) { it.copy(sortOption = key, sortAscending = asc) }
                }
            },
            onResetFilters = {
                onResetSearch()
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
            onDismiss = onDismissGroupOptions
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
                onDismissMultiSelectCategories()
                onNavigateToManageCategories()
            },
            onDismiss = onDismissMultiSelectCategories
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
                onDismissBatchGroups()
                onClearMultiSelect()
            },
            onDismiss = onDismissBatchGroups
        )
    }

    if (artworkPickerMediaId != null) {
        val artItemState by remember(artworkPickerMediaId) {
            viewModel.observeMediaById(artworkPickerMediaId)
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
                onDismiss = onDismissArtworkPicker,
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
        val allGroupEntries = remember(memberItems, childGroups, allMemberships, allMediaSummaries) {
            collectAllDescendantGroupEntries(memberItems, childGroups, allGroups, allMemberships, allMediaSummaries)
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
            onDismiss = onDismissCoverPicker
        )
    }
}
