package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun GroupFilterChip(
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
internal fun GroupFullCoverListRow(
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
internal fun GroupReorderList(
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
                            maxLines = 3,
                            lineHeight = 18.5.sp,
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
