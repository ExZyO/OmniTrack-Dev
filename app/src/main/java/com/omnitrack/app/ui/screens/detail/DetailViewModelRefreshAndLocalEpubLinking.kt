package com.omnitrack.app.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.withTimeoutOrNull
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.SeasonMetaEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity
import com.omnitrack.app.data.fanfic.FanficParsedWork
import com.omnitrack.app.data.fanfic.FanficSiteEngine
import com.omnitrack.app.data.enrichment.AwardHonorItem
import com.omnitrack.app.data.enrichment.AwardWinnerEntry
import com.omnitrack.app.data.enrichment.BookEnrichmentSource
import com.omnitrack.app.data.enrichment.ComicEnrichmentSource
import com.omnitrack.app.data.enrichment.ComicIssueSeed
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.enrichment.GameEnrichmentSource
import com.omnitrack.app.data.enrichment.VisualNovelEnrichmentSource
import com.omnitrack.app.data.enrichment.WatchProviderBundle
import com.omnitrack.app.data.enrichment.WatchProvidersAndAwardsClient
import com.omnitrack.app.data.model.BookAuthorProfile
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.BookEditionItem
import com.omnitrack.app.data.model.BookEntryType
import com.omnitrack.app.data.model.BookFormat
import com.omnitrack.app.data.model.BookLiteraryForm
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.ComicEntryType
import com.omnitrack.app.data.model.ComicFormat
import com.omnitrack.app.data.model.ComicTrackingMode
import com.omnitrack.app.data.model.FanficSourceLink
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.data.model.canonicalizeFanficUrl
import com.omnitrack.app.data.model.decodeFanficMeta
import com.omnitrack.app.data.model.encodeFanficMeta
import com.omnitrack.app.data.model.GameCompletionTier
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.GameEntryType
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.NextAiringEpisode
import com.omnitrack.app.data.model.AnimeAiringSchedule
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.preferences.DetailSectionItem
import com.omnitrack.app.data.preferences.DetailsPageLayoutDefaults
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.heroRatingsCacheKey
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.data.sync.TrackerMetadataCodec
import com.omnitrack.app.data.sync.TrackerSyncEngine
import com.omnitrack.app.data.sync.TrackerSyncOutcome
import com.omnitrack.app.data.sync.TrackerTokenManager
import kotlinx.coroutines.Job
import com.omnitrack.app.ui.components.Episode
import com.omnitrack.app.ui.components.Season
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Collections
import com.omnitrack.app.data.model.AnimeTagItem
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.repository.DantotsuCommentsRepository
import com.omnitrack.app.ui.screens.detail.components.DiscussionComment
import com.omnitrack.app.ui.screens.detail.components.createSampleDiscussionComments
import com.omnitrack.app.ui.screens.detail.components.CastMember
import com.omnitrack.app.ui.screens.detail.components.CommunityReview
import com.omnitrack.app.ui.screens.detail.components.MediaTrailer
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import com.omnitrack.app.data.model.ExternalLinkItem

// Split from DetailViewModel.kt (pure move, no behaviour change). See review packet.

fun DetailViewModel.pullToRefreshDetails(
    context: android.content.Context,
    onFinished: (String?) -> Unit = {}
) {
    val current = uiState.value.item?.takeIf { it.id > 0L && !uiState.value.isPreviewMode } ?: return
    if (_isPullRefreshingDetails.value) return
    autoSyncTimestamps[current.id] = System.currentTimeMillis()
    viewModelScope.launch(Dispatchers.IO) {
        _isPullRefreshingDetails.value = true
        val updatedSources = mutableListOf<String>()
        try {
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
                ?: return@launch
            val live = repository.getMediaByIdOnce(current.id) ?: current

            // 1. Chimanew Live Bridge (force fresh query; skip unlinked custom entries)
            if ((live.mediaType == MediaType.MANGA || live.mediaType == MediaType.NOVEL) &&
                (!live.isCustomEntry || live.chimanewMangaId != null)
            ) {
                val chimanewChanged = runCatching {
                    com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncSingleItemFromInstalledChimanew(
                        context = context,
                        item = live,
                        repository = repository,
                        preferenceManager = prefs,
                        forceRefresh = true
                    )
                }.getOrDefault(false)
                if (chimanewChanged) updatedSources.add("Chimanew")
                val refreshed = repository.getMediaByIdOnce(live.id) ?: live
                val maxLoadedEp = _realEpisodes.value.maxOfOrNull { it.episodeNumber } ?: 0
                val shouldReloadSeries = chimanewChanged ||
                    _realSeasons.value.isEmpty() ||
                    (refreshed.mediaType == MediaType.MANGA && (refreshed.totalProgress ?: 0.0) > maxLoadedEp.toDouble())
                if (shouldReloadSeries) {
                    latestRoomItemCache[refreshed.id] = refreshed
                    enrichmentRepository.clearMangaSeriesCacheFor(refreshed)
                    enrichmentRepository.clearNovelSeriesCacheFor(refreshed)
                    SeriesContentMemoryCache.clearEpisodeCaches()
                    activeSeriesFetchKey = null
                    withContext(Dispatchers.Main) {
                        if (refreshed.mediaType == MediaType.MANGA) {
                            launchMangaSeriesFetch(refreshed)
                        } else if (refreshed.mediaType == MediaType.NOVEL) {
                            launchNovelSeriesFetch(refreshed)
                        }
                    }
                }
            }

            // 2. Moon+ Reader Pro (force fresh check if linked)
            if (live.mediaType == MediaType.NOVEL || live.mediaType == MediaType.BOOK) {
                val localSettings = prefs.localBooksSettings.first()
                val moonUri = localSettings.moonSyncFolderUri?.takeIf { it.isNotBlank() }
                if (moonUri != null && repository.getLocalEpubsForMediaOnce(live.id).isNotEmpty()) {
                    lastGlobalMoonAutoSyncMs = System.currentTimeMillis()
                    val res = runCatching {
                        com.omnitrack.app.data.localbooks.MoonReaderSyncParser.syncFromMoonFolder(
                            context = context,
                            folderUriString = moonUri,
                            repository = repository,
                            preferenceManager = prefs
                        )
                    }.getOrNull()
                    if (res != null && res.matchedBooks > 0) {
                        prefs.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                        updatedSources.add("Moon+ Reader")
                    }
                }
            }

            // 3. Connected Trackers
            if (live.mediaType == MediaType.MOVIE ||
                live.mediaType == MediaType.SHOW ||
                live.mediaType == MediaType.ANIME ||
                live.mediaType == MediaType.MANGA
            ) {
                val latestBeforeTracker = repository.getMediaByIdOnce(live.id) ?: live
                val trackerMsg = runCatching {
                    trackerSyncEngine?.syncSingleItemFromNuvioReturn(latestBeforeTracker)
                }.getOrNull()
                if (!trackerMsg.isNullOrBlank()) {
                    updatedSources.add("Trackers")
                    if (latestBeforeTracker.mediaType == MediaType.MANGA) {
                        val afterTracker = repository.getMediaByIdOnce(live.id) ?: latestBeforeTracker
                        latestRoomItemCache[afterTracker.id] = afterTracker
                        enrichmentRepository.clearMangaSeriesCacheFor(afterTracker)
                        SeriesContentMemoryCache.clearEpisodeCaches()
                        activeSeriesFetchKey = null
                        withContext(Dispatchers.Main) {
                            launchMangaSeriesFetch(afterTracker)
                        }
                    }
                }
            }
        } finally {
            _isPullRefreshingDetails.value = false
        }
        val msg = if (updatedSources.isNotEmpty()) {
            "Updated from ${updatedSources.distinct().joinToString(" & ")}"
        } else {
            "Up to date"
        }
        withContext(Dispatchers.Main) {
            onFinished(msg)
        }
    }
}

/**
 * Quietly checks for fresh updates when opening a library entry's Details page:
 * - Manga/Novel: pulls latest read chapter & total chapters from Chimanew's live bridge and reloads chapters if newly populated
 * - Novel/Book with local EPUBs: checks Moon+ Reader Pro progress (2-minute global cooldown)
 * - Movie/Show/Anime/Manga: checks connected trackers (Trakt/MDBList/AniList/MAL/SIMKL)
 * Throttled to once per 60 seconds per item to stay lightweight and quota-friendly.
 */

fun DetailViewModel.autoSyncOnDetailsOpen(context: android.content.Context) {
    val current = uiState.value.item?.takeIf { it.id > 0L && !uiState.value.isPreviewMode } ?: return
    val now = System.currentTimeMillis()
    val last = autoSyncTimestamps[current.id] ?: 0L
    if (now - last < 60_000L) return
    autoSyncTimestamps[current.id] = now

    viewModelScope.launch(Dispatchers.IO) {
        val prefs = preferenceManager
            ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            ?: return@launch
        val live = repository.getMediaByIdOnce(current.id) ?: current

        // 1. Chimanew Live Bridge check for Manga & Novels (skip unlinked custom entries)
        if ((live.mediaType == MediaType.MANGA || live.mediaType == MediaType.NOVEL) &&
            (!live.isCustomEntry || live.chimanewMangaId != null)
        ) {
            val chimanewChanged = runCatching {
                com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncSingleItemFromInstalledChimanew(
                    context = context,
                    item = live,
                    repository = repository,
                    preferenceManager = prefs,
                    forceRefresh = false
                )
            }.getOrDefault(false)
            val refreshed = repository.getMediaByIdOnce(live.id) ?: live
            val maxLoadedEp = _realEpisodes.value.maxOfOrNull { it.episodeNumber } ?: 0
            val prevTotal = live.totalProgress ?: 0.0
            val newTotal = refreshed.totalProgress ?: 0.0
            val fetchRunning = seriesFetchJob?.isActive == true
            val needsChapterReload = (newTotal > prevTotal) ||
                (!fetchRunning && (chimanewChanged ||
                    (refreshed.mediaType == MediaType.MANGA && newTotal > maxLoadedEp.toDouble())))
            if (needsChapterReload) {
                latestRoomItemCache[refreshed.id] = refreshed
                enrichmentRepository.clearMangaSeriesCacheFor(refreshed)
                enrichmentRepository.clearNovelSeriesCacheFor(refreshed)
                SeriesContentMemoryCache.clearEpisodeCaches()
                activeSeriesFetchKey = null
                withContext(Dispatchers.Main) {
                    if (refreshed.mediaType == MediaType.MANGA) {
                        launchMangaSeriesFetch(refreshed)
                    } else if (refreshed.mediaType == MediaType.NOVEL) {
                        launchNovelSeriesFetch(refreshed)
                    }
                }
            }
        }

        // 2. Moon+ Reader Pro check for Novels/Books with local EPUBs (2-minute global cooldown)
        if (live.mediaType == MediaType.NOVEL || live.mediaType == MediaType.BOOK) {
            val localSettings = prefs.localBooksSettings.first()
            val moonUri = localSettings.moonSyncFolderUri?.takeIf { it.isNotBlank() }
            if (moonUri != null &&
                now - lastGlobalMoonAutoSyncMs >= 120_000L &&
                repository.getLocalEpubsForMediaOnce(live.id).isNotEmpty()
            ) {
                lastGlobalMoonAutoSyncMs = now
                val res = runCatching {
                    com.omnitrack.app.data.localbooks.MoonReaderSyncParser.syncFromMoonFolder(
                        context = context,
                        folderUriString = moonUri,
                        repository = repository,
                        preferenceManager = prefs
                    )
                }.getOrNull()
                if (res != null && res.matchedBooks > 0) {
                    prefs.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                }
            }
        }

        // 3. Tracker check for Movies/Shows/Anime/Manga
        if (PreferenceManager.cachedTrackerAutoPullEnabled && (live.mediaType == MediaType.MOVIE ||
            live.mediaType == MediaType.SHOW ||
            live.mediaType == MediaType.ANIME ||
            live.mediaType == MediaType.MANGA)
        ) {
            val latestBeforeTracker = repository.getMediaByIdOnce(live.id) ?: live
            val trackerMsg = runCatching {
                trackerSyncEngine?.syncSingleItemFromNuvioReturn(latestBeforeTracker)
            }.getOrNull()
            if (!trackerMsg.isNullOrBlank() && latestBeforeTracker.mediaType == MediaType.MANGA) {
                val afterTracker = repository.getMediaByIdOnce(live.id) ?: latestBeforeTracker
                if ((afterTracker.totalProgress ?: 0.0) > 0.0 && _realSeasons.value.isEmpty()) {
                    latestRoomItemCache[afterTracker.id] = afterTracker
                    activeSeriesFetchKey = null
                    withContext(Dispatchers.Main) {
                        launchMangaSeriesFetch(afterTracker)
                    }
                }
            }
        }
    }
}

fun DetailViewModel.syncReturnFromExternalPlayer(onSynced: (String) -> Unit = {}) {
    if (!PreferenceManager.cachedTrackerAutoPullEnabled) return
    viewModelScope.launch(Dispatchers.IO) {
        val current = uiState.value.item?.takeIf { it.id > 0L } ?: return@launch
        val live = repository.getMediaByIdOnce(current.id) ?: current
        var msg = trackerSyncEngine?.syncSingleItemFromNuvioReturn(live)
        if (msg.isNullOrBlank()) {
            // Retry once after a short delay in case Nuvio's scrobble request was still in flight.
            kotlinx.coroutines.delay(3_500L)
            val retryLive = repository.getMediaByIdOnce(current.id) ?: live
            msg = trackerSyncEngine?.syncSingleItemFromNuvioReturn(retryLive)
        }
        if (!msg.isNullOrBlank()) {
            withContext(Dispatchers.Main) {
                onSynced(msg)
            }
        }
    }
}

fun DetailViewModel.syncReturnFromExternalReader(context: android.content.Context, onSynced: (String) -> Unit = {}) {
    viewModelScope.launch(Dispatchers.IO) {
        val prefs = preferenceManager
            ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            ?: return@launch
        val localSettings = prefs.localBooksSettings.first()
        val moonUri = localSettings.moonSyncFolderUri?.takeIf { it.isNotBlank() } ?: return@launch
        if (!localSettings.autoSyncOnReturn) return@launch
        val res = runCatching {
            com.omnitrack.app.data.localbooks.MoonReaderSyncParser.syncFromMoonFolder(
                context = context,
                folderUriString = moonUri,
                repository = repository,
                preferenceManager = prefs
            )
        }.getOrNull() ?: return@launch
        if (res.matchedBooks > 0) {
            prefs.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
            withContext(Dispatchers.Main) {
                onSynced("Synced reading progress from Moon+ Reader Pro")
            }
        }
    }
}

fun DetailViewModel.syncReturnFromChimanew(context: android.content.Context, onSynced: (String) -> Unit = {}) {
    viewModelScope.launch(Dispatchers.IO) {
        val current = uiState.value.item?.takeIf { it.id > 0L } ?: return@launch
        val prefs = preferenceManager
            ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            ?: return@launch
        val live = repository.getMediaByIdOnce(current.id) ?: current
        var changed = runCatching {
            com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncSingleItemFromInstalledChimanew(
                context = context,
                item = live,
                repository = repository,
                preferenceManager = prefs,
                forceRefresh = true
            )
        }.getOrDefault(false)
        if (!changed) {
            kotlinx.coroutines.delay(1_500L)
            val retryLive = repository.getMediaByIdOnce(current.id) ?: live
            changed = runCatching {
                com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncSingleItemFromInstalledChimanew(
                    context = context,
                    item = retryLive,
                    repository = repository,
                    preferenceManager = prefs,
                    forceRefresh = true
                )
            }.getOrDefault(false)
        }
        val refreshed = repository.getMediaByIdOnce(current.id) ?: live
        val maxLoadedEp = _realEpisodes.value.maxOfOrNull { it.episodeNumber } ?: 0
        if (changed || _realEpisodes.value.isEmpty() || (refreshed.totalProgress ?: 0.0) > maxLoadedEp.toDouble()) {
            latestRoomItemCache[refreshed.id] = refreshed
            enrichmentRepository.clearMangaSeriesCacheFor(refreshed)
            enrichmentRepository.clearNovelSeriesCacheFor(refreshed)
            SeriesContentMemoryCache.clearEpisodeCaches()
            activeSeriesFetchKey = null
            withContext(Dispatchers.Main) {
                if (refreshed.mediaType == MediaType.MANGA) {
                    launchMangaSeriesFetch(refreshed)
                } else if (refreshed.mediaType == MediaType.NOVEL) {
                    launchNovelSeriesFetch(refreshed)
                }
            }
        }
        if (changed) {
            withContext(Dispatchers.Main) {
                onSynced("Synced progress from Chimanew")
            }
        }
    }
}

suspend fun DetailViewModel.searchOnlineMetadataForLocalEpub(
    query: String,
    scope: String = "ALL",
    onPartialResults: ((List<com.omnitrack.app.data.search.SearchResultItem>) -> Unit)? = null
): List<com.omnitrack.app.data.search.SearchResultItem> = withContext(Dispatchers.IO) {
    val trimmed = query.trim()
    if (trimmed.length < 2) return@withContext emptyList()
    val searchRepo = com.omnitrack.app.data.search.OmniSearchRepository()
    val mergeLock = Any()
    var latestNovels = emptyList<com.omnitrack.app.data.search.SearchResultItem>()
    var latestBooks = emptyList<com.omnitrack.app.data.search.SearchResultItem>()
    fun merged(): List<com.omnitrack.app.data.search.SearchResultItem> = synchronized(mergeLock) {
        (latestNovels + latestBooks)
            .distinctBy { "${it.mediaType.name}_${it.title.trim().lowercase()}_${it.sourceProvider}" }
    }
    val completed = withTimeoutOrNull(6_000L) {
        val targetFilter: MediaType? = when (scope.uppercase()) {
            "BOOK" -> MediaType.BOOK
            "LN", "WN", "NOVEL" -> MediaType.NOVEL
            "ANIME" -> MediaType.ANIME
            "MANGA" -> MediaType.MANGA
            "MOVIE" -> MediaType.MOVIE
            "SHOW" -> MediaType.SHOW
            "GAME" -> MediaType.GAME
            "VN", "VISUAL_NOVEL" -> MediaType.VISUAL_NOVEL
            "COMIC" -> MediaType.COMIC
            else -> null
        }
        if (targetFilter != null) {
            runCatching {
                searchRepo.searchAll(
                    query = trimmed,
                    filter = targetFilter,
                    onPartialResults = { partial ->
                        synchronized(mergeLock) {
                            if (targetFilter == MediaType.BOOK) latestBooks = partial
                            else latestNovels = partial
                        }
                        onPartialResults?.invoke(merged())
                    }
                )
            }.getOrDefault(emptyList())
        } else {
            coroutineScope {
                val novelsDef = async {
                    runCatching {
                        searchRepo.searchAll(
                            query = trimmed,
                            filter = MediaType.NOVEL,
                            onPartialResults = { partial ->
                                synchronized(mergeLock) { latestNovels = partial }
                                onPartialResults?.invoke(merged())
                            }
                        )
                    }.getOrDefault(emptyList())
                }
                val booksDef = async {
                    runCatching {
                        searchRepo.searchAll(
                            query = trimmed,
                            filter = MediaType.BOOK,
                            onPartialResults = { partial ->
                                synchronized(mergeLock) { latestBooks = partial }
                                onPartialResults?.invoke(merged())
                            }
                        )
                    }.getOrDefault(emptyList())
                }
                val n = novelsDef.await()
                val b = booksDef.await()
                synchronized(mergeLock) {
                    latestNovels = n
                    latestBooks = b
                }
                merged()
            }
        }
    }
    completed ?: merged()
}

fun DetailViewModel.applyOnlineMatchToCustomEntry(
    result: com.omnitrack.app.data.search.SearchResultItem,
    keepCustomDetails: Boolean,
    onDone: () -> Unit = {}
) {
    viewModelScope.launch(Dispatchers.IO) {
        val current = uiState.value.item?.takeIf { it.id > 0L } ?: return@launch
        val live = repository.getMediaByIdOnce(current.id) ?: current
        val prefs = preferenceManager
            ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
        val useArtPriority = prefs?.localBooksSettings?.firstOrNull()?.useArtworkPriorityForLocalBooks ?: true
        val updated = applyCustomEntryOnlineMatch(
            live = live,
            result = result,
            keepCustomDetails = keepCustomDetails,
            useArtPriority = useArtPriority
        )
        val shouldLockCustomTotal = keepCustomDetails && ((live.totalProgress ?: 0.0) > 0.0 || live.id in PreferenceManager.cachedManualTotalProgressIds)
        PreferenceManager.cachedManualTotalProgressIds = if (shouldLockCustomTotal) {
            PreferenceManager.cachedManualTotalProgressIds + updated.id
        } else {
            PreferenceManager.cachedManualTotalProgressIds - updated.id
        }
        prefs?.setManualTotalProgressLocked(updated.id, shouldLockCustomTotal)

        DetailAuxMemoryCache.cache.remove("id_${updated.id}")
        DetailAuxMemoryCache.getCacheKey(live)?.let { DetailAuxMemoryCache.cache.remove(it) }
        SeriesContentMemoryCache.clearEpisodeCaches()
        enrichmentRepository.clearMangaSeriesCacheFor(live)
        enrichmentRepository.clearMangaSeriesCacheFor(updated)
        enrichmentRepository.clearNovelSeriesCacheFor(live)
        enrichmentRepository.clearNovelSeriesCacheFor(updated)
        loadedAuxKeys.removeAll { it.startsWith("${updated.id}_") }
        enrichedKeys.remove("id_${updated.id}")
        activeSeriesFetchKey = null

        repository.updateMedia(updated)
        latestRoomItemCache[updated.id] = updated
        updatePreviewEntity { updated }
        loadRecommendationsAndReviews(updated, force = true)
        maybeEnrich(updated, force = true)
        withContext(Dispatchers.Main) { onDone() }
    }
}

fun DetailViewModel.applyOnlineMetadataToLocalEntry(
    result: com.omnitrack.app.data.search.SearchResultItem,
    onDone: () -> Unit = {}
) {
    viewModelScope.launch(Dispatchers.IO) {
        val current = uiState.value.item?.takeIf { it.id > 0L } ?: return@launch
        val live = repository.getMediaByIdOnce(current.id) ?: current
        val prefs = preferenceManager
            ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
        val useArtPriority = prefs?.localBooksSettings?.firstOrNull()?.useArtworkPriorityForLocalBooks ?: true
        val resolvedCover = if (useArtPriority && result.coverUrl.isNotBlank()) {
            result.coverUrl
        } else {
            live.coverUrl.ifBlank { result.coverUrl }
        }
        val nextMediaType = if (result.mediaType == MediaType.BOOK || result.mediaType == MediaType.NOVEL) {
            result.mediaType
        } else {
            live.mediaType
        }
        val updated = live.copy(
            title = result.title.ifBlank { live.title },
            nativeTitle = result.nativeTitle,
            mediaType = nextMediaType,
            synopsis = result.synopsis?.takeIf { it.isNotBlank() },
            coverUrl = resolvedCover,
            bannerUrl = result.bannerUrl,
            customCoverPath = null,
            customBannerPath = null,
            clearartUrl = null,
            releaseYear = result.releaseYear,
            communityScore = result.communityScore,
            totalProgress = result.totalProgress,
            bookAuthor = result.bookAuthor,
            isbn = result.isbn,
            platform = result.platform,
            originCountry = result.originCountry,
            anilistId = result.anilistId,
            malId = result.malId,
            bangumiId = result.bangumiId,
            hardcoverId = result.hardcoverId,
            openLibraryId = result.openLibraryId,
            mangaUpdatesId = result.mangaUpdatesId,
            tmdbId = result.tmdbId,
            imdbId = result.imdbId,
            searchAliases = result.searchAliases,
            isCustomEntry = false,
            lastUpdated = System.currentTimeMillis()
        )
        // Evict all stale caches & reset aux flows so the Details page refreshes cleanly
        DetailAuxMemoryCache.cache.remove("id_${updated.id}")
        DetailAuxMemoryCache.getCacheKey(live)?.let { DetailAuxMemoryCache.cache.remove(it) }
        live.anilistId?.let { DetailAuxMemoryCache.cache.remove("anilist_${live.mediaType}_$it") }
        live.malId?.let { DetailAuxMemoryCache.cache.remove("mal_${live.mediaType}_$it") }
        SeriesContentMemoryCache.clearEpisodeCaches()
        enrichmentRepository.clearNovelSeriesCacheFor(live)
        enrichmentRepository.clearNovelSeriesCacheFor(updated)
        loadedAuxKeys.removeAll { it.startsWith("${updated.id}_") }
        enrichedKeys.remove("id_${updated.id}")
        activeSeriesFetchKey = null

        _englishTitle.value = null
        _romajiTitle.value = null
        _bookDetailMeta.value = BookDetailMeta()
        _novelDetailMeta.value = NovelDetailMeta()
        _tags.value = emptyList()
        _companies.value = emptyList()
        _reviews.value = emptyList()
        _recommendations.value = emptyList()
        _animeCharacters.value = emptyList()
        _animeStaff.value = emptyList()
        _animeRelations.value = emptyList()
        _externalLinks.value = emptyList()
        _heroClearLogoUrl.value = null
        _realSeasons.value = emptyList()
        _episodesBySeason.value = emptyMap()
        _realEpisodes.value = emptyList()
        _discussionComments.value = emptyList()
        _activeDiscussionAniListId.value = null

        repository.updateMedia(updated)
        latestRoomItemCache[updated.id] = updated
        updatePreviewEntity { updated }
        loadRecommendationsAndReviews(updated, force = true)
        if (useArtPriority) {
            maybeEnrich(updated, force = true)
        }
        // Goodreads auto-complete (and some book search feeds) return truncated "..." snippets.
        // Upgrade the synopsis quietly from full book sources (OpenLibrary / Hardcover / Wikipedia / Apple Books)
        // for both BOOK and NOVEL linked entries whenever the linked synopsis is blank or truncated.
        val linkedSyn = updated.synopsis?.trim().orEmpty()
        if (linkedSyn.isBlank() || linkedSyn.endsWith("...") || linkedSyn.endsWith("\u2026")) {
            viewModelScope.launch(Dispatchers.IO) {
                val effectiveTmdbKey = prefs?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                    ?: PreferenceManager.cachedTmdbApiKey.trim()
                val bookData = runCatching {
                    bookEnrichmentSource.fetchFullBookData(
                        item = updated,
                        hardcoverToken = com.omnitrack.app.data.sync.TrackerTokenManager.cachedHardcoverToken,
                        tmdbApiKey = effectiveTmdbKey
                    )
                }.getOrNull()
                val fullSyn = bookData?.synopsis?.trim().orEmpty()
                val fullIsClean = fullSyn.isNotBlank() && !fullSyn.endsWith("...") && !fullSyn.endsWith("\u2026")
                if (fullSyn.isNotBlank() && (fullIsClean || fullSyn.length > linkedSyn.length + 20)) {
                    val fresh = repository.getMediaByIdOnce(updated.id) ?: return@launch
                    val freshSyn = fresh.synopsis?.trim().orEmpty()
                    val freshTruncated = freshSyn.isBlank() || freshSyn.endsWith("...") || freshSyn.endsWith("\u2026")
                    if (freshTruncated || fullSyn.length > freshSyn.length + 20) {
                        val repaired = fresh.copy(synopsis = fullSyn)
                        repository.updateMedia(repaired)
                        latestRoomItemCache[repaired.id] = repaired
                    }
                }
            }
        }
        withContext(Dispatchers.Main) {
            onDone()
        }
    }
}

fun DetailViewModel.assignLocalEpubToVolume(epubUri: String, volumeNumber: Int?) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
        val all = repository.getLocalEpubsForMediaOnce(mediaId)
        val target = all.firstOrNull { it.uri == epubUri } ?: return@launch
        val toUpsert = mutableListOf<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
        if (volumeNumber != null && volumeNumber > 0) {
            all.filter { it.uri != epubUri && it.volumeNumber == volumeNumber }.forEach { other ->
                toUpsert.add(other.copy(volumeNumber = null))
            }
            toUpsert.add(
                target.copy(
                    volumeNumber = volumeNumber,
                    volumeLabel = target.volumeLabel?.takeIf { it.isNotBlank() } ?: "Vol. $volumeNumber",
                    volumeSortKey = volumeNumber.toFloat()
                )
            )
        } else {
            toUpsert.add(target.copy(volumeNumber = null))
        }
        repository.upsertLocalEpubs(toUpsert)
    }
}

fun DetailViewModel.manuallyLinkSingleEpubToVolume(
    context: android.content.Context,
    uri: android.net.Uri,
    volumeNumber: Int,
    onDone: (Boolean) -> Unit = {}
) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) {
            withContext(Dispatchers.Main) { onDone(false) }
            return@launch
        }
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val parsed = com.omnitrack.app.data.localbooks.LocalEpubScanner.parseManualEpubForMedia(
            context = context,
            uri = uri,
            mediaId = mediaId
        )
        if (parsed == null) {
            withContext(Dispatchers.Main) { onDone(false) }
            return@launch
        }
        val existing = repository.getLocalEpubsForMediaOnce(mediaId)
        val toUpsert = mutableListOf<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
        existing.filter { it.uri != parsed.uri && it.volumeNumber == volumeNumber }.forEach { other ->
            toUpsert.add(other.copy(volumeNumber = null))
        }
        toUpsert.add(
            parsed.copy(
                volumeNumber = volumeNumber,
                volumeLabel = "Vol. $volumeNumber",
                volumeSortKey = volumeNumber.toFloat()
            )
        )
        repository.upsertLocalEpubs(toUpsert)
        val live = repository.getMediaByIdOnce(mediaId)
        if (live != null && live.localEpubUri.isNullOrBlank()) {
            val updated = live.copy(
                localEpubUri = parsed.uri,
                coverUrl = live.coverUrl.ifBlank { parsed.coverPath.orEmpty() },
                lastUpdated = System.currentTimeMillis()
            )
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
        }
        withContext(Dispatchers.Main) { onDone(true) }
    }
}
