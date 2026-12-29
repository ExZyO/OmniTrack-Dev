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

class DetailViewModel(
    internal val repository: MediaRepository,
    internal val mediaId: Long,
    internal val enrichmentRepository: EnrichmentRepository = EnrichmentRepository(),
    internal val preferenceManager: PreferenceManager? = null,
    internal val trackerSyncEngine: TrackerSyncEngine? = null,
    internal val trackerTokenManager: TrackerTokenManager? = null
) : ViewModel() {
    internal val visualNovelEnrichmentSource = VisualNovelEnrichmentSource()
    internal val gameEnrichmentSource = GameEnrichmentSource()
    internal val bookEnrichmentSource = BookEnrichmentSource()
    internal val comicEnrichmentSource = ComicEnrichmentSource()
    internal val _mediaId = MutableStateFlow(mediaId)
    internal val _previewStack = MutableStateFlow<List<MediaItemEntity>>(emptyList())
    internal val _previewItem = MutableStateFlow<MediaItemEntity?>(null)
    internal val _recommendations = MutableStateFlow<List<RecommendationItem>>(emptyList())
    internal val _reviews = MutableStateFlow<List<CommunityReview>>(emptyList())
    internal val _discussionComments = MutableStateFlow<List<DiscussionComment>>(emptyList())
    internal val _isCommentsLoading = MutableStateFlow(false)
    internal val _englishTitle = MutableStateFlow<String?>(null)
    internal val _romajiTitle = MutableStateFlow<String?>(null)
    internal val _anilistAuthToken = MutableStateFlow<String?>(null)
    internal val _currentUsername = MutableStateFlow<String?>(null)
    internal val dantotsuCommentsRepository = DantotsuCommentsRepository()
    internal val _cast = MutableStateFlow<List<CastMember>>(emptyList())
    internal val _trailers = MutableStateFlow<List<MediaTrailer>>(emptyList())
    internal val _companies = MutableStateFlow<List<NetworkProductionCompany>>(emptyList())
    internal val _realSeasons = MutableStateFlow<List<MediaSeason>>(emptyList())
    internal val _realEpisodes = MutableStateFlow<List<MediaEpisode>>(emptyList())
    internal val _selectedSeasonNumber = MutableStateFlow(1)

    @Volatile
    internal var hasUserManuallySelectedSeason: Boolean = false

    @Volatile
    internal var autoSeasonAppliedForMediaId: Long? = null
    internal val _episodesBySeason = MutableStateFlow<Map<Int, List<MediaEpisode>>>(emptyMap())
    internal val _collectionName = MutableStateFlow<String?>(null)
    internal val _collectionItems = MutableStateFlow<List<RecommendationItem>>(emptyList())
    internal val _previousItem = MutableStateFlow<MediaItemEntity?>(null)
    internal val _nextItem = MutableStateFlow<MediaItemEntity?>(null)
    internal val _nextAiringEpisode = MutableStateFlow<NextAiringEpisode?>(null)
    internal val _animeCharacters = MutableStateFlow<List<AnimeCharacterItem>>(emptyList())
    internal val _animeStaff = MutableStateFlow<List<AnimeStaffItem>>(emptyList())
    internal val _synonyms = MutableStateFlow<List<String>>(emptyList())
    internal val _tags = MutableStateFlow<List<AnimeTagItem>>(emptyList())
    internal val _popularity = MutableStateFlow<Int?>(null)
    internal val _favourites = MutableStateFlow<Int?>(null)
    internal val _durationMinutes = MutableStateFlow<Int?>(null)
    internal val _preferredTitleLanguage = MutableStateFlow(
        com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    )

    internal val _animeRelations = MutableStateFlow<List<AnimeRelationItem>>(emptyList())
    internal val _animeAiring = MutableStateFlow<AnimeAiringSchedule?>(null)
    internal val _sectionOrderByMedia = MutableStateFlow<Map<MediaType, List<DetailSectionItem>>>(emptyMap())
    internal val _stableSiblingIds = MutableStateFlow<List<Long>>(emptyList())
    internal val enrichedKeys = mutableSetOf<String>()
    internal val _activeDiscussionAniListId = MutableStateFlow<Long?>(null)
    internal val _activeDiscussionTag = MutableStateFlow<Int?>(null)
    internal val _activeDiscussionSort = MutableStateFlow("newest")
    internal val _seasonAniListIds = MutableStateFlow<Map<Int, Long>>(emptyMap())
    internal val _seasonMalIds = MutableStateFlow<Map<Int, Long>>(emptyMap())
    internal val _siblingSeasonWatched = MutableStateFlow<Set<Pair<Int, Int>>>(emptySet())
    internal val _siblingSeasonEntities = MutableStateFlow<Map<Int, MediaItemEntity>>(emptyMap())
    internal val hydratedLinkedSeasonKeys = Collections.synchronizedSet(mutableSetOf<String>())
    internal val seasonMergeMutex = Mutex()
    internal val seasonMergeSearchRepo by lazy { com.omnitrack.app.data.search.OmniSearchRepository() }
    internal val _format = MutableStateFlow<String?>(null)
    internal val _season = MutableStateFlow<String?>(null)
    internal val _seasonYear = MutableStateFlow<Int?>(null)
    internal val _source = MutableStateFlow<String?>(null)
    internal val _countryOfOrigin = MutableStateFlow<String?>(null)
    internal val _startDate = MutableStateFlow<String?>(null)
    internal val _endDate = MutableStateFlow<String?>(null)
    internal val _externalLinks = MutableStateFlow<List<ExternalLinkItem>>(emptyList())
    internal val _heroClearLogoUrl = MutableStateFlow<String?>(null)
    internal val _isFillerSkipEnabled = MutableStateFlow(false)
    internal val _isMangaSeasonGrouped = MutableStateFlow(false)
    internal val _novelDetailMeta = MutableStateFlow(NovelDetailMeta())
    internal val _vnDetailMeta = MutableStateFlow(VnDetailMeta())
    internal val _gameDetailMeta = MutableStateFlow(GameDetailMeta())
    internal val _bookDetailMeta = MutableStateFlow(BookDetailMeta())
    internal val _pendingTrackerCoverUrl = MutableStateFlow<String?>(null)
    internal var promptCoverOnNextBookEnrich: Boolean = false
    internal val _comicDetailMeta = MutableStateFlow(ComicDetailMeta())
    internal val _fillerInfoMap = MutableStateFlow<Map<Long, Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>>>(emptyMap())
    internal val allSeasonCommentsCache = java.util.concurrent.ConcurrentHashMap<Long, List<DiscussionComment>>()
    internal var rootAniListId: Long? = null
    internal var discussionFetchJob: kotlinx.coroutines.Job? = null
    internal var enrichmentFetchJob: kotlinx.coroutines.Job? = null
    internal var activeSeriesFetchKey: String? = null
    internal val latestRoomItemCache = java.util.concurrent.ConcurrentHashMap<Long, MediaItemEntity>()
    internal val latestEpisodeProgressCache = java.util.concurrent.ConcurrentHashMap<Long, List<EpisodeProgressEntity>>()
    internal val latestVnRoutesCache = java.util.concurrent.ConcurrentHashMap<Long, List<VnRouteEntity>>()
    internal val vnAutoSeededMediaIds = Collections.synchronizedSet(mutableSetOf<Long>())
    internal val latestGameEntriesCache = java.util.concurrent.ConcurrentHashMap<Long, List<GameEntryEntity>>()
    internal val gameAutoSeededMediaIds = Collections.synchronizedSet(mutableSetOf<Long>())
    internal val latestBookEntriesCache = java.util.concurrent.ConcurrentHashMap<Long, List<BookEntryEntity>>()
    internal val latestBookQuotesCache = java.util.concurrent.ConcurrentHashMap<Long, List<BookQuoteEntity>>()
    internal val bookAutoSeededMediaIds = Collections.synchronizedSet(mutableSetOf<Long>())
    internal val latestComicIssuesCache = java.util.concurrent.ConcurrentHashMap<Long, List<ComicIssueEntity>>()
    internal val comicAutoSeededMediaIds = Collections.synchronizedSet(mutableSetOf<Long>())
    internal val latestFanficChaptersCache = java.util.concurrent.ConcurrentHashMap<Long, List<FanficChapterEntity>>()
    internal val _fanficAuxState = MutableStateFlow(FanficDetailAuxState())
    internal val previewMetaCache = java.util.concurrent.ConcurrentHashMap<String, Map<Pair<Int, Int>, EpisodeProgressEntity>>()
    internal val _previewEpisodeMeta = MutableStateFlow<Map<Pair<Int, Int>, EpisodeProgressEntity>>(emptyMap())
    internal val _ranobeBookDetails = MutableStateFlow<Map<Long, EnrichmentRepository.RanobeDbBookDetail>>(emptyMap())
    internal val _watchProviders = MutableStateFlow<WatchProviderBundle?>(null)
    internal val _isLoadingWatchProviders = MutableStateFlow(false)
    internal val _awards = MutableStateFlow<List<AwardHonorItem>>(emptyList())
    internal val _awardWinnersSheetState = MutableStateFlow<AwardWinnersSheetState?>(null)
    internal var watchAwardsJob: Job? = null
    internal var awardWinnersJob: Job? = null
    internal var lastWatchAwardsKey: String? = null
    internal val _isTransitionLoading = MutableStateFlow(false)
    internal val _isLoadingAuthorProfile = MutableStateFlow(false)
    internal var authorResolveJob: kotlinx.coroutines.Job? = null
    internal val _revealGeneration = MutableStateFlow(0)
    internal val _revealHoldMs = MutableStateFlow(0L)
    internal var transitionLoadingJob: kotlinx.coroutines.Job? = null
    internal var transitionGraceJob: kotlinx.coroutines.Job? = null

    @Volatile internal var activeTransitionGen: Long = 0L
    @Volatile internal var initialPreArmGen: Long = 0L
    @Volatile internal var skipTransitionArmForId: Long = -1L
    @Volatile internal var lastLoadedLibraryId: Long = -1L
    @Volatile internal var transitionAuxReady: Boolean = false
    @Volatile internal var transitionSeriesReady: Boolean = false
    @Volatile internal var transitionEnrichReady: Boolean = false
    internal val discussionCache = java.util.concurrent.ConcurrentHashMap<String, List<DiscussionComment>>()
    internal val scrollOffsetStack = mutableListOf<Pair<Int, Int>>()

    init { initDetailViewModel() }

    internal data class ActiveRoomSnapshot(
        val currentId: Long,
        val isPreview: Boolean,
        val item: MediaItemEntity?,
        val progressList: List<EpisodeProgressEntity>,
        val vnRoutes: List<VnRouteEntity> = emptyList(),
        val gameEntries: List<GameEntryEntity> = emptyList(),
        val bookEntries: List<BookEntryEntity> = emptyList(),
        val bookQuotes: List<BookQuoteEntity> = emptyList(),
        val comicIssues: List<ComicIssueEntity> = emptyList(),
        val fanficChapters: List<FanficChapterEntity> = emptyList()
    )

    internal val auxFlow: Flow<PreviewAndAux> = combine(
        listOf(
            _previewItem,
            _recommendations,
            _reviews,
            _cast,
            _trailers,
            _realSeasons,
            _realEpisodes,
            _selectedSeasonNumber,
            _episodesBySeason,
            _companies,
            _collectionName,
            _collectionItems,
            _previousItem,
            _nextItem,
            _nextAiringEpisode,
            _animeCharacters,
            _animeStaff,
            _animeRelations,
            _animeAiring,
            _sectionOrderByMedia,
            _discussionComments,
            _englishTitle,
            _romajiTitle,
            _anilistAuthToken,
            _currentUsername,
            _synonyms,
            _tags,
            _popularity,
            _favourites,
            _durationMinutes,
            _preferredTitleLanguage,
            _format,
            _season,
            _seasonYear,
            _source,
            _countryOfOrigin,
            _startDate,
            _endDate,
            _externalLinks,
            _heroClearLogoUrl,
            _isFillerSkipEnabled,
            _isMangaSeasonGrouped,
            _novelDetailMeta,
            _vnDetailMeta,
            _gameDetailMeta,
            _bookDetailMeta,
            _comicDetailMeta,
            _siblingSeasonWatched
        )
    ) { args: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        PreviewAndAux(
            previewItem = args[0] as? MediaItemEntity,
            recommendations = (args[1] as List<RecommendationItem>).toList(),
            reviews = (args[2] as List<CommunityReview>).toList(),
            cast = (args[3] as List<CastMember>).toList(),
            trailers = (args[4] as List<MediaTrailer>).toList(),
            realSeasons = (args[5] as List<MediaSeason>).toList(),
            realEpisodes = (args[6] as List<MediaEpisode>).toList(),
            selectedSeasonNumber = args[7] as Int,
            episodesBySeason = (args[8] as Map<Int, List<MediaEpisode>>).mapValues { it.value.toList() },
            companies = (args[9] as List<NetworkProductionCompany>).toList(),
            collectionName = args[10] as? String,
            collectionItems = (args[11] as List<RecommendationItem>).toList(),
            previousItem = args[12] as? MediaItemEntity,
            nextItem = args[13] as? MediaItemEntity,
            nextAiringEpisode = args[14] as? NextAiringEpisode,
            animeCharacters = (args[15] as List<AnimeCharacterItem>).toList(),
            animeStaff = (args[16] as List<AnimeStaffItem>).toList(),
            animeRelations = (args[17] as List<AnimeRelationItem>).toList(),
            animeAiring = args[18] as? AnimeAiringSchedule,
            sectionOrderByMedia = (args[19] as? Map<MediaType, List<DetailSectionItem>>).orEmpty().mapValues { it.value.toList() },
            discussionComments = (args[20] as List<DiscussionComment>).toList(),
            englishTitle = args[21] as? String,
            romajiTitle = args[22] as? String,
            anilistAuthToken = args[23] as? String,
            currentUsername = args[24] as? String,
            synonyms = (args[25] as List<String>).toList(),
            tags = (args[26] as List<AnimeTagItem>).toList(),
            popularity = args[27] as? Int,
            favourites = args[28] as? Int,
            durationMinutes = args[29] as? Int,
            format = args[31] as? String,
            season = args[32] as? String,
            seasonYear = args[33] as? Int,
            source = args[34] as? String,
            countryOfOrigin = args[35] as? String,
            startDate = args[36] as? String,
            endDate = args[37] as? String,
            externalLinks = (args[38] as? List<ExternalLinkItem>).orEmpty().toList(),
            heroClearLogoUrl = args[39] as? String,
            isFillerSkipEnabled = (args[40] as? Boolean) ?: false,
            isMangaSeasonGrouped = (args[41] as? Boolean) ?: false,
            novelDetailMeta = (args[42] as? NovelDetailMeta) ?: NovelDetailMeta(),
            vnDetailMeta = (args[43] as? VnDetailMeta) ?: VnDetailMeta(),
            gameDetailMeta = (args[44] as? GameDetailMeta) ?: GameDetailMeta(),
            bookDetailMeta = (args[45] as? BookDetailMeta) ?: BookDetailMeta(),
            comicDetailMeta = (args[46] as? ComicDetailMeta) ?: ComicDetailMeta(),
            siblingSeasonWatched = (args[47] as? Set<Pair<Int, Int>>).orEmpty().toSet()
        )
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal val activeRoomDataFlow: Flow<ActiveRoomSnapshot> = combine(_mediaId, _previewItem) { id, preview ->
        if (preview != null) (preview.id to true) else (id to false)
    }.distinctUntilChanged().flatMapLatest { (currentId, isPreview) ->
        if (isPreview) {
            if (currentId > 0L) {
                combine(
                    repository.getEpisodeProgress(currentId)
                        .onStart { emit(latestEpisodeProgressCache[currentId] ?: emptyList()) }
                        .distinctUntilChanged(),
                    repository.getVnRoutes(currentId)
                        .onStart { emit(latestVnRoutesCache[currentId] ?: emptyList()) }
                        .distinctUntilChanged(),
                    repository.getGameEntries(currentId)
                        .onStart { emit(latestGameEntriesCache[currentId] ?: emptyList()) }
                        .distinctUntilChanged(),
                    repository.getBookEntries(currentId)
                        .onStart { emit(latestBookEntriesCache[currentId] ?: emptyList()) }
                        .distinctUntilChanged(),
                    combine(
                        repository.getBookQuotes(currentId)
                            .onStart { emit(latestBookQuotesCache[currentId] ?: emptyList()) }
                            .distinctUntilChanged(),
                        repository.getComicIssues(currentId)
                            .onStart { emit(latestComicIssuesCache[currentId] ?: emptyList()) }
                            .distinctUntilChanged(),
                        repository.getFanficChapters(currentId)
                            .onStart { emit(latestFanficChaptersCache[currentId] ?: emptyList()) }
                            .distinctUntilChanged()
                    ) { q, c, f -> Triple(q, c, f) }
                ) { progressList, vnRoutes, gameEntries, bookEntries, (bookQuotes, comicIssues, fanficChapters) ->
                    latestEpisodeProgressCache[currentId] = progressList
                    latestVnRoutesCache[currentId] = vnRoutes
                    latestGameEntriesCache[currentId] = gameEntries
                    latestBookEntriesCache[currentId] = bookEntries
                    latestBookQuotesCache[currentId] = bookQuotes
                    latestComicIssuesCache[currentId] = comicIssues
                    latestFanficChaptersCache[currentId] = fanficChapters
                    ActiveRoomSnapshot(
                        currentId = currentId,
                        isPreview = true,
                        item = null,
                        progressList = progressList,
                        vnRoutes = vnRoutes,
                        gameEntries = gameEntries,
                        bookEntries = bookEntries,
                        bookQuotes = bookQuotes,
                        comicIssues = comicIssues,
                        fanficChapters = fanficChapters
                    )
                }
            } else {
                flowOf(
                    ActiveRoomSnapshot(
                        currentId = currentId,
                        isPreview = true,
                        item = null,
                        progressList = emptyList(),
                        vnRoutes = emptyList(),
                        gameEntries = emptyList(),
                        bookEntries = emptyList(),
                        bookQuotes = emptyList()
                    )
                )
            }
        } else {
            repository.getMediaById(currentId)
                .onStart {
                    val cached = latestRoomItemCache[currentId]
                        ?: DetailViewModel.recentRoomItems.get(currentId)
                        ?: DetailViewModel.liveSummariesById[currentId]?.toSeedMediaItemEntity()
                    if (cached != null) emit(cached)
                }
                .distinctUntilChanged()
                .flatMapLatest { currentItem ->
                    if (currentItem != null) {
                        onLibraryItemReady(currentItem)
                        updateSiblings(currentItem.id)
                        combine(
                            repository.getEpisodeProgress(currentItem.id)
                                .onStart {
                                    emit(latestEpisodeProgressCache[currentItem.id] ?: emptyList())
                                }
                                .distinctUntilChanged(),
                            repository.getVnRoutes(currentItem.id)
                                .onStart {
                                    emit(latestVnRoutesCache[currentItem.id] ?: emptyList())
                                }
                                .distinctUntilChanged(),
                            repository.getGameEntries(currentItem.id)
                                .onStart {
                                    emit(latestGameEntriesCache[currentItem.id] ?: emptyList())
                                }
                                .distinctUntilChanged(),
                            repository.getBookEntries(currentItem.id)
                                .onStart {
                                    emit(latestBookEntriesCache[currentItem.id] ?: emptyList())
                                }
                                .distinctUntilChanged(),
                            combine(
                                repository.getBookQuotes(currentItem.id)
                                    .onStart {
                                        emit(latestBookQuotesCache[currentItem.id] ?: emptyList())
                                    }
                                    .distinctUntilChanged(),
                                repository.getComicIssues(currentItem.id)
                                    .onStart {
                                        emit(latestComicIssuesCache[currentItem.id] ?: emptyList())
                                    }
                                    .distinctUntilChanged(),
                                repository.getFanficChapters(currentItem.id)
                                    .onStart {
                                        emit(latestFanficChaptersCache[currentItem.id] ?: emptyList())
                                    }
                                    .distinctUntilChanged()
                            ) { q, c, f -> Triple(q, c, f) }
                        ) { progressList, vnRoutes, gameEntries, bookEntries, (bookQuotes, comicIssues, fanficChapters) ->
                            if (currentItem.id > 0L) {
                                latestEpisodeProgressCache[currentItem.id] = progressList
                                latestVnRoutesCache[currentItem.id] = vnRoutes
                                latestGameEntriesCache[currentItem.id] = gameEntries
                                latestBookEntriesCache[currentItem.id] = bookEntries
                                latestBookQuotesCache[currentItem.id] = bookQuotes
                                latestComicIssuesCache[currentItem.id] = comicIssues
                                latestFanficChaptersCache[currentItem.id] = fanficChapters
                                if (!hasUserManuallySelectedSeason &&
                                    autoSeasonAppliedForMediaId != currentItem.id &&
                                    progressList.isNotEmpty() &&
                                    _realSeasons.value.isNotEmpty() &&
                                    (currentItem.mediaType == MediaType.SHOW || currentItem.mediaType == MediaType.ANIME)
                                ) {
                                    autoSeasonAppliedForMediaId = currentItem.id
                                    val watchedSet = progressList.filter { it.isWatched }
                                        .map { it.seasonNumber to it.episodeNumber }
                                        .toSet() + _siblingSeasonWatched.value
                                    val target = resolveResumeSeasonNumber(
                                        seasons = _realSeasons.value,
                                        episodesBySeason = _episodesBySeason.value,
                                        watchedEpisodes = watchedSet,
                                        currentProgress = currentItem.currentProgress.toInt(),
                                        preferredLinkedSeason = currentItem.linkedSeasonNumber
                                    )
                                    if (target != _selectedSeasonNumber.value) {
                                        viewModelScope.launch(Dispatchers.Main.immediate) {
                                            if (!hasUserManuallySelectedSeason && _mediaId.value == currentItem.id) {
                                                selectSeason(target, isUserAction = false)
                                            }
                                        }
                                    }
                                }
                            }
                            ActiveRoomSnapshot(
                                currentId = currentItem.id,
                                isPreview = false,
                                item = currentItem,
                                progressList = progressList,
                                vnRoutes = vnRoutes,
                                gameEntries = gameEntries,
                                bookEntries = bookEntries,
                                bookQuotes = bookQuotes,
                                comicIssues = comicIssues,
                                fanficChapters = fanficChapters
                            )
                        }
                    } else {
                        flowOf(
                            ActiveRoomSnapshot(
                                currentId = currentId,
                                isPreview = false,
                                item = null,
                                progressList = emptyList(),
                                vnRoutes = emptyList(),
                                gameEntries = emptyList(),
                                bookEntries = emptyList(),
                                bookQuotes = emptyList()
                            )
                        )
                    }
                }
        }
    }

    internal val siblingEpubCache = java.util.concurrent.ConcurrentHashMap<Long, List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>>()
    internal val attemptedLocalEpubHealKeys = Collections.synchronizedSet(mutableSetOf<String>())
    internal val _sharedFallbackLocalEpub = MutableStateFlow<Map<Long, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>>(emptyMap())
    internal val loadedAuxKeys = Collections.synchronizedSet(mutableSetOf<String>())

    // Stored StateFlows (Neon review round 2): builders live in split files, fields stay
    // on the ViewModel so identity/live state are preserved. Declared after
    // activeRoomDataFlow/auxFlow/init, matching original init order.
    val isCommentsLoading: StateFlow<Boolean> = _isCommentsLoading.asStateFlow()
    val siblingSeasonEntities: StateFlow<Map<Int, MediaItemEntity>> = _siblingSeasonEntities.asStateFlow()
    val pendingTrackerCoverUrl: StateFlow<String?> = _pendingTrackerCoverUrl.asStateFlow()
    val fanficAuxState: StateFlow<FanficDetailAuxState> = _fanficAuxState.asStateFlow()
    val previewEpisodeMeta: StateFlow<Map<Pair<Int, Int>, EpisodeProgressEntity>> = _previewEpisodeMeta.asStateFlow()
    val ranobeBookDetails: StateFlow<Map<Long, EnrichmentRepository.RanobeDbBookDetail>> = _ranobeBookDetails.asStateFlow()
    val watchProviders: StateFlow<WatchProviderBundle?> = _watchProviders.asStateFlow()
    val isLoadingWatchProviders: StateFlow<Boolean> = _isLoadingWatchProviders.asStateFlow()
    val awards: StateFlow<List<AwardHonorItem>> = _awards.asStateFlow()
    val awardWinnersSheetState: StateFlow<AwardWinnersSheetState?> = _awardWinnersSheetState.asStateFlow()
    val isTransitionLoading: StateFlow<Boolean> = _isTransitionLoading.asStateFlow()
    val isLoadingAuthorProfile: StateFlow<Boolean> = _isLoadingAuthorProfile.asStateFlow()
    val revealGeneration: StateFlow<Int> = _revealGeneration.asStateFlow()
    val revealHoldMs: StateFlow<Long> = _revealHoldMs.asStateFlow()
    val uiState: StateFlow<DetailUiState> = buildUiStateFlow()
    val seasonMetaMap: StateFlow<Map<Int, SeasonMetaEntity>> = buildSeasonMetaMapFlow()
    val localEpubFiles: StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> = buildLocalEpubFilesFlow()
    val previousLocalEpubFiles: StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> = buildPreviousLocalEpubFilesFlow()
    val nextLocalEpubFiles: StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> = buildNextLocalEpubFilesFlow()
    val crossMediumEditions: StateFlow<List<MediaItemEntity>> = buildCrossMediumEditionsFlow()
    val allLibraryMedia: StateFlow<List<MediaItemEntity>> = buildAllLibraryMediaFlow()
    val allCategories: StateFlow<List<CategoryEntity>> = buildAllCategoriesFlow()
    val allLibraryGroups: StateFlow<List<LibraryGroupEntity>> = buildAllLibraryGroupsFlow()
    val allLibraryGroupMemberships: StateFlow<List<LibraryGroupItemEntity>> = buildAllLibraryGroupMembershipsFlow()

    sealed class ResolvedAuthorProfile {
        data class BookAuthor(val profile: BookAuthorProfile) : ResolvedAuthorProfile()
        data class AnimeStaff(val staff: AnimeStaffItem) : ResolvedAuthorProfile()
        data class ComicCreator(val name: String, val role: String, val imageUrl: String?) : ResolvedAuthorProfile()
    }

    override fun onCleared() {
        super.onCleared()
        EphemeralPreviewHolder.previewItem = null
        _previewStack.value = emptyList()
    }

    internal var recommendationFetchJob: kotlinx.coroutines.Job? = null
    internal var seriesFetchJob: kotlinx.coroutines.Job? = null

    // loadTmdbAux moved to DetailViewModelSplitAux*.kt (explicit scope param)

    // loadAniListAndRemainingAux moved to DetailViewModelSplitAux*.kt (explicit scope param)

    internal var seasonEpisodesJob: kotlinx.coroutines.Job? = null

    internal fun MediaItemEntity.excludedArtSet(): Set<String> =
        excludedArtSources
            ?.split(",")
            ?.map { canonicalArtExclusionKey(it) }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()

    internal var debouncedSyncJob: Job? = null
    internal val autoSyncTimestamps = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    @Volatile
    internal var lastGlobalMoonAutoSyncMs: Long = 0L
    internal val _isPullRefreshingDetails = MutableStateFlow(false)
    val isPullRefreshingDetails: StateFlow<Boolean> = _isPullRefreshingDetails.asStateFlow()

    companion object {
        internal val recentRoomItems = android.util.LruCache<Long, MediaItemEntity>(48)
        internal val liveSummariesById = java.util.concurrent.ConcurrentHashMap<Long, MediaCardSummary>()

        internal fun cacheLiveSummaries(summaries: List<MediaCardSummary>) {
            for (summary in summaries) {
                liveSummariesById[summary.id] = summary
            }
        }


        fun factory(
            repository: MediaRepository,
            mediaId: Long,
            enrichmentRepository: EnrichmentRepository = EnrichmentRepository(),
            preferenceManager: PreferenceManager? = null,
            trackerSyncEngine: TrackerSyncEngine? = null,
            trackerTokenManager: TrackerTokenManager? = null
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DetailViewModel(repository, mediaId, enrichmentRepository, preferenceManager, trackerSyncEngine, trackerTokenManager) as T
                }
            }
        }
    }

}

// Moved out of DetailViewModel.Companion (Neon review round 2) so split files resolve it.
internal fun MediaCardSummary.toSeedMediaItemEntity(): MediaItemEntity = MediaItemEntity(
    id = id,
    title = title,
    nativeTitle = nativeTitle,
    coverUrl = coverUrl,
    bannerUrl = bannerUrl,
    mediaType = mediaType,
    status = status,
    currentProgress = currentProgress,
    totalProgress = totalProgress,
    userRating = userRating,
    platform = platform,
    anilistId = anilistId,
    malId = malId,
    traktId = traktId,
    simklId = simklId,
    tmdbId = tmdbId,
    imdbId = imdbId,
    vndbId = vndbId,
    comickId = comickId,
    hardcoverId = hardcoverId,
    bangumiId = bangumiId,
    igdbId = igdbId,
    steamAppId = steamAppId,
    originCountry = originCountry,
    customCoverPath = customCoverPath,
    customBannerPath = customBannerPath,
    artworkRole = artworkRole,
    clearartUrl = clearartUrl,
    communityScore = communityScore,
    imdbScore = imdbScore,
    rtScore = rtScore,
    metacriticScore = metacriticScore,
    traktScore = traktScore,
    audienceScore = audienceScore,
    studioOrNetwork = studioOrNetwork,
    runtimeMinutes = runtimeMinutes,
    isFavorite = isFavorite,
    playtimeHours = playtimeHours,
    platforms = platforms,
    gameCompletionTier = gameCompletionTier,
    openLibraryId = openLibraryId,
    bookAuthor = bookAuthor,
    bookFormat = bookFormat,
    bookTrackingMode = bookTrackingMode,
    bookAudioMinutes = bookAudioMinutes,
    bookTotalAudioMinutes = bookTotalAudioMinutes,
    comicVineId = comicVineId,
    metronId = metronId,
    comicPublisher = comicPublisher,
    comicFormat = comicFormat,
    comicTrackingMode = comicTrackingMode,
    isCustomEntry = isCustomEntry,
    bannerFocalX = bannerFocalX,
    bannerFocalY = bannerFocalY,
    bannerZoom = bannerZoom,
    lastUpdated = lastUpdated
)
