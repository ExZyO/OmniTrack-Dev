package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tv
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.crossfade
import coil3.size.Scale
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.toExternalCoverHealRequest
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.model.formatBookDuration
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.components.rememberBoundedArtworkRequest
import com.omnitrack.app.ui.components.resolveEditorialCoverBadge
import com.omnitrack.app.ui.components.shouldUseEditorialCoverFallback
import com.omnitrack.app.ui.components.NuvioRailPosterCard
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun formatUpNextSubLabel(release: CalendarReleaseItem): String = when {
    release.mediaType == MediaType.SHOW && release.seasonNumber != null && release.episodeNumber != null ->
        "S%02dE%02d".format(release.seasonNumber, release.episodeNumber)
    release.mediaType == MediaType.COMIC && release.episodeNumber != null ->
        "Issue #${release.episodeNumber}"
    release.mediaType == MediaType.MANGA && !release.chapterLabel.isNullOrBlank() ->
        "Ch. ${release.chapterLabel}"
    release.episodeNumber != null ->
        "Episode ${release.episodeNumber}"
    else -> release.formatLabel.ifBlank { release.mediaType.displayName }
}

internal fun calendarFallbackIcon(mediaType: MediaType) = when (mediaType) {
    MediaType.MOVIE -> Icons.Default.Movie
    MediaType.SHOW -> Icons.Default.Tv
    MediaType.GAME -> Icons.Default.SportsEsports
    MediaType.BOOK, MediaType.COMIC -> Icons.Default.MenuBook
    MediaType.MANGA, MediaType.NOVEL, MediaType.FANFICTION -> Icons.Default.AutoStories
    else -> Icons.Default.PlayCircleOutline
}

@Composable
internal fun UpNextCalendarCard(
    release: CalendarReleaseItem,
    onClick: () -> Unit
) {
    val zone = remember { ZoneId.systemDefault() }
    val dayTime = remember(release.airingAtEpochSec, release.isDateOnly) {
        val dt = Instant.ofEpochSecond(release.airingAtEpochSec).atZone(zone)
        val pattern = if (release.isDateOnly) "EEE, MMM d" else "EEE h:mm a"
        dt.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }
    val subLabel = remember(release) { formatUpNextSubLabel(release) }

    var useFallbackCover by remember(release.id, release.coverUrl, release.fallbackCoverUrl) { mutableStateOf(false) }
    var coverFailed by remember(release.id, release.coverUrl, release.fallbackCoverUrl) { mutableStateOf(false) }
    val activeCoverUrl = remember(release.coverUrl, release.fallbackCoverUrl, useFallbackCover) {
        val primary = release.coverUrl.trim()
        val secondary = release.fallbackCoverUrl?.trim().orEmpty()
        when {
            !useFallbackCover && primary.isNotBlank() -> primary
            secondary.isNotBlank() -> secondary
            else -> ""
        }
    }

    Row(
        modifier = Modifier
            .width(220.dp)
            .clickable(onClick = onClick)
            .drawBehind {
                drawLine(
                    color = Color.White.copy(alpha = 0.08f),
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 0.6.dp.toPx()
                )
            }
            .padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(46.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center
        ) {
            if (activeCoverUrl.isNotBlank() && !coverFailed) {
                val upNextModel = remember(activeCoverUrl) {
                    ArtworkModelResolver.toCoilModel(activeCoverUrl, preferGridThumbnail = true)
                }
                val upNextRequest = rememberBoundedArtworkRequest(
                    model = upNextModel,
                    widthPx = 160,
                    heightPx = 240,
                    scale = Scale.FILL,
                    crossfade = false
                )
                AsyncImage(
                    model = upNextRequest ?: upNextModel,
                    contentDescription = release.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onError = {
                        if (!useFallbackCover && !release.fallbackCoverUrl.isNullOrBlank()) {
                            useFallbackCover = true
                        } else {
                            coverFailed = true
                        }
                    }
                )
            } else {
                Icon(
                    imageVector = calendarFallbackIcon(release.mediaType),
                    contentDescription = null,
                    tint = TextMuted.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = release.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subLabel,
                fontSize = 11.5.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = dayTime,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold
            )
        }
    }
}

@Composable
internal fun UpNextCompactRow(
    release: CalendarReleaseItem,
    onClick: () -> Unit
) {
    val zone = remember { ZoneId.systemDefault() }
    val dayTime = remember(release.airingAtEpochSec, release.isDateOnly) {
        val dt = Instant.ofEpochSecond(release.airingAtEpochSec).atZone(zone)
        val pattern = if (release.isDateOnly) "EEE, MMM d" else "EEE h:mm a"
        dt.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }
    val subLabel = remember(release) { formatUpNextSubLabel(release) }

    var useFallbackCover by remember(release.id, release.coverUrl, release.fallbackCoverUrl) { mutableStateOf(false) }
    var coverFailed by remember(release.id, release.coverUrl, release.fallbackCoverUrl) { mutableStateOf(false) }
    val activeCoverUrl = remember(release.coverUrl, release.fallbackCoverUrl, useFallbackCover) {
        val primary = release.coverUrl.trim()
        val secondary = release.fallbackCoverUrl?.trim().orEmpty()
        when {
            !useFallbackCover && primary.isNotBlank() -> primary
            secondary.isNotBlank() -> secondary
            else -> ""
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(34.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(5.dp))
                .background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center
        ) {
            if (activeCoverUrl.isNotBlank() && !coverFailed) {
                val upNextModel = remember(activeCoverUrl) {
                    ArtworkModelResolver.toCoilModel(activeCoverUrl, preferGridThumbnail = true)
                }
                val upNextRequest = rememberBoundedArtworkRequest(
                    model = upNextModel,
                    widthPx = 160,
                    heightPx = 240,
                    scale = Scale.FILL,
                    crossfade = false
                )
                AsyncImage(
                    model = upNextRequest ?: upNextModel,
                    contentDescription = release.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onError = {
                        if (!useFallbackCover && !release.fallbackCoverUrl.isNullOrBlank()) {
                            useFallbackCover = true
                        } else {
                            coverFailed = true
                        }
                    }
                )
            } else {
                Icon(
                    imageVector = calendarFallbackIcon(release.mediaType),
                    contentDescription = null,
                    tint = TextMuted.copy(alpha = 0.6f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = release.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subLabel,
                fontSize = 11.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = dayTime,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = AccentGold
        )
    }
}

@Composable
internal fun HomeDiscoverSearchShelf(
    title: String,
    actionLabel: String,
    items: List<SearchResultItem>,
    allMedia: List<MediaCardSummary>,
    cardWidth: Dp,
    cardHeight: Dp,
    onActionClick: () -> Unit,
    onItemClick: (Long) -> Unit,
    onPreviewSearchItem: (SearchResultItem) -> Unit,
    onLoadMore: (() -> Unit)? = null,
    subtitle: String? = null
) {
    val rowState = rememberLazyListState()
    LaunchedEffect(rowState, items.size, onLoadMore) {
        if (onLoadMore == null || items.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }.collect { lastVisible ->
            if (lastVisible >= (items.lastIndex - 3).coerceAtLeast(0)) {
                onLoadMore()
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HomeShelfHeader(
            title = title,
            subtitle = subtitle,
            actionLabel = actionLabel,
            onActionClick = onActionClick
        )
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = items,
                key = { "hdisc_${title}_${it.mediaType}_${it.sourceProvider}_${it.anilistId ?: it.steamAppId ?: it.openLibraryId ?: it.comicVineId ?: it.metronId ?: it.vndbId ?: it.title}" }
            ) { item ->
                val libMatch = ArtworkModelResolver.findLibraryMatch(
                    library = allMedia,
                    mediaType = item.mediaType,
                    anilistId = item.anilistId,
                    malId = item.malId,
                    tmdbId = item.tmdbId,
                    imdbId = item.imdbId,
                    vndbId = item.vndbId,
                    steamAppId = item.steamAppId,
                    comicVineId = item.comicVineId,
                    metronId = item.metronId,
                    openLibraryId = item.openLibraryId,
                    fanficWorkId = item.fanficWorkId,
                    fanficSourceUrl = item.fanficSourceUrl,
                    title = item.title,
                    nativeTitle = item.nativeTitle
                )
                val hideUserPoster = com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current
                val hideTrackerPoster = com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current
                val libUserRating = if (!hideUserPoster) libMatch?.userRating?.takeIf { it > 0f } else null
                val trackerScore = if (!hideTrackerPoster) (libMatch?.communityScore ?: item.communityScore) else null
                NuvioRailPosterCard(
                    title = item.title,
                    coverUrl = libMatch?.let { ArtworkModelResolver.preferredCover(it) } ?: item.coverUrl,
                    fallbackCoverUrl = item.coverUrl,
                    healMediaId = libMatch?.id,
                    externalHealRequest = if (libMatch == null && item.mediaType != MediaType.FANFICTION) {
                        item.toExternalCoverHealRequest(item.coverUrl)
                    } else null,
                    subtitle = item.bookAuthor ?: item.comicPublisher ?: (item.mediaType.displayName + (item.releaseYear?.let { " \u00B7 $it" } ?: "")),
                    rating = libUserRating ?: trackerScore,
                    isUserRated = libUserRating != null,
                    onClick = {
                        if (libMatch != null) onItemClick(libMatch.id) else onPreviewSearchItem(item)
                    },
                    cardWidth = cardWidth,
                    cardHeight = cardHeight,
                    isFanfic = item.mediaType == MediaType.FANFICTION,
                    fanficAuthor = item.bookAuthor,
                    fanficFandom = item.fanficPrimaryFandom,
                    fanficSiteCode = item.fanficSourceSite,
                    fanficRating = item.fanficRating,
                    fanficWordCount = item.fanficWordCount,
                    fanficIsCrossover = item.fanficIsCrossover
                )
            }
        }
    }
}

@Composable
internal fun MediaSummaryRail(
    title: String,
    actionLabel: String,
    items: List<MediaCardSummary>,
    cardWidth: Dp = 114.dp,
    cardHeight: Dp = 170.dp,
    onActionClick: () -> Unit,
    onItemClick: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HomeShelfHeader(
            title = title,
            actionLabel = actionLabel,
            onActionClick = onActionClick
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = items,
                key = { "${title}_${it.id}" },
                contentType = { "media_summary_poster" }
            ) { summary ->
                val cover = remember(summary.customCoverPath, summary.artworkRole, summary.coverUrl) {
                    ArtworkModelResolver.preferredCover(summary)
                }
                val sub = remember(summary) { formatConciseProgress(summary).ifBlank { summary.mediaType.displayName } }
                val hideUserSummary = com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current
                val hideTrackerSummary = com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current
                val summaryUserRating = if (!hideUserSummary) summary.userRating?.takeIf { it > 0f } else null
                val summaryTrackerRating = if (!hideTrackerSummary) summary.communityScore else null
                NuvioRailPosterCard(
                    title = summary.title,
                    coverUrl = cover,
                    fallbackCoverUrl = summary.coverUrl,
                    healMediaId = summary.id,
                    subtitle = sub,
                    rating = summaryUserRating ?: summaryTrackerRating,
                    isUserRated = summaryUserRating != null,
                    onClick = {
                        com.omnitrack.app.ui.screens.detail.ActiveSiblingHolder.setSiblings(items.map { it.id })
                        onItemClick(summary.id)
                    },
                    cardWidth = cardWidth,
                    cardHeight = cardHeight,
                    isFanfic = summary.mediaType == MediaType.FANFICTION,
                    fanficAuthor = summary.bookAuthor,
                    fanficFandom = summary.fanficPrimaryFandom,
                    fanficSiteCode = summary.fanficSourceSite,
                    fanficRating = summary.fanficRating,
                    fanficWordCount = summary.fanficWordCount,
                    fanficIsCrossover = summary.fanficIsCrossover,
                    useEditorialFallback = shouldUseEditorialCoverFallback(
                        mediaType = summary.mediaType,
                        isCustomEntry = summary.isCustomEntry,
                        localEpubUri = summary.localEpubUri,
                        platform = summary.platform
                    ),
                    editorialBadge = resolveEditorialCoverBadge(
                        mediaType = summary.mediaType,
                        isCustomEntry = summary.isCustomEntry,
                        localEpubUri = summary.localEpubUri,
                        platform = summary.platform
                    ),
                    editorialFooter = summary.mediaType.displayName
                )
            }
        }
    }
}

@Composable
internal fun CompactStatCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = if (highlight) AccentGold else TextPrimary
        )
        Text(
            text = label,
            fontSize = 11.sp,
            color = TextSecondary
        )
    }
}

internal fun formatConciseProgress(item: MediaCardSummary): String {
    if (item.mediaType == MediaType.BOOK) {
        return when (BookTrackingMode.fromName(item.bookTrackingMode)) {
            BookTrackingMode.AUDIO_MINUTES -> {
                val cur = formatBookDuration(item.bookAudioMinutes) ?: "0m"
                val tot = formatBookDuration(item.bookTotalAudioMinutes)
                if (tot != null) "$cur / $tot" else cur
            }
            BookTrackingMode.PERCENT -> {
                val pct = if (item.totalProgress != null && item.totalProgress > 0.0) {
                    kotlin.math.round((item.currentProgress / item.totalProgress) * 100.0).toInt().coerceIn(0, 100)
                } else {
                    item.currentProgress.toInt().coerceIn(0, 100)
                }
                "$pct%"
            }
            BookTrackingMode.PAGES -> {
                val cur = item.currentProgress.toInt()
                val tot = item.totalProgress?.toInt()
                when {
                    tot != null && tot > 0 -> "$cur / $tot p"
                    cur > 0 -> "$cur Pages"
                    else -> ""
                }
            }
        }
    }
    if (item.mediaType == MediaType.MOVIE) {
        return if (item.status == TrackingStatus.COMPLETED || item.currentProgress > 0) "Watched" else "Queued"
    }
    if (item.mediaType == MediaType.GAME || item.mediaType == MediaType.VISUAL_NOVEL) {
        val eff = if (item.playtimeHours > 0.0) item.playtimeHours else item.currentProgress
        val cur = String.format(Locale.US, "%.1f", eff)
        return if (item.totalProgress != null && item.totalProgress > 0) {
            "$cur / ${String.format(Locale.US, "%.1f", item.totalProgress)} hrs"
        } else if (eff > 0.0) "$cur hrs" else ""
    }
    val unit = if (item.mediaType == MediaType.NOVEL && item.platform == "LIGHT_NOVEL") "Vol" else item.mediaType.unitLabel
    val cur = item.currentProgress.toInt()
    val tot = item.totalProgress?.toInt()
    return when {
        tot != null && tot > 0 -> "$unit $cur / $tot"
        cur > 0 -> "$unit $cur"
        else -> ""
    }
}

internal fun computeProgressFraction(item: MediaCardSummary): Float {
    if (item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.AUDIO_MINUTES) {
        val cur = (item.bookAudioMinutes ?: 0).toFloat()
        val tot = (item.bookTotalAudioMinutes ?: 0).toFloat()
        return if (tot > 0f) (cur / tot).coerceIn(0f, 1f) else 0f
    }
    val cur = if (item.mediaType == MediaType.GAME || item.mediaType == MediaType.VISUAL_NOVEL) {
        (if (item.playtimeHours > 0.0) item.playtimeHours else item.currentProgress).toFloat()
    } else {
        item.currentProgress.toFloat()
    }
    val tot = if (item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.PERCENT) {
        100f
    } else {
        item.totalProgress?.toFloat() ?: 0f
    }
    return if (tot > 0f) (cur / tot).coerceIn(0f, 1f) else 0f
}
