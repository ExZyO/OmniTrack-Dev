package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DiscoverCustomizationSettings
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.collections.immutable.ImmutableList

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DiscoverSearchHeaderAndFilters(
    onBack: (() -> Unit)?,
    searchFocusRequester: FocusRequester,
    discoverSettings: DiscoverCustomizationSettings,
    hasHomeViewModel: Boolean,
    fanfictionEnabled: Boolean,
    searchQuery: String,
    useAiSearch: Boolean,
    activeGeminiModel: String,
    geminiKey: String,
    openRouterKey: String,
    visibleCategories: ImmutableList<MediaType>,
    selectedFilter: MediaType,
    subFilters: DiscoverSubFilterState,
    aiResolutionBanner: String?,
    onQueryChange: (String) -> Unit,
    onSelectFilter: (MediaType) -> Unit,
    onUpdateSubFilters: (DiscoverSubFilterState) -> Unit,
    onToggleAiSearch: (Boolean) -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenSwipeQueue: () -> Unit,
    onOpenFanficImport: (String, Int) -> Unit,
    onOpenCustomizer: () -> Unit,
    onSearchFocusChanged: (Boolean) -> Unit = {},
    searchFocusTrigger: Int = 0
) {
    var searchFieldValue by remember {
        mutableStateOf(TextFieldValue(text = searchQuery, selection = TextRange(searchQuery.length)))
    }
    LaunchedEffect(searchQuery) {
        if (searchFieldValue.text != searchQuery) {
            searchFieldValue = TextFieldValue(text = searchQuery, selection = TextRange(searchQuery.length))
        }
    }
    LaunchedEffect(searchFocusTrigger) {
        if (searchFocusTrigger > 0) {
            searchFieldValue = searchFieldValue.copy(selection = TextRange(searchFieldValue.text.length))
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        // Editorial Header + Back button (when pushed from Details title tap) + Customize button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (onBack != null) 6.dp else 16.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (onBack != null) "Search Discover" else "Discover",
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    color = TextPrimary,
                    letterSpacing = (-0.5).sp
                )
                Text(
                    text = if (onBack != null) "Cross-source lookup \u00B7 tap Back to return to Details" else "Live search & curated rails across all verticals",
                    fontSize = 11.5.sp,
                    color = TextSecondary
                )
            }
            if (discoverSettings.showSwipeQueueButton && hasHomeViewModel) {
                Row(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onOpenSwipeQueue)
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ViewCarousel,
                        contentDescription = "Swipe Discovery Queue",
                        tint = AccentGold,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Queue",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
            }
            if (fanfictionEnabled) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentGold.copy(alpha = 0.14f))
                        .clickable { onOpenFanficImport("", 0) }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Import Fanfic URL",
                        tint = AccentGold,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Import URL",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentGold
                    )
                }
            }
            IconButton(
                onClick = onOpenCustomizer,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = "Customize Discover",
                    tint = AccentGold,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        // Clean Flat Search Bar (Option A)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = if (useAiSearch) AccentGold else TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            BasicTextField(
                value = searchFieldValue,
                onValueChange = { next ->
                    searchFieldValue = next
                    if (next.text != searchQuery) {
                        onQueryChange(next.text)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(searchFocusRequester)
                    .onFocusChanged { state ->
                        onSearchFocusChanged(state.isFocused)
                        if (state.isFocused && searchFieldValue.text.isNotEmpty() && searchFieldValue.selection == TextRange.Zero) {
                            searchFieldValue = searchFieldValue.copy(selection = TextRange(searchFieldValue.text.length))
                        }
                    },
                singleLine = true,
                textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(AccentGold),
                decorationBox = { innerTextField ->
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = if (useAiSearch && discoverSettings.showAiToggle) {
                                "Ask AI or describe (e.g. 'dark fantasy web novel')"
                            } else {
                                "Search anime, comics, web novels, games, books..."
                            },
                            color = TextSecondary.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            )

            if (discoverSettings.showAiToggle) {
                val shortModelLabel = remember(activeGeminiModel) {
                    activeGeminiModel
                        .removePrefix("gemini-")
                        .replace("-preview", "")
                        .replace("flash-lite", "FL")
                        .replace("flash", "F")
                        .take(12)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (useAiSearch) AccentGold.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f))
                        .combinedClickable(
                            onClick = { onToggleAiSearch(!useAiSearch) },
                            onLongClick = onOpenModelPicker
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "AI Mode",
                        tint = if (useAiSearch) AccentGold else TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (useAiSearch) "AI \u00B7 $shortModelLabel" else "AI",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (useAiSearch) AccentGold else TextSecondary
                    )
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = "Select AI Model",
                        tint = if (useAiSearch) AccentGold else TextSecondary,
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenModelPicker)
                    )
                }
            }

            if (searchQuery.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear",
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable {
                            searchFieldValue = TextFieldValue("")
                            onQueryChange("")
                        }
                )
            }
        }

        // Option A Underline Category Tabs (respects disabledCategories)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            lazyRowItemsIndexed(visibleCategories, key = { _, t -> "dcat_${t.name}" }) { _, type ->
                val isSelected = selectedFilter == type
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { onSelectFilter(type) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (type == MediaType.ALL) "All" else type.displayName,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) TextPrimary else TextSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (isSelected) AccentGold else Color.Transparent)
                    )
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

        // Optional Sub-Filter Bars (respects showSubFilters)
        if (discoverSettings.showSubFilters) {
            if (selectedFilter == MediaType.MANGA) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("ALL" to "All", "MANGA" to "Manga", "MANHWA" to "Manhwa", "MANHUA" to "Manhua").forEach { (key, label) ->
                        val isSubSelected = subFilters.manga == key
                        Column(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .clickable { onUpdateSubFilters(subFilters.copy(manga = key)) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (isSubSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSubSelected) AccentGold else TextSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.5.dp)
                                    .background(if (isSubSelected) AccentGold else Color.Transparent)
                            )
                        }
                    }
                }
            }

            if (selectedFilter == MediaType.NOVEL) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("ALL" to "All", "LIGHT_NOVEL" to "Light Novel", "WEB_NOVEL" to "Web Novel").forEach { (key, label) ->
                        val isSubSelected = subFilters.novel == key
                        Column(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .clickable { onUpdateSubFilters(subFilters.copy(novel = key)) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (isSubSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSubSelected) AccentGold else TextSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.5.dp)
                                    .background(if (isSubSelected) AccentGold else Color.Transparent)
                            )
                        }
                    }
                }
            }

            if (selectedFilter == MediaType.VISUAL_NOVEL) {
                com.omnitrack.app.ui.screens.home.VnUnderlineFilterBar(
                    selectedOrigin = subFilters.vnOrigin,
                    selectedLength = subFilters.vnLength,
                    onOriginSelected = { onUpdateSubFilters(subFilters.copy(vnOrigin = it)) },
                    onLengthSelected = { onUpdateSubFilters(subFilters.copy(vnLength = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (selectedFilter == MediaType.GAME) {
                com.omnitrack.app.ui.screens.home.GameUnderlineFilterBar(
                    selectedPlatform = subFilters.gamePlatform,
                    selectedCompletion = null,
                    onPlatformSelected = { onUpdateSubFilters(subFilters.copy(gamePlatform = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (selectedFilter == MediaType.BOOK) {
                com.omnitrack.app.ui.screens.home.BookUnderlineFilterBar(
                    selectedFormat = subFilters.bookFormat,
                    selectedCategory = subFilters.bookCategory,
                    onFormatSelected = { onUpdateSubFilters(subFilters.copy(bookFormat = it)) },
                    onCategorySelected = { onUpdateSubFilters(subFilters.copy(bookCategory = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (selectedFilter == MediaType.COMIC) {
                com.omnitrack.app.ui.screens.home.ComicUnderlineFilterBar(
                    selectedPublisher = subFilters.comicPublisher,
                    selectedFormat = subFilters.comicFormat,
                    onPublisherSelected = { onUpdateSubFilters(subFilters.copy(comicPublisher = it)) },
                    onFormatSelected = { onUpdateSubFilters(subFilters.copy(comicFormat = it)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (selectedFilter == MediaType.FANFICTION) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentGold.copy(alpha = 0.18f))
                            .clickable { onOpenFanficImport("", 0) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(13.dp))
                        Text("Import URL / Sites", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                    }
                    listOf("ALL" to "Any Rating", "G" to "G", "T" to "T", "M" to "M", "E" to "E").forEach { (k, lbl) ->
                        val sel = subFilters.fanficRating == k
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (sel) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                                .clickable { onUpdateSubFilters(subFilters.copy(fanficRating = k)) }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                        }
                    }
                    listOf("ALL" to "Any Status", "COMPLETE" to "Complete", "ONGOING" to "Ongoing").forEach { (k, lbl) ->
                        val sel = subFilters.fanficStatus == k
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (sel) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                                .clickable { onUpdateSubFilters(subFilters.copy(fanficStatus = k)) }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (subFilters.fanficCrossoverOnly) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                            .clickable { onUpdateSubFilters(subFilters.copy(fanficCrossoverOnly = !subFilters.fanficCrossoverOnly)) }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text("Crossovers", fontSize = 11.sp, fontWeight = if (subFilters.fanficCrossoverOnly) FontWeight.Bold else FontWeight.Medium, color = if (subFilters.fanficCrossoverOnly) AccentGold else TextSecondary)
                    }
                }
            }
        }

        // AI Resolution / Error Banner
        if (aiResolutionBanner != null && discoverSettings.showAiToggle) {
            val isErrorBanner = aiResolutionBanner.startsWith("ERR::")
            val displayBanner = if (isErrorBanner) aiResolutionBanner.removePrefix("ERR::") else aiResolutionBanner
            val bannerBg = if (isErrorBanner) Color(0xFFEF4444).copy(alpha = 0.12f) else AccentGold.copy(alpha = 0.12f)
            val bannerFg = if (isErrorBanner) Color(0xFFFCA5A5) else AccentGold
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bannerBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = bannerFg,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = displayBanner,
                    fontSize = 11.5.sp,
                    color = bannerFg,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
