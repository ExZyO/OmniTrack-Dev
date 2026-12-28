package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.blur
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.ComicFormat
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.CoverArtworkCacheKeys
import com.omnitrack.app.ui.components.EditorialTypographicCover
import com.omnitrack.app.ui.components.FanficTypographicCover
import com.omnitrack.app.ui.components.resolveEditorialCoverBadge
import com.omnitrack.app.ui.components.shouldUseEditorialCoverFallback
import com.omnitrack.app.ui.components.featherArtwork
import com.omnitrack.app.ui.components.focusedAlignment
import com.omnitrack.app.ui.components.rememberBackdropFocusState
import com.omnitrack.app.ui.components.revealAlpha
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.ui.screens.detail.components.NuvioRatingsRow
import com.omnitrack.app.ui.screens.detail.components.RatingBadgeData
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.ui.components.heroScrollBackdropAlpha
import com.omnitrack.app.ui.components.heroScrollBackdropScale
import com.omnitrack.app.ui.components.heroStretchHeight
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailClassicHeaderSection(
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
                val isLocalBanner = backdropTargetUrl.startsWith("/") || backdropTargetUrl.startsWith("file:", ignoreCase = true) || backdropTargetUrl.startsWith("content:", ignoreCase = true)
                ImageRequest.Builder(classicContext)
                    .data(ArtworkModelResolver.toCoilModel(backdropTargetUrl) ?: backdropTargetUrl)
                    .size(bannerW, bannerH)
                    .scale(coil3.size.Scale.FILL)
                    .precision(coil3.size.Precision.INEXACT)
                    .diskCachePolicy(if (isLocalBanner) coil3.request.CachePolicy.DISABLED else coil3.request.CachePolicy.ENABLED)
                    .memoryCacheKey("detail_banner:$backdropTargetUrl")
                    .placeholderMemoryCacheKey(CoverArtworkCacheKeys.getSlotKey(backdropTargetUrl))
                    .crossfade(false)
                    .build()
            }
            key(backdropTargetUrl) {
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
                    key(activeClassicCover) {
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

