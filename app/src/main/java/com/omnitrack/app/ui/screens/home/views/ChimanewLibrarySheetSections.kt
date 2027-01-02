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


@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChimanewFilterTabContent(
    settings: ChimanewLibrarySettings,
    selectedStatus: TrackingStatus,
    categories: List<CategoryEntity>,
    visibleMediaTypes: List<MediaType>,
    subFilters: LibraryCategorySubFilters,
    onSelectStatus: (TrackingStatus) -> Unit,
    onToggleTriStateFilter: (String, TriStateFilter) -> Unit,
    onSetFilterMediaTypes: (Set<String>) -> Unit,
    onSetFilterTrackers: (Set<String>) -> Unit,
    onSetCategoryFilterSets: (Set<Long>, Set<Long>) -> Unit,
    onToggleGroupsOnly: (Boolean) -> Unit,
    onToggleHideGroups: (Boolean) -> Unit,
    onToggleLocalEpubsOnly: (Boolean) -> Unit,
    onOpenManageCategories: () -> Unit
) {
    // Contextual per-category sub-filters right at top when inside a specific media tab
    val activeCat = subFilters.activeMediaTabType
    if (activeCat != null &&
        activeCat != MediaType.ALL &&
        activeCat !in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE) &&
        !(activeCat == MediaType.NOVEL && subFilters.isNovelTabSplit)
    ) {
        CategorySubFiltersBlock(activeCat = activeCat, subFilters = subFilters)
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    }

    // TAB 0: FILTER (Tri-state Quick Filters + Groups Only + Hide Groups + Status + Categories + Media Types + Trackers)
    LibSwitchRow(
        title = "Show Groups Only",
        checked = settings.filterGroupsOnly,
        onCheckedChange = onToggleGroupsOnly
    )

    LibSwitchRow(
        title = "Hide Groups",
        checked = settings.filterHideGroups,
        onCheckedChange = onToggleHideGroups
    )

    LibSwitchRow(
        title = "Local EPUBs Only",
        checked = settings.filterLocalEpubsOnly,
        onCheckedChange = onToggleLocalEpubsOnly
    )

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

    SheetSectionLabel("QUICK FILTERS (TAP TO CYCLE INCLUDE / EXCLUDE)")
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(
            Triple("STARTED", "Started", settings.filterStarted),
            Triple("COMPLETED", "Completed", settings.filterCompleted),
            Triple("UNREAD", "Unread Left", settings.filterUnread),
            Triple("RATED", "Rated", settings.filterRated),
            Triple("FAVORITE", "Favorites", settings.filterFavorite)
        ).forEach { (key, label, state) ->
            TriStateChip(
                label = label,
                state = state,
                onClick = { onToggleTriStateFilter(key, state.next()) }
            )
        }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

    SheetSectionLabel("TRACKING STATUS")
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TrackingStatus.filterChips.forEach { st ->
            LibChoiceChip(
                label = st.labelFor(subFilters.activeMediaTabType),
                selected = selectedStatus == st,
                onClick = { onSelectStatus(st) }
            )
        }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SheetSectionLabel("CUSTOM CATEGORIES")
        Text(
            text = "Manage \u2192",
            color = AccentGold,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable {
                    onOpenManageCategories()
                }
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
    if (categories.isEmpty()) {
        Text(
            text = "No custom categories created yet. Tap Manage \u2192 to create one.",
            fontSize = 12.sp,
            color = TextMuted
        )
    } else {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            categories.forEach { cat ->
                val catState = when {
                    cat.id in settings.filterIncludeCategoryIds -> TriStateFilter.INCLUDE
                    cat.id in settings.filterExcludeCategoryIds -> TriStateFilter.EXCLUDE
                    else -> TriStateFilter.OFF
                }
                TriStateChip(
                    label = cat.name,
                    state = catState,
                    onClick = {
                        val inc = settings.filterIncludeCategoryIds.toMutableSet()
                        val exc = settings.filterExcludeCategoryIds.toMutableSet()
                        when (catState) {
                            TriStateFilter.OFF -> {
                                exc.remove(cat.id)
                                inc.add(cat.id)
                            }
                            TriStateFilter.INCLUDE -> {
                                inc.remove(cat.id)
                                exc.add(cat.id)
                            }
                            TriStateFilter.EXCLUDE -> {
                                inc.remove(cat.id)
                                exc.remove(cat.id)
                            }
                        }
                        onSetCategoryFilterSets(inc, exc)
                    }
                )
            }
        }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SheetSectionLabel("MEDIA VERTICALS (EMPTY = ALL)")
        Text(
            text = "Hide / Reorder \u2192",
            color = AccentGold,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable {
                    onOpenManageCategories()
                }
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        visibleMediaTypes
            .filter { it != MediaType.ALL }
            .forEach { mt ->
                val sel = mt.name in settings.filterMediaTypes
                LibChoiceChip(
                    label = mt.displayName,
                    selected = sel,
                    onClick = {
                        val next = settings.filterMediaTypes.toMutableSet()
                        if (sel) next.remove(mt.name) else next.add(mt.name)
                        onSetFilterMediaTypes(next)
                    }
                )
            }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

    SheetSectionLabel("CONNECTED TRACKERS (EMPTY = ALL)")
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(
            "ANILIST" to "AniList",
            "MAL" to "MAL",
            "TMDB" to "TMDb",
            "TRAKT" to "Trakt",
            "SIMKL" to "Simkl",
            "STEAM" to "Steam",
            "VNDB" to "VNDB",
            "HARDCOVER" to "Hardcover",
            "LOCAL" to "Local Only"
        ).forEach { (key, label) ->
            val sel = key in settings.filterTrackers
            LibChoiceChip(
                label = label,
                selected = sel,
                onClick = {
                    val next = settings.filterTrackers.toMutableSet()
                    if (sel) next.remove(key) else next.add(key)
                    onSetFilterTrackers(next)
                }
            )
        }
    }
}

@Composable
internal fun SheetSectionLabel(text: String) {
    Text(
        text = text,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        color = TextSecondary,
        letterSpacing = 0.9.sp
    )
}

@Composable
internal fun LibChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) AccentGold else TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TriStateChip(
    label: String,
    state: TriStateFilter,
    onClick: () -> Unit
) {
    val bg = when (state) {
        TriStateFilter.INCLUDE -> AccentGold.copy(alpha = 0.16f)
        TriStateFilter.EXCLUDE -> Color(0xFFF87171).copy(alpha = 0.16f)
        TriStateFilter.OFF -> Color.White.copy(alpha = 0.04f)
    }
    val fg = when (state) {
        TriStateFilter.INCLUDE -> AccentGold
        TriStateFilter.EXCLUDE -> Color(0xFFF87171)
        TriStateFilter.OFF -> TextSecondary
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (state == TriStateFilter.INCLUDE) {
            Icon(Icons.Default.Check, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
        } else if (state == TriStateFilter.EXCLUDE) {
            Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (state != TriStateFilter.OFF) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun LibSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(text = title, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, color = TextSecondary, fontSize = 11.5.sp)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategorySubFiltersBlock(
    activeCat: MediaType,
    subFilters: LibraryCategorySubFilters
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        when (activeCat) {
            MediaType.MANGA -> {
                SheetSectionLabel("MANGA SUBTYPE")
                val mangaAllKeys = listOf("MANGA", "MANHWA", "MANHUA")
                val activeMangaSet = remember(subFilters.mangaSubtype) {
                    if (subFilters.mangaSubtype == "ALL") emptySet()
                    else subFilters.mangaSubtype.split(",")
                        .map { it.trim().uppercase() }
                        .filter { it.isNotEmpty() && it != "ALL" }
                        .toSet()
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("ALL" to "All", "MANGA" to "Manga", "MANHWA" to "Manhwa", "MANHUA" to "Manhua").forEach { (k, lbl) ->
                        val isSelected = if (k == "ALL") activeMangaSet.isEmpty() else k in activeMangaSet
                        LibChoiceChip(
                            label = lbl,
                            selected = isSelected,
                            onClick = {
                                if (k == "ALL") {
                                    subFilters.onMangaSubtype("ALL")
                                } else {
                                    val next = if (k in activeMangaSet) activeMangaSet - k else activeMangaSet + k
                                    subFilters.onMangaSubtype(
                                        if (next.isEmpty() || next.containsAll(mangaAllKeys)) "ALL"
                                        else next.sorted().joinToString(",")
                                    )
                                }
                            }
                        )
                    }
                }
            }
            MediaType.NOVEL -> {
                if (!subFilters.isNovelTabSplit) {
                    SheetSectionLabel("NOVEL SUBTYPE")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("ALL" to "All", "LIGHT_NOVEL" to "Light Novel", "WEB_NOVEL" to "Web Novel").forEach { (k, lbl) ->
                            LibChoiceChip(label = lbl, selected = subFilters.novelSubtype == k, onClick = { subFilters.onNovelSubtype(k) })
                        }
                    }
                }
            }
            MediaType.VISUAL_NOVEL -> {
                SheetSectionLabel("VISUAL NOVEL \u00B7 ORIGIN")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("ALL" to "All", "JP" to "Japanese", "EN" to "English / OELVN", "CNKR" to "CN / KR").forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.vnOrigin == k, onClick = { subFilters.onVnOrigin(k) })
                    }
                }
                SheetSectionLabel("VISUAL NOVEL \u00B7 LENGTH")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("ALL" to "Any Length", "SHORT" to "Short (<10h)", "MEDIUM" to "Medium", "LONG" to "Long", "VLONG" to "Very Long (50h+)").forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.vnLength == k, onClick = { subFilters.onVnLength(k) })
                    }
                }
            }
            MediaType.GAME -> {
                SheetSectionLabel("GAMES \u00B7 PLATFORM")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All",
                        "PC" to "PC",
                        "PS" to "PlayStation",
                        "SWI" to "Switch",
                        "XBOX" to "Xbox",
                        "DECK" to "Steam Deck",
                        "MOBILE" to "Mobile",
                        "RETRO" to "Retro"
                    ).forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.gamePlatform == k, onClick = { subFilters.onGamePlatform(k) })
                    }
                }
                SheetSectionLabel("GAMES \u00B7 COMPLETION TIER")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All Tiers",
                        "MAIN" to "Main / Main+",
                        "COMP" to "100% / Plat",
                        "BEATEN" to "Completed",
                        "BACKLOG" to "Backlog"
                    ).forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.gameCompletion == k, onClick = { subFilters.onGameCompletion(k) })
                    }
                }
            }
            MediaType.BOOK -> {
                SheetSectionLabel("BOOKS \u00B7 FORMAT")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All Formats",
                        "PAPERBACK" to "Paperback",
                        "HARDCOVER" to "Hardcover",
                        "EBOOK" to "Ebook",
                        "AUDIOBOOK" to "Audiobook"
                    ).forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.bookFormat == k, onClick = { subFilters.onBookFormat(k) })
                    }
                }
                SheetSectionLabel("BOOKS \u00B7 CATEGORY")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All",
                        "FICTION" to "Fiction",
                        "NONFICTION" to "Non-Fiction",
                        "FANTASY" to "Fantasy",
                        "SCIFI" to "Sci-Fi",
                        "MYSTERY" to "Mystery",
                        "CLASSIC" to "Classics"
                    ).forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.bookCategory == k, onClick = { subFilters.onBookCategory(k) })
                    }
                }
            }
            MediaType.COMIC -> {
                SheetSectionLabel("COMICS \u00B7 PUBLISHER")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All Publishers",
                        "MARVEL" to "Marvel",
                        "DC" to "DC",
                        "IMAGE" to "Image",
                        "DARKHORSE" to "Dark Horse",
                        "INDIE" to "Indie / Other"
                    ).forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.comicPublisher == k, onClick = { subFilters.onComicPublisher(k) })
                    }
                }
                SheetSectionLabel("COMICS \u00B7 FORMAT")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All Formats",
                        "SINGLE_ISSUE" to "Issues",
                        "TPB" to "TPB",
                        "OMNIBUS" to "Omnibus",
                        "GRAPHIC_NOVEL" to "Graphic Novel"
                    ).forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.comicFormat == k, onClick = { subFilters.onComicFormat(k) })
                    }
                }
            }
            MediaType.FANFICTION -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SheetSectionLabel("FANFICTION \u00B7 SITES (MULTI-SELECT)")
                    Text(
                        text = "+ Import URL",
                        color = AccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = subFilters.onOpenFanficImport)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LibChoiceChip(
                        label = "All Sites",
                        selected = subFilters.fanficSites.isEmpty(),
                        onClick = subFilters.onClearFanficSites
                    )
                    listOf(
                        "AO3" to "AO3",
                        "WATTPAD" to "Wattpad",
                        "FFN" to "FF.net",
                        "SB" to "SpaceBattles",
                        "SV" to "SV",
                        "QQ" to "QQ"
                    ).forEach { (k, lbl) ->
                        LibChoiceChip(
                            label = lbl,
                            selected = k in subFilters.fanficSites,
                            onClick = { subFilters.onToggleFanficSite(k) }
                        )
                    }
                }
                SheetSectionLabel("RATING & WORK STATUS")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("ALL" to "Any Rating", "G" to "G", "T" to "T", "M" to "M", "E" to "E").forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.fanficRating == k, onClick = { subFilters.onFanficRating(k) })
                    }
                    listOf("ALL" to "Any Status", "COMPLETE" to "Complete", "ONGOING" to "Ongoing", "HIATUS" to "Hiatus").forEach { (k, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.fanficStatus == k, onClick = { subFilters.onFanficStatus(k) })
                    }
                    LibChoiceChip(
                        label = "Crossovers",
                        selected = subFilters.fanficCrossoverOnly,
                        onClick = subFilters.onFanficCrossoverToggle
                    )
                }
                SheetSectionLabel("MIN WORDS")
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0 to "Any", 10_000 to "10k+", 50_000 to "50k+", 100_000 to "100k+").forEach { (w, lbl) ->
                        LibChoiceChip(label = lbl, selected = subFilters.fanficMinWords == w, onClick = { subFilters.onFanficMinWords(w) })
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BasicTextField(
                        value = subFilters.fanficTagFilter,
                        onValueChange = subFilters.onFanficTagFilter,
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(AccentGold),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (subFilters.fanficTagFilter.isEmpty()) {
                                Text("Filter by fandom, ship, character, or tag...", color = TextMuted, fontSize = 12.5.sp)
                            }
                            inner()
                        }
                    )
                    if (subFilters.fanficTagFilter.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear tag",
                            tint = TextMuted,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { subFilters.onFanficTagFilter("") }
                        )
                    }
                }
            }
            else -> Unit
        }
    }
}

@Composable
internal fun FilterScopeSelectorRow(
    activeTabTitle: String,
    applyToAll: Boolean,
    onSelectApplyToAll: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            false to "This Tab ($activeTabTitle)",
            true to "All Categories"
        ).forEach { (isAll, label) ->
            val selected = applyToAll == isAll
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) AccentGold else Color.Transparent)
                    .clickable { onSelectApplyToAll(isAll) }
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) OnAccentColor else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
