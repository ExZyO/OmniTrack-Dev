package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.R
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.CachedMultiRatings
import kotlin.math.roundToInt
import com.omnitrack.app.ui.screens.detail.components.allowedRatingSourcesFor
import com.omnitrack.app.ui.screens.detail.components.formatSmartRating
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import java.util.Locale
import kotlin.math.roundToInt

internal data class HeroRatingSourceEntry(
    val sourceLabel: String,
    val valueText: String,
    val pctValue: Int,
    val scale10Value: Float,
    val color: Color,
    val iconRes: Int? = null
)

internal fun formatHeroTwoDecimals(value: Double, stripTrailingZeros: Boolean): String {
    val roundedTwo = (value * 100.0).roundToInt() / 100.0
    val formatted = String.format(Locale.US, "%.2f", roundedTwo)
    if (!stripTrailingZeros) return formatted
    return formatted.trimEnd('0').trimEnd('.')
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HeroRatingStrip(
    userRating: Float?,
    communityScore: Float?,
    imdbScore: Float? = null,
    rtScore: Int? = null,
    metacriticScore: Int? = null,
    traktScore: Int? = null,
    audienceScore: Int? = null,
    cachedRatings: CachedMultiRatings? = null,
    mediaType: MediaType = MediaType.ALL,
    hasAnilist: Boolean = false,
    hasMal: Boolean = false,
    hasTmdb: Boolean = false,
    hasVndb: Boolean = false,
    hasBangumi: Boolean = false,
    hasIgdb: Boolean = false,
    hasSteam: Boolean = false,
    hiddenSources: Set<String> = emptySet(),
    format: Int,
    compact: Boolean = false
) {
    val entries = remember(
        userRating, communityScore, imdbScore, rtScore, metacriticScore, traktScore, audienceScore,
        cachedRatings, mediaType, hasAnilist, hasMal, hasTmdb, hasVndb, hasBangumi, hasIgdb, hasSteam, hiddenSources
    ) {
        val allowed = allowedRatingSourcesFor(mediaType)
        val normHidden = hiddenSources.map { it.trim().lowercase() }.toSet()
        fun isSourceVisible(key: String): Boolean = key in allowed && key !in normHidden

        val effImdb = imdbScore?.takeIf { it > 0f } ?: cachedRatings?.imdbScore?.takeIf { it > 0f }
        val effTrakt = traktScore?.takeIf { it > 0 } ?: cachedRatings?.traktScore?.takeIf { it > 0 }
        val effAudience = audienceScore?.takeIf { it > 0 } ?: cachedRatings?.audienceScore?.takeIf { it > 0 }
        val effRt = rtScore?.takeIf { it > 0 } ?: cachedRatings?.rtScore?.takeIf { it > 0 }
        val effMetacritic = metacriticScore?.takeIf { it > 0 } ?: cachedRatings?.metacriticScore?.takeIf { it > 0 }
        val effSteamPct = cachedRatings?.steamPositivePct?.takeIf { it > 0 }

        buildList {
            // 1. IMDb
            if (isSourceVisible("imdb")) {
                effImdb?.let { score ->
                    val norm10 = if (score > 10f) score / 10f else score
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "IMDb",
                            valueText = formatSmartRating(norm10.toDouble()),
                            pctValue = (norm10 * 10f).roundToInt(),
                            scale10Value = norm10,
                            color = Color(0xFFF5C518),
                            iconRes = R.drawable.rating_imdb
                        )
                    )
                }
            }

            // 2. TMDB (Shows, Movies, and Anime with TMDb mapping)
            if (isSourceVisible("tmdb") && (mediaType == MediaType.SHOW || mediaType == MediaType.MOVIE ||
                (mediaType == MediaType.ANIME && (cachedRatings?.tmdbScore != null || hasTmdb)))
            ) {
                val effTmdb = cachedRatings?.tmdbScore?.takeIf { it > 0f } ?: communityScore?.takeIf { it > 0f }
                effTmdb?.let { score ->
                    val isTenScale = score <= 10.05f
                    val norm10 = if (isTenScale) score else score / 10f
                    val pct = if (isTenScale) (score * 10f).roundToInt() else score.roundToInt()
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "TMDB",
                            valueText = "$pct",
                            pctValue = pct,
                            scale10Value = norm10,
                            color = Color(0xFF01B4E4),
                            iconRes = R.drawable.rating_tmdb
                        )
                    )
                }
            }

            // 3. Trakt
            if (isSourceVisible("trakt")) {
                effTrakt?.let { t ->
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "Trakt",
                            valueText = "$t%",
                            pctValue = t,
                            scale10Value = t / 10f,
                            color = Color(0xFFED1C24),
                            iconRes = R.drawable.rating_trakt
                        )
                    )
                }
            }

            // 4. Rotten Tomatoes Audience / Critic
            if (isSourceVisible("audience")) {
                effAudience?.let { aud ->
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "Audience",
                            valueText = "$aud%",
                            pctValue = aud,
                            scale10Value = aud / 10f,
                            color = Color(0xFFFA320A),
                            iconRes = when {
                                aud >= 75 -> R.drawable.rating_audience_verified_hot
                                aud >= 60 -> R.drawable.rating_audience_score
                                else -> R.drawable.rating_audience_stale
                            }
                        )
                    )
                }
            }
            if (isSourceVisible("tomatoes")) {
                effRt?.takeIf { effAudience == null }?.let { rt ->
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "RT",
                            valueText = "$rt%",
                            pctValue = rt,
                            scale10Value = rt / 10f,
                            color = Color(0xFFFA320A),
                            iconRes = when {
                                rt >= 75 -> R.drawable.rating_rotten_tomatoes_certified
                                rt >= 60 -> R.drawable.rating_rotten_tomatoes
                                else -> R.drawable.rating_rotten_tomatoes_rotten
                            }
                        )
                    )
                }
            }

            // 5. Video Games: IGDB User & Critics
            if (mediaType == MediaType.GAME) {
                if (isSourceVisible("igdb")) {
                    val effIgdbUser = cachedRatings?.igdbUserScore?.takeIf { it > 0f }
                        ?: if (hasIgdb || effSteamPct == null) communityScore?.takeIf { it > 0f } else null
                    effIgdbUser?.let { score ->
                        val norm10 = if (score > 10f) score / 10f else score
                        add(
                            HeroRatingSourceEntry(
                                sourceLabel = "IGDB",
                                valueText = formatSmartRating(norm10.toDouble()),
                                pctValue = (norm10 * 10f).roundToInt(),
                                scale10Value = norm10,
                                color = Color(0xFFA78BFA),
                                iconRes = R.drawable.brand_igdb
                            )
                        )
                    }
                }
                if (isSourceVisible("igdb_critic")) {
                    cachedRatings?.igdbCriticScore?.takeIf { it > 0 }?.let { critic ->
                        add(
                            HeroRatingSourceEntry(
                                sourceLabel = "Critics",
                                valueText = "$critic",
                                pctValue = critic,
                                scale10Value = critic / 10f,
                                color = Color(0xFFF5C518),
                                iconRes = R.drawable.ic_critic_score
                            )
                        )
                    }
                }
            }

            // 6. Metacritic
            if (isSourceVisible("metacritic")) {
                effMetacritic?.let { mc ->
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "Metacritic",
                            valueText = "$mc",
                            pctValue = mc,
                            scale10Value = mc / 10f,
                            color = if (mc >= 61) Color(0xFF66CC33) else if (mc >= 40) Color(0xFFFFCC33) else Color(0xFFFF4D4D),
                            iconRes = R.drawable.rating_metacritic
                        )
                    )
                }
            }

            // 7. Anime / Manga / Novel: AniList, MyAnimeList
            if (mediaType in listOf(MediaType.ANIME, MediaType.MANGA, MediaType.NOVEL)) {
                if (isSourceVisible("anilist")) {
                    val effAni = cachedRatings?.anilistScore?.takeIf { it > 0f } ?: if (
                        hasAnilist ||
                        (!hasMal && !hasBangumi && cachedRatings?.malScore == null && cachedRatings?.bangumiScore == null)
                    ) communityScore?.takeIf { it > 0f } else null
                    effAni?.let { score ->
                        val isTenScale = score <= 10.05f
                        val norm10 = if (isTenScale) score else score / 10f
                        val pct = if (isTenScale) (score * 10f).roundToInt() else score.roundToInt()
                        add(
                            HeroRatingSourceEntry(
                                sourceLabel = "AniList",
                                valueText = "$pct%",
                                pctValue = pct,
                                scale10Value = norm10,
                                color = Color(0xFF02A9FF),
                                iconRes = R.drawable.brand_anilist
                            )
                        )
                    }
                }

                if (isSourceVisible("mal")) {
                    val effMal = cachedRatings?.malScore?.takeIf { it > 0f }
                        ?: if (hasMal && cachedRatings?.anilistScore == null && !hasAnilist) communityScore?.takeIf { it > 0f } else null
                    effMal?.let { score ->
                        val norm10 = if (score > 10f) score / 10f else score
                        add(
                            HeroRatingSourceEntry(
                                sourceLabel = "MAL",
                                valueText = formatHeroTwoDecimals(norm10.toDouble(), stripTrailingZeros = true),
                                pctValue = (norm10 * 10f).roundToInt(),
                                scale10Value = norm10,
                                color = Color(0xFF5B8BFF),
                                iconRes = R.drawable.rating_mal
                            )
                        )
                    }
                }
            }

            // 8. Bangumi (Strict allowed category gate)
            if (isSourceVisible("bangumi")) {
                val effBgm = cachedRatings?.bangumiScore?.takeIf { it > 0f }
                    ?: if (hasBangumi && isEmpty()) communityScore?.takeIf { it > 0f } else null
                effBgm?.let { score ->
                    val norm10 = if (score > 10f) score / 10f else score
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "Bangumi",
                            valueText = formatSmartRating(norm10.toDouble()),
                            pctValue = (norm10 * 10f).roundToInt(),
                            scale10Value = norm10,
                            color = Color(0xFFF09199),
                            iconRes = R.drawable.brand_bangumi
                        )
                    )
                }
            }

            // 9. Kitsu & MangaUpdates
            if (isSourceVisible("kitsu")) {
                cachedRatings?.kitsuScore?.takeIf { it > 0f }?.let { score ->
                    val isTenScale = score <= 10.05f
                    val norm10 = if (isTenScale) score else score / 10f
                    val pct = if (isTenScale) (score * 10f).roundToInt() else score.roundToInt()
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "Kitsu",
                            valueText = "$pct%",
                            pctValue = pct,
                            scale10Value = norm10,
                            color = Color(0xFFF75239),
                            iconRes = R.drawable.brand_kitsu
                        )
                    )
                }
            }
            if (isSourceVisible("mangaupdates")) {
                cachedRatings?.mangaUpdatesScore?.takeIf { it > 0f }?.let { score ->
                    val norm10 = if (score > 10f) score / 10f else score
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "MangaUpdates",
                            valueText = formatSmartRating(norm10.toDouble()),
                            pctValue = (norm10 * 10f).roundToInt(),
                            scale10Value = norm10,
                            color = Color(0xFF64B5F6),
                            iconRes = R.drawable.brand_mangaupdates
                        )
                    )
                }
            }

            // 10. Steam % (Games & VNs)
            if ((mediaType == MediaType.GAME || mediaType == MediaType.VISUAL_NOVEL) && isSourceVisible("steam")) {
                effSteamPct?.let { pct ->
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "Steam",
                            valueText = "$pct%",
                            pctValue = pct,
                            scale10Value = pct / 10f,
                            color = Color(0xFF66C0F4),
                            iconRes = R.drawable.brand_steam
                        )
                    )
                }
            }

            // 11. VNDB (Visual Novels)
            if (mediaType == MediaType.VISUAL_NOVEL && isSourceVisible("vndb")) {
                val effVn = cachedRatings?.vndbScore?.takeIf { it > 0f } ?: communityScore?.takeIf { it > 0f }
                effVn?.let { score ->
                    val norm10 = if (score > 10f) score / 10f else score
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "VNDB",
                            valueText = formatHeroTwoDecimals(norm10.toDouble(), stripTrailingZeros = false),
                            pctValue = (norm10 * 10f).roundToInt(),
                            scale10Value = norm10,
                            color = Color(0xFF6BA4E8),
                            iconRes = R.drawable.brand_vndb
                        )
                    )
                }
            }

            // 12. Books & Comics (Hardcover, Open Library, Apple Books on 5-star scale)
            if (mediaType == MediaType.BOOK || mediaType == MediaType.COMIC) {
                if (mediaType == MediaType.BOOK && isSourceVisible("hardcover")) {
                    cachedRatings?.hardcoverRating?.takeIf { it > 0f }?.let { rawHc ->
                        val hc5 = if (rawHc > 5f) rawHc / 2f else rawHc
                        add(
                            HeroRatingSourceEntry(
                                sourceLabel = "Hardcover",
                                valueText = "${formatSmartRating(hc5.toDouble())}/5",
                                pctValue = (hc5 * 20f).roundToInt(),
                                scale10Value = hc5 * 2f,
                                color = Color(0xFFF59E0B),
                                iconRes = R.drawable.brand_hardcover
                            )
                        )
                    }
                }
                if (isSourceVisible("openlibrary")) {
                    val effOl5 = (
                        cachedRatings?.openLibraryRating?.takeIf { it > 0f }
                            ?: if (cachedRatings?.hardcoverRating == null && cachedRatings?.appleBooksRating == null) {
                                communityScore?.takeIf { it > 0f }
                            } else null
                        )?.let { if (it > 5f) it / 2f else it }
                    effOl5?.let { ol5 ->
                        add(
                            HeroRatingSourceEntry(
                                sourceLabel = "Open Library",
                                valueText = "${formatSmartRating(ol5.toDouble())}/5",
                                pctValue = (ol5 * 20f).roundToInt(),
                                scale10Value = ol5 * 2f,
                                color = Color(0xFF38BDF8),
                                iconRes = R.drawable.brand_openlibrary
                            )
                        )
                    }
                }
                if (isSourceVisible("applebooks")) {
                    cachedRatings?.appleBooksRating?.takeIf { it > 0f }
                        ?.let { if (it > 5f) it / 2f else it }
                        ?.let { ab5 ->
                            add(
                                HeroRatingSourceEntry(
                                    sourceLabel = "Apple Books",
                                    valueText = "${formatSmartRating(ab5.toDouble())}/5",
                                    pctValue = (ab5 * 20f).roundToInt(),
                                    scale10Value = ab5 * 2f,
                                    color = Color(0xFFFB923C),
                                    iconRes = R.drawable.brand_apple_books
                                )
                            )
                        }
                }
            }

            // Fallback generic Score only if no tracker entry resolved and nothing else is hidden
            if (isEmpty() && isSourceVisible("score")) {
                communityScore?.takeIf { it > 0f }?.let { score ->
                    val isTenScale = score <= 10.05f
                    val norm10 = if (isTenScale) score else score / 10f
                    val pct = if (isTenScale) (score * 10f).roundToInt() else score.roundToInt()
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "Score",
                            valueText = formatSmartRating(norm10.toDouble()),
                            pctValue = pct,
                            scale10Value = norm10,
                            color = AccentGold,
                            iconRes = null
                        )
                    )
                }
            }

            // Optional trailing personal rating ("You")
            if (isSourceVisible("you")) {
                userRating?.takeIf { it > 0f }?.let { u ->
                    add(
                        HeroRatingSourceEntry(
                            sourceLabel = "You",
                            valueText = formatSmartRating(u.toDouble()),
                            pctValue = (u * 10f).roundToInt(),
                            scale10Value = u,
                            color = AccentGold,
                            iconRes = null
                        )
                    )
                }
            }
        }
    }
    val hideTrackerHero = com.omnitrack.app.ui.components.LocalHideUnratedPosterRatings.current
    val hideUserHero = com.omnitrack.app.ui.components.LocalHideUserPosterRatings.current
    val filteredEntries = remember(entries, hideTrackerHero, hideUserHero) {
        entries.filter { e ->
            if (e.sourceLabel == "You") !hideUserHero else !hideTrackerHero
        }
    }
    if (filteredEntries.isEmpty()) return

    val primary = filteredEntries.lastOrNull { it.sourceLabel == "You" } ?: filteredEntries.first()
    val primaryTracker = filteredEntries.firstOrNull { it.sourceLabel != "You" } ?: filteredEntries.first()
    val textShadow = Shadow(color = Color.Black.copy(alpha = 0.85f), blurRadius = 5f)

    when (format) {
        1 -> {
            // Unboxed Percentage
            Text(
                text = "${primary.pctValue}%",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold,
                maxLines = 1,
                style = TextStyle(shadow = textShadow)
            )
        }
        2 -> {
            // Unboxed Star + Primary Tracker Logo
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                primaryTracker.iconRes?.let { res ->
                    Image(
                        painter = painterResource(id = res),
                        contentDescription = primaryTracker.sourceLabel,
                        modifier = Modifier.size(width = if (res == R.drawable.rating_imdb) 24.dp else 14.dp, height = 14.dp)
                    )
                } ?: Text(
                    text = "\u2605",
                    fontSize = 12.sp,
                    color = AccentGold,
                    style = TextStyle(shadow = textShadow)
                )
                Text(
                    text = if (primaryTracker.iconRes != null) primaryTracker.valueText else "${formatSmartRating(primaryTracker.scale10Value.toDouble())} \u00B7 ${primaryTracker.sourceLabel}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = primaryTracker.color,
                    maxLines = 1,
                    style = TextStyle(shadow = textShadow)
                )
            }
        }
        3 -> {
            // Unboxed Multi-Source Strip (1:1 NuvioRatingsRow icons + optional trailing "You")
            val trackerOnly = filteredEntries.filter { it.sourceLabel != "You" }
            val youEntry = filteredEntries.lastOrNull { it.sourceLabel == "You" }
            val maxTrackers = if (compact) 3 else 5
            val shown = trackerOnly.take(maxTrackers) + listOfNotNull(youEntry)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                shown.forEach { entry ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (entry.iconRes != null) {
                            Image(
                                painter = painterResource(id = entry.iconRes),
                                contentDescription = entry.sourceLabel,
                                modifier = Modifier.size(
                                    width = if (entry.iconRes == R.drawable.rating_imdb) 24.dp else 13.dp,
                                    height = 13.dp
                                )
                            )
                            Text(
                                text = entry.valueText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                style = TextStyle(shadow = textShadow)
                            )
                        } else {
                            Text(
                                text = if (entry.sourceLabel == "You") "\u2605 ${entry.valueText} You" else "\u2605 ${entry.valueText}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = entry.color,
                                maxLines = 1,
                                style = TextStyle(shadow = textShadow)
                            )
                        }
                    }
                }
            }
        }
        else -> {
            // 0 = Unboxed Golden Star
            Text(
                text = "\u2605 ${formatSmartRating(primary.scale10Value.toDouble())}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold,
                maxLines = 1,
                style = TextStyle(shadow = textShadow)
            )
        }
    }
}

@Composable
internal fun EmptyHomeHeroCard(onDiscoverClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .background(
                Brush.verticalGradient(listOf(DarkSurfaceElevated, AmoledBlack))
            )
            .statusBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "WELCOME TO OMNITRACK",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = AccentGold,
            letterSpacing = 1.sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Start building your universal library",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Spacer(modifier = Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(AccentGold)
                .clickable(onClick = onDiscoverClick)
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Text(
                text = "Explore Discover",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = OnAccentColor
            )
        }
    }
}

