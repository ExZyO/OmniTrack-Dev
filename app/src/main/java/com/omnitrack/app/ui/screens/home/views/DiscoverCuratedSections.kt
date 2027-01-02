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


@Composable
fun StreamingServiceDiscoverSection(
    providers: List<StreamingProviderChip>,
    selectedProviderId: Int?,
    regionPref: String,
    titles: List<SearchResultItem>,
    isLoadingTitles: Boolean,
    allMedia: List<MediaCardSummary>,
    onSelectProvider: (Int) -> Unit,
    onSelectRegionPref: (String) -> Unit,
    onItemClick: (Long) -> Unit,
    horizontalPadding: Dp = 16.dp
) {
    if (providers.isEmpty() && titles.isEmpty()) return
    var showRegionPicker by remember { mutableStateOf(false) }

    val effectiveRegion = if (regionPref.equals("AUTO", ignoreCase = true) || regionPref.isBlank()) {
        PreferenceManager.resolveEffectiveWatchRegion()
    } else {
        regionPref.trim().uppercase(Locale.US)
    }
    val flag = WatchProvidersAndAwardsClient.flagForCountry(effectiveRegion)
    val regionLabel = if (regionPref.equals("AUTO", ignoreCase = true) || regionPref.isBlank()) {
        "$flag Auto ($effectiveRegion)"
    } else {
        "$flag $effectiveRegion"
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Browse by Streaming Service",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .border(0.7.dp, GlassBorder, RoundedCornerShape(6.dp))
                    .clickable { showRegionPicker = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(regionLabel, color = TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = TextMuted, modifier = Modifier.size(14.dp))
            }
        }

        if (providers.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                lazyRowItemsIndexed(providers, key = { _, p -> "prov_${p.providerId}" }) { _, prov ->
                    val isSelected = prov.providerId == selectedProviderId
                    Column(
                        modifier = Modifier
                            .width(56.dp)
                            .clickable { onSelectProvider(prov.providerId) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(DarkSurfaceElevated)
                                .border(
                                    width = if (isSelected) 1.8.dp else 0.6.dp,
                                    color = if (isSelected) AccentGold else Color.White.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = prov.logoUrl,
                                contentDescription = prov.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(46.dp)
                            )
                        }
                        Text(
                            text = prov.name,
                            color = if (isSelected) AccentGold else TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (isLoadingTitles && titles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            }
        } else if (titles.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                lazyRowItemsIndexed(
                    titles,
                    key = { idx, item -> "stream_${selectedProviderId}_${idx}_${item.tmdbId}_${item.title}" }
                ) { _, item ->
                    val inLib = findDiscoverLibraryMatch(allMedia, item)
                    val inLibUserRating = inLib?.userRating?.takeIf { it > 0f }
                    NuvioRailPosterCard(
                        title = item.title,
                        coverUrl = inLib?.let { ArtworkModelResolver.preferredCover(it) } ?: item.coverUrl,
                        fallbackCoverUrl = item.coverUrl,
                        healMediaId = inLib?.id,
                        externalHealRequest = if (inLib == null && item.mediaType != com.omnitrack.app.data.model.MediaType.FANFICTION) {
                            item.toExternalCoverHealRequest(item.coverUrl)
                        } else null,
                        subtitle = item.releaseYear ?: item.mediaType.displayName,
                        rating = inLibUserRating ?: item.communityScore,
                        isUserRated = inLibUserRating != null,
                        inLibraryBadge = inLib != null,
                        onClick = {
                            if (inLib != null) {
                                onItemClick(inLib.id)
                            } else {
                                EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                                onItemClick(-1L)
                            }
                        },
                        cardWidth = com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp.current
                    )
                }
            }
        }
    }

    if (showRegionPicker) {
        WatchRegionPickerSheet(
            selectedRegionPref = regionPref,
            onSelectRegion = { chosen ->
                onSelectRegionPref(chosen)
                showRegionPicker = false
            },
            onDismiss = { showRegionPicker = false }
        )
    }
}

@Composable
fun Top10TodayDiscoverSection(
    items: List<SearchResultItem>,
    allMedia: List<MediaCardSummary>,
    onItemClick: (Long) -> Unit,
    horizontalPadding: Dp = 16.dp
) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Top 10 Today",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            lazyRowItemsIndexed(items.take(10), key = { idx, item -> "top10_${idx}_${item.tmdbId}_${item.title}" }) { idx, item ->
                val inLib = findDiscoverLibraryMatch(allMedia, item)
                val inLibUserRating = inLib?.userRating?.takeIf { it > 0f }
                val top10CardWidth = com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp.current
                Box(modifier = Modifier.width(top10CardWidth + 20.dp)) {
                    Box(modifier = Modifier.padding(start = 20.dp)) {
                        NuvioRailPosterCard(
                            title = item.title,
                            coverUrl = inLib?.let { ArtworkModelResolver.preferredCover(it) } ?: item.coverUrl,
                            fallbackCoverUrl = item.coverUrl,
                            healMediaId = inLib?.id,
                            externalHealRequest = if (inLib == null && item.mediaType != com.omnitrack.app.data.model.MediaType.FANFICTION) {
                                item.toExternalCoverHealRequest(item.coverUrl)
                            } else null,
                            subtitle = item.releaseYear ?: item.mediaType.displayName,
                            rating = inLibUserRating ?: item.communityScore,
                            isUserRated = inLibUserRating != null,
                            inLibraryBadge = inLib != null,
                            onClick = {
                                if (inLib != null) {
                                    onItemClick(inLib.id)
                                } else {
                                    EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                                    onItemClick(-1L)
                                }
                            },
                            cardWidth = top10CardWidth
                        )
                    }
                    Text(
                        text = "${idx + 1}",
                        color = if (idx == 0) AccentGold else TextPrimary.copy(alpha = 0.92f),
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(bottom = 36.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun TasteMatchedDiscoverSection(
    seed: MediaCardSummary?,
    items: List<SearchResultItem>,
    allMedia: List<MediaCardSummary>,
    onItemClick: (Long) -> Unit,
    horizontalPadding: Dp = 16.dp
) {
    if (seed == null || items.isEmpty()) return
    val scoreText = seed.userRating?.takeIf { it > 0f }?.let {
        " • ★ ${String.format(Locale.US, "%.1f", it)}"
    }.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Because You Liked ${seed.title}$scoreText",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            lazyRowItemsIndexed(items, key = { idx, item -> "taste_${seed.id}_${idx}_${item.tmdbId}_${item.anilistId}_${item.title}" }) { _, item ->
                val inLib = findDiscoverLibraryMatch(allMedia, item)
                val inLibUserRating = inLib?.userRating?.takeIf { it > 0f }
                NuvioRailPosterCard(
                    title = item.title,
                    coverUrl = inLib?.let { ArtworkModelResolver.preferredCover(it) } ?: item.coverUrl,
                    fallbackCoverUrl = item.coverUrl,
                    healMediaId = inLib?.id,
                    externalHealRequest = if (inLib == null && item.mediaType != com.omnitrack.app.data.model.MediaType.FANFICTION) {
                        item.toExternalCoverHealRequest(item.coverUrl)
                    } else null,
                    subtitle = item.releaseYear ?: item.mediaType.displayName,
                    rating = inLibUserRating ?: item.communityScore,
                    isUserRated = inLibUserRating != null,
                    inLibraryBadge = inLib != null,
                    onClick = {
                        if (inLib != null) {
                            onItemClick(inLib.id)
                        } else {
                            EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                            onItemClick(-1L)
                        }
                    },
                    cardWidth = com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp.current
                )
            }
        }
    }
}

@Composable
fun CuratedFilterDiscoverSection(
    selectedRowKey: String,
    items: List<SearchResultItem>,
    isLoading: Boolean,
    allMedia: List<MediaCardSummary>,
    onSelectRow: (String) -> Unit,
    onItemClick: (Long) -> Unit,
    horizontalPadding: Dp = 16.dp
) {
    val tabs = remember {
        listOf(
            "under_90" to "Under 90 Min",
            "hidden_gems" to "Hidden Gems",
            "limited_series" to "Limited Series",
            "decade_2020s" to "2020s",
            "decade_2010s" to "2010s",
            "decade_2000s" to "2000s",
            "decade_1990s" to "90s"
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Curated Spotlight Lists",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            tabs.forEach { (key, label) ->
                val selected = key == selectedRowKey
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { onSelectRow(key) }
                        .padding(top = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = label,
                        color = if (selected) TextPrimary else TextMuted,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (selected) AccentGold else Color.Transparent)
                    )
                }
            }
        }
        HorizontalDivider(
            color = Color.White.copy(alpha = 0.08f),
            thickness = 0.6.dp,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        )

        if (isLoading && items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            }
        } else if (items.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                lazyRowItemsIndexed(items, key = { idx, item -> "curated_${selectedRowKey}_${idx}_${item.tmdbId}_${item.title}" }) { _, item ->
                    val inLib = findDiscoverLibraryMatch(allMedia, item)
                    val inLibUserRating = inLib?.userRating?.takeIf { it > 0f }
                    NuvioRailPosterCard(
                        title = item.title,
                        coverUrl = inLib?.let { ArtworkModelResolver.preferredCover(it) } ?: item.coverUrl,
                        fallbackCoverUrl = item.coverUrl,
                        healMediaId = inLib?.id,
                        externalHealRequest = if (inLib == null && item.mediaType != com.omnitrack.app.data.model.MediaType.FANFICTION) {
                            item.toExternalCoverHealRequest(item.coverUrl)
                        } else null,
                        subtitle = item.releaseYear ?: item.mediaType.displayName,
                        rating = inLibUserRating ?: item.communityScore,
                        isUserRated = inLibUserRating != null,
                        inLibraryBadge = inLib != null,
                        onClick = {
                            if (inLib != null) {
                                onItemClick(inLib.id)
                            } else {
                                EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                                onItemClick(-1L)
                            }
                        },
                        cardWidth = com.omnitrack.app.ui.components.LocalHomeShelfPosterWidthDp.current
                    )
                }
            }
        }
    }
}
