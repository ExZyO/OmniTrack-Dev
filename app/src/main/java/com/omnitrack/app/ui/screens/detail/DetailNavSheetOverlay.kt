package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PresentationSettings
import androidx.activity.compose.BackHandler
import com.omnitrack.app.ui.screens.detail.components.ComicCreatorCharacterSheet
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.ui.screens.detail.components.AnimeCharacterSheet
import com.omnitrack.app.ui.screens.detail.components.AnimeStaffSheet
import com.omnitrack.app.ui.screens.detail.components.AuthorProfileBottomSheet
import com.omnitrack.app.ui.screens.detail.components.BookEntryDetailSheet
import com.omnitrack.app.ui.screens.detail.components.GameEntryDetailSheet
import com.omnitrack.app.ui.screens.detail.components.UserMediaListOverlay
import com.omnitrack.app.ui.screens.detail.components.UserProfileSheet
import com.omnitrack.app.ui.screens.detail.components.VnRouteDetailSheet
import com.omnitrack.app.ui.screens.detail.components.VolumeChapterDetailSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailItemModalsHost(
    item: MediaItemEntity,
    uiState: DetailUiState,
    fanficAuxState: FanficDetailAuxState,
    presentationSettings: PresentationSettings,
    effectiveBanner: String?,
    losslessCover: String,
    backdropBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    entryRatingKey: String,
    hiddenRatingSources: Set<String>,
    allCategories: List<CategoryEntity>,
    allLibrarySummaries: List<com.omnitrack.app.data.db.dto.MediaCardSummary>,
    categoryAssignments: Map<Long, Set<Long>>,
    allLibraryGroups: List<com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    allLibraryGroupMemberships: List<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>,
    promptCategoriesOnAdd: Boolean,
    promptGroupOnAdd: Boolean,
    canCustomizeSeasons: Boolean,
    visibleSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    isReadingType: Boolean,
    isLightNovelVolumeMode: Boolean,
    entryProgressUnit: String? = null,
    fallbackSeriesCover: String?,
    localEpubFiles: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localBooksSettings: com.omnitrack.app.data.preferences.LocalBooksSettings,
    onOpenBuiltInReader: (String, Long) -> Unit = { _, _ -> },
    mergedEpisodeMeta: Map<Pair<Int, Int>, com.omnitrack.app.data.db.entity.EpisodeProgressEntity>,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity>,
    siblingSeasonEntities: Map<Int, MediaItemEntity>,
    seriesUiState: com.omnitrack.app.ui.screens.detail.components.DetailSeriesUiState,
    modalState: DetailModalState,
    app: com.omnitrack.app.OmniTrackApplication,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    onLaunchVolumeEpubPicker: () -> Unit,
    onSearchInLibrary: (String) -> Unit,
    onSearchInDiscover: (String) -> Unit,
    onPushLibraryEntry: (MediaItemEntity) -> Unit
) {
    DetailPrimaryModalsHost(
        item = item,
        uiState = uiState,
        presentationSettings = presentationSettings,
        effectiveBanner = effectiveBanner,
        losslessCover = losslessCover,
        backdropBitmap = backdropBitmap,
        entryRatingKey = entryRatingKey,
        hiddenRatingSources = hiddenRatingSources,
        allCategories = allCategories,
        allLibrarySummaries = allLibrarySummaries,
        categoryAssignments = categoryAssignments,
        allLibraryGroups = allLibraryGroups,
        allLibraryGroupMemberships = allLibraryGroupMemberships,
        promptCategoriesOnAdd = promptCategoriesOnAdd,
        promptGroupOnAdd = promptGroupOnAdd,
        canCustomizeSeasons = canCustomizeSeasons,
        modalState = modalState,
        app = app,
        prefManager = prefManager,
        viewModel = viewModel,
        onSearchInLibrary = onSearchInLibrary,
        onSearchInDiscover = onSearchInDiscover
    )

    DetailSecondaryModalsHost(
        item = item,
        uiState = uiState,
        fanficAuxState = fanficAuxState,
        presentationSettings = presentationSettings,
        effectiveBanner = effectiveBanner,
        backdropBitmap = backdropBitmap,
        visibleSeasons = visibleSeasons,
        isReadingType = isReadingType,
        isLightNovelVolumeMode = isLightNovelVolumeMode,
        canCustomizeSeasons = canCustomizeSeasons,
        localEpubFiles = localEpubFiles,
        localEpubByVolumeNumber = localEpubByVolumeNumber,
        mergedEpisodeMeta = mergedEpisodeMeta,
        seasonMetaMap = seasonMetaMap,
        siblingSeasonEntities = siblingSeasonEntities,
        seriesUiState = seriesUiState,
        modalState = modalState,
        viewModel = viewModel,
        onLaunchVolumeEpubPicker = onLaunchVolumeEpubPicker,
        onSearchInLibrary = onSearchInLibrary,
        onSearchInDiscover = onSearchInDiscover,
        onPushLibraryEntry = onPushLibraryEntry
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailNavSheetOverlay(
    navHistory: List<DetailNavStep>,
    item: MediaItemEntity?,
    uiState: DetailUiState,
    presentationSettings: PresentationSettings,
    backdropBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    effectiveBanner: String?,
    vnSpoilerLevel: VnSpoilerLevel,
    isReadingType: Boolean,
    isLightNovelVolumeMode: Boolean,
    entryProgressUnit: String? = null,
    fallbackSeriesCover: String?,
    mergedEpisodeMeta: Map<Pair<Int, Int>, com.omnitrack.app.data.db.entity.EpisodeProgressEntity>,
    ranobeBookDetails: Map<Long, com.omnitrack.app.data.enrichment.EnrichmentRepository.RanobeDbBookDetail>,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localBooksSettings: com.omnitrack.app.data.preferences.LocalBooksSettings,
    onOpenBuiltInReader: (String, Long) -> Unit = { _, _ -> },
    viewModel: DetailViewModel,
    modalState: DetailModalState,
    onStepBack: () -> Unit,
    onPushSheet: (DetailSheetTarget) -> Unit,
    onPushPreview: (RecommendationItem) -> Unit
) {
    val context = LocalContext.current
    val topSheet = (navHistory.lastOrNull() as? DetailNavStep.Sheet)?.target
    BackHandler(enabled = topSheet != null) {
        onStepBack()
    }
    when (topSheet) {
        is DetailSheetTarget.UserProfile -> {
            UserProfileSheet(
                username = topSheet.username,
                anilistUserId = topSheet.userId,
                userAuthToken = uiState.anilistAuthToken,
                currentUsername = uiState.currentUsername,
                presentationSettings = presentationSettings,
                backdropBitmap = backdropBitmap,
                backdropTargetUrl = effectiveBanner,
                onOpenMediaPreview = onPushPreview,
                onOpenCharacter = { charItem -> onPushSheet(DetailSheetTarget.AnimeCharacter(charItem)) },
                onOpenStaff = { staffItem -> onPushSheet(DetailSheetTarget.AnimeStaff(staffItem)) },
                onOpenMediaList = { uid, uname, isAnime -> onPushSheet(DetailSheetTarget.UserMediaList(uid, uname, isAnime)) },
                onDismiss = onStepBack
            )
        }
        is DetailSheetTarget.UserMediaList -> {
            UserMediaListOverlay(
                userId = topSheet.userId,
                username = topSheet.username,
                isAnime = topSheet.isAnime,
                presentationSettings = presentationSettings,
                backdropBitmap = backdropBitmap,
                backdropTargetUrl = effectiveBanner,
                onBack = onStepBack,
                onOpenMediaPreview = onPushPreview
            )
        }
        is DetailSheetTarget.AnimeCharacter -> {
            AnimeCharacterSheet(
                character = topSheet.character,
                presentationSettings = presentationSettings,
                backdropBitmap = backdropBitmap,
                backdropTargetUrl = effectiveBanner,
                vnProfile = topSheet.character.vndbCharacterId?.let { uiState.vnDetailMeta.characterProfiles[it] },
                vnSpoilerLevel = vnSpoilerLevel,
                onDismissRequest = onStepBack,
                onOpenMediaPreview = onPushPreview,
                onOpenStaff = { staffItem ->
                    if (item?.mediaType != MediaType.VISUAL_NOVEL) {
                        onPushSheet(DetailSheetTarget.AnimeStaff(staffItem))
                    }
                }
            )
        }
        is DetailSheetTarget.AnimeStaff -> {
            AnimeStaffSheet(
                staff = topSheet.staff,
                presentationSettings = presentationSettings,
                backdropBitmap = backdropBitmap,
                backdropTargetUrl = effectiveBanner,
                onDismissRequest = onStepBack,
                onOpenMediaPreview = onPushPreview
            )
        }
        is DetailSheetTarget.Person -> {
            val personId = topSheet.person.tmdbPersonId
            if (personId != null) {
                val tmdbKey = com.omnitrack.app.data.preferences.PreferenceManager.cachedTmdbApiKey.trim()
                PersonDetailScreen(
                    personId = personId,
                    personName = topSheet.person.name,
                    initialAvatarUrl = topSheet.person.avatarUrl,
                    apiKey = tmdbKey,
                    presentationSettings = presentationSettings,
                    backdropBitmap = backdropBitmap,
                    backdropTargetUrl = effectiveBanner,
                    onBack = onStepBack,
                    onOpenMediaPreview = onPushPreview
                )
            }
        }
        is DetailSheetTarget.Company -> {
            val tmdbKey = com.omnitrack.app.data.preferences.PreferenceManager.cachedTmdbApiKey.trim()
            TmdbEntityBrowseScreen(
                entityId = topSheet.company.id,
                entityName = topSheet.company.name,
                entityKind = topSheet.company.kind,
                apiKey = tmdbKey,
                presentationSettings = presentationSettings,
                backdropBitmap = backdropBitmap,
                backdropTargetUrl = effectiveBanner,
                onBack = onStepBack,
                onOpenMediaPreview = onPushPreview
            )
        }
        is DetailSheetTarget.VolumeChapterDetail -> {
            if (item != null) {
                val seasonEpisodesForSheet = uiState.episodesBySeason[topSheet.seasonNumber]
                    ?: uiState.realEpisodes.filter { it.seasonNumber == topSheet.seasonNumber }
                        .ifEmpty { uiState.realEpisodes }
                val totalItemsAcrossSeasons = uiState.episodesBySeason.values
                    .sumOf { it.size }
                    .takeIf { it > 0 } ?: uiState.realEpisodes.size
                val useProgressAsWatchedTruth = isReadingType && (
                    totalItemsAcrossSeasons > 200 ||
                        (uiState.watchedEpisodes.isEmpty() && item.currentProgress.toInt() > 0)
                    )
                val seasonLabel = uiState.realSeasons
                    .firstOrNull { it.seasonNumber == topSheet.seasonNumber }
                    ?.name
                    ?: if (isLightNovelVolumeMode) {
                        "Volumes"
                    } else if (isReadingType) {
                        if (uiState.isMangaSeasonGrouped) "Volume ${topSheet.seasonNumber}" else "Chapters"
                    } else {
                        "Season ${topSheet.seasonNumber}"
                    }
                val appInstance = context.applicationContext as? com.omnitrack.app.OmniTrackApplication
                val epTrackerTokens by remember(appInstance) {
                    appInstance?.trackerTokenManager?.tokens ?: kotlinx.coroutines.flow.flowOf(com.omnitrack.app.data.sync.TrackerTokens())
                }.collectAsState(initial = com.omnitrack.app.data.sync.TrackerTokens())
                val epMdblistKey by remember(appInstance) {
                    appInstance?.preferenceManager?.mdblistApiKey ?: kotlinx.coroutines.flow.flowOf("")
                }.collectAsState(initial = "")
                val epMdblistEnabled by remember(appInstance) {
                    appInstance?.preferenceManager?.mdblistTrackerEnabled ?: kotlinx.coroutines.flow.flowOf(false)
                }.collectAsState(initial = false)
                val connectedEpTrackers = remember(epTrackerTokens.traktToken, epTrackerTokens.mdblistToken, epMdblistKey, epMdblistEnabled, item.mediaType) {
                    if (item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME) {
                        buildList {
                            if (!epTrackerTokens.traktToken.isNullOrBlank()) add("Trakt")
                            if (!epTrackerTokens.mdblistToken.isNullOrBlank() || (epMdblistEnabled && epMdblistKey.isNotBlank())) add("MDBList")
                        }
                    } else emptyList()
                }
                VolumeChapterDetailSheet(
                    episodes = seasonEpisodesForSheet,
                    initialSeasonNumber = topSheet.seasonNumber,
                    initialEpisodeNumber = topSheet.episodeNumber,
                    seasonLabel = seasonLabel,
                    fallbackCoverUrl = fallbackSeriesCover,
                    isMangaMode = isReadingType,
                    isLightNovelVolumeMode = isLightNovelVolumeMode,
                    watchedEpisodes = uiState.watchedEpisodes,
                    useProgressAsWatchedTruth = useProgressAsWatchedTruth,
                    currentTotalProgress = item.currentProgress.toInt(),
                    episodeMetaMap = mergedEpisodeMeta,
                    ranobeBookDetails = ranobeBookDetails,
                    onRequestRanobeBook = { bookId, adj -> viewModel.loadRanobeBookDetail(bookId, adj) },
                    onToggleWatched = { ep -> viewModel.toggleEpisodeWatched(ep) },
                    onMarkPreviousWatched = { ep -> viewModel.markPreviousEpisodesWatched(ep) },
                    onToggleSeasonWatched = { seasonNum -> viewModel.toggleSeasonWatched(seasonNum) },
                    onSaveMetadata = { sNum, eNum, rating, note, bookmarked, label, isSpoiler ->
                        viewModel.updateEpisodeMetadata(sNum, eNum, rating, note, bookmarked, label, isSpoiler)
                    },
                    onDismiss = onStepBack,
                    connectedEpisodeRatingTrackers = connectedEpTrackers,
                    onSyncEpisodeRatingNow = { sNum, eNum, rating, cb ->
                        viewModel.syncSingleEpisodeRatingNow(sNum, eNum, rating, cb)
                    },
                    onShareCommentToTrakt = { sNum, eNum, comment, spoiler, cb ->
                        viewModel.shareEpisodeCommentToTrakt(sNum, eNum, comment, spoiler, cb)
                    },
                    localEpubByVolumeNumber = if (isLightNovelVolumeMode) localEpubByVolumeNumber else emptyMap(),
                    onOpenLocalEpub = { epub ->
                        viewModel.rememberLastOpenedLocalEpub(epub.uri)
                        if (PreferenceManager.cachedReaderThemeSettings.useBuiltInReaderByDefault) {
                            onOpenBuiltInReader(epub.uri, item.id)
                        } else {
                            ExternalAppLauncher.launchEpubUri(
                                context = context,
                                uriString = epub.uri,
                                preferMoonReader = localBooksSettings.preferMoonReader,
                                mediaId = item.id
                            )
                        }
                    },
                    onLinkLocalEpubToVolume = if (isLightNovelVolumeMode && (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.BOOK)) {
                        { volNum -> modalState.linkEpubTargetVolume = volNum }
                    } else null,
                    presentationSettings = presentationSettings,
                    backdropBitmap = backdropBitmap,
                    backdropTargetUrl = effectiveBanner
                )
            }
        }
        is DetailSheetTarget.VnRoute -> {
            val activeRoute = uiState.vnRoutes.firstOrNull { it.id == topSheet.routeId }
            if (activeRoute != null) {
                VnRouteDetailSheet(
                    route = activeRoute,
                    mediaItem = item,
                    vnMeta = uiState.vnDetailMeta,
                    presentationSettings = presentationSettings,
                    backdropBitmap = backdropBitmap,
                    backdropTargetUrl = effectiveBanner,
                    onSave = { updated -> viewModel.saveVnRouteDetails(updated) },
                    onDelete = { routeId -> viewModel.deleteVnRoute(routeId) },
                    onDismiss = onStepBack
                )
            }
        }
        is DetailSheetTarget.GameEntry -> {
            val activeEntry = uiState.gameEntries.firstOrNull { it.id == topSheet.entryId }
            if (activeEntry != null) {
                GameEntryDetailSheet(
                    entry = activeEntry,
                    presentationSettings = presentationSettings,
                    backdropBitmap = backdropBitmap,
                    backdropTargetUrl = effectiveBanner,
                    onSave = { updated -> viewModel.saveGameEntryDetails(updated) },
                    onDelete = { entryId -> viewModel.deleteGameEntry(entryId) },
                    onDismiss = onStepBack
                )
            }
        }
        is DetailSheetTarget.BookEntry -> {
            val activeEntry = uiState.bookEntries.firstOrNull { it.id == topSheet.entryId }
            if (activeEntry != null) {
                BookEntryDetailSheet(
                    entry = activeEntry,
                    presentationSettings = presentationSettings,
                    backdropBitmap = backdropBitmap,
                    backdropTargetUrl = effectiveBanner,
                    onSave = { updated -> viewModel.saveBookEntryDetails(updated) },
                    onDelete = { entryId -> viewModel.deleteBookEntry(entryId) },
                    onDismiss = onStepBack
                )
            }
        }
        is DetailSheetTarget.BookAuthor -> {
            AuthorProfileBottomSheet(
                authorProfile = topSheet.profile,
                presentationSettings = presentationSettings,
                backdropBitmap = backdropBitmap,
                backdropTargetUrl = effectiveBanner,
                onSelectWork = { rec ->
                    onStepBack()
                    onPushPreview(rec)
                },
                onDismiss = onStepBack
            )
        }
        is DetailSheetTarget.ComicCreatorOrCharacter -> {
            ComicCreatorCharacterSheet(
                name = topSheet.name,
                role = topSheet.role,
                avatarUrl = topSheet.imageUrl,
                description = topSheet.description,
                presentationSettings = presentationSettings,
                backdropBitmap = backdropBitmap,
                backdropTargetUrl = effectiveBanner,
                onSelectComic = { rec ->
                    onStepBack()
                    onPushPreview(rec)
                },
                onDismiss = onStepBack
            )
        }
        null -> {}
    }
}

