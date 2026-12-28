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

fun DetailViewModel.addToLibrary(item: MediaItemEntity, onAdded: (Long) -> Unit = {}) {
    viewModelScope.launch {
        val healedCover = com.omnitrack.app.data.artwork.CoverAutoHealManager.lookupHealedUrl(
            url1 = item.customCoverPath,
            url2 = item.coverUrl,
            itemKey = com.omnitrack.app.data.artwork.CoverAutoHealManager.itemKeyForEntity(item)
        )
        val resolvedItem = if (!healedCover.isNullOrBlank()) {
            val updateCustom = !item.customCoverPath.isNullOrBlank() &&
                (item.customCoverPath == item.coverUrl ||
                    com.omnitrack.app.data.artwork.CoverAutoHealManager.lookupHealedUrl(url1 = item.customCoverPath) == healedCover)
            item.copy(
                coverUrl = healedCover,
                customCoverPath = if (updateCustom) healedCover else item.customCoverPath
            )
        } else item
        val isWebFic = resolvedItem.mediaType == MediaType.FANFICTION || !resolvedItem.fanficSourceUrl.isNullOrBlank()
        val existing = if (isWebFic) {
            repository.findExistingMedia(
                fanficWorkId = resolvedItem.fanficWorkId,
                fanficSourceUrl = resolvedItem.fanficSourceUrl,
                title = resolvedItem.title,
                mediaType = resolvedItem.mediaType
            )
        } else null
        val newId = existing?.id?.takeIf { it > 0L } ?: repository.insertMedia(resolvedItem.copy(id = 0L))
        if (isWebFic && newId > 0L) {
            val previewChaps = _fanficAuxState.value.previewChapters
            if (previewChaps.isNotEmpty()) {
                repository.upsertFanficChaptersPreservingReadState(newId, previewChaps.map { it.copy(mediaId = newId) })
            }
        }
        if (newId > 0L) {
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            if (!PreferenceManager.cachedTrackerAutoBindEnabled) {
                runCatching { prefs?.markAllTrackersUnbound(newId) }
            }
            if (existing == null && prefs != null) {
                val defCat = prefs.chimanewLibrarySettings.firstOrNull()?.defaultCategoryId
                if (defCat != null && defCat > 0L) {
                    prefs.setMediaCategories(newId, setOf(defCat))
                }
            }
            val savedItem = (existing ?: resolvedItem).copy(id = newId)
            latestRoomItemCache[newId] = savedItem
            val prevKey = DetailAuxMemoryCache.getCacheKey(item)
            val tmdbKey = item.tmdbId?.let {
                DetailAuxMemoryCache.getTmdbCacheKey(if (item.mediaType == MediaType.MOVIE) "movie" else "tv", it)
            }
            val cachedAux = (prevKey?.let { DetailAuxMemoryCache.cache[it] })
                ?: (tmdbKey?.let { DetailAuxMemoryCache.cache[it] })
            DetailAuxMemoryCache.getCacheKey(newId)?.let { idKey ->
                if (cachedAux != null) DetailAuxMemoryCache.cache[idKey] = cachedAux
            }
            if (_realSeasons.value.isNotEmpty() || _realEpisodes.value.isNotEmpty() || seriesFetchJob?.isActive == true) {
                activeSeriesFetchKey = "${savedItem.mediaType}_$newId"
            }
            skipTransitionArmForId = newId
            lastLoadedLibraryId = newId
            loadedAuxKeys.add("${newId}_${savedItem.anilistId}_${savedItem.tmdbId}_${savedItem.title}")
            val previewEnrichKey = "preview_${item.mediaType}_${item.anilistId ?: item.tmdbId ?: item.title}"
            if (enrichedKeys.contains(previewEnrichKey)) {
                enrichedKeys.add("id_$newId")
            }
            finishTransitionLoading(triggerReveal = false)
        }
        _mediaId.value = newId
        EphemeralPreviewHolder.previewItem = null
        _previewStack.value = emptyList()
        _previewItem.value = null
        if (newId > 0L) {
            onAdded(newId)
        }
    }
}

internal fun DetailViewModel.decorateEpisodesWithFillers(
    seasonNumber: Int,
    episodes: List<MediaEpisode>,
    malIdForSeason: Long?
): List<MediaEpisode> {
    val rootMalId = _seasonMalIds.value[1] ?: _previewItem.value?.malId ?: latestRoomItemCache[_mediaId.value]?.malId
    val rootFillers = rootMalId?.let { _fillerInfoMap.value[it] }.orEmpty()
    val seasonFillers = malIdForSeason?.let { _fillerInfoMap.value[it] }.orEmpty()
    if (rootFillers.isEmpty() && seasonFillers.isEmpty()) return episodes
    val offset = getCumulativeOffsetForSeason(seasonNumber)
    return episodes.map { ep ->
        val absoluteNum = offset + ep.episodeNumber
        val info = (if (seasonNumber > 1 && rootFillers.containsKey(absoluteNum)) rootFillers[absoluteNum] else null)
            ?: seasonFillers[ep.episodeNumber]
            ?: rootFillers[absoluteNum]
            ?: seasonFillers[absoluteNum]
        if (info != null) ep.copy(isFiller = info.isFiller, isRecap = info.isRecap) else ep
    }
}

internal fun DetailViewModel.isPlaceholderEpisodeList(eps: List<MediaEpisode>): Boolean =
    eps.isNotEmpty() && eps.all { it.id < 0L && it.title == "Episode ${it.episodeNumber}" }

internal fun DetailViewModel.areEpisodeRatingsCacheValid(
    eps: List<MediaEpisode>,
    omdbKey: String
): Boolean {
    val hasKey = omdbKey.isNotBlank() || com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistApiKey.isNotBlank()
    return if (!hasKey) {
        eps.all { it.voteAverage == null }
    } else {
        eps.any { it.ratingSource == "IMDb" } || eps.all { it.voteAverage == null }
    }
}

fun DetailViewModel.selectSeason(seasonNumber: Int, isUserAction: Boolean = true) {
    if (isUserAction) {
        hasUserManuallySelectedSeason = true
    }
    _selectedSeasonNumber.value = seasonNumber
    reloadCommentsForSeason(seasonNumber)

    val previewItem = _previewItem.value
    val activeItem = previewItem ?: latestRoomItemCache[_mediaId.value]
    val rootMalId = _seasonMalIds.value[1] ?: activeItem?.malId
    val malIdForSeason = _seasonMalIds.value[seasonNumber] ?: rootMalId
    if (rootMalId != null && rootMalId > 0 && !_fillerInfoMap.value.containsKey(rootMalId)) {
        loadFillersForMalId(rootMalId, activeItem?.title)
    }
    if (malIdForSeason != null && malIdForSeason > 0 && malIdForSeason != rootMalId && !_fillerInfoMap.value.containsKey(malIdForSeason)) {
        loadFillersForMalId(malIdForSeason, activeItem?.title)
    }

    val linkedEntity = _siblingSeasonEntities.value[seasonNumber]?.takeIf {
        it.id > 0L && it.id != activeItem?.id
    }
    val inMemory = _episodesBySeason.value[seasonNumber]
    val hasRealInMemory = !inMemory.isNullOrEmpty() && (linkedEntity == null || !isPlaceholderEpisodeList(inMemory))
    if (hasRealInMemory) {
        val decorated = decorateEpisodesWithFillers(seasonNumber, inMemory!!, malIdForSeason)
        _realEpisodes.value = decorated
        if (decorated != inMemory) {
            _episodesBySeason.value = _episodesBySeason.value + (seasonNumber to decorated)
        }
        return
    }

    if (linkedEntity == null) {
        val tmdbId = activeItem?.tmdbId ?: SeriesContentMemoryCache.resolvedTmdbIdCache[_mediaId.value]
        val cachedOmdb = PreferenceManager.cachedOmdbApiKey.trim()
        SeriesContentMemoryCache.findSeasonEpisodes(activeItem, tmdbId, seasonNumber, _mediaId.value)
            ?.takeIf { areEpisodeRatingsCacheValid(it, cachedOmdb) }
            ?.let { cached ->
                val decorated = decorateEpisodesWithFillers(seasonNumber, cached, malIdForSeason)
                _realEpisodes.value = decorated
                _episodesBySeason.value = _episodesBySeason.value + (seasonNumber to decorated)
                return
            }
    } else if (!inMemory.isNullOrEmpty()) {
        _realEpisodes.value = inMemory
    }

    seasonEpisodesJob?.cancel()
    seasonEpisodesJob = viewModelScope.launch(Dispatchers.IO) {
        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val omdbKey = preferenceManager?.omdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?.also { PreferenceManager.cachedOmdbApiKey = it }
            ?: PreferenceManager.cachedOmdbApiKey.trim()
        if (linkedEntity != null) {
            val realEps = fetchRealEpisodesForLinkedEntity(linkedEntity, seasonNumber, tmdbKey)
            if (realEps.isNotEmpty()) {
                val siblingMal = linkedEntity.malId ?: malIdForSeason
                val enrichedEps = decorateEpisodesWithFillers(seasonNumber, realEps, siblingMal)
                _episodesBySeason.update { it + (seasonNumber to enrichedEps) }
                _realSeasons.update { seasons ->
                    seasons.map { s ->
                        if (s.seasonNumber == seasonNumber) s.copy(episodeCount = enrichedEps.size) else s
                    }
                }
                if (_selectedSeasonNumber.value == seasonNumber) {
                    _realEpisodes.value = enrichedEps
                }
            }
            return@launch
        }

        val dbItem = activeItem ?: repository.getMediaById(_mediaId.value).firstOrNull()
        val resolvedTmdbId = dbItem?.tmdbId ?: SeriesContentMemoryCache.resolvedTmdbIdCache[_mediaId.value] ?: return@launch
        val currentTitle = dbItem?.title
        val resolvedImdbId = dbItem?.imdbId
        val resolvedAnilistId = dbItem?.anilistId
        val eps = enrichmentRepository.fetchTvSeasonEpisodes(resolvedTmdbId, seasonNumber, tmdbKey, resolvedImdbId, currentTitle, resolvedAnilistId)
        if (eps.isNotEmpty()) {
            val enrichedEps = decorateEpisodesWithFillers(seasonNumber, eps, malIdForSeason)
            SeriesContentMemoryCache.putSeasonEpisodes(dbItem, resolvedTmdbId, seasonNumber, enrichedEps)
            _episodesBySeason.value = _episodesBySeason.value + (seasonNumber to enrichedEps)
            _realEpisodes.value = enrichedEps
        }
    }
}

fun DetailViewModel.toggleSkipFillers() {
    _isFillerSkipEnabled.update { !it }
}

fun DetailViewModel.markWatchedUpToWithFillerChoice(episode: MediaEpisode, markFillersWatched: Boolean) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0) return@launch
        val pairs = getEpisodesToMarkWatchedUpTo(episode.seasonNumber, episode.episodeNumber, skipFillers = !markFillersWatched)
        val targetProgress = calculateCumulativeProgress(episode.seasonNumber, episode.episodeNumber)
        val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
        applyEpisodePairsAcrossSiblings(
            activeMediaId = mediaId,
            activeItem = item,
            pairs = pairs,
            watched = true,
            fallbackTargetProgress = targetProgress
        )
    }
}

internal fun DetailViewModel.getCumulativeOffsetForSeason(seasonNumber: Int): Int {
    val seasons = _realSeasons.value
    if (seasons.isEmpty() || seasonNumber <= 1) return 0
    return seasons
        .filter { it.seasonNumber in 1 until seasonNumber }
        .sumOf { it.episodeCount }
}

internal fun DetailViewModel.loadFillersForMalId(malId: Long, showTitle: String? = null) {
    viewModelScope.launch(Dispatchers.IO) {
        val titleForLookup = showTitle ?: _previewItem.value?.title ?: latestRoomItemCache[_mediaId.value]?.title
        val fillers = enrichmentRepository.fetchEpisodeFillers(malId, titleForLookup)
        if (fillers.isNotEmpty()) {
            _fillerInfoMap.update { it + (malId to fillers) }
            val activeItem = _previewItem.value ?: latestRoomItemCache[_mediaId.value]
            val tmdbId = activeItem?.tmdbId ?: SeriesContentMemoryCache.resolvedTmdbIdCache[_mediaId.value]
            val currentSeason = _selectedSeasonNumber.value
            val seasonMalId = _seasonMalIds.value[currentSeason] ?: malId
            _realEpisodes.update { list ->
                decorateEpisodesWithFillers(currentSeason, list, seasonMalId)
            }
            _episodesBySeason.update { map ->
                map.mapValues { (sNum, eps) ->
                    val sMal = _seasonMalIds.value[sNum] ?: malId
                    val decorated = decorateEpisodesWithFillers(sNum, eps, sMal)
                    SeriesContentMemoryCache.putSeasonEpisodes(activeItem, tmdbId, sNum, decorated)
                    decorated
                }
            }
        }
    }
}

fun DetailViewModel.stepChapterProgress(delta: Int) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0) return@launch
        val item = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val currentCh = item.currentProgress.toInt().coerceAtLeast(0)
        val maxCap = item.totalProgress?.toInt()?.takeIf { it > 0 }
        val nextCh = (currentCh + delta).coerceAtLeast(0).let { n ->
            if (maxCap != null) n.coerceAtMost(maxCap) else n
        }
        applyReadingProgressTarget(mediaId, item, nextCh)
    }
}

fun DetailViewModel.jumpToChapterOrVolume(target: Int) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0) return@launch
        val item = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val maxCap = item.totalProgress?.toInt()?.takeIf { it > 0 }
        val clamped = target.coerceAtLeast(0).let { n ->
            if (maxCap != null) n.coerceAtMost(maxCap) else n
        }
        applyReadingProgressTarget(mediaId, item, clamped)
    }
}

internal fun DetailViewModel.calculateCumulativeProgress(targetSeason: Int, targetEpisode: Int): Double {
    val activeItem = _previewItem.value ?: latestRoomItemCache[_mediaId.value]
    if (activeItem?.mediaType == MediaType.MANGA || activeItem?.mediaType == MediaType.NOVEL) {
        return targetEpisode.coerceAtLeast(0).toDouble()
    }
    var cumulative = 0
    val sortedSeasons = _realSeasons.value.filter { it.seasonNumber > 0 }.sortedBy { it.seasonNumber }
    for (s in sortedSeasons) {
        if (s.seasonNumber < targetSeason) {
            val count = _episodesBySeason.value[s.seasonNumber]?.size ?: s.episodeCount
            cumulative += count
        } else if (s.seasonNumber == targetSeason) {
            cumulative += targetEpisode
            break
        }
    }
    return if (cumulative > 0) cumulative.toDouble() else targetEpisode.coerceAtLeast(0).toDouble()
}

fun DetailViewModel.toggleEpisodeWatched(episode: MediaEpisode) {
    hasUserManuallySelectedSeason = true
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0) return@launch
        val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
        if (episode.isExtra) {
            val currentProgress = repository.getEpisodeProgressOnce(mediaId)
            val isCurrentlyWatched = currentProgress.any {
                it.isWatched && it.seasonNumber == episode.seasonNumber && it.episodeNumber == episode.episodeNumber
            }
            repository.setEpisodeWatched(mediaId, episode.seasonNumber, episode.episodeNumber, !isCurrentlyWatched)
            return@launch
        }
        val totalEps = _episodesBySeason.value.values.sumOf { it.size }.coerceAtLeast(_realEpisodes.value.size)
        val isLargeReadingEntry = (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) && totalEps > 200
        if (isLargeReadingEntry) {
            val currentlyRead = episode.episodeNumber <= item.currentProgress.toInt()
            val targetCh = if (currentlyRead) (episode.episodeNumber - 1).coerceAtLeast(0) else episode.episodeNumber
            applyReadingProgressTarget(mediaId, item, targetCh)
            return@launch
        }

        val currentProgress = repository.getEpisodeProgressOnce(mediaId)
        val localWatched = currentProgress.filter { it.isWatched }.map { it.seasonNumber to it.episodeNumber }.toSet()
        val effectiveWatched = localWatched + _siblingSeasonWatched.value
        val isCurrentlyWatched = (episode.seasonNumber to episode.episodeNumber) in effectiveWatched
        if (!isCurrentlyWatched) {
            val pairs = getEpisodesToMarkWatchedUpTo(episode.seasonNumber, episode.episodeNumber, skipFillers = _isFillerSkipEnabled.value)
            val targetProgress = calculateCumulativeProgress(episode.seasonNumber, episode.episodeNumber)
            applyEpisodePairsAcrossSiblings(mediaId, item, pairs, watched = true, fallbackTargetProgress = targetProgress)
        } else {
            val seasonEps = (_episodesBySeason.value[episode.seasonNumber]
                ?: _realEpisodes.value.filter { it.seasonNumber == episode.seasonNumber })
                .filter { !it.isExtra }
            val epsToUnmark = seasonEps.filter { it.episodeNumber >= episode.episodeNumber }
            val pairs = if (epsToUnmark.isNotEmpty()) {
                epsToUnmark.map { it.seasonNumber to it.episodeNumber }
            } else {
                effectiveWatched.filter { it.first == episode.seasonNumber && it.second >= episode.episodeNumber && it.second < 100_000 }.toList()
                    .ifEmpty { listOf(episode.seasonNumber to episode.episodeNumber) }
            }
            val targetProgress = calculateCumulativeProgress(episode.seasonNumber, episode.episodeNumber - 1).coerceAtLeast(0.0)
            applyEpisodePairsAcrossSiblings(mediaId, item, pairs, watched = false, fallbackTargetProgress = targetProgress)
        }
    }
}

fun DetailViewModel.toggleSingleEpisodeWatched(episode: MediaEpisode) {
    hasUserManuallySelectedSeason = true
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0) return@launch
        val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val currentRows = repository.getEpisodeProgressOnce(mediaId)
        val isReadingType = item.mediaType == MediaType.MANGA ||
            item.mediaType == MediaType.NOVEL ||
            item.mediaType == MediaType.BOOK ||
            item.mediaType == MediaType.COMIC ||
            item.mediaType == MediaType.FANFICTION

        // If this is a reading entry that previously only tracked scalar progress with no row records,
        // seed the existing 1..currentProgress rows first so toggling a single chapter preserves prior reads.
        if (isReadingType && currentRows.isEmpty() && item.currentProgress >= 1.0 && !episode.isExtra) {
            val seedCount = item.currentProgress.toInt().coerceIn(1, 2000)
            val seedPairs = (1..seedCount).map { episode.seasonNumber to it }
            repository.setMultipleEpisodesWatched(mediaId, seedPairs, isWatched = true)
        }

        val updatedRowsBefore = repository.getEpisodeProgressOnce(mediaId)
        val watchedSetBefore = updatedRowsBefore.filter { it.isWatched }
            .map { it.seasonNumber to it.episodeNumber }
            .toSet()
        val isCurrentlyWatched = (episode.seasonNumber to episode.episodeNumber) in watchedSetBefore
        val newWatched = !isCurrentlyWatched

        repository.setEpisodeWatched(mediaId, episode.seasonNumber, episode.episodeNumber, newWatched)

        if (episode.isExtra) return@launch

        val watchedSetAfter = if (newWatched) {
            watchedSetBefore + (episode.seasonNumber to episode.episodeNumber)
        } else {
            watchedSetBefore - (episode.seasonNumber to episode.episodeNumber)
        }.filter { it.second in 1 until 100_000 }.toSet()

        // Compute contiguous prefix starting from episode 1 in order
        val orderedEpisodes = _episodesBySeason.value.toSortedMap().values
            .flatten()
            .filter { !it.isExtra && it.episodeNumber > 0 }
            .ifEmpty { _realEpisodes.value.filter { !it.isExtra && it.episodeNumber > 0 } }

        var contiguousCount = 0
        if (orderedEpisodes.isNotEmpty()) {
            for (ep in orderedEpisodes) {
                if ((ep.seasonNumber to ep.episodeNumber) in watchedSetAfter) {
                    contiguousCount++
                } else {
                    break
                }
            }
        } else {
            var n = 1
            while ((episode.seasonNumber to n) in watchedSetAfter) {
                contiguousCount = n
                n++
            }
        }
        val isContiguous = watchedSetAfter.size == contiguousCount
        val newProgress = contiguousCount.toDouble()
        val newStatus = if (newWatched && item.status == TrackingStatus.PLAN_TO_TRACK) {
            TrackingStatus.IN_PROGRESS
        } else {
            item.status
        }
        val updatedItem = item.copy(
            currentProgress = newProgress,
            status = newStatus,
            lastUpdated = System.currentTimeMillis()
        )
        repository.updateMedia(updatedItem)
        if (PreferenceManager.cachedTrackerAutoPushEnabled) {
            trackerSyncEngine?.pushSingleEpisodeWatched(
                item = updatedItem,
                seasonNumber = episode.seasonNumber,
                episodeNumber = episode.episodeNumber,
                isWatched = newWatched,
                isContiguous = isContiguous,
                newSequentialProgress = newProgress
            )
        }
    }
}

fun DetailViewModel.markPreviousEpisodesWatched(episode: MediaEpisode) {
    if (episode.isExtra) {
        toggleEpisodeWatched(episode)
        return
    }
    hasUserManuallySelectedSeason = true
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0) return@launch
        val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val totalEps = _episodesBySeason.value.values.sumOf { it.size }.coerceAtLeast(_realEpisodes.value.size)
        val isLargeReadingEntry = (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) && totalEps > 200
        if (isLargeReadingEntry) {
            applyReadingProgressTarget(mediaId, item, episode.episodeNumber)
            return@launch
        }

        val pairs = getEpisodesToMarkWatchedUpTo(episode.seasonNumber, episode.episodeNumber, skipFillers = _isFillerSkipEnabled.value)
        val targetProgress = calculateCumulativeProgress(episode.seasonNumber, episode.episodeNumber)
        applyEpisodePairsAcrossSiblings(mediaId, item, pairs, watched = true, fallbackTargetProgress = targetProgress)
    }
}

fun DetailViewModel.toggleSeasonWatched(seasonNumber: Int) {
    hasUserManuallySelectedSeason = true
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0) return@launch
        val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val seasonObj = _realSeasons.value.firstOrNull { it.seasonNumber == seasonNumber }
        val seasonEps = (_episodesBySeason.value[seasonNumber]
            ?: _realEpisodes.value.filter { it.seasonNumber == seasonNumber })
            .filter { !it.isExtra }
        val totalEps = _episodesBySeason.value.values.sumOf { it.size }.coerceAtLeast(_realEpisodes.value.size)
        val isLargeReadingEntry = (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) && totalEps > 200
        if (isLargeReadingEntry) {
            val lastCh = seasonEps.maxOfOrNull { it.episodeNumber } ?: 0
            val firstCh = seasonEps.minOfOrNull { it.episodeNumber } ?: 1
            val allBookRead = lastCh > 0 && item.currentProgress.toInt() >= lastCh
            val nextTarget = if (allBookRead) (firstCh - 1).coerceAtLeast(0) else lastCh
            applyReadingProgressTarget(mediaId, item, nextTarget)
            return@launch
        }

        val currentProgress = repository.getEpisodeProgressOnce(mediaId)
        val combinedWatched = currentProgress.filter { it.isWatched }.map { it.seasonNumber to it.episodeNumber }.toSet() +
            _siblingSeasonWatched.value
        val fallbackCount = (seasonObj?.episodeCount ?: 0).coerceAtLeast(0)
        val allSeasonPairs = if (seasonEps.isNotEmpty()) {
            seasonEps.map { it.seasonNumber to it.episodeNumber }
        } else if (fallbackCount > 0) {
            (1..fallbackCount).map { seasonNumber to it }
        } else emptyList()
        if (allSeasonPairs.isEmpty()) return@launch

        val allWatched = allSeasonPairs.all { it in combinedWatched }
        val targetPairs = if (!allWatched && _isFillerSkipEnabled.value && seasonEps.isNotEmpty()) {
            seasonEps.filter { !it.isFiller }.map { it.seasonNumber to it.episodeNumber }.ifEmpty { allSeasonPairs }
        } else {
            allSeasonPairs
        }
        applyEpisodePairsAcrossSiblings(mediaId, item, targetPairs, watched = !allWatched)
    }
}

fun DetailViewModel.markPreviousSeasonsWatched(
    seasonNumber: Int,
    orderedSeasonNumbers: List<Int>? = null
) {
    hasUserManuallySelectedSeason = true
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0) return@launch
        val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val earlierSeasons = if (!orderedSeasonNumbers.isNullOrEmpty()) {
            val targetPos = orderedSeasonNumbers.indexOf(seasonNumber)
            val earlierSet = if (targetPos > 0) orderedSeasonNumbers.take(targetPos).toSet() else emptySet()
            _realSeasons.value.filter { it.seasonNumber in earlierSet }
        } else {
            _realSeasons.value
                .filter { it.seasonNumber in 1 until seasonNumber }
                .sortedBy { it.seasonNumber }
        }
        if (earlierSeasons.isEmpty()) return@launch

        val totalEps = _episodesBySeason.value.values.sumOf { it.size }.coerceAtLeast(_realEpisodes.value.size)
        val isLargeReadingEntry = (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) && totalEps > 200
        if (isLargeReadingEntry) {
            val maxPrevCh = earlierSeasons.maxOfOrNull { s ->
                _episodesBySeason.value[s.seasonNumber]?.filter { !it.isExtra }?.maxOfOrNull { it.episodeNumber } ?: 0
            } ?: 0
            if (maxPrevCh > 0) applyReadingProgressTarget(mediaId, item, maxPrevCh)
            return@launch
        }

        val skipFillers = _isFillerSkipEnabled.value
        val pairs = mutableListOf<Pair<Int, Int>>()
        earlierSeasons.forEach { s ->
            val sEps = _episodesBySeason.value[s.seasonNumber]
            if (!sEps.isNullOrEmpty()) {
                val filtered = if (skipFillers) sEps.filter { !it.isFiller } else sEps
                pairs.addAll(filtered.map { it.seasonNumber to it.episodeNumber })
            } else if (s.episodeCount > 0) {
                pairs.addAll((1..s.episodeCount).map { s.seasonNumber to it })
            }
        }
        if (pairs.isNotEmpty()) {
            applyEpisodePairsAcrossSiblings(mediaId, item, pairs.distinct(), watched = true)
        }
    }
}
