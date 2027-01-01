package com.omnitrack.app.ui.screens.detail

import androidx.lifecycle.viewModelScope
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.isCustomOnlyEntry
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.ui.screens.detail.components.CastMember
import com.omnitrack.app.ui.screens.detail.components.CommunityReview
import com.omnitrack.app.ui.screens.detail.components.MediaTrailer
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem

internal fun DetailViewModel.resetAuxFields() {
    loadedAuxKeys.clear()
    discussionFetchJob?.cancel()
    seriesFetchJob?.cancel()
    activeSeriesFetchKey = null
    rootAniListId = null
    _activeDiscussionAniListId.value = null
    _activeDiscussionTag.value = null
    _activeDiscussionSort.value = "newest"
    _seasonAniListIds.value = emptyMap()
    _seasonMalIds.value = emptyMap()
    _siblingSeasonWatched.value = emptySet()
    _siblingSeasonEntities.value = emptyMap()
    hydratedLinkedSeasonKeys.clear()
    allSeasonCommentsCache.clear()
    _collectionName.value = null
    _collectionItems.value = emptyList()
    _realSeasons.value = emptyList()
    _realEpisodes.value = emptyList()
    _episodesBySeason.value = emptyMap()
    _recommendations.value = emptyList()
    _reviews.value = emptyList()
    _discussionComments.value = emptyList()
    _englishTitle.value = null
    _romajiTitle.value = null
    _cast.value = emptyList()
    _trailers.value = emptyList()
    _companies.value = emptyList()
    _animeCharacters.value = emptyList()
    _animeStaff.value = emptyList()
    _animeRelations.value = emptyList()
    _animeAiring.value = null
    _nextAiringEpisode.value = null
    _synonyms.value = emptyList()
    _tags.value = emptyList()
    _popularity.value = null
    _favourites.value = null
    _durationMinutes.value = null
    _format.value = null
    _season.value = null
    _seasonYear.value = null
    _source.value = null
    _countryOfOrigin.value = null
    _startDate.value = null
    _endDate.value = null
    _externalLinks.value = emptyList()
    _fillerInfoMap.value = emptyMap()
    _heroClearLogoUrl.value = null
    _isMangaSeasonGrouped.value = false
    _novelDetailMeta.value = NovelDetailMeta()
    _vnDetailMeta.value = VnDetailMeta()
    _gameDetailMeta.value = GameDetailMeta()
    _bookDetailMeta.value = BookDetailMeta()
    _comicDetailMeta.value = ComicDetailMeta()
    _fanficAuxState.value = FanficDetailAuxState()
    _watchProviders.value = null
    _isLoadingWatchProviders.value = false
    _awards.value = emptyList()
    lastWatchAwardsKey = null
}

internal fun DetailViewModel.quickHasAuxCacheForPreview(
    anilistId: Long?,
    tmdbId: Long?,
    mediaType: MediaType,
    igdbId: Long? = null,
    steamAppId: Long? = null,
    openLibraryId: String? = null
): Boolean {
    if (mediaType == MediaType.BOOK && !openLibraryId.isNullOrBlank()) {
        if (DetailAuxMemoryCache.cache.containsKey("ol_$openLibraryId")) return true
    }
    if (mediaType == MediaType.GAME && igdbId != null && igdbId > 0L) {
        if (DetailAuxMemoryCache.cache.containsKey("igdb_$igdbId")) return true
    }
    if (mediaType == MediaType.GAME && steamAppId != null && steamAppId > 0L) {
        if (DetailAuxMemoryCache.cache.containsKey("steam_$steamAppId")) return true
    }
    if (anilistId != null && anilistId > 0L) {
        if (DetailAuxMemoryCache.cache.containsKey("anilist_${mediaType}_$anilistId")) return true
    }
    val allowTmdbKey = mediaType == MediaType.SHOW || mediaType == MediaType.MOVIE ||
        (mediaType == MediaType.ANIME && (anilistId == null || anilistId <= 0L))
    if (allowTmdbKey && tmdbId != null && tmdbId > 0L) {
        val tmdbKey = DetailAuxMemoryCache.getTmdbCacheKey(if (mediaType == MediaType.MOVIE) "movie" else "tv", tmdbId)
        if (DetailAuxMemoryCache.cache.containsKey(tmdbKey)) return true
    }
    return false
}

internal fun DetailViewModel.loadRecommendationsAndReviews(item: MediaItemEntity, force: Boolean = false) {
    if (item.isCustomOnlyEntry() && !force) {
        if (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) {
            populateLocalCustomSeries(item)
        }
        val gen = activeTransitionGen
        markTransitionAuxReady(gen)
        markTransitionSeriesReady(gen)
        return
    }
    if (_activeDiscussionAniListId.value == null) {
        _discussionComments.value = emptyList()
    }
    if (item.anilistId != null && item.anilistId > 0 && _activeDiscussionAniListId.value == null) {
        loadDiscussionComments(item.anilistId)
    }
    val isShowOrAnime = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME
    val isMangaSeries = item.mediaType == MediaType.MANGA
    val isNovelSeries = item.mediaType == MediaType.NOVEL

    if (isShowOrAnime || isMangaSeries || isNovelSeries) {
        val seriesKey = "${item.mediaType}_${item.id.takeIf { it > 0 } ?: item.anilistId ?: item.malId ?: item.tmdbId ?: "${item.platform ?: ""}_${item.title.lowercase().trim()}"}"
        val alreadyActiveOrLoaded = activeSeriesFetchKey == seriesKey &&
            (seriesFetchJob?.isActive == true || (_realSeasons.value.isNotEmpty() && _realEpisodes.value.isNotEmpty()))
        if (!alreadyActiveOrLoaded) {
            activeSeriesFetchKey = seriesKey
            when {
                isMangaSeries -> launchMangaSeriesFetch(item, allowCustomOnline = force)
                isNovelSeries -> launchNovelSeriesFetch(item, allowCustomOnline = force)
                else -> launchSeriesFetch(item)
            }
        }
    }

    val cacheKey = DetailAuxMemoryCache.getCacheKey(item)
    val allowTmdbAuxKey = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE ||
        (item.mediaType == MediaType.ANIME && (item.anilistId == null || item.anilistId <= 0L))
    val itemTmdbKey = if (allowTmdbAuxKey) {
        item.tmdbId?.let { DetailAuxMemoryCache.getTmdbCacheKey(if (item.mediaType == MediaType.MOVIE) "movie" else "tv", it) }
    } else null
    val idKey = if (item.id > 0L) DetailAuxMemoryCache.getCacheKey(item.id) else null

    // 1. Instant 0ms Memory Cache Hit
    val existingCached = (cacheKey?.let { DetailAuxMemoryCache.cache[it] })
        ?: (itemTmdbKey?.let { DetailAuxMemoryCache.cache[it] })
        ?: (idKey?.let { DetailAuxMemoryCache.cache[it] })

    // Reset or populate hero clear logo immediately so previous entry logo never sticks
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val isAllowedLogo = existingCached?.heroClearLogoUrl?.takeIf {
        !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    } ?: item.clearartUrl?.takeIf {
        !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    }
    _heroClearLogoUrl.value = isAllowedLogo

    if (existingCached != null) {
        if (existingCached.recommendations.isNotEmpty()) _recommendations.value = existingCached.recommendations
        if (existingCached.reviews.isNotEmpty()) _reviews.value = existingCached.reviews
        if (existingCached.cast.isNotEmpty()) _cast.value = existingCached.cast
        if (existingCached.trailers.isNotEmpty()) _trailers.value = existingCached.trailers
        if (existingCached.companies.isNotEmpty()) _companies.value = existingCached.companies
        if (existingCached.collectionName != null) {
            _collectionName.value = existingCached.collectionName
            _collectionItems.value = existingCached.collectionItems
        }
        if (existingCached.englishTitle != null) _englishTitle.value = existingCached.englishTitle
        if (existingCached.romajiTitle != null) _romajiTitle.value = existingCached.romajiTitle
        if (existingCached.seasonAniListIds.isNotEmpty()) _seasonAniListIds.value = existingCached.seasonAniListIds
        if (existingCached.synonyms.isNotEmpty()) _synonyms.value = existingCached.synonyms
        if (existingCached.tags.isNotEmpty()) _tags.value = existingCached.tags
        _popularity.value = existingCached.popularity
        _favourites.value = existingCached.favourites
        _durationMinutes.value = existingCached.durationMinutes
        _vnDetailMeta.value = existingCached.vnDetailMeta
        _gameDetailMeta.value = existingCached.gameDetailMeta
        if ((item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME) && existingCached.vnDiscussionComments.isNotEmpty()) {
            _discussionComments.value = existingCached.vnDiscussionComments
        }
    }

    val auxGen = activeTransitionGen
    recommendationFetchJob?.cancel()
    recommendationFetchJob = viewModelScope.launch(Dispatchers.IO) {
        fun isStillCurrentItem(): Boolean {
            if (!isActive) return false
            return if (item.id > 0L) {
                _previewItem.value == null && _mediaId.value == item.id
            } else {
                val cur = _previewItem.value
                cur != null && cur.id == item.id && cur.title == item.title && cur.mediaType == item.mediaType
            }
        }
        try {
        if (!_isTransitionLoading.value) {
            delay(250) // Let navigation entrance transition finish smoothly at locked 120 FPS
        }
        if (!isStillCurrentItem()) return@launch

        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val recs = mutableListOf<RecommendationItem>()
        val revs = mutableListOf<CommunityReview>()
        val castMembers = mutableListOf<CastMember>()
        val trailerList = mutableListOf<MediaTrailer>()
        val compList = mutableListOf<NetworkProductionCompany>()
        var fetchedCollName: String? = null
        var fetchedCollParts: List<RecommendationItem> = emptyList()

        existingCached?.let {
            if (!isStillCurrentItem()) return@launch
            recs.addAll(it.recommendations)
            revs.addAll(it.reviews)
            castMembers.addAll(it.cast)
            trailerList.addAll(it.trailers)
            compList.addAll(it.companies)
            fetchedCollName = it.collectionName
            fetchedCollParts = it.collectionItems
            if (it.animeCharacters.isNotEmpty()) _animeCharacters.value = it.animeCharacters
            if (it.animeStaff.isNotEmpty()) _animeStaff.value = it.animeStaff
            if (it.animeRelations.isNotEmpty()) _animeRelations.value = it.animeRelations
            if (it.animeAiring != null) _animeAiring.value = it.animeAiring
            if (it.nextAiringEpisode != null) _nextAiringEpisode.value = it.nextAiringEpisode
            if (it.englishTitle != null) _englishTitle.value = it.englishTitle
            if (it.romajiTitle != null) _romajiTitle.value = it.romajiTitle
            if (it.seasonAniListIds.isNotEmpty()) _seasonAniListIds.value = it.seasonAniListIds
            if (it.synonyms.isNotEmpty()) _synonyms.value = it.synonyms
            if (it.tags.isNotEmpty()) _tags.value = it.tags
            _popularity.value = it.popularity
            _favourites.value = it.favourites
            _durationMinutes.value = it.durationMinutes
            if (it.format != null) _format.value = it.format
            if (it.season != null) _season.value = it.season
            if (it.seasonYear != null) _seasonYear.value = it.seasonYear
            if (it.source != null) _source.value = it.source
            if (it.countryOfOrigin != null) _countryOfOrigin.value = it.countryOfOrigin
            if (it.startDate != null) _startDate.value = it.startDate
            if (it.endDate != null) _endDate.value = it.endDate
            if (it.externalLinks.isNotEmpty()) _externalLinks.value = it.externalLinks
            if (it.seasonMalIds.isNotEmpty()) _seasonMalIds.value = it.seasonMalIds
            if (it.heroClearLogoUrl != null && !(_heroClearLogoUrl.value?.contains("images.metahub.space", ignoreCase = true) == true && it.heroClearLogoUrl.contains("image.tmdb.org", ignoreCase = true))) {
                _heroClearLogoUrl.value = it.heroClearLogoUrl
            }
            _isMangaSeasonGrouped.value = it.isMangaSeasonGrouped
            _novelDetailMeta.value = it.novelDetailMeta
            _vnDetailMeta.value = it.vnDetailMeta
            _gameDetailMeta.value = it.gameDetailMeta
            _bookDetailMeta.value = it.bookDetailMeta
            if ((item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME || item.mediaType == MediaType.BOOK) && it.vnDiscussionComments.isNotEmpty()) {
                _discussionComments.value = it.vnDiscussionComments
            }
        }

        fun persistAuxCache() {
            if (!isStillCurrentItem()) return
            val aliasCandidate = com.omnitrack.app.data.search.mergeSearchAliases(
                item.searchAliases,
                item.title,
                item.nativeTitle,
                _englishTitle.value,
                _romajiTitle.value,
                *_synonyms.value.toTypedArray()
            )
            val resolvedEngForLibrary = _englishTitle.value?.trim()?.takeIf { it.isNotBlank() }
            val resolvedRomajiForLibrary = _romajiTitle.value?.trim()
            val shouldUpdateLibraryTitle =
                !item.isCustomEntry &&
                _preferredTitleLanguage.value == PreferredTitleLanguage.ENGLISH &&
                    resolvedEngForLibrary != null &&
                    !item.title.equals(resolvedEngForLibrary, ignoreCase = true) &&
                    (
                        (resolvedRomajiForLibrary != null && item.title.equals(resolvedRomajiForLibrary, ignoreCase = true)) ||
                            (!item.nativeTitle.isNullOrBlank() && item.title.equals(item.nativeTitle, ignoreCase = true)) ||
                            item.title.contains("-")
                        )
            if (item.id > 0L && ((!aliasCandidate.isNullOrBlank() && aliasCandidate != item.searchAliases) || shouldUpdateLibraryTitle)) {
                viewModelScope.launch(Dispatchers.IO) {
                    val latest = repository.getMediaByIdOnce(item.id) ?: return@launch
                    val merged = com.omnitrack.app.data.search.mergeSearchAliases(
                        latest.searchAliases,
                        aliasCandidate,
                        latest.title
                    )
                    // Re-check protection on the fresh row: shouldUpdateLibraryTitle
                    // was computed from the item captured when aux loading started,
                    // which may predate a title edit that turned protection on.
                    val nextTitle = if (
                        shouldUpdateLibraryTitle &&
                        !latest.isCustomEntry &&
                        resolvedEngForLibrary != null &&
                        !latest.title.equals(resolvedEngForLibrary, ignoreCase = true)
                    ) {
                        resolvedEngForLibrary
                    } else {
                        latest.title
                    }
                    if (merged != latest.searchAliases || nextTitle != latest.title) {
                        repository.updateMedia(latest.copy(title = nextTitle, searchAliases = merged))
                    }
                }
            }
            val aux = CachedDetailAux(
                recommendations = _recommendations.value,
                reviews = _reviews.value,
                cast = _cast.value,
                trailers = _trailers.value,
                companies = _companies.value,
                collectionName = _collectionName.value,
                collectionItems = _collectionItems.value,
                nextAiringEpisode = _nextAiringEpisode.value,
                animeCharacters = _animeCharacters.value,
                animeStaff = _animeStaff.value,
                animeRelations = _animeRelations.value,
                animeAiring = _animeAiring.value,
                englishTitle = _englishTitle.value,
                romajiTitle = _romajiTitle.value,
                seasonAniListIds = _seasonAniListIds.value,
                synonyms = _synonyms.value,
                tags = _tags.value,
                popularity = _popularity.value,
                favourites = _favourites.value,
                durationMinutes = _durationMinutes.value,
                format = _format.value,
                season = _season.value,
                seasonYear = _seasonYear.value,
                source = _source.value,
                countryOfOrigin = _countryOfOrigin.value,
                startDate = _startDate.value,
                endDate = _endDate.value,
                externalLinks = _externalLinks.value,
                seasonMalIds = _seasonMalIds.value,
                heroClearLogoUrl = _heroClearLogoUrl.value,
                isMangaSeasonGrouped = _isMangaSeasonGrouped.value,
                novelDetailMeta = _novelDetailMeta.value,
                vnDetailMeta = _vnDetailMeta.value,
                gameDetailMeta = _gameDetailMeta.value,
                bookDetailMeta = _bookDetailMeta.value,
                comicDetailMeta = _comicDetailMeta.value,
                vnDiscussionComments = if (item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME || item.mediaType == MediaType.BOOK || item.mediaType == MediaType.COMIC) _discussionComments.value else emptyList()
            )
            if (!isStillCurrentItem()) return
            if (cacheKey != null) DetailAuxMemoryCache.cache[cacheKey] = aux
            if (itemTmdbKey != null) DetailAuxMemoryCache.cache[itemTmdbKey] = aux
            if (idKey != null) DetailAuxMemoryCache.cache[idKey] = aux
        }

        if (item.mediaType == MediaType.VISUAL_NOVEL) {
            loadVisualNovelAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
            return@launch
        }
        if (item.mediaType == MediaType.GAME) {
            loadGameAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
            return@launch
        }
        if (item.mediaType == MediaType.BOOK) {
            loadBookAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
            return@launch
        }
        if (item.mediaType == MediaType.COMIC) {
            loadComicAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
            return@launch
        }
        if (item.mediaType == MediaType.FANFICTION ||
            (item.mediaType == MediaType.NOVEL && !item.fanficSourceUrl.isNullOrBlank())
        ) {
            loadFanficAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
            return@launch
        }
        if (item.tmdbId != null) {
            val (collName, collParts) = loadTmdbAux(
                scope = this,
                item = item,
                tmdbKey = tmdbKey,
                recs = recs,
                revs = revs,
                castMembers = castMembers,
                trailerList = trailerList,
                compList = compList,
                initialCollName = fetchedCollName,
                initialCollParts = fetchedCollParts,
                isStillCurrentItem = ::isStillCurrentItem,
                persistAuxCache = ::persistAuxCache
            )
            fetchedCollName = collName
            fetchedCollParts = collParts
        }
        loadAniListAndRemainingAux(
            scope = this,
            item = item,
            auxGen = auxGen,
            tmdbKey = tmdbKey,
            recs = recs,
            revs = revs,
            castMembers = castMembers,
            trailerList = trailerList,
            compList = compList,
            fetchedCollName = fetchedCollName,
            fetchedCollParts = fetchedCollParts,
            isStillCurrentItem = ::isStillCurrentItem,
            persistAuxCache = ::persistAuxCache
        )
        } finally {
            markTransitionAuxReady(auxGen)
        }
    }
}

internal fun DetailViewModel.replaceAuxStateForTarget(
    cached: CachedDetailAux?,
    fallbackLogo: String?,
    targetItem: MediaItemEntity?,
    targetId: Long
) {
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val cachedLogo = cached?.heroClearLogoUrl?.takeIf {
        !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    }
    val repoCachedLogo = targetItem?.let {
        EnrichmentRepository.getCachedClearart(it)?.takeIf { url ->
            !url.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }
    }
    _heroClearLogoUrl.value = cachedLogo ?: fallbackLogo ?: repoCachedLogo

    _activeDiscussionAniListId.value = null
    _activeDiscussionTag.value = null
    _activeDiscussionSort.value = "newest"
    _discussionComments.value = if ((targetItem?.mediaType == MediaType.VISUAL_NOVEL || targetItem?.mediaType == MediaType.GAME || targetItem?.mediaType == MediaType.BOOK) && cached != null) {
        cached.vnDiscussionComments
    } else {
        emptyList()
    }
    _fillerInfoMap.value = emptyMap()

    _recommendations.value = cached?.recommendations.orEmpty()
    _reviews.value = cached?.reviews.orEmpty()
    _cast.value = cached?.cast.orEmpty()
    _trailers.value = cached?.trailers.orEmpty()
    _companies.value = cached?.companies.orEmpty()
    _collectionName.value = cached?.collectionName
    _collectionItems.value = cached?.collectionItems.orEmpty()
    _animeCharacters.value = cached?.animeCharacters.orEmpty()
    _animeStaff.value = cached?.animeStaff.orEmpty()
    _animeRelations.value = cached?.animeRelations.orEmpty()
    _animeAiring.value = cached?.animeAiring
    _nextAiringEpisode.value = cached?.nextAiringEpisode
    _englishTitle.value = cached?.englishTitle
    _romajiTitle.value = cached?.romajiTitle
    _seasonAniListIds.value = cached?.seasonAniListIds.orEmpty()
    _seasonMalIds.value = cached?.seasonMalIds.orEmpty()
    _siblingSeasonWatched.value = emptySet()
    _siblingSeasonEntities.value = emptyMap()
    hydratedLinkedSeasonKeys.clear()
    _synonyms.value = cached?.synonyms.orEmpty()
    _tags.value = cached?.tags.orEmpty()
    _popularity.value = cached?.popularity
    _favourites.value = cached?.favourites
    _durationMinutes.value = cached?.durationMinutes
    _format.value = cached?.format
    _season.value = cached?.season
    _seasonYear.value = cached?.seasonYear
    _source.value = cached?.source
    _countryOfOrigin.value = cached?.countryOfOrigin
    _startDate.value = cached?.startDate
    _endDate.value = cached?.endDate
    _externalLinks.value = cached?.externalLinks.orEmpty()
    _isMangaSeasonGrouped.value = cached?.isMangaSeasonGrouped ?: false
    _novelDetailMeta.value = cached?.novelDetailMeta ?: NovelDetailMeta()
    _vnDetailMeta.value = cached?.vnDetailMeta ?: VnDetailMeta()
    _gameDetailMeta.value = cached?.gameDetailMeta ?: GameDetailMeta()
    _bookDetailMeta.value = cached?.bookDetailMeta ?: BookDetailMeta()
    _watchProviders.value = null
    _isLoadingWatchProviders.value = false
    _awards.value = emptyList()
    lastWatchAwardsKey = null
    hasUserManuallySelectedSeason = false
    autoSeasonAppliedForMediaId = null

    val resolvedTmdb = targetItem?.tmdbId ?: (if (targetId > 0L) SeriesContentMemoryCache.resolvedTmdbIdCache[targetId] else null)
    val cachedSeasons = SeriesContentMemoryCache.findSeasons(targetItem, resolvedTmdb, targetId, targetItem?.anilistId)
    val cachedGrouped = SeriesContentMemoryCache.findEpisodesBySeason(targetItem, resolvedTmdb, targetId, targetItem?.anilistId)
    val validSeasons = cachedSeasons?.filter { it.seasonNumber > 0 || it.episodeCount > 0 }.orEmpty()
    if (validSeasons.isNotEmpty()) {
        _realSeasons.value = validSeasons
        _episodesBySeason.value = cachedGrouped.orEmpty()
        val cachedWatched = if (targetId > 0L) {
            latestEpisodeProgressCache[targetId].orEmpty()
                .filter { it.isWatched }
                .map { it.seasonNumber to it.episodeNumber }
                .toSet() + _siblingSeasonWatched.value
        } else emptySet()
        val defaultSeason = if (targetItem == null || targetItem.mediaType == MediaType.SHOW || targetItem.mediaType == MediaType.ANIME) {
            resolveResumeSeasonNumber(
                seasons = validSeasons,
                episodesBySeason = cachedGrouped.orEmpty(),
                watchedEpisodes = cachedWatched,
                currentProgress = targetItem?.currentProgress?.toInt() ?: 0,
                preferredLinkedSeason = targetItem?.linkedSeasonNumber
            )
        } else {
            validSeasons.firstOrNull { it.seasonNumber > 0 }?.seasonNumber
                ?: validSeasons.first().seasonNumber
        }
        _selectedSeasonNumber.value = defaultSeason
        _realEpisodes.value = cachedGrouped?.get(defaultSeason).orEmpty()
        if (!cachedGrouped.isNullOrEmpty()) {
            refreshNextAiringEpisode(targetItem)
        }
    } else {
        _realSeasons.value = emptyList()
        _episodesBySeason.value = emptyMap()
        _realEpisodes.value = emptyList()
    }
}

internal fun DetailViewModel.applyCachedAux(cached: CachedDetailAux?, fallbackLogo: String?) {
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val cachedLogo = cached?.heroClearLogoUrl?.takeIf {
        !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    }
    _heroClearLogoUrl.value = cachedLogo ?: fallbackLogo
    if (cached == null) return

    _recommendations.value = cached.recommendations
    _reviews.value = cached.reviews
    _cast.value = cached.cast
    _trailers.value = cached.trailers
    _companies.value = cached.companies
    _collectionName.value = cached.collectionName
    _collectionItems.value = cached.collectionItems
    _animeCharacters.value = cached.animeCharacters
    _animeStaff.value = cached.animeStaff
    _animeRelations.value = cached.animeRelations
    _animeAiring.value = cached.animeAiring
    _nextAiringEpisode.value = cached.nextAiringEpisode
    _englishTitle.value = cached.englishTitle
    _romajiTitle.value = cached.romajiTitle
    _seasonAniListIds.value = cached.seasonAniListIds
    _seasonMalIds.value = cached.seasonMalIds
    _synonyms.value = cached.synonyms
    _tags.value = cached.tags
    _popularity.value = cached.popularity
    _favourites.value = cached.favourites
    _durationMinutes.value = cached.durationMinutes
    _format.value = cached.format
    _season.value = cached.season
    _seasonYear.value = cached.seasonYear
    _source.value = cached.source
    _countryOfOrigin.value = cached.countryOfOrigin
    _startDate.value = cached.startDate
    _endDate.value = cached.endDate
    _externalLinks.value = cached.externalLinks
    _isMangaSeasonGrouped.value = cached.isMangaSeasonGrouped
    _novelDetailMeta.value = cached.novelDetailMeta
    _vnDetailMeta.value = cached.vnDetailMeta
    _gameDetailMeta.value = cached.gameDetailMeta
    _bookDetailMeta.value = cached.bookDetailMeta
    if (cached.vnDiscussionComments.isNotEmpty() && _discussionComments.value.isEmpty()) {
        _discussionComments.value = cached.vnDiscussionComments
    }
}
