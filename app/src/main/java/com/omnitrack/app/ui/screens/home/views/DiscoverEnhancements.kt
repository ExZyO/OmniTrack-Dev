package com.omnitrack.app.ui.screens.home.views

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.artwork.toExternalCoverHealRequest
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.enrichment.WatchProvidersAndAwardsClient
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.data.search.StreamingProviderChip
import com.omnitrack.app.ui.components.NuvioRailPosterCard
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.screens.detail.components.WatchRegionPickerSheet
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch


internal fun findDiscoverLibraryMatch(
    allMedia: List<MediaCardSummary>,
    item: SearchResultItem
): MediaCardSummary? = ArtworkModelResolver.findLibraryMatch(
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

internal fun buildArtworkCandidates(
    vararg rawUrls: String?,
    isBanner: Boolean = false
): List<Any> = buildList {
    for (raw in rawUrls) {
        val model = if (isBanner) {
            ArtworkModelResolver.toHeroBackdropModel(raw)
        } else {
            ArtworkModelResolver.toCoilModel(raw, preferGridThumbnail = true)
        }
        if (model != null && !contains(model)) add(model)
        val trimmed = raw?.trim()?.takeIf {
            it.startsWith("http://", ignoreCase = true) ||
                it.startsWith("https://", ignoreCase = true)
        }
        if (trimmed != null && !contains(trimmed)) add(trimmed)
    }
}

@Composable
fun DailyCriticsPickCard(
    item: SearchResultItem,
    libraryMatch: MediaCardSummary?,
    onOpenDetails: () -> Unit,
    onAddToLibrary: () -> Unit,
    mediumLabel: String? = null,
    horizontalPadding: Dp = 16.dp
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .height(176.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSurfaceElevated)
            .border(0.7.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
            .clickable { onOpenDetails() }
    ) {
        val itemKey = remember(item) { CoverAutoHealManager.itemKeyForSearchItem(item) }
        val preferredLibCover = libraryMatch?.let { ArtworkModelResolver.preferredCover(it) }
        val healedCover = CoverAutoHealManager.rememberHealedCoverUrl(
            url1 = preferredLibCover,
            url2 = libraryMatch?.coverUrl,
            url3 = item.coverUrl,
            itemKey = itemKey
        )
        val coverCandidates = remember(healedCover, libraryMatch?.customCoverPath, libraryMatch?.artworkRole, libraryMatch?.coverUrl, item.coverUrl) {
            buildArtworkCandidates(
                healedCover,
                preferredLibCover,
                libraryMatch?.coverUrl,
                item.coverUrl
            )
        }
        var coverAttempt by remember(coverCandidates) { mutableIntStateOf(0) }
        val coverModel = coverCandidates.getOrNull(coverAttempt)
        val bannerDisabled = libraryMatch != null && ArtworkModelResolver.isBannerDisabled(libraryMatch)
        val backdropCandidates = remember(
            healedCover,
            libraryMatch?.customBannerPath,
            libraryMatch?.bannerUrl,
            libraryMatch?.artworkRole,
            libraryMatch?.coverUrl,
            item.bannerUrl,
            item.coverUrl,
            bannerDisabled
        ) {
            if (bannerDisabled) emptyList()
            else buildArtworkCandidates(
                libraryMatch?.let { ArtworkModelResolver.preferredBanner(it) },
                item.bannerUrl?.takeIf { it.isNotBlank() && it != item.coverUrl && !ArtworkModelResolver.isAutoScreenshotUrl(it) },
                healedCover,
                preferredLibCover,
                item.coverUrl,
                isBanner = true
            )
        }
        var backdropAttempt by remember(backdropCandidates) { mutableIntStateOf(0) }
        val backdrop = backdropCandidates.getOrNull(backdropAttempt)
        val backdropW = context.resources.displayMetrics.widthPixels.coerceIn(720, 1280)
        val backdropH = (176f * context.resources.displayMetrics.density).toInt().coerceIn(320, 720)
        val backdropRequest = com.omnitrack.app.ui.components.rememberBoundedArtworkRequest(
            model = backdrop,
            widthPx = backdropW,
            heightPx = backdropH,
            scale = coil3.size.Scale.FILL,
            crossfade = false
        )
        AsyncImage(
            model = backdropRequest ?: backdrop,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            onError = {
                if (backdropAttempt + 1 < backdropCandidates.size) {
                    backdropAttempt += 1
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.25f),
                        0.45f to Color.Black.copy(alpha = 0.55f),
                        1f to Color.Black.copy(alpha = 0.94f)
                    )
                )
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val coverRequest = com.omnitrack.app.ui.components.rememberBoundedArtworkRequest(
                model = coverModel,
                widthPx = 220,
                heightPx = 330,
                scale = coil3.size.Scale.FILL,
                crossfade = false
            )
            AsyncImage(
                model = coverRequest ?: coverModel,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onError = {
                    (coverModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                        (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                    }
                    if (coverAttempt + 1 < coverCandidates.size) {
                        coverAttempt += 1
                    } else if (libraryMatch != null && libraryMatch.id > 0L) {
                        CoverAutoHealManager.requestHealLibraryCover(
                            context = context,
                            mediaId = libraryMatch.id,
                            failedUrl = (coverModel as? String) ?: libraryMatch.customCoverPath ?: libraryMatch.coverUrl
                        )
                    } else if (item.mediaType != com.omnitrack.app.data.model.MediaType.FANFICTION) {
                        CoverAutoHealManager.requestHealExternalCover(
                            context = context,
                            request = item.toExternalCoverHealRequest(
                                failedUrl = (coverModel as? String) ?: item.coverUrl
                            )
                        )
                    }
                },
                modifier = Modifier
                    .width(74.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(DarkSurfaceElevated)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (!mediumLabel.isNullOrBlank()) "DAILY CRITICS' PICK · ${mediumLabel.uppercase(Locale.US)}" else "DAILY CRITICS' PICK",
                            color = AccentGold,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp,
                            lineHeight = 13.sp,
                            maxLines = 2
                        )
                    }
                    val hideUnrated = com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current
                    if (!hideUnrated) {
                        item.communityScore?.let { sc ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(start = 6.dp)
                            ) {
                                Icon(Icons.Default.Star, contentDescription = null, tint = AccentGold, modifier = Modifier.size(12.dp))
                                Text(
                                    text = String.format(Locale.US, "%.1f", sc),
                                    color = TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 19.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                item.synopsis?.let { syn ->
                    Text(
                        text = syn,
                        color = TextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 15.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (libraryMatch != null) Color.White.copy(alpha = 0.14f) else AccentGold)
                        .clickable {
                            if (libraryMatch != null) onOpenDetails() else onAddToLibrary()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (libraryMatch != null) "Open" else "+ Library",
                        color = if (libraryMatch != null) TextPrimary else OnAccentColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
fun DiscoveryQueueLauncherCard(
    queueItems: List<SearchResultItem>,
    onStartSwiping: () -> Unit,
    horizontalPadding: Dp = 20.dp
) {
    val stack = queueItems.take(3)
    val backdropUrl = stack.firstOrNull()?.let { first ->
        first.bannerUrl?.takeIf { it.isNotBlank() && it != first.coverUrl && !ArtworkModelResolver.isAutoScreenshotUrl(it) }
            ?: first.coverUrl
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .clip(RoundedCornerShape(10.dp))
            .background(DarkSurfaceElevated)
            .border(0.7.dp, AccentGold.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .clickable(onClick = onStartSwiping)
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.22f)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 0.72f),
                            1f to Color.Black.copy(alpha = 0.90f)
                        )
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(74.dp)
                    .height(66.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (stack.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(width = 44.dp, height = 62.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(0.6.dp, GlassBorder, RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.ViewCarousel,
                            contentDescription = null,
                            tint = AccentGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    stack.reversed().forEachIndexed { revIdx, pick ->
                        val frontOffsetIdx = stack.lastIndex - revIdx
                        val rotation = when (frontOffsetIdx) {
                            0 -> -6f
                            1 -> 2f
                            else -> 9f
                        }
                        val xDp = (frontOffsetIdx * 13).dp
                        AsyncImage(
                            model = pick.coverUrl.ifBlank { pick.bannerUrl },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(start = xDp)
                                .size(width = 42.dp, height = 60.dp)
                                .graphicsLayer {
                                    rotationZ = rotation
                                    alpha = if (frontOffsetIdx == 0) 1f else 0.78f
                                }
                                .clip(RoundedCornerShape(6.dp))
                                .background(AmoledBlack)
                                .border(0.7.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "DISCOVERY QUEUE",
                    color = AccentGold,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "Quick-Sort New Picks",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (queueItems.isNotEmpty()) {
                        "${queueItems.size} tailored titles ready to swipe"
                    } else {
                        "Swipe recommendations right to queue"
                    },
                    color = TextSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(AccentGold)
                    .clickable(onClick = onStartSwiping)
                    .padding(horizontal = 11.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Start Swiping",
                    color = OnAccentColor,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}
