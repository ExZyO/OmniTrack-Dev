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

fun DetailViewModel.unlinkMergedSeason(seasonNumber: Int) {
    viewModelScope.launch(Dispatchers.IO) {
        val active = _mediaId.value.takeIf { it > 0L }?.let { repository.getMediaByIdOnce(it) }
            ?: uiState.value.item
            ?: return@launch
        val target = _siblingSeasonEntities.value[seasonNumber] ?: return@launch
        if (target.id <= 0L || target.id == active.id) return@launch
        val rootId = rootSeasonGroupId(active)

        repository.updateLinkedParent(target.id, null, null)
        latestRoomItemCache[target.id] = target.copy(linkedParentMediaId = null, linkedSeasonNumber = null)

        if (preferenceManager != null && rootId > 0L) {
            preferenceManager.updateCustomSeriesSeasonConfig(rootId) { cfg ->
                cfg.copy(
                    seasonOrder = cfg.seasonOrder.filterNot { it == seasonNumber },
                    customNames = cfg.customNames - seasonNumber,
                    hiddenSeasons = cfg.hiddenSeasons - seasonNumber,
                    customPosters = cfg.customPosters - seasonNumber
                )
            }
        }

        hydratedLinkedSeasonKeys.remove("${active.id}_${seasonNumber}_${target.id}")
        _episodesBySeason.update { it - seasonNumber }
        val wasNativeTmdbSeason = active.tmdbId != null && active.mediaType in setOf(MediaType.SHOW, MediaType.ANIME)
        if (target.linkedParentMediaId == rootId || !wasNativeTmdbSeason) {
            _realSeasons.update { list -> list.filterNot { it.seasonNumber == seasonNumber } }
        }
        refreshSiblingSeasonBridge()
        if (_selectedSeasonNumber.value == seasonNumber) {
            val fallbackSeason = _realSeasons.value.firstOrNull { it.seasonNumber > 0 }?.seasonNumber ?: 1
            withContext(Dispatchers.Main) {
                selectSeason(fallbackSeason)
            }
        }
    }
}

fun DetailViewModel.switchToCrossMediumEdition(targetItem: MediaItemEntity): Boolean {
    if (targetItem.id <= 0L) return false
    return navigateToSibling(targetItem.id, targetItem)
}

fun DetailViewModel.loadWatchProvidersAndAwards(item: MediaItemEntity, regionPref: String) {
    if (item.isCustomEntry) {
        _watchProviders.value = null
        _awards.value = emptyList()
        _isLoadingWatchProviders.value = false
        return
    }
    val isWatchEligible = item.mediaType == MediaType.MOVIE ||
        item.mediaType == MediaType.SHOW ||
        item.mediaType == MediaType.ANIME
    val isAwardEligible = isWatchEligible || item.mediaType == MediaType.BOOK || item.mediaType == MediaType.GAME
    if (!isWatchEligible && !isAwardEligible) {
        _watchProviders.value = null
        _awards.value = emptyList()
        return
    }
    val effectiveRegion = if (regionPref.equals("AUTO", ignoreCase = true) || regionPref.isBlank()) {
        PreferenceManager.resolveEffectiveWatchRegion()
    } else {
        regionPref.trim().uppercase()
    }
    val isAuto = regionPref.equals("AUTO", ignoreCase = true) || regionPref.isBlank()
    val reqKey = "${item.id}_${item.mediaType.name}_${item.tmdbId}_${item.imdbId}_${item.title}_$effectiveRegion"
    if (lastWatchAwardsKey == reqKey && (_watchProviders.value != null || _awards.value.isNotEmpty())) {
        return
    }
    lastWatchAwardsKey = reqKey
    watchAwardsJob?.cancel()
    watchAwardsJob = viewModelScope.launch(Dispatchers.IO) {
        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val omdbKey = preferenceManager?.omdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?.also { PreferenceManager.cachedOmdbApiKey = it }
            ?: PreferenceManager.cachedOmdbApiKey.trim().ifBlank { null }

        val tmdbId = item.tmdbId?.takeIf { it > 0L }
        if (isWatchEligible && tmdbId != null) {
            _isLoadingWatchProviders.value = true
        } else {
            _watchProviders.value = null
            _isLoadingWatchProviders.value = false
        }

        try {
            coroutineScope {
                val providersDeferred = if (isWatchEligible && tmdbId != null) {
                    async {
                        WatchProvidersAndAwardsClient.fetchWatchProviders(
                            tmdbId = tmdbId,
                            isMovie = item.mediaType == MediaType.MOVIE,
                            tmdbApiKey = tmdbKey,
                            regionCode = effectiveRegion,
                            isAutoDetected = isAuto
                        )
                    }
                } else null

                val awardsDeferred = if (isAwardEligible) {
                    async {
                        WatchProvidersAndAwardsClient.fetchAwardsForItem(
                            item = item,
                            tmdbApiKey = tmdbKey,
                            omdbApiKey = omdbKey
                        )
                    }
                } else null

                providersDeferred?.let {
                    val bundle = it.await()
                    if (isActive) _watchProviders.value = bundle
                }
                awardsDeferred?.let {
                    val list = it.await()
                    if (isActive) _awards.value = list
                }
            }
        } finally {
            _isLoadingWatchProviders.value = false
        }
    }
}

fun DetailViewModel.openAwardWinners(honor: AwardHonorItem, preferredType: MediaType) {
    awardWinnersJob?.cancel()
    _awardWinnersSheetState.value = AwardWinnersSheetState(
        awardTitle = honor.awardName,
        awardQid = honor.awardQid,
        winners = emptyList(),
        isLoading = true
    )
    awardWinnersJob = viewModelScope.launch(Dispatchers.IO) {
        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val winners = WatchProvidersAndAwardsClient.fetchAwardWinners(
            awardQid = honor.awardQid,
            awardName = honor.awardName,
            preferredMediaType = preferredType,
            tmdbApiKey = tmdbKey
        )
        _awardWinnersSheetState.value = AwardWinnersSheetState(
            awardTitle = honor.awardName,
            awardQid = honor.awardQid,
            winners = winners,
            isLoading = false
        )
    }
}

fun DetailViewModel.closeAwardWinners() {
    awardWinnersJob?.cancel()
    _awardWinnersSheetState.value = null
}

fun DetailViewModel.addAwardWinnerToLibrary(winner: AwardWinnerEntry) {
    viewModelScope.launch(Dispatchers.IO) {
        val existing = repository.findExistingMedia(
            tmdbId = winner.tmdbId,
            title = winner.title,
            mediaType = winner.mediaType
        )
        if (existing == null) {
            repository.insertMedia(
                MediaItemEntity(
                    title = winner.title,
                    coverUrl = winner.posterUrl.orEmpty(),
                    mediaType = winner.mediaType,
                    tmdbId = winner.tmdbId,
                    imdbId = winner.imdbId,
                    releaseYear = winner.year?.toString(),
                    status = TrackingStatus.PLAN_TO_TRACK
                )
            )
        }
    }
}

internal fun DetailViewModel.buildDetachedPreviewCopy(item: MediaItemEntity): MediaItemEntity = item.copy(
    id = 0L,
    status = TrackingStatus.PLAN_TO_TRACK,
    currentProgress = 0.0,
    userRating = null,
    personalNotes = null,
    isFavorite = false,
    startedAtMs = null,
    finishedAtMs = null,
    volumesProgress = 0,
    rewatchCount = 0,
    playtimeHours = 0.0,
    linkedParentMediaId = null,
    linkedSeasonNumber = null
)

fun DetailViewModel.removeFromLibraryKeepingPreview() {
    viewModelScope.launch {
        val item = uiState.value.item ?: return@launch
        if (item.id <= 0L) return@launch
        val previewCopy = buildDetachedPreviewCopy(item)
        val oldIdKey = DetailAuxMemoryCache.getCacheKey(item.id)
        val previewKey = DetailAuxMemoryCache.getCacheKey(previewCopy)
        if (oldIdKey != null && previewKey != null && !DetailAuxMemoryCache.cache.containsKey(previewKey)) {
            DetailAuxMemoryCache.cache[oldIdKey]?.let { DetailAuxMemoryCache.cache[previewKey] = it }
        }
        if (_realSeasons.value.isNotEmpty() || _realEpisodes.value.isNotEmpty()) {
            activeSeriesFetchKey = "${previewCopy.mediaType}_${previewCopy.anilistId ?: previewCopy.malId ?: previewCopy.tmdbId ?: "${previewCopy.platform ?: ""}_${previewCopy.title.lowercase().trim()}"}"
        }
        skipTransitionArmForId = -1L
        lastLoadedLibraryId = -1L
        EphemeralPreviewHolder.previewItem = previewCopy
        _previewItem.value = previewCopy
        _previewStack.value = listOf(previewCopy)
        _mediaId.value = -1L
        latestRoomItemCache.remove(item.id)
        latestEpisodeProgressCache.remove(item.id)
        latestVnRoutesCache.remove(item.id)
        latestGameEntriesCache.remove(item.id)
        repository.deleteMedia(item)
    }
}

fun DetailViewModel.deleteItem() {
    viewModelScope.launch {
        val item = uiState.value.item ?: return@launch
        latestRoomItemCache.remove(item.id)
        latestEpisodeProgressCache.remove(item.id)
        latestVnRoutesCache.remove(item.id)
        latestGameEntriesCache.remove(item.id)
        repository.deleteMedia(item)
    }
}

internal suspend fun DetailViewModel.autoSeedVnRoutesIfEmpty(
    mediaId: Long,
    characters: List<AnimeCharacterItem>
) {
    if (mediaId <= 0L) return
    if (!vnAutoSeededMediaIds.add(mediaId)) return
    val existing = repository.getVnRoutesOnce(mediaId)
    if (existing.isNotEmpty()) return

    val seeded = mutableListOf<VnRouteEntity>()
    var order = 0
    seeded.add(
        VnRouteEntity(
            mediaId = mediaId,
            routeName = "Common Route",
            routeType = "COMMON",
            sortOrder = order++
        )
    )
    characters.filter { it.characterRole == "MAIN" }.take(6).forEach { heroine ->
        seeded.add(
            VnRouteEntity(
                mediaId = mediaId,
                routeName = "${heroine.characterName} Route",
                routeType = "HEROINE",
                characterId = heroine.vndbCharacterId,
                characterImageUrl = heroine.characterImageUrl,
                isSpoiler = heroine.spoilerLevel > 0,
                sortOrder = order++
            )
        )
    }
    seeded.add(
        VnRouteEntity(
            mediaId = mediaId,
            routeName = "True Ending",
            routeType = "TRUE",
            isSpoiler = true,
            sortOrder = order
        )
    )
    repository.insertVnRoutes(seeded)
}

fun DetailViewModel.stepVnPlaytime(deltaHours: Double) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val next = kotlin.math.round(((latest.playtimeHours + deltaHours).coerceAtLeast(0.0)) * 10.0) / 10.0
        val nextStatus = if (next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK && latest.autoStatusEnabled) {
            TrackingStatus.IN_PROGRESS
        } else latest.status
        repository.updateMedia(latest.copy(playtimeHours = next, currentProgress = next, status = nextStatus))
    }
}

fun DetailViewModel.setVnPlaytimeExact(hours: Double) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val next = kotlin.math.round((hours.coerceAtLeast(0.0)) * 10.0) / 10.0
        val nextStatus = if (next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK && latest.autoStatusEnabled) {
            TrackingStatus.IN_PROGRESS
        } else latest.status
        repository.updateMedia(latest.copy(playtimeHours = next, currentProgress = next, status = nextStatus))
    }
}

fun DetailViewModel.toggleVnRouteCompleted(route: VnRouteEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val nextDone = !route.isCompleted
        val updated = route.copy(
            isCompleted = nextDone,
            completedAtMs = if (nextDone) (route.completedAtMs ?: System.currentTimeMillis()) else null
        )
        repository.updateVnRoute(updated)
    }
}

fun DetailViewModel.addCustomVnRoute(
    routeName: String,
    routeType: String = "CUSTOM",
    playtimeHours: Double? = null,
    isSpoiler: Boolean = false,
    photo: com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoSelection =
        com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoSelection(null)
) {
    val clean = routeName.trim()
    if (clean.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val existing = repository.getVnRoutesOnce(mediaId)
        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        repository.insertVnRoute(
            VnRouteEntity(
                mediaId = mediaId,
                routeName = clean,
                routeType = routeType,
                characterImageUrl = photo.imageUrl,
                imageFocalX = photo.focalX,
                imageFocalY = photo.focalY,
                imageZoom = photo.zoom,
                playtimeHours = playtimeHours?.takeIf { it > 0.0 },
                isSpoiler = isSpoiler,
                sortOrder = nextOrder
            )
        )
    }
}

fun DetailViewModel.syncCustomVnRoutes(
    mediaId: Long,
    drafts: List<com.omnitrack.app.ui.components.CustomVnRouteDraft>
) {
    if (mediaId <= 0L) return
    viewModelScope.launch(Dispatchers.IO) {
        val existing = repository.getVnRoutesOnce(mediaId)
        val existingById = existing.associateBy { it.id }
        val keptIds = drafts.mapNotNull { it.existingId.takeIf { id -> id > 0L } }.toSet()
        val now = System.currentTimeMillis()

        existing.forEach { route ->
            if (route.id !in keptIds) {
                repository.deleteVnRouteById(route.id)
            }
        }

        val toInsert = mutableListOf<VnRouteEntity>()
        drafts.forEachIndexed { idx, draft ->
            val clean = draft.routeName.trim()
            if (clean.isBlank()) return@forEachIndexed
            val prev = existingById[draft.existingId]
            if (prev != null) {
                val updated = prev.copy(
                    routeName = clean,
                    routeType = draft.routeType,
                    characterImageUrl = draft.imageUrl,
                    imageFocalX = draft.imageFocalX,
                    imageFocalY = draft.imageFocalY,
                    imageZoom = draft.imageZoom,
                    playtimeHours = draft.playtimeHours?.takeIf { it > 0.0 },
                    isCompleted = draft.isCompleted,
                    completedAtMs = if (draft.isCompleted) (prev.completedAtMs ?: now) else null,
                    isSpoiler = draft.isSpoiler,
                    sortOrder = idx
                )
                if (updated != prev) {
                    repository.updateVnRoute(updated)
                }
            } else {
                toInsert.add(
                    VnRouteEntity(
                        mediaId = mediaId,
                        routeName = clean,
                        routeType = draft.routeType,
                        characterImageUrl = draft.imageUrl,
                        imageFocalX = draft.imageFocalX,
                        imageFocalY = draft.imageFocalY,
                        imageZoom = draft.imageZoom,
                        playtimeHours = draft.playtimeHours?.takeIf { it > 0.0 },
                        isCompleted = draft.isCompleted,
                        completedAtMs = if (draft.isCompleted) now else null,
                        isSpoiler = draft.isSpoiler,
                        userRating = draft.userRating,
                        userNote = draft.userNote,
                        isBookmarked = draft.isBookmarked,
                        sortOrder = idx
                    )
                )
            }
        }
        if (toInsert.isNotEmpty()) {
            repository.insertVnRoutes(toInsert)
        }
    }
}

fun DetailViewModel.saveVnRouteDetails(route: VnRouteEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val sanitized = route.copy(
            routeName = route.routeName.trim().ifBlank { "Untitled Route" },
            userNote = route.userNote?.trim()?.takeIf { it.isNotBlank() }
        )
        repository.updateVnRoute(sanitized)
    }
}

fun DetailViewModel.deleteVnRoute(routeId: Long) {
    viewModelScope.launch(Dispatchers.IO) {
        repository.deleteVnRouteById(routeId)
    }
}

fun DetailViewModel.setCgAsHeroBanner(url: String) {
    updateBanner(url)
}

internal suspend fun DetailViewModel.autoSeedGameEntriesIfEmpty(
    mediaId: Long,
    expansionSeeds: List<Pair<String, Long?>>
) {
    if (mediaId <= 0L) return
    if (!gameAutoSeededMediaIds.add(mediaId)) return
    val existing = repository.getGameEntriesOnce(mediaId)
    if (existing.isNotEmpty()) return

    val seeded = mutableListOf<GameEntryEntity>()
    var order = 0
    seeded.add(
        GameEntryEntity(
            mediaId = mediaId,
            entryName = "Base Game",
            entryType = GameEntryType.BASE_GAME.name,
            sortOrder = order++
        )
    )
    expansionSeeds.take(8).forEach { (expName, expId) ->
        seeded.add(
            GameEntryEntity(
                mediaId = mediaId,
                entryName = expName,
                entryType = GameEntryType.EXPANSION.name,
                igdbExpansionId = expId,
                sortOrder = order++
            )
        )
    }
    repository.insertGameEntries(seeded)
}

fun DetailViewModel.stepGamePlaytime(deltaHours: Double) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val next = kotlin.math.round(((latest.playtimeHours + deltaHours).coerceAtLeast(0.0)) * 10.0) / 10.0
        val nextStatus = if (next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK && latest.autoStatusEnabled) {
            TrackingStatus.IN_PROGRESS
        } else latest.status
        repository.updateMedia(latest.copy(playtimeHours = next, currentProgress = next, status = nextStatus))
    }
}

fun DetailViewModel.setGamePlaytimeExact(hours: Double) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val next = kotlin.math.round((hours.coerceAtLeast(0.0)) * 10.0) / 10.0
        val nextStatus = if (next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK && latest.autoStatusEnabled) {
            TrackingStatus.IN_PROGRESS
        } else latest.status
        repository.updateMedia(latest.copy(playtimeHours = next, currentProgress = next, status = nextStatus))
    }
}

fun DetailViewModel.updateGameCompletionTier(tier: String?) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val cleanTier = tier?.takeIf { it.isNotBlank() && it != GameCompletionTier.NONE.name }
        val nextStatus = if (
            cleanTier != null &&
            latest.status == TrackingStatus.PLAN_TO_TRACK &&
            latest.autoStatusEnabled
        ) {
            if (cleanTier == GameCompletionTier.COMPLETIONIST.name || cleanTier == GameCompletionTier.PLATINUM.name) {
                TrackingStatus.COMPLETED
            } else {
                TrackingStatus.IN_PROGRESS
            }
        } else latest.status
        repository.updateMedia(latest.copy(gameCompletionTier = cleanTier, status = nextStatus))
    }
}

fun DetailViewModel.toggleGameEntryCompleted(entry: GameEntryEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val nextDone = !entry.isCompleted
        val nextTier = if (nextDone && entry.completionTier == GameCompletionTier.NONE.name) {
            GameCompletionTier.MAIN.name
        } else {
            entry.completionTier
        }
        val updated = entry.copy(
            isCompleted = nextDone,
            completionTier = nextTier,
            completedAtMs = if (nextDone) (entry.completedAtMs ?: System.currentTimeMillis()) else null
        )
        repository.updateGameEntry(updated)
    }
}

fun DetailViewModel.addCustomGameEntry(entryName: String, entryType: String = GameEntryType.PLAYTHROUGH.name) {
    val clean = entryName.trim()
    if (clean.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val existing = repository.getGameEntriesOnce(mediaId)
        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        repository.insertGameEntry(
            GameEntryEntity(
                mediaId = mediaId,
                entryName = clean,
                entryType = entryType,
                sortOrder = nextOrder
            )
        )
    }
}

fun DetailViewModel.saveGameEntryDetails(entry: GameEntryEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val sanitized = entry.copy(
            entryName = entry.entryName.trim().ifBlank { "Untitled Entry" },
            difficulty = entry.difficulty?.trim()?.takeIf { it.isNotBlank() },
            platform = entry.platform?.trim()?.takeIf { it.isNotBlank() },
            userNote = entry.userNote?.trim()?.takeIf { it.isNotBlank() }
        )
        repository.updateGameEntry(sanitized)
    }
}
