package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

internal val HANGUL_REGEX = Regex("[\\uAC00-\\uD7AF\\u1100-\\u11FF]")
internal val KANA_REGEX = Regex("[\\u3040-\\u309F\\u30A0-\\u30FF]")
internal val CJK_REGEX = Regex("[\\u4E00-\\u9FFF]")

internal fun inferMangaSubtype(originCountry: String?, nativeTitle: String?): String {
    return when (originCountry?.trim()?.uppercase()) {
        "KR" -> "MANHWA"
        "CN", "TW", "HK" -> "MANHUA"
        "JP" -> "MANGA"
        else -> {
            val nat = nativeTitle.orEmpty()
            when {
                HANGUL_REGEX.containsMatchIn(nat) -> "MANHWA"
                KANA_REGEX.containsMatchIn(nat) -> "MANGA"
                CJK_REGEX.containsMatchIn(nat) -> "MANHUA"
                else -> "MANGA"
            }
        }
    }
}

internal fun inferNovelSubtype(
    platform: String?,
    originCountry: String?,
    anilistId: Long?,
    malId: Long?,
    totalProgress: Double?,
    title: String,
    fanficSourceSite: String? = null
): String {
    if (!fanficSourceSite.isNullOrBlank()) return "WEB_NOVEL"

    val normPlatform = platform?.trim()?.uppercase()
    if (normPlatform == "LIGHT_NOVEL" || normPlatform == "LIGHT NOVEL" || normPlatform == "LN") {
        return "LIGHT_NOVEL"
    }
    if (
        normPlatform == "WEB_NOVEL" ||
        normPlatform == "WEB NOVEL" ||
        normPlatform == "WN" ||
        normPlatform in setOf("WATTPAD", "AO3", "FFN", "SB", "SV", "QQ", "ROYALROAD", "ROYAL ROAD", "SYOSETU", "KAKUYOMU", "SCRIBBLEHUB", "WEBNOVEL", "NOVELUPDATES") ||
        (normPlatform != null && ("WATTPAD" in normPlatform || "WEB NOVEL" in normPlatform))
    ) {
        return "WEB_NOVEL"
    }

    val lowerTitle = title.lowercase()
    if ("(light novel)" in lowerTitle || "[light novel]" in lowerTitle || "(ln)" in lowerTitle) {
        return "LIGHT_NOVEL"
    }
    if ("(web novel)" in lowerTitle || "[web novel]" in lowerTitle || "(wn)" in lowerTitle) {
        return "WEB_NOVEL"
    }

    val upperOrigin = originCountry?.trim()?.uppercase()
    val hasJpPrintSignal = (anilistId != null || malId != null) && (upperOrigin == null || upperOrigin == "JP")
    return if (hasJpPrintSignal && (totalProgress == null || totalProgress <= 80.0)) {
        "LIGHT_NOVEL"
    } else {
        "WEB_NOVEL"
    }
}

@Composable
internal fun BookUnderlineFilterBar(
    selectedFormat: String,
    selectedCategory: String?,
    onFormatSelected: (String) -> Unit,
    onCategorySelected: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        UnderlineFilterGroup(
            options = listOf(
                "ALL" to "All Formats",
                "PRINT" to "Print",
                "EBOOK" to "E-book",
                "AUDIO" to "Audiobook"
            ),
            selectedKey = selectedFormat,
            onSelected = onFormatSelected
        )
        if (selectedCategory != null && onCategorySelected != null) {
            UnderlineFilterGroup(
                options = listOf(
                    "ALL" to "All Books",
                    "FICTION" to "Fiction",
                    "NON_FICTION" to "Non-Fiction",
                    "CLASSICS_POETRY" to "Classics & Poetry",
                    "PLAYS" to "Plays"
                ),
                selectedKey = selectedCategory,
                onSelected = onCategorySelected
            )
        }
    }
}

@Composable
internal fun GameUnderlineFilterBar(
    selectedPlatform: String,
    selectedCompletion: String?,
    onPlatformSelected: (String) -> Unit,
    onCompletionSelected: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        UnderlineFilterGroup(
            options = listOf(
                "ALL" to "All",
                "PC" to "PC",
                "PS" to "PlayStation",
                "SWI" to "Switch",
                "XBOX" to "Xbox",
                "DECK" to "Steam Deck",
                "MOBILE" to "Mobile",
                "RETRO" to "Retro"
            ),
            selectedKey = selectedPlatform,
            onSelected = onPlatformSelected
        )
        if (selectedCompletion != null && onCompletionSelected != null) {
            UnderlineFilterGroup(
                options = listOf(
                    "ALL" to "All Tiers",
                    "MAIN" to "Main / Main+",
                    "COMP" to "100% / Plat",
                    "BEATEN" to "Completed",
                    "BACKLOG" to "Backlog"
                ),
                selectedKey = selectedCompletion,
                onSelected = onCompletionSelected
            )
        }
    }
}

@Composable
internal fun VnUnderlineFilterBar(
    selectedOrigin: String,
    selectedLength: String,
    onOriginSelected: (String) -> Unit,
    onLengthSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        UnderlineFilterGroup(
            options = listOf("ALL" to "All", "JP" to "Japanese", "EN" to "English / OELVN", "CNKR" to "CN / KR"),
            selectedKey = selectedOrigin,
            onSelected = onOriginSelected
        )
        UnderlineFilterGroup(
            options = listOf("ALL" to "Any Length", "SHORT" to "Short (<10h)", "MEDIUM" to "Medium", "LONG" to "Long", "VLONG" to "Very Long (50h+)"),
            selectedKey = selectedLength,
            onSelected = onLengthSelected
        )
    }
}

@Composable
internal fun ComicUnderlineFilterBar(
    selectedPublisher: String,
    selectedFormat: String?,
    onPublisherSelected: (String) -> Unit,
    onFormatSelected: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        UnderlineFilterGroup(
            options = listOf(
                "ALL" to "All Publishers",
                "MARVEL" to "Marvel",
                "DC" to "DC",
                "IMAGE" to "Image",
                "DARK_HORSE" to "Dark Horse",
                "IDW" to "IDW",
                "INDIE" to "Indie"
            ),
            selectedKey = selectedPublisher,
            onSelected = onPublisherSelected
        )
        if (selectedFormat != null && onFormatSelected != null) {
            UnderlineFilterGroup(
                options = listOf(
                    "ALL" to "All Formats",
                    "ISSUES" to "Single Issues",
                    "TPB" to "TPB / HC",
                    "OMNIBUS" to "Omnibus",
                    "DIGITAL" to "Digital"
                ),
                selectedKey = selectedFormat,
                onSelected = onFormatSelected
            )
        }
    }
}

@Composable
internal fun FanficUnderlineFilterBar(
    selectedSite: String,
    selectedRating: String,
    selectedStatus: String,
    minWords: Int,
    crossoverOnly: Boolean,
    tagFilter: String,
    onSiteSelected: (String) -> Unit,
    onRatingSelected: (String) -> Unit,
    onStatusSelected: (String) -> Unit,
    onMinWordsSelected: (Int) -> Unit,
    onCrossoverToggle: () -> Unit,
    onTagFilterChanged: (String) -> Unit,
    onOpenImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        UnderlineFilterGroup(
            options = listOf(
                "ALL" to "All Sites",
                "AO3" to "AO3",
                "FFN" to "FF.net",
                "SB" to "SpaceBattles",
                "SV" to "SV",
                "QQ" to "QQ"
            ),
            selectedKey = selectedSite,
            onSelected = onSiteSelected
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(AccentGold.copy(alpha = 0.18f))
                    .border(0.7.dp, AccentGold.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenImport)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("+ Import URL", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentGold)
            }
            listOf("ALL" to "Any Rating", "G" to "G", "T" to "T", "M" to "M", "E" to "E", "NR" to "NR").forEach { (k, lbl) ->
                val sel = selectedRating == k
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (sel) AccentGold.copy(alpha = 0.22f) else DarkSurfaceElevated)
                        .clickable { onRatingSelected(k) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                }
            }
            listOf("ALL" to "Any Status", "ONGOING" to "Ongoing", "COMPLETE" to "Complete", "HIATUS" to "Hiatus").forEach { (k, lbl) ->
                val sel = selectedStatus == k
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (sel) AccentGold.copy(alpha = 0.22f) else DarkSurfaceElevated)
                        .clickable { onStatusSelected(k) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                }
            }
            listOf(0 to "Any Length", 10_000 to "10k+", 50_000 to "50k+", 100_000 to "100k+").forEach { (w, lbl) ->
                val sel = minWords == w
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (sel) AccentGold.copy(alpha = 0.22f) else DarkSurfaceElevated)
                        .clickable { onMinWordsSelected(w) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (crossoverOnly) AccentGold.copy(alpha = 0.22f) else DarkSurfaceElevated)
                    .clickable(onClick = onCrossoverToggle)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text("Crossovers", fontSize = 11.sp, fontWeight = if (crossoverOnly) FontWeight.Bold else FontWeight.Medium, color = if (crossoverOnly) AccentGold else TextSecondary)
            }
            Row(
                modifier = Modifier
                    .width(145.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(DarkSurfaceElevated)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.foundation.text.BasicTextField(
                    value = tagFilter,
                    onValueChange = onTagFilterChanged,
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 11.sp),
                    cursorBrush = SolidColor(AccentGold),
                    decorationBox = { inner ->
                        if (tagFilter.isBlank()) {
                            Text("Fandom / ship / tag...", color = TextMuted, fontSize = 11.sp)
                        }
                        inner()
                    },
                    modifier = Modifier.weight(1f)
                )
                if (tagFilter.isNotBlank()) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear",
                        tint = TextMuted,
                        modifier = Modifier
                            .size(12.dp)
                            .clickable { onTagFilterChanged("") }
                    )
                }
            }
        }
    }
}

@Composable
internal fun UnderlineFilterGroup(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelected: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (key, label) ->
            val isSelected = selectedKey == key
            Column(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .clickable { onSelected(key) }
                    .padding(top = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) TextPrimary else TextSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(if (isSelected) AccentGold else androidx.compose.ui.graphics.Color.Transparent)
                )
            }
        }
    }
}

internal fun primaryCommunityRating(item: com.omnitrack.app.data.db.dto.MediaCardSummary): Float =
    when (item.mediaType) {
        MediaType.MOVIE, MediaType.SHOW ->
            item.imdbScore ?: item.communityScore ?: item.traktScore?.let { it / 10f } ?: item.audienceScore?.let { it / 10f } ?: 0f
        else ->
            item.communityScore ?: item.imdbScore ?: 0f
    }

@Composable
internal fun IsolatedLibrarySearchBar(
    externalQuery: String,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit
) {
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(text = externalQuery, selection = TextRange(externalQuery.length)))
    }
    LaunchedEffect(externalQuery) {
        if (externalQuery != fieldValue.text) {
            fieldValue = TextFieldValue(text = externalQuery, selection = TextRange(externalQuery.length))
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(16.dp)
        )
        BasicTextField(
            value = fieldValue,
            onValueChange = { next ->
                val textChanged = next.text != fieldValue.text
                fieldValue = next
                if (textChanged) {
                    onQueryChange(next.text)
                }
            },
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
            singleLine = true,
            textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
            cursorBrush = SolidColor(AccentGold),
            decorationBox = { innerTextField ->
                if (fieldValue.text.isEmpty()) {
                    Text("Filter library titles, native names, creators...", color = TextMuted, fontSize = 13.5.sp)
                }
                innerTextField()
            }
        )
        if (fieldValue.text.isNotEmpty()) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Clear search",
                tint = TextMuted,
                modifier = Modifier
                    .size(16.dp)
                    .clickable {
                        fieldValue = TextFieldValue("")
                        onQueryChange("")
                    }
            )
        }
    }
}

internal fun calendarSourceLabel(type: MediaType): String = when (type) {
    MediaType.COMIC -> "Metron"
    MediaType.SHOW -> "TVMaze"
    MediaType.MOVIE -> "TMDb"
    MediaType.MANGA -> "MangaDex"
    MediaType.NOVEL -> "AniList"
    MediaType.BOOK -> "Goodreads"
    MediaType.GAME -> "Steam"
    MediaType.VISUAL_NOVEL -> "VNDB"
    MediaType.FANFICTION -> "AO3"
    else -> "AniList"
}
