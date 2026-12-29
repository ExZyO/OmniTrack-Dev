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

internal fun DetailViewModel.buildUiStateFlow(): StateFlow<DetailUiState> = combine(auxFlow, activeRoomDataFlow, repository.getAllMediaSummaries()) { aux, room, libraryRaw ->
    // Snapshot before iterating: backing lists (mutableListOf published to StateFlows /
    // Room emissions) can be mutated on another thread during gesture entry-switch,
    // which crashed here with ConcurrentModificationException (ArrayList iterator).
    val library = libraryRaw.toList()
    val recommendationsSnapshot = aux.recommendations.toList()
    val collectionSnapshot = aux.collectionItems.toList()
    val relationsSnapshot = aux.animeRelations.toList()
    val realEpisodesSnapshot = aux.realEpisodes.toList()
    val selectedSeasonEpisodesSnapshot = aux.episodesBySeason[aux.selectedSeasonNumber]?.toList()
    val mappedRecommendations = if (library.isEmpty()) recommendationsSnapshot else recommendationsSnapshot.map { applyLibraryArtwork(it, library) }
    val mappedCollection = if (library.isEmpty()) collectionSnapshot else collectionSnapshot.map { applyLibraryArtwork(it, library) }
    val mappedRelations = if (library.isEmpty()) relationsSnapshot else relationsSnapshot.map { applyLibraryArtworkToRelation(it, library) }
    val hasFillers = realEpisodesSnapshot.any { it.isFiller } || (selectedSeasonEpisodesSnapshot?.any { it.isFiller } == true)
    val pref = _preferredTitleLanguage.value
    if (aux.previewItem != null) {
        val resolvedPreviewTitle = when (pref) {
            PreferredTitleLanguage.ENGLISH -> aux.englishTitle ?: aux.previewItem.title
            PreferredTitleLanguage.ROMAJI -> aux.romajiTitle ?: aux.previewItem.title
            PreferredTitleLanguage.NATIVE -> aux.previewItem.nativeTitle ?: aux.romajiTitle ?: aux.previewItem.title
        }
        val resolvedPreviewNative = if (resolvedPreviewTitle == aux.previewItem.nativeTitle) {
            aux.englishTitle ?: aux.romajiTitle ?: aux.previewItem.title
        } else {
            aux.previewItem.nativeTitle
        }
        val displayPreviewItem = aux.previewItem.copy(title = resolvedPreviewTitle, nativeTitle = resolvedPreviewNative)
        val progressList = when {
            aux.previewItem.id > 0L && room.isPreview && room.currentId == aux.previewItem.id -> room.progressList
            aux.previewItem.id > 0L -> latestEpisodeProgressCache[aux.previewItem.id] ?: emptyList()
            else -> emptyList()
        }.toList()
        val watchedSet = progressList.filter { it.isWatched }
            .map { it.seasonNumber to it.episodeNumber }.toSet() + aux.siblingSeasonWatched
        val metaMap = progressList.associateBy { it.seasonNumber to it.episodeNumber }
        val previewRoutes = if (aux.previewItem.id > 0L && room.isPreview && room.currentId == aux.previewItem.id) {
            room.vnRoutes
        } else if (aux.previewItem.id > 0L) {
            latestVnRoutesCache[aux.previewItem.id] ?: emptyList()
        } else {
            emptyList()
        }.toList()
        val previewGameEntries = if (aux.previewItem.id > 0L && room.isPreview && room.currentId == aux.previewItem.id) {
            room.gameEntries
        } else if (aux.previewItem.id > 0L) {
            latestGameEntriesCache[aux.previewItem.id] ?: emptyList()
        } else {
            emptyList()
        }.toList()
        val previewBookEntries = if (aux.previewItem.id > 0L && room.isPreview && room.currentId == aux.previewItem.id) {
            room.bookEntries
        } else if (aux.previewItem.id > 0L) {
            latestBookEntriesCache[aux.previewItem.id] ?: emptyList()
        } else {
            emptyList()
        }.toList()
        val previewBookQuotes = if (aux.previewItem.id > 0L && room.isPreview && room.currentId == aux.previewItem.id) {
            room.bookQuotes
        } else if (aux.previewItem.id > 0L) {
            latestBookQuotesCache[aux.previewItem.id] ?: emptyList()
        } else {
            emptyList()
        }.toList()
        val previewComicIssues = if (aux.previewItem.id > 0L && room.isPreview && room.currentId == aux.previewItem.id) {
            room.comicIssues
        } else if (aux.previewItem.id > 0L) {
            latestComicIssuesCache[aux.previewItem.id] ?: emptyList()
        } else {
            emptyList()
        }.toList()
        val previewFanficChapters = if (aux.previewItem.id > 0L && room.isPreview && room.currentId == aux.previewItem.id) {
            room.fanficChapters
        } else if (aux.previewItem.id > 0L) {
            latestFanficChaptersCache[aux.previewItem.id] ?: emptyList()
        } else {
            emptyList()
        }.toList()
        DetailUiState(
            item = displayPreviewItem,
            previousItem = null,
            nextItem = null,
            seasons = emptyList(),
            realSeasons = aux.realSeasons,
            realEpisodes = aux.realEpisodes,
            selectedSeasonNumber = aux.selectedSeasonNumber,
            episodesBySeason = aux.episodesBySeason,
            watchedEpisodes = watchedSet,
            episodeMetaMap = metaMap,
            recommendations = mappedRecommendations,
            reviews = aux.reviews,
            cast = aux.cast,
            trailers = aux.trailers,
            companies = aux.companies,
            collectionName = aux.collectionName,
            collectionItems = mappedCollection,
            isPreviewMode = aux.previewItem.id <= 0L,
            isLoading = false,
            hasPreviousEntry = false,
            hasNextEntry = false,
            nextAiringEpisode = aux.nextAiringEpisode,
            animeCharacters = aux.animeCharacters,
            animeStaff = aux.animeStaff,
            animeRelations = mappedRelations,
            animeAiring = aux.animeAiring,
            sectionOrder = aux.sectionOrderByMedia[displayPreviewItem.mediaType]
                ?: DetailsPageLayoutDefaults.defaultSectionsFor(displayPreviewItem.mediaType),
            discussionComments = aux.discussionComments,
            englishTitle = aux.englishTitle,
            romajiTitle = aux.romajiTitle,
            anilistAuthToken = aux.anilistAuthToken,
            currentUsername = aux.currentUsername,
            synonyms = aux.synonyms,
            tags = aux.tags,
            popularity = aux.popularity,
            favourites = aux.favourites,
            durationMinutes = aux.durationMinutes,
            preferredTitleLanguage = _preferredTitleLanguage.value,
            format = aux.format,
            season = aux.season,
            seasonYear = aux.seasonYear,
            source = aux.source,
            countryOfOrigin = aux.countryOfOrigin,
            startDate = aux.startDate,
            endDate = aux.endDate,
            externalLinks = aux.externalLinks,
            heroClearLogoUrl = aux.heroClearLogoUrl,
            isFillerSkipEnabled = aux.isFillerSkipEnabled,
            hasFillers = hasFillers,
            isMangaSeasonGrouped = aux.isMangaSeasonGrouped,
            isLightNovelMode = if (displayPreviewItem.mediaType == MediaType.NOVEL) {
                aux.novelDetailMeta.resolvedMode ?: (com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                    displayPreviewItem.platform,
                    displayPreviewItem.originCountry,
                    displayPreviewItem.anilistId,
                    displayPreviewItem.malId,
                    displayPreviewItem.totalProgress,
                    displayPreviewItem.title
                ) == "LIGHT_NOVEL")
            } else false,
            novelDetailMeta = aux.novelDetailMeta,
            vnDetailMeta = aux.vnDetailMeta,
            vnRoutes = previewRoutes,
            gameDetailMeta = aux.gameDetailMeta,
            gameEntries = previewGameEntries,
            bookDetailMeta = aux.bookDetailMeta,
            bookEntries = previewBookEntries,
            bookQuotes = previewBookQuotes,
            comicDetailMeta = aux.comicDetailMeta,
            comicIssues = previewComicIssues,
            fanficChapters = previewFanficChapters
        )
    } else {
        val targetId = _mediaId.value
        val effectiveItem = room.item?.takeIf { !room.isPreview && it.id == targetId }
            ?: latestRoomItemCache[targetId]
            ?: DetailViewModel.recentRoomItems.get(targetId)
        if (effectiveItem != null) {
            if (room.item != null && !room.isPreview && room.item.id == targetId) {
                DetailViewModel.recentRoomItems.put(targetId, room.item)
            }
            val progressList = if (!room.isPreview && room.currentId == effectiveItem.id) {
                room.progressList
            } else {
                latestEpisodeProgressCache[effectiveItem.id] ?: emptyList()
            }.toList()
            val itemRoutes = if (!room.isPreview && room.currentId == effectiveItem.id) {
                room.vnRoutes
            } else {
                latestVnRoutesCache[effectiveItem.id] ?: emptyList()
            }.toList()
            val itemGameEntries = if (!room.isPreview && room.currentId == effectiveItem.id) {
                room.gameEntries
            } else {
                latestGameEntriesCache[effectiveItem.id] ?: emptyList()
            }.toList()
            val itemBookEntries = if (!room.isPreview && room.currentId == effectiveItem.id) {
                room.bookEntries
            } else {
                latestBookEntriesCache[effectiveItem.id] ?: emptyList()
            }.toList()
            val itemBookQuotes = if (!room.isPreview && room.currentId == effectiveItem.id) {
                room.bookQuotes
            } else {
                latestBookQuotesCache[effectiveItem.id] ?: emptyList()
            }.toList()
            val itemComicIssues = if (!room.isPreview && room.currentId == effectiveItem.id) {
                room.comicIssues
            } else {
                latestComicIssuesCache[effectiveItem.id] ?: emptyList()
            }.toList()
            val itemFanficChapters = if (!room.isPreview && room.currentId == effectiveItem.id) {
                room.fanficChapters
            } else {
                latestFanficChaptersCache[effectiveItem.id] ?: emptyList()
            }.toList()
            val siblings = if (!room.isPreview && effectiveItem.id > 0L && effectiveItem.id in _stableSiblingIds.value) {
                _stableSiblingIds.value
            } else {
                listOf(effectiveItem.id)
            }
            val watchedSet = progressList.filter { it.isWatched }
                .map { it.seasonNumber to it.episodeNumber }.toSet() + aux.siblingSeasonWatched
            val metaMap = progressList.associateBy { it.seasonNumber to it.episodeNumber }
            val resolvedTitle = when (pref) {
                PreferredTitleLanguage.ENGLISH -> aux.englishTitle ?: effectiveItem.title
                PreferredTitleLanguage.ROMAJI -> aux.romajiTitle ?: effectiveItem.title
                PreferredTitleLanguage.NATIVE -> effectiveItem.nativeTitle ?: aux.romajiTitle ?: effectiveItem.title
            }
            val resolvedNative = if (resolvedTitle == effectiveItem.nativeTitle) {
                aux.englishTitle ?: aux.romajiTitle ?: effectiveItem.title
            } else {
                effectiveItem.nativeTitle
            }
            val displayItem = effectiveItem.copy(title = resolvedTitle, nativeTitle = resolvedNative)
            DetailUiState(
                item = displayItem,
                previousItem = aux.previousItem,
                nextItem = aux.nextItem,
                seasons = emptyList(),
                realSeasons = aux.realSeasons,
                realEpisodes = aux.realEpisodes,
                selectedSeasonNumber = aux.selectedSeasonNumber,
                episodesBySeason = aux.episodesBySeason,
                watchedEpisodes = watchedSet,
                episodeMetaMap = metaMap,
                recommendations = mappedRecommendations,
                reviews = aux.reviews,
                cast = aux.cast,
                trailers = if (aux.trailers.isEmpty() && effectiveItem.trailerYoutubeKey != null) {
                    listOf(MediaTrailer("Official Trailer", effectiveItem.trailerYoutubeKey))
                } else aux.trailers,
                companies = aux.companies,
                collectionName = aux.collectionName,
                collectionItems = mappedCollection,
                isPreviewMode = false,
                isLoading = false,
                hasPreviousEntry = siblings.size > 1,
                hasNextEntry = siblings.size > 1,
                nextAiringEpisode = aux.nextAiringEpisode,
                animeCharacters = aux.animeCharacters,
                animeStaff = aux.animeStaff,
                animeRelations = mappedRelations,
                animeAiring = aux.animeAiring,
                sectionOrder = aux.sectionOrderByMedia[displayItem.mediaType]
                    ?: DetailsPageLayoutDefaults.defaultSectionsFor(displayItem.mediaType),
                discussionComments = aux.discussionComments,
                englishTitle = aux.englishTitle,
                romajiTitle = aux.romajiTitle,
                anilistAuthToken = aux.anilistAuthToken,
                currentUsername = aux.currentUsername,
                synonyms = aux.synonyms,
                tags = aux.tags,
                popularity = aux.popularity,
                favourites = aux.favourites,
                durationMinutes = aux.durationMinutes,
                preferredTitleLanguage = _preferredTitleLanguage.value,
                format = aux.format,
                season = aux.season,
                seasonYear = aux.seasonYear,
                source = aux.source,
                countryOfOrigin = aux.countryOfOrigin,
                startDate = aux.startDate,
                endDate = aux.endDate,
                externalLinks = aux.externalLinks,
                heroClearLogoUrl = aux.heroClearLogoUrl,
                isFillerSkipEnabled = aux.isFillerSkipEnabled,
                hasFillers = hasFillers,
                isMangaSeasonGrouped = aux.isMangaSeasonGrouped,
                isLightNovelMode = if (displayItem.mediaType == MediaType.NOVEL) {
                    aux.novelDetailMeta.resolvedMode ?: (com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                        displayItem.platform,
                        displayItem.originCountry,
                        displayItem.anilistId,
                        displayItem.malId,
                        displayItem.totalProgress,
                        displayItem.title
                    ) == "LIGHT_NOVEL")
                } else false,
                novelDetailMeta = aux.novelDetailMeta,
                vnDetailMeta = aux.vnDetailMeta,
                vnRoutes = itemRoutes,
                gameDetailMeta = aux.gameDetailMeta,
                gameEntries = itemGameEntries,
                bookDetailMeta = aux.bookDetailMeta,
                bookEntries = itemBookEntries,
                bookQuotes = itemBookQuotes,
                comicDetailMeta = aux.comicDetailMeta,
                comicIssues = itemComicIssues,
                fanficChapters = itemFanficChapters
            )
        } else {
            DetailUiState(isLoading = false)
        }
    }
}.distinctUntilChanged().stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = run {
        val pre = if (mediaId == -1L) {
            EphemeralPreviewHolder.previewItem
        } else {
            latestRoomItemCache[mediaId]
                ?: DetailViewModel.recentRoomItems.get(mediaId)
                ?: DetailViewModel.liveSummariesById[mediaId]?.toSeedMediaItemEntity()
                ?: PreferenceManager.cachedStartupSummaries.firstOrNull { it.id == mediaId }?.toSeedMediaItemEntity()
        }
        if (pre != null) {
            val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
            val seedLogo = pre.clearartUrl?.takeIf {
                it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
            } ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(pre)?.takeIf {
                it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
            }
            DetailUiState(item = pre, heroClearLogoUrl = seedLogo, isLoading = false)
        } else {
            DetailUiState()
        }
    }
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun DetailViewModel.buildSeasonMetaMapFlow(): StateFlow<Map<Int, SeasonMetaEntity>> = combine(_mediaId, _previewItem) { id, prev ->
    prev?.id?.takeIf { it > 0L } ?: id
}.distinctUntilChanged().flatMapLatest { activeId ->
    if (activeId > 0L) {
        repository.observeSeasonMeta(activeId).map { list -> list.associateBy { it.seasonNumber } }
    } else {
        flowOf(emptyMap())
    }
}.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun DetailViewModel.buildLocalEpubFilesFlow(): StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> =
    combine(_mediaId, _previewItem) { id, prev ->
        prev?.id?.takeIf { it > 0L } ?: id
    }.distinctUntilChanged().flatMapLatest { activeId ->
        if (activeId > 0L) {
            combine(
                repository.observeLocalEpubsForMedia(activeId)
                    .onStart { emit(siblingEpubCache[activeId] ?: emptyList()) },
                uiState.map { state -> state.item?.takeIf { it.id == activeId } }
                    .distinctUntilChanged { a, b -> a?.id == b?.id && a?.localEpubUri == b?.localEpubUri },
                _sharedFallbackLocalEpub.map { it[activeId] }.distinctUntilChanged()
            ) { epubs, activeItem, sharedFallback ->
                val itemUri = activeItem?.localEpubUri?.trim()?.takeIf { it.isNotBlank() }
                if (epubs.isNotEmpty()) {
                    siblingEpubCache[activeId] = epubs
                    epubs
                } else if (activeItem != null && itemUri != null) {
                    val healKey = "${activeItem.id}|$itemUri"
                    if (attemptedLocalEpubHealKeys.add(healKey)) {
                        viewModelScope.launch(Dispatchers.IO) {
                            val appCtx = runCatching {
                                com.omnitrack.app.OmniTrackApplication.instance.applicationContext
                            }.getOrNull() ?: return@launch
                            val resolved = com.omnitrack.app.data.localbooks.LocalEpubLinkHealer.healForItem(
                                context = appCtx,
                                repository = repository,
                                item = activeItem
                            )
                            if (resolved != null && resolved.mediaId != activeItem.id) {
                                _sharedFallbackLocalEpub.update { current ->
                                    current + (activeItem.id to resolved)
                                }
                            }
                        }
                    }
                    if (sharedFallback != null && sharedFallback.uri == itemUri) {
                        val fallbackList = listOf(sharedFallback)
                        siblingEpubCache[activeId] = fallbackList
                        fallbackList
                    } else {
                        siblingEpubCache[activeId] = emptyList()
                        emptyList()
                    }
                } else {
                    siblingEpubCache[activeId] = emptyList()
                    emptyList()
                }
            }
        } else {
            flowOf(emptyList())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun DetailViewModel.buildPreviousLocalEpubFilesFlow(): StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> =
    _previousItem.map { it?.id ?: -1L }.distinctUntilChanged().flatMapLatest { sibId ->
        if (sibId > 0L) {
            repository.observeLocalEpubsForMedia(sibId)
                .onEach { list -> siblingEpubCache[sibId] = list }
                .onStart { emit(siblingEpubCache[sibId] ?: emptyList()) }
        } else {
            flowOf(emptyList())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun DetailViewModel.buildNextLocalEpubFilesFlow(): StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> =
    _nextItem.map { it?.id ?: -1L }.distinctUntilChanged().flatMapLatest { sibId ->
        if (sibId > 0L) {
            repository.observeLocalEpubsForMedia(sibId)
                .onEach { list -> siblingEpubCache[sibId] = list }
                .onStart { emit(siblingEpubCache[sibId] ?: emptyList()) }
        } else {
            flowOf(emptyList())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun DetailViewModel.buildCrossMediumEditionsFlow(): StateFlow<List<MediaItemEntity>> = uiState
    .map { it.item?.crossMediumGroupId }
    .distinctUntilChanged()
    .flatMapLatest { groupId ->
        if (!groupId.isNullOrBlank()) {
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            if (prefs != null) {
                combine(
                    repository.observeCrossMediumEditions(groupId),
                    prefs.crossMediumEditionOrders
                ) { editions, ordersMap ->
                    val order = ordersMap[groupId].orEmpty()
                    if (order.isEmpty()) editions
                    else {
                        val rank = order.withIndex().associate { (idx, id) -> id to idx }
                        editions.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
                    }
                }
            } else {
                repository.observeCrossMediumEditions(groupId)
            }
        } else {
            flowOf(emptyList())
        }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

fun DetailViewModel.updateCrossMediumEditionOrder(orderedMediaIds: List<Long>) {
    val groupId = uiState.value.item?.crossMediumGroupId?.takeIf { it.isNotBlank() } ?: return
    val prefs = preferenceManager
        ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
        ?: return
    viewModelScope.launch {
        prefs.updateCrossMediumEditionOrder(groupId, orderedMediaIds)
    }
}

internal fun DetailViewModel.buildAllLibraryMediaFlow(): StateFlow<List<MediaItemEntity>> = repository.getAllMedia()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

internal fun DetailViewModel.buildAllCategoriesFlow(): StateFlow<List<CategoryEntity>> = repository.getAllCategories()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

internal fun DetailViewModel.buildAllLibraryGroupsFlow(): StateFlow<List<LibraryGroupEntity>> = repository.getAllLibraryGroups()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

internal fun DetailViewModel.buildAllLibraryGroupMembershipsFlow(): StateFlow<List<LibraryGroupItemEntity>> = repository.getAllLibraryGroupMemberships()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

fun DetailViewModel.createCategory(name: String, onCreated: (Long) -> Unit = {}) {
    val trimmed = name.trim()
    if (trimmed.isBlank()) return
    viewModelScope.launch {
        val nextOrder = (allCategories.value.maxOfOrNull { it.orderIndex } ?: -1) + 1
        val insertedId = repository.insertCategory(
            CategoryEntity(name = trimmed, orderIndex = nextOrder, isVisible = true)
        )
        if (insertedId > 0L) onCreated(insertedId)
    }
}

fun DetailViewModel.createLibraryGroup(name: String, onCreated: (Long) -> Unit = {}) {
    val clean = name.trim()
    if (clean.isBlank()) return
    viewModelScope.launch {
        val newId = repository.createLibraryGroup(clean)
        if (newId != null && newId > 0L) onCreated(newId)
    }
}

fun DetailViewModel.assignMediaToGroup(mediaId: Long, groupId: Long?) {
    if (mediaId <= 0L) return
    viewModelScope.launch {
        repository.assignMediaToLibraryGroup(mediaId, groupId)
    }
}

fun DetailViewModel.setMediaGroups(mediaId: Long, groupIds: Set<Long>) {
    if (mediaId <= 0L) return
    viewModelScope.launch {
        repository.setLibraryGroupsForMedia(mediaId, groupIds)
    }
}

fun DetailViewModel.isPreviewActive(): Boolean =
    _previewStack.value.isNotEmpty() || _previewItem.value != null || EphemeralPreviewHolder.previewItem != null

internal fun DetailViewModel.preArmPreviewLoadingIfUncached(
    anilistId: Long?,
    tmdbId: Long?,
    mediaType: MediaType,
    igdbId: Long? = null,
    steamAppId: Long? = null,
    openLibraryId: String? = null
) {
    if (!quickHasAuxCacheForPreview(anilistId, tmdbId, mediaType, igdbId, steamAppId, openLibraryId)) {
        transitionLoadingJob?.cancel()
        transitionGraceJob?.cancel()
        activeTransitionGen += 1L
        transitionAuxReady = false
        transitionSeriesReady = !isSeriesMediaType(mediaType)
        transitionEnrichReady = mediaType !in listOf(MediaType.SHOW, MediaType.MOVIE, MediaType.ANIME)
        _isTransitionLoading.value = true
        launchTransitionSafetyTimeout(activeTransitionGen)
    }
}

fun DetailViewModel.openPreview(rec: RecommendationItem) {
    preArmPreviewLoadingIfUncached(
        rec.anilistId,
        rec.tmdbId,
        rec.mediaType,
        igdbId = rec.igdbId,
        openLibraryId = rec.openLibraryId
    )
    viewModelScope.launch(Dispatchers.IO) {
        val existing = repository.findExistingMedia(
            anilistId = rec.anilistId,
            malId = rec.malId,
            tmdbId = rec.tmdbId,
            igdbId = rec.igdbId,
            openLibraryId = rec.openLibraryId,
            title = rec.title,
            mediaType = rec.mediaType
        )
        val entityToOpen = existing ?: MediaItemEntity(
            id = -1L,
            title = rec.title,
            coverUrl = rec.coverUrl,
            bannerUrl = rec.bannerUrl,
            mediaType = rec.mediaType,
            releaseYear = rec.releaseYear,
            synopsis = rec.synopsis,
            communityScore = rec.rating,
            tmdbId = rec.tmdbId,
            anilistId = rec.anilistId,
            malId = rec.malId,
            igdbId = rec.igdbId,
            openLibraryId = rec.openLibraryId,
            bookAuthor = rec.bookAuthor,
            status = TrackingStatus.PLAN_TO_TRACK
        )
        withContext(Dispatchers.Main.immediate) {
            openPreviewInternal(entityToOpen)
        }
    }
}

fun DetailViewModel.openPreview(previewEntity: MediaItemEntity) {
    val hasDirectIdCache = previewEntity.id > 0L && DetailAuxMemoryCache.getCacheKey(previewEntity)?.let { DetailAuxMemoryCache.cache.containsKey(it) } == true
    if (!hasDirectIdCache) {
        preArmPreviewLoadingIfUncached(
            anilistId = previewEntity.anilistId,
            tmdbId = previewEntity.tmdbId,
            mediaType = previewEntity.mediaType,
            igdbId = previewEntity.igdbId,
            steamAppId = previewEntity.steamAppId,
            openLibraryId = previewEntity.openLibraryId
        )
    }
    viewModelScope.launch(Dispatchers.IO) {
        val target = if (previewEntity.id <= 0L) {
            repository.findExistingMedia(
                anilistId = previewEntity.anilistId,
                malId = previewEntity.malId,
                tmdbId = previewEntity.tmdbId,
                vndbId = previewEntity.vndbId,
                igdbId = previewEntity.igdbId,
                steamAppId = previewEntity.steamAppId,
                openLibraryId = previewEntity.openLibraryId,
                hardcoverId = previewEntity.hardcoverId,
                isbn = previewEntity.isbn,
                title = previewEntity.title,
                mediaType = previewEntity.mediaType
            ) ?: previewEntity
        } else {
            previewEntity
        }
        withContext(Dispatchers.Main.immediate) {
            openPreviewInternal(target)
        }
    }
}
