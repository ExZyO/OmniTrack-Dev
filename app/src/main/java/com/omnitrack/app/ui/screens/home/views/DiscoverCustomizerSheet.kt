package com.omnitrack.app.ui.screens.home.views

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DiscoverCustomizationSettings
import com.omnitrack.app.data.preferences.DiscoverLayoutStyle
import com.omnitrack.app.data.preferences.DiscoverShelfCatalog
import com.omnitrack.app.data.preferences.DiscoverShelfDef
import com.omnitrack.app.data.preferences.HeroBannerBlurLevel
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.DiscoverLayoutWireframe
import com.omnitrack.app.ui.components.VisualOptionTile
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Full "Disable Anything in Discovery" + Layout A/B/C customizer sheet.
 * Allows hiding individual UI widgets, whole category filter tabs, and any individual
 * Discover shelf rail (with zero network calls fired for disabled shelves).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverCustomizerSheet(
    preferenceManager: PreferenceManager,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val settings by preferenceManager.discoverCustomizationSettings.collectAsState(
        initial = DiscoverCustomizationSettings()
    )
    val catalogAddonsSettings by preferenceManager.catalogAddonsSettings.collectAsState(
        initial = com.omnitrack.app.data.preferences.CatalogAddonsSettings()
    )
    val fanfictionEnabled by preferenceManager.fanfictionEnabled.collectAsState(initial = true)
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedShelfCategory by remember { mutableStateOf(MediaType.ALL) }
    val hapticFeedback = LocalHapticFeedback.current
    val shelfListState = rememberLazyListState()
    val orderedCategoryShelves = remember { mutableStateListOf<DiscoverShelfDef>() }
    var isDraggingShelf by remember { mutableStateOf(false) }

    val baseShelvesForCategory = remember(selectedShelfCategory, settings.shelfOrders, catalogAddonsSettings) {
        val addonDefs = catalogAddonsSettings.addons
            .filter { it.enabled && it.showInDiscover }
            .flatMap { addon ->
                addon.catalogs.filterNot { it.isSearchOnly }.take(6).map { addon to it }
            }
            .take(12)
            .filter { (_, cat) ->
                selectedShelfCategory == MediaType.ALL ||
                    inferAddonCatalogMediaType(cat.type, cat.id, cat.name) == selectedShelfCategory
            }
            .map { (addon, cat) ->
                DiscoverShelfDef(
                    id = "addon_${addon.id}_${cat.type}_${cat.id}",
                    category = selectedShelfCategory,
                    shelfKey = cat.id,
                    title = "${cat.name} · ${addon.name}"
                )
            }
        val raw = DiscoverShelfCatalog.shelvesForCategory(selectedShelfCategory) + addonDefs
        val savedOrder = settings.shelfOrders[selectedShelfCategory.name].orEmpty()
        if (savedOrder.isEmpty()) raw
        else {
            val rank = savedOrder.withIndex().associate { (i, id) -> id to i }
            raw.withIndex()
                .sortedWith(compareBy<IndexedValue<DiscoverShelfDef>> { rank[it.value.id] ?: Int.MAX_VALUE }.thenBy { it.index })
                .map { it.value }
        }
    }

    LaunchedEffect(selectedShelfCategory, baseShelvesForCategory) {
        if (!isDraggingShelf) {
            orderedCategoryShelves.clear()
            orderedCategoryShelves.addAll(baseShelvesForCategory)
        }
    }

    val shelfReorderState = rememberReorderableLazyListState(shelfListState) { from, to ->
        val fromIdx = orderedCategoryShelves.indexOfFirst { "shf_${it.id}" == from.key }
        val toIdx = orderedCategoryShelves.indexOfFirst { "shf_${it.id}" == to.key }
        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
            orderedCategoryShelves.apply { add(toIdx, removeAt(fromIdx)) }
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val allCategories = remember(fanfictionEnabled) {
        buildList {
            add(MediaType.ALL)
            add(MediaType.ANIME)
            add(MediaType.MANGA)
            add(MediaType.COMIC)
            add(MediaType.NOVEL)
            if (fanfictionEnabled) add(MediaType.FANFICTION)
            add(MediaType.BOOK)
            add(MediaType.SHOW)
            add(MediaType.MOVIE)
            add(MediaType.GAME)
            add(MediaType.VISUAL_NOVEL)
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
                .background(AmoledBlack)
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 14.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.24f))
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Customize Discover",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Layout A/B/C & disable any banner, category, or shelf",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { scope.launch { preferenceManager.resetDiscoverDefaults() } },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Reset Defaults",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "Done",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentGold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Borderless underline tab bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("Layout & UI", "Categories", "Shelves").forEachIndexed { idx, label ->
                    val selected = selectedTab == idx
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable { selectedTab = idx },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) TextPrimary else TextSecondary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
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

            if (selectedTab == 2) {
                val shelfCategories = remember(allCategories) {
                    allCategories.filter { DiscoverShelfCatalog.shelvesForCategory(it).isNotEmpty() }
                }
                val anyEnabled = orderedCategoryShelves.any { it.id !in settings.disabledShelves }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        shelfCategories.forEach { cat ->
                            val isSelected = selectedShelfCategory == cat
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) AccentGold.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f))
                                    .border(
                                        width = 0.8.dp,
                                        color = if (isSelected) AccentGold.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { selectedShelfCategory = cat }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (cat == MediaType.ALL) "All" else cat.displayName,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) AccentGold else TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "DRAG \u2261 TO REORDER \u00B7 TOGGLE SWITCH",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (anyEnabled) "Turn All Off" else "Turn All On",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentGold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val targetIds = orderedCategoryShelves.map { it.id }
                                    scope.launch {
                                        preferenceManager.setDiscoverShelvesEnabled(targetIds, !anyEnabled)
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    LazyColumn(
                        state = shelfListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(
                            items = orderedCategoryShelves,
                            key = { _, def -> "shf_${def.id}" }
                        ) { index, def ->
                            val enabled = def.id !in settings.disabledShelves
                            ReorderableItem(shelfReorderState, key = "shf_${def.id}") { isBeingDragged ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .zIndex(if (isBeingDragged) 10f else 1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isBeingDragged) DarkSurfaceElevated else Color.Transparent)
                                        .border(
                                            width = 1.dp,
                                            color = if (isBeingDragged) AccentGold.copy(alpha = 0.65f) else Color.Transparent,
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            scope.launch {
                                                preferenceManager.setDiscoverShelfEnabled(def.id, !enabled)
                                            }
                                        }
                                        .padding(horizontal = 4.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                if (enabled) AccentGold.copy(alpha = 0.16f)
                                                else Color.White.copy(alpha = 0.05f)
                                            )
                                            .padding(horizontal = 7.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (enabled) "#${index + 1}" else "OFF",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Black,
                                            color = if (enabled) AccentGold else TextSecondary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = def.title,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (enabled) TextPrimary else TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (def.id.startsWith("addon_")) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(AccentGold.copy(alpha = 0.16f))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = "ADDON",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = AccentGold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }

                                    Switch(
                                        checked = enabled,
                                        onCheckedChange = { next ->
                                            scope.launch {
                                                preferenceManager.setDiscoverShelfEnabled(def.id, next)
                                            }
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = OnAccentColor,
                                            checkedTrackColor = AccentGold,
                                            uncheckedThumbColor = TextSecondary,
                                            uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
                                        )
                                    )

                                    Spacer(modifier = Modifier.width(4.dp))

                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .draggableHandle(
                                                onDragStarted = {
                                                    isDraggingShelf = true
                                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDragStopped = {
                                                    isDraggingShelf = false
                                                    val finalIds = orderedCategoryShelves.map { it.id }
                                                    scope.launch {
                                                        preferenceManager.setDiscoverShelfOrder(selectedShelfCategory, finalIds)
                                                    }
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DragHandle,
                                            contentDescription = "Drag to reorder",
                                            tint = if (isBeingDragged) AccentGold else TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                        }
                    }
                }
            } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> {
                        item(key = "disc_layout_header") {
                            Text(
                                text = "DISCOVER PRESENTATION STYLE",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextSecondary,
                                letterSpacing = 0.9.sp
                            )
                        }
                        item(key = "disc_layout_grid") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DiscoverLayoutStyle.entries.forEach { style ->
                                    val shortTitle = when (style) {
                                        DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT -> "Spotlight"
                                        DiscoverLayoutStyle.HERO_CAROUSEL -> "Carousel"
                                        DiscoverLayoutStyle.MINIMAL_RAILS -> "Minimal"
                                    }
                                    val shortSub = when (style) {
                                        DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT -> "Hero + shelves"
                                        DiscoverLayoutStyle.HERO_CAROUSEL -> "Top carousel"
                                        DiscoverLayoutStyle.MINIMAL_RAILS -> "Search first"
                                    }
                                    VisualOptionTile(
                                        title = shortTitle,
                                        subtitle = shortSub,
                                        isSelected = settings.layoutStyle == style,
                                        modifier = Modifier.weight(1f),
                                        previewHeight = 64.dp,
                                        onClick = {
                                            scope.launch { preferenceManager.updateDiscoverLayoutStyle(style) }
                                        }
                                    ) {
                                        DiscoverLayoutWireframe(style = style)
                                    }
                                }
                            }
                        }

                        item(key = "disc_ui_header") {
                            Column(modifier = Modifier.padding(top = 6.dp)) {
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "SHOW OR HIDE DISCOVER ELEMENTS",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary,
                                    letterSpacing = 0.9.sp
                                )
                            }
                        }

                        val uiToggles: List<Triple<String, String, Pair<Boolean, (Boolean) -> Unit>>> = listOf(
                            Triple("Spotlight / Hero Banner", "Featured visual showcase above shelves (Layouts A & B)", settings.showSpotlightBanner to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowSpotlight(v) } }),
                            Triple("Dim Hero Banner Background", "Darkens the Discover hero backdrop for stronger text contrast", settings.dimHeroBanner to { v: Boolean -> scope.launch { preferenceManager.setDiscoverDimHeroBanner(v) } }),
                            Triple("Daily Critics' Pick", "Handpicked acclaimed featured card at top of Discover", settings.showDailyCriticsPick to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowDailyCriticsPick(v) } }),
                            Triple("Browse by Streaming Service", "Official service logos row (Netflix, Crunchyroll, Disney+, etc.)", settings.showStreamingServices to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowStreamingServices(v) } }),
                            Triple("Top 10 Today", "Numbered daily trending poster shelf across verticals", settings.showTop10Today to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowTop10Today(v) } }),
                            Triple("Taste-Matched Recommendations", "\"Because You Rated X Highly\" personalized picks from your ratings", settings.showTasteMatched to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowTasteMatched(v) } }),
                            Triple("Curated Filter Rows", "Under 90 Min, Hidden Gems, Limited Series & By Decade", settings.showCuratedRows to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowCuratedRows(v) } }),
                            Triple("Swipeable Discovery Queue Button", "Header Queue button for card-by-card swipe discovery", settings.showSwipeQueueButton to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowSwipeQueueButton(v) } }),
                            Triple("Quick-Search Inspiration Chips", "Curated one-tap search pills below category tabs", settings.showQuickSearchChips to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowQuickChips(v) } }),
                            Triple("Secondary Sub-Filter Bars", "Format, origin, publisher & platform sub-filters", settings.showSubFilters to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowSubFilters(v) } }),
                            Triple("\"In Your Library\" Spotlight Rail", "Bottom rail highlighting entries you already track", settings.showInYourLibraryShelf to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowInLibrary(v) } }),
                            Triple("\"Create Custom Entry\" Card", "Manual entry fallback inside search results", settings.showCustomEntryCard to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowCustomEntry(v) } }),
                            Triple("AI Smart Search Toggle", "Inline AI natural-language search switch in search bar", settings.showAiToggle to { v: Boolean -> scope.launch { preferenceManager.setDiscoverShowAiToggle(v) } })
                        )
                        items(uiToggles, key = { "uitog_${it.first}" }) { (title, subtitle, statePair) ->
                            val (checked, onToggle) = statePair
                            DiscoverSwitchRow(
                                title = title,
                                subtitle = subtitle,
                                checked = checked,
                                onCheckedChange = onToggle
                            )
                            HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                        }

                        item(key = "disc_banner_blur_section") {
                            var selectedBlurCat by remember { mutableStateOf(MediaType.ANIME) }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "WIDE HERO BANNER BLUR (UNIVERSAL & PER-CATEGORY)",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary,
                                    letterSpacing = 0.9.sp
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    HeroBannerBlurLevel.entries.forEach { level ->
                                        val active = settings.universalBannerBlur == level
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (active) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                                                .border(
                                                    0.7.dp,
                                                    if (active) AccentGold else Color.White.copy(alpha = 0.08f),
                                                    RoundedCornerShape(6.dp)
                                                )
                                                .clickable {
                                                    scope.launch { preferenceManager.updateUniversalHeroBannerBlur(level) }
                                                }
                                                .padding(vertical = 7.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = level.shortLabel,
                                                fontSize = 11.5.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                color = if (active) AccentGold else TextPrimary,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    allCategories.filter { it != MediaType.ALL }.forEach { cat ->
                                        val ov = settings.categoryBannerBlurOverrides[cat.name]
                                        val isSel = selectedBlurCat == cat
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isSel) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                                                .border(
                                                    0.7.dp,
                                                    if (isSel || ov != null) AccentGold else Color.Transparent,
                                                    RoundedCornerShape(6.dp)
                                                )
                                                .clickable { selectedBlurCat = cat }
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = if (ov != null) "${cat.displayName} \u00B7 ${ov.shortLabel}" else cat.displayName,
                                                fontSize = 11.sp,
                                                fontWeight = if (isSel || ov != null) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSel || ov != null) AccentGold else TextSecondary,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                                val curOv = settings.categoryBannerBlurOverrides[selectedBlurCat.name]
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val inheritActive = curOv == null
                                    Box(
                                        modifier = Modifier
                                            .weight(1.45f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (inheritActive) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                                            .border(
                                                0.7.dp,
                                                if (inheritActive) AccentGold else Color.White.copy(alpha = 0.08f),
                                                RoundedCornerShape(6.dp)
                                            )
                                            .clickable {
                                                scope.launch { preferenceManager.updateCategoryHeroBannerBlurOverride(selectedBlurCat, null) }
                                            }
                                            .padding(horizontal = 4.dp, vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Inherit (${settings.universalBannerBlur.shortLabel})",
                                            fontSize = 11.sp,
                                            fontWeight = if (inheritActive) FontWeight.Bold else FontWeight.Medium,
                                            color = if (inheritActive) AccentGold else TextPrimary,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    HeroBannerBlurLevel.entries.forEach { level ->
                                        val active = curOv == level
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (active) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                                                .border(
                                                    0.7.dp,
                                                    if (active) AccentGold else Color.White.copy(alpha = 0.08f),
                                                    RoundedCornerShape(6.dp)
                                                )
                                                .clickable {
                                                    scope.launch { preferenceManager.updateCategoryHeroBannerBlurOverride(selectedBlurCat, level) }
                                                }
                                                .padding(vertical = 7.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = level.shortLabel,
                                                fontSize = 11.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                color = if (active) AccentGold else TextPrimary,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        item(key = "disc_cat_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "VISIBLE CATEGORY TABS",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextSecondary,
                                        letterSpacing = 0.9.sp
                                    )
                                    Text(
                                        text = "Hidden verticals are removed from Discover chips & All overview",
                                        fontSize = 11.5.sp,
                                        color = TextSecondary
                                    )
                                }
                                Text(
                                    text = "Enable All",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentGold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { scope.launch { preferenceManager.setDiscoverAllCategoriesEnabled() } }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        val activeCount = allCategories.count { it.name !in settings.disabledCategories }
                        items(allCategories, key = { "cat_${it.name}" }) { cat ->
                            val isEnabled = cat.name !in settings.disabledCategories
                            val isLastActive = isEnabled && activeCount <= 1
                            DiscoverSwitchRow(
                                title = if (cat == MediaType.ALL) "All" else cat.displayName,
                                subtitle = if (isLastActive) "At least 1 tab stays visible" else if (isEnabled) "Shown in Discover" else "Hidden",
                                checked = isEnabled,
                                onCheckedChange = { next ->
                                    if (!next && activeCount <= 1) return@DiscoverSwitchRow
                                    scope.launch { preferenceManager.setDiscoverCategoryEnabled(cat, next) }
                                }
                            )
                            HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                        }
                    }

                    else -> Unit
                }
            }
            }
        }
    }
}

@Composable
private fun DiscoverSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (checked) TextPrimary else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = TextSecondary,
                    lineHeight = 14.sp
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccentColor,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }
}

private fun inferAddonCatalogMediaType(type: String, id: String, name: String): MediaType {
    val t = type.trim().lowercase()
    val hint = "${id.lowercase()} ${name.lowercase()}"
    return when {
        t == "anime" || "anime" in hint -> MediaType.ANIME
        t == "movie" || t == "movies" -> MediaType.MOVIE
        t == "book" || t == "books" -> MediaType.BOOK
        t == "manga" -> MediaType.MANGA
        t == "comic" || t == "comics" -> MediaType.COMIC
        t == "game" || t == "games" -> MediaType.GAME
        else -> MediaType.SHOW
    }
}
