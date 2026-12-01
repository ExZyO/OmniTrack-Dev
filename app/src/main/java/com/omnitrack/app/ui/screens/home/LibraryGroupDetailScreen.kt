package com.omnitrack.app.ui.screens.home

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.MediaCard
import com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val prefManager = remember(context) {
        (context.applicationContext as OmniTrackApplication).preferenceManager
    }

    val allGroups by viewModel.allLibraryGroups.collectAsState()
    val allMemberships by viewModel.allLibraryGroupMemberships.collectAsState()
    val homeUiState by viewModel.uiState.collectAsState()
    val libSettings by prefManager.chimanewLibrarySettings.collectAsState(
        initial = PreferenceManager.cachedChimanewLibrarySettings
    )

    val group = remember(allGroups, groupId) { allGroups.firstOrNull { it.id == groupId } }
    val memberItems = remember(homeUiState.allMediaSummaries, allMemberships, groupId) {
        val summaryById = homeUiState.allMediaSummaries.associateBy { it.id }
        allMemberships
            .filter { it.groupId == groupId }
            .sortedWith(compareBy({ it.sortOrder }, { it.addedAtMs }))
            .mapNotNull { m -> summaryById[m.mediaId] }
    }

    var selectedMediaFilter by remember(groupId) { mutableStateOf<MediaType?>(null) }
    val availableMediaTypes = remember(memberItems) {
        memberItems.map { it.mediaType }.distinct()
    }
    LaunchedEffect(availableMediaTypes) {
        if (selectedMediaFilter != null && selectedMediaFilter !in availableMediaTypes) {
            selectedMediaFilter = null
        }
    }

    val displayedMembers = remember(memberItems, selectedMediaFilter) {
        val f = selectedMediaFilter ?: return@remember memberItems
        memberItems.filter { it.mediaType == f }
    }

    var isReorderMode by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAddEntriesSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = isReorderMode) {
        isReorderMode = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (isReorderMode) isReorderMode = false else onBack()
                }
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = group != null && !isReorderMode) {
                        showRenameDialog = true
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text(
                    text = group?.name ?: "Group",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isReorderMode) {
                        "Drag handle or tap menu to reorder"
                    } else if (memberItems.size == 1) {
                        "1 entry"
                    } else {
                        "${memberItems.size} entries"
                    },
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }

            if (isReorderMode) {
                TextButton(onClick = { isReorderMode = false }) {
                    Text(
                        text = "Done",
                        color = AccentGold,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            } else {
                IconButton(
                    onClick = {
                        coroutineScope.launch {
                            prefManager.setOpenedGroupGridView(!libSettings.openedGroupGridView)
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (libSettings.openedGroupGridView) Icons.Default.ViewAgenda else Icons.Default.GridView,
                        contentDescription = if (libSettings.openedGroupGridView) "Switch to Vertical View" else "Switch to Grid View",
                        tint = TextPrimary
                    )
                }

                if (memberItems.size > 1) {
                    IconButton(onClick = { isReorderMode = true }) {
                        Icon(
                            imageVector = Icons.Default.SwapVert,
                            contentDescription = "Reorder Entries",
                            tint = TextPrimary
                        )
                    }
                }

                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Group Options",
                            tint = TextPrimary
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = DarkSurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("Add Entries", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Add, null, tint = AccentGold) },
                            onClick = {
                                showOverflowMenu = false
                                showAddEntriesSheet = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Rename Group", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Edit, null, tint = TextSecondary) },
                            onClick = {
                                showOverflowMenu = false
                                showRenameDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (libSettings.showGroupMediumLabels) "Hide Medium Labels" else "Show Medium Labels",
                                    color = TextPrimary
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.Folder, null, tint = TextSecondary) },
                            onClick = {
                                showOverflowMenu = false
                                coroutineScope.launch {
                                    prefManager.setShowGroupMediumLabels(!libSettings.showGroupMediumLabels)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Group", color = Color(0xFFFCA5A5)) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = Color(0xFFFCA5A5)) },
                            onClick = {
                                showOverflowMenu = false
                                showDeleteConfirm = true
                            }
                        )
                    }
                }
            }
        }

        // Optional medium filter pills (shown only when group has >1 media type)
        if (!isReorderMode && availableMediaTypes.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GroupFilterChip(
                    label = "All",
                    selected = selectedMediaFilter == null,
                    onClick = { selectedMediaFilter = null }
                )
                availableMediaTypes.forEach { mt ->
                    GroupFilterChip(
                        label = mt.displayName,
                        selected = selectedMediaFilter == mt,
                        onClick = {
                            selectedMediaFilter = if (selectedMediaFilter == mt) null else mt
                        }
                    )
                }
            }
        }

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
                    onCommitOrder = { orderedIds ->
                        viewModel.reorderLibraryGroupMembers(groupId, orderedIds)
                    }
                )
            }

            displayedMembers.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "This group has no entries yet",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Button(
                            onClick = { showAddEntriesSheet = true },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add Entries", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            libSettings.openedGroupGridView -> {
                val cols = if (libSettings.portraitColumns == 0) 3 else libSettings.portraitColumns.coerceIn(2, 5)
                val gridState = rememberLazyGridState()
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    gridItemsIndexed(
                        items = displayedMembers,
                        key = { _, it -> "grp_grid_${it.id}" }
                    ) { _, item ->
                        MediaCard(
                            item = item,
                            showQuickProgressButton = libSettings.showQuickContinue,
                            showRemainingBadge = libSettings.showRemainingBadge,
                            showTypeBadge = libSettings.showGroupMediumLabels,
                            showScoreBadge = libSettings.showScoreBadge,
                            displayMode = libSettings.displayMode,
                            onCardClick = {
                                ActiveSiblingHolder.setSiblings(displayedMembers.map { it.id })
                                onItemClick(item.id)
                            },
                            onQuickProgress = { viewModel.incrementProgress(item) }
                        )
                    }
                }
            }

            else -> {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = displayedMembers,
                        key = { "grp_row_${it.id}" }
                    ) { item ->
                        GroupFullCoverListRow(
                            item = item,
                            showMediumLabel = libSettings.showGroupMediumLabels,
                            onClick = {
                                ActiveSiblingHolder.setSiblings(displayedMembers.map { it.id })
                                onItemClick(item.id)
                            },
                            onRemoveFromGroup = {
                                viewModel.assignMediaToGroup(item.id, null)
                                Toast.makeText(context, "Removed \"${item.title}\" from group", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            }
        }
    }

    if (showRenameDialog && group != null) {
        var nameInput by remember(group.name) { mutableStateOf(group.name) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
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
                    onClick = {
                        viewModel.renameLibraryGroup(group.id, nameInput.trim())
                        showRenameDialog = false
                    }
                ) {
                    Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showDeleteConfirm && group != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = DarkSurface,
            title = { Text("Delete \"${group.name}\"?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Entries inside this group will stay safe in your main Library and won't be deleted.",
                    color = TextSecondary,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteLibraryGroup(group.id)
                        onBack()
                    }
                ) {
                    Text("Delete Group", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showAddEntriesSheet && group != null) {
        val currentMemberIds = remember(memberItems) { memberItems.map { it.id }.toSet() }
        AddEntriesToGroupSheet(
            groupName = group.name,
            allLibrary = homeUiState.allMediaSummaries,
            alreadyInGroupIds = currentMemberIds,
            onAddSelected = { selectedIds ->
                if (selectedIds.isNotEmpty()) {
                    viewModel.assignMediaListToGroup(selectedIds.toList(), group.id)
                }
                showAddEntriesSheet = false
            },
            onDismiss = { showAddEntriesSheet = false }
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
    onClick: () -> Unit,
    onRemoveFromGroup: () -> Unit
) {
    var showRowMenu by remember { mutableStateOf(false) }
    val coverUrl = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl
    val score = item.userRating ?: item.imdbScore ?: item.communityScore

    Row(
        modifier = Modifier
            .fillMaxWidth()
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
                onLongClick = { showRowMenu = true }
            )
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Full-sized poster cover on the left (no #1/#2 numbers, no borders)
        Box(
            modifier = Modifier
                .width(76.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(DarkSurfaceCard)
        ) {
            AsyncImage(
                model = if (coverUrl.startsWith("http")) LosslessCoverMapper.toGridThumbnailUrl(coverUrl) else coverUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (showMediumLabel) {
                Text(
                    text = item.mediaType.displayName,
                    color = AccentGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            Text(
                text = item.title,
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 19.sp
            )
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
                overflow = TextOverflow.Ellipsis
            )
            if (score != null && score > 0f) {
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
                    val coverUrl = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(DarkSurfaceCard)
                    ) {
                        AsyncImage(
                            model = if (coverUrl.startsWith("http")) LosslessCoverMapper.toGridThumbnailUrl(coverUrl) else coverUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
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
            .filter { q.isBlank() || it.title.lowercase().contains(q) }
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
                    val coverUrl = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl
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
                            AsyncImage(
                                model = if (coverUrl.startsWith("http")) LosslessCoverMapper.toGridThumbnailUrl(coverUrl) else coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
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
