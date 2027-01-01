package com.omnitrack.app.ui.screens.detail

import androidx.lifecycle.viewModelScope
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.isCustomOnlyEntry
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.PreferenceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.omnitrack.app.data.model.AnimeTagItem
import com.omnitrack.app.ui.screens.detail.components.CommunityReview
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany

internal fun DetailViewModel.populateLocalCustomSeries(item: MediaItemEntity) {
    seriesFetchJob?.cancel()
    val total = maxOf(item.totalProgress?.toInt() ?: 0, item.currentProgress.toInt()).coerceIn(0, 5000)
    val isLightNovel = item.mediaType == MediaType.NOVEL &&
        item.platform?.trim()?.let { p ->
            p.equals("LIGHT_NOVEL", ignoreCase = true) || p.equals("Light Novel", ignoreCase = true)
        } == true
    if (item.mediaType == MediaType.NOVEL) {
        _novelDetailMeta.value = NovelDetailMeta(resolvedMode = isLightNovel)
    }
    if (total <= 0) {
        _isMangaSeasonGrouped.value = false
        _realSeasons.value = emptyList()
        _episodesBySeason.value = emptyMap()
        _realEpisodes.value = emptyList()
        if (item.mediaType == MediaType.NOVEL && !isLightNovel && item.id > 0L) {
            launchLocalEpubChapterTitlesOverlay(item)
        }
        return
    }
    val unitLabel = if (isLightNovel) "Volume" else "Chapter"
    val seasonName = if (isLightNovel) "Volumes" else "Chapters"
    val cover = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl
    val season = com.omnitrack.app.data.model.MediaSeason(
        seasonNumber = 1,
        name = seasonName,
        episodeCount = total,
        posterUrl = cover
    )
    val eps = (1..total).map { num ->
        com.omnitrack.app.data.model.MediaEpisode(
            id = num.toLong(),
            episodeNumber = num,
            seasonNumber = 1,
            title = "$unitLabel $num",
            overview = null,
            stillUrl = null,
            airDate = null,
            runtimeMinutes = null
        )
    }
    _isMangaSeasonGrouped.value = false
    _realSeasons.value = listOf(season)
    _episodesBySeason.value = mapOf(1 to eps)
    _selectedSeasonNumber.value = 1
    _realEpisodes.value = eps
    if (item.mediaType == MediaType.NOVEL && !isLightNovel && item.id > 0L) {
        launchLocalEpubChapterTitlesOverlay(item)
    }
}

internal fun DetailViewModel.launchLocalEpubChapterTitlesOverlay(item: MediaItemEntity) {
    seriesFetchJob = viewModelScope.launch(Dispatchers.IO) {
        try {
            val epubs = repository.getLocalEpubsForMediaOnce(item.id)
            val primaryUri = epubs
                .sortedWith(compareByDescending<com.omnitrack.app.data.db.entity.LocalEpubFileEntity> { it.isPinned }
                    .thenByDescending { it.readerLastOpenedMs })
                .firstOrNull()?.uri
                ?: item.localEpubUri?.takeIf { it.isNotBlank() }
                ?: return@launch
            val appCtx = runCatching { com.omnitrack.app.OmniTrackApplication.instance }.getOrNull() ?: return@launch
            val titles = com.omnitrack.app.data.reader.EpubSessionOpener.extractChapterTitlesFast(appCtx, primaryUri)
            if (titles.isEmpty()) return@launch
            if (_previewItem.value != null || _mediaId.value != item.id) return@launch
            val cover = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl
            val season = com.omnitrack.app.data.model.MediaSeason(
                seasonNumber = 1,
                name = "Chapters",
                episodeCount = titles.size,
                posterUrl = cover
            )
            val eps = titles.mapIndexed { idx, title ->
                com.omnitrack.app.data.model.MediaEpisode(
                    id = (idx + 1).toLong(),
                    episodeNumber = idx + 1,
                    seasonNumber = 1,
                    title = title,
                    overview = null,
                    stillUrl = null,
                    airDate = null,
                    runtimeMinutes = null
                )
            }
            _isMangaSeasonGrouped.value = false
            _realSeasons.value = listOf(season)
            _episodesBySeason.value = mapOf(1 to eps)
            _selectedSeasonNumber.value = 1
            _realEpisodes.value = eps
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }
}

internal fun DetailViewModel.launchMangaSeriesFetch(item: MediaItemEntity, allowCustomOnline: Boolean = false) {
    val seriesGen = activeTransitionGen
    if (item.isCustomOnlyEntry() && !allowCustomOnline) {
        populateLocalCustomSeries(item)
        markTransitionSeriesReady(seriesGen)
        return
    }
    seriesFetchJob?.cancel()
    val isManualTotalLocked = item.id > 0L && item.id in PreferenceManager.cachedManualTotalProgressIds
    val hasAniListAuthority = item.anilistId != null && item.anilistId > 0L && (item.totalProgress ?: 0.0) > 0.0
    val cachedBridgeTotal = if (isManualTotalLocked || hasAniListAuthority) {
        0
    } else {
        com.omnitrack.app.data.chimanew.ChimanewBridgeManager.peekCachedTotalChapters(item)
    }
    val instantTotal = if (isManualTotalLocked && (item.totalProgress ?: 0.0) > 0.0) {
        (item.totalProgress?.toInt() ?: 0).coerceIn(0, 2000)
    } else {
        maxOf(
            item.totalProgress?.toInt() ?: 0,
            item.currentProgress.toInt(),
            cachedBridgeTotal
        ).coerceIn(0, 2000)
    }
    if (instantTotal > 0 && (_realEpisodes.value.size < instantTotal || (isManualTotalLocked && _realEpisodes.value.size > instantTotal))) {
        val instantSeason = com.omnitrack.app.data.model.MediaSeason(
            seasonNumber = 1,
            name = "Chapters",
            episodeCount = instantTotal,
            posterUrl = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl
        )
        val instantEps = (1..instantTotal).map { ch ->
            com.omnitrack.app.data.model.MediaEpisode(
                id = ch.toLong(),
                episodeNumber = ch,
                seasonNumber = 1,
                title = "Chapter $ch",
                overview = null,
                stillUrl = null,
                airDate = null,
                runtimeMinutes = null
            )
        }
        _isMangaSeasonGrouped.value = false
        _realSeasons.value = listOf(instantSeason)
        _episodesBySeason.value = mapOf(1 to instantEps)
        _selectedSeasonNumber.value = 1
        _realEpisodes.value = instantEps
        markTransitionSeriesReady(seriesGen)
    }
    seriesFetchJob = viewModelScope.launch(Dispatchers.IO) {
        try {
            val mangaAliases = (item.searchAliases?.split("|").orEmpty() + _synonyms.value)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
            val effectiveKnownTotal = if (isManualTotalLocked || hasAniListAuthority) {
                (item.totalProgress?.toInt() ?: 0).takeIf { it > 0 }
            } else {
                maxOf(item.totalProgress?.toInt() ?: 0, cachedBridgeTotal).takeIf { it > 0 }
            }
            val content = enrichmentRepository.fetchMangaVolumesAndChapters(
                title = item.title,
                anilistId = item.anilistId,
                malId = item.malId,
                mangadexId = item.mangadexId,
                knownTotalChapters = effectiveKnownTotal,
                fallbackCoverUrl = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl,
                englishTitle = _englishTitle.value,
                romajiTitle = _romajiTitle.value,
                nativeTitle = item.nativeTitle,
                currentProgressFloor = item.currentProgress.toInt(),
                mangaUpdatesId = item.mangaUpdatesId,
                aliases = mangaAliases,
                preferKnownTotalOnly = isManualTotalLocked,
                hasAniListAuthority = hasAniListAuthority
            )
            val isStillCurrent = if (item.id > 0) _mediaId.value == item.id else (_previewItem.value?.id == item.id || _previewItem.value?.title == item.title)
            if (!isStillCurrent) return@launch

            if (content.seasons.isNotEmpty()) {
                _isMangaSeasonGrouped.value = content.isSeasonGrouped
                _realSeasons.value = content.seasons
                _episodesBySeason.value = content.episodesBySeason

                // Pick active volume/season containing user's current chapter progress
                val currentCh = item.currentProgress.toInt()
                val targetSeason = if (currentCh > 0) {
                    content.episodesBySeason.entries.firstOrNull { (_, eps) ->
                        eps.any { it.episodeNumber >= currentCh }
                    }?.key ?: content.seasons.first().seasonNumber
                } else {
                    content.seasons.first().seasonNumber
                }
                _selectedSeasonNumber.value = targetSeason
                _realEpisodes.value = content.episodesBySeason[targetSeason].orEmpty()

                SeriesContentMemoryCache.putSeasons(item, null, content.seasons, item.anilistId)
                SeriesContentMemoryCache.putEpisodesBySeason(item, null, content.episodesBySeason, item.anilistId)
            }

            if (content.publishers.isNotEmpty()) {
                _companies.update { existing ->
                    val pubEntries = content.publishers.map { pubName ->
                        NetworkProductionCompany(id = null, name = pubName, logoUrl = null, kind = "publisher")
                    }
                    (existing + pubEntries).distinctBy { it.name.lowercase().trim() }
                }
            }

            if (item.id > 0L) {
                val latest = repository.getMediaById(item.id).firstOrNull()
                if (latest != null) {
                    val nextMdId = latest.mangadexId ?: content.resolvedMangaDexId
                    val currentTotalInt = latest.totalProgress?.toInt() ?: 0
                    val resolvedTotal = content.totalChapters
                    val latestManualLocked = latest.id in PreferenceManager.cachedManualTotalProgressIds
                    val latestHasAniListTotal = latest.anilistId != null && latest.anilistId > 0L && currentTotalInt > 0
                    val nextTotal = if (!latestManualLocked && !latestHasAniListTotal && resolvedTotal != null && (currentTotalInt <= 0 || resolvedTotal > currentTotalInt)) {
                        resolvedTotal.toDouble()
                    } else latest.totalProgress
                    val updated = latest.copy(mangadexId = nextMdId, totalProgress = nextTotal)
                    if (updated != latest) {
                        repository.updateMedia(updated)
                    }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
        } finally {
            markTransitionSeriesReady(seriesGen)
        }
    }
}

internal fun DetailViewModel.launchNovelSeriesFetch(item: MediaItemEntity, allowCustomOnline: Boolean = false) {
    val seriesGen = activeTransitionGen
    if (item.isCustomOnlyEntry() && !allowCustomOnline) {
        populateLocalCustomSeries(item)
        markTransitionSeriesReady(seriesGen)
        return
    }
    seriesFetchJob?.cancel()
    seriesFetchJob = viewModelScope.launch(Dispatchers.IO) {
        fun isStillCurrentItem(): Boolean {
            if (!isActive) return false
            return if (item.id > 0L) {
                _previewItem.value == null && _mediaId.value == item.id
            } else {
                val cur = _previewItem.value
                cur != null && cur.id == item.id && cur.title == item.title && cur.mediaType == item.mediaType
            }
        }
        fun updateNovelAuxCache() {
            if (!isStillCurrentItem()) return
            val cacheKeys = buildList {
                DetailAuxMemoryCache.getCacheKey(item)?.let { add(it) }
                val alId = item.anilistId
                if (alId != null && alId > 0L) add("anilist_${item.mediaType}_$alId")
                val mId = item.malId
                if (mId != null && mId > 0L) add("mal_${item.mediaType}_$mId")
            }.distinct()
            cacheKeys.forEach { key ->
                val existing = DetailAuxMemoryCache.cache[key]
                DetailAuxMemoryCache.cache[key] = (existing ?: CachedDetailAux()).copy(
                    reviews = _reviews.value.ifEmpty { existing?.reviews.orEmpty() },
                    companies = _companies.value.ifEmpty { existing?.companies.orEmpty() },
                    animeStaff = _animeStaff.value.ifEmpty { existing?.animeStaff.orEmpty() },
                    tags = _tags.value.ifEmpty { existing?.tags.orEmpty() },
                    format = _format.value ?: existing?.format,
                    isMangaSeasonGrouped = _isMangaSeasonGrouped.value,
                    novelDetailMeta = _novelDetailMeta.value
                )
            }
        }
        try {
            val content = enrichmentRepository.fetchNovelVolumesAndChapters(
                item = item,
                knownTotalChapters = item.totalProgress?.toInt(),
                knownTotalVolumes = null
            )
            if (!isStillCurrentItem()) return@launch

            _novelDetailMeta.update { curr ->
                curr.copy(
                    resolvedMode = content.isLightNovel,
                    kitsuScore = content.kitsuDetails?.score ?: curr.kitsuScore,
                    mangaUpdatesScore = content.mangaUpdatesRating ?: curr.mangaUpdatesScore,
                    bangumiScore = content.bangumiScore ?: curr.bangumiScore
                )
            }
            persistHeroMultiRatings(
                item,
                CachedMultiRatings(
                    kitsuScore = content.kitsuDetails?.score,
                    mangaUpdatesScore = content.mangaUpdatesRating,
                    bangumiScore = content.bangumiScore
                )
            )

            if (_format.value.isNullOrBlank()) {
                _format.value = if (content.isLightNovel) "NOVEL" else "WEB_NOVEL"
            }

            if (content.seasons.isNotEmpty() && isStillCurrentItem()) {
                _isMangaSeasonGrouped.value = content.hasBookSplits
                _realSeasons.value = content.seasons
                _episodesBySeason.value = content.episodesBySeason

                val currentProg = item.currentProgress.toInt()
                val targetSeason = if (currentProg > 0) {
                    content.episodesBySeason.entries.firstOrNull { (_, eps) ->
                        eps.any { it.episodeNumber >= currentProg }
                    }?.key ?: content.seasons.first().seasonNumber
                } else {
                    content.seasons.first().seasonNumber
                }
                _selectedSeasonNumber.value = targetSeason
                _realEpisodes.value = content.episodesBySeason[targetSeason].orEmpty()

                if (item.id > 0L) {
                    SeriesContentMemoryCache.putSeasons(item, null, content.seasons, item.anilistId)
                    SeriesContentMemoryCache.putEpisodesBySeason(item, null, content.episodesBySeason, item.anilistId)
                }
                if (!content.isLightNovel && item.id > 0L) {
                    val currentEps = content.episodesBySeason[targetSeason].orEmpty()
                    val allGeneric = currentEps.isEmpty() || currentEps.all {
                        it.title.matches(Regex("^(Chapter|Ch\\.)\\s*\\d+$", RegexOption.IGNORE_CASE))
                    }
                    if (allGeneric) {
                        val epubs = repository.getLocalEpubsForMediaOnce(item.id)
                        val primaryUri = epubs
                            .sortedWith(compareByDescending<com.omnitrack.app.data.db.entity.LocalEpubFileEntity> { it.isPinned }
                                .thenByDescending { it.readerLastOpenedMs })
                            .firstOrNull()?.uri
                            ?: item.localEpubUri?.takeIf { it.isNotBlank() }
                        val appCtx = runCatching { com.omnitrack.app.OmniTrackApplication.instance }.getOrNull()
                        if (primaryUri != null && appCtx != null) {
                            val realTitles = com.omnitrack.app.data.reader.EpubSessionOpener
                                .extractChapterTitlesFast(appCtx, primaryUri)
                            if (realTitles.isNotEmpty() && isStillCurrentItem()) {
                                val cover = item.customCoverPath?.takeIf { it.isNotBlank() } ?: item.coverUrl
                                val epubSeason = MediaSeason(
                                    seasonNumber = 1,
                                    name = "Chapters",
                                    episodeCount = realTitles.size,
                                    posterUrl = cover
                                )
                                val epubEps = realTitles.mapIndexed { idx, title ->
                                    MediaEpisode(
                                        id = (idx + 1).toLong(),
                                        episodeNumber = idx + 1,
                                        seasonNumber = 1,
                                        title = title,
                                        overview = null,
                                        stillUrl = null,
                                        airDate = null,
                                        runtimeMinutes = null
                                    )
                                }
                                _isMangaSeasonGrouped.value = false
                                _realSeasons.value = listOf(epubSeason)
                                _episodesBySeason.value = mapOf(1 to epubEps)
                                _selectedSeasonNumber.value = 1
                                _realEpisodes.value = epubEps
                            }
                        }
                    }
                }
            } else if (isStillCurrentItem()) {
                val localEpubs = if (item.id > 0L) repository.getLocalEpubsForMediaOnce(item.id) else emptyList()
                if (localEpubs.size > 1) {
                    val synthVols = localEpubs.mapIndexed { idx, epub ->
                        val volNum = epub.volumeNumber?.takeIf { it > 0 && it < 1000 } ?: (idx + 1)
                        MediaEpisode(
                            id = 1_000_000L + idx,
                            episodeNumber = volNum,
                            seasonNumber = 1,
                            title = epub.volumeLabel?.takeIf { it.isNotBlank() } ?: epub.displayTitle,
                            stillUrl = epub.coverPath
                        )
                    }
                    val synthSeason = MediaSeason(
                        seasonNumber = 1,
                        name = "Volumes",
                        episodeCount = synthVols.size,
                        posterUrl = localEpubs.firstNotNullOfOrNull { it.coverPath }
                    )
                    _novelDetailMeta.update { it.copy(resolvedMode = true) }
                    _isMangaSeasonGrouped.value = false
                    _realSeasons.value = listOf(synthSeason)
                    _episodesBySeason.value = mapOf(1 to synthVols)
                    _selectedSeasonNumber.value = 1
                    _realEpisodes.value = synthVols
                } else {
                    val totalCh = (item.totalProgress?.toInt()?.takeIf { it > 0 }
                        ?: localEpubs.firstOrNull()?.chapterCount?.takeIf { it > 0 }
                        ?: 0).coerceAtMost(5000)
                    if (totalCh > 0) {
                        val synthSeasons = mutableListOf<MediaSeason>()
                        val synthBySeason = LinkedHashMap<Int, List<MediaEpisode>>()
                        if (totalCh > 100) {
                            var start = 1
                            var sNum = 1
                            while (start <= totalCh) {
                                val end = minOf(start + 99, totalCh)
                                val eps = (start..end).map { ch ->
                                    MediaEpisode(
                                        id = ch.toLong(),
                                        episodeNumber = ch,
                                        seasonNumber = sNum,
                                        title = "Chapter $ch"
                                    )
                                }
                                synthSeasons.add(MediaSeason(seasonNumber = sNum, name = "Ch. $start–$end", episodeCount = eps.size))
                                synthBySeason[sNum] = eps
                                start = end + 1
                                sNum++
                            }
                        } else {
                            val eps = (1..totalCh).map { ch ->
                                MediaEpisode(
                                    id = ch.toLong(),
                                    episodeNumber = ch,
                                    seasonNumber = 1,
                                    title = "Chapter $ch"
                                )
                            }
                            synthSeasons.add(MediaSeason(seasonNumber = 1, name = "Chapters", episodeCount = eps.size))
                            synthBySeason[1] = eps
                        }
                        val currentProg = item.currentProgress.toInt()
                        val targetSeason = if (currentProg > 0) {
                            synthBySeason.entries.firstOrNull { (_, eps) -> eps.any { it.episodeNumber >= currentProg } }?.key
                                ?: synthSeasons.first().seasonNumber
                        } else {
                            synthSeasons.first().seasonNumber
                        }
                        _novelDetailMeta.update { it.copy(resolvedMode = false) }
                        _isMangaSeasonGrouped.value = false
                        _realSeasons.value = synthSeasons
                        _episodesBySeason.value = synthBySeason
                        _selectedSeasonNumber.value = targetSeason
                        _realEpisodes.value = synthBySeason[targetSeason].orEmpty()
                    }
                }
            }

            if (content.publishers.isNotEmpty() && isStillCurrentItem()) {
                _companies.update { existing ->
                    val pubEntries = content.publishers.map { pubName ->
                        NetworkProductionCompany(id = null, name = pubName, logoUrl = null, kind = "publisher")
                    }
                    (existing + pubEntries).distinctBy { it.name.lowercase().trim() }
                }
            }

            if (isStillCurrentItem() && _animeStaff.value.isEmpty() && content.ranobeDetails?.staff?.isNotEmpty() == true) {
                _animeStaff.value = content.ranobeDetails.staff
            }

            if (isStillCurrentItem() && _tags.value.isEmpty() && content.kitsuDetails?.categories?.isNotEmpty() == true) {
                _tags.value = content.kitsuDetails.categories.take(16).mapIndexed { i, cat ->
                    AnimeTagItem(id = i.toLong(), name = cat)
                }
            }

            val targetPlatform = if (content.isLightNovel) "LIGHT_NOVEL" else "WEB_NOVEL"
            val repairSynopsis = content.ranobeDetails?.synopsis ?: content.kitsuDetails?.synopsis
            val resolvedMalId = item.malId ?: content.ranobeDetails?.malId
            val resolvedAnilistId = item.anilistId ?: content.ranobeDetails?.anilistId

            if (item.id > 0L) {
                val latest = repository.getMediaById(item.id).firstOrNull()
                if (latest != null) {
                    // Await persisted lock set (cold-start hydration race, as in enrichment).
                    val manualTotalIds = (preferenceManager
                        ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull())
                        ?.manualTotalProgressIds?.firstOrNull()
                        ?: PreferenceManager.cachedManualTotalProgressIds
                    val nextTotal = when {
                        latest.id in manualTotalIds -> latest.totalProgress
                        latest.totalProgress == null || latest.totalProgress == 0.0 -> content.totalCount?.toDouble()
                        !content.isLightNovel && (content.totalCount ?: 0) > latest.totalProgress.toInt() -> content.totalCount?.toDouble()
                        else -> latest.totalProgress
                    }
                    val nextSyn = if (latest.synopsis.isNullOrBlank() && !repairSynopsis.isNullOrBlank()) {
                        repairSynopsis
                    } else latest.synopsis
                    val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
                    val allowedKitsuBanner = content.kitsuDetails?.bannerUrl?.takeUnless {
                        isArtSourceExcluded(it, latest.excludedArtSet(), "KITSU")
                    }
                    val nextBanner = latest.bannerUrl ?: if (!bannerDisabled && latest.customBannerPath.isNullOrBlank()) allowedKitsuBanner else null
                    val allowAutoBindRanobe = PreferenceManager.cachedTrackerAutoBindEnabled
                    val updated = latest.copy(
                        platform = targetPlatform,
                        originCountry = latest.originCountry ?: content.originCountry,
                        anilistId = if (allowAutoBindRanobe) (latest.anilistId ?: resolvedAnilistId) else latest.anilistId,
                        malId = if (allowAutoBindRanobe) (latest.malId ?: resolvedMalId) else latest.malId,
                        totalProgress = nextTotal,
                        synopsis = nextSyn,
                        bannerUrl = nextBanner
                    )
                    if (updated != latest) {
                        repository.updateMedia(updated)
                    }
                }
            } else if (isStillCurrentItem() && _previewItem.value != null) {
                val prev = _previewItem.value!!
                val allowAutoBindRanobePrev = PreferenceManager.cachedTrackerAutoBindEnabled
                val updatedPrev = prev.copy(
                    platform = targetPlatform,
                    originCountry = prev.originCountry ?: content.originCountry,
                    anilistId = if (allowAutoBindRanobePrev) (prev.anilistId ?: resolvedAnilistId) else prev.anilistId,
                    malId = if (allowAutoBindRanobePrev) (prev.malId ?: resolvedMalId) else prev.malId,
                    totalProgress = if (prev.totalProgress == null || prev.totalProgress == 0.0) {
                        content.totalCount?.toDouble() ?: prev.totalProgress
                    } else prev.totalProgress,
                    synopsis = if (prev.synopsis.isNullOrBlank() && !repairSynopsis.isNullOrBlank()) repairSynopsis else prev.synopsis,
                    bannerUrl = prev.bannerUrl ?: content.kitsuDetails?.bannerUrl
                )
                _previewItem.value = updatedPrev
                _previewStack.update { s -> if (s.isNotEmpty()) s.dropLast(1) + updatedPrev else listOf(updatedPrev) }
            }
            updateNovelAuxCache()
            markTransitionSeriesReady(seriesGen)

            // Fetch MAL/Jikan LN reviews or Kitsu Web Novel reactions if reviews list is still empty
            if (isStillCurrentItem() && _reviews.value.isEmpty()) {
                val novelRevs = mutableListOf<CommunityReview>()
                val kitsuId = content.kitsuDetails?.kitsuId
                if (!kitsuId.isNullOrBlank()) {
                    enrichmentRepository.fetchKitsuNovelReactions(kitsuId).forEach { r ->
                        novelRevs.add(
                            CommunityReview(
                                author = r.author,
                                username = r.author,
                                source = r.source,
                                rating = r.rating,
                                comment = sanitizeCommunityComment(r.comment),
                                hasSpoiler = r.isSpoiler,
                                isReview = r.comment.length > 150
                            )
                        )
                    }
                }
                if (novelRevs.isEmpty() && resolvedMalId != null && resolvedMalId > 0) {
                    enrichmentRepository.fetchJikanMangaReviews(resolvedMalId).forEach { r ->
                        novelRevs.add(
                            CommunityReview(
                                author = r.author,
                                username = r.author,
                                source = r.source,
                                rating = r.rating,
                                comment = sanitizeCommunityComment(r.comment),
                                hasSpoiler = r.isSpoiler,
                                isReview = true
                            )
                        )
                    }
                }
                if (novelRevs.isNotEmpty() && isStillCurrentItem()) {
                    _reviews.value = novelRevs
                    updateNovelAuxCache()
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
        } finally {
            markTransitionSeriesReady(seriesGen)
        }
    }
}
