package com.omnitrack.app.ui.screens.home.views

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.omnitrack.app.data.addons.AddonCatalogRail
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.CatalogAddonsSettings
import com.omnitrack.app.data.preferences.ContinueTrackingStyle
import com.omnitrack.app.data.preferences.HomeHeroSettings
import com.omnitrack.app.data.preferences.HomeRowItem
import com.omnitrack.app.data.preferences.HomeRowKey
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.data.search.StreamingProviderChip
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf

@Immutable
data class HomeDashboardUiState(
    val allMedia: ImmutableList<MediaCardSummary> = persistentListOf(),
    val trendingItems: ImmutableList<SearchResultItem> = persistentListOf(),
    val calendarReleases: ImmutableList<CalendarReleaseItem> = persistentListOf(),
    val watchedTimestamps90d: ImmutableList<Long> = persistentListOf(),
    val homeRows: ImmutableList<HomeRowItem> = persistentListOf(),
    val categoryDiscoverShelves: ImmutableMap<HomeRowKey, ImmutableList<SearchResultItem>> = persistentMapOf(),
    val visibleFilterTabs: ImmutableList<MediaType> = persistentListOf(),
    val customCategories: ImmutableList<CategoryEntity> = persistentListOf(),
    val categoryAssignments: ImmutableMap<Long, ImmutableSet<Long>> = persistentMapOf(),
    val heroMultiRatingsCache: ImmutableMap<String, CachedMultiRatings> = persistentMapOf(),
    val heroSettings: HomeHeroSettings = HomeHeroSettings(),
    val continueTrackingStyle: ContinueTrackingStyle = ContinueTrackingStyle.CARD,
    val posterStyle: PosterCardStyle = PosterCardStyle(),
    val hasUpdateAvailable: Boolean = false,
    val isInitialLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val fanfictionEnabled: Boolean = true,
    val fanficNsfwMode: VnNsfwFilterMode = VnNsfwFilterMode.BLUR_TAP,
    val tmdbApiKey: String = ""
)

@Immutable
data class HomeDiscoverHighlightsState(
    val addonRails: ImmutableList<AddonCatalogRail> = persistentListOf(),
    val catalogAddonsSettings: CatalogAddonsSettings = CatalogAddonsSettings(),
    val showHeroTitleLogos: Boolean = PreferenceManager.cachedShowHeroTitleLogos,
    val heroClearLogos: ImmutableMap<String, String> = persistentMapOf(),
    val inFlightHeroLogoKeys: ImmutableSet<String> = persistentSetOf(),
    val resolvedEmptyHeroLogoKeys: ImmutableSet<String> = persistentSetOf(),
    val hiddenRatingSourcesMap: ImmutableMap<String, ImmutableSet<String>> = persistentMapOf(),
    val watchRegionPref: String = PreferenceManager.cachedWatchProviderRegion,
    val streamingProviders: ImmutableList<StreamingProviderChip> = persistentListOf(),
    val selectedStreamingProviderId: Int? = null,
    val streamingServiceTitles: ImmutableList<SearchResultItem> = persistentListOf(),
    val isLoadingStreamingTitles: Boolean = false,
    val top10TodayItems: ImmutableList<SearchResultItem> = persistentListOf(),
    val tasteMatchedSeed: MediaCardSummary? = null,
    val tasteMatchedItems: ImmutableList<SearchResultItem> = persistentListOf(),
    val selectedCuratedRowKey: String = "under_90",
    val curatedRowItems: ImmutableList<SearchResultItem> = persistentListOf(),
    val isLoadingCuratedRow: Boolean = false,
    val dailyCriticsPick: SearchResultItem? = null,
    val skippedSwipeKeys: ImmutableSet<String> = persistentSetOf(),
    val promptCategoriesInQueue: Boolean = PreferenceManager.cachedPromptCategoriesInQueue,
    val promptGroupInQueue: Boolean = PreferenceManager.cachedPromptGroupInQueue
)

@Stable
class HomeDashboardActions(
    val onItemClick: (Long) -> Unit,
    val onPreviewSearchItem: (SearchResultItem) -> Unit,
    val onQuickProgress: (MediaCardSummary) -> Unit,
    val onMarkCompleted: (MediaCardSummary) -> Unit,
    val onSetStatus: (MediaCardSummary, TrackingStatus) -> Unit,
    val onAddSearchItem: (SearchResultItem) -> Unit,
    val onAddFromQueue: ((SearchResultItem) -> Unit)? = null,
    val onRequestDiscoverShelf: (HomeRowKey) -> Unit,
    val onLoadMoreDiscoverShelf: (HomeRowKey) -> Unit = {},
    val onOpenCalendar: () -> Unit,
    val onOpenCustomizer: () -> Unit,
    val onOpenHeatmap: () -> Unit,
    val onOpenSearch: () -> Unit,
    val onOpenUpdate: () -> Unit,
    val onNavigateToLibraryCategory: (MediaType) -> Unit,
    val onNavigateToCustomCategory: (Long) -> Unit = {},
    val onNavigateToDiscover: () -> Unit,
    val onNavigateToHistory: () -> Unit,
    val onRefresh: () -> Unit = {},
    val onPrefetchLocalHeroRatings: (MediaCardSummary) -> Unit = {},
    val onPrefetchSearchHeroRatings: (SearchResultItem) -> Unit = {},
    val onResolveHeroClearLogos: (List<Pair<String, MediaItemEntity>>) -> Unit = {},
    val onLoadDiscoverHighlights: (MediaType, String, String) -> Unit = { _, _, _ -> },
    val onBuildSwipeQueue: (List<MediaCardSummary>) -> List<SearchResultItem> = { emptyList() },
    val onSelectStreamingProvider: (Int, String, MediaType, String) -> Unit = { _, _, _, _ -> },
    val onSelectWatchRegion: (String) -> Unit = {},
    val onSelectCuratedRow: (String, String) -> Unit = { _, _ -> },
    val onSkipSwipeQueueItem: (SearchResultItem) -> Unit = {},
    val onUnskipSwipeQueueItem: (SearchResultItem) -> Unit = {},
    val onUndoAddSwipeQueueItem: (SearchResultItem) -> Unit = {},
    val onTogglePromptCategoriesInQueue: (Boolean) -> Unit = {},
    val onTogglePromptGroupInQueue: (Boolean) -> Unit = {},
    val onSaveLastHeroSnapshot: (String, String?) -> Unit = { _, _ -> }
)
