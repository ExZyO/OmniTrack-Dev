package com.omnitrack.app.ui.screens.home.views

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.theme.AccentGold
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class ReleaseCalendarUiState(
    initialDate: LocalDate = LocalDate.now(ZoneId.systemDefault())
) {
    var onlyLibraryOverride by mutableStateOf<Boolean?>(null)
    var selectedTypeFilter by mutableStateOf("ALL")
    var selectedDate by mutableStateOf(initialDate)
    var isMonthView by mutableStateOf(false)
    var blurSpoilers by mutableStateOf(false)
    var displayedMonth by mutableStateOf(YearMonth.from(initialDate))
    val listState = LazyListState()
    val categoryScrollState = ScrollState(initial = 0)
    val dayStripScrollState = ScrollState(initial = 0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReleaseCalendarScreen(
    releases: List<CalendarReleaseItem>,
    excludedLibraryIds: Set<Long>,
    hideDroppedAndOnHold: Boolean = false,
    onToggleHideDroppedAndOnHold: (Boolean) -> Unit = {},
    isLoading: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenLocalMedia: (Long) -> Unit,
    onPreviewRelease: (CalendarReleaseItem) -> Unit,
    onAddRelease: (CalendarReleaseItem) -> Unit,
    onLoadMonthWindow: () -> Unit = {},
    calendarUiState: ReleaseCalendarUiState = remember { ReleaseCalendarUiState() }
) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val windowDays = remember(today) { (0..13).map { today.plusDays(it.toLong()) } }

    val activeLibraryReleases = remember(releases, excludedLibraryIds, hideDroppedAndOnHold) {
        releases.filter {
            it.localMediaId != null && (!hideDroppedAndOnHold || it.localMediaId !in excludedLibraryIds)
        }
    }
    val hasLibraryMatches = activeLibraryReleases.isNotEmpty()
    val onlyLibrary = calendarUiState.onlyLibraryOverride ?: hasLibraryMatches
    val selectedTypeFilter = calendarUiState.selectedTypeFilter
    val selectedDate = calendarUiState.selectedDate
    val isMonthView = calendarUiState.isMonthView
    val blurSpoilers = calendarUiState.blurSpoilers
    var showFilterSheet by remember { mutableStateOf(false) }
    val displayedMonth = calendarUiState.displayedMonth

    LaunchedEffect(isMonthView) {
        if (isMonthView) {
            onLoadMonthWindow()
        }
    }

    val modeBaseReleases = remember(releases, activeLibraryReleases, onlyLibrary) {
        if (onlyLibrary) activeLibraryReleases else releases
    }

    val scopeFilteredReleases = remember(modeBaseReleases, selectedTypeFilter) {
        modeBaseReleases.filter { item ->
            selectedTypeFilter == "ALL" || item.mediaType.name == selectedTypeFilter
        }
    }

    val datesWithEvents = remember(scopeFilteredReleases, zone) {
        scopeFilteredReleases.map { item ->
            Instant.ofEpochSecond(item.airingAtEpochSec).atZone(zone).toLocalDate()
        }.toSet()
    }

    val dayReleases = remember(scopeFilteredReleases, selectedDate, zone) {
        scopeFilteredReleases
            .filter { Instant.ofEpochSecond(it.airingAtEpochSec).atZone(zone).toLocalDate() == selectedDate }
            .sortedBy { it.airingAtEpochSec }
    }

    val timeFormatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary
                )
            }
            Text(
                text = "Release Calendar",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val hasActiveFilters = hideDroppedAndOnHold || blurSpoilers
            IconButton(onClick = { showFilterSheet = true }) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Calendar Filters",
                        tint = if (hasActiveFilters) AccentGold else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    if (hasActiveFilters) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(AccentGold)
                        )
                    }
                }
            }
            IconButton(onClick = onRefresh) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = AccentGold,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh Schedule",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Borderless Underline Mode Bar: My Library / All (left)  |  Agenda / Month (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                CompactUnderlineTab(
                    label = "My Library",
                    selected = onlyLibrary,
                    onClick = { calendarUiState.onlyLibraryOverride = true }
                )
                CompactUnderlineTab(
                    label = "All",
                    selected = !onlyLibrary,
                    onClick = { calendarUiState.onlyLibraryOverride = false }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CompactUnderlineTab(
                    label = "Agenda",
                    selected = !isMonthView,
                    onClick = { calendarUiState.isMonthView = false }
                )
                CompactUnderlineTab(
                    label = "Month",
                    selected = isMonthView,
                    onClick = { calendarUiState.isMonthView = true }
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

        // Category Underline Tabs
        val categoryTabs = remember(modeBaseReleases, selectedTypeFilter) {
            val presentTypes = listOf(
                MediaType.ANIME,
                MediaType.SHOW,
                MediaType.MANGA,
                MediaType.NOVEL,
                MediaType.MOVIE,
                MediaType.COMIC,
                MediaType.BOOK,
                MediaType.GAME,
                MediaType.VISUAL_NOVEL
            )
            val out = mutableListOf("ALL" to "All")
            presentTypes.forEach { t ->
                val count = modeBaseReleases.count { it.mediaType == t }
                if (count > 0 || selectedTypeFilter == t.name) {
                    out.add(t.name to t.displayName)
                }
            }
            out
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(calendarUiState.categoryScrollState)
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            categoryTabs.forEach { (key, label) ->
                CompactUnderlineTab(
                    label = label,
                    selected = selectedTypeFilter == key,
                    onClick = { calendarUiState.selectedTypeFilter = key }
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

        if (showFilterSheet) {
            ModalBottomSheet(
                modifier = Modifier.safeSheetInsets(),
                onDismissRequest = { showFilterSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = AmoledBlack,
                dragHandle = null
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Calendar Options",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "${dayReleases.size} ${if (dayReleases.size == 1) "release" else "releases"}",
                            fontSize = 12.sp,
                            color = TextMuted
                        )
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hide Dropped & On Hold",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary
                        )
                        Switch(
                            checked = hideDroppedAndOnHold,
                            onCheckedChange = onToggleHideDroppedAndOnHold,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AmoledBlack,
                                checkedTrackColor = AccentGold
                            )
                        )
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Blur Unwatched Spoilers",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary
                        )
                        Switch(
                            checked = blurSpoilers,
                            onCheckedChange = { calendarUiState.blurSpoilers = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AmoledBlack,
                                checkedTrackColor = AccentGold
                            )
                        )
                    }
                }
            }
        }

        if (!isMonthView) {
            // Frameless 14-Day Date Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(calendarUiState.dayStripScrollState)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                windowDays.forEach { day ->
                    val isSelected = day == selectedDate
                    val isToday = day == today
                    val hasEvent = day in datesWithEvents
                    Column(
                        modifier = Modifier
                            .width(46.dp)
                            .clickable { calendarUiState.selectedDate = day }
                            .padding(top = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = if (isToday) "TODAY" else day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US).uppercase(),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                isSelected -> AccentGold
                                isToday -> TextPrimary
                                else -> TextMuted
                            }
                        )
                        Text(
                            text = day.dayOfMonth.toString(),
                            fontSize = 14.sp,
                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) TextPrimary else TextSecondary
                        )
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(if (hasEvent) AccentGold else Color.Transparent)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (isSelected) AccentGold else Color.Transparent)
                        )
                    }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
        } else {
            // Frameless 7-column Month Grid
            val firstOfMonth = displayedMonth.atDay(1)
            val leadingBlanks = (firstOfMonth.dayOfWeek.value - 1).coerceIn(0, 6)
            val daysInMonth = displayedMonth.lengthOfMonth()
            val cells = remember(displayedMonth) {
                buildList<LocalDate?> {
                    repeat(leadingBlanks) { add(null) }
                    for (d in 1..daysInMonth) add(displayedMonth.atDay(d))
                    while (size % 7 != 0) add(null)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { calendarUiState.displayedMonth = displayedMonth.minusMonths(1) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous month", tint = TextPrimary)
                    }
                    Text(
                        text = "${displayedMonth.month.getDisplayName(TextStyle.FULL, Locale.US)} ${displayedMonth.year}",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(
                        onClick = { calendarUiState.displayedMonth = displayedMonth.plusMonths(1) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next month", tint = TextPrimary)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN").forEach { dow ->
                        Text(
                            text = dow,
                            color = TextMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                cells.chunked(7).forEach { week ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        week.forEach { day ->
                            if (day == null) {
                                Spacer(modifier = Modifier.weight(1f).height(34.dp))
                            } else {
                                val isSelected = day == selectedDate
                                val isToday = day == today
                                val hasEvent = day in datesWithEvents
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .clickable { calendarUiState.selectedDate = day },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = day.dayOfMonth.toString(),
                                        fontSize = 12.5.sp,
                                        fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            isSelected -> AccentGold
                                            isToday -> TextPrimary
                                            else -> TextSecondary
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(if (hasEvent) AccentGold else Color.Transparent)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
        }

        // Release List for Selected Day
        if (isLoading && releases.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp)
            }
        } else if (dayReleases.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (onlyLibrary) "No tracked releases on this day" else "No releases scheduled for this day",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                if (onlyLibrary && releases.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Switch to All to see upcoming releases across every category.",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                state = calendarUiState.listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(dayReleases, key = { idx, it -> "${it.id}_$idx" }) { index, item ->
                    val localId = item.localMediaId
                    val localTime = remember(item.airingAtEpochSec) {
                        Instant.ofEpochSecond(item.airingAtEpochSec).atZone(zone).format(timeFormatter)
                    }
                    val countdown = remember(item.airingAtEpochSec) {
                        formatCountdown(item.airingAtEpochSec)
                    }
                    val unitShort = remember(item) {
                        when {
                            item.mediaType == MediaType.SHOW && item.seasonNumber != null && item.episodeNumber != null ->
                                "S%02dE%02d".format(item.seasonNumber, item.episodeNumber)
                            item.mediaType == MediaType.COMIC && item.episodeNumber != null ->
                                "#${item.episodeNumber}"
                            item.mediaType == MediaType.MANGA && !item.chapterLabel.isNullOrBlank() ->
                                "Ch. ${item.chapterLabel}"
                            !item.chapterLabel.isNullOrBlank() ->
                                item.chapterLabel
                            item.episodeNumber != null ->
                                "Ep ${item.episodeNumber}"
                            else -> item.mediaType.displayName
                        }
                    }
                    val milestoneLabel = remember(item) {
                        when {
                            item.episodeNumber == 1 && (item.seasonNumber ?: 0) > 1 -> "New Season"
                            item.episodeNumber == 1 && (item.mediaType == MediaType.ANIME || item.mediaType == MediaType.SHOW) -> "Premiere"
                            item.chapterLabel?.contains("Volume", ignoreCase = true) == true -> "New Volume"
                            else -> null
                        }
                    }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (localId != null) onOpenLocalMedia(localId) else onPreviewRelease(item)
                                }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            var useFallbackCover by remember(item.id, item.coverUrl, item.fallbackCoverUrl) { mutableStateOf(false) }
                            var coverFailed by remember(item.id, item.coverUrl, item.fallbackCoverUrl) { mutableStateOf(false) }
                            val activeCoverUrl = remember(item.coverUrl, item.fallbackCoverUrl, useFallbackCover) {
                                val primary = item.coverUrl.trim()
                                val secondary = item.fallbackCoverUrl?.trim().orEmpty()
                                when {
                                    !useFallbackCover && primary.isNotBlank() -> primary
                                    secondary.isNotBlank() -> secondary
                                    else -> ""
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .width(104.dp)
                                    .height(60.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DarkSurfaceCard),
                                contentAlignment = Alignment.Center
                            ) {
                                if (activeCoverUrl.isNotBlank() && !coverFailed) {
                                    val thumbModel = remember(activeCoverUrl) {
                                        ArtworkModelResolver.toCoilModel(activeCoverUrl, preferGridThumbnail = true)
                                    }
                                    val thumbRequest = com.omnitrack.app.ui.components.rememberBoundedArtworkRequest(
                                        model = thumbModel,
                                        widthPx = 312,
                                        heightPx = 180,
                                        scale = coil3.size.Scale.FILL,
                                        crossfade = false
                                    )
                                    AsyncImage(
                                        model = thumbRequest ?: thumbModel,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(if (blurSpoilers) Modifier.blur(12.dp) else Modifier),
                                        onError = {
                                            if (!useFallbackCover && !item.fallbackCoverUrl.isNullOrBlank()) {
                                                useFallbackCover = true
                                            } else {
                                                coverFailed = true
                                            }
                                        }
                                    )
                                } else {
                                    Icon(
                                        imageVector = when (item.mediaType) {
                                            MediaType.MOVIE -> Icons.Default.Movie
                                            MediaType.SHOW -> Icons.Default.Tv
                                            MediaType.GAME -> Icons.Default.SportsEsports
                                            MediaType.BOOK, MediaType.COMIC -> Icons.Default.MenuBook
                                            MediaType.MANGA, MediaType.NOVEL, MediaType.FANFICTION -> Icons.Default.AutoStories
                                            else -> Icons.Default.PlayCircleOutline
                                        },
                                        contentDescription = null,
                                        tint = TextMuted.copy(alpha = 0.6f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.Black.copy(alpha = 0.72f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = unitShort,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary,
                                        maxLines = 1
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildAnnotatedString {
                                        if (milestoneLabel != null) {
                                            withStyle(SpanStyle(color = AccentGold, fontWeight = FontWeight.SemiBold)) {
                                                append(milestoneLabel)
                                            }
                                            append(" \u00B7 ")
                                        }
                                        append(item.mediaType.displayName)
                                        if (item.formatLabel.isNotBlank() && !item.formatLabel.equals(item.mediaType.displayName, ignoreCase = true)) {
                                            append(" \u00B7 ")
                                            append(item.formatLabel)
                                        }
                                    },
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (item.isDateOnly) countdown else "$localTime \u00B7 $countdown",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextMuted
                                )
                            }

                            if (localId != null) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "In Library",
                                    tint = AccentJade,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .clickable { onAddRelease(item) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add to Library",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        if (index < dayReleases.lastIndex) {
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.08f),
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(horizontal = 18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactUnderlineTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .clickable(onClick = onClick)
            .padding(top = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) TextPrimary else TextMuted,
            maxLines = 1,
            softWrap = false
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

private fun formatCountdown(airingAtEpochSec: Long): String {
    val diffSec = airingAtEpochSec - (System.currentTimeMillis() / 1000L)
    if (diffSec <= 0L) return "Aired"
    val mins = diffSec / 60L
    val days = mins / (60L * 24L)
    val hours = (mins % (60L * 24L)) / 60L
    val remMins = mins % 60L
    return when {
        days > 0L -> "In ${days}d ${hours}h"
        hours > 0L -> "In ${hours}h ${remMins}m"
        else -> "In ${remMins}m"
    }
}
