package com.omnitrack.app.ui.screens.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.HomeHeroSettings
import com.omnitrack.app.data.preferences.MediaTabKey
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.hapticfeedback.HapticFeedback
import com.omnitrack.app.data.preferences.MediaCategoryPrefs
import kotlinx.coroutines.CoroutineScope
import sh.calvin.reorderable.ReorderableLazyListState

@Composable
internal fun ManageMediaTypesTabContent(
    context: Context,
    coroutineScope: CoroutineScope,
    hapticFeedback: HapticFeedback,
    preferenceManager: PreferenceManager,
    currentMediaTabs: SnapshotStateList<MediaTabKey>,
    mediaTypesInitializedState: MutableState<Boolean>,
    isDraggingMediaTypeState: MutableState<Boolean>,
    loadedMediaCategoryPrefsState: State<MediaCategoryPrefs?>,
    mediaTypeListState: LazyListState,
    mediaTypeReorderableState: ReorderableLazyListState
) {
    val mediaTypesInitialized by mediaTypesInitializedState
    var isDraggingMediaType by isDraggingMediaTypeState
    val loadedMediaCategoryPrefs by loadedMediaCategoryPrefsState
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "Drag \u2261 on the right to reorder. Tap the eye to hide categories from Library, Home, Discover & History.",
                color = TextMuted,
                fontSize = 11.5.sp
            )
        }

        val activeMediaPrefs = loadedMediaCategoryPrefs
        if (!mediaTypesInitialized || activeMediaPrefs == null) {
            Box(modifier = Modifier.fillMaxSize())
        } else {
            LazyColumn(
                state = mediaTypeListState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(
                    items = currentMediaTabs,
                    key = { _, tab -> tab.name }
                ) { idx, tab ->
                    val isEnabled = !activeMediaPrefs.isTabHidden(tab)
                    val displayRank = when {
                        !isEnabled -> "OFF"
                        idx == 0 -> "#1"
                        else -> "#${idx + 1}"
                    }

                    ReorderableItem(mediaTypeReorderableState, key = tab.name) { isDragging ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 10f else 1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isDragging) DarkSurfaceElevated else Color.Transparent)
                                .border(
                                    width = 1.dp,
                                    color = if (isDragging) AccentGold.copy(alpha = 0.65f) else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .drawBehind {
                                    if (!isDragging) {
                                        val strokeW = 1.dp.toPx()
                                        drawLine(
                                            color = Color.White.copy(alpha = 0.08f),
                                            start = Offset(0f, size.height),
                                            end = Offset(size.width, size.height),
                                            strokeWidth = strokeW
                                        )
                                    }
                                }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val visibleCount = currentMediaTabs.count { !activeMediaPrefs.isTabHidden(it) }
                                    if (isEnabled && visibleCount <= 1) {
                                        Toast.makeText(context, "Keep at least one category visible", Toast.LENGTH_SHORT).show()
                                    } else {
                                        coroutineScope.launch {
                                            preferenceManager.setMediaTabHidden(tab, isEnabled)
                                        }
                                    }
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    imageVector = if (isEnabled) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = if (isEnabled) "Hide Category" else "Show Category",
                                    tint = if (isEnabled) AccentGold else TextMuted.copy(alpha = 0.45f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        when {
                                            !isEnabled -> Color.White.copy(alpha = 0.04f)
                                            idx == 0 -> AccentGold.copy(alpha = 0.18f)
                                            isDragging -> AccentGold.copy(alpha = 0.24f)
                                            else -> Color.White.copy(alpha = 0.06f)
                                        }
                                    )
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = displayRank,
                                    color = when {
                                        !isEnabled -> TextMuted
                                        idx == 0 || isDragging -> AccentGold
                                        else -> TextSecondary
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.5.sp
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            ) {
                                Text(
                                    text = tab.displayName,
                                    color = if (isEnabled) TextPrimary else TextMuted.copy(alpha = 0.65f),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isEnabled) {
                                        "Shown in Library, Home, Discover & History"
                                    } else {
                                        "Hidden \u2014 tracked entries stay safely saved"
                                    },
                                    color = if (isEnabled) TextSecondary else TextMuted.copy(alpha = 0.50f),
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
                                            isDraggingMediaType = true
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragStopped = {
                                            isDraggingMediaType = false
                                            coroutineScope.launch {
                                                preferenceManager.updateMediaTabOrder(currentMediaTabs.toList())
                                            }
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
}

@Composable
internal fun ColumnScope.ManageCategoriesTabContent(
    coroutineScope: CoroutineScope,
    hapticFeedback: HapticFeedback,
    repository: MediaRepository,
    currentCategories: SnapshotStateList<CategoryEntity>,
    initializedState: MutableState<Boolean>,
    isDraggingAnyState: MutableState<Boolean>,
    showInlineCreatorState: MutableState<Boolean>,
    newCategoryNameState: MutableState<String>,
    editingCategoryState: MutableState<CategoryEntity?>,
    isBulkSelectModeState: MutableState<Boolean>,
    selectedCategoryIdsState: MutableState<Set<Long>>,
    showBulkDeleteConfirmState: MutableState<Boolean>,
    countsByCatId: Map<Long, Int>,
    libSettingsState: State<ChimanewLibrarySettings>,
    heroSettingsState: State<HomeHeroSettings>,
    lazyListState: LazyListState,
    reorderableState: ReorderableLazyListState
) {
    val initialized by initializedState
    var isDraggingAny by isDraggingAnyState
    var showInlineCreator by showInlineCreatorState
    var newCategoryName by newCategoryNameState
    var editingCategory by editingCategoryState
    var isBulkSelectMode by isBulkSelectModeState
    var selectedCategoryIds by selectedCategoryIdsState
    var showBulkDeleteConfirm by showBulkDeleteConfirmState
    val libSettings by libSettingsState
    val heroSettings by heroSettingsState
    // Subtitle instructions row (1:1 ArtworkPriorityScreen)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = "Drag \u2261 on the right to reorder. Tap the eye to show or hide in Library tabs.",
            color = TextMuted,
            fontSize = 11.5.sp
        )
    }

    // Inline Category Creator (Option A frameless hairline strip)
    AnimatedVisibility(visible = showInlineCreator) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BasicTextField(
                    value = newCategoryName,
                    onValueChange = { newCategoryName = it },
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    cursorBrush = SolidColor(AccentGold),
                    decorationBox = { inner ->
                        if (newCategoryName.isEmpty()) {
                            Text("Category name (e.g. Peak Fiction, Reading Queue)...", color = TextMuted, fontSize = 14.sp)
                        }
                        inner()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp)
                )
                Text(
                    text = "Create",
                    color = if (newCategoryName.trim().isNotEmpty()) AccentGold else TextMuted,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = newCategoryName.trim().isNotEmpty()) {
                            val trimmed = newCategoryName.trim()
                            val nextOrder = (currentCategories.maxOfOrNull { it.orderIndex } ?: -1) + 1
                            coroutineScope.launch {
                                repository.insertCategory(
                                    CategoryEntity(
                                        name = trimmed,
                                        orderIndex = nextOrder,
                                        isVisible = true
                                    )
                                )
                                newCategoryName = ""
                                showInlineCreator = false
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            HorizontalDivider(color = AccentGold.copy(alpha = 0.55f), thickness = 0.8.dp)
        }
    }

    if (!initialized) {
        Box(modifier = Modifier.fillMaxSize())
    } else if (currentCategories.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = "No custom categories yet",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Create categories to group your library into custom shelves, tabs, and Hero Banner rotation.",
                    color = TextSecondary,
                    fontSize = 12.5.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AccentGold.copy(alpha = 0.16f))
                        .clickable { showInlineCreator = true }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = "+ Create First Category",
                        color = AccentGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    } else {
        if (isBulkSelectMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val allSelected = selectedCategoryIds.size == currentCategories.size && currentCategories.isNotEmpty()
                Text(
                    text = if (allSelected) "Deselect All" else "Select All (${currentCategories.size})",
                    color = AccentGold,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable {
                            selectedCategoryIds = if (allSelected) emptySet() else currentCategories.map { it.id }.toSet()
                        }
                        .padding(vertical = 4.dp)
                )
                Text(
                    text = "Delete (${selectedCategoryIds.size})",
                    color = if (selectedCategoryIds.isNotEmpty()) Color(0xFFF87171) else TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable(enabled = selectedCategoryIds.isNotEmpty()) {
                            showBulkDeleteConfirm = true
                        }
                        .padding(vertical = 4.dp)
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        }
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(
                items = currentCategories,
                key = { _, cat -> cat.id }
            ) { idx, cat ->
                val isEnabled = cat.isVisible
                val displayRank = when {
                    !isEnabled -> "OFF"
                    idx == 0 -> "#1"
                    else -> "#${idx + 1}"
                }
                val count = countsByCatId[cat.id] ?: 0
                val isDefault = libSettings.defaultCategoryId == cat.id
                val isInHero = heroSettings.heroCategoryMode.equals("CUSTOM_CATEGORIES", ignoreCase = true) &&
                    cat.id in heroSettings.heroCustomCategoryIds

                val subtitle = if (!isEnabled) {
                    "Hidden \u2014 bypassed in Library tabs"
                } else {
                    buildList {
                        add("$count ${if (count == 1) "title" else "titles"}")
                        if (isDefault) add("Default")
                        if (isInHero) add("Shown in Hero")
                    }.joinToString(" \u00B7 ")
                }

                ReorderableItem(reorderableState, key = cat.id) { isDragging ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 10f else 1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isDragging) DarkSurfaceElevated else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (isDragging) AccentGold.copy(alpha = 0.65f) else Color.Transparent,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .drawBehind {
                                if (!isDragging) {
                                    drawLine(
                                        color = Color.White.copy(alpha = 0.08f),
                                        start = Offset(0f, size.height),
                                        end = Offset(size.width, size.height),
                                        strokeWidth = 0.6.dp.toPx()
                                    )
                                }
                            }
                            .clickable {
                                if (isBulkSelectMode) {
                                    selectedCategoryIds = if (cat.id in selectedCategoryIds) {
                                        selectedCategoryIds - cat.id
                                    } else {
                                        selectedCategoryIds + cat.id
                                    }
                                } else {
                                    editingCategory = cat
                                }
                            }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isBulkSelectMode) {
                            Checkbox(
                                checked = cat.id in selectedCategoryIds,
                                onCheckedChange = { checked ->
                                    selectedCategoryIds = if (checked) selectedCategoryIds + cat.id else selectedCategoryIds - cat.id
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = AccentGold,
                                    uncheckedColor = TextMuted,
                                    checkmarkColor = AmoledBlack
                                ),
                                modifier = Modifier.size(38.dp)
                            )
                        } else {
                            // Left: Eye Icon Toggle (Show / Hide in Library tabs)
                            IconButton(
                                onClick = {
                                    val updated = cat.copy(isVisible = !cat.isVisible)
                                    currentCategories[idx] = updated
                                    coroutineScope.launch { repository.updateCategory(updated) }
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    imageVector = if (isEnabled) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = if (isEnabled) "Hide Category" else "Show Category",
                                    tint = if (isEnabled) AccentGold else TextMuted.copy(alpha = 0.45f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Rank Badge Pill (#1 / OFF)
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    when {
                                        !isEnabled -> Color.White.copy(alpha = 0.04f)
                                        idx == 0 -> AccentGold.copy(alpha = 0.18f)
                                        isDragging -> AccentGold.copy(alpha = 0.24f)
                                        else -> Color.White.copy(alpha = 0.06f)
                                    }
                                )
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = displayRank,
                                color = when {
                                    !isEnabled -> TextMuted
                                    idx == 0 || isDragging -> AccentGold
                                    else -> TextSecondary
                                },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.5.sp
                            )
                        }

                        // Center: Category Name & Metadata Subtitle
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = cat.name,
                                color = if (isEnabled) TextPrimary else TextMuted.copy(alpha = 0.65f),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subtitle,
                                color = if (isEnabled) TextSecondary else TextMuted.copy(alpha = 0.50f),
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Right: Drag Handle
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
                                        coroutineScope.launch {
                                            val persisted = currentCategories.mapIndexed { order, c ->
                                                c.copy(orderIndex = order)
                                            }
                                            repository.insertAllCategories(persisted)
                                        }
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
}
