package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.DiscoverCustomizationSettings
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.components.MediaCard
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun DiscoverSearchResultsSection(
    isSearching: Boolean,
    visibleResults: ImmutableList<SearchResultItem>,
    allMedia: ImmutableList<MediaCardSummary>,
    searchQuery: String,
    selectedFilter: MediaType,
    posterStyle: PosterCardStyle,
    discoverSettings: DiscoverCustomizationSettings,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    onItemClick: (Long) -> Unit,
    onAddMedia: (SearchResultItem) -> Unit,
    onCreateCustomEntry: (String, MediaType) -> Unit
) {
    when {
        isSearching && visibleResults.isEmpty() -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp)
            }
        }
        visibleResults.isNotEmpty() -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Results (${visibleResults.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                if (isSearching) {
                    CircularProgressIndicator(
                        color = AccentGold,
                        strokeWidth = 1.8.dp,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isPhone = maxWidth < 600.dp
                val discoverColumns = if (posterStyle.isLandscape) {
                    if (isPhone) GridCells.Fixed(1) else GridCells.Adaptive(minSize = 340.dp)
                } else {
                    GridCells.Adaptive(minSize = posterStyle.widthDp.dp)
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = discoverColumns,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 110.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        visibleResults,
                        key = {
                            "${it.sourceProvider}_${it.mediaType}_${it.platform ?: ""}_${it.title}_${it.anilistId ?: it.bangumiId ?: it.malId ?: it.tmdbId ?: it.igdbId ?: it.steamAppId ?: it.vndbId ?: it.openLibraryId ?: it.hardcoverId ?: it.comicVineId ?: it.metronId ?: 0L}"
                        },
                        contentType = { "discover_grid_card" }
                    ) { item ->
                        val itemNovelSub = if (item.mediaType == MediaType.NOVEL) {
                            com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                                item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                            )
                        } else null

                        val existingInLibrary = allMedia.firstOrNull { summary ->
                            if (summary.mediaType != item.mediaType) return@firstOrNull false
                            val matchesIdOrTitle = when {
                                item.fanficWorkId != null && summary.fanficWorkId == item.fanficWorkId -> true
                                item.fanficSourceUrl != null && summary.fanficSourceUrl.equals(item.fanficSourceUrl, ignoreCase = true) -> true
                                item.anilistId != null && summary.anilistId == item.anilistId -> true
                                item.malId != null && summary.malId == item.malId -> true
                                item.tmdbId != null && summary.tmdbId == item.tmdbId -> true
                                item.vndbId != null && summary.vndbId.equals(item.vndbId, ignoreCase = true) -> true
                                item.steamAppId != null && summary.steamAppId == item.steamAppId -> true
                                item.comicVineId != null && summary.comicVineId == item.comicVineId -> true
                                item.metronId != null && summary.metronId == item.metronId -> true
                                item.openLibraryId != null && summary.openLibraryId == item.openLibraryId -> true
                                summary.title.equals(item.title, ignoreCase = true) -> true
                                item.nativeTitle != null && summary.nativeTitle.equals(item.nativeTitle, ignoreCase = true) -> true
                                else -> false
                            }
                            if (!matchesIdOrTitle) return@firstOrNull false
                            if (itemNovelSub == null) return@firstOrNull true
                            com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                                summary.platform, summary.originCountry, summary.anilistId, summary.malId, summary.totalProgress, summary.title
                            ) == itemNovelSub
                        }

                        val summary = existingInLibrary ?: MediaCardSummary(
                            id = 0L,
                            title = item.title,
                            nativeTitle = item.nativeTitle,
                            coverUrl = item.coverUrl,
                            bannerUrl = item.bannerUrl?.takeUnless { ArtworkModelResolver.isAutoScreenshotUrl(it) },
                            mediaType = item.mediaType,
                            status = TrackingStatus.PLAN_TO_TRACK,
                            currentProgress = 0.0,
                            totalProgress = item.totalProgress?.toDouble(),
                            userRating = null,
                            communityScore = item.communityScore,
                            customCoverPath = null,
                            customBannerPath = null,
                            artworkRole = "DEFAULT",
                            imdbId = item.imdbId,
                            tmdbId = item.tmdbId,
                            anilistId = item.anilistId,
                            malId = item.malId,
                            originCountry = item.originCountry,
                            platform = item.platform,
                            runtimeMinutes = item.runtimeMinutes,
                            steamAppId = item.steamAppId,
                            vndbId = item.vndbId,
                            hardcoverId = item.hardcoverId,
                            bangumiId = item.bangumiId,
                            igdbId = item.igdbId,
                            openLibraryId = item.openLibraryId,
                            bookAuthor = item.bookAuthor,
                            bookFormat = item.bookFormat,
                            comicVineId = item.comicVineId,
                            metronId = item.metronId,
                            comicPublisher = item.comicPublisher,
                            comicFormat = item.comicFormat,
                            fanficSourceSite = item.fanficSourceSite,
                            fanficSourceUrl = item.fanficSourceUrl,
                            fanficWorkId = item.fanficWorkId,
                            fanficPrimaryFandom = item.fanficPrimaryFandom,
                            fanficWordCount = item.fanficWordCount,
                            fanficRating = item.fanficRating,
                            fanficWorkStatus = item.fanficWorkStatus,
                            fanficIsCrossover = item.fanficIsCrossover,
                            fanficTagsSearch = item.fanficTagsSearch,
                            lastUpdated = System.currentTimeMillis()
                        )

                        val cardBadgeText = when {
                            existingInLibrary != null -> "IN LIBRARY"
                            itemNovelSub != null -> {
                                val tag = if (itemNovelSub == "LIGHT_NOVEL") "LN" else "WN"
                                "$tag \u00B7 ${item.sourceProvider}"
                            }
                            else -> item.sourceProvider
                        }

                        MediaCard(
                            item = summary,
                            cornerRadiusDp = posterStyle.cornerRadiusDp,
                            isLandscape = posterStyle.isLandscape,
                            hideLabels = posterStyle.hideLabels,
                            cardDepthEnabled = posterStyle.cardDepthEnabled && posterStyle.cardDepthPostersEnabled,
                            cardDepthEdgeStrength = posterStyle.cardDepthEdgeStrength.toFloat(),
                            cardDepthSheenStrength = posterStyle.cardDepthSheenStrength.toFloat(),
                            cardDepthEdgeCoverage = posterStyle.cardDepthEdgeCoverage.toFloat(),
                            badgeText = cardBadgeText,
                            badgeColor = AccentGold,
                            isDiscoverCard = true,
                            showLandscapeClearlogo = posterStyle.alwaysShowLandscapeClearlogo,
                            onCardClick = {
                                if (existingInLibrary != null) {
                                    onItemClick(existingInLibrary.id)
                                } else {
                                    EphemeralPreviewHolder.previewItem = item.toMediaItemEntity()
                                    onItemClick(-1L)
                                }
                            },
                            onQuickProgress = {
                                if (existingInLibrary != null) {
                                    onItemClick(existingInLibrary.id)
                                } else {
                                    onAddMedia(item)
                                }
                            }
                        )
                    }
                    if (discoverSettings.showCustomEntryCard) {
                        item(
                            key = "discover_custom_entry_footer",
                            span = { GridItemSpan(maxLineSpan) }
                        ) {
                            DiscoverCustomEntryCard(
                                query = searchQuery.trim(),
                                suggestedType = if (selectedFilter == MediaType.ALL) MediaType.NOVEL else selectedFilter,
                                onClick = {
                                    onCreateCustomEntry(
                                        searchQuery.trim(),
                                        if (selectedFilter == MediaType.ALL) MediaType.NOVEL else selectedFilter
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
        else -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "No media found matching \"${searchQuery.trim()}\"",
                        fontSize = 13.5.sp,
                        color = TextPrimary
                    )
                    if (discoverSettings.showCustomEntryCard) {
                        DiscoverCustomEntryCard(
                            query = searchQuery.trim(),
                            suggestedType = if (selectedFilter == MediaType.ALL) MediaType.NOVEL else selectedFilter,
                            onClick = {
                                onCreateCustomEntry(
                                    searchQuery.trim(),
                                    if (selectedFilter == MediaType.ALL) MediaType.NOVEL else selectedFilter
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}
