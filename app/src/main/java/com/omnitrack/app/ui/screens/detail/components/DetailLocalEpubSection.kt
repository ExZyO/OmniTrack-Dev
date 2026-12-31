package com.omnitrack.app.ui.screens.detail.components

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailLocalEpubSection(
    epubs: List<LocalEpubFileEntity>,
    hasOnlineMetadata: Boolean,
    showOnlineLinkButton: Boolean = true,
    watchedVolumes: Set<Int> = emptySet(),
    onOpenEpub: (LocalEpubFileEntity) -> Unit,
    onAddManualEpubs: () -> Unit,
    onRenameEpub: (LocalEpubFileEntity, String?) -> Unit,
    onUnlinkEpub: (LocalEpubFileEntity) -> Unit,
    onLinkOnlineMetadata: () -> Unit,
    onUnlinkOnlineMetadata: () -> Unit = {},
    onToggleEpubRead: (Int, LocalEpubFileEntity, Boolean) -> Unit = { _, _, _ -> },
    onReorderEpubs: (List<String>) -> Unit = {},
    onLoadMoveTargets: suspend () -> List<Pair<Long, String>> = { emptyList() },
    onMoveEpubToEntry: (LocalEpubFileEntity, Long) -> Unit = { _, _ -> },
    pinnedGroups: Set<String> = emptySet(),
    onTogglePinEpub: (LocalEpubFileEntity) -> Unit = {},
    onTogglePinGroup: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var editingEpub by remember { mutableStateOf<LocalEpubFileEntity?>(null) }
    var movingEpub by remember { mutableStateOf<LocalEpubFileEntity?>(null) }
    var moveTargets by remember { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
    var isExpanded by rememberSaveable(epubs.firstOrNull()?.mediaId) { mutableStateOf(false) }
    var showReorderSheet by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        if (epubs.isEmpty()) {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onAddManualEpubs)
                    .padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Local EPUB",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "+ Link EPUB",
                        color = TextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            return
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { isExpanded = !isExpanded }
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (epubs.size > 1) "LOCAL EPUB VOLUMES (${epubs.size})" else "LOCAL EPUB FILE",
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (epubs.size > 1 && isExpanded) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (showReorderSheet) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                            .clickable { showReorderSheet = true }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapVert,
                            contentDescription = "Reorder EPUBs",
                            tint = if (showReorderSheet) AccentGold else TextPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onAddManualEpubs)
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "+ EPUB",
                        color = TextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (showOnlineLinkButton) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable(onClick = onLinkOnlineMetadata)
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (hasOnlineMetadata) "Relink Info" else "Link Info",
                            color = TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = isExpanded,
            enter = androidx.compose.animation.expandVertically(
                animationSpec = androidx.compose.animation.core.tween(260)
            ) + androidx.compose.animation.fadeIn(
                animationSpec = androidx.compose.animation.core.tween(200)
            ),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = androidx.compose.animation.core.tween(220)
            ) + androidx.compose.animation.fadeOut(
                animationSpec = androidx.compose.animation.core.tween(160)
            )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                val groupedBySubfolder = remember(epubs, pinnedGroups) {
                    val map = epubs.groupBy { it.subfolderGroup?.takeIf { g -> g.isNotBlank() } }
                    val sortedKeys = map.keys.sortedWith(
                        compareBy<String?> { it != null }
                            .thenByDescending { it != null && it in pinnedGroups }
                            .thenBy { it?.lowercase().orEmpty() }
                    )
                    sortedKeys.map { k -> k to (map[k].orEmpty()) }
                }
                var globalIdx = 0
                groupedBySubfolder.forEach { (subGroup, groupEpubs) ->
                    if (!subGroup.isNullOrBlank()) {
                        val isGroupPinned = subGroup in pinnedGroups
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "GROUP · ${subGroup.uppercase()}",
                                color = AccentGold.copy(alpha = 0.85f),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            )
                            IconButton(
                                onClick = { onTogglePinGroup(subGroup) },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    imageVector = if (isGroupPinned) androidx.compose.material.icons.Icons.Filled.PushPin else androidx.compose.material.icons.Icons.Outlined.PushPin,
                                    contentDescription = if (isGroupPinned) "Unpin group" else "Pin group",
                                    tint = if (isGroupPinned) AccentGold else TextMuted.copy(alpha = 0.6f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    groupEpubs.forEach { epub ->
                        val idx = globalIdx++
            val pct = epub.readerProgressPercent.takeIf { it > 0f } ?: epub.moonProgressPercent
            val volNum = epub.volumeNumber?.takeIf { it > 0 && it < 1000 } ?: (idx + 1)
            val isCompleted = (pct != null && pct >= 95f) || volNum in watchedVolumes
            val label = epub.volumeLabel?.takeIf { it.isNotBlank() }
                ?: epub.volumeNumber?.let { "Vol. $it" }
                ?: epub.displayTitle
            val wordsPart = epub.wordCount?.takeIf { it > 0 }?.let { words ->
                when {
                    words >= 1_000_000 -> String.format(java.util.Locale.US, "%.2fM words", words / 1_000_000.0)
                    words >= 1_000 -> String.format(java.util.Locale.US, "%.1fk words", words / 1_000.0)
                    else -> "$words words"
                }
            }
            val progressPart = when {
                isCompleted && pct != null && pct >= 95f -> "100% read"
                isCompleted -> "Read"
                pct != null && pct >= 1f -> "${pct.roundToInt()}% read"
                epub.chapterCount != null && epub.chapterCount >= 15 -> "${epub.chapterCount} chapters"
                else -> null
            }
            val subtitle = listOfNotNull(
                progressPart,
                wordsPart,
                epub.fileName.substringBeforeLast('.')
            ).joinToString(" · ")
            val exactLocation = remember(epub.uri, epub.readablePath) {
                com.omnitrack.app.data.reader.EpubSessionOpener.formatExactEpubLocation(epub.uri, epub.readablePath)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenEpub(epub) }
                    .padding(vertical = 11.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            color = if (pct != null && pct in 1f..94.9f) AccentGold else TextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = exactLocation,
                            color = TextMuted.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (pct != null && pct in 1f..94.9f) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(Color.White.copy(alpha = 0.1f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth((pct / 100f).coerceIn(0f, 1f))
                                        .height(2.dp)
                                        .background(AccentGold)
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = { onTogglePinEpub(epub) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = if (epub.isPinned) androidx.compose.material.icons.Icons.Filled.PushPin else androidx.compose.material.icons.Icons.Outlined.PushPin,
                            contentDescription = if (epub.isPinned) "Unpin book" else "Pin book",
                            tint = if (epub.isPinned) AccentGold else TextMuted.copy(alpha = 0.55f),
                            modifier = Modifier.size(14.dp)
                        )
                    }

                    IconButton(
                        onClick = { editingEpub = epub },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit volume",
                            tint = TextMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }

                    IconButton(
                        onClick = { onToggleEpubRead(idx, epub, !isCompleted) },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = if (isCompleted) "Mark unread" else "Mark read",
                            tint = if (isCompleted) AccentJade else TextMuted.copy(alpha = 0.55f),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable { onOpenEpub(epub) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Open",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            if (idx < epubs.lastIndex) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }
                    }
                }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            }
        }
    }

    if (showReorderSheet && epubs.size > 1) {
        val reorderSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val haptic = LocalHapticFeedback.current
        val workingList = remember(epubs) { mutableStateListOf<LocalEpubFileEntity>().apply { addAll(epubs) } }
        val listState = rememberLazyListState()
        val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
            val fromIdx = workingList.indexOfFirst { it.uri == from.key }
            val toIdx = workingList.indexOfFirst { it.uri == to.key }
            if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                workingList.apply { add(toIdx, removeAt(fromIdx)) }
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
        ModalBottomSheet(
            modifier = Modifier.safeSheetInsets(),
            onDismissRequest = {
                onReorderEpubs(workingList.map { it.uri })
                showReorderSheet = false
            },
            sheetState = reorderSheetState,
            containerColor = AmoledBlack
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Reorder Local EPUBs",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Hold and drag the handle on the right to reorder",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                    TextButton(
                        onClick = {
                            onReorderEpubs(workingList.map { it.uri })
                            showReorderSheet = false
                        }
                    ) {
                        Text("Done", color = AccentGold, fontWeight = FontWeight.Bold)
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        items = workingList,
                        key = { _, epub -> epub.uri }
                    ) { idx, epub ->
                        val label = epub.volumeLabel?.takeIf { it.isNotBlank() }
                            ?: epub.volumeNumber?.let { "Vol. $it" }
                            ?: epub.displayTitle
                        ReorderableItem(reorderableState, key = epub.uri) { isDragging ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isDragging) 10f else 1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isDragging) Color(0xFF1E1E22) else Color.White.copy(alpha = 0.04f))
                                    .border(
                                        width = if (isDragging) 1.dp else 0.5.dp,
                                        color = if (isDragging) AccentGold.copy(alpha = 0.70f) else Color.White.copy(alpha = 0.08f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isDragging || idx == 0) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f))
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "#${idx + 1}",
                                        color = if (isDragging || idx == 0) AccentGold else TextSecondary,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp)
                                ) {
                                    Text(
                                        text = label,
                                        color = TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = epub.fileName,
                                        color = TextMuted,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .draggableHandle(
                                            onDragStarted = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragStopped = {
                                                onReorderEpubs(workingList.map { it.uri })
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = "Drag to reorder",
                                        tint = if (isDragging) AccentGold else TextSecondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingEpub?.let { target ->
        var labelInput by remember(target.uri) {
            mutableStateOf(
                target.volumeLabel?.takeIf { it.isNotBlank() }
                    ?: target.volumeNumber?.let { "Vol. $it" }
                    ?: target.displayTitle
            )
        }
        AlertDialog(
            onDismissRequest = { editingEpub = null },
            containerColor = AmoledBlack,
            title = {
                Text("Edit Linked EPUB", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = target.fileName,
                        color = TextMuted,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        label = { Text("Volume Label (e.g. Y2 Vol. 5)", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(8.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentGold,
                            unfocusedBorderColor = GlassBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.07f))
                            .clickable {
                                val moveTarget = target
                                editingEpub = null
                                movingEpub = moveTarget
                                scope.launch { moveTargets = onLoadMoveTargets() }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "Move EPUB to another library entry...",
                            color = TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameEpub(target, labelInput)
                        editingEpub = null
                    }
                ) {
                    Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            onUnlinkEpub(target)
                            editingEpub = null
                        }
                    ) {
                        Text("Unlink", color = Color(0xFFEF4444))
                    }
                    TextButton(onClick = { editingEpub = null }) {
                        Text("Cancel", color = TextMuted)
                    }
                }
            }
        )
    }

    movingEpub?.let { epubToMove ->
        AlertDialog(
            onDismissRequest = { movingEpub = null },
            containerColor = AmoledBlack,
            title = {
                Text("Move EPUB to Entry", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                if (moveTargets.isEmpty()) {
                    Text("No other Novel or Book entries in your library.", color = TextMuted, fontSize = 13.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        itemsIndexed(moveTargets) { idx, (targetId, targetTitle) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onMoveEpubToEntry(epubToMove, targetId)
                                        movingEpub = null
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = targetTitle,
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (idx < moveTargets.lastIndex) {
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { movingEpub = null }) {
                    Text("Close", color = TextMuted)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkOnlineMetadataSheet(
    initialQuery: String,
    hasOnlineMetadata: Boolean = false,
    onUnlinkOnlineMetadata: (() -> Unit)? = null,
    onSearch: suspend (String, String, (List<SearchResultItem>) -> Unit) -> List<SearchResultItem>,
    onSelect: (SearchResultItem) -> Unit,
    onDismiss: () -> Unit,
    sheetTitle: String = "Link Online Metadata",
    initialScope: String = "ALL",
    scopeTabs: List<Pair<String, String>> = listOf(
        "ALL" to "All",
        "LN" to "Light Novel",
        "WN" to "Web Novel",
        "BOOK" to "Book"
    )
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var activeScope by remember(initialScope) { mutableStateOf(initialScope) }
    var allResults by remember { mutableStateOf<List<SearchResultItem>>(emptyList()) }
    var lastSearchedQuery by remember { mutableStateOf("") }
    var lastSearchedScope by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val usesMultiTypeTabs = remember(scopeTabs) {
        scopeTabs.any { it.first in setOf("ANIME", "MANGA", "SHOW", "MOVIE", "GAME", "VN", "COMIC") }
    }

    fun runSearch(q: String, scopeKey: String = if (usesMultiTypeTabs) activeScope else "ALL") {
        val trimmed = q.trim()
        if (trimmed.length < 2) return
        lastSearchedQuery = trimmed
        lastSearchedScope = scopeKey
        searchJob?.cancel()
        searchJob = scope.launch {
            isSearching = true
            allResults = emptyList()
            val finalResults = onSearch(trimmed, scopeKey) { partial ->
                if (partial.isNotEmpty()) {
                    scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                        allResults = partial
                    }
                }
            }
            allResults = finalResults
            isSearching = false
        }
    }

    LaunchedEffect(initialQuery, initialScope) {
        if (initialQuery.trim().length >= 2) {
            runSearch(initialQuery, if (usesMultiTypeTabs) initialScope else "ALL")
        }
    }

    val results = remember(allResults, activeScope, usesMultiTypeTabs) {
        if (usesMultiTypeTabs) {
            allResults
        } else when (activeScope) {
            "BOOK" -> allResults.filter { it.mediaType == com.omnitrack.app.data.model.MediaType.BOOK }
            "LN" -> allResults.filter {
                it.mediaType == com.omnitrack.app.data.model.MediaType.NOVEL &&
                    !it.platform.equals("WEB_NOVEL", ignoreCase = true)
            }
            "WN" -> allResults.filter {
                it.mediaType == com.omnitrack.app.data.model.MediaType.NOVEL &&
                    (it.platform.equals("WEB_NOVEL", ignoreCase = true) ||
                        it.sourceProvider.contains("Goodreads", ignoreCase = true) ||
                        it.sourceProvider.contains("Royal", ignoreCase = true) ||
                        it.sourceProvider.contains("Wattpad", ignoreCase = true) ||
                        (it.totalProgress ?: 0.0) > 60.0)
            }.ifEmpty { allResults.filter { it.mediaType == com.omnitrack.app.data.model.MediaType.NOVEL } }
            else -> allResults
        }
    }

    ModalBottomSheet(

        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = sheetTitle,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasOnlineMetadata && onUnlinkOnlineMetadata != null) {
                        TextButton(onClick = onUnlinkOnlineMetadata) {
                            Text("Unlink", color = Color(0xFFEF4444), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                    }
                }
            }

            // Borderless underline source tabs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                scopeTabs.forEach { (key, label) ->
                    val selected = activeScope == key
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable {
                                activeScope = key
                                if (usesMultiTypeTabs && query.trim().length >= 2 && key != lastSearchedScope) {
                                    runSearch(query, key)
                                }
                            }
                            .padding(top = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            color = if (selected) TextPrimary else TextMuted,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (selected) AccentGold else Color.Transparent)
                        )
                    }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search title...", color = TextMuted, fontSize = 13.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            focusManager.clearFocus()
                            runSearch(query)
                        }
                    ),
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable {
                            focusManager.clearFocus()
                            runSearch(query)
                        }
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Search", tint = TextPrimary, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            if (isSearching && results.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Searching metadata sources...",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            } else if (results.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No online matches found", color = TextMuted, fontSize = 13.sp)
                }
            } else {
                if (isSearching) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            color = AccentGold,
                            strokeWidth = 1.8.dp,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Checking more sources...",
                            color = TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    itemsIndexed(results.take(18)) { idx, match ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(match) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(42.dp)
                                    .height(60.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(DarkSurfaceCard)
                            ) {
                                if (match.coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = ArtworkModelResolver.toCoilModel(match.coverUrl),
                                        contentDescription = match.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth().height(60.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = match.title,
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOfNotNull(
                                        if (match.isOneShot) "One-shot" else match.mediaType.displayName,
                                        match.sourceProvider.takeIf { it.isNotBlank() },
                                        match.releaseYear?.takeIf { it.isNotBlank() },
                                        match.totalProgress?.toInt()?.takeIf { it > 0 }?.let { total ->
                                            when (match.mediaType) {
                                                com.omnitrack.app.data.model.MediaType.MANGA -> "$total ch"
                                                com.omnitrack.app.data.model.MediaType.ANIME,
                                                com.omnitrack.app.data.model.MediaType.SHOW -> "$total ep"
                                                com.omnitrack.app.data.model.MediaType.BOOK -> "$total pg"
                                                else -> "$total"
                                            }
                                        }
                                    ).joinToString(" \u00B7 "),
                                    color = TextSecondary,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                        if (idx < results.lastIndex) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                        }
                    }
                }
            }
        }
    }
}
