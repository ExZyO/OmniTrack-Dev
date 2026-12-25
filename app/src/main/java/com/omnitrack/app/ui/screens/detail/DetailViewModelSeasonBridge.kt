package com.omnitrack.app.ui.screens.detail

import androidx.lifecycle.viewModelScope
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.Episode
import com.omnitrack.app.ui.components.Season
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal suspend fun DetailViewModel.ensureLibraryMediaId(): Long {
    val existingId = _mediaId.value
    if (existingId > 0L) return existingId
    val preview = _previewItem.value ?: return -1L
    val found = repository.findExistingMedia(
        anilistId = preview.anilistId,
        malId = preview.malId,
        tmdbId = preview.tmdbId,
        vndbId = preview.vndbId,
        igdbId = preview.igdbId,
        steamAppId = preview.steamAppId,
        fanficWorkId = preview.fanficWorkId,
        fanficSourceUrl = preview.fanficSourceUrl,
        title = preview.title,
        mediaType = preview.mediaType
    )
    val resolvedId = found?.id?.takeIf { it > 0L } ?: repository.insertMedia(
        preview.copy(
            id = 0L,
            status = if (preview.status == TrackingStatus.PLAN_TO_TRACK) TrackingStatus.IN_PROGRESS else preview.status
        )
    )
    if (resolvedId > 0L && (preview.mediaType == MediaType.FANFICTION || !preview.fanficSourceUrl.isNullOrBlank())) {
        val previewChaps = _fanficAuxState.value.previewChapters
        if (previewChaps.isNotEmpty()) {
            repository.upsertFanficChaptersPreservingReadState(resolvedId, previewChaps.map { it.copy(mediaId = resolvedId) })
        }
    }
    if (resolvedId > 0L) {
        withContext(Dispatchers.Main) {
            EphemeralPreviewHolder.previewItem = null
            _previewStack.value = emptyList()
            _previewItem.value = null
            _mediaId.value = resolvedId
        }
    }
    return resolvedId
}

internal suspend fun DetailViewModel.applyReadingProgressTarget(
    mediaId: Long,
    item: MediaItemEntity,
    nextCh: Int
) {
    val allEps = _episodesBySeason.value
    val totalEpCount = allEps.values.sumOf { it.size }
    if (allEps.isNotEmpty() && totalEpCount <= 200) {
        val markTrue = mutableListOf<Pair<Int, Int>>()
        val markFalse = mutableListOf<Pair<Int, Int>>()
        for ((sNum, eps) in allEps) {
            for (ep in eps) {
                if (ep.episodeNumber <= nextCh) {
                    markTrue.add(sNum to ep.episodeNumber)
                } else {
                    markFalse.add(sNum to ep.episodeNumber)
                }
            }
        }
        if (markTrue.isNotEmpty()) repository.setMultipleEpisodesWatched(mediaId, markTrue, true)
        if (markFalse.isNotEmpty()) repository.setMultipleEpisodesWatched(mediaId, markFalse, false)
    }

    val targetProgress = nextCh.toDouble()
    val newStatus = if (item.totalProgress != null && targetProgress >= item.totalProgress) {
        TrackingStatus.COMPLETED
    } else if (targetProgress > 0.0 && item.status == TrackingStatus.PLAN_TO_TRACK) {
        TrackingStatus.IN_PROGRESS
    } else {
        item.status
    }
    val updated = item.copy(currentProgress = targetProgress, status = newStatus)
    repository.updateMedia(updated)
    trackerSyncEngine?.enqueueProgressUpdate(updated, targetProgress)
    trackerSyncEngine?.drainQueue()
}

internal fun DetailViewModel.getEpisodesToMarkWatchedUpTo(targetSeason: Int, targetEpisode: Int, skipFillers: Boolean = false): List<Pair<Int, Int>> {
    val pairs = mutableListOf<Pair<Int, Int>>()
    val sortedSeasons = _realSeasons.value.filter { it.seasonNumber > 0 }.sortedBy { it.seasonNumber }
    for (s in sortedSeasons) {
        if (s.seasonNumber < targetSeason) {
            val eps = _episodesBySeason.value[s.seasonNumber]?.filter { !it.isExtra }
            if (!eps.isNullOrEmpty()) {
                val toAdd = if (skipFillers) eps.filter { !it.isFiller } else eps
                pairs.addAll(toAdd.map { s.seasonNumber to it.episodeNumber })
            } else {
                val count = s.episodeCount.coerceAtLeast(1)
                pairs.addAll((1..count).map { s.seasonNumber to it })
            }
        } else if (s.seasonNumber == targetSeason) {
            val eps = (_episodesBySeason.value[s.seasonNumber] ?: _realEpisodes.value).filter { !it.isExtra }
            var filtered = eps.filter { it.seasonNumber == targetSeason && it.episodeNumber <= targetEpisode }
            if (skipFillers) {
                filtered = filtered.filter { !it.isFiller || it.episodeNumber == targetEpisode }
            }
            if (filtered.isNotEmpty()) {
                pairs.addAll(filtered.map { targetSeason to it.episodeNumber })
            } else {
                pairs.addAll((1..targetEpisode).map { targetSeason to it })
            }
            break
        }
    }
    if (pairs.isEmpty()) {
        pairs.addAll((1..targetEpisode).map { targetSeason to it })
    }
    return pairs.distinct()
}

internal suspend fun DetailViewModel.refreshSiblingSeasonBridge() {
    val activeItem = _previewItem.value
        ?: latestRoomItemCache[_mediaId.value]
        ?: _mediaId.value.takeIf { it > 0L }?.let { repository.getMediaByIdOnce(it) }
    if (activeItem == null) {
        _siblingSeasonEntities.value = emptyMap()
        _siblingSeasonWatched.value = emptySet()
        return
    }
    val activeId = activeItem.id
    val alIds = _seasonAniListIds.value
    val malIds = _seasonMalIds.value

    val alMatches = repository.findMediaByAnilistIds(alIds.values.toList())
    val malMatches = repository.findMediaByMalIds(malIds.values.toList())
    val rootParentId = activeItem.linkedParentMediaId ?: activeId.takeIf { it > 0L }
    val linkedChildren = rootParentId?.let { repository.findLinkedChildren(it) }.orEmpty()
    val linkedParent = activeItem.linkedParentMediaId?.takeIf { it > 0L }?.let { repository.getMediaByIdOnce(it) }

    val byAnilist = alMatches.mapNotNull { e -> e.anilistId?.let { it to e } }.toMap()
    val byMal = malMatches.mapNotNull { e -> e.malId?.let { it to e } }.toMap()

    val seasonMap = mutableMapOf<Int, MediaItemEntity>()
    alIds.forEach { (sNum, alId) ->
        byAnilist[alId]?.let { seasonMap[sNum] = it }
    }
    malIds.forEach { (sNum, malId) ->
        if (sNum !in seasonMap) {
            byMal[malId]?.let { seasonMap[sNum] = it }
        }
    }
    if (linkedParent != null && linkedParent.id > 0L && 1 !in seasonMap) {
        seasonMap[1] = linkedParent
    }
    linkedChildren.forEach { child ->
        val sNum = child.linkedSeasonNumber?.takeIf { it > 0 } ?: return@forEach
        seasonMap[sNum] = child
    }

    if (activeId > 0L) {
        val activeSeasonNum = when {
            activeItem.linkedParentMediaId != null && (activeItem.linkedSeasonNumber ?: 0) > 0 ->
                activeItem.linkedSeasonNumber!!
            activeItem.anilistId != null ->
                alIds.entries.firstOrNull { it.value == activeItem.anilistId }?.key
            activeItem.malId != null ->
                malIds.entries.firstOrNull { it.value == activeItem.malId }?.key
            else -> null
        } ?: seasonMap.entries.firstOrNull { it.value.id == activeId }?.key ?: 1
        seasonMap[activeSeasonNum] = activeItem
    }

    // Expose manually linked children / parent as season tabs & hydrate real episodes for them
    if (linkedChildren.isNotEmpty() || linkedParent != null) {
        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val existingSeasons = _realSeasons.value.toMutableList()
        var seasonsChanged = false
        val newEpMap = _episodesBySeason.value.toMutableMap()
        var epsChanged = false

        if (linkedParent != null && linkedParent.id != activeId) {
            val parentSlot = 1
            val existingParentEps = newEpMap[parentSlot]
            val pCount = existingParentEps?.takeIf { !isPlaceholderEpisodeList(it) }?.size
                ?: linkedParent.totalProgress?.toInt()?.takeIf { it > 0 }
                ?: linkedParent.currentProgress.toInt().coerceAtLeast(1)
            if (existingSeasons.none { it.seasonNumber == parentSlot }) {
                existingSeasons.add(
                    MediaSeason(
                        seasonNumber = parentSlot,
                        name = linkedParent.title.ifBlank { "Season 1" },
                        episodeCount = pCount,
                        posterUrl = (linkedParent.customCoverPath ?: linkedParent.coverUrl).takeIf { it.isNotBlank() },
                        airDate = linkedParent.releaseYear
                    )
                )
                seasonsChanged = true
            }
            if (existingParentEps.isNullOrEmpty()) {
                newEpMap[parentSlot] = (1..pCount.coerceAtMost(500)).map { ep ->
                    MediaEpisode(
                        id = -(linkedParent.id * 10_000L + ep),
                        episodeNumber = ep,
                        seasonNumber = parentSlot,
                        title = "Episode $ep",
                        stillUrl = (linkedParent.customCoverPath ?: linkedParent.coverUrl).takeIf { it.isNotBlank() }
                    )
                }
                epsChanged = true
            }
            if (existingParentEps.isNullOrEmpty() || isPlaceholderEpisodeList(existingParentEps)) {
                hydrateLinkedSeasonAsync(activeId, linkedParent, parentSlot, tmdbKey)
            }
        }

        linkedChildren.forEach { child ->
            val sNum = child.linkedSeasonNumber?.takeIf { it > 0 } ?: return@forEach
            if (child.id == activeId) return@forEach
            val existingChildEps = newEpMap[sNum]
            val epCount = existingChildEps?.takeIf { !isPlaceholderEpisodeList(it) }?.size
                ?: child.totalProgress?.toInt()?.takeIf { it > 0 }
                ?: child.currentProgress.toInt().coerceAtLeast(1)
            val childPoster = (child.customCoverPath ?: child.coverUrl).takeIf { it.isNotBlank() }
            if (existingSeasons.none { it.seasonNumber == sNum }) {
                existingSeasons.add(
                    MediaSeason(
                        seasonNumber = sNum,
                        name = child.title.ifBlank { "Season $sNum" },
                        episodeCount = epCount,
                        posterUrl = childPoster,
                        airDate = child.releaseYear
                    )
                )
                seasonsChanged = true
            }
            if (existingChildEps.isNullOrEmpty()) {
                newEpMap[sNum] = (1..epCount.coerceAtMost(500)).map { ep ->
                    MediaEpisode(
                        id = -(child.id * 10_000L + ep),
                        episodeNumber = ep,
                        seasonNumber = sNum,
                        title = "Episode $ep",
                        stillUrl = childPoster
                    )
                }
                epsChanged = true
            }
            if (existingChildEps.isNullOrEmpty() || isPlaceholderEpisodeList(existingChildEps)) {
                hydrateLinkedSeasonAsync(activeId, child, sNum, tmdbKey)
            }
        }

        if (epsChanged) {
            _episodesBySeason.value = newEpMap
        }
        if (seasonsChanged) {
            val sorted = existingSeasons.sortedBy { if (it.seasonNumber <= 0) Int.MAX_VALUE else it.seasonNumber }
            _realSeasons.value = sorted
            if (_realEpisodes.value.isEmpty()) {
                _realEpisodes.value = newEpMap[_selectedSeasonNumber.value].orEmpty()
            }
        }
    }

    val hasDistinctSiblings = seasonMap.values.any { it.id > 0L && it.id != activeId }
    val bridged = mutableSetOf<Pair<Int, Int>>()

    for ((sNum, entity) in seasonMap) {
        if (entity.id <= 0L) continue
        val rows = repository.getEpisodeProgressOnce(entity.id)
        val watchedRows = rows.filter { it.isWatched }
        if (rows.isEmpty()) {
            val fallbackCount = if (entity.status == TrackingStatus.COMPLETED) {
                maxOf(
                    entity.currentProgress.toInt(),
                    entity.totalProgress?.toInt() ?: _episodesBySeason.value[sNum]?.size ?: 0
                )
            } else {
                entity.currentProgress.toInt()
            }.coerceIn(0, 2000)
            for (ep in 1..fallbackCount) {
                bridged.add(sNum to ep)
            }
        } else if (entity.id != activeId) {
            val hasExactSeason = watchedRows.any { it.seasonNumber == sNum }
            val sourceRows = if (hasExactSeason) {
                watchedRows.filter { it.seasonNumber == sNum }
            } else {
                watchedRows.filter { it.seasonNumber == 1 }
            }
            sourceRows.forEach { bridged.add(sNum to it.episodeNumber) }
        } else if (hasDistinctSiblings && sNum > 1) {
            // Active item is itself a S2/S3 sequel entry whose imported episodes may have been seeded as season 1
            val hasExactSeason = watchedRows.any { it.seasonNumber == sNum }
            if (!hasExactSeason) {
                watchedRows.filter { it.seasonNumber == 1 }.forEach { bridged.add(sNum to it.episodeNumber) }
            }
        }
    }

    _siblingSeasonEntities.value = seasonMap
    _siblingSeasonWatched.value = bridged
}

internal suspend fun DetailViewModel.applyEpisodePairsAcrossSiblings(
    activeMediaId: Long,
    activeItem: MediaItemEntity,
    pairs: List<Pair<Int, Int>>,
    watched: Boolean,
    fallbackTargetProgress: Double? = null
) {
    if (activeMediaId <= 0L || pairs.isEmpty()) return
    repository.setMultipleEpisodesWatched(activeMediaId, pairs, watched)
    if (!watched && (activeItem.mediaType == MediaType.NOVEL || activeItem.mediaType == MediaType.BOOK)) {
        syncLocalEpubsForVolumeReadChange(activeMediaId, pairs.map { it.second }.toSet(), markRead = false)
    }
    refreshSiblingSeasonBridge()

    val sibMap = _siblingSeasonEntities.value
    val hasDistinctSiblings = sibMap.values.any { it.id > 0L && it.id != activeMediaId }
    val bySeason = pairs.groupBy({ it.first }, { it.second })

    for ((sNum, epNums) in bySeason) {
        val sib = sibMap[sNum] ?: continue
        if (sib.id <= 0L || sib.id == activeMediaId) continue
        val existingSibRows = repository.getEpisodeProgressOnce(sib.id)
        if (existingSibRows.isEmpty() && sib.currentProgress >= 1.0) {
            val cap = sib.currentProgress.toInt().coerceAtMost(2000)
            repository.markEpisodesWatchedAdditive(sib.id, (1..cap).map { 1 to it })
        }
        repository.setMultipleEpisodesWatched(sib.id, epNums.distinct().map { 1 to it }, watched)
        val updatedSibRows = repository.getEpisodeProgressOnce(sib.id)
        val sibWatchedCount = updatedSibRows.filter { it.isWatched }.map { it.episodeNumber }.distinct().size.toDouble()
        val effectiveSibTotal = sib.totalProgress?.takeIf { it > 0.0 }
            ?: _episodesBySeason.value[sNum]?.size?.takeIf { it > 0 }?.toDouble()
        val sibNewStatus = when {
            effectiveSibTotal != null && sibWatchedCount >= effectiveSibTotal -> TrackingStatus.COMPLETED
            watched && sibWatchedCount > 0.0 && sib.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
            !watched && sib.status == TrackingStatus.COMPLETED && (effectiveSibTotal == null || sibWatchedCount < effectiveSibTotal) ->
                if (sibWatchedCount > 0.0) TrackingStatus.IN_PROGRESS else TrackingStatus.PLAN_TO_TRACK
            else -> sib.status
        }
        val updatedSib = sib.copy(
            currentProgress = sibWatchedCount,
            status = sibNewStatus,
            lastUpdated = System.currentTimeMillis()
        )
        repository.updateMedia(updatedSib)
        latestRoomItemCache[updatedSib.id] = updatedSib
        trackerSyncEngine?.enqueueProgressUpdate(updatedSib, sibWatchedCount)
    }

    val updatedActiveRows = repository.getEpisodeProgressOnce(activeMediaId)
    val activeTargetProgress = if (hasDistinctSiblings) {
        val mySeasonNum = sibMap.entries.firstOrNull { it.value.id == activeMediaId }?.key ?: 1
        val exactSeasonRows = updatedActiveRows.filter { it.seasonNumber == mySeasonNum }
        val relevantRows = if (exactSeasonRows.isNotEmpty() || mySeasonNum == 1) {
            exactSeasonRows
        } else {
            updatedActiveRows.filter { it.seasonNumber == 1 }
        }
        relevantRows.filter { it.isWatched }.map { it.episodeNumber }.distinct().size.toDouble()
    } else {
        fallbackTargetProgress ?: updatedActiveRows.count { it.isWatched }.toDouble()
    }
    val activeNewStatus = when {
        activeItem.totalProgress != null && activeItem.totalProgress > 0.0 && activeTargetProgress >= activeItem.totalProgress -> TrackingStatus.COMPLETED
        watched && activeTargetProgress > 0.0 && activeItem.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
        !watched && activeItem.status == TrackingStatus.COMPLETED && (activeItem.totalProgress == null || activeTargetProgress < activeItem.totalProgress) ->
            if (activeTargetProgress > 0.0) TrackingStatus.IN_PROGRESS else TrackingStatus.PLAN_TO_TRACK
        else -> activeItem.status
    }
    val updatedActive = activeItem.copy(
        currentProgress = activeTargetProgress,
        status = activeNewStatus,
        lastUpdated = System.currentTimeMillis()
    )
    repository.updateMedia(updatedActive)
    latestRoomItemCache[updatedActive.id] = updatedActive
    trackerSyncEngine?.enqueueProgressUpdate(updatedActive, activeTargetProgress)
    trackerSyncEngine?.drainQueue()
    refreshSiblingSeasonBridge()
}

internal fun DetailViewModel.hydrateLinkedSeasonAsync(
    hostMediaId: Long,
    entity: MediaItemEntity,
    seasonSlot: Int,
    tmdbKey: String
) {
    val hydKey = "${hostMediaId}_${seasonSlot}_${entity.id}"
    if (!hydratedLinkedSeasonKeys.add(hydKey)) return
    viewModelScope.launch(Dispatchers.IO) {
        val realEps = fetchRealEpisodesForLinkedEntity(entity, seasonSlot, tmdbKey)
        if (realEps.isNotEmpty() && (_mediaId.value == hostMediaId || latestRoomItemCache[_mediaId.value]?.linkedParentMediaId == hostMediaId)) {
            if (entity.id > 0L && (entity.totalProgress == null || entity.totalProgress <= 0.0)) {
                val fresh = entity.copy(totalProgress = realEps.size.toDouble())
                repository.updateMedia(fresh)
                latestRoomItemCache[fresh.id] = fresh
            }
            val decorated = decorateEpisodesWithFillers(seasonSlot, realEps, entity.malId)
            _episodesBySeason.update { it + (seasonSlot to decorated) }
            _realSeasons.update { list ->
                list.map { s ->
                    if (s.seasonNumber == seasonSlot) {
                        s.copy(
                            episodeCount = decorated.size,
                            airDate = s.airDate ?: decorated.firstOrNull()?.airDate
                        )
                    } else s
                }
            }
            if (_selectedSeasonNumber.value == seasonSlot) {
                _realEpisodes.value = decorated
            }
        }
    }
}

internal suspend fun DetailViewModel.fetchRealEpisodesForLinkedEntity(
    entity: MediaItemEntity,
    targetSeasonNumber: Int,
    tmdbKey: String
): List<MediaEpisode> {
    val effectiveImdbId = entity.imdbId
        ?: entity.anilistId?.takeIf { it > 0L }?.let { enrichmentRepository.fetchAniZipImdbId(it) }
        ?: entity.tmdbId?.takeIf { it > 0L }?.let {
            enrichmentRepository.fetchTmdbImdbId(it, entity.mediaType == MediaType.MOVIE, tmdbKey)
        }

    if (entity.mediaType == MediaType.ANIME && entity.anilistId != null && entity.anilistId > 0L) {
        val azAll = enrichmentRepository.fetchAniZipEpisodes(entity.anilistId)
        val regularOrAll = azAll.filter { it.seasonNumber > 0 }.ifEmpty { azAll }
        if (regularOrAll.isNotEmpty()) {
            val reindexed = regularOrAll.mapIndexed { idx, ep ->
                ep.copy(seasonNumber = targetSeasonNumber, episodeNumber = idx + 1)
            }
            return enrichmentRepository.enrichEpisodesWithAccurateRatings(reindexed, effectiveImdbId, 1, tmdbId = entity.tmdbId)
        }
        if (entity.tmdbId != null && entity.tmdbId > 0L) {
            val tvEps = enrichmentRepository.fetchTvSeasonEpisodes(
                tmdbId = entity.tmdbId,
                seasonNumber = 1,
                apiKey = tmdbKey,
                imdbId = effectiveImdbId,
                showTitle = entity.title,
                anilistId = entity.anilistId
            )
            if (tvEps.isNotEmpty()) {
                return tvEps.mapIndexed { idx, ep ->
                    ep.copy(seasonNumber = targetSeasonNumber, episodeNumber = idx + 1)
                }
            }
        }
    }

    if (entity.mediaType == MediaType.SHOW && entity.tmdbId != null && entity.tmdbId > 0L) {
        val showEps = enrichmentRepository.fetchTvSeasonEpisodes(
            tmdbId = entity.tmdbId,
            seasonNumber = 1,
            apiKey = tmdbKey,
            imdbId = effectiveImdbId,
            showTitle = entity.title,
            anilistId = null
        )
        if (showEps.isNotEmpty()) {
            return showEps.mapIndexed { idx, ep ->
                ep.copy(seasonNumber = targetSeasonNumber, episodeNumber = idx + 1)
            }
        }
    }

    // Movie / 1-episode Special / OVA single rich episode card
    val cleanStill = entity.customBannerPath?.takeIf { it.isNotBlank() && it != "NONE" }
        ?: entity.bannerUrl?.takeIf { !ArtworkModelResolver.isAutoScreenshotUrl(it) }
        ?: entity.customCoverPath?.takeIf { it.isNotBlank() }
        ?: entity.coverUrl.takeIf { it.isNotBlank() }
    val isSingleUnit = entity.mediaType == MediaType.MOVIE || (entity.totalProgress ?: 0.0) <= 1.0
    if (isSingleUnit) {
        val score = entity.imdbScore ?: entity.communityScore
        val src = if (entity.imdbScore != null) "IMDb" else null
        return listOf(
            MediaEpisode(
                id = -(entity.id * 10_000L + 1L),
                episodeNumber = 1,
                seasonNumber = targetSeasonNumber,
                title = entity.title.ifBlank { "Episode 1" },
                overview = entity.synopsis,
                stillUrl = cleanStill,
                airDate = entity.releaseYear,
                runtimeMinutes = entity.runtimeMinutes,
                voteAverage = score,
                ratingSource = src
            )
        )
    }

    val count = (entity.totalProgress?.toInt() ?: entity.currentProgress.toInt()).coerceIn(1, 500)
    val fallbackCover = (entity.customCoverPath ?: entity.coverUrl).takeIf { it.isNotBlank() }
    return (1..count).map { ep ->
        MediaEpisode(
            id = -(entity.id * 10_000L + ep),
            episodeNumber = ep,
            seasonNumber = targetSeasonNumber,
            title = "Episode $ep",
            overview = entity.synopsis,
            stillUrl = fallbackCover,
            airDate = entity.releaseYear,
            runtimeMinutes = entity.runtimeMinutes
        )
    }
}

internal suspend fun DetailViewModel.mergeLibraryEntryAsSeasonBody(
    target: MediaItemEntity,
    preferredSeasonNumber: Int? = null
) {
    val active = _mediaId.value.takeIf { it > 0L }?.let { repository.getMediaByIdOnce(it) }
        ?: uiState.value.item
        ?: return
    if (active.id <= 0L || target.id <= 0L || target.id == active.id) return
    val rootId = rootSeasonGroupId(active)
    if (target.id == rootId) return

    val existingSlot = _siblingSeasonEntities.value.entries.firstOrNull { it.value.id == target.id }?.key
    if (existingSlot != null && target.linkedParentMediaId == rootId) return

    val slot = existingSlot ?: preferredSeasonNumber?.takeIf { it > 0 } ?: nextAvailableSeasonSlotLocked(rootId)
    repository.updateLinkedParent(target.id, rootId, slot)

    val freshTarget = target.copy(linkedParentMediaId = rootId, linkedSeasonNumber = slot)
    latestRoomItemCache[freshTarget.id] = freshTarget
    _siblingSeasonEntities.update { it + (slot to freshTarget) }

    if (preferenceManager != null) {
        preferenceManager.updateCustomSeriesSeasonConfig(rootId) { cfg ->
            if (cfg.seasonOrder.isEmpty() || slot in cfg.seasonOrder) cfg
            else cfg.copy(seasonOrder = cfg.seasonOrder + slot)
        }
    }

    hydratedLinkedSeasonKeys.remove("${active.id}_${slot}_${freshTarget.id}")
    refreshSiblingSeasonBridge()
}
