package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.Image
import com.omnitrack.app.util.AirDateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.R
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.ui.theme.AccentGold

/**
 * 1:1 Nuvio Animated Watched Badge:
 * Delicate stroked ring circle (hollow center letting underlying thumbnail artwork shine through)
 * with a crisp centered white checkmark icon. Fades and scales smoothly on toggle.
 */
@Composable
fun NuvioAnimatedWatchedBadge(
    isWatched: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val bgColor = if (isWatched) Color(0xFF00E054) else Color.Black.copy(alpha = 0.42f)
    val borderColor = if (isWatched) Color(0xFF00E054) else Color.White.copy(alpha = 0.55f)
    val iconColor = if (isWatched) Color.Black else Color.White.copy(alpha = 0.38f)

    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(
                width = if (isWatched) 1.4.dp else 1.3.dp,
                color = borderColor,
                shape = CircleShape
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = if (isWatched) "Watched" else "Mark Watched",
            tint = iconColor,
            modifier = Modifier.size(13.dp)
        )
    }
}

/**
 * Honest Episode Rating Badge: displays the official IMDb logo ONLY for authentic IMDb ratings
 * (OMDb / verified IMDb sources) and a crisp star badge for Trakt, AniDB, or TMDb ratings.
 */
@Composable
internal fun EpisodeRatingBadge(
    rating: Float,
    ratingSource: String? = null,
    modifier: Modifier = Modifier,
    logoWidth: Dp = 24.dp,
    logoHeight: Dp = 12.dp,
    textSize: androidx.compose.ui.unit.TextUnit = 12.sp
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (ratingSource.equals("IMDb", ignoreCase = true)) {
            Image(
                painter = painterResource(R.drawable.rating_imdb),
                contentDescription = "IMDb",
                modifier = Modifier
                    .width(logoWidth)
                    .height(logoHeight),
                contentScale = ContentScale.Fit
            )
        } else {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = ratingSource ?: "Rating",
                tint = Color(0xFFF5C518),
                modifier = Modifier.size(logoHeight)
            )
        }
        Text(
            text = String.format(java.util.Locale.US, "%.1f", rating),
            fontSize = textSize,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFFF5C518)
        )
    }
}

/**
 * 1:1 Nuvio Floating Episode Code Badge ("S1 E1" / "E1" / "SP 1")
 */
@Composable
internal fun EpisodeCodeBadge(
    text: String,
    modifier: Modifier = Modifier,
    textSize: androidx.compose.ui.unit.TextUnit = 10.sp,
    radius: Dp = 4.dp,
    horizontalPadding: Dp = 6.dp,
    verticalPadding: Dp = 2.dp,
    backgroundAlpha: Float = 0.45f
) {
    if (text.isBlank()) return
    val badgeShape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .clip(badgeShape)
            .background(Color.Black.copy(alpha = backgroundAlpha))
            .border(0.5.dp, Color.Black.copy(alpha = 0.60f), badgeShape)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = textSize,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.90f),
            letterSpacing = 0.sp,
            maxLines = 1
        )
    }
}

internal fun formatEpisodeAirDate(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return try {
        val trimmed = raw.trim().take(10)
        val parsed = java.time.LocalDate.parse(trimmed)
        val formatter = java.time.format.DateTimeFormatter.ofPattern("MMMM d, yyyy", java.util.Locale.US)
        formatter.format(parsed)
    } catch (_: Exception) {
        raw
    }
}

internal fun formatEpisodeBadge(seasonNumber: Int?, episodeNumber: Int?): String {
    return when {
        seasonNumber != null && seasonNumber > 0 && episodeNumber != null -> "S$seasonNumber E$episodeNumber"
        seasonNumber != null && seasonNumber <= 0 && episodeNumber != null -> "SP $episodeNumber"
        episodeNumber != null -> "E$episodeNumber"
        else -> ""
    }
}

internal fun formatSeasonLabel(seasonNumber: Int): String {
    return if (seasonNumber <= 0) "Specials" else "Season $seasonNumber"
}

@Composable
internal fun VolumeOpenEpubBadge(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.74f))
            .border(1.dp, AccentGold.copy(alpha = 0.72f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.MenuBook,
            contentDescription = "Open EPUB",
            tint = AccentGold,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
internal fun VolumeLinkEpubBadge(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.56f))
            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Link,
            contentDescription = "Link EPUB",
            tint = Color.White.copy(alpha = 0.78f),
            modifier = Modifier.size(13.dp)
        )
    }
}

@Composable
internal fun EpisodeAvailabilityBadge(
    episode: MediaEpisode,
    modifier: Modifier = Modifier
) {
    val isUnaired = remember(episode.airDate) {
        val days = AirDateUtils.daysUntilExplicitRelease(AirDateUtils.todayIsoDate(), episode.airDate)
        days != null && days >= 0
    }
    if (!isUnaired) return

    Text(
        text = "UNAVAILABLE",
        modifier = modifier
            .background(Color(0xCC5D4037), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
