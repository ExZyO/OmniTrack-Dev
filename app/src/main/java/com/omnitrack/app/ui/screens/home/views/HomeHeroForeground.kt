package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.crossfade
import coil3.size.Scale
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.HomeHeroSettings
import com.omnitrack.app.ui.components.rememberBoundedArtworkRequest
import com.omnitrack.app.ui.components.HeroLogoOrTitle
import com.omnitrack.app.ui.components.LocalPerformanceSettings
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChimanewHeroForegroundRow(
    data: ResolvedHomeHeroSlide,
    heroSettings: HomeHeroSettings,
    showHeroTitleLogos: Boolean = false,
    hiddenSources: Set<String> = emptySet()
) {
    val showUnread = heroSettings.showUnreadBadge && data.remainingCount > 0
    val title = data.title
    val categoryBadge = data.categoryBadge
    val posterModel = data.posterModel
    val posterFallback = data.posterFallback
    val userRating = data.userRating
    val communityScore = data.communityScore
    val imdbScore = data.imdbScore
    val rtScore = data.rtScore
    val metacriticScore = data.metacriticScore
    val traktScore = data.traktScore
    val audienceScore = data.audienceScore
    val cachedRatings = data.cachedRatings
    val mediaType = data.mediaType
    val hasAnilist = data.hasAnilist
    val hasMal = data.hasMal
    val hasTmdb = data.hasTmdb
    val hasVndb = data.hasVndb
    val hasBangumi = data.hasBangumi
    val hasIgdb = data.hasIgdb
    val hasSteam = data.hasSteam
    val progressLabel = data.progressLabel
    val remainingCount = data.remainingCount
    val context = LocalContext.current

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
            Box(
                modifier = Modifier
                    .width(114.dp)
                    .height(170.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSurfaceCard)
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
            ) {
                LaunchedEffect(posterModel, data.localMediaId, data.externalHealRequest, mediaType) {
                    if (posterModel == null && mediaType != MediaType.FANFICTION) {
                        if (data.localMediaId != null && data.localMediaId > 0L) {
                            CoverAutoHealManager.requestHealLibraryCover(
                                context = context,
                                mediaId = data.localMediaId,
                                failedUrl = data.rawCoverUrl
                            )
                        } else if (data.externalHealRequest != null) {
                            CoverAutoHealManager.requestHealExternalCover(
                                context = context,
                                request = data.externalHealRequest
                            )
                        }
                    }
                }
                if (posterModel != null) {
                    key(data.slideKey, posterModel) {
                        val density = LocalDensity.current
                        val heroPosterW = with(density) { 114.dp.roundToPx() }.coerceIn(200, 480)
                        val heroPosterH = with(density) { 170.dp.roundToPx() }.coerceIn(300, 720)
                        val posterRequest = rememberBoundedArtworkRequest(
                            model = posterModel,
                            widthPx = heroPosterW,
                            heightPx = heroPosterH,
                            scale = Scale.FILL,
                            allowHardware = LocalPerformanceSettings.current.hardwareBitmaps,
                            crossfade = false
                        )
                        AsyncImage(
                            model = posterRequest ?: posterModel,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            onError = {
                                (posterModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                                    (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                                }
                                if (data.localMediaId != null && data.localMediaId > 0L) {
                                    CoverAutoHealManager.requestHealLibraryCover(
                                        context = context,
                                        mediaId = data.localMediaId,
                                        failedUrl = (posterModel as? String) ?: data.rawCoverUrl
                                    )
                                } else if (data.externalHealRequest != null) {
                                    CoverAutoHealManager.requestHealExternalCover(
                                        context = context,
                                        request = data.externalHealRequest.copy(
                                            failedUrl = (posterModel as? String) ?: data.rawCoverUrl ?: data.externalHealRequest.failedUrl
                                        )
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else if (posterFallback != null) {
                    posterFallback()
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                // Top Tier: Category Eyebrow (+ Progress if Clean Separation layout 0)
                if (heroSettings.metadataLayout != 3) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = categoryBadge,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentGold,
                            letterSpacing = 0.6.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.85f),
                                    blurRadius = 4f
                                )
                            )
                        )
                        if (heroSettings.metadataLayout == 0 && progressLabel.isNotBlank()) {
                            Text(
                                text = "\u2022 $progressLabel",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        if (heroSettings.metadataLayout == 0 && showUnread) {
                            RemainingCountBadge(count = remainingCount)
                        }
                    }
                }

                // Title or Clear Logo Art
                HeroLogoOrTitle(
                    title = title,
                    logoUrl = data.heroClearLogoUrl,
                    showLogoArt = showHeroTitleLogos,
                    isResolvingLogo = data.isResolvingLogo,
                    slideKey = data.slideKey,
                    maxLogoHeight = 58.dp,
                    maxLogoWidthFraction = 0.92f,
                    alignment = Alignment.BottomStart
                ) {
                    Text(
                        text = title,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.85f),
                                blurRadius = 6f
                            )
                        )
                    )
                }

                // Middle Tier (Ratings & Progress per metadataLayout 0..3)
                when (heroSettings.metadataLayout) {
                    0 -> {
                        if (heroSettings.showRatings) {
                            HeroRatingStrip(
                                userRating = userRating,
                                communityScore = communityScore,
                                imdbScore = imdbScore,
                                rtScore = rtScore,
                                metacriticScore = metacriticScore,
                                traktScore = traktScore,
                                audienceScore = audienceScore,
                                cachedRatings = cachedRatings,
                                mediaType = mediaType,
                                hasAnilist = hasAnilist,
                                hasMal = hasMal,
                                hasTmdb = hasTmdb,
                                hasVndb = hasVndb,
                                hasBangumi = hasBangumi,
                                hasIgdb = hasIgdb,
                                hasSteam = hasSteam,
                                hiddenSources = hiddenSources,
                                format = heroSettings.ratingFormat
                            )
                        }
                    }
                    1 -> {
                        if (heroSettings.showRatings) {
                            HeroRatingStrip(
                                userRating = userRating,
                                communityScore = communityScore,
                                imdbScore = imdbScore,
                                rtScore = rtScore,
                                metacriticScore = metacriticScore,
                                traktScore = traktScore,
                                audienceScore = audienceScore,
                                cachedRatings = cachedRatings,
                                mediaType = mediaType,
                                hasAnilist = hasAnilist,
                                hasMal = hasMal,
                                hasTmdb = hasTmdb,
                                hasVndb = hasVndb,
                                hasBangumi = hasBangumi,
                                hasIgdb = hasIgdb,
                                hasSteam = hasSteam,
                                hiddenSources = hiddenSources,
                                format = heroSettings.ratingFormat
                            )
                        }
                        if (progressLabel.isNotBlank() || showUnread) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (progressLabel.isNotBlank()) {
                                    Text(
                                        text = progressLabel,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                                if (showUnread) RemainingCountBadge(count = remainingCount)
                            }
                        }
                    }
                    2 -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (heroSettings.showRatings) {
                                HeroRatingStrip(
                                    userRating = userRating,
                                    communityScore = communityScore,
                                    imdbScore = imdbScore,
                                    rtScore = rtScore,
                                    metacriticScore = metacriticScore,
                                    traktScore = traktScore,
                                    audienceScore = audienceScore,
                                    cachedRatings = cachedRatings,
                                    mediaType = mediaType,
                                    hasAnilist = hasAnilist,
                                    hasMal = hasMal,
                                    hasTmdb = hasTmdb,
                                    hasVndb = hasVndb,
                                    hasBangumi = hasBangumi,
                                    hasIgdb = hasIgdb,
                                    hasSteam = hasSteam,
                                    hiddenSources = hiddenSources,
                                    format = heroSettings.ratingFormat,
                                    compact = true
                                )
                            }
                            if (progressLabel.isNotBlank()) {
                                Text(
                                    text = progressLabel,
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            if (showUnread) RemainingCountBadge(count = remainingCount)
                        }
                    }
                    3 -> {
                        // Minimal Inline: No eyebrow line above title; single crisp inline spec & ratings band below title
                        if (heroSettings.showRatings) {
                            HeroRatingStrip(
                                userRating = userRating,
                                communityScore = communityScore,
                                imdbScore = imdbScore,
                                rtScore = rtScore,
                                metacriticScore = metacriticScore,
                                traktScore = traktScore,
                                audienceScore = audienceScore,
                                cachedRatings = cachedRatings,
                                mediaType = mediaType,
                                hasAnilist = hasAnilist,
                                hasMal = hasMal,
                                hasTmdb = hasTmdb,
                                hasVndb = hasVndb,
                                hasBangumi = hasBangumi,
                                hasIgdb = hasIgdb,
                                hasSteam = hasSteam,
                                hiddenSources = hiddenSources,
                                format = heroSettings.ratingFormat,
                                compact = true
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = categoryBadge.substringBefore(" \u00B7 "),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = AccentGold,
                                maxLines = 1,
                                softWrap = false
                            )
                            if (progressLabel.isNotBlank()) {
                                Text(
                                    text = "\u00B7 $progressLabel",
                                    fontSize = 11.sp,
                                    color = TextPrimary.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            if (showUnread) RemainingCountBadge(count = remainingCount)
                        }
                    }
                }
            }
        }
    }

@Composable
internal fun RemainingCountBadge(count: Int) {
    Text(
        text = "+$count left",
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        color = AccentGold,
        maxLines = 1,
        softWrap = false,
        style = TextStyle(
            shadow = Shadow(color = Color.Black.copy(alpha = 0.85f), blurRadius = 4f)
        )
    )
}

