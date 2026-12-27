package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import com.omnitrack.app.ui.theme.AccentJade
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DetailSectionItem
import com.omnitrack.app.data.preferences.DetailSectionKey
import com.omnitrack.app.data.preferences.DetailsPageLayoutDefaults
import com.omnitrack.app.data.preferences.DetailsPagePresentation
import com.omnitrack.app.data.preferences.EditionsSwitcherStyle
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import com.omnitrack.app.ui.components.CoverGlowBox
import com.omnitrack.app.ui.components.rememberArtworkBackdrop
import com.omnitrack.app.ui.components.rememberCoverDominantColor
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.ui.screens.detail.components.CrossMediumEditionsSection
import com.omnitrack.app.ui.screens.detail.components.DetailLocalEpubSection
import com.omnitrack.app.ui.screens.detail.components.DetailPersonalNotesSection
import com.omnitrack.app.ui.screens.detail.components.DetailShowDetailsSection
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.PlayArrow
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary

internal fun hasAuthenticDetailBanner(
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
internal fun SiblingDetailPreview(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    presentationSettings: PresentationSettings,
    customPosterPattern: String = "",
    localEpubFiles: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity> = emptyList(),
    useBuiltInReaderByDefault: Boolean = true,
    showExternalLaunchButton: Boolean = false,
    sectionOrder: List<DetailSectionItem> = DetailsPageLayoutDefaults.defaultSectionsFor(item.mediaType),
    crossMediumEditions: List<MediaItemEntity> = emptyList(),
    editionsSwitcherStyle: EditionsSwitcherStyle = EditionsSwitcherStyle.SMART_LABELS,
    customEditionLabels: Map<Long, String> = emptyMap(),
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

            if (localEpubFiles.isNotEmpty() ||
                (displayItem.id > 0L && (displayItem.mediaType == MediaType.NOVEL || displayItem.mediaType == MediaType.BOOK || displayItem.mediaType == MediaType.FANFICTION))
            ) {
                val hasOnlineMeta = displayItem.anilistId != null ||
                    displayItem.malId != null ||
                    !displayItem.hardcoverId.isNullOrBlank() ||
                    !displayItem.openLibraryId.isNullOrBlank() ||
                    !displayItem.fanficSourceUrl.isNullOrBlank()
                DetailLocalEpubSection(
                    epubs = localEpubFiles,
                    hasOnlineMetadata = hasOnlineMeta,
                    showOnlineLinkButton = displayItem.mediaType != MediaType.FANFICTION,
                    watchedVolumes = emptySet(),
                    onOpenEpub = {},
                    onAddManualEpubs = {},
                    onRenameEpub = { _, _ -> },
                    onUnlinkEpub = {},
                    onLinkOnlineMetadata = {},
                    onUnlinkOnlineMetadata = {},
                    onToggleEpubRead = { _, _, _ -> },
                    onReorderEpubs = {},
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }

            // Mirror the live DetailScreen's exact enabled section order across ALL categories
            // so swiping never flashes a stale "Reading Details" block that flips to "Editions & Adaptations".
            val enabledSections = remember(sectionOrder, displayItem.mediaType) {
                sectionOrder.filter { it.isEnabled }
            }
            var renderedBelowFold = 0
            for (sectionItem in enabledSections) {
                if (renderedBelowFold >= 2) break
                when (sectionItem.key) {
                    DetailSectionKey.CROSS_MEDIUM_EDITIONS -> {
                        if (displayItem.id > 0L) {
                            CrossMediumEditionsSection(
                                currentItem = displayItem,
                                editions = crossMediumEditions,
                                isPreviewMode = false,
                                onOpenEdition = {},
                                onOpenLinkPicker = {},
                                onUnlinkEdition = {},
                                switcherStyle = editionsSwitcherStyle,
                                customLabels = customEditionLabels
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            renderedBelowFold++
                        }
                    }
                    DetailSectionKey.PERSONAL_NOTES -> {
                        DetailPersonalNotesSection(
                            item = displayItem,
                            onUpdatePersonalLog = { _, _, _, _, _ -> },
                            onOpenTrackingStudio = {},
                            modifier = Modifier.padding(bottom = 18.dp)
                        )
                        renderedBelowFold++
                    }
                    DetailSectionKey.DETAILS_INFO -> {
                        DetailShowDetailsSection(
                            item = displayItem,
                            vnDetailMeta = if (displayItem.mediaType == MediaType.VISUAL_NOVEL) cachedAux?.vnDetailMeta else null,
                            gameDetailMeta = if (displayItem.mediaType == MediaType.GAME) cachedAux?.gameDetailMeta else null,
                            bookDetailMeta = if (displayItem.mediaType == MediaType.BOOK) cachedAux?.bookDetailMeta else null
                        )
                        renderedBelowFold++
                    }
                    else -> Unit
                }
            }
        }

        // Match DetailFloatingHeader 1:1 (clean transparent icons, no black circles)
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
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = if (displayItem.status == com.omnitrack.app.data.model.TrackingStatus.COMPLETED) AccentJade else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Box(
                    modifier = Modifier.size(40.dp),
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
}

