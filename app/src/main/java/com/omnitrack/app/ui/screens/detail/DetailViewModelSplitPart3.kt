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

fun DetailViewModel.openRelationPreview(relation: AnimeRelationItem) {
    val format = relation.format.uppercase()
    val targetType = when {
        relation.mediaType == MediaType.BOOK || format == "BOOK" -> MediaType.BOOK
        relation.mediaType == MediaType.GAME || format == "GAME" || format == "DLC" || format == "EXPANSION" || format == "REMAKE" || format == "REMASTER" -> MediaType.GAME
        relation.mediaType == MediaType.VISUAL_NOVEL || !relation.vndbId.isNullOrBlank() || format == "VN" || format == "VISUAL_NOVEL" -> MediaType.VISUAL_NOVEL
        relation.mediaType == MediaType.SHOW || format == "TV" || format == "SHOW" || format == "TV_SERIES" || format == "MINISERIES" -> MediaType.SHOW
        relation.mediaType == MediaType.MOVIE || format == "MOVIE" -> MediaType.MOVIE
        format == "MANGA" || format == "ONE_SHOT" -> MediaType.MANGA
        format == "NOVEL" -> MediaType.NOVEL
        else -> MediaType.ANIME
    }
    val anilistIdForLookup = relation.id.takeIf {
        it > 0L && (targetType == MediaType.ANIME || targetType == MediaType.MANGA || targetType == MediaType.NOVEL)
    }
    val igdbIdForLookup = relation.id.takeIf { it > 0L && targetType == MediaType.GAME }
    val tmdbIdForLookup = relation.tmdbId?.takeIf { it > 0L }
        ?: relation.id.takeIf { it > 0L && (targetType == MediaType.MOVIE || targetType == MediaType.SHOW) }
    val openLibraryIdForLookup = relation.openLibraryId?.takeIf { it.isNotBlank() }
    preArmPreviewLoadingIfUncached(
        anilistId = anilistIdForLookup,
        tmdbId = tmdbIdForLookup,
        mediaType = targetType,
        igdbId = igdbIdForLookup,
        openLibraryId = openLibraryIdForLookup
    )
    viewModelScope.launch(Dispatchers.IO) {
        val existing = repository.findExistingMedia(
            anilistId = anilistIdForLookup,
            tmdbId = tmdbIdForLookup,
            vndbId = relation.vndbId,
            igdbId = igdbIdForLookup,
            openLibraryId = openLibraryIdForLookup,
            title = relation.title,
            mediaType = targetType
        )
        val entityToOpen = existing ?: MediaItemEntity(
            id = -1L,
            title = relation.title,
            coverUrl = relation.coverUrl ?: "",
            bannerUrl = relation.bannerUrl,
            mediaType = targetType,
            anilistId = anilistIdForLookup,
            tmdbId = tmdbIdForLookup,
            vndbId = relation.vndbId,
            igdbId = igdbIdForLookup,
            openLibraryId = openLibraryIdForLookup,
            releaseYear = relation.year?.toString(),
            status = TrackingStatus.PLAN_TO_TRACK
        )
        withContext(Dispatchers.Main.immediate) {
            openPreviewInternal(entityToOpen)
        }
    }
}

internal fun DetailViewModel.previewMetaKey(item: MediaItemEntity): String =
    "${item.mediaType}_${item.anilistId ?: item.malId ?: item.tmdbId ?: item.title.lowercase().trim()}"

internal fun DetailViewModel.syncPreviewEpisodeMeta(item: MediaItemEntity?) {
    _previewEpisodeMeta.value = if (item == null || item.id > 0L) {
        emptyMap()
    } else {
        previewMetaCache[previewMetaKey(item)].orEmpty()
    }
}

internal fun DetailViewModel.isSeriesMediaType(type: MediaType): Boolean =
    type == MediaType.SHOW || type == MediaType.ANIME || type == MediaType.MANGA || type == MediaType.NOVEL

internal fun DetailViewModel.hasCachedSeries(entity: MediaItemEntity): Boolean {
    if (!isSeriesMediaType(entity.mediaType)) return true
    return SeriesContentMemoryCache.findSeasons(entity, entity.tmdbId, entity.id, entity.anilistId)?.isNotEmpty() == true
}

internal fun DetailViewModel.isVideoLogoNeeded(entity: MediaItemEntity): Boolean {
    val isVideoMedia = entity.mediaType == MediaType.SHOW || entity.mediaType == MediaType.MOVIE || entity.mediaType == MediaType.ANIME
    if (!isVideoMedia) return false
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val isShowOrMovieNonNative = (entity.mediaType == MediaType.SHOW || entity.mediaType == MediaType.MOVIE) &&
        pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    val existingLogo = entity.clearartUrl?.takeIf {
        it.isNotBlank() &&
            (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE) &&
            (!isShowOrMovieNonNative || !it.contains("image.tmdb.org", ignoreCase = true))
    } ?: EnrichmentRepository.getCachedClearart(entity)?.takeIf {
        (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE) &&
            (!isShowOrMovieNonNative || !it.contains("image.tmdb.org", ignoreCase = true))
    }
    return existingLogo.isNullOrBlank()
}

internal fun DetailViewModel.launchTransitionSafetyTimeout(gen: Long) {
    transitionLoadingJob?.cancel()
    transitionLoadingJob = viewModelScope.launch {
        delay(2400L)
        if (gen == activeTransitionGen && _isTransitionLoading.value) {
            finishTransitionLoading(triggerReveal = true)
        }
    }
}

internal fun DetailViewModel.syncTransitionFlagsForItem(entity: MediaItemEntity) {
    val hasAux = resolveAuxCache(entity.id, entity) != null
    val hasSeries = hasCachedSeries(entity)
    if (hasAux && hasSeries) {
        finishTransitionLoading(triggerReveal = false)
        return
    }
    transitionAuxReady = hasAux
    transitionSeriesReady = hasSeries
    transitionEnrichReady = !isVideoLogoNeeded(entity)
    evaluateTransitionBarrier(activeTransitionGen)
}

internal fun DetailViewModel.beginTransitionLoadingIfUncached(entity: MediaItemEntity) {
    val hasAux = resolveAuxCache(entity.id, entity) != null
    val hasSeries = hasCachedSeries(entity)
    if (hasAux && hasSeries) {
        finishTransitionLoading(triggerReveal = false)
        return
    }
    transitionLoadingJob?.cancel()
    transitionGraceJob?.cancel()
    activeTransitionGen += 1L
    val gen = activeTransitionGen
    transitionAuxReady = hasAux
    transitionSeriesReady = hasSeries
    transitionEnrichReady = !isVideoLogoNeeded(entity)
    _isTransitionLoading.value = true
    launchTransitionSafetyTimeout(gen)
    evaluateTransitionBarrier(gen)
}

internal fun DetailViewModel.markTransitionAuxReady(gen: Long) {
    if (gen != activeTransitionGen || transitionAuxReady) return
    transitionAuxReady = true
    if (_isTransitionLoading.value) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            evaluateTransitionBarrier(gen)
        }
    }
}

internal fun DetailViewModel.markTransitionSeriesReady(gen: Long) {
    if (gen != activeTransitionGen || transitionSeriesReady) return
    transitionSeriesReady = true
    if (_isTransitionLoading.value) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            evaluateTransitionBarrier(gen)
        }
    }
}

internal fun DetailViewModel.markTransitionEnrichReady(gen: Long) {
    if (gen != activeTransitionGen || transitionEnrichReady) return
    transitionEnrichReady = true
    if (_isTransitionLoading.value) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            evaluateTransitionBarrier(gen)
        }
    }
}

internal fun DetailViewModel.evaluateTransitionBarrier(gen: Long) {
    if (gen != activeTransitionGen || !_isTransitionLoading.value) return
    if (transitionAuxReady && transitionSeriesReady && transitionEnrichReady) {
        finishTransitionLoading(triggerReveal = true)
    } else if (transitionAuxReady && transitionSeriesReady && !transitionEnrichReady && transitionGraceJob?.isActive != true) {
        transitionGraceJob = viewModelScope.launch {
            delay(350L)
            if (gen == activeTransitionGen && _isTransitionLoading.value) {
                finishTransitionLoading(triggerReveal = true)
            }
        }
    }
}

internal fun DetailViewModel.finishTransitionLoading(triggerReveal: Boolean = false) {
    transitionLoadingJob?.cancel()
    transitionLoadingJob = null
    transitionGraceJob?.cancel()
    transitionGraceJob = null
    if (_isTransitionLoading.value) {
        if (triggerReveal) {
            _revealHoldMs.value = 0L
            _revealGeneration.update { it + 1 }
        }
        _isTransitionLoading.value = false
    }
}

fun DetailViewModel.cancelAuthorProfileLoading() {
    authorResolveJob?.cancel()
    authorResolveJob = null
    _isLoadingAuthorProfile.value = false
}

fun DetailViewModel.resolveAuthorProfileOnTap(
    authorName: String,
    roleHint: String? = null,
    onResult: (DetailViewModel.ResolvedAuthorProfile?) -> Unit
) {
    val cleanName = authorName.removePrefix("by ").trim()
    if (cleanName.isBlank()) {
        onResult(null)
        return
    }

    fun findInLoadedState(): DetailViewModel.ResolvedAuthorProfile? {
        val currentItem = _previewItem.value ?: uiState.value.item
        val mediaType = currentItem?.mediaType
        val bookProfile = if (mediaType == MediaType.BOOK) _bookDetailMeta.value.authorProfile else null
        if (bookProfile != null &&
            (cleanName.equals(bookProfile.name, ignoreCase = true) ||
                cleanName.equals(currentItem?.bookAuthor, ignoreCase = true) ||
                roleHint.equals("Author", ignoreCase = true))
        ) {
            return DetailViewModel.ResolvedAuthorProfile.BookAuthor(bookProfile)
        }
        if (mediaType != MediaType.VISUAL_NOVEL) {
            _animeStaff.value.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }?.let { staff ->
                return DetailViewModel.ResolvedAuthorProfile.AnimeStaff(staff)
            }
        }
        _comicDetailMeta.value.creators.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }?.let { creator ->
            return DetailViewModel.ResolvedAuthorProfile.ComicCreator(
                name = creator.name,
                role = roleHint ?: creator.role,
                imageUrl = null
            )
        }
        return null
    }

    findInLoadedState()?.let { immediate ->
        onResult(immediate)
        return
    }

    authorResolveJob?.cancel()
    _isLoadingAuthorProfile.value = true
    authorResolveJob = viewModelScope.launch {
        try {
            val activeEnrich = enrichmentFetchJob
            if (activeEnrich != null && activeEnrich.isActive) {
                kotlinx.coroutines.withTimeoutOrNull(3500L) {
                    activeEnrich.join()
                }
                findInLoadedState()?.let { loaded ->
                    _isLoadingAuthorProfile.value = false
                    onResult(loaded)
                    return@launch
                }
            }
            val fetched = withContext(Dispatchers.IO) {
                bookEnrichmentSource.searchAuthorProfileByName(cleanName)
            }
            _isLoadingAuthorProfile.value = false
            if (isActive) {
                onResult(fetched?.let { DetailViewModel.ResolvedAuthorProfile.BookAuthor(it) })
            }
        } catch (e: Exception) {
            _isLoadingAuthorProfile.value = false
            if (e !is kotlinx.coroutines.CancellationException && isActive) {
                onResult(null)
            }
        }
    }
}

fun DetailViewModel.updateEpisodeMetadata(
    seasonNumber: Int,
    episodeNumber: Int,
    userRating: Float?,
    userNote: String?,
    isBookmarked: Boolean,
    customLabel: String?,
    isNoteSpoiler: Boolean? = null
) {
    viewModelScope.launch(Dispatchers.IO) {
        val activePreview = _previewItem.value
        val targetMediaId = when {
            activePreview != null && activePreview.id > 0L -> activePreview.id
            activePreview != null -> -1L
            else -> _mediaId.value
        }
        if (targetMediaId > 0L) {
            repository.updateEpisodeMetadata(
                mediaId = targetMediaId,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                userRating = userRating,
                userNote = userNote,
                isBookmarked = isBookmarked,
                customLabel = customLabel,
                isNoteSpoiler = isNoteSpoiler
            )
            val current = repository.getMediaByIdOnce(targetMediaId)
            if (PreferenceManager.cachedTrackerAutoPushEnabled &&
                current != null &&
                (current.mediaType == MediaType.SHOW || current.mediaType == MediaType.ANIME)
            ) {
                trackerSyncEngine?.pushEpisodeRatingToMdblist(current, seasonNumber, episodeNumber, userRating)
                trackerSyncEngine?.pushEpisodeRatingToTrakt(current, seasonNumber, episodeNumber, userRating)
            }
        } else if (activePreview != null) {
            val key = previewMetaKey(activePreview)
            val existing = previewMetaCache[key].orEmpty().toMutableMap()
            val prev = existing[seasonNumber to episodeNumber]
            existing[seasonNumber to episodeNumber] = EpisodeProgressEntity(
                mediaId = -1L,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                isWatched = prev?.isWatched ?: false,
                watchedAtMs = prev?.watchedAtMs,
                userRating = userRating,
                userNote = userNote?.trim()?.takeIf { it.isNotBlank() },
                isNoteSpoiler = isNoteSpoiler ?: prev?.isNoteSpoiler ?: false,
                isBookmarked = isBookmarked,
                customLabel = customLabel?.trim()?.takeIf { it.isNotBlank() }
            )
            previewMetaCache[key] = existing
            _previewEpisodeMeta.value = existing
        }
    }
}

fun DetailViewModel.shareEpisodeCommentToTrakt(
    seasonNumber: Int,
    episodeNumber: Int,
    comment: String,
    spoiler: Boolean,
    onResult: (String) -> Unit
) {
    viewModelScope.launch(Dispatchers.IO) {
        val targetId = _mediaId.value
        val current = if (targetId > 0L) repository.getMediaByIdOnce(targetId) else _previewItem.value
        if (current == null) {
            withContext(Dispatchers.Main) { onResult("Could not load entry") }
            return@launch
        }
        val outcome = trackerSyncEngine?.pushEpisodeCommentToTrakt(current, seasonNumber, episodeNumber, comment, spoiler)
        val msg = outcome?.message ?: "Trakt sync unavailable"
        withContext(Dispatchers.Main) { onResult(msg) }
    }
}

fun DetailViewModel.syncSingleEpisodeRatingNow(
    seasonNumber: Int,
    episodeNumber: Int,
    rating: Float?,
    onResult: (String) -> Unit
) {
    viewModelScope.launch(Dispatchers.IO) {
        val targetId = _mediaId.value
        val current = if (targetId > 0L) repository.getMediaByIdOnce(targetId) else _previewItem.value
        if (current == null) {
            withContext(Dispatchers.Main) { onResult("Could not load entry") }
            return@launch
        }
        val engine = trackerSyncEngine
        if (engine == null) {
            withContext(Dispatchers.Main) { onResult("Sync engine unavailable") }
            return@launch
        }
        val succeeded = mutableListOf<String>()
        val failed = mutableListOf<String>()
        val traktRes = engine.pushEpisodeRatingToTrakt(current, seasonNumber, episodeNumber, rating)
        if (traktRes.success) {
            succeeded.add("Trakt")
        } else if (!traktRes.message.contains("not signed in", ignoreCase = true) &&
            !traktRes.message.contains("not applicable", ignoreCase = true)
        ) {
            failed.add("Trakt: ${traktRes.message}")
        }
        val mdbEnabled = com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistTrackerEnabled &&
            com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistApiKey.isNotBlank()
        if (mdbEnabled) {
            val mdbOk = engine.pushEpisodeRatingToMdblist(current, seasonNumber, episodeNumber, rating)
            if (mdbOk) succeeded.add("MDBList")
            else failed.add("MDBList: could not sync episode rating")
        }
        val msg = when {
            succeeded.isNotEmpty() -> "Synced episode rating to ${succeeded.joinToString(" · ")}"
            failed.isNotEmpty() -> failed.first()
            else -> "Connect Trakt or MDBList in Tracker Accounts first"
        }
        withContext(Dispatchers.Main) { onResult(msg) }
    }
}

fun DetailViewModel.loadRanobeBookDetail(bookId: Long, adjacentBookIds: List<Long> = emptyList()) {
    if (bookId <= 0L) return
    enrichmentRepository.getCachedRanobeBookDetail(bookId)?.let { cached ->
        _ranobeBookDetails.update { it + (bookId to cached) }
        applyRanobeBookRatingToEpisodes(bookId, cached.ratingScore)
    }
    viewModelScope.launch(Dispatchers.IO) {
        val detail = enrichmentRepository.fetchRanobeDbBookDetails(bookId)
        if (detail != null) {
            _ranobeBookDetails.update { it + (bookId to detail) }
            applyRanobeBookRatingToEpisodes(bookId, detail.ratingScore)
        }
        adjacentBookIds.filter { it > 0L && it != bookId }.distinct().take(2).forEach { adjId ->
            if (enrichmentRepository.getCachedRanobeBookDetail(adjId) == null) {
                val adjDetail = enrichmentRepository.fetchRanobeDbBookDetails(adjId)
                if (adjDetail != null) {
                    _ranobeBookDetails.update { it + (adjId to adjDetail) }
                    applyRanobeBookRatingToEpisodes(adjId, adjDetail.ratingScore)
                }
            }
        }
    }
}

internal fun DetailViewModel.applyRanobeBookRatingToEpisodes(bookId: Long, score: Float?) {
    if (score == null || score <= 0f) return
    _realEpisodes.update { list ->
        var changed = false
        val updated = list.map { ep ->
            if (ep.ranobeBookId == bookId && ep.voteAverage != score) {
                changed = true
                ep.copy(voteAverage = score)
            } else ep
        }
        if (changed) updated else list
    }
    _episodesBySeason.update { map ->
        var changed = false
        val updated = map.mapValues { (_, eps) ->
            eps.map { ep ->
                if (ep.ranobeBookId == bookId && ep.voteAverage != score) {
                    changed = true
                    ep.copy(voteAverage = score)
                } else ep
            }
        }
        if (changed) updated else map
    }
}

internal fun DetailViewModel.openPreviewInternal(previewEntity: MediaItemEntity) {
    recommendationFetchJob?.cancel()
    seriesFetchJob?.cancel()
    discussionFetchJob?.cancel()
    enrichmentFetchJob?.cancel()

    skipTransitionArmForId = -1L
    lastLoadedLibraryId = -1L
    loadedAuxKeys.clear()
    hydratedLinkedSeasonKeys.clear()
    activeSeriesFetchKey = null
    rootAniListId = null
    allSeasonCommentsCache.clear()

    beginTransitionLoadingIfUncached(previewEntity)
    val cachedAux = resolveAuxCache(previewEntity.id, previewEntity)
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val previewLogo = previewEntity.clearartUrl?.takeIf {
        !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    }
    replaceAuxStateForTarget(cachedAux, previewLogo, previewEntity, previewEntity.id)
    syncPreviewEpisodeMeta(previewEntity)
    _previewStack.update { it + previewEntity }
    _previewItem.value = previewEntity
    loadRecommendationsAndReviews(previewEntity)
    maybeEnrich(previewEntity, force = true)
}

fun DetailViewModel.closePreview(): Boolean {
    activeTransitionGen += 1L
    finishTransitionLoading(triggerReveal = false)
    if (_previewStack.value.isEmpty() && _previewItem.value == null && EphemeralPreviewHolder.previewItem == null) {
        return false
    }
    if (_previewStack.value.size > 1) {
        recommendationFetchJob?.cancel()
        seriesFetchJob?.cancel()
        discussionFetchJob?.cancel()
        enrichmentFetchJob?.cancel()
        loadedAuxKeys.clear()
        activeSeriesFetchKey = null
        rootAniListId = null
        allSeasonCommentsCache.clear()

        _previewStack.update { it.dropLast(1) }
        val newTop = _previewStack.value.last()
        val cachedAux = resolveAuxCache(newTop.id, newTop)
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val topLogo = newTop.clearartUrl?.takeIf {
            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }
        replaceAuxStateForTarget(cachedAux, topLogo, newTop, newTop.id)
        _previewItem.value = newTop
        syncPreviewEpisodeMeta(newTop)
        loadRecommendationsAndReviews(newTop)
        maybeEnrich(newTop)
        return true
    }
    val currentId = _mediaId.value
    if (currentId > 0L) {
        recommendationFetchJob?.cancel()
        seriesFetchJob?.cancel()
        discussionFetchJob?.cancel()
        enrichmentFetchJob?.cancel()

        skipTransitionArmForId = currentId
        lastLoadedLibraryId = currentId
        loadedAuxKeys.clear()
        activeSeriesFetchKey = null
        rootAniListId = null
        allSeasonCommentsCache.clear()

        val targetItem = latestRoomItemCache[currentId]
        val cachedAux = resolveAuxCache(currentId, targetItem)
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val targetLogo = targetItem?.clearartUrl?.takeIf {
            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }

        _previewStack.value = emptyList()
        _previewItem.value = null
        EphemeralPreviewHolder.previewItem = null
        syncPreviewEpisodeMeta(null)
        replaceAuxStateForTarget(cachedAux, targetLogo, targetItem, currentId)
        viewModelScope.launch(Dispatchers.IO) {
            val item = targetItem ?: repository.getMediaById(currentId).firstOrNull()
            if (item != null && _previewItem.value == null && _mediaId.value == currentId) {
                withContext(Dispatchers.Main.immediate) {
                    onLibraryItemReady(item)
                }
            }
        }
        return true
    }
    // Root ephemeral preview: keep _previewItem intact during NavHost popExitTransition so screen never flashes black
    EphemeralPreviewHolder.previewItem = null
    _previewStack.value = emptyList()
    return false
}

fun DetailViewModel.clearAllPreviews() {
    activeTransitionGen += 1L
    finishTransitionLoading(triggerReveal = false)
    recommendationFetchJob?.cancel()
    seriesFetchJob?.cancel()
    discussionFetchJob?.cancel()
    enrichmentFetchJob?.cancel()
    scrollOffsetStack.clear()
    EphemeralPreviewHolder.previewItem = null
    _previewStack.value = emptyList()
    if (_mediaId.value > 0L) {
        _previewItem.value = null
    }
    syncPreviewEpisodeMeta(null)
}
