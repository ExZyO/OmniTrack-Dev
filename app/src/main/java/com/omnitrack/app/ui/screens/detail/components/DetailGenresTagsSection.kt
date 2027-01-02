package com.omnitrack.app.ui.screens.detail.components

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Label
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.AnimeTagItem
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.ComicFormat
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.data.model.formatBookDuration
import com.omnitrack.app.data.model.formatProtonDbLabel
import com.omnitrack.app.data.model.formatSteamDeckLabel
import com.omnitrack.app.data.model.formatVndbVoicedLabel
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale


/**
 * Clickable Genres & Tags Section:
 * Allows user to tap any genre or anime tag to filter and search other titles.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailGenresTagsSection(
    item: MediaItemEntity,
    genres: List<String> = emptyList(),
    tags: List<AnimeTagItem> = emptyList(),
    vnSpoilerLevel: VnSpoilerLevel = VnSpoilerLevel.MINOR,
    vnNsfwFilterMode: VnNsfwFilterMode = VnNsfwFilterMode.BLUR_TAP,
    gameDetailMeta: GameDetailMeta? = null,
    bookDetailMeta: BookDetailMeta? = null,
    onGenreOrTagClick: ((name: String, isTag: Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val effectiveGenres = genres.ifEmpty {
        item.categoryNames.split(",", "/").map { it.trim() }.filter { it.isNotBlank() }
    }
    val isVnCategorized = item.mediaType == MediaType.VISUAL_NOVEL && tags.any { !it.category.isNullOrBlank() }

    if (isVnCategorized) {
        val filteredByNsfw = remember(tags, vnNsfwFilterMode) {
            if (vnNsfwFilterMode == VnNsfwFilterMode.SAFE_HIDE) {
                tags.filterNot { it.category.equals("ero", ignoreCase = true) }
            } else {
                tags
            }
        }
        if (effectiveGenres.isEmpty() && filteredByNsfw.isEmpty()) return

        var selectedCategory by remember { mutableStateOf("ALL") }
        var revealAllSpoilers by remember { mutableStateOf(false) }
        var revealedTagIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
        var showAllTags by remember { mutableStateOf(false) }

        val hasEroCategory = remember(filteredByNsfw) {
            filteredByNsfw.any { it.category.equals("ero", ignoreCase = true) }
        }
        val categories = remember(hasEroCategory) {
            buildList {
                add("ALL" to "All")
                add("cont" to "Content")
                add("tech" to "Technical")
                if (hasEroCategory) add("ero" to "Ero")
            }
        }
        val categoryTags = remember(filteredByNsfw, selectedCategory) {
            if (selectedCategory == "ALL") filteredByNsfw
            else filteredByNsfw.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }
        val hasHiddenSpoilers = remember(categoryTags, vnSpoilerLevel) {
            categoryTags.any { it.spoilerLevel > vnSpoilerLevel.level }
        }
        val visibleVnTags = if (showAllTags) categoryTags else categoryTags.take(18)

        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Genres & Tags",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                if (hasHiddenSpoilers) {
                    Text(
                        text = if (revealAllSpoilers) "Hide Spoilers" else "Reveal Spoilers",
                        color = Color.White.copy(alpha = 0.70f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable { revealAllSpoilers = !revealAllSpoilers }
                            .padding(vertical = 2.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                categories.forEach { (key, label) ->
                    val selected = selectedCategory == key
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable {
                                selectedCategory = key
                                showAllTags = false
                            },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.White else TextSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (selected) Color.White else Color.Transparent)
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (selectedCategory == "ALL") {
                    effectiveGenres.forEach { genre ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.09f))
                                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                                .clickable { onGenreOrTagClick?.invoke(genre, false) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = genre,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                visibleVnTags.forEach { tagItem ->
                    val isSpoilerMasked = tagItem.spoilerLevel > vnSpoilerLevel.level &&
                        !revealAllSpoilers &&
                        tagItem.id !in revealedTagIds
                    val scoreSuffix = tagItem.rating?.let { " ${String.format(Locale.US, "%.1f", it)}" }
                        ?: tagItem.rank?.let { " $it%" }
                        ?: ""

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.09f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                            .clickable {
                                if (isSpoilerMasked) {
                                    revealedTagIds = revealedTagIds + tagItem.id
                                } else {
                                    onGenreOrTagClick?.invoke(tagItem.name, true)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "${tagItem.name}$scoreSuffix",
                            color = if (isSpoilerMasked) Color.White.copy(alpha = 0.68f) else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = if (isSpoilerMasked) Modifier.blur(6.dp) else Modifier
                        )
                    }
                }
            }

            if (categoryTags.size > 18) {
                Text(
                    text = if (showAllTags) "Show less" else "+${categoryTags.size - 18} more",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { showAllTags = !showAllTags }
                        .padding(vertical = 2.dp)
                )
            }
        }
        return
    }

    if (item.mediaType == MediaType.GAME) {
        val combinedGameTags = remember(tags, effectiveGenres, gameDetailMeta) {
            buildList {
                addAll(tags)
                effectiveGenres.forEachIndexed { idx, g ->
                    if (none { it.name.equals(g, ignoreCase = true) }) {
                        add(AnimeTagItem(id = 10_000L + idx, name = g, category = "genre"))
                    }
                }
                gameDetailMeta?.gameModes.orEmpty().forEachIndexed { idx, m ->
                    if (none { it.name.equals(m, ignoreCase = true) }) {
                        add(AnimeTagItem(id = 20_000L + idx, name = m, category = "mode"))
                    }
                }
                gameDetailMeta?.perspectives.orEmpty().forEachIndexed { idx, p ->
                    if (none { it.name.equals(p, ignoreCase = true) }) {
                        add(AnimeTagItem(id = 30_000L + idx, name = p, category = "mode"))
                    }
                }
            }.distinctBy { it.name.lowercase() }
        }
        if (combinedGameTags.isEmpty()) return

        var selectedCategory by remember { mutableStateOf("ALL") }
        var showAllTags by remember { mutableStateOf(false) }

        val categories = remember(combinedGameTags) {
            buildList {
                add("ALL" to "All")
                if (combinedGameTags.any { it.category.equals("genre", ignoreCase = true) }) add("genre" to "Genres")
                if (combinedGameTags.any { it.category.equals("theme", ignoreCase = true) }) add("theme" to "Themes")
                if (combinedGameTags.any { it.category.equals("mode", ignoreCase = true) }) add("mode" to "Modes")
            }
        }
        val filteredGameTags = remember(combinedGameTags, selectedCategory) {
            if (selectedCategory == "ALL") combinedGameTags
            else combinedGameTags.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }
        val visibleGameTags = if (showAllTags) filteredGameTags else filteredGameTags.take(18)

        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Genres & Tags",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )

            if (categories.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    categories.forEach { (key, label) ->
                        val selected = selectedCategory == key
                        Column(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .clickable {
                                    selectedCategory = key
                                    showAllTags = false
                                },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.50f),
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(if (selected) Color.White else Color.Transparent)
                            )
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                visibleGameTags.forEach { tagItem ->
                    val isGenre = tagItem.category.equals("genre", ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.09f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                            .clickable { onGenreOrTagClick?.invoke(tagItem.name, !isGenre) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = tagItem.name,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (isGenre) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            if (filteredGameTags.size > 18) {
                Text(
                    text = if (showAllTags) "Show less" else "+${filteredGameTags.size - 18} more",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { showAllTags = !showAllTags }
                        .padding(vertical = 2.dp)
                )
            }
        }
        return
    }

    if (item.mediaType == MediaType.BOOK) {
        val combinedBookTags = remember(tags, effectiveGenres, bookDetailMeta) {
            buildList {
                addAll(tags)
                effectiveGenres.forEachIndexed { idx, g ->
                    if (none { it.name.equals(g, ignoreCase = true) }) {
                        add(AnimeTagItem(id = 40_000L + idx, name = g, category = "genre"))
                    }
                }
                bookDetailMeta?.moods.orEmpty().forEachIndexed { idx, m ->
                    if (none { it.name.equals(m, ignoreCase = true) }) {
                        add(AnimeTagItem(id = 50_000L + idx, name = m, category = "mood"))
                    }
                }
                bookDetailMeta?.awards.orEmpty().forEachIndexed { idx, a ->
                    if (none { it.name.equals(a, ignoreCase = true) }) {
                        add(AnimeTagItem(id = 60_000L + idx, name = a, category = "award"))
                    }
                }
            }.distinctBy { it.name.lowercase() }
        }
        if (combinedBookTags.isEmpty()) return

        var selectedCategory by remember { mutableStateOf("ALL") }
        var showAllTags by remember { mutableStateOf(false) }

        val categories = remember(combinedBookTags) {
            buildList {
                add("ALL" to "All")
                if (combinedBookTags.any { it.category.equals("genre", ignoreCase = true) }) add("genre" to "Genres")
                if (combinedBookTags.any { it.category.equals("mood", ignoreCase = true) }) add("mood" to "Moods")
                if (combinedBookTags.any { it.category.equals("award", ignoreCase = true) }) add("award" to "Awards")
            }
        }
        val filteredBookTags = remember(combinedBookTags, selectedCategory) {
            if (selectedCategory == "ALL") combinedBookTags
            else combinedBookTags.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }
        val visibleBookTags = if (showAllTags) filteredBookTags else filteredBookTags.take(18)

        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Genres, Moods & Awards",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )

            if (categories.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    categories.forEach { (key, label) ->
                        val selected = selectedCategory == key
                        Column(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .clickable {
                                    selectedCategory = key
                                    showAllTags = false
                                },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else TextSecondary,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(if (selected) Color.White else Color.Transparent)
                            )
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                visibleBookTags.forEach { tagItem ->
                    val isGenre = tagItem.category.equals("genre", ignoreCase = true)
                    val isAward = tagItem.category.equals("award", ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (isAward) AccentGold.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.09f)
                            )
                            .border(
                                1.dp,
                                if (isAward) AccentGold.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.16f),
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { onGenreOrTagClick?.invoke(tagItem.name, !isGenre) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = tagItem.name,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (isGenre || isAward) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            if (filteredBookTags.size > 18) {
                Text(
                    text = if (showAllTags) "Show less" else "+${filteredBookTags.size - 18} more",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { showAllTags = !showAllTags }
                        .padding(vertical = 2.dp)
                )
            }
        }
        return
    }

    if (effectiveGenres.isEmpty() && tags.isEmpty()) return

    var showAllTags by remember { mutableStateOf(false) }
    val visibleTags = if (showAllTags) tags else tags.take(12)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Genres & Tags",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Genres (Neutral Warm Charcoal + White Text)
            effectiveGenres.forEach { genre ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.09f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                        .clickable {
                            onGenreOrTagClick?.invoke(genre, false)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = genre,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Tags (Neutral Surface with rank %)
            visibleTags.forEach { tagItem ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.09f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                        .clickable {
                            onGenreOrTagClick?.invoke(tagItem.name, true)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Label,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = if (tagItem.rank != null) "${tagItem.name} ${tagItem.rank}%" else tagItem.name,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (tags.size > 12) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .clickable { showAllTags = !showAllTags }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (showAllTags) "Show Less" else "+${tags.size - 12} More",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
