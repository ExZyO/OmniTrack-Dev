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
import com.omnitrack.app.data.db.entity.isCustomOnlyEntry
import com.omnitrack.app.util.AppLogger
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

fun DetailViewModel.updateExcludedArtSources(sources: Set<String>) {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        val serialized = sources
            .map { it.trim().uppercase() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .joinToString(",")
            .takeIf { it.isNotBlank() }
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            repository.updateMedia(latest.copy(excludedArtSources = serialized))
        }
        updatePreviewEntity { it.copy(excludedArtSources = serialized) }
    }
}

internal fun DetailViewModel.scheduleDebouncedAutoPush(updated: MediaItemEntity) {
    if (updated.id <= 0L) return
    if (!PreferenceManager.cachedTrackerAutoPushEnabled) return
    debouncedSyncJob?.cancel()
    debouncedSyncJob = viewModelScope.launch(Dispatchers.IO) {
        delay(1500L)
        val engine = trackerSyncEngine ?: return@launch
        val outcomes = engine.pushItemToTrackers(updated, null)
        val retryableFailed = outcomes.filter { o ->
            !o.success &&
                o.trackerKey != "NONE" &&
                o.httpCode !in setOf(400, 401, 403, 404, 422)
        }.map { it.trackerKey }
        if (retryableFailed.isNotEmpty()) {
            engine.enqueueFullSync(updated, retryableFailed)
        }
    }
}

fun DetailViewModel.updateRating(rating: Float?) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        val item = if (mediaId > 0L) {
            repository.getMediaByIdOnce(mediaId)
        } else null
        val target = item ?: uiState.value.item ?: return@launch
        val updated = target.copy(userRating = rating, lastUpdated = System.currentTimeMillis())
        if (updated.id > 0L) {
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            scheduleDebouncedAutoPush(updated)
        }
        updatePreviewEntity { updated }
    }
}

fun DetailViewModel.updateStatus(
    status: TrackingStatus,
    onSyncResult: ((List<TrackerSyncOutcome>) -> Unit)? = null
) {
    viewModelScope.launch(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val mediaId = ensureLibraryMediaId()
        val live = if (mediaId > 0L) repository.getMediaByIdOnce(mediaId) else null
        val target = live ?: uiState.value.item ?: return@launch
        val nextStarted = target.startedAtMs ?: if (status == TrackingStatus.IN_PROGRESS) now else null
        val nextFinished = target.finishedAtMs ?: if (status == TrackingStatus.COMPLETED) now else null
        val updated = target.copy(
            status = status,
            startedAtMs = nextStarted,
            finishedAtMs = nextFinished,
            lastUpdated = now
        )
        if (updated.id > 0L) {
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
        }
        updatePreviewEntity { updated }

        // Push to unlocked trackers automatically; queue any offline/transient failures for auto-retry
        val engine = trackerSyncEngine
        if (engine != null && updated.id > 0L) {
            val outcomes = engine.pushItemToTrackers(updated, targetTrackerKey = null)
            val retryableFailed = outcomes.filter { o ->
                !o.success &&
                    o.trackerKey != "NONE" &&
                    o.httpCode !in setOf(400, 401, 403, 404, 422)
            }.map { it.trackerKey }
            if (retryableFailed.isNotEmpty()) {
                engine.enqueueFullSync(updated, retryableFailed)
            }
            if (onSyncResult != null) {
                withContext(Dispatchers.Main) { onSyncResult(outcomes) }
            }
        }
    }
}

fun DetailViewModel.updatePersonalLog(
    notes: String?,
    isFavorite: Boolean,
    startedAtMs: Long?,
    finishedAtMs: Long?,
    rewatchCount: Int
) {
    viewModelScope.launch(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val mediaId = ensureLibraryMediaId()
        val target = (if (mediaId > 0L) repository.getMediaByIdOnce(mediaId) else null)
            ?: uiState.value.item ?: return@launch
        val cleanNote = notes?.trim()?.takeIf { it.isNotEmpty() }
        val updated = target.copy(
            personalNotes = cleanNote,
            anilistNotes = cleanNote?.take(2000),
            malComments = cleanNote?.take(1000),
            bangumiComment = cleanNote?.take(380),
            simklMemo = cleanNote?.take(140),
            isFavorite = isFavorite,
            anilistFavorite = isFavorite,
            startedAtMs = startedAtMs,
            finishedAtMs = finishedAtMs,
            rewatchCount = rewatchCount.coerceAtLeast(0),
            malRewatches = rewatchCount.coerceAtLeast(0),
            lastUpdated = now
        )
        if (updated.id > 0L) {
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            scheduleDebouncedAutoPush(updated)
        }
        updatePreviewEntity { updated }
    }
}

fun DetailViewModel.updatePlatform(platform: String) {
    viewModelScope.launch {
        val item = uiState.value.item ?: return@launch
        repository.updateMedia(item.copy(platform = platform))
    }
}

fun DetailViewModel.updateMediaItem(item: MediaItemEntity, triggerAutoPush: Boolean = true) {
    viewModelScope.launch(Dispatchers.IO) {
        val withTs = item.copy(lastUpdated = System.currentTimeMillis())
        if (withTs.id > 0L) {
            repository.updateMedia(withTs)
            latestRoomItemCache[withTs.id] = withTs
            if (triggerAutoPush) scheduleDebouncedAutoPush(withTs)
        }
        updatePreviewEntity { withTs }
    }
}

fun DetailViewModel.dismissPendingTrackerCover() {
    _pendingTrackerCoverUrl.value = null
}

fun DetailViewModel.acceptPendingTrackerCover() {
    val url = _pendingTrackerCoverUrl.value?.takeIf { it.isNotBlank() } ?: return
    _pendingTrackerCoverUrl.value = null
    viewModelScope.launch(Dispatchers.IO) {
        val cur = uiState.value.item ?: _previewItem.value ?: return@launch
        val live = if (cur.id > 0L) (repository.getMediaByIdOnce(cur.id) ?: cur) else cur
        val updated = live.copy(
            coverUrl = live.coverUrl.ifBlank { url },
            customCoverPath = if (live.coverUrl.isNotBlank()) url else null,
            lastUpdated = System.currentTimeMillis()
        )
        if (updated.id > 0L) {
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
        }
        updatePreviewEntity { updated }
    }
}

/**
 * Called when the user binds or edits tracker IDs in MultiTrackerSheet.
 * Keeps the local book title untouched, automatically triggers multi-tracker metadata
 * enrichment (Hardcover, OpenLibrary, AniList, etc.), and offers a small clean cover prompt
 * if an online cover differs from the current cover.
 */

fun DetailViewModel.onManualTrackerBound(updated: MediaItemEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val prev = if (updated.id > 0L) (repository.getMediaByIdOnce(updated.id) ?: uiState.value.item) else uiState.value.item
        val trackerNewlyBound = if (prev == null) false else when {
            updated.hardcoverId != null && updated.hardcoverId != prev.hardcoverId -> true
            updated.anilistId != null && updated.anilistId != prev.anilistId -> true
            updated.malId != null && updated.malId != prev.malId -> true
            updated.openLibraryId != null && updated.openLibraryId != prev.openLibraryId -> true
            updated.bangumiId != null && updated.bangumiId != prev.bangumiId -> true
            updated.tmdbId != null && updated.tmdbId != prev.tmdbId -> true
            updated.imdbId != null && updated.imdbId != prev.imdbId -> true
            updated.vndbId != null && updated.vndbId != prev.vndbId -> true
            updated.igdbId != null && updated.igdbId != prev.igdbId -> true
            updated.steamAppId != null && updated.steamAppId != prev.steamAppId -> true
            updated.comicVineId != null && updated.comicVineId != prev.comicVineId -> true
            else -> false
        }

        val saved = updated.copy(
            title = prev?.title?.takeIf { it.isNotBlank() } ?: updated.title,
            isCustomEntry = if (trackerNewlyBound) false else updated.isCustomEntry,
            lastUpdated = System.currentTimeMillis()
        )
        if (saved.id > 0L) {
            repository.updateMedia(saved)
            latestRoomItemCache[saved.id] = saved
            scheduleDebouncedAutoPush(saved)
        }
        updatePreviewEntity { saved }

        if (trackerNewlyBound) {
            promptCoverOnNextBookEnrich = true
            DetailAuxMemoryCache.cache.remove("id_${saved.id}")
            loadedAuxKeys.removeAll { it.startsWith("${saved.id}_") }
            enrichedKeys.remove("id_${saved.id}")
            loadRecommendationsAndReviews(saved, force = true)
            maybeEnrich(saved, force = true)
        }
    }
}

fun DetailViewModel.pushToTracker(
    itemOverride: MediaItemEntity? = null,
    targetTrackerKey: String? = null,
    selectedTrackerKeys: Set<String>? = null,
    onResult: (List<TrackerSyncOutcome>) -> Unit
) {
    viewModelScope.launch(Dispatchers.IO) {
        val base = itemOverride ?: uiState.value.item ?: return@launch
        val saved = if (base.id > 0L) {
            repository.updateMedia(base)
            latestRoomItemCache[base.id] = base
            base
        } else {
            base
        }
        val outcomes = trackerSyncEngine?.pushItemToTrackers(saved, targetTrackerKey, selectedTrackerKeys)
            ?: listOf(TrackerSyncOutcome("NONE", false, null, "Sync engine unavailable"))
        if (saved.id > 0L) {
            repository.getMediaByIdOnce(saved.id)?.let { refreshed ->
                latestRoomItemCache[saved.id] = refreshed
                updatePreviewEntity { refreshed }
            }
        }
        withContext(Dispatchers.Main) { onResult(outcomes) }
    }
}

fun DetailViewModel.pullFromTracker(
    trackerKey: String,
    itemOverride: MediaItemEntity? = null,
    onResult: (MediaItemEntity?, TrackerSyncOutcome) -> Unit
) {
    viewModelScope.launch(Dispatchers.IO) {
        val base = itemOverride ?: uiState.value.item ?: return@launch
        val (updated, outcome) = trackerSyncEngine?.pullFromTracker(trackerKey, base)
            ?: (null to TrackerSyncOutcome(trackerKey, false, null, "Sync engine unavailable"))
        if (updated != null && updated.id > 0L) {
            latestRoomItemCache[updated.id] = updated
            updatePreviewEntity { updated }
        }
        withContext(Dispatchers.Main) { onResult(updated, outcome) }
    }
}

fun DetailViewModel.refreshTrackerSnapshots(
    trackerKeys: List<String>,
    itemOverride: MediaItemEntity? = null
) {
    viewModelScope.launch(Dispatchers.IO) {
        val base = itemOverride ?: uiState.value.item ?: return@launch
        val engine = trackerSyncEngine ?: return@launch
        val currentMap = TrackerMetadataCodec.decodeMatchedSnapshots(base.matchedTrackerMetaJson).toMutableMap()
        var anyUpdated = false
        coroutineScope {
            trackerKeys.distinct().map { key ->
                async {
                    val snap = engine.fetchMatchedTrackerSnapshot(key, base)
                    if (snap != null) {
                        currentMap[key.uppercase()] = snap
                        anyUpdated = true
                    }
                }
            }.awaitAll()
        }
        if (anyUpdated) {
            val latest = if (base.id > 0L) repository.getMediaByIdOnce(base.id) ?: base else base
            val encoded = TrackerMetadataCodec.encodeMatchedSnapshots(currentMap)
            val updated = latest.copy(matchedTrackerMetaJson = encoded)
            if (updated.id > 0L) {
                repository.updateMedia(updated)
                latestRoomItemCache[updated.id] = updated
            }
            updatePreviewEntity { it.copy(matchedTrackerMetaJson = encoded) }
        }
    }
}

fun DetailViewModel.deleteFromRemoteTracker(
    trackerKey: String,
    alsoDeleteLocal: Boolean,
    unlinkItem: MediaItemEntity,
    onResult: (TrackerSyncOutcome, Boolean) -> Unit
) {
    viewModelScope.launch(Dispatchers.IO) {
        val engine = trackerSyncEngine ?: return@launch
        val base = uiState.value.item ?: unlinkItem
        val outcome = engine.deleteRemoteEntry(trackerKey, base)
        if (alsoDeleteLocal && outcome.success) {
            if (base.id > 0L) {
                val detachedSource = unlinkItem.copy(matchedTrackerMetaJson = TrackerMetadataCodec.encodeMatchedSnapshots(
                    TrackerMetadataCodec.decodeMatchedSnapshots(unlinkItem.matchedTrackerMetaJson).toMutableMap().apply { remove(trackerKey) }
                ))
                val previewCopy = buildDetachedPreviewCopy(detachedSource)
                val oldIdKey = DetailAuxMemoryCache.getCacheKey(base.id)
                val previewKey = DetailAuxMemoryCache.getCacheKey(previewCopy)
                if (oldIdKey != null && previewKey != null && !DetailAuxMemoryCache.cache.containsKey(previewKey)) {
                    DetailAuxMemoryCache.cache[oldIdKey]?.let { DetailAuxMemoryCache.cache[previewKey] = it }
                }
                if (_realSeasons.value.isNotEmpty() || _realEpisodes.value.isNotEmpty()) {
                    activeSeriesFetchKey = "${previewCopy.mediaType}_${previewCopy.anilistId ?: previewCopy.malId ?: previewCopy.tmdbId ?: "${previewCopy.platform ?: ""}_${previewCopy.title.lowercase().trim()}"}"
                }
                withContext(Dispatchers.Main) {
                    skipTransitionArmForId = -1L
                    lastLoadedLibraryId = -1L
                    EphemeralPreviewHolder.previewItem = previewCopy
                    _previewItem.value = previewCopy
                    _previewStack.value = listOf(previewCopy)
                    _mediaId.value = -1L
                }
                latestRoomItemCache.remove(base.id)
                latestEpisodeProgressCache.remove(base.id)
                latestVnRoutesCache.remove(base.id)
                latestGameEntriesCache.remove(base.id)
                repository.deleteMediaById(base.id)
            }
            withContext(Dispatchers.Main) { onResult(outcome, true) }
        } else {
            // Unlink locally cleanly even if already removed upstream
            if (unlinkItem.id > 0L) {
                repository.updateMedia(unlinkItem)
                latestRoomItemCache[unlinkItem.id] = unlinkItem
            }
            updatePreviewEntity { unlinkItem }
            withContext(Dispatchers.Main) { onResult(outcome, false) }
        }
    }
}

fun DetailViewModel.updateBannerFraming(focalX: Float, focalY: Float, zoom: Float) {
    val fx = focalX.coerceIn(-1f, 1f)
    val fy = focalY.coerceIn(-1f, 1f)
    val z = zoom.coerceIn(1f, 2.5f)
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        if (item.id > 0L) {
            repository.updateBannerFraming(item.id, fx, fy, z)
        }
        updatePreviewEntity { it.copy(bannerFocalX = fx, bannerFocalY = fy, bannerZoom = z) }
    }
}

fun DetailViewModel.updateCustomEntryDetails(updated: MediaItemEntity) {
    viewModelScope.launch {
        val prev = if (updated.id > 0L) repository.getMediaByIdOnce(updated.id) else _previewItem.value
        val withTs = updated.copy(lastUpdated = System.currentTimeMillis())
        if (withTs.id > 0L) {
            repository.updateMedia(withTs)
            latestRoomItemCache[withTs.id] = withTs
        }
        updatePreviewEntity { withTs }
        // Breadcrumb: field NAMES only, never values/titles/usernames.
        val changedFields = buildList {
            if (prev?.title != withTs.title) add("title")
            if (prev?.totalProgress != withTs.totalProgress) add("total")
            if (prev?.currentProgress != withTs.currentProgress) add("progress")
            if (prev?.synopsis != withTs.synopsis) add("synopsis")
            if (prev?.coverUrl != withTs.coverUrl) add("cover")
            if (prev?.isCustomEntry != withTs.isCustomEntry) add("protection")
        }
        AppLogger.i(
            "OmniTrack-Edit",
            "editSave fields=${changedFields.joinToString(",")} protected=${withTs.isCustomEntry} customOnly=${withTs.isCustomOnlyEntry()}"
        )
        val totalChanged = prev != null && prev.totalProgress != withTs.totalProgress
        val protectionTurnedOff = prev?.isCustomEntry == true && !withTs.isCustomEntry
        if ((totalChanged || withTs.isCustomEntry || protectionTurnedOff) && withTs.id > 0L) {
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            // Lock also when user clears total to blank/unknown (e.g. ongoing manga
            // showing latest chapter as total) so enrichment cannot refill it.
            // Preserve an existing cleared-total lock on later edits; only an
            // explicit Manual Protection off (without a total change) unlocks.
            val alreadyLocked = withTs.id in PreferenceManager.cachedManualTotalProgressIds
            val shouldLock = when {
                protectionTurnedOff && !totalChanged -> false
                totalChanged -> true
                else -> alreadyLocked || (withTs.totalProgress ?: 0.0) > 0.0
            }
            PreferenceManager.cachedManualTotalProgressIds = if (shouldLock) {
                PreferenceManager.cachedManualTotalProgressIds + withTs.id
            } else {
                PreferenceManager.cachedManualTotalProgressIds - withTs.id
            }
            prefs?.setManualTotalProgressLocked(withTs.id, shouldLock)
        }
        val progressOrTitleChanged = prev == null ||
            prev.totalProgress != withTs.totalProgress ||
            prev.currentProgress != withTs.currentProgress ||
            prev.title != withTs.title ||
            prev.platform != withTs.platform
        withContext(Dispatchers.IO) {
            refreshSiblingSeasonBridge()
            if (progressOrTitleChanged) {
                SeriesContentMemoryCache.clearEpisodeCaches()
                prev?.let { enrichmentRepository.clearMangaSeriesCacheFor(it) }
                enrichmentRepository.clearMangaSeriesCacheFor(withTs)
                prev?.let { enrichmentRepository.clearNovelSeriesCacheFor(it) }
                enrichmentRepository.clearNovelSeriesCacheFor(withTs)
                activeSeriesFetchKey = null
                loadedAuxKeys.removeAll { it.startsWith("${withTs.id}_") }
                if (withTs.isCustomOnlyEntry()) {
                    if (withTs.mediaType == MediaType.NOVEL || withTs.mediaType == MediaType.MANGA) {
                        withContext(Dispatchers.Main) {
                            populateLocalCustomSeries(withTs)
                        }
                    }
                } else {
                    when (withTs.mediaType) {
                        MediaType.NOVEL -> launchNovelSeriesFetch(withTs)
                        MediaType.MANGA -> launchMangaSeriesFetch(withTs)
                        else -> Unit
                    }
                }
            }
            // Editing must never blank detail sections, for ANY media type:
            // reload aux/enrichment when external metadata sources remain.
            // Also heals entries blanked by the old whole-record gate.
            if (!withTs.isCustomOnlyEntry()) {
                withContext(Dispatchers.Main) {
                    loadRecommendationsAndReviews(withTs)
                    maybeEnrich(withTs)
                }
            }
        }
    }
}

fun DetailViewModel.forceMatchAndEnrich() {
    val current = _previewItem.value ?: uiState.value.item ?: return
    activeSeriesFetchKey = null
    maybeEnrich(current, force = true)
    loadRecommendationsAndReviews(current, force = true)
}

fun DetailViewModel.saveSeasonMeta(seasonNumber: Int, rating: Float?, note: String?) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        repository.upsertSeasonMeta(mediaId, seasonNumber, rating, note)
        val current = repository.getMediaByIdOnce(mediaId) ?: uiState.value.item ?: return@launch

        // Propagate rating & note to linked sibling anime/show season entry (if merged) and auto-push its trackers
        val rootId = rootSeasonGroupId(current)
        val sibling = _siblingSeasonEntities.value[seasonNumber]
            ?: repository.findLinkedChildren(rootId).firstOrNull { it.linkedSeasonNumber == seasonNumber }
        if (sibling != null && sibling.id > 0L) {
            val liveSibling = repository.getMediaByIdOnce(sibling.id) ?: sibling
            val normalizedNote = note?.trim()?.takeIf { it.isNotBlank() }
            val updatedSibling = liveSibling.copy(
                userRating = rating,
                personalNotes = normalizedNote ?: liveSibling.personalNotes,
                lastUpdated = System.currentTimeMillis()
            )
            repository.updateMedia(updatedSibling)
            latestRoomItemCache[updatedSibling.id] = updatedSibling
            scheduleDebouncedAutoPush(updatedSibling)
        }

        // Push per-season rating directly to Trakt for TV shows / anime
        if (PreferenceManager.cachedTrackerAutoPushEnabled &&
            (current.mediaType == MediaType.SHOW || current.mediaType == MediaType.ANIME)
        ) {
            trackerSyncEngine?.pushSeasonRatingToTrakt(current, seasonNumber, rating)
        }
    }
}


/**
 * Explicit user pull-to-refresh on any library entry's Details page.
 * Bypasses cooldowns and freshly checks Chimanew, Moon+ Reader Pro, and connected Trackers.
 */
