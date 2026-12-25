package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.UserActivityDay
import com.omnitrack.app.data.model.UserActivityItem
import com.omnitrack.app.data.model.UserProfileData
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale

@Composable
internal fun UserProfileOverviewTab(
    profile: com.omnitrack.app.data.model.UserProfileData,
    onOpenMediaList: (Boolean) -> Unit,
    onOpenMediaPreview: ((RecommendationItem) -> Unit)?,
    onOpenCharacter: ((com.omnitrack.app.data.model.AnimeCharacterItem) -> Unit)?,
    onOpenStaff: ((com.omnitrack.app.data.model.AnimeStaffItem) -> Unit)?
) {
    if (!profile.bio.isNullOrBlank()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "About",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            CommentRichContent(
                content = profile.bio,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "STATISTICS",
            color = AccentGold,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatCell(title = "Anime", value = "${profile.animeCount}") { onOpenMediaList(true) }
            StatCell(title = "Episodes", value = "${profile.episodesWatched}")
            StatCell(title = "Days", value = String.format("%.1f", profile.animeDaysWatched))
            StatCell(title = "Mean Score", value = if (profile.animeMeanScore > 0) "${profile.animeMeanScore.toInt()}%" else "—")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StatCell(title = "Manga", value = "${profile.mangaCount}") { onOpenMediaList(false) }
            StatCell(title = "Chapters", value = "${profile.chaptersRead}")
            StatCell(title = "Mean Score", value = if (profile.mangaMeanScore > 0) "${profile.mangaMeanScore.toInt()}%" else "—")
            StatCell(title = "Follower", value = if (profile.isFollower) "Yes" else "No")
        }
    }

    if (profile.favoriteAnime.isNotEmpty()) {
        FavoriteMediaRail(title = "Favorite Anime", list = profile.favoriteAnime, onOpenMediaPreview = onOpenMediaPreview)
    }
    if (profile.favoriteManga.isNotEmpty()) {
        FavoriteMediaRail(title = "Favorite Manga", list = profile.favoriteManga, onOpenMediaPreview = onOpenMediaPreview)
    }
    if (profile.favoriteCharacters.isNotEmpty()) {
        FavoriteCharacterRail(title = "Favorite Characters", list = profile.favoriteCharacters, onOpenCharacter = onOpenCharacter)
    }
    if (profile.favoriteStaff.isNotEmpty()) {
        FavoriteStaffRail(title = "Favorite Staff", list = profile.favoriteStaff, onOpenStaff = onOpenStaff)
    }
}

@Composable
internal fun UserProfileFeedTab(
    activities: List<com.omnitrack.app.data.model.UserActivityItem>,
    feedFilter: String,
    onFeedFilterChange: (String) -> Unit,
    onOpenMediaPreview: ((RecommendationItem) -> Unit)?
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("ALL" to "All", "ANIME" to "Anime", "MANGA" to "Manga", "TEXT" to "Messages").forEach { (filterKey, label) ->
                val isSelected = feedFilter == filterKey
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isSelected) AccentGold else Color.White.copy(alpha = 0.06f))
                        .border(1.dp, if (isSelected) AccentGold else Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .clickable { onFeedFilterChange(filterKey) }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) AmoledBlack else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        val filteredActivities = remember(activities, feedFilter) {
            when (feedFilter) {
                "ANIME" -> activities.filter { it.type.contains("ANIME", ignoreCase = true) || it.type.contains("LIST", ignoreCase = true) }
                "MANGA" -> activities.filter { it.type.contains("MANGA", ignoreCase = true) }
                "TEXT" -> activities.filter { it.type.contains("TEXT", ignoreCase = true) || it.type.contains("MESSAGE", ignoreCase = true) }
                else -> activities
            }
        }

        if (filteredActivities.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.30f),
                    modifier = Modifier.size(44.dp)
                )
                Text(text = "No Activities", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "No recent updates for the selected filter.",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                filteredActivities.forEachIndexed { index, act ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!act.mediaTitle.isNullOrBlank()) {
                                    onOpenMediaPreview?.invoke(
                                        RecommendationItem(
                                            title = act.mediaTitle,
                                            coverUrl = act.coverUrl ?: "",
                                            mediaType = act.mediaType,
                                            anilistId = act.mediaId
                                        )
                                    )
                                }
                            }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        if (!act.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(act.coverUrl)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = act.mediaTitle,
                                modifier = Modifier
                                    .width(48.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = act.type.replace("_", " "),
                                    color = AccentGold,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = act.timeAgo,
                                    color = Color.White.copy(alpha = 0.50f),
                                    fontSize = 11.sp
                                )
                            }
                            if (!act.mediaTitle.isNullOrBlank()) {
                                Text(
                                    text = act.mediaTitle,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            CommentRichContent(content = act.text, modifier = Modifier.fillMaxWidth())
                        }
                    }

                    if (index < filteredActivities.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun UserProfileAnalyticsTab(
    profile: com.omnitrack.app.data.model.UserProfileData,
    analyticsIsAnime: Boolean,
    onAnalyticsIsAnimeChange: (Boolean) -> Unit,
    analyticsMetric: Int,
    onAnalyticsMetricChange: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        ActivityHeatmapSection(history = profile.activityHistory)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .padding(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (analyticsIsAnime) AccentGold else Color.Transparent)
                    .clickable { onAnalyticsIsAnimeChange(true) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Anime Analytics",
                    color = if (analyticsIsAnime) AmoledBlack else Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (!analyticsIsAnime) AccentGold else Color.Transparent)
                    .clickable { onAnalyticsIsAnimeChange(false) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Manga Analytics",
                    color = if (!analyticsIsAnime) AmoledBlack else Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val timeLabel = if (analyticsIsAnime) "Time (Hours)" else "Chapters Read"
            listOf(0 to "Count", 1 to timeLabel, 2 to "Mean Score").forEach { (idx, label) ->
                val isSelected = analyticsMetric == idx
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isSelected) AccentGold else Color.White.copy(alpha = 0.06f))
                        .border(1.dp, if (isSelected) AccentGold else Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .clickable { onAnalyticsMetricChange(idx) }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) AmoledBlack else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        val activeStats = if (analyticsIsAnime) profile.animeStats else profile.mangaStats

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val timeStr = if (analyticsIsAnime) "${activeStats.minutesWatched / 60}h" else "${activeStats.chaptersRead} ch"
            val timeSub = if (analyticsIsAnime) "Time Watched" else "Chapters Read"
            val scoreStr = if (activeStats.meanScore > 0) "${activeStats.meanScore.toInt()}%" else "—"

            listOf(
                "${activeStats.count}" to "Total Titles",
                timeStr to timeSub,
                scoreStr to "Mean Score",
                String.format(Locale.US, "%.1f", activeStats.standardDeviation) to "Std Dev"
            ).forEach { (valStr, label) ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = valStr,
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = label,
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        val categoryOrder = listOf(
            "scores" to "SCORE DISTRIBUTION",
            "formats" to "FORMAT BREAKDOWN",
            "statuses" to "STATUS BREAKDOWN",
            "lengths" to "LENGTH BREAKDOWN",
            "releaseYears" to "RELEASE YEAR BREAKDOWN",
            "startYears" to "START YEAR BREAKDOWN",
            "genres" to "GENRES",
            "tags" to "TAGS",
            "countries" to "COUNTRIES OF ORIGIN",
            "voiceActors" to "VOICE ACTORS (SEIYUU)",
            "staff" to "STAFF & DIRECTORS",
            "studios" to "ANIMATION STUDIOS"
        )

        categoryOrder.forEach { (catKey, catTitle) ->
            val entries = activeStats.categories[catKey].orEmpty()
            if (entries.isNotEmpty()) {
                AnalyticsCategoryChart(
                    categoryKey = catKey,
                    title = catTitle,
                    entries = entries,
                    metric = analyticsMetric,
                    isAnime = analyticsIsAnime
                )
            }
        }
    }
}

/**
 * 52-Week Activity Heatmap with Month Headers and Levels 0..4
 */
@Composable
internal fun ActivityHeatmapSection(history: List<UserActivityDay>) {
    val totalAmount = remember(history) { history.sumOf { it.amount } }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ACTIVITY HISTORY",
                color = AccentGold,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            Text(
                text = "$totalAmount contributions in past year",
                color = Color.White.copy(alpha = 0.60f),
                fontSize = 11.5.sp
            )
        }

        // 52-Week Horizontal Grid
        val columns = remember(history) {
            // Group 364 days into 52 weeks (7 days each)
            val padded = if (history.size < 364) {
                List(364 - history.size) { UserActivityDay(0L, 0, 0) } + history
            } else {
                history.takeLast(364)
            }
            padded.chunked(7)
        }

        val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

        val heatmapScrollState = rememberScrollState()
        LaunchedEffect(columns) {
            heatmapScrollState.scrollTo(heatmapScrollState.maxValue)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(heatmapScrollState),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Months header
            Row(
                modifier = Modifier.width((52 * 14).dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                months.forEach { m ->
                    Text(text = m, color = Color.White.copy(alpha = 0.5f), fontSize = 9.sp)
                }
            }

            // 7 rows x 52 columns grid
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                columns.forEach { week ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        week.forEach { day ->
                            val color = when (day.level) {
                                1 -> AccentGold.copy(alpha = 0.35f)
                                2 -> AccentGold.copy(alpha = 0.60f)
                                3 -> AccentGold.copy(alpha = 0.85f)
                                4 -> AccentGold
                                else -> Color.White.copy(alpha = 0.05f)
                            }
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(color)
                            )
                        }
                    }
                }
            }

            // Legend
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Less", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp)
                listOf(0, 1, 2, 3, 4).forEach { lvl ->
                    val color = when (lvl) {
                        1 -> AccentGold.copy(alpha = 0.35f)
                        2 -> AccentGold.copy(alpha = 0.60f)
                        3 -> AccentGold.copy(alpha = 0.85f)
                        4 -> AccentGold
                        else -> Color.White.copy(alpha = 0.05f)
                    }
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(color)
                    )
                }
                Text(text = "More", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp)
            }
        }
    }
}
