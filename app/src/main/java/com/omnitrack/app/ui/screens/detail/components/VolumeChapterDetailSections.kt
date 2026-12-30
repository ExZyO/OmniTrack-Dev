package com.omnitrack.app.ui.screens.detail.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.R
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

internal fun formatVolumeDate(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return try {
        val parsed = LocalDate.parse(raw.trim().take(10))
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).format(parsed)
    } catch (_: Exception) {
        raw.trim().take(10)
    }
}

@Composable
internal fun VolumeSheetTopNavStrip(
    seasonLabel: String,
    badgeLabel: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = seasonLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text = badgeLabel, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = onPrev, enabled = canPrev, modifier = Modifier.size(34.dp)) {
                Icon(imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous", tint = if (canPrev) Color.White else Color.White.copy(alpha = 0.28f))
            }
            IconButton(onClick = onNext, enabled = canNext, modifier = Modifier.size(34.dp)) {
                Icon(imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next", tint = if (canNext) Color.White else Color.White.copy(alpha = 0.28f))
            }
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                Icon(imageVector = Icons.Default.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VolumeSheetHeadlineRow(
    ep: MediaEpisode,
    fallbackCoverUrl: String?,
    customLabelDraft: String,
    ranobeBook: EnrichmentRepository.RanobeDbBookDetail?,
    personalRating: Float?,
    isMangaMode: Boolean,
    isLightNovelVolumeMode: Boolean
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
        val coverRaw = ep.stillUrl?.takeIf { it.isNotBlank() } ?: fallbackCoverUrl
        val coverModel = remember(coverRaw) {
            val trimmed = coverRaw?.trim()?.takeIf { it.isNotBlank() }
            when {
                trimmed == null -> null
                trimmed.startsWith("/") -> File(trimmed)
                else -> trimmed
            }
        }
        val thumbWidth = when { isLightNovelVolumeMode -> 92.dp; isMangaMode -> 86.dp; else -> 124.dp }
        val thumbHeight = when { isLightNovelVolumeMode -> 134.dp; isMangaMode -> 118.dp; else -> 76.dp }
        Box(
            modifier = Modifier.width(thumbWidth).height(thumbHeight).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            if (coverModel != null) {
                AsyncImage(model = coverModel, contentDescription = ep.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text(
                    text = if (isLightNovelVolumeMode) "Vol.${ep.episodeNumber}" else if (isMangaMode) "Ch.${ep.episodeNumber}" else "E${ep.episodeNumber}",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val headline = customLabelDraft.takeIf { it.isNotBlank() } ?: ep.title
            Text(text = headline, fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (customLabelDraft.isNotBlank() && customLabelDraft != ep.title) {
                Text(text = ep.title, fontSize = 12.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ranobeBook?.titleOrig?.takeIf { it.isNotBlank() && it != headline }?.let { orig ->
                Text(text = orig, fontSize = 11.5.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val dateInfoParts = buildList {
                val jpDate = formatVolumeDate(ranobeBook?.jpReleaseDate ?: ep.airDate)
                val enDate = formatVolumeDate(ranobeBook?.enReleaseDate)
                if (enDate != null && jpDate != null && enDate != jpDate) {
                    add("JP $jpDate")
                    add("EN $enDate")
                } else if (jpDate != null) add(jpDate)
                val pages = ranobeBook?.printPages ?: ranobeBook?.digitalPages
                if (pages != null && pages > 0) add("$pages pp.")
                if (ep.runtimeMinutes != null && ep.runtimeMinutes > 0) add("${ep.runtimeMinutes}m")
            }
            if (dateInfoParts.isNotEmpty()) {
                Text(text = dateInfoParts.joinToString("  •  "), fontSize = 11.5.sp, color = Color.White, lineHeight = 15.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val commScore = ranobeBook?.ratingScore ?: ep.voteAverage
                if (commScore != null && commScore > 0f) {
                    val countSuffix = ranobeBook?.ratingCount?.takeIf { it > 0 }?.let { " ($it)" } ?: ""
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.30f)).padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (!isMangaMode && ep.ratingSource.equals("IMDb", ignoreCase = true)) {
                            Image(painter = painterResource(R.drawable.rating_imdb), contentDescription = "IMDb", modifier = Modifier.size(width = 20.dp, height = 10.dp), contentScale = ContentScale.Fit)
                        } else {
                            Icon(imageVector = Icons.Default.Star, contentDescription = ep.ratingSource ?: "Rating", tint = AccentGold, modifier = Modifier.size(12.dp))
                        }
                        Text(text = "${String.format(Locale.US, "%.1f", commScore)}$countSuffix", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF5C518))
                    }
                }
                if (personalRating != null) {
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(AccentJade.copy(alpha = 0.22f)).padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Star, contentDescription = null, tint = AccentJade, modifier = Modifier.size(12.dp))
                        Text(text = "You: ${String.format(Locale.US, "%.1f", personalRating)}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AccentJade)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VolumeSheetQuickActionsAndSynopsis(
    ep: MediaEpisode,
    isMangaMode: Boolean,
    isLightNovelVolumeMode: Boolean,
    isWatched: Boolean,
    isBookmarkedState: Boolean,
    isSeasonWatched: Boolean,
    watchedAtMs: Long?,
    ranobeBook: EnrichmentRepository.RanobeDbBookDetail?,
    isFetchingBook: Boolean,
    matchedVolEpub: LocalEpubFileEntity?,
    showEpubRow: Boolean,
    onToggleWatched: () -> Unit,
    onToggleBookmark: () -> Unit,
    onMarkPreviousWatched: () -> Unit,
    onToggleSeasonWatched: () -> Unit,
    onOpenLocalEpub: ((LocalEpubFileEntity) -> Unit)?,
    onLinkLocalEpubToVolume: ((Int) -> Unit)?
) {
    val context = LocalContext.current
    FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val readVerb = if (isMangaMode) "Read" else "Watched"
        SheetActionPill(icon = Icons.Default.Check, label = if (isWatched) readVerb else "Mark $readVerb", isActive = isWatched, activeColor = AccentJade, onClick = onToggleWatched)
        SheetActionPill(icon = Icons.Default.Bookmark, label = if (isBookmarkedState) "Starred" else "Star", isActive = isBookmarkedState, activeColor = AccentGold, onClick = onToggleBookmark)
        if (ep.episodeNumber > 1 || ep.seasonNumber > 1) {
            SheetActionPill(icon = Icons.Default.Check, label = "$readVerb Up To Here", isActive = false, activeColor = AccentArctic, onClick = onMarkPreviousWatched)
        }
        SheetActionPill(icon = Icons.Default.Check, label = if (isSeasonWatched) "Unmark All" else "All $readVerb", isActive = isSeasonWatched, activeColor = AccentArctic, onClick = onToggleSeasonWatched)
    }

    watchedAtMs?.let { ts ->
        val dateStr = remember(ts) { SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(ts)) }
        Text(text = "${if (isMangaMode) "Read" else "Watched"} on $dateStr", fontSize = 11.5.sp, color = Color.White, fontWeight = FontWeight.Medium)
    }

    val synopsisText = ranobeBook?.synopsis ?: ep.overview?.takeIf { it.isNotBlank() }
    if (isFetchingBook || !synopsisText.isNullOrBlank() || ranobeBook != null) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = if (isLightNovelVolumeMode) "Volume Synopsis & Details" else "Synopsis", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                if (isFetchingBook) CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = AccentArctic)
            }
            if (!synopsisText.isNullOrBlank()) {
                var expanded by remember(ep.episodeNumber) { mutableStateOf(false) }
                Text(
                    text = synopsisText,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = Color.White,
                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { expanded = !expanded }
                )
            }
            if (ranobeBook != null) {
                val editionDetails = buildList {
                    if (ranobeBook.publishers.isNotEmpty()) add("Publisher: ${ranobeBook.publishers.joinToString(", ")}")
                    ranobeBook.staff.firstOrNull { it.role == "Illustrator" }?.name?.takeIf { it.isNotBlank() }?.let { add("Art: $it") }
                    ranobeBook.staff.firstOrNull { it.role == "Translator" }?.name?.takeIf { it.isNotBlank() }?.let { add("Translator: $it") }
                    ranobeBook.isbn13?.takeIf { it.isNotBlank() }?.let { add("ISBN: $it") }
                }
                if (editionDetails.isNotEmpty()) {
                    Text(text = editionDetails.joinToString("  •  "), fontSize = 11.5.sp, lineHeight = 16.sp, color = Color.White)
                }
                if (ranobeBook.links.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ranobeBook.links.forEach { link ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.30f))
                                    .clickable {
                                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) } catch (_: Exception) {}
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(text = link.label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = AccentArctic)
                                Icon(imageVector = Icons.Default.OpenInNew, contentDescription = null, tint = AccentArctic, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEpubRow) {
        val unitLabel = if (isLightNovelVolumeMode) "Vol." else "Ch."
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Local EPUB", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                Text(text = matchedVolEpub?.fileName ?: "No EPUB linked to $unitLabel ${ep.episodeNumber}", fontSize = 12.sp, color = Color.White.copy(alpha = 0.80f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (matchedVolEpub != null && onOpenLocalEpub != null) {
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(AccentGold).clickable { onOpenLocalEpub(matchedVolEpub) }.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) { Text("Open", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AmoledBlack) }
                }
                if (onLinkLocalEpubToVolume != null) {
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.12f)).clickable { onLinkLocalEpubToVolume(ep.episodeNumber) }.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) { Text(text = if (matchedVolEpub != null) "Change" else "Link EPUB", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun SheetActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isActive: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (isActive) activeColor.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.30f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = if (isActive) activeColor else Color.White, modifier = Modifier.size(14.dp))
        Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (isActive) activeColor else Color.White)
    }
}
