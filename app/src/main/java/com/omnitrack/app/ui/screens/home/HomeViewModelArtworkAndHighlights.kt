package com.omnitrack.app.ui.screens.home

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.omnitrack.app.ui.components.NavDestination
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.enrichment.ReleaseCalendarRepository
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.DiscoverShelfCatalog
import com.omnitrack.app.data.preferences.DiscoverShelfDef
import com.omnitrack.app.data.preferences.HomeRowKey
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.search.OmniSearchRepository
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.data.search.StreamingProviderChip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Split from HomeViewModel.kt (pure move, no behaviour change).

internal fun HomeViewModel.prefetchHeroRatingsCoreImpl(
    cacheKey: String,
    mediaId: Long?,
    mediaType: MediaType,
    title: String,
    nativeTitle: String?,
    anilistId: Long?,
    malId: Long?,
    tmdbId: Long?,
    imdbId: String?,
    bangumiId: Long?,
    steamAppId: Long?,
    igdbId: Long?,
    vndbId: String?,
    hardcoverId: String?,
    openLibraryId: String?,
    bookAuthor: String?,
    existingCached: CachedMultiRatings?,
    preferenceManager: PreferenceManager
) {
    if (mediaType == MediaType.FANFICTION || title.isBlank()) return
    val freshWindowMs = 7L * 24 * 60 * 60 * 1000L
    if (existingCached != null && existingCached.hasAnyScore() &&
        (System.currentTimeMillis() - existingCached.updatedAtMs) < freshWindowMs
    ) {
        return
    }
    if (!heroPrefetchedKeys.add(cacheKey)) return

    viewModelScope.launch(Dispatchers.IO) {
        try {
            val tmdbKey = preferenceManager.tmdbApiKey.firstOrNull().orEmpty()
            val mdbKey = preferenceManager.mdblistApiKey.firstOrNull().orEmpty()
            val fetched = heroEnrichmentRepository.fetchHeroMultiRatings(
                mediaType = mediaType,
                title = title,
                nativeTitle = nativeTitle,
                anilistId = anilistId,
                malId = malId,
                tmdbId = tmdbId,
                imdbId = imdbId,
                bangumiId = bangumiId,
                steamAppId = steamAppId,
                igdbId = igdbId,
                vndbId = vndbId,
                hardcoverId = hardcoverId,
                openLibraryId = openLibraryId,
                bookAuthor = bookAuthor,
                tmdbApiKey = tmdbKey.ifBlank { PreferenceManager.cachedTmdbApiKey },
                mdblistApiKey = mdbKey.ifBlank { PreferenceManager.cachedMdblistApiKey }
            )
            if (fetched.hasAnyScore()) {
                preferenceManager.mergeCachedMultiRatings(cacheKey, fetched)
                if (mediaId != null && mediaId > 0L && (mediaType == MediaType.SHOW || mediaType == MediaType.MOVIE)) {
                    val current = repository.getMediaByIdOnce(mediaId)
                    if (current != null && !current.isCustomEntry) {
                        val updated = current.copy(
                            imdbScore = current.imdbScore ?: fetched.imdbScore,
                            communityScore = current.communityScore ?: fetched.tmdbScore,
                            traktScore = current.traktScore ?: fetched.traktScore,
                            audienceScore = current.audienceScore ?: fetched.audienceScore,
                            rtScore = current.rtScore ?: fetched.rtScore,
                            metacriticScore = current.metacriticScore ?: fetched.metacriticScore
                        )
                        if (updated != current) {
                            repository.updateMedia(updated)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }
    }
}

internal fun HomeViewModel.observeMediaByIdImpl(id: Long): Flow<MediaItemEntity?> = repository.getMediaById(id)

internal fun HomeViewModel.deleteLocalArtFileIfNeededImpl(path: String?) {
    if (path.isNullOrBlank() || path == "NONE" || path.startsWith("http://") || path.startsWith("https://")) return
    try {
        java.io.File(path).delete()
    } catch (_: Exception) {
    }
}

internal fun HomeViewModel.updateItemCoverImpl(mediaId: Long, newCoverUrl: String) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        if (!latest.customCoverPath.isNullOrBlank() && latest.customCoverPath != newCoverUrl) {
            deleteLocalArtFileIfNeeded(latest.customCoverPath)
        }
        val nextRole = if (latest.artworkRole == "BANNER_AS_COVER") "DEFAULT" else latest.artworkRole
        repository.updateMedia(
            latest.copy(
                customCoverPath = newCoverUrl,
                artworkRole = nextRole
            )
        )
    }
}

internal fun HomeViewModel.updateItemCustomCoverPathImpl(mediaId: Long, path: String?) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        if (!latest.customCoverPath.isNullOrBlank() && latest.customCoverPath != path) {
            deleteLocalArtFileIfNeeded(latest.customCoverPath)
        }
        val nextRole = if (path != null && latest.artworkRole == "BANNER_AS_COVER") "DEFAULT" else latest.artworkRole
        repository.updateMedia(latest.copy(customCoverPath = path, artworkRole = nextRole))
    }
}

internal fun HomeViewModel.updateItemBannerImpl(mediaId: Long, newBannerUrl: String) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        if (!latest.customBannerPath.isNullOrBlank() && latest.customBannerPath != newBannerUrl) {
            deleteLocalArtFileIfNeeded(latest.customBannerPath)
        }
        val nextRole = if (latest.artworkRole == "DISABLE_BANNER" || latest.artworkRole == "COVER_AS_BANNER") {
            "DEFAULT"
        } else {
            latest.artworkRole
        }
        repository.updateMedia(
            latest.copy(
                customBannerPath = newBannerUrl,
                artworkRole = nextRole
            )
        )
    }
}

internal fun HomeViewModel.updateItemCustomBannerPathImpl(mediaId: Long, path: String?) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        if (!latest.customBannerPath.isNullOrBlank() && latest.customBannerPath != path) {
            deleteLocalArtFileIfNeeded(latest.customBannerPath)
        }
        val nextRole = when {
            path == "NONE" -> "DISABLE_BANNER"
            path != null && (latest.artworkRole == "DISABLE_BANNER" || latest.artworkRole == "COVER_AS_BANNER") -> "DEFAULT"
            path == null && latest.artworkRole == "DISABLE_BANNER" -> "DEFAULT"
            else -> latest.artworkRole
        }
        repository.updateMedia(latest.copy(customBannerPath = path, artworkRole = nextRole))
    }
}

internal fun HomeViewModel.resetItemCoverImpl(mediaId: Long) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        deleteLocalArtFileIfNeeded(latest.customCoverPath)
        val nextRole = if (latest.artworkRole == "BANNER_AS_COVER") "DEFAULT" else latest.artworkRole
        repository.updateMedia(latest.copy(customCoverPath = null, artworkRole = nextRole))
    }
}

internal fun HomeViewModel.resetItemBannerImpl(mediaId: Long) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        deleteLocalArtFileIfNeeded(latest.customBannerPath)
        val nextRole = if (latest.artworkRole == "DISABLE_BANNER" || latest.artworkRole == "COVER_AS_BANNER") {
            "DEFAULT"
        } else {
            latest.artworkRole
        }
        repository.updateMedia(latest.copy(customBannerPath = null, artworkRole = nextRole))
    }
}

internal fun HomeViewModel.toggleItemDisableBannerImpl(mediaId: Long) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val currentlyDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
        val newRole = if (currentlyDisabled) "DEFAULT" else "DISABLE_BANNER"
        val newCustomBanner = if (currentlyDisabled) {
            latest.customBannerPath?.takeUnless { it == "NONE" }
        } else {
            "NONE"
        }
        repository.updateMedia(latest.copy(artworkRole = newRole, customBannerPath = newCustomBanner))
    }
}

internal fun HomeViewModel.updateItemArtworkRoleImpl(mediaId: Long, role: String) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val normalizedBannerPath = when {
            role == "DISABLE_BANNER" -> "NONE"
            latest.customBannerPath == "NONE" -> null
            else -> latest.customBannerPath
        }
        repository.updateMedia(latest.copy(artworkRole = role, customBannerPath = normalizedBannerPath))
    }
}

internal fun HomeViewModel.updateItemBannerFramingImpl(mediaId: Long, focalX: Float, focalY: Float, zoom: Float) {
    val fx = focalX.coerceIn(-1f, 1f)
    val fy = focalY.coerceIn(-1f, 1f)
    val z = zoom.coerceIn(1f, 2.5f)
    viewModelScope.launch {
        repository.updateBannerFraming(mediaId, fx, fy, z)
    }
}

internal fun HomeViewModel.updateItemExcludedArtSourcesImpl(mediaId: Long, sources: Set<String>) {
    viewModelScope.launch {
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val serialized = sources
            .map { it.trim().uppercase() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .joinToString(",")
            .takeIf { it.isNotBlank() }
        repository.updateMedia(latest.copy(excludedArtSources = serialized))
    }
}

internal fun HomeViewModel.loadDiscoverHighlightsImpl(
    mediaFilter: MediaType,
    regionPref: String,
    tmdbApiKey: String? = null,
    force: Boolean = false
) {
    val effectiveRegion = if (regionPref.equals("AUTO", ignoreCase = true) || regionPref.isBlank()) {
        PreferenceManager.resolveEffectiveWatchRegion()
    } else {
        regionPref.trim().uppercase()
    }
    val key = "${mediaFilter.name}_${effectiveRegion}_${PreferenceManager.cachedPreferredTitleLanguage.name}"
    if (!force && loadedHighlightsKey == key && _top10TodayItems.value.isNotEmpty()) return
    loadedHighlightsKey = key
    val tmdbKey = tmdbApiKey?.takeIf { it.isNotBlank() } ?: PreferenceManager.cachedTmdbApiKey

    viewModelScope.launch(Dispatchers.IO) {
        coroutineScope {
            launch {
                val pick = runCatching { homeSearchRepository.fetchDailyCriticsPick(tmdbKey, mediaFilter) }.getOrNull()
                if (pick != null) {
                    _dailyCriticsPicksByMedia.update { it + (mediaFilter to pick) }
                    if (mediaFilter == MediaType.ALL || _dailyCriticsPick.value == null) {
                        _dailyCriticsPick.value = pick
                    }
                }
            }
            if (mediaFilter != MediaType.ALL && !_dailyCriticsPicksByMedia.value.containsKey(MediaType.ALL)) {
                launch {
                    val allPick = runCatching { homeSearchRepository.fetchDailyCriticsPick(tmdbKey, MediaType.ALL) }.getOrNull()
                    if (allPick != null) {
                        _dailyCriticsPicksByMedia.update { it + (MediaType.ALL to allPick) }
                        _dailyCriticsPick.value = allPick
                    }
                }
            }
            launch {
                val top10 = runCatching { homeSearchRepository.fetchTop10Today(mediaFilter, tmdbKey) }.getOrDefault(emptyList())
                _top10TodayItems.value = top10
            }
            launch {
                val providers = runCatching {
                    homeSearchRepository.fetchPopularStreamingProviders(effectiveRegion, tmdbKey)
                }.getOrDefault(emptyList())
                _streamingProviders.value = providers
                val activeId = _selectedStreamingProviderId.value?.takeIf { cur ->
                    providers.any { it.providerId == cur }
                } ?: providers.firstOrNull()?.providerId
                _selectedStreamingProviderId.value = activeId
                if (activeId != null) {
                    _isLoadingStreamingTitles.value = true
                    _streamingServiceTitles.value = runCatching {
                        homeSearchRepository.fetchStreamingServiceTitles(activeId, effectiveRegion, mediaFilter, tmdbKey)
                    }.getOrDefault(emptyList())
                    _isLoadingStreamingTitles.value = false
                }
            }
            launch {
                val rowKey = _selectedCuratedRowKey.value
                _isLoadingCuratedRow.value = true
                _curatedRowItems.value = runCatching {
                    homeSearchRepository.fetchCuratedDiscoverRow(rowKey, tmdbKey)
                }.getOrDefault(emptyList())
                _isLoadingCuratedRow.value = false
            }
            launch {
                val library = uiState.value.allMediaSummaries.ifEmpty {
                    repository.getAllMediaSummaries().firstOrNull().orEmpty()
                }
                val candidateSeed = library.filter { summary ->
                    val matchFilter = mediaFilter == MediaType.ALL || summary.mediaType == mediaFilter
                    val hasId = (summary.tmdbId ?: 0L) > 0L || (summary.anilistId ?: 0L) > 0L
                    matchFilter && hasId && ((summary.userRating ?: 0f) >= 7.5f || summary.isFavorite)
                }.sortedWith(
                    compareByDescending<MediaCardSummary> { it.isFavorite }
                        .thenByDescending { it.userRating ?: 0f }
                        .thenByDescending { it.lastUpdated }
                ).firstOrNull()
                _tasteMatchedSeed.value = candidateSeed
                _tasteMatchedItems.value = if (candidateSeed != null) {
                    runCatching { homeSearchRepository.fetchTasteMatchedPicks(candidateSeed, tmdbKey) }.getOrDefault(emptyList())
                } else emptyList()
            }
        }
    }
}

internal fun HomeViewModel.selectStreamingProviderImpl(providerId: Int, regionPref: String, mediaFilter: MediaType, tmdbApiKey: String? = null) {
    _selectedStreamingProviderId.value = providerId
    val effectiveRegion = if (regionPref.equals("AUTO", ignoreCase = true) || regionPref.isBlank()) {
        PreferenceManager.resolveEffectiveWatchRegion()
    } else {
        regionPref.trim().uppercase()
    }
    val tmdbKey = tmdbApiKey?.takeIf { it.isNotBlank() } ?: PreferenceManager.cachedTmdbApiKey
    viewModelScope.launch(Dispatchers.IO) {
        _isLoadingStreamingTitles.value = true
        try {
            _streamingServiceTitles.value = runCatching {
                homeSearchRepository.fetchStreamingServiceTitles(providerId, effectiveRegion, mediaFilter, tmdbKey)
            }.getOrDefault(emptyList())
        } finally {
            _isLoadingStreamingTitles.value = false
        }
    }
}

internal fun HomeViewModel.loadDailyCriticsPickForMediaImpl(mediaType: MediaType, tmdbApiKey: String? = null) {
    if (mediaType == MediaType.FANFICTION) return
    if (_dailyCriticsPicksByMedia.value.containsKey(mediaType)) return
    if (!inFlightCriticsPickMedia.add(mediaType)) return
    val tmdbKey = tmdbApiKey?.takeIf { it.isNotBlank() } ?: PreferenceManager.cachedTmdbApiKey
    viewModelScope.launch(Dispatchers.IO) {
        try {
            val pick = runCatching {
                homeSearchRepository.fetchDailyCriticsPick(tmdbKey, mediaType)
            }.getOrNull()
            if (pick != null) {
                _dailyCriticsPicksByMedia.update { it + (mediaType to pick) }
                if (mediaType == MediaType.ALL) {
                    _dailyCriticsPick.value = pick
                }
            }
        } finally {
            inFlightCriticsPickMedia.remove(mediaType)
        }
    }
}

internal fun HomeViewModel.selectCuratedRowImpl(rowKey: String, tmdbApiKey: String? = null) {
    _selectedCuratedRowKey.value = rowKey
    val tmdbKey = tmdbApiKey?.takeIf { it.isNotBlank() } ?: PreferenceManager.cachedTmdbApiKey
    viewModelScope.launch(Dispatchers.IO) {
        _isLoadingCuratedRow.value = true
        try {
            _curatedRowItems.value = runCatching {
                homeSearchRepository.fetchCuratedDiscoverRow(rowKey, tmdbKey)
            }.getOrDefault(emptyList())
        } finally {
            _isLoadingCuratedRow.value = false
        }
    }
}

internal fun HomeViewModel.swipeQueueKeyImpl(item: SearchResultItem): String =
    "${item.mediaType.name}_${item.tmdbId}_${item.anilistId}_${item.title.trim().lowercase()}"

internal fun HomeViewModel.skipSwipeQueueItemImpl(item: SearchResultItem) {
    _skippedSwipeKeys.value = _skippedSwipeKeys.value + swipeQueueKey(item)
}

internal fun HomeViewModel.unskipSwipeQueueItemImpl(item: SearchResultItem) {
    _skippedSwipeKeys.value = _skippedSwipeKeys.value - swipeQueueKey(item)
}

internal fun HomeViewModel.undoAddSwipeQueueItemImpl(item: SearchResultItem) {
    unskipSwipeQueueItem(item)
    viewModelScope.launch(Dispatchers.IO) {
        val existing = repository.findExistingMedia(
            anilistId = item.anilistId,
            malId = item.malId,
            tmdbId = item.tmdbId,
            vndbId = item.vndbId,
            igdbId = item.igdbId,
            steamAppId = item.steamAppId,
            openLibraryId = item.openLibraryId,
            hardcoverId = item.hardcoverId,
            isbn = item.isbn,
            comicVineId = item.comicVineId,
            metronId = item.metronId,
            fanficWorkId = item.fanficWorkId,
            fanficSourceUrl = item.fanficSourceUrl,
            title = item.title,
            mediaType = item.mediaType
        )
        if (existing != null &&
            existing.status == TrackingStatus.PLAN_TO_TRACK &&
            existing.currentProgress.toDouble() <= 0.0
        ) {
            repository.deleteMedia(existing)
        }
    }
}

internal fun HomeViewModel.buildSwipeQueueImpl(allMedia: List<MediaCardSummary>): List<SearchResultItem> {
    val skipped = _skippedSwipeKeys.value
    val combined = (_tasteMatchedItems.value + _top10TodayItems.value + _curatedRowItems.value + _streamingServiceTitles.value +
        _discoverShelves.value.values.flatMap { it.items })
    return combined
        .distinctBy { "${it.mediaType.name}_${it.title.trim().lowercase()}" }
        .filter { item ->
            swipeQueueKey(item) !in skipped && ArtworkModelResolver.findLibraryMatch(
                library = allMedia,
                mediaType = item.mediaType,
                anilistId = item.anilistId,
                malId = item.malId,
                tmdbId = item.tmdbId,
                openLibraryId = item.openLibraryId,
                title = item.title
            ) == null
        }
        .take(30)
}
