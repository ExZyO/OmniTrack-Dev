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

internal fun DetailViewModel.initDetailViewModel() {
    if (preferenceManager != null) {
        viewModelScope.launch {
            preferenceManager.detailsPageSectionOrdersByMedia.collect {
                _sectionOrderByMedia.value = it
            }
        }
    }
    if (mediaId == -1L) {
        val ephemeral = EphemeralPreviewHolder.previewItem
        if (ephemeral != null) {
            _previewStack.value = listOf(ephemeral)
            _previewItem.value = ephemeral
            viewModelScope.launch(Dispatchers.IO) {
                val existing = repository.findExistingMedia(
                    anilistId = ephemeral.anilistId,
                    malId = ephemeral.malId,
                    tmdbId = ephemeral.tmdbId,
                    vndbId = ephemeral.vndbId,
                    igdbId = ephemeral.igdbId,
                    steamAppId = ephemeral.steamAppId,
                    openLibraryId = ephemeral.openLibraryId,
                    hardcoverId = ephemeral.hardcoverId,
                    isbn = ephemeral.isbn,
                    comicVineId = ephemeral.comicVineId,
                    metronId = ephemeral.metronId,
                    fanficWorkId = ephemeral.fanficWorkId,
                    fanficSourceUrl = ephemeral.fanficSourceUrl,
                    title = ephemeral.title,
                    mediaType = ephemeral.mediaType
                ) ?: com.omnitrack.app.data.artwork.ArtworkModelResolver.findLibraryMatch(
                    library = repository.getAllMediaSummaries().firstOrNull().orEmpty(),
                    mediaType = ephemeral.mediaType,
                    anilistId = ephemeral.anilistId,
                    malId = ephemeral.malId,
                    tmdbId = ephemeral.tmdbId,
                    imdbId = ephemeral.imdbId,
                    vndbId = ephemeral.vndbId,
                    steamAppId = ephemeral.steamAppId,
                    comicVineId = ephemeral.comicVineId,
                    metronId = ephemeral.metronId,
                    openLibraryId = ephemeral.openLibraryId,
                    fanficWorkId = ephemeral.fanficWorkId,
                    fanficSourceUrl = ephemeral.fanficSourceUrl,
                    title = ephemeral.title,
                    nativeTitle = ephemeral.nativeTitle
                )?.let { matched -> repository.getMediaByIdOnce(matched.id) }
                if (existing != null && existing.id > 0L) {
                    withContext(Dispatchers.Main) {
                        EphemeralPreviewHolder.previewItem = null
                        _previewStack.value = emptyList()
                        _previewItem.value = null
                        _mediaId.value = existing.id
                    }
                }
            }
        }
    }
    val active = ActiveSiblingHolder.activeSiblingIds
    if (mediaId <= 0L) {
        // Ephemeral previews (Discover, Search, Calendar, Related links) must never inherit
        // stale sibling lists from a previously opened Library tab or Group.
        ActiveSiblingHolder.clear()
        _stableSiblingIds.value = emptyList()
        _previousItem.value = null
        _nextItem.value = null
    } else if (active.isNotEmpty() && mediaId in active) {
        _stableSiblingIds.value = active
        updateSiblings(mediaId)
    } else {
        // ActiveSiblingHolder did not contain this entry (stale from another surface) — clear it
        // rather than binding unrelated previous/next entries.
        ActiveSiblingHolder.clear()
        _stableSiblingIds.value = emptyList()
        _previousItem.value = null
        _nextItem.value = null
    }

    // 0ms Synchronous Cache Hit: populate seasons and episodes at millisecond 0!
    if (mediaId > 0L) {
        restoreSeriesFromMemoryCache(latestRoomItemCache[mediaId], mediaId)
    } else if (mediaId == -1L) {
        val ephemeral = EphemeralPreviewHolder.previewItem
        if (ephemeral != null) {
            restoreSeriesFromMemoryCache(ephemeral, -1L)
        }
    }

    // 0ms Detail Aux Synchronous Cache Hit (Cast, Trailers, Recommendations, Reviews, Companies, Collection):
    val cachedAux = if (mediaId > 0L) {
        val cachedRoomItem = latestRoomItemCache[mediaId]
        val allowTmdbCacheFallback = cachedRoomItem != null && (
            cachedRoomItem.mediaType == MediaType.SHOW ||
            cachedRoomItem.mediaType == MediaType.MOVIE ||
            (cachedRoomItem.mediaType == MediaType.ANIME && (cachedRoomItem.anilistId == null || cachedRoomItem.anilistId <= 0L))
        )
        DetailAuxMemoryCache.getCacheKey(mediaId)?.let { DetailAuxMemoryCache.cache[it] }
            ?: cachedRoomItem?.let { DetailAuxMemoryCache.getCacheKey(it) }?.let { DetailAuxMemoryCache.cache[it] }
            ?: if (allowTmdbCacheFallback) {
                SeriesContentMemoryCache.resolvedTmdbIdCache[mediaId]?.let {
                    DetailAuxMemoryCache.cache[DetailAuxMemoryCache.getTmdbCacheKey("tv", it)]
                        ?: DetailAuxMemoryCache.cache[DetailAuxMemoryCache.getTmdbCacheKey("movie", it)]
                }
            } else null
    } else if (mediaId == -1L) {
        val ephemeral = EphemeralPreviewHolder.previewItem
        if (ephemeral != null) {
            val allowTmdbCacheFallback = ephemeral.mediaType == MediaType.SHOW ||
                ephemeral.mediaType == MediaType.MOVIE ||
                (ephemeral.mediaType == MediaType.ANIME && (ephemeral.anilistId == null || ephemeral.anilistId <= 0L))
            DetailAuxMemoryCache.getCacheKey(ephemeral)?.let { DetailAuxMemoryCache.cache[it] }
                ?: ephemeral.tmdbId?.takeIf { allowTmdbCacheFallback }?.let {
                    val t = if (ephemeral.mediaType == MediaType.MOVIE) "movie" else "tv"
                    DetailAuxMemoryCache.cache[DetailAuxMemoryCache.getTmdbCacheKey(t, it)]
                }
        } else null
    } else null

    if (cachedAux != null) {
        if (cachedAux.recommendations.isNotEmpty()) _recommendations.value = cachedAux.recommendations
        if (cachedAux.reviews.isNotEmpty()) _reviews.value = cachedAux.reviews
        if (cachedAux.cast.isNotEmpty()) _cast.value = cachedAux.cast
        if (cachedAux.trailers.isNotEmpty()) _trailers.value = cachedAux.trailers
        if (cachedAux.companies.isNotEmpty()) _companies.value = cachedAux.companies
        if (cachedAux.collectionName != null) {
            _collectionName.value = cachedAux.collectionName
            _collectionItems.value = cachedAux.collectionItems
        }
        if (cachedAux.animeCharacters.isNotEmpty()) _animeCharacters.value = cachedAux.animeCharacters
        if (cachedAux.animeStaff.isNotEmpty()) _animeStaff.value = cachedAux.animeStaff
        if (cachedAux.animeRelations.isNotEmpty()) _animeRelations.value = cachedAux.animeRelations
        if (cachedAux.animeAiring != null) _animeAiring.value = cachedAux.animeAiring
        if (cachedAux.nextAiringEpisode != null) _nextAiringEpisode.value = cachedAux.nextAiringEpisode
        if (cachedAux.englishTitle != null) _englishTitle.value = cachedAux.englishTitle
        if (cachedAux.romajiTitle != null) _romajiTitle.value = cachedAux.romajiTitle
        if (cachedAux.synonyms.isNotEmpty()) _synonyms.value = cachedAux.synonyms
        if (cachedAux.tags.isNotEmpty()) _tags.value = cachedAux.tags
        _popularity.value = cachedAux.popularity
        _favourites.value = cachedAux.favourites
        _durationMinutes.value = cachedAux.durationMinutes
        if (cachedAux.seasonAniListIds.isNotEmpty()) _seasonAniListIds.value = cachedAux.seasonAniListIds
        if (cachedAux.seasonMalIds.isNotEmpty()) _seasonMalIds.value = cachedAux.seasonMalIds
        _format.value = cachedAux.format
        _season.value = cachedAux.season
        _seasonYear.value = cachedAux.seasonYear
        _source.value = cachedAux.source
        _countryOfOrigin.value = cachedAux.countryOfOrigin
        _startDate.value = cachedAux.startDate
        _endDate.value = cachedAux.endDate
        if (cachedAux.externalLinks.isNotEmpty()) _externalLinks.value = cachedAux.externalLinks
        val prefInit = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val cachedInitLogo = cachedAux.heroClearLogoUrl?.takeIf {
            !it.contains("thetvdb.com") || prefInit == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }
        if (!cachedInitLogo.isNullOrBlank()) _heroClearLogoUrl.value = cachedInitLogo
        _isMangaSeasonGrouped.value = cachedAux.isMangaSeasonGrouped
        _novelDetailMeta.value = cachedAux.novelDetailMeta
        _vnDetailMeta.value = cachedAux.vnDetailMeta
        _gameDetailMeta.value = cachedAux.gameDetailMeta
        _bookDetailMeta.value = cachedAux.bookDetailMeta
        _comicDetailMeta.value = cachedAux.comicDetailMeta
        if (cachedAux.vnDiscussionComments.isNotEmpty() && _discussionComments.value.isEmpty()) {
            _discussionComments.value = cachedAux.vnDiscussionComments
        }
    }

    if (trackerTokenManager != null) {
        viewModelScope.launch(Dispatchers.IO) {
            trackerTokenManager.tokens.collect { tokens ->
                _anilistAuthToken.value = tokens.anilistToken
                _currentUsername.value = dantotsuCommentsRepository.getCurrentUsername()
                if (!tokens.anilistToken.isNullOrBlank()) {
                    dantotsuCommentsRepository.authenticate(tokens.anilistToken)
                    if (_currentUsername.value.isNullOrBlank()) {
                        _currentUsername.value = dantotsuCommentsRepository.getCurrentUsername()
                    }
                }
            }
        }
    }

    if (preferenceManager != null) {
        viewModelScope.launch {
            preferenceManager.preferredTitleLanguage.collect { langPref ->
                applyPreferredTitleLanguage(langPref)
            }
        }
    }

    // Cross-season sibling & linked custom season resolver (Anime S1/S2/S3 & manual linked entries)
    viewModelScope.launch(Dispatchers.IO) {
        combine(_mediaId, _previewItem, _seasonAniListIds, _seasonMalIds, _realSeasons) { mId, prev, alMap, malMap, seasons ->
            listOf(mId, prev?.id, alMap, malMap, seasons.map { it.seasonNumber to it.episodeCount })
        }.distinctUntilChanged().collectLatest {
            refreshSiblingSeasonBridge()
        }
    }

    if (mediaId == -1L) {
        val ephemeral = EphemeralPreviewHolder.previewItem
        if (ephemeral != null) {
            beginTransitionLoadingIfUncached(ephemeral)
            _previewStack.value = listOf(ephemeral)
            _previewItem.value = ephemeral
            syncPreviewEpisodeMeta(ephemeral)
            loadRecommendationsAndReviews(ephemeral)
            maybeEnrich(ephemeral)
        }
    } else if (mediaId > 0L) {
        // Library entries already live locally in Room with their cover, banner, clearart,
        // title, and progress — never block them behind a full-screen black loading spinner!
        // Still mask the nav crossfade: arm the reveal fade up front and hold content
        // invisible until the enter transition ends, so the library screen does not
        // ghost through (duplicated cover / white backdrop wash) while content pops in.
        _revealHoldMs.value = 220L
        _revealGeneration.update { if (it == 0) 1 else it }
        viewModelScope.launch {
            delay(600L)
            _revealHoldMs.value = 0L
        }
        viewModelScope.launch(Dispatchers.IO) {
            val item = repository.getMediaById(mediaId).firstOrNull()
            withContext(Dispatchers.Main.immediate) {
                if (item != null) {
                    onLibraryItemReady(item)
                } else {
                    finishTransitionLoading(triggerReveal = false)
                }
            }
        }
    }
}
