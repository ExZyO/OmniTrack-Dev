package com.omnitrack.app.ui.screens.home

import android.content.res.Configuration
import kotlin.math.roundToInt
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.preferences.LibraryDisplayMode
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.ui.components.LibraryGroupCardModel
import com.omnitrack.app.ui.components.LibraryGroupGridCard
import com.omnitrack.app.ui.components.LibraryGroupListRow
import com.omnitrack.app.ui.components.MediaCard
import com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun LibraryGroupBodyContent(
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
            val configuration = LocalConfiguration.current
            val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val cols = when {
                posterStyle.isLandscape -> if (isLandscape) 2 else 1
                isLandscape -> effectiveSettings.landscapeColumns.coerceIn(4, 8)
                effectiveSettings.portraitColumns > 0 -> effectiveSettings.portraitColumns.coerceIn(2, 6)
                // Auto (0): derive from Card Width like the main library grid.
                else -> ((configuration.screenWidthDp - 28f) / (posterStyle.widthDp + 8f)).roundToInt().coerceIn(2, 6)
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
internal fun LibraryGroupTopBar(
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
    onChangeCover: () -> Unit = {},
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
                        imageVector = Icons.Outlined.FilterList,
                        contentDescription = "Group Filter, Sort & Display",
                        tint = if (hasActiveFilters) com.omnitrack.app.ui.theme.FilterActiveYellow else TextPrimary,
                        modifier = Modifier.size(21.dp)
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
                            text = { Text("Change Group Cover", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Image, null, tint = AccentGold) },
                            onClick = onChangeCover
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
