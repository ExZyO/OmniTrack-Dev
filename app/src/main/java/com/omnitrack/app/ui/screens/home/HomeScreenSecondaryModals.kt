package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.AddToLibraryOrganizeSheet
import com.omnitrack.app.ui.components.ArtworkPickerBottomSheet
import com.omnitrack.app.ui.components.CustomEntryEditorSheet
import com.omnitrack.app.ui.components.MultiSelectCategoriesSheet
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import android.widget.Toast
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreenSecondaryModalsHost(
    viewModel: HomeViewModel,
    prefManager: PreferenceManager,
    uiState: HomeUiState,
    allCategories: List<com.omnitrack.app.data.db.entity.CategoryEntity>,
    categoryAssignments: Map<Long, Set<Long>>,
    allLibraryGroups: List<com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    allLibraryGroupMemberships: List<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>,
    libSettings: ChimanewLibrarySettings,
    visibleMediaTypes: List<MediaType>,
    promptCategoriesOnAdd: Boolean,
    promptGroupOnAdd: Boolean,
    promptCategoriesInQueue: Boolean,
    promptGroupInQueue: Boolean,
    modalState: HomeScreenUiModalState,
    onNavigateToManageCategories: () -> Unit,
    onOpenLocalBookPicker: () -> Unit,
    onNavigateToChimanewBridge: () -> Unit,
    onItemClick: (Long) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    if (modalState.showMultiSelectCategoriesSheet && modalState.selectedLibraryIds.isNotEmpty()) {
        MultiSelectCategoriesSheet(
            selectedMediaIds = modalState.selectedLibraryIds,
            categories = allCategories,
            categoryAssignments = categoryAssignments,
            onCreateCategory = { name -> viewModel.createCategory(name) },
            onCreateCategoryWithId = { name, onId -> viewModel.createCategory(name, onId) },
            onApplyChanges = { addIds, removeIds ->
                val targetIds = modalState.selectedLibraryIds
                coroutineScope.launch { prefManager.assignCategoriesToMediaBatch(targetIds, addIds, removeIds) }
                Toast.makeText(context, "Updated categories for ${targetIds.size} items", Toast.LENGTH_SHORT).show()
            },
            onOpenManageCategories = {
                modalState.showMultiSelectCategoriesSheet = false
                onNavigateToManageCategories()
            },
            onDismiss = { modalState.showMultiSelectCategoriesSheet = false }
        )
    }

    if (modalState.showCustomEntrySheet) {
        var pendingProgressUnit by remember { mutableStateOf<String?>(null) }
        CustomEntryEditorSheet(
            existingItem = null,
            initialTitle = modalState.customEntryInitTitle,
            initialMediaType = modalState.customEntryInitType,
            availableCategories = allCategories,
            linkableSeries = uiState.allMediaSummaries,
            visibleMediaTypes = visibleMediaTypes,
            initialCategoryIds = libSettings.defaultCategoryId?.let { setOf(it) } ?: emptySet(),
            onProgressUnitSelected = { unit -> pendingProgressUnit = unit },
            onCreateCategory = { name, onCreated -> viewModel.createCategory(name, onCreated) },
            onSaveFull = { entity, catIds, vnRoutes ->
                val unitToSave = pendingProgressUnit
                pendingProgressUnit = null
                modalState.showCustomEntrySheet = false
                viewModel.createCustomMediaEntry(entity = entity, categoryIds = catIds, prefManager = prefManager, vnRoutes = vnRoutes) { newId ->
                    if (newId > 0L) {
                        if (unitToSave != null) {
                            coroutineScope.launch { prefManager.setEntryProgressUnit(newId, unitToSave) }
                        }
                        onItemClick(newId)
                    }
                }
            },
            onSaveWithCategories = { entity, catIds ->
                val unitToSave = pendingProgressUnit
                pendingProgressUnit = null
                modalState.showCustomEntrySheet = false
                viewModel.createCustomMediaEntry(entity = entity, categoryIds = catIds, prefManager = prefManager) { newId ->
                    if (newId > 0L) {
                        if (unitToSave != null) {
                            coroutineScope.launch { prefManager.setEntryProgressUnit(newId, unitToSave) }
                        }
                        onItemClick(newId)
                    }
                }
            },
            onSave = { entity ->
                val unitToSave = pendingProgressUnit
                pendingProgressUnit = null
                modalState.showCustomEntrySheet = false
                viewModel.createCustomMediaEntry(entity, prefManager = prefManager) { newId ->
                    if (newId > 0L) {
                        if (unitToSave != null) {
                            coroutineScope.launch { prefManager.setEntryProgressUnit(newId, unitToSave) }
                        }
                        onItemClick(newId)
                    }
                }
            },
            onDismiss = { modalState.showCustomEntrySheet = false }
        )
    }

    val targetArtMediaId = modalState.artworkPickerMediaId
    if (targetArtMediaId != null) {
        val artItemState by remember(targetArtMediaId) { viewModel.observeMediaById(targetArtMediaId) }.collectAsState(initial = null)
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
                    artItem.excludedArtSources?.split(",")?.map { it.trim().uppercase() }?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
                },
                onExcludedSourcesChanged = { excluded -> viewModel.updateItemExcludedArtSources(artItem.id, excluded) },
                currentBannerFocalX = artItem.bannerFocalX,
                currentBannerFocalY = artItem.bannerFocalY,
                currentBannerZoom = artItem.bannerZoom,
                onBannerFramingChanged = { fx, fy, z -> viewModel.updateItemBannerFraming(artItem.id, fx, fy, z) },
                onDismiss = { modalState.artworkPickerMediaId = null },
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

    if (modalState.showDiscordInviteSheet) {
        com.omnitrack.app.ui.components.DiscordCommunityBottomSheet(
            onJoin = {
                modalState.showDiscordInviteSheet = false
                coroutineScope.launch { prefManager.setHasSeenDiscordInvitePrompt(true) }
                com.omnitrack.app.ui.components.openDiscordInvite(context)
            },
            onDismiss = {
                modalState.showDiscordInviteSheet = false
                coroutineScope.launch { prefManager.setHasSeenDiscordInvitePrompt(true) }
            }
        )
    }

    if (modalState.showBatchDeleteConfirm) {
        val groupIds = modalState.selectedGroupIds
        val looseIds = modalState.selectedLibraryIds
        if (groupIds.isNotEmpty()) {
            val containedCount = remember(groupIds, allLibraryGroups, allLibraryGroupMemberships) {
                val childrenByParent = allLibraryGroups.groupBy { it.parentGroupId }
                val membersByGroup = allLibraryGroupMemberships.groupBy { it.groupId }
                val visited = HashSet<Long>()
                val queue = ArrayDeque<Long>()
                groupIds.forEach { queue.add(it) }
                val uniqueMedia = HashSet<Long>()
                while (queue.isNotEmpty()) {
                    val cur = queue.removeFirst()
                    if (!visited.add(cur)) continue
                    membersByGroup[cur].orEmpty().forEach { uniqueMedia.add(it.mediaId) }
                    childrenByParent[cur].orEmpty().forEach { child ->
                        if (child.id !in visited) queue.add(child.id)
                    }
                }
                uniqueMedia.size
            }
            val groupLabel = "${groupIds.size} Selected Group${if (groupIds.size == 1) "" else "s"}"
            val titleText = if (looseIds.isNotEmpty()) {
                "Delete $groupLabel + ${looseIds.size} Item${if (looseIds.size == 1) "" else "s"}?"
            } else {
                "Delete $groupLabel?"
            }
            val bodyText = if (containedCount > 0) {
                "Choose whether to remove only the selected group${if (groupIds.size == 1) "" else "s"} (keeping $containedCount entr${if (containedCount == 1) "y" else "ies"} safe in your Library), or permanently delete the group${if (groupIds.size == 1) "" else "s"} along with all $containedCount entr${if (containedCount == 1) "y" else "ies"} inside."
            } else {
                "The selected group${if (groupIds.size == 1) "" else "s"} contain no entries. Confirm to remove them."
            }
            AlertDialog(
                onDismissRequest = { modalState.showBatchDeleteConfirm = false },
                containerColor = AmoledBlack,
                title = { Text(titleText, color = TextPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(text = bodyText, fontSize = 13.sp, color = TextSecondary)
                        TextButton(
                            onClick = {
                                modalState.showBatchDeleteConfirm = false
                                viewModel.batchDeleteGroups(groupIds, looseIds, deleteContainedMedia = false)
                                val msg = if (looseIds.isNotEmpty()) {
                                    "Deleted ${groupIds.size} group(s) & ${looseIds.size} loose item(s)"
                                } else {
                                    "Deleted ${groupIds.size} group(s); entries kept"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                modalState.isLibraryMultiSelect = false
                                modalState.selectedLibraryIds = emptySet()
                                modalState.selectedGroupIds = emptySet()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Delete Groups Only", color = AccentGold, fontWeight = FontWeight.Bold)
                        }
                        if (containedCount > 0) {
                            TextButton(
                                onClick = {
                                    modalState.showBatchDeleteConfirm = false
                                    viewModel.batchDeleteGroups(groupIds, looseIds, deleteContainedMedia = true)
                                    Toast.makeText(
                                        context,
                                        "Deleted ${groupIds.size} group(s) & entries inside",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    modalState.isLibraryMultiSelect = false
                                    modalState.selectedLibraryIds = emptySet()
                                    modalState.selectedGroupIds = emptySet()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Delete Groups & Entries", color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                            }
                        }
                        TextButton(
                            onClick = { modalState.showBatchDeleteConfirm = false },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Cancel", color = TextSecondary)
                        }
                    }
                },
                confirmButton = {}
            )
        } else {
            AlertDialog(
                onDismissRequest = { modalState.showBatchDeleteConfirm = false },
                containerColor = AmoledBlack,
                title = { Text("Delete ${looseIds.size} Selected Items?", color = TextPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        text = "This permanently removes the selected entries and their local notes/history from your OmniTrack Library.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            modalState.showBatchDeleteConfirm = false
                            viewModel.batchDeleteItems(looseIds)
                            Toast.makeText(context, "Deleted ${looseIds.size} items", Toast.LENGTH_SHORT).show()
                            modalState.isLibraryMultiSelect = false
                            modalState.selectedLibraryIds = emptySet()
                            modalState.selectedGroupIds = emptySet()
                        }
                    ) {
                        Text("Delete All", color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { modalState.showBatchDeleteConfirm = false }) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            )
        }
    }

    if (modalState.showLibraryQuickAddSheet) {
        LibraryQuickAddSheet(
            onAddCustomEntry = { modalState.showCustomEntrySheet = true },
            onImportFanfiction = {
                modalState.fanficImportInitialTab = 0
                modalState.fanficImportInitialUrl = ""
                modalState.showFanficImportSheet = true
            },
            onImportLocalBooks = onOpenLocalBookPicker,
            onSyncTrackers = { modalState.showLibraryTrackerAccountsSheet = true },
            onOpenChimanewBridge = onNavigateToChimanewBridge,
            onOpenBackupRestore = { modalState.showLibraryBackupRestoreSheet = true },
            onDismiss = { modalState.showLibraryQuickAddSheet = false }
        )
    }

    if (modalState.showLibraryTrackerAccountsSheet) {
        com.omnitrack.app.ui.components.TrackerAccountsSheet(
            onDismiss = { modalState.showLibraryTrackerAccountsSheet = false }
        )
    }

    if (modalState.showLibraryBackupRestoreSheet) {
        com.omnitrack.app.ui.components.BackupRestoreSheet(
            onDismiss = { modalState.showLibraryBackupRestoreSheet = false }
        )
    }

    if (modalState.showFanficImportSheet) {
        com.omnitrack.app.ui.components.FanficImportSheet(
            initialTab = modalState.fanficImportInitialTab,
            initialUrl = modalState.fanficImportInitialUrl,
            onDismiss = {
                modalState.showFanficImportSheet = false
                modalState.fanficImportInitialUrl = ""
            },
            onOpenDetail = { id ->
                modalState.showFanficImportSheet = false
                modalState.fanficImportInitialUrl = ""
                onItemClick(id)
            }
        )
    }

    if (modalState.showBatchGroupSheet && modalState.selectedLibraryIds.isNotEmpty()) {
        val batchTargetIds = modalState.selectedLibraryIds.toList()
        val commonGroupIds = remember(batchTargetIds, allLibraryGroupMemberships) {
            val map = allLibraryGroupMemberships.groupBy({ it.mediaId }, { it.groupId }).mapValues { it.value.toSet() }
            batchTargetIds.map { map[it].orEmpty() }.reduceOrNull { acc, set -> acc.intersect(set) } ?: emptySet()
        }
        AddToLibraryOrganizeSheet(
            entryTitle = "${batchTargetIds.size} selected entries",
            showCategoriesSection = false,
            showGroupSection = true,
            categories = emptyList(),
            initialCategoryIds = emptySet(),
            groups = allLibraryGroups,
            initialGroupIds = commonGroupIds,
            dismissLabel = "Cancel",
            onCreateCategory = { _, _ -> },
            onCreateGroup = { name, cb -> viewModel.createLibraryGroup(name, cb) },
            onConfirm = { _, chosenGroupIds ->
                val addIds = chosenGroupIds - commonGroupIds
                val removeIds = if (chosenGroupIds.isEmpty()) allLibraryGroups.map { it.id }.toSet() else commonGroupIds - chosenGroupIds
                viewModel.updateBatchMediaGroups(batchTargetIds, addIds, removeIds)
                Toast.makeText(
                    context,
                    if (chosenGroupIds.isEmpty()) "Removed ${batchTargetIds.size} entries from groups" else "Updated groups for ${batchTargetIds.size} entries",
                    Toast.LENGTH_SHORT
                ).show()
                modalState.showBatchGroupSheet = false
                modalState.isLibraryMultiSelect = false
                modalState.selectedLibraryIds = emptySet()
            },
            onDismiss = { modalState.showBatchGroupSheet = false }
        )
    }

    modalState.ttsQueuePreselectedMediaIds?.let { preIds ->
        com.omnitrack.app.ui.screens.reader.VmTtsMultiBookEnqueueDialog(
            preselectedMediaIds = preIds,
            onDismiss = { modalState.ttsQueuePreselectedMediaIds = null },
            onSubmitted = { modalState.ttsQueuePreselectedMediaIds = null }
        )
    }

    modalState.pendingOrganizeAdded?.let { (addedMediaId, addedTitle, isFromQueue) ->
        val showCats = if (isFromQueue) promptCategoriesInQueue else promptCategoriesOnAdd
        val showGrps = if (isFromQueue) promptGroupInQueue else promptGroupOnAdd
        AddToLibraryOrganizeSheet(
            entryTitle = addedTitle,
            showCategoriesSection = showCats,
            showGroupSection = showGrps,
            categories = allCategories,
            initialCategoryIds = categoryAssignments[addedMediaId].orEmpty(),
            groups = allLibraryGroups,
            initialGroupIds = allLibraryGroupMemberships.filter { it.mediaId == addedMediaId }.map { it.groupId }.toSet(),
            dismissLabel = "Skip",
            isFromDiscoveryQueue = isFromQueue,
            promptCategoriesInQueue = promptCategoriesInQueue,
            promptGroupInQueue = promptGroupInQueue,
            onTogglePromptCategoriesInQueue = if (isFromQueue) { enabled -> coroutineScope.launch { prefManager.setPromptCategoriesInQueue(enabled) } } else null,
            onTogglePromptGroupInQueue = if (isFromQueue) { enabled -> coroutineScope.launch { prefManager.setPromptGroupInQueue(enabled) } } else null,
            onCreateCategory = { name, cb -> viewModel.createCategory(name, cb) },
            onCreateGroup = { name, cb -> viewModel.createLibraryGroup(name, cb) },
            onConfirm = { chosenCats, chosenGroupIds ->
                if (showCats) coroutineScope.launch { prefManager.setMediaCategories(addedMediaId, chosenCats) }
                if (showGrps) viewModel.setMediaGroups(addedMediaId, chosenGroupIds)
                modalState.pendingOrganizeAdded = null
            },
            onDismiss = { modalState.pendingOrganizeAdded = null }
        )
    }
}

