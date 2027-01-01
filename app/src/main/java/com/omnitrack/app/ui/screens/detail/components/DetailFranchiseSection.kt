package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
fun DetailFranchiseSection(
    relations: List<AnimeRelationItem>,
    modifier: Modifier = Modifier,
    onRelationClick: (AnimeRelationItem) -> Unit
) {
    if (relations.isEmpty()) return

    val hasBookSeriesOrAdaptation = remember(relations) {
        relations.any { it.mediaType == MediaType.BOOK || it.relationType.equals("ADAPTATION", ignoreCase = true) }
    }

    if (hasBookSeriesOrAdaptation) {
        val seriesBooks = remember(relations) {
            relations.filter {
                !it.relationType.equals("ADAPTATION", ignoreCase = true) &&
                    it.mediaType == MediaType.BOOK
            }
        }
        val adaptations = remember(relations) {
            relations.filter {
                it.relationType.equals("ADAPTATION", ignoreCase = true) ||
                    it.mediaType != MediaType.BOOK
            }
        }

        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (seriesBooks.isNotEmpty()) {
                RelationRailGroup(
                    headerTitle = "Series & Companion Books",
                    items = seriesBooks,
                    onRelationClick = onRelationClick
                )
            }
            if (adaptations.isNotEmpty()) {
                RelationRailGroup(
                    headerTitle = "Screen Adaptations",
                    items = adaptations,
                    onRelationClick = onRelationClick
                )
            }
        }
        return
    }

    RelationRailGroup(
        headerTitle = "Franchise & Adaptations",
        items = relations,
        onRelationClick = onRelationClick,
        modifier = modifier
    )
}

@Composable
private fun RelationRailGroup(
    headerTitle: String,
    items: List<AnimeRelationItem>,
    onRelationClick: (AnimeRelationItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = headerTitle,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            )
            Text(
                text = "${items.size} entries",
                color = TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(items, key = { index, item -> "${headerTitle}_${item.id}_${item.relationType}_$index" }) { _, item ->
                Column(
                    modifier = Modifier
                        .width(96.dp)
                        .clickable { onRelationClick(item) },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(96.dp)
                            .height(138.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSurfaceElevated)
                            .border(1.dp, GlassBorder, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        RelationCover(item = item, modifier = Modifier.matchParentSize())
                    }

                    Text(
                        text = item.title,
                        color = TextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        lineHeight = 14.sp,
                        overflow = TextOverflow.Ellipsis
                    )

                    val typeLabel = when {
                        item.relationType.equals("ADAPTATION", ignoreCase = true) -> {
                            if (item.format.equals("MOVIE", ignoreCase = true)) "Film" else "Series"
                        }
                        else -> when (item.relationType.uppercase()) {
                            "MANGA" -> "Manga"
                            "NOVEL" -> "Light Novel"
                            "SEQUEL" -> "Sequel"
                            "PREQUEL" -> "Prequel"
                            "SIDE_STORY" -> "Side Story"
                            "SPIN_OFF" -> "Spin-Off"
                            "ALTERNATIVE" -> "Alt Version"
                            else -> item.format.lowercase().replaceFirstChar { it.uppercase() }
                        }
                    }

                    val subText = if (item.year != null) "$typeLabel · ${item.year}" else typeLabel

                    Text(
                        text = subText,
                        color = TextSecondary,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Ordered cover candidates for a relation/adaptation card: grid-size cover,
 * original cover (in case a thumbnail transform 404s), then banner the same
 * way. Unusable values (blank, "NONE", dead local paths) are dropped so a
 * broken library overlay can never blank out a working remote cover.
 */
internal fun relationCoverCandidates(coverUrl: String?, bannerUrl: String?): List<Any> {
    val models = mutableListOf<Any>()
    for (raw in listOf(coverUrl, bannerUrl)) {
        val grid = ArtworkModelResolver.toCoilModel(raw, preferGridThumbnail = true)
        val original = ArtworkModelResolver.toCoilModel(raw)
        if (grid != null && models.none { it.toString() == grid.toString() }) models.add(grid)
        if (original != null && models.none { it.toString() == original.toString() }) models.add(original)
    }
    return models
}

@Composable
private fun RelationCover(item: AnimeRelationItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val candidates = remember(item.id, item.coverUrl, item.bannerUrl) {
        relationCoverCandidates(item.coverUrl, item.bannerUrl)
    }
    var candidateIndex by remember(item.id, item.coverUrl, item.bannerUrl) { mutableIntStateOf(0) }
    val model = candidates.getOrNull(candidateIndex)
    if (model != null) {
        val currentIdx = candidateIndex
        val request = remember(context, model) {
            ImageRequest.Builder(context)
                .data(model)
                .crossfade(true)
                .build()
        }
        // Keyed so Coil cleanly restarts when advancing to the next candidate
        // instead of holding a stale error state; the index guard stops a
        // duplicate error callback from skipping a candidate.
        key(model) {
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                // A failed load (404, hotlink block, dead CDN transform) advances
                // to the next candidate instead of a silent empty box forever.
                onError = { if (candidateIndex == currentIdx) candidateIndex = currentIdx + 1 },
                modifier = modifier
            )
        }
    } else {
        Text(
            text = item.title.take(1).uppercase(),
            color = TextSecondary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
