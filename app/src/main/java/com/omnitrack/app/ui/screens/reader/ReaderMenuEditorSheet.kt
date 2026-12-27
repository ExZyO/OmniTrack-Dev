package com.omnitrack.app.ui.screens.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.omnitrack.app.data.reader.ReaderMenuAction
import com.omnitrack.app.data.reader.ReaderMenuLayoutConfig
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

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
    ReaderMenuAction.BOOK_INFO -> Icons.Filled.Info
    ReaderMenuAction.KEEP_AWAKE -> Icons.Filled.LightMode
    ReaderMenuAction.QUICK_BOOKMARK -> Icons.Filled.BookmarkAdd
    ReaderMenuAction.HISTORY -> Icons.Filled.History
    ReaderMenuAction.SETTINGS -> Icons.Filled.Settings
}

/**
 * Interactive Free-Snap Grid Editor for the Reader Top Bar, 5-column Bottom Bar, and 3-Dot Menu.
 * - Tap any active tile (or hidden button) to pick it up, then tap ANY grid slot (empty or
 *   occupied) to snap/swap it into that exact column & row position.
 * - Supports empty spacer slots so buttons can sit on opposite sides of a row or on Row 2 alone.
 * - Borderless, OLED-black / Cinematic-backed, camera-cutout safe, zero pills, zero emojis.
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
    // Either a picked bottom slot index, or a picked hidden action key ready to snap into any slot
    var pickedBottomSlot by remember { mutableStateOf<Int?>(null) }
    var pickedActionKey by remember { mutableStateOf<String?>(null) }

    BackHandler { onDismiss() }

    val placedInBars = remember(draft) {
        (draft.topBarActions + draft.bottomGridSlots.filter { it.isNotBlank() }).toSet()
    }
    val availableActions = remember(placedInBars) {
        ReaderMenuAction.entries.filter { it.key !in placedInBars }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f))
            .clickable(onClick = onDismiss)
            .statusBarsPadding()
            .displayCutoutPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        val inner: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .clickable(enabled = false) {}
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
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

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Presets Row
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

                    // Top Bar Quick Icons (up to 3)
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
                                            android.widget.Toast.makeText(
                                                context,
                                                "Top Bar holds up to 3 quick icons — tap one to remove it first",
                                                android.widget.Toast.LENGTH_SHORT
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

                    // Bottom Bar Free-Snap 5-Column Grid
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

                    // Available / Hidden Buttons to Add
                    if (availableActions.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "AVAILABLE BUTTONS (TAP TO PICK & SNAP, OR ADD TO TOP / BOTTOM)",
                                color = TextSecondary.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp
                            )
                            availableActions.chunked(2).forEach { pair ->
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

                    // 3-Dot Overflow Menu Actions
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "TOP-RIGHT 3-DOT MENU ITEMS",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp
                        )
                        Text(
                            text = "Tap any item to include or remove it from the 3-dot menu (Edit Reader Menu always stays available).",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 11.5.sp
                        )
                        ReaderMenuAction.entries.chunked(3).forEach { triple ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                triple.forEach { act ->
                                    val enabled = act.key in draft.overflowActions
                                    Text(
                                        text = act.label,
                                        color = if (enabled) OnAccentColor else TextSecondary,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (enabled) AccentGold else Color.White.copy(alpha = 0.05f))
                                            .clickable { draft = draft.toggleInOverflow(act.key) }
                                            .padding(horizontal = 8.dp, vertical = 7.dp)
                                    )
                                }
                                repeat(3 - triple.size) { Spacer(Modifier.weight(1f)) }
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

        val sheetMod = Modifier.fillMaxWidth().fillMaxHeight(0.94f)
        if (useCinematicBackdrop) {
            ReaderCinematicBackdrop(coverModel = coverModel, topAlpha = 0.32f, fillMaxSize = true, modifier = sheetMod) { inner() }
        } else {
            Box(modifier = sheetMod.background(AmoledBlack)) { inner() }
        }
    }
}
