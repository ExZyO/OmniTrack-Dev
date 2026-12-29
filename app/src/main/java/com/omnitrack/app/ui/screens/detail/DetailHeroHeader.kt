package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.omnitrack.app.data.preferences.BannerSizing
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.CoverArtworkCacheKeys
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
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailHeroHeaderSection(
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
            val isLocalBanner = backdropTargetUrl.startsWith("/") || backdropTargetUrl.startsWith("file:", ignoreCase = true) || backdropTargetUrl.startsWith("content:", ignoreCase = true)
            ImageRequest.Builder(heroContext)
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
                key(backdropTargetUrl) {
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
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .featherArtwork(startYRatio = 0.44f)
                    ) {
                        key(backdropTargetUrl) {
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
                        }
                    }
                    // Soft readability scrim behind title/logo that tapers back to transparent
                    // at the bottom edge so it never creates a hard seam on OLED or blurred backdrops.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.00f to Color.Transparent,
                                        0.38f to AmoledBlack.copy(alpha = 0.28f),
                                        0.72f to AmoledBlack.copy(alpha = 0.42f),
                                        0.92f to AmoledBlack.copy(alpha = 0.16f),
                                        1.00f to Color.Transparent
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

