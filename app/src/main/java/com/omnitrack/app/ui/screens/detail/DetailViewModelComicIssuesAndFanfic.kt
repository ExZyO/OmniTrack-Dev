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

fun DetailViewModel.updateComicFormat(format: ComicFormat) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        repository.updateMedia(
            latest.copy(
                comicFormat = format.name,
                lastUpdated = System.currentTimeMillis()
            )
        )
    }
}

fun DetailViewModel.switchComicTrackingMode(mode: ComicTrackingMode) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        repository.updateMedia(
            latest.copy(
                comicTrackingMode = mode.name,
                lastUpdated = System.currentTimeMillis()
            )
        )
    }
}

fun DetailViewModel.toggleComicIssueRead(issue: ComicIssueEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val nextRead = !issue.isRead
        repository.updateComicIssue(
            issue.copy(
                isRead = nextRead,
                readAtMs = if (nextRead) System.currentTimeMillis() else null
            )
        )
        val allIssues = repository.getComicIssuesOnce(mediaId)
        val readCount = allIssues.count { it.isRead }.toDouble()
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val cap = latest.totalProgress?.takeIf { it > 0.0 }
        val newStatus = if (latest.autoStatusEnabled) {
            when {
                cap != null && readCount >= cap -> TrackingStatus.COMPLETED
                readCount > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                else -> latest.status
            }
        } else latest.status
        repository.updateMedia(
            latest.copy(
                currentProgress = readCount,
                status = newStatus,
                lastUpdated = System.currentTimeMillis()
            )
        )
    }
}

fun DetailViewModel.addCustomComicIssue(
    issueNumber: String,
    issueTitle: String? = null,
    entryType: ComicEntryType = ComicEntryType.ISSUE,
    storyArc: String? = null
) {
    val cleanNum = issueNumber.trim()
    if (cleanNum.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val existing = repository.getComicIssuesOnce(mediaId)
        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        repository.insertComicIssue(
            ComicIssueEntity(
                mediaId = mediaId,
                issueNumber = cleanNum,
                issueTitle = issueTitle,
                entryType = entryType.name,
                storyArc = storyArc,
                sortOrder = nextOrder
            )
        )
    }
}

fun DetailViewModel.deleteComicIssue(issueId: Long) {
    viewModelScope.launch(Dispatchers.IO) {
        repository.deleteComicIssueById(issueId)
    }
}

fun DetailViewModel.seedComicIssuesRange(count: Int) {
    val capped = count.coerceIn(1, 50)
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val existing = repository.getComicIssuesOnce(mediaId)
        if (existing.isNotEmpty()) return@launch
        val entities = (1..capped).map { num ->
            ComicIssueEntity(
                mediaId = mediaId,
                issueNumber = num.toString(),
                entryType = ComicEntryType.ISSUE.name,
                sortOrder = num - 1
            )
        }
        repository.insertComicIssues(entities)
    }
}

fun DetailViewModel.setComicCoverAsArtwork(url: String, asBanner: Boolean) {
    if (asBanner) updateBanner(url) else updateCover(url)
}

fun DetailViewModel.dismissFanficWebViewPrompt() {
    _fanficAuxState.update { it.copy(webViewPrompt = null) }
}

fun DetailViewModel.clearFanficUpdateStatus() {
    _fanficAuxState.update { it.copy(updateMessage = null) }
}

fun DetailViewModel.checkFanficUpdates() {
    viewModelScope.launch(Dispatchers.IO) {
        _fanficAuxState.update { it.copy(isCheckingUpdates = true, updateMessage = null, webViewPrompt = null) }
        try {
            val mediaId = ensureLibraryMediaId()
            val latest = if (mediaId > 0L) repository.getMediaByIdOnce(mediaId) else _previewItem.value
            if (latest == null) {
                _fanficAuxState.update { it.copy(isCheckingUpdates = false, updateMessage = "Unable to load work") }
                return@launch
            }
            val existingChaps = if (mediaId > 0L) repository.getFanficChaptersOnce(mediaId) else _fanficAuxState.value.previewChapters
            val tm = trackerTokenManager ?: com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
            val outcome = FanficSiteEngine.checkUpdatesAcrossSources(latest, existingChaps.size) { site ->
                tm.getFanficCookie(site)
            }
            val oldMeta = decodeFanficMeta(latest.fanficMetaJson)
            val mergedMeta = oldMeta.copy(mirrorSources = outcome.updatedMirrors.ifEmpty { oldMeta.mirrorSources })

            if (outcome.updatedWork != null) {
                val fresh = outcome.updatedWork
                var updatedEntity = fresh.toMediaItemEntity(status = latest.status, existing = latest)
                    .copy(fanficMetaJson = encodeFanficMeta(fresh.toMetaPayload(mergedMeta.mirrorSources)), lastUpdated = System.currentTimeMillis())
                if (mediaId > 0L) {
                    repository.updateMedia(updatedEntity)
                    val mappedChaps = fresh.toChapterEntities(mediaId)
                    if (mappedChaps.isNotEmpty()) {
                        repository.upsertFanficChaptersPreservingReadState(mediaId, mappedChaps)
                    }
                } else {
                    _previewItem.value = updatedEntity
                }
                val msg = if (outcome.newChaptersFound > 0) {
                    "Updated: found ${outcome.newChaptersFound} new chapter(s)!"
                } else {
                    "Synced — up to date (${fresh.chapters.size} chapters)"
                }
                _fanficAuxState.update { it.copy(isCheckingUpdates = false, updateMessage = msg) }
            } else {
                if (mediaId > 0L && outcome.updatedMirrors.isNotEmpty()) {
                    repository.updateMedia(latest.copy(fanficMetaJson = encodeFanficMeta(mergedMeta)))
                }
                val prompt = if (outcome.requiresWebViewSite != null && outcome.requiresWebViewUrl != null) {
                    outcome.requiresWebViewSite to outcome.requiresWebViewUrl
                } else null
                _fanficAuxState.update {
                    it.copy(
                        isCheckingUpdates = false,
                        updateMessage = outcome.error ?: "No new chapters found",
                        webViewPrompt = prompt
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            _fanficAuxState.update { it.copy(isCheckingUpdates = false, updateMessage = e.message ?: "Update check failed") }
        }
    }
}

fun DetailViewModel.applyWebViewParsedFanfic(work: FanficParsedWork) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val existingMeta = decodeFanficMeta(latest.fanficMetaJson)
        val newLink = FanficSourceLink(
            site = work.site.code,
            url = work.canonicalUrl,
            externalId = work.workId,
            isPrimary = latest.fanficSourceUrl.isNullOrBlank() || latest.fanficSourceUrl.equals(work.canonicalUrl, ignoreCase = true),
            lastChapterCount = work.chapters.size,
            lastWordCount = work.wordCount,
            lastCheckedMs = System.currentTimeMillis()
        )
        val mergedMirrors = (existingMeta.mirrorSources + newLink).distinctBy { "${it.site}:${it.url}" }
        val merged = work.toMediaItemEntity(status = latest.status, existing = latest).copy(
            fanficMetaJson = encodeFanficMeta(work.toMetaPayload(mergedMirrors)),
            lastUpdated = System.currentTimeMillis()
        )
        repository.updateMedia(merged)
        val chaps = work.toChapterEntities(mediaId)
        if (chaps.isNotEmpty()) {
            repository.upsertFanficChaptersPreservingReadState(mediaId, chaps)
        }
        _fanficAuxState.update {
            it.copy(
                webViewPrompt = null,
                updateMessage = "Imported snapshot (${chaps.size} chapters)"
            )
        }
    }
}

fun DetailViewModel.linkFanficMirrorUrl(rawUrl: String) {
    val clean = rawUrl.trim()
    if (clean.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val (site, canonical, workId) = canonicalizeFanficUrl(clean)
        val existingMeta = decodeFanficMeta(latest.fanficMetaJson)
        val link = FanficSourceLink(
            site = site.code,
            url = canonical,
            externalId = workId,
            isPrimary = latest.fanficSourceUrl.isNullOrBlank(),
            lastCheckedMs = System.currentTimeMillis()
        )
        val updatedMirrors = (existingMeta.mirrorSources + link).distinctBy { "${it.site}:${it.url}" }
        val nextMeta = existingMeta.copy(mirrorSources = updatedMirrors)
        repository.updateMedia(
            latest.copy(
                fanficSourceSite = latest.fanficSourceSite ?: site.code,
                fanficSourceUrl = latest.fanficSourceUrl ?: canonical,
                fanficWorkId = latest.fanficWorkId ?: workId,
                fanficMetaJson = encodeFanficMeta(nextMeta),
                lastUpdated = System.currentTimeMillis()
            )
        )
        _fanficAuxState.update { it.copy(updateMessage = "Linked ${site.shortBadge} mirror") }
    }
}

fun DetailViewModel.removeFanficMirror(link: FanficSourceLink) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = _mediaId.value
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val meta = decodeFanficMeta(latest.fanficMetaJson)
        val filtered = meta.mirrorSources.filterNot { it.site == link.site && it.url == link.url }
        repository.updateMedia(
            latest.copy(fanficMetaJson = encodeFanficMeta(meta.copy(mirrorSources = filtered)))
        )
    }
}

fun DetailViewModel.toggleFanficChapterRead(chapter: FanficChapterEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val nextRead = !chapter.isRead
        val now = System.currentTimeMillis()
        val isMain = FanficThreadmarkCategory.fromRaw(chapter.category) == FanficThreadmarkCategory.MAIN
        if (nextRead && isMain) {
            val all = repository.getFanficChaptersOnce(mediaId)
            all.filter {
                FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN &&
                    (it.sortOrder <= chapter.sortOrder || it.chapterNumber <= chapter.chapterNumber) &&
                    !it.isRead
            }.forEach { ch ->
                repository.updateFanficChapter(ch.copy(isRead = true, readAtMs = now))
            }
        } else {
            repository.updateFanficChapter(
                chapter.copy(
                    isRead = nextRead,
                    readAtMs = if (nextRead) now else null
                )
            )
        }
        syncFanficChapterCountProgress(mediaId)
    }
}

fun DetailViewModel.toggleSingleFanficChapterRead(chapter: FanficChapterEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val nextRead = !chapter.isRead
        val now = System.currentTimeMillis()
        repository.updateFanficChapter(
            chapter.copy(
                isRead = nextRead,
                readAtMs = if (nextRead) now else null
            )
        )
        syncFanficChapterCountProgress(mediaId)
    }
}

fun DetailViewModel.markFanficChaptersReadUpTo(target: FanficChapterEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val all = repository.getFanficChaptersOnce(mediaId)
        val now = System.currentTimeMillis()
        all.filter {
            FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN &&
                (it.sortOrder <= target.sortOrder || it.chapterNumber <= target.chapterNumber) &&
                !it.isRead
        }.forEach { ch ->
            repository.updateFanficChapter(ch.copy(isRead = true, readAtMs = now))
        }
        syncFanficChapterCountProgress(mediaId)
    }
}

fun DetailViewModel.markAllFanficChaptersRead(markRead: Boolean) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val all = repository.getFanficChaptersOnce(mediaId)
        val now = if (markRead) System.currentTimeMillis() else null
        all.filter {
            FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN &&
                it.isRead != markRead
        }.forEach { ch ->
            repository.updateFanficChapter(ch.copy(isRead = markRead, readAtMs = now))
        }
        if (all.none { FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN }) {
            val latest = repository.getMediaByIdOnce(mediaId) ?: return@launch
            val targetProg = if (markRead) (latest.totalProgress ?: latest.currentProgress) else 0.0
            val newStatus = if (latest.autoStatusEnabled) {
                if (markRead && targetProg > 0.0) TrackingStatus.COMPLETED else TrackingStatus.IN_PROGRESS
            } else latest.status
            repository.updateMedia(
                latest.copy(
                    currentProgress = targetProg,
                    status = newStatus,
                    lastUpdated = System.currentTimeMillis()
                )
            )
        } else {
            syncFanficChapterCountProgress(mediaId)
        }
    }
}

fun DetailViewModel.toggleFanficChapterBookmark(chapter: FanficChapterEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        repository.updateFanficChapter(
            chapter.copy(isBookmarked = !chapter.isBookmarked)
        )
    }
}

fun DetailViewModel.updateFanficChapterNote(chapter: FanficChapterEntity, note: String?, rating: Float?) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        repository.updateFanficChapter(
            chapter.copy(
                userNote = note?.trim()?.takeIf { it.isNotBlank() },
                userRating = rating
            )
        )
    }
}

fun DetailViewModel.updateFanficQuickMetadata(
    currentCh: Double,
    totalCh: Double?,
    wordCount: Int?,
    author: String?,
    primaryFandom: String?,
    ratingCode: String,
    workStatus: FanficWorkStatus
) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val cap = totalCh?.takeIf { it > 0.0 }
        val clampedCur = if (cap != null) currentCh.coerceIn(0.0, cap) else currentCh.coerceAtLeast(0.0)
        val newStatus = if (latest.autoStatusEnabled) {
            when {
                cap != null && clampedCur >= cap -> TrackingStatus.COMPLETED
                clampedCur > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                else -> latest.status
            }
        } else latest.status
        repository.updateMedia(
            latest.copy(
                currentProgress = clampedCur,
                totalProgress = cap,
                fanficWordCount = wordCount?.takeIf { it > 0 },
                bookAuthor = author?.trim()?.takeIf { it.isNotBlank() },
                fanficPrimaryFandom = primaryFandom?.trim()?.takeIf { it.isNotBlank() },
                fanficRating = ratingCode,
                fanficWorkStatus = workStatus.name,
                airStatus = workStatus.label,
                status = newStatus,
                lastUpdated = System.currentTimeMillis()
            )
        )
        // Sync chapter checkmarks up to clampedCur
        val all = repository.getFanficChaptersOnce(mediaId)
        val mainSorted = all
            .filter { FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN }
            .sortedWith(compareBy({ it.sortOrder }, { it.chapterNumber }))
        if (mainSorted.isNotEmpty()) {
            val targetReadCount = clampedCur.toInt().coerceIn(0, mainSorted.size)
            val now = System.currentTimeMillis()
            mainSorted.forEachIndexed { idx, ch ->
                val shouldBeRead = idx < targetReadCount
                if (ch.isRead != shouldBeRead) {
                    repository.updateFanficChapter(
                        ch.copy(isRead = shouldBeRead, readAtMs = if (shouldBeRead) now else null)
                    )
                }
            }
        }
    }
}

fun DetailViewModel.addManualFanficChapter(number: Int, title: String, category: String, url: String?) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val existing = repository.getFanficChaptersOnce(mediaId)
        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val latest = repository.getMediaByIdOnce(mediaId)
        repository.insertFanficChapter(
            FanficChapterEntity(
                mediaId = mediaId,
                chapterNumber = number,
                title = title,
                category = category,
                sourceSite = latest?.fanficSourceSite ?: "AO3",
                chapterUrl = url,
                sortOrder = nextOrder
            )
        )
        val mainCount = (existing.count { FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN } +
            if (FanficThreadmarkCategory.fromRaw(category) == FanficThreadmarkCategory.MAIN) 1 else 0).toDouble()
        if (latest != null && mainCount > (latest.totalProgress ?: 0.0)) {
            repository.updateMedia(latest.copy(totalProgress = mainCount))
        }
    }
}

fun DetailViewModel.deleteFanficChapter(chapterId: Long) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = _mediaId.value
        repository.deleteFanficChapterById(chapterId)
        if (mediaId > 0L) syncFanficChapterCountProgress(mediaId)
    }
}

internal suspend fun DetailViewModel.syncFanficChapterCountProgress(mediaId: Long) {
    val all = repository.getFanficChaptersOnce(mediaId)
    val mainChaps = all.filter { FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN }
    val readCount = mainChaps.count { it.isRead }.toDouble()
    val latest = repository.getMediaByIdOnce(mediaId) ?: return
    val cap = latest.totalProgress?.takeIf { it > 0.0 }
    val newStatus = if (latest.autoStatusEnabled) {
        when {
            cap != null && readCount >= cap -> TrackingStatus.COMPLETED
            readCount > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
            else -> latest.status
        }
    } else latest.status
    repository.updateMedia(
        latest.copy(
            currentProgress = readCount,
            status = newStatus,
            lastUpdated = System.currentTimeMillis()
        )
    )
}

fun DetailViewModel.stepFanficProgress(delta: Double) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaByIdOnce(mediaId) ?: return@launch
        val cap = latest.totalProgress?.takeIf { it > 0.0 }
        val nextRaw = latest.currentProgress + delta
        val clamped = if (cap != null) nextRaw.coerceIn(0.0, cap) else nextRaw.coerceAtLeast(0.0)
        val newStatus = if (latest.autoStatusEnabled) {
            when {
                cap != null && clamped >= cap -> TrackingStatus.COMPLETED
                clamped > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                else -> latest.status
            }
        } else latest.status
        repository.updateMedia(
            latest.copy(
                currentProgress = clamped,
                status = newStatus,
                lastUpdated = System.currentTimeMillis()
            )
        )
        val all = repository.getFanficChaptersOnce(mediaId)
        val mainSorted = all
            .filter { FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN }
            .sortedWith(compareBy({ it.sortOrder }, { it.chapterNumber }))
        if (mainSorted.isNotEmpty()) {
            val targetReadCount = clamped.toInt().coerceIn(0, mainSorted.size)
            val now = System.currentTimeMillis()
            mainSorted.forEachIndexed { idx, ch ->
                val shouldBeRead = idx < targetReadCount
                if (ch.isRead != shouldBeRead) {
                    repository.updateFanficChapter(
                        ch.copy(isRead = shouldBeRead, readAtMs = if (shouldBeRead) now else null)
                    )
                }
            }
        }
    }
}

fun DetailViewModel.updateFanficWorkStatus(workStatus: FanficWorkStatus) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaByIdOnce(mediaId) ?: return@launch
        repository.updateMedia(
            latest.copy(
                fanficWorkStatus = workStatus.name,
                airStatus = workStatus.label,
                lastUpdated = System.currentTimeMillis()
            )
        )
    }
}
