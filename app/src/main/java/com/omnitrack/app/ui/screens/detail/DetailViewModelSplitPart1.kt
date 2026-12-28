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

internal fun DetailViewModel.persistHeroMultiRatings(item: MediaItemEntity, ratings: CachedMultiRatings) {
    if (!ratings.hasAnyScore()) return
    val prefs = preferenceManager
        ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
        ?: return
    val key = heroRatingsCacheKey(item.id.takeIf { it > 0L }, item.mediaType, item.title)
    viewModelScope.launch(Dispatchers.IO) {
        prefs.mergeCachedMultiRatings(key, ratings)
    }
}

fun DetailViewModel.saveScrollOffset(index: Int, offset: Int) {
    scrollOffsetStack.add(index to offset)
}

fun DetailViewModel.popScrollOffset(): Pair<Int, Int>? {
    return if (scrollOffsetStack.isNotEmpty()) scrollOffsetStack.removeAt(scrollOffsetStack.lastIndex) else null
}

fun DetailViewModel.selectDiscussionTag(tag: Int?) {
    viewModelScope.launch {
        val targetAniListId = _activeDiscussionAniListId.value
            ?: _previewItem.value?.anilistId
            ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull()?.anilistId else null)
            ?: return@launch
        _activeDiscussionTag.value = tag
        loadDiscussionComments(targetAniListId, tag, _activeDiscussionSort.value)
    }
}

fun DetailViewModel.changeDiscussionSort(sort: String) {
    viewModelScope.launch {
        val anilistId = _activeDiscussionAniListId.value
            ?: _previewItem.value?.anilistId
            ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull()?.anilistId else null)
            ?: return@launch
        loadDiscussionComments(anilistId, _activeDiscussionTag.value, sort)
    }
}

fun DetailViewModel.loadCommentReplies(commentId: String) {
    val cid = commentId.toLongOrNull() ?: return
    viewModelScope.launch(Dispatchers.IO) {
        try {
            val currentItem = _previewItem.value ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull() else null)
            val isManga = currentItem?.mediaType == MediaType.MANGA || currentItem?.mediaType == MediaType.NOVEL
            val tagPrefix = if (isManga) "Ch" else "Ep"
            val anilistToken = trackerTokenManager?.tokens?.firstOrNull()?.anilistToken
            val replies = dantotsuCommentsRepository.getReplies(
                parentCommentId = cid,
                page = 1,
                tagPrefix = tagPrefix,
                anilistToken = anilistToken
            )
            if (replies.isNotEmpty()) {
                _discussionComments.update { current ->
                    current.map { topComment ->
                        if (topComment.id == commentId) {
                            topComment.copy(replies = replies)
                        } else {
                            topComment
                        }
                    }
                }
            }
        } catch (_: Exception) {}
    }
}

fun DetailViewModel.loadDiscussionComments(anilistId: Long, tag: Int? = null, sort: String = "newest") {
    if (anilistId <= 0L) {
        _discussionComments.value = emptyList()
        _isCommentsLoading.value = false
        return
    }
    if (rootAniListId == null) {
        rootAniListId = anilistId
    }
    _activeDiscussionAniListId.value = anilistId
    _activeDiscussionTag.value = tag
    _activeDiscussionSort.value = sort

    val cacheKey = "${anilistId}_${tag ?: -1}_$sort"
    val cached = discussionCache[cacheKey]
    if (cached != null && cached.isNotEmpty()) {
        _discussionComments.value = cached
        _isCommentsLoading.value = false
        return
    }

    val isMangaPreview = _previewItem.value?.let { it.mediaType == MediaType.MANGA || it.mediaType == MediaType.NOVEL } ?: false

    // If filtering by episode/chapter tag, extract already loaded matching comments from the season's "All" comments cache
    val localTagged = if (tag != null && tag > 0) {
        val allForSeason = allSeasonCommentsCache[anilistId].orEmpty()
        allForSeason.filter { comment ->
            val tagStr = comment.tag?.trim()
            val commentTagNum = tagStr?.replace(Regex("[^0-9]"), "")?.toIntOrNull()
            val matchDirect = commentTagNum != null && commentTagNum == tag
            val matchString = tagStr != null && (
                tagStr.equals("Ep $tag", ignoreCase = true) ||
                tagStr.equals("Ch $tag", ignoreCase = true) ||
                tagStr.endsWith(" $tag") ||
                tagStr == "$tag"
            )
            val matchReply = comment.replies.any { r ->
                val rNum = r.tag?.replace(Regex("[^0-9]"), "")?.toIntOrNull()
                rNum == tag || r.tag?.contains("$tag") == true
            }
            matchDirect || matchString || matchReply
        }
    } else {
        emptyList()
    }

    if (localTagged.isNotEmpty()) {
        _discussionComments.value = localTagged
    }

    _isCommentsLoading.value = true
    discussionFetchJob?.cancel()
    discussionFetchJob = viewModelScope.launch(Dispatchers.IO) {
        try {
            val currentItem = _previewItem.value
                ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull() else null)
            val isManga = currentItem?.let { it.mediaType == MediaType.MANGA || it.mediaType == MediaType.NOVEL } ?: isMangaPreview
            val tagPrefix = if (isManga) "Ch" else "Ep"

            val anilistToken = trackerTokenManager?.tokens?.firstOrNull()?.anilistToken
            if (!anilistToken.isNullOrBlank()) {
                dantotsuCommentsRepository.authenticate(anilistToken)
            }

            val comments = dantotsuCommentsRepository.getComments(
                anilistId = anilistId,
                tag = tag,
                tagPrefix = tagPrefix,
                sort = sort,
                anilistToken = anilistToken
            )

            if (tag == null && comments.isNotEmpty()) {
                allSeasonCommentsCache[anilistId] = comments
            }

            val finalComments = if (comments.isNotEmpty()) {
                if (localTagged.isNotEmpty()) {
                    (comments + localTagged).distinctBy { it.id }
                } else {
                    comments
                }
            } else if (localTagged.isNotEmpty()) {
                localTagged
            } else {
                emptyList()
            }

            if (_activeDiscussionAniListId.value == anilistId && _activeDiscussionTag.value == tag && _activeDiscussionSort.value == sort) {
                if (finalComments.isNotEmpty()) {
                    discussionCache[cacheKey] = finalComments
                }
                _discussionComments.value = finalComments
            }
        } catch (_: Exception) {
            if (_activeDiscussionAniListId.value == anilistId && _activeDiscussionTag.value == tag) {
                if (localTagged.isNotEmpty()) {
                    _discussionComments.value = localTagged
                } else {
                    _discussionComments.value = emptyList()
                }
            }
        } finally {
            _isCommentsLoading.value = false
        }
    }
}

internal fun DetailViewModel.updateSiblings(currentId: Long) {
    val siblings = _stableSiblingIds.value.ifEmpty {
        ActiveSiblingHolder.activeSiblingIds
    }
    if (siblings.size > 1) {
        val currentIndex = siblings.indexOf(currentId)
        val prevIndex = if (currentIndex > 0) currentIndex - 1 else siblings.size - 1
        val nextIndex = if (currentIndex in 0 until siblings.size - 1) currentIndex + 1 else 0
        val prevId = siblings[prevIndex]
        val nextId = siblings[nextIndex]
        viewModelScope.launch(Dispatchers.IO) {
            val prev = repository.getMediaById(prevId).firstOrNull()
            _previousItem.value = prev
            if (prev != null) prefetchSiblingArtworkAndRatings(prev, isPrev = true)
        }
        viewModelScope.launch(Dispatchers.IO) {
            val next = repository.getMediaById(nextId).firstOrNull()
            _nextItem.value = next
            if (next != null) prefetchSiblingArtworkAndRatings(next, isPrev = false)
        }
    } else {
        _previousItem.value = null
        _nextItem.value = null
    }
}

internal suspend fun DetailViewModel.prefetchSiblingArtworkAndRatings(sibling: MediaItemEntity, isPrev: Boolean) {
    if (sibling.isCustomEntry) return
    val fanartKey = preferenceManager?.fanartApiKey?.firstOrNull()?.ifBlank { null }
    val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        ?: PreferenceManager.cachedTmdbApiKey.trim()
    val mdbKey = preferenceManager?.mdblistApiKey?.firstOrNull()?.ifBlank { null }
    val omdbKey = preferenceManager?.omdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        ?: PreferenceManager.cachedOmdbApiKey.trim().ifBlank { null }

    var working = sibling
    // 1. Fast clearart preload if missing
    if (working.clearartUrl.isNullOrBlank() && EnrichmentRepository.getCachedClearart(working) == null) {
        val resolvedLogo = runCatching {
            enrichmentRepository.resolveClearartFast(
                item = working,
                fanartApiKey = fanartKey,
                tmdbApiKey = tmdbKey
            )
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (resolvedLogo != null) {
            EnrichmentRepository.putCachedClearart(working, resolvedLogo)
            working = working.copy(clearartUrl = resolvedLogo)
        }
    }

    // 2. Quietly preload ratings & core metadata if missing so swiping onto this sibling
    // renders scores, studio, runtime, and release year immediately on Frame 0.
    val needsRatingsOrMeta = (working.imdbScore == null && working.communityScore == null) ||
        working.releaseYear == null ||
        (working.mediaType in setOf(MediaType.SHOW, MediaType.MOVIE, MediaType.ANIME) &&
            working.imdbScore == null && working.traktScore == null && (!tmdbKey.isBlank() || !mdbKey.isNullOrBlank() || !omdbKey.isNullOrBlank()))
    if (needsRatingsOrMeta) {
        val enrichKey = "sib_${working.id}_${working.mediaType}"
        if (enrichedKeys.add(enrichKey)) {
            val enriched = runCatching {
                enrichmentRepository.enrich(
                    item = working,
                    fanartApiKey = fanartKey,
                    tmdbApiKey = tmdbKey,
                    mdblistApiKey = mdbKey,
                    omdbApiKey = omdbKey
                )
            }.getOrNull()
            if (enriched != null) {
                val currentPref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                val allowedLogo = enriched.clearartUrl?.takeIf {
                    it.isNotBlank() && (!it.contains("thetvdb.com") || currentPref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
                }
                working = working.copy(
                    clearartUrl = working.clearartUrl?.takeIf { it.isNotBlank() } ?: allowedLogo,
                    communityScore = enriched.communityScore ?: working.communityScore,
                    imdbScore = enriched.imdbScore ?: working.imdbScore,
                    rtScore = enriched.rtScore ?: working.rtScore,
                    metacriticScore = enriched.metacriticScore ?: working.metacriticScore,
                    traktScore = enriched.traktScore ?: working.traktScore,
                    audienceScore = enriched.audienceScore ?: working.audienceScore,
                    releaseYear = enriched.releaseYear ?: working.releaseYear,
                    studioOrNetwork = enriched.studioOrNetwork ?: working.studioOrNetwork,
                    runtimeMinutes = enriched.runtimeMinutes ?: working.runtimeMinutes,
                    contentRating = enriched.contentRating ?: working.contentRating,
                    airStatus = enriched.airStatus ?: working.airStatus
                )
            }
        }
    }

    if (working != sibling) {
        runCatching { repository.updateMedia(working) }
        latestRoomItemCache[working.id] = working
        DetailViewModel.recentRoomItems.put(working.id, working)
        if (isPrev) {
            if (_previousItem.value?.id == working.id) _previousItem.value = working
        } else {
            if (_nextItem.value?.id == working.id) _nextItem.value = working
        }
    }
}

internal fun DetailViewModel.applyLibraryArtwork(
    rec: RecommendationItem,
    library: List<MediaCardSummary>
): RecommendationItem {
    val match = ArtworkModelResolver.findLibraryMatch(
        library = library,
        mediaType = rec.mediaType,
        anilistId = rec.anilistId,
        malId = rec.malId,
        tmdbId = rec.tmdbId,
        openLibraryId = rec.openLibraryId,
        title = rec.title
    ) ?: return rec
    return rec.copy(
        coverUrl = ArtworkModelResolver.preferredCover(match).ifBlank { rec.coverUrl },
        bannerUrl = if (ArtworkModelResolver.isBannerDisabled(match)) {
            null
        } else {
            ArtworkModelResolver.preferredBanner(match) ?: rec.bannerUrl
        }
    )
}

internal fun DetailViewModel.applyLibraryArtworkToRelation(
    rel: AnimeRelationItem,
    library: List<MediaCardSummary>
): AnimeRelationItem {
    val match = ArtworkModelResolver.findLibraryMatch(
        library = library,
        mediaType = rel.mediaType,
        anilistId = rel.id.takeIf { it > 0L },
        tmdbId = rel.tmdbId,
        openLibraryId = rel.openLibraryId,
        title = rel.title
    ) ?: return rel
    return rel.copy(
        coverUrl = ArtworkModelResolver.preferredCover(match).ifBlank { rel.coverUrl },
        bannerUrl = if (ArtworkModelResolver.isBannerDisabled(match)) {
            null
        } else {
            ArtworkModelResolver.preferredBanner(match) ?: rel.bannerUrl
        }
    )
}
