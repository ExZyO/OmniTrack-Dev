package com.omnitrack.app.ui.screens.home.views

import com.omnitrack.app.ui.components.safeSheetInsets
import androidx.compose.runtime.mutableFloatStateOf

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.GroupViewSettings
import com.omnitrack.app.data.preferences.LibraryDisplayMode
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt

/**
 * 3-Tab Options Sheet (Filter, Sort, Display) tailored for an opened Library Group.
 * Mirrors Library Settings styling and adds Set as Global Default + Reset to Default controls.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupOptionsSheet(
    groupName: String,
    settings: GroupViewSettings,
    hasCustomOverride: Boolean,
    availableMediaTypes: List<MediaType>,
    onUpdateSettings: ((GroupViewSettings) -> GroupViewSettings) -> Unit,
    onSelectSort: (String, Boolean) -> Unit,
    onResetFilters: () -> Unit,
    onSetAsGlobalDefault: () -> Unit,
    onResetToDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableIntStateOf(0) }
    val scrollStates = remember { List(3) { ScrollState(0) } }

    ModalBottomSheet(

        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        contentColor = TextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
                .background(AmoledBlack)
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Group Options",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = if (hasCustomOverride) "$groupName (Custom view)" else "$groupName (Using global default)",
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("Filter", "Sort", "Display").forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable { activeTab = idx },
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
                    .verticalScroll(scrollStates[activeTab])
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (activeTab) {
                    0 -> {
                        GroupSheetLabel("QUICK FILTERS (TAP TO CYCLE INCLUDE / EXCLUDE)")
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("STARTED", "Started", TriStateFilter.fromName(settings.filterStarted)),
                                Triple("COMPLETED", "Completed", TriStateFilter.fromName(settings.filterCompleted)),
                                Triple("UNREAD", "Unread Left", TriStateFilter.fromName(settings.filterUnread)),
                                Triple("RATED", "Rated", TriStateFilter.fromName(settings.filterRated)),
                                Triple("FAVORITE", "Favorites", TriStateFilter.fromName(settings.filterFavorite))
                            ).forEach { (key, label, state) ->
                                GroupTriStateChip(
                                    label = label,
                                    state = state,
                                    onClick = {
                                        val nextName = state.next().name
                                        onUpdateSettings { cur ->
                                            when (key) {
                                                "STARTED" -> cur.copy(filterStarted = nextName)
                                                "COMPLETED" -> cur.copy(filterCompleted = nextName)
                                                "UNREAD" -> cur.copy(filterUnread = nextName)
                                                "RATED" -> cur.copy(filterRated = nextName)
                                                else -> cur.copy(filterFavorite = nextName)
                                            }
                                        }
                                    }
                                )
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                        GroupSheetLabel("TRACKING STATUS")
                        val currentStatus = runCatching { TrackingStatus.valueOf(settings.selectedStatus) }
                            .getOrDefault(TrackingStatus.ALL)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TrackingStatus.filterChips.forEach { st ->
                                GroupChoiceChip(
                                    label = st.labelFor(null),
                                    selected = currentStatus == st,
                                    onClick = { onUpdateSettings { it.copy(selectedStatus = st.name) } }
                                )
                            }
                        }

                        if (availableMediaTypes.isNotEmpty()) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                            GroupSheetLabel("MEDIA VERTICALS (EMPTY = ALL)")
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                availableMediaTypes.filter { it != MediaType.ALL }.forEach { mt ->
                                    val sel = mt.name in settings.filterMediaTypes
                                    GroupChoiceChip(
                                        label = mt.displayName,
                                        selected = sel,
                                        onClick = {
                                            onUpdateSettings { cur ->
                                                val next = cur.filterMediaTypes.toMutableSet()
                                                if (sel) next.remove(mt.name) else next.add(mt.name)
                                                cur.copy(filterMediaTypes = next)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                        GroupSheetLabel("CONNECTED TRACKERS (EMPTY = ALL)")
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
                                GroupChoiceChip(
                                    label = label,
                                    selected = sel,
                                    onClick = {
                                        onUpdateSettings { cur ->
                                            val next = cur.filterTrackers.toMutableSet()
                                            if (sel) next.remove(key) else next.add(key)
                                            cur.copy(filterTrackers = next)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    1 -> {
                        GroupSheetLabel("SORT GROUP BY (TAP AGAIN TO FLIP ORDER)")
                        val sortEntries = listOf("CUSTOM_ORDER" to "Custom Order") +
                            LibrarySortOption.entries.map { it.name to it.displayName }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            sortEntries.forEachIndexed { idx, (key, label) ->
                                val active = settings.sortOption == key
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (active) {
                                                onSelectSort(key, !settings.sortAscending)
                                            } else {
                                                val defaultAsc = key == "CUSTOM_ORDER" || key == LibrarySortOption.ALPHA.name
                                                onSelectSort(key, defaultAsc)
                                            }
                                        }
                                        .padding(vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) AccentGold else TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                    )
                                    if (active) {
                                        if (key == LibrarySortOption.RANDOM.name) {
                                            Icon(
                                                imageVector = Icons.Default.Shuffle,
                                                contentDescription = "Reshuffle",
                                                tint = AccentGold,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (settings.sortAscending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                                contentDescription = if (settings.sortAscending) "Ascending" else "Descending",
                                                tint = AccentGold,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                                if (idx < sortEntries.lastIndex) {
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                                }
                            }
                        }
                    }

                    2 -> {
                        val effectiveMode = settings.resolvedDisplayMode()
                        GroupSheetLabel("LAYOUT MODE")
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LibraryDisplayMode.entries.forEach { mode ->
                                GroupChoiceChip(
                                    label = mode.displayName,
                                    selected = effectiveMode == mode,
                                    onClick = { onUpdateSettings { it.copy(displayMode = mode.name) } }
                                )
                            }
                        }

                        if (effectiveMode != LibraryDisplayMode.LIST) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                            GroupSheetLabel("ITEMS PER ROW")
                            var draftPortrait by remember(settings.portraitColumns) {
                                mutableFloatStateOf(settings.portraitColumns.toFloat())
                            }
                            Text(
                                text = "Portrait Columns: ${draftPortrait.roundToInt().coerceIn(2, 6)}",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Slider(
                                value = draftPortrait,
                                onValueChange = { draftPortrait = it },
                                onValueChangeFinished = {
                                    val col = draftPortrait.roundToInt().coerceIn(2, 6)
                                    onUpdateSettings { it.copy(portraitColumns = col) }
                                },
                                valueRange = 2f..6f,
                                steps = 3,
                                colors = SliderDefaults.colors(
                                    thumbColor = AccentGold,
                                    activeTrackColor = AccentGold,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                )
                            )
                            var draftLandscape by remember(settings.landscapeColumns) {
                                mutableFloatStateOf(settings.landscapeColumns.toFloat())
                            }
                            Text(
                                text = "Landscape Columns: ${draftLandscape.roundToInt().coerceIn(4, 8)}",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Slider(
                                value = draftLandscape,
                                onValueChange = { draftLandscape = it },
                                onValueChangeFinished = {
                                    val col = draftLandscape.roundToInt().coerceIn(4, 8)
                                    onUpdateSettings { it.copy(landscapeColumns = col) }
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

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                        GroupSheetLabel("OVERLAY BADGES")
                        GroupSwitchRow(
                            title = "Media Type Tag",
                            subtitle = "Show Anime, Manga, Novel, VN, Book, or Fanfic badge",
                            checked = settings.showTypeBadge
                        ) { enabled -> onUpdateSettings { it.copy(showTypeBadge = enabled) } }
                        GroupSwitchRow(
                            title = "Score Badge",
                            subtitle = "Show your rating or community score",
                            checked = settings.showScoreBadge
                        ) { enabled -> onUpdateSettings { it.copy(showScoreBadge = enabled) } }
                        GroupSwitchRow(
                            title = "Remaining Count Badge",
                            subtitle = "Show +N left count badge on covers",
                            checked = settings.showRemainingBadge
                        ) { enabled -> onUpdateSettings { it.copy(showRemainingBadge = enabled) } }
                        GroupSwitchRow(
                            title = "Quick +1 Button",
                            subtitle = "Show quick progress button on group entries",
                            checked = settings.showQuickContinue
                        ) { enabled -> onUpdateSettings { it.copy(showQuickContinue = enabled) } }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                        GroupSheetLabel("DEFAULT PRESET")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onResetToDefault,
                                enabled = hasCustomOverride,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (hasCustomOverride) GlassBorder else Color.White.copy(alpha = 0.08f)
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Text(
                                    text = "Reset to Default",
                                    color = if (hasCustomOverride) TextPrimary else TextMuted,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Button(
                                onClick = onSetAsGlobalDefault,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentGold,
                                    contentColor = AmoledBlack
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Text(
                                    text = "Set as Default",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupSheetLabel(text: String) {
    Text(
        text = text,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        color = TextSecondary,
        letterSpacing = 0.9.sp
    )
}

@Composable
private fun GroupChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) AccentGold else TextPrimary
        )
    }
}

@Composable
private fun GroupTriStateChip(
    label: String,
    state: TriStateFilter,
    onClick: () -> Unit
) {
    val bg = when (state) {
        TriStateFilter.OFF -> Color.White.copy(alpha = 0.04f)
        TriStateFilter.INCLUDE -> AccentGold.copy(alpha = 0.16f)
        TriStateFilter.EXCLUDE -> Color(0xFFEF4444).copy(alpha = 0.16f)
    }
    val fg = when (state) {
        TriStateFilter.OFF -> TextPrimary
        TriStateFilter.INCLUDE -> AccentGold
        TriStateFilter.EXCLUDE -> Color(0xFFFCA5A5)
    }
    val border = when (state) {
        TriStateFilter.OFF -> GlassBorder
        TriStateFilter.INCLUDE -> AccentGold.copy(alpha = 0.55f)
        TriStateFilter.EXCLUDE -> Color(0xFFEF4444).copy(alpha = 0.55f)
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(0.8.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (state == TriStateFilter.INCLUDE) {
            Icon(Icons.Default.Check, null, tint = fg, modifier = Modifier.size(13.dp))
        } else if (state == TriStateFilter.EXCLUDE) {
            Icon(Icons.Default.Close, null, tint = fg, modifier = Modifier.size(13.dp))
        }
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (state != TriStateFilter.OFF) FontWeight.Bold else FontWeight.Medium,
            color = fg
        )
    }
}

@Composable
private fun GroupSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextSecondary, fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccentColor,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}
