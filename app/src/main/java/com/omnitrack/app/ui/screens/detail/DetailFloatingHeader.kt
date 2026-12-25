package com.omnitrack.app.ui.screens.detail

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.DetailsPagePresentation
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import com.omnitrack.app.ui.components.CoverArtworkCacheKeys
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.DetailFloatingAndStickyHeader(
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

