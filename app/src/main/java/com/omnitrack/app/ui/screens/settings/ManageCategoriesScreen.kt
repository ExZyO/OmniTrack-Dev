package com.omnitrack.app.ui.screens.settings

import com.omnitrack.app.ui.components.safeSheetInsets
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Fullscreen Custom Categories Manager styled 1:1 with ArtworkPriorityScreen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageCategoriesScreen(
    repository: MediaRepository,
    preferenceManager: PreferenceManager,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val hapticFeedback = LocalHapticFeedback.current

    val dbCategories by repository.getAllCategories().collectAsState(initial = null)
    val dbGroups by repository.getAllLibraryGroups().collectAsState(initial = emptyList())
    val dbGroupMemberships by repository.getAllLibraryGroupMemberships().collectAsState(initial = emptyList())
    val categoryAssignments by preferenceManager.categoryAssignments.collectAsState(initial = emptyMap())
    val libSettingsState = preferenceManager.chimanewLibrarySettings.collectAsState(initial = ChimanewLibrarySettings())
    val libSettings by libSettingsState
    val heroSettingsState = preferenceManager.homeHeroSettings.collectAsState(initial = HomeHeroSettings())
    val heroSettings by heroSettingsState
    val loadedMediaCategoryPrefsState = preferenceManager.mediaCategoryPrefs.collectAsState(initial = null)
    val loadedMediaCategoryPrefs by loadedMediaCategoryPrefsState

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Media Types, 1 = Categories, 2 = Folders (Groups)
    var sortGroupsAZ by remember { mutableStateOf(true) }
    var categoriesSortScrollNonce by remember { mutableIntStateOf(0) }
    var showNewGroupInput by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    val currentMediaTabs = remember { mutableStateListOf<MediaTabKey>() }
    val mediaTypesInitializedState = remember { mutableStateOf(false) }
    var mediaTypesInitialized by mediaTypesInitializedState
    val isDraggingMediaTypeState = remember { mutableStateOf(false) }
    var isDraggingMediaType by isDraggingMediaTypeState

    LaunchedEffect(loadedMediaCategoryPrefs) {
        val loaded = loadedMediaCategoryPrefs?.orderedTabs ?: return@LaunchedEffect
        if (!mediaTypesInitialized) {
            currentMediaTabs.clear()
            currentMediaTabs.addAll(loaded)
            mediaTypesInitialized = true
        } else if (!isDraggingMediaType && currentMediaTabs.toList() != loaded) {
            currentMediaTabs.clear()
            currentMediaTabs.addAll(loaded)
        }
    }

    val mediaTypeListState = rememberLazyListState()
    val mediaTypeReorderableState = rememberReorderableLazyListState(mediaTypeListState) { from, to ->
        val fromIdx = currentMediaTabs.indexOfFirst { it.name == from.key }
        val toIdx = currentMediaTabs.indexOfFirst { it.name == to.key }
        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
            currentMediaTabs.apply { add(toIdx, removeAt(fromIdx)) }
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val currentCategories = remember { mutableStateListOf<CategoryEntity>() }
    val initializedState = remember { mutableStateOf(false) }
    var initialized by initializedState
    val isDraggingAnyState = remember { mutableStateOf(false) }
    var isDraggingAny by isDraggingAnyState

    val showInlineCreatorState = remember { mutableStateOf(false) }
    var showInlineCreator by showInlineCreatorState
    val newCategoryNameState = remember { mutableStateOf("") }
    var newCategoryName by newCategoryNameState
    val editingCategoryState = remember { mutableStateOf<CategoryEntity?>(null) }
    var editingCategory by editingCategoryState
    var deleteConfirmTarget by remember { mutableStateOf<CategoryEntity?>(null) }
    val isBulkSelectModeState = remember { mutableStateOf(false) }
    var isBulkSelectMode by isBulkSelectModeState
    val selectedCategoryIdsState = remember { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedCategoryIds by selectedCategoryIdsState
    val showBulkDeleteConfirmState = remember { mutableStateOf(false) }
    var showBulkDeleteConfirm by showBulkDeleteConfirmState

    LaunchedEffect(dbCategories) {
        val loaded = dbCategories ?: return@LaunchedEffect
        if (!initialized) {
            currentCategories.clear()
            currentCategories.addAll(loaded)
            initialized = true
        } else if (!isDraggingAny && currentCategories.toList() != loaded) {
            currentCategories.clear()
            currentCategories.addAll(loaded)
        }
    }

    val lazyListState = rememberLazyListState()
    val groupsListState = rememberLazyListState()
    LaunchedEffect(categoriesSortScrollNonce) {
        if (categoriesSortScrollNonce > 0) {
            kotlinx.coroutines.yield()
            lazyListState.scrollToItem(0)
        }
    }
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIdx = currentCategories.indexOfFirst { it.id == from.key }
        val toIdx = currentCategories.indexOfFirst { it.id == to.key }
        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
            currentCategories.apply { add(toIdx, removeAt(fromIdx)) }
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val countsByCatId = remember(categoryAssignments) {
        val counts = HashMap<Long, Int>()
        categoryAssignments.values.forEach { catSet ->
            catSet.forEach { catId ->
                counts[catId] = (counts[catId] ?: 0) + 1
            }
        }
        counts
    }

    BackHandler(enabled = isBulkSelectMode) {
        isBulkSelectMode = false
        selectedCategoryIds = emptySet()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Bar: 1:1 with ArtworkPriorityScreen (circle-free white back arrow + Title + right gold action)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier
                        .size(24.dp)
                        .shadow(elevation = 8.dp, shape = CircleShape)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp)
            ) {
                Text(
                    text = "Categories & Media Types",
                    color = TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp
                )
                Text(
                    text = when (activeTab) {
                        0 -> "Hide unused verticals & reorder tabs app-wide"
                        1 -> "Custom library categories, visibility & defaults"
                        else -> "Library groups & nested folders"
                    },
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }

            if (activeTab == 0) {
                Text(
                    text = "Reset",
                    color = AccentGold,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            coroutineScope.launch {
                                preferenceManager.resetMediaCategoryPrefs()
                                Toast.makeText(context, "Restored default category order & visibility", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            } else if (activeTab == 1) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (currentCategories.size > 1 && !isBulkSelectMode) {
                        Text(
                            text = "A–Z",
                            color = TextSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    val sorted = currentCategories.sortedBy { it.name.lowercase() }
                                    currentCategories.clear()
                                    currentCategories.addAll(sorted)
                                    categoriesSortScrollNonce++
                                    coroutineScope.launch {
                                        val persisted = sorted.mapIndexed { order, c -> c.copy(orderIndex = order) }
                                        repository.insertAllCategories(persisted)
                                        Toast.makeText(context, "Sorted categories A–Z", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                    if (currentCategories.isNotEmpty()) {
                        Text(
                            text = if (isBulkSelectMode) "Done" else "Select",
                            color = if (isBulkSelectMode) AccentGold else TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    isBulkSelectMode = !isBulkSelectMode
                                    if (!isBulkSelectMode) selectedCategoryIds = emptySet()
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                    if (!isBulkSelectMode) {
                        Text(
                            text = if (showInlineCreator) "Close" else "+ Add",
                            color = AccentGold,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showInlineCreator = !showInlineCreator
                                    if (!showInlineCreator) newCategoryName = ""
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (sortGroupsAZ) "A–Z" else "Recent",
                        color = if (sortGroupsAZ) AccentGold else TextSecondary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                sortGroupsAZ = !sortGroupsAZ
                                Toast.makeText(
                                    context,
                                    if (sortGroupsAZ) "Sorting folders A–Z" else "Sorting folders by recent",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                    Text(
                        text = if (showNewGroupInput) "Close" else "+ Add",
                        color = AccentGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                showNewGroupInput = !showNewGroupInput
                                if (!showNewGroupInput) newGroupName = ""
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 2-Tab Underline Strip (1:1 ArtworkPriorityScreen / Library Categories style)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("Media Types", "Categories", "Folders").forEachIndexed { idx, label ->
                val selected = activeTab == idx
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { activeTab = idx }
                        .padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = label,
                        color = if (selected) TextPrimary else TextMuted,
                        fontSize = 13.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(7.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (selected) AccentGold else Color.Transparent)
                    )
                }
            }
        }

        HorizontalDivider(
            color = Color.White.copy(alpha = 0.08f),
            thickness = 0.6.dp
        )

        if (activeTab == 0) {
            ManageMediaTypesTabContent(
                context = context,
                coroutineScope = coroutineScope,
                hapticFeedback = hapticFeedback,
                preferenceManager = preferenceManager,
                currentMediaTabs = currentMediaTabs,
                mediaTypesInitializedState = mediaTypesInitializedState,
                isDraggingMediaTypeState = isDraggingMediaTypeState,
                loadedMediaCategoryPrefsState = loadedMediaCategoryPrefsState,
                mediaTypeListState = mediaTypeListState,
                mediaTypeReorderableState = mediaTypeReorderableState
            )
        } else if (activeTab == 2) {
            ManageGroupsTabContent(
                groups = dbGroups,
                memberships = dbGroupMemberships,
                sortAZ = sortGroupsAZ,
                listState = groupsListState,
                showNewInput = showNewGroupInput,
                newGroupName = newGroupName,
                onNewGroupNameChange = { newGroupName = it },
                onCreateGroup = { name ->
                    coroutineScope.launch {
                        repository.createLibraryGroup(name)
                        newGroupName = ""
                        showNewGroupInput = false
                        Toast.makeText(context, "Created folder \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                },
                onRenameGroup = { gId, newName ->
                    coroutineScope.launch { repository.renameLibraryGroup(gId, newName) }
                },
                onDeleteGroup = { gId, deleteEntries ->
                    coroutineScope.launch {
                        repository.deleteLibraryGroups(listOf(gId), deleteContainedMedia = deleteEntries)
                        Toast.makeText(
                            context,
                            if (deleteEntries) "Deleted folder & entries inside" else "Deleted folder (entries kept)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
        } else {
            ManageCategoriesTabContent(
                coroutineScope = coroutineScope,
                hapticFeedback = hapticFeedback,
                repository = repository,
                currentCategories = currentCategories,
                initializedState = initializedState,
                isDraggingAnyState = isDraggingAnyState,
                showInlineCreatorState = showInlineCreatorState,
                newCategoryNameState = newCategoryNameState,
                editingCategoryState = editingCategoryState,
                isBulkSelectModeState = isBulkSelectModeState,
                selectedCategoryIdsState = selectedCategoryIdsState,
                showBulkDeleteConfirmState = showBulkDeleteConfirmState,
                countsByCatId = countsByCatId,
                libSettingsState = libSettingsState,
                heroSettingsState = heroSettingsState,
                lazyListState = lazyListState,
                reorderableState = reorderableState
            )
        }
    }

    // Category Edit / Options Bottom Sheet (Option A Frameless AMOLED)
    val sheetCat = editingCategory
    if (sheetCat != null) {
        var renameDraft by remember(sheetCat.id) { mutableStateOf(sheetCat.name) }
        val isDefaultCat = libSettings.defaultCategoryId == sheetCat.id
        val isHeroIncluded = sheetCat.id in heroSettings.heroCustomCategoryIds

        ModalBottomSheet(

            modifier = Modifier.safeSheetInsets(),
            onDismissRequest = { editingCategory = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AmoledBlack,
            contentColor = TextPrimary,
            dragHandle = null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f))
                    )
                }

                Text(
                    text = "Category Options",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BasicTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        cursorBrush = SolidColor(AccentGold),
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp)
                    )
                    val changed = renameDraft.trim().isNotBlank() && renameDraft.trim() != sheetCat.name
                    Text(
                        text = "Rename",
                        color = if (changed) AccentGold else TextMuted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = changed) {
                                val nextName = renameDraft.trim()
                                val updated = sheetCat.copy(name = nextName)
                                coroutineScope.launch {
                                    repository.updateCategory(updated)
                                }
                                editingCategory = updated
                                Toast.makeText(context, "Renamed to $nextName", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                CategoryOptionSwitchRow(
                    title = "Default Category for New Entries",
                    subtitle = "Automatically assign newly added titles here",
                    checked = isDefaultCat,
                    onCheckedChange = { enable ->
                        coroutineScope.launch {
                            preferenceManager.setDefaultLibraryCategoryId(if (enable) sheetCat.id else null)
                        }
                    }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                CategoryOptionSwitchRow(
                    title = "Include in Home Hero Banner",
                    subtitle = if (heroSettings.heroCategoryMode.equals("CUSTOM_CATEGORIES", ignoreCase = true)) {
                        "Featured in Home Hero Custom Categories rotation"
                    } else {
                        "Also activates Custom Categories mode on Home Hero"
                    },
                    checked = isHeroIncluded,
                    onCheckedChange = { enable ->
                        coroutineScope.launch {
                            val nextSet = if (enable) {
                                heroSettings.heroCustomCategoryIds + sheetCat.id
                            } else {
                                heroSettings.heroCustomCategoryIds - sheetCat.id
                            }
                            preferenceManager.setHomeHeroCustomCategoryIds(nextSet)
                            if (enable && !heroSettings.heroCategoryMode.equals("CUSTOM_CATEGORIES", ignoreCase = true)) {
                                preferenceManager.setHomeHeroCategoryMode("CUSTOM_CATEGORIES")
                            }
                        }
                    }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                CategoryOptionSwitchRow(
                    title = "Show in Library Tabs",
                    subtitle = "Visible when grouping Library by Custom Category",
                    checked = sheetCat.isVisible,
                    onCheckedChange = { vis ->
                        val updated = sheetCat.copy(isVisible = vis)
                        editingCategory = updated
                        coroutineScope.launch { repository.updateCategory(updated) }
                    }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            editingCategory = null
                            deleteConfirmTarget = sheetCat
                        }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = Color(0xFFF87171),
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Delete Category",
                        color = Color(0xFFF87171),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    val delCat = deleteConfirmTarget
    if (delCat != null) {
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            containerColor = AmoledBlack,
            title = {
                Text("Delete \"${delCat.name}\"?", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "This removes the category label only. Your tracked library items stay safe in your Library.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteConfirmTarget = null
                        coroutineScope.launch {
                            repository.deleteCategory(delCat)
                            preferenceManager.removeCategoryFromAllMedia(delCat.id)
                        }
                    }
                ) {
                    Text("Delete", color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showBulkDeleteConfirm && selectedCategoryIds.isNotEmpty()) {
        val toDelete = currentCategories.filter { it.id in selectedCategoryIds }
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            containerColor = DarkSurfaceElevated,
            title = {
                Text(
                    text = "Delete ${toDelete.size} Categories?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This removes the selected categories and clears them from Home & Library. Your books and media entries will not be deleted.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBulkDeleteConfirm = false
                        val targets = toDelete.toList()
                        selectedCategoryIds = emptySet()
                        isBulkSelectMode = false
                        coroutineScope.launch {
                            for (delCat in targets) {
                                repository.deleteCategory(delCat)
                                preferenceManager.removeCategoryFromAllMedia(delCat.id)
                            }
                            Toast.makeText(
                                context,
                                "Deleted ${targets.size} ${if (targets.size == 1) "category" else "categories"}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                ) {
                    Text("Delete All", color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
