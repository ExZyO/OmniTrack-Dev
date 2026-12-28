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

fun DetailViewModel.deleteGameEntry(entryId: Long) {
    viewModelScope.launch(Dispatchers.IO) {
        repository.deleteGameEntryById(entryId)
    }
}

fun DetailViewModel.updateManualAchievements(unlocked: Int, total: Int) {
    val safeTotal = total.coerceAtLeast(0)
    val safeUnlocked = unlocked.coerceIn(0, safeTotal.coerceAtLeast(unlocked))
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        repository.updateMedia(
            latest.copy(
                steamAchievementsUnlocked = safeUnlocked,
                steamAchievementsTotal = safeTotal
            )
        )
        _gameDetailMeta.update { meta ->
            meta.copy(
                achievementsUnlocked = safeUnlocked,
                achievementsTotal = safeTotal
            )
        }
    }
}

fun DetailViewModel.syncSteamForCurrentGame(onResult: (String) -> Unit) {
    viewModelScope.launch(Dispatchers.IO) {
        val item = uiState.value.item
        if (item == null) {
            withContext(Dispatchers.Main) { onResult("No active game selected") }
            return@launch
        }
        val tokens = trackerTokenManager?.tokens?.firstOrNull()
        val apiKey = tokens?.steamApiKey?.trim()
        val rawId = tokens?.steamId64?.trim()
        if (apiKey.isNullOrBlank() || rawId.isNullOrBlank()) {
            withContext(Dispatchers.Main) { onResult("Connect Steam API Key & SteamID64 in Tracker Accounts first") }
            return@launch
        }
        val resolvedSteamUserId = com.omnitrack.app.data.sync.TrackerAccountVerifier.resolveSteamId(rawId, apiKey) ?: rawId
        val result = gameEnrichmentSource.syncSteamStatsOnly(
            title = item.title,
            knownSteamAppId = item.steamAppId ?: _gameDetailMeta.value.steamAppId,
            steamApiKey = apiKey,
            steamId64 = resolvedSteamUserId
        )
        if (result.error != null) {
            withContext(Dispatchers.Main) { onResult(result.error) }
            return@launch
        }

        _gameDetailMeta.update { meta ->
            meta.copy(
                steamAppId = result.steamAppId ?: meta.steamAppId,
                achievements = if (result.achievements.isNotEmpty()) result.achievements else meta.achievements,
                achievementsUnlocked = result.achievementsUnlocked ?: meta.achievementsUnlocked,
                achievementsTotal = result.achievementsTotal ?: meta.achievementsTotal,
                steamSyncedAtMs = System.currentTimeMillis()
            )
        }

        if (item.id > 0L) {
            val latest = repository.getMediaById(item.id).firstOrNull() ?: item
            val nextPlaytime = if (result.playtimeHours != null && result.playtimeHours > latest.playtimeHours) {
                result.playtimeHours
            } else latest.playtimeHours
            val updated = latest.copy(
                steamAppId = result.steamAppId ?: latest.steamAppId,
                playtimeHours = nextPlaytime,
                currentProgress = maxOf(latest.currentProgress, nextPlaytime),
                steamAchievementsUnlocked = result.achievementsUnlocked ?: latest.steamAchievementsUnlocked,
                steamAchievementsTotal = result.achievementsTotal ?: latest.steamAchievementsTotal
            )
            if (updated != latest) {
                repository.updateMedia(updated)
            }
        }

        val summaryParts = buildList {
            result.playtimeHours?.let { add(String.format(java.util.Locale.US, "%.1fh playtime", it)) }
            if (result.achievementsUnlocked != null && result.achievementsTotal != null) {
                add("${result.achievementsUnlocked}/${result.achievementsTotal} achievements")
            }
        }
        val msg = if (summaryParts.isNotEmpty()) {
            "Steam synced: ${summaryParts.joinToString(" · ")}"
        } else {
            "Steam check complete"
        }
        withContext(Dispatchers.Main) { onResult(msg) }
    }
}

/**
 * Generate mock season/episode data from the item's progress
 */

internal suspend fun DetailViewModel.autoSeedBookEntriesIfEmpty(
    mediaId: Long,
    sectionSeedTitles: List<String>,
    form: BookLiteraryForm?
) {
    if (mediaId <= 0L) return
    if (!bookAutoSeededMediaIds.add(mediaId)) return
    val existing = repository.getBookEntriesOnce(mediaId)
    if (existing.isNotEmpty()) return
    val titles = if (sectionSeedTitles.isNotEmpty()) sectionSeedTitles else listOf("Read #1")
    val seeded = titles.mapIndexed { idx, entryName ->
        val type = when {
            entryName.startsWith("Act ", ignoreCase = true) ||
                form == BookLiteraryForm.PLAY || form == BookLiteraryForm.VERSE_PLAY -> BookEntryType.ACT.name
            entryName.startsWith("Canto ", ignoreCase = true) ||
                "Cantos" in entryName -> BookEntryType.CANTO.name
            entryName.startsWith("Read #", ignoreCase = true) -> BookEntryType.REREAD.name
            else -> BookEntryType.BOOK_PART.name
        }
        BookEntryEntity(
            mediaId = mediaId,
            entryName = entryName,
            entryType = type,
            sortOrder = idx
        )
    }
    repository.insertBookEntries(seeded)
}

fun DetailViewModel.setBookIllustrationAsHeroBanner(url: String) {
    updateBanner(url)
}

fun DetailViewModel.stepBookProgress(delta: Int) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val mode = BookTrackingMode.fromName(latest.bookTrackingMode)
        val updated = when (mode) {
            BookTrackingMode.AUDIO_MINUTES -> {
                val cur = latest.bookAudioMinutes ?: 0
                val maxMins = latest.bookTotalAudioMinutes?.takeIf { it > 0 }
                val next = (cur + delta).let { if (maxMins != null) it.coerceIn(0, maxMins) else it.coerceAtLeast(0) }
                val autoStatus = if (latest.autoStatusEnabled) {
                    when {
                        maxMins != null && next >= maxMins -> TrackingStatus.COMPLETED
                        next > 0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                        else -> latest.status
                    }
                } else latest.status
                latest.copy(bookAudioMinutes = next, status = autoStatus)
            }
            BookTrackingMode.PERCENT -> {
                val total = latest.totalProgress?.takeIf { it > 0.0 }
                val curPct = if (total != null) ((latest.currentProgress / total) * 100.0) else latest.currentProgress
                val nextPct = (curPct + delta).coerceIn(0.0, 100.0)
                val nextVal = if (total != null) kotlin.math.round((nextPct / 100.0) * total) else nextPct
                val autoStatus = if (latest.autoStatusEnabled) {
                    when {
                        nextPct >= 100.0 -> TrackingStatus.COMPLETED
                        nextPct > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                        else -> latest.status
                    }
                } else latest.status
                latest.copy(currentProgress = nextVal, status = autoStatus)
            }
            BookTrackingMode.PAGES -> {
                val total = latest.totalProgress?.takeIf { it > 0.0 }
                val next = (latest.currentProgress + delta).let { if (total != null) it.coerceIn(0.0, total) else it.coerceAtLeast(0.0) }
                val autoStatus = if (latest.autoStatusEnabled) {
                    when {
                        total != null && next >= total -> TrackingStatus.COMPLETED
                        next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                        else -> latest.status
                    }
                } else latest.status
                latest.copy(currentProgress = next, status = autoStatus)
            }
        }
        repository.updateMedia(updated)
        latestRoomItemCache[updated.id] = updated
        updatePreviewEntity { updated }
        trackerSyncEngine?.enqueueProgressUpdate(updated, updated.currentProgress)
    }
}

fun DetailViewModel.setBookProgressExact(value: Double, totalOverride: Double? = null) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val mode = BookTrackingMode.fromName(latest.bookTrackingMode)
        val updated = when (mode) {
            BookTrackingMode.AUDIO_MINUTES -> {
                val maxMins = totalOverride?.toInt()?.takeIf { it > 0 } ?: latest.bookTotalAudioMinutes?.takeIf { it > 0 }
                val next = value.toInt().let { if (maxMins != null) it.coerceIn(0, maxMins) else it.coerceAtLeast(0) }
                val autoStatus = if (latest.autoStatusEnabled) {
                    when {
                        maxMins != null && next >= maxMins -> TrackingStatus.COMPLETED
                        next > 0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                        else -> latest.status
                    }
                } else latest.status
                latest.copy(
                    bookAudioMinutes = next,
                    bookTotalAudioMinutes = maxMins ?: latest.bookTotalAudioMinutes,
                    status = autoStatus
                )
            }
            BookTrackingMode.PERCENT -> {
                val total = totalOverride?.takeIf { it > 0.0 } ?: latest.totalProgress?.takeIf { it > 0.0 }
                val pct = value.coerceIn(0.0, 100.0)
                val nextVal = if (total != null) kotlin.math.round((pct / 100.0) * total) else pct
                val autoStatus = if (latest.autoStatusEnabled) {
                    when {
                        pct >= 100.0 -> TrackingStatus.COMPLETED
                        pct > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                        else -> latest.status
                    }
                } else latest.status
                latest.copy(currentProgress = nextVal, totalProgress = total ?: latest.totalProgress, status = autoStatus)
            }
            BookTrackingMode.PAGES -> {
                val total = totalOverride?.takeIf { it > 0.0 } ?: latest.totalProgress?.takeIf { it > 0.0 }
                val next = value.let { if (total != null) it.coerceIn(0.0, total) else it.coerceAtLeast(0.0) }
                val autoStatus = if (latest.autoStatusEnabled) {
                    when {
                        total != null && next >= total -> TrackingStatus.COMPLETED
                        next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                        else -> latest.status
                    }
                } else latest.status
                latest.copy(currentProgress = next, totalProgress = total ?: latest.totalProgress, status = autoStatus)
            }
        }
        repository.updateMedia(updated)
        latestRoomItemCache[updated.id] = updated
        updatePreviewEntity { updated }
        trackerSyncEngine?.enqueueProgressUpdate(updated, updated.currentProgress)
    }
}

fun DetailViewModel.switchBookTrackingMode(mode: BookTrackingMode) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val nextTotal = if (mode == BookTrackingMode.AUDIO_MINUTES) {
            latest.bookTotalAudioMinutes
        } else null
        repository.updateMedia(
            latest.copy(
                bookTrackingMode = mode.name,
                bookTotalAudioMinutes = nextTotal ?: latest.bookTotalAudioMinutes
            )
        )
    }
}

fun DetailViewModel.updateBookFormat(format: BookFormat) {
    viewModelScope.launch(Dispatchers.IO) {
        val meta = _bookDetailMeta.value
        val matchedEdition = meta.editions.firstOrNull { ed ->
            val fmt = ed.format.orEmpty().lowercase()
            when (format) {
                BookFormat.HARDCOVER -> "hardcover" in fmt || "hardback" in fmt
                BookFormat.PAPERBACK -> "paperback" in fmt || "softcover" in fmt || "mass market" in fmt || "trade" in fmt
                BookFormat.EBOOK -> "ebook" in fmt || "e-book" in fmt || "kindle" in fmt || "epub" in fmt || "digital" in fmt
                BookFormat.AUDIOBOOK -> "audio" in fmt
                BookFormat.ANNOTATED -> "annotated" in fmt
                BookFormat.BILINGUAL -> "bilingual" in fmt
            }
        }
        fun applyFormatTo(entity: MediaItemEntity): MediaItemEntity {
            val nextMode = when (format) {
                BookFormat.AUDIOBOOK -> BookTrackingMode.AUDIO_MINUTES.name
                BookFormat.EBOOK -> BookTrackingMode.PERCENT.name
                BookFormat.HARDCOVER,
                BookFormat.PAPERBACK,
                BookFormat.ANNOTATED,
                BookFormat.BILINGUAL -> BookTrackingMode.PAGES.name
            }
            val nextEdition = matchedEdition?.let { ed ->
                listOfNotNull(ed.publisher?.takeIf { it.isNotBlank() }, ed.publishYear?.takeIf { it.isNotBlank() })
                    .joinToString(" · ")
                    .takeIf { it.isNotBlank() }
                    ?: ed.title
            } ?: entity.bookEditionLabel
            val nextTotal = if (format != BookFormat.AUDIOBOOK) {
                matchedEdition?.pageCount?.takeIf { it > 0 }?.toDouble()
                    ?: entity.totalProgress
                    ?: meta.pageCount?.takeIf { it > 0 }?.toDouble()
            } else {
                entity.totalProgress
            }
            val nextAudioMinutes = if (format == BookFormat.AUDIOBOOK) {
                entity.bookTotalAudioMinutes ?: meta.audioDurationMinutes
            } else {
                entity.bookTotalAudioMinutes
            }
            return entity.copy(
                bookFormat = format.name,
                bookTrackingMode = nextMode,
                bookEditionLabel = nextEdition,
                totalProgress = nextTotal,
                isbn = entity.isbn?.takeIf { it.isNotBlank() } ?: matchedEdition?.isbn13,
                bookTotalAudioMinutes = nextAudioMinutes
            )
        }

        val preview = _previewItem.value
        if (preview != null && preview.id <= 0L) {
            updatePreviewEntity(::applyFormatTo)
            return@launch
        }
        val mediaId = preview?.id?.takeIf { it > 0L } ?: ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val updated = applyFormatTo(latest)
        repository.updateMedia(updated)
        if (preview != null) {
            updatePreviewEntity { updated }
        }
    }
}

fun DetailViewModel.updateBookAudioMinutes(currentMinutes: Int, totalMinutes: Int? = null) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val safeTotal = totalMinutes?.takeIf { it > 0 } ?: latest.bookTotalAudioMinutes
        val safeCur = currentMinutes.coerceAtLeast(0).let { c ->
            if (safeTotal != null && safeTotal > 0) c.coerceAtMost(safeTotal) else c
        }
        val nextStatus = if (latest.autoStatusEnabled) {
            when {
                safeTotal != null && safeTotal > 0 && safeCur >= safeTotal -> TrackingStatus.COMPLETED
                safeCur > 0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                else -> latest.status
            }
        } else latest.status
        repository.updateMedia(
            latest.copy(
                bookAudioMinutes = safeCur,
                bookTotalAudioMinutes = safeTotal,
                bookTrackingMode = BookTrackingMode.AUDIO_MINUTES.name,
                status = nextStatus
            )
        )
    }
}

fun DetailViewModel.adoptBookEdition(edition: BookEditionItem) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val edFormat = when {
            edition.format?.contains("audio", true) == true -> BookFormat.AUDIOBOOK.name
            edition.format?.contains("ebook", true) == true || edition.format?.contains("kindle", true) == true -> BookFormat.EBOOK.name
            edition.format?.contains("paperback", true) == true -> BookFormat.PAPERBACK.name
            else -> latest.bookFormat
        }
        val edCover = if (latest.customCoverPath.isNullOrBlank() && !edition.coverUrl.isNullOrBlank()) {
            edition.coverUrl
        } else {
            latest.coverUrl
        }
        val updated = latest.copy(
            bookTranslator = edition.translator ?: latest.bookTranslator,
            bookEditionLabel = edition.title,
            totalProgress = edition.pageCount?.toDouble() ?: latest.totalProgress,
            isbn = edition.isbn13 ?: latest.isbn,
            bookFormat = edFormat,
            coverUrl = edCover,
            studioOrNetwork = edition.publisher ?: latest.studioOrNetwork
        )
        repository.updateMedia(updated)
        if (!updated.hardcoverId.isNullOrBlank()) {
            trackerSyncEngine?.enqueueProgressUpdate(updated, updated.currentProgress)
        }
        _bookDetailMeta.update { meta ->
            meta.copy(
                publisher = edition.publisher ?: meta.publisher,
                translator = edition.translator ?: meta.translator,
                editionName = edition.title,
                pageCount = edition.pageCount ?: meta.pageCount,
                isbn13 = edition.isbn13 ?: meta.isbn13
            )
        }
    }
}

fun DetailViewModel.toggleBookEntryCompleted(entry: BookEntryEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val nextDone = !entry.isCompleted
        val updated = entry.copy(
            isCompleted = nextDone,
            completedAtMs = if (nextDone) (entry.completedAtMs ?: System.currentTimeMillis()) else null
        )
        repository.updateBookEntry(updated)
    }
}

fun DetailViewModel.addCustomBookEntry(name: String, type: BookEntryType = BookEntryType.BOOK_PART) {
    val clean = name.trim()
    if (clean.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val existing = repository.getBookEntriesOnce(mediaId)
        val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        repository.insertBookEntry(
            BookEntryEntity(
                mediaId = mediaId,
                entryName = clean,
                entryType = type.name,
                sortOrder = nextOrder
            )
        )
    }
}

fun DetailViewModel.saveBookEntryDetails(entry: BookEntryEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val sanitized = entry.copy(
            entryName = entry.entryName.trim().ifBlank { "Untitled Entry" },
            translator = entry.translator?.trim()?.takeIf { it.isNotBlank() },
            editionLabel = entry.editionLabel?.trim()?.takeIf { it.isNotBlank() },
            userNote = entry.userNote?.trim()?.takeIf { it.isNotBlank() }
        )
        repository.updateBookEntry(sanitized)
    }
}

fun DetailViewModel.deleteBookEntry(entryId: Long) {
    viewModelScope.launch(Dispatchers.IO) {
        repository.deleteBookEntryById(entryId)
    }
}

fun DetailViewModel.addBookQuote(quoteText: String, locationRef: String? = null, personalNote: String? = null) {
    val cleanQuote = quoteText.trim()
    if (cleanQuote.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        repository.insertBookQuote(
            BookQuoteEntity(
                mediaId = mediaId,
                quoteText = cleanQuote,
                locationRef = locationRef?.trim()?.takeIf { it.isNotBlank() },
                personalNote = personalNote?.trim()?.takeIf { it.isNotBlank() }
            )
        )
    }
}

fun DetailViewModel.saveBookQuote(quote: BookQuoteEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        val clean = quote.quoteText.trim()
        if (clean.isBlank()) return@launch
        repository.updateBookQuote(
            quote.copy(
                quoteText = clean,
                locationRef = quote.locationRef?.trim()?.takeIf { it.isNotBlank() },
                personalNote = quote.personalNote?.trim()?.takeIf { it.isNotBlank() }
            )
        )
    }
}

fun DetailViewModel.deleteBookQuote(quoteId: Long) {
    viewModelScope.launch(Dispatchers.IO) {
        repository.deleteBookQuoteById(quoteId)
    }
}

fun DetailViewModel.toggleBookQuoteFavorite(quote: BookQuoteEntity) {
    viewModelScope.launch(Dispatchers.IO) {
        repository.updateBookQuote(quote.copy(isFavorite = !quote.isFavorite))
    }
}

internal suspend fun DetailViewModel.autoSeedComicIssuesIfEmpty(
    mediaId: Long,
    seedIssues: List<ComicIssueSeed>
) {
    if (mediaId <= 0L || seedIssues.isEmpty()) return
    if (!comicAutoSeededMediaIds.add(mediaId)) return
    val existing = repository.getComicIssuesOnce(mediaId)
    if (existing.isNotEmpty()) return
    val mapped = seedIssues.take(50).mapIndexed { idx, s ->
        ComicIssueEntity(
            mediaId = mediaId,
            issueNumber = s.issueNumber,
            issueTitle = s.issueTitle,
            entryType = s.entryType,
            storyArc = s.storyArc,
            coverUrl = s.coverUrl,
            storeDate = s.storeDate,
            coverDate = s.coverDate,
            sortOrder = idx
        )
    }
    repository.insertComicIssues(mapped)
}

fun DetailViewModel.stepComicProgress(delta: Int) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val cap = latest.totalProgress?.takeIf { it > 0.0 }
        val nextRaw = latest.currentProgress + delta.toDouble()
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
    }
}

fun DetailViewModel.setComicProgressExact(current: Double, total: Double? = null) {
    viewModelScope.launch(Dispatchers.IO) {
        val mediaId = ensureLibraryMediaId()
        if (mediaId <= 0L) return@launch
        val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
        val effTotal = total?.takeIf { it > 0.0 } ?: latest.totalProgress
        val clamped = if (effTotal != null && effTotal > 0.0) current.coerceIn(0.0, effTotal) else current.coerceAtLeast(0.0)
        val newStatus = if (latest.autoStatusEnabled) {
            when {
                effTotal != null && effTotal > 0.0 && clamped >= effTotal -> TrackingStatus.COMPLETED
                clamped > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                else -> latest.status
            }
        } else latest.status
        repository.updateMedia(
            latest.copy(
                currentProgress = clamped,
                totalProgress = effTotal,
                status = newStatus,
                lastUpdated = System.currentTimeMillis()
            )
        )
    }
}
