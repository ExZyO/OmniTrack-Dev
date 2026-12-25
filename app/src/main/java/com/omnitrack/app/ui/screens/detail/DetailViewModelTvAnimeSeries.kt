package com.omnitrack.app.ui.screens.detail

import androidx.lifecycle.viewModelScope
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.NextAiringEpisode
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.Episode
import com.omnitrack.app.ui.components.Season
import com.omnitrack.app.util.AirDateUtils
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DetailViewModel.launchSeriesFetch(item: MediaItemEntity) {
    val seriesGen = activeTransitionGen
    seriesFetchJob?.cancel()
    seriesFetchJob = viewModelScope.launch(Dispatchers.IO) {
        try {
        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val omdbKey = preferenceManager?.omdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?.also { PreferenceManager.cachedOmdbApiKey = it }
            ?: PreferenceManager.cachedOmdbApiKey.trim()
        var resolvedTmdbId = item.tmdbId
        var resolvedImdbId = item.imdbId ?: (if (item.id > 0L) SeriesContentMemoryCache.resolvedImdbIdCache[item.id] else null)
        val isShowOrAnime = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME

        var effectiveAnilistId = item.anilistId
        if (effectiveAnilistId == null && item.mediaType == MediaType.ANIME && item.title.isNotBlank()) {
            effectiveAnilistId = enrichmentRepository.searchAniListForAnime(item.title, item.nativeTitle)
        }

        val aniZipMapping = if (item.mediaType == MediaType.ANIME && effectiveAnilistId != null && effectiveAnilistId > 0) {
            enrichmentRepository.fetchAniZipMapping(effectiveAnilistId)
        } else null

        val isAnimeMovie = item.mediaType == MediaType.ANIME && (
            aniZipMapping?.isMovie == true ||
                item.platform.equals("MOVIE", ignoreCase = true) ||
                _format.value.equals("MOVIE", ignoreCase = true) ||
                (item.totalProgress == 1.0 && aniZipMapping != null && aniZipMapping.episodeCount <= 1 && !aniZipMapping.type.equals("TV", ignoreCase = true))
            )
        if (isAnimeMovie) {
            _realSeasons.value = emptyList()
            _realEpisodes.value = emptyList()
            _episodesBySeason.value = emptyMap()
            if (item.id > 0L) refreshSiblingSeasonBridge()
            markTransitionSeriesReady(seriesGen)
            return@launch
        }

        if (resolvedTmdbId == null && isShowOrAnime) {
            if (item.id > 0L) {
                resolvedTmdbId = SeriesContentMemoryCache.resolvedTmdbIdCache[item.id]
            }
            if (resolvedTmdbId == null && aniZipMapping != null && !aniZipMapping.isMovie && aniZipMapping.tmdbId != null) {
                resolvedTmdbId = aniZipMapping.tmdbId
                if (item.id > 0L) {
                    SeriesContentMemoryCache.resolvedTmdbIdCache[item.id] = resolvedTmdbId
                }
            }
            if (resolvedTmdbId == null && item.title.isNotBlank()) {
                val found = enrichmentRepository.searchTmdbForAnime(item.title, tmdbKey, item.nativeTitle)
                if (found != null && !found.second) {
                    resolvedTmdbId = found.first
                    if (item.id > 0L) {
                        SeriesContentMemoryCache.resolvedTmdbIdCache[item.id] = resolvedTmdbId
                        if (PreferenceManager.cachedTrackerAutoBindEnabled) {
                            val cur = repository.getMediaById(item.id).firstOrNull()
                            if (cur != null && cur.tmdbId == null) {
                                repository.updateMedia(cur.copy(tmdbId = resolvedTmdbId))
                            }
                        }
                    } else if (PreferenceManager.cachedTrackerAutoBindEnabled && _previewItem.value != null && _previewItem.value?.tmdbId == null) {
                        val cur = _previewItem.value!!
                        val updated = cur.copy(tmdbId = resolvedTmdbId)
                        _previewItem.value = updated
                        _previewStack.update { stack ->
                            if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
                        }
                    }
                }
            }
        }

        val watchedPairs = if (item.id > 0L) {
            repository.getEpisodeProgressOnce(item.id)
                .filter { it.isWatched }
                .map { it.seasonNumber to it.episodeNumber }
                .toSet() + _siblingSeasonWatched.value
        } else emptySet()

        if (resolvedTmdbId != null && isShowOrAnime) {
            try {
                val tmdbId = resolvedTmdbId
                if (resolvedImdbId == null && effectiveAnilistId != null && effectiveAnilistId > 0) {
                    resolvedImdbId = enrichmentRepository.fetchAniZipImdbId(effectiveAnilistId)
                }
                if (resolvedImdbId == null) {
                    resolvedImdbId = enrichmentRepository.fetchTmdbImdbId(tmdbId, false, tmdbKey)
                }
                if (resolvedImdbId != null) {
                    if (item.id > 0L) {
                        SeriesContentMemoryCache.resolvedImdbIdCache[item.id] = resolvedImdbId
                    }
                    SeriesContentMemoryCache.resolvedImdbIdCache[tmdbId] = resolvedImdbId
                }

                // Instant 0ms cache retrieval (re-verify episode ratings if key state changed or stale non-IMDb ratings)
                val cachedSeasons = SeriesContentMemoryCache.findSeasons(item, tmdbId, item.id, effectiveAnilistId)
                val cachedGrouped = SeriesContentMemoryCache.findEpisodesBySeason(item, tmdbId, item.id, effectiveAnilistId)
                val cacheRatingsValid = cachedGrouped != null && cachedGrouped.values.all {
                    areEpisodeRatingsCacheValid(it, omdbKey)
                }
                if (cachedSeasons != null && cachedSeasons.isNotEmpty() && cacheRatingsValid) {
                    val validCached = cachedSeasons.filter { it.seasonNumber > 0 || it.episodeCount > 0 }
                    _realSeasons.value = validCached
                    if (!cachedGrouped.isNullOrEmpty()) {
                        _episodesBySeason.value = cachedGrouped
                        val initialTarget = if (!hasUserManuallySelectedSeason) {
                            resolveResumeSeasonNumber(
                                seasons = validCached,
                                episodesBySeason = cachedGrouped,
                                watchedEpisodes = watchedPairs,
                                currentProgress = item.currentProgress.toInt(),
                                preferredLinkedSeason = item.linkedSeasonNumber
                            ).also {
                                if (item.id > 0L) autoSeasonAppliedForMediaId = item.id
                            }
                        } else if (cachedGrouped.containsKey(_selectedSeasonNumber.value)) {
                            _selectedSeasonNumber.value
                        } else {
                            validCached.firstOrNull { it.seasonNumber > 0 }?.seasonNumber ?: validCached.first().seasonNumber
                        }
                        _selectedSeasonNumber.value = initialTarget
                        _realEpisodes.value = cachedGrouped[initialTarget].orEmpty()
                        if (item.id > 0L) {
                            refreshSiblingSeasonBridge()
                            if (!hasUserManuallySelectedSeason && isShowOrAnime && _realSeasons.value.isNotEmpty()) {
                                val combinedWatched = watchedPairs + _siblingSeasonWatched.value
                                val postBridgeTarget = resolveResumeSeasonNumber(
                                    seasons = _realSeasons.value,
                                    episodesBySeason = _episodesBySeason.value,
                                    watchedEpisodes = combinedWatched,
                                    currentProgress = item.currentProgress.toInt(),
                                    preferredLinkedSeason = item.linkedSeasonNumber
                                )
                                if (postBridgeTarget != _selectedSeasonNumber.value) {
                                    selectSeason(postBridgeTarget, isUserAction = false)
                                }
                            }
                        }
                        refreshNextAiringEpisode(item)
                        markTransitionSeriesReady(seriesGen)
                        return@launch
                    }
                }

                val targetSeasonToPreload = if (!hasUserManuallySelectedSeason) {
                    watchedPairs.filter { it.first > 0 }.maxOfOrNull { it.first }
                        ?: item.linkedSeasonNumber?.takeIf { it > 0 }
                        ?: _selectedSeasonNumber.value.takeIf { it > 0 }
                        ?: 1
                } else {
                    if (_selectedSeasonNumber.value > 0) _selectedSeasonNumber.value else 1
                }

                // Parallel Fast Path (Chimanew / EaZy Nuvio+ Architecture):
                // Concurrently resolve seasons and prefetch target season episodes over multiplexed HTTP/2 sockets
                val (seasons, preloadedEps) = coroutineScope {
                    val seasonsDeferred = async(Dispatchers.IO) {
                        enrichmentRepository.fetchTvSeasons(tmdbId, tmdbKey, item.title, resolvedImdbId, effectiveAnilistId)
                    }
                    val epsDeferred = async(Dispatchers.IO) {
                        val cached = SeriesContentMemoryCache.findSeasonEpisodes(item, tmdbId, targetSeasonToPreload, item.id, effectiveAnilistId)
                            ?.takeIf { areEpisodeRatingsCacheValid(it, omdbKey) }
                        cached ?: enrichmentRepository.fetchTvSeasonEpisodes(tmdbId, targetSeasonToPreload, tmdbKey, resolvedImdbId, item.title, effectiveAnilistId)
                    }
                    seasonsDeferred.await() to epsDeferred.await()
                }

                currentCoroutineContext().ensureActive()
                if (seasons.isNotEmpty()) {
                    val validSeasons = seasons.filter { it.seasonNumber > 0 || it.episodeCount > 0 }
                    val sortedSeasons = validSeasons.sortedWith(compareBy({ if (it.seasonNumber == 0) Int.MAX_VALUE else it.seasonNumber }))
                    SeriesContentMemoryCache.putSeasons(item, tmdbId, sortedSeasons, effectiveAnilistId)
                    currentCoroutineContext().ensureActive()
                    _realSeasons.value = sortedSeasons

                    val currentSelected = _selectedSeasonNumber.value
                    val seasonToSelect = if (!hasUserManuallySelectedSeason) {
                        val autoTarget = resolveResumeSeasonNumber(
                            seasons = sortedSeasons,
                            episodesBySeason = _episodesBySeason.value,
                            watchedEpisodes = watchedPairs,
                            currentProgress = item.currentProgress.toInt(),
                            preferredLinkedSeason = item.linkedSeasonNumber
                        )
                        _selectedSeasonNumber.value = autoTarget
                        if (item.id > 0L) autoSeasonAppliedForMediaId = item.id
                        autoTarget
                    } else if (sortedSeasons.any { it.seasonNumber == currentSelected }) {
                        currentSelected
                    } else {
                        val defaultSeason = sortedSeasons.firstOrNull { it.seasonNumber > 0 } ?: sortedSeasons.first()
                        _selectedSeasonNumber.value = defaultSeason.seasonNumber
                        defaultSeason.seasonNumber
                    }

                    // Use the concurrently preloaded episodes if target matches (0ms delay!)
                    var selectedEps = if (seasonToSelect == targetSeasonToPreload && preloadedEps.isNotEmpty()) {
                        preloadedEps
                    } else {
                        val selectedCached = SeriesContentMemoryCache.findSeasonEpisodes(item, tmdbId, seasonToSelect, item.id, effectiveAnilistId)
                            ?.takeIf { areEpisodeRatingsCacheValid(it, omdbKey) }
                        selectedCached ?: enrichmentRepository.fetchTvSeasonEpisodes(tmdbId, seasonToSelect, tmdbKey, resolvedImdbId, item.title, effectiveAnilistId)
                    }

                    // Bleach / Anime large season fallback: if TMDb episodes are empty, query AniZip
                    if (selectedEps.isEmpty() && effectiveAnilistId != null && effectiveAnilistId > 0) {
                        val aniZipAll = enrichmentRepository.fetchAniZipEpisodes(effectiveAnilistId)
                        val aniZipBySeason = aniZipAll.groupBy { it.seasonNumber }
                        val matched = aniZipBySeason[seasonToSelect] ?: aniZipAll
                        if (matched.isNotEmpty()) {
                            selectedEps = enrichmentRepository.enrichEpisodesWithAccurateRatings(
                                matched, resolvedImdbId, seasonToSelect, omdbApiKey = omdbKey, showTitle = item.title, tmdbId = item.tmdbId
                            )
                        }
                    }

                    currentCoroutineContext().ensureActive()
                    if (selectedEps.isNotEmpty()) {
                        SeriesContentMemoryCache.putSeasonEpisodes(item, tmdbId, seasonToSelect, selectedEps, effectiveAnilistId)
                        val cur = _episodesBySeason.value.toMutableMap()
                        cur[seasonToSelect] = selectedEps
                        _episodesBySeason.value = cur
                        _realEpisodes.value = selectedEps
                        refreshNextAiringEpisode(item)
                    }
                    markTransitionSeriesReady(seriesGen)

                    // 2. BACKGROUND PATH: Progressively load remaining seasons without blocking UI!
                    launch(Dispatchers.IO) {
                        val remaining = sortedSeasons.filter { it.seasonNumber != seasonToSelect }
                        remaining.forEach { s ->
                            currentCoroutineContext().ensureActive()
                            val cached = SeriesContentMemoryCache.findSeasonEpisodes(item, tmdbId, s.seasonNumber, item.id, effectiveAnilistId)
                                ?.takeIf { areEpisodeRatingsCacheValid(it, omdbKey) }
                            val eps = cached ?: enrichmentRepository.fetchTvSeasonEpisodes(tmdbId, s.seasonNumber, tmdbKey, resolvedImdbId, item.title, effectiveAnilistId)
                            if (eps.isNotEmpty()) {
                                currentCoroutineContext().ensureActive()
                                SeriesContentMemoryCache.putSeasonEpisodes(item, tmdbId, s.seasonNumber, eps, effectiveAnilistId)
                                val cur = _episodesBySeason.value.toMutableMap()
                                cur[s.seasonNumber] = eps
                                _episodesBySeason.value = cur
                            }
                        }
                        currentCoroutineContext().ensureActive()
                        SeriesContentMemoryCache.putEpisodesBySeason(item, tmdbId, _episodesBySeason.value, effectiveAnilistId)
                        refreshNextAiringEpisode(item)
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }

        currentCoroutineContext().ensureActive()

        // 3. AniZip Anime Fallback (for Anime Specials, OVAs, and Side-Stories missing TMDb TV mappings)
        if ((_realSeasons.value.isEmpty() || _realEpisodes.value.isEmpty()) && item.mediaType == MediaType.ANIME && effectiveAnilistId != null && effectiveAnilistId > 0) {
            try {
                val aniZipEps = enrichmentRepository.fetchAniZipEpisodes(effectiveAnilistId)
                currentCoroutineContext().ensureActive()
                if (aniZipEps.isNotEmpty()) {
                    val grouped = aniZipEps.groupBy { it.seasonNumber }
                    if (_realSeasons.value.isEmpty()) {
                        val constructedSeasons = grouped.map { (sNum, eps) ->
                            com.omnitrack.app.data.model.MediaSeason(
                                seasonNumber = sNum,
                                name = if (sNum == 0) "Specials" else "Season $sNum",
                                episodeCount = eps.size,
                                posterUrl = null,
                                airDate = eps.firstOrNull()?.airDate
                            )
                        }.sortedWith(compareBy({ if (it.seasonNumber == 0) Int.MAX_VALUE else it.seasonNumber }))

                        _realSeasons.value = constructedSeasons
                        _episodesBySeason.value = grouped
                        val defaultSeason = if (!hasUserManuallySelectedSeason) {
                            resolveResumeSeasonNumber(
                                seasons = constructedSeasons,
                                episodesBySeason = grouped,
                                watchedEpisodes = watchedPairs,
                                currentProgress = item.currentProgress.toInt(),
                                preferredLinkedSeason = item.linkedSeasonNumber
                            ).also {
                                if (item.id > 0L) autoSeasonAppliedForMediaId = item.id
                            }
                        } else {
                            constructedSeasons.firstOrNull { it.seasonNumber > 0 }?.seasonNumber
                                ?: constructedSeasons.first().seasonNumber
                        }
                        _selectedSeasonNumber.value = defaultSeason
                        _realEpisodes.value = grouped[defaultSeason].orEmpty()
                        SeriesContentMemoryCache.putSeasons(item, resolvedTmdbId, constructedSeasons, effectiveAnilistId)
                        SeriesContentMemoryCache.putEpisodesBySeason(item, resolvedTmdbId, grouped, effectiveAnilistId)
                    } else if (_realEpisodes.value.isEmpty()) {
                        val selSeason = _selectedSeasonNumber.value
                        val fallbackSeasonEps = grouped[selSeason] ?: grouped.values.flatten()
                        if (fallbackSeasonEps.isNotEmpty()) {
                            val cur = _episodesBySeason.value.toMutableMap()
                            cur[selSeason] = fallbackSeasonEps
                            _episodesBySeason.value = cur
                            _realEpisodes.value = fallbackSeasonEps
                        }
                    }
                    refreshNextAiringEpisode(item)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.d("DetailViewModel", "AniZip fallback episodes error: ${e.message}")
            }
        }

        currentCoroutineContext().ensureActive()

        // 4. Synthesize episodes from total progress only for short <= 26 episode shows missing all metadata
        if (_realSeasons.value.isEmpty() && _realEpisodes.value.isEmpty() && (item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME)) {
            val totalCount = item.totalProgress?.toInt()
            if (totalCount != null && totalCount > 0 && totalCount <= 26) {
                val synEps = (1..totalCount).map { epNum ->
                    com.omnitrack.app.data.model.MediaEpisode(
                        id = epNum.toLong(),
                        episodeNumber = epNum,
                        seasonNumber = 1,
                        title = "Episode $epNum",
                        overview = null,
                        stillUrl = null,
                        airDate = null
                    )
                }
                val synSeason = com.omnitrack.app.data.model.MediaSeason(
                    seasonNumber = 1,
                    name = "Season 1",
                    episodeCount = totalCount,
                    posterUrl = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl,
                    airDate = item.releaseYear
                )
                _realSeasons.value = listOf(synSeason)
                _episodesBySeason.value = mapOf(1 to synEps)
                _selectedSeasonNumber.value = 1
                _realEpisodes.value = synEps
            }
        }
        if (item.id > 0L) {
            refreshSiblingSeasonBridge()
            if (!hasUserManuallySelectedSeason && isShowOrAnime && _realSeasons.value.isNotEmpty()) {
                val combinedWatched = watchedPairs + _siblingSeasonWatched.value
                val postBridgeTarget = resolveResumeSeasonNumber(
                    seasons = _realSeasons.value,
                    episodesBySeason = _episodesBySeason.value,
                    watchedEpisodes = combinedWatched,
                    currentProgress = item.currentProgress.toInt(),
                    preferredLinkedSeason = item.linkedSeasonNumber
                )
                if (postBridgeTarget != _selectedSeasonNumber.value) {
                    selectSeason(postBridgeTarget, isUserAction = false)
                }
            }
        }
        } finally {
            markTransitionSeriesReady(seriesGen)
        }
    }
}

internal fun DetailViewModel.refreshNextAiringEpisode(item: MediaItemEntity? = null) {
    val allEpisodes = _episodesBySeason.value.values.flatten()
    if (allEpisodes.isEmpty()) return

    val todayIso = AirDateUtils.todayIsoDate()
    val futureEpisodes = allEpisodes.filter { ep ->
        val date = ep.airDate ?: return@filter false
        val days = AirDateUtils.daysUntilExplicitRelease(todayIso, date)
        days != null && days >= 0
    }.sortedWith(compareBy(
        { AirDateUtils.daysUntilExplicitRelease(todayIso, it.airDate) ?: Int.MAX_VALUE },
        { it.seasonNumber },
        { it.episodeNumber }
    ))

    val candidate = futureEpisodes.firstOrNull()
    if (candidate != null) {
        val daysUntil = AirDateUtils.daysUntilExplicitRelease(todayIso, candidate.airDate) ?: 0
        _nextAiringEpisode.value = NextAiringEpisode(
            seasonNumber = candidate.seasonNumber,
            episodeNumber = candidate.episodeNumber,
            title = candidate.title.takeIf { it.isNotBlank() },
            airDate = candidate.airDate,
            timeUntilAiringSec = daysUntil.toLong() * 86400L
        )
    }

    val targetItem = item ?: _previewItem.value
    if (targetItem != null && targetItem.mediaType == MediaType.ANIME) {
        viewModelScope.launch(Dispatchers.IO) {
            val aniListNext = enrichmentRepository.fetchAniListNextAiring(targetItem.title, candidate?.seasonNumber)
            if (aniListNext != null) {
                _nextAiringEpisode.value = _nextAiringEpisode.value?.copy(
                    airingAtEpochSec = aniListNext.airingAtEpochSec,
                    timeUntilAiringSec = aniListNext.timeUntilAiringSec,
                    title = _nextAiringEpisode.value?.title ?: aniListNext.title
                ) ?: aniListNext
            }
        }
    }
}

internal fun DetailViewModel.resolveResumeSeasonNumber(
    seasons: List<MediaSeason>,
    episodesBySeason: Map<Int, List<MediaEpisode>>,
    watchedEpisodes: Set<Pair<Int, Int>>,
    currentProgress: Int = 0,
    preferredLinkedSeason: Int? = null
): Int {
    if (seasons.isEmpty()) return preferredLinkedSeason?.takeIf { it > 0 } ?: 1
    val regularSeasons = seasons.filter { it.seasonNumber > 0 }.sortedBy { it.seasonNumber }
    val orderedSeasons = if (regularSeasons.isNotEmpty()) regularSeasons else seasons.sortedBy { it.seasonNumber }

    val watchedRegular = watchedEpisodes.filter { (s, e) ->
        s > 0 && e > 0 && e < 100_000 &&
            episodesBySeason[s]?.firstOrNull { it.episodeNumber == e }?.isExtra != true
    }
    if (watchedRegular.isNotEmpty()) {
        val lastWatched = watchedRegular.maxWithOrNull(
            compareBy<Pair<Int, Int>>({ it.first }, { it.second })
        )
        if (lastWatched != null) {
            val (lastSeason, lastEp) = lastWatched
            val seasonObj = orderedSeasons.firstOrNull { it.seasonNumber == lastSeason }
            val seasonEps = episodesBySeason[lastSeason].orEmpty().filter { !it.isExtra }
            val effectiveCount = maxOf(seasonObj?.episodeCount ?: 0, seasonEps.size)
            val hasMoreInSameSeason = when {
                seasonEps.isNotEmpty() -> seasonEps.any { ep ->
                    ep.episodeNumber > lastEp && (ep.seasonNumber to ep.episodeNumber) !in watchedEpisodes
                }
                effectiveCount > 0 -> lastEp < effectiveCount
                else -> true
            }
            if (hasMoreInSameSeason && seasonObj != null) {
                return lastSeason
            }
            val nextSeason = orderedSeasons.firstOrNull { it.seasonNumber > lastSeason }
            if (nextSeason != null) {
                return nextSeason.seasonNumber
            }
            if (seasonObj != null) {
                return lastSeason
            }
        }
    }

    if (preferredLinkedSeason != null && preferredLinkedSeason > 0 &&
        orderedSeasons.any { it.seasonNumber == preferredLinkedSeason }
    ) {
        return preferredLinkedSeason
    }

    if (currentProgress > 0 && regularSeasons.isNotEmpty()) {
        val usesCumulativeNumbering = regularSeasons.any { s ->
            s.seasonNumber > 1 &&
                episodesBySeason[s.seasonNumber]?.firstOrNull { !it.isExtra }?.episodeNumber?.let { it > 1 } == true
        }
        if (usesCumulativeNumbering) {
            val nextVol = regularSeasons.firstOrNull { s ->
                episodesBySeason[s.seasonNumber]?.any { !it.isExtra && it.episodeNumber > currentProgress } == true
            }
            if (nextVol != null) return nextVol.seasonNumber
            val containingVol = regularSeasons.lastOrNull { s ->
                episodesBySeason[s.seasonNumber]?.any { !it.isExtra && it.episodeNumber <= currentProgress } == true
            }
            if (containingVol != null) return containingVol.seasonNumber
        }
        var remaining = currentProgress
        for (s in regularSeasons) {
            val regularCount = episodesBySeason[s.seasonNumber]?.count { !it.isExtra } ?: 0
            val count = maxOf(s.episodeCount, regularCount)
            if (count <= 0) return s.seasonNumber
            if (remaining < count) return s.seasonNumber
            remaining -= count
        }
        return regularSeasons.last().seasonNumber
    }

    return orderedSeasons.first().seasonNumber
}

internal fun DetailViewModel.restoreSeriesFromMemoryCache(targetItem: MediaItemEntity?, targetId: Long) {
    val resolvedTmdb = targetItem?.tmdbId ?: (if (targetId > 0L) SeriesContentMemoryCache.resolvedTmdbIdCache[targetId] else null)
    val cachedSeasons = SeriesContentMemoryCache.findSeasons(targetItem, resolvedTmdb, targetId, targetItem?.anilistId)
    val cachedGrouped = SeriesContentMemoryCache.findEpisodesBySeason(targetItem, resolvedTmdb, targetId, targetItem?.anilistId)
    if (!cachedSeasons.isNullOrEmpty()) {
        val valid = cachedSeasons.filter { it.seasonNumber > 0 || it.episodeCount > 0 }
        if (valid.isNotEmpty()) {
            _realSeasons.value = valid
            _episodesBySeason.value = cachedGrouped.orEmpty()
            val cachedWatched = if (targetId > 0L) {
                latestEpisodeProgressCache[targetId].orEmpty()
                    .filter { it.isWatched }
                    .map { it.seasonNumber to it.episodeNumber }
                    .toSet() + _siblingSeasonWatched.value
            } else emptySet()
            val defaultSeason = if (!hasUserManuallySelectedSeason &&
                (targetItem == null || targetItem.mediaType == MediaType.SHOW || targetItem.mediaType == MediaType.ANIME)
            ) {
                resolveResumeSeasonNumber(
                    seasons = valid,
                    episodesBySeason = cachedGrouped.orEmpty(),
                    watchedEpisodes = cachedWatched,
                    currentProgress = targetItem?.currentProgress?.toInt() ?: 0,
                    preferredLinkedSeason = targetItem?.linkedSeasonNumber
                )
            } else if (hasUserManuallySelectedSeason && valid.any { it.seasonNumber == _selectedSeasonNumber.value }) {
                _selectedSeasonNumber.value
            } else {
                valid.firstOrNull { it.seasonNumber > 0 }?.seasonNumber ?: valid.first().seasonNumber
            }
            _selectedSeasonNumber.value = defaultSeason
            _realEpisodes.value = cachedGrouped?.get(defaultSeason).orEmpty()
            if (!cachedGrouped.isNullOrEmpty()) {
                refreshNextAiringEpisode(targetItem)
            }
        }
    }
}

internal fun DetailViewModel.generateMockSeasons(item: MediaItemEntity): List<Season> {
    val total = item.totalProgress?.toInt() ?: return emptyList()
    val watched = item.currentProgress.toInt()

    return if (total <= 26) {
        listOf(
            Season(
                name = "Season 1",
                episodes = (1..total).map { ep ->
                    Episode(
                        number = ep,
                        title = "Episode $ep",
                        isWatched = ep <= watched
                    )
                }
            )
        )
    } else {
        val seasons = (total + 11) / 12
        (1..seasons).map { s ->
            val start = (s - 1) * 12 + 1
            val end = minOf(s * 12, total)
            Season(
                name = "Season $s",
                episodes = (start..end).map { ep ->
                    Episode(
                        number = ep,
                        title = "Episode $ep",
                        isWatched = ep <= watched
                    )
                }
            )
        }
    }
}
