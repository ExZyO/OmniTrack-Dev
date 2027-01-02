package com.omnitrack.app.ui.screens.home.views

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.DEFAULT_MEDIA_TYPE_ORDER
import com.omnitrack.app.data.preferences.GroupViewSettings
import com.omnitrack.app.data.preferences.LibraryDisplayMode
import com.omnitrack.app.data.preferences.LibraryGroupMode
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt


/**
 * Context-aware per-category sub-filters hosted cleanly inside the Filter sheet
 * (replaces stacked inline filter bars on Games, VNs, Manga, Novels, Books, Comics & Fanfic).
 */
data class LibraryCategorySubFilters(
    val activeMediaTabType: MediaType? = null,
    val isNovelTabSplit: Boolean = false,
    val mangaSubtype: String = "ALL",
    val onMangaSubtype: (String) -> Unit = {},
    val novelSubtype: String = "ALL",
    val onNovelSubtype: (String) -> Unit = {},
    val vnOrigin: String = "ALL",
    val onVnOrigin: (String) -> Unit = {},
    val vnLength: String = "ALL",
    val onVnLength: (String) -> Unit = {},
    val gamePlatform: String = "ALL",
    val onGamePlatform: (String) -> Unit = {},
    val gameCompletion: String = "ALL",
    val onGameCompletion: (String) -> Unit = {},
    val bookFormat: String = "ALL",
    val onBookFormat: (String) -> Unit = {},
    val bookCategory: String = "ALL",
    val onBookCategory: (String) -> Unit = {},
    val comicPublisher: String = "ALL",
    val onComicPublisher: (String) -> Unit = {},
    val comicFormat: String = "ALL",
    val onComicFormat: (String) -> Unit = {},
    val fanficSites: Set<String> = emptySet(),
    val onToggleFanficSite: (String) -> Unit = {},
    val onClearFanficSites: () -> Unit = {},
    val fanficRating: String = "ALL",
    val onFanficRating: (String) -> Unit = {},
    val fanficStatus: String = "ALL",
    val onFanficStatus: (String) -> Unit = {},
    val fanficMinWords: Int = 0,
    val onFanficMinWords: (Int) -> Unit = {},
    val fanficCrossoverOnly: Boolean = false,
    val onFanficCrossoverToggle: () -> Unit = {},
    val fanficTagFilter: String = "",
    val onFanficTagFilter: (String) -> Unit = {},
    val onOpenFanficImport: () -> Unit = {}
)
/**
 * 4-Tab Chimanew Library Settings Sheet (Filter, Sort, Display, Group) in Option A Frameless AMOLED style.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChimanewLibrarySheet(
    settings: ChimanewLibrarySettings,
    selectedStatus: TrackingStatus,
    categories: List<CategoryEntity>,
    fanfictionEnabled: Boolean,
    visibleMediaTypes: List<MediaType> = DEFAULT_MEDIA_TYPE_ORDER.filter { fanfictionEnabled || it != MediaType.FANFICTION },
    subFilters: LibraryCategorySubFilters = LibraryCategorySubFilters(),
    onSelectStatus: (TrackingStatus) -> Unit,
    onToggleTriStateFilter: (String, TriStateFilter) -> Unit,
    onSetFilterMediaTypes: (Set<String>) -> Unit,
    onSetFilterTrackers: (Set<String>) -> Unit,
    onSetCategoryFilterSets: (Set<Long>, Set<Long>) -> Unit,
    onSelectSort: (LibrarySortOption, Boolean) -> Unit,
    onSelectDisplayMode: (LibraryDisplayMode) -> Unit,
    onSetPortraitColumns: (Int) -> Unit,
    onSetLandscapeColumns: (Int) -> Unit,
    onToggleOverlay: (String, Boolean) -> Unit,
    onSelectGroupMode: (LibraryGroupMode) -> Unit,
    onToggleGroupsOnly: (Boolean) -> Unit = {},
    onToggleHideGroups: (Boolean) -> Unit = {},
    onToggleLocalEpubsOnly: (Boolean) -> Unit = {},
    onSelectGroupCardStyle: (com.omnitrack.app.data.preferences.LibraryGroupCardStyle) -> Unit = {},
    onToggleShowGroupMediumLabels: (Boolean) -> Unit = {},
    promptCategoriesOnAdd: Boolean = true,
    onTogglePromptCategoriesOnAdd: (Boolean) -> Unit = {},
    promptGroupOnAdd: Boolean = true,
    onTogglePromptGroupOnAdd: (Boolean) -> Unit = {},
    promptCategoriesInQueue: Boolean = true,
    onTogglePromptCategoriesInQueue: (Boolean) -> Unit = {},
    promptGroupInQueue: Boolean = true,
    onTogglePromptGroupInQueue: (Boolean) -> Unit = {},
    onOpenManageCategories: () -> Unit,
    onOpenPosterCardStyle: (() -> Unit)? = null,
    tabScrollStates: List<ScrollState>? = null,
    onResetFilters: () -> Unit,
    activeTab: Int = 0,
    onTabChange: (Int) -> Unit = {},
    activeTabTitle: String? = null,
    applyFilterToAllTabs: Boolean = false,
    onToggleApplyFilterToAllTabs: (Boolean) -> Unit = {},
    hideUnratedPosterRatings: Boolean = false,
    onToggleHideUnratedPosterRatings: (Boolean) -> Unit = {},
    hideUserPosterRatings: Boolean = false,
    onToggleHideUserPosterRatings: (Boolean) -> Unit = {},
    groupGlobalDefaults: GroupViewSettings = GroupViewSettings(),
    onUpdateGroupGlobalDefaults: ((GroupViewSettings) -> GroupViewSettings) -> Unit = {},
    onDismiss: () -> Unit
) {
    val resolvedScrollStates = tabScrollStates?.takeIf { it.size >= 4 } ?: remember { List(4) { ScrollState(0) } }
    val safeTab = activeTab.coerceIn(0, 3)

    BackHandler(enabled = true) { onDismiss() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(25f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            color = AmoledBlack,
            contentColor = TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AmoledBlack)
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(top = 12.dp, bottom = 12.dp)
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

            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Library Settings",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Reset Filters",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onResetFilters)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            // Option A 4-Tab Underline Strip (Filter / Sort / Display / Group)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("Filter", "Sort", "Display", "Group").forEachIndexed { idx, label ->
                    val selected = safeTab == idx
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable { onTabChange(idx) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) TextPrimary else TextSecondary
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
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(resolvedScrollStates[safeTab])
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (safeTab) {
                    0 -> {
                        if (!activeTabTitle.isNullOrBlank()) {
                            FilterScopeSelectorRow(
                                activeTabTitle = activeTabTitle,
                                applyToAll = applyFilterToAllTabs,
                                onSelectApplyToAll = onToggleApplyFilterToAllTabs
                            )
                        }
                        ChimanewFilterTabContent(
                            settings = settings,
                            selectedStatus = selectedStatus,
                            categories = categories,
                            visibleMediaTypes = visibleMediaTypes,
                            subFilters = subFilters,
                            onSelectStatus = onSelectStatus,
                            onToggleTriStateFilter = onToggleTriStateFilter,
                            onSetFilterMediaTypes = onSetFilterMediaTypes,
                            onSetFilterTrackers = onSetFilterTrackers,
                            onSetCategoryFilterSets = onSetCategoryFilterSets,
                            onToggleGroupsOnly = onToggleGroupsOnly,
                            onToggleHideGroups = onToggleHideGroups,
                            onToggleLocalEpubsOnly = onToggleLocalEpubsOnly,
                            onOpenManageCategories = onOpenManageCategories
                        )
                    }

                    1 -> {
                        // TAB 1: SORT (Frameless hairline rows + Asc/Desc arrow)
                        SheetSectionLabel("SORT LIBRARY BY (TAP AGAIN TO FLIP ORDER)")
                        Column(modifier = Modifier.fillMaxWidth()) {
                            LibrarySortOption.entries.forEachIndexed { idx, opt ->
                                val active = settings.sortOption == opt
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (active) {
                                                onSelectSort(opt, !settings.sortAscending)
                                            } else {
                                                val defaultAsc = opt == LibrarySortOption.ALPHA
                                                onSelectSort(opt, defaultAsc)
                                            }
                                        }
                                        .padding(vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = opt.displayName,
                                        color = if (active) AccentGold else TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                    )
                                    if (active) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (opt == LibrarySortOption.RANDOM) {
                                                Text(
                                                    text = "Reshuffle",
                                                    color = AccentGold,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Icon(
                                                    imageVector = Icons.Default.Shuffle,
                                                    contentDescription = "Reshuffle",
                                                    tint = AccentGold,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            } else {
                                                Text(
                                                    text = if (settings.sortAscending) "Asc" else "Desc",
                                                    color = AccentGold,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Icon(
                                                    imageVector = if (settings.sortAscending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                                    contentDescription = null,
                                                    tint = AccentGold,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (idx < LibrarySortOption.entries.lastIndex) {
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                                }
                            }
                        }
                    }

                    2 -> {
                        // TAB 2: DISPLAY (Mode tiles + Grid columns sliders + Overlays + Tabs toggles)
                        SheetSectionLabel("DISPLAY MODE")
                        val modes = LibraryDisplayMode.entries
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            modes.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { mode ->
                                        LibChoiceChip(
                                            label = mode.displayName,
                                            selected = settings.displayMode == mode,
                                            onClick = { onSelectDisplayMode(mode) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        if (settings.displayMode != LibraryDisplayMode.LIST) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                            // Portrait Grid Size Slider (Auto = 0 or 2..6 columns) — buffered draft prevents drag lag/drop
                            var draftPortraitPos by remember(settings.portraitColumns) {
                                mutableFloatStateOf(if (settings.portraitColumns == 0) 0f else (settings.portraitColumns - 1).toFloat())
                            }
                            val previewPortraitCols = draftPortraitPos.roundToInt().coerceIn(0, 5).let { if (it == 0) 0 else it + 1 }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Items per row (Portrait)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (previewPortraitCols == 0) "Auto" else "$previewPortraitCols per row",
                                        color = AccentGold,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Slider(
                                    value = draftPortraitPos,
                                    onValueChange = { draftPortraitPos = it },
                                    onValueChangeFinished = {
                                        val step = draftPortraitPos.roundToInt().coerceIn(0, 5)
                                        val cols = if (step == 0) 0 else step + 1
                                        onSetPortraitColumns(cols)
                                    },
                                    valueRange = 0f..5f,
                                    steps = 4,
                                    colors = SliderDefaults.colors(
                                        thumbColor = AccentGold,
                                        activeTrackColor = AccentGold,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                    )
                                )
                            }

                            var draftLandscapeCols by remember(settings.landscapeColumns) {
                                mutableFloatStateOf(settings.landscapeColumns.toFloat())
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Items per row (Landscape / Tablet)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "${draftLandscapeCols.roundToInt().coerceIn(4, 8)} per row",
                                        color = AccentGold,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Slider(
                                    value = draftLandscapeCols,
                                    onValueChange = { draftLandscapeCols = it },
                                    onValueChangeFinished = {
                                        onSetLandscapeColumns(draftLandscapeCols.roundToInt().coerceIn(4, 8))
                                    },
                                    valueRange = 4f..8f,
                                    steps = 3,
                                    colors = SliderDefaults.colors(
                                        thumbColor = AccentGold,
                                        activeTrackColor = AccentGold,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                    )
                                )
                            }
                        }

                        if (onOpenPosterCardStyle != null) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenPosterCardStyle() }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Poster Card Style",
                                    color = AccentGold,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = AccentGold,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                        SheetSectionLabel("OVERLAY BADGES")
                        LibSwitchRow("Progress Badge", checked = settings.showProgressBadge) {
                            onToggleOverlay("PROGRESS", it)
                        }
                        LibSwitchRow("Remaining Count Badge", checked = settings.showRemainingBadge) {
                            onToggleOverlay("REMAINING", it)
                        }
                        LibSwitchRow("Media Type Tag", checked = settings.showTypeBadge) {
                            onToggleOverlay("TYPE", it)
                        }
                        LibSwitchRow("Score Badge", checked = settings.showScoreBadge) {
                            onToggleOverlay("SCORE", it)
                        }
                        LibSwitchRow(
                            "Hide My Rating",
                            checked = hideUserPosterRatings,
                            onCheckedChange = onToggleHideUserPosterRatings
                        )
                        LibSwitchRow(
                            "Hide Tracker Ratings",
                            checked = hideUnratedPosterRatings,
                            onCheckedChange = onToggleHideUnratedPosterRatings
                        )
                        LibSwitchRow("Quick +1 Button", checked = settings.showQuickContinue) {
                            onToggleOverlay("CONTINUE", it)
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                        SheetSectionLabel("TABS & CATEGORIES")
                        LibSwitchRow("Show Category Tabs", checked = settings.showCategoryTabs) {
                            onToggleOverlay("TABS", it)
                        }
                        LibSwitchRow("Show Item Counts on Tabs", checked = settings.showTabItemCounts) {
                            onToggleOverlay("COUNTS", it)
                        }
                        LibSwitchRow("Show Hidden Categories", checked = settings.showHiddenCategories) {
                            onToggleOverlay("HIDDEN", it)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onOpenManageCategories()
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Hide / Reorder Media Tabs",
                                color = AccentGold,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = AccentGold,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    3 -> {
                        // TAB 3: GROUP (Frameless hairline radio rows)
                        SheetSectionLabel("GROUP LIBRARY TABS BY")
                        Column(modifier = Modifier.fillMaxWidth()) {
                            LibraryGroupMode.entries.forEachIndexed { idx, mode ->
                                val selected = settings.groupMode == mode
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectGroupMode(mode) }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .border(
                                                width = if (selected) 5.dp else 1.5.dp,
                                                color = if (selected) AccentGold else TextMuted,
                                                shape = CircleShape
                                            )
                                    )
                                    Text(
                                        text = mode.displayName,
                                        color = if (selected) AccentGold else TextPrimary,
                                        fontSize = 14.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                        SheetSectionLabel("FOLDER CARD APPEARANCE")
                        com.omnitrack.app.ui.components.VisualGroupStylePicker(
                            selectedStyle = settings.groupCardStyle,
                            onSelectStyle = onSelectGroupCardStyle
                        )

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                        SheetSectionLabel("GLOBAL DEFAULT VIEW INSIDE GROUPS")
                        val defMode = groupGlobalDefaults.resolvedDisplayMode()
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LibraryDisplayMode.entries.forEach { mode ->
                                LibChoiceChip(
                                    label = mode.displayName,
                                    selected = defMode == mode,
                                    onClick = {
                                        onUpdateGroupGlobalDefaults { it.copy(displayMode = mode.name) }
                                    }
                                )
                            }
                        }

                        if (defMode != LibraryDisplayMode.LIST) {
                            var draftGroupPortrait by remember(groupGlobalDefaults.portraitColumns) {
                                mutableFloatStateOf(groupGlobalDefaults.portraitColumns.toFloat())
                            }
                            Text(
                                text = "Portrait Columns: ${draftGroupPortrait.roundToInt().coerceIn(2, 6)}",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Slider(
                                value = draftGroupPortrait,
                                onValueChange = { draftGroupPortrait = it },
                                onValueChangeFinished = {
                                    val col = draftGroupPortrait.roundToInt().coerceIn(2, 6)
                                    onUpdateGroupGlobalDefaults { it.copy(portraitColumns = col) }
                                },
                                valueRange = 2f..6f,
                                steps = 3,
                                colors = SliderDefaults.colors(
                                    thumbColor = AccentGold,
                                    activeTrackColor = AccentGold,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                )
                            )
                            var draftGroupLandscape by remember(groupGlobalDefaults.landscapeColumns) {
                                mutableFloatStateOf(groupGlobalDefaults.landscapeColumns.toFloat())
                            }
                            Text(
                                text = "Landscape Columns: ${draftGroupLandscape.roundToInt().coerceIn(4, 8)}",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Slider(
                                value = draftGroupLandscape,
                                onValueChange = { draftGroupLandscape = it },
                                onValueChangeFinished = {
                                    val col = draftGroupLandscape.roundToInt().coerceIn(4, 8)
                                    onUpdateGroupGlobalDefaults { it.copy(landscapeColumns = col) }
                                },
                                valueRange = 4f..8f,
                                steps = 3,
                                colors = SliderDefaults.colors(
                                    thumbColor = AccentGold,
                                    activeTrackColor = AccentGold,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                )
                            )
                        }

                        SheetSectionLabel("DEFAULT GROUP SORT")
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val groupSortChoices = listOf("CUSTOM_ORDER" to "Custom Order") +
                                LibrarySortOption.entries.map { it.name to it.displayName }
                            groupSortChoices.forEach { (key, label) ->
                                LibChoiceChip(
                                    label = label,
                                    selected = groupGlobalDefaults.sortOption == key,
                                    onClick = {
                                        onUpdateGroupGlobalDefaults { cur ->
                                            if (cur.sortOption == key && key != "CUSTOM_ORDER") {
                                                cur.copy(sortAscending = !cur.sortAscending)
                                            } else {
                                                cur.copy(
                                                    sortOption = key,
                                                    sortAscending = key == "ALPHA" || key == "CUSTOM_ORDER"
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        LibSwitchRow(
                            title = "Media Type Tag Inside Groups",
                            checked = groupGlobalDefaults.showTypeBadge,
                            onCheckedChange = { enabled ->
                                onUpdateGroupGlobalDefaults { it.copy(showTypeBadge = enabled) }
                                onToggleShowGroupMediumLabels(enabled)
                            }
                        )
                        LibSwitchRow(
                            title = "Score Badge Inside Groups",
                            checked = groupGlobalDefaults.showScoreBadge,
                            onCheckedChange = { enabled ->
                                onUpdateGroupGlobalDefaults { it.copy(showScoreBadge = enabled) }
                            }
                        )
                        LibSwitchRow(
                            title = "Remaining Count Badge Inside Groups",
                            checked = groupGlobalDefaults.showRemainingBadge,
                            onCheckedChange = { enabled ->
                                onUpdateGroupGlobalDefaults { it.copy(showRemainingBadge = enabled) }
                            }
                        )
                        LibSwitchRow(
                            title = "Quick +1 Button Inside Groups",
                            checked = groupGlobalDefaults.showQuickContinue,
                            onCheckedChange = { enabled ->
                                onUpdateGroupGlobalDefaults { it.copy(showQuickContinue = enabled) }
                            }
                        )

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                        SheetSectionLabel("ADD TO LIBRARY POPUPS")
                        LibSwitchRow(
                            title = "Ask for Categories on Add",
                            checked = promptCategoriesOnAdd,
                            onCheckedChange = onTogglePromptCategoriesOnAdd
                        )
                        LibSwitchRow(
                            title = "Ask for Group on Add",
                            checked = promptGroupOnAdd,
                            onCheckedChange = onTogglePromptGroupOnAdd
                        )
                        LibSwitchRow(
                            title = "Ask for Categories in Queue",
                            checked = promptCategoriesInQueue,
                            onCheckedChange = onTogglePromptCategoriesInQueue
                        )
                        LibSwitchRow(
                            title = "Ask for Group in Queue",
                            checked = promptGroupInQueue,
                            onCheckedChange = onTogglePromptGroupInQueue
                        )

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                        SheetSectionLabel("MULTI-SEASON GROUPING")
                        LibSwitchRow(
                            title = "Group Anime Seasons into 1 Card",
                            subtitle = "Collapse multi-season sequels & linked entries into a single root card",
                            checked = settings.groupAnimeSeasonsInLibrary,
                            onCheckedChange = { onToggleOverlay("GROUP_ANIME_SEASONS", it) }
                        )
                    }
                }
            }
        }
        }
    }
}
