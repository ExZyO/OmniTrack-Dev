package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.omnitrack.app.data.reader.ReaderMenuAction
import com.omnitrack.app.data.reader.ReaderMenuLayoutConfig
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

internal fun iconForReaderMenuAction(action: ReaderMenuAction): ImageVector = when (action) {
    ReaderMenuAction.READIUM -> Icons.Filled.MenuBook
    ReaderMenuAction.REPLACE -> Icons.Filled.FindReplace
    ReaderMenuAction.ART -> Icons.Filled.Collections
    ReaderMenuAction.FONT -> Icons.Filled.TextFields
    ReaderMenuAction.SEARCH -> Icons.Filled.Search
    ReaderMenuAction.LISTEN -> Icons.AutoMirrored.Filled.VolumeUp
    ReaderMenuAction.THEME -> Icons.Filled.Contrast
    ReaderMenuAction.AUTO_SCROLL -> Icons.Filled.SwapVert
    ReaderMenuAction.BOOKMARKS -> Icons.Filled.Bookmark
    ReaderMenuAction.CONTENTS -> Icons.AutoMirrored.Filled.List
    ReaderMenuAction.HIGHLIGHTS -> Icons.Filled.BorderColor
    ReaderMenuAction.NOTES -> Icons.Filled.EditNote
    ReaderMenuAction.READ_ALOUD -> Icons.Filled.RecordVoiceOver
    ReaderMenuAction.TTS_CACHE -> Icons.Filled.Storage
    ReaderMenuAction.AUDIOBOOK -> Icons.Filled.Headphones
    ReaderMenuAction.CINEMATIC -> Icons.Filled.AutoAwesome
    ReaderMenuAction.CONTINUOUS -> Icons.Filled.AllInclusive
    ReaderMenuAction.RSVP -> Icons.Filled.Bolt
    ReaderMenuAction.BOOK_INFO -> Icons.Filled.Info
    ReaderMenuAction.DETAILS -> Icons.Filled.OpenInNew
    ReaderMenuAction.KEEP_AWAKE -> Icons.Filled.LightMode
    ReaderMenuAction.QUICK_BOOKMARK -> Icons.Filled.BookmarkAdd
    ReaderMenuAction.HISTORY -> Icons.Filled.History
    ReaderMenuAction.PREV_CHAPTER -> Icons.Filled.ChevronLeft
    ReaderMenuAction.NEXT_CHAPTER -> Icons.Filled.ChevronRight
    ReaderMenuAction.SETTINGS -> Icons.Filled.Settings
}

/**
 * Fullscreen Interactive Free-Snap Grid Editor for the Reader Top Bar, 5-column Bottom Bar,
 * and Drag-to-Reorder 3-Dot Menu (matching Artwork Priority & Omnibus Volumes drag style).
 * Borderless, OLED-black / Cinematic-backed, camera-cutout safe, zero pills, zero emojis.
 */
@Composable
fun ReaderMenuEditorSheet(
    currentConfig: ReaderMenuLayoutConfig,
    coverModel: String? = null,
    useCinematicBackdrop: Boolean = false,
    onSave: (ReaderMenuLayoutConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var draft by remember(currentConfig) { mutableStateOf(currentConfig.normalized()) }
    var pickedBottomSlot by remember { mutableStateOf<Int?>(null) }
    var pickedActionKey by remember { mutableStateOf<String?>(null) }

    val overflowDragList = remember { mutableStateListOf<String>() }
    LaunchedEffect(draft.overflowActions) {
        if (overflowDragList.toList() != draft.overflowActions) {
            overflowDragList.clear()
            overflowDragList.addAll(draft.overflowActions)
        }
    }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        if (!fromKey.startsWith("overflow_") || !toKey.startsWith("overflow_")) return@rememberReorderableLazyListState
        val fromAction = fromKey.removePrefix("overflow_")
        val toAction = toKey.removePrefix("overflow_")
        val fromIdx = overflowDragList.indexOf(fromAction)
        val toIdx = overflowDragList.indexOf(toAction)
        if (fromIdx in overflowDragList.indices && toIdx in overflowDragList.indices && fromIdx != toIdx) {
            val moved = overflowDragList.removeAt(fromIdx)
            overflowDragList.add(toIdx, moved)
            draft = draft.setOverflowOrder(overflowDragList.toList())
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    BackHandler { onDismiss() }

    val placedInBars = remember(draft) {
        (draft.topBarActions + draft.bottomGridSlots.filter { it.isNotBlank() }).toSet()
    }
    val availableBarActions = remember(placedInBars) {
        ReaderMenuAction.entries.filter { it.key !in placedInBars }
    }
    val availableOverflowActions = remember(draft.overflowActions) {
        ReaderMenuAction.entries.filter { it.key !in draft.overflowActions }
    }

    val inner: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Edit Reader Menu", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = when {
                            pickedBottomSlot != null || pickedActionKey != null -> "Tap any grid cell to snap into place"
                            else -> "Tap a button, then tap any empty or filled slot to snap"
                        },
                        color = if (pickedBottomSlot != null || pickedActionKey != null) AccentGold else TextSecondary.copy(alpha = 0.6f),
                        fontSize = 11.5.sp
                    )
                }
                Text(
                    text = "Reset",
                    color = AccentGold,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable {
                            draft = ReaderMenuLayoutConfig.STANDARD
                            pickedBottomSlot = null
                            pickedActionKey = null
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Presets Row
                item(key = "section_presets") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "Standard" to ReaderMenuLayoutConfig.STANDARD,
                            "Minimal" to ReaderMenuLayoutConfig.MINIMAL,
                            "Audio Focus" to ReaderMenuLayoutConfig.AUDIO_FOCUS
                        ).forEach { (label, preset) ->
                            Text(
                                text = label,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        draft = preset.normalized()
                                        pickedBottomSlot = null
                                        pickedActionKey = null
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                // Top Bar Quick Icons (up to 3)
                item(key = "section_top_bar") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "TOP BAR QUICK ICONS (${draft.topBarActions.size}/${ReaderMenuLayoutConfig.MAX_TOP_BAR_ACTIONS})",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
                                .clickable(enabled = pickedActionKey != null || pickedBottomSlot != null) {
                                    val key = pickedActionKey ?: pickedBottomSlot?.let { draft.bottomGridSlots.getOrNull(it) }
                                    if (!key.isNullOrBlank()) {
                                        if (draft.topBarActions.size >= ReaderMenuLayoutConfig.MAX_TOP_BAR_ACTIONS && key !in draft.topBarActions) {
                                            Toast.makeText(
                                                context,
                                                "Top Bar holds up to 3 quick icons — tap one to remove it first",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } else {
                                            draft = draft.addToTopBar(key)
                                            pickedActionKey = null
                                            pickedBottomSlot = null
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = TextSecondary.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                            Text("Book Title", color = TextSecondary.copy(alpha = 0.55f), fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                            draft.topBarActions.forEach { key ->
                                val act = ReaderMenuAction.fromKey(key) ?: return@forEach
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .clickable {
                                            draft = draft.removeFromTopBar(key)
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        .padding(horizontal = 7.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(iconForReaderMenuAction(act), null, tint = AccentGold, modifier = Modifier.size(14.dp))
                                    Text(act.label, color = TextPrimary, fontSize = 10.5.sp, maxLines = 1)
                                    Icon(Icons.Filled.Remove, "Remove", tint = TextSecondary, modifier = Modifier.size(12.dp))
                                }
                            }
                            Icon(Icons.Filled.MoreVert, null, tint = TextSecondary.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Bottom Bar Free-Snap 5-Column Grid
                item(key = "section_bottom_grid") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "BOTTOM BAR SNAP GRID (5 COLUMNS)",
                                color = TextSecondary.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            )
                            Text(
                                text = if (draft.bottomGridSlots.size <= ReaderMenuLayoutConfig.MIN_SLOTS) "+ Add 3rd Row" else "2 Rows Only",
                                color = AccentGold,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable {
                                        draft = draft.toggleThirdRow()
                                        pickedBottomSlot = null
                                    }
                                    .padding(vertical = 2.dp)
                            )
                        }
                        val rowCount = draft.bottomGridSlots.size / ReaderMenuLayoutConfig.COLUMNS
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.03f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(8.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            for (r in 0 until rowCount) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    for (c in 0 until ReaderMenuLayoutConfig.COLUMNS) {
                                        val slotIdx = r * ReaderMenuLayoutConfig.COLUMNS + c
                                        val key = draft.bottomGridSlots.getOrElse(slotIdx) { "" }
                                        val action = ReaderMenuAction.fromKey(key)
                                        val isPicked = pickedBottomSlot == slotIdx
                                        val isSnapTarget = (pickedBottomSlot != null && pickedBottomSlot != slotIdx) || pickedActionKey != null
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(56.dp)
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(
                                                    when {
                                                        isPicked -> AccentGold.copy(alpha = 0.22f)
                                                        action != null -> Color.White.copy(alpha = 0.07f)
                                                        isSnapTarget -> AccentGold.copy(alpha = 0.06f)
                                                        else -> Color.White.copy(alpha = 0.02f)
                                                    }
                                                )
                                                .border(
                                                    width = if (isPicked || isSnapTarget) 1.dp else 0.6.dp,
                                                    color = when {
                                                        isPicked -> AccentGold
                                                        isSnapTarget -> AccentGold.copy(alpha = 0.45f)
                                                        else -> Color.White.copy(alpha = 0.08f)
                                                    },
                                                    shape = RoundedCornerShape(7.dp)
                                                )
                                                .clickable {
                                                    val fromSlot = pickedBottomSlot
                                                    val fromKey = pickedActionKey
                                                    when {
                                                        fromSlot != null && fromSlot == slotIdx -> pickedBottomSlot = null
                                                        fromSlot != null -> {
                                                            draft = draft.swapOrMoveBottomSlot(fromSlot, slotIdx)
                                                            pickedBottomSlot = null
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        fromKey != null -> {
                                                            draft = draft.placeActionInBottomSlot(fromKey, slotIdx)
                                                            pickedActionKey = null
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        action != null -> {
                                                            pickedBottomSlot = slotIdx
                                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        }
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (action != null) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center,
                                                    modifier = Modifier.padding(horizontal = 2.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = iconForReaderMenuAction(action),
                                                        contentDescription = action.label,
                                                        tint = if (isPicked) AccentGold else TextPrimary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(Modifier.height(2.dp))
                                                    Text(
                                                        text = action.label,
                                                        color = if (isPicked) AccentGold else TextPrimary,
                                                        fontSize = 9.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(18.dp)
                                                        .clickable {
                                                            draft = draft.removeBottomSlot(slotIdx)
                                                            if (pickedBottomSlot == slotIdx) pickedBottomSlot = null
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(Icons.Filled.Remove, "Hide", tint = TextSecondary.copy(alpha = 0.7f), modifier = Modifier.size(12.dp))
                                                }
                                            } else {
                                                Text(
                                                    text = if (isSnapTarget) "Place" else "Empty",
                                                    color = if (isSnapTarget) AccentGold.copy(alpha = 0.8f) else TextSecondary.copy(alpha = 0.28f),
                                                    fontSize = 9.5.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Available Buttons to Add to Top/Bottom Bars
                if (availableBarActions.isNotEmpty()) {
                    item(key = "section_available_bar") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "AVAILABLE BUTTONS (TAP TO PICK & SNAP, OR + TO ADD)",
                                color = TextSecondary.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            )
                            availableBarActions.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { act ->
                                        val isPicked = pickedActionKey == act.key
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(if (isPicked) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                                                .border(
                                                    width = if (isPicked) 1.dp else 0.5.dp,
                                                    color = if (isPicked) AccentGold else Color.White.copy(alpha = 0.08f),
                                                    shape = RoundedCornerShape(7.dp)
                                                )
                                                .clickable {
                                                    pickedBottomSlot = null
                                                    pickedActionKey = if (isPicked) null else act.key
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(iconForReaderMenuAction(act), null, tint = if (isPicked) AccentGold else TextSecondary, modifier = Modifier.size(16.dp))
                                            Text(act.label, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            Text(
                                                text = "+",
                                                color = AccentGold,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clickable {
                                                        draft = draft.addToFirstEmptyBottomSlot(act.key)
                                                        pickedActionKey = null
                                                    }
                                                    .padding(horizontal = 4.dp)
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                // Draggable 3-Dot Overflow Menu Header
                item(key = "section_overflow_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "TOP-RIGHT 3-DOT MENU (DRAG RIGHT HANDLE TO REORDER)",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp
                        )
                        Text(
                            text = "Drag the handle on the right to reorder, or tap × on the left to remove.",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 11.5.sp
                        )
                    }
                }

                // Reorderable Active 3-Dot Menu Rows (matching Artwork Priority & Omnibus Volumes)
                itemsIndexed(overflowDragList, key = { _, key -> "overflow_$key" }) { _, key ->
                    val act = ReaderMenuAction.fromKey(key) ?: return@itemsIndexed
                    ReorderableItem(reorderState, key = "overflow_$key") { isDragging ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 1f else 0f)
                                .background(
                                    if (isDragging) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.03f),
                                    RoundedCornerShape(7.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        draft = draft.toggleInOverflow(key)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Remove from 3-dot menu",
                                        tint = TextSecondary.copy(alpha = 0.75f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Icon(
                                    imageVector = iconForReaderMenuAction(act),
                                    contentDescription = null,
                                    tint = AccentGold,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = act.label,
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .draggableHandle(
                                            onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DragHandle,
                                        contentDescription = "Drag to reorder",
                                        tint = if (isDragging) AccentGold else TextSecondary.copy(alpha = 0.72f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Pinned Non-Removable Footer Item inside 3-Dot Menu
                item(key = "section_overflow_pinned") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color.White.copy(alpha = 0.02f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Edit Reader Menu", color = AccentGold.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Pinned at bottom", color = TextSecondary.copy(alpha = 0.5f), fontSize = 11.sp)
                    }
                }

                // Add Additional Items to 3-Dot Menu
                if (availableOverflowActions.isNotEmpty()) {
                    item(key = "section_overflow_add") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "ADD TO 3-DOT MENU",
                                color = TextSecondary.copy(alpha = 0.5f),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            )
                            availableOverflowActions.chunked(3).forEach { triple ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    triple.forEach { act ->
                                        Text(
                                            text = "+ ${act.label}",
                                            color = TextSecondary,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color.White.copy(alpha = 0.05f))
                                                .clickable {
                                                    draft = draft.toggleInOverflow(act.key)
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                .padding(horizontal = 8.dp, vertical = 7.dp)
                                        )
                                    }
                                    repeat(3 - triple.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "Save Layout",
                    color = OnAccentColor,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentGold)
                        .clickable {
                            onSave(draft.normalized())
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }
    }

    if (useCinematicBackdrop) {
        ReaderCinematicBackdrop(
            coverModel = coverModel,
            topAlpha = 0.32f,
            fillMaxSize = true,
            modifier = Modifier.fillMaxSize()
        ) { inner() }
    } else {
        Box(modifier = Modifier.fillMaxSize().background(AmoledBlack)) { inner() }
    }
}
