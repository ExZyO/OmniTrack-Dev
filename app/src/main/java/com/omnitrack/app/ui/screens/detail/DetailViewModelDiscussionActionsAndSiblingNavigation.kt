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

fun DetailViewModel.postDiscussionComment(content: String, tag: String?, parentId: String?) {
    val currentItem = _previewItem.value ?: uiState.value.item
    val targetTag = tag ?: "General"
    val authorName = dantotsuCommentsRepository.getCurrentUsername() ?: "You"
    val authorAvatar = dantotsuCommentsRepository.getCurrentUserAvatar()
    val newComment = DiscussionComment(
        id = "comm_${System.currentTimeMillis()}",
        author = authorName,
        authorAvatarUrl = authorAvatar,
        tag = targetTag,
        content = content,
        timeAgo = "Just now",
        upvotes = 1,
        downvotes = 0,
        parentId = parentId
    )

    _discussionComments.update { current ->
        val baseList = if (current.isEmpty() && currentItem != null) {
            createSampleDiscussionComments(currentItem.mediaType, currentItem.totalProgress?.toInt() ?: 24)
        } else {
            current
        }
        if (parentId != null) {
            insertNestedReplyHelper(baseList, parentId, newComment)
        } else {
            listOf(newComment) + baseList
        }
    }

    val anilistId = _activeDiscussionAniListId.value ?: currentItem?.anilistId
    if (anilistId != null) {
        val tagNum = targetTag.replace("Ep ", "").replace("Ch ", "").toIntOrNull()
        viewModelScope.launch(Dispatchers.IO) {
            dantotsuCommentsRepository.postComment(
                anilistId = anilistId,
                content = content,
                tag = tagNum,
                parentCommentId = parentId?.toLongOrNull()
            )
        }
    }
}

fun DetailViewModel.voteDiscussionComment(commentId: String, voteType: Int) {
    val cid = commentId.toLongOrNull() ?: return
    viewModelScope.launch(Dispatchers.IO) {
        dantotsuCommentsRepository.vote(cid, voteType)
    }
}

fun DetailViewModel.editDiscussionComment(commentId: String, newContent: String) {
    val cid = commentId.toLongOrNull()
    _discussionComments.update { current ->
        updateCommentContentHelper(current, commentId, newContent)
    }
    if (cid != null) {
        viewModelScope.launch(Dispatchers.IO) {
            dantotsuCommentsRepository.editComment(cid, newContent)
        }
    }
}

fun DetailViewModel.deleteDiscussionComment(commentId: String) {
    val cid = commentId.toLongOrNull()
    _discussionComments.update { current ->
        deleteCommentHelper(current, commentId)
    }
    if (cid != null) {
        viewModelScope.launch(Dispatchers.IO) {
            dantotsuCommentsRepository.deleteComment(cid)
        }
    }
}

fun DetailViewModel.reloadCommentsForSeason(seasonNumber: Int) {
    viewModelScope.launch(Dispatchers.IO) {
        val currentItem = _previewItem.value
            ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull() else null)
        val baseAniListId = rootAniListId
            ?: _activeDiscussionAniListId.value
            ?: currentItem?.anilistId
            ?: return@launch

        _activeDiscussionTag.value = null

        val currentTitle = currentItem?.title ?: ""

        // 1. Check pre-extracted per-season map (from raw relations before Safeguard 3 filtering)
        var targetAniListId = _seasonAniListIds.value[seasonNumber]

        // 2. If season 1, use baseAniListId
        if (targetAniListId == null && seasonNumber == 1) {
            targetAniListId = baseAniListId
        }

        // 3. Check relations in _animeRelations
        if (targetAniListId == null) {
            if (seasonNumber <= 0) {
                val match = _animeRelations.value.firstOrNull { it.relationType == "SIDE_STORY" || it.relationType == "SPECIAL" }
                targetAniListId = match?.id
            } else {
                val relations = _animeRelations.value
                val match = relations.firstOrNull { rel ->
                    rel.title.contains("Season $seasonNumber", ignoreCase = true) ||
                    rel.title.contains("${seasonNumber}nd Season", ignoreCase = true) ||
                    rel.title.contains("${seasonNumber}rd Season", ignoreCase = true) ||
                    rel.title.contains("${seasonNumber}th Season", ignoreCase = true) ||
                    (seasonNumber == 2 && rel.relationType == "SEQUEL")
                }
                targetAniListId = match?.id
            }
        }

        // 4. If still null and seasonNumber > 1, resolve via AniList GraphQL
        if (targetAniListId == null && seasonNumber > 1 && currentTitle.isNotBlank()) {
            val resolvedId = enrichmentRepository.fetchAniListSeasonId(currentTitle, seasonNumber, baseAniListId)
            if (resolvedId != null) {
                targetAniListId = resolvedId
                _seasonAniListIds.update { it + (seasonNumber to resolvedId) }
            }
        }

        // 5. Final fallback if anime has no separate sequel ID: use baseAniListId
        if (targetAniListId == null) {
            targetAniListId = baseAniListId
        }

        loadDiscussionComments(targetAniListId, tag = null)
    }
}

fun DetailViewModel.applyPreferredTitleLanguage(pref: PreferredTitleLanguage) {
    _preferredTitleLanguage.value = pref
}

fun DetailViewModel.togglePreferredTitle() {
    viewModelScope.launch(Dispatchers.IO) {
        val currentItem = _previewItem.value
            ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull() else null)
            ?: return@launch
        val eng = _englishTitle.value?.trim()?.takeIf { it.isNotBlank() }
        val rom = _romajiTitle.value?.trim()?.takeIf { it.isNotBlank() }
        val storedNative = currentItem.nativeTitle?.trim()?.takeIf { it.isNotBlank() }
        val candidates = listOfNotNull(eng, rom, storedNative)
            .distinctBy { it.lowercase() }
        if (candidates.isEmpty()) return@launch

        val curIdx = candidates.indexOfFirst { it.equals(currentItem.title.trim(), ignoreCase = true) }
        val newTitle = if (curIdx >= 0 && candidates.size > 1) {
            candidates[(curIdx + 1) % candidates.size]
        } else {
            candidates.firstOrNull { !it.equals(currentItem.title.trim(), ignoreCase = true) } ?: currentItem.title
        }

        if (newTitle.equals(currentItem.title, ignoreCase = true)) return@launch

        val newNative = candidates.firstOrNull { !it.equals(newTitle, ignoreCase = true) } ?: currentItem.nativeTitle

        if (_previewItem.value != null) {
            val updated = currentItem.copy(title = newTitle, nativeTitle = newNative)
            _previewItem.value = updated
            _previewStack.update { stack ->
                if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
            }
        } else if (currentItem.id > 0) {
            val updated = currentItem.copy(title = newTitle, nativeTitle = newNative)
            repository.updateMedia(updated)
        }
    }
}

internal fun DetailViewModel.updateCommentContentHelper(
    list: List<DiscussionComment>,
    commentId: String,
    newContent: String
): List<DiscussionComment> {
    return list.map { item ->
        if (item.id == commentId) {
            item.copy(content = newContent)
        } else if (item.replies.isNotEmpty()) {
            item.copy(replies = updateCommentContentHelper(item.replies, commentId, newContent))
        } else {
            item
        }
    }
}

internal fun DetailViewModel.deleteCommentHelper(
    list: List<DiscussionComment>,
    commentId: String
): List<DiscussionComment> {
    return list.filter { it.id != commentId }.map { item ->
        if (item.replies.isNotEmpty()) {
            item.copy(replies = deleteCommentHelper(item.replies, commentId))
        } else {
            item
        }
    }
}

internal fun DetailViewModel.insertNestedReplyHelper(
    list: List<DiscussionComment>,
    parentId: String,
    newReply: DiscussionComment
): List<DiscussionComment> {
    return list.map { item ->
        if (item.id == parentId) {
            item.copy(replies = item.replies + newReply.copy(depth = item.depth + 1))
        } else if (item.replies.isNotEmpty()) {
            item.copy(replies = insertNestedReplyHelper(item.replies, parentId, newReply))
        } else {
            item
        }
    }
}

internal fun DetailViewModel.resolveAuxCache(targetId: Long, item: MediaItemEntity?): CachedDetailAux? {
    val targetItem = item ?: latestRoomItemCache[targetId]
    val allowTmdbFallback = targetItem != null && (
        targetItem.mediaType == MediaType.SHOW ||
        targetItem.mediaType == MediaType.MOVIE ||
        (targetItem.mediaType == MediaType.ANIME && (targetItem.anilistId == null || targetItem.anilistId <= 0L))
    )
    return DetailAuxMemoryCache.getCacheKey(targetId)?.let { DetailAuxMemoryCache.cache[it] }
        ?: targetItem?.let { DetailAuxMemoryCache.getCacheKey(it) }?.let { DetailAuxMemoryCache.cache[it] }
        ?: targetItem?.tmdbId?.takeIf { allowTmdbFallback }?.let {
            DetailAuxMemoryCache.cache[DetailAuxMemoryCache.getTmdbCacheKey(if (targetItem.mediaType == MediaType.MOVIE) "movie" else "tv", it)]
        }
}

internal fun DetailViewModel.navigateToSibling(targetId: Long, immediate: MediaItemEntity?): Boolean {
    // Cancel previous in-flight asynchronous operations
    recommendationFetchJob?.cancel()
    seriesFetchJob?.cancel()
    discussionFetchJob?.cancel()
    enrichmentFetchJob?.cancel()

    skipTransitionArmForId = targetId
    lastLoadedLibraryId = targetId
    activeTransitionGen += 1L
    initialPreArmGen = 0L
    finishTransitionLoading(triggerReveal = false)

    loadedAuxKeys.clear()
    hydratedLinkedSeasonKeys.clear()
    activeSeriesFetchKey = null
    rootAniListId = null
    allSeasonCommentsCache.clear()

    val targetItem = immediate ?: latestRoomItemCache[targetId]
    if (targetItem != null) {
        latestRoomItemCache[targetId] = targetItem
    }
    val cachedAux = resolveAuxCache(targetId, targetItem)
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val immediateLogo = targetItem?.clearartUrl?.takeIf {
        it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
    } ?: targetItem?.let { com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(it) }?.takeIf {
        it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
    }
    replaceAuxStateForTarget(cachedAux, immediateLogo, targetItem, targetId)
    _previewItem.value = null
    _mediaId.value = targetId
    updateSiblings(targetId)
    return true
}

fun DetailViewModel.navigateToPrevious(): Boolean {
    val siblings = _stableSiblingIds.value
    if (siblings.size <= 1) return false
    val currentId = _mediaId.value
    val currentIndex = siblings.indexOf(currentId)
    if (currentIndex < 0) return false
    val prevIndex = if (currentIndex > 0) currentIndex - 1 else siblings.size - 1
    val prevId = siblings[prevIndex]
    if (prevId == currentId) return false
    return navigateToSibling(prevId, _previousItem.value?.takeIf { it.id == prevId })
}

fun DetailViewModel.navigateToNext(): Boolean {
    val siblings = _stableSiblingIds.value
    if (siblings.size <= 1) return false
    val currentId = _mediaId.value
    val currentIndex = siblings.indexOf(currentId)
    if (currentIndex < 0) return false
    val nextIndex = if (currentIndex in 0 until siblings.size - 1) currentIndex + 1 else 0
    val nextId = siblings[nextIndex]
    if (nextId == currentId) return false
    return navigateToSibling(nextId, _nextItem.value?.takeIf { it.id == nextId })
}

fun DetailViewModel.updateProgress(newProgress: Double) {
    viewModelScope.launch {
        val item = repository.getMediaById(_mediaId.value).firstOrNull() ?: uiState.value.item ?: return@launch
        val max = item.totalProgress ?: Double.MAX_VALUE
        val clamped = newProgress.coerceIn(0.0, max)
        val newStatus = if (item.totalProgress != null && clamped >= item.totalProgress) {
            TrackingStatus.COMPLETED
        } else if (clamped > 0.0 && item.status == TrackingStatus.PLAN_TO_TRACK) {
            TrackingStatus.IN_PROGRESS
        } else {
            item.status
        }
        val updated = item.copy(currentProgress = clamped, status = newStatus)
        repository.updateMedia(updated)
        trackerSyncEngine?.enqueueProgressUpdate(updated, clamped)
        trackerSyncEngine?.drainQueue()
    }
}

fun DetailViewModel.updatePlaytime(hours: Double) {
    viewModelScope.launch {
        val item = uiState.value.item ?: return@launch
        repository.updateMedia(item.copy(playtimeHours = hours.coerceAtLeast(0.0)))
    }
}

fun DetailViewModel.togglePlatform(platform: String) {
    viewModelScope.launch {
        val item = uiState.value.item ?: return@launch
        val current = item.platforms?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toMutableSet()
            ?: item.platform?.let { mutableSetOf(it) }
            ?: mutableSetOf()
        if (current.contains(platform)) {
            current.remove(platform)
        } else {
            current.add(platform)
        }
        val joined = current.joinToString(",")
        repository.updateMedia(item.copy(platforms = joined, platform = current.firstOrNull()))
    }
}

internal fun DetailViewModel.canonicalArtExclusionKey(raw: String): String = raw.trim().uppercase()
    .removeSuffix(" GRAPHQL")
    .removeSuffix(" API")
    .removeSuffix(" KANA")
    .trim()

internal fun DetailViewModel.isArtSourceExcluded(
    url: String?,
    excluded: Set<String>,
    fallbackSource: String? = null
): Boolean {
    if (excluded.isEmpty()) return false
    if ("ALL" in excluded) return true
    val inferred = inferArtSourceFromUrl(url, fallbackSource)?.let { canonicalArtExclusionKey(it) } ?: return false
    return inferred in excluded || excluded.any { inferred.startsWith("$it ") }
}

internal fun DetailViewModel.updatePreviewEntity(transform: (MediaItemEntity) -> MediaItemEntity) {
    val current = _previewItem.value ?: return
    val updated = transform(current)
    _previewItem.value = updated
    _previewStack.update { stack ->
        if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
    }
}

internal fun DetailViewModel.deleteLocalArtFileIfNeeded(path: String?, keepUrls: Set<String> = emptySet()) {
    if (path.isNullOrBlank() || path == "NONE" || path in keepUrls) return
    if (path.startsWith("http://") || path.startsWith("https://")) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = com.omnitrack.app.OmniTrackApplication.instance
                val lossless = com.omnitrack.app.data.artwork.LosslessCoverMapper.toLosslessUrl(path)
                val variants = listOfNotNull(path, lossless).distinct().filter { it !in keepUrls }
                variants.forEach { url ->
                    app.coverCache.deleteCover(url)
                }
                val loader = coil3.SingletonImageLoader.get(app)
                variants.forEach { url ->
                    loader.memoryCache?.remove(coil3.memory.MemoryCache.Key(url))
                    @Suppress("OPT_IN_USAGE")
                    loader.diskCache?.remove(url)
                }
            }
        }
        return
    }
    viewModelScope.launch(Dispatchers.IO) {
        try {
            java.io.File(path).delete()
            com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(path)
        } catch (_: Exception) {
        }
    }
}

fun DetailViewModel.updateCover(newCoverUrl: String) {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        if (!item.customCoverPath.isNullOrBlank() && item.customCoverPath != newCoverUrl) {
            val keep = setOfNotNull(item.coverUrl, item.bannerUrl, newCoverUrl)
            deleteLocalArtFileIfNeeded(item.customCoverPath, keep)
        }
        com.omnitrack.app.data.artwork.ArtworkCacheInvalidator.invalidate(null, item.customCoverPath, item.coverUrl, newCoverUrl)
        val nextRole = if (item.artworkRole == "BANNER_AS_COVER") "DEFAULT" else item.artworkRole
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            val updated = latest.copy(customCoverPath = newCoverUrl, artworkRole = nextRole)
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            DetailViewModel.recentRoomItems.put(updated.id, updated)
        }
        updatePreviewEntity { it.copy(customCoverPath = newCoverUrl, artworkRole = nextRole) }
    }
}

fun DetailViewModel.updateBanner(newBannerUrl: String) {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        if (!item.customBannerPath.isNullOrBlank() && item.customBannerPath != newBannerUrl) {
            val keep = setOfNotNull(item.coverUrl, item.bannerUrl, newBannerUrl)
            deleteLocalArtFileIfNeeded(item.customBannerPath, keep)
        }
        com.omnitrack.app.data.artwork.ArtworkCacheInvalidator.invalidate(null, item.customBannerPath, item.bannerUrl, newBannerUrl)
        val nextRole = if (item.artworkRole == "DISABLE_BANNER" || item.artworkRole == "COVER_AS_BANNER") "DEFAULT" else item.artworkRole
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            val updated = latest.copy(customBannerPath = newBannerUrl, artworkRole = nextRole)
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            DetailViewModel.recentRoomItems.put(updated.id, updated)
        }
        updatePreviewEntity { it.copy(customBannerPath = newBannerUrl, artworkRole = nextRole) }
    }
}

fun DetailViewModel.updateCustomCoverPath(path: String?, context: android.content.Context? = null) {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        if (!item.customCoverPath.isNullOrBlank() && item.customCoverPath != path) {
            val keep = setOfNotNull(item.coverUrl, item.bannerUrl, path)
            deleteLocalArtFileIfNeeded(item.customCoverPath, keep)
        }
        com.omnitrack.app.data.artwork.ArtworkCacheInvalidator.invalidate(context, item.customCoverPath, item.coverUrl, path)
        val nextRole = if (path != null && item.artworkRole == "BANNER_AS_COVER") "DEFAULT" else item.artworkRole
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            val updated = latest.copy(customCoverPath = path, artworkRole = nextRole)
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            DetailViewModel.recentRoomItems.put(updated.id, updated)
        }
        updatePreviewEntity { it.copy(customCoverPath = path, artworkRole = nextRole) }
    }
}

fun DetailViewModel.updateCustomBannerPath(path: String?, context: android.content.Context? = null) {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        if (!item.customBannerPath.isNullOrBlank() && item.customBannerPath != path) {
            val keep = setOfNotNull(item.coverUrl, item.bannerUrl, path)
            deleteLocalArtFileIfNeeded(item.customBannerPath, keep)
        }
        com.omnitrack.app.data.artwork.ArtworkCacheInvalidator.invalidate(context, item.customBannerPath, item.bannerUrl, path)
        val nextRole = when {
            path == "NONE" -> "DISABLE_BANNER"
            path != null && (item.artworkRole == "DISABLE_BANNER" || item.artworkRole == "COVER_AS_BANNER") -> "DEFAULT"
            path == null && item.artworkRole == "DISABLE_BANNER" -> "DEFAULT"
            else -> item.artworkRole
        }
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            val updated = latest.copy(customBannerPath = path, artworkRole = nextRole)
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            DetailViewModel.recentRoomItems.put(updated.id, updated)
        }
        updatePreviewEntity { it.copy(customBannerPath = path, artworkRole = nextRole) }
    }
}

fun DetailViewModel.resetCover(context: android.content.Context? = null) {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        deleteLocalArtFileIfNeeded(item.customCoverPath, setOfNotNull(item.coverUrl, item.bannerUrl))
        val nextRole = if (item.artworkRole == "BANNER_AS_COVER") "DEFAULT" else item.artworkRole
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            // For local EPUB entries, re-extract the embedded book cover when resetting to default
            val restoredEpubCover = if (context != null) {
                val epubUri = latest.localEpubUri?.takeIf { it.isNotBlank() }
                    ?: runCatching {
                        repository.getLocalEpubsForMediaOnce(latest.id).firstOrNull()?.uri
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                if (epubUri != null) {
                    runCatching {
                        com.omnitrack.app.data.reader.NativeEpubParser.extractCoverOnlyFast(context, epubUri)
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                } else null
            } else null
            com.omnitrack.app.data.artwork.ArtworkCacheInvalidator.invalidate(context, latest.customCoverPath, latest.coverUrl, restoredEpubCover)
            val updated = latest.copy(
                coverUrl = restoredEpubCover ?: latest.coverUrl,
                customCoverPath = null,
                artworkRole = nextRole
            )
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            DetailViewModel.recentRoomItems.put(updated.id, updated)
        }
        updatePreviewEntity { it.copy(customCoverPath = null, artworkRole = nextRole) }
    }
}

fun DetailViewModel.resetBanner(context: android.content.Context? = null) {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        deleteLocalArtFileIfNeeded(item.customBannerPath, setOfNotNull(item.coverUrl, item.bannerUrl))
        val nextRole = if (item.artworkRole == "DISABLE_BANNER" || item.artworkRole == "COVER_AS_BANNER") {
            "DEFAULT"
        } else {
            item.artworkRole
        }
        com.omnitrack.app.data.artwork.ArtworkCacheInvalidator.invalidate(context, item.customBannerPath, item.bannerUrl)
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            val updated = latest.copy(customBannerPath = null, artworkRole = nextRole)
            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            DetailViewModel.recentRoomItems.put(updated.id, updated)
        }
        updatePreviewEntity { it.copy(customBannerPath = null, artworkRole = nextRole) }
    }
}

fun DetailViewModel.toggleDisableBanner() {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        val currentlyDisabled = item.artworkRole == "DISABLE_BANNER" || item.customBannerPath == "NONE"
        val newRole = if (currentlyDisabled) "DEFAULT" else "DISABLE_BANNER"
        val newCustomBanner = if (currentlyDisabled) {
            item.customBannerPath?.takeUnless { it == "NONE" }
        } else {
            "NONE"
        }
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            repository.updateMedia(latest.copy(artworkRole = newRole, customBannerPath = newCustomBanner))
        }
        updatePreviewEntity { it.copy(artworkRole = newRole, customBannerPath = newCustomBanner) }
    }
}

fun DetailViewModel.updateArtworkRole(role: String) {
    viewModelScope.launch {
        val item = _previewItem.value ?: uiState.value.item ?: return@launch
        val normalizedBannerPath = when {
            role == "DISABLE_BANNER" -> "NONE"
            item.customBannerPath == "NONE" -> null
            else -> item.customBannerPath
        }
        if (item.id > 0) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            repository.updateMedia(latest.copy(artworkRole = role, customBannerPath = normalizedBannerPath))
        }
        updatePreviewEntity { it.copy(artworkRole = role, customBannerPath = normalizedBannerPath) }
    }
}
