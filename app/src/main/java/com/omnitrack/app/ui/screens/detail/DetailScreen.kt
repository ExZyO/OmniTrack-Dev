package com.omnitrack.app.ui.screens.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DetailsPagePresentation
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import androidx.activity.compose.BackHandler
import com.omnitrack.app.ui.components.CoverArtworkCacheKeys
import com.omnitrack.app.ui.components.CoverGlowBox
import com.omnitrack.app.ui.components.FullScreenCoverViewerDialog
import com.omnitrack.app.ui.components.prefetchArtworkBackdrop
import com.omnitrack.app.ui.components.prefetchBackdropFocus
import com.omnitrack.app.ui.components.rememberArtworkBackdrop
import com.omnitrack.app.ui.components.rememberCoverDominantColor
import com.omnitrack.app.ui.screens.detail.components.CastMember
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.preferences.CustomSeriesSeasonConfig
import com.omnitrack.app.ui.screens.detail.components.SeasonMergeCustomizeSheet
import com.omnitrack.app.ui.screens.detail.components.rememberDetailSeriesState
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany
import com.omnitrack.app.ui.screens.detail.components.RatingBadgeData
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import android.widget.Toast
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.BookAuthorProfile
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.data.preferences.DetailSectionKey
import com.omnitrack.app.data.preferences.EditionsSwitcherStyle
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import com.omnitrack.app.ui.components.rememberHeroStretchState
import com.omnitrack.app.ui.screens.detail.components.AwardWinnersBrowserSheet
import com.omnitrack.app.ui.screens.detail.components.LinkCrossMediumEditionSheet
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.launch

sealed class DetailSheetTarget {
    data class UserProfile(val username: String?, val userId: Int?) : DetailSheetTarget()
    data class UserMediaList(val userId: Int, val username: String, val isAnime: Boolean) : DetailSheetTarget()
    data class AnimeCharacter(val character: AnimeCharacterItem) : DetailSheetTarget()
    data class AnimeStaff(val staff: AnimeStaffItem) : DetailSheetTarget()
    data class Person(val person: CastMember) : DetailSheetTarget()
    data class Company(val company: NetworkProductionCompany) : DetailSheetTarget()
    data class VolumeChapterDetail(val seasonNumber: Int, val episodeNumber: Int) : DetailSheetTarget()
    data class VnRoute(val routeId: Long) : DetailSheetTarget()
    data class GameEntry(val entryId: Long) : DetailSheetTarget()
    data class BookEntry(val entryId: Long) : DetailSheetTarget()
    data class BookAuthor(val profile: BookAuthorProfile) : DetailSheetTarget()
    data class ComicCreatorOrCharacter(
        val name: String,
        val role: String,
        val imageUrl: String?,
        val description: String? = null
    ) : DetailSheetTarget()
}

internal sealed class DetailNavStep {
    data class Sheet(val target: DetailSheetTarget) : DetailNavStep()
    data class Preview(val token: Long) : DetailNavStep()
    data class LibraryEntry(val previousItem: MediaItemEntity) : DetailNavStep()
}

internal fun formatReadablePlatformBadge(raw: String?): String? {
    val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return when (clean.uppercase()) {
        "WEB_NOVEL" -> "Webnovel"
        "LIGHT_NOVEL" -> "Light Novel"
        "TV_SHORT" -> "TV Short"
        "ONE_SHOT" -> "One Shot"
        "VISUAL_NOVEL" -> "Visual Novel"
        "TV", "OVA", "ONA", "PC", "PS5", "PS4", "PS3", "PSP", "PSV", "3DS", "NDS", "GBA", "GC", "N64", "SNES", "NES" -> clean.uppercase()
        else -> if ('_' in clean) {
            clean.replace('_', ' ')
                .lowercase()
                .split(Regex("""\s+"""))
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        } else clean
    }
}

@Stable
internal class DetailModalState {
    var pendingOrganizeAdded by mutableStateOf<Pair<Long, String>?>(null)
    var showMoveToGroupSheet by mutableStateOf(false)
    var authorActionTarget by mutableStateOf<Triple<String, String?, (() -> Unit)?>?>(null)
    var showVnPlaytimeDialog by mutableStateOf(false)
    var activeFanficWebView by mutableStateOf<Triple<String, com.omnitrack.app.data.model.FanficSite, com.omnitrack.app.data.db.entity.FanficChapterEntity?>?>(null)
    var showLinkOnlineMetadataSheet by mutableStateOf(false)
    var isCustomEntryMatchMode by mutableStateOf(false)
    var pendingOnlineMatchResult by mutableStateOf<com.omnitrack.app.data.search.SearchResultItem?>(null)
    var linkEpubTargetVolume by mutableStateOf<Int?>(null)
    var chimanewDuplicateCopies by mutableStateOf<List<com.omnitrack.app.data.chimanew.ChimanewSourceCopy>>(emptyList())
    var showArtworkPicker by mutableStateOf(false)
    var showFullScreenCover by mutableStateOf(false)
    var showTitleActionSheet by mutableStateOf(false)
    var showOptionsMenu by mutableStateOf(false)
    var showEditEntrySheet by mutableStateOf(false)
    var showProgressEditSheet by mutableStateOf(false)
    var showStatusPickerSheet by mutableStateOf(false)
    var showScoreRatingSheet by mutableStateOf(false)
    var showMultiTrackerSheet by mutableStateOf(false)
    var pendingHideRatingBadge by mutableStateOf<RatingBadgeData?>(null)
    var showManageRatingsSheet by mutableStateOf(false)
    var showLinkEditionSheet by mutableStateOf(false)
    var showManageSeasonsSheet by mutableStateOf(false)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    onBack: () -> Unit,
    onSearchInDiscover: (String) -> Unit = {},
    onSearchInLibrary: (String) -> Unit = {},
    onOpenBuiltInReader: (String, Long) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val app = remember(context) {
        context.applicationContext as com.omnitrack.app.OmniTrackApplication
    }
    val prefManager = app.preferenceManager
    val allCategories by app.repository.getAllCategories().collectAsState(initial = emptyList())
    val allLibrarySummaries by app.repository.getAllMediaSummaries().collectAsState(initial = emptyList())
    val categoryAssignments by prefManager.categoryAssignments.collectAsState(initial = PreferenceManager.cachedCategoryAssignments)
    val promptCategoriesOnAdd by prefManager.promptCategoriesOnAdd.collectAsState(initial = true)
    val promptGroupOnAdd by prefManager.promptGroupOnAdd.collectAsState(initial = true)
    val modalState = remember { DetailModalState() }
    val allLibraryGroups by viewModel.allLibraryGroups.collectAsState()
    val allLibraryGroupMemberships by viewModel.allLibraryGroupMemberships.collectAsState()
    val presentationSettings by prefManager.presentationSettings.collectAsState(initial = PreferenceManager.cachedPresentationSettings)
    val globalEpisodeLayoutMode by prefManager.episodeLayoutMode.collectAsState(initial = com.omnitrack.app.data.preferences.EpisodeLayoutMode.HORIZONTAL)
    val categoryEpisodeLayoutModes by prefManager.categoryEpisodeLayoutModes.collectAsState(initial = emptyMap())
    val perEntryEpisodeLayoutModes by prefManager.perEntryEpisodeLayoutModes.collectAsState(initial = emptyMap())
    val episodeLayoutScale by prefManager.episodeLayoutScale.collectAsState(initial = 1.0f)
    val seasonViewMode by prefManager.seasonViewMode.collectAsState(initial = "Posters")
    val customPosterPattern by prefManager.customPosterUrlPattern.collectAsState(initial = "")
    val vnSpoilerLevel by prefManager.vnSpoilerLevel.collectAsState(initial = VnSpoilerLevel.MINOR)
    val vnNsfwFilterMode by prefManager.vnNsfwFilterMode.collectAsState(initial = VnNsfwFilterMode.BLUR_TAP)
    val hiddenRatingSourcesMap by prefManager.hiddenRatingSourcesMap.collectAsState(initial = emptyMap())

    val uiState by viewModel.uiState.collectAsState()
    val fanficAuxState by viewModel.fanficAuxState.collectAsState()
    val isCommentsLoading by viewModel.isCommentsLoading.collectAsState()
    val previewEpisodeMeta by viewModel.previewEpisodeMeta.collectAsState()
    val ranobeBookDetails by viewModel.ranobeBookDetails.collectAsState()
    val isTransitionLoading by viewModel.isTransitionLoading.collectAsState()
    val isLoadingAuthorProfile by viewModel.isLoadingAuthorProfile.collectAsState()
    val revealGeneration by viewModel.revealGeneration.collectAsState()
    val revealHoldMs by viewModel.revealHoldMs.collectAsState()
    val seasonMetaMap by viewModel.seasonMetaMap.collectAsState()
    val crossMediumEditions by viewModel.crossMediumEditions.collectAsState()
    val allLibraryMedia by viewModel.allLibraryMedia.collectAsState()
    val watchProviders by viewModel.watchProviders.collectAsState()
    val isLoadingWatchProviders by viewModel.isLoadingWatchProviders.collectAsState()
    val awards by viewModel.awards.collectAsState()
    val awardWinnersSheetState by viewModel.awardWinnersSheetState.collectAsState()
    val watchRegionPref by prefManager.watchProviderRegion.collectAsState(initial = PreferenceManager.cachedWatchProviderRegion)
    val editionsSwitcherStyle by prefManager.editionsSwitcherStyle.collectAsState(initial = EditionsSwitcherStyle.SMART_LABELS)
    val customEditionLabels by prefManager.customEditionLabels.collectAsState(initial = emptyMap())
    val sectionOrdersByMedia by prefManager.detailsPageSectionOrdersByMedia.collectAsState(initial = emptyMap())
    val crossMediumEditionOrders by prefManager.crossMediumEditionOrders.collectAsState(initial = emptyMap())
    val customSeriesSeasonConfigs by prefManager.customSeriesSeasonConfigs.collectAsState(initial = emptyMap())
    val siblingSeasonEntities by viewModel.siblingSeasonEntities.collectAsState()
    val mergedEpisodeMeta = remember(uiState.episodeMetaMap, previewEpisodeMeta) {
        uiState.episodeMetaMap + previewEpisodeMeta
    }

    val item = uiState.item
    val perEntryProgressUnits by prefManager.perEntryProgressUnits.collectAsState(initial = emptyMap())
    val entryProgressUnit = remember(item?.id, perEntryProgressUnits) {
        item?.id?.takeIf { it > 0L }?.let { perEntryProgressUnits[it] }
    }
    val episodeLayoutMode = remember(item?.id, item?.mediaType, perEntryEpisodeLayoutModes, categoryEpisodeLayoutModes, globalEpisodeLayoutMode) {
        val activeItem = item
        if (activeItem != null) {
            PreferenceManager.resolveEpisodeLayoutMode(
                mediaId = activeItem.id,
                mediaType = activeItem.mediaType,
                perEntryMap = perEntryEpisodeLayoutModes,
                perCategoryMap = categoryEpisodeLayoutModes,
                globalDefault = globalEpisodeLayoutMode
            )
        } else {
            globalEpisodeLayoutMode
        }
    }
    val localEpubFiles by viewModel.localEpubFiles.collectAsState()
    val prevLocalEpubFiles by viewModel.previousLocalEpubFiles.collectAsState()
    val nextLocalEpubFiles by viewModel.nextLocalEpubFiles.collectAsState()
    val showExternalLaunchButton by prefManager.showExternalLaunchButton.collectAsState(initial = false)
    val readerThemeSettings by prefManager.readerThemeSettings.collectAsState(
        initial = PreferenceManager.cachedReaderThemeSettings
    )
    val localBooksSettings by prefManager.localBooksSettings.collectAsState(
        initial = com.omnitrack.app.data.preferences.LocalBooksSettings()
    )
    val localEpubByVolumeNumber = remember(localEpubFiles) {
        buildMap<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity> {
            // Pass 1: explicit volume numbers take priority
            localEpubFiles.forEach { epub ->
                val explicitVol = epub.volumeNumber?.takeIf { it in 1..999 }
                if (explicitVol != null) putIfAbsent(explicitVol, epub)
            }
            // Pass 2: positional fallback for unnumbered EPUBs
            localEpubFiles.forEachIndexed { idx, epub ->
                if (epub.volumeNumber == null || epub.volumeNumber !in 1..999) {
                    putIfAbsent(idx + 1, epub)
                }
            }
        }
    }
    val volumeEpubPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        val targetVol = modalState.linkEpubTargetVolume
        if (uri != null && targetVol != null) {
            modalState.linkEpubTargetVolume = null
            viewModel.manuallyLinkSingleEpubToVolume(context, uri, targetVol) { ok ->
                Toast.makeText(
                    context,
                    if (ok) "Linked EPUB to Volume $targetVol" else "Could not link EPUB",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    val manualEpubPickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.manuallyLinkLocalEpubs(context, uris) { count ->
                if (count > 0) {
                    Toast.makeText(
                        context,
                        "Linked $count EPUB ${if (count == 1) "file" else "files"}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }
    val detailLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(detailLifecycleOwner, item?.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val activeId = item?.id ?: -1L
                if (activeId > 0L && ExternalAppLauncher.consumePendingNuvioReturn(activeId)) {
                    viewModel.syncReturnFromExternalPlayer { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
                if (activeId > 0L && ExternalAppLauncher.consumePendingReaderReturn(activeId)) {
                    viewModel.syncReturnFromExternalReader(context) { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
                if (activeId > 0L && ExternalAppLauncher.consumePendingChimanewReturn(activeId)) {
                    viewModel.syncReturnFromChimanew(context) { msg ->
                        if (msg.isNotBlank()) {
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        detailLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { detailLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(item?.id, uiState.isPreviewMode) {
        val activeId = item?.id ?: -1L
        if (activeId > 0L && !uiState.isPreviewMode) {
            viewModel.autoSyncOnDetailsOpen(context)
        }
    }
    LaunchedEffect(item?.id, item?.tmdbId, item?.imdbId, item?.title, watchRegionPref) {
        item?.let { viewModel.loadWatchProvidersAndAwards(it, watchRegionPref) }
    }
    val customCoverUrl = remember(item, customPosterPattern) {
        if (item != null && customPosterPattern.isNotBlank()) {
            com.omnitrack.app.data.poster.CustomPosterUrlResolver.resolveForMediaItem(item, customPosterPattern, isLandscape = false)
        } else null
    }
    var customCoverFailed by remember(customCoverUrl) { mutableStateOf(false) }

    val customBannerUrl = remember(item, customPosterPattern) {
        if (item != null && customPosterPattern.isNotBlank() && "{shape}" in customPosterPattern) {
            com.omnitrack.app.data.poster.CustomPosterUrlResolver.resolveForMediaItem(item, customPosterPattern, isLandscape = true)
        } else null
    }
    var customBannerFailed by remember(customBannerUrl) { mutableStateOf(false) }

    // Dynamic Artwork Role Resolution (Manual user artwork selection strictly overrides templates)
    val effectiveCover = remember(item?.customCoverPath, item?.customBannerPath, item?.artworkRole, item?.coverUrl, item?.bannerUrl, customCoverUrl, customCoverFailed) {
        if (item == null) "" else {
            item.customCoverPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) }
                ?: when (item.artworkRole) {
                    "BANNER_AS_COVER" -> item.customBannerPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) }
                        ?: item.bannerUrl?.takeIf { it.isNotBlank() }
                        ?: item.coverUrl
                    else -> if (item.coverUrl.isNotBlank()) item.coverUrl else (if (!customCoverFailed) customCoverUrl ?: "" else "")
                }
        }
    }
    val effectiveBanner = remember(item?.customBannerPath, item?.customCoverPath, item?.artworkRole, item?.coverUrl, item?.bannerUrl, customBannerUrl, customBannerFailed) {
        when {
            item == null -> null
            item.customBannerPath == "NONE" || item.artworkRole == "DISABLE_BANNER" -> null
            ArtworkModelResolver.isUsableArtworkPath(item.customBannerPath) -> item.customBannerPath
            !customBannerFailed && customBannerUrl != null -> customBannerUrl
            item.artworkRole == "COVER_AS_BANNER" -> item.customCoverPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) } ?: item.coverUrl
            item.artworkRole == "BANNER_AS_COVER" -> item.bannerUrl?.takeUnless { ArtworkModelResolver.isAutoScreenshotUrl(it) }
            else -> item.bannerUrl?.takeUnless { ArtworkModelResolver.isAutoScreenshotUrl(it) }
        }
    }
    val rootSeasonId = remember(item?.id, item?.linkedParentMediaId) {
        item?.let { viewModel.rootSeasonGroupId(it) } ?: -1L
    }
    val activeSeasonConfig = remember(customSeriesSeasonConfigs, rootSeasonId) {
        if (rootSeasonId > 0L) customSeriesSeasonConfigs[rootSeasonId] ?: CustomSeriesSeasonConfig()
        else CustomSeriesSeasonConfig()
    }
    val allCustomizedSeasons = remember(uiState.realSeasons, activeSeasonConfig) {
        val raw = uiState.realSeasons
        if (raw.isEmpty()) emptyList()
        else {
            val mapped = raw.map { s ->
                val cName = activeSeasonConfig.customNames[s.seasonNumber]?.takeIf { it.isNotBlank() }
                val cPoster = activeSeasonConfig.customPosters[s.seasonNumber]?.takeIf { it.isNotBlank() }
                s.copy(
                    name = cName ?: s.name,
                    posterUrl = cPoster ?: s.posterUrl
                )
            }
            if (activeSeasonConfig.seasonOrder.isEmpty()) {
                mapped
            } else {
                val orderMap = activeSeasonConfig.seasonOrder.withIndex().associate { (i, num) -> num to i }
                mapped.sortedWith(
                    compareBy<com.omnitrack.app.data.model.MediaSeason> { orderMap[it.seasonNumber] ?: Int.MAX_VALUE }
                        .thenBy { if (it.seasonNumber == 0) Int.MAX_VALUE else it.seasonNumber }
                )
            }
        }
    }
    val visibleSeasons = remember(allCustomizedSeasons, activeSeasonConfig.hiddenSeasons) {
        if (activeSeasonConfig.hiddenSeasons.isEmpty()) allCustomizedSeasons
        else allCustomizedSeasons.filter { it.seasonNumber !in activeSeasonConfig.hiddenSeasons }
            .ifEmpty { allCustomizedSeasons.take(1) }
    }
    val hiddenSeasonsCount = remember(allCustomizedSeasons, visibleSeasons) {
        (allCustomizedSeasons.size - visibleSeasons.size).coerceAtLeast(0)
    }
    val canCustomizeSeasons = !uiState.isPreviewMode &&
        (item?.id ?: 0L) > 0L &&
        item?.mediaType in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE)

    LaunchedEffect(visibleSeasons, uiState.selectedSeasonNumber) {
        if (visibleSeasons.isNotEmpty() && visibleSeasons.none { it.seasonNumber == uiState.selectedSeasonNumber }) {
            viewModel.selectSeason(visibleSeasons.first().seasonNumber, isUserAction = false)
        }
    }
    val isReadingType = item?.mediaType == MediaType.MANGA || item?.mediaType == MediaType.NOVEL
    val isLightNovelVolumeMode = item?.mediaType == MediaType.NOVEL && when (entryProgressUnit) {
        "VOLUMES" -> true
        "CHAPTERS" -> false
        else -> uiState.isLightNovelMode
    }
    val fallbackSeriesCover = effectiveCover.takeIf { it.isNotBlank() } ?: item?.coverUrl

    val isBannerExplicitlyDisabled = item?.customBannerPath == "NONE" || item?.artworkRole == "DISABLE_BANNER"
    val isCinematicBlur = presentationSettings.fallbackBackgroundStyle == FallbackBackgroundStyle.CINEMATIC_BLUR
    val backdropBitmap = rememberArtworkBackdrop(
        imageUrl = if (isBannerExplicitlyDisabled) fallbackSeriesCover else (effectiveBanner ?: fallbackSeriesCover),
        enabled = isCinematicBlur
    )

    val coroutineScope = rememberCoroutineScope()
    val entryRatingKey = remember(
        item?.id, item?.mediaType, item?.title, item?.tmdbId, item?.anilistId, item?.malId,
        item?.igdbId, item?.steamAppId, item?.vndbId, item?.hardcoverId, item?.comicVineId
    ) {
        item?.let { PreferenceManager.ratingVisibilityKey(it) } ?: ""
    }
    val hiddenRatingSources = hiddenRatingSourcesMap[entryRatingKey] ?: emptySet()
    val navHistory = remember { mutableStateListOf<DetailNavStep>() }

    // 1:1 Nuvio Parity: Defer heavy off-screen sections (Cast, Trailers, Reviews, Recommendations)
    // by 200ms until navigation entrance transition finishes, eliminating frame drops & stutter.
    // Once Nuvio transition loading completes, reveal all sections together in a single cohesive fade-in.
    var deferredSectionsAllowed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(200)
        deferredSectionsAllowed = true
    }
    val sectionsReady = deferredSectionsAllowed || revealGeneration > 0

    val lazyListState = rememberLazyListState()
    var pendingRestoreScroll by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var scrollRestoreTick by remember { mutableStateOf(0) }
    val isAtTopOfList = {
        lazyListState.firstVisibleItemIndex == 0 && lazyListState.firstVisibleItemScrollOffset == 0
    }
    val latestOnBack by rememberUpdatedState(onBack)

    val pushSheet: (DetailSheetTarget) -> Unit = { target ->
        viewModel.saveScrollOffset(lazyListState.firstVisibleItemIndex, lazyListState.firstVisibleItemScrollOffset)
        navHistory.add(DetailNavStep.Sheet(target))
    }

    val pushPreview: (RecommendationItem) -> Unit = { recItem ->
        viewModel.saveScrollOffset(lazyListState.firstVisibleItemIndex, lazyListState.firstVisibleItemScrollOffset)
        navHistory.add(DetailNavStep.Preview(System.nanoTime()))
        viewModel.openPreview(recItem)
        coroutineScope.launch { lazyListState.scrollToItem(0) }
    }

    val pushRelationPreview: (AnimeRelationItem) -> Unit = { relation ->
        viewModel.saveScrollOffset(lazyListState.firstVisibleItemIndex, lazyListState.firstVisibleItemScrollOffset)
        navHistory.add(DetailNavStep.Preview(System.nanoTime()))
        viewModel.openRelationPreview(relation)
        coroutineScope.launch { lazyListState.scrollToItem(0) }
    }

    val pushLibraryEntry: (MediaItemEntity) -> Unit = { target ->
        val current = uiState.item
        if (current != null && current.id > 0L && current.id != target.id) {
            viewModel.saveScrollOffset(lazyListState.firstVisibleItemIndex, lazyListState.firstVisibleItemScrollOffset)
            navHistory.add(DetailNavStep.LibraryEntry(current))
        }
        viewModel.switchToCrossMediumEdition(target)
        coroutineScope.launch { lazyListState.scrollToItem(0) }
    }

    val stepBackOneLevel: () -> Boolean = {
        if (navHistory.isNotEmpty()) {
            when (val step = navHistory.removeAt(navHistory.lastIndex)) {
                is DetailNavStep.Sheet -> {
                    val restoredOffset = viewModel.popScrollOffset()
                    if (restoredOffset != null) {
                        pendingRestoreScroll = restoredOffset
                        scrollRestoreTick++
                    }
                    false
                }
                is DetailNavStep.Preview -> {
                    val handled = viewModel.closePreview()
                    if (!handled) {
                        latestOnBack()
                        true
                    } else {
                        val restoredOffset = viewModel.popScrollOffset()
                        if (restoredOffset != null) {
                            pendingRestoreScroll = restoredOffset
                            scrollRestoreTick++
                        }
                        false
                    }
                }
                is DetailNavStep.LibraryEntry -> {
                    viewModel.switchToCrossMediumEdition(step.previousItem)
                    val restoredOffset = viewModel.popScrollOffset()
                    if (restoredOffset != null) {
                        pendingRestoreScroll = restoredOffset
                        scrollRestoreTick++
                    } else {
                        pendingRestoreScroll = 0 to 0
                        scrollRestoreTick++
                    }
                    false
                }
            }
        } else if (uiState.isPreviewMode || viewModel.isPreviewActive()) {
            val handled = viewModel.closePreview()
            if (!handled) {
                latestOnBack()
                true
            } else {
                val restoredOffset = viewModel.popScrollOffset()
                if (restoredOffset != null) {
                    pendingRestoreScroll = restoredOffset
                    scrollRestoreTick++
                }
                false
            }
        } else {
            latestOnBack()
            true
        }
    }

    val exitAllToRoot: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        navHistory.clear()
        viewModel.clearAllPreviews()
        latestOnBack()
    }

    val latestStepBack by rememberUpdatedState(stepBackOneLevel)

    BackHandler(enabled = navHistory.isNotEmpty() || uiState.isPreviewMode || viewModel.isPreviewActive()) {
        stepBackOneLevel()
    }

    // Kinematic horizontal & vertical swipe physics (Poweramp bilateral switching & 2-stage pull-down: Back / Deep-Pull Refresh)
    val animatableOffsetX = remember { Animatable(0f) }
    val pullDownY = remember { Animatable(0f) }
    var isPullDismissing by remember { mutableStateOf(false) }
    val pullDismissProgress = remember { Animatable(0f) }
    var pullDismissStartY by remember { mutableStateOf(0f) }
    val pullDensity = LocalDensity.current
    val pullDeadZonePx = remember(pullDensity) { with(pullDensity) { 8.dp.toPx() } }
    val pullBackRawPx = remember(pullDensity) { with(pullDensity) { 84.dp.toPx() } }
    val pullRefreshRawPx = remember(pullDensity) { with(pullDensity) { 215.dp.toPx() } }
    val pullRubberKPx = remember(pullDensity) { with(pullDensity) { 165.dp.toPx() } }
    val pullMaxWithRefreshPx = remember(pullDensity) { with(pullDensity) { 176.dp.toPx() } }
    val pullMaxNoRefreshPx = remember(pullDensity) { with(pullDensity) { 128.dp.toPx() } }
    val pullDismissTargetPx = remember(pullDensity) { with(pullDensity) { 260.dp.toPx() } }
    val pullFlickVelocityPx = remember(pullDensity) { with(pullDensity) { 340.dp.toPx() } }

    val isPullRefreshingDetails by viewModel.isPullRefreshingDetails.collectAsState()
    val currentSupportsFanficRefresh = item != null && (
        item.mediaType == MediaType.FANFICTION ||
            (item.mediaType == MediaType.NOVEL && !item.fanficSourceUrl.isNullOrBlank())
        )
    val currentSupportsPullRefresh = item != null && (currentSupportsFanficRefresh || (item.id > 0L && !uiState.isPreviewMode))
    val activeMaxPullPx = if (currentSupportsPullRefresh) pullMaxWithRefreshPx else pullMaxNoRefreshPx
    val visualBackThresholdPx = activeMaxPullPx * (1f - kotlin.math.exp(-pullBackRawPx / pullRubberKPx))
    val visualRefreshThresholdPx = activeMaxPullPx * (1f - kotlin.math.exp(-pullRefreshRawPx / pullRubberKPx))
    val latestSupportsPullRefresh by rememberUpdatedState(currentSupportsPullRefresh)
    val latestIsAtTop by rememberUpdatedState(isAtTopOfList)
    val latestTriggerDetailsRefresh by rememberUpdatedState(
        newValue = {
            if (currentSupportsFanficRefresh) {
                viewModel.checkFanficUpdates()
            } else {
                viewModel.pullToRefreshDetails(context) { msg ->
                    if (!msg.isNullOrBlank()) {
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    )

    var isHorizontalDragging by remember { mutableStateOf(false) }
    var activeSwipeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var pendingNavDir by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    var frozenPrevPreview by remember { mutableStateOf<MediaItemEntity?>(null) }
    var frozenNextPreview by remember { mutableStateOf<MediaItemEntity?>(null) }
    var gestureBaseItemId by remember { mutableStateOf(item?.id) }

    // Pre-warm adjacent siblings' blurred backdrops, dominant colors, and images before swipe starts
    listOfNotNull(uiState.previousItem, uiState.nextItem).forEach { sibling ->
        // key(): stable composition slots when previous/next appear or disappear,
        // so pre-warm state never shifts onto the wrong entry (flash source).
        key(sibling.id) {
            val sibBanner = if (sibling.customBannerPath == "NONE" || sibling.artworkRole == "DISABLE_BANNER") null
            else (sibling.customBannerPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) } ?: sibling.bannerUrl?.takeUnless { ArtworkModelResolver.isAutoScreenshotUrl(it) })
            val sibCover = sibling.customCoverPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) }
                ?: if (sibling.artworkRole == "BANNER_AS_COVER") (sibling.bannerUrl ?: sibling.coverUrl) else sibling.coverUrl
            rememberArtworkBackdrop(imageUrl = sibBanner ?: sibCover, enabled = isCinematicBlur)
            rememberCoverDominantColor(LosslessCoverMapper.toLosslessUrl(sibCover))
            rememberCoverDominantColor(sibBanner)
        }
    }

    LaunchedEffect(
        uiState.previousItem?.id,
        uiState.previousItem?.clearartUrl,
        uiState.nextItem?.id,
        uiState.nextItem?.clearartUrl,
        isCinematicBlur
    ) {
        val loader = coil3.SingletonImageLoader.get(context)
        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
        listOfNotNull(uiState.previousItem, uiState.nextItem).forEach { sibling ->
            val sibBanner = if (sibling.customBannerPath == "NONE" || sibling.artworkRole == "DISABLE_BANNER") null
            else (sibling.customBannerPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) } ?: sibling.bannerUrl?.takeUnless { ArtworkModelResolver.isAutoScreenshotUrl(it) })
            val sibCover = sibling.customCoverPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) }
                ?: if (sibling.artworkRole == "BANNER_AS_COVER") (sibling.bannerUrl ?: sibling.coverUrl) else sibling.coverUrl
            val sibClearart = sibling.clearartUrl?.takeIf {
                it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE)
            } ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(sibling)?.takeIf {
                !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
            }
            if (!sibBanner.isNullOrBlank()) {
                val bannerData = ArtworkModelResolver.toCoilModel(sibBanner) ?: sibBanner
                val (bannerW, bannerH) = com.omnitrack.app.ui.components.computeHeroBannerBoundsPx(context)
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(bannerData)
                        .size(bannerW, bannerH)
                        .scale(coil3.size.Scale.FILL)
                        .precision(coil3.size.Precision.INEXACT)
                        .memoryCacheKey("detail_banner:$sibBanner")
                        .crossfade(false)
                        .listener(onSuccess = { _, result ->
                            CoverArtworkCacheKeys.recordSlotKey(sibBanner, result.memoryCacheKey)
                        })
                        .build()
                )
                // Focus profile ready before swipe lands: no crop-shift/flash on switch
                prefetchBackdropFocus(context, bannerData, sibBanner)
            }
            if (sibCover.isNotBlank()) {
                val coverData = ArtworkModelResolver.toCoilModel(sibCover) ?: LosslessCoverMapper.toLosslessUrl(sibCover)
                // Match detail poster request exactly so the decode is a memory-cache hit
                loader.enqueue(
                    ImageRequest.Builder(context).data(coverData)
                        .size(2048, 2048)
                        .scale(coil3.size.Scale.FIT)
                        .precision(coil3.size.Precision.INEXACT)
                        .crossfade(false)
                        .listener(onSuccess = { _, result ->
                            CoverArtworkCacheKeys.recordSlotKey(sibCover, result.memoryCacheKey)
                        })
                        .build()
                )
            }
            if (!sibClearart.isNullOrBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(sibClearart)
                        .size(720, 240)
                        .scale(coil3.size.Scale.FIT)
                        .precision(coil3.size.Precision.INEXACT)
                        .memoryCacheKey("detail_logo:$sibClearart")
                        .crossfade(false)
                        .listener(onSuccess = { _, result ->
                            CoverArtworkCacheKeys.recordSlotKey(sibClearart, result.memoryCacheKey)
                        })
                        .build()
                )
            }
            if (isCinematicBlur) {
                prefetchArtworkBackdrop(context, sibBanner ?: sibCover)
            }
        }
    }

    LaunchedEffect(uiState.previousItem, uiState.nextItem, item?.id) {
        if (animatableOffsetX.value == 0f || item?.id != gestureBaseItemId) {
            frozenPrevPreview = uiState.previousItem
            frozenNextPreview = uiState.nextItem
        }
    }

    LaunchedEffect(item?.id, uiState.isPreviewMode, scrollRestoreTick) {
        val switchedEntry = gestureBaseItemId != null && item?.id != gestureBaseItemId
        gestureBaseItemId = item?.id
        if (!isHorizontalDragging) {
            animatableOffsetX.snapTo(0f)
        }
        pullDownY.snapTo(0f)
        val restoreTarget = pendingRestoreScroll
        if (restoreTarget != null) {
            pendingRestoreScroll = null
            // Yield one composition frame so the restored entry's sections lay out before jumping back.
            kotlinx.coroutines.yield()
            lazyListState.scrollToItem(restoreTarget.first, restoreTarget.second)
        } else if (switchedEntry && !isAtTopOfList()) {
            lazyListState.scrollToItem(0)
        }
        frozenPrevPreview = uiState.previousItem
        frozenNextPreview = uiState.nextItem
        if (item != null) {
            AppLogger.i("DetailScreen", "Viewing detail for: ${item.title} [id=${item.id}, type=${item.mediaType.displayName}]")
        }
    }

    // Pre-decode active cover, banner & clearart with exact header bounds/keys for Frame-0 RAM hits
    LaunchedEffect(item?.id, effectiveCover, effectiveBanner, uiState.heroClearLogoUrl) {
        if (item == null) return@LaunchedEffect
        val loader = coil3.SingletonImageLoader.get(context)
        if (!effectiveBanner.isNullOrBlank()) {
            val bannerData = ArtworkModelResolver.toCoilModel(effectiveBanner) ?: effectiveBanner
            val (bannerW, bannerH) = com.omnitrack.app.ui.components.computeHeroBannerBoundsPx(context)
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(bannerData)
                    .size(bannerW, bannerH)
                    .scale(coil3.size.Scale.FILL)
                    .precision(coil3.size.Precision.INEXACT)
                    .memoryCacheKey("detail_banner:$effectiveBanner")
                    .crossfade(false)
                    .listener(onSuccess = { _, result ->
                        CoverArtworkCacheKeys.recordSlotKey(effectiveBanner, result.memoryCacheKey)
                    })
                    .build()
            )
        }
        if (effectiveCover.isNotBlank()) {
            val coverData = ArtworkModelResolver.toCoilModel(effectiveCover) ?: LosslessCoverMapper.toLosslessUrl(effectiveCover)
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(coverData)
                    .size(2048, 2048)
                    .scale(coil3.size.Scale.FIT)
                    .precision(coil3.size.Precision.INEXACT)
                    .crossfade(false)
                    .listener(onSuccess = { _, result ->
                        CoverArtworkCacheKeys.recordSlotKey(effectiveCover, result.memoryCacheKey)
                    })
                    .build()
            )
        }
        val activeLogo = uiState.heroClearLogoUrl?.takeIf { it.isNotBlank() } ?: item.clearartUrl?.takeIf { it.isNotBlank() }
        if (!activeLogo.isNullOrBlank()) {
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(activeLogo)
                    .size(720, 240)
                    .scale(coil3.size.Scale.FIT)
                    .precision(coil3.size.Precision.INEXACT)
                    .memoryCacheKey("detail_logo:$activeLogo")
                    .crossfade(false)
                    .listener(onSuccess = { _, result ->
                        CoverArtworkCacheKeys.recordSlotKey(activeLogo, result.memoryCacheKey)
                    })
                    .build()
            )
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
    ) {
        val density = LocalDensity.current
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val maxPullCornerPx = remember(density) { with(density) { 24.dp.toPx() } }
        val activePrevPreview = frozenPrevPreview ?: uiState.previousItem
        val activeNextPreview = frozenNextPreview ?: uiState.nextItem
        val showPrevPreview by remember(item?.id, gestureBaseItemId) {
            derivedStateOf { item?.id == gestureBaseItemId && animatableOffsetX.value > 0.5f }
        }
        val showNextPreview by remember(item?.id, gestureBaseItemId) {
            derivedStateOf { item?.id == gestureBaseItemId && animatableOffsetX.value < -0.5f }
        }
        val showPullPill by remember(pullDeadZonePx) {
            derivedStateOf { pullDownY.value > pullDeadZonePx }
        }
        val inPullRefreshStage by remember(visualRefreshThresholdPx, currentSupportsPullRefresh) {
            derivedStateOf { currentSupportsPullRefresh && pullDownY.value >= visualRefreshThresholdPx }
        }
        val inPullBackStage by remember(visualBackThresholdPx) {
            derivedStateOf { pullDownY.value >= visualBackThresholdPx }
        }

        // 1. PREVIOUS SIBLING PREVIEW (Slides in from the left when user drags right)
        if (uiState.hasPreviousEntry && activePrevPreview != null && showPrevPreview) {
            val prevSectionOrder = remember(activePrevPreview.mediaType, sectionOrdersByMedia) {
                com.omnitrack.app.data.preferences.DetailsPageLayoutDefaults.normalizeForMedia(
                    activePrevPreview.mediaType,
                    sectionOrdersByMedia[activePrevPreview.mediaType]
                )
            }
            val prevCrossMediumEditions = remember(activePrevPreview.id, activePrevPreview.crossMediumGroupId, allLibraryMedia, crossMediumEditionOrders) {
                val gid = activePrevPreview.crossMediumGroupId?.takeIf { it.isNotBlank() }
                if (gid == null) emptyList()
                else {
                    val matched = allLibraryMedia.filter { it.crossMediumGroupId == gid }
                    val order = crossMediumEditionOrders[gid].orEmpty()
                    if (order.isEmpty()) matched
                    else {
                        val rank = order.withIndex().associate { (i, id) -> id to i }
                        matched.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val ox = if (item?.id == gestureBaseItemId) animatableOffsetX.value else 0f
                        val py = pullDownY.value.coerceAtLeast(0f)
                        val progress = (kotlin.math.abs(ox) / screenWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val incomingScale = 0.96f + 0.04f * progress
                        translationX = ox - screenWidthPx
                        translationY = py
                        scaleX = incomingScale
                        scaleY = incomingScale
                    }
            ) {
                SiblingDetailPreview(
                    item = activePrevPreview,
                    presentationSettings = presentationSettings,
                    customPosterPattern = customPosterPattern,
                    localEpubFiles = prevLocalEpubFiles,
                    useBuiltInReaderByDefault = readerThemeSettings.useBuiltInReaderByDefault,
                    showExternalLaunchButton = showExternalLaunchButton,
                    sectionOrder = prevSectionOrder,
                    crossMediumEditions = prevCrossMediumEditions,
                    editionsSwitcherStyle = editionsSwitcherStyle,
                    customEditionLabels = customEditionLabels
                )
            }
        }

        // 2. NEXT SIBLING PREVIEW (Slides in from the right when user drags left)
        if (uiState.hasNextEntry && activeNextPreview != null && showNextPreview) {
            val nextSectionOrder = remember(activeNextPreview.mediaType, sectionOrdersByMedia) {
                com.omnitrack.app.data.preferences.DetailsPageLayoutDefaults.normalizeForMedia(
                    activeNextPreview.mediaType,
                    sectionOrdersByMedia[activeNextPreview.mediaType]
                )
            }
            val nextCrossMediumEditions = remember(activeNextPreview.id, activeNextPreview.crossMediumGroupId, allLibraryMedia, crossMediumEditionOrders) {
                val gid = activeNextPreview.crossMediumGroupId?.takeIf { it.isNotBlank() }
                if (gid == null) emptyList()
                else {
                    val matched = allLibraryMedia.filter { it.crossMediumGroupId == gid }
                    val order = crossMediumEditionOrders[gid].orEmpty()
                    if (order.isEmpty()) matched
                    else {
                        val rank = order.withIndex().associate { (i, id) -> id to i }
                        matched.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val ox = if (item?.id == gestureBaseItemId) animatableOffsetX.value else 0f
                        val py = pullDownY.value.coerceAtLeast(0f)
                        val progress = (kotlin.math.abs(ox) / screenWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val incomingScale = 0.96f + 0.04f * progress
                        translationX = ox + screenWidthPx
                        translationY = py
                        scaleX = incomingScale
                        scaleY = incomingScale
                    }
            ) {
                SiblingDetailPreview(
                    item = activeNextPreview,
                    presentationSettings = presentationSettings,
                    customPosterPattern = customPosterPattern,
                    localEpubFiles = nextLocalEpubFiles,
                    useBuiltInReaderByDefault = readerThemeSettings.useBuiltInReaderByDefault,
                    showExternalLaunchButton = showExternalLaunchButton,
                    sectionOrder = nextSectionOrder,
                    crossMediumEditions = nextCrossMediumEditions,
                    editionsSwitcherStyle = editionsSwitcherStyle,
                    customEditionLabels = customEditionLabels
                )
            }
        }

        // 3. CURRENT ACTIVE ENTRY
        val hasSheetOverlay = navHistory.lastOrNull() is DetailNavStep.Sheet
        val latestHasSheetOverlay by rememberUpdatedState(hasSheetOverlay)
        val latestHasPrev by rememberUpdatedState(uiState.hasPreviousEntry && !hasSheetOverlay && !uiState.isPreviewMode)
        val latestHasNext by rememberUpdatedState(uiState.hasNextEntry && !hasSheetOverlay && !uiState.isPreviewMode)
        val horizontalFlickPx = remember(density) { with(density) { 340.dp.toPx() } }
        val backSwipeThresholdPx = remember(density) { with(density) { 96.dp.toPx() } }
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Stationary outer pull-down tracker (BEFORE graphicsLayer -> zero coordinate feedback loop!)
                .pointerInput(Unit) {
                    val touchSlop = viewConfiguration.touchSlop
                    val velocityTracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial
                        )
                        if (latestHasSheetOverlay) return@awaitEachGesture
                        val startPos = down.position
                        val startedAtTop = latestIsAtTop()
                        var lockMode = 0 // 0 = undecided, 1 = pull_down, 2 = passthrough
                        var hasBackHaptic = false
                        var hasRefreshHaptic = false
                        var lastRawPull = 0f
                        velocityTracker.resetTracking()
                        velocityTracker.addPosition(down.uptimeMillis, startPos)

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                if (lockMode == 1) {
                                    change.consume()
                                    val vy = velocityTracker.calculateVelocity().y
                                    val supportsRefresh = latestSupportsPullRefresh
                                    val shouldRefresh = supportsRefresh &&
                                        lastRawPull >= pullRefreshRawPx &&
                                        vy < pullFlickVelocityPx * 1.5f
                                    val shouldGoBack = !shouldRefresh && (
                                        lastRawPull >= pullBackRawPx ||
                                            (lastRawPull >= pullDeadZonePx && vy >= pullFlickVelocityPx)
                                        )
                                    if (shouldRefresh) {
                                        coroutineScope.launch {
                                            pullDownY.animateTo(
                                                targetValue = 0f,
                                                animationSpec = tween(durationMillis = 200, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                                            )
                                        }
                                        latestTriggerDetailsRefresh()
                                    } else if (shouldGoBack) {
                                        isPullDismissing = true
                                        pullDismissStartY = pullDownY.value.coerceAtLeast(0f)
                                        coroutineScope.launch {
                                            pullDismissProgress.snapTo(0f)
                                            pullDismissProgress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = tween(
                                                    durationMillis = 135,
                                                    easing = androidx.compose.animation.core.FastOutLinearInEasing
                                                )
                                            )
                                            val exited = latestStepBack()
                                            // Only reset when staying inside DetailScreen; when popping out to Home/Library,
                                            // keep alpha=0 so the cover NEVER flashes back during NavHost's exit transition.
                                            if (!exited) {
                                                pullDownY.snapTo(0f)
                                                pullDismissProgress.snapTo(0f)
                                                isPullDismissing = false
                                            }
                                        }
                                    } else {
                                        coroutineScope.launch {
                                            pullDownY.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMediumLow
                                                )
                                            )
                                        }
                                    }
                                }
                                break
                            }
                            if (event.changes.count { it.pressed } > 1) {
                                if (lockMode == 1) {
                                    coroutineScope.launch {
                                        pullDownY.animateTo(0f, tween(180, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                                    }
                                }
                                break
                            }

                            val dx = change.position.x - startPos.x
                            val dy = change.position.y - startPos.y
                            if (lockMode == 0) {
                                if (startedAtTop && latestIsAtTop() && dy > touchSlop && dy > kotlin.math.abs(dx) * 0.90f) {
                                    lockMode = 1
                                } else if ((kotlin.math.abs(dx) > touchSlop * 1.35f && kotlin.math.abs(dx) > dy) || dy < -touchSlop || !startedAtTop) {
                                    lockMode = 2
                                }
                            }
                            if (lockMode == 1) {
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val rawPull = (dy - touchSlop).coerceAtLeast(0f)
                                lastRawPull = rawPull
                                val maxPullPx = if (latestSupportsPullRefresh) pullMaxWithRefreshPx else pullMaxNoRefreshPx
                                val visualY = (maxPullPx * (1f - kotlin.math.exp(-rawPull / pullRubberKPx))).coerceAtLeast(0f)
                                coroutineScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                    pullDownY.snapTo(visualY)
                                }
                                if (latestSupportsPullRefresh && rawPull >= pullRefreshRawPx) {
                                    if (!hasRefreshHaptic) {
                                        hasRefreshHaptic = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                } else {
                                    hasRefreshHaptic = false
                                    if (rawPull >= pullBackRawPx) {
                                        if (!hasBackHaptic) {
                                            hasBackHaptic = true
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    } else {
                                        hasBackHaptic = false
                                    }
                                }
                            }
                        }
                    }
                }
                // Stationary outer horizontal swipe (key = Unit so rapid swipes never cancel mid-drag!)
                .pointerInput(Unit) {
                    val velocityTracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    var rawDragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            if (latestHasSheetOverlay) return@detectHorizontalDragGestures
                            activeSwipeJob?.cancel()
                            activeSwipeJob = null
                            if (pendingNavDir != 0) {
                                val dir = pendingNavDir
                                pendingNavDir = 0
                                if (!isAtTopOfList()) {
                                    coroutineScope.launch { lazyListState.scrollToItem(0) }
                                }
                                if (dir < 0) viewModel.navigateToPrevious() else viewModel.navigateToNext()
                                coroutineScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                    animatableOffsetX.snapTo(0f)
                                }
                            }
                            isHorizontalDragging = true
                            velocityTracker.resetTracking()
                            rawDragX = 0f
                        },
                        onDragEnd = {
                            if (latestHasSheetOverlay || !isHorizontalDragging) {
                                isHorizontalDragging = false
                                return@detectHorizontalDragGestures
                            }
                            isHorizontalDragging = false
                            val currentX = animatableOffsetX.value
                            val vx = velocityTracker.calculateVelocity().x
                            val projectedX = currentX + vx * 0.14f
                            val distThreshold = screenWidthPx * 0.16f
                            val projThreshold = screenWidthPx * 0.23f
                            when {
                                // Swiping right: navigate to previous sibling entry
                                latestHasPrev && (currentX > distThreshold || (currentX > 24f && vx > horizontalFlickPx) || projectedX > projThreshold) -> {
                                    pendingNavDir = -1
                                    activeSwipeJob = coroutineScope.launch {
                                        animatableOffsetX.animateTo(
                                            targetValue = screenWidthPx,
                                            animationSpec = tween(
                                                durationMillis = 175,
                                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                                            )
                                        )
                                        if (pendingNavDir == -1) {
                                            pendingNavDir = 0
                                            if (!isAtTopOfList()) {
                                                lazyListState.scrollToItem(0)
                                            }
                                            val navigated = viewModel.navigateToPrevious()
                                            if (!navigated) {
                                                animatableOffsetX.snapTo(0f)
                                            }
                                        }
                                    }
                                }
                                // Swiping left: navigate to next sibling entry
                                latestHasNext && (currentX < -distThreshold || (currentX < -24f && vx < -horizontalFlickPx) || projectedX < -projThreshold) -> {
                                    pendingNavDir = 1
                                    activeSwipeJob = coroutineScope.launch {
                                        animatableOffsetX.animateTo(
                                            targetValue = -screenWidthPx,
                                            animationSpec = tween(
                                                durationMillis = 175,
                                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                                            )
                                        )
                                        if (pendingNavDir == 1) {
                                            pendingNavDir = 0
                                            if (!isAtTopOfList()) {
                                                lazyListState.scrollToItem(0)
                                            }
                                            val navigated = viewModel.navigateToNext()
                                            if (!navigated) {
                                                animatableOffsetX.snapTo(0f)
                                            }
                                        }
                                    }
                                }
                                // Swiping right when at start of list: step back one level
                                !latestHasPrev && (currentX > backSwipeThresholdPx || (currentX > 24f && vx > horizontalFlickPx)) -> {
                                    activeSwipeJob = coroutineScope.launch {
                                        animatableOffsetX.animateTo(
                                            targetValue = screenWidthPx,
                                            animationSpec = tween(
                                                durationMillis = 160,
                                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                                            )
                                        )
                                        val exited = latestStepBack()
                                        if (!exited) {
                                            animatableOffsetX.snapTo(0f)
                                        }
                                    }
                                }
                                else -> {
                                    activeSwipeJob = coroutineScope.launch {
                                        animatableOffsetX.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            ),
                                            initialVelocity = vx
                                        )
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            isHorizontalDragging = false
                            activeSwipeJob = coroutineScope.launch {
                                animatableOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (latestHasSheetOverlay || !isHorizontalDragging) return@detectHorizontalDragGestures
                            rawDragX += dragAmount
                            velocityTracker.addPosition(change.uptimeMillis, Offset(rawDragX, 0f))
                            val damped = if (animatableOffsetX.value + dragAmount < 0f && !latestHasNext) {
                                dragAmount * 0.30f
                            } else {
                                dragAmount
                            }
                            coroutineScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                animatableOffsetX.snapTo(animatableOffsetX.value + damped)
                            }
                            change.consume()
                        }
                    )
                }
                .graphicsLayer {
                    val ox = if (item?.id == gestureBaseItemId) animatableOffsetX.value else 0f
                    val rawPy = pullDownY.value.coerceAtLeast(0f)
                    val dismissP = if (isPullDismissing) pullDismissProgress.value.coerceIn(0f, 1f) else 0f
                    val targetDismissY = screenHeightPx * 0.42f
                    val py = if (isPullDismissing) {
                        pullDismissStartY + (targetDismissY - pullDismissStartY) * dismissP
                    } else {
                        rawPy
                    }
                    translationX = ox
                    translationY = py
                    val baseScale = (1f - (rawPy / 1400f * 0.04f)).coerceIn(0.96f, 1f)
                    val dismissScale = if (isPullDismissing) {
                        (baseScale - 0.06f * dismissP).coerceIn(0.90f, 1f)
                    } else {
                        baseScale
                    }
                    val dismissAlpha = if (isPullDismissing) {
                        (1f - dismissP).coerceIn(0f, 1f)
                    } else {
                        (1f - (rawPy / 1200f * 0.16f)).coerceIn(0.84f, 1f)
                    }
                    scaleX = dismissScale
                    scaleY = dismissScale
                    alpha = dismissAlpha
                    if (py > 2f) {
                        val cornerPx = (py / 140f).coerceIn(0f, 1f) * maxPullCornerPx
                        shape = RoundedCornerShape(
                            topStart = cornerPx,
                            topEnd = cornerPx,
                            bottomStart = 0f,
                            bottomEnd = 0f
                        )
                        clip = true
                    } else {
                        clip = false
                    }
                }
        ) {
            if ((uiState.isLoading && item == null) || isTransitionLoading) {
                var showDelayedSpinner by remember { mutableStateOf(isTransitionLoading) }
                LaunchedEffect(isTransitionLoading) {
                    if (isTransitionLoading) {
                        showDelayedSpinner = true
                    } else {
                        kotlinx.coroutines.delay(160L)
                        showDelayedSpinner = true
                    }
                }
                Box(Modifier.fillMaxSize().background(AmoledBlack)) {
                    if (showDelayedSpinner) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            com.omnitrack.app.ui.components.NuvioLoadingIndicator(size = 44.dp)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .size(44.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = { stepBackOneLevel() },
                                onLongClick = { exitAllToRoot() }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            } else if (item != null) {
            val coverCache = remember { (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.coverCache }
            val coverImageModel = remember(effectiveCover, item.customCoverPath, item.coverUrl) {
                ArtworkModelResolver.toCoilModel(effectiveCover)
                    ?: LosslessCoverMapper.toLosslessUrl(item.coverUrl)
            }

            val losslessCover = remember(effectiveCover) { LosslessCoverMapper.toLosslessUrl(effectiveCover) }
            val dominantAccent = rememberCoverDominantColor(losslessCover)
            val backdropTargetUrl = effectiveBanner

            val currentClearart = item.clearartUrl?.takeIf { it.isNotBlank() }
                ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(item)
            LaunchedEffect(currentClearart) {
                if (!currentClearart.isNullOrBlank()) {
                    val req = ImageRequest.Builder(context)
                        .data(currentClearart)
                        .size(720, 240)
                        .scale(coil3.size.Scale.FIT)
                        .precision(coil3.size.Precision.INEXACT)
                        .crossfade(false)
                        .listener(onSuccess = { _, result ->
                            CoverArtworkCacheKeys.recordSlotKey(currentClearart, result.memoryCacheKey)
                        })
                        .build()
                    coil3.SingletonImageLoader.get(context).enqueue(req)
                }
            }

            val seriesUiState = rememberDetailSeriesState(
                itemKey = item.id.takeIf { it > 0 } ?: item.title,
                initialSeasonViewMode = seasonViewMode,
                layoutMode = episodeLayoutMode
            )

            Box(
                Modifier.fillMaxSize().detailsContentReveal(
                    enabled = revealGeneration > 0,
                    revealKey = revealGeneration,
                    holdMs = revealHoldMs
                )
            ) {
            // Background presentation layer
            when (presentationSettings.fallbackBackgroundStyle) {
                FallbackBackgroundStyle.CINEMATIC_BLUR -> {
                    ArtworkBackdrop(
                        image = backdropBitmap,
                        modifier = Modifier.fillMaxSize(),
                        fadeInFirstImage = true
                    )
                }
                FallbackBackgroundStyle.DOMINANT_COLOR -> {
                    CoverGlowBox(
                        imageUrl = backdropTargetUrl,
                        modifier = Modifier.fillMaxSize()
                    ) {}
                }
                FallbackBackgroundStyle.SOLID_BLACK -> {
                    // Pure AMOLED black canvas
                }
            }

            val perfSettings = LocalPerformanceSettings.current
            val heroStretchState = rememberHeroStretchState(lazyListState)
            val animateHeroScroll = !perfSettings.disableCardAnimations
            val detailScrollPx: () -> Float = {
                if (!animateHeroScroll) 0f
                else if (lazyListState.firstVisibleItemIndex > 0) 1400f
                else lazyListState.firstVisibleItemScrollOffset.toFloat()
            }
            val supportsPullRefresh = currentSupportsPullRefresh
            val detailStretchPx: () -> Float = {
                if (!animateHeroScroll) 0f else (pullDownY.value * 0.45f).coerceAtLeast(0f)
            }

            val openAuthorOnTap: (String, String?) -> Unit = { rawName, roleHint ->
                val clean = rawName.removePrefix("by ").trim()
                viewModel.resolveAuthorProfileOnTap(clean, roleHint) { resolved ->
                    when (resolved) {
                        is DetailViewModel.ResolvedAuthorProfile.BookAuthor -> {
                            pushSheet(DetailSheetTarget.BookAuthor(resolved.profile))
                        }
                        is DetailViewModel.ResolvedAuthorProfile.AnimeStaff -> {
                            pushSheet(DetailSheetTarget.AnimeStaff(resolved.staff))
                        }
                        is DetailViewModel.ResolvedAuthorProfile.ComicCreator -> {
                            pushSheet(
                                DetailSheetTarget.ComicCreatorOrCharacter(
                                    name = resolved.name,
                                    role = resolved.role,
                                    imageUrl = resolved.imageUrl
                                )
                            )
                        }
                        null -> {
                            Toast.makeText(
                                context,
                                "No author profile found for \"$clean\"",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                DetailScrollBody(
                    item = item,
                    uiState = uiState,
                    fanficAuxState = fanficAuxState,
                    presentationSettings = presentationSettings,
                    effectiveCover = effectiveCover,
                    backdropTargetUrl = backdropTargetUrl,
                    coverImageModel = coverImageModel,
                    coverCache = coverCache,
                    dominantAccent = dominantAccent,
                    vnSpoilerLevel = vnSpoilerLevel,
                    vnNsfwFilterMode = vnNsfwFilterMode,
                    hiddenRatingSources = hiddenRatingSources,
                    episodeLayoutMode = episodeLayoutMode,
                    episodeLayoutScale = episodeLayoutScale,
                    editionsSwitcherStyle = editionsSwitcherStyle,
                    customEditionLabels = customEditionLabels,
                    visibleSeasons = visibleSeasons,
                    allCustomizedSeasons = allCustomizedSeasons,
                    hiddenSeasonsCount = hiddenSeasonsCount,
                    canCustomizeSeasons = canCustomizeSeasons,
                    isReadingType = isReadingType,
                    isLightNovelVolumeMode = isLightNovelVolumeMode,
                    entryProgressUnit = entryProgressUnit,
                    fallbackSeriesCover = fallbackSeriesCover,
                    localEpubFiles = localEpubFiles,
                    localBooksSettings = localBooksSettings,
                    localEpubByVolumeNumber = localEpubByVolumeNumber,
                    mergedEpisodeMeta = mergedEpisodeMeta,
                    seasonMetaMap = seasonMetaMap,
                    siblingSeasonEntities = siblingSeasonEntities,
                    crossMediumEditions = crossMediumEditions,
                    watchProviders = watchProviders,
                    watchRegionPref = watchRegionPref,
                    isLoadingWatchProviders = isLoadingWatchProviders,
                    awards = awards,
                    isCommentsLoading = isCommentsLoading,
                    sectionsReady = sectionsReady,
                    animateHeroScroll = animateHeroScroll,
                    detailScrollPx = detailScrollPx,
                    detailStretchPx = detailStretchPx,
                    lazyListState = lazyListState,
                    seriesUiState = seriesUiState,
                    modalState = modalState,
                    prefManager = prefManager,
                    viewModel = viewModel,
                    onSearchInDiscover = onSearchInDiscover,
                    onOpenAuthorOnTap = openAuthorOnTap,
                    onLaunchManualEpubPicker = { manualEpubPickerLauncher.launch(arrayOf("application/epub+zip", "*/*")) },
                    onOpenBuiltInReader = onOpenBuiltInReader,
                    onPushSheet = pushSheet,
                    onPushPreview = pushPreview,
                    onPushRelationPreview = pushRelationPreview,
                    onPushLibraryEntry = pushLibraryEntry,
                    onResetNavHistory = { navHistory.clear() },
                    onBack = onBack
                )

                val activeRefreshing = fanficAuxState.isCheckingUpdates || isPullRefreshingDetails
                if (activeRefreshing || showPullPill) {
                    val inRefreshStage = inPullRefreshStage
                    val inBackStage = !inRefreshStage && inPullBackStage
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 10.dp)
                            .clip(CircleShape)
                            .background(AmoledBlack.copy(alpha = 0.86f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        when {
                            activeRefreshing -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    color = AccentGold,
                                    strokeWidth = 1.8.dp
                                )
                                Text(
                                    text = "Refreshing",
                                    color = AccentGold,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            inRefreshStage -> {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    tint = AccentGold,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Refresh",
                                    color = AccentGold,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = if (inBackStage) TextPrimary else TextSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Back",
                                    color = if (inBackStage) TextPrimary else TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (inBackStage) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            DetailFloatingAndStickyHeader(
                item = item,
                uiState = uiState,
                presentationSettings = presentationSettings,
                effectiveCover = effectiveCover,
                backdropTargetUrl = backdropTargetUrl,
                backdropBitmap = backdropBitmap,
                dominantAccent = dominantAccent,
                lazyListState = lazyListState,
                viewModel = viewModel,
                onStepBack = { stepBackOneLevel() },
                onExitAllToRoot = exitAllToRoot,
                onShowOptionsMenu = { modalState.showOptionsMenu = true }
            )

            DetailItemModalsHost(
                item = item,
                uiState = uiState,
                fanficAuxState = fanficAuxState,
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
                visibleSeasons = visibleSeasons,
                isReadingType = isReadingType,
                isLightNovelVolumeMode = isLightNovelVolumeMode,
                fallbackSeriesCover = fallbackSeriesCover,
                localEpubFiles = localEpubFiles,
                localEpubByVolumeNumber = localEpubByVolumeNumber,
                localBooksSettings = localBooksSettings,
            onOpenBuiltInReader = onOpenBuiltInReader,
                mergedEpisodeMeta = mergedEpisodeMeta,
                seasonMetaMap = seasonMetaMap,
                siblingSeasonEntities = siblingSeasonEntities,
                seriesUiState = seriesUiState,
                modalState = modalState,
                app = app,
                prefManager = prefManager,
                viewModel = viewModel,
                onLaunchVolumeEpubPicker = {
                    volumeEpubPickerLauncher.launch(arrayOf("application/epub+zip", "application/octet-stream", "*/*"))
                },
                onSearchInLibrary = onSearchInLibrary,
                onSearchInDiscover = onSearchInDiscover,
                onPushLibraryEntry = pushLibraryEntry
            )
        }
    }
        }
        // Render sheet overlays ABOVE and OUTSIDE DetailScreen's pull-down/sibling swipe container
        // so touches and Android Back gestures on sheets never leak into the underlying entry.
        DetailNavSheetOverlay(
            navHistory = navHistory,
            item = item,
            uiState = uiState,
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            effectiveBanner = effectiveBanner,
            vnSpoilerLevel = vnSpoilerLevel,
            isReadingType = isReadingType,
            isLightNovelVolumeMode = isLightNovelVolumeMode,
            fallbackSeriesCover = fallbackSeriesCover,
            mergedEpisodeMeta = mergedEpisodeMeta,
            ranobeBookDetails = ranobeBookDetails,
            localEpubByVolumeNumber = localEpubByVolumeNumber,
            localBooksSettings = localBooksSettings,
            onOpenBuiltInReader = onOpenBuiltInReader,
            viewModel = viewModel,
            modalState = modalState,
            onStepBack = { stepBackOneLevel() },
            onPushSheet = pushSheet,
            onPushPreview = pushPreview
        )
        if (modalState.showFullScreenCover && item != null) {
            // Neon snippet: pass canonical effective cover; viewer upgrades to
            // lossless/full-res and placeholderSourceKey guarantees slot-key hit
            // even when coverModel is a pre-resolved File/custom path.
            val effectiveCoverUrl = effectiveCover.takeIf { it.isNotBlank() } ?: item.coverUrl
            FullScreenCoverViewerDialog(
                coverModel = effectiveCoverUrl,
                placeholderSourceKey = effectiveCoverUrl,
                title = item.title,
                onDismiss = { modalState.showFullScreenCover = false },
                onCustomizeArtwork = {
                    modalState.showFullScreenCover = false
                    modalState.showArtworkPicker = true
                }
            )
        }
        if (modalState.showLinkEditionSheet && item != null && item.id > 0L) {
            LinkCrossMediumEditionSheet(
                currentItem = item,
                allLibraryItems = allLibraryMedia,
                currentlyLinked = crossMediumEditions,
                onLinkTarget = { target -> viewModel.linkCrossMediumEdition(target) },
                onUnlinkTarget = { target -> viewModel.unlinkCrossMediumEdition(target) },
                onReorderLinked = { orderedIds -> viewModel.updateCrossMediumEditionOrder(orderedIds) },
                onDismiss = { modalState.showLinkEditionSheet = false }
            )
        }
        if (modalState.showManageSeasonsSheet && item != null && item.id > 0L && rootSeasonId > 0L) {
            SeasonMergeCustomizeSheet(
                currentItem = item,
                rootMediaId = rootSeasonId,
                allCustomizedSeasons = allCustomizedSeasons,
                rawSeasons = uiState.realSeasons,
                customConfig = activeSeasonConfig,
                siblingSeasonEntities = siblingSeasonEntities,
                allLibraryItems = allLibraryMedia,
                animeRelations = uiState.animeRelations,
                fallbackCoverUrl = fallbackSeriesCover,
                onUpdateConfig = { transform ->
                    coroutineScope.launch {
                        prefManager.updateCustomSeriesSeasonConfig(rootSeasonId, transform)
                    }
                },
                onResetConfig = {
                    coroutineScope.launch {
                        prefManager.clearCustomSeriesSeasonConfig(rootSeasonId)
                    }
                },
                onMergeLibraryEntry = { target -> viewModel.mergeLibraryEntryAsSeason(target) },
                onMergeOnlineResult = { res -> viewModel.mergeOnlineSearchResultAsSeason(res) },
                onMergeRelation = { rel -> viewModel.mergeAnimeRelationAsSeason(rel) },
                onUnlinkSeason = { sNum -> viewModel.unlinkMergedSeason(sNum) },
                onOpenLinkedEntry = { linked -> pushLibraryEntry(linked) },
                onSearchOnline = { query -> viewModel.searchOnlineForSeasonMerge(query) },
                onDismiss = { modalState.showManageSeasonsSheet = false }
            )
        }
        awardWinnersSheetState?.let { winnersState ->
            AwardWinnersBrowserSheet(
                awardTitle = winnersState.awardTitle,
                winners = winnersState.winners,
                isLoading = winnersState.isLoading,
                onOpenWinner = { winner ->
                    viewModel.closeAwardWinners()
                    pushPreview(
                        RecommendationItem(
                            title = winner.title,
                            coverUrl = winner.posterUrl.orEmpty(),
                            releaseYear = winner.year?.toString(),
                            rating = null,
                            mediaType = winner.mediaType,
                            synopsis = null,
                            tmdbId = winner.tmdbId
                        )
                    )
                },
                onAddWinner = { winner ->
                    viewModel.addAwardWinnerToLibrary(winner)
                },
                onDismiss = { viewModel.closeAwardWinners() },
                resolveLibraryMatch = { winner ->
                    findAwardWinnerLibraryMatch(allLibraryMedia, winner)
                },
                onOpenLibraryItem = { match ->
                    viewModel.closeAwardWinners()
                    pushLibraryEntry(match)
                }
            )
        }
        if (isLoadingAuthorProfile) {
            BackHandler(enabled = true) {
                viewModel.cancelAuthorProfileLoading()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AmoledBlack.copy(alpha = 0.72f))
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                com.omnitrack.app.ui.components.NuvioLoadingIndicator(size = 44.dp)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailScrollBody(
    item: MediaItemEntity,
    uiState: DetailUiState,
    fanficAuxState: FanficDetailAuxState,
    presentationSettings: PresentationSettings,
    effectiveCover: String,
    backdropTargetUrl: String?,
    coverImageModel: Any,
    coverCache: com.omnitrack.app.data.cache.CoverCache?,
    dominantAccent: Color,
    vnSpoilerLevel: VnSpoilerLevel,
    vnNsfwFilterMode: VnNsfwFilterMode,
    hiddenRatingSources: Set<String>,
    episodeLayoutMode: com.omnitrack.app.data.preferences.EpisodeLayoutMode,
    episodeLayoutScale: Float,
    editionsSwitcherStyle: EditionsSwitcherStyle,
    customEditionLabels: Map<Long, String>,
    visibleSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    allCustomizedSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    hiddenSeasonsCount: Int,
    canCustomizeSeasons: Boolean,
    isReadingType: Boolean,
    isLightNovelVolumeMode: Boolean,
    entryProgressUnit: String? = null,
    fallbackSeriesCover: String?,
    localEpubFiles: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localBooksSettings: com.omnitrack.app.data.preferences.LocalBooksSettings,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    mergedEpisodeMeta: Map<Pair<Int, Int>, com.omnitrack.app.data.db.entity.EpisodeProgressEntity>,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity>,
    siblingSeasonEntities: Map<Int, MediaItemEntity>,
    crossMediumEditions: List<MediaItemEntity>,
    watchProviders: com.omnitrack.app.data.enrichment.WatchProviderBundle?,
    watchRegionPref: String,
    isLoadingWatchProviders: Boolean,
    awards: List<com.omnitrack.app.data.enrichment.AwardHonorItem>,
    isCommentsLoading: Boolean,
    sectionsReady: Boolean,
    animateHeroScroll: Boolean,
    detailScrollPx: () -> Float,
    detailStretchPx: () -> Float,
    lazyListState: androidx.compose.foundation.lazy.LazyListState,
    seriesUiState: com.omnitrack.app.ui.screens.detail.components.DetailSeriesUiState,
    modalState: DetailModalState,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    onSearchInDiscover: (String) -> Unit,
    onOpenAuthorOnTap: (String, String?) -> Unit,
    onLaunchManualEpubPicker: () -> Unit,
    onOpenBuiltInReader: (String, Long) -> Unit = { _, _ -> },
    onPushSheet: (DetailSheetTarget) -> Unit,
    onPushPreview: (RecommendationItem) -> Unit,
    onPushRelationPreview: (AnimeRelationItem) -> Unit,
    onPushLibraryEntry: (MediaItemEntity) -> Unit,
    onResetNavHistory: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val hasAuthenticBanner = hasAuthenticDetailBanner(item, effectiveCover, backdropTargetUrl)
    val effectiveDetailLayout = when {
        presentationSettings.detailsPagePresentation == DetailsPagePresentation.CENTERED_COVER -> DetailsPagePresentation.CENTERED_COVER
        presentationSettings.autoCenterCoverWhenNoBanner && !hasAuthenticBanner -> DetailsPagePresentation.CENTERED_COVER
        else -> presentationSettings.detailsPagePresentation
    }
    val jumpDensity = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(jumpDensity)
    val verticalJumpTopClearancePx = statusBarTopPx + with(jumpDensity) { 72.dp.roundToPx() }
    val promptCategoriesOnAdd by prefManager.promptCategoriesOnAdd.collectAsState(initial = true)
    val promptGroupOnAdd by prefManager.promptGroupOnAdd.collectAsState(initial = true)

    LazyColumn(
        state = lazyListState,
        modifier = Modifier.fillMaxSize()
    ) {
        detailTopHeaderItem(
            item = item,
            uiState = uiState,
            effectiveDetailLayout = effectiveDetailLayout,
            presentationSettings = presentationSettings,
            coverImageModel = coverImageModel,
            backdropTargetUrl = backdropTargetUrl,
            coverCache = coverCache,
            dominantAccent = dominantAccent,
            vnSpoilerLevel = vnSpoilerLevel,
            hiddenRatingSources = hiddenRatingSources,
            animateHeroScroll = animateHeroScroll,
            detailScrollPx = detailScrollPx,
            detailStretchPx = detailStretchPx,
            localEpubFiles = localEpubFiles,
            localBooksSettings = localBooksSettings,
            promptCategoriesOnAdd = promptCategoriesOnAdd,
            promptGroupOnAdd = promptGroupOnAdd,
            modalState = modalState,
            prefManager = prefManager,
            viewModel = viewModel,
            context = context,
            haptic = haptic,
            coroutineScope = coroutineScope,
            onSearchInDiscover = onSearchInDiscover,
            onOpenAuthorOnTap = onOpenAuthorOnTap,
            onLaunchManualEpubPicker = onLaunchManualEpubPicker,
            onOpenBuiltInReader = onOpenBuiltInReader,
            onPushSheet = onPushSheet,
            onResetNavHistory = onResetNavHistory
        )

        val enabledSections = uiState.sectionOrder.filter { it.isEnabled }
        enabledSections.forEach { sectionItem ->
            when (sectionItem.key) {
                DetailSectionKey.PERSONAL_NOTES,
                DetailSectionKey.AIRING_STATUS,
                DetailSectionKey.EPISODES -> {
                    detailTrackingSectionItem(
                        sectionKey = sectionItem.key,
                        item = item,
                        onOpenBuiltInReader = onOpenBuiltInReader,
                        uiState = uiState,
                        fanficAuxState = fanficAuxState,
                        vnSpoilerLevel = vnSpoilerLevel,
                        episodeLayoutMode = episodeLayoutMode,
                        episodeLayoutScale = episodeLayoutScale,
                        visibleSeasons = visibleSeasons,
                        allCustomizedSeasons = allCustomizedSeasons,
                        hiddenSeasonsCount = hiddenSeasonsCount,
                        canCustomizeSeasons = canCustomizeSeasons,
                        isReadingType = isReadingType,
                        isLightNovelVolumeMode = isLightNovelVolumeMode,
                        entryProgressUnit = entryProgressUnit,
                        effectiveBanner = backdropTargetUrl,
                        fallbackSeriesCover = fallbackSeriesCover,
                        mergedEpisodeMeta = mergedEpisodeMeta,
                        seasonMetaMap = seasonMetaMap,
                        siblingSeasonEntities = siblingSeasonEntities,
                        localEpubByVolumeNumber = localEpubByVolumeNumber,
                        localBooksSettings = localBooksSettings,
                        verticalJumpTopClearancePx = verticalJumpTopClearancePx,
                        lazyListState = lazyListState,
                        seriesUiState = seriesUiState,
                        modalState = modalState,
                        prefManager = prefManager,
                        viewModel = viewModel,
                        context = context,
                        coroutineScope = coroutineScope,
                        onPushSheet = onPushSheet,
                        onPushLibraryEntry = onPushLibraryEntry,
                        onBack = onBack
                    )
                }
                DetailSectionKey.ACHIEVEMENTS,
                DetailSectionKey.QUOTES,
                DetailSectionKey.SCREENSHOTS,
                DetailSectionKey.RELEASES,
                DetailSectionKey.EDITIONS,
                DetailSectionKey.FRANCHISE,
                DetailSectionKey.CAST -> {
                    detailMediaAndCreditsSectionItem(
                        sectionKey = sectionItem.key,
                        sectionsReady = sectionsReady,
                        item = item,
                        uiState = uiState,
                        vnSpoilerLevel = vnSpoilerLevel,
                        vnNsfwFilterMode = vnNsfwFilterMode,
                        isReadingType = isReadingType,
                        modalState = modalState,
                        viewModel = viewModel,
                        context = context,
                        haptic = haptic,
                        onOpenAuthorOnTap = onOpenAuthorOnTap,
                        onPushSheet = onPushSheet,
                        onPushPreview = onPushPreview,
                        onPushRelationPreview = onPushRelationPreview
                    )
                }
                else -> {
                    detailInfoAndCommunitySectionItem(
                        sectionKey = sectionItem.key,
                        sectionsReady = sectionsReady,
                        item = item,
                        uiState = uiState,
                        vnSpoilerLevel = vnSpoilerLevel,
                        vnNsfwFilterMode = vnNsfwFilterMode,
                        editionsSwitcherStyle = editionsSwitcherStyle,
                        customEditionLabels = customEditionLabels,
                        crossMediumEditions = crossMediumEditions,
                        watchProviders = watchProviders,
                        watchRegionPref = watchRegionPref,
                        isLoadingWatchProviders = isLoadingWatchProviders,
                        awards = awards,
                        isCommentsLoading = isCommentsLoading,
                        modalState = modalState,
                        prefManager = prefManager,
                        viewModel = viewModel,
                        haptic = haptic,
                        coroutineScope = coroutineScope,
                        onOpenAuthorOnTap = onOpenAuthorOnTap,
                        onPushSheet = onPushSheet,
                        onPushPreview = onPushPreview,
                        onPushLibraryEntry = onPushLibraryEntry
                    )
                }
            }
        }

        item(key = "bottom_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(48.dp))
        }
    }
}

