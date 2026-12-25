package com.omnitrack.app.ui.screens.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.blur
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.ComicFormat
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.BannerSizing
import com.omnitrack.app.data.preferences.DetailsPagePresentation
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import com.omnitrack.app.ui.components.AddToLibraryOrganizeSheet
import com.omnitrack.app.ui.components.ArtworkPickerBottomSheet
import com.omnitrack.app.ui.screens.detail.components.AuthorActionBottomSheet
import com.omnitrack.app.ui.components.BackgroundMode
import com.omnitrack.app.ui.components.ChapterStepper
import com.omnitrack.app.ui.components.CoverArtworkCacheKeys
import com.omnitrack.app.ui.components.CoverGlowBox
import com.omnitrack.app.ui.components.CustomEntryEditorSheet
import com.omnitrack.app.ui.components.EditorialTypographicCover
import com.omnitrack.app.ui.components.FanficTypographicCover
import com.omnitrack.app.ui.components.resolveEditorialCoverBadge
import com.omnitrack.app.ui.components.shouldUseEditorialCoverFallback
import com.omnitrack.app.ui.components.FanficWebViewSheet
import com.omnitrack.app.ui.components.FullScreenCoverViewerDialog
import com.omnitrack.app.ui.components.featherArtwork
import com.omnitrack.app.ui.components.focusedAlignment
import com.omnitrack.app.ui.components.prefetchArtworkBackdrop
import com.omnitrack.app.ui.components.prefetchBackdropFocus
import com.omnitrack.app.ui.components.rememberArtworkBackdrop
import com.omnitrack.app.ui.components.rememberBackdropFocusState
import com.omnitrack.app.ui.components.rememberCoverDominantColor
import com.omnitrack.app.ui.components.revealAlpha
import com.omnitrack.app.ui.components.shouldBlurFanficCover
import com.omnitrack.app.ui.screens.detail.components.CastMember
import com.omnitrack.app.ui.screens.detail.components.ChimanewProgressBottomSheet
import com.omnitrack.app.ui.screens.detail.components.ChimanewStatusBottomSheet
import com.omnitrack.app.ui.screens.detail.components.DetailCastSection
import com.omnitrack.app.ui.screens.detail.components.DetailCollectionSection
import com.omnitrack.app.ui.screens.detail.components.ComicCreatorCharacterSheet
import com.omnitrack.app.ui.screens.detail.components.DetailComicCreatorsCharactersSection
import com.omnitrack.app.ui.screens.detail.components.DetailComicTrackingSection
import com.omnitrack.app.ui.screens.detail.components.DetailFanficTrackingSection
import com.omnitrack.app.ui.screens.detail.components.DetailGeneralInfoSection
import com.omnitrack.app.ui.screens.detail.components.DetailExternalLinksSection
import com.omnitrack.app.ui.screens.detail.components.DetailGenresTagsSection
import com.omnitrack.app.ui.screens.detail.components.DetailNamesSynonymsSection
import com.omnitrack.app.ui.screens.detail.components.DetailNetworksSection
import com.omnitrack.app.ui.screens.detail.components.DetailPersonalNotesSection
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.preferences.CustomSeriesSeasonConfig
import com.omnitrack.app.ui.screens.detail.components.DetailSeriesDialogs
import com.omnitrack.app.ui.screens.detail.components.DetailShowDetailsSection
import com.omnitrack.app.ui.screens.detail.components.DetailTrailersSection
import com.omnitrack.app.ui.screens.detail.components.SeasonMergeCustomizeSheet
import com.omnitrack.app.ui.screens.detail.components.detailSeriesItems
import com.omnitrack.app.ui.screens.detail.components.rememberDetailSeriesState
import com.omnitrack.app.ui.screens.detail.components.MultiTrackerSheet
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany
import com.omnitrack.app.ui.screens.detail.components.NuvioRatingsRow
import com.omnitrack.app.ui.screens.detail.components.RatingBadgeData
import com.omnitrack.app.ui.screens.detail.components.collectRatingBadgesForEntry
import com.omnitrack.app.ui.screens.detail.components.ratingSourceDisplayName
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import com.omnitrack.app.ui.screens.detail.components.RecommendationsSection
import com.omnitrack.app.ui.screens.detail.components.ReviewsSection
import com.omnitrack.app.ui.screens.detail.components.UnifiedDiscussionSection
import com.omnitrack.app.ui.screens.detail.components.SeasonEpisodesSection
import com.omnitrack.app.ui.screens.detail.components.ScoreRatingSheet
import com.omnitrack.app.ui.screens.detail.components.statusColor
import android.widget.Toast
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.BookAuthorProfile
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.BookFormat
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.data.model.formatBookDuration
import com.omnitrack.app.data.model.parseVndbBbCodeSegments
import com.omnitrack.app.data.preferences.DetailSectionKey
import com.omnitrack.app.data.preferences.EditionsSwitcherStyle
import com.omnitrack.app.data.enrichment.AwardWinnerEntry
import com.omnitrack.app.ui.components.FormattedRichText
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import com.omnitrack.app.ui.components.heroScrollBackdropAlpha
import com.omnitrack.app.ui.components.heroScrollBackdropScale
import com.omnitrack.app.ui.components.heroStretchHeight
import com.omnitrack.app.ui.components.rememberHeroStretchState
import com.omnitrack.app.ui.screens.detail.components.AnimeCharacterSheet
import com.omnitrack.app.ui.screens.detail.components.AnimeStaffSheet
import com.omnitrack.app.ui.screens.detail.components.AuthorProfileBottomSheet
import com.omnitrack.app.ui.screens.detail.components.BookEntryDetailSheet
import com.omnitrack.app.ui.screens.detail.components.formatSmartRating
import com.omnitrack.app.ui.screens.detail.components.DetailBookAuthorSection
import com.omnitrack.app.ui.screens.detail.components.DetailBookEditionsSection
import com.omnitrack.app.ui.screens.detail.components.DetailBookGallerySection
import com.omnitrack.app.ui.screens.detail.components.DetailBookQuotesSection
import com.omnitrack.app.ui.screens.detail.components.DetailBookTrackingSection
import com.omnitrack.app.ui.screens.detail.components.DetailGameAchievementsSection
import com.omnitrack.app.ui.screens.detail.components.DetailGameGallerySection
import com.omnitrack.app.ui.screens.detail.components.DetailGameTrackingSection
import com.omnitrack.app.ui.screens.detail.components.DetailScreenshotsGallerySection
import com.omnitrack.app.ui.screens.detail.components.DetailVnReleasesSection
import com.omnitrack.app.ui.screens.detail.components.DetailVnRoutesSection
import com.omnitrack.app.ui.screens.detail.components.GameEntryDetailSheet
import com.omnitrack.app.ui.screens.detail.components.UserMediaListOverlay
import com.omnitrack.app.ui.screens.detail.components.UserProfileSheet
import com.omnitrack.app.ui.screens.detail.components.VnRouteDetailSheet
import com.omnitrack.app.ui.screens.detail.components.VolumeChapterDetailSheet
import com.omnitrack.app.ui.screens.detail.components.DetailAiringStatusLine
import com.omnitrack.app.ui.screens.detail.components.DetailAnimeCastSection
import com.omnitrack.app.ui.screens.detail.components.DetailAnimeStaffSection
import com.omnitrack.app.ui.screens.detail.components.DetailAwardsSection
import com.omnitrack.app.ui.screens.detail.components.DetailFranchiseSection
import com.omnitrack.app.ui.screens.detail.components.DetailWhereToWatchSection
import com.omnitrack.app.ui.screens.detail.components.AwardWinnersBrowserSheet
import com.omnitrack.app.ui.screens.detail.components.CrossMediumEditionsSection
import com.omnitrack.app.ui.screens.detail.components.LinkCrossMediumEditionSheet
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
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

private sealed class DetailNavStep {
    data class Sheet(val target: DetailSheetTarget) : DetailNavStep()
    data class Preview(val token: Long) : DetailNavStep()
    data class LibraryEntry(val previousItem: MediaItemEntity) : DetailNavStep()
}

private fun formatReadablePlatformBadge(raw: String?): String? {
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
private class DetailModalState {
    var pendingOrganizeAdded by mutableStateOf<Pair<Long, String>?>(null)
    var showMoveToGroupSheet by mutableStateOf(false)
    var authorActionTarget by mutableStateOf<Triple<String, String?, (() -> Unit)?>?>(null)
    var showVnPlaytimeDialog by mutableStateOf(false)
    var activeFanficWebView by mutableStateOf<Triple<String, com.omnitrack.app.data.model.FanficSite, com.omnitrack.app.data.db.entity.FanficChapterEntity?>?>(null)
    var showLinkOnlineMetadataSheet by mutableStateOf(false)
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
                        coroutineScope.launch { lazyListState.scrollToItem(restoredOffset.first, restoredOffset.second) }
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
                            coroutineScope.launch { lazyListState.scrollToItem(restoredOffset.first, restoredOffset.second) }
                        }
                        false
                    }
                }
                is DetailNavStep.LibraryEntry -> {
                    viewModel.switchToCrossMediumEdition(step.previousItem)
                    val restoredOffset = viewModel.popScrollOffset()
                    if (restoredOffset != null) {
                        coroutineScope.launch { lazyListState.scrollToItem(restoredOffset.first, restoredOffset.second) }
                    } else {
                        coroutineScope.launch { lazyListState.scrollToItem(0) }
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
                    coroutineScope.launch { lazyListState.scrollToItem(restoredOffset.first, restoredOffset.second) }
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

    LaunchedEffect(item?.id) {
        val switchedEntry = gestureBaseItemId != null && item?.id != gestureBaseItemId
        gestureBaseItemId = item?.id
        if (!isHorizontalDragging) {
            animatableOffsetX.snapTo(0f)
        }
        pullDownY.snapTo(0f)
        if (switchedEntry && !isAtTopOfList()) {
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
                    showExternalLaunchButton = showExternalLaunchButton
                )
            }
        }

        // 2. NEXT SIBLING PREVIEW (Slides in from the right when user drags left)
        if (uiState.hasNextEntry && activeNextPreview != null && showNextPreview) {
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
                    showExternalLaunchButton = showExternalLaunchButton
                )
            }
        }

        // 3. CURRENT ACTIVE ENTRY
        val latestHasPrev by rememberUpdatedState(uiState.hasPreviousEntry)
        val latestHasNext by rememberUpdatedState(uiState.hasNextEntry)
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
                    revealKey = revealGeneration
                )
            ) {
            // Background presentation layer
            when (presentationSettings.fallbackBackgroundStyle) {
                FallbackBackgroundStyle.CINEMATIC_BLUR -> {
                    ArtworkBackdrop(
                        image = backdropBitmap,
                        modifier = Modifier.fillMaxSize()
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
        }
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

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.detailTopHeaderItem(
    item: MediaItemEntity,
    uiState: DetailUiState,
    effectiveDetailLayout: DetailsPagePresentation,
    presentationSettings: PresentationSettings,
    coverImageModel: Any,
    backdropTargetUrl: String?,
    coverCache: com.omnitrack.app.data.cache.CoverCache?,
    dominantAccent: Color,
    vnSpoilerLevel: VnSpoilerLevel,
    hiddenRatingSources: Set<String>,
    animateHeroScroll: Boolean,
    detailScrollPx: () -> Float,
    detailStretchPx: () -> Float,
    localEpubFiles: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localBooksSettings: com.omnitrack.app.data.preferences.LocalBooksSettings,
    promptCategoriesOnAdd: Boolean,
    promptGroupOnAdd: Boolean,
    modalState: DetailModalState,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    context: Context,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    onSearchInDiscover: (String) -> Unit,
    onOpenAuthorOnTap: (String, String?) -> Unit,
    onLaunchManualEpubPicker: () -> Unit,
    onOpenBuiltInReader: (String, Long) -> Unit = { _, _ -> },
    onPushSheet: (DetailSheetTarget) -> Unit,
    onResetNavHistory: () -> Unit
) {
    item(key = "detail_top_header", contentType = "top_header") {
        Column(modifier = Modifier.fillMaxWidth()) {
            when (effectiveDetailLayout) {
                DetailsPagePresentation.CENTERED_COVER -> {
                    val bookAuthorProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                    val authorProfileOpener: (String) -> (() -> Unit)? = { name ->
                        when {
                            bookAuthorProfile != null && (name.equals(bookAuthorProfile.name, ignoreCase = true) || name.equals(item.bookAuthor, ignoreCase = true)) -> {
                                { onPushSheet(DetailSheetTarget.BookAuthor(bookAuthorProfile)) }
                            }
                            item.mediaType != MediaType.VISUAL_NOVEL -> {
                                uiState.animeStaff.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { staff ->
                                    { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                }
                            }
                            else -> null
                        }
                    }
                    DetailCenteredCoverHeroSection(
                        item = item,
                        coverImageModel = coverImageModel,
                        novelDetailMeta = uiState.novelDetailMeta,
                        vnDetailMeta = uiState.vnDetailMeta,
                        gameDetailMeta = uiState.gameDetailMeta,
                        bookDetailMeta = uiState.bookDetailMeta,
                        comicDetailMeta = uiState.comicDetailMeta,
                        hiddenRatingSources = hiddenRatingSources,
                        onLongPressRatingBadge = { modalState.pendingHideRatingBadge = it },
                        showInlineOptionsButton = false,
                        onCoverClick = { modalState.showFullScreenCover = true },
                        onCoverLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showArtworkPicker = true
                        },
                        onToggleTitle = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showTitleActionSheet = true
                        },
                        onSearchInDiscover = onSearchInDiscover,
                        onAuthorClick = { authorName -> onOpenAuthorOnTap(authorName, item.mediaType.displayName) },
                        onAuthorLongClick = { authorName ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val clean = authorName.removePrefix("by ").trim()
                            modalState.authorActionTarget = Triple(clean, item.mediaType.displayName, authorProfileOpener(clean))
                        },
                        onOptionsClick = { modalState.showOptionsMenu = true },
                        onEditProgress = {
                            if (item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME) {
                                modalState.showVnPlaytimeDialog = true
                            } else {
                                modalState.showProgressEditSheet = true
                            }
                        },
                        onEditStatus = { modalState.showStatusPickerSheet = true },
                        onEditScore = { modalState.showScoreRatingSheet = true },
                        onOpenTrackers = { modalState.showMultiTrackerSheet = true },
                        isPreviewMode = uiState.isPreviewMode,
                        onAddToLibrary = {
                            onResetNavHistory()
                            viewModel.addToLibrary(item) { newId ->
                                if (promptCategoriesOnAdd || promptGroupOnAdd) {
                                    modalState.pendingOrganizeAdded = newId to item.title
                                }
                            }
                        }
                    )
                }
                DetailsPagePresentation.HERO -> {
                    DetailHeroHeaderSection(
                        item = item,
                        backdropTargetUrl = backdropTargetUrl,
                        bannerSizing = presentationSettings.bannerSizing,
                        bannerBlurDp = presentationSettings.resolveBannerBlurDp(item.mediaType),
                        englishTitle = uiState.englishTitle,
                        romajiTitle = uiState.romajiTitle,
                        heroClearLogoUrl = uiState.heroClearLogoUrl,
                        novelDetailMeta = uiState.novelDetailMeta,
                        vnDetailMeta = uiState.vnDetailMeta,
                        gameDetailMeta = uiState.gameDetailMeta,
                        bookDetailMeta = uiState.bookDetailMeta,
                        comicDetailMeta = uiState.comicDetailMeta,
                        hiddenRatingSources = hiddenRatingSources,
                        onLongPressRatingBadge = { modalState.pendingHideRatingBadge = it },
                        scrollOffsetPx = detailScrollPx,
                        stretchPx = detailStretchPx,
                        animateOnScroll = animateHeroScroll,
                        showInlineOptionsButton = false,
                        onToggleTitle = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showTitleActionSheet = true
                        },
                        onSearchInDiscover = onSearchInDiscover,
                        onAuthorClick = { authorName -> onOpenAuthorOnTap(authorName, item.mediaType.displayName) },
                        onAuthorLongClick = { authorName ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val clean = authorName.removePrefix("by ").trim()
                            val bookProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                            val opener: (() -> Unit)? = when {
                                bookProfile != null && (clean.equals(bookProfile.name, ignoreCase = true) || clean.equals(item.bookAuthor, ignoreCase = true)) -> {
                                    { onPushSheet(DetailSheetTarget.BookAuthor(bookProfile)) }
                                }
                                item.mediaType != MediaType.VISUAL_NOVEL -> {
                                    uiState.animeStaff.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { staff ->
                                        { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                    }
                                }
                                else -> null
                            }
                            modalState.authorActionTarget = Triple(clean, item.mediaType.displayName, opener)
                        },
                        onOptionsClick = { modalState.showOptionsMenu = true },
                        onEditProgress = {
                            if (item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME) {
                                modalState.showVnPlaytimeDialog = true
                            } else {
                                modalState.showProgressEditSheet = true
                            }
                        },
                        onEditStatus = { modalState.showStatusPickerSheet = true },
                        onEditScore = { modalState.showScoreRatingSheet = true },
                        onOpenTrackers = { modalState.showMultiTrackerSheet = true },
                        isPreviewMode = uiState.isPreviewMode,
                        onAddToLibrary = {
                            onResetNavHistory()
                            viewModel.addToLibrary(item) { newId ->
                                if (promptCategoriesOnAdd || promptGroupOnAdd) {
                                    modalState.pendingOrganizeAdded = newId to item.title
                                }
                            }
                        }
                    )
                }
                DetailsPagePresentation.CLASSIC -> {
                    DetailClassicHeaderSection(
                        item = item,
                        coverImageModel = coverImageModel,
                        backdropTargetUrl = backdropTargetUrl,
                        bannerBlurDp = presentationSettings.resolveBannerBlurDp(item.mediaType),
                        englishTitle = uiState.englishTitle,
                        romajiTitle = uiState.romajiTitle,
                        heroClearLogoUrl = uiState.heroClearLogoUrl,
                        novelDetailMeta = uiState.novelDetailMeta,
                        vnDetailMeta = uiState.vnDetailMeta,
                        gameDetailMeta = uiState.gameDetailMeta,
                        bookDetailMeta = uiState.bookDetailMeta,
                        comicDetailMeta = uiState.comicDetailMeta,
                        hiddenRatingSources = hiddenRatingSources,
                        onLongPressRatingBadge = { modalState.pendingHideRatingBadge = it },
                        scrollOffsetPx = detailScrollPx,
                        stretchPx = detailStretchPx,
                        animateOnScroll = animateHeroScroll,
                        onToggleTitle = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showTitleActionSheet = true
                        },
                        onSearchInDiscover = onSearchInDiscover,
                        onAuthorClick = { authorName -> onOpenAuthorOnTap(authorName, item.mediaType.displayName) },
                        onAuthorLongClick = { authorName ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val clean = authorName.removePrefix("by ").trim()
                            val bookProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                            val opener: (() -> Unit)? = when {
                                bookProfile != null && (clean.equals(bookProfile.name, ignoreCase = true) || clean.equals(item.bookAuthor, ignoreCase = true)) -> {
                                    { onPushSheet(DetailSheetTarget.BookAuthor(bookProfile)) }
                                }
                                item.mediaType != MediaType.VISUAL_NOVEL -> {
                                    uiState.animeStaff.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { staff ->
                                        { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                    }
                                }
                                else -> null
                            }
                            modalState.authorActionTarget = Triple(clean, item.mediaType.displayName, opener)
                        },
                        onCoverClick = { modalState.showFullScreenCover = true },
                        onCoverLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showArtworkPicker = true
                        },
                        onCoverLoaded = { url ->
                            if (coverCache != null) {
                                val diskCache = coil3.SingletonImageLoader.get(context).diskCache
                                coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    coverCache.promoteFromDiskCache(url, diskCache)
                                }
                            }
                        },
                        onOptionsClick = { modalState.showOptionsMenu = true },
                        onEditProgress = {
                            if (item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME) {
                                modalState.showVnPlaytimeDialog = true
                            } else {
                                modalState.showProgressEditSheet = true
                            }
                        },
                        onEditStatus = { modalState.showStatusPickerSheet = true },
                        onEditScore = { modalState.showScoreRatingSheet = true },
                        onOpenTrackers = { modalState.showMultiTrackerSheet = true },
                        isPreviewMode = uiState.isPreviewMode,
                        onAddToLibrary = {
                            onResetNavHistory()
                            viewModel.addToLibrary(item) { newId ->
                                if (promptCategoriesOnAdd || promptGroupOnAdd) {
                                    modalState.pendingOrganizeAdded = newId to item.title
                                }
                            }
                        }
                    )
                }
            }

            val hasProgressControls = !uiState.isPreviewMode && item.mediaType == MediaType.MOVIE
            val hasBackdrop = backdropTargetUrl != null && effectiveDetailLayout != DetailsPagePresentation.CENTERED_COVER
            if (hasProgressControls) {
                Spacer(modifier = Modifier.height(if (hasBackdrop) (-10).dp else 4.dp))
                DetailProgressSection(
                    item = item,
                    onUpdateProgress = { viewModel.updateProgress(it) },
                    onUpdatePlaytime = { viewModel.updatePlaytime(it) },
                    onTogglePlatform = { viewModel.togglePlatform(it) },
                    onUpdateStatus = { viewModel.updateStatus(it) }
                )
                Spacer(modifier = Modifier.height(4.dp))
            } else {
                Spacer(modifier = Modifier.height(if (hasBackdrop) 4.dp else 8.dp))
            }

            val showExternalLaunchButton by prefManager.showExternalLaunchButton.collectAsState(initial = false)
            val readerThemeSettings by prefManager.readerThemeSettings.collectAsState(
                initial = PreferenceManager.cachedReaderThemeSettings
            )
            val watchedVolSetForLaunch = remember(uiState.watchedEpisodes) {
                uiState.watchedEpisodes.map { it.second }.toSet()
            }
            val resolvedLaunch = remember(
                item,
                localEpubFiles,
                watchedVolSetForLaunch,
                readerThemeSettings.useBuiltInReaderByDefault,
                showExternalLaunchButton
            ) {
                ExternalAppLauncher.resolveDetailLaunchAction(
                    context = context,
                    item = item,
                    localEpubFiles = localEpubFiles,
                    watchedVolumes = watchedVolSetForLaunch,
                    useBuiltInReaderByDefault = readerThemeSettings.useBuiltInReaderByDefault,
                    showExternalLaunchButton = showExternalLaunchButton
                )
            }
            val primaryLocalEpubUri = resolvedLaunch?.primaryLocalEpubUri
            val isBuiltInEpubLaunch = resolvedLaunch?.isBuiltInEpubLaunch == true
            val launchAction = resolvedLaunch?.action
            if (launchAction != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 8.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .combinedClickable(
                                onClick = {
                                    if (isBuiltInEpubLaunch && primaryLocalEpubUri != null) {
                                        onOpenBuiltInReader(primaryLocalEpubUri, item.id)
                                        return@combinedClickable
                                    }
                                    if (launchAction.kind == ExternalAppLauncher.LaunchKind.CHIMANEW) {
                                        coroutineScope.launch {
                                            if (item.chimanewMangaId == null) {
                                                val copies = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    com.omnitrack.app.data.chimanew.ChimanewBridgeManager
                                                        .getDuplicateCopiesForMedia(context, item.id)
                                                }
                                                if (copies.size > 1) {
                                                    modalState.chimanewDuplicateCopies = copies
                                                    return@launch
                                                }
                                            }
                                            val ok = ExternalAppLauncher.launchInChimanewAsync(
                                                context = context,
                                                item = item,
                                                onResolvedMangaId = { resolvedId ->
                                                    viewModel.rememberChimanewMangaId(resolvedId)
                                                }
                                            )
                                            if (!ok) {
                                                Toast.makeText(context, "Could not open ${launchAction.label}", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        return@combinedClickable
                                    }
                                    val ok = if ((launchAction.kind == ExternalAppLauncher.LaunchKind.MOON_READER ||
                                            launchAction.kind == ExternalAppLauncher.LaunchKind.EPUB_CHOOSER) &&
                                        primaryLocalEpubUri != null
                                    ) {
                                        ExternalAppLauncher.launchEpubUri(
                                            context = context,
                                            uriString = primaryLocalEpubUri,
                                            preferMoonReader = localBooksSettings.preferMoonReader,
                                            mediaId = item.id
                                        )
                                    } else {
                                        ExternalAppLauncher.launch(context, item, launchAction.kind)
                                    }
                                    if (!ok) {
                                        Toast.makeText(context, "Could not open ${launchAction.label}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onLongClick = {
                                    if (isBuiltInEpubLaunch && primaryLocalEpubUri != null) {
                                        val ok = ExternalAppLauncher.launchEpubUri(
                                            context = context,
                                            uriString = primaryLocalEpubUri,
                                            preferMoonReader = localBooksSettings.preferMoonReader,
                                            mediaId = item.id
                                        )
                                        if (!ok) {
                                            Toast.makeText(context, "Could not open external reader", Toast.LENGTH_SHORT).show()
                                        }
                                    } else if (launchAction.kind == ExternalAppLauncher.LaunchKind.CHIMANEW) {
                                        val copies = com.omnitrack.app.data.chimanew.ChimanewBridgeManager
                                            .getDuplicateCopiesForMedia(context, item.id)
                                        if (copies.isNotEmpty()) {
                                            modalState.chimanewDuplicateCopies = copies
                                        } else if (item.chimanewMangaId != null) {
                                            viewModel.clearRememberedChimanewMangaId()
                                            Toast.makeText(context, "Cleared remembered Chimanew source", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            )
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            imageVector = when (launchAction.kind) {
                                ExternalAppLauncher.LaunchKind.NUVIO -> Icons.Default.PlayArrow
                                else -> Icons.Default.AutoStories
                            },
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = launchAction.label,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (!item.synopsis.isNullOrBlank()) {
                DetailSynopsisSection(
                    synopsis = item.synopsis,
                    dominantAccent = dominantAccent,
                    isVisualNovel = item.mediaType == MediaType.VISUAL_NOVEL,
                    vnSpoilerLevel = vnSpoilerLevel
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            if (localEpubFiles.isNotEmpty() ||
                (!uiState.isPreviewMode && (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.BOOK || item.mediaType == MediaType.FANFICTION))
            ) {
                val hasOnlineMeta = item.anilistId != null ||
                    item.malId != null ||
                    !item.hardcoverId.isNullOrBlank() ||
                    !item.openLibraryId.isNullOrBlank() ||
                    !item.fanficSourceUrl.isNullOrBlank()
                val watchedVolSet = remember(uiState.watchedEpisodes) {
                    uiState.watchedEpisodes.map { it.second }.toSet()
                }
                val pinnedSubfolderGroupsMap by prefManager.pinnedSubfolderGroups.collectAsState(
                    initial = PreferenceManager.cachedPinnedSubfolderGroups
                )
                com.omnitrack.app.ui.screens.detail.components.DetailLocalEpubSection(
                    epubs = localEpubFiles,
                    hasOnlineMetadata = hasOnlineMeta,
                    showOnlineLinkButton = item.mediaType != MediaType.FANFICTION,
                    watchedVolumes = watchedVolSet,
                    onOpenEpub = { epub ->
                        viewModel.rememberLastOpenedLocalEpub(epub.uri)
                        if (readerThemeSettings.useBuiltInReaderByDefault) {
                            onOpenBuiltInReader(epub.uri, item.id)
                        } else {
                            val ok = ExternalAppLauncher.launchEpubUri(
                                context = context,
                                uriString = epub.uri,
                                preferMoonReader = localBooksSettings.preferMoonReader,
                                mediaId = item.id
                            )
                            if (!ok) {
                                Toast.makeText(context, "Could not open EPUB file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    pinnedGroups = pinnedSubfolderGroupsMap[item.id].orEmpty(),
                    onTogglePinEpub = { epub ->
                        coroutineScope.launch {
                            (context.applicationContext as com.omnitrack.app.OmniTrackApplication).repository.updateLocalEpubPinState(epub.uri, !epub.isPinned)
                        }
                    },
                    onTogglePinGroup = { groupName ->
                        coroutineScope.launch {
                            prefManager.togglePinnedSubfolderGroup(item.id, groupName)
                        }
                    },
                    onAddManualEpubs = onLaunchManualEpubPicker,
                    onRenameEpub = { epub, newLabel -> viewModel.updateLocalEpubVolumeLabel(epub.uri, newLabel) },
                    onUnlinkEpub = { epub -> viewModel.unlinkLocalEpub(epub.uri) },
                    onLinkOnlineMetadata = { modalState.showLinkOnlineMetadataSheet = true },
                    onUnlinkOnlineMetadata = {
                        viewModel.unlinkOnlineMetadataFromLocalEpub {
                            Toast.makeText(context, "Unlinked online metadata", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onToggleEpubRead = { idx, epub, markRead -> viewModel.toggleLocalEpubReadState(idx, epub, markRead) },
                    onReorderEpubs = { orderedUris -> viewModel.reorderLocalEpubs(orderedUris) },
                    onLoadMoveTargets = { viewModel.getLocalEpubMoveTargets() },
                    onMoveEpubToEntry = { epub, targetId ->
                        viewModel.moveLocalEpubToMedia(epub.uri, targetId) { targetTitle ->
                            Toast.makeText(context, "Moved to $targetTitle", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }

            val gameStoryline = uiState.gameDetailMeta.storyline?.takeIf { it.isNotBlank() }
            if (item.mediaType == MediaType.GAME && gameStoryline != null) {
                var showStoryline by remember(item.id, gameStoryline) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (showStoryline) "Hide Storyline ▴" else "Show Storyline ▾",
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { showStoryline = !showStoryline }
                            .padding(vertical = 2.dp)
                    )
                    if (showStoryline) {
                        Text(
                            text = gameStoryline,
                            color = TextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

private fun LazyListScope.detailTrackingSectionItem(
    sectionKey: DetailSectionKey,
    item: MediaItemEntity,
    onOpenBuiltInReader: (String, Long) -> Unit = { _, _ -> },
    uiState: DetailUiState,
    fanficAuxState: FanficDetailAuxState,
    vnSpoilerLevel: VnSpoilerLevel,
    episodeLayoutMode: com.omnitrack.app.data.preferences.EpisodeLayoutMode,
    episodeLayoutScale: Float,
    visibleSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    allCustomizedSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    hiddenSeasonsCount: Int,
    canCustomizeSeasons: Boolean,
    isReadingType: Boolean,
    isLightNovelVolumeMode: Boolean,
    entryProgressUnit: String? = null,
    effectiveBanner: String?,
    fallbackSeriesCover: String?,
    mergedEpisodeMeta: Map<Pair<Int, Int>, com.omnitrack.app.data.db.entity.EpisodeProgressEntity>,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity>,
    siblingSeasonEntities: Map<Int, MediaItemEntity>,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localBooksSettings: com.omnitrack.app.data.preferences.LocalBooksSettings,
    verticalJumpTopClearancePx: Int,
    lazyListState: androidx.compose.foundation.lazy.LazyListState,
    seriesUiState: com.omnitrack.app.ui.screens.detail.components.DetailSeriesUiState,
    modalState: DetailModalState,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    context: Context,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    onPushSheet: (DetailSheetTarget) -> Unit,
    onPushLibraryEntry: (MediaItemEntity) -> Unit,
    onBack: () -> Unit
) {
    when (sectionKey) {
        DetailSectionKey.PERSONAL_NOTES -> {
            item(key = "section_personal_notes", contentType = "personal_notes") {
                DetailPersonalNotesSection(
                    item = item,
                    onUpdatePersonalLog = { notes, isFav, started, finished, rewatch ->
                        viewModel.updatePersonalLog(notes, isFav, started, finished, rewatch)
                    },
                    onOpenTrackingStudio = { modalState.showMultiTrackerSheet = true },
                    modifier = Modifier.padding(bottom = 18.dp)
                )
            }
        }
        DetailSectionKey.AIRING_STATUS -> {
            val airing = uiState.animeAiring
            if (airing != null) {
                item(key = "section_airing_status", contentType = "airing_status") {
                    DetailAiringStatusLine(
                        schedule = airing,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                }
            }
        }
        DetailSectionKey.EPISODES -> {
            if (item.mediaType == MediaType.VISUAL_NOVEL) {
                item(key = "section_vn_routes", contentType = "vn_routes") {
                    Column {
                        DetailVnRoutesSection(
                            item = item,
                            vnMeta = uiState.vnDetailMeta,
                            routes = uiState.vnRoutes,
                            spoilerLevel = vnSpoilerLevel,
                            onStepPlaytime = { viewModel.stepVnPlaytime(it) },
                            onSetExactPlaytime = { viewModel.setVnPlaytimeExact(it) },
                            onToggleRouteCompleted = { viewModel.toggleVnRouteCompleted(it) },
                            onAddCustomRoute = { name, type, hours, spoiler, photo ->
                                viewModel.addCustomVnRoute(name, type, hours, spoiler, photo)
                            },
                            onUpdateRoutePhoto = { route, photo ->
                                viewModel.saveVnRouteDetails(
                                    route.copy(
                                        characterImageUrl = photo.imageUrl,
                                        imageFocalX = photo.focalX,
                                        imageFocalY = photo.focalY,
                                        imageZoom = photo.zoom
                                    )
                                )
                            },
                            onOpenRouteDetail = { route -> onPushSheet(DetailSheetTarget.VnRoute(route.id)) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (item.mediaType == MediaType.GAME) {
                item(key = "section_game_tracking", contentType = "game_tracking") {
                    Column {
                        DetailGameTrackingSection(
                            item = item,
                            gameMeta = uiState.gameDetailMeta,
                            entries = uiState.gameEntries,
                            onStepPlaytime = { viewModel.stepGamePlaytime(it) },
                            onSetExactPlaytime = { viewModel.setGamePlaytimeExact(it) },
                            onSelectCompletionTier = { viewModel.updateGameCompletionTier(it) },
                            onTogglePlatform = { viewModel.togglePlatform(it) },
                            onToggleEntryCompleted = { viewModel.toggleGameEntryCompleted(it) },
                            onAddCustomEntry = { name, type -> viewModel.addCustomGameEntry(name, type) },
                            onOpenEntryDetail = { entry -> onPushSheet(DetailSheetTarget.GameEntry(entry.id)) },
                            onSyncSteam = {
                                viewModel.syncSteamForCurrentGame { msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (item.mediaType == MediaType.BOOK) {
                item(key = "section_book_tracking", contentType = "book_tracking") {
                    Column {
                        DetailBookTrackingSection(
                            item = item,
                            bookDetailMeta = uiState.bookDetailMeta,
                            entries = uiState.bookEntries,
                            onStepProgress = { viewModel.stepBookProgress(it) },
                            onSetProgressExact = { valNum, totOpt -> viewModel.setBookProgressExact(valNum, totOpt) },
                            onSwitchMode = { viewModel.switchBookTrackingMode(it) },
                            onUpdateFormat = { viewModel.updateBookFormat(it) },
                            onUpdateAudioMinutes = { curM, totM -> viewModel.updateBookAudioMinutes(curM, totM) },
                            onToggleEntryCompleted = { viewModel.toggleBookEntryCompleted(it) },
                            onAddEntry = { name, type -> viewModel.addCustomBookEntry(name, type) },
                            onOpenEntryDetail = { entry -> onPushSheet(DetailSheetTarget.BookEntry(entry.id)) },
                            progressUnitOverride = entryProgressUnit,
                            onSelectProgressUnit = if (item.id > 0L) {
                                { unit -> coroutineScope.launch { prefManager.setEntryProgressUnit(item.id, unit) } }
                            } else null
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (item.mediaType == MediaType.COMIC) {
                item(key = "section_comic_tracking", contentType = "comic_tracking") {
                    Column {
                        DetailComicTrackingSection(
                            item = item,
                            comicDetailMeta = uiState.comicDetailMeta,
                            issues = uiState.comicIssues,
                            onStepProgress = { viewModel.stepComicProgress(it) },
                            onSetProgressExact = { curVal, totOpt -> viewModel.setComicProgressExact(curVal, totOpt) },
                            onSwitchMode = { viewModel.switchComicTrackingMode(it) },
                            onUpdateFormat = { viewModel.updateComicFormat(it) },
                            onToggleIssueRead = { viewModel.toggleComicIssueRead(it) },
                            onAddCustomIssue = { num, ttl, typ, arc -> viewModel.addCustomComicIssue(num, ttl, typ, arc) },
                            onDeleteIssue = { viewModel.deleteComicIssue(it) },
                            onSeedIssues = { count -> viewModel.seedComicIssuesRange(count) },
                            episodeLayoutMode = episodeLayoutMode,
                            onCycleLayoutMode = {
                                val nextMode = if (episodeLayoutMode == com.omnitrack.app.data.preferences.EpisodeLayoutMode.TEXT_ONLY) {
                                    com.omnitrack.app.data.preferences.EpisodeLayoutMode.LIST
                                } else {
                                    com.omnitrack.app.data.preferences.EpisodeLayoutMode.TEXT_ONLY
                                }
                                coroutineScope.launch {
                                    if (item.id > 0L) {
                                        prefManager.setEntryEpisodeLayoutMode(item.id, nextMode)
                                    } else {
                                        prefManager.setCategoryEpisodeLayoutMode(item.mediaType.name, nextMode)
                                    }
                                }
                            },
                            onResetLayoutMode = if (item.id > 0L) {
                                {
                                    coroutineScope.launch {
                                        prefManager.setEntryEpisodeLayoutMode(item.id, null)
                                        Toast.makeText(context, "Reset to category default layout", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            } else null
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (item.mediaType == MediaType.FANFICTION ||
                (item.mediaType == MediaType.NOVEL && !item.fanficSourceUrl.isNullOrBlank())
            ) {
                item(key = "section_fanfic_tracking", contentType = "fanfic_tracking") {
                    val effectiveChapters = if (item.id > 0L) uiState.fanficChapters else fanficAuxState.previewChapters
                    Column {
                        DetailFanficTrackingSection(
                            item = item,
                            chapters = effectiveChapters,
                            isCheckingUpdates = fanficAuxState.isCheckingUpdates,
                            updateBannerMessage = fanficAuxState.updateMessage,
                            onCheckUpdates = { viewModel.checkFanficUpdates() },
                            onLinkMirrorUrl = { viewModel.linkFanficMirrorUrl(it) },
                            onRemoveMirror = { viewModel.removeFanficMirror(it) },
                            onToggleChapterRead = { viewModel.toggleFanficChapterRead(it) },
                            onToggleSingleChapterRead = { viewModel.toggleSingleFanficChapterRead(it) },
                            onMarkReadUpTo = { viewModel.markFanficChaptersReadUpTo(it) },
                            onMarkAllChaptersRead = { viewModel.markAllFanficChaptersRead(it) },
                            onToggleChapterBookmark = { viewModel.toggleFanficChapterBookmark(it) },
                            onUpdateChapterNote = { ch, note, rating -> viewModel.updateFanficChapterNote(ch, note, rating) },
                            onUpdateQuickMetadata = { cur, tot, wc, auth, fan, rat, st ->
                                viewModel.updateFanficQuickMetadata(cur, tot, wc, auth, fan, rat, st)
                            },
                            onTagClick = { tag ->
                                com.omnitrack.app.data.model.FanficTagFilterBus.emitTag(tag)
                                onBack()
                            },
                            onAddManualChapter = { num, title, cat, url -> viewModel.addManualFanficChapter(num, title, cat, url) },
                            onDeleteChapter = { viewModel.deleteFanficChapter(it) },
                            onStepProgress = { viewModel.stepFanficProgress(it) },
                            onUpdateWorkStatus = { viewModel.updateFanficWorkStatus(it) },
                            onOpenChapterInWebView = { url, site, ch ->
                                modalState.activeFanficWebView = Triple(url, site, ch)
                            },
                            onOpenExternalUrl = { url ->
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            },
                            onSearchFandomArt = { modalState.showArtworkPicker = true }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (
                item.mediaType == MediaType.SHOW ||
                item.mediaType == MediaType.ANIME ||
                item.mediaType == MediaType.MANGA ||
                item.mediaType == MediaType.NOVEL ||
                (item.mediaType == MediaType.MOVIE && allCustomizedSeasons.isNotEmpty())
            ) {
                detailSeriesItems(
                    seriesState = seriesUiState,
                    seasons = visibleSeasons,
                    episodes = uiState.realEpisodes,
                    episodesBySeason = uiState.episodesBySeason,
                    watchedEpisodes = uiState.watchedEpisodes,
                    selectedSeasonNumber = uiState.selectedSeasonNumber,
                    fallbackBackdropUrl = effectiveBanner,
                    fallbackCoverUrl = fallbackSeriesCover,
                    layoutScale = episodeLayoutScale,
                    onSeasonViewModeChanged = { next -> coroutineScope.launch { prefManager.updateSeasonViewMode(next) } },
                    onLayoutModeChanged = { next ->
                        coroutineScope.launch {
                            if (item.id > 0L) {
                                prefManager.setEntryEpisodeLayoutMode(item.id, next)
                            } else {
                                prefManager.setCategoryEpisodeLayoutMode(item.mediaType.name, next)
                            }
                        }
                    },
                    onResetLayoutToCategoryDefault = if (item.id > 0L) {
                        {
                            coroutineScope.launch {
                                prefManager.setEntryEpisodeLayoutMode(item.id, null)
                                Toast.makeText(context, "Reset to category default layout", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else null,
                    onSelectProgressUnit = if (item.mediaType == MediaType.NOVEL && item.id > 0L) {
                        { unitKey ->
                            coroutineScope.launch { prefManager.setEntryProgressUnit(item.id, unitKey) }
                        }
                    } else null,
                    onSelectSeason = { viewModel.selectSeason(it) },
                    onToggleEpisodeWatched = { viewModel.toggleEpisodeWatched(it) },
                    onToggleSeasonWatched = { viewModel.toggleSeasonWatched(it) },
                    onOpenEpisodeDetail = { ep ->
                        onPushSheet(DetailSheetTarget.VolumeChapterDetail(ep.seasonNumber, ep.episodeNumber))
                    },
                    episodeMetaMap = mergedEpisodeMeta,
                    seasonMetaMap = seasonMetaMap,
                    isFillerSkipEnabled = uiState.isFillerSkipEnabled,
                    onToggleSkipFillers = { viewModel.toggleSkipFillers() },
                    isMangaMode = isReadingType,
                    isMangaSeasonGrouped = uiState.isMangaSeasonGrouped,
                    isLightNovelVolumeMode = isLightNovelVolumeMode,
                    currentTotalProgress = item.currentProgress.toInt(),
                    onStepProgress = if (isReadingType) {
                        { delta -> viewModel.stepChapterProgress(delta) }
                    } else null,
                    onJumpToProgress = if (isReadingType) {
                        { target -> viewModel.jumpToChapterOrVolume(target) }
                    } else null,
                    hiddenSeasonsCount = hiddenSeasonsCount,
                    onOpenManageSeasons = if (canCustomizeSeasons) {
                        { modalState.showManageSeasonsSheet = true }
                    } else null,
                    linkedSeasonEntities = siblingSeasonEntities,
                    currentMediaId = item.id,
                    onJumpToVerticalEpisodeOffset = { epOffset ->
                        val headerIdx = lazyListState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.key == "series_controls_header" }
                            ?.index
                        if (headerIdx != null) {
                            coroutineScope.launch {
                                lazyListState.animateScrollToItem(
                                    index = headerIdx + 1 + epOffset,
                                    scrollOffset = -verticalJumpTopClearancePx
                                )
                            }
                        }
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
                    } else null
                )
            }
        }
        else -> Unit
    }
}

private fun LazyListScope.detailMediaAndCreditsSectionItem(
    sectionKey: DetailSectionKey,
    sectionsReady: Boolean,
    item: MediaItemEntity,
    uiState: DetailUiState,
    vnSpoilerLevel: VnSpoilerLevel,
    vnNsfwFilterMode: VnNsfwFilterMode,
    isReadingType: Boolean,
    modalState: DetailModalState,
    viewModel: DetailViewModel,
    context: Context,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    onOpenAuthorOnTap: (String, String?) -> Unit,
    onPushSheet: (DetailSheetTarget) -> Unit,
    onPushPreview: (RecommendationItem) -> Unit,
    onPushRelationPreview: (AnimeRelationItem) -> Unit
) {
    when (sectionKey) {
        DetailSectionKey.ACHIEVEMENTS -> {
            if (sectionsReady && item.mediaType == MediaType.GAME) {
                item(key = "section_game_achievements", contentType = "game_achievements") {
                    Column {
                        DetailGameAchievementsSection(
                            item = item,
                            gameMeta = uiState.gameDetailMeta,
                            onUpdateManualAchievements = { u, t -> viewModel.updateManualAchievements(u, t) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.QUOTES -> {
            if (sectionsReady && item.mediaType == MediaType.BOOK) {
                item(key = "section_book_quotes", contentType = "book_quotes") {
                    Column {
                        DetailBookQuotesSection(
                            quotes = uiState.bookQuotes,
                            poemSampleLines = uiState.bookDetailMeta.poemSampleLines,
                            onAddQuote = { q, loc, note -> viewModel.addBookQuote(q, loc, note) },
                            onSaveQuote = { viewModel.saveBookQuote(it) },
                            onToggleFavorite = { viewModel.toggleBookQuoteFavorite(it) },
                            onDeleteQuote = { viewModel.deleteBookQuote(it) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.SCREENSHOTS -> {
            if (sectionsReady && item.mediaType == MediaType.VISUAL_NOVEL && uiState.vnDetailMeta.screenshots.isNotEmpty()) {
                item(key = "section_vn_screenshots", contentType = "vn_screenshots") {
                    Column {
                        DetailScreenshotsGallerySection(
                            screenshots = uiState.vnDetailMeta.screenshots,
                            nsfwFilterMode = vnNsfwFilterMode,
                            onSetAsHeroBanner = { url ->
                                viewModel.setCgAsHeroBanner(url)
                                Toast.makeText(context, "Hero banner updated", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (sectionsReady && item.mediaType == MediaType.GAME && uiState.gameDetailMeta.mediaGallery.isNotEmpty()) {
                item(key = "section_game_gallery", contentType = "game_gallery") {
                    Column {
                        DetailGameGallerySection(
                            assets = uiState.gameDetailMeta.mediaGallery,
                            onSetAsHeroBanner = { url ->
                                viewModel.setCgAsHeroBanner(url)
                                Toast.makeText(context, "Hero banner updated", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (sectionsReady && item.mediaType == MediaType.BOOK && uiState.bookDetailMeta.illustrations.isNotEmpty()) {
                item(key = "section_book_gallery", contentType = "book_gallery") {
                    Column {
                        DetailBookGallerySection(
                            illustrations = uiState.bookDetailMeta.illustrations,
                            onSetAsHeroBanner = { url ->
                                viewModel.setBookIllustrationAsHeroBanner(url)
                                Toast.makeText(context, "Hero banner updated", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.RELEASES -> {
            if (sectionsReady && item.mediaType == MediaType.VISUAL_NOVEL && uiState.vnDetailMeta.releases.isNotEmpty()) {
                item(key = "section_vn_releases", contentType = "vn_releases") {
                    Column {
                        DetailVnReleasesSection(releases = uiState.vnDetailMeta.releases)
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.EDITIONS -> {
            if (sectionsReady && item.mediaType == MediaType.BOOK && uiState.bookDetailMeta.editions.isNotEmpty()) {
                item(key = "section_book_editions", contentType = "book_editions") {
                    Column {
                        DetailBookEditionsSection(
                            editions = uiState.bookDetailMeta.editions,
                            activeEditionLabel = item.bookEditionLabel,
                            activeIsbn = item.isbn,
                            onAdoptEdition = { ed ->
                                viewModel.adoptBookEdition(ed)
                                Toast.makeText(context, "Edition applied: ${ed.title}", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.FRANCHISE -> {
            if (sectionsReady && uiState.animeRelations.isNotEmpty()) {
                item(key = "section_franchise", contentType = "franchise") {
                    Column {
                        DetailFranchiseSection(
                            relations = uiState.animeRelations,
                            onRelationClick = onPushRelationPreview
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.CAST -> {
            if (sectionsReady) {
                val isAnimeLike = item.mediaType == MediaType.ANIME ||
                    item.mediaType == MediaType.MANGA ||
                    item.mediaType == MediaType.NOVEL ||
                    item.mediaType == MediaType.VISUAL_NOVEL
                val hasAnimeCast = isAnimeLike && (uiState.animeCharacters.isNotEmpty() || uiState.animeStaff.isNotEmpty())
                val hasStdCast = !isAnimeLike && item.mediaType != MediaType.BOOK && uiState.cast.isNotEmpty()
                val bookAuthorProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                if (hasAnimeCast || hasStdCast) {
                    item(key = "section_cast", contentType = "cast") {
                        Column {
                            if (isAnimeLike) {
                                if (uiState.animeCharacters.isNotEmpty()) {
                                    DetailAnimeCastSection(
                                        characters = uiState.animeCharacters,
                                        isMangaOrNovel = isReadingType,
                                        spoilerThreshold = if (item.mediaType == MediaType.VISUAL_NOVEL) vnSpoilerLevel.level else Int.MAX_VALUE,
                                        onCharacterClick = { character ->
                                            onPushSheet(DetailSheetTarget.AnimeCharacter(character))
                                        },
                                        onVoiceActorClick = { char ->
                                            if (item.mediaType != MediaType.VISUAL_NOVEL && char.voiceActorId != null) {
                                                onPushSheet(
                                                    DetailSheetTarget.AnimeStaff(
                                                        AnimeStaffItem(
                                                            staffId = char.voiceActorId,
                                                            name = char.voiceActorName ?: "Voice Actor",
                                                            role = "Voice Actor",
                                                            imageUrl = char.voiceActorImageUrl
                                                        )
                                                    )
                                                )
                                            }
                                        }
                                    )
                                }
                                if (uiState.animeStaff.isNotEmpty()) {
                                    if (uiState.animeCharacters.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(16.dp))
                                    }
                                    DetailAnimeStaffSection(
                                        staff = uiState.animeStaff,
                                        isMangaOrNovel = isReadingType,
                                        onStaffClick = { staff ->
                                            if (item.mediaType != MediaType.VISUAL_NOVEL) {
                                                onPushSheet(DetailSheetTarget.AnimeStaff(staff))
                                            } else {
                                                onOpenAuthorOnTap(staff.name, staff.role)
                                            }
                                        },
                                        onStaffLongClick = { staff ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val opener: (() -> Unit)? = if (item.mediaType != MediaType.VISUAL_NOVEL) {
                                                { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                            } else null
                                            modalState.authorActionTarget = Triple(staff.name, staff.role, opener)
                                        }
                                    )
                                }
                                Spacer(modifier = Modifier.height(20.dp))
                            } else {
                                DetailCastSection(
                                    cast = uiState.cast,
                                    onCastMemberClick = { member ->
                                        if (member.tmdbPersonId != null) {
                                            onPushSheet(DetailSheetTarget.Person(member))
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.height(20.dp))
                            }
                        }
                    }
                } else if (bookAuthorProfile != null) {
                    item(key = "section_book_author", contentType = "book_author") {
                        Column {
                            DetailBookAuthorSection(
                                authorProfile = bookAuthorProfile,
                                onSelectWork = onPushPreview,
                                onOpenAuthorProfile = { onPushSheet(DetailSheetTarget.BookAuthor(bookAuthorProfile)) },
                                onLongClickAuthor = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    modalState.authorActionTarget = Triple(
                                        bookAuthorProfile.name,
                                        "Author",
                                        { onPushSheet(DetailSheetTarget.BookAuthor(bookAuthorProfile)) }
                                    )
                                }
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                } else if (item.mediaType == MediaType.COMIC && (
                        uiState.comicDetailMeta.creators.isNotEmpty() ||
                        uiState.comicDetailMeta.characters.isNotEmpty() ||
                        uiState.comicDetailMeta.storyArcs.isNotEmpty() ||
                        uiState.comicDetailMeta.variantCovers.size > 1
                    )
                ) {
                    item(key = "section_comic_creators", contentType = "comic_creators") {
                        Column {
                            DetailComicCreatorsCharactersSection(
                                comicDetailMeta = uiState.comicDetailMeta,
                                onCreatorClick = { name, role, avatarUrl ->
                                    onPushSheet(DetailSheetTarget.ComicCreatorOrCharacter(name = name, role = role, imageUrl = avatarUrl))
                                },
                                onCreatorLongClick = { name, role, avatarUrl ->
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    modalState.authorActionTarget = Triple(
                                        name,
                                        role,
                                        { onPushSheet(DetailSheetTarget.ComicCreatorOrCharacter(name = name, role = role, imageUrl = avatarUrl)) }
                                    )
                                },
                                onCharacterClick = { name, role, avatarUrl ->
                                    onPushSheet(DetailSheetTarget.ComicCreatorOrCharacter(name = name, role = role, imageUrl = avatarUrl))
                                },
                                onSetAsCover = { url ->
                                    viewModel.setComicCoverAsArtwork(url, asBanner = false)
                                    Toast.makeText(context, "Cover updated", Toast.LENGTH_SHORT).show()
                                },
                                onSetAsBanner = { url ->
                                    viewModel.setComicCoverAsArtwork(url, asBanner = true)
                                    Toast.makeText(context, "Banner updated", Toast.LENGTH_SHORT).show()
                                }
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}

private fun LazyListScope.detailInfoAndCommunitySectionItem(
    sectionKey: DetailSectionKey,
    sectionsReady: Boolean,
    item: MediaItemEntity,
    uiState: DetailUiState,
    vnSpoilerLevel: VnSpoilerLevel,
    vnNsfwFilterMode: VnNsfwFilterMode,
    editionsSwitcherStyle: EditionsSwitcherStyle,
    customEditionLabels: Map<Long, String>,
    crossMediumEditions: List<MediaItemEntity>,
    watchProviders: com.omnitrack.app.data.enrichment.WatchProviderBundle?,
    watchRegionPref: String,
    isLoadingWatchProviders: Boolean,
    awards: List<com.omnitrack.app.data.enrichment.AwardHonorItem>,
    isCommentsLoading: Boolean,
    modalState: DetailModalState,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    onOpenAuthorOnTap: (String, String?) -> Unit,
    onPushSheet: (DetailSheetTarget) -> Unit,
    onPushPreview: (RecommendationItem) -> Unit,
    onPushLibraryEntry: (MediaItemEntity) -> Unit
) {
    when (sectionKey) {
        DetailSectionKey.NETWORKS -> {
            if (sectionsReady) {
                item(key = "section_networks", contentType = "networks") {
                    Column {
                        DetailNetworksSection(
                            item = item,
                            companies = uiState.companies,
                            onCompanyClick = { company -> onPushSheet(DetailSheetTarget.Company(company)) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.GENRES_TAGS -> {
            if (sectionsReady && item.mediaType != MediaType.FANFICTION) {
                item(key = "section_genres_tags", contentType = "genres_tags") {
                    Column {
                        DetailGenresTagsSection(
                            item = item,
                            tags = uiState.tags,
                            vnSpoilerLevel = vnSpoilerLevel,
                            vnNsfwFilterMode = vnNsfwFilterMode,
                            gameDetailMeta = if (item.mediaType == MediaType.GAME) uiState.gameDetailMeta else null,
                            bookDetailMeta = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta else null,
                            onGenreOrTagClick = { name, isTag ->
                                onPushSheet(
                                    DetailSheetTarget.Company(
                                        NetworkProductionCompany(
                                            id = null,
                                            name = name,
                                            logoUrl = null,
                                            kind = if (isTag) "anime_tag" else "anime_genre"
                                        )
                                    )
                                )
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.NAMES_SYNONYMS -> {
            if (sectionsReady) {
                item(key = "section_names_synonyms", contentType = "names_synonyms") {
                    Column {
                        DetailNamesSynonymsSection(
                            item = item,
                            englishTitle = uiState.englishTitle,
                            romajiTitle = uiState.romajiTitle,
                            nativeTitle = item.nativeTitle,
                            synonyms = uiState.synonyms
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.DETAILS_INFO -> {
            if (sectionsReady) {
                item(key = "section_details_info", contentType = "details_info") {
                    Column {
                        DetailGeneralInfoSection(
                            item = item,
                            popularity = uiState.popularity,
                            favourites = uiState.favourites,
                            durationMinutes = uiState.durationMinutes,
                            format = uiState.format,
                            season = uiState.season,
                            seasonYear = uiState.seasonYear,
                            source = uiState.source,
                            countryOfOrigin = uiState.countryOfOrigin,
                            startDate = uiState.startDate,
                            endDate = uiState.endDate,
                            nextAiringEpochSeconds = uiState.animeAiring?.airingAtEpochSeconds,
                            vnDetailMeta = if (item.mediaType == MediaType.VISUAL_NOVEL) uiState.vnDetailMeta else null,
                            gameDetailMeta = if (item.mediaType == MediaType.GAME) uiState.gameDetailMeta else null,
                            bookDetailMeta = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta else null,
                            comicDetailMeta = if (item.mediaType == MediaType.COMIC) uiState.comicDetailMeta else null,
                            onCreatorClick = onOpenAuthorOnTap,
                            onCreatorLongClick = { creatorName, roleLabel ->
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val bookProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                                val opener: (() -> Unit)? = when {
                                    bookProfile != null && (creatorName.equals(bookProfile.name, ignoreCase = true) || roleLabel == "Author") -> {
                                        { onPushSheet(DetailSheetTarget.BookAuthor(bookProfile)) }
                                    }
                                    item.mediaType != MediaType.VISUAL_NOVEL -> {
                                        uiState.animeStaff.firstOrNull { it.name.equals(creatorName, ignoreCase = true) }?.let { staff ->
                                            { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                        }
                                    }
                                    else -> null
                                }
                                modalState.authorActionTarget = Triple(creatorName, roleLabel, opener)
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.EXTERNAL_LINKS -> {
            if (sectionsReady && uiState.externalLinks.isNotEmpty() && item.mediaType != MediaType.FANFICTION) {
                item(key = "section_external_links", contentType = "external_links") {
                    Column {
                        DetailExternalLinksSection(links = uiState.externalLinks)
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.TRAILERS -> {
            if (sectionsReady && uiState.trailers.isNotEmpty()) {
                item(key = "section_trailers", contentType = "trailers") {
                    Column {
                        DetailTrailersSection(trailers = uiState.trailers, contentTitle = item.title)
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.REVIEWS -> {
            if (sectionsReady) {
                item(key = "section_reviews", contentType = "reviews") {
                    Column {
                        UnifiedDiscussionSection(
                            mediaType = item.mediaType,
                            mediaTitle = item.title,
                            reviews = uiState.reviews,
                            episodeOrChapterCount = item.totalProgress?.toInt() ?: uiState.realEpisodes.size.takeIf { it > 0 },
                            comments = uiState.discussionComments,
                            isLoading = isCommentsLoading,
                            seasons = uiState.realSeasons,
                            selectedSeasonNumber = uiState.selectedSeasonNumber,
                            currentUsername = uiState.currentUsername,
                            hasAniList = ((item.anilistId != null && item.anilistId > 0) || (uiState.item?.anilistId != null && (uiState.item?.anilistId ?: 0) > 0)),
                            onSeasonSelect = { viewModel.selectSeason(it) },
                            onTagSelect = { tag -> viewModel.selectDiscussionTag(tag) },
                            onPostComment = { content, tag, parentId -> viewModel.postDiscussionComment(content, tag, parentId) },
                            onEditComment = { commentId, newContent -> viewModel.editDiscussionComment(commentId, newContent) },
                            onDeleteComment = { commentId -> viewModel.deleteDiscussionComment(commentId) },
                            onVote = { commentId, voteType -> viewModel.voteDiscussionComment(commentId, voteType) },
                            onUserClick = { username, anilistUserId -> onPushSheet(DetailSheetTarget.UserProfile(username, anilistUserId)) },
                            onSortChange = { sort -> viewModel.changeDiscussionSort(sort) },
                            onLoadReplies = { commentId -> viewModel.loadCommentReplies(commentId) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.COLLECTION -> {
            if (sectionsReady && item.mediaType == MediaType.MOVIE && uiState.collectionItems.isNotEmpty()) {
                item(key = "section_collection", contentType = "collection") {
                    Column {
                        DetailCollectionSection(
                            collectionName = uiState.collectionName ?: "Collection",
                            items = uiState.collectionItems,
                            onSelectItem = onPushPreview
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.RECOMMENDATIONS -> {
            if (sectionsReady && uiState.recommendations.isNotEmpty()) {
                item(key = "section_recommendations", contentType = "recommendations") {
                    Column {
                        RecommendationsSection(
                            recommendations = uiState.recommendations,
                            onSelectRecommendation = onPushPreview
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.CROSS_MEDIUM_EDITIONS -> {
            if (!uiState.isPreviewMode && item.id > 0L) {
                item(key = "section_cross_medium_editions", contentType = "cross_medium_editions") {
                    Column {
                        CrossMediumEditionsSection(
                            currentItem = item,
                            editions = crossMediumEditions,
                            isPreviewMode = uiState.isPreviewMode,
                            onOpenEdition = onPushLibraryEntry,
                            onOpenLinkPicker = { modalState.showLinkEditionSheet = true },
                            onUnlinkEdition = { edition -> viewModel.unlinkCrossMediumEdition(edition) },
                            switcherStyle = editionsSwitcherStyle,
                            customLabels = customEditionLabels,
                            onSaveCustomLabel = { edition, label ->
                                coroutineScope.launch { prefManager.setCustomEditionLabel(edition.id, label) }
                            },
                            onChangeSwitcherStyle = { nextStyle ->
                                coroutineScope.launch { prefManager.setEditionsSwitcherStyle(nextStyle) }
                            }
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
        DetailSectionKey.WHERE_TO_WATCH -> {
            val showWhereToWatch = sectionsReady &&
                (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME) &&
                item.tmdbId != null && item.tmdbId > 0L
            if (showWhereToWatch) {
                item(key = "section_where_to_watch", contentType = "where_to_watch") {
                    Column {
                        DetailWhereToWatchSection(
                            bundle = watchProviders,
                            configuredRegionPref = watchRegionPref,
                            isLoading = isLoadingWatchProviders,
                            onSelectRegionPref = { chosen ->
                                coroutineScope.launch { prefManager.setWatchProviderRegion(chosen) }
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.AWARDS -> {
            if (sectionsReady && awards.isNotEmpty()) {
                item(key = "section_awards", contentType = "awards") {
                    Column {
                        DetailAwardsSection(
                            awards = awards,
                            onAwardClick = { honor -> viewModel.openAwardWinners(honor, item.mediaType) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        else -> Unit
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun androidx.compose.foundation.layout.BoxScope.DetailFloatingAndStickyHeader(
    item: MediaItemEntity,
    uiState: DetailUiState,
    presentationSettings: PresentationSettings,
    effectiveCover: String,
    backdropTargetUrl: String?,
    backdropBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    dominantAccent: Color,
    lazyListState: androidx.compose.foundation.lazy.LazyListState,
    viewModel: DetailViewModel,
    onStepBack: () -> Unit,
    onExitAllToRoot: () -> Unit,
    onShowOptionsMenu: () -> Unit
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .align(Alignment.TopCenter)
            .background(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0.30f), Color.Transparent)
                )
            )
    )

    val heroCollapseThresholdPx = with(LocalDensity.current) { 220.dp.toPx() }
    val isHeroCollapsed by remember(heroCollapseThresholdPx) {
        derivedStateOf {
            lazyListState.firstVisibleItemIndex > 0 ||
                lazyListState.firstVisibleItemScrollOffset > heroCollapseThresholdPx
        }
    }
    val headerProgress by animateFloatAsState(
        targetValue = if (isHeroCollapsed) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isHeroCollapsed) 150 else 100,
            easing = LinearOutSlowInEasing
        ),
        label = "detail_floating_header_progress"
    )
    val hasAuthenticTopBarBanner = hasAuthenticDetailBanner(item, effectiveCover, backdropTargetUrl)
    val topBarEffectiveLayout = when {
        presentationSettings.detailsPagePresentation == DetailsPagePresentation.CENTERED_COVER -> DetailsPagePresentation.CENTERED_COVER
        presentationSettings.autoCenterCoverWhenNoBanner && !hasAuthenticTopBarBanner -> DetailsPagePresentation.CENTERED_COVER
        else -> presentationSettings.detailsPagePresentation
    }
    val showTopBarOptions = topBarEffectiveLayout == DetailsPagePresentation.HERO ||
        topBarEffectiveLayout == DetailsPagePresentation.CENTERED_COVER

    if (headerProgress <= 0.05f) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = onStepBack,
                        onLongClick = onExitAllToRoot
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
            val isCompleted = item.status == TrackingStatus.COMPLETED
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        val nextStatus = if (isCompleted) {
                            if (item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME || item.mediaType == MediaType.MANGA || item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.FANFICTION) {
                                TrackingStatus.IN_PROGRESS
                            } else {
                                TrackingStatus.PLAN_TO_TRACK
                            }
                        } else {
                            TrackingStatus.COMPLETED
                        }
                        viewModel.updateStatus(nextStatus)
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Toggle Watched Status",
                        tint = if (isCompleted) AccentJade else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (showTopBarOptions) {
                    IconButton(
                        onClick = onShowOptionsMenu,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }

    if (headerProgress > 0.01f) {
        val screenHeightDp = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
        val useCinematicHeaderBackdrop =
            presentationSettings.fallbackBackgroundStyle == FallbackBackgroundStyle.CINEMATIC_BLUR &&
                backdropBitmap != null
        val scrolledBarBg = when (presentationSettings.fallbackBackgroundStyle) {
            FallbackBackgroundStyle.DOMINANT_COLOR -> androidx.compose.ui.graphics.lerp(AmoledBlack, dominantAccent, 0.42f)
            else -> AmoledBlack
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    alpha = headerProgress
                    translationY = lerp((-20).dp, 0.dp, headerProgress).toPx()
                    shadowElevation = if (useCinematicHeaderBackdrop) 0f else 4.dp.toPx()
                    shape = RectangleShape
                }
        ) {
            val logoWidth = (maxWidth * 0.6f).coerceAtMost(240.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clipToBounds()
                    .then(if (!useCinematicHeaderBackdrop) Modifier.background(scrolledBarBg) else Modifier)
            ) {
                if (useCinematicHeaderBackdrop) {
                    Box(modifier = Modifier.matchParentSize()) {
                        ArtworkBackdrop(
                            image = backdropBitmap,
                            modifier = Modifier
                                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                                .height(screenHeightDp)
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp)
                        .height(56.dp)
                        .graphicsLayer { alpha = headerProgress },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = onStepBack,
                                onLongClick = onExitAllToRoot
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
                    if (showTopBarOptions) {
                        Spacer(modifier = Modifier.size(36.dp))
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                        val effectiveHeaderClearart = uiState.heroClearLogoUrl?.takeIf { it.isNotBlank() }
                            ?: item.clearartUrl?.takeIf { it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE) }
                            ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(item)?.takeIf {
                                !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
                            }
                        var headerClearartFailed by remember(effectiveHeaderClearart) { mutableStateOf(false) }
                        if (!effectiveHeaderClearart.isNullOrBlank() && !headerClearartFailed) {
                            val headerLogoRequest = remember(effectiveHeaderClearart) {
                                ImageRequest.Builder(context)
                                    .data(effectiveHeaderClearart)
                                    .size(720, 240)
                                    .scale(coil3.size.Scale.FIT)
                                    .precision(coil3.size.Precision.INEXACT)
                                    .memoryCacheKey("detail_logo:$effectiveHeaderClearart")
                                    .placeholderMemoryCacheKey(CoverArtworkCacheKeys.getSlotKey(effectiveHeaderClearart))
                                    .crossfade(false)
                                    .build()
                            }
                            AsyncImage(
                                model = headerLogoRequest,
                                contentDescription = item.title,
                                modifier = Modifier
                                    .width(logoWidth)
                                    .widthIn(max = 240.dp)
                                    .height(42.dp),
                                contentScale = ContentScale.Fit,
                                onSuccess = { state -> CoverArtworkCacheKeys.recordSlotKey(effectiveHeaderClearart, state.result.memoryCacheKey) },
                                onError = { headerClearartFailed = true }
                            )
                        } else {
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    val isCompleted = item.status == TrackingStatus.COMPLETED
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val nextStatus = if (isCompleted) {
                                    if (item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME || item.mediaType == MediaType.MANGA || item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.FANFICTION) {
                                        TrackingStatus.IN_PROGRESS
                                    } else {
                                        TrackingStatus.PLAN_TO_TRACK
                                    }
                                } else {
                                    TrackingStatus.COMPLETED
                                }
                                viewModel.updateStatus(nextStatus)
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Toggle Watched Status",
                                tint = if (isCompleted) AccentJade else Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (showTopBarOptions) {
                            IconButton(
                                onClick = onShowOptionsMenu,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Options",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailItemModalsHost(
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
private fun DetailPrimaryModalsHost(
    item: MediaItemEntity,
    uiState: DetailUiState,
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
    modalState: DetailModalState,
    app: com.omnitrack.app.OmniTrackApplication,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    onSearchInLibrary: (String) -> Unit,
    onSearchInDiscover: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    if (modalState.showOptionsMenu) {
        DetailOptionsMenuBottomSheet(
            presentationSettings = presentationSettings,
            isCustomEntry = item.isCustomEntry,
            canLinkEditions = !uiState.isPreviewMode && item.id > 0L,
            canMoveToGroup = !uiState.isPreviewMode && item.id > 0L,
            canManageSeasons = canCustomizeSeasons,
            onDismiss = { modalState.showOptionsMenu = false },
            onManageSeasons = {
                modalState.showOptionsMenu = false
                modalState.showManageSeasonsSheet = true
            },
            onClearEntryCache = {
                modalState.showOptionsMenu = false
                viewModel.clearEntryCache(context) {
                    android.widget.Toast.makeText(
                        context,
                        "Entry cache cleared — reloading fresh art & metadata",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onLinkEditions = {
                modalState.showOptionsMenu = false
                modalState.showLinkEditionSheet = true
            },
            onMoveToGroup = {
                modalState.showOptionsMenu = false
                modalState.showMoveToGroupSheet = true
            },
            onToggleTitleLanguage = {
                modalState.showOptionsMenu = false
                viewModel.togglePreferredTitle()
            },
            onEditDetails = {
                modalState.showOptionsMenu = false
                modalState.showEditEntrySheet = true
            },
            onMatchAndEnrich = {
                modalState.showOptionsMenu = false
                viewModel.forceMatchAndEnrich()
            },
            onChangeArtwork = {
                modalState.showOptionsMenu = false
                modalState.showArtworkPicker = true
            },
            onToggleLayout = {
                val newMode = when (presentationSettings.detailsPagePresentation) {
                    DetailsPagePresentation.HERO -> DetailsPagePresentation.CENTERED_COVER
                    DetailsPagePresentation.CENTERED_COVER -> DetailsPagePresentation.CLASSIC
                    DetailsPagePresentation.CLASSIC -> DetailsPagePresentation.HERO
                }
                coroutineScope.launch { prefManager.updateDetailsPagePresentation(newMode) }
                modalState.showOptionsMenu = false
            },
            onManageRatings = {
                modalState.showOptionsMenu = false
                modalState.showManageRatingsSheet = true
            },
            onRemoveFromLibrary = {
                modalState.showOptionsMenu = false
                viewModel.removeFromLibraryKeepingPreview()
            }
        )
    }

    modalState.pendingHideRatingBadge?.let { badge ->
        AlertDialog(
            onDismissRequest = { modalState.pendingHideRatingBadge = null },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Hide ${badge.displayName} Rating?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Hide ${badge.displayName} from this entry's details and Home showcase banner. You can turn it back on anytime in Options → Manage Ratings.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val src = badge.source
                        modalState.pendingHideRatingBadge = null
                        if (entryRatingKey.isNotBlank()) {
                            coroutineScope.launch { prefManager.hideRatingSourceForEntry(entryRatingKey, src) }
                        }
                    }
                ) {
                    Text("Hide Rating", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { modalState.pendingHideRatingBadge = null }) {
                    Text("Keep", color = TextSecondary)
                }
            }
        )
    }

    if (modalState.showMoveToGroupSheet && item.id > 0L) {
        AddToLibraryOrganizeSheet(
            entryTitle = item.title,
            showCategoriesSection = false,
            showGroupSection = true,
            categories = emptyList(),
            initialCategoryIds = emptySet(),
            groups = allLibraryGroups,
            initialGroupIds = allLibraryGroupMemberships.filter { it.mediaId == item.id }.map { it.groupId }.toSet(),
            dismissLabel = "Cancel",
            onCreateCategory = { _, _ -> },
            onCreateGroup = { name, cb -> viewModel.createLibraryGroup(name, cb) },
            onConfirm = { _, chosenGroupIds ->
                viewModel.setMediaGroups(item.id, chosenGroupIds)
                modalState.showMoveToGroupSheet = false
            },
            onDismiss = { modalState.showMoveToGroupSheet = false }
        )
    }

    modalState.pendingOrganizeAdded?.let { (addedMediaId, addedTitle) ->
        AddToLibraryOrganizeSheet(
            entryTitle = addedTitle,
            showCategoriesSection = promptCategoriesOnAdd,
            showGroupSection = promptGroupOnAdd,
            categories = allCategories,
            initialCategoryIds = categoryAssignments[addedMediaId].orEmpty(),
            groups = allLibraryGroups,
            initialGroupIds = allLibraryGroupMemberships.filter { it.mediaId == addedMediaId }.map { it.groupId }.toSet(),
            dismissLabel = "Skip",
            onCreateCategory = { name, cb -> viewModel.createCategory(name, cb) },
            onCreateGroup = { name, cb -> viewModel.createLibraryGroup(name, cb) },
            onConfirm = { chosenCats, chosenGroupIds ->
                if (promptCategoriesOnAdd) {
                    coroutineScope.launch { prefManager.setMediaCategories(addedMediaId, chosenCats) }
                }
                if (promptGroupOnAdd) {
                    viewModel.setMediaGroups(addedMediaId, chosenGroupIds)
                }
                modalState.pendingOrganizeAdded = null
            },
            onDismiss = { modalState.pendingOrganizeAdded = null }
        )
    }

    modalState.authorActionTarget?.let { (creatorName, creatorRole, openProfileFn) ->
        AuthorActionBottomSheet(
            creatorName = creatorName,
            subtitle = creatorRole,
            onOpenProfile = openProfileFn,
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Creator", creatorName))
                Toast.makeText(context, "Copied \"$creatorName\"", Toast.LENGTH_SHORT).show()
            },
            onSearchInLibrary = { onSearchInLibrary(creatorName) },
            onSearchInDiscover = { onSearchInDiscover(creatorName) },
            onDismiss = { modalState.authorActionTarget = null }
        )
    }

    if (modalState.showManageRatingsSheet) {
        val availableBadges = remember(
            item, uiState.novelDetailMeta, uiState.vnDetailMeta,
            uiState.gameDetailMeta, uiState.bookDetailMeta, uiState.comicDetailMeta
        ) {
            collectRatingBadgesForEntry(
                item = item,
                anilistScore = uiState.novelDetailMeta.anilistScore,
                malScore = uiState.novelDetailMeta.malScore,
                kitsuScore = uiState.novelDetailMeta.kitsuScore,
                mangaUpdatesScore = uiState.novelDetailMeta.mangaUpdatesScore,
                bangumiScore = uiState.novelDetailMeta.bangumiScore,
                vnDetailMeta = uiState.vnDetailMeta,
                gameDetailMeta = uiState.gameDetailMeta,
                bookDetailMeta = uiState.bookDetailMeta,
                comicDetailMeta = uiState.comicDetailMeta
            )
        }
        val badgeBySource = remember(availableBadges) { availableBadges.associateBy { it.source.lowercase() } }
        val managedSources = remember(availableBadges, hiddenRatingSources) {
            (availableBadges.map { it.source.lowercase() } + hiddenRatingSources.map { it.lowercase() }).distinct()
        }
        ModalBottomSheet(
            onDismissRequest = { modalState.showManageRatingsSheet = false },
            containerColor = AmoledBlack,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.2f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Manage Entry Ratings",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Applies to both this Details page and the Home showcase banner",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    if (hiddenRatingSources.isNotEmpty() && entryRatingKey.isNotBlank()) {
                        TextButton(
                            onClick = {
                                coroutineScope.launch { prefManager.resetHiddenRatingSourcesForEntry(entryRatingKey) }
                            }
                        ) {
                            Text("Restore All", color = AccentGold, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (managedSources.isEmpty()) {
                    Text(
                        text = "No external community ratings are currently linked for this entry.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    managedSources.forEach { srcKey ->
                        val badge = badgeBySource[srcKey]
                        val isShown = srcKey !in hiddenRatingSources
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(DarkSurfaceCard)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (badge != null) {
                                    androidx.compose.foundation.Image(
                                        painter = androidx.compose.ui.res.painterResource(badge.iconRes),
                                        contentDescription = badge.displayName,
                                        modifier = Modifier.size(width = badge.iconWidth, height = badge.iconHeight)
                                    )
                                }
                                Column {
                                    Text(
                                        text = badge?.displayName ?: ratingSourceDisplayName(srcKey),
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    badge?.let {
                                        Text(
                                            text = it.valueText,
                                            color = it.valueColor,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Switch(
                                checked = isShown,
                                onCheckedChange = { show ->
                                    if (entryRatingKey.isNotBlank()) {
                                        coroutineScope.launch {
                                            if (show) {
                                                prefManager.unhideRatingSourceForEntry(entryRatingKey, srcKey)
                                            } else {
                                                prefManager.hideRatingSourceForEntry(entryRatingKey, srcKey)
                                            }
                                        }
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = AmoledBlack,
                                    checkedTrackColor = AccentGold,
                                    uncheckedThumbColor = TextSecondary,
                                    uncheckedTrackColor = DarkSurfaceElevated
                                )
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    if (modalState.showEditEntrySheet) {
        val perEntryProgressUnits by prefManager.perEntryProgressUnits.collectAsState(initial = emptyMap())
        val currentUnitForEditor = if (item.id > 0L) perEntryProgressUnits[item.id] else null
        CustomEntryEditorSheet(
            existingItem = item,
            availableCategories = allCategories,
            linkableSeries = allLibrarySummaries,
            initialCategoryIds = categoryAssignments[item.id].orEmpty(),
            initialVnRoutes = uiState.vnRoutes,
            vnMeta = uiState.vnDetailMeta,
            initialProgressUnit = currentUnitForEditor,
            onProgressUnitSelected = { unit ->
                if (item.id > 0L) {
                    coroutineScope.launch { prefManager.setEntryProgressUnit(item.id, unit) }
                }
            },
            onCreateCategory = { name, onCreated ->
                val trimmed = name.trim()
                if (trimmed.isNotEmpty()) {
                    coroutineScope.launch {
                        val nextOrder = (allCategories.maxOfOrNull { it.orderIndex } ?: -1) + 1
                        val id = app.repository.insertCategory(
                            CategoryEntity(name = trimmed, orderIndex = nextOrder, isVisible = true)
                        )
                        if (id > 0L) onCreated(id)
                    }
                }
            },
            onSaveFull = { updated, selectedCatIds, vnDrafts ->
                modalState.showEditEntrySheet = false
                viewModel.updateCustomEntryDetails(updated)
                if (updated.mediaType == MediaType.VISUAL_NOVEL && item.id > 0L) {
                    viewModel.syncCustomVnRoutes(item.id, vnDrafts)
                }
                coroutineScope.launch { prefManager.setMediaCategories(item.id, selectedCatIds) }
            },
            onSaveWithCategories = { updated, selectedCatIds ->
                modalState.showEditEntrySheet = false
                viewModel.updateCustomEntryDetails(updated)
                coroutineScope.launch { prefManager.setMediaCategories(item.id, selectedCatIds) }
            },
            onSave = { updated ->
                modalState.showEditEntrySheet = false
                viewModel.updateCustomEntryDetails(updated)
            },
            onDismiss = { modalState.showEditEntrySheet = false }
        )
    }

    if (modalState.showArtworkPicker) {
        val effectiveGameSteamAppId = item.steamAppId ?: uiState.gameDetailMeta.steamAppId
        val initialArtCandidates = remember(item.id, item.coverUrl, item.bannerUrl, uiState.vnDetailMeta, uiState.gameDetailMeta, uiState.bookDetailMeta, effectiveGameSteamAppId) {
            buildList {
                val originalDefaultCover = item.coverUrl.takeIf { it.isNotBlank() }?.let { LosslessCoverMapper.toLosslessUrl(it) } ?: ""
                if (originalDefaultCover.isNotBlank()) {
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = originalDefaultCover, sourceName = "Default", description = "Original Cover", isBanner = false))
                }
                item.bannerUrl?.takeIf { it.isNotBlank() }?.let { b ->
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = b, sourceName = "Default", description = "Original Banner", isBanner = true, isScreenshot = b.contains("t.vndb.org/sf/")))
                }
                val seedSteamAppId = uiState.vnDetailMeta.steamAppId ?: effectiveGameSteamAppId
                seedSteamAppId?.let { appId ->
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_600x900_2x.jpg", sourceName = "Steam", description = "Steam 600x900 Capsule", isBanner = false))
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_hero.jpg", sourceName = "Steam Hero", description = "Steam Hero Banner", isBanner = true, isScreenshot = false))
                }
                uiState.vnDetailMeta.screenshots.forEachIndexed { idx, shot ->
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = shot.url, sourceName = "VNDB Screenshot", description = shot.releaseTitle ?: "VNDB CG ${idx + 1}", isBanner = true, isNsfw = shot.isSensitive, isScreenshot = true))
                }
                uiState.gameDetailMeta.mediaGallery.forEachIndexed { idx, asset ->
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = asset.url, sourceName = if (asset.isScreenshot) "Game Screenshot" else "Game Artwork", description = asset.label ?: "Game Art ${idx + 1}", isBanner = true, isScreenshot = asset.isScreenshot))
                }
                if (item.mediaType == MediaType.BOOK) {
                    uiState.bookDetailMeta.illustrations.forEachIndexed { idx, ill ->
                        add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = ill.url, sourceName = "Wikimedia Commons", description = ill.caption ?: "Book Illustration ${idx + 1}", isBanner = ill.isWideHero, isScreenshot = !ill.isWideHero))
                    }
                    uiState.bookDetailMeta.editions.forEach { ed ->
                        ed.coverUrl?.takeIf { it.isNotBlank() }?.let { cov ->
                            add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = cov, sourceName = "Open Library", description = ed.title, isBanner = false))
                        }
                    }
                }
            }.distinctBy { "${it.isBanner}:${it.url}" }
        }
        ArtworkPickerBottomSheet(
            title = if (item.mediaType == MediaType.FANFICTION) {
                item.fanficPrimaryFandom?.takeIf { it.isNotBlank() } ?: item.title
            } else item.title,
            mediaType = item.mediaType,
            currentCoverUrl = losslessCover,
            currentBannerUrl = item.bannerUrl,
            currentCustomBannerPath = item.customBannerPath,
            mediaId = item.id,
            currentRole = item.artworkRole,
            anilistId = item.anilistId,
            malId = item.malId,
            mangadexId = item.mangadexId,
            nativeTitle = item.nativeTitle,
            romajiTitle = uiState.romajiTitle,
            originCountry = item.originCountry ?: uiState.countryOfOrigin,
            defaultCoverUrl = item.coverUrl,
            vndbId = item.vndbId,
            englishTitle = uiState.englishTitle,
            steamAppId = effectiveGameSteamAppId,
            openLibraryId = item.openLibraryId,
            hardcoverId = item.hardcoverId,
            bookAuthor = item.bookAuthor ?: uiState.bookDetailMeta.authorName,
            initialCandidates = initialArtCandidates,
            initialExcludedSources = remember(item.excludedArtSources) {
                item.excludedArtSources?.split(",")?.map { it.trim().uppercase() }?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
            },
            onExcludedSourcesChanged = { excluded -> viewModel.updateExcludedArtSources(excluded) },
            currentBannerFocalX = item.bannerFocalX,
            currentBannerFocalY = item.bannerFocalY,
            currentBannerZoom = item.bannerZoom,
            onBannerFramingChanged = { fx, fy, z -> viewModel.updateBannerFraming(fx, fy, z) },
            onDismiss = { modalState.showArtworkPicker = false },
            onCoverSelected = { newUrl ->
                if (uiState.isPreviewMode || item.id <= 0L) {
                    Toast.makeText(context, "Add to Library to save custom artwork", Toast.LENGTH_SHORT).show()
                }
                if (newUrl.startsWith("/") || newUrl.startsWith("file:") || newUrl.startsWith("content:")) {
                    viewModel.updateCustomCoverPath(newUrl, context)
                } else {
                    viewModel.updateCover(newUrl)
                }
            },
            onBannerSelected = { newBanner ->
                if (uiState.isPreviewMode || item.id <= 0L) {
                    Toast.makeText(context, "Add to Library to save custom artwork", Toast.LENGTH_SHORT).show()
                }
                if (newBanner == "NONE") {
                    viewModel.toggleDisableBanner()
                } else if (newBanner.startsWith("/") || newBanner.startsWith("file:") || newBanner.startsWith("content:")) {
                    viewModel.updateCustomBannerPath(newBanner, context)
                } else {
                    viewModel.updateBanner(newBanner)
                }
            },
            onResetCover = { viewModel.resetCover(context) },
            onResetBanner = { viewModel.resetBanner(context) },
            onRoleSelected = { newRole ->
                if (uiState.isPreviewMode || item.id <= 0L) {
                    Toast.makeText(context, "Add to Library to save custom artwork", Toast.LENGTH_SHORT).show()
                }
                viewModel.updateArtworkRole(newRole)
            }
        )
    }

    if (modalState.showProgressEditSheet) {
        ChimanewProgressBottomSheet(
            currentProgress = item.currentProgress,
            totalProgress = item.totalProgress,
            onProgressConfirmed = { viewModel.updateProgress(it) },
            onDismiss = { modalState.showProgressEditSheet = false },
            unitLabel = item.mediaType.unitLabel,
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = effectiveBanner
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSecondaryModalsHost(
    item: MediaItemEntity,
    uiState: DetailUiState,
    fanficAuxState: FanficDetailAuxState,
    presentationSettings: PresentationSettings,
    effectiveBanner: String?,
    backdropBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    visibleSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    isReadingType: Boolean,
    isLightNovelVolumeMode: Boolean,
    canCustomizeSeasons: Boolean,
    localEpubFiles: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    mergedEpisodeMeta: Map<Pair<Int, Int>, com.omnitrack.app.data.db.entity.EpisodeProgressEntity>,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity>,
    siblingSeasonEntities: Map<Int, MediaItemEntity>,
    seriesUiState: com.omnitrack.app.ui.screens.detail.components.DetailSeriesUiState,
    modalState: DetailModalState,
    viewModel: DetailViewModel,
    onLaunchVolumeEpubPicker: () -> Unit,
    onSearchInLibrary: (String) -> Unit,
    onSearchInDiscover: (String) -> Unit,
    onPushLibraryEntry: (MediaItemEntity) -> Unit
) {
    val context = LocalContext.current

    if (modalState.showVnPlaytimeDialog) {
        var hoursText by remember(item.id, item.playtimeHours) {
            mutableStateOf(String.format(java.util.Locale.US, "%.1f", item.playtimeHours))
        }
        AlertDialog(
            onDismissRequest = { modalState.showVnPlaytimeDialog = false },
            containerColor = AmoledBlack,
            title = { Text("Playtime (Hours)", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = hoursText,
                    onValueChange = { next ->
                        if (next.length <= 7 && next.all { it.isDigit() || it == '.' }) {
                            hoursText = next
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f)
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = hoursText.toDoubleOrNull()
                    if (parsed != null) {
                        if (item.mediaType == MediaType.GAME) {
                            viewModel.setGamePlaytimeExact(parsed)
                        } else {
                            viewModel.setVnPlaytimeExact(parsed)
                        }
                    }
                    modalState.showVnPlaytimeDialog = false
                }) {
                    Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { modalState.showVnPlaytimeDialog = false }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }

    if (modalState.showStatusPickerSheet) {
        ChimanewStatusBottomSheet(
            currentStatus = item.status,
            onStatusSelected = { newStatus ->
                viewModel.updateStatus(newStatus) { outcomes ->
                    val failed = outcomes.filter { !it.success }
                    if (failed.isNotEmpty()) {
                        val first = failed.first()
                        Toast.makeText(context, "Saved locally; ${first.trackerKey} sync: ${first.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { modalState.showStatusPickerSheet = false },
            mediaType = item.mediaType,
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = effectiveBanner
        )
    }

    if (modalState.showScoreRatingSheet) {
        ScoreRatingSheet(
            initialScore = item.userRating,
            onDismiss = { modalState.showScoreRatingSheet = false },
            onScoreConfirmed = { viewModel.updateRating(it) },
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = effectiveBanner
        )
    }

    val promptWebView = fanficAuxState.webViewPrompt
    val activeWv = modalState.activeFanficWebView
    if (activeWv != null) {
        val (wvUrl, wvSite, wvChapter) = activeWv
        FanficWebViewSheet(
            initialUrl = wvUrl,
            initialSite = wvSite,
            showImportButton = true,
            chapterReadLabel = wvChapter?.let { "Mark Ch.${it.chapterNumber} Read" },
            onMarkChapterRead = wvChapter?.let { ch -> { viewModel.toggleFanficChapterRead(ch) } },
            onPageImported = { work ->
                viewModel.applyWebViewParsedFanfic(work)
                modalState.activeFanficWebView = null
            },
            onDismiss = { modalState.activeFanficWebView = null }
        )
    } else if (promptWebView != null) {
        FanficWebViewSheet(
            initialUrl = promptWebView.second,
            initialSite = promptWebView.first,
            helperBanner = "Complete browser sign-in or site verification, then tap Import Page",
            showImportButton = true,
            onPageImported = { work -> viewModel.applyWebViewParsedFanfic(work) },
            onDismiss = { viewModel.dismissFanficWebViewPrompt() }
        )
    }

    if (modalState.chimanewDuplicateCopies.isNotEmpty()) {
        com.omnitrack.app.ui.screens.detail.components.ChimanewSourcePickerSheet(
            mangaTitle = item.title,
            copies = modalState.chimanewDuplicateCopies,
            currentRememberedMangaId = item.chimanewMangaId,
            onPickCopy = { copy, rememberChoice ->
                modalState.chimanewDuplicateCopies = emptyList()
                if (rememberChoice && copy.chimanewMangaId > 0L) {
                    viewModel.rememberChimanewMangaId(copy.chimanewMangaId)
                } else if (!rememberChoice && item.chimanewMangaId != null) {
                    viewModel.clearRememberedChimanewMangaId()
                }
                val ok = ExternalAppLauncher.launchChimanewMangaId(
                    context = context,
                    mangaId = copy.chimanewMangaId,
                    fallbackTitle = copy.title.ifBlank { item.title },
                    mediaId = item.id
                )
                if (!ok) {
                    Toast.makeText(context, "Could not open Chimanew", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { modalState.chimanewDuplicateCopies = emptyList() }
        )
    }

    modalState.linkEpubTargetVolume?.let { targetVol ->
        val currentlyLinked = localEpubByVolumeNumber[targetVol]
        ModalBottomSheet(
            onDismissRequest = { modalState.linkEpubTargetVolume = null },
            containerColor = AmoledBlack
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Link EPUB to Volume $targetVol",
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                if (localEpubFiles.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        localEpubFiles.forEach { epub ->
                            val isAssignedHere = currentlyLinked?.uri == epub.uri
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isAssignedHere) AccentGold.copy(alpha = 0.16f) else DarkSurfaceElevated)
                                    .border(
                                        width = if (isAssignedHere) 1.dp else 0.5.dp,
                                        color = if (isAssignedHere) AccentGold else GlassBorder,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        viewModel.assignLocalEpubToVolume(epub.uri, targetVol)
                                        modalState.linkEpubTargetVolume = null
                                        Toast.makeText(context, "Linked to Volume $targetVol", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = epub.volumeLabel?.takeIf { it.isNotBlank() } ?: epub.displayTitle,
                                        color = if (isAssignedHere) AccentGold else TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = epub.fileName,
                                        color = TextMuted,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isAssignedHere) {
                                    Icon(imageVector = Icons.Default.Check, contentDescription = "Linked", tint = AccentGold, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = "No local EPUB files attached to this entry yet.",
                        color = TextMuted,
                        fontSize = 12.5.sp
                    )
                }
                if (currentlyLinked != null && currentlyLinked.volumeNumber == targetVol) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = {
                            viewModel.assignLocalEpubToVolume(currentlyLinked.uri, null)
                            modalState.linkEpubTargetVolume = null
                            Toast.makeText(context, "Unlinked EPUB from Volume $targetVol", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Unlink from Volume $targetVol", color = TextPrimary, fontSize = 13.sp)
                    }
                }
                Button(
                    onClick = onLaunchVolumeEpubPicker,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("+ Pick EPUB File from Device", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                }
            }
        }
    }

    if (modalState.showLinkOnlineMetadataSheet) {
        val hasOnlineMeta = item.anilistId != null ||
            item.malId != null ||
            !item.hardcoverId.isNullOrBlank() ||
            !item.openLibraryId.isNullOrBlank()
        com.omnitrack.app.ui.screens.detail.components.LinkOnlineMetadataSheet(
            initialQuery = item.title,
            hasOnlineMetadata = hasOnlineMeta,
            onUnlinkOnlineMetadata = if (hasOnlineMeta) {
                {
                    modalState.showLinkOnlineMetadataSheet = false
                    viewModel.unlinkOnlineMetadataFromLocalEpub {
                        Toast.makeText(context, "Unlinked online metadata", Toast.LENGTH_SHORT).show()
                    }
                }
            } else null,
            onSearch = { q, sc, onPartial -> viewModel.searchOnlineMetadataForLocalEpub(q, sc, onPartial) },
            onSelect = { selected ->
                modalState.showLinkOnlineMetadataSheet = false
                viewModel.applyOnlineMetadataToLocalEntry(selected) {
                    Toast.makeText(context, "Linked metadata: ${selected.title}", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { modalState.showLinkOnlineMetadataSheet = false }
        )
    }

    val pendingTrackerCover by viewModel.pendingTrackerCoverUrl.collectAsState()
    if (!pendingTrackerCover.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingTrackerCover() },
            containerColor = Color(0xFF141414),
            shape = RoundedCornerShape(8.dp),
            title = {
                Text(
                    text = "Update Cover Art?",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Your bound tracker has a cover image for this book. Keep your current cover or switch to the online cover?",
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.acceptPendingTrackerCover() }) {
                    Text("Use Online Cover", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPendingTrackerCover() }) {
                    Text("Keep Current", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }

    if (modalState.showMultiTrackerSheet) {
        MultiTrackerSheet(
            item = item,
            onDismiss = { modalState.showMultiTrackerSheet = false },
            onUpdateItem = { updatedItem -> viewModel.onManualTrackerBound(updatedItem) },
            onDeleteLocalEntry = {
                modalState.showMultiTrackerSheet = false
                viewModel.removeFromLibraryKeepingPreview()
            },
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = effectiveBanner,
            onPullFromTracker = { trackerKey, overrideItem, cb -> viewModel.pullFromTracker(trackerKey, overrideItem, cb) },
            onPushToTracker = { overrideItem, trackerKey, selectedKeys, cb -> viewModel.pushToTracker(overrideItem, trackerKey, selectedKeys, cb) },
            onDeleteFromRemote = { trackerKey, alsoDeleteLocal, unlinkedItem, cb ->
                viewModel.deleteFromRemoteTracker(trackerKey, alsoDeleteLocal, unlinkedItem) { outcome, removedLocal ->
                    cb(outcome, removedLocal)
                    if (removedLocal) {
                        modalState.showMultiTrackerSheet = false
                    }
                }
            },
            onUnbindAllTrackers = {
                viewModel.unbindAllTrackers {
                    android.widget.Toast.makeText(context, "Unbound all trackers for this entry", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (modalState.showTitleActionSheet) {
        ModalBottomSheet(
            onDismissRequest = { modalState.showTitleActionSheet = false },
            containerColor = AmoledBlack,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.2f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            modalState.showTitleActionSheet = false
                            onSearchInLibrary(item.title)
                        }
                        .padding(vertical = 13.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(imageVector = Icons.Default.VideoLibrary, contentDescription = null, tint = AccentGold, modifier = Modifier.size(22.dp))
                    Column {
                        Text(text = "Library Search", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = "Filter your Library for this title", color = TextSecondary, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            modalState.showTitleActionSheet = false
                            onSearchInDiscover(item.title)
                        }
                        .padding(vertical = 13.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null, tint = AccentGold, modifier = Modifier.size(22.dp))
                    Column {
                        Text(text = "Global Search", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = "Search across all Discover sources", color = TextSecondary, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Title", item.title))
                            Toast.makeText(context, "Copied title to clipboard", Toast.LENGTH_SHORT).show()
                            modalState.showTitleActionSheet = false
                        }
                        .padding(vertical = 13.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, tint = AccentGold, modifier = Modifier.size(22.dp))
                    Column {
                        Text(text = "Copy to Clipboard", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = "Copy full title text", color = TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    DetailSeriesDialogs(
        seriesState = seriesUiState,
        seasons = visibleSeasons,
        episodes = uiState.realEpisodes,
        episodesBySeason = uiState.episodesBySeason,
        watchedEpisodes = uiState.watchedEpisodes,
        selectedSeasonNumber = uiState.selectedSeasonNumber,
        isFillerSkipEnabled = uiState.isFillerSkipEnabled,
        isMangaMode = isReadingType,
        isLightNovelVolumeMode = isLightNovelVolumeMode,
        maxTotalProgress = item.totalProgress?.toInt(),
        currentTotalProgress = item.currentProgress.toInt(),
        onToggleEpisodeWatched = { viewModel.toggleEpisodeWatched(it) },
        onToggleSingleEpisodeWatched = { viewModel.toggleSingleEpisodeWatched(it) },
        onMarkPreviousWatched = { viewModel.markPreviousEpisodesWatched(it) },
        onToggleSeasonWatched = { viewModel.toggleSeasonWatched(it) },
        onMarkPreviousSeasonsWatched = { seasonNum ->
            viewModel.markPreviousSeasonsWatched(seasonNum, visibleSeasons.map { it.seasonNumber })
        },
        onMarkWatchedChoice = { ep, markFillers -> viewModel.markWatchedUpToWithFillerChoice(ep, markFillers) },
        onJumpToProgress = if (isReadingType) {
            { target -> viewModel.jumpToChapterOrVolume(target) }
        } else null,
        seasonMetaMap = seasonMetaMap,
        onSaveSeasonMeta = { seasonNum, rating, note -> viewModel.saveSeasonMeta(seasonNum, rating, note) },
        siblingSeasonEntities = siblingSeasonEntities,
        currentMediaId = item.id,
        onOpenLinkedSeasonEntry = onPushLibraryEntry,
        onOpenManageSeasons = if (canCustomizeSeasons) {
            { modalState.showManageSeasonsSheet = true }
        } else null
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailNavSheetOverlay(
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
                val connectedEpTrackers = remember(epTrackerTokens.traktToken, epMdblistKey, epMdblistEnabled, item.mediaType) {
                    if (item.mediaType == MediaType.SHOW || item.mediaType == MediaType.ANIME) {
                        buildList {
                            if (!epTrackerTokens.traktToken.isNullOrBlank()) add("Trakt")
                            if (epMdblistEnabled && epMdblistKey.isNotBlank()) add("MDBList")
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

private fun hasAuthenticDetailBanner(
    item: MediaItemEntity,
    effectiveCover: String,
    backdropTargetUrl: String?
): Boolean {
    val raw = backdropTargetUrl?.trim()?.takeIf { it.isNotBlank() } ?: return false
    if (item.artworkRole == "COVER_AS_BANNER") return true
    if (!item.customBannerPath.isNullOrBlank() && item.customBannerPath != "NONE") return true
    val normBanner = LosslessCoverMapper.toLosslessUrl(raw)
    val normEffCover = effectiveCover.trim().takeIf { it.isNotBlank() }?.let { LosslessCoverMapper.toLosslessUrl(it) }
    val normItemCover = item.coverUrl.trim().takeIf { it.isNotBlank() }?.let { LosslessCoverMapper.toLosslessUrl(it) }
    return normBanner != normEffCover && normBanner != normItemCover
}

/**
 * Zero-Black-Screen Sibling Detail Preview.
 * Preloads and renders adjacent library entries during horizontal swiping gestures,
 * ensuring continuous 120Hz physical transitions with zero black flashes.
 */
@Composable
private fun SiblingDetailPreview(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    presentationSettings: PresentationSettings,
    customPosterPattern: String = "",
    localEpubFiles: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity> = emptyList(),
    useBuiltInReaderByDefault: Boolean = true,
    showExternalLaunchButton: Boolean = false,
    modifier: Modifier = Modifier
) {
    val sibContext = LocalContext.current
    val cachedAux = remember(item.id, item.mediaType, item.tmdbId, item.anilistId, item.malId, item.igdbId, item.steamAppId) {
        val allowTmdbFallback = item.mediaType == MediaType.SHOW || item.mediaType == MediaType.MOVIE ||
            (item.mediaType == MediaType.ANIME && (item.anilistId == null || item.anilistId <= 0L))
        DetailAuxMemoryCache.getCacheKey(item)?.let { DetailAuxMemoryCache.cache[it] }
            ?: item.tmdbId?.takeIf { allowTmdbFallback }?.let {
                DetailAuxMemoryCache.cache[DetailAuxMemoryCache.getTmdbCacheKey(if (item.mediaType == MediaType.MOVIE) "movie" else "tv", it)]
            }
    }
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val siblingClearLogo = cachedAux?.heroClearLogoUrl?.takeIf {
        !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    } ?: item.clearartUrl?.takeIf {
        !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    } ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(item)?.takeIf {
        !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
    }

    val resolvedTitle = when (pref) {
        com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH -> cachedAux?.englishTitle ?: item.title
        com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI -> cachedAux?.romajiTitle ?: item.title
        com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE -> item.nativeTitle ?: cachedAux?.romajiTitle ?: item.title
    }
    val resolvedNative = if (resolvedTitle == item.nativeTitle) {
        cachedAux?.englishTitle ?: cachedAux?.romajiTitle ?: item.title
    } else {
        item.nativeTitle
    }
    val displayItem = remember(item, resolvedTitle, resolvedNative) {
        item.copy(title = resolvedTitle, nativeTitle = resolvedNative)
    }

    val effectiveCover = item.customCoverPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) }
        ?: when (item.artworkRole) {
            "BANNER_AS_COVER" -> item.customBannerPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) }
                ?: item.bannerUrl?.takeIf { it.isNotBlank() }
                ?: item.coverUrl
            else -> item.coverUrl
        }
    val coverImageModel = remember(effectiveCover, item.customCoverPath, item.coverUrl) {
        ArtworkModelResolver.toCoilModel(effectiveCover)
            ?: LosslessCoverMapper.toLosslessUrl(item.coverUrl)
    }
    val siblingCustomBannerUrl = remember(item, customPosterPattern) {
        if (customPosterPattern.isNotBlank() && "{shape}" in customPosterPattern) {
            com.omnitrack.app.data.poster.CustomPosterUrlResolver.resolveForMediaItem(item, customPosterPattern, isLandscape = true)
        } else null
    }
    val isBannerExplicitlyDisabled = item.customBannerPath == "NONE" || item.artworkRole == "DISABLE_BANNER"
    val effectiveBanner = when {
        isBannerExplicitlyDisabled -> null
        ArtworkModelResolver.isUsableArtworkPath(item.customBannerPath) -> item.customBannerPath
        siblingCustomBannerUrl != null -> siblingCustomBannerUrl
        item.artworkRole == "COVER_AS_BANNER" -> item.customCoverPath?.takeIf { ArtworkModelResolver.isUsableArtworkPath(it) } ?: item.coverUrl
        item.artworkRole == "BANNER_AS_COVER" -> item.bannerUrl?.takeUnless { ArtworkModelResolver.isAutoScreenshotUrl(it) }
        else -> item.bannerUrl?.takeUnless { ArtworkModelResolver.isAutoScreenshotUrl(it) }
    }
    val backdropTargetUrl = effectiveBanner

    val isCinematicBlur = presentationSettings.fallbackBackgroundStyle == FallbackBackgroundStyle.CINEMATIC_BLUR
    val backdropBitmap = rememberArtworkBackdrop(
        imageUrl = if (isBannerExplicitlyDisabled) (effectiveCover.takeIf { it.isNotBlank() } ?: item.coverUrl) else (backdropTargetUrl ?: item.coverUrl),
        enabled = isCinematicBlur
    )
    val losslessCover = remember(effectiveCover) { LosslessCoverMapper.toLosslessUrl(effectiveCover) }
    val dominantAccent = rememberCoverDominantColor(losslessCover)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
    ) {
        when (presentationSettings.fallbackBackgroundStyle) {
            FallbackBackgroundStyle.CINEMATIC_BLUR -> {
                ArtworkBackdrop(
                    image = backdropBitmap,
                    modifier = Modifier.fillMaxSize()
                )
            }
            FallbackBackgroundStyle.DOMINANT_COLOR -> {
                CoverGlowBox(
                    imageUrl = backdropTargetUrl,
                    modifier = Modifier.fillMaxSize()
                ) {}
            }
            FallbackBackgroundStyle.SOLID_BLACK -> {}
        }

        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            val sibHasBanner = hasAuthenticDetailBanner(displayItem, effectiveCover, backdropTargetUrl)
            val sibLayout = when {
                presentationSettings.detailsPagePresentation == DetailsPagePresentation.CENTERED_COVER -> DetailsPagePresentation.CENTERED_COVER
                presentationSettings.autoCenterCoverWhenNoBanner && !sibHasBanner -> DetailsPagePresentation.CENTERED_COVER
                else -> presentationSettings.detailsPagePresentation
            }
            val sibBannerBlurDp = presentationSettings.resolveBannerBlurDp(displayItem.mediaType)
            when (sibLayout) {
                DetailsPagePresentation.CENTERED_COVER -> {
                    DetailCenteredCoverHeroSection(
                        item = displayItem,
                        coverImageModel = coverImageModel,
                        novelDetailMeta = cachedAux?.novelDetailMeta ?: NovelDetailMeta(),
                        vnDetailMeta = cachedAux?.vnDetailMeta ?: VnDetailMeta(),
                        gameDetailMeta = cachedAux?.gameDetailMeta ?: GameDetailMeta(),
                        bookDetailMeta = cachedAux?.bookDetailMeta ?: BookDetailMeta(),
                        comicDetailMeta = cachedAux?.comicDetailMeta ?: ComicDetailMeta(),
                        showInlineOptionsButton = false,
                        onCoverClick = {},
                        onOptionsClick = {},
                        onEditProgress = {},
                        onEditStatus = {},
                        onEditScore = {},
                        onOpenTrackers = {}
                    )
                }
                DetailsPagePresentation.HERO -> {
                    DetailHeroHeaderSection(
                        item = displayItem,
                        backdropTargetUrl = backdropTargetUrl,
                        bannerSizing = presentationSettings.bannerSizing,
                        bannerBlurDp = sibBannerBlurDp,
                        englishTitle = cachedAux?.englishTitle,
                        romajiTitle = cachedAux?.romajiTitle,
                        heroClearLogoUrl = siblingClearLogo,
                        novelDetailMeta = cachedAux?.novelDetailMeta ?: NovelDetailMeta(),
                        vnDetailMeta = cachedAux?.vnDetailMeta ?: VnDetailMeta(),
                        gameDetailMeta = cachedAux?.gameDetailMeta ?: GameDetailMeta(),
                        bookDetailMeta = cachedAux?.bookDetailMeta ?: BookDetailMeta(),
                        comicDetailMeta = cachedAux?.comicDetailMeta ?: ComicDetailMeta(),
                        showInlineOptionsButton = false,
                        onOptionsClick = {},
                        onEditProgress = {},
                        onEditStatus = {},
                        onEditScore = {},
                        onOpenTrackers = {}
                    )
                }
                DetailsPagePresentation.CLASSIC -> {
                    DetailClassicHeaderSection(
                        item = displayItem,
                        coverImageModel = coverImageModel,
                        backdropTargetUrl = backdropTargetUrl,
                        bannerBlurDp = sibBannerBlurDp,
                        englishTitle = cachedAux?.englishTitle,
                        romajiTitle = cachedAux?.romajiTitle,
                        heroClearLogoUrl = siblingClearLogo,
                        novelDetailMeta = cachedAux?.novelDetailMeta ?: NovelDetailMeta(),
                        vnDetailMeta = cachedAux?.vnDetailMeta ?: VnDetailMeta(),
                        gameDetailMeta = cachedAux?.gameDetailMeta ?: GameDetailMeta(),
                        bookDetailMeta = cachedAux?.bookDetailMeta ?: BookDetailMeta(),
                        comicDetailMeta = cachedAux?.comicDetailMeta ?: ComicDetailMeta(),
                        onCoverClick = {},
                        onCoverLoaded = {},
                        onOptionsClick = {},
                        onEditProgress = {},
                        onEditStatus = {},
                        onEditScore = {},
                        onOpenTrackers = {}
                    )
                }
            }

            val hasProgressControls = displayItem.mediaType == MediaType.MOVIE
            val hasBackdrop = backdropTargetUrl != null && sibLayout != DetailsPagePresentation.CENTERED_COVER
            if (hasProgressControls) {
                Spacer(modifier = Modifier.height(if (hasBackdrop) (-10).dp else 4.dp))
                DetailProgressSection(
                    item = displayItem,
                    onUpdateProgress = {},
                    onUpdatePlaytime = {},
                    onTogglePlatform = {},
                    onUpdateStatus = {}
                )
                Spacer(modifier = Modifier.height(4.dp))
            } else {
                Spacer(modifier = Modifier.height(if (hasBackdrop) (-12).dp else 8.dp))
            }

            val siblingResolvedLaunch = remember(
                item,
                localEpubFiles,
                useBuiltInReaderByDefault,
                showExternalLaunchButton
            ) {
                ExternalAppLauncher.resolveDetailLaunchAction(
                    context = sibContext,
                    item = item,
                    localEpubFiles = localEpubFiles,
                    watchedVolumes = emptySet(),
                    useBuiltInReaderByDefault = useBuiltInReaderByDefault,
                    showExternalLaunchButton = showExternalLaunchButton
                )
            }
            if (siblingResolvedLaunch != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 8.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            imageVector = when (siblingResolvedLaunch.action.kind) {
                                ExternalAppLauncher.LaunchKind.NUVIO -> Icons.Default.PlayArrow
                                else -> Icons.Default.AutoStories
                            },
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = siblingResolvedLaunch.action.label,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (!displayItem.synopsis.isNullOrBlank()) {
                DetailSynopsisSection(
                    synopsis = displayItem.synopsis,
                    dominantAccent = dominantAccent,
                    isVisualNovel = displayItem.mediaType == MediaType.VISUAL_NOVEL
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            DetailShowDetailsSection(
                item = displayItem,
                vnDetailMeta = if (displayItem.mediaType == MediaType.VISUAL_NOVEL) cachedAux?.vnDetailMeta else null,
                gameDetailMeta = if (displayItem.mediaType == MediaType.GAME) cachedAux?.gameDetailMeta else null,
                bookDetailMeta = if (displayItem.mediaType == MediaType.BOOK) cachedAux?.bookDetailMeta else null
            )
        }

        // Top floating Back & Options controls pre-rendered on incoming sibling so UI never pops in late
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun UnboxedStatsRow(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    onEditProgress: () -> Unit,
    onEditStatus: () -> Unit,
    onEditScore: () -> Unit,
    onOpenTrackers: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statsCtx = LocalContext.current
    val unboundTrackerMap by remember(statsCtx) {
        (statsCtx.applicationContext as com.omnitrack.app.OmniTrackApplication).preferenceManager.unboundTrackerKeys
    }.collectAsState(initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedUnboundTrackerKeys)
    val boundCount = remember(item, unboundTrackerMap) {
        val suppressed = if (item.id > 0L) unboundTrackerMap[item.id].orEmpty() else emptySet()
        com.omnitrack.app.domain.rules.OmniTrackDisplayRules.countBoundTrackers(
            item = item,
            unboundKeys = suppressed,
            mdblistEnabled = com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistTrackerEnabled
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val strokeW = 1.dp.toPx()
                val dividerColor = Color.White.copy(alpha = 0.10f)
                drawLine(dividerColor, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = strokeW)
                drawLine(dividerColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = strokeW)
            }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Section 1: Option A - Clean Minimalist Counter (Zero pencil icon, Zero +1 badge)
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable { onEditProgress() }
                .padding(vertical = 4.dp, horizontal = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val progressNumber = when {
                item.mediaType == MediaType.GAME || item.mediaType == MediaType.VISUAL_NOVEL ->
                    String.format("%.1f hrs", item.playtimeHours)
                item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.AUDIO_MINUTES ->
                    formatBookDuration(item.bookAudioMinutes ?: 0) ?: "0m"
                item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.PERCENT -> {
                    val tot = item.totalProgress?.takeIf { it > 0.0 }
                    val pct = if (tot != null) ((item.currentProgress / tot) * 100.0).toInt().coerceIn(0, 100) else item.currentProgress.toInt().coerceIn(0, 100)
                    "$pct%"
                }
                else -> "${item.currentProgress.toInt()}${item.totalProgress?.let { " / ${it.toInt()}" } ?: ""}"
            }
            Text(
                text = progressNumber,
                color = TextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.2).sp
            )
            val statsUnitLabel = when {
                item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.AUDIO_MINUTES -> "AUDIOBOOK"
                item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.PERCENT -> "READ"
                item.mediaType == MediaType.NOVEL && com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                    item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                ) == "LIGHT_NOVEL" -> "VOLUMES"
                else -> item.mediaType.unitLabel.uppercase()
            }
            Text(
                text = statsUnitLabel,
                color = AccentArctic,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }

        // Vertical hairline
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(Color.White.copy(alpha = 0.12f))
        )

        // Section 2: Status with Glowing Dot
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { onEditStatus() }
                .padding(vertical = 4.dp, horizontal = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(item.status.statusColor())
            )
            Column {
                Text(
                    text = item.status.labelFor(item.mediaType),
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "STATUS",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        // Vertical hairline
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(Color.White.copy(alpha = 0.12f))
        )

        // Section 3: Rating Score
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { onEditScore() }
                .padding(vertical = 4.dp, horizontal = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = AccentGold,
                modifier = Modifier.size(16.dp)
            )
            Column {
                Text(
                    text = item.userRating?.let { formatSmartRating(it.toDouble()) } ?: "Rate",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "SCORE",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        // Vertical hairline
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(Color.White.copy(alpha = 0.12f))
        )

        // Section 4: Trackers Pill (Chimanew Option 2)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { onOpenTrackers() }
                .padding(vertical = 4.dp, horizontal = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (boundCount > 0) AccentJade else Color.White.copy(alpha = 0.35f))
            )
            Column {
                Text(
                    text = if (boundCount > 0) "$boundCount Bound" else "None",
                    color = if (boundCount > 0) AccentJade else TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "TRACKERS",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}

@Composable
private fun DetailNuvioMetaRow(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    centered: Boolean = false
) {
    val releaseYearText = item.releaseYear?.trim()?.takeIf { it.isNotBlank() }
    val genres = item.categoryNames.split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString(", ")
        .takeIf { it.isNotBlank() }

    val releaseLine = when {
        releaseYearText != null -> releaseYearText
        else -> genres
    }

    val runtimeText = item.runtimeMinutes?.let { minutes ->
        val h = minutes / 60
        val m = minutes % 60
        when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    val ageBadge = item.contentRating?.trim()?.takeIf { it.isNotBlank() }

    if (releaseLine != null || runtimeText != null || ageBadge != null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (centered) {
                Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
            } else {
                Arrangement.spacedBy(14.dp)
            },
            modifier = Modifier
                .then(if (centered) Modifier.fillMaxWidth() else Modifier)
                .padding(vertical = 4.dp)
        ) {
            releaseLine?.let { line ->
                Text(
                    text = line,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            runtimeText?.let { rt ->
                Text(
                    text = rt,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            ageBadge?.let { badge ->
                Box(
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.60f),
                            shape = RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 7.dp, vertical = 2.5.dp)
                ) {
                    Text(
                        text = badge,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailHeroHeaderSection(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    backdropTargetUrl: String?,
    bannerSizing: BannerSizing = BannerSizing.FULL_BLEED,
    bannerBlurDp: Int = 0,
    englishTitle: String? = null,
    romajiTitle: String? = null,
    heroClearLogoUrl: String? = null,
    novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    hiddenRatingSources: Set<String> = emptySet(),
    onLongPressRatingBadge: ((RatingBadgeData) -> Unit)? = null,
    scrollOffsetPx: () -> Float = { 0f },
    stretchPx: () -> Float = { 0f },
    animateOnScroll: Boolean = true,
    showInlineOptionsButton: Boolean = false,
    onToggleTitle: (() -> Unit)? = null,
    onSearchInDiscover: (String) -> Unit = {},
    onAuthorClick: ((String) -> Unit)? = null,
    onAuthorLongClick: ((String) -> Unit)? = null,
    onOptionsClick: () -> Unit,
    onEditProgress: () -> Unit,
    onEditStatus: () -> Unit,
    onEditScore: () -> Unit,
    onOpenTrackers: () -> Unit,
    isPreviewMode: Boolean = false,
    onAddToLibrary: () -> Unit = {}
) {
    val isCinemaShowcase = bannerSizing == BannerSizing.CINEMA_SHOWCASE
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val effectiveClearartUrl = heroClearLogoUrl?.takeIf { it.isNotBlank() }
        ?: item.clearartUrl?.takeIf { it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE) }
        ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(item)?.takeIf {
            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
        }
    var clearartFailed by remember(effectiveClearartUrl) { mutableStateOf(false) }
    val hasClearart = !effectiveClearartUrl.isNullOrBlank() && !clearartFailed
    val titleContext = LocalContext.current

    val renderHeroTitleBlock: @Composable () -> Unit = {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (showInlineOptionsButton) Modifier.padding(horizontal = 40.dp) else Modifier),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { onSearchInDiscover(item.title) },
                            onLongClick = { onToggleTitle?.invoke() }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasClearart) {
                        val logoRequest = remember(effectiveClearartUrl) {
                            ImageRequest.Builder(titleContext)
                                .data(effectiveClearartUrl)
                                .size(720, 240)
                                .scale(coil3.size.Scale.FIT)
                                .precision(coil3.size.Precision.INEXACT)
                                .memoryCacheKey("detail_logo:$effectiveClearartUrl")
                                .placeholderMemoryCacheKey(CoverArtworkCacheKeys.getSlotKey(effectiveClearartUrl))
                                .crossfade(false)
                                .build()
                        }
                        AsyncImage(
                            model = logoRequest,
                            contentDescription = item.title,
                            modifier = Modifier
                                .fillMaxWidth(0.66f)
                                .widthIn(max = 320.dp)
                                .height(80.dp)
                                .padding(bottom = 4.dp),
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.Center,
                            onSuccess = { state -> CoverArtworkCacheKeys.recordSlotKey(effectiveClearartUrl, state.result.memoryCacheKey) },
                                onError = { clearartFailed = true }
                        )
                    } else {
                        Text(
                            text = item.title,
                            color = TextPrimary,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            lineHeight = 29.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (item.nativeTitle != null) {
                    Text(
                        text = item.nativeTitle,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center
                    )
                }
                if (!item.bookAuthor.isNullOrBlank() && item.mediaType !in setOf(MediaType.BOOK, MediaType.FANFICTION)) {
                    val rawAuthor = item.bookAuthor
                    Text(
                        text = "by $rawAuthor",
                        color = AccentGold.copy(alpha = 0.92f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .combinedClickable(
                                onClick = { onAuthorClick?.invoke(rawAuthor) },
                                onLongClick = { onAuthorLongClick?.invoke(rawAuthor) }
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                ) {
                    val heroTypeBadge = when (item.mediaType) {
                        MediaType.MANGA -> com.omnitrack.app.ui.screens.home.inferMangaSubtype(item.originCountry, item.nativeTitle).uppercase()
                        MediaType.NOVEL -> {
                            val sub = com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                                item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                            )
                            if (sub == "LIGHT_NOVEL") "LIGHT NOVEL" else "WEB NOVEL"
                        }
                        MediaType.COMIC -> item.comicFormat?.let { ComicFormat.fromName(it).label.uppercase() } ?: "COMICS"
                        MediaType.FANFICTION -> "${com.omnitrack.app.data.model.FanficSite.fromCode(item.fanficSourceSite).shortBadge} FANFIC"
                        else -> item.mediaType.displayName.uppercase()
                    }
                    Text(
                        text = heroTypeBadge,
                        color = AccentGold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    )
                    val heroSubInfo = when (item.mediaType) {
                        MediaType.NOVEL -> item.originCountry?.uppercase()
                        MediaType.BOOK -> listOfNotNull(
                            bookDetailMeta.literaryForm?.label?.uppercase(),
                            item.releaseYear?.takeIf { it.isNotBlank() },
                            bookDetailMeta.authorName ?: item.bookAuthor
                        ).joinToString(" · ").takeIf { it.isNotBlank() }
                        MediaType.COMIC -> listOfNotNull(
                            comicDetailMeta.publisher ?: item.comicPublisher,
                            item.releaseYear?.takeIf { it.isNotBlank() }
                        ).joinToString(" · ").takeIf { it.isNotBlank() }
                        MediaType.FANFICTION -> listOfNotNull(
                            item.fanficPrimaryFandom,
                            com.omnitrack.app.data.model.formatWordCountShort(item.fanficWordCount).takeIf { it.isNotBlank() },
                            item.bookAuthor
                        ).joinToString(" · ").takeIf { it.isNotBlank() }
                        else -> formatReadablePlatformBadge(item.platform)
                    }
                    if (!heroSubInfo.isNullOrBlank()) {
                        Text(text = " • ", color = TextSecondary, fontSize = 11.sp)
                        Text(text = heroSubInfo, color = TextPrimary, fontSize = 11.5.sp)
                    }
                }
            }

            if (showInlineOptionsButton) {
                IconButton(
                    onClick = onOptionsClick,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Options",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }

    val overlayTitleOnHero = backdropTargetUrl != null && !isCinemaShowcase
    if (backdropTargetUrl != null) {
        val heroContext = LocalContext.current
        val hasManualFraming = kotlin.math.abs(item.bannerFocalX) > 0.01f ||
            kotlin.math.abs(item.bannerFocalY) > 0.01f ||
            kotlin.math.abs(item.bannerZoom - 1f) > 0.01f
        val focusState = rememberBackdropFocusState(cacheKey = backdropTargetUrl, enabled = !hasManualFraming)
        val bannerRequest = remember(backdropTargetUrl, heroContext) {
            val (bannerW, bannerH) = com.omnitrack.app.ui.components.computeHeroBannerBoundsPx(heroContext)
            ImageRequest.Builder(heroContext)
                .data(ArtworkModelResolver.toCoilModel(backdropTargetUrl) ?: backdropTargetUrl)
                .size(bannerW, bannerH)
                .scale(coil3.size.Scale.FILL)
                .precision(coil3.size.Precision.INEXACT)
                .memoryCacheKey("detail_banner:$backdropTargetUrl")
                .placeholderMemoryCacheKey(CoverArtworkCacheKeys.getSlotKey(backdropTargetUrl))
                .crossfade(false)
                .build()
        }
        val effectiveBannerAlignment = if (hasManualFraming) {
            BiasAlignment(item.bannerFocalX.coerceIn(-1f, 1f), item.bannerFocalY.coerceIn(-1f, 1f))
        } else {
            focusState.focusedAlignment(Alignment.Center)
        }
        if (isCinemaShowcase) {
            Box(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(top = 56.dp, start = 20.dp, end = 20.dp, bottom = 14.dp)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .graphicsLayer {
                        if (animateOnScroll) {
                            val sPx = scrollOffsetPx()
                            val stretch = stretchPx()
                            translationY = sPx * 0.16f + stretch * 0.25f
                            alpha = (1f - sPx / (size.height.coerceAtLeast(1f) * 1.15f)).coerceIn(0.15f, 1f)
                        }
                    }
                    .clip(RoundedCornerShape(10.dp))
                    .border(0.6.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            ) {
                AsyncImage(
                    model = bannerRequest,
                    contentDescription = item.title,
                    alignment = effectiveBannerAlignment,
                    onSuccess = { state ->
                        CoverArtworkCacheKeys.recordSlotKey(backdropTargetUrl, state.result.memoryCacheKey)
                        if (!hasManualFraming) focusState.onImageLoaded(state.result.image)
                    },
                    onError = { focusState.onImageFailed() },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val fx = item.bannerFocalX.coerceIn(-1f, 1f)
                            val fy = item.bannerFocalY.coerceIn(-1f, 1f)
                            val effZoom = item.bannerZoom.coerceIn(1f, 2.5f)
                            val stretchZoom = if (animateOnScroll) {
                                1f + stretchPx().coerceAtLeast(0f) / size.height.coerceAtLeast(1f)
                            } else 1f
                            val totalZoom = effZoom * stretchZoom
                            scaleX = totalZoom
                            scaleY = totalZoom
                            translationX = -fx * size.width * (effZoom - 1f) * 0.5f
                            translationY = -fy * size.height * (effZoom - 1f) * 0.5f
                            if (!hasManualFraming) alpha = focusState.revealAlpha
                        }
                        .then(if (bannerBlurDp > 0) Modifier.blur(bannerBlurDp.dp) else Modifier),
                    contentScale = ContentScale.Crop
                )
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val heroHeight = (maxWidth * 1.18f).coerceIn(430.dp, 540.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (animateOnScroll) Modifier.heroStretchHeight(heroHeight, stretchPx)
                            else Modifier.height(heroHeight)
                        )
                        .clipToBounds(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    AsyncImage(
                        model = bannerRequest,
                        contentDescription = item.title,
                        alignment = effectiveBannerAlignment,
                        onSuccess = { state ->
                        CoverArtworkCacheKeys.recordSlotKey(backdropTargetUrl, state.result.memoryCacheKey)
                        if (!hasManualFraming) focusState.onImageLoaded(state.result.image)
                    },
                        onError = { focusState.onImageFailed() },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val fx = item.bannerFocalX.coerceIn(-1f, 1f)
                                val fy = item.bannerFocalY.coerceIn(-1f, 1f)
                                val effZoom = item.bannerZoom.coerceIn(1f, 2.5f) * 1.08f
                                val focusAlpha = if (hasManualFraming) 1f else focusState.revealAlpha
                                if (animateOnScroll) {
                                    val sPx = scrollOffsetPx()
                                    val stretch = stretchPx().coerceAtLeast(0f)
                                    val stretchZoom = 1f + stretch / size.height.coerceAtLeast(1f)
                                    val scrollScale = heroScrollBackdropScale(sPx)
                                    val totalZoom = effZoom * stretchZoom * scrollScale
                                    if (stretch > 0f) {
                                        transformOrigin = TransformOrigin(0.5f, 0f)
                                    }
                                    scaleX = totalZoom
                                    scaleY = totalZoom
                                    translationX = -fx * size.width * (effZoom - 1f) * 0.5f
                                    translationY = -fy * size.height * (effZoom - 1f) * 0.5f + sPx * 0.50f
                                    alpha = heroScrollBackdropAlpha(sPx, size.height) * focusAlpha
                                } else {
                                    scaleX = effZoom
                                    scaleY = effZoom
                                    translationX = -fx * size.width * (effZoom - 1f) * 0.5f
                                    translationY = -fy * size.height * (effZoom - 1f) * 0.5f
                                    alpha = focusAlpha
                                }
                            }
                            .then(if (bannerBlurDp > 0) Modifier.blur(bannerBlurDp.dp) else Modifier),
                        contentScale = ContentScale.Crop
                    )
                    // 1:1 Nuvio Mobile 7-stop cinematic bottom gradient scrim
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.00f to Color.Transparent,
                                        0.16f to AmoledBlack.copy(alpha = 0.04f),
                                        0.32f to AmoledBlack.copy(alpha = 0.14f),
                                        0.50f to AmoledBlack.copy(alpha = 0.34f),
                                        0.68f to AmoledBlack.copy(alpha = 0.62f),
                                        0.84f to AmoledBlack.copy(alpha = 0.84f),
                                        1.00f to AmoledBlack
                                    )
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        renderHeroTitleBlock()
                    }
                }
            }
        }
    } else {
        Spacer(
            modifier = Modifier
                .statusBarsPadding()
                .height(72.dp)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = if (overlayTitleOnHero) 6.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!overlayTitleOnHero) {
            renderHeroTitleBlock()
        }

        if (item.mediaType != MediaType.BOOK && item.mediaType != MediaType.COMIC && item.mediaType != MediaType.FANFICTION) {
            DetailNuvioMetaRow(item = item, centered = true)
        }
        NuvioRatingsRow(
            item = item,
            anilistScore = novelDetailMeta.anilistScore,
            malScore = novelDetailMeta.malScore,
            kitsuScore = novelDetailMeta.kitsuScore,
            mangaUpdatesScore = novelDetailMeta.mangaUpdatesScore,
            bangumiScore = novelDetailMeta.bangumiScore,
            vnDetailMeta = vnDetailMeta,
            gameDetailMeta = gameDetailMeta,
            bookDetailMeta = bookDetailMeta,
            comicDetailMeta = comicDetailMeta,
            hiddenSources = hiddenRatingSources,
            onLongPressBadge = onLongPressRatingBadge,
            centered = true
        )
        if (isPreviewMode) {
            DetailPreviewAddToLibraryBar(
                onAddToLibrary = onAddToLibrary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
            )
        } else {
            UnboxedStatsRow(
                item = item,
                onEditProgress = onEditProgress,
                onEditStatus = onEditStatus,
                onEditScore = onEditScore,
                onOpenTrackers = onOpenTrackers
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailCenteredCoverHeroSection(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    coverImageModel: Any?,
    novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    hiddenRatingSources: Set<String> = emptySet(),
    onLongPressRatingBadge: ((RatingBadgeData) -> Unit)? = null,
    showInlineOptionsButton: Boolean = false,
    onCoverClick: () -> Unit,
    onCoverLongClick: (() -> Unit)? = null,
    onToggleTitle: (() -> Unit)? = null,
    onSearchInDiscover: (String) -> Unit = {},
    onAuthorClick: ((String) -> Unit)? = null,
    onAuthorLongClick: ((String) -> Unit)? = null,
    onOptionsClick: () -> Unit,
    onEditProgress: () -> Unit,
    onEditStatus: () -> Unit,
    onEditScore: () -> Unit,
    onOpenTrackers: () -> Unit,
    isPreviewMode: Boolean = false,
    onAddToLibrary: () -> Unit = {}
) {
    val context = LocalContext.current
    val isEditorialBookLike = item.mediaType in setOf(MediaType.BOOK, MediaType.COMIC, MediaType.FANFICTION)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(44.dp))

        // Centered 2:3 Cover Art with Subtle Radial Ambient Glow
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(220.dp, 260.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                AccentGold.copy(alpha = 0.14f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .width(158.dp)
                    .height(238.dp)
                    .shadow(24.dp, RoundedCornerShape(10.dp), ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .combinedClickable(
                        onClick = { onCoverClick() },
                        onLongClick = { onCoverLongClick?.invoke() }
                    )
            ) {
                val hasJacketImg = coverImageModel != null && (coverImageModel !is String || coverImageModel.isNotBlank())
                if (item.mediaType == MediaType.FANFICTION && !hasJacketImg) {
                    FanficTypographicCover(
                        title = item.title,
                        author = item.bookAuthor,
                        primaryFandom = item.fanficPrimaryFandom,
                        sourceSite = item.fanficSourceSite,
                        ratingCode = item.fanficRating,
                        wordCount = item.fanficWordCount,
                        isCrossover = item.fanficIsCrossover,
                        compact = false,
                        isBlurred = false
                    )
                } else {
                    val healedCover = com.omnitrack.app.data.artwork.CoverAutoHealManager.rememberHealedCoverUrl(
                        url1 = item.customCoverPath,
                        url2 = item.coverUrl,
                        itemKey = com.omnitrack.app.data.artwork.CoverAutoHealManager.itemKeyForEntity(item)
                    )
                    val coverCandidates = remember(healedCover, coverImageModel, item.coverUrl) {
                        buildList {
                            healedCover?.takeIf { it.isNotBlank() }?.let { healed ->
                                (ArtworkModelResolver.toCoilModel(healed) ?: healed).let { m ->
                                    if (!contains(m)) add(m)
                                }
                            }
                            if (coverImageModel != null && (coverImageModel !is String || coverImageModel.isNotBlank())) {
                                if (!contains(coverImageModel)) add(coverImageModel)
                            }
                            ArtworkModelResolver.toCoilModel(item.coverUrl)?.let { m ->
                                if (!contains(m)) add(m)
                            }
                            item.coverUrl.trim().takeIf { it.isNotBlank() }?.let { raw ->
                                if (!contains(raw)) add(raw)
                            }
                        }
                    }
                    var coverAttempt by remember(coverCandidates) { mutableIntStateOf(0) }
                    val activeCoverModel = coverCandidates.getOrNull(coverAttempt) ?: coverImageModel
                    var centeredCoverFailed by remember(activeCoverModel) { mutableStateOf(false) }
                    val hasCenteredRenderableCover = activeCoverModel != null &&
                        (activeCoverModel !is String || activeCoverModel.isNotBlank()) &&
                        !centeredCoverFailed
                    LaunchedEffect(activeCoverModel, healedCover, item.id, item.mediaType) {
                        val isBlankCover = activeCoverModel == null || (activeCoverModel is String && activeCoverModel.isBlank())
                        if (isBlankCover && healedCover == null && item.mediaType != MediaType.FANFICTION) {
                            if (item.id > 0L) {
                                com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealLibraryCover(
                                    context = context,
                                    mediaId = item.id,
                                    failedUrl = item.customCoverPath ?: item.coverUrl
                                )
                            } else {
                                com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealExternalCover(
                                    context = context,
                                    request = with(com.omnitrack.app.data.artwork.CoverAutoHealManager) {
                                        com.omnitrack.app.data.artwork.ExternalCoverHealRequest(
                                            title = item.title,
                                            mediaType = item.mediaType,
                                            nativeTitle = item.nativeTitle,
                                            originCountry = item.originCountry,
                                            anilistId = item.anilistId,
                                            malId = item.malId,
                                            tmdbId = item.tmdbId,
                                            mangadexId = item.mangadexId,
                                            vndbId = item.vndbId,
                                            steamAppId = item.steamAppId,
                                            openLibraryId = item.openLibraryId,
                                            bookAuthor = item.bookAuthor,
                                            comicVineId = item.comicVineId,
                                            failedUrl = item.coverUrl
                                        )
                                    }
                                )
                            }
                        }
                    }
                    if (!hasCenteredRenderableCover && shouldUseEditorialCoverFallback(
                            mediaType = item.mediaType,
                            isCustomEntry = item.isCustomEntry,
                            localEpubUri = item.localEpubUri,
                            localEpubFolderId = item.localEpubFolderId,
                            platform = item.platform
                        )
                    ) {
                        EditorialTypographicCover(
                            title = item.title,
                            author = item.bookAuthor,
                            badgeLabel = resolveEditorialCoverBadge(
                                mediaType = item.mediaType,
                                isCustomEntry = item.isCustomEntry,
                                localEpubUri = item.localEpubUri,
                                platform = item.platform
                            ),
                            footerLabel = item.mediaType.displayName,
                            compact = false
                        )
                    } else {
                        val centeredSlotKey = remember(activeCoverModel, item.customCoverPath, item.coverUrl) {
                            CoverArtworkCacheKeys.getSlotKey(item.customCoverPath)
                                ?: CoverArtworkCacheKeys.getSlotKey(item.coverUrl)
                                ?: CoverArtworkCacheKeys.getSlotKey(activeCoverModel as? String)
                        }
                        val centeredCoverReq = remember(activeCoverModel, context, centeredSlotKey) {
                            ImageRequest.Builder(context)
                                .data(activeCoverModel)
                                .size(2048, 2048)
                                .scale(coil3.size.Scale.FIT)
                                .precision(coil3.size.Precision.INEXACT)
                                .placeholderMemoryCacheKey(centeredSlotKey)
                                .crossfade(false)
                                .build()
                        }
                        AsyncImage(
                            model = centeredCoverReq,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            onSuccess = { state ->
                                CoverArtworkCacheKeys.recordSlotKey(
                                    item.customCoverPath?.takeIf { it.isNotBlank() && it != "NONE" } ?: item.coverUrl,
                                    state.result.memoryCacheKey
                                )
                            },
                            onError = {
                                (activeCoverModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                                    (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                                }
                                if (coverAttempt + 1 < coverCandidates.size) {
                                    coverAttempt += 1
                                } else {
                                    centeredCoverFailed = true
                                    if (item.id > 0L) {
                                        com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealLibraryCover(
                                            context = context,
                                            mediaId = item.id,
                                            failedUrl = (activeCoverModel as? String) ?: item.customCoverPath ?: item.coverUrl
                                        )
                                    } else if (item.mediaType != MediaType.FANFICTION) {
                                        com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealExternalCover(
                                            context = context,
                                            request = com.omnitrack.app.data.artwork.ExternalCoverHealRequest(
                                                title = item.title,
                                                mediaType = item.mediaType,
                                                nativeTitle = item.nativeTitle,
                                                originCountry = item.originCountry,
                                                anilistId = item.anilistId,
                                                malId = item.malId,
                                                tmdbId = item.tmdbId,
                                                mangadexId = item.mangadexId,
                                                vndbId = item.vndbId,
                                                steamAppId = item.steamAppId,
                                                openLibraryId = item.openLibraryId,
                                                bookAuthor = item.bookAuthor,
                                                comicVineId = item.comicVineId,
                                                failedUrl = (activeCoverModel as? String) ?: item.coverUrl
                                            )
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                if (isEditorialBookLike) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to Color.White.copy(alpha = 0.24f),
                                    0.04f to Color.White.copy(alpha = 0.06f),
                                    0.10f to Color.Transparent,
                                    1.0f to Color.Black.copy(alpha = 0.10f)
                                )
                            )
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                )
            }
        }

        // Centered Title, Native Title, Author/Studio, Metadata & Ratings
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (showInlineOptionsButton) Modifier.padding(horizontal = 40.dp) else Modifier),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = 28.sp,
                    maxLines = 3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { onSearchInDiscover(item.title) },
                            onLongClick = { onToggleTitle?.invoke() }
                        )
                )
                if (!item.nativeTitle.isNullOrBlank()) {
                    Text(
                        text = item.nativeTitle,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
                val creditSub = when (item.mediaType) {
                    MediaType.COMIC -> comicDetailMeta.publisher ?: item.comicPublisher ?: item.bookAuthor
                    MediaType.FANFICTION -> item.bookAuthor?.let { "by $it" } ?: item.fanficPrimaryFandom
                    MediaType.BOOK -> (bookDetailMeta.authorName ?: item.bookAuthor)?.let { "by $it" }
                    else -> item.bookAuthor?.let { "by $it" } ?: item.studioOrNetwork
                }
                if (!creditSub.isNullOrBlank()) {
                    val cleanCreator = creditSub.removePrefix("by ").trim()
                    val isClickableCredit = creditSub.startsWith("by ") ||
                        (item.mediaType in setOf(MediaType.BOOK, MediaType.FANFICTION) && !item.bookAuthor.isNullOrBlank())
                    Text(
                        text = creditSub,
                        color = AccentGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        modifier = if (isClickableCredit) {
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .combinedClickable(
                                    onClick = { onAuthorClick?.invoke(cleanCreator) },
                                    onLongClick = { onAuthorLongClick?.invoke(cleanCreator) }
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        } else Modifier
                    )
                }
                val centeredTypeBadge = when (item.mediaType) {
                    MediaType.MANGA -> com.omnitrack.app.ui.screens.home.inferMangaSubtype(item.originCountry, item.nativeTitle).uppercase()
                    MediaType.NOVEL -> {
                        val sub = com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                            item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                        )
                        if (sub == "LIGHT_NOVEL") "LIGHT NOVEL" else "WEB NOVEL"
                    }
                    MediaType.COMIC -> item.comicFormat?.let { ComicFormat.fromName(it).label.uppercase() } ?: "COMICS"
                    MediaType.FANFICTION -> com.omnitrack.app.data.model.FanficSite.fromCode(item.fanficSourceSite).displayName.uppercase()
                    MediaType.BOOK -> bookDetailMeta.literaryForm?.label?.uppercase() ?: "BOOK"
                    else -> item.mediaType.displayName.uppercase()
                }
                val metaParts = when (item.mediaType) {
                    MediaType.COMIC -> listOfNotNull(
                        centeredTypeBadge,
                        comicDetailMeta.startYear ?: item.releaseYear?.takeIf { it.isNotBlank() },
                        (item.totalProgress?.toInt() ?: comicDetailMeta.issueCount)?.takeIf { it > 0 }?.let { "$it ISSUES" }
                    )
                    MediaType.FANFICTION -> listOfNotNull(
                        centeredTypeBadge,
                        item.fanficPrimaryFandom?.uppercase(),
                        com.omnitrack.app.data.model.formatWordCountShort(item.fanficWordCount).takeIf { it.isNotBlank() }?.uppercase(),
                        item.totalProgress?.toInt()?.takeIf { it > 0 }?.let { "$it CH" }
                    )
                    MediaType.BOOK -> listOfNotNull(
                        centeredTypeBadge,
                        item.releaseYear?.takeIf { it.isNotBlank() },
                        item.totalProgress?.toInt()?.takeIf { it > 0 }?.let { "$it PAGES" }
                            ?: bookDetailMeta.pageCount?.takeIf { it > 0 }?.let { "$it PAGES" }
                            ?: bookDetailMeta.lineCount?.takeIf { it > 0 }?.let { "$it LINES" }
                    )
                    MediaType.NOVEL -> listOfNotNull(
                        centeredTypeBadge,
                        item.originCountry?.uppercase(),
                        item.releaseYear?.takeIf { it.isNotBlank() },
                        item.totalProgress?.toInt()?.takeIf { it > 0 }?.let {
                            if (centeredTypeBadge == "LIGHT NOVEL") "$it VOL" else "$it CH"
                        }
                    )
                    else -> listOfNotNull(
                        centeredTypeBadge,
                        formatReadablePlatformBadge(item.platform)?.uppercase()
                    )
                }.joinToString(" · ")
                Text(
                    text = metaParts,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    textAlign = TextAlign.Center
                )
            }

            if (showInlineOptionsButton) {
                IconButton(
                    onClick = onOptionsClick,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Options",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        if (!isEditorialBookLike) {
            DetailNuvioMetaRow(item = item, centered = true)
        }
        NuvioRatingsRow(
            item = item,
            anilistScore = novelDetailMeta.anilistScore,
            malScore = novelDetailMeta.malScore,
            kitsuScore = novelDetailMeta.kitsuScore,
            mangaUpdatesScore = novelDetailMeta.mangaUpdatesScore,
            bangumiScore = novelDetailMeta.bangumiScore,
            vnDetailMeta = vnDetailMeta,
            gameDetailMeta = gameDetailMeta,
            bookDetailMeta = bookDetailMeta,
            comicDetailMeta = comicDetailMeta,
            hiddenSources = hiddenRatingSources,
            onLongPressBadge = onLongPressRatingBadge,
            centered = true
        )
        if (isPreviewMode) {
            DetailPreviewAddToLibraryBar(
                onAddToLibrary = onAddToLibrary,
                modifier = Modifier.padding(vertical = 10.dp)
            )
        } else {
            UnboxedStatsRow(
                item = item,
                onEditProgress = onEditProgress,
                onEditStatus = onEditStatus,
                onEditScore = onEditScore,
                onOpenTrackers = onOpenTrackers
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailClassicHeaderSection(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    coverImageModel: Any?,
    backdropTargetUrl: String?,
    bannerBlurDp: Int = 0,
    englishTitle: String? = null,
    romajiTitle: String? = null,
    heroClearLogoUrl: String? = null,
    novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    hiddenRatingSources: Set<String> = emptySet(),
    onLongPressRatingBadge: ((RatingBadgeData) -> Unit)? = null,
    scrollOffsetPx: () -> Float = { 0f },
    stretchPx: () -> Float = { 0f },
    animateOnScroll: Boolean = true,
    onToggleTitle: (() -> Unit)? = null,
    onSearchInDiscover: (String) -> Unit = {},
    onAuthorClick: ((String) -> Unit)? = null,
    onAuthorLongClick: ((String) -> Unit)? = null,
    onCoverClick: () -> Unit,
    onCoverLongClick: (() -> Unit)? = null,
    onCoverLoaded: (String) -> Unit,
    onOptionsClick: () -> Unit,
    onEditProgress: () -> Unit,
    onEditStatus: () -> Unit,
    onEditScore: () -> Unit,
    onOpenTrackers: () -> Unit,
    isPreviewMode: Boolean = false,
    onAddToLibrary: () -> Unit = {}
) {
    val hasBackdrop = backdropTargetUrl != null
    val posterOffset = if (hasBackdrop) (-50).dp else 0.dp
    val statsOffset = if (hasBackdrop) (-30).dp else 0.dp

    if (hasBackdrop) {
        val hasManualFraming = kotlin.math.abs(item.bannerFocalX) > 0.01f ||
            kotlin.math.abs(item.bannerFocalY) > 0.01f ||
            kotlin.math.abs(item.bannerZoom - 1f) > 0.01f
        val focusState = rememberBackdropFocusState(cacheKey = backdropTargetUrl, enabled = !hasManualFraming)
        val effectiveBannerAlignment = if (hasManualFraming) {
            BiasAlignment(item.bannerFocalX.coerceIn(-1f, 1f), item.bannerFocalY.coerceIn(-1f, 1f))
        } else {
            focusState.focusedAlignment(Alignment.Center)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (animateOnScroll) Modifier.heroStretchHeight(350.dp, stretchPx)
                    else Modifier.height(350.dp)
                )
                .clipToBounds()
                .featherArtwork(startYRatio = 0.50f)
        ) {
            val classicContext = LocalContext.current
            val bannerRequest = remember(backdropTargetUrl, classicContext) {
                val (bannerW, bannerH) = com.omnitrack.app.ui.components.computeHeroBannerBoundsPx(classicContext)
                ImageRequest.Builder(classicContext)
                    .data(ArtworkModelResolver.toCoilModel(backdropTargetUrl) ?: backdropTargetUrl)
                    .size(bannerW, bannerH)
                    .scale(coil3.size.Scale.FILL)
                    .precision(coil3.size.Precision.INEXACT)
                    .memoryCacheKey("detail_banner:$backdropTargetUrl")
                    .placeholderMemoryCacheKey(CoverArtworkCacheKeys.getSlotKey(backdropTargetUrl))
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = bannerRequest,
                contentDescription = null,
                alignment = effectiveBannerAlignment,
                onSuccess = { state ->
                        CoverArtworkCacheKeys.recordSlotKey(backdropTargetUrl, state.result.memoryCacheKey)
                        if (!hasManualFraming) focusState.onImageLoaded(state.result.image)
                    },
                onError = { focusState.onImageFailed() },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val fx = item.bannerFocalX.coerceIn(-1f, 1f)
                        val fy = item.bannerFocalY.coerceIn(-1f, 1f)
                        val effZoom = item.bannerZoom.coerceIn(1f, 2.5f)
                        val focusAlpha = if (hasManualFraming) 1f else focusState.revealAlpha
                        if (animateOnScroll) {
                            val sPx = scrollOffsetPx()
                            val stretch = stretchPx().coerceAtLeast(0f)
                            val stretchZoom = 1f + stretch / size.height.coerceAtLeast(1f)
                            val scrollScale = heroScrollBackdropScale(sPx)
                            val totalZoom = effZoom * stretchZoom * scrollScale
                            if (stretch > 0f) {
                                transformOrigin = TransformOrigin(0.5f, 0f)
                            }
                            scaleX = totalZoom
                            scaleY = totalZoom
                            translationX = -fx * size.width * (effZoom - 1f) * 0.5f
                            translationY = -fy * size.height * (effZoom - 1f) * 0.5f + sPx * 0.48f
                            alpha = heroScrollBackdropAlpha(sPx, size.height) * focusAlpha
                        } else {
                            scaleX = effZoom
                            scaleY = effZoom
                            translationX = -fx * size.width * (effZoom - 1f) * 0.5f
                            translationY = -fy * size.height * (effZoom - 1f) * 0.5f
                            alpha = focusAlpha
                        }
                    }
                    .then(if (bannerBlurDp > 0) Modifier.blur(bannerBlurDp.dp) else Modifier),
                contentScale = ContentScale.Crop
            )
        }
    } else {
        Spacer(
            modifier = Modifier
                .statusBarsPadding()
                .height(56.dp + 16.dp)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .offset(y = posterOffset),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Box(
            modifier = Modifier
                .width(120.dp)
                .aspectRatio(0.68f)
                .shadow(18.dp, RoundedCornerShape(14.dp))
                .clip(RoundedCornerShape(14.dp))
                .combinedClickable(
                    onClick = { onCoverClick() },
                    onLongClick = { onCoverLongClick?.invoke() }
                )
        ) {
            val hasClassicCoverImg = coverImageModel != null && (coverImageModel !is String || coverImageModel.isNotBlank())
            if (item.mediaType == MediaType.FANFICTION && !hasClassicCoverImg) {
                FanficTypographicCover(
                    title = item.title,
                    author = item.bookAuthor,
                    primaryFandom = item.fanficPrimaryFandom,
                    sourceSite = item.fanficSourceSite,
                    ratingCode = item.fanficRating,
                    wordCount = item.fanficWordCount,
                    isCrossover = item.fanficIsCrossover,
                    compact = true,
                    isBlurred = false
                )
            } else {
                val coverContext = LocalContext.current
                val healedClassicCover = com.omnitrack.app.data.artwork.CoverAutoHealManager.rememberHealedCoverUrl(
                    url1 = item.customCoverPath,
                    url2 = item.coverUrl,
                    itemKey = com.omnitrack.app.data.artwork.CoverAutoHealManager.itemKeyForEntity(item)
                )
                val classicCoverCandidates = remember(healedClassicCover, coverImageModel, item.coverUrl) {
                    buildList {
                        healedClassicCover?.takeIf { it.isNotBlank() }?.let { healed ->
                            (ArtworkModelResolver.toCoilModel(healed) ?: healed).let { m ->
                                if (!contains(m)) add(m)
                            }
                        }
                        if (coverImageModel != null && (coverImageModel !is String || coverImageModel.isNotBlank())) {
                            if (!contains(coverImageModel)) add(coverImageModel)
                        }
                        ArtworkModelResolver.toCoilModel(item.coverUrl)?.let { m ->
                            if (!contains(m)) add(m)
                        }
                        item.coverUrl.trim().takeIf { it.isNotBlank() }?.let { raw ->
                            if (!contains(raw)) add(raw)
                        }
                    }
                }
                var classicCoverAttempt by remember(classicCoverCandidates) { mutableIntStateOf(0) }
                val activeClassicCover = classicCoverCandidates.getOrNull(classicCoverAttempt) ?: coverImageModel
                var classicCoverFailed by remember(activeClassicCover) { mutableStateOf(false) }
                val hasClassicRenderableCover = activeClassicCover != null &&
                    (activeClassicCover !is String || activeClassicCover.isNotBlank()) &&
                    !classicCoverFailed
                LaunchedEffect(activeClassicCover, healedClassicCover, item.id, item.mediaType) {
                    val isBlankCover = activeClassicCover == null || (activeClassicCover is String && activeClassicCover.isBlank())
                    if (isBlankCover && healedClassicCover == null && item.mediaType != MediaType.FANFICTION) {
                        if (item.id > 0L) {
                            com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealLibraryCover(
                                context = coverContext,
                                mediaId = item.id,
                                failedUrl = item.customCoverPath ?: item.coverUrl
                            )
                        } else {
                            com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealExternalCover(
                                context = coverContext,
                                request = com.omnitrack.app.data.artwork.ExternalCoverHealRequest(
                                    title = item.title,
                                    mediaType = item.mediaType,
                                    nativeTitle = item.nativeTitle,
                                    originCountry = item.originCountry,
                                    anilistId = item.anilistId,
                                    malId = item.malId,
                                    tmdbId = item.tmdbId,
                                    mangadexId = item.mangadexId,
                                    vndbId = item.vndbId,
                                    steamAppId = item.steamAppId,
                                    openLibraryId = item.openLibraryId,
                                    bookAuthor = item.bookAuthor,
                                    comicVineId = item.comicVineId,
                                    failedUrl = item.coverUrl
                                )
                            )
                        }
                    }
                }
                if (!hasClassicRenderableCover && shouldUseEditorialCoverFallback(
                        mediaType = item.mediaType,
                        isCustomEntry = item.isCustomEntry,
                        localEpubUri = item.localEpubUri,
                        localEpubFolderId = item.localEpubFolderId,
                        platform = item.platform
                    )
                ) {
                    EditorialTypographicCover(
                        title = item.title,
                        author = item.bookAuthor,
                        badgeLabel = resolveEditorialCoverBadge(
                            mediaType = item.mediaType,
                            isCustomEntry = item.isCustomEntry,
                            localEpubUri = item.localEpubUri,
                            platform = item.platform
                        ),
                        footerLabel = item.mediaType.displayName,
                        compact = true
                    )
                } else {
                    val classicSlotKey = remember(activeClassicCover, item.customCoverPath, item.coverUrl) {
                        CoverArtworkCacheKeys.getSlotKey(item.customCoverPath)
                            ?: CoverArtworkCacheKeys.getSlotKey(item.coverUrl)
                            ?: CoverArtworkCacheKeys.getSlotKey(activeClassicCover as? String)
                    }
                    val classicCoverReq = remember(activeClassicCover, coverContext, classicSlotKey) {
                        ImageRequest.Builder(coverContext)
                            .data(activeClassicCover)
                            .size(2048, 2048)
                            .scale(coil3.size.Scale.FIT)
                            .precision(coil3.size.Precision.INEXACT)
                            .placeholderMemoryCacheKey(classicSlotKey)
                            .crossfade(false)
                            .build()
                    }
                    AsyncImage(
                        model = classicCoverReq,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        onError = {
                            (activeClassicCover as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                                (coverContext.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                            }
                            if (classicCoverAttempt + 1 < classicCoverCandidates.size) {
                                classicCoverAttempt += 1
                            } else {
                                classicCoverFailed = true
                                if (item.id > 0L) {
                                    com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealLibraryCover(
                                        context = coverContext,
                                        mediaId = item.id,
                                        failedUrl = (activeClassicCover as? String) ?: item.customCoverPath ?: item.coverUrl
                                    )
                                } else if (item.mediaType != MediaType.FANFICTION) {
                                    com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealExternalCover(
                                        context = coverContext,
                                        request = com.omnitrack.app.data.artwork.ExternalCoverHealRequest(
                                            title = item.title,
                                            mediaType = item.mediaType,
                                            nativeTitle = item.nativeTitle,
                                            originCountry = item.originCountry,
                                            anilistId = item.anilistId,
                                            malId = item.malId,
                                            tmdbId = item.tmdbId,
                                            mangadexId = item.mangadexId,
                                            vndbId = item.vndbId,
                                            steamAppId = item.steamAppId,
                                            openLibraryId = item.openLibraryId,
                                            bookAuthor = item.bookAuthor,
                                            comicVineId = item.comicVineId,
                                            failedUrl = (activeClassicCover as? String) ?: item.coverUrl
                                        )
                                    )
                                }
                            }
                        },
                        onSuccess = { state ->
                            CoverArtworkCacheKeys.recordSlotKey(
                                item.customCoverPath?.takeIf { it.isNotBlank() && it != "NONE" } ?: item.coverUrl,
                                state.result.memoryCacheKey
                            )
                            if (activeClassicCover is String) {
                                onCoverLoaded(activeClassicCover)
                            }
                        }
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
                    val effectiveClearartUrl = heroClearLogoUrl?.takeIf { it.isNotBlank() }
                        ?: item.clearartUrl?.takeIf { it.isNotBlank() && (!it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE) }
                        ?: com.omnitrack.app.data.enrichment.EnrichmentRepository.getCachedClearart(item)?.takeIf {
                            !it.contains("thetvdb.com") || pref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.NATIVE
                        }
                    var clearartFailed by remember(effectiveClearartUrl) { mutableStateOf(false) }
                    val hasClearart = !effectiveClearartUrl.isNullOrBlank() && !clearartFailed
                    val context = LocalContext.current

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = { onSearchInDiscover(item.title) },
                                onLongClick = { onToggleTitle?.invoke() }
                            ),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (hasClearart) {
                            val logoRequest = remember(effectiveClearartUrl) {
                                ImageRequest.Builder(context)
                                    .data(effectiveClearartUrl)
                                    .size(720, 240)
                                    .scale(coil3.size.Scale.FIT)
                                    .precision(coil3.size.Precision.INEXACT)
                                    .memoryCacheKey("detail_logo:$effectiveClearartUrl")
                                    .placeholderMemoryCacheKey(CoverArtworkCacheKeys.getSlotKey(effectiveClearartUrl))
                                    .crossfade(false)
                                    .build()
                            }
                            AsyncImage(
                                model = logoRequest,
                                contentDescription = item.title,
                                modifier = Modifier
                                    .fillMaxWidth(0.75f)
                                    .widthIn(max = 280.dp)
                                    .height(68.dp)
                                    .padding(bottom = 2.dp),
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.CenterStart,
                                onSuccess = { state -> CoverArtworkCacheKeys.recordSlotKey(effectiveClearartUrl, state.result.memoryCacheKey) },
                                onError = { clearartFailed = true }
                            )
                        } else {
                            Text(
                                text = item.title,
                                color = TextPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 27.sp
                            )
                        }
                    }

                    if (item.nativeTitle != null) {
                        Text(
                            text = item.nativeTitle,
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!item.bookAuthor.isNullOrBlank() && item.mediaType !in setOf(MediaType.BOOK, MediaType.FANFICTION)) {
                        val rawAuthor = item.bookAuthor
                        Text(
                            text = "by $rawAuthor",
                            color = AccentGold.copy(alpha = 0.92f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .combinedClickable(
                                    onClick = { onAuthorClick?.invoke(rawAuthor) },
                                    onLongClick = { onAuthorLongClick?.invoke(rawAuthor) }
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onOptionsClick,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Options",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val compactTypeBadge = when (item.mediaType) {
                    MediaType.MANGA -> com.omnitrack.app.ui.screens.home.inferMangaSubtype(item.originCountry, item.nativeTitle).uppercase()
                    MediaType.NOVEL -> {
                        val sub = com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                            item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                        )
                        if (sub == "LIGHT_NOVEL") "LIGHT NOVEL" else "WEB NOVEL"
                    }
                    MediaType.COMIC -> item.comicFormat?.let { ComicFormat.fromName(it).label.uppercase() } ?: "COMICS"
                    MediaType.FANFICTION -> "${com.omnitrack.app.data.model.FanficSite.fromCode(item.fanficSourceSite).shortBadge} FANFIC"
                    else -> item.mediaType.displayName.uppercase()
                }
                Text(
                    text = compactTypeBadge,
                    color = AccentGold,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                val compactSubInfo = when (item.mediaType) {
                    MediaType.NOVEL -> item.originCountry?.uppercase()
                    MediaType.BOOK -> listOfNotNull(
                        bookDetailMeta.literaryForm?.label?.uppercase(),
                        item.releaseYear?.takeIf { it.isNotBlank() },
                        bookDetailMeta.authorName ?: item.bookAuthor
                    ).joinToString(" · ").takeIf { it.isNotBlank() }
                    MediaType.COMIC -> listOfNotNull(
                        comicDetailMeta.publisher ?: item.comicPublisher,
                        item.releaseYear?.takeIf { it.isNotBlank() }
                    ).joinToString(" · ").takeIf { it.isNotBlank() }
                    MediaType.FANFICTION -> listOfNotNull(
                        item.fanficPrimaryFandom,
                        com.omnitrack.app.data.model.formatWordCountShort(item.fanficWordCount).takeIf { it.isNotBlank() },
                        item.bookAuthor
                    ).joinToString(" · ").takeIf { it.isNotBlank() }
                    else -> formatReadablePlatformBadge(item.platform)
                }
                if (!compactSubInfo.isNullOrBlank()) {
                    Text(text = " • ", color = TextSecondary, fontSize = 10.5.sp)
                    Text(text = compactSubInfo, color = TextPrimary, fontSize = 11.sp)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .offset(y = statsOffset)
    ) {
        Column {
            if (item.mediaType != MediaType.BOOK && item.mediaType != MediaType.COMIC) {
                DetailNuvioMetaRow(item = item)
            }
            NuvioRatingsRow(
                item = item,
                anilistScore = novelDetailMeta.anilistScore,
                malScore = novelDetailMeta.malScore,
                kitsuScore = novelDetailMeta.kitsuScore,
                mangaUpdatesScore = novelDetailMeta.mangaUpdatesScore,
                bangumiScore = novelDetailMeta.bangumiScore,
                vnDetailMeta = vnDetailMeta,
                gameDetailMeta = gameDetailMeta,
                bookDetailMeta = bookDetailMeta,
                comicDetailMeta = comicDetailMeta,
                hiddenSources = hiddenRatingSources,
                onLongPressBadge = onLongPressRatingBadge
            )
            if (isPreviewMode) {
                DetailPreviewAddToLibraryBar(
                    onAddToLibrary = onAddToLibrary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 10.dp)
                )
            } else {
                UnboxedStatsRow(
                    item = item,
                    onEditProgress = onEditProgress,
                    onEditStatus = onEditStatus,
                    onEditScore = onEditScore,
                    onOpenTrackers = onOpenTrackers
                )
            }
        }
    }
}

@Composable
private fun DetailPreviewAddToLibraryBar(
    onAddToLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onAddToLibrary,
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = AccentGold,
            contentColor = OnAccentColor
        )
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            tint = OnAccentColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Add to Library",
            color = OnAccentColor,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun findAwardWinnerLibraryMatch(
    library: List<MediaItemEntity>,
    winner: AwardWinnerEntry
): MediaItemEntity? {
    val winnerImdb = winner.imdbId?.trim()?.takeIf { it.isNotBlank() }
    if (winnerImdb != null) {
        library.firstOrNull { it.imdbId?.trim()?.equals(winnerImdb, ignoreCase = true) == true }?.let { return it }
    }
    val winnerTmdb = winner.tmdbId?.takeIf { it > 0L }
    if (winnerTmdb != null) {
        val isWinnerMovie = winner.mediaType == MediaType.MOVIE
        library.firstOrNull {
            it.tmdbId == winnerTmdb && (it.mediaType == MediaType.MOVIE) == isWinnerMovie
        }?.let { return it }
    }
    fun normalizeAwardTitle(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]"), "")
    val normWinnerTitle = normalizeAwardTitle(winner.title)
    if (normWinnerTitle.isBlank()) return null
    library.firstOrNull {
        it.mediaType == winner.mediaType && normalizeAwardTitle(it.title) == normWinnerTitle
    }?.let { return it }
    val winnerYear = winner.year?.toString()
    if (winnerYear != null) {
        library.firstOrNull {
            it.releaseYear == winnerYear && normalizeAwardTitle(it.title) == normWinnerTitle
        }?.let { return it }
    }
    return library.firstOrNull { normalizeAwardTitle(it.title) == normWinnerTitle }
}

@Composable
private fun DetailSynopsisSection(
    synopsis: String,
    dominantAccent: Color,
    isVisualNovel: Boolean = false,
    vnSpoilerLevel: VnSpoilerLevel = VnSpoilerLevel.MINOR
) {
    val context = LocalContext.current
    var synopsisExpanded by remember { mutableStateOf(false) }
    var canExpandSynopsis by remember { mutableStateOf(false) }
    var revealedSpoilerIndices by remember(synopsis) { mutableStateOf<Set<Int>>(emptySet()) }
    var isSpeaking by remember { mutableStateOf(false) }
    var ttsInstance by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }

    val baseClean = remember(synopsis) {
        synopsis
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]*>"""), "")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .replace(Regex("""\s*[\(\[]\s*$"""), "")
            .trim()
    }
    val vnSegments = remember(baseClean, isVisualNovel) {
        if (isVisualNovel) parseVndbBbCodeSegments(baseClean) else emptyList()
    }
    val hasInlineVnSpoilers = remember(vnSegments) { vnSegments.any { it.second } }
    val cleanText = remember(baseClean, vnSegments, hasInlineVnSpoilers, isVisualNovel) {
        when {
            hasInlineVnSpoilers -> vnSegments.filter { !it.second }.joinToString(" ") { it.first.trim() }.trim()
            isVisualNovel -> vnSegments.joinToString("") { it.first }.trim()
            else -> baseClean
        }
    }

    LaunchedEffect(cleanText) {
        if (isSpeaking) {
            ttsInstance?.stop()
            isSpeaking = false
        }
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            ttsInstance?.stop()
            ttsInstance?.shutdown()
            ttsInstance = null
        }
    }

    if (cleanText.isBlank() && !hasInlineVnSpoilers) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp)
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Overview",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )

            // Dartotsu Synopsis SpeakButton
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isSpeaking) dominantAccent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f))
                    .clickable {
                        if (isSpeaking) {
                            ttsInstance?.stop()
                            isSpeaking = false
                        } else {
                            val existing = ttsInstance
                            if (existing != null) {
                                existing.speak(cleanText, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "synopsis_tts")
                                isSpeaking = true
                            } else {
                                isSpeaking = true
                                var createdTts: android.speech.tts.TextToSpeech? = null
                                createdTts = android.speech.tts.TextToSpeech(context) { status ->
                                    if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                                        createdTts?.language = java.util.Locale.ENGLISH
                                        createdTts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                                            override fun onStart(utteranceId: String?) { isSpeaking = true }
                                            override fun onDone(utteranceId: String?) { isSpeaking = false }
                                            @Deprecated("Deprecated in Java")
                                            override fun onError(utteranceId: String?) { isSpeaking = false }
                                        })
                                        createdTts?.speak(cleanText, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "synopsis_tts")
                                    } else {
                                        isSpeaking = false
                                    }
                                }
                                ttsInstance = createdTts
                            }
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Default.StopCircle else Icons.Default.VolumeUp,
                        contentDescription = if (isSpeaking) "Stop reading" else "Read synopsis",
                        tint = if (isSpeaking) dominantAccent else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isSpeaking) "Stop" else "Listen",
                        color = if (isSpeaking) dominantAccent else Color.White.copy(alpha = 0.85f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = canExpandSynopsis && (!hasInlineVnSpoilers || !synopsisExpanded),
                    onClick = { synopsisExpanded = !synopsisExpanded }
                )
        ) {
            if (isVisualNovel && hasInlineVnSpoilers && synopsisExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    vnSegments.forEachIndexed { idx, (segText, isSpoilerSeg) ->
                        if (isSpoilerSeg && vnSpoilerLevel != VnSpoilerLevel.ALL && idx !in revealedSpoilerIndices) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(6.dp))
                                    .clickable { revealedSpoilerIndices = revealedSpoilerIndices + idx }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "Spoiler — tap to reveal",
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        } else {
                            Text(
                                text = segText.trim(),
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }
            } else {
                val previewText = if (hasInlineVnSpoilers && cleanText.isBlank()) {
                    "[Contains plot spoiler — tap to expand]"
                } else {
                    cleanText
                }
                FormattedRichText(
                    rawText = previewText,
                    color = TextPrimary,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    maxLines = if (synopsisExpanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { textLayoutResult ->
                        if (!synopsisExpanded) {
                            canExpandSynopsis = textLayoutResult.hasVisualOverflow ||
                                textLayoutResult.lineCount > 3 ||
                                hasInlineVnSpoilers
                        }
                    }
                )
            }
        }
        if (canExpandSynopsis) {
            Text(
                text = if (synopsisExpanded) "Show less" else "Read more",
                color = dominantAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable { synopsisExpanded = !synopsisExpanded }
                    .padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun DetailProgressSection(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    onUpdateProgress: (Double) -> Unit,
    onUpdatePlaytime: (Double) -> Unit,
    onTogglePlatform: (String) -> Unit,
    onUpdateStatus: (TrackingStatus) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when (item.mediaType) {
            MediaType.MANGA, MediaType.NOVEL, MediaType.COMIC, MediaType.FANFICTION -> {
                ChapterStepper(
                    unitLabel = item.mediaType.unitLabel,
                    currentProgress = item.currentProgress,
                    totalProgress = item.totalProgress,
                    onProgressChanged = onUpdateProgress
                )
            }

            MediaType.GAME -> {
                // Retired legacy boxed GameProgressCard; rendered by borderless DetailGameTrackingSection
            }

            MediaType.VISUAL_NOVEL -> {
                ChapterStepper(
                    unitLabel = item.mediaType.unitLabel,
                    currentProgress = item.currentProgress,
                    totalProgress = item.totalProgress,
                    onProgressChanged = onUpdateProgress,
                    isDecimal = true,
                    step = 0.5
                )
            }

            MediaType.MOVIE -> {
                val isWatched = item.status == TrackingStatus.COMPLETED
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdateStatus(
                                if (isWatched) TrackingStatus.PLAN_TO_TRACK else TrackingStatus.COMPLETED
                            )
                        }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (isWatched) AccentJade else Color(0x22FFFFFF)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isWatched) {
                                Text("✓", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            text = if (isWatched) "Watched" else "Mark as Watched",
                            color = if (isWatched) AccentJade else TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        )
                    }

                    Text(
                        text = if (isWatched) "Completed" else "Plan to Watch",
                        color = if (isWatched) AccentJade else TextMuted,
                        fontSize = 13.sp
                    )
                }
            }

            else -> {}
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailOptionsMenuBottomSheet(
    presentationSettings: PresentationSettings,
    isCustomEntry: Boolean = false,
    canLinkEditions: Boolean = false,
    canMoveToGroup: Boolean = false,
    canManageSeasons: Boolean = false,
    onDismiss: () -> Unit,
    onManageSeasons: () -> Unit = {},
    onLinkEditions: () -> Unit = {},
    onMoveToGroup: () -> Unit = {},
    onToggleTitleLanguage: () -> Unit = {},
    onEditDetails: () -> Unit = {},
    onMatchAndEnrich: () -> Unit = {},
    onChangeArtwork: () -> Unit,
    onClearEntryCache: () -> Unit = {},
    onToggleLayout: () -> Unit,
    onManageRatings: () -> Unit = {},
    onRemoveFromLibrary: () -> Unit
) {
    val optionsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = optionsSheetState,
        containerColor = AmoledBlack,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Entry Options",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            // 1. Edit Details
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onEditDetails() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Edit Details",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Modify title, author, synopsis, progress & metadata lock",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            // 2. Match & Enrich Online (shown for custom / manual-locked entries)
            if (isCustomEntry) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onMatchAndEnrich() }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Match & Enrich Online",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "One-time fetch of online trailers, reviews & metadata",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // 3. Change Artwork
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onChangeArtwork() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Change Artwork, Framing & Roles",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Pick covers/banners, pan & zoom banner focal point, swap roles",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            // 3b. Clear Entry Cache (title logo, artwork & metadata)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onClearEntryCache() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Clear Entry Cache",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Clear cached title logo, artwork & metadata for this entry",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            // 2. Toggle Layout (Hero vs Classic Poster)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onToggleLayout() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ViewCarousel,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Toggle Layout",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = when (presentationSettings.detailsPagePresentation) {
                            DetailsPagePresentation.HERO -> "Current: Banner Only (Tap for Centered Cover)"
                            DetailsPagePresentation.CENTERED_COVER -> "Current: Centered Cover (Tap for Classic)"
                            DetailsPagePresentation.CLASSIC -> "Current: Classic Poster (Tap for Banner Only)"
                        },
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }

            // Switch Title Language
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onToggleTitleLanguage() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Translate,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Switch Title Language",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Cycle between English, Romaji, and native title",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }

            // Manage Ratings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onManageRatings() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Manage Ratings",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Show or hide individual rating badges on Details & Home banner",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
            }

            if (canManageSeasons) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onManageSeasons() }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ViewCarousel,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Merge & Customize Seasons",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Add sequels, movies, OVAs, reorder, rename or customize covers",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (canLinkEditions) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onLinkEditions() }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Link / Combine Edition",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Connect Anime, Manga, Novel, Book, or Game adaptations together",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (canMoveToGroup) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onMoveToGroup() }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "Move to Group",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Place this entry inside a themed folder in your library",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // 3. Remove from Library
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onRemoveFromLibrary() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = Color(0xFFEF4444),
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Remove from Library",
                        color = Color(0xFFEF4444),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Delete this media entry and its local cache",
                        color = Color(0xFFEF4444).copy(alpha = 0.7f),
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
