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

fun DetailViewModel.manuallyLinkLocalEpubs(
    context: android.content.Context,
    uris: List<android.net.Uri>,
    onDone: (Int) -> Unit = {}
) {
    if (uris.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val linked = mutableListOf<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
        for (uri in uris) {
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
            if (parsed != null) linked.add(parsed)
        }
        if (linked.isNotEmpty()) {
            repository.upsertLocalEpubs(linked)
            val live = repository.getMediaByIdOnce(mediaId)
            linked.forEach { epub ->
                runCatching {
                    repository.claimPendingReaderDataForBook(
                        epubUri = epub.uri,
                        fileName = epub.fileName,
                        displayTitle = epub.displayTitle,
                        mediaTitle = live?.title
                    )
                }
            }
            if (live != null) {
                val firstCover = linked.firstNotNullOfOrNull { it.coverPath }
                val updated = live.copy(
                    localEpubUri = live.localEpubUri?.takeIf { it.isNotBlank() } ?: linked.first().uri,
                    coverUrl = live.coverUrl.ifBlank { firstCover.orEmpty() },
                    lastUpdated = System.currentTimeMillis()
                )
                if (updated != live) {
                    repository.updateMedia(updated)
                    latestRoomItemCache[updated.id] = updated
                }
            }
        }
        withContext(Dispatchers.Main) {
            onDone(linked.size)
        }
    }
}

fun DetailViewModel.updateLocalEpubVolumeLabel(uri: String, newLabel: String?) {
    viewModelScope.launch(Dispatchers.IO) {
        val clean = newLabel?.trim()?.takeIf { it.isNotBlank() }
        val token = clean?.let { com.omnitrack.app.data.localbooks.LocalEpubScanner.extractVolumeToken(it) }
        repository.updateLocalEpubVolumeLabel(uri, clean, token?.sortKey)
    }
}

fun DetailViewModel.rememberLastOpenedLocalEpub(uri: String) {
    if (uri.isBlank()) return
    val id = _mediaId.value
    if (id <= 0L) return
    viewModelScope.launch(Dispatchers.IO) {
        val cur = repository.getMediaByIdOnce(id) ?: return@launch
        if (cur.localEpubUri != uri) {
            repository.updateMedia(cur.copy(localEpubUri = uri))
        }
        val matching = repository.getLocalEpubsForMediaOnce(id).firstOrNull { it.uri == uri }
        if (matching != null) {
            repository.upsertLocalEpubs(listOf(matching.copy(readerLastOpenedMs = System.currentTimeMillis())))
        }
    }
}

fun DetailViewModel.reorderLocalEpubs(orderedUris: List<String>) {
    if (orderedUris.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
        repository.updateLocalEpubSortOrders(orderedUris)
    }
}

suspend fun DetailViewModel.getLocalEpubMoveTargets(): List<Pair<Long, String>> = withContext(Dispatchers.IO) {
    val currentId = uiState.value.item?.id ?: -1L
    repository.getAllMediaOnce()
        .filter { it.id != currentId && (it.mediaType == MediaType.NOVEL || it.mediaType == MediaType.BOOK || it.mediaType == MediaType.FANFICTION) }
        .sortedBy { it.title.lowercase() }
        .map { it.id to it.title }
}

fun DetailViewModel.moveLocalEpubToMedia(uri: String, targetMediaId: Long, onDone: (String) -> Unit = {}) {
    viewModelScope.launch(Dispatchers.IO) {
        val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
        repository.reassignSingleLocalEpub(uri, targetMediaId)
        val remaining = repository.getLocalEpubsForMediaOnce(currentId)
        val currentLive = repository.getMediaByIdOnce(currentId)
        if (currentLive != null) {
            repository.updateMedia(
                currentLive.copy(
                    localEpubUri = remaining.firstOrNull()?.uri,
                    lastUpdated = System.currentTimeMillis()
                )
            )
        }
        val targetLive = repository.getMediaByIdOnce(targetMediaId)
        if (targetLive != null) {
            val targetEpubs = repository.getLocalEpubsForMediaOnce(targetMediaId)
            repository.updateMedia(
                targetLive.copy(
                    localEpubUri = targetLive.localEpubUri?.takeIf { it.isNotBlank() } ?: uri,
                    totalProgress = targetLive.totalProgress?.takeIf { it > 0.0 } ?: targetEpubs.size.toDouble(),
                    lastUpdated = System.currentTimeMillis()
                )
            )
        }
        withContext(Dispatchers.Main) {
            onDone(targetLive?.title ?: "target entry")
        }
    }
}

internal suspend fun DetailViewModel.syncLocalEpubsForVolumeReadChange(
    mediaId: Long,
    volumeNumbers: Set<Int>,
    markRead: Boolean
) {
    if (mediaId <= 0L || volumeNumbers.isEmpty() || markRead) return
    val epubs = repository.getLocalEpubsForMediaOnce(mediaId)
    epubs.forEachIndexed { idx, epub ->
        val volNum = epub.volumeNumber?.takeIf { it in 1..999 } ?: (idx + 1)
        if (volNum in volumeNumbers && (epub.moonProgressPercent ?: 0f) >= 95f) {
            repository.updateLocalEpubMoonProgress(epub.uri, null)
        }
    }
}

fun DetailViewModel.toggleLocalEpubReadState(volumeIndex: Int, epub: com.omnitrack.app.data.db.entity.LocalEpubFileEntity, markRead: Boolean) {
    viewModelScope.launch(Dispatchers.IO) {
        val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
        val volNum = epub.volumeNumber?.takeIf { it in 1..999 } ?: (volumeIndex + 1)
        val targetSeason = _episodesBySeason.value.entries
            .firstOrNull { (_, eps) -> eps.any { it.episodeNumber == volNum } }?.key ?: 1
        repository.setEpisodeWatched(currentId, targetSeason, volNum, markRead)
        if (!markRead) {
            repository.updateLocalEpubMoonProgress(epub.uri, null)
        }
        val watchedCount = repository.getAllEpisodeProgressOnce(currentId)
            .filter { it.isWatched }
            .map { it.episodeNumber }
            .distinct()
            .size
            .toDouble()
        val live = repository.getMediaByIdOnce(currentId) ?: return@launch
        val epubCount = repository.getLocalEpubsForMediaOnce(currentId).size.toDouble()
        val total = live.totalProgress?.takeIf { it > 0.0 } ?: epubCount.takeIf { it > 0.0 }
        val nextStatus = when {
            total != null && watchedCount >= total && watchedCount > 0.0 -> TrackingStatus.COMPLETED
            !markRead && live.status == TrackingStatus.COMPLETED && (total == null || watchedCount < total) -> {
                if (watchedCount > 0.0) TrackingStatus.IN_PROGRESS else TrackingStatus.PLAN_TO_TRACK
            }
            watchedCount > 0.0 && live.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
            else -> live.status
        }
        repository.updateMedia(
            live.copy(
                currentProgress = watchedCount,
                totalProgress = total,
                status = nextStatus,
                lastUpdated = System.currentTimeMillis()
            )
        )
    }
}

fun DetailViewModel.unlinkOnlineMetadataFromLocalEpub(onDone: () -> Unit = {}) {
    viewModelScope.launch(Dispatchers.IO) {
        val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
        val live = repository.getMediaByIdOnce(currentId) ?: return@launch
        val epubs = repository.getLocalEpubsForMediaOnce(currentId)
        val primary = epubs.firstOrNull()
        val localTitle = primary?.seriesTitle?.takeIf { it.isNotBlank() } ?: live.title
        val localCover = epubs.firstNotNullOfOrNull { it.coverPath } ?: ""
        val localTotal = when {
            epubs.size > 1 -> epubs.size.toDouble()
            primary?.chapterCount != null && primary.chapterCount >= 15 -> primary.chapterCount.toDouble()
            else -> null
        }
        val unlinked = live.copy(
            title = localTitle,
            nativeTitle = null,
            coverUrl = localCover,
            bannerUrl = null,
            clearartUrl = null,
            anilistId = null,
            malId = null,
            hardcoverId = null,
            openLibraryId = null,
            tmdbId = null,
            imdbId = null,
            communityScore = null,
            totalProgress = localTotal,
            platform = if (epubs.size == 1 && (primary?.chapterCount ?: 0) >= 15) "WEB_NOVEL" else "Local EPUB",
            lastUpdated = System.currentTimeMillis()
        )
        repository.updateMedia(unlinked)
        latestRoomItemCache[unlinked.id] = unlinked
        activeSeriesFetchKey = null
        _realSeasons.value = emptyList()
        _episodesBySeason.value = emptyMap()
        _realEpisodes.value = emptyList()
        withContext(Dispatchers.Main) {
            onDone()
        }
    }
}

fun DetailViewModel.unlinkLocalEpub(uri: String) {
    viewModelScope.launch(Dispatchers.IO) {
        val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
        val existingRow = repository.getLocalEpubByUri(uri)
        if (existingRow == null || existingRow.mediaId == currentId || existingRow.mediaId == null) {
            repository.deleteLocalEpubByUri(uri)
        }
        _sharedFallbackLocalEpub.update { current ->
            if (current[currentId]?.uri == uri) current - currentId else current
        }
        attemptedLocalEpubHealKeys.remove("$currentId|$uri")
        val remaining = repository.getLocalEpubsForMediaOnce(currentId)
        val live = repository.getMediaByIdOnce(currentId) ?: return@launch
        val nextUri = remaining.firstOrNull()?.uri
        if (live.localEpubUri != nextUri) {
            val updated = live.copy(localEpubUri = nextUri, lastUpdated = System.currentTimeMillis())
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
        }
    }
}

fun DetailViewModel.rememberChimanewMangaId(chimanewMangaId: Long) {
    if (chimanewMangaId <= 0L) return
    viewModelScope.launch(Dispatchers.IO) {
        val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
        val live = repository.getMediaByIdOnce(currentId) ?: return@launch
        if (live.chimanewMangaId != chimanewMangaId) {
            val updated = live.copy(
                chimanewMangaId = chimanewMangaId,
                lastUpdated = System.currentTimeMillis()
            )
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
        }
    }
}

fun DetailViewModel.unbindAllTrackers(onComplete: (() -> Unit)? = null) {
    viewModelScope.launch(Dispatchers.IO) {
        val current = uiState.value.item ?: return@launch
        val live = if (current.id > 0L) repository.getMediaByIdOnce(current.id) ?: current else current
        val unbound = live.copy(
            anilistId = null,
            malId = null,
            traktId = null,
            simklId = null,
            tmdbId = null,
            imdbId = null,
            vndbId = null,
            comickId = null,
            hardcoverId = null,
            mangadexId = null,
            bangumiId = null,
            igdbId = null,
            steamAppId = null,
            openLibraryId = null,
            comicVineId = null,
            metronId = null,
            mangaUpdatesId = null,
            kitsuId = null,
            isSimklStatusLocked = false,
            simklStatus = null,
            isAnilistStatusLocked = false,
            anilistStatus = null,
            isMalStatusLocked = false,
            malStatus = null,
            isBangumiStatusLocked = false,
            bangumiStatus = null,
            isTraktStatusLocked = false,
            traktStatus = null,
            isComickStatusLocked = false,
            comickStatus = null,
            matchedTrackerMetaJson = null,
            trackerOverridesJson = null,
            trackerProgressOverrides = null,
            lastUpdated = System.currentTimeMillis()
        )
        if (unbound.id > 0L) {
            repository.updateMedia(unbound)
            latestRoomItemCache[unbound.id] = unbound
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            runCatching { prefs?.markAllTrackersUnbound(unbound.id) }
        } else {
            updatePreviewEntity { unbound }
        }
        withContext(Dispatchers.Main) {
            onComplete?.invoke()
        }
    }
}

fun DetailViewModel.clearEntryCache(
    context: android.content.Context,
    onComplete: () -> Unit = {}
) {
    viewModelScope.launch(Dispatchers.IO) {
        val current = uiState.value.item ?: return@launch
        val live = if (current.id > 0L) repository.getMediaByIdOnce(current.id) ?: current else current
        val prefs = preferenceManager
            ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()

        // 1. Clear persisted hero logo & multi-ratings DataStore keys for this entry
        val logoKeys = buildSet {
            if (live.id > 0L) add("L_${live.id}")
            val normTitle = live.title.trim().lowercase()
            if (normTitle.isNotBlank()) add("T_${live.mediaType.name}_$normTitle")
        }
        runCatching { prefs?.removeHeroClearLogoKeys(logoKeys) }
        val ratingKeys = buildSet {
            add(heroRatingsCacheKey(live.id.takeIf { it > 0L }, live.mediaType, live.title))
            add(heroRatingsCacheKey(null, live.mediaType, live.title))
        }
        runCatching { prefs?.removeHeroMultiRatingKeys(ratingKeys) }

        // 2. Clear EnrichmentRepository, DetailAuxMemoryCache, SeriesContentMemoryCache, ArtworkWaterfallRepository
        EnrichmentRepository.clearCachesForItem(live)
        enrichmentRepository.clearMangaSeriesCacheFor(live)
        enrichmentRepository.clearNovelSeriesCacheFor(live)
        com.omnitrack.app.data.artwork.ArtworkWaterfallRepository.clearMemoryCache()

        DetailAuxMemoryCache.getCacheKey(live)?.let { DetailAuxMemoryCache.cache.remove(it) }
        if (live.id > 0L) {
            DetailAuxMemoryCache.getCacheKey(live.id)?.let { DetailAuxMemoryCache.cache.remove(it) }
            SeriesContentMemoryCache.resolvedTmdbIdCache.remove(live.id)
            SeriesContentMemoryCache.resolvedImdbIdCache.remove(live.id)
        }
        live.tmdbId?.let {
            DetailAuxMemoryCache.cache.remove(DetailAuxMemoryCache.getTmdbCacheKey("tv", it))
            DetailAuxMemoryCache.cache.remove(DetailAuxMemoryCache.getTmdbCacheKey("movie", it))
        }
        SeriesContentMemoryCache.keysFor(live, live.tmdbId, live.id, live.anilistId).forEach { k ->
            SeriesContentMemoryCache.seasonsCache.remove(k)
            SeriesContentMemoryCache.episodesCache.remove(k)
            SeriesContentMemoryCache.episodesBySeasonCache.remove(k)
        }

        com.omnitrack.app.data.artwork.ArtworkCacheInvalidator.invalidate(context, live.customCoverPath, live.coverUrl, live.customBannerPath, live.bannerUrl)
        // 3. Evict remote artwork URLs from CoverCache & Coil 3 memory/disk caches (never deletes user custom files!)
        val urlsToEvict = listOfNotNull(
            live.clearartUrl?.takeIf { it.isNotBlank() },
            live.coverUrl.takeIf { it.isNotBlank() },
            live.bannerUrl?.takeIf { it.isNotBlank() }
        ).distinct()
        val coverCache = com.omnitrack.app.data.cache.CoverCache(context)
        urlsToEvict.forEach { url ->
            runCatching { coverCache.deleteCover(url) }
        }
        runCatching {
            val imageLoader = coil3.SingletonImageLoader.get(context)
            urlsToEvict.forEach { url ->
                imageLoader.memoryCache?.remove(coil3.memory.MemoryCache.Key(url))
                @Suppress("OPT_IN_USAGE")
                imageLoader.diskCache?.remove(url)
            }
        }

        // 4. Clear cached clearartUrl in Room so fresh logo art is fetched (keeps user custom cover/banner!)
        val cleaned = live.copy(
            clearartUrl = null,
            lastUpdated = System.currentTimeMillis()
        )
        if (cleaned.id > 0L) {
            repository.updateMedia(cleaned)
            latestRoomItemCache[cleaned.id] = cleaned
        } else {
            updatePreviewEntity { cleaned }
        }

        withContext(Dispatchers.Main) {
            _heroClearLogoUrl.value = null
            loadedAuxKeys.clear()
            activeSeriesFetchKey = null
            if (cleaned.id > 0L) {
                onLibraryItemReady(cleaned)
            } else {
                loadRecommendationsAndReviews(cleaned)
                maybeEnrich(cleaned)
            }
            onComplete()
        }
    }
}

fun DetailViewModel.clearRememberedChimanewMangaId() {
    viewModelScope.launch(Dispatchers.IO) {
        val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
        val live = repository.getMediaByIdOnce(currentId) ?: return@launch
        if (live.chimanewMangaId != null) {
            val updated = live.copy(
                chimanewMangaId = null,
                lastUpdated = System.currentTimeMillis()
            )
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
        }
    }
}

fun DetailViewModel.linkCrossMediumEdition(targetItem: MediaItemEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
        repository.linkCrossMediumEditions(currentId, targetItem.id)
    }
}

fun DetailViewModel.unlinkCrossMediumEdition(targetItem: MediaItemEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        if (targetItem.id > 0L) {
            repository.unlinkCrossMediumEdition(targetItem.id)
        }
    }
}

fun DetailViewModel.rootSeasonGroupId(item: MediaItemEntity): Long =
    item.linkedParentMediaId?.takeIf { it > 0L } ?: item.id

internal suspend fun DetailViewModel.nextAvailableSeasonSlotLocked(rootId: Long): Int {
    val dbMax = if (rootId > 0L) {
        repository.findLinkedChildren(rootId).mapNotNull { it.linkedSeasonNumber }.maxOrNull() ?: 0
    } else 0
    val maxSeasonNum = maxOf(
        _realSeasons.value.maxOfOrNull { it.seasonNumber } ?: 0,
        _siblingSeasonEntities.value.keys.maxOrNull() ?: 0,
        dbMax,
        1
    )
    return maxSeasonNum + 1
}

suspend fun DetailViewModel.searchOnlineForSeasonMerge(query: String): List<com.omnitrack.app.data.search.SearchResultItem> =
    withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        coroutineScope {
            val animeDef = async {
                runCatching { seasonMergeSearchRepo.searchAll(trimmed, MediaType.ANIME, tmdbKey) }.getOrDefault(emptyList())
            }
            val showDef = async {
                runCatching { seasonMergeSearchRepo.searchAll(trimmed, MediaType.SHOW, tmdbKey) }.getOrDefault(emptyList())
            }
            val movieDef = async {
                runCatching { seasonMergeSearchRepo.searchAll(trimmed, MediaType.MOVIE, tmdbKey) }.getOrDefault(emptyList())
            }
            (animeDef.await() + showDef.await() + movieDef.await())
                .distinctBy { "${it.mediaType.name}_${it.anilistId ?: it.tmdbId ?: it.malId ?: it.title.lowercase()}" }
                .take(20)
        }
    }

fun DetailViewModel.mergeLibraryEntryAsSeason(target: MediaItemEntity, preferredSeasonNumber: Int? = null) {
    viewModelScope.launch(Dispatchers.IO) {
        seasonMergeMutex.withLock {
            mergeLibraryEntryAsSeasonBody(target, preferredSeasonNumber)
        }
    }
}

fun DetailViewModel.mergeOnlineSearchResultAsSeason(result: com.omnitrack.app.data.search.SearchResultItem) {
    viewModelScope.launch(Dispatchers.IO) {
        seasonMergeMutex.withLock {
            val active = _mediaId.value.takeIf { it > 0L }?.let { repository.getMediaByIdOnce(it) }
                ?: uiState.value.item
                ?: return@withLock
            if (active.id <= 0L) return@withLock
            val existing = repository.findExistingMedia(
                anilistId = result.anilistId,
                malId = result.malId,
                tmdbId = result.tmdbId,
                vndbId = result.vndbId,
                igdbId = result.igdbId,
                steamAppId = result.steamAppId,
                title = result.title,
                mediaType = result.mediaType
            )
            val entity = if (existing != null && existing.id > 0L) {
                existing
            } else {
                val rootId = rootSeasonGroupId(active)
                val slot = nextAvailableSeasonSlotLocked(rootId)
                val rawEntity = result.toMediaItemEntity(status = TrackingStatus.PLAN_TO_TRACK).copy(
                    linkedParentMediaId = rootId,
                    linkedSeasonNumber = slot
                )
                val newId = repository.insertMedia(rawEntity)
                rawEntity.copy(id = newId)
            }
            mergeLibraryEntryAsSeasonBody(entity, entity.linkedSeasonNumber)
        }
    }
}

fun DetailViewModel.mergeAnimeRelationAsSeason(relation: AnimeRelationItem) {
    val targetType = when {
        relation.mediaType == MediaType.MOVIE || relation.format.equals("MOVIE", ignoreCase = true) -> MediaType.MOVIE
        relation.mediaType == MediaType.SHOW || relation.format.uppercase() in setOf("TV_SERIES", "MINISERIES", "SHOW") -> MediaType.SHOW
        else -> MediaType.ANIME
    }
    val alId = relation.id.takeIf { it > 0L && targetType == MediaType.ANIME }
    val tmdbId = relation.tmdbId?.takeIf { it > 0L }
        ?: relation.id.takeIf { it > 0L && (targetType == MediaType.MOVIE || targetType == MediaType.SHOW) }
    val searchItem = com.omnitrack.app.data.search.SearchResultItem(
        title = relation.title,
        coverUrl = relation.coverUrl.orEmpty(),
        bannerUrl = relation.bannerUrl,
        releaseYear = relation.year?.toString(),
        mediaType = targetType,
        sourceProvider = "AniList",
        anilistId = alId,
        tmdbId = tmdbId
    )
    mergeOnlineSearchResultAsSeason(searchItem)
}
