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
import com.omnitrack.app.data.fanfic.FanficFetchResult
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
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.FanficSourceLink
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.data.model.canonicalizeFanficUrl
import com.omnitrack.app.data.model.decodeFanficMeta
import com.omnitrack.app.data.model.encodeFanficMeta
import com.omnitrack.app.data.model.GameCompletionTier
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.GameEntryType
import com.omnitrack.app.data.model.VnCharacterProfile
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
import com.omnitrack.app.data.sync.RemoteTrackerEntrySnapshot
import com.omnitrack.app.data.sync.TrackerMetadataCodec
import com.omnitrack.app.data.sync.TrackerSyncEngine
import com.omnitrack.app.data.sync.TrackerSyncOutcome
import com.omnitrack.app.data.sync.TrackerTokenManager
import kotlinx.coroutines.Job
import com.omnitrack.app.ui.components.Episode
import com.omnitrack.app.ui.components.Season
import com.omnitrack.app.util.AirDateUtils
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
import okhttp3.OkHttpClient
import okhttp3.Request

import com.omnitrack.app.data.model.ExternalLinkItem

data class AwardWinnersSheetState(
    val awardTitle: String,
    val awardQid: String?,
    val winners: List<AwardWinnerEntry> = emptyList(),
    val isLoading: Boolean = true
)

data class NovelDetailMeta(
    val resolvedMode: Boolean? = null,
    val anilistScore: Float? = null,
    val malScore: Float? = null,
    val kitsuScore: Float? = null,
    val mangaUpdatesScore: Float? = null,
    val bangumiScore: Float? = null
)

data class DetailUiState(
    val item: MediaItemEntity? = null,
    val previousItem: MediaItemEntity? = null,
    val nextItem: MediaItemEntity? = null,
    val seasons: List<Season> = emptyList(),
    val realSeasons: List<MediaSeason> = emptyList(),
    val realEpisodes: List<MediaEpisode> = emptyList(),
    val selectedSeasonNumber: Int = 1,
    val episodesBySeason: Map<Int, List<MediaEpisode>> = emptyMap(),
    val watchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    val recommendations: List<RecommendationItem> = emptyList(),
    val reviews: List<CommunityReview> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val trailers: List<MediaTrailer> = emptyList(),
    val companies: List<NetworkProductionCompany> = emptyList(),
    val collectionName: String? = null,
    val collectionItems: List<RecommendationItem> = emptyList(),
    val isPreviewMode: Boolean = false,
    val isLoading: Boolean = true,
    val hasPreviousEntry: Boolean = false,
    val hasNextEntry: Boolean = false,
    val nextAiringEpisode: NextAiringEpisode? = null,
    val animeCharacters: List<AnimeCharacterItem> = emptyList(),
    val animeStaff: List<AnimeStaffItem> = emptyList(),
    val animeRelations: List<AnimeRelationItem> = emptyList(),
    val animeAiring: AnimeAiringSchedule? = null,
    val sectionOrder: List<DetailSectionItem> = DetailsPageLayoutDefaults.defaultSections,
    val discussionComments: List<DiscussionComment> = emptyList(),
    val englishTitle: String? = null,
    val romajiTitle: String? = null,
    val anilistAuthToken: String? = null,
    val currentUsername: String? = null,
    val synonyms: List<String> = emptyList(),
    val tags: List<AnimeTagItem> = emptyList(),
    val popularity: Int? = null,
    val favourites: Int? = null,
    val durationMinutes: Int? = null,
    val preferredTitleLanguage: PreferredTitleLanguage = PreferredTitleLanguage.ROMAJI,
    val format: String? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val source: String? = null,
    val countryOfOrigin: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val externalLinks: List<ExternalLinkItem> = emptyList(),
    val heroClearLogoUrl: String? = null,
    val isFillerSkipEnabled: Boolean = false,
    val hasFillers: Boolean = false,
    val isMangaSeasonGrouped: Boolean = false,
    val isLightNovelMode: Boolean = false,
    val novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    val vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    val vnRoutes: List<VnRouteEntity> = emptyList(),
    val gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    val gameEntries: List<GameEntryEntity> = emptyList(),
    val bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    val bookEntries: List<BookEntryEntity> = emptyList(),
    val bookQuotes: List<BookQuoteEntity> = emptyList(),
    val comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    val comicIssues: List<ComicIssueEntity> = emptyList(),
    val fanficChapters: List<FanficChapterEntity> = emptyList(),
    val episodeMetaMap: Map<Pair<Int, Int>, EpisodeProgressEntity> = emptyMap()
)

data class FanficDetailAuxState(
    val isCheckingUpdates: Boolean = false,
    val updateMessage: String? = null,
    val webViewPrompt: Pair<FanficSite, String>? = null,
    val previewChapters: List<FanficChapterEntity> = emptyList()
)

private data class PreviewAndAux(
    val previewItem: MediaItemEntity?,
    val recommendations: List<RecommendationItem>,
    val reviews: List<CommunityReview>,
    val cast: List<CastMember>,
    val trailers: List<MediaTrailer>,
    val realSeasons: List<MediaSeason>,
    val realEpisodes: List<MediaEpisode>,
    val selectedSeasonNumber: Int,
    val episodesBySeason: Map<Int, List<MediaEpisode>>,
    val companies: List<NetworkProductionCompany>,
    val collectionName: String? = null,
    val collectionItems: List<RecommendationItem> = emptyList(),
    val previousItem: MediaItemEntity? = null,
    val nextItem: MediaItemEntity? = null,
    val nextAiringEpisode: NextAiringEpisode? = null,
    val animeCharacters: List<AnimeCharacterItem> = emptyList(),
    val animeStaff: List<AnimeStaffItem> = emptyList(),
    val animeRelations: List<AnimeRelationItem> = emptyList(),
    val animeAiring: AnimeAiringSchedule? = null,
    val sectionOrderByMedia: Map<MediaType, List<DetailSectionItem>> = emptyMap(),
    val discussionComments: List<DiscussionComment> = emptyList(),
    val englishTitle: String? = null,
    val romajiTitle: String? = null,
    val anilistAuthToken: String? = null,
    val currentUsername: String? = null,
    val synonyms: List<String> = emptyList(),
    val tags: List<AnimeTagItem> = emptyList(),
    val popularity: Int? = null,
    val favourites: Int? = null,
    val durationMinutes: Int? = null,
    val format: String? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val source: String? = null,
    val countryOfOrigin: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val externalLinks: List<ExternalLinkItem> = emptyList(),
    val heroClearLogoUrl: String? = null,
    val isFillerSkipEnabled: Boolean = false,
    val isMangaSeasonGrouped: Boolean = false,
    val novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    val vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    val gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    val bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    val comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    val siblingSeasonWatched: Set<Pair<Int, Int>> = emptySet()
)

class DetailViewModel(
    private val repository: MediaRepository,
    mediaId: Long,
    private val enrichmentRepository: EnrichmentRepository = EnrichmentRepository(),
    private val preferenceManager: PreferenceManager? = null,
    private val trackerSyncEngine: TrackerSyncEngine? = null,
    private val trackerTokenManager: TrackerTokenManager? = null
) : ViewModel() {

    private val visualNovelEnrichmentSource = VisualNovelEnrichmentSource()
    private val gameEnrichmentSource = GameEnrichmentSource()
    private val bookEnrichmentSource = BookEnrichmentSource()
    private val comicEnrichmentSource = ComicEnrichmentSource()

    private fun persistHeroMultiRatings(item: MediaItemEntity, ratings: CachedMultiRatings) {
        if (!ratings.hasAnyScore()) return
        val prefs = preferenceManager
            ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            ?: return
        val key = heroRatingsCacheKey(item.id.takeIf { it > 0L }, item.mediaType, item.title)
        viewModelScope.launch(Dispatchers.IO) {
            prefs.mergeCachedMultiRatings(key, ratings)
        }
    }
    private val _mediaId = MutableStateFlow(mediaId)
    private val _previewStack = MutableStateFlow<List<MediaItemEntity>>(emptyList())
    private val _previewItem = MutableStateFlow<MediaItemEntity?>(null)
    private val _recommendations = MutableStateFlow<List<RecommendationItem>>(emptyList())
    private val _reviews = MutableStateFlow<List<CommunityReview>>(emptyList())
    private val _discussionComments = MutableStateFlow<List<DiscussionComment>>(emptyList())
    private val _isCommentsLoading = MutableStateFlow(false)
    val isCommentsLoading: StateFlow<Boolean> = _isCommentsLoading.asStateFlow()
    private val _englishTitle = MutableStateFlow<String?>(null)
    private val _romajiTitle = MutableStateFlow<String?>(null)
    private val _anilistAuthToken = MutableStateFlow<String?>(null)
    private val _currentUsername = MutableStateFlow<String?>(null)
    private val dantotsuCommentsRepository = DantotsuCommentsRepository()
    private val _cast = MutableStateFlow<List<CastMember>>(emptyList())
    private val _trailers = MutableStateFlow<List<MediaTrailer>>(emptyList())
    private val _companies = MutableStateFlow<List<NetworkProductionCompany>>(emptyList())
    private val _realSeasons = MutableStateFlow<List<MediaSeason>>(emptyList())
    private val _realEpisodes = MutableStateFlow<List<MediaEpisode>>(emptyList())
    private val _selectedSeasonNumber = MutableStateFlow(1)
    @Volatile
    private var hasUserManuallySelectedSeason: Boolean = false
    @Volatile
    private var autoSeasonAppliedForMediaId: Long? = null
    private val _episodesBySeason = MutableStateFlow<Map<Int, List<MediaEpisode>>>(emptyMap())
    private val _collectionName = MutableStateFlow<String?>(null)
    private val _collectionItems = MutableStateFlow<List<RecommendationItem>>(emptyList())
    private val _previousItem = MutableStateFlow<MediaItemEntity?>(null)
    private val _nextItem = MutableStateFlow<MediaItemEntity?>(null)
    private val _nextAiringEpisode = MutableStateFlow<NextAiringEpisode?>(null)
    private val _animeCharacters = MutableStateFlow<List<AnimeCharacterItem>>(emptyList())
    private val _animeStaff = MutableStateFlow<List<AnimeStaffItem>>(emptyList())
    private val _synonyms = MutableStateFlow<List<String>>(emptyList())
    private val _tags = MutableStateFlow<List<AnimeTagItem>>(emptyList())
    private val _popularity = MutableStateFlow<Int?>(null)
    private val _favourites = MutableStateFlow<Int?>(null)
    private val _durationMinutes = MutableStateFlow<Int?>(null)
    private val _preferredTitleLanguage = MutableStateFlow(
        com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    )
    private val _animeRelations = MutableStateFlow<List<AnimeRelationItem>>(emptyList())
    private val _animeAiring = MutableStateFlow<AnimeAiringSchedule?>(null)
    private val _sectionOrderByMedia = MutableStateFlow<Map<MediaType, List<DetailSectionItem>>>(emptyMap())
    private val _stableSiblingIds = MutableStateFlow<List<Long>>(emptyList())
    private val enrichedKeys = mutableSetOf<String>()
    private val _activeDiscussionAniListId = MutableStateFlow<Long?>(null)
    private val _activeDiscussionTag = MutableStateFlow<Int?>(null)
    private val _activeDiscussionSort = MutableStateFlow("newest")
    private val _seasonAniListIds = MutableStateFlow<Map<Int, Long>>(emptyMap())
    private val _seasonMalIds = MutableStateFlow<Map<Int, Long>>(emptyMap())
    private val _siblingSeasonWatched = MutableStateFlow<Set<Pair<Int, Int>>>(emptySet())
    private val _siblingSeasonEntities = MutableStateFlow<Map<Int, MediaItemEntity>>(emptyMap())
    val siblingSeasonEntities: StateFlow<Map<Int, MediaItemEntity>> = _siblingSeasonEntities.asStateFlow()
    private val hydratedLinkedSeasonKeys = Collections.synchronizedSet(mutableSetOf<String>())
    private val seasonMergeMutex = Mutex()
    private val seasonMergeSearchRepo by lazy { com.omnitrack.app.data.search.OmniSearchRepository() }
    private val _format = MutableStateFlow<String?>(null)
    private val _season = MutableStateFlow<String?>(null)
    private val _seasonYear = MutableStateFlow<Int?>(null)
    private val _source = MutableStateFlow<String?>(null)
    private val _countryOfOrigin = MutableStateFlow<String?>(null)
    private val _startDate = MutableStateFlow<String?>(null)
    private val _endDate = MutableStateFlow<String?>(null)
    private val _externalLinks = MutableStateFlow<List<ExternalLinkItem>>(emptyList())
    private val _heroClearLogoUrl = MutableStateFlow<String?>(null)
    private val _isFillerSkipEnabled = MutableStateFlow(false)
    private val _isMangaSeasonGrouped = MutableStateFlow(false)
    private val _novelDetailMeta = MutableStateFlow(NovelDetailMeta())
    private val _vnDetailMeta = MutableStateFlow(VnDetailMeta())
    private val _gameDetailMeta = MutableStateFlow(GameDetailMeta())
    private val _bookDetailMeta = MutableStateFlow(BookDetailMeta())
    private val _pendingTrackerCoverUrl = MutableStateFlow<String?>(null)
    val pendingTrackerCoverUrl: StateFlow<String?> = _pendingTrackerCoverUrl.asStateFlow()
    private var promptCoverOnNextBookEnrich: Boolean = false
    private val _comicDetailMeta = MutableStateFlow(ComicDetailMeta())
    private val _fillerInfoMap = MutableStateFlow<Map<Long, Map<Int, com.omnitrack.app.data.model.EpisodeFillerInfo>>>(emptyMap())
    private val allSeasonCommentsCache = java.util.concurrent.ConcurrentHashMap<Long, List<DiscussionComment>>()
    private var rootAniListId: Long? = null
    private var discussionFetchJob: kotlinx.coroutines.Job? = null
    private var enrichmentFetchJob: kotlinx.coroutines.Job? = null
    private var activeSeriesFetchKey: String? = null
    private val latestRoomItemCache = java.util.concurrent.ConcurrentHashMap<Long, MediaItemEntity>()
    private val latestEpisodeProgressCache = java.util.concurrent.ConcurrentHashMap<Long, List<EpisodeProgressEntity>>()
    private val latestVnRoutesCache = java.util.concurrent.ConcurrentHashMap<Long, List<VnRouteEntity>>()
    private val vnAutoSeededMediaIds = Collections.synchronizedSet(mutableSetOf<Long>())
    private val latestGameEntriesCache = java.util.concurrent.ConcurrentHashMap<Long, List<GameEntryEntity>>()
    private val gameAutoSeededMediaIds = Collections.synchronizedSet(mutableSetOf<Long>())
    private val latestBookEntriesCache = java.util.concurrent.ConcurrentHashMap<Long, List<BookEntryEntity>>()
    private val latestBookQuotesCache = java.util.concurrent.ConcurrentHashMap<Long, List<BookQuoteEntity>>()
    private val bookAutoSeededMediaIds = Collections.synchronizedSet(mutableSetOf<Long>())
    private val latestComicIssuesCache = java.util.concurrent.ConcurrentHashMap<Long, List<ComicIssueEntity>>()
    private val comicAutoSeededMediaIds = Collections.synchronizedSet(mutableSetOf<Long>())
    private val latestFanficChaptersCache = java.util.concurrent.ConcurrentHashMap<Long, List<FanficChapterEntity>>()
    private val _fanficAuxState = MutableStateFlow(FanficDetailAuxState())
    val fanficAuxState: StateFlow<FanficDetailAuxState> = _fanficAuxState.asStateFlow()
    private val previewMetaCache = java.util.concurrent.ConcurrentHashMap<String, Map<Pair<Int, Int>, EpisodeProgressEntity>>()
    private val _previewEpisodeMeta = MutableStateFlow<Map<Pair<Int, Int>, EpisodeProgressEntity>>(emptyMap())
    val previewEpisodeMeta: StateFlow<Map<Pair<Int, Int>, EpisodeProgressEntity>> = _previewEpisodeMeta.asStateFlow()
    private val _ranobeBookDetails = MutableStateFlow<Map<Long, EnrichmentRepository.RanobeDbBookDetail>>(emptyMap())
    val ranobeBookDetails: StateFlow<Map<Long, EnrichmentRepository.RanobeDbBookDetail>> = _ranobeBookDetails.asStateFlow()

    private val _watchProviders = MutableStateFlow<WatchProviderBundle?>(null)
    val watchProviders: StateFlow<WatchProviderBundle?> = _watchProviders.asStateFlow()
    private val _isLoadingWatchProviders = MutableStateFlow(false)
    val isLoadingWatchProviders: StateFlow<Boolean> = _isLoadingWatchProviders.asStateFlow()
    private val _awards = MutableStateFlow<List<AwardHonorItem>>(emptyList())
    val awards: StateFlow<List<AwardHonorItem>> = _awards.asStateFlow()
    private val _awardWinnersSheetState = MutableStateFlow<AwardWinnersSheetState?>(null)
    val awardWinnersSheetState: StateFlow<AwardWinnersSheetState?> = _awardWinnersSheetState.asStateFlow()
    private var watchAwardsJob: Job? = null
    private var awardWinnersJob: Job? = null
    private var lastWatchAwardsKey: String? = null
    private val _isTransitionLoading = MutableStateFlow(false)
    val isTransitionLoading: StateFlow<Boolean> = _isTransitionLoading.asStateFlow()
    private val _isLoadingAuthorProfile = MutableStateFlow(false)
    val isLoadingAuthorProfile: StateFlow<Boolean> = _isLoadingAuthorProfile.asStateFlow()
    private var authorResolveJob: kotlinx.coroutines.Job? = null
    private val _revealGeneration = MutableStateFlow(0)
    val revealGeneration: StateFlow<Int> = _revealGeneration.asStateFlow()
    private var transitionLoadingJob: kotlinx.coroutines.Job? = null
    private var transitionGraceJob: kotlinx.coroutines.Job? = null
    @Volatile private var activeTransitionGen: Long = 0L
    @Volatile private var initialPreArmGen: Long = 0L
    @Volatile private var skipTransitionArmForId: Long = -1L
    @Volatile private var lastLoadedLibraryId: Long = -1L
    @Volatile private var transitionAuxReady: Boolean = false
    @Volatile private var transitionSeriesReady: Boolean = false
    @Volatile private var transitionEnrichReady: Boolean = false
    private val discussionCache = java.util.concurrent.ConcurrentHashMap<String, List<DiscussionComment>>()
    private val scrollOffsetStack = mutableListOf<Pair<Int, Int>>()

    fun saveScrollOffset(index: Int, offset: Int) {
        scrollOffsetStack.add(index to offset)
    }

    fun popScrollOffset(): Pair<Int, Int>? {
        return if (scrollOffsetStack.isNotEmpty()) scrollOffsetStack.removeAt(scrollOffsetStack.lastIndex) else null
    }

    fun selectDiscussionTag(tag: Int?) {
        viewModelScope.launch {
            val targetAniListId = _activeDiscussionAniListId.value
                ?: _previewItem.value?.anilistId
                ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull()?.anilistId else null)
                ?: return@launch
            _activeDiscussionTag.value = tag
            loadDiscussionComments(targetAniListId, tag, _activeDiscussionSort.value)
        }
    }

    fun changeDiscussionSort(sort: String) {
        viewModelScope.launch {
            val anilistId = _activeDiscussionAniListId.value
                ?: _previewItem.value?.anilistId
                ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull()?.anilistId else null)
                ?: return@launch
            loadDiscussionComments(anilistId, _activeDiscussionTag.value, sort)
        }
    }

    fun loadCommentReplies(commentId: String) {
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

    fun loadDiscussionComments(anilistId: Long, tag: Int? = null, sort: String = "newest") {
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

    private fun updateSiblings(currentId: Long) {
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
                if (prev != null) prefetchSiblingClearart(prev, isPrev = true)
            }
            viewModelScope.launch(Dispatchers.IO) {
                val next = repository.getMediaById(nextId).firstOrNull()
                _nextItem.value = next
                if (next != null) prefetchSiblingClearart(next, isPrev = false)
            }
        } else {
            _previousItem.value = null
            _nextItem.value = null
        }
    }

    private suspend fun prefetchSiblingClearart(sibling: MediaItemEntity, isPrev: Boolean) {
        if (!sibling.clearartUrl.isNullOrBlank()) return
        if (EnrichmentRepository.getCachedClearart(sibling) != null) return
        val fanartKey = preferenceManager?.fanartApiKey?.firstOrNull()?.ifBlank { null }
        val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: PreferenceManager.cachedTmdbApiKey.trim()
        val resolved = runCatching {
            enrichmentRepository.resolveClearartFast(
                item = sibling,
                fanartApiKey = fanartKey,
                tmdbApiKey = tmdbKey
            )
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        EnrichmentRepository.putCachedClearart(sibling, resolved)
        val updated = sibling.copy(clearartUrl = resolved)
        runCatching { repository.updateMedia(updated) }
        latestRoomItemCache[sibling.id] = updated
        recentRoomItems.put(sibling.id, updated)
        if (isPrev) {
            if (_previousItem.value?.id == sibling.id) _previousItem.value = updated
        } else {
            if (_nextItem.value?.id == sibling.id) _nextItem.value = updated
        }
    }

    init {
        if (preferenceManager != null) {
            viewModelScope.launch {
                preferenceManager.detailsPageSectionOrdersByMedia.collect {
                    _sectionOrderByMedia.value = it
                }
            }
        }
        if (mediaId == -1L) {
            val ephemeral = EphemeralPreviewHolder.previewItem
            if (ephemeral != null) {
                _previewStack.value = listOf(ephemeral)
                _previewItem.value = ephemeral
                viewModelScope.launch(Dispatchers.IO) {
                    val existing = repository.findExistingMedia(
                        anilistId = ephemeral.anilistId,
                        malId = ephemeral.malId,
                        tmdbId = ephemeral.tmdbId,
                        vndbId = ephemeral.vndbId,
                        igdbId = ephemeral.igdbId,
                        steamAppId = ephemeral.steamAppId,
                        openLibraryId = ephemeral.openLibraryId,
                        hardcoverId = ephemeral.hardcoverId,
                        isbn = ephemeral.isbn,
                        comicVineId = ephemeral.comicVineId,
                        metronId = ephemeral.metronId,
                        fanficWorkId = ephemeral.fanficWorkId,
                        fanficSourceUrl = ephemeral.fanficSourceUrl,
                        title = ephemeral.title,
                        mediaType = ephemeral.mediaType
                    ) ?: com.omnitrack.app.data.artwork.ArtworkModelResolver.findLibraryMatch(
                        library = repository.getAllMediaSummaries().firstOrNull().orEmpty(),
                        mediaType = ephemeral.mediaType,
                        anilistId = ephemeral.anilistId,
                        malId = ephemeral.malId,
                        tmdbId = ephemeral.tmdbId,
                        imdbId = ephemeral.imdbId,
                        vndbId = ephemeral.vndbId,
                        steamAppId = ephemeral.steamAppId,
                        comicVineId = ephemeral.comicVineId,
                        metronId = ephemeral.metronId,
                        openLibraryId = ephemeral.openLibraryId,
                        fanficWorkId = ephemeral.fanficWorkId,
                        fanficSourceUrl = ephemeral.fanficSourceUrl,
                        title = ephemeral.title,
                        nativeTitle = ephemeral.nativeTitle
                    )?.let { matched -> repository.getMediaByIdOnce(matched.id) }
                    if (existing != null && existing.id > 0L) {
                        withContext(Dispatchers.Main) {
                            EphemeralPreviewHolder.previewItem = null
                            _previewStack.value = emptyList()
                            _previewItem.value = null
                            _mediaId.value = existing.id
                        }
                    }
                }
            }
        }
        val active = ActiveSiblingHolder.activeSiblingIds
        if (active.isNotEmpty()) {
            _stableSiblingIds.value = active
            if (mediaId > 0L) {
                updateSiblings(mediaId)
            }
        } else if (mediaId > 0L) {
            viewModelScope.launch {
                val all = repository.getAllMedia().firstOrNull()?.map { it.id }.orEmpty()
                if (_stableSiblingIds.value.isEmpty() && all.isNotEmpty()) {
                    _stableSiblingIds.value = all
                    updateSiblings(mediaId)
                }
            }
        }

        // 0ms Synchronous Cache Hit: populate seasons and episodes at millisecond 0!
        if (mediaId > 0L) {
            restoreSeriesFromMemoryCache(latestRoomItemCache[mediaId], mediaId)
        } else if (mediaId == -1L) {
            val ephemeral = EphemeralPreviewHolder.previewItem
            if (ephemeral != null) {
                restoreSeriesFromMemoryCache(ephemeral, -1L)
            }
        }

        // 0ms Detail Aux Synchronous Cache Hit (Cast, Trailers, Recommendations, Reviews, Companies, Collection):
        val cachedAux = if (mediaId > 0L) {
            val cachedRoomItem = latestRoomItemCache[mediaId]
            val allowTmdbCacheFallback = cachedRoomItem != null && (
                cachedRoomItem.mediaType == MediaType.SHOW ||
                cachedRoomItem.mediaType == MediaType.MOVIE ||
                (cachedRoomItem.mediaType == MediaType.ANIME && (cachedRoomItem.anilistId == null || cachedRoomItem.anilistId <= 0L))
            )
            DetailAuxMemoryCache.getCacheKey(mediaId)?.let { DetailAuxMemoryCache.cache[it] }
                ?: cachedRoomItem?.let { DetailAuxMemoryCache.getCacheKey(it) }?.let { DetailAuxMemoryCache.cache[it] }
                ?: if (allowTmdbCacheFallback) {
                    SeriesContentMemoryCache.resolvedTmdbIdCache[mediaId]?.let {
                        DetailAuxMemoryCache.cache[DetailAuxMemoryCache.getTmdbCacheKey("tv", it)]
                            ?: DetailAuxMemoryCache.cache[DetailAuxMemoryCache.getTmdbCacheKey("movie", it)]
                    }
                } else null
        } else if (mediaId == -1L) {
            val ephemeral = EphemeralPreviewHolder.previewItem
            if (ephemeral != null) {
                val allowTmdbCacheFallback = ephemeral.mediaType == MediaType.SHOW ||
                    ephemeral.mediaType == MediaType.MOVIE ||
                    (ephemeral.mediaType == MediaType.ANIME && (ephemeral.anilistId == null || ephemeral.anilistId <= 0L))
                DetailAuxMemoryCache.getCacheKey(ephemeral)?.let { DetailAuxMemoryCache.cache[it] }
                    ?: ephemeral.tmdbId?.takeIf { allowTmdbCacheFallback }?.let {
                        val t = if (ephemeral.mediaType == MediaType.MOVIE) "movie" else "tv"
                        DetailAuxMemoryCache.cache[DetailAuxMemoryCache.getTmdbCacheKey(t, it)]
                    }
            } else null
        } else null

        if (cachedAux != null) {
            if (cachedAux.recommendations.isNotEmpty()) _recommendations.value = cachedAux.recommendations
            if (cachedAux.reviews.isNotEmpty()) _reviews.value = cachedAux.reviews
            if (cachedAux.cast.isNotEmpty()) _cast.value = cachedAux.cast
            if (cachedAux.trailers.isNotEmpty()) _trailers.value = cachedAux.trailers
            if (cachedAux.companies.isNotEmpty()) _companies.value = cachedAux.companies
            if (cachedAux.collectionName != null) {
                _collectionName.value = cachedAux.collectionName
                _collectionItems.value = cachedAux.collectionItems
            }
            if (cachedAux.animeCharacters.isNotEmpty()) _animeCharacters.value = cachedAux.animeCharacters
            if (cachedAux.animeStaff.isNotEmpty()) _animeStaff.value = cachedAux.animeStaff
            if (cachedAux.animeRelations.isNotEmpty()) _animeRelations.value = cachedAux.animeRelations
            if (cachedAux.animeAiring != null) _animeAiring.value = cachedAux.animeAiring
            if (cachedAux.nextAiringEpisode != null) _nextAiringEpisode.value = cachedAux.nextAiringEpisode
            if (cachedAux.englishTitle != null) _englishTitle.value = cachedAux.englishTitle
            if (cachedAux.romajiTitle != null) _romajiTitle.value = cachedAux.romajiTitle
            if (cachedAux.synonyms.isNotEmpty()) _synonyms.value = cachedAux.synonyms
            if (cachedAux.tags.isNotEmpty()) _tags.value = cachedAux.tags
            _popularity.value = cachedAux.popularity
            _favourites.value = cachedAux.favourites
            _durationMinutes.value = cachedAux.durationMinutes
            if (cachedAux.seasonAniListIds.isNotEmpty()) _seasonAniListIds.value = cachedAux.seasonAniListIds
            if (cachedAux.seasonMalIds.isNotEmpty()) _seasonMalIds.value = cachedAux.seasonMalIds
            _format.value = cachedAux.format
            _season.value = cachedAux.season
            _seasonYear.value = cachedAux.seasonYear
            _source.value = cachedAux.source
            _countryOfOrigin.value = cachedAux.countryOfOrigin
            _startDate.value = cachedAux.startDate
            _endDate.value = cachedAux.endDate
            if (cachedAux.externalLinks.isNotEmpty()) _externalLinks.value = cachedAux.externalLinks
            val prefInit = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
            val cachedInitLogo = cachedAux.heroClearLogoUrl?.takeIf {
                !it.contains("thetvdb.com") || prefInit == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
            }
            if (!cachedInitLogo.isNullOrBlank()) _heroClearLogoUrl.value = cachedInitLogo
            _isMangaSeasonGrouped.value = cachedAux.isMangaSeasonGrouped
            _novelDetailMeta.value = cachedAux.novelDetailMeta
            _vnDetailMeta.value = cachedAux.vnDetailMeta
            _gameDetailMeta.value = cachedAux.gameDetailMeta
            _bookDetailMeta.value = cachedAux.bookDetailMeta
            _comicDetailMeta.value = cachedAux.comicDetailMeta
            if (cachedAux.vnDiscussionComments.isNotEmpty() && _discussionComments.value.isEmpty()) {
                _discussionComments.value = cachedAux.vnDiscussionComments
            }
        }

        if (trackerTokenManager != null) {
            viewModelScope.launch(Dispatchers.IO) {
                trackerTokenManager.tokens.collect { tokens ->
                    _anilistAuthToken.value = tokens.anilistToken
                    _currentUsername.value = dantotsuCommentsRepository.getCurrentUsername()
                    if (!tokens.anilistToken.isNullOrBlank()) {
                        dantotsuCommentsRepository.authenticate(tokens.anilistToken)
                        if (_currentUsername.value.isNullOrBlank()) {
                            _currentUsername.value = dantotsuCommentsRepository.getCurrentUsername()
                        }
                    }
                }
            }
        }

        if (preferenceManager != null) {
            viewModelScope.launch {
                preferenceManager.preferredTitleLanguage.collect { langPref ->
                    applyPreferredTitleLanguage(langPref)
                }
            }
        }

        // Cross-season sibling & linked custom season resolver (Anime S1/S2/S3 & manual linked entries)
        viewModelScope.launch(Dispatchers.IO) {
            combine(_mediaId, _previewItem, _seasonAniListIds, _seasonMalIds, _realSeasons) { mId, prev, alMap, malMap, seasons ->
                listOf(mId, prev?.id, alMap, malMap, seasons.map { it.seasonNumber to it.episodeCount })
            }.distinctUntilChanged().collectLatest {
                refreshSiblingSeasonBridge()
            }
        }

        if (mediaId == -1L) {
            val ephemeral = EphemeralPreviewHolder.previewItem
            if (ephemeral != null) {
                beginTransitionLoadingIfUncached(ephemeral)
                _previewStack.value = listOf(ephemeral)
                _previewItem.value = ephemeral
                syncPreviewEpisodeMeta(ephemeral)
                loadRecommendationsAndReviews(ephemeral)
                maybeEnrich(ephemeral)
            }
        } else if (mediaId > 0L) {
            // Library entries already live locally in Room with their cover, banner, clearart,
            // title, and progress — never block them behind a full-screen black loading spinner!
            viewModelScope.launch(Dispatchers.IO) {
                val item = repository.getMediaById(mediaId).firstOrNull()
                withContext(Dispatchers.Main.immediate) {
                    if (item != null) {
                        onLibraryItemReady(item)
                    } else {
                        finishTransitionLoading(triggerReveal = false)
                    }
                }
            }
        }
    }

    private fun onLibraryItemReady(item: MediaItemEntity) {
        if (item.id <= 0L || _previewItem.value != null || _mediaId.value != item.id) return
        latestRoomItemCache[item.id] = item
        val auxKey = "${item.id}_${item.mediaType}_${item.anilistId}_${item.malId}_${item.tmdbId}_${item.hardcoverId}_${item.openLibraryId}_${item.totalProgress}_${item.title}"
        if (loadedAuxKeys.add(auxKey)) {
            val isSameLibraryItem = item.id == lastLoadedLibraryId || skipTransitionArmForId == item.id
            if (!isSameLibraryItem) {
                hasUserManuallySelectedSeason = false
                autoSeasonAppliedForMediaId = null
            }
            if (_isTransitionLoading.value) {
                initialPreArmGen = 0L
                finishTransitionLoading(triggerReveal = false)
            }
            // Seed hero clearart immediately from Room/memory cache before network enrichment runs
            val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
            val immediateLogo = item.clearartUrl?.takeIf {
                it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
            } ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(item)?.takeIf {
                it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
            }
            if (!immediateLogo.isNullOrBlank() && _heroClearLogoUrl.value.isNullOrBlank()) {
                _heroClearLogoUrl.value = immediateLogo
            }
            lastLoadedLibraryId = item.id
            if (hasCachedSeries(item)) {
                restoreSeriesFromMemoryCache(item, item.id)
            }
            maybeEnrich(item)
            loadRecommendationsAndReviews(item)
        }
    }

    private fun maybeEnrich(item: MediaItemEntity, force: Boolean = false) {
        val cacheKey = if (item.id > 0) "id_${item.id}" else "preview_${item.mediaType}_${item.anilistId ?: item.tmdbId ?: item.title}"
        if (!force && enrichedKeys.contains(cacheKey)) return
        enrichedKeys.add(cacheKey)

        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val isShowOrMovie = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE
        val hasUpgradeableTmdbLogo = isShowOrMovie &&
            pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE &&
            item.clearartUrl?.contains("image.tmdb.org", ignoreCase = true) == true
        val itemHasAllowedClearart = !item.clearartUrl.isNullOrBlank() &&
            !hasUpgradeableTmdbLogo &&
            (!item.clearartUrl.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
        if (itemHasAllowedClearart && item.clearartUrl != null) {
            EnrichmentRepository.putCachedClearart(item, item.clearartUrl)
        }

        val isVideoMedia = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.ANIME
        val hasStaleRatings = isVideoMedia && (item.imdbScore == 6.7f || (item.imdbScore != null && item.traktScore == null))
        val hasStaleTvdbLogo = isVideoMedia &&
            item.clearartUrl?.contains("thetvdb.com") == true &&
            pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        val needsEnrichment = force || (
            (isVideoMedia && (item.clearartUrl.isNullOrBlank() || hasStaleTvdbLogo || hasUpgradeableTmdbLogo)) ||
            item.releaseYear == null ||
            item.contentRating == null ||
            (isVideoMedia && item.runtimeMinutes == null) ||
            (isVideoMedia && item.traktScore == null) ||
            hasStaleRatings
        )
        val gen = activeTransitionGen
        if (item.isCustomEntry && !force) {
            markTransitionEnrichReady(gen)
            return
        }
        if (item.mediaType !in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE)) {
            markTransitionEnrichReady(gen)
            return
        }
        if (!needsEnrichment) {
            markTransitionEnrichReady(gen)
            return
        }

        enrichmentFetchJob?.cancel()
        enrichmentFetchJob = viewModelScope.launch(Dispatchers.IO) {
            var workingItem = item
            // Fast background ID bridge for addon-origin items missing AniList/MAL/TMDB IDs (0ms tap navigation!)
            val autoBind = PreferenceManager.cachedTrackerAutoBindEnabled
            val needsIdBridge = autoBind && ((workingItem.mediaType == MediaType.ANIME && workingItem.anilistId == null && workingItem.malId == null) ||
                ((workingItem.mediaType == MediaType.MOVIE || workingItem.mediaType == MediaType.SHOW) && workingItem.tmdbId == null && !workingItem.imdbId.isNullOrBlank()))
            if (needsIdBridge) {
                runCatching {
                    val bridged = com.omnitrack.app.data.addons.CatalogAddonRepository.enrichAddonItemForLibraryOrPreview(
                        com.omnitrack.app.data.search.SearchResultItem(
                            title = workingItem.title,
                            nativeTitle = workingItem.nativeTitle,
                            synopsis = workingItem.synopsis,
                            coverUrl = workingItem.coverUrl,
                            bannerUrl = workingItem.bannerUrl,
                            mediaType = workingItem.mediaType,
                            releaseYear = workingItem.releaseYear,
                            communityScore = workingItem.communityScore,
                            sourceProvider = "Addon",
                            anilistId = workingItem.anilistId,
                            malId = workingItem.malId,
                            bangumiId = workingItem.bangumiId,
                            tmdbId = workingItem.tmdbId,
                            imdbId = workingItem.imdbId,
                            totalProgress = workingItem.totalProgress,
                            searchAliases = workingItem.searchAliases
                        )
                    )
                    val live = if (workingItem.id > 0L) repository.getMediaByIdOnce(workingItem.id) ?: workingItem else workingItem
                    val patched = live.copy(
                        nativeTitle = live.nativeTitle ?: bridged.nativeTitle,
                        synopsis = live.synopsis?.takeIf { it.isNotBlank() } ?: bridged.synopsis,
                        anilistId = live.anilistId ?: bridged.anilistId,
                        malId = live.malId ?: bridged.malId,
                        bangumiId = live.bangumiId ?: bridged.bangumiId,
                        tmdbId = live.tmdbId ?: bridged.tmdbId,
                        imdbId = live.imdbId ?: bridged.imdbId,
                        searchAliases = live.searchAliases ?: bridged.searchAliases
                    )
                    if (patched != live) {
                        workingItem = patched
                        if (patched.id > 0L) {
                            repository.updateMedia(patched)
                            latestRoomItemCache[patched.id] = patched
                        } else {
                            updatePreviewEntity { patched }
                        }
                    }
                }
            }

            // Optional Catalog Addon Metadata Enrichment (non-destructive, fills missing fields only)
            runCatching {
                val prefs = preferenceManager
                    ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
                val addonSettings = prefs?.catalogAddonsSettings?.first()
                if (addonSettings != null && addonSettings.useAddonsForDetailsMeta && addonSettings.addons.any { it.enabled && it.supportsMeta }) {
                    val addonMeta = com.omnitrack.app.data.addons.CatalogAddonRepository.fetchMetaDetails(addonSettings, workingItem)
                    if (addonMeta != null) {
                        val live = if (workingItem.id > 0L) repository.getMediaByIdOnce(workingItem.id) ?: workingItem else workingItem
                        val patched = live.copy(
                            synopsis = live.synopsis?.takeIf { it.isNotBlank() } ?: addonMeta.synopsis,
                            bannerUrl = live.bannerUrl?.takeIf { it.isNotBlank() } ?: addonMeta.bannerUrl,
                            clearartUrl = live.clearartUrl?.takeIf { it.isNotBlank() } ?: addonMeta.clearartUrl,
                            imdbId = if (autoBind) (live.imdbId?.takeIf { it.isNotBlank() } ?: addonMeta.imdbId) else live.imdbId,
                            releaseYear = live.releaseYear?.takeIf { it.isNotBlank() } ?: addonMeta.releaseYear,
                            communityScore = live.communityScore ?: addonMeta.communityScore
                        )
                        if (patched != live) {
                            workingItem = patched
                            if (patched.id > 0L) {
                                repository.updateMedia(patched)
                                latestRoomItemCache[patched.id] = patched
                            } else {
                                updatePreviewEntity { patched }
                            }
                        }
                    }
                }
            }
            fun isStillCurrentItem(): Boolean {
                if (!isActive) return false
                return if (item.id > 0L) {
                    _previewItem.value == null && _mediaId.value == item.id
                } else {
                    val cur = _previewItem.value
                    cur != null && cur.id == item.id && cur.title == item.title && cur.mediaType == item.mediaType
                }
            }
            try {
            val fanartKey = preferenceManager?.fanartApiKey?.firstOrNull()?.ifBlank { null }
            val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?: PreferenceManager.cachedTmdbApiKey.trim()
            val mdbKey = preferenceManager?.mdblistApiKey?.firstOrNull()?.ifBlank { null }
            val omdbKey = preferenceManager?.omdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?.also { PreferenceManager.cachedOmdbApiKey = it }
                ?: PreferenceManager.cachedOmdbApiKey.trim().ifBlank { null }

            val enrichment = enrichmentRepository.enrich(
                item = workingItem,
                fanartApiKey = fanartKey,
                tmdbApiKey = tmdbKey,
                mdblistApiKey = mdbKey,
                omdbApiKey = omdbKey,
                onClearartResolved = { earlyLogo, _ ->
                    val currentPref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                    val isAllowedLogo = !earlyLogo.isNullOrBlank() && (!earlyLogo.contains("thetvdb.com") || currentPref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
                    if (isAllowedLogo) {
                        EnrichmentRepository.putCachedClearart(item, earlyLogo)
                    }
                    if (item.id > 0) {
                        if (isStillCurrentItem() && isAllowedLogo) {
                            _heroClearLogoUrl.value = earlyLogo
                        }
                        val curr = repository.getMediaById(item.id).firstOrNull() ?: item
                        if (curr.clearartUrl != earlyLogo && isAllowedLogo) {
                            repository.updateMedia(curr.copy(clearartUrl = earlyLogo))
                        }
                    } else if (isStillCurrentItem()) {
                        val currentPreview = _previewItem.value
                        val matchesPreview = currentPreview != null && (currentPreview.id == item.id || currentPreview.title == item.title || (currentPreview.anilistId != null && currentPreview.anilistId == item.anilistId))
                        if (matchesPreview && currentPreview != null) {
                            val updated = if (isAllowedLogo) currentPreview.copy(clearartUrl = earlyLogo) else currentPreview
                            _previewItem.value = updated
                            if (isAllowedLogo) {
                                _heroClearLogoUrl.value = earlyLogo
                            }
                            _previewStack.update { stack ->
                                if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
                            }
                        }
                    }
                    markTransitionEnrichReady(gen)
                }
            )

            if (item.id > 0) {
                if (!isStillCurrentItem()) return@launch
                // Fetch the latest state from repository so we never overwrite user-changed cover or banner
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                val currentPref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                val latestHasStaleTvdb = latest.clearartUrl?.contains("thetvdb.com") == true &&
                    currentPref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
                val nextClearartUrl = enrichment.clearartUrl ?: if (latestHasStaleTvdb) null else latest.clearartUrl
                val nextBannerUrl = resolveUpgradedTmdbBanner(latest, enrichment.tmdbBackdropUrl)
                val updated = latest.copy(
                    tmdbId = if (autoBind) (enrichment.resolvedTmdbId ?: latest.tmdbId) else latest.tmdbId,
                    imdbId = if (autoBind) (enrichment.resolvedImdbId ?: latest.imdbId) else latest.imdbId,
                    bannerUrl = nextBannerUrl,
                    clearartUrl = nextClearartUrl,
                    communityScore = enrichment.communityScore ?: latest.communityScore,
                    imdbScore = enrichment.imdbScore ?: latest.imdbScore,
                    rtScore = enrichment.rtScore ?: latest.rtScore,
                    metacriticScore = enrichment.metacriticScore ?: latest.metacriticScore,
                    traktScore = enrichment.traktScore ?: latest.traktScore,
                    audienceScore = enrichment.audienceScore ?: latest.audienceScore,
                    releaseYear = enrichment.releaseYear ?: latest.releaseYear,
                    trailerYoutubeKey = enrichment.trailerYoutubeKey ?: latest.trailerYoutubeKey,
                    studioOrNetwork = enrichment.studioOrNetwork ?: latest.studioOrNetwork,
                    runtimeMinutes = enrichment.runtimeMinutes ?: latest.runtimeMinutes,
                    contentRating = enrichment.contentRating ?: latest.contentRating,
                    airStatus = enrichment.airStatus ?: latest.airStatus,
                    totalProgress = if (latest.totalProgress == null || latest.totalProgress == 0.0) enrichment.totalEpisodes?.toDouble() ?: latest.totalProgress else latest.totalProgress
                )
                if (updated != latest) {
                    repository.updateMedia(updated)
                }
                if (isStillCurrentItem() && _recommendations.value.isEmpty() && enrichment.resolvedTmdbId != null && latest.tmdbId == null) {
                    loadRecommendationsAndReviews(updated)
                }
            } else {
                if (!isStillCurrentItem()) return@launch
                val currentPreview = _previewItem.value ?: return@launch

                val nextPreviewBanner = resolveUpgradedTmdbBanner(currentPreview, enrichment.tmdbBackdropUrl)
                val updated = currentPreview.copy(
                    tmdbId = if (autoBind) (enrichment.resolvedTmdbId ?: currentPreview.tmdbId) else currentPreview.tmdbId,
                    imdbId = if (autoBind) (enrichment.resolvedImdbId ?: currentPreview.imdbId) else currentPreview.imdbId,
                    bannerUrl = nextPreviewBanner,
                    clearartUrl = enrichment.clearartUrl ?: currentPreview.clearartUrl,
                    communityScore = enrichment.communityScore ?: currentPreview.communityScore,
                    imdbScore = enrichment.imdbScore ?: currentPreview.imdbScore,
                    rtScore = enrichment.rtScore ?: currentPreview.rtScore,
                    metacriticScore = enrichment.metacriticScore ?: currentPreview.metacriticScore,
                    traktScore = enrichment.traktScore ?: currentPreview.traktScore,
                    audienceScore = enrichment.audienceScore ?: currentPreview.audienceScore,
                    releaseYear = enrichment.releaseYear ?: currentPreview.releaseYear,
                    trailerYoutubeKey = enrichment.trailerYoutubeKey ?: currentPreview.trailerYoutubeKey,
                    studioOrNetwork = enrichment.studioOrNetwork ?: currentPreview.studioOrNetwork,
                    runtimeMinutes = enrichment.runtimeMinutes ?: currentPreview.runtimeMinutes,
                    contentRating = enrichment.contentRating ?: currentPreview.contentRating,
                    airStatus = enrichment.airStatus ?: currentPreview.airStatus,
                    totalProgress = if (currentPreview.totalProgress == null || currentPreview.totalProgress == 0.0) enrichment.totalEpisodes?.toDouble() ?: currentPreview.totalProgress else currentPreview.totalProgress
                )
                _previewItem.value = updated
                _previewStack.update { stack ->
                    if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
                }
                if (_recommendations.value.isEmpty() && enrichment.resolvedTmdbId != null && currentPreview.tmdbId == null) {
                    loadRecommendationsAndReviews(updated)
                }
            }
            if (enrichment.videos.isNotEmpty() && isStillCurrentItem()) {
                _trailers.value = enrichment.videos
            }
            val effectiveVideoTmdb = enrichment.resolvedTmdbId ?: item.tmdbId
            val tmdbScoreVal = if (
                item.mediaType == MediaType.SHOW ||
                item.mediaType == MediaType.MOVIE ||
                (item.mediaType == MediaType.ANIME && effectiveVideoTmdb != null)
            ) {
                enrichment.communityScore
            } else null
            persistHeroMultiRatings(
                item,
                CachedMultiRatings(
                    imdbScore = enrichment.imdbScore,
                    tmdbScore = tmdbScoreVal,
                    traktScore = enrichment.traktScore,
                    audienceScore = enrichment.audienceScore,
                    rtScore = enrichment.rtScore,
                    metacriticScore = enrichment.metacriticScore
                )
            )
            if (enrichment.belongsToCollectionId != null && _collectionItems.value.isEmpty() && isStillCurrentItem()) {
                val collData = enrichmentRepository.fetchTmdbCollection(enrichment.belongsToCollectionId, tmdbKey)
                if (collData != null && isStillCurrentItem()) {
                    _collectionName.value = collData.name
                    _collectionItems.value = collData.parts
                }
            }
            } finally {
                markTransitionEnrichReady(gen)
            }
        }
    }

    private data class ActiveRoomSnapshot(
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

    private val auxFlow: Flow<PreviewAndAux> = combine(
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
    private val activeRoomDataFlow: Flow<ActiveRoomSnapshot> = combine(_mediaId, _previewItem) { id, preview ->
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

    private fun applyLibraryArtwork(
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

    private fun applyLibraryArtworkToRelation(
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

    val uiState: StateFlow<DetailUiState> = combine(auxFlow, activeRoomDataFlow, repository.getAllMediaSummaries()) { aux, room, libraryRaw ->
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
                ?: recentRoomItems.get(targetId)
            if (effectiveItem != null) {
                if (room.item != null && !room.isPreview && room.item.id == targetId) {
                    recentRoomItems.put(targetId, room.item)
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
                val siblings = _stableSiblingIds.value.ifEmpty {
                    ActiveSiblingHolder.activeSiblingIds.ifEmpty { listOf(effectiveItem.id) }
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
                    ?: recentRoomItems.get(mediaId)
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
    val seasonMetaMap: StateFlow<Map<Int, SeasonMetaEntity>> = combine(_mediaId, _previewItem) { id, prev ->
        prev?.id?.takeIf { it > 0L } ?: id
    }.distinctUntilChanged().flatMapLatest { activeId ->
        if (activeId > 0L) {
            repository.observeSeasonMeta(activeId).map { list -> list.associateBy { it.seasonNumber } }
        } else {
            flowOf(emptyMap())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val siblingEpubCache = java.util.concurrent.ConcurrentHashMap<Long, List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>>()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val localEpubFiles: StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> =
        combine(_mediaId, _previewItem) { id, prev ->
            prev?.id?.takeIf { it > 0L } ?: id
        }.distinctUntilChanged().flatMapLatest { activeId ->
            if (activeId > 0L) {
                repository.observeLocalEpubsForMedia(activeId)
                    .onEach { list -> siblingEpubCache[activeId] = list }
                    .onStart { emit(siblingEpubCache[activeId] ?: emptyList()) }
            } else {
                flowOf(emptyList())
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val previousLocalEpubFiles: StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> =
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
    val nextLocalEpubFiles: StateFlow<List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>> =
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
    val crossMediumEditions: StateFlow<List<MediaItemEntity>> = uiState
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

    fun updateCrossMediumEditionOrder(orderedMediaIds: List<Long>) {
        val groupId = uiState.value.item?.crossMediumGroupId?.takeIf { it.isNotBlank() } ?: return
        val prefs = preferenceManager
            ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            ?: return
        viewModelScope.launch {
            prefs.updateCrossMediumEditionOrder(groupId, orderedMediaIds)
        }
    }

    val allLibraryMedia: StateFlow<List<MediaItemEntity>> = repository.getAllMedia()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allCategories: StateFlow<List<CategoryEntity>> = repository.getAllCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allLibraryGroups: StateFlow<List<LibraryGroupEntity>> = repository.getAllLibraryGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allLibraryGroupMemberships: StateFlow<List<LibraryGroupItemEntity>> = repository.getAllLibraryGroupMemberships()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun createCategory(name: String, onCreated: (Long) -> Unit = {}) {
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

    fun createLibraryGroup(name: String, onCreated: (Long) -> Unit = {}) {
        val clean = name.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val newId = repository.createLibraryGroup(clean)
            if (newId != null && newId > 0L) onCreated(newId)
        }
    }

    fun assignMediaToGroup(mediaId: Long, groupId: Long?) {
        if (mediaId <= 0L) return
        viewModelScope.launch {
            repository.assignMediaToLibraryGroup(mediaId, groupId)
        }
    }

    fun setMediaGroups(mediaId: Long, groupIds: Set<Long>) {
        if (mediaId <= 0L) return
        viewModelScope.launch {
            repository.setLibraryGroupsForMedia(mediaId, groupIds)
        }
    }

    private val loadedAuxKeys = Collections.synchronizedSet(mutableSetOf<String>())

    private fun resetAuxFields() {
        loadedAuxKeys.clear()
        discussionFetchJob?.cancel()
        seriesFetchJob?.cancel()
        activeSeriesFetchKey = null
        rootAniListId = null
        _activeDiscussionAniListId.value = null
        _activeDiscussionTag.value = null
        _activeDiscussionSort.value = "newest"
        _seasonAniListIds.value = emptyMap()
        _seasonMalIds.value = emptyMap()
        _siblingSeasonWatched.value = emptySet()
        _siblingSeasonEntities.value = emptyMap()
        hydratedLinkedSeasonKeys.clear()
        allSeasonCommentsCache.clear()
        _collectionName.value = null
        _collectionItems.value = emptyList()
        _realSeasons.value = emptyList()
        _realEpisodes.value = emptyList()
        _episodesBySeason.value = emptyMap()
        _recommendations.value = emptyList()
        _reviews.value = emptyList()
        _discussionComments.value = emptyList()
        _englishTitle.value = null
        _romajiTitle.value = null
        _cast.value = emptyList()
        _trailers.value = emptyList()
        _companies.value = emptyList()
        _animeCharacters.value = emptyList()
        _animeStaff.value = emptyList()
        _animeRelations.value = emptyList()
        _animeAiring.value = null
        _nextAiringEpisode.value = null
        _synonyms.value = emptyList()
        _tags.value = emptyList()
        _popularity.value = null
        _favourites.value = null
        _durationMinutes.value = null
        _format.value = null
        _season.value = null
        _seasonYear.value = null
        _source.value = null
        _countryOfOrigin.value = null
        _startDate.value = null
        _endDate.value = null
        _externalLinks.value = emptyList()
        _fillerInfoMap.value = emptyMap()
        _heroClearLogoUrl.value = null
        _isMangaSeasonGrouped.value = false
        _novelDetailMeta.value = NovelDetailMeta()
        _vnDetailMeta.value = VnDetailMeta()
        _gameDetailMeta.value = GameDetailMeta()
        _bookDetailMeta.value = BookDetailMeta()
        _comicDetailMeta.value = ComicDetailMeta()
        _fanficAuxState.value = FanficDetailAuxState()
        _watchProviders.value = null
        _isLoadingWatchProviders.value = false
        _awards.value = emptyList()
        lastWatchAwardsKey = null
    }

    fun isPreviewActive(): Boolean =
        _previewStack.value.isNotEmpty() || _previewItem.value != null || EphemeralPreviewHolder.previewItem != null

    private fun quickHasAuxCacheForPreview(
        anilistId: Long?,
        tmdbId: Long?,
        mediaType: MediaType,
        igdbId: Long? = null,
        steamAppId: Long? = null,
        openLibraryId: String? = null
    ): Boolean {
        if (mediaType == MediaType.BOOK && !openLibraryId.isNullOrBlank()) {
            if (DetailAuxMemoryCache.cache.containsKey("ol_$openLibraryId")) return true
        }
        if (mediaType == MediaType.GAME && igdbId != null && igdbId > 0L) {
            if (DetailAuxMemoryCache.cache.containsKey("igdb_$igdbId")) return true
        }
        if (mediaType == MediaType.GAME && steamAppId != null && steamAppId > 0L) {
            if (DetailAuxMemoryCache.cache.containsKey("steam_$steamAppId")) return true
        }
        if (anilistId != null && anilistId > 0L) {
            if (DetailAuxMemoryCache.cache.containsKey("anilist_${mediaType}_$anilistId")) return true
        }
        val allowTmdbKey = mediaType == MediaType.SHOW || mediaType == MediaType.MOVIE ||
            (mediaType == MediaType.ANIME && (anilistId == null || anilistId <= 0L))
        if (allowTmdbKey && tmdbId != null && tmdbId > 0L) {
            val tmdbKey = DetailAuxMemoryCache.getTmdbCacheKey(if (mediaType == MediaType.MOVIE) "movie" else "tv", tmdbId)
            if (DetailAuxMemoryCache.cache.containsKey(tmdbKey)) return true
        }
        return false
    }

    private fun preArmPreviewLoadingIfUncached(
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

    fun openPreview(rec: RecommendationItem) {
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

    fun openPreview(previewEntity: MediaItemEntity) {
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

    fun openRelationPreview(relation: AnimeRelationItem) {
        val format = relation.format.uppercase()
        val targetType = when {
            relation.mediaType == MediaType.BOOK || format == "BOOK" -> MediaType.BOOK
            relation.mediaType == MediaType.GAME || format == "GAME" || format == "DLC" || format == "EXPANSION" || format == "REMAKE" || format == "REMASTER" -> MediaType.GAME
            relation.mediaType == MediaType.VISUAL_NOVEL || !relation.vndbId.isNullOrBlank() || format == "VN" || format == "VISUAL_NOVEL" -> MediaType.VISUAL_NOVEL
            relation.mediaType == MediaType.SHOW || format == "TV" || format == "SHOW" || format == "TV_SERIES" || format == "MINISERIES" -> MediaType.SHOW
            relation.mediaType == MediaType.MOVIE || format == "MOVIE" -> MediaType.MOVIE
            format == "MANGA" || format == "ONE_SHOT" -> MediaType.MANGA
            format == "NOVEL" -> MediaType.NOVEL
            else -> MediaType.ANIME
        }
        val anilistIdForLookup = relation.id.takeIf {
            it > 0L && (targetType == MediaType.ANIME || targetType == MediaType.MANGA || targetType == MediaType.NOVEL)
        }
        val igdbIdForLookup = relation.id.takeIf { it > 0L && targetType == MediaType.GAME }
        val tmdbIdForLookup = relation.tmdbId?.takeIf { it > 0L }
            ?: relation.id.takeIf { it > 0L && (targetType == MediaType.MOVIE || targetType == MediaType.SHOW) }
        val openLibraryIdForLookup = relation.openLibraryId?.takeIf { it.isNotBlank() }
        preArmPreviewLoadingIfUncached(
            anilistId = anilistIdForLookup,
            tmdbId = tmdbIdForLookup,
            mediaType = targetType,
            igdbId = igdbIdForLookup,
            openLibraryId = openLibraryIdForLookup
        )
        viewModelScope.launch(Dispatchers.IO) {
            val existing = repository.findExistingMedia(
                anilistId = anilistIdForLookup,
                tmdbId = tmdbIdForLookup,
                vndbId = relation.vndbId,
                igdbId = igdbIdForLookup,
                openLibraryId = openLibraryIdForLookup,
                title = relation.title,
                mediaType = targetType
            )
            val entityToOpen = existing ?: MediaItemEntity(
                id = -1L,
                title = relation.title,
                coverUrl = relation.coverUrl ?: "",
                bannerUrl = relation.bannerUrl,
                mediaType = targetType,
                anilistId = anilistIdForLookup,
                tmdbId = tmdbIdForLookup,
                vndbId = relation.vndbId,
                igdbId = igdbIdForLookup,
                openLibraryId = openLibraryIdForLookup,
                releaseYear = relation.year?.toString(),
                status = TrackingStatus.PLAN_TO_TRACK
            )
            withContext(Dispatchers.Main.immediate) {
                openPreviewInternal(entityToOpen)
            }
        }
    }

    private fun previewMetaKey(item: MediaItemEntity): String =
        "${item.mediaType}_${item.anilistId ?: item.malId ?: item.tmdbId ?: item.title.lowercase().trim()}"

    private fun syncPreviewEpisodeMeta(item: MediaItemEntity?) {
        _previewEpisodeMeta.value = if (item == null || item.id > 0L) {
            emptyMap()
        } else {
            previewMetaCache[previewMetaKey(item)].orEmpty()
        }
    }

    private fun isSeriesMediaType(type: MediaType): Boolean =
        type == MediaType.SHOW || type == MediaType.ANIME || type == MediaType.MANGA || type == MediaType.NOVEL

    private fun hasCachedSeries(entity: MediaItemEntity): Boolean {
        if (!isSeriesMediaType(entity.mediaType)) return true
        return SeriesContentMemoryCache.findSeasons(entity, entity.tmdbId, entity.id, entity.anilistId)?.isNotEmpty() == true
    }

    private fun isVideoLogoNeeded(entity: MediaItemEntity): Boolean {
        val isVideoMedia = entity.mediaType == MediaType.SHOW || entity.mediaType == MediaType.MOVIE || entity.mediaType == MediaType.ANIME
        if (!isVideoMedia) return false
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val isShowOrMovieNonNative = (entity.mediaType == MediaType.SHOW || entity.mediaType == MediaType.MOVIE) &&
            pref != com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        val existingLogo = entity.clearartUrl?.takeIf {
            it.isNotBlank() &&
                (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE) &&
                (!isShowOrMovieNonNative || !it.contains("image.tmdb.org", ignoreCase = true))
        } ?: EnrichmentRepository.getCachedClearart(entity)?.takeIf {
            (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE) &&
                (!isShowOrMovieNonNative || !it.contains("image.tmdb.org", ignoreCase = true))
        }
        return existingLogo.isNullOrBlank()
    }

    private fun launchTransitionSafetyTimeout(gen: Long) {
        transitionLoadingJob?.cancel()
        transitionLoadingJob = viewModelScope.launch {
            delay(2400L)
            if (gen == activeTransitionGen && _isTransitionLoading.value) {
                finishTransitionLoading(triggerReveal = true)
            }
        }
    }

    private fun syncTransitionFlagsForItem(entity: MediaItemEntity) {
        val hasAux = resolveAuxCache(entity.id, entity) != null
        val hasSeries = hasCachedSeries(entity)
        if (hasAux && hasSeries) {
            finishTransitionLoading(triggerReveal = false)
            return
        }
        transitionAuxReady = hasAux
        transitionSeriesReady = hasSeries
        transitionEnrichReady = !isVideoLogoNeeded(entity)
        evaluateTransitionBarrier(activeTransitionGen)
    }

    private fun beginTransitionLoadingIfUncached(entity: MediaItemEntity) {
        val hasAux = resolveAuxCache(entity.id, entity) != null
        val hasSeries = hasCachedSeries(entity)
        if (hasAux && hasSeries) {
            finishTransitionLoading(triggerReveal = false)
            return
        }
        transitionLoadingJob?.cancel()
        transitionGraceJob?.cancel()
        activeTransitionGen += 1L
        val gen = activeTransitionGen
        transitionAuxReady = hasAux
        transitionSeriesReady = hasSeries
        transitionEnrichReady = !isVideoLogoNeeded(entity)
        _isTransitionLoading.value = true
        launchTransitionSafetyTimeout(gen)
        evaluateTransitionBarrier(gen)
    }

    private fun markTransitionAuxReady(gen: Long) {
        if (gen != activeTransitionGen || transitionAuxReady) return
        transitionAuxReady = true
        if (_isTransitionLoading.value) {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                evaluateTransitionBarrier(gen)
            }
        }
    }

    private fun markTransitionSeriesReady(gen: Long) {
        if (gen != activeTransitionGen || transitionSeriesReady) return
        transitionSeriesReady = true
        if (_isTransitionLoading.value) {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                evaluateTransitionBarrier(gen)
            }
        }
    }

    private fun markTransitionEnrichReady(gen: Long) {
        if (gen != activeTransitionGen || transitionEnrichReady) return
        transitionEnrichReady = true
        if (_isTransitionLoading.value) {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                evaluateTransitionBarrier(gen)
            }
        }
    }

    private fun evaluateTransitionBarrier(gen: Long) {
        if (gen != activeTransitionGen || !_isTransitionLoading.value) return
        if (transitionAuxReady && transitionSeriesReady && transitionEnrichReady) {
            finishTransitionLoading(triggerReveal = true)
        } else if (transitionAuxReady && transitionSeriesReady && !transitionEnrichReady && transitionGraceJob?.isActive != true) {
            transitionGraceJob = viewModelScope.launch {
                delay(350L)
                if (gen == activeTransitionGen && _isTransitionLoading.value) {
                    finishTransitionLoading(triggerReveal = true)
                }
            }
        }
    }

    private fun finishTransitionLoading(triggerReveal: Boolean = false) {
        transitionLoadingJob?.cancel()
        transitionLoadingJob = null
        transitionGraceJob?.cancel()
        transitionGraceJob = null
        if (_isTransitionLoading.value) {
            if (triggerReveal) {
                _revealGeneration.update { it + 1 }
            }
            _isTransitionLoading.value = false
        }
    }

    sealed class ResolvedAuthorProfile {
        data class BookAuthor(val profile: BookAuthorProfile) : ResolvedAuthorProfile()
        data class AnimeStaff(val staff: AnimeStaffItem) : ResolvedAuthorProfile()
        data class ComicCreator(val name: String, val role: String, val imageUrl: String?) : ResolvedAuthorProfile()
    }

    fun cancelAuthorProfileLoading() {
        authorResolveJob?.cancel()
        authorResolveJob = null
        _isLoadingAuthorProfile.value = false
    }

    fun resolveAuthorProfileOnTap(
        authorName: String,
        roleHint: String? = null,
        onResult: (ResolvedAuthorProfile?) -> Unit
    ) {
        val cleanName = authorName.removePrefix("by ").trim()
        if (cleanName.isBlank()) {
            onResult(null)
            return
        }

        fun findInLoadedState(): ResolvedAuthorProfile? {
            val currentItem = _previewItem.value ?: uiState.value.item
            val mediaType = currentItem?.mediaType
            val bookProfile = if (mediaType == MediaType.BOOK) _bookDetailMeta.value.authorProfile else null
            if (bookProfile != null &&
                (cleanName.equals(bookProfile.name, ignoreCase = true) ||
                    cleanName.equals(currentItem?.bookAuthor, ignoreCase = true) ||
                    roleHint.equals("Author", ignoreCase = true))
            ) {
                return ResolvedAuthorProfile.BookAuthor(bookProfile)
            }
            if (mediaType != MediaType.VISUAL_NOVEL) {
                _animeStaff.value.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }?.let { staff ->
                    return ResolvedAuthorProfile.AnimeStaff(staff)
                }
            }
            _comicDetailMeta.value.creators.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }?.let { creator ->
                return ResolvedAuthorProfile.ComicCreator(
                    name = creator.name,
                    role = roleHint ?: creator.role,
                    imageUrl = null
                )
            }
            return null
        }

        findInLoadedState()?.let { immediate ->
            onResult(immediate)
            return
        }

        authorResolveJob?.cancel()
        _isLoadingAuthorProfile.value = true
        authorResolveJob = viewModelScope.launch {
            try {
                val activeEnrich = enrichmentFetchJob
                if (activeEnrich != null && activeEnrich.isActive) {
                    kotlinx.coroutines.withTimeoutOrNull(3500L) {
                        activeEnrich.join()
                    }
                    findInLoadedState()?.let { loaded ->
                        _isLoadingAuthorProfile.value = false
                        onResult(loaded)
                        return@launch
                    }
                }
                val fetched = withContext(Dispatchers.IO) {
                    bookEnrichmentSource.searchAuthorProfileByName(cleanName)
                }
                _isLoadingAuthorProfile.value = false
                if (isActive) {
                    onResult(fetched?.let { ResolvedAuthorProfile.BookAuthor(it) })
                }
            } catch (e: Exception) {
                _isLoadingAuthorProfile.value = false
                if (e !is kotlinx.coroutines.CancellationException && isActive) {
                    onResult(null)
                }
            }
        }
    }

    fun updateEpisodeMetadata(
        seasonNumber: Int,
        episodeNumber: Int,
        userRating: Float?,
        userNote: String?,
        isBookmarked: Boolean,
        customLabel: String?,
        isNoteSpoiler: Boolean? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val activePreview = _previewItem.value
            val targetMediaId = when {
                activePreview != null && activePreview.id > 0L -> activePreview.id
                activePreview != null -> -1L
                else -> _mediaId.value
            }
            if (targetMediaId > 0L) {
                repository.updateEpisodeMetadata(
                    mediaId = targetMediaId,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    userRating = userRating,
                    userNote = userNote,
                    isBookmarked = isBookmarked,
                    customLabel = customLabel,
                    isNoteSpoiler = isNoteSpoiler
                )
                val current = repository.getMediaByIdOnce(targetMediaId)
                if (PreferenceManager.cachedTrackerAutoPushEnabled &&
                    current != null &&
                    (current.mediaType == MediaType.SHOW || current.mediaType == MediaType.ANIME)
                ) {
                    trackerSyncEngine?.pushEpisodeRatingToMdblist(current, seasonNumber, episodeNumber, userRating)
                    trackerSyncEngine?.pushEpisodeRatingToTrakt(current, seasonNumber, episodeNumber, userRating)
                }
            } else if (activePreview != null) {
                val key = previewMetaKey(activePreview)
                val existing = previewMetaCache[key].orEmpty().toMutableMap()
                val prev = existing[seasonNumber to episodeNumber]
                existing[seasonNumber to episodeNumber] = EpisodeProgressEntity(
                    mediaId = -1L,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    isWatched = prev?.isWatched ?: false,
                    watchedAtMs = prev?.watchedAtMs,
                    userRating = userRating,
                    userNote = userNote?.trim()?.takeIf { it.isNotBlank() },
                    isNoteSpoiler = isNoteSpoiler ?: prev?.isNoteSpoiler ?: false,
                    isBookmarked = isBookmarked,
                    customLabel = customLabel?.trim()?.takeIf { it.isNotBlank() }
                )
                previewMetaCache[key] = existing
                _previewEpisodeMeta.value = existing
            }
        }
    }

    fun shareEpisodeCommentToTrakt(
        seasonNumber: Int,
        episodeNumber: Int,
        comment: String,
        spoiler: Boolean,
        onResult: (String) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val targetId = _mediaId.value
            val current = if (targetId > 0L) repository.getMediaByIdOnce(targetId) else _previewItem.value
            if (current == null) {
                withContext(Dispatchers.Main) { onResult("Could not load entry") }
                return@launch
            }
            val outcome = trackerSyncEngine?.pushEpisodeCommentToTrakt(current, seasonNumber, episodeNumber, comment, spoiler)
            val msg = outcome?.message ?: "Trakt sync unavailable"
            withContext(Dispatchers.Main) { onResult(msg) }
        }
    }

    fun syncSingleEpisodeRatingNow(
        seasonNumber: Int,
        episodeNumber: Int,
        rating: Float?,
        onResult: (String) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val targetId = _mediaId.value
            val current = if (targetId > 0L) repository.getMediaByIdOnce(targetId) else _previewItem.value
            if (current == null) {
                withContext(Dispatchers.Main) { onResult("Could not load entry") }
                return@launch
            }
            val engine = trackerSyncEngine
            if (engine == null) {
                withContext(Dispatchers.Main) { onResult("Sync engine unavailable") }
                return@launch
            }
            val succeeded = mutableListOf<String>()
            val failed = mutableListOf<String>()
            val traktRes = engine.pushEpisodeRatingToTrakt(current, seasonNumber, episodeNumber, rating)
            if (traktRes.success) {
                succeeded.add("Trakt")
            } else if (!traktRes.message.contains("not signed in", ignoreCase = true) &&
                !traktRes.message.contains("not applicable", ignoreCase = true)
            ) {
                failed.add("Trakt: ${traktRes.message}")
            }
            val mdbEnabled = com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistTrackerEnabled &&
                com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistApiKey.isNotBlank()
            if (mdbEnabled) {
                val mdbOk = engine.pushEpisodeRatingToMdblist(current, seasonNumber, episodeNumber, rating)
                if (mdbOk) succeeded.add("MDBList")
                else failed.add("MDBList: could not sync episode rating")
            }
            val msg = when {
                succeeded.isNotEmpty() -> "Synced episode rating to ${succeeded.joinToString(" · ")}"
                failed.isNotEmpty() -> failed.first()
                else -> "Connect Trakt or MDBList in Tracker Accounts first"
            }
            withContext(Dispatchers.Main) { onResult(msg) }
        }
    }

    fun loadRanobeBookDetail(bookId: Long, adjacentBookIds: List<Long> = emptyList()) {
        if (bookId <= 0L) return
        enrichmentRepository.getCachedRanobeBookDetail(bookId)?.let { cached ->
            _ranobeBookDetails.update { it + (bookId to cached) }
            applyRanobeBookRatingToEpisodes(bookId, cached.ratingScore)
        }
        viewModelScope.launch(Dispatchers.IO) {
            val detail = enrichmentRepository.fetchRanobeDbBookDetails(bookId)
            if (detail != null) {
                _ranobeBookDetails.update { it + (bookId to detail) }
                applyRanobeBookRatingToEpisodes(bookId, detail.ratingScore)
            }
            adjacentBookIds.filter { it > 0L && it != bookId }.distinct().take(2).forEach { adjId ->
                if (enrichmentRepository.getCachedRanobeBookDetail(adjId) == null) {
                    val adjDetail = enrichmentRepository.fetchRanobeDbBookDetails(adjId)
                    if (adjDetail != null) {
                        _ranobeBookDetails.update { it + (adjId to adjDetail) }
                        applyRanobeBookRatingToEpisodes(adjId, adjDetail.ratingScore)
                    }
                }
            }
        }
    }

    private fun applyRanobeBookRatingToEpisodes(bookId: Long, score: Float?) {
        if (score == null || score <= 0f) return
        _realEpisodes.update { list ->
            var changed = false
            val updated = list.map { ep ->
                if (ep.ranobeBookId == bookId && ep.voteAverage != score) {
                    changed = true
                    ep.copy(voteAverage = score)
                } else ep
            }
            if (changed) updated else list
        }
        _episodesBySeason.update { map ->
            var changed = false
            val updated = map.mapValues { (_, eps) ->
                eps.map { ep ->
                    if (ep.ranobeBookId == bookId && ep.voteAverage != score) {
                        changed = true
                        ep.copy(voteAverage = score)
                    } else ep
                }
            }
            if (changed) updated else map
        }
    }

    private fun openPreviewInternal(previewEntity: MediaItemEntity) {
        recommendationFetchJob?.cancel()
        seriesFetchJob?.cancel()
        discussionFetchJob?.cancel()
        enrichmentFetchJob?.cancel()

        skipTransitionArmForId = -1L
        lastLoadedLibraryId = -1L
        loadedAuxKeys.clear()
        hydratedLinkedSeasonKeys.clear()
        activeSeriesFetchKey = null
        rootAniListId = null
        allSeasonCommentsCache.clear()

        beginTransitionLoadingIfUncached(previewEntity)
        val cachedAux = resolveAuxCache(previewEntity.id, previewEntity)
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val previewLogo = previewEntity.clearartUrl?.takeIf {
            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }
        replaceAuxStateForTarget(cachedAux, previewLogo, previewEntity, previewEntity.id)
        syncPreviewEpisodeMeta(previewEntity)
        _previewStack.update { it + previewEntity }
        _previewItem.value = previewEntity
        loadRecommendationsAndReviews(previewEntity)
        maybeEnrich(previewEntity, force = true)
    }

    fun closePreview(): Boolean {
        activeTransitionGen += 1L
        finishTransitionLoading(triggerReveal = false)
        if (_previewStack.value.isEmpty() && _previewItem.value == null && EphemeralPreviewHolder.previewItem == null) {
            return false
        }
        if (_previewStack.value.size > 1) {
            recommendationFetchJob?.cancel()
            seriesFetchJob?.cancel()
            discussionFetchJob?.cancel()
            enrichmentFetchJob?.cancel()
            loadedAuxKeys.clear()
            activeSeriesFetchKey = null
            rootAniListId = null
            allSeasonCommentsCache.clear()

            _previewStack.update { it.dropLast(1) }
            val newTop = _previewStack.value.last()
            val cachedAux = resolveAuxCache(newTop.id, newTop)
            val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
            val topLogo = newTop.clearartUrl?.takeIf {
                !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
            }
            replaceAuxStateForTarget(cachedAux, topLogo, newTop, newTop.id)
            _previewItem.value = newTop
            syncPreviewEpisodeMeta(newTop)
            loadRecommendationsAndReviews(newTop)
            maybeEnrich(newTop)
            return true
        }
        val currentId = _mediaId.value
        if (currentId > 0L) {
            recommendationFetchJob?.cancel()
            seriesFetchJob?.cancel()
            discussionFetchJob?.cancel()
            enrichmentFetchJob?.cancel()

            skipTransitionArmForId = currentId
            lastLoadedLibraryId = currentId
            loadedAuxKeys.clear()
            activeSeriesFetchKey = null
            rootAniListId = null
            allSeasonCommentsCache.clear()

            val targetItem = latestRoomItemCache[currentId]
            val cachedAux = resolveAuxCache(currentId, targetItem)
            val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
            val targetLogo = targetItem?.clearartUrl?.takeIf {
                !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
            }

            _previewStack.value = emptyList()
            _previewItem.value = null
            EphemeralPreviewHolder.previewItem = null
            syncPreviewEpisodeMeta(null)
            replaceAuxStateForTarget(cachedAux, targetLogo, targetItem, currentId)
            viewModelScope.launch(Dispatchers.IO) {
                val item = targetItem ?: repository.getMediaById(currentId).firstOrNull()
                if (item != null && _previewItem.value == null && _mediaId.value == currentId) {
                    withContext(Dispatchers.Main.immediate) {
                        onLibraryItemReady(item)
                    }
                }
            }
            return true
        }
        // Root ephemeral preview: keep _previewItem intact during NavHost popExitTransition so screen never flashes black
        EphemeralPreviewHolder.previewItem = null
        _previewStack.value = emptyList()
        return false
    }

    fun clearAllPreviews() {
        activeTransitionGen += 1L
        finishTransitionLoading(triggerReveal = false)
        recommendationFetchJob?.cancel()
        seriesFetchJob?.cancel()
        discussionFetchJob?.cancel()
        enrichmentFetchJob?.cancel()
        scrollOffsetStack.clear()
        EphemeralPreviewHolder.previewItem = null
        _previewStack.value = emptyList()
        if (_mediaId.value > 0L) {
            _previewItem.value = null
        }
        syncPreviewEpisodeMeta(null)
    }

    override fun onCleared() {
        super.onCleared()
        EphemeralPreviewHolder.previewItem = null
        _previewStack.value = emptyList()
    }

    fun addToLibrary(item: MediaItemEntity, onAdded: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val healedCover = com.omnitrack.app.data.artwork.CoverAutoHealManager.lookupHealedUrl(
                url1 = item.customCoverPath,
                url2 = item.coverUrl,
                itemKey = com.omnitrack.app.data.artwork.CoverAutoHealManager.itemKeyForEntity(item)
            )
            val resolvedItem = if (!healedCover.isNullOrBlank()) {
                val updateCustom = !item.customCoverPath.isNullOrBlank() &&
                    (item.customCoverPath == item.coverUrl ||
                        com.omnitrack.app.data.artwork.CoverAutoHealManager.lookupHealedUrl(url1 = item.customCoverPath) == healedCover)
                item.copy(
                    coverUrl = healedCover,
                    customCoverPath = if (updateCustom) healedCover else item.customCoverPath
                )
            } else item
            val isWebFic = resolvedItem.mediaType == MediaType.FANFICTION || !resolvedItem.fanficSourceUrl.isNullOrBlank()
            val existing = if (isWebFic) {
                repository.findExistingMedia(
                    fanficWorkId = resolvedItem.fanficWorkId,
                    fanficSourceUrl = resolvedItem.fanficSourceUrl,
                    title = resolvedItem.title,
                    mediaType = resolvedItem.mediaType
                )
            } else null
            val newId = existing?.id?.takeIf { it > 0L } ?: repository.insertMedia(resolvedItem.copy(id = 0L))
            if (isWebFic && newId > 0L) {
                val previewChaps = _fanficAuxState.value.previewChapters
                if (previewChaps.isNotEmpty()) {
                    repository.upsertFanficChaptersPreservingReadState(newId, previewChaps.map { it.copy(mediaId = newId) })
                }
            }
            if (newId > 0L) {
                val prefs = preferenceManager
                    ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
                if (!PreferenceManager.cachedTrackerAutoBindEnabled) {
                    runCatching { prefs?.markAllTrackersUnbound(newId) }
                }
                if (existing == null && prefs != null) {
                    val defCat = prefs.chimanewLibrarySettings.firstOrNull()?.defaultCategoryId
                    if (defCat != null && defCat > 0L) {
                        prefs.setMediaCategories(newId, setOf(defCat))
                    }
                }
                val savedItem = (existing ?: resolvedItem).copy(id = newId)
                latestRoomItemCache[newId] = savedItem
                val prevKey = DetailAuxMemoryCache.getCacheKey(item)
                val tmdbKey = item.tmdbId?.let {
                    DetailAuxMemoryCache.getTmdbCacheKey(if (item.mediaType == MediaType.MOVIE) "movie" else "tv", it)
                }
                val cachedAux = (prevKey?.let { DetailAuxMemoryCache.cache[it] })
                    ?: (tmdbKey?.let { DetailAuxMemoryCache.cache[it] })
                DetailAuxMemoryCache.getCacheKey(newId)?.let { idKey ->
                    if (cachedAux != null) DetailAuxMemoryCache.cache[idKey] = cachedAux
                }
                if (_realSeasons.value.isNotEmpty() || _realEpisodes.value.isNotEmpty() || seriesFetchJob?.isActive == true) {
                    activeSeriesFetchKey = "${savedItem.mediaType}_$newId"
                }
                skipTransitionArmForId = newId
                lastLoadedLibraryId = newId
                loadedAuxKeys.add("${newId}_${savedItem.anilistId}_${savedItem.tmdbId}_${savedItem.title}")
                val previewEnrichKey = "preview_${item.mediaType}_${item.anilistId ?: item.tmdbId ?: item.title}"
                if (enrichedKeys.contains(previewEnrichKey)) {
                    enrichedKeys.add("id_$newId")
                }
                finishTransitionLoading(triggerReveal = false)
            }
            _mediaId.value = newId
            EphemeralPreviewHolder.previewItem = null
            _previewStack.value = emptyList()
            _previewItem.value = null
            if (newId > 0L) {
                onAdded(newId)
            }
        }
    }

    private var recommendationFetchJob: kotlinx.coroutines.Job? = null
    private var seriesFetchJob: kotlinx.coroutines.Job? = null

    private fun loadRecommendationsAndReviews(item: MediaItemEntity, force: Boolean = false) {
        if (item.isCustomEntry && !force) {
            if (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) {
                populateLocalCustomSeries(item)
            }
            val gen = activeTransitionGen
            markTransitionAuxReady(gen)
            markTransitionSeriesReady(gen)
            return
        }
        if (_activeDiscussionAniListId.value == null) {
            _discussionComments.value = emptyList()
        }
        if (item.anilistId != null && item.anilistId > 0 && _activeDiscussionAniListId.value == null) {
            loadDiscussionComments(item.anilistId)
        }
        val isShowOrAnime = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME
        val isMangaSeries = item.mediaType == MediaType.MANGA
        val isNovelSeries = item.mediaType == MediaType.NOVEL

        if (isShowOrAnime || isMangaSeries || isNovelSeries) {
            val seriesKey = "${item.mediaType}_${item.id.takeIf { it > 0 } ?: item.anilistId ?: item.malId ?: item.tmdbId ?: "${item.platform ?: ""}_${item.title.lowercase().trim()}"}"
            val alreadyActiveOrLoaded = activeSeriesFetchKey == seriesKey &&
                (seriesFetchJob?.isActive == true || (_realSeasons.value.isNotEmpty() && _realEpisodes.value.isNotEmpty()))
            if (!alreadyActiveOrLoaded) {
                activeSeriesFetchKey = seriesKey
                when {
                    isMangaSeries -> launchMangaSeriesFetch(item, allowCustomOnline = force)
                    isNovelSeries -> launchNovelSeriesFetch(item, allowCustomOnline = force)
                    else -> launchSeriesFetch(item)
                }
            }
        }

        val cacheKey = DetailAuxMemoryCache.getCacheKey(item)
        val allowTmdbAuxKey = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE ||
            (item.mediaType == MediaType.ANIME && (item.anilistId == null || item.anilistId <= 0L))
        val itemTmdbKey = if (allowTmdbAuxKey) {
            item.tmdbId?.let { DetailAuxMemoryCache.getTmdbCacheKey(if (item.mediaType == MediaType.MOVIE) "movie" else "tv", it) }
        } else null
        val idKey = if (item.id > 0L) DetailAuxMemoryCache.getCacheKey(item.id) else null

        // 1. Instant 0ms Memory Cache Hit
        val existingCached = (cacheKey?.let { DetailAuxMemoryCache.cache[it] })
            ?: (itemTmdbKey?.let { DetailAuxMemoryCache.cache[it] })
            ?: (idKey?.let { DetailAuxMemoryCache.cache[it] })

        // Reset or populate hero clear logo immediately so previous entry logo never sticks
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val isAllowedLogo = existingCached?.heroClearLogoUrl?.takeIf {
            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        } ?: item.clearartUrl?.takeIf {
            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }
        _heroClearLogoUrl.value = isAllowedLogo

        if (existingCached != null) {
            if (existingCached.recommendations.isNotEmpty()) _recommendations.value = existingCached.recommendations
            if (existingCached.reviews.isNotEmpty()) _reviews.value = existingCached.reviews
            if (existingCached.cast.isNotEmpty()) _cast.value = existingCached.cast
            if (existingCached.trailers.isNotEmpty()) _trailers.value = existingCached.trailers
            if (existingCached.companies.isNotEmpty()) _companies.value = existingCached.companies
            if (existingCached.collectionName != null) {
                _collectionName.value = existingCached.collectionName
                _collectionItems.value = existingCached.collectionItems
            }
            if (existingCached.englishTitle != null) _englishTitle.value = existingCached.englishTitle
            if (existingCached.romajiTitle != null) _romajiTitle.value = existingCached.romajiTitle
            if (existingCached.seasonAniListIds.isNotEmpty()) _seasonAniListIds.value = existingCached.seasonAniListIds
            if (existingCached.synonyms.isNotEmpty()) _synonyms.value = existingCached.synonyms
            if (existingCached.tags.isNotEmpty()) _tags.value = existingCached.tags
            _popularity.value = existingCached.popularity
            _favourites.value = existingCached.favourites
            _durationMinutes.value = existingCached.durationMinutes
            _vnDetailMeta.value = existingCached.vnDetailMeta
            _gameDetailMeta.value = existingCached.gameDetailMeta
            if ((item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME) && existingCached.vnDiscussionComments.isNotEmpty()) {
                _discussionComments.value = existingCached.vnDiscussionComments
            }
        }

        val auxGen = activeTransitionGen
        recommendationFetchJob?.cancel()
        recommendationFetchJob = viewModelScope.launch(Dispatchers.IO) {
            fun isStillCurrentItem(): Boolean {
                if (!isActive) return false
                return if (item.id > 0L) {
                    _previewItem.value == null && _mediaId.value == item.id
                } else {
                    val cur = _previewItem.value
                    cur != null && cur.id == item.id && cur.title == item.title && cur.mediaType == item.mediaType
                }
            }
            try {
            if (!_isTransitionLoading.value) {
                delay(250) // Let navigation entrance transition finish smoothly at locked 120 FPS
            }
            if (!isStillCurrentItem()) return@launch

            val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?: PreferenceManager.cachedTmdbApiKey.trim()
            val recs = mutableListOf<RecommendationItem>()
            val revs = mutableListOf<CommunityReview>()
            val castMembers = mutableListOf<CastMember>()
            val trailerList = mutableListOf<MediaTrailer>()
            val compList = mutableListOf<NetworkProductionCompany>()
            var fetchedCollName: String? = null
            var fetchedCollParts: List<RecommendationItem> = emptyList()

            existingCached?.let {
                if (!isStillCurrentItem()) return@launch
                recs.addAll(it.recommendations)
                revs.addAll(it.reviews)
                castMembers.addAll(it.cast)
                trailerList.addAll(it.trailers)
                compList.addAll(it.companies)
                fetchedCollName = it.collectionName
                fetchedCollParts = it.collectionItems
                if (it.animeCharacters.isNotEmpty()) _animeCharacters.value = it.animeCharacters
                if (it.animeStaff.isNotEmpty()) _animeStaff.value = it.animeStaff
                if (it.animeRelations.isNotEmpty()) _animeRelations.value = it.animeRelations
                if (it.animeAiring != null) _animeAiring.value = it.animeAiring
                if (it.nextAiringEpisode != null) _nextAiringEpisode.value = it.nextAiringEpisode
                if (it.englishTitle != null) _englishTitle.value = it.englishTitle
                if (it.romajiTitle != null) _romajiTitle.value = it.romajiTitle
                if (it.seasonAniListIds.isNotEmpty()) _seasonAniListIds.value = it.seasonAniListIds
                if (it.synonyms.isNotEmpty()) _synonyms.value = it.synonyms
                if (it.tags.isNotEmpty()) _tags.value = it.tags
                _popularity.value = it.popularity
                _favourites.value = it.favourites
                _durationMinutes.value = it.durationMinutes
                if (it.format != null) _format.value = it.format
                if (it.season != null) _season.value = it.season
                if (it.seasonYear != null) _seasonYear.value = it.seasonYear
                if (it.source != null) _source.value = it.source
                if (it.countryOfOrigin != null) _countryOfOrigin.value = it.countryOfOrigin
                if (it.startDate != null) _startDate.value = it.startDate
                if (it.endDate != null) _endDate.value = it.endDate
                if (it.externalLinks.isNotEmpty()) _externalLinks.value = it.externalLinks
                if (it.seasonMalIds.isNotEmpty()) _seasonMalIds.value = it.seasonMalIds
                if (it.heroClearLogoUrl != null && !(_heroClearLogoUrl.value?.contains("images.metahub.space", ignoreCase = true) == true && it.heroClearLogoUrl.contains("image.tmdb.org", ignoreCase = true))) {
                    _heroClearLogoUrl.value = it.heroClearLogoUrl
                }
                _isMangaSeasonGrouped.value = it.isMangaSeasonGrouped
                _novelDetailMeta.value = it.novelDetailMeta
                _vnDetailMeta.value = it.vnDetailMeta
                _gameDetailMeta.value = it.gameDetailMeta
                _bookDetailMeta.value = it.bookDetailMeta
                if ((item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME || item.mediaType == MediaType.BOOK) && it.vnDiscussionComments.isNotEmpty()) {
                    _discussionComments.value = it.vnDiscussionComments
                }
            }

            fun persistAuxCache() {
                if (!isStillCurrentItem()) return
                val aliasCandidate = com.omnitrack.app.data.search.mergeSearchAliases(
                    item.searchAliases,
                    item.title,
                    item.nativeTitle,
                    _englishTitle.value,
                    _romajiTitle.value,
                    *_synonyms.value.toTypedArray()
                )
                val resolvedEngForLibrary = _englishTitle.value?.trim()?.takeIf { it.isNotBlank() }
                val resolvedRomajiForLibrary = _romajiTitle.value?.trim()
                val shouldUpdateLibraryTitle =
                    _preferredTitleLanguage.value == PreferredTitleLanguage.ENGLISH &&
                        resolvedEngForLibrary != null &&
                        !item.title.equals(resolvedEngForLibrary, ignoreCase = true) &&
                        (
                            (resolvedRomajiForLibrary != null && item.title.equals(resolvedRomajiForLibrary, ignoreCase = true)) ||
                                (!item.nativeTitle.isNullOrBlank() && item.title.equals(item.nativeTitle, ignoreCase = true)) ||
                                item.title.contains("-")
                            )
                if (item.id > 0L && ((!aliasCandidate.isNullOrBlank() && aliasCandidate != item.searchAliases) || shouldUpdateLibraryTitle)) {
                    viewModelScope.launch(Dispatchers.IO) {
                        val latest = repository.getMediaByIdOnce(item.id) ?: return@launch
                        val merged = com.omnitrack.app.data.search.mergeSearchAliases(
                            latest.searchAliases,
                            aliasCandidate,
                            latest.title
                        )
                        val nextTitle = if (
                            shouldUpdateLibraryTitle &&
                            resolvedEngForLibrary != null &&
                            !latest.title.equals(resolvedEngForLibrary, ignoreCase = true)
                        ) {
                            resolvedEngForLibrary
                        } else {
                            latest.title
                        }
                        if (merged != latest.searchAliases || nextTitle != latest.title) {
                            repository.updateMedia(latest.copy(title = nextTitle, searchAliases = merged))
                        }
                    }
                }
                val aux = CachedDetailAux(
                    recommendations = _recommendations.value,
                    reviews = _reviews.value,
                    cast = _cast.value,
                    trailers = _trailers.value,
                    companies = _companies.value,
                    collectionName = _collectionName.value,
                    collectionItems = _collectionItems.value,
                    nextAiringEpisode = _nextAiringEpisode.value,
                    animeCharacters = _animeCharacters.value,
                    animeStaff = _animeStaff.value,
                    animeRelations = _animeRelations.value,
                    animeAiring = _animeAiring.value,
                    englishTitle = _englishTitle.value,
                    romajiTitle = _romajiTitle.value,
                    seasonAniListIds = _seasonAniListIds.value,
                    synonyms = _synonyms.value,
                    tags = _tags.value,
                    popularity = _popularity.value,
                    favourites = _favourites.value,
                    durationMinutes = _durationMinutes.value,
                    format = _format.value,
                    season = _season.value,
                    seasonYear = _seasonYear.value,
                    source = _source.value,
                    countryOfOrigin = _countryOfOrigin.value,
                    startDate = _startDate.value,
                    endDate = _endDate.value,
                    externalLinks = _externalLinks.value,
                    seasonMalIds = _seasonMalIds.value,
                    heroClearLogoUrl = _heroClearLogoUrl.value,
                    isMangaSeasonGrouped = _isMangaSeasonGrouped.value,
                    novelDetailMeta = _novelDetailMeta.value,
                    vnDetailMeta = _vnDetailMeta.value,
                    gameDetailMeta = _gameDetailMeta.value,
                    bookDetailMeta = _bookDetailMeta.value,
                    comicDetailMeta = _comicDetailMeta.value,
                    vnDiscussionComments = if (item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME || item.mediaType == MediaType.BOOK || item.mediaType == MediaType.COMIC) _discussionComments.value else emptyList()
                )
                if (!isStillCurrentItem()) return
                if (cacheKey != null) DetailAuxMemoryCache.cache[cacheKey] = aux
                if (itemTmdbKey != null) DetailAuxMemoryCache.cache[itemTmdbKey] = aux
                if (idKey != null) DetailAuxMemoryCache.cache[idKey] = aux
            }

            if (item.mediaType == MediaType.VISUAL_NOVEL) {
                loadVisualNovelAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
                return@launch
            }
            if (item.mediaType == MediaType.GAME) {
                loadGameAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
                return@launch
            }
            if (item.mediaType == MediaType.BOOK) {
                loadBookAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
                return@launch
            }
            if (item.mediaType == MediaType.COMIC) {
                loadComicAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
                return@launch
            }
            if (item.mediaType == MediaType.FANFICTION ||
                (item.mediaType == MediaType.NOVEL && !item.fanficSourceUrl.isNullOrBlank())
            ) {
                loadFanficAux(item, auxGen, ::isStillCurrentItem, ::persistAuxCache)
                return@launch
            }
            if (item.tmdbId != null) {
                val (collName, collParts) = loadTmdbAux(
                    item = item,
                    tmdbKey = tmdbKey,
                    recs = recs,
                    revs = revs,
                    castMembers = castMembers,
                    trailerList = trailerList,
                    compList = compList,
                    initialCollName = fetchedCollName,
                    initialCollParts = fetchedCollParts,
                    isStillCurrentItem = ::isStillCurrentItem,
                    persistAuxCache = ::persistAuxCache
                )
                fetchedCollName = collName
                fetchedCollParts = collParts
            }
            loadAniListAndRemainingAux(
                item = item,
                auxGen = auxGen,
                tmdbKey = tmdbKey,
                recs = recs,
                revs = revs,
                castMembers = castMembers,
                trailerList = trailerList,
                compList = compList,
                fetchedCollName = fetchedCollName,
                fetchedCollParts = fetchedCollParts,
                isStillCurrentItem = ::isStillCurrentItem,
                persistAuxCache = ::persistAuxCache
            )
            } finally {
                markTransitionAuxReady(auxGen)
            }
        }
    }

    private suspend fun loadVisualNovelAux(
        item: MediaItemEntity,
        auxGen: Long,
        isStillCurrentItem: () -> Boolean,
        persistAuxCache: () -> Unit
    ) {
            val sgdbKey = preferenceManager?.steamGridDbApiKey?.firstOrNull()?.ifBlank { null }
            val igdbClientId = preferenceManager?.igdbClientId?.firstOrNull()?.ifBlank { null }
            val igdbClientSecret = preferenceManager?.igdbClientSecret?.firstOrNull()?.ifBlank { null }
            val vnData = visualNovelEnrichmentSource.fetchFullVisualNovelData(
                item = item,
                steamGridDbApiKey = sgdbKey,
                igdbClientId = igdbClientId,
                igdbClientSecret = igdbClientSecret
            )
            if (!isStillCurrentItem()) return
            if (vnData != null) {
                _vnDetailMeta.value = vnData.vnDetailMeta
                _animeCharacters.value = vnData.characters
                _animeStaff.value = vnData.staff
                _animeRelations.value = vnData.relations
                _companies.value = vnData.companies
                _tags.value = vnData.tags
                _synonyms.value = vnData.synonyms
                _externalLinks.value = vnData.externalLinks
                _trailers.value = vnData.trailers
                if (vnData.discussionComments.isNotEmpty()) {
                    _discussionComments.value = vnData.discussionComments
                }
                vnData.englishTitle?.let { _englishTitle.value = it }
                vnData.romajiTitle?.let { _romajiTitle.value = it }
                vnData.originCountry?.let { _countryOfOrigin.value = it }
                vnData.startDate?.let { _startDate.value = it }
                vnData.runtimeMinutes?.let { _durationMinutes.value = it }
                _format.value = "VISUAL_NOVEL"
                if (vnData.bangumiScore != null) {
                    _novelDetailMeta.value = _novelDetailMeta.value.copy(bangumiScore = vnData.bangumiScore)
                }
                persistHeroMultiRatings(
                    item,
                    CachedMultiRatings(
                        vndbScore = vnData.vnDetailMeta.vndbScore,
                        steamPositivePct = vnData.vnDetailMeta.steamPositivePct,
                        bangumiScore = vnData.bangumiScore,
                        metacriticScore = vnData.metacriticScore
                    )
                )
                if (!vnData.clearLogoUrl.isNullOrBlank()) {
                    EnrichmentRepository.putCachedClearart(item, vnData.clearLogoUrl)
                    _heroClearLogoUrl.value = vnData.clearLogoUrl
                }

                val prefLang = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                val preferredTitle = when (prefLang) {
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH ->
                        vnData.englishTitle ?: vnData.romajiTitle ?: vnData.nativeTitle
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI ->
                        vnData.romajiTitle ?: vnData.englishTitle ?: vnData.nativeTitle
                    com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE ->
                        vnData.nativeTitle ?: vnData.romajiTitle ?: vnData.englishTitle
                }
                val knownTitles = listOfNotNull(vnData.englishTitle, vnData.romajiTitle, vnData.nativeTitle)
                fun resolveUpdatedTitle(currentTitle: String): String {
                    val trimmed = currentTitle.trim()
                    return if (preferredTitle != null && knownTitles.any { it.equals(trimmed, ignoreCase = true) }) {
                        preferredTitle
                    } else currentTitle
                }

                if (item.id > 0L) {
                    val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                    val excluded = latest.excludedArtSet()
                    val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
                    val allowedVnBanner = vnData.bannerUrl?.takeUnless {
                        isArtSourceExcluded(it, excluded, "VNDB") || ArtworkModelResolver.isAutoScreenshotUrl(it)
                    }
                    val hasStaleAutoShotBanner = latest.customBannerPath.isNullOrBlank() &&
                        ArtworkModelResolver.isAutoScreenshotUrl(latest.bannerUrl)
                    val shouldUpgradeBanner = !bannerDisabled && latest.customBannerPath.isNullOrBlank() && (
                        (allowedVnBanner != null && (latest.bannerUrl.isNullOrBlank() || hasStaleAutoShotBanner)) ||
                            hasStaleAutoShotBanner
                        )
                    val allowAutoBindVn = PreferenceManager.cachedTrackerAutoBindEnabled
                    val updated = latest.copy(
                        title = resolveUpdatedTitle(latest.title),
                        vndbId = if (allowAutoBindVn) (vnData.resolvedVndbId ?: latest.vndbId) else latest.vndbId,
                        bangumiId = if (allowAutoBindVn) (vnData.resolvedBangumiId ?: latest.bangumiId) else latest.bangumiId,
                        nativeTitle = latest.nativeTitle ?: vnData.nativeTitle,
                        originCountry = vnData.originCountry ?: latest.originCountry,
                        runtimeMinutes = vnData.runtimeMinutes ?: latest.runtimeMinutes,
                        contentRating = vnData.contentRating ?: latest.contentRating,
                        releaseYear = vnData.releaseYear ?: latest.releaseYear,
                        airStatus = vnData.airStatus ?: latest.airStatus,
                        studioOrNetwork = vnData.studioOrNetwork ?: latest.studioOrNetwork,
                        platforms = vnData.platformsSummary ?: latest.platforms,
                        clearartUrl = vnData.clearLogoUrl ?: latest.clearartUrl,
                        communityScore = vnData.communityScore ?: latest.communityScore,
                        metacriticScore = vnData.metacriticScore ?: latest.metacriticScore,
                        synopsis = latest.synopsis?.takeIf { it.isNotBlank() } ?: vnData.synopsis,
                        bannerUrl = if (shouldUpgradeBanner) allowedVnBanner else latest.bannerUrl
                    )
                    if (isStillCurrentItem() && updated != latest) {
                        repository.updateMedia(updated)
                    }
                    if (isStillCurrentItem()) {
                        autoSeedVnRoutesIfEmpty(latest.id, vnData.characters)
                    }
                } else if (isStillCurrentItem()) {
                    val currentPreview = _previewItem.value
                    if (currentPreview != null) {
                        val cleanPreviewVnBanner = vnData.bannerUrl?.takeUnless {
                            ArtworkModelResolver.isAutoScreenshotUrl(it)
                        }
                        val previewHasStaleAutoShot = currentPreview.customBannerPath.isNullOrBlank() &&
                            ArtworkModelResolver.isAutoScreenshotUrl(currentPreview.bannerUrl)
                        val shouldUpgradePreviewBanner = currentPreview.customBannerPath.isNullOrBlank() && (
                            (cleanPreviewVnBanner != null && (currentPreview.bannerUrl.isNullOrBlank() || previewHasStaleAutoShot)) ||
                                previewHasStaleAutoShot
                            )
                        val allowAutoBindVnPrev = PreferenceManager.cachedTrackerAutoBindEnabled
                        val updatedPreview = currentPreview.copy(
                            title = resolveUpdatedTitle(currentPreview.title),
                            vndbId = if (allowAutoBindVnPrev) (vnData.resolvedVndbId ?: currentPreview.vndbId) else currentPreview.vndbId,
                            bangumiId = if (allowAutoBindVnPrev) (vnData.resolvedBangumiId ?: currentPreview.bangumiId) else currentPreview.bangumiId,
                            nativeTitle = currentPreview.nativeTitle ?: vnData.nativeTitle,
                            originCountry = vnData.originCountry ?: currentPreview.originCountry,
                            runtimeMinutes = vnData.runtimeMinutes ?: currentPreview.runtimeMinutes,
                            contentRating = vnData.contentRating ?: currentPreview.contentRating,
                            releaseYear = vnData.releaseYear ?: currentPreview.releaseYear,
                            airStatus = vnData.airStatus ?: currentPreview.airStatus,
                            studioOrNetwork = vnData.studioOrNetwork ?: currentPreview.studioOrNetwork,
                            platforms = vnData.platformsSummary ?: currentPreview.platforms,
                            clearartUrl = vnData.clearLogoUrl ?: currentPreview.clearartUrl,
                            communityScore = vnData.communityScore ?: currentPreview.communityScore,
                            metacriticScore = vnData.metacriticScore ?: currentPreview.metacriticScore,
                            synopsis = currentPreview.synopsis?.takeIf { it.isNotBlank() } ?: vnData.synopsis,
                            bannerUrl = if (shouldUpgradePreviewBanner) cleanPreviewVnBanner else currentPreview.bannerUrl
                        )
                        _previewItem.value = updatedPreview
                        _previewStack.update { stack ->
                            if (stack.isNotEmpty()) stack.dropLast(1) + updatedPreview else listOf(updatedPreview)
                        }
                    }
                }
            }
            markTransitionAuxReady(auxGen)
            persistAuxCache()
            return
    }

    private suspend fun loadGameAux(
        item: MediaItemEntity,
        auxGen: Long,
        isStillCurrentItem: () -> Boolean,
        persistAuxCache: () -> Unit
    ) {
            val igdbClientId = preferenceManager?.igdbClientId?.firstOrNull()?.ifBlank { null }
                ?: PreferenceManager.cachedIgdbClientId.ifBlank { null }
            val igdbClientSecret = preferenceManager?.igdbClientSecret?.firstOrNull()?.ifBlank { null }
                ?: PreferenceManager.cachedIgdbClientSecret.ifBlank { null }
            val sgdbKey = preferenceManager?.steamGridDbApiKey?.firstOrNull()?.ifBlank { null }
                ?: PreferenceManager.cachedSteamGridDbApiKey.ifBlank { null }
            val tokens = trackerTokenManager?.tokens?.firstOrNull()
            val steamApiKey = tokens?.steamApiKey?.ifBlank { null }
            val rawSteamId64 = tokens?.steamId64?.ifBlank { null }
            val steamId64 = if (steamApiKey != null && rawSteamId64 != null) {
                com.omnitrack.app.data.sync.TrackerAccountVerifier.resolveSteamId(rawSteamId64, steamApiKey) ?: rawSteamId64
            } else null

            val gameData = gameEnrichmentSource.fetchFullGameData(
                item = item,
                igdbClientId = igdbClientId,
                igdbClientSecret = igdbClientSecret,
                steamGridDbApiKey = sgdbKey,
                steamApiKey = steamApiKey,
                steamId64 = steamId64
            )
            if (!isStillCurrentItem()) return

            if (gameData != null) {
                _gameDetailMeta.value = gameData.gameDetailMeta
                persistHeroMultiRatings(
                    item,
                    CachedMultiRatings(
                        igdbUserScore = gameData.gameDetailMeta.igdbUserRating,
                        igdbCriticScore = gameData.gameDetailMeta.igdbCriticRating,
                        steamPositivePct = gameData.gameDetailMeta.steamPositivePct,
                        metacriticScore = gameData.metacriticScore ?: gameData.gameDetailMeta.metacriticScore,
                        bangumiScore = gameData.gameDetailMeta.bangumiScore
                    )
                )
                _companies.value = gameData.companies
                _animeRelations.value = gameData.relations
                _recommendations.value = gameData.similarGames
                _tags.value = gameData.tags
                _synonyms.value = gameData.synonyms
                _externalLinks.value = gameData.externalLinks
                _trailers.value = gameData.trailers
                gameData.title?.let { _englishTitle.value = it }
                gameData.startDate?.let { _startDate.value = it }
                gameData.runtimeMinutes?.let { _durationMinutes.value = it }
                _format.value = "GAME"
                if (gameData.discussionComments.isNotEmpty()) {
                    _discussionComments.value = gameData.discussionComments
                }
                if (!gameData.clearLogoUrl.isNullOrBlank()) {
                    EnrichmentRepository.putCachedClearart(item, gameData.clearLogoUrl)
                    _heroClearLogoUrl.value = gameData.clearLogoUrl
                }

                if (item.id > 0L) {
                    val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                    val excluded = latest.excludedArtSet()
                    val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
                    val allowedGameBanner = gameData.bannerUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
                    val allowedGameCover = gameData.coverUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
                    val shouldUpgradeBanner = !bannerDisabled && latest.customBannerPath.isNullOrBlank() &&
                        allowedGameBanner != null && (
                        latest.bannerUrl.isNullOrBlank() ||
                            (latest.bannerUrl.contains("header.jpg") && !allowedGameBanner.contains("header.jpg"))
                        )
                    val shouldUpgradeCover = latest.customCoverPath.isNullOrBlank() &&
                        (latest.coverUrl.isBlank() || latest.coverUrl.contains("placeholder")) &&
                        !allowedGameCover.isNullOrBlank()
                    val nextPlaytime = if (gameData.steamPlaytimeHours != null && gameData.steamPlaytimeHours > latest.playtimeHours) {
                        gameData.steamPlaytimeHours
                    } else latest.playtimeHours
                    val nextProgress = maxOf(latest.currentProgress, nextPlaytime)
                    val allowAutoBindGame = PreferenceManager.cachedTrackerAutoBindEnabled
                    val updated = latest.copy(
                        igdbId = if (allowAutoBindGame) (gameData.resolvedIgdbId ?: latest.igdbId) else latest.igdbId,
                        steamAppId = if (allowAutoBindGame) (gameData.resolvedSteamAppId ?: latest.steamAppId) else latest.steamAppId,
                        synopsis = latest.synopsis?.takeIf { it.isNotBlank() } ?: gameData.synopsis,
                        coverUrl = if (shouldUpgradeCover) allowedGameCover!! else latest.coverUrl,
                        bannerUrl = if (shouldUpgradeBanner) (allowedGameBanner ?: latest.bannerUrl) else latest.bannerUrl,
                        clearartUrl = gameData.clearLogoUrl ?: latest.clearartUrl,
                        communityScore = gameData.communityScore ?: latest.communityScore,
                        metacriticScore = gameData.metacriticScore ?: latest.metacriticScore,
                        releaseYear = gameData.releaseYear ?: latest.releaseYear,
                        contentRating = gameData.contentRating ?: latest.contentRating,
                        runtimeMinutes = gameData.runtimeMinutes ?: latest.runtimeMinutes,
                        studioOrNetwork = gameData.studioOrNetwork ?: latest.studioOrNetwork,
                        platforms = latest.platforms?.takeIf { it.isNotBlank() } ?: gameData.platformsSummary,
                        steamAchievementsUnlocked = gameData.gameDetailMeta.achievementsUnlocked ?: latest.steamAchievementsUnlocked,
                        steamAchievementsTotal = gameData.gameDetailMeta.achievementsTotal ?: latest.steamAchievementsTotal,
                        playtimeHours = nextPlaytime,
                        currentProgress = nextProgress
                    )
                    if (isStillCurrentItem() && updated != latest) {
                        repository.updateMedia(updated)
                    }
                    if (isStillCurrentItem()) {
                        autoSeedGameEntriesIfEmpty(latest.id, gameData.gameDetailMeta.expansionSeeds)
                    }
                } else if (isStillCurrentItem()) {
                    val currentPreview = _previewItem.value
                    if (currentPreview != null) {
                        val shouldUpgradePreviewBanner = currentPreview.bannerUrl.isNullOrBlank() ||
                            (currentPreview.bannerUrl.contains("header.jpg") && !gameData.bannerUrl.isNullOrBlank() && !gameData.bannerUrl.contains("header.jpg"))
                        val allowAutoBindGamePrev = PreferenceManager.cachedTrackerAutoBindEnabled
                        val updatedPreview = currentPreview.copy(
                            igdbId = if (allowAutoBindGamePrev) (gameData.resolvedIgdbId ?: currentPreview.igdbId) else currentPreview.igdbId,
                            steamAppId = if (allowAutoBindGamePrev) (gameData.resolvedSteamAppId ?: currentPreview.steamAppId) else currentPreview.steamAppId,
                            synopsis = currentPreview.synopsis?.takeIf { it.isNotBlank() } ?: gameData.synopsis,
                            bannerUrl = if (shouldUpgradePreviewBanner) (gameData.bannerUrl ?: currentPreview.bannerUrl) else currentPreview.bannerUrl,
                            clearartUrl = gameData.clearLogoUrl ?: currentPreview.clearartUrl,
                            communityScore = gameData.communityScore ?: currentPreview.communityScore,
                            metacriticScore = gameData.metacriticScore ?: currentPreview.metacriticScore,
                            releaseYear = gameData.releaseYear ?: currentPreview.releaseYear,
                            contentRating = gameData.contentRating ?: currentPreview.contentRating,
                            runtimeMinutes = gameData.runtimeMinutes ?: currentPreview.runtimeMinutes,
                            studioOrNetwork = gameData.studioOrNetwork ?: currentPreview.studioOrNetwork,
                            platforms = currentPreview.platforms?.takeIf { it.isNotBlank() } ?: gameData.platformsSummary,
                            steamAchievementsUnlocked = gameData.gameDetailMeta.achievementsUnlocked ?: currentPreview.steamAchievementsUnlocked,
                            steamAchievementsTotal = gameData.gameDetailMeta.achievementsTotal ?: currentPreview.steamAchievementsTotal
                        )
                        _previewItem.value = updatedPreview
                        _previewStack.update { stack ->
                            if (stack.isNotEmpty()) stack.dropLast(1) + updatedPreview else listOf(updatedPreview)
                        }
                    }
                }
            }
            markTransitionAuxReady(auxGen)
            persistAuxCache()
            return
    }

    private suspend fun loadBookAux(
        item: MediaItemEntity,
        auxGen: Long,
        isStillCurrentItem: () -> Boolean,
        persistAuxCache: () -> Unit
    ) {
            val effectiveTmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?: PreferenceManager.cachedTmdbApiKey.trim()
            val bookData = bookEnrichmentSource.fetchFullBookData(
                item = item,
                hardcoverToken = com.omnitrack.app.data.sync.TrackerTokenManager.cachedHardcoverToken,
                tmdbApiKey = effectiveTmdbKey
            )
            if (!isStillCurrentItem()) return
            if (bookData != null) {
                _bookDetailMeta.value = bookData.bookDetailMeta
                persistHeroMultiRatings(
                    item,
                    CachedMultiRatings(
                        hardcoverRating = bookData.bookDetailMeta.hardcoverRating,
                        openLibraryRating = bookData.bookDetailMeta.openLibraryRating,
                        appleBooksRating = bookData.bookDetailMeta.appleBooksRating
                    )
                )
                if (bookData.tags.isNotEmpty()) _tags.value = bookData.tags
                if (bookData.relations.isNotEmpty()) _animeRelations.value = bookData.relations
                if (bookData.similarBooks.isNotEmpty()) _recommendations.value = bookData.similarBooks
                if (bookData.externalLinks.isNotEmpty()) _externalLinks.value = bookData.externalLinks
                _format.value = bookData.literaryFormLabel
                _countryOfOrigin.value = bookData.bookDetailMeta.originalLanguage
                if (bookData.discussionComments.isNotEmpty() && isStillCurrentItem()) {
                    _discussionComments.value = bookData.discussionComments
                }
                if (item.id > 0L) {
                    val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                    val excluded = latest.excludedArtSet()
                    val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
                    val allowedBookBanner = bookData.bannerUrl?.takeUnless { isArtSourceExcluded(it, excluded, "WIKIMEDIA COMMONS") }
                    val allowedBookCover = bookData.coverUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
                    val isLocalBook = !latest.localEpubUri.isNullOrBlank() ||
                        !latest.localEpubFolderId.isNullOrBlank() ||
                        latest.platform.equals("Local EPUB", ignoreCase = true)
                    val allowLocalOnlineArt = preferenceManager?.localBooksSettings?.firstOrNull()?.useArtworkPriorityForLocalBooks
                        ?: PreferenceManager.cachedLocalBooksSettings.useArtworkPriorityForLocalBooks
                    val nextBanner = latest.bannerUrl
                    val nextCover = latest.coverUrl.takeIf { it.isNotBlank() }
                        ?: if (!isLocalBook || allowLocalOnlineArt) allowedBookCover.orEmpty() else ""
                    if (promptCoverOnNextBookEnrich && !allowedBookCover.isNullOrBlank() && allowedBookCover != latest.coverUrl) {
                        promptCoverOnNextBookEnrich = false
                        _pendingTrackerCoverUrl.value = allowedBookCover
                    }
                    val allowAutoBindBook = PreferenceManager.cachedTrackerAutoBindEnabled
                    val updated = latest.copy(
                        openLibraryId = if (allowAutoBindBook) (latest.openLibraryId?.takeIf { it.isNotBlank() } ?: bookData.resolvedOpenLibraryId) else latest.openLibraryId,
                        hardcoverId = if (allowAutoBindBook) (latest.hardcoverId?.takeIf { it.isNotBlank() } ?: bookData.resolvedHardcoverId) else latest.hardcoverId,
                        isbn = latest.isbn?.takeIf { it.isNotBlank() } ?: bookData.resolvedIsbn,
                        bookAuthor = latest.bookAuthor?.takeIf { it.isNotBlank() } ?: bookData.authorName,
                        bookTranslator = latest.bookTranslator?.takeIf { it.isNotBlank() } ?: bookData.translator,
                        bookEditionLabel = latest.bookEditionLabel?.takeIf { it.isNotBlank() } ?: bookData.editionName,
                        studioOrNetwork = latest.studioOrNetwork?.takeIf { it.isNotBlank() } ?: bookData.publisher ?: bookData.authorName,
                        synopsis = latest.synopsis?.takeIf { it.isNotBlank() && it.length >= (bookData.synopsis?.length ?: 0) }
                            ?: bookData.synopsis
                            ?: latest.synopsis,
                        coverUrl = nextCover,
                        bannerUrl = nextBanner,
                        releaseYear = latest.releaseYear?.takeIf { it.isNotBlank() } ?: bookData.releaseYear,
                        totalProgress = latest.totalProgress ?: bookData.totalPages?.toDouble(),
                        bookTotalAudioMinutes = latest.bookTotalAudioMinutes ?: bookData.totalAudioMinutes,
                        communityScore = bookData.communityScore ?: latest.communityScore
                    )
                    if (isStillCurrentItem() && updated != latest) {
                        repository.updateMedia(updated)
                    }
                    if (isStillCurrentItem()) {
                        autoSeedBookEntriesIfEmpty(
                            mediaId = latest.id,
                            sectionSeedTitles = bookData.sectionSeedTitles,
                            form = bookData.bookDetailMeta.literaryForm
                        )
                    }
                } else if (isStillCurrentItem()) {
                    val currentPreview = _previewItem.value
                    if (currentPreview != null) {
                        val allowAutoBindBookPrev = PreferenceManager.cachedTrackerAutoBindEnabled
                        val updatedPreview = currentPreview.copy(
                            openLibraryId = if (allowAutoBindBookPrev) (currentPreview.openLibraryId ?: bookData.resolvedOpenLibraryId) else currentPreview.openLibraryId,
                            hardcoverId = if (allowAutoBindBookPrev) (currentPreview.hardcoverId ?: bookData.resolvedHardcoverId) else currentPreview.hardcoverId,
                            isbn = currentPreview.isbn ?: bookData.resolvedIsbn,
                            bookAuthor = currentPreview.bookAuthor ?: bookData.authorName,
                            bookTranslator = currentPreview.bookTranslator ?: bookData.translator,
                            bookEditionLabel = currentPreview.bookEditionLabel ?: bookData.editionName,
                            studioOrNetwork = currentPreview.studioOrNetwork ?: bookData.publisher ?: bookData.authorName,
                            synopsis = currentPreview.synopsis?.takeIf { it.isNotBlank() } ?: bookData.synopsis,
                            coverUrl = currentPreview.coverUrl.takeIf { it.isNotBlank() } ?: bookData.coverUrl.orEmpty(),
                            bannerUrl = currentPreview.bannerUrl,
                            releaseYear = currentPreview.releaseYear ?: bookData.releaseYear,
                            totalProgress = currentPreview.totalProgress ?: bookData.totalPages?.toDouble(),
                            bookTotalAudioMinutes = currentPreview.bookTotalAudioMinutes ?: bookData.totalAudioMinutes,
                            communityScore = bookData.communityScore ?: currentPreview.communityScore
                        )
                        _previewItem.value = updatedPreview
                        _previewStack.update { stack ->
                            if (stack.isNotEmpty()) stack.dropLast(1) + updatedPreview else listOf(updatedPreview)
                        }
                    }
                }
            }
            markTransitionAuxReady(auxGen)
            persistAuxCache()
            return
    }

    private suspend fun loadComicAux(
        item: MediaItemEntity,
        auxGen: Long,
        isStillCurrentItem: () -> Boolean,
        persistAuxCache: () -> Unit
    ) {
            val comicData = comicEnrichmentSource.fetchFullComicData(item)
            if (!isStillCurrentItem()) return
            _comicDetailMeta.value = comicData.comicDetailMeta
            persistHeroMultiRatings(
                item,
                CachedMultiRatings(
                    appleBooksRating = comicData.comicDetailMeta.appleBooksRating,
                    openLibraryRating = comicData.comicDetailMeta.openLibraryRating
                )
            )
            if (comicData.tags.isNotEmpty()) _tags.value = comicData.tags
            if (comicData.similarComics.isNotEmpty()) _recommendations.value = comicData.similarComics
            if (comicData.externalLinks.isNotEmpty()) _externalLinks.value = comicData.externalLinks
            if (item.id > 0L) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                val excluded = latest.excludedArtSet()
                val bannerDisabled = latest.artworkRole == "DISABLE_BANNER" || latest.customBannerPath == "NONE"
                val allowedComicCover = comicData.coverUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
                val allowedComicBanner = comicData.bannerUrl?.takeUnless { isArtSourceExcluded(it, excluded) }
                val nextBanner = if (!bannerDisabled && latest.customBannerPath.isNullOrBlank() && latest.bannerUrl.isNullOrBlank()) {
                    allowedComicBanner
                } else {
                    latest.bannerUrl
                }
                val nextCover = latest.coverUrl.takeIf { it.isNotBlank() } ?: allowedComicCover.orEmpty()
                val updated = latest.copy(
                    comicVineId = latest.comicVineId ?: comicData.resolvedComicVineId,
                    metronId = latest.metronId ?: comicData.resolvedMetronId,
                    openLibraryId = latest.openLibraryId?.takeIf { it.isNotBlank() } ?: comicData.resolvedOpenLibraryId,
                    comicPublisher = latest.comicPublisher?.takeIf { it.isNotBlank() } ?: comicData.publisher,
                    studioOrNetwork = latest.studioOrNetwork?.takeIf { it.isNotBlank() } ?: comicData.publisher,
                    synopsis = latest.synopsis?.takeIf { it.isNotBlank() && it.length >= (comicData.synopsis?.length ?: 0) }
                        ?: comicData.synopsis
                        ?: latest.synopsis,
                    coverUrl = nextCover,
                    bannerUrl = nextBanner,
                    releaseYear = latest.releaseYear?.takeIf { it.isNotBlank() } ?: comicData.releaseYear,
                    totalProgress = latest.totalProgress ?: comicData.totalIssues?.toDouble(),
                    communityScore = comicData.communityScore ?: latest.communityScore
                )
                if (isStillCurrentItem() && updated != latest) {
                    repository.updateMedia(updated)
                }
                if (isStillCurrentItem()) {
                    autoSeedComicIssuesIfEmpty(
                        mediaId = latest.id,
                        seedIssues = comicData.seedIssues
                    )
                }
            } else if (isStillCurrentItem()) {
                val currentPreview = _previewItem.value
                if (currentPreview != null) {
                    val updatedPreview = currentPreview.copy(
                        comicVineId = currentPreview.comicVineId ?: comicData.resolvedComicVineId,
                        metronId = currentPreview.metronId ?: comicData.resolvedMetronId,
                        openLibraryId = currentPreview.openLibraryId ?: comicData.resolvedOpenLibraryId,
                        comicPublisher = currentPreview.comicPublisher ?: comicData.publisher,
                        studioOrNetwork = currentPreview.studioOrNetwork ?: comicData.publisher,
                        synopsis = currentPreview.synopsis?.takeIf { it.isNotBlank() } ?: comicData.synopsis,
                        coverUrl = currentPreview.coverUrl.takeIf { it.isNotBlank() } ?: comicData.coverUrl.orEmpty(),
                        bannerUrl = currentPreview.bannerUrl?.takeIf { it.isNotBlank() } ?: comicData.bannerUrl,
                        releaseYear = currentPreview.releaseYear ?: comicData.releaseYear,
                        totalProgress = currentPreview.totalProgress ?: comicData.totalIssues?.toDouble(),
                        communityScore = comicData.communityScore ?: currentPreview.communityScore
                    )
                    _previewItem.value = updatedPreview
                    _previewStack.update { stack ->
                        if (stack.isNotEmpty()) stack.dropLast(1) + updatedPreview else listOf(updatedPreview)
                    }
                }
            }
            markTransitionAuxReady(auxGen)
            persistAuxCache()
            return
    }

    private suspend fun loadFanficAux(
        item: MediaItemEntity,
        auxGen: Long,
        isStillCurrentItem: () -> Boolean,
        persistAuxCache: () -> Unit
    ) {
            val meta = decodeFanficMeta(item.fanficMetaJson)
            var linkId = 1L
            val links = buildList {
                item.fanficSourceUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    val site = FanficSite.fromCode(item.fanficSourceSite)
                    add(ExternalLinkItem(id = linkId++, url = url, site = site.displayName, type = "FANFICTION"))
                }
                meta.mirrorSources.forEach { m ->
                    if (!m.url.equals(item.fanficSourceUrl, ignoreCase = true)) {
                        add(ExternalLinkItem(id = linkId++, url = m.url, site = FanficSite.fromCode(m.site).displayName, type = "FANFICTION"))
                    }
                }
            }
            if (links.isNotEmpty()) {
                _externalLinks.value = links
            }

            val existingChaps = if (item.id > 0L) {
                repository.getFanficChaptersOnce(item.id)
            } else {
                _fanficAuxState.value.previewChapters
            }
            if (existingChaps.isEmpty() && !item.fanficSourceUrl.isNullOrBlank()) {
                val tm = trackerTokenManager ?: com.omnitrack.app.OmniTrackApplication.instance.trackerTokenManager
                when (val fetched = FanficSiteEngine.fetchFromUrl(item.fanficSourceUrl) { tm.getFanficCookie(it) }) {
                    is FanficFetchResult.Success -> {
                        if (isStillCurrentItem()) {
                            val parsed = fetched.work
                            if (item.id > 0L) {
                                val latest = repository.getMediaByIdOnce(item.id) ?: item
                                val updated = parsed.toMediaItemEntity(status = latest.status, existing = latest)
                                repository.updateMedia(updated)
                                val mapped = parsed.toChapterEntities(item.id)
                                if (mapped.isNotEmpty()) {
                                    repository.upsertFanficChaptersPreservingReadState(item.id, mapped)
                                }
                            } else {
                                val updatedPreview = parsed.toMediaItemEntity(status = item.status, existing = item)
                                _previewItem.value = updatedPreview
                                _fanficAuxState.update { it.copy(previewChapters = parsed.toChapterEntities(0L)) }
                            }
                        }
                    }
                    is FanficFetchResult.RequiresWebView -> {
                        // Keep UI responsive; user can tap Check or source row to verify in WebView
                    }
                    is FanficFetchResult.Error -> Unit
                }
            }
            markTransitionAuxReady(auxGen)
            markTransitionSeriesReady(auxGen)
            persistAuxCache()
            return
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.loadTmdbAux(
        item: MediaItemEntity,
        tmdbKey: String,
        recs: MutableList<RecommendationItem>,
        revs: MutableList<CommunityReview>,
        castMembers: MutableList<CastMember>,
        trailerList: MutableList<MediaTrailer>,
        compList: MutableList<NetworkProductionCompany>,
        initialCollName: String?,
        initialCollParts: List<RecommendationItem>,
        isStillCurrentItem: () -> Boolean,
        persistAuxCache: () -> Unit
    ): Pair<String?, List<RecommendationItem>> {
        var fetchedCollName = initialCollName
        var fetchedCollParts = initialCollParts
            val type = if (item.mediaType == com.omnitrack.app.data.model.MediaType.MOVIE) "movie" else "tv"
            val client = NetworkClient.sharedClient

            // Consolidated 1-Shot TMDb append_to_response (~100ms total for ALL details)
            try {
                val oneShotUrl = "https://api.themoviedb.org/3/$type/${item.tmdbId}?api_key=$tmdbKey&append_to_response=credits,videos,recommendations"
                val oneShotReq = Request.Builder().url(oneShotUrl).get().build()
                client.newCall(oneShotReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string()
                        if (body != null) {
                            if (!isStillCurrentItem()) return@use
                            val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject

                            // 1. Parse Credits (Cast)
                            val castArray = root["credits"]?.jsonObject?.get("cast")?.jsonArray
                            if (castArray != null) {
                                val newCast = mutableListOf<CastMember>()
                                for (elem in castArray.take(15)) {
                                    val obj = elem.jsonObject
                                    val name = obj["name"]?.jsonPrimitive?.content ?: continue
                                    val character = obj["character"]?.jsonPrimitive?.content
                                    val profilePath = obj["profile_path"]?.jsonPrimitive?.content
                                    val personId = obj["id"]?.jsonPrimitive?.content?.toLongOrNull()
                                    newCast.add(
                                        CastMember(
                                            name = name,
                                            character = character,
                                            avatarUrl = profilePath?.let { "https://image.tmdb.org/t/p/w185$it" },
                                            tmdbPersonId = personId
                                        )
                                    )
                                }
                                if (newCast.isNotEmpty() && isStillCurrentItem()) {
                                    castMembers.clear()
                                    castMembers.addAll(newCast)
                                    _cast.value = castMembers
                                }
                            }

                            // 2. Parse Videos (Trailers & Teasers)
                            val videoResults = root["videos"]?.jsonObject?.get("results")?.jsonArray
                            if (videoResults != null) {
                                val newTrailers = mutableListOf<MediaTrailer>()
                                for (elem in videoResults) {
                                    val obj = elem.jsonObject
                                    val site = obj["site"]?.jsonPrimitive?.content ?: ""
                                    val key = obj["key"]?.jsonPrimitive?.content ?: continue
                                    val title = obj["name"]?.jsonPrimitive?.content ?: "Official Trailer"
                                    val typeStr = obj["type"]?.jsonPrimitive?.content ?: "Trailer"
                                    if (site.equals("YouTube", ignoreCase = true)) {
                                        newTrailers.add(MediaTrailer(title = title, youtubeKey = key, type = typeStr))
                                    }
                                }
                                if (newTrailers.isNotEmpty() && isStillCurrentItem()) {
                                    trailerList.clear()
                                    trailerList.addAll(newTrailers)
                                    _trailers.value = trailerList
                                }
                            }

                            // 3. Parse Recommendations
                            val recResults = root["recommendations"]?.jsonObject?.get("results")?.jsonArray
                            if (recResults != null) {
                                val newRecs = mutableListOf<RecommendationItem>()
                                for (elem in recResults.take(10)) {
                                    val obj = elem.jsonObject
                                    val title = obj["title"]?.jsonPrimitive?.content ?: obj["name"]?.jsonPrimitive?.content ?: continue
                                    val poster = obj["poster_path"]?.jsonPrimitive?.content ?: continue
                                    val rating = obj["vote_average"]?.jsonPrimitive?.content?.toFloatOrNull()
                                    val year = (obj["release_date"]?.jsonPrimitive?.content ?: obj["first_air_date"]?.jsonPrimitive?.content)?.take(4)
                                    val backdrop = obj["backdrop_path"]?.jsonPrimitive?.content
                                    val synopsis = obj["overview"]?.jsonPrimitive?.content
                                    val recId = obj["id"]?.jsonPrimitive?.content?.toLongOrNull()

                                    newRecs.add(
                                        RecommendationItem(
                                            title = title,
                                            coverUrl = "https://image.tmdb.org/t/p/w500$poster",
                                            releaseYear = year,
                                            rating = rating,
                                            mediaType = item.mediaType,
                                            synopsis = synopsis,
                                            tmdbId = recId,
                                            bannerUrl = backdrop?.let { "https://image.tmdb.org/t/p/original$it" }
                                        )
                                    )
                                }
                                if (newRecs.isNotEmpty() && isStillCurrentItem()) {
                                    recs.clear()
                                    recs.addAll(newRecs)
                                    _recommendations.value = recs
                                }
                            }

                            // 4. Parse Networks & Production Companies
                            val netList = mutableListOf<NetworkProductionCompany>()
                            val netArray = root["networks"]?.jsonArray
                            netArray?.forEach { nElem ->
                                val nObj = nElem.jsonObject
                                val nId = nObj["id"]?.jsonPrimitive?.content?.toLongOrNull()
                                val nName = nObj["name"]?.jsonPrimitive?.content ?: return@forEach
                                val nLogo = nObj["logo_path"]?.jsonPrimitive?.content?.let { "https://image.tmdb.org/t/p/w300$it" }
                                netList.add(NetworkProductionCompany(id = nId, name = nName, logoUrl = nLogo, kind = "network"))
                            }
                            val prodList = mutableListOf<NetworkProductionCompany>()
                            val prodArray = root["production_companies"]?.jsonArray
                            prodArray?.forEach { pElem ->
                                val pObj = pElem.jsonObject
                                val pId = pObj["id"]?.jsonPrimitive?.content?.toLongOrNull()
                                val pName = pObj["name"]?.jsonPrimitive?.content ?: return@forEach
                                val pLogo = pObj["logo_path"]?.jsonPrimitive?.content?.let { "https://image.tmdb.org/t/p/w300$it" }
                                prodList.add(NetworkProductionCompany(id = pId, name = pName, logoUrl = pLogo, kind = "company"))
                            }
                            compList.clear()
                            if (netList.isNotEmpty()) {
                                compList.addAll(netList)
                            } else {
                                val logosOnly = prodList.filter { !it.logoUrl.isNullOrBlank() }
                                compList.addAll(if (logosOnly.isNotEmpty()) logosOnly else prodList)
                            }
                            if (compList.isNotEmpty() && isStillCurrentItem()) {
                                _companies.value = compList
                            }

                            // 5. Movie Franchise Collection (belongs_to_collection)
                            if (type == "movie") {
                                val collObj = root["belongs_to_collection"]?.let {
                                    if (it is kotlinx.serialization.json.JsonObject) it else null
                                }
                                val collId = collObj?.get("id")?.jsonPrimitive?.content?.toLongOrNull()
                                if (collId != null) {
                                    launch(Dispatchers.IO) {
                                        val collData = enrichmentRepository.fetchTmdbCollection(collId, tmdbKey)
                                        if (collData != null && isStillCurrentItem()) {
                                            _collectionName.value = collData.name
                                            _collectionItems.value = collData.parts
                                            persistAuxCache()
                                        }
                                    }
                                }
                            }

                            val tmdbOverview = root["overview"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { !it.equals("null", ignoreCase = true) }
                            if (!tmdbOverview.isNullOrBlank() && item.id <= 0 && isStillCurrentItem() && _previewItem.value != null) {
                                val cur = _previewItem.value!!
                                if (cur.synopsis.isNullOrBlank()) {
                                    val updated = cur.copy(synopsis = tmdbOverview)
                                    _previewItem.value = updated
                                    _previewStack.update { stack ->
                                        if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
                                    }
                                }
                            }

                            persistAuxCache()
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }

            // Parallel Background Fetch: Trakt Community Reviews (does NOT block cast or recommendations!)
            launch(Dispatchers.IO) {
                try {
                    val searchType = if (type == "movie") "movie" else "show"
                    val commentsEndpointType = if (type == "movie") "movies" else "shows"
                    val traktApiKey = com.omnitrack.app.data.sync.TrackerAccountVerifier.TRAKT_CLIENT_ID
                    var targetId: String? = null

                    if (item.tmdbId != null) {
                        val traktSearchUrl = "https://api.trakt.tv/search/tmdb/${item.tmdbId}?type=$searchType"
                        val traktSearchReq = Request.Builder()
                            .url(traktSearchUrl)
                            .header("Content-Type", "application/json")
                            .header("trakt-api-version", "2")
                            .header("trakt-api-key", traktApiKey)
                            .header("User-Agent", "OmniTrack/1.0.0 (Android)")
                            .get()
                            .build()

                        client.newCall(traktSearchReq).execute().use { searchResp ->
                            if (searchResp.isSuccessful) {
                                val searchBody = searchResp.body?.string().orEmpty()
                                val searchJson = Json { ignoreUnknownKeys = true }.parseToJsonElement(searchBody).jsonArray
                                val firstItem = searchJson.firstOrNull()?.jsonObject
                                val mediaObj = firstItem?.get(if (type == "movie") "movie" else "show")?.jsonObject
                                val ids = mediaObj?.get("ids")?.jsonObject
                                targetId = ids?.get("slug")?.jsonPrimitive?.content
                                    ?: ids?.get("trakt")?.jsonPrimitive?.content
                                    ?: ids?.get("imdb")?.jsonPrimitive?.content
                            }
                        }
                    }

                    if (targetId == null && item.title.isNotBlank()) {
                        val titleQueryUrl = "https://api.trakt.tv/search/$searchType?query=" + java.net.URLEncoder.encode(item.title, "UTF-8")
                        val titleSearchReq = Request.Builder()
                            .url(titleQueryUrl)
                            .header("Content-Type", "application/json")
                            .header("trakt-api-version", "2")
                            .header("trakt-api-key", traktApiKey)
                            .header("User-Agent", "OmniTrack/1.0.0 (Android)")
                            .get()
                            .build()

                        client.newCall(titleSearchReq).execute().use { titleResp ->
                            if (titleResp.isSuccessful) {
                                val titleBody = titleResp.body?.string().orEmpty()
                                val titleJson = Json { ignoreUnknownKeys = true }.parseToJsonElement(titleBody).jsonArray
                                val firstItem = titleJson.firstOrNull()?.jsonObject
                                val mediaObj = firstItem?.get(if (type == "movie") "movie" else "show")?.jsonObject
                                val ids = mediaObj?.get("ids")?.jsonObject
                                targetId = ids?.get("slug")?.jsonPrimitive?.content
                                    ?: ids?.get("trakt")?.jsonPrimitive?.content
                                    ?: ids?.get("imdb")?.jsonPrimitive?.content
                            }
                        }
                    }

                    if (targetId != null) {
                        val commentsUrl = "https://api.trakt.tv/$commentsEndpointType/$targetId/comments/likes?page=1&limit=100"
                        val commentsReq = Request.Builder()
                            .url(commentsUrl)
                            .header("Content-Type", "application/json")
                            .header("trakt-api-version", "2")
                            .header("trakt-api-key", traktApiKey)
                            .header("User-Agent", "OmniTrack/1.0.0 (Android)")
                            .get()
                            .build()

                        client.newCall(commentsReq).execute().use { commentsResp ->
                            if (commentsResp.isSuccessful) {
                                val commentsBody = commentsResp.body?.string().orEmpty()
                                val commentsArray = Json { ignoreUnknownKeys = true }.parseToJsonElement(commentsBody).jsonArray
                                val traktRevs = mutableListOf<CommunityReview>()
                                for (elem in commentsArray) {
                                    val commentObj = elem.jsonObject
                                    val commentText = commentObj["comment"]?.jsonPrimitive?.content ?: continue
                                    val userObj = commentObj["user"]?.jsonObject
                                    val authorName = userObj?.get("name")?.jsonPrimitive?.content
                                        ?: userObj?.get("username")?.jsonPrimitive?.content
                                        ?: "Trakt Member"
                                    val userRating = commentObj["user_rating"]?.jsonPrimitive?.content?.toFloatOrNull()
                                    val likes = commentObj["likes"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                                    val spoiler = commentObj["spoiler"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                                    val reviewFlag = commentObj["review"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
                                        ?: (commentText.length > 200)
                                    val date = commentObj["created_at"]?.jsonPrimitive?.content?.take(10)

                                    val sanitized = sanitizeCommunityComment(commentText)
                                    if (sanitized.isNotBlank()) {
                                        traktRevs.add(
                                            CommunityReview(
                                                author = authorName,
                                                username = userObj?.get("username")?.jsonPrimitive?.content,
                                                source = "Trakt",
                                                rating = userRating,
                                                comment = sanitized,
                                                date = date,
                                                hasSpoiler = spoiler || commentText.contains("[spoiler]", ignoreCase = true),
                                                isReview = reviewFlag,
                                                likes = likes
                                            )
                                        )
                                    }
                                }
                                if (traktRevs.isNotEmpty() && isStillCurrentItem()) {
                                    revs.clear()
                                    revs.addAll(traktRevs)
                                    _reviews.value = revs
                                    persistAuxCache()
                                }
                            }
                        }
                    }

                    // Fallback to TMDb Community Reviews if Trakt is empty
                    if (revs.isEmpty() && isStillCurrentItem()) {
                        val tmdbRevUrl = "https://api.themoviedb.org/3/$type/${item.tmdbId}/reviews?api_key=$tmdbKey"
                        val req = Request.Builder().url(tmdbRevUrl).get().build()
                        client.newCall(req).execute().use { response ->
                            if (response.isSuccessful) {
                                val body = response.body?.string()
                                if (body != null) {
                                    val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
                                    val results = root["results"]?.jsonArray
                                    if (results != null) {
                                        val tmdbRevs = mutableListOf<CommunityReview>()
                                        for (elem in results.take(15)) {
                                            val obj = elem.jsonObject
                                            val author = obj["author"]?.jsonPrimitive?.content ?: "Community Member"
                                            val content = obj["content"]?.jsonPrimitive?.content ?: continue
                                            val rating = obj["author_details"]?.jsonObject?.get("rating")?.jsonPrimitive?.content?.toFloatOrNull()
                                            val hasSpoiler = content.contains("[spoiler]", ignoreCase = true) || content.contains("spoiler alert", ignoreCase = true)
                                            tmdbRevs.add(
                                                CommunityReview(
                                                    author = author,
                                                    username = obj["author_details"]?.jsonObject?.get("username")?.jsonPrimitive?.content,
                                                    source = "TMDb Community",
                                                    rating = rating,
                                                    comment = sanitizeCommunityComment(content),
                                                    hasSpoiler = hasSpoiler,
                                                    isReview = content.length > 150
                                                )
                                            )
                                        }
                                        if (tmdbRevs.isNotEmpty() && isStillCurrentItem()) {
                                            revs.clear()
                                            revs.addAll(tmdbRevs)
                                            _reviews.value = revs
                                            persistAuxCache()
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }
        return fetchedCollName to fetchedCollParts
    }

    private suspend fun kotlinx.coroutines.CoroutineScope.loadAniListAndRemainingAux(
        item: MediaItemEntity,
        auxGen: Long,
        tmdbKey: String,
        recs: MutableList<RecommendationItem>,
        revs: MutableList<CommunityReview>,
        castMembers: MutableList<CastMember>,
        trailerList: MutableList<MediaTrailer>,
        compList: MutableList<NetworkProductionCompany>,
        fetchedCollName: String?,
        fetchedCollParts: List<RecommendationItem>,
        isStillCurrentItem: () -> Boolean,
        persistAuxCache: () -> Unit
    ) {
        // Anime, Manga & Novel Enrichment: Characters, Staff/Mangaka/Authors, Franchise Relations, Studios/Publishers
        var resolvedAniListId = item.anilistId
        if (item.mediaType == MediaType.ANIME || item.mediaType == MediaType.MANGA || item.mediaType == MediaType.NOVEL || item.anilistId != null) {
            try {
                val animeDetails = enrichmentRepository.fetchAnimeDetails(
                    anilistId = item.anilistId,
                    malId = item.malId,
                    title = item.title,
                    existingSeasonsCount = _realSeasons.value.size.coerceAtLeast(1),
                    mediaType = item.mediaType
                )
                if (animeDetails != null && isStillCurrentItem()) {
                    val hasBoundAniList = (item.anilistId != null && item.anilistId > 0L) || (item.malId != null && item.malId > 0L)
                    val isUnboundWebNovel = item.mediaType == MediaType.NOVEL && !hasBoundAniList &&
                        (item.platform.equals("WEB_NOVEL", ignoreCase = true) || !item.fanficSourceUrl.isNullOrBlank())
                    if (!isUnboundWebNovel) {
                        if (!animeDetails.englishTitle.isNullOrBlank()) _englishTitle.value = animeDetails.englishTitle
                        if (!animeDetails.romajiTitle.isNullOrBlank()) _romajiTitle.value = animeDetails.romajiTitle
                    }
                    if (animeDetails.characters.isNotEmpty()) _animeCharacters.value = animeDetails.characters
                    if (animeDetails.staff.isNotEmpty()) _animeStaff.value = animeDetails.staff
                    if (animeDetails.relations.isNotEmpty()) _animeRelations.value = animeDetails.relations
                    if (animeDetails.seasonAniListIds.isNotEmpty()) {
                        _seasonAniListIds.update { it + animeDetails.seasonAniListIds }
                    }
                    if (animeDetails.seasonMalIds.isNotEmpty()) {
                        _seasonMalIds.update { it + animeDetails.seasonMalIds }
                    }
                    _animeAiring.value = animeDetails.nextAiring
                    _synonyms.value = animeDetails.synonyms
                    if (animeDetails.tags.isNotEmpty()) _tags.value = animeDetails.tags
                    _popularity.value = animeDetails.popularity
                    _favourites.value = animeDetails.favourites
                    _durationMinutes.value = animeDetails.durationMinutes
                    if (!animeDetails.format.isNullOrBlank()) {
                        _format.value = animeDetails.format
                        if (animeDetails.format.equals("MOVIE", ignoreCase = true) && isStillCurrentItem()) {
                            seriesFetchJob?.cancel()
                            _realSeasons.value = emptyList()
                            _realEpisodes.value = emptyList()
                            _episodesBySeason.value = emptyMap()
                            markTransitionSeriesReady(activeTransitionGen)
                        }
                    }
                    if (!animeDetails.season.isNullOrBlank()) _season.value = animeDetails.season
                    if (animeDetails.seasonYear != null) _seasonYear.value = animeDetails.seasonYear
                    if (!animeDetails.source.isNullOrBlank()) _source.value = animeDetails.source
                    if (!animeDetails.countryOfOrigin.isNullOrBlank()) _countryOfOrigin.value = animeDetails.countryOfOrigin
                    if (!animeDetails.startDate.isNullOrBlank()) _startDate.value = animeDetails.startDate
                    if (!animeDetails.endDate.isNullOrBlank()) _endDate.value = animeDetails.endDate
                    if (animeDetails.externalLinks.isNotEmpty()) _externalLinks.value = animeDetails.externalLinks
                    if (animeDetails.averageScore != null) {
                        _novelDetailMeta.update { it.copy(anilistScore = animeDetails.averageScore) }
                        persistHeroMultiRatings(item, CachedMultiRatings(anilistScore = animeDetails.averageScore))
                    }

                    if (animeDetails.animationStudios.isNotEmpty()) {
                        val studioEntries = animeDetails.animationStudios.map { studioName ->
                            val matchedProd = compList.firstOrNull { it.name.equals(studioName, ignoreCase = true) }
                            NetworkProductionCompany(
                                id = matchedProd?.id,
                                name = studioName,
                                logoUrl = matchedProd?.logoUrl,
                                kind = "anime_studio"
                            )
                        }
                        val remaining = compList.filter { c ->
                            studioEntries.none { s -> s.name.equals(c.name, ignoreCase = true) }
                        }
                        compList.clear()
                        compList.addAll(studioEntries)
                        compList.addAll(remaining)
                        _companies.value = compList.distinctBy { it.name.lowercase().trim() }
                    }

                    if (animeDetails.anilistId != null && item.mediaType == MediaType.ANIME) {
                        resolvedAniListId = animeDetails.anilistId
                        if (_heroClearLogoUrl.value.isNullOrBlank()) {
                            launch(Dispatchers.IO) {
                                val logo = enrichmentRepository.fetchAniZipClearlogo(animeDetails.anilistId, tmdbKey)
                                if (!logo.isNullOrBlank() && isStillCurrentItem()) {
                                    _heroClearLogoUrl.value = logo
                                    persistAuxCache()
                                }
                            }
                        }
                    }

                    val rootMalId = animeDetails.malId ?: item.malId ?: animeDetails.seasonMalIds[1]
                    val targetMalId = animeDetails.seasonMalIds[_selectedSeasonNumber.value] ?: rootMalId
                    if (rootMalId != null && rootMalId > 0) {
                        loadFillersForMalId(rootMalId, item.title)
                    }
                    if (targetMalId != null && targetMalId > 0 && targetMalId != rootMalId) {
                        loadFillersForMalId(targetMalId, item.title)
                    }
                    val alTotalProg = if (item.mediaType == MediaType.NOVEL) {
                        animeDetails.totalVolumes?.toDouble() ?: animeDetails.totalChapters?.toDouble()
                    } else {
                        animeDetails.totalEpisodes?.toDouble() ?: animeDetails.totalChapters?.toDouble()
                    }
                    if (item.id <= 0 && _previewItem.value != null && isStillCurrentItem()) {
                        val currentTop = _previewItem.value!!
                        val currentSyn = currentTop.synopsis?.trim()
                        val needsSynopsisRepair = currentSyn.isNullOrBlank() ||
                            currentSyn.endsWith("(") ||
                            currentSyn.endsWith("[") ||
                            (hasBoundAniList && animeDetails.synopsis != null && animeDetails.synopsis.length > currentSyn.length)
                        val allowAutoBindAlPrev = PreferenceManager.cachedTrackerAutoBindEnabled
                        val enriched = if (isUnboundWebNovel) currentTop else currentTop.copy(
                            anilistId = if (allowAutoBindAlPrev) (animeDetails.anilistId ?: currentTop.anilistId) else currentTop.anilistId,
                            malId = if (allowAutoBindAlPrev) (animeDetails.malId ?: currentTop.malId) else currentTop.malId,
                            originCountry = animeDetails.countryOfOrigin ?: currentTop.originCountry,
                            synopsis = if (needsSynopsisRepair && !animeDetails.synopsis.isNullOrBlank()) animeDetails.synopsis else currentTop.synopsis,
                            bannerUrl = animeDetails.bannerUrl ?: currentTop.bannerUrl,
                            coverUrl = if (currentTop.coverUrl.isBlank()) animeDetails.coverUrl ?: currentTop.coverUrl else currentTop.coverUrl,
                            communityScore = animeDetails.averageScore ?: currentTop.communityScore,
                            totalProgress = if (currentTop.totalProgress == null || currentTop.totalProgress == 0.0) {
                                alTotalProg ?: currentTop.totalProgress
                            } else currentTop.totalProgress
                        )
                        _previewItem.value = enriched
                        _previewStack.update { stack ->
                            if (stack.isNotEmpty()) stack.dropLast(1) + enriched else listOf(enriched)
                        }
                        if (enriched.mediaType == MediaType.MANGA && (item.anilistId == null || _realSeasons.value.isEmpty())) {
                            launchMangaSeriesFetch(enriched)
                        }
                    } else if (item.id > 0 && !isUnboundWebNovel) {
                        launch(Dispatchers.IO) {
                            val currentItem = repository.getMediaById(item.id).firstOrNull()
                            if (currentItem != null) {
                                val currentSyn = currentItem.synopsis?.trim()
                                val needsSynopsisRepair = currentSyn.isNullOrBlank() ||
                                    currentSyn.endsWith("(") ||
                                    currentSyn.endsWith("[") ||
                                    (hasBoundAniList && animeDetails.synopsis != null && animeDetails.synopsis.length > currentSyn.length)
                                val freshAlCover = animeDetails.coverUrl?.takeIf { it.isNotBlank() }
                                val isLocalEntry = !currentItem.localEpubUri.isNullOrBlank() ||
                                    !currentItem.localEpubFolderId.isNullOrBlank() ||
                                    currentItem.platform.equals("Local EPUB", ignoreCase = true)
                                val allowLocalOnlineArt = preferenceManager?.localBooksSettings?.firstOrNull()?.useArtworkPriorityForLocalBooks
                                    ?: PreferenceManager.cachedLocalBooksSettings.useArtworkPriorityForLocalBooks
                                val shouldRefreshCover = freshAlCover != null && (
                                    (currentItem.coverUrl.isBlank() && (!isLocalEntry || allowLocalOnlineArt)) ||
                                        (currentItem.coverUrl.contains("anilist.co", ignoreCase = true) &&
                                            currentItem.coverUrl != freshAlCover &&
                                            (currentItem.customCoverPath.isNullOrBlank() ||
                                                currentItem.customCoverPath == currentItem.coverUrl ||
                                                currentItem.customCoverPath.contains("anilist.co", ignoreCase = true)))
                                    )
                                val nextCustomCover = if (shouldRefreshCover &&
                                    !currentItem.customCoverPath.isNullOrBlank() &&
                                    (currentItem.customCoverPath == currentItem.coverUrl ||
                                        currentItem.customCoverPath.contains("anilist.co", ignoreCase = true))
                                ) freshAlCover else currentItem.customCoverPath
                                val allowAutoBindAl = PreferenceManager.cachedTrackerAutoBindEnabled
                                val updated = currentItem.copy(
                                    anilistId = if (allowAutoBindAl) (currentItem.anilistId ?: animeDetails.anilistId) else currentItem.anilistId,
                                    malId = if (allowAutoBindAl) (currentItem.malId ?: animeDetails.malId) else currentItem.malId,
                                    originCountry = currentItem.originCountry ?: animeDetails.countryOfOrigin,
                                    coverUrl = if (shouldRefreshCover) freshAlCover!! else currentItem.coverUrl,
                                    customCoverPath = nextCustomCover,
                                    totalProgress = if (currentItem.totalProgress == null || currentItem.totalProgress == 0.0) {
                                        alTotalProg ?: currentItem.totalProgress
                                    } else currentItem.totalProgress,
                                    synopsis = if (needsSynopsisRepair && !animeDetails.synopsis.isNullOrBlank()) animeDetails.synopsis else currentItem.synopsis
                                )
                                if (updated != currentItem) {
                                    repository.updateMedia(updated)
                                }
                                if (isStillCurrentItem() && updated.mediaType == MediaType.MANGA && (currentItem.anilistId == null || _realSeasons.value.isEmpty())) {
                                    launchMangaSeriesFetch(updated)
                                }
                            }
                        }
                    }
                    persistAuxCache()
                }

                // Web Novel Adaptation Bridge: When CN/KR/EN Web Novels lack a direct AniList NOVEL entry or banner/characters,
                // harvest 16:9 hero banner, character portraits, original author, and Donghua/Manhwa adaptation relations!
                if (isStillCurrentItem() && item.mediaType == MediaType.NOVEL &&
                    (animeDetails == null || animeDetails.bannerUrl.isNullOrBlank() || animeDetails.characters.isEmpty())
                ) {
                    val bridge = enrichmentRepository.fetchAniListAdaptationBridge(item.title, item.nativeTitle)
                    if (bridge != null && isStillCurrentItem()) {
                        if (_animeCharacters.value.isEmpty() && bridge.characters.isNotEmpty()) {
                            _animeCharacters.value = bridge.characters
                        }
                        if (_animeStaff.value.isEmpty() && bridge.staff.isNotEmpty()) {
                            _animeStaff.value = bridge.staff
                        }
                        if (bridge.relations.isNotEmpty()) {
                            _animeRelations.update { existing -> (existing + bridge.relations).distinctBy { it.id } }
                        }
                        if (_tags.value.isEmpty() && bridge.tags.isNotEmpty()) {
                            _tags.value = bridge.tags
                        }
                        if (!bridge.bannerUrl.isNullOrBlank()) {
                            if (item.id <= 0 && _previewItem.value != null && _previewItem.value?.bannerUrl.isNullOrBlank()) {
                                val updatedPrev = _previewItem.value!!.copy(bannerUrl = bridge.bannerUrl)
                                _previewItem.value = updatedPrev
                                _previewStack.update { s -> if (s.isNotEmpty()) s.dropLast(1) + updatedPrev else listOf(updatedPrev) }
                            } else if (item.id > 0) {
                                launch(Dispatchers.IO) {
                                    val latest = repository.getMediaById(item.id).firstOrNull()
                                    if (latest != null && latest.bannerUrl.isNullOrBlank() &&
                                        latest.artworkRole != "DISABLE_BANNER" &&
                                        latest.customBannerPath.isNullOrBlank() &&
                                        !isArtSourceExcluded(bridge.bannerUrl, latest.excludedArtSet(), "KITSU")
                                    ) {
                                        repository.updateMedia(latest.copy(bannerUrl = bridge.bannerUrl))
                                    }
                                }
                            }
                        }
                        persistAuxCache()
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }

        // Keyless AniList / Jikan Recommendations, Cast & Reviews for Anime / Manga
        if (resolvedAniListId != null || item.malId != null) {
            if (resolvedAniListId != null) {
                try {
                    val query = """
                        query (${'$'}id: Int) {
                            Media(id: ${'$'}id) {
                                recommendations(perPage: 10, sort: RATING_DESC) {
                                    nodes {
                                        mediaRecommendation {
                                            id
                                            idMal
                                            title {
                                                userPreferred
                                            }
                                            coverImage {
                                                extraLarge
                                                large
                                            }
                                            bannerImage
                                            description
                                            averageScore
                                            startDate {
                                                year
                                            }
                                        }
                                    }
                                }
                                characters(sort: ROLE, perPage: 12) {
                                    edges {
                                        role
                                        node {
                                            name { userPreferred }
                                            image { medium }
                                        }
                                    }
                                }
                                reviews(perPage: 6, sort: RATING_DESC) {
                                    nodes {
                                        user {
                                            name
                                        }
                                        summary
                                        body
                                        score
                                    }
                                }
                                trailer {
                                    id
                                    site
                                }
                            }
                        }
                    """.trimIndent()

                    val escapedQuery = query.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
                    val bodyJson = """{"query":"$escapedQuery","variables":{"id":$resolvedAniListId}}"""

                    val req = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(bodyJson.toRequestBody("application/json".toMediaType()))
                        .build()

                    val client = NetworkClient.sharedClient
                    client.newCall(req).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string()
                            if (body != null) {
                                val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
                                val mediaObj = root["data"]?.jsonObject?.get("Media")?.jsonObject

                                // AniList Characters (Cast)
                                val charEdges = mediaObj?.get("characters")?.jsonObject?.get("edges")?.jsonArray
                                if (charEdges != null && castMembers.isEmpty()) {
                                    for (elem in charEdges) {
                                        val edgeObj = elem.jsonObject
                                        val node = edgeObj["node"]?.jsonObject
                                        val charName = node?.get("name")?.jsonObject?.get("userPreferred")?.jsonPrimitive?.content ?: continue
                                        val charImg = node["image"]?.jsonObject?.get("medium")?.jsonPrimitive?.content
                                        val role = edgeObj["role"]?.jsonPrimitive?.content
                                        castMembers.add(
                                            CastMember(
                                                name = charName,
                                                character = role,
                                                avatarUrl = charImg
                                            )
                                        )
                                    }
                                }

                                // AniList Recs
                                val recNodes = mediaObj?.get("recommendations")?.jsonObject?.get("nodes")?.jsonArray
                                if (recNodes != null) {
                                    for (elem in recNodes) {
                                        val recMedia = elem.jsonObject["mediaRecommendation"]?.jsonObject ?: continue
                                        val title = recMedia["title"]?.jsonObject?.get("userPreferred")?.jsonPrimitive?.content ?: continue
                                        val cover = recMedia["coverImage"]?.jsonObject?.get("extraLarge")?.jsonPrimitive?.content
                                            ?: recMedia["coverImage"]?.jsonObject?.get("large")?.jsonPrimitive?.content ?: continue
                                        val banner = recMedia["bannerImage"]?.jsonPrimitive?.content
                                        val synopsis = recMedia["description"]?.jsonPrimitive?.content?.replace(Regex("<[^>]*>"), "")
                                        val rating = recMedia["averageScore"]?.jsonPrimitive?.content?.toFloatOrNull()?.div(10f)
                                        val year = recMedia["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.content
                                        val alId = recMedia["id"]?.jsonPrimitive?.content?.toLongOrNull()
                                        val mId = recMedia["idMal"]?.jsonPrimitive?.content?.toLongOrNull()

                                        recs.add(
                                            RecommendationItem(
                                                title = title,
                                                coverUrl = cover,
                                                bannerUrl = banner,
                                                releaseYear = year,
                                                rating = rating,
                                                mediaType = item.mediaType,
                                                synopsis = synopsis,
                                                anilistId = alId,
                                                malId = mId
                                            )
                                        )
                                    }
                                }

                                // AniList Trailer
                                val trailerObj = mediaObj?.get("trailer")?.jsonObject
                                val tId = trailerObj?.get("id")?.jsonPrimitive?.content
                                val tSite = trailerObj?.get("site")?.jsonPrimitive?.content
                                if (tSite.equals("youtube", ignoreCase = true) && !tId.isNullOrBlank()) {
                                    trailerList.add(MediaTrailer(title = "Official Anime Trailer", youtubeKey = tId, type = "Trailers"))
                                }

                                // AniList Reviews
                                val reviewNodes = mediaObj?.get("reviews")?.jsonObject?.get("nodes")?.jsonArray
                                if (reviewNodes != null) {
                                    for (elem in reviewNodes) {
                                        val revObj = elem.jsonObject
                                        val author = revObj["user"]?.jsonObject?.get("name")?.jsonPrimitive?.content ?: "AniList User"
                                        val summary = revObj["summary"]?.jsonPrimitive?.content ?: ""
                                        val reviewBody = revObj["body"]?.jsonPrimitive?.content ?: ""
                                        val score = revObj["score"]?.jsonPrimitive?.content?.toFloatOrNull()?.div(10f)
                                        val text = if (summary.isNotBlank()) "$summary\n\n$reviewBody" else reviewBody
                                        if (text.isNotBlank()) {
                                            revs.add(
                                                CommunityReview(
                                                    author = author,
                                                    username = author,
                                                    source = "AniList",
                                                    rating = score,
                                                    comment = sanitizeCommunityComment(text),
                                                    isReview = true
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
            }
        }

        if (!isStillCurrentItem()) return

        _recommendations.value = recs.distinctBy { it.title }
        _reviews.value = revs.distinctBy { it.author + it.source }
        _cast.value = castMembers.distinctBy { it.name }
        _trailers.value = trailerList.distinctBy { it.youtubeKey }
        if (compList.isNotEmpty()) {
            _companies.value = compList.distinctBy { it.name }
        }
        _collectionName.value = fetchedCollName
        _collectionItems.value = fetchedCollParts
        markTransitionAuxReady(auxGen)

        if (resolvedAniListId != null) {
            val currentSeason = _selectedSeasonNumber.value
            if (currentSeason > 1) {
                reloadCommentsForSeason(currentSeason)
            } else {
                if (_activeDiscussionAniListId.value != resolvedAniListId ||
                    (_discussionComments.value.isEmpty() && !_isCommentsLoading.value)
                ) {
                    loadDiscussionComments(resolvedAniListId)
                }
            }
        } else {
            if (_activeDiscussionAniListId.value == null) {
                _discussionComments.value = emptyList()
            }
        }

        persistAuxCache()
    }

    private fun populateLocalCustomSeries(item: MediaItemEntity) {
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

    private fun launchLocalEpubChapterTitlesOverlay(item: MediaItemEntity) {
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

    private fun launchMangaSeriesFetch(item: MediaItemEntity, allowCustomOnline: Boolean = false) {
        val seriesGen = activeTransitionGen
        if (item.isCustomEntry && !allowCustomOnline) {
            populateLocalCustomSeries(item)
            markTransitionSeriesReady(seriesGen)
            return
        }
        seriesFetchJob?.cancel()
        val cachedBridgeTotal = com.omnitrack.app.data.chimanew.ChimanewBridgeManager.peekCachedTotalChapters(item)
        val instantTotal = maxOf(
            item.totalProgress?.toInt() ?: 0,
            item.currentProgress.toInt(),
            cachedBridgeTotal
        ).coerceIn(0, 2000)
        if (instantTotal > 0 && _realEpisodes.value.size < instantTotal) {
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
                val effectiveKnownTotal = maxOf(item.totalProgress?.toInt() ?: 0, cachedBridgeTotal).takeIf { it > 0 }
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
                    aliases = mangaAliases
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
                        val nextTotal = if (resolvedTotal != null && (currentTotalInt <= 0 || resolvedTotal > currentTotalInt)) {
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

    private fun launchNovelSeriesFetch(item: MediaItemEntity, allowCustomOnline: Boolean = false) {
        val seriesGen = activeTransitionGen
        if (item.isCustomEntry && !allowCustomOnline) {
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
                        val nextTotal = when {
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

    private fun launchSeriesFetch(item: MediaItemEntity) {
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

    private fun refreshNextAiringEpisode(item: MediaItemEntity? = null) {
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

    private var seasonEpisodesJob: kotlinx.coroutines.Job? = null

    private fun decorateEpisodesWithFillers(
        seasonNumber: Int,
        episodes: List<MediaEpisode>,
        malIdForSeason: Long?
    ): List<MediaEpisode> {
        val rootMalId = _seasonMalIds.value[1] ?: _previewItem.value?.malId ?: latestRoomItemCache[_mediaId.value]?.malId
        val rootFillers = rootMalId?.let { _fillerInfoMap.value[it] }.orEmpty()
        val seasonFillers = malIdForSeason?.let { _fillerInfoMap.value[it] }.orEmpty()
        if (rootFillers.isEmpty() && seasonFillers.isEmpty()) return episodes
        val offset = getCumulativeOffsetForSeason(seasonNumber)
        return episodes.map { ep ->
            val absoluteNum = offset + ep.episodeNumber
            val info = (if (seasonNumber > 1 && rootFillers.containsKey(absoluteNum)) rootFillers[absoluteNum] else null)
                ?: seasonFillers[ep.episodeNumber]
                ?: rootFillers[absoluteNum]
                ?: seasonFillers[absoluteNum]
            if (info != null) ep.copy(isFiller = info.isFiller, isRecap = info.isRecap) else ep
        }
    }

    private fun isPlaceholderEpisodeList(eps: List<MediaEpisode>): Boolean =
        eps.isNotEmpty() && eps.all { it.id < 0L && it.title == "Episode ${it.episodeNumber}" }

    private fun areEpisodeRatingsCacheValid(
        eps: List<MediaEpisode>,
        omdbKey: String
    ): Boolean {
        val hasKey = omdbKey.isNotBlank() || com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistApiKey.isNotBlank()
        return if (!hasKey) {
            eps.all { it.voteAverage == null }
        } else {
            eps.any { it.ratingSource == "IMDb" } || eps.all { it.voteAverage == null }
        }
    }

    private fun resolveResumeSeasonNumber(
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

    fun selectSeason(seasonNumber: Int, isUserAction: Boolean = true) {
        if (isUserAction) {
            hasUserManuallySelectedSeason = true
        }
        _selectedSeasonNumber.value = seasonNumber
        reloadCommentsForSeason(seasonNumber)

        val previewItem = _previewItem.value
        val activeItem = previewItem ?: latestRoomItemCache[_mediaId.value]
        val rootMalId = _seasonMalIds.value[1] ?: activeItem?.malId
        val malIdForSeason = _seasonMalIds.value[seasonNumber] ?: rootMalId
        if (rootMalId != null && rootMalId > 0 && !_fillerInfoMap.value.containsKey(rootMalId)) {
            loadFillersForMalId(rootMalId, activeItem?.title)
        }
        if (malIdForSeason != null && malIdForSeason > 0 && malIdForSeason != rootMalId && !_fillerInfoMap.value.containsKey(malIdForSeason)) {
            loadFillersForMalId(malIdForSeason, activeItem?.title)
        }

        val linkedEntity = _siblingSeasonEntities.value[seasonNumber]?.takeIf {
            it.id > 0L && it.id != activeItem?.id
        }
        val inMemory = _episodesBySeason.value[seasonNumber]
        val hasRealInMemory = !inMemory.isNullOrEmpty() && (linkedEntity == null || !isPlaceholderEpisodeList(inMemory))
        if (hasRealInMemory) {
            val decorated = decorateEpisodesWithFillers(seasonNumber, inMemory!!, malIdForSeason)
            _realEpisodes.value = decorated
            if (decorated != inMemory) {
                _episodesBySeason.value = _episodesBySeason.value + (seasonNumber to decorated)
            }
            return
        }

        if (linkedEntity == null) {
            val tmdbId = activeItem?.tmdbId ?: SeriesContentMemoryCache.resolvedTmdbIdCache[_mediaId.value]
            val cachedOmdb = PreferenceManager.cachedOmdbApiKey.trim()
            SeriesContentMemoryCache.findSeasonEpisodes(activeItem, tmdbId, seasonNumber, _mediaId.value)
                ?.takeIf { areEpisodeRatingsCacheValid(it, cachedOmdb) }
                ?.let { cached ->
                    val decorated = decorateEpisodesWithFillers(seasonNumber, cached, malIdForSeason)
                    _realEpisodes.value = decorated
                    _episodesBySeason.value = _episodesBySeason.value + (seasonNumber to decorated)
                    return
                }
        } else if (!inMemory.isNullOrEmpty()) {
            _realEpisodes.value = inMemory
        }

        seasonEpisodesJob?.cancel()
        seasonEpisodesJob = viewModelScope.launch(Dispatchers.IO) {
            val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?: PreferenceManager.cachedTmdbApiKey.trim()
            val omdbKey = preferenceManager?.omdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?.also { PreferenceManager.cachedOmdbApiKey = it }
                ?: PreferenceManager.cachedOmdbApiKey.trim()
            if (linkedEntity != null) {
                val realEps = fetchRealEpisodesForLinkedEntity(linkedEntity, seasonNumber, tmdbKey)
                if (realEps.isNotEmpty()) {
                    val siblingMal = linkedEntity.malId ?: malIdForSeason
                    val enrichedEps = decorateEpisodesWithFillers(seasonNumber, realEps, siblingMal)
                    _episodesBySeason.update { it + (seasonNumber to enrichedEps) }
                    _realSeasons.update { seasons ->
                        seasons.map { s ->
                            if (s.seasonNumber == seasonNumber) s.copy(episodeCount = enrichedEps.size) else s
                        }
                    }
                    if (_selectedSeasonNumber.value == seasonNumber) {
                        _realEpisodes.value = enrichedEps
                    }
                }
                return@launch
            }

            val dbItem = activeItem ?: repository.getMediaById(_mediaId.value).firstOrNull()
            val resolvedTmdbId = dbItem?.tmdbId ?: SeriesContentMemoryCache.resolvedTmdbIdCache[_mediaId.value] ?: return@launch
            val currentTitle = dbItem?.title
            val resolvedImdbId = dbItem?.imdbId
            val resolvedAnilistId = dbItem?.anilistId
            val eps = enrichmentRepository.fetchTvSeasonEpisodes(resolvedTmdbId, seasonNumber, tmdbKey, resolvedImdbId, currentTitle, resolvedAnilistId)
            if (eps.isNotEmpty()) {
                val enrichedEps = decorateEpisodesWithFillers(seasonNumber, eps, malIdForSeason)
                SeriesContentMemoryCache.putSeasonEpisodes(dbItem, resolvedTmdbId, seasonNumber, enrichedEps)
                _episodesBySeason.value = _episodesBySeason.value + (seasonNumber to enrichedEps)
                _realEpisodes.value = enrichedEps
            }
        }
    }

    fun toggleSkipFillers() {
        _isFillerSkipEnabled.update { !it }
    }

    private suspend fun ensureLibraryMediaId(): Long {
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

    fun markWatchedUpToWithFillerChoice(episode: MediaEpisode, markFillersWatched: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0) return@launch
            val pairs = getEpisodesToMarkWatchedUpTo(episode.seasonNumber, episode.episodeNumber, skipFillers = !markFillersWatched)
            val targetProgress = calculateCumulativeProgress(episode.seasonNumber, episode.episodeNumber)
            val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
            applyEpisodePairsAcrossSiblings(
                activeMediaId = mediaId,
                activeItem = item,
                pairs = pairs,
                watched = true,
                fallbackTargetProgress = targetProgress
            )
        }
    }

    private fun getCumulativeOffsetForSeason(seasonNumber: Int): Int {
        val seasons = _realSeasons.value
        if (seasons.isEmpty() || seasonNumber <= 1) return 0
        return seasons
            .filter { it.seasonNumber in 1 until seasonNumber }
            .sumOf { it.episodeCount }
    }

    private fun loadFillersForMalId(malId: Long, showTitle: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val titleForLookup = showTitle ?: _previewItem.value?.title ?: latestRoomItemCache[_mediaId.value]?.title
            val fillers = enrichmentRepository.fetchEpisodeFillers(malId, titleForLookup)
            if (fillers.isNotEmpty()) {
                _fillerInfoMap.update { it + (malId to fillers) }
                val activeItem = _previewItem.value ?: latestRoomItemCache[_mediaId.value]
                val tmdbId = activeItem?.tmdbId ?: SeriesContentMemoryCache.resolvedTmdbIdCache[_mediaId.value]
                val currentSeason = _selectedSeasonNumber.value
                val seasonMalId = _seasonMalIds.value[currentSeason] ?: malId
                _realEpisodes.update { list ->
                    decorateEpisodesWithFillers(currentSeason, list, seasonMalId)
                }
                _episodesBySeason.update { map ->
                    map.mapValues { (sNum, eps) ->
                        val sMal = _seasonMalIds.value[sNum] ?: malId
                        val decorated = decorateEpisodesWithFillers(sNum, eps, sMal)
                        SeriesContentMemoryCache.putSeasonEpisodes(activeItem, tmdbId, sNum, decorated)
                        decorated
                    }
                }
            }
        }
    }

    fun stepChapterProgress(delta: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0) return@launch
            val item = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
            val currentCh = item.currentProgress.toInt().coerceAtLeast(0)
            val maxCap = item.totalProgress?.toInt()?.takeIf { it > 0 }
            val nextCh = (currentCh + delta).coerceAtLeast(0).let { n ->
                if (maxCap != null) n.coerceAtMost(maxCap) else n
            }
            applyReadingProgressTarget(mediaId, item, nextCh)
        }
    }

    fun jumpToChapterOrVolume(target: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0) return@launch
            val item = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
            val maxCap = item.totalProgress?.toInt()?.takeIf { it > 0 }
            val clamped = target.coerceAtLeast(0).let { n ->
                if (maxCap != null) n.coerceAtMost(maxCap) else n
            }
            applyReadingProgressTarget(mediaId, item, clamped)
        }
    }

    private suspend fun applyReadingProgressTarget(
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

    private fun calculateCumulativeProgress(targetSeason: Int, targetEpisode: Int): Double {
        val activeItem = _previewItem.value ?: latestRoomItemCache[_mediaId.value]
        if (activeItem?.mediaType == MediaType.MANGA || activeItem?.mediaType == MediaType.NOVEL) {
            return targetEpisode.coerceAtLeast(0).toDouble()
        }
        var cumulative = 0
        val sortedSeasons = _realSeasons.value.filter { it.seasonNumber > 0 }.sortedBy { it.seasonNumber }
        for (s in sortedSeasons) {
            if (s.seasonNumber < targetSeason) {
                val count = _episodesBySeason.value[s.seasonNumber]?.size ?: s.episodeCount
                cumulative += count
            } else if (s.seasonNumber == targetSeason) {
                cumulative += targetEpisode
                break
            }
        }
        return if (cumulative > 0) cumulative.toDouble() else targetEpisode.coerceAtLeast(0).toDouble()
    }

    private fun getEpisodesToMarkWatchedUpTo(targetSeason: Int, targetEpisode: Int, skipFillers: Boolean = false): List<Pair<Int, Int>> {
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

    private suspend fun refreshSiblingSeasonBridge() {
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

    private suspend fun applyEpisodePairsAcrossSiblings(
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

    fun toggleEpisodeWatched(episode: MediaEpisode) {
        hasUserManuallySelectedSeason = true
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0) return@launch
            val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
            if (episode.isExtra) {
                val currentProgress = repository.getEpisodeProgressOnce(mediaId)
                val isCurrentlyWatched = currentProgress.any {
                    it.isWatched && it.seasonNumber == episode.seasonNumber && it.episodeNumber == episode.episodeNumber
                }
                repository.setEpisodeWatched(mediaId, episode.seasonNumber, episode.episodeNumber, !isCurrentlyWatched)
                return@launch
            }
            val totalEps = _episodesBySeason.value.values.sumOf { it.size }.coerceAtLeast(_realEpisodes.value.size)
            val isLargeReadingEntry = (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) && totalEps > 200
            if (isLargeReadingEntry) {
                val currentlyRead = episode.episodeNumber <= item.currentProgress.toInt()
                val targetCh = if (currentlyRead) (episode.episodeNumber - 1).coerceAtLeast(0) else episode.episodeNumber
                applyReadingProgressTarget(mediaId, item, targetCh)
                return@launch
            }

            val currentProgress = repository.getEpisodeProgressOnce(mediaId)
            val localWatched = currentProgress.filter { it.isWatched }.map { it.seasonNumber to it.episodeNumber }.toSet()
            val effectiveWatched = localWatched + _siblingSeasonWatched.value
            val isCurrentlyWatched = (episode.seasonNumber to episode.episodeNumber) in effectiveWatched
            if (!isCurrentlyWatched) {
                val pairs = getEpisodesToMarkWatchedUpTo(episode.seasonNumber, episode.episodeNumber, skipFillers = _isFillerSkipEnabled.value)
                val targetProgress = calculateCumulativeProgress(episode.seasonNumber, episode.episodeNumber)
                applyEpisodePairsAcrossSiblings(mediaId, item, pairs, watched = true, fallbackTargetProgress = targetProgress)
            } else {
                val seasonEps = (_episodesBySeason.value[episode.seasonNumber]
                    ?: _realEpisodes.value.filter { it.seasonNumber == episode.seasonNumber })
                    .filter { !it.isExtra }
                val epsToUnmark = seasonEps.filter { it.episodeNumber >= episode.episodeNumber }
                val pairs = if (epsToUnmark.isNotEmpty()) {
                    epsToUnmark.map { it.seasonNumber to it.episodeNumber }
                } else {
                    effectiveWatched.filter { it.first == episode.seasonNumber && it.second >= episode.episodeNumber && it.second < 100_000 }.toList()
                        .ifEmpty { listOf(episode.seasonNumber to episode.episodeNumber) }
                }
                val targetProgress = calculateCumulativeProgress(episode.seasonNumber, episode.episodeNumber - 1).coerceAtLeast(0.0)
                applyEpisodePairsAcrossSiblings(mediaId, item, pairs, watched = false, fallbackTargetProgress = targetProgress)
            }
        }
    }

    fun toggleSingleEpisodeWatched(episode: MediaEpisode) {
        hasUserManuallySelectedSeason = true
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0) return@launch
            val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
            val currentRows = repository.getEpisodeProgressOnce(mediaId)
            val isReadingType = item.mediaType == MediaType.MANGA ||
                item.mediaType == MediaType.NOVEL ||
                item.mediaType == MediaType.BOOK ||
                item.mediaType == MediaType.COMIC ||
                item.mediaType == MediaType.FANFICTION

            // If this is a reading entry that previously only tracked scalar progress with no row records,
            // seed the existing 1..currentProgress rows first so toggling a single chapter preserves prior reads.
            if (isReadingType && currentRows.isEmpty() && item.currentProgress >= 1.0 && !episode.isExtra) {
                val seedCount = item.currentProgress.toInt().coerceIn(1, 2000)
                val seedPairs = (1..seedCount).map { episode.seasonNumber to it }
                repository.setMultipleEpisodesWatched(mediaId, seedPairs, isWatched = true)
            }

            val updatedRowsBefore = repository.getEpisodeProgressOnce(mediaId)
            val watchedSetBefore = updatedRowsBefore.filter { it.isWatched }
                .map { it.seasonNumber to it.episodeNumber }
                .toSet()
            val isCurrentlyWatched = (episode.seasonNumber to episode.episodeNumber) in watchedSetBefore
            val newWatched = !isCurrentlyWatched

            repository.setEpisodeWatched(mediaId, episode.seasonNumber, episode.episodeNumber, newWatched)

            if (episode.isExtra) return@launch

            val watchedSetAfter = if (newWatched) {
                watchedSetBefore + (episode.seasonNumber to episode.episodeNumber)
            } else {
                watchedSetBefore - (episode.seasonNumber to episode.episodeNumber)
            }.filter { it.second in 1 until 100_000 }.toSet()

            // Compute contiguous prefix starting from episode 1 in order
            val orderedEpisodes = _episodesBySeason.value.toSortedMap().values
                .flatten()
                .filter { !it.isExtra && it.episodeNumber > 0 }
                .ifEmpty { _realEpisodes.value.filter { !it.isExtra && it.episodeNumber > 0 } }

            var contiguousCount = 0
            if (orderedEpisodes.isNotEmpty()) {
                for (ep in orderedEpisodes) {
                    if ((ep.seasonNumber to ep.episodeNumber) in watchedSetAfter) {
                        contiguousCount++
                    } else {
                        break
                    }
                }
            } else {
                var n = 1
                while ((episode.seasonNumber to n) in watchedSetAfter) {
                    contiguousCount = n
                    n++
                }
            }
            val isContiguous = watchedSetAfter.size == contiguousCount
            val newProgress = contiguousCount.toDouble()
            val newStatus = if (newWatched && item.status == TrackingStatus.PLAN_TO_TRACK) {
                TrackingStatus.IN_PROGRESS
            } else {
                item.status
            }
            val updatedItem = item.copy(
                currentProgress = newProgress,
                status = newStatus,
                lastUpdated = System.currentTimeMillis()
            )
            repository.updateMedia(updatedItem)
            if (PreferenceManager.cachedTrackerAutoPushEnabled) {
                trackerSyncEngine?.pushSingleEpisodeWatched(
                    item = updatedItem,
                    seasonNumber = episode.seasonNumber,
                    episodeNumber = episode.episodeNumber,
                    isWatched = newWatched,
                    isContiguous = isContiguous,
                    newSequentialProgress = newProgress
                )
            }
        }
    }

    fun markPreviousEpisodesWatched(episode: MediaEpisode) {
        if (episode.isExtra) {
            toggleEpisodeWatched(episode)
            return
        }
        hasUserManuallySelectedSeason = true
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0) return@launch
            val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
            val totalEps = _episodesBySeason.value.values.sumOf { it.size }.coerceAtLeast(_realEpisodes.value.size)
            val isLargeReadingEntry = (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) && totalEps > 200
            if (isLargeReadingEntry) {
                applyReadingProgressTarget(mediaId, item, episode.episodeNumber)
                return@launch
            }

            val pairs = getEpisodesToMarkWatchedUpTo(episode.seasonNumber, episode.episodeNumber, skipFillers = _isFillerSkipEnabled.value)
            val targetProgress = calculateCumulativeProgress(episode.seasonNumber, episode.episodeNumber)
            applyEpisodePairsAcrossSiblings(mediaId, item, pairs, watched = true, fallbackTargetProgress = targetProgress)
        }
    }

    fun toggleSeasonWatched(seasonNumber: Int) {
        hasUserManuallySelectedSeason = true
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0) return@launch
            val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
            val seasonObj = _realSeasons.value.firstOrNull { it.seasonNumber == seasonNumber }
            val seasonEps = (_episodesBySeason.value[seasonNumber]
                ?: _realEpisodes.value.filter { it.seasonNumber == seasonNumber })
                .filter { !it.isExtra }
            val totalEps = _episodesBySeason.value.values.sumOf { it.size }.coerceAtLeast(_realEpisodes.value.size)
            val isLargeReadingEntry = (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) && totalEps > 200
            if (isLargeReadingEntry) {
                val lastCh = seasonEps.maxOfOrNull { it.episodeNumber } ?: 0
                val firstCh = seasonEps.minOfOrNull { it.episodeNumber } ?: 1
                val allBookRead = lastCh > 0 && item.currentProgress.toInt() >= lastCh
                val nextTarget = if (allBookRead) (firstCh - 1).coerceAtLeast(0) else lastCh
                applyReadingProgressTarget(mediaId, item, nextTarget)
                return@launch
            }

            val currentProgress = repository.getEpisodeProgressOnce(mediaId)
            val combinedWatched = currentProgress.filter { it.isWatched }.map { it.seasonNumber to it.episodeNumber }.toSet() +
                _siblingSeasonWatched.value
            val fallbackCount = (seasonObj?.episodeCount ?: 0).coerceAtLeast(0)
            val allSeasonPairs = if (seasonEps.isNotEmpty()) {
                seasonEps.map { it.seasonNumber to it.episodeNumber }
            } else if (fallbackCount > 0) {
                (1..fallbackCount).map { seasonNumber to it }
            } else emptyList()
            if (allSeasonPairs.isEmpty()) return@launch

            val allWatched = allSeasonPairs.all { it in combinedWatched }
            val targetPairs = if (!allWatched && _isFillerSkipEnabled.value && seasonEps.isNotEmpty()) {
                seasonEps.filter { !it.isFiller }.map { it.seasonNumber to it.episodeNumber }.ifEmpty { allSeasonPairs }
            } else {
                allSeasonPairs
            }
            applyEpisodePairsAcrossSiblings(mediaId, item, targetPairs, watched = !allWatched)
        }
    }

    fun markPreviousSeasonsWatched(
        seasonNumber: Int,
        orderedSeasonNumbers: List<Int>? = null
    ) {
        hasUserManuallySelectedSeason = true
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0) return@launch
            val item = repository.getMediaByIdOnce(mediaId) ?: return@launch
            val earlierSeasons = if (!orderedSeasonNumbers.isNullOrEmpty()) {
                val targetPos = orderedSeasonNumbers.indexOf(seasonNumber)
                val earlierSet = if (targetPos > 0) orderedSeasonNumbers.take(targetPos).toSet() else emptySet()
                _realSeasons.value.filter { it.seasonNumber in earlierSet }
            } else {
                _realSeasons.value
                    .filter { it.seasonNumber in 1 until seasonNumber }
                    .sortedBy { it.seasonNumber }
            }
            if (earlierSeasons.isEmpty()) return@launch

            val totalEps = _episodesBySeason.value.values.sumOf { it.size }.coerceAtLeast(_realEpisodes.value.size)
            val isLargeReadingEntry = (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.MANGA) && totalEps > 200
            if (isLargeReadingEntry) {
                val maxPrevCh = earlierSeasons.maxOfOrNull { s ->
                    _episodesBySeason.value[s.seasonNumber]?.filter { !it.isExtra }?.maxOfOrNull { it.episodeNumber } ?: 0
                } ?: 0
                if (maxPrevCh > 0) applyReadingProgressTarget(mediaId, item, maxPrevCh)
                return@launch
            }

            val skipFillers = _isFillerSkipEnabled.value
            val pairs = mutableListOf<Pair<Int, Int>>()
            earlierSeasons.forEach { s ->
                val sEps = _episodesBySeason.value[s.seasonNumber]
                if (!sEps.isNullOrEmpty()) {
                    val filtered = if (skipFillers) sEps.filter { !it.isFiller } else sEps
                    pairs.addAll(filtered.map { it.seasonNumber to it.episodeNumber })
                } else if (s.episodeCount > 0) {
                    pairs.addAll((1..s.episodeCount).map { s.seasonNumber to it })
                }
            }
            if (pairs.isNotEmpty()) {
                applyEpisodePairsAcrossSiblings(mediaId, item, pairs.distinct(), watched = true)
            }
        }
    }

    fun postDiscussionComment(content: String, tag: String?, parentId: String?) {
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

    fun voteDiscussionComment(commentId: String, voteType: Int) {
        val cid = commentId.toLongOrNull() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            dantotsuCommentsRepository.vote(cid, voteType)
        }
    }

    fun editDiscussionComment(commentId: String, newContent: String) {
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

    fun deleteDiscussionComment(commentId: String) {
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

    fun reloadCommentsForSeason(seasonNumber: Int) {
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

    fun applyPreferredTitleLanguage(pref: PreferredTitleLanguage) {
        _preferredTitleLanguage.value = pref
    }

    fun togglePreferredTitle() {
        viewModelScope.launch(Dispatchers.IO) {
            val currentItem = _previewItem.value
                ?: (if (_mediaId.value > 0) repository.getMediaById(_mediaId.value).firstOrNull() else null)
                ?: return@launch
            val eng = _englishTitle.value
            val rom = _romajiTitle.value ?: currentItem.nativeTitle
            if (eng.isNullOrBlank() && rom.isNullOrBlank()) return@launch

            val newTitle = if (!eng.isNullOrBlank() && currentItem.title.equals(eng, ignoreCase = true)) {
                rom ?: currentItem.title
            } else {
                eng ?: currentItem.title
            }

            if (newTitle == currentItem.title) return@launch

            val newNative = if (newTitle == eng) (rom ?: currentItem.nativeTitle) else (eng ?: currentItem.nativeTitle)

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

    private fun updateCommentContentHelper(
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

    private fun deleteCommentHelper(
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

    private fun insertNestedReplyHelper(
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

    private fun replaceAuxStateForTarget(
        cached: CachedDetailAux?,
        fallbackLogo: String?,
        targetItem: MediaItemEntity?,
        targetId: Long
    ) {
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val cachedLogo = cached?.heroClearLogoUrl?.takeIf {
            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }
        val repoCachedLogo = targetItem?.let {
            EnrichmentRepository.getCachedClearart(it)?.takeIf { url ->
                !url.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
            }
        }
        _heroClearLogoUrl.value = cachedLogo ?: fallbackLogo ?: repoCachedLogo

        _activeDiscussionAniListId.value = null
        _activeDiscussionTag.value = null
        _activeDiscussionSort.value = "newest"
        _discussionComments.value = if ((targetItem?.mediaType == MediaType.VISUAL_NOVEL || targetItem?.mediaType == MediaType.GAME || targetItem?.mediaType == MediaType.BOOK) && cached != null) {
            cached.vnDiscussionComments
        } else {
            emptyList()
        }
        _fillerInfoMap.value = emptyMap()

        _recommendations.value = cached?.recommendations.orEmpty()
        _reviews.value = cached?.reviews.orEmpty()
        _cast.value = cached?.cast.orEmpty()
        _trailers.value = cached?.trailers.orEmpty()
        _companies.value = cached?.companies.orEmpty()
        _collectionName.value = cached?.collectionName
        _collectionItems.value = cached?.collectionItems.orEmpty()
        _animeCharacters.value = cached?.animeCharacters.orEmpty()
        _animeStaff.value = cached?.animeStaff.orEmpty()
        _animeRelations.value = cached?.animeRelations.orEmpty()
        _animeAiring.value = cached?.animeAiring
        _nextAiringEpisode.value = cached?.nextAiringEpisode
        _englishTitle.value = cached?.englishTitle
        _romajiTitle.value = cached?.romajiTitle
        _seasonAniListIds.value = cached?.seasonAniListIds.orEmpty()
        _seasonMalIds.value = cached?.seasonMalIds.orEmpty()
        _siblingSeasonWatched.value = emptySet()
        _siblingSeasonEntities.value = emptyMap()
        hydratedLinkedSeasonKeys.clear()
        _synonyms.value = cached?.synonyms.orEmpty()
        _tags.value = cached?.tags.orEmpty()
        _popularity.value = cached?.popularity
        _favourites.value = cached?.favourites
        _durationMinutes.value = cached?.durationMinutes
        _format.value = cached?.format
        _season.value = cached?.season
        _seasonYear.value = cached?.seasonYear
        _source.value = cached?.source
        _countryOfOrigin.value = cached?.countryOfOrigin
        _startDate.value = cached?.startDate
        _endDate.value = cached?.endDate
        _externalLinks.value = cached?.externalLinks.orEmpty()
        _isMangaSeasonGrouped.value = cached?.isMangaSeasonGrouped ?: false
        _novelDetailMeta.value = cached?.novelDetailMeta ?: NovelDetailMeta()
        _vnDetailMeta.value = cached?.vnDetailMeta ?: VnDetailMeta()
        _gameDetailMeta.value = cached?.gameDetailMeta ?: GameDetailMeta()
        _bookDetailMeta.value = cached?.bookDetailMeta ?: BookDetailMeta()
        _watchProviders.value = null
        _isLoadingWatchProviders.value = false
        _awards.value = emptyList()
        lastWatchAwardsKey = null
        hasUserManuallySelectedSeason = false
        autoSeasonAppliedForMediaId = null

        val resolvedTmdb = targetItem?.tmdbId ?: (if (targetId > 0L) SeriesContentMemoryCache.resolvedTmdbIdCache[targetId] else null)
        val cachedSeasons = SeriesContentMemoryCache.findSeasons(targetItem, resolvedTmdb, targetId, targetItem?.anilistId)
        val cachedGrouped = SeriesContentMemoryCache.findEpisodesBySeason(targetItem, resolvedTmdb, targetId, targetItem?.anilistId)
        val validSeasons = cachedSeasons?.filter { it.seasonNumber > 0 || it.episodeCount > 0 }.orEmpty()
        if (validSeasons.isNotEmpty()) {
            _realSeasons.value = validSeasons
            _episodesBySeason.value = cachedGrouped.orEmpty()
            val cachedWatched = if (targetId > 0L) {
                latestEpisodeProgressCache[targetId].orEmpty()
                    .filter { it.isWatched }
                    .map { it.seasonNumber to it.episodeNumber }
                    .toSet() + _siblingSeasonWatched.value
            } else emptySet()
            val defaultSeason = if (targetItem == null || targetItem.mediaType == MediaType.SHOW || targetItem.mediaType == MediaType.ANIME) {
                resolveResumeSeasonNumber(
                    seasons = validSeasons,
                    episodesBySeason = cachedGrouped.orEmpty(),
                    watchedEpisodes = cachedWatched,
                    currentProgress = targetItem?.currentProgress?.toInt() ?: 0,
                    preferredLinkedSeason = targetItem?.linkedSeasonNumber
                )
            } else {
                validSeasons.firstOrNull { it.seasonNumber > 0 }?.seasonNumber
                    ?: validSeasons.first().seasonNumber
            }
            _selectedSeasonNumber.value = defaultSeason
            _realEpisodes.value = cachedGrouped?.get(defaultSeason).orEmpty()
            if (!cachedGrouped.isNullOrEmpty()) {
                refreshNextAiringEpisode(targetItem)
            }
        } else {
            _realSeasons.value = emptyList()
            _episodesBySeason.value = emptyMap()
            _realEpisodes.value = emptyList()
        }
    }

    private fun applyCachedAux(cached: CachedDetailAux?, fallbackLogo: String?) {
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        val cachedLogo = cached?.heroClearLogoUrl?.takeIf {
            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }
        _heroClearLogoUrl.value = cachedLogo ?: fallbackLogo
        if (cached == null) return

        _recommendations.value = cached.recommendations
        _reviews.value = cached.reviews
        _cast.value = cached.cast
        _trailers.value = cached.trailers
        _companies.value = cached.companies
        _collectionName.value = cached.collectionName
        _collectionItems.value = cached.collectionItems
        _animeCharacters.value = cached.animeCharacters
        _animeStaff.value = cached.animeStaff
        _animeRelations.value = cached.animeRelations
        _animeAiring.value = cached.animeAiring
        _nextAiringEpisode.value = cached.nextAiringEpisode
        _englishTitle.value = cached.englishTitle
        _romajiTitle.value = cached.romajiTitle
        _seasonAniListIds.value = cached.seasonAniListIds
        _seasonMalIds.value = cached.seasonMalIds
        _synonyms.value = cached.synonyms
        _tags.value = cached.tags
        _popularity.value = cached.popularity
        _favourites.value = cached.favourites
        _durationMinutes.value = cached.durationMinutes
        _format.value = cached.format
        _season.value = cached.season
        _seasonYear.value = cached.seasonYear
        _source.value = cached.source
        _countryOfOrigin.value = cached.countryOfOrigin
        _startDate.value = cached.startDate
        _endDate.value = cached.endDate
        _externalLinks.value = cached.externalLinks
        _isMangaSeasonGrouped.value = cached.isMangaSeasonGrouped
        _novelDetailMeta.value = cached.novelDetailMeta
        _vnDetailMeta.value = cached.vnDetailMeta
        _gameDetailMeta.value = cached.gameDetailMeta
        _bookDetailMeta.value = cached.bookDetailMeta
        if (cached.vnDiscussionComments.isNotEmpty() && _discussionComments.value.isEmpty()) {
            _discussionComments.value = cached.vnDiscussionComments
        }
    }

    private fun restoreSeriesFromMemoryCache(targetItem: MediaItemEntity?, targetId: Long) {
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

    private fun resolveAuxCache(targetId: Long, item: MediaItemEntity?): CachedDetailAux? {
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

    private fun navigateToSibling(targetId: Long, immediate: MediaItemEntity?): Boolean {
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

    fun navigateToPrevious(): Boolean {
        val siblings = _stableSiblingIds.value.ifEmpty {
            ActiveSiblingHolder.activeSiblingIds
        }
        if (siblings.isEmpty()) return false
        val currentId = _mediaId.value
        val currentIndex = siblings.indexOf(currentId)
        val prevIndex = if (currentIndex > 0) currentIndex - 1 else siblings.size - 1
        val prevId = siblings[prevIndex]
        if (prevId == currentId) return false
        return navigateToSibling(prevId, _previousItem.value?.takeIf { it.id == prevId })
    }

    fun navigateToNext(): Boolean {
        val siblings = _stableSiblingIds.value.ifEmpty {
            ActiveSiblingHolder.activeSiblingIds
        }
        if (siblings.isEmpty()) return false
        val currentId = _mediaId.value
        val currentIndex = siblings.indexOf(currentId)
        val nextIndex = if (currentIndex in 0 until siblings.size - 1) currentIndex + 1 else 0
        val nextId = siblings[nextIndex]
        if (nextId == currentId) return false
        return navigateToSibling(nextId, _nextItem.value?.takeIf { it.id == nextId })
    }

    fun updateProgress(newProgress: Double) {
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

    fun updatePlaytime(hours: Double) {
        viewModelScope.launch {
            val item = uiState.value.item ?: return@launch
            repository.updateMedia(item.copy(playtimeHours = hours.coerceAtLeast(0.0)))
        }
    }

    fun togglePlatform(platform: String) {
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

    private suspend fun resolveUpgradedTmdbBanner(
        item: MediaItemEntity,
        tmdbBackdropUrl: String?
    ): String? {
        if (item.mediaType !in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE)) return item.bannerUrl
        if (item.isCustomEntry) return item.bannerUrl
        if (!item.customBannerPath.isNullOrBlank() || item.artworkRole != "DEFAULT") return item.bannerUrl
        val candidate = tmdbBackdropUrl?.takeIf { it.isNotBlank() } ?: return item.bannerUrl
        val excluded = item.excludedArtSet()
        if (isArtSourceExcluded(candidate, excluded, "TMDB")) return item.bannerUrl

        val prefs = preferenceManager ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
        val disabledSources = runCatching { prefs?.getBannerDisabledArtSources(item.mediaType)?.firstOrNull() }.getOrNull().orEmpty()
        if ("TMDb" in disabledSources) return item.bannerUrl

        val currentBanner = item.bannerUrl?.takeIf { it.isNotBlank() }
            ?: return candidate

        // Keep an already-persisted TMDB backdrop stable so swiping onto an entry
        // never flashes and swaps the banner 300ms after landing.
        if (currentBanner.contains("image.tmdb.org", ignoreCase = true)) {
            return currentBanner
        }

        val currentSourceName = when {
            currentBanner.contains("anilist.co", ignoreCase = true) -> "AniList GraphQL"
            currentBanner.contains("bgm.tv", ignoreCase = true) || currentBanner.contains("bangumi", ignoreCase = true) -> "Bangumi"
            currentBanner.contains("kitsu", ignoreCase = true) -> "Kitsu"
            currentBanner.contains("mangadex", ignoreCase = true) -> "MangaDex API"
            currentBanner.contains("tvmaze", ignoreCase = true) -> "TVMaze"
            currentBanner.contains("thetvdb", ignoreCase = true) -> "TheTVDB"
            else -> null
        } ?: return item.bannerUrl

        val priority = runCatching { prefs?.getBannerArtSourcePriority(item.mediaType)?.firstOrNull() }.getOrNull()
            ?: PreferenceManager.getDefaultBannerSourcesFor(item.mediaType)
        val tmdbRank = priority.indexOf("TMDb")
        val currentRank = priority.indexOf(currentSourceName)
        return if (tmdbRank in 0 until currentRank) candidate else item.bannerUrl
    }

    private fun canonicalArtExclusionKey(raw: String): String = raw.trim().uppercase()
        .removeSuffix(" GRAPHQL")
        .removeSuffix(" API")
        .removeSuffix(" KANA")
        .trim()

    private fun MediaItemEntity.excludedArtSet(): Set<String> =
        excludedArtSources
            ?.split(",")
            ?.map { canonicalArtExclusionKey(it) }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()

    private fun inferArtSourceFromUrl(url: String?, fallbackSource: String? = null): String? {
        val u = url.orEmpty().lowercase()
        return when {
            "wikimedia.org" in u || "wikipedia.org" in u -> "WIKIMEDIA COMMONS"
            "openlibrary.org" in u -> "OPEN LIBRARY"
            "hardcover" in u -> "HARDCOVER"
            "mzstatic.com" in u || "apple.com" in u -> "APPLE BOOKS"
            "googleapis.com/books" in u || "books.google" in u -> "GOOGLE BOOKS"
            "bookwalker.jp" in u -> "BOOKWALKER"
            "ranobedb.org" in u -> "RANOBEDB"
            "mangadex.org" in u -> "MANGADEX"
            "steamgriddb" in u -> "STEAMGRIDDB"
            "steamstatic.com" in u || "steampowered.com" in u -> "STEAM"
            "igdb.com" in u -> "IGDB"
            "vndb.org" in u -> "VNDB"
            "tmdb.org" in u || "themoviedb.org" in u -> "TMDB"
            "tvmaze.com" in u -> "TVMAZE"
            "comicvine" in u -> "COMIC VINE"
            "fanart.tv" in u -> "FANART.TV"
            "anilist.co" in u -> "ANILIST"
            "myanimelist.net" in u -> "MYANIMELIST"
            "kitsu" in u -> "KITSU"
            "bgmtv" in u || "bgm.tv" in u || "lain.bgm.tv" in u -> "BANGUMI"
            "kuaikan" in u -> "KUAIKAN"
            "webtoons.com" in u || "naver.com" in u || "pstatic.net" in u -> "NAVER"
            else -> fallbackSource?.let { canonicalArtExclusionKey(it) }
        }
    }

    private fun isArtSourceExcluded(
        url: String?,
        excluded: Set<String>,
        fallbackSource: String? = null
    ): Boolean {
        if (excluded.isEmpty()) return false
        if ("ALL" in excluded) return true
        val inferred = inferArtSourceFromUrl(url, fallbackSource)?.let { canonicalArtExclusionKey(it) } ?: return false
        return inferred in excluded || excluded.any { inferred.startsWith("$it ") }
    }

    private fun updatePreviewEntity(transform: (MediaItemEntity) -> MediaItemEntity) {
        val current = _previewItem.value ?: return
        val updated = transform(current)
        _previewItem.value = updated
        _previewStack.update { stack ->
            if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
        }
    }

    private fun deleteLocalArtFileIfNeeded(path: String?) {
        if (path.isNullOrBlank() || path == "NONE" || path.startsWith("http://") || path.startsWith("https://")) return
        try {
            java.io.File(path).delete()
            com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(path)
        } catch (_: Exception) {
        }
    }

    fun updateCover(newCoverUrl: String) {
        viewModelScope.launch {
            val item = _previewItem.value ?: uiState.value.item ?: return@launch
            if (!item.customCoverPath.isNullOrBlank() && item.customCoverPath != newCoverUrl) {
                deleteLocalArtFileIfNeeded(item.customCoverPath)
            }
            val nextRole = if (item.artworkRole == "BANNER_AS_COVER") "DEFAULT" else item.artworkRole
            if (item.id > 0) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                repository.updateMedia(
                    latest.copy(
                        customCoverPath = newCoverUrl,
                        artworkRole = nextRole
                    )
                )
            }
            updatePreviewEntity {
                it.copy(
                    customCoverPath = newCoverUrl,
                    artworkRole = nextRole
                )
            }
        }
    }

    fun updateBanner(newBannerUrl: String) {
        viewModelScope.launch {
            val item = _previewItem.value ?: uiState.value.item ?: return@launch
            if (!item.customBannerPath.isNullOrBlank() && item.customBannerPath != newBannerUrl) {
                deleteLocalArtFileIfNeeded(item.customBannerPath)
            }
            val nextRole = if (item.artworkRole == "DISABLE_BANNER" || item.artworkRole == "COVER_AS_BANNER") {
                "DEFAULT"
            } else {
                item.artworkRole
            }
            if (item.id > 0) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                repository.updateMedia(
                    latest.copy(
                        customBannerPath = newBannerUrl,
                        artworkRole = nextRole
                    )
                )
            }
            updatePreviewEntity {
                it.copy(
                    customBannerPath = newBannerUrl,
                    artworkRole = nextRole
                )
            }
        }
    }

    fun updateCustomCoverPath(path: String?, context: android.content.Context? = null) {
        viewModelScope.launch {
            val item = _previewItem.value ?: uiState.value.item ?: return@launch
            if (!item.customCoverPath.isNullOrBlank() && item.customCoverPath != path) {
                deleteLocalArtFileIfNeeded(item.customCoverPath)
            }
            val nextRole = if (path != null && item.artworkRole == "BANNER_AS_COVER") "DEFAULT" else item.artworkRole
            if (item.id > 0) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                repository.updateMedia(latest.copy(customCoverPath = path, artworkRole = nextRole))
            }
            updatePreviewEntity { it.copy(customCoverPath = path, artworkRole = nextRole) }
        }
    }

    fun updateCustomBannerPath(path: String?, context: android.content.Context? = null) {
        viewModelScope.launch {
            val item = _previewItem.value ?: uiState.value.item ?: return@launch
            if (!item.customBannerPath.isNullOrBlank() && item.customBannerPath != path) {
                deleteLocalArtFileIfNeeded(item.customBannerPath)
            }
            val nextRole = when {
                path == "NONE" -> "DISABLE_BANNER"
                path != null && (item.artworkRole == "DISABLE_BANNER" || item.artworkRole == "COVER_AS_BANNER") -> "DEFAULT"
                path == null && item.artworkRole == "DISABLE_BANNER" -> "DEFAULT"
                else -> item.artworkRole
            }
            if (item.id > 0) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                repository.updateMedia(latest.copy(customBannerPath = path, artworkRole = nextRole))
            }
            updatePreviewEntity { it.copy(customBannerPath = path, artworkRole = nextRole) }
        }
    }

    fun resetCover(context: android.content.Context? = null) {
        viewModelScope.launch {
            val item = _previewItem.value ?: uiState.value.item ?: return@launch
            deleteLocalArtFileIfNeeded(item.customCoverPath)
            val nextRole = if (item.artworkRole == "BANNER_AS_COVER") "DEFAULT" else item.artworkRole
            if (item.id > 0) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                repository.updateMedia(latest.copy(customCoverPath = null, artworkRole = nextRole))
            }
            updatePreviewEntity { it.copy(customCoverPath = null, artworkRole = nextRole) }
        }
    }

    fun resetBanner(context: android.content.Context? = null) {
        viewModelScope.launch {
            val item = _previewItem.value ?: uiState.value.item ?: return@launch
            deleteLocalArtFileIfNeeded(item.customBannerPath)
            val nextRole = if (item.artworkRole == "DISABLE_BANNER" || item.artworkRole == "COVER_AS_BANNER") {
                "DEFAULT"
            } else {
                item.artworkRole
            }
            if (item.id > 0) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                repository.updateMedia(latest.copy(customBannerPath = null, artworkRole = nextRole))
            }
            updatePreviewEntity { it.copy(customBannerPath = null, artworkRole = nextRole) }
        }
    }

    fun toggleDisableBanner() {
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

    fun updateArtworkRole(role: String) {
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

    fun updateExcludedArtSources(sources: Set<String>) {
        viewModelScope.launch {
            val item = _previewItem.value ?: uiState.value.item ?: return@launch
            val serialized = sources
                .map { it.trim().uppercase() }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
                .joinToString(",")
                .takeIf { it.isNotBlank() }
            if (item.id > 0) {
                val latest = repository.getMediaById(item.id).firstOrNull() ?: item
                repository.updateMedia(latest.copy(excludedArtSources = serialized))
            }
            updatePreviewEntity { it.copy(excludedArtSources = serialized) }
        }
    }

    private var debouncedSyncJob: Job? = null

    private fun scheduleDebouncedAutoPush(updated: MediaItemEntity) {
        if (updated.id <= 0L) return
        if (!PreferenceManager.cachedTrackerAutoPushEnabled) return
        debouncedSyncJob?.cancel()
        debouncedSyncJob = viewModelScope.launch(Dispatchers.IO) {
            delay(1500L)
            trackerSyncEngine?.pushItemToTrackers(updated, null)
        }
    }

    fun updateRating(rating: Float?) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            val item = if (mediaId > 0L) {
                repository.getMediaByIdOnce(mediaId)
            } else null
            val target = item ?: uiState.value.item ?: return@launch
            val updated = target.copy(userRating = rating, lastUpdated = System.currentTimeMillis())
            if (updated.id > 0L) {
                repository.updateMedia(updated)
                latestRoomItemCache[updated.id] = updated
                scheduleDebouncedAutoPush(updated)
            }
            updatePreviewEntity { updated }
        }
    }

    fun updateStatus(
        status: TrackingStatus,
        onSyncResult: ((List<TrackerSyncOutcome>) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val mediaId = ensureLibraryMediaId()
            val live = if (mediaId > 0L) repository.getMediaByIdOnce(mediaId) else null
            val target = live ?: uiState.value.item ?: return@launch
            val nextStarted = target.startedAtMs ?: if (status == TrackingStatus.IN_PROGRESS) now else null
            val nextFinished = target.finishedAtMs ?: if (status == TrackingStatus.COMPLETED) now else null
            val updated = target.copy(
                status = status,
                startedAtMs = nextStarted,
                finishedAtMs = nextFinished,
                lastUpdated = now
            )
            if (updated.id > 0L) {
                repository.updateMedia(updated)
                latestRoomItemCache[updated.id] = updated
            }
            updatePreviewEntity { updated }

            // Push to unlocked trackers automatically
            val engine = trackerSyncEngine
            if (engine != null && updated.id > 0L) {
                val outcomes = engine.pushItemToTrackers(updated, targetTrackerKey = null)
                if (onSyncResult != null) {
                    withContext(Dispatchers.Main) { onSyncResult(outcomes) }
                }
            }
        }
    }

    fun updatePersonalLog(
        notes: String?,
        isFavorite: Boolean,
        startedAtMs: Long?,
        finishedAtMs: Long?,
        rewatchCount: Int
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val mediaId = ensureLibraryMediaId()
            val target = (if (mediaId > 0L) repository.getMediaByIdOnce(mediaId) else null)
                ?: uiState.value.item ?: return@launch
            val cleanNote = notes?.trim()?.takeIf { it.isNotEmpty() }
            val updated = target.copy(
                personalNotes = cleanNote,
                anilistNotes = cleanNote?.take(2000),
                malComments = cleanNote?.take(1000),
                bangumiComment = cleanNote?.take(380),
                simklMemo = cleanNote?.take(140),
                isFavorite = isFavorite,
                anilistFavorite = isFavorite,
                startedAtMs = startedAtMs,
                finishedAtMs = finishedAtMs,
                rewatchCount = rewatchCount.coerceAtLeast(0),
                malRewatches = rewatchCount.coerceAtLeast(0),
                lastUpdated = now
            )
            if (updated.id > 0L) {
                repository.updateMedia(updated)
                latestRoomItemCache[updated.id] = updated
                scheduleDebouncedAutoPush(updated)
            }
            updatePreviewEntity { updated }
        }
    }

    fun updatePlatform(platform: String) {
        viewModelScope.launch {
            val item = uiState.value.item ?: return@launch
            repository.updateMedia(item.copy(platform = platform))
        }
    }

    fun updateMediaItem(item: MediaItemEntity, triggerAutoPush: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            val withTs = item.copy(lastUpdated = System.currentTimeMillis())
            if (withTs.id > 0L) {
                repository.updateMedia(withTs)
                latestRoomItemCache[withTs.id] = withTs
                if (triggerAutoPush) scheduleDebouncedAutoPush(withTs)
            }
            updatePreviewEntity { withTs }
        }
    }

    fun dismissPendingTrackerCover() {
        _pendingTrackerCoverUrl.value = null
    }

    fun acceptPendingTrackerCover() {
        val url = _pendingTrackerCoverUrl.value?.takeIf { it.isNotBlank() } ?: return
        _pendingTrackerCoverUrl.value = null
        viewModelScope.launch(Dispatchers.IO) {
            val cur = uiState.value.item ?: _previewItem.value ?: return@launch
            val live = if (cur.id > 0L) (repository.getMediaByIdOnce(cur.id) ?: cur) else cur
            val updated = live.copy(
                coverUrl = live.coverUrl.ifBlank { url },
                customCoverPath = if (live.coverUrl.isNotBlank()) url else null,
                lastUpdated = System.currentTimeMillis()
            )
            if (updated.id > 0L) {
                repository.updateMedia(updated)
                latestRoomItemCache[updated.id] = updated
            }
            updatePreviewEntity { updated }
        }
    }

    /**
     * Called when the user binds or edits tracker IDs in MultiTrackerSheet.
     * Keeps the local book title untouched, automatically triggers multi-tracker metadata
     * enrichment (Hardcover, OpenLibrary, AniList, etc.), and offers a small clean cover prompt
     * if an online cover differs from the current cover.
     */
    fun onManualTrackerBound(updated: MediaItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val prev = if (updated.id > 0L) (repository.getMediaByIdOnce(updated.id) ?: uiState.value.item) else uiState.value.item
            val trackerNewlyBound = if (prev == null) false else when {
                updated.hardcoverId != null && updated.hardcoverId != prev.hardcoverId -> true
                updated.anilistId != null && updated.anilistId != prev.anilistId -> true
                updated.malId != null && updated.malId != prev.malId -> true
                updated.openLibraryId != null && updated.openLibraryId != prev.openLibraryId -> true
                updated.bangumiId != null && updated.bangumiId != prev.bangumiId -> true
                updated.tmdbId != null && updated.tmdbId != prev.tmdbId -> true
                updated.imdbId != null && updated.imdbId != prev.imdbId -> true
                updated.vndbId != null && updated.vndbId != prev.vndbId -> true
                updated.igdbId != null && updated.igdbId != prev.igdbId -> true
                updated.steamAppId != null && updated.steamAppId != prev.steamAppId -> true
                updated.comicVineId != null && updated.comicVineId != prev.comicVineId -> true
                else -> false
            }

            val saved = updated.copy(
                title = prev?.title?.takeIf { it.isNotBlank() } ?: updated.title,
                isCustomEntry = if (trackerNewlyBound) false else updated.isCustomEntry,
                lastUpdated = System.currentTimeMillis()
            )
            if (saved.id > 0L) {
                repository.updateMedia(saved)
                latestRoomItemCache[saved.id] = saved
                scheduleDebouncedAutoPush(saved)
            }
            updatePreviewEntity { saved }

            if (trackerNewlyBound) {
                promptCoverOnNextBookEnrich = true
                DetailAuxMemoryCache.cache.remove("id_${saved.id}")
                loadedAuxKeys.removeAll { it.startsWith("${saved.id}_") }
                enrichedKeys.remove("id_${saved.id}")
                loadRecommendationsAndReviews(saved, force = true)
                maybeEnrich(saved, force = true)
            }
        }
    }

    fun pushToTracker(
        itemOverride: MediaItemEntity? = null,
        targetTrackerKey: String? = null,
        selectedTrackerKeys: Set<String>? = null,
        onResult: (List<TrackerSyncOutcome>) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val base = itemOverride ?: uiState.value.item ?: return@launch
            val saved = if (base.id > 0L) {
                repository.updateMedia(base)
                latestRoomItemCache[base.id] = base
                base
            } else {
                base
            }
            val outcomes = trackerSyncEngine?.pushItemToTrackers(saved, targetTrackerKey, selectedTrackerKeys)
                ?: listOf(TrackerSyncOutcome("NONE", false, null, "Sync engine unavailable"))
            if (saved.id > 0L) {
                repository.getMediaByIdOnce(saved.id)?.let { refreshed ->
                    latestRoomItemCache[saved.id] = refreshed
                    updatePreviewEntity { refreshed }
                }
            }
            withContext(Dispatchers.Main) { onResult(outcomes) }
        }
    }

    fun pullFromTracker(
        trackerKey: String,
        itemOverride: MediaItemEntity? = null,
        onResult: (MediaItemEntity?, TrackerSyncOutcome) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val base = itemOverride ?: uiState.value.item ?: return@launch
            val (updated, outcome) = trackerSyncEngine?.pullFromTracker(trackerKey, base)
                ?: (null to TrackerSyncOutcome(trackerKey, false, null, "Sync engine unavailable"))
            if (updated != null && updated.id > 0L) {
                latestRoomItemCache[updated.id] = updated
                updatePreviewEntity { updated }
            }
            withContext(Dispatchers.Main) { onResult(updated, outcome) }
        }
    }

    fun refreshTrackerSnapshots(
        trackerKeys: List<String>,
        itemOverride: MediaItemEntity? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val base = itemOverride ?: uiState.value.item ?: return@launch
            val engine = trackerSyncEngine ?: return@launch
            val currentMap = TrackerMetadataCodec.decodeMatchedSnapshots(base.matchedTrackerMetaJson).toMutableMap()
            var anyUpdated = false
            coroutineScope {
                trackerKeys.distinct().map { key ->
                    async {
                        val snap = engine.fetchMatchedTrackerSnapshot(key, base)
                        if (snap != null) {
                            currentMap[key.uppercase()] = snap
                            anyUpdated = true
                        }
                    }
                }.awaitAll()
            }
            if (anyUpdated) {
                val latest = if (base.id > 0L) repository.getMediaByIdOnce(base.id) ?: base else base
                val encoded = TrackerMetadataCodec.encodeMatchedSnapshots(currentMap)
                val updated = latest.copy(matchedTrackerMetaJson = encoded)
                if (updated.id > 0L) {
                    repository.updateMedia(updated)
                    latestRoomItemCache[updated.id] = updated
                }
                updatePreviewEntity { it.copy(matchedTrackerMetaJson = encoded) }
            }
        }
    }

    fun deleteFromRemoteTracker(
        trackerKey: String,
        alsoDeleteLocal: Boolean,
        unlinkItem: MediaItemEntity,
        onResult: (TrackerSyncOutcome, Boolean) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val engine = trackerSyncEngine ?: return@launch
            val base = uiState.value.item ?: unlinkItem
            val outcome = engine.deleteRemoteEntry(trackerKey, base)
            if (alsoDeleteLocal && outcome.success) {
                if (base.id > 0L) {
                    val detachedSource = unlinkItem.copy(matchedTrackerMetaJson = TrackerMetadataCodec.encodeMatchedSnapshots(
                        TrackerMetadataCodec.decodeMatchedSnapshots(unlinkItem.matchedTrackerMetaJson).toMutableMap().apply { remove(trackerKey) }
                    ))
                    val previewCopy = buildDetachedPreviewCopy(detachedSource)
                    val oldIdKey = DetailAuxMemoryCache.getCacheKey(base.id)
                    val previewKey = DetailAuxMemoryCache.getCacheKey(previewCopy)
                    if (oldIdKey != null && previewKey != null && !DetailAuxMemoryCache.cache.containsKey(previewKey)) {
                        DetailAuxMemoryCache.cache[oldIdKey]?.let { DetailAuxMemoryCache.cache[previewKey] = it }
                    }
                    if (_realSeasons.value.isNotEmpty() || _realEpisodes.value.isNotEmpty()) {
                        activeSeriesFetchKey = "${previewCopy.mediaType}_${previewCopy.anilistId ?: previewCopy.malId ?: previewCopy.tmdbId ?: "${previewCopy.platform ?: ""}_${previewCopy.title.lowercase().trim()}"}"
                    }
                    withContext(Dispatchers.Main) {
                        skipTransitionArmForId = -1L
                        lastLoadedLibraryId = -1L
                        EphemeralPreviewHolder.previewItem = previewCopy
                        _previewItem.value = previewCopy
                        _previewStack.value = listOf(previewCopy)
                        _mediaId.value = -1L
                    }
                    latestRoomItemCache.remove(base.id)
                    latestEpisodeProgressCache.remove(base.id)
                    latestVnRoutesCache.remove(base.id)
                    latestGameEntriesCache.remove(base.id)
                    repository.deleteMediaById(base.id)
                }
                withContext(Dispatchers.Main) { onResult(outcome, true) }
            } else {
                // Unlink locally cleanly even if already removed upstream
                if (unlinkItem.id > 0L) {
                    repository.updateMedia(unlinkItem)
                    latestRoomItemCache[unlinkItem.id] = unlinkItem
                }
                updatePreviewEntity { unlinkItem }
                withContext(Dispatchers.Main) { onResult(outcome, false) }
            }
        }
    }

    fun updateBannerFraming(focalX: Float, focalY: Float, zoom: Float) {
        val fx = focalX.coerceIn(-1f, 1f)
        val fy = focalY.coerceIn(-1f, 1f)
        val z = zoom.coerceIn(1f, 2.5f)
        viewModelScope.launch {
            val item = _previewItem.value ?: uiState.value.item ?: return@launch
            if (item.id > 0L) {
                repository.updateBannerFraming(item.id, fx, fy, z)
            }
            updatePreviewEntity { it.copy(bannerFocalX = fx, bannerFocalY = fy, bannerZoom = z) }
        }
    }

    fun updateCustomEntryDetails(updated: MediaItemEntity) {
        viewModelScope.launch {
            val prev = if (updated.id > 0L) repository.getMediaByIdOnce(updated.id) else _previewItem.value
            val withTs = updated.copy(lastUpdated = System.currentTimeMillis())
            if (withTs.id > 0L) {
                repository.updateMedia(withTs)
                latestRoomItemCache[withTs.id] = withTs
            }
            updatePreviewEntity { withTs }
            val progressOrTitleChanged = prev == null ||
                prev.totalProgress != withTs.totalProgress ||
                prev.currentProgress != withTs.currentProgress ||
                prev.title != withTs.title ||
                prev.platform != withTs.platform
            withContext(Dispatchers.IO) {
                refreshSiblingSeasonBridge()
                if (progressOrTitleChanged) {
                    SeriesContentMemoryCache.clearEpisodeCaches()
                    enrichmentRepository.clearNovelSeriesCacheFor(withTs)
                    activeSeriesFetchKey = null
                    loadedAuxKeys.removeAll { it.startsWith("${withTs.id}_") }
                    if (withTs.isCustomEntry) {
                        if (withTs.mediaType == MediaType.NOVEL || withTs.mediaType == MediaType.MANGA) {
                            withContext(Dispatchers.Main) {
                                populateLocalCustomSeries(withTs)
                            }
                        }
                    } else {
                        when (withTs.mediaType) {
                            MediaType.NOVEL -> launchNovelSeriesFetch(withTs)
                            MediaType.MANGA -> launchMangaSeriesFetch(withTs)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    fun forceMatchAndEnrich() {
        val current = _previewItem.value ?: uiState.value.item ?: return
        activeSeriesFetchKey = null
        maybeEnrich(current, force = true)
        loadRecommendationsAndReviews(current, force = true)
    }

    fun saveSeasonMeta(seasonNumber: Int, rating: Float?, note: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            repository.upsertSeasonMeta(mediaId, seasonNumber, rating, note)
            val current = repository.getMediaByIdOnce(mediaId) ?: uiState.value.item ?: return@launch

            // Propagate rating & note to linked sibling anime/show season entry (if merged) and auto-push its trackers
            val rootId = rootSeasonGroupId(current)
            val sibling = _siblingSeasonEntities.value[seasonNumber]
                ?: repository.findLinkedChildren(rootId).firstOrNull { it.linkedSeasonNumber == seasonNumber }
            if (sibling != null && sibling.id > 0L) {
                val liveSibling = repository.getMediaByIdOnce(sibling.id) ?: sibling
                val normalizedNote = note?.trim()?.takeIf { it.isNotBlank() }
                val updatedSibling = liveSibling.copy(
                    userRating = rating,
                    personalNotes = normalizedNote ?: liveSibling.personalNotes,
                    lastUpdated = System.currentTimeMillis()
                )
                repository.updateMedia(updatedSibling)
                latestRoomItemCache[updatedSibling.id] = updatedSibling
                scheduleDebouncedAutoPush(updatedSibling)
            }

            // Push per-season rating directly to Trakt for TV shows / anime
            if (PreferenceManager.cachedTrackerAutoPushEnabled &&
                (current.mediaType == MediaType.SHOW || current.mediaType == MediaType.ANIME)
            ) {
                trackerSyncEngine?.pushSeasonRatingToTrakt(current, seasonNumber, rating)
            }
        }
    }

    private val autoSyncTimestamps = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    @Volatile
    private var lastGlobalMoonAutoSyncMs: Long = 0L

    private val _isPullRefreshingDetails = MutableStateFlow(false)
    val isPullRefreshingDetails: StateFlow<Boolean> = _isPullRefreshingDetails.asStateFlow()

    /**
     * Explicit user pull-to-refresh on any library entry's Details page.
     * Bypasses cooldowns and freshly checks Chimanew, Moon+ Reader Pro, and connected Trackers.
     */
    fun pullToRefreshDetails(
        context: android.content.Context,
        onFinished: (String?) -> Unit = {}
    ) {
        val current = uiState.value.item?.takeIf { it.id > 0L && !uiState.value.isPreviewMode } ?: return
        if (_isPullRefreshingDetails.value) return
        autoSyncTimestamps[current.id] = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            _isPullRefreshingDetails.value = true
            val updatedSources = mutableListOf<String>()
            try {
                val prefs = preferenceManager
                    ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
                    ?: return@launch
                val live = repository.getMediaByIdOnce(current.id) ?: current

                // 1. Chimanew Live Bridge (force fresh query; skip unlinked custom entries)
                if ((live.mediaType == MediaType.MANGA || live.mediaType == MediaType.NOVEL) &&
                    (!live.isCustomEntry || live.chimanewMangaId != null)
                ) {
                    val chimanewChanged = runCatching {
                        com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncSingleItemFromInstalledChimanew(
                            context = context,
                            item = live,
                            repository = repository,
                            preferenceManager = prefs,
                            forceRefresh = true
                        )
                    }.getOrDefault(false)
                    if (chimanewChanged) updatedSources.add("Chimanew")
                    val refreshed = repository.getMediaByIdOnce(live.id) ?: live
                    val maxLoadedEp = _realEpisodes.value.maxOfOrNull { it.episodeNumber } ?: 0
                    val shouldReloadSeries = chimanewChanged ||
                        _realSeasons.value.isEmpty() ||
                        (refreshed.mediaType == MediaType.MANGA && (refreshed.totalProgress ?: 0.0) > maxLoadedEp.toDouble())
                    if (shouldReloadSeries) {
                        latestRoomItemCache[refreshed.id] = refreshed
                        enrichmentRepository.clearMangaSeriesCacheFor(refreshed)
                        enrichmentRepository.clearNovelSeriesCacheFor(refreshed)
                        SeriesContentMemoryCache.clearEpisodeCaches()
                        activeSeriesFetchKey = null
                        withContext(Dispatchers.Main) {
                            if (refreshed.mediaType == MediaType.MANGA) {
                                launchMangaSeriesFetch(refreshed)
                            } else if (refreshed.mediaType == MediaType.NOVEL) {
                                launchNovelSeriesFetch(refreshed)
                            }
                        }
                    }
                }

                // 2. Moon+ Reader Pro (force fresh check if linked)
                if (live.mediaType == MediaType.NOVEL || live.mediaType == MediaType.BOOK) {
                    val localSettings = prefs.localBooksSettings.first()
                    val moonUri = localSettings.moonSyncFolderUri?.takeIf { it.isNotBlank() }
                    if (moonUri != null && repository.getLocalEpubsForMediaOnce(live.id).isNotEmpty()) {
                        lastGlobalMoonAutoSyncMs = System.currentTimeMillis()
                        val res = runCatching {
                            com.omnitrack.app.data.localbooks.MoonReaderSyncParser.syncFromMoonFolder(
                                context = context,
                                folderUriString = moonUri,
                                repository = repository,
                                preferenceManager = prefs
                            )
                        }.getOrNull()
                        if (res != null && res.matchedBooks > 0) {
                            prefs.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                            updatedSources.add("Moon+ Reader")
                        }
                    }
                }

                // 3. Connected Trackers
                if (live.mediaType == MediaType.MOVIE ||
                    live.mediaType == MediaType.SHOW ||
                    live.mediaType == MediaType.ANIME ||
                    live.mediaType == MediaType.MANGA
                ) {
                    val latestBeforeTracker = repository.getMediaByIdOnce(live.id) ?: live
                    val trackerMsg = runCatching {
                        trackerSyncEngine?.syncSingleItemFromNuvioReturn(latestBeforeTracker)
                    }.getOrNull()
                    if (!trackerMsg.isNullOrBlank()) {
                        updatedSources.add("Trackers")
                        if (latestBeforeTracker.mediaType == MediaType.MANGA) {
                            val afterTracker = repository.getMediaByIdOnce(live.id) ?: latestBeforeTracker
                            latestRoomItemCache[afterTracker.id] = afterTracker
                            enrichmentRepository.clearMangaSeriesCacheFor(afterTracker)
                            SeriesContentMemoryCache.clearEpisodeCaches()
                            activeSeriesFetchKey = null
                            withContext(Dispatchers.Main) {
                                launchMangaSeriesFetch(afterTracker)
                            }
                        }
                    }
                }
            } finally {
                _isPullRefreshingDetails.value = false
            }
            val msg = if (updatedSources.isNotEmpty()) {
                "Updated from ${updatedSources.distinct().joinToString(" & ")}"
            } else {
                "Up to date"
            }
            withContext(Dispatchers.Main) {
                onFinished(msg)
            }
        }
    }

    /**
     * Quietly checks for fresh updates when opening a library entry's Details page:
     * - Manga/Novel: pulls latest read chapter & total chapters from Chimanew's live bridge and reloads chapters if newly populated
     * - Novel/Book with local EPUBs: checks Moon+ Reader Pro progress (2-minute global cooldown)
     * - Movie/Show/Anime/Manga: checks connected trackers (Trakt/MDBList/AniList/MAL/SIMKL)
     * Throttled to once per 60 seconds per item to stay lightweight and quota-friendly.
     */
    fun autoSyncOnDetailsOpen(context: android.content.Context) {
        val current = uiState.value.item?.takeIf { it.id > 0L && !uiState.value.isPreviewMode } ?: return
        val now = System.currentTimeMillis()
        val last = autoSyncTimestamps[current.id] ?: 0L
        if (now - last < 60_000L) return
        autoSyncTimestamps[current.id] = now

        viewModelScope.launch(Dispatchers.IO) {
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
                ?: return@launch
            val live = repository.getMediaByIdOnce(current.id) ?: current

            // 1. Chimanew Live Bridge check for Manga & Novels (skip unlinked custom entries)
            if ((live.mediaType == MediaType.MANGA || live.mediaType == MediaType.NOVEL) &&
                (!live.isCustomEntry || live.chimanewMangaId != null)
            ) {
                val chimanewChanged = runCatching {
                    com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncSingleItemFromInstalledChimanew(
                        context = context,
                        item = live,
                        repository = repository,
                        preferenceManager = prefs,
                        forceRefresh = false
                    )
                }.getOrDefault(false)
                val refreshed = repository.getMediaByIdOnce(live.id) ?: live
                val maxLoadedEp = _realEpisodes.value.maxOfOrNull { it.episodeNumber } ?: 0
                val prevTotal = live.totalProgress ?: 0.0
                val newTotal = refreshed.totalProgress ?: 0.0
                val fetchRunning = seriesFetchJob?.isActive == true
                val needsChapterReload = (newTotal > prevTotal) ||
                    (!fetchRunning && (chimanewChanged ||
                        (refreshed.mediaType == MediaType.MANGA && newTotal > maxLoadedEp.toDouble())))
                if (needsChapterReload) {
                    latestRoomItemCache[refreshed.id] = refreshed
                    enrichmentRepository.clearMangaSeriesCacheFor(refreshed)
                    enrichmentRepository.clearNovelSeriesCacheFor(refreshed)
                    SeriesContentMemoryCache.clearEpisodeCaches()
                    activeSeriesFetchKey = null
                    withContext(Dispatchers.Main) {
                        if (refreshed.mediaType == MediaType.MANGA) {
                            launchMangaSeriesFetch(refreshed)
                        } else if (refreshed.mediaType == MediaType.NOVEL) {
                            launchNovelSeriesFetch(refreshed)
                        }
                    }
                }
            }

            // 2. Moon+ Reader Pro check for Novels/Books with local EPUBs (2-minute global cooldown)
            if (live.mediaType == MediaType.NOVEL || live.mediaType == MediaType.BOOK) {
                val localSettings = prefs.localBooksSettings.first()
                val moonUri = localSettings.moonSyncFolderUri?.takeIf { it.isNotBlank() }
                if (moonUri != null &&
                    now - lastGlobalMoonAutoSyncMs >= 120_000L &&
                    repository.getLocalEpubsForMediaOnce(live.id).isNotEmpty()
                ) {
                    lastGlobalMoonAutoSyncMs = now
                    val res = runCatching {
                        com.omnitrack.app.data.localbooks.MoonReaderSyncParser.syncFromMoonFolder(
                            context = context,
                            folderUriString = moonUri,
                            repository = repository,
                            preferenceManager = prefs
                        )
                    }.getOrNull()
                    if (res != null && res.matchedBooks > 0) {
                        prefs.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                    }
                }
            }

            // 3. Tracker check for Movies/Shows/Anime/Manga
            if (PreferenceManager.cachedTrackerAutoPullEnabled && (live.mediaType == MediaType.MOVIE ||
                live.mediaType == MediaType.SHOW ||
                live.mediaType == MediaType.ANIME ||
                live.mediaType == MediaType.MANGA)
            ) {
                val latestBeforeTracker = repository.getMediaByIdOnce(live.id) ?: live
                val trackerMsg = runCatching {
                    trackerSyncEngine?.syncSingleItemFromNuvioReturn(latestBeforeTracker)
                }.getOrNull()
                if (!trackerMsg.isNullOrBlank() && latestBeforeTracker.mediaType == MediaType.MANGA) {
                    val afterTracker = repository.getMediaByIdOnce(live.id) ?: latestBeforeTracker
                    if ((afterTracker.totalProgress ?: 0.0) > 0.0 && _realSeasons.value.isEmpty()) {
                        latestRoomItemCache[afterTracker.id] = afterTracker
                        activeSeriesFetchKey = null
                        withContext(Dispatchers.Main) {
                            launchMangaSeriesFetch(afterTracker)
                        }
                    }
                }
            }
        }
    }

    fun syncReturnFromExternalPlayer(onSynced: (String) -> Unit = {}) {
        if (!PreferenceManager.cachedTrackerAutoPullEnabled) return
        viewModelScope.launch(Dispatchers.IO) {
            val current = uiState.value.item?.takeIf { it.id > 0L } ?: return@launch
            val live = repository.getMediaByIdOnce(current.id) ?: current
            var msg = trackerSyncEngine?.syncSingleItemFromNuvioReturn(live)
            if (msg.isNullOrBlank()) {
                // Retry once after a short delay in case Nuvio's scrobble request was still in flight.
                kotlinx.coroutines.delay(3_500L)
                val retryLive = repository.getMediaByIdOnce(current.id) ?: live
                msg = trackerSyncEngine?.syncSingleItemFromNuvioReturn(retryLive)
            }
            if (!msg.isNullOrBlank()) {
                withContext(Dispatchers.Main) {
                    onSynced(msg)
                }
            }
        }
    }

    fun syncReturnFromExternalReader(context: android.content.Context, onSynced: (String) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
                ?: return@launch
            val localSettings = prefs.localBooksSettings.first()
            val moonUri = localSettings.moonSyncFolderUri?.takeIf { it.isNotBlank() } ?: return@launch
            if (!localSettings.autoSyncOnReturn) return@launch
            val res = runCatching {
                com.omnitrack.app.data.localbooks.MoonReaderSyncParser.syncFromMoonFolder(
                    context = context,
                    folderUriString = moonUri,
                    repository = repository,
                    preferenceManager = prefs
                )
            }.getOrNull() ?: return@launch
            if (res.matchedBooks > 0) {
                prefs.updateLocalBooksSettings { it.copy(moonLastSyncedMs = System.currentTimeMillis()) }
                withContext(Dispatchers.Main) {
                    onSynced("Synced reading progress from Moon+ Reader Pro")
                }
            }
        }
    }

    fun syncReturnFromChimanew(context: android.content.Context, onSynced: (String) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = uiState.value.item?.takeIf { it.id > 0L } ?: return@launch
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
                ?: return@launch
            val live = repository.getMediaByIdOnce(current.id) ?: current
            var changed = runCatching {
                com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncSingleItemFromInstalledChimanew(
                    context = context,
                    item = live,
                    repository = repository,
                    preferenceManager = prefs,
                    forceRefresh = true
                )
            }.getOrDefault(false)
            if (!changed) {
                kotlinx.coroutines.delay(1_500L)
                val retryLive = repository.getMediaByIdOnce(current.id) ?: live
                changed = runCatching {
                    com.omnitrack.app.data.chimanew.ChimanewBridgeManager.syncSingleItemFromInstalledChimanew(
                        context = context,
                        item = retryLive,
                        repository = repository,
                        preferenceManager = prefs,
                        forceRefresh = true
                    )
                }.getOrDefault(false)
            }
            val refreshed = repository.getMediaByIdOnce(current.id) ?: live
            val maxLoadedEp = _realEpisodes.value.maxOfOrNull { it.episodeNumber } ?: 0
            if (changed || _realEpisodes.value.isEmpty() || (refreshed.totalProgress ?: 0.0) > maxLoadedEp.toDouble()) {
                latestRoomItemCache[refreshed.id] = refreshed
                enrichmentRepository.clearMangaSeriesCacheFor(refreshed)
                enrichmentRepository.clearNovelSeriesCacheFor(refreshed)
                SeriesContentMemoryCache.clearEpisodeCaches()
                activeSeriesFetchKey = null
                withContext(Dispatchers.Main) {
                    if (refreshed.mediaType == MediaType.MANGA) {
                        launchMangaSeriesFetch(refreshed)
                    } else if (refreshed.mediaType == MediaType.NOVEL) {
                        launchNovelSeriesFetch(refreshed)
                    }
                }
            }
            if (changed) {
                withContext(Dispatchers.Main) {
                    onSynced("Synced progress from Chimanew")
                }
            }
        }
    }

    suspend fun searchOnlineMetadataForLocalEpub(
        query: String,
        scope: String = "ALL",
        onPartialResults: ((List<com.omnitrack.app.data.search.SearchResultItem>) -> Unit)? = null
    ): List<com.omnitrack.app.data.search.SearchResultItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val searchRepo = com.omnitrack.app.data.search.OmniSearchRepository()
        val mergeLock = Any()
        var latestNovels = emptyList<com.omnitrack.app.data.search.SearchResultItem>()
        var latestBooks = emptyList<com.omnitrack.app.data.search.SearchResultItem>()
        fun merged(): List<com.omnitrack.app.data.search.SearchResultItem> = synchronized(mergeLock) {
            (latestNovels + latestBooks)
                .distinctBy { "${it.mediaType.name}_${it.title.trim().lowercase()}_${it.sourceProvider}" }
        }
        val completed = withTimeoutOrNull(6_000L) {
            when (scope.uppercase()) {
                "BOOK" -> runCatching {
                    searchRepo.searchAll(
                        query = trimmed,
                        filter = MediaType.BOOK,
                        onPartialResults = { partial ->
                            synchronized(mergeLock) { latestBooks = partial }
                            onPartialResults?.invoke(merged())
                        }
                    )
                }.getOrDefault(emptyList())
                "LN", "WN" -> runCatching {
                    searchRepo.searchAll(
                        query = trimmed,
                        filter = MediaType.NOVEL,
                        onPartialResults = { partial ->
                            synchronized(mergeLock) { latestNovels = partial }
                            onPartialResults?.invoke(merged())
                        }
                    )
                }.getOrDefault(emptyList())
                else -> coroutineScope {
                    val novelsDef = async {
                        runCatching {
                            searchRepo.searchAll(
                                query = trimmed,
                                filter = MediaType.NOVEL,
                                onPartialResults = { partial ->
                                    synchronized(mergeLock) { latestNovels = partial }
                                    onPartialResults?.invoke(merged())
                                }
                            )
                        }.getOrDefault(emptyList())
                    }
                    val booksDef = async {
                        runCatching {
                            searchRepo.searchAll(
                                query = trimmed,
                                filter = MediaType.BOOK,
                                onPartialResults = { partial ->
                                    synchronized(mergeLock) { latestBooks = partial }
                                    onPartialResults?.invoke(merged())
                                }
                            )
                        }.getOrDefault(emptyList())
                    }
                    val n = novelsDef.await()
                    val b = booksDef.await()
                    synchronized(mergeLock) {
                        latestNovels = n
                        latestBooks = b
                    }
                    merged()
                }
            }
        }
        completed ?: merged()
    }

    fun applyOnlineMetadataToLocalEntry(
        result: com.omnitrack.app.data.search.SearchResultItem,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = uiState.value.item?.takeIf { it.id > 0L } ?: return@launch
            val live = repository.getMediaByIdOnce(current.id) ?: current
            val prefs = preferenceManager
                ?: runCatching { com.omnitrack.app.OmniTrackApplication.instance.preferenceManager }.getOrNull()
            val useArtPriority = prefs?.localBooksSettings?.firstOrNull()?.useArtworkPriorityForLocalBooks ?: true
            val resolvedCover = if (useArtPriority && result.coverUrl.isNotBlank()) {
                result.coverUrl
            } else {
                live.coverUrl.ifBlank { result.coverUrl }
            }
            val nextMediaType = if (result.mediaType == MediaType.BOOK || result.mediaType == MediaType.NOVEL) {
                result.mediaType
            } else {
                live.mediaType
            }
            val updated = live.copy(
                title = result.title.ifBlank { live.title },
                nativeTitle = result.nativeTitle,
                mediaType = nextMediaType,
                synopsis = result.synopsis?.takeIf { it.isNotBlank() },
                coverUrl = resolvedCover,
                bannerUrl = result.bannerUrl,
                customCoverPath = null,
                customBannerPath = null,
                clearartUrl = null,
                releaseYear = result.releaseYear,
                communityScore = result.communityScore,
                totalProgress = result.totalProgress,
                bookAuthor = result.bookAuthor,
                isbn = result.isbn,
                platform = result.platform,
                originCountry = result.originCountry,
                anilistId = result.anilistId,
                malId = result.malId,
                bangumiId = result.bangumiId,
                hardcoverId = result.hardcoverId,
                openLibraryId = result.openLibraryId,
                mangaUpdatesId = result.mangaUpdatesId,
                tmdbId = result.tmdbId,
                imdbId = result.imdbId,
                searchAliases = result.searchAliases,
                isCustomEntry = false,
                lastUpdated = System.currentTimeMillis()
            )
            // Evict all stale caches & reset aux flows so the Details page refreshes cleanly
            DetailAuxMemoryCache.cache.remove("id_${updated.id}")
            DetailAuxMemoryCache.getCacheKey(live)?.let { DetailAuxMemoryCache.cache.remove(it) }
            live.anilistId?.let { DetailAuxMemoryCache.cache.remove("anilist_${live.mediaType}_$it") }
            live.malId?.let { DetailAuxMemoryCache.cache.remove("mal_${live.mediaType}_$it") }
            SeriesContentMemoryCache.clearEpisodeCaches()
            enrichmentRepository.clearNovelSeriesCacheFor(live)
            enrichmentRepository.clearNovelSeriesCacheFor(updated)
            loadedAuxKeys.removeAll { it.startsWith("${updated.id}_") }
            enrichedKeys.remove("id_${updated.id}")
            activeSeriesFetchKey = null

            _englishTitle.value = null
            _romajiTitle.value = null
            _bookDetailMeta.value = BookDetailMeta()
            _novelDetailMeta.value = NovelDetailMeta()
            _tags.value = emptyList()
            _companies.value = emptyList()
            _reviews.value = emptyList()
            _recommendations.value = emptyList()
            _animeCharacters.value = emptyList()
            _animeStaff.value = emptyList()
            _animeRelations.value = emptyList()
            _externalLinks.value = emptyList()
            _heroClearLogoUrl.value = null
            _realSeasons.value = emptyList()
            _episodesBySeason.value = emptyMap()
            _realEpisodes.value = emptyList()
            _discussionComments.value = emptyList()
            _activeDiscussionAniListId.value = null

            repository.updateMedia(updated)
            latestRoomItemCache[updated.id] = updated
            updatePreviewEntity { updated }
            loadRecommendationsAndReviews(updated, force = true)
            if (useArtPriority) {
                maybeEnrich(updated, force = true)
            }
            withContext(Dispatchers.Main) {
                onDone()
            }
        }
    }

    fun assignLocalEpubToVolume(epubUri: String, volumeNumber: Int?) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
            val all = repository.getLocalEpubsForMediaOnce(mediaId)
            val target = all.firstOrNull { it.uri == epubUri } ?: return@launch
            val toUpsert = mutableListOf<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
            if (volumeNumber != null && volumeNumber > 0) {
                all.filter { it.uri != epubUri && it.volumeNumber == volumeNumber }.forEach { other ->
                    toUpsert.add(other.copy(volumeNumber = null))
                }
                toUpsert.add(
                    target.copy(
                        volumeNumber = volumeNumber,
                        volumeLabel = target.volumeLabel?.takeIf { it.isNotBlank() } ?: "Vol. $volumeNumber",
                        volumeSortKey = volumeNumber.toFloat()
                    )
                )
            } else {
                toUpsert.add(target.copy(volumeNumber = null))
            }
            repository.upsertLocalEpubs(toUpsert)
        }
    }

    fun manuallyLinkSingleEpubToVolume(
        context: android.content.Context,
        uri: android.net.Uri,
        volumeNumber: Int,
        onDone: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) {
                withContext(Dispatchers.Main) { onDone(false) }
                return@launch
            }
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
            if (parsed == null) {
                withContext(Dispatchers.Main) { onDone(false) }
                return@launch
            }
            val existing = repository.getLocalEpubsForMediaOnce(mediaId)
            val toUpsert = mutableListOf<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>()
            existing.filter { it.uri != parsed.uri && it.volumeNumber == volumeNumber }.forEach { other ->
                toUpsert.add(other.copy(volumeNumber = null))
            }
            toUpsert.add(
                parsed.copy(
                    volumeNumber = volumeNumber,
                    volumeLabel = "Vol. $volumeNumber",
                    volumeSortKey = volumeNumber.toFloat()
                )
            )
            repository.upsertLocalEpubs(toUpsert)
            val live = repository.getMediaByIdOnce(mediaId)
            if (live != null && live.localEpubUri.isNullOrBlank()) {
                val updated = live.copy(
                    localEpubUri = parsed.uri,
                    coverUrl = live.coverUrl.ifBlank { parsed.coverPath.orEmpty() },
                    lastUpdated = System.currentTimeMillis()
                )
                repository.updateMedia(updated)
                latestRoomItemCache[updated.id] = updated
            }
            withContext(Dispatchers.Main) { onDone(true) }
        }
    }

    fun manuallyLinkLocalEpubs(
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

    fun updateLocalEpubVolumeLabel(uri: String, newLabel: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val clean = newLabel?.trim()?.takeIf { it.isNotBlank() }
            val token = clean?.let { com.omnitrack.app.data.localbooks.LocalEpubScanner.extractVolumeToken(it) }
            repository.updateLocalEpubVolumeLabel(uri, clean, token?.sortKey)
        }
    }

    fun rememberLastOpenedLocalEpub(uri: String) {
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

    fun reorderLocalEpubs(orderedUris: List<String>) {
        if (orderedUris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateLocalEpubSortOrders(orderedUris)
        }
    }

    suspend fun getLocalEpubMoveTargets(): List<Pair<Long, String>> = withContext(Dispatchers.IO) {
        val currentId = uiState.value.item?.id ?: -1L
        repository.getAllMediaOnce()
            .filter { it.id != currentId && (it.mediaType == MediaType.NOVEL || it.mediaType == MediaType.BOOK || it.mediaType == MediaType.FANFICTION) }
            .sortedBy { it.title.lowercase() }
            .map { it.id to it.title }
    }

    fun moveLocalEpubToMedia(uri: String, targetMediaId: Long, onDone: (String) -> Unit = {}) {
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

    private suspend fun syncLocalEpubsForVolumeReadChange(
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

    fun toggleLocalEpubReadState(volumeIndex: Int, epub: com.omnitrack.app.data.db.entity.LocalEpubFileEntity, markRead: Boolean) {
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

    fun unlinkOnlineMetadataFromLocalEpub(onDone: () -> Unit = {}) {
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

    fun unlinkLocalEpub(uri: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
            repository.deleteLocalEpubByUri(uri)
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

    fun rememberChimanewMangaId(chimanewMangaId: Long) {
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

    fun unbindAllTrackers(onComplete: (() -> Unit)? = null) {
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

    fun clearEntryCache(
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

    fun clearRememberedChimanewMangaId() {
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

    fun linkCrossMediumEdition(targetItem: MediaItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val currentId = uiState.value.item?.id?.takeIf { it > 0L } ?: return@launch
            repository.linkCrossMediumEditions(currentId, targetItem.id)
        }
    }

    fun unlinkCrossMediumEdition(targetItem: MediaItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            if (targetItem.id > 0L) {
                repository.unlinkCrossMediumEdition(targetItem.id)
            }
        }
    }

    fun rootSeasonGroupId(item: MediaItemEntity): Long =
        item.linkedParentMediaId?.takeIf { it > 0L } ?: item.id

    private suspend fun nextAvailableSeasonSlotLocked(rootId: Long): Int {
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

    private fun hydrateLinkedSeasonAsync(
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

    private suspend fun fetchRealEpisodesForLinkedEntity(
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

    suspend fun searchOnlineForSeasonMerge(query: String): List<com.omnitrack.app.data.search.SearchResultItem> =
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

    fun mergeLibraryEntryAsSeason(target: MediaItemEntity, preferredSeasonNumber: Int? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            seasonMergeMutex.withLock {
                mergeLibraryEntryAsSeasonBody(target, preferredSeasonNumber)
            }
        }
    }

    private suspend fun mergeLibraryEntryAsSeasonBody(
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

    fun mergeOnlineSearchResultAsSeason(result: com.omnitrack.app.data.search.SearchResultItem) {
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

    fun mergeAnimeRelationAsSeason(relation: AnimeRelationItem) {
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

    fun unlinkMergedSeason(seasonNumber: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val active = _mediaId.value.takeIf { it > 0L }?.let { repository.getMediaByIdOnce(it) }
                ?: uiState.value.item
                ?: return@launch
            val target = _siblingSeasonEntities.value[seasonNumber] ?: return@launch
            if (target.id <= 0L || target.id == active.id) return@launch
            val rootId = rootSeasonGroupId(active)

            repository.updateLinkedParent(target.id, null, null)
            latestRoomItemCache[target.id] = target.copy(linkedParentMediaId = null, linkedSeasonNumber = null)

            if (preferenceManager != null && rootId > 0L) {
                preferenceManager.updateCustomSeriesSeasonConfig(rootId) { cfg ->
                    cfg.copy(
                        seasonOrder = cfg.seasonOrder.filterNot { it == seasonNumber },
                        customNames = cfg.customNames - seasonNumber,
                        hiddenSeasons = cfg.hiddenSeasons - seasonNumber,
                        customPosters = cfg.customPosters - seasonNumber
                    )
                }
            }

            hydratedLinkedSeasonKeys.remove("${active.id}_${seasonNumber}_${target.id}")
            _episodesBySeason.update { it - seasonNumber }
            val wasNativeTmdbSeason = active.tmdbId != null && active.mediaType in setOf(MediaType.SHOW, MediaType.ANIME)
            if (target.linkedParentMediaId == rootId || !wasNativeTmdbSeason) {
                _realSeasons.update { list -> list.filterNot { it.seasonNumber == seasonNumber } }
            }
            refreshSiblingSeasonBridge()
            if (_selectedSeasonNumber.value == seasonNumber) {
                val fallbackSeason = _realSeasons.value.firstOrNull { it.seasonNumber > 0 }?.seasonNumber ?: 1
                withContext(Dispatchers.Main) {
                    selectSeason(fallbackSeason)
                }
            }
        }
    }

    fun switchToCrossMediumEdition(targetItem: MediaItemEntity): Boolean {
        if (targetItem.id <= 0L) return false
        return navigateToSibling(targetItem.id, targetItem)
    }

    fun loadWatchProvidersAndAwards(item: MediaItemEntity, regionPref: String) {
        if (item.isCustomEntry) {
            _watchProviders.value = null
            _awards.value = emptyList()
            _isLoadingWatchProviders.value = false
            return
        }
        val isWatchEligible = item.mediaType == MediaType.MOVIE ||
            item.mediaType == MediaType.SHOW ||
            item.mediaType == MediaType.ANIME
        val isAwardEligible = isWatchEligible || item.mediaType == MediaType.BOOK || item.mediaType == MediaType.GAME
        if (!isWatchEligible && !isAwardEligible) {
            _watchProviders.value = null
            _awards.value = emptyList()
            return
        }
        val effectiveRegion = if (regionPref.equals("AUTO", ignoreCase = true) || regionPref.isBlank()) {
            PreferenceManager.resolveEffectiveWatchRegion()
        } else {
            regionPref.trim().uppercase()
        }
        val isAuto = regionPref.equals("AUTO", ignoreCase = true) || regionPref.isBlank()
        val reqKey = "${item.id}_${item.mediaType.name}_${item.tmdbId}_${item.imdbId}_${item.title}_$effectiveRegion"
        if (lastWatchAwardsKey == reqKey && (_watchProviders.value != null || _awards.value.isNotEmpty())) {
            return
        }
        lastWatchAwardsKey = reqKey
        watchAwardsJob?.cancel()
        watchAwardsJob = viewModelScope.launch(Dispatchers.IO) {
            val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?: PreferenceManager.cachedTmdbApiKey.trim()
            val omdbKey = preferenceManager?.omdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?.also { PreferenceManager.cachedOmdbApiKey = it }
                ?: PreferenceManager.cachedOmdbApiKey.trim().ifBlank { null }

            val tmdbId = item.tmdbId?.takeIf { it > 0L }
            if (isWatchEligible && tmdbId != null) {
                _isLoadingWatchProviders.value = true
            } else {
                _watchProviders.value = null
                _isLoadingWatchProviders.value = false
            }

            try {
                coroutineScope {
                    val providersDeferred = if (isWatchEligible && tmdbId != null) {
                        async {
                            WatchProvidersAndAwardsClient.fetchWatchProviders(
                                tmdbId = tmdbId,
                                isMovie = item.mediaType == MediaType.MOVIE,
                                tmdbApiKey = tmdbKey,
                                regionCode = effectiveRegion,
                                isAutoDetected = isAuto
                            )
                        }
                    } else null

                    val awardsDeferred = if (isAwardEligible) {
                        async {
                            WatchProvidersAndAwardsClient.fetchAwardsForItem(
                                item = item,
                                tmdbApiKey = tmdbKey,
                                omdbApiKey = omdbKey
                            )
                        }
                    } else null

                    providersDeferred?.let {
                        val bundle = it.await()
                        if (isActive) _watchProviders.value = bundle
                    }
                    awardsDeferred?.let {
                        val list = it.await()
                        if (isActive) _awards.value = list
                    }
                }
            } finally {
                _isLoadingWatchProviders.value = false
            }
        }
    }

    fun openAwardWinners(honor: AwardHonorItem, preferredType: MediaType) {
        awardWinnersJob?.cancel()
        _awardWinnersSheetState.value = AwardWinnersSheetState(
            awardTitle = honor.awardName,
            awardQid = honor.awardQid,
            winners = emptyList(),
            isLoading = true
        )
        awardWinnersJob = viewModelScope.launch(Dispatchers.IO) {
            val tmdbKey = preferenceManager?.tmdbApiKey?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?: PreferenceManager.cachedTmdbApiKey.trim()
            val winners = WatchProvidersAndAwardsClient.fetchAwardWinners(
                awardQid = honor.awardQid,
                awardName = honor.awardName,
                preferredMediaType = preferredType,
                tmdbApiKey = tmdbKey
            )
            _awardWinnersSheetState.value = AwardWinnersSheetState(
                awardTitle = honor.awardName,
                awardQid = honor.awardQid,
                winners = winners,
                isLoading = false
            )
        }
    }

    fun closeAwardWinners() {
        awardWinnersJob?.cancel()
        _awardWinnersSheetState.value = null
    }

    fun addAwardWinnerToLibrary(winner: AwardWinnerEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = repository.findExistingMedia(
                tmdbId = winner.tmdbId,
                title = winner.title,
                mediaType = winner.mediaType
            )
            if (existing == null) {
                repository.insertMedia(
                    MediaItemEntity(
                        title = winner.title,
                        coverUrl = winner.posterUrl.orEmpty(),
                        mediaType = winner.mediaType,
                        tmdbId = winner.tmdbId,
                        imdbId = winner.imdbId,
                        releaseYear = winner.year?.toString(),
                        status = TrackingStatus.PLAN_TO_TRACK
                    )
                )
            }
        }
    }

    private fun buildDetachedPreviewCopy(item: MediaItemEntity): MediaItemEntity = item.copy(
        id = 0L,
        status = TrackingStatus.PLAN_TO_TRACK,
        currentProgress = 0.0,
        userRating = null,
        personalNotes = null,
        isFavorite = false,
        startedAtMs = null,
        finishedAtMs = null,
        volumesProgress = 0,
        rewatchCount = 0,
        playtimeHours = 0.0,
        linkedParentMediaId = null,
        linkedSeasonNumber = null
    )

    fun removeFromLibraryKeepingPreview() {
        viewModelScope.launch {
            val item = uiState.value.item ?: return@launch
            if (item.id <= 0L) return@launch
            val previewCopy = buildDetachedPreviewCopy(item)
            val oldIdKey = DetailAuxMemoryCache.getCacheKey(item.id)
            val previewKey = DetailAuxMemoryCache.getCacheKey(previewCopy)
            if (oldIdKey != null && previewKey != null && !DetailAuxMemoryCache.cache.containsKey(previewKey)) {
                DetailAuxMemoryCache.cache[oldIdKey]?.let { DetailAuxMemoryCache.cache[previewKey] = it }
            }
            if (_realSeasons.value.isNotEmpty() || _realEpisodes.value.isNotEmpty()) {
                activeSeriesFetchKey = "${previewCopy.mediaType}_${previewCopy.anilistId ?: previewCopy.malId ?: previewCopy.tmdbId ?: "${previewCopy.platform ?: ""}_${previewCopy.title.lowercase().trim()}"}"
            }
            skipTransitionArmForId = -1L
            lastLoadedLibraryId = -1L
            EphemeralPreviewHolder.previewItem = previewCopy
            _previewItem.value = previewCopy
            _previewStack.value = listOf(previewCopy)
            _mediaId.value = -1L
            latestRoomItemCache.remove(item.id)
            latestEpisodeProgressCache.remove(item.id)
            latestVnRoutesCache.remove(item.id)
            latestGameEntriesCache.remove(item.id)
            repository.deleteMedia(item)
        }
    }

    fun deleteItem() {
        viewModelScope.launch {
            val item = uiState.value.item ?: return@launch
            latestRoomItemCache.remove(item.id)
            latestEpisodeProgressCache.remove(item.id)
            latestVnRoutesCache.remove(item.id)
            latestGameEntriesCache.remove(item.id)
            repository.deleteMedia(item)
        }
    }

    private suspend fun autoSeedVnRoutesIfEmpty(
        mediaId: Long,
        characters: List<AnimeCharacterItem>
    ) {
        if (mediaId <= 0L) return
        if (!vnAutoSeededMediaIds.add(mediaId)) return
        val existing = repository.getVnRoutesOnce(mediaId)
        if (existing.isNotEmpty()) return

        val seeded = mutableListOf<VnRouteEntity>()
        var order = 0
        seeded.add(
            VnRouteEntity(
                mediaId = mediaId,
                routeName = "Common Route",
                routeType = "COMMON",
                sortOrder = order++
            )
        )
        characters.filter { it.characterRole == "MAIN" }.take(6).forEach { heroine ->
            seeded.add(
                VnRouteEntity(
                    mediaId = mediaId,
                    routeName = "${heroine.characterName} Route",
                    routeType = "HEROINE",
                    characterId = heroine.vndbCharacterId,
                    characterImageUrl = heroine.characterImageUrl,
                    isSpoiler = heroine.spoilerLevel > 0,
                    sortOrder = order++
                )
            )
        }
        seeded.add(
            VnRouteEntity(
                mediaId = mediaId,
                routeName = "True Ending",
                routeType = "TRUE",
                isSpoiler = true,
                sortOrder = order
            )
        )
        repository.insertVnRoutes(seeded)
    }

    fun stepVnPlaytime(deltaHours: Double) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
            val next = kotlin.math.round(((latest.playtimeHours + deltaHours).coerceAtLeast(0.0)) * 10.0) / 10.0
            val nextStatus = if (next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK && latest.autoStatusEnabled) {
                TrackingStatus.IN_PROGRESS
            } else latest.status
            repository.updateMedia(latest.copy(playtimeHours = next, currentProgress = next, status = nextStatus))
        }
    }

    fun setVnPlaytimeExact(hours: Double) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
            val next = kotlin.math.round((hours.coerceAtLeast(0.0)) * 10.0) / 10.0
            val nextStatus = if (next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK && latest.autoStatusEnabled) {
                TrackingStatus.IN_PROGRESS
            } else latest.status
            repository.updateMedia(latest.copy(playtimeHours = next, currentProgress = next, status = nextStatus))
        }
    }

    fun toggleVnRouteCompleted(route: VnRouteEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextDone = !route.isCompleted
            val updated = route.copy(
                isCompleted = nextDone,
                completedAtMs = if (nextDone) (route.completedAtMs ?: System.currentTimeMillis()) else null
            )
            repository.updateVnRoute(updated)
        }
    }

    fun addCustomVnRoute(
        routeName: String,
        routeType: String = "CUSTOM",
        playtimeHours: Double? = null,
        isSpoiler: Boolean = false,
        photo: com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoSelection =
            com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoSelection(null)
    ) {
        val clean = routeName.trim()
        if (clean.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            val existing = repository.getVnRoutesOnce(mediaId)
            val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            repository.insertVnRoute(
                VnRouteEntity(
                    mediaId = mediaId,
                    routeName = clean,
                    routeType = routeType,
                    characterImageUrl = photo.imageUrl,
                    imageFocalX = photo.focalX,
                    imageFocalY = photo.focalY,
                    imageZoom = photo.zoom,
                    playtimeHours = playtimeHours?.takeIf { it > 0.0 },
                    isSpoiler = isSpoiler,
                    sortOrder = nextOrder
                )
            )
        }
    }

    fun syncCustomVnRoutes(
        mediaId: Long,
        drafts: List<com.omnitrack.app.ui.components.CustomVnRouteDraft>
    ) {
        if (mediaId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            val existing = repository.getVnRoutesOnce(mediaId)
            val existingById = existing.associateBy { it.id }
            val keptIds = drafts.mapNotNull { it.existingId.takeIf { id -> id > 0L } }.toSet()
            val now = System.currentTimeMillis()

            existing.forEach { route ->
                if (route.id !in keptIds) {
                    repository.deleteVnRouteById(route.id)
                }
            }

            val toInsert = mutableListOf<VnRouteEntity>()
            drafts.forEachIndexed { idx, draft ->
                val clean = draft.routeName.trim()
                if (clean.isBlank()) return@forEachIndexed
                val prev = existingById[draft.existingId]
                if (prev != null) {
                    val updated = prev.copy(
                        routeName = clean,
                        routeType = draft.routeType,
                        characterImageUrl = draft.imageUrl,
                        imageFocalX = draft.imageFocalX,
                        imageFocalY = draft.imageFocalY,
                        imageZoom = draft.imageZoom,
                        playtimeHours = draft.playtimeHours?.takeIf { it > 0.0 },
                        isCompleted = draft.isCompleted,
                        completedAtMs = if (draft.isCompleted) (prev.completedAtMs ?: now) else null,
                        isSpoiler = draft.isSpoiler,
                        sortOrder = idx
                    )
                    if (updated != prev) {
                        repository.updateVnRoute(updated)
                    }
                } else {
                    toInsert.add(
                        VnRouteEntity(
                            mediaId = mediaId,
                            routeName = clean,
                            routeType = draft.routeType,
                            characterImageUrl = draft.imageUrl,
                            imageFocalX = draft.imageFocalX,
                            imageFocalY = draft.imageFocalY,
                            imageZoom = draft.imageZoom,
                            playtimeHours = draft.playtimeHours?.takeIf { it > 0.0 },
                            isCompleted = draft.isCompleted,
                            completedAtMs = if (draft.isCompleted) now else null,
                            isSpoiler = draft.isSpoiler,
                            userRating = draft.userRating,
                            userNote = draft.userNote,
                            isBookmarked = draft.isBookmarked,
                            sortOrder = idx
                        )
                    )
                }
            }
            if (toInsert.isNotEmpty()) {
                repository.insertVnRoutes(toInsert)
            }
        }
    }

    fun saveVnRouteDetails(route: VnRouteEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val sanitized = route.copy(
                routeName = route.routeName.trim().ifBlank { "Untitled Route" },
                userNote = route.userNote?.trim()?.takeIf { it.isNotBlank() }
            )
            repository.updateVnRoute(sanitized)
        }
    }

    fun deleteVnRoute(routeId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteVnRouteById(routeId)
        }
    }

    fun setCgAsHeroBanner(url: String) {
        updateBanner(url)
    }

    private suspend fun autoSeedGameEntriesIfEmpty(
        mediaId: Long,
        expansionSeeds: List<Pair<String, Long?>>
    ) {
        if (mediaId <= 0L) return
        if (!gameAutoSeededMediaIds.add(mediaId)) return
        val existing = repository.getGameEntriesOnce(mediaId)
        if (existing.isNotEmpty()) return

        val seeded = mutableListOf<GameEntryEntity>()
        var order = 0
        seeded.add(
            GameEntryEntity(
                mediaId = mediaId,
                entryName = "Base Game",
                entryType = GameEntryType.BASE_GAME.name,
                sortOrder = order++
            )
        )
        expansionSeeds.take(8).forEach { (expName, expId) ->
            seeded.add(
                GameEntryEntity(
                    mediaId = mediaId,
                    entryName = expName,
                    entryType = GameEntryType.EXPANSION.name,
                    igdbExpansionId = expId,
                    sortOrder = order++
                )
            )
        }
        repository.insertGameEntries(seeded)
    }

    fun stepGamePlaytime(deltaHours: Double) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
            val next = kotlin.math.round(((latest.playtimeHours + deltaHours).coerceAtLeast(0.0)) * 10.0) / 10.0
            val nextStatus = if (next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK && latest.autoStatusEnabled) {
                TrackingStatus.IN_PROGRESS
            } else latest.status
            repository.updateMedia(latest.copy(playtimeHours = next, currentProgress = next, status = nextStatus))
        }
    }

    fun setGamePlaytimeExact(hours: Double) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
            val next = kotlin.math.round((hours.coerceAtLeast(0.0)) * 10.0) / 10.0
            val nextStatus = if (next > 0.0 && latest.status == TrackingStatus.PLAN_TO_TRACK && latest.autoStatusEnabled) {
                TrackingStatus.IN_PROGRESS
            } else latest.status
            repository.updateMedia(latest.copy(playtimeHours = next, currentProgress = next, status = nextStatus))
        }
    }

    fun updateGameCompletionTier(tier: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            val latest = repository.getMediaById(mediaId).firstOrNull() ?: return@launch
            val cleanTier = tier?.takeIf { it.isNotBlank() && it != GameCompletionTier.NONE.name }
            val nextStatus = if (
                cleanTier != null &&
                latest.status == TrackingStatus.PLAN_TO_TRACK &&
                latest.autoStatusEnabled
            ) {
                if (cleanTier == GameCompletionTier.COMPLETIONIST.name || cleanTier == GameCompletionTier.PLATINUM.name) {
                    TrackingStatus.COMPLETED
                } else {
                    TrackingStatus.IN_PROGRESS
                }
            } else latest.status
            repository.updateMedia(latest.copy(gameCompletionTier = cleanTier, status = nextStatus))
        }
    }

    fun toggleGameEntryCompleted(entry: GameEntryEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextDone = !entry.isCompleted
            val nextTier = if (nextDone && entry.completionTier == GameCompletionTier.NONE.name) {
                GameCompletionTier.MAIN.name
            } else {
                entry.completionTier
            }
            val updated = entry.copy(
                isCompleted = nextDone,
                completionTier = nextTier,
                completedAtMs = if (nextDone) (entry.completedAtMs ?: System.currentTimeMillis()) else null
            )
            repository.updateGameEntry(updated)
        }
    }

    fun addCustomGameEntry(entryName: String, entryType: String = GameEntryType.PLAYTHROUGH.name) {
        val clean = entryName.trim()
        if (clean.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            val existing = repository.getGameEntriesOnce(mediaId)
            val nextOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
            repository.insertGameEntry(
                GameEntryEntity(
                    mediaId = mediaId,
                    entryName = clean,
                    entryType = entryType,
                    sortOrder = nextOrder
                )
            )
        }
    }

    fun saveGameEntryDetails(entry: GameEntryEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val sanitized = entry.copy(
                entryName = entry.entryName.trim().ifBlank { "Untitled Entry" },
                difficulty = entry.difficulty?.trim()?.takeIf { it.isNotBlank() },
                platform = entry.platform?.trim()?.takeIf { it.isNotBlank() },
                userNote = entry.userNote?.trim()?.takeIf { it.isNotBlank() }
            )
            repository.updateGameEntry(sanitized)
        }
    }

    fun deleteGameEntry(entryId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteGameEntryById(entryId)
        }
    }

    fun updateManualAchievements(unlocked: Int, total: Int) {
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

    fun syncSteamForCurrentGame(onResult: (String) -> Unit) {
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
    private suspend fun autoSeedBookEntriesIfEmpty(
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

    fun setBookIllustrationAsHeroBanner(url: String) {
        updateBanner(url)
    }

    fun stepBookProgress(delta: Int) {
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

    fun setBookProgressExact(value: Double, totalOverride: Double? = null) {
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

    fun switchBookTrackingMode(mode: BookTrackingMode) {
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

    fun updateBookFormat(format: BookFormat) {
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

    fun updateBookAudioMinutes(currentMinutes: Int, totalMinutes: Int? = null) {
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

    fun adoptBookEdition(edition: BookEditionItem) {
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

    fun toggleBookEntryCompleted(entry: BookEntryEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextDone = !entry.isCompleted
            val updated = entry.copy(
                isCompleted = nextDone,
                completedAtMs = if (nextDone) (entry.completedAtMs ?: System.currentTimeMillis()) else null
            )
            repository.updateBookEntry(updated)
        }
    }

    fun addCustomBookEntry(name: String, type: BookEntryType = BookEntryType.BOOK_PART) {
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

    fun saveBookEntryDetails(entry: BookEntryEntity) {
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

    fun deleteBookEntry(entryId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteBookEntryById(entryId)
        }
    }

    fun addBookQuote(quoteText: String, locationRef: String? = null, personalNote: String? = null) {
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

    fun saveBookQuote(quote: BookQuoteEntity) {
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

    fun deleteBookQuote(quoteId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteBookQuoteById(quoteId)
        }
    }

    fun toggleBookQuoteFavorite(quote: BookQuoteEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateBookQuote(quote.copy(isFavorite = !quote.isFavorite))
        }
    }

    private suspend fun autoSeedComicIssuesIfEmpty(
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

    fun stepComicProgress(delta: Int) {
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

    fun setComicProgressExact(current: Double, total: Double? = null) {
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

    fun updateComicFormat(format: ComicFormat) {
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

    fun switchComicTrackingMode(mode: ComicTrackingMode) {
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

    fun toggleComicIssueRead(issue: ComicIssueEntity) {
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

    fun addCustomComicIssue(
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

    fun deleteComicIssue(issueId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteComicIssueById(issueId)
        }
    }

    fun seedComicIssuesRange(count: Int) {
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

    fun setComicCoverAsArtwork(url: String, asBanner: Boolean) {
        if (asBanner) updateBanner(url) else updateCover(url)
    }

    fun dismissFanficWebViewPrompt() {
        _fanficAuxState.update { it.copy(webViewPrompt = null) }
    }

    fun clearFanficUpdateStatus() {
        _fanficAuxState.update { it.copy(updateMessage = null) }
    }

    fun checkFanficUpdates() {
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

    fun applyWebViewParsedFanfic(work: FanficParsedWork) {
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

    fun linkFanficMirrorUrl(rawUrl: String) {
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

    fun removeFanficMirror(link: FanficSourceLink) {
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

    fun toggleFanficChapterRead(chapter: FanficChapterEntity) {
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

    fun toggleSingleFanficChapterRead(chapter: FanficChapterEntity) {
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

    fun markFanficChaptersReadUpTo(target: FanficChapterEntity) {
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

    fun markAllFanficChaptersRead(markRead: Boolean) {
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

    fun toggleFanficChapterBookmark(chapter: FanficChapterEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = ensureLibraryMediaId()
            if (mediaId <= 0L) return@launch
            repository.updateFanficChapter(
                chapter.copy(isBookmarked = !chapter.isBookmarked)
            )
        }
    }

    fun updateFanficChapterNote(chapter: FanficChapterEntity, note: String?, rating: Float?) {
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

    fun updateFanficQuickMetadata(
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

    fun addManualFanficChapter(number: Int, title: String, category: String, url: String?) {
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

    fun deleteFanficChapter(chapterId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val mediaId = _mediaId.value
            repository.deleteFanficChapterById(chapterId)
            if (mediaId > 0L) syncFanficChapterCountProgress(mediaId)
        }
    }

    private suspend fun syncFanficChapterCountProgress(mediaId: Long) {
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

    fun stepFanficProgress(delta: Double) {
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

    fun updateFanficWorkStatus(workStatus: FanficWorkStatus) {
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

    private fun generateMockSeasons(item: MediaItemEntity): List<Season> {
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

    companion object {
        private val recentRoomItems = android.util.LruCache<Long, MediaItemEntity>(48)

        private fun MediaCardSummary.toSeedMediaItemEntity(): MediaItemEntity = MediaItemEntity(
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

fun sanitizeCommunityComment(raw: String): String {
    return raw
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .replace(Regex("""(?i)\[/?spoiler\]"""), "")
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<[^>]*>"""), "")
        .replace(Regex("""(?m)^#{1,6}\s*"""), "")
        .replace(Regex("""\[(.*?)\]\(.*?\)"""), "$1")
        .replace(Regex("""(?s)\*{3}(.*?)\*{3}"""), "$1")
        .replace(Regex("""(?s)_{3}(.*?)_{3}"""), "$1")
        .replace(Regex("""(?s)\*{2}(.*?)\*{2}"""), "$1")
        .replace(Regex("""(?s)_{2}(.*?)_{2}"""), "$1")
        .replace(Regex("""(?s)\*(.*?)\*"""), "$1")
        .replace(Regex("""(?s)_(.*?)_"""), "$1")
        .replace(Regex("""(?s)~~(.*?)~~"""), "$1")
        .replace(Regex("""(?m)^[-*_]{3,}\s*$"""), "")
        .replace(Regex("""_{2,}"""), "")
        .replace(Regex("""\*{2,}"""), "")
        .replace(Regex("""(?<=\s|^)_|_(?=\s|$)"""), "")
        .replace(Regex("""\n{3,}"""), "\n\n")
        .trim()
}

internal object SeriesContentMemoryCache {
    val seasonsCache = java.util.concurrent.ConcurrentHashMap<String, List<com.omnitrack.app.data.model.MediaSeason>>()
    val episodesCache = java.util.concurrent.ConcurrentHashMap<String, List<com.omnitrack.app.data.model.MediaEpisode>>()
    val episodesBySeasonCache = java.util.concurrent.ConcurrentHashMap<String, Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>>()
    val resolvedTmdbIdCache = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    val resolvedImdbIdCache = java.util.concurrent.ConcurrentHashMap<Long, String>()

    fun clearEpisodeCaches() {
        episodesCache.clear()
        episodesBySeasonCache.clear()
    }

    fun keysFor(
        item: MediaItemEntity?,
        tmdbId: Long? = item?.tmdbId,
        fallbackMediaId: Long = item?.id ?: 0L,
        effectiveAnilistId: Long? = item?.anilistId
    ): List<String> = buildList {
        val idToUse = item?.id?.takeIf { it > 0L } ?: fallbackMediaId.takeIf { it > 0L }
        if (idToUse != null) add("id_$idToUse")
        val alId = effectiveAnilistId?.takeIf { it > 0L }
        if (alId != null) add("al_$alId")
        val tid = tmdbId?.takeIf { it > 0L }
        if (tid != null && (item?.mediaType != MediaType.ANIME || alId == null)) {
            add("tmdb_$tid")
        }
        val titleNorm = item?.title?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        if (tid != null && titleNorm != null && item?.mediaType == MediaType.ANIME) {
            add("tmdb_${tid}_$titleNorm")
        }
    }

    fun findSeasons(
        item: MediaItemEntity?,
        tmdbId: Long? = item?.tmdbId,
        fallbackMediaId: Long = item?.id ?: 0L,
        effectiveAnilistId: Long? = item?.anilistId
    ): List<com.omnitrack.app.data.model.MediaSeason>? {
        for (k in keysFor(item, tmdbId, fallbackMediaId, effectiveAnilistId)) {
            seasonsCache[k]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    fun findEpisodesBySeason(
        item: MediaItemEntity?,
        tmdbId: Long? = item?.tmdbId,
        fallbackMediaId: Long = item?.id ?: 0L,
        effectiveAnilistId: Long? = item?.anilistId
    ): Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>? {
        for (k in keysFor(item, tmdbId, fallbackMediaId, effectiveAnilistId)) {
            episodesBySeasonCache[k]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    fun findSeasonEpisodes(
        item: MediaItemEntity?,
        tmdbId: Long?,
        seasonNumber: Int,
        fallbackMediaId: Long = item?.id ?: 0L,
        effectiveAnilistId: Long? = item?.anilistId
    ): List<com.omnitrack.app.data.model.MediaEpisode>? {
        for (k in keysFor(item, tmdbId, fallbackMediaId, effectiveAnilistId)) {
            episodesCache["$k:$seasonNumber"]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    fun putSeasons(
        item: MediaItemEntity?,
        tmdbId: Long?,
        seasons: List<com.omnitrack.app.data.model.MediaSeason>,
        effectiveAnilistId: Long? = item?.anilistId
    ) {
        for (k in keysFor(item, tmdbId, effectiveAnilistId = effectiveAnilistId)) {
            seasonsCache[k] = seasons
        }
    }

    fun putEpisodesBySeason(
        item: MediaItemEntity?,
        tmdbId: Long?,
        map: Map<Int, List<com.omnitrack.app.data.model.MediaEpisode>>,
        effectiveAnilistId: Long? = item?.anilistId
    ) {
        for (k in keysFor(item, tmdbId, effectiveAnilistId = effectiveAnilistId)) {
            episodesBySeasonCache[k] = map
        }
    }

    fun putSeasonEpisodes(
        item: MediaItemEntity?,
        tmdbId: Long?,
        seasonNumber: Int,
        eps: List<com.omnitrack.app.data.model.MediaEpisode>,
        effectiveAnilistId: Long? = item?.anilistId
    ) {
        for (k in keysFor(item, tmdbId, effectiveAnilistId = effectiveAnilistId)) {
            episodesCache["$k:$seasonNumber"] = eps
        }
    }
}

data class CachedDetailAux(
    val recommendations: List<RecommendationItem> = emptyList(),
    val reviews: List<CommunityReview> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val trailers: List<MediaTrailer> = emptyList(),
    val companies: List<NetworkProductionCompany> = emptyList(),
    val collectionName: String? = null,
    val collectionItems: List<RecommendationItem> = emptyList(),
    val nextAiringEpisode: NextAiringEpisode? = null,
    val animeCharacters: List<AnimeCharacterItem> = emptyList(),
    val animeStaff: List<AnimeStaffItem> = emptyList(),
    val animeRelations: List<AnimeRelationItem> = emptyList(),
    val animeAiring: AnimeAiringSchedule? = null,
    val englishTitle: String? = null,
    val romajiTitle: String? = null,
    val seasonAniListIds: Map<Int, Long> = emptyMap(),
    val synonyms: List<String> = emptyList(),
    val tags: List<AnimeTagItem> = emptyList(),
    val popularity: Int? = null,
    val favourites: Int? = null,
    val durationMinutes: Int? = null,
    val format: String? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val source: String? = null,
    val countryOfOrigin: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val externalLinks: List<ExternalLinkItem> = emptyList(),
    val seasonMalIds: Map<Int, Long> = emptyMap(),
    val heroClearLogoUrl: String? = null,
    val isMangaSeasonGrouped: Boolean = false,
    val novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    val vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    val vnDiscussionComments: List<DiscussionComment> = emptyList(),
    val gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    val bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    val comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    val siblingSeasonWatched: Set<Pair<Int, Int>> = emptySet()
)

internal object DetailAuxMemoryCache {
    val cache = java.util.concurrent.ConcurrentHashMap<String, CachedDetailAux>()

    fun getCacheKey(item: MediaItemEntity): String? {
        if (item.id > 0L) return "id_${item.id}"
        if (item.mediaType == MediaType.COMIC && item.comicVineId != null && item.comicVineId > 0L) return "cv_${item.comicVineId}"
        if (item.mediaType == MediaType.COMIC && item.metronId != null && item.metronId > 0L) return "metron_${item.metronId}"
        if (item.mediaType == MediaType.BOOK && !item.openLibraryId.isNullOrBlank()) return "ol_${item.openLibraryId}"
        if (item.mediaType == MediaType.BOOK && !item.hardcoverId.isNullOrBlank()) return "hc_${item.hardcoverId}"
        if (item.mediaType == MediaType.GAME && item.igdbId != null && item.igdbId > 0L) return "igdb_${item.igdbId}"
        if (item.mediaType == MediaType.GAME && item.steamAppId != null && item.steamAppId > 0L) return "steam_${item.steamAppId}"
        if (!item.vndbId.isNullOrBlank()) return "vndb_${item.vndbId}"
        if (item.mediaType == MediaType.ANIME && item.anilistId != null && item.anilistId > 0L) {
            return "anilist_${item.mediaType}_${item.anilistId}"
        }
        val allowTmdbKey = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE ||
            (item.mediaType == MediaType.ANIME && (item.anilistId == null || item.anilistId <= 0L))
        if (allowTmdbKey && item.tmdbId != null && item.tmdbId > 0L) {
            return "tmdb_${if (item.mediaType == MediaType.MOVIE) "movie" else "tv"}_${item.tmdbId}"
        }
        if (item.anilistId != null && item.anilistId > 0L) return "anilist_${item.mediaType}_${item.anilistId}"
        if (item.malId != null && item.malId > 0L) return "mal_${item.mediaType}_${item.malId}"
        return null
    }

    fun getCacheKey(mediaId: Long): String? {
        return if (mediaId > 0L) "id_$mediaId" else null
    }

    fun getTmdbCacheKey(type: String, tmdbId: Long): String {
        return "tmdb_${type}_$tmdbId"
    }
}
