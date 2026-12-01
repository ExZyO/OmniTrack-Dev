package com.omnitrack.app.ui.screens.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.BuildConfig
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Full-screen About, Privacy & Storage Notice, Disclaimers, Credits, Links, and Open-Source Licenses page.
 */
@Composable
fun AboutLicensesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val allMedia by app.repository.getAllMediaSummaries().collectAsState(initial = emptyList())

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.padding(start = 4.dp)) {
                Text(
                    text = "About & Licenses",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "${BuildConfig.APP_DISPLAY_NAME} v${BuildConfig.VERSION_NAME}",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            AboutSectionBlock(
                eyebrow = "APP & DATABASE",
                title = "${BuildConfig.APP_DISPLAY_NAME} v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                body = "Room Database Schema v27 • Tracking ${allMedia.size} titles across your personal library."
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            AboutSectionBlock(
                eyebrow = "PRIVACY & STORAGE",
                title = "On-Device Storage & Personal Keys",
                body = "Your library, custom artwork, notes, tracker accounts, and any optional personal keys you enter (such as TMDb, OMDb, MDBList, IGDB, Comic Vine, or Gemini) stay locally on your device and are only sent to the services you choose to enable."
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            AboutSectionBlock(
                eyebrow = "CONTENT DISCLAIMER",
                title = "Hosts No Media",
                body = "OmniTrack is a personal tracking and discovery companion. It does not host, stream, upload, or distribute any video, audio, book, manga, comic, or copyrighted media files."
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            AboutSectionBlock(
                eyebrow = "TMDB ATTRIBUTION",
                title = "The Movie Database (TMDB)",
                body = "This product uses the TMDB API but is not endorsed or certified by TMDB."
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            AboutSectionBlock(
                eyebrow = "COMMUNITY & METADATA CREDITS",
                title = "Ecosystem Services & Inspiration",
                body = listOf(
                    "Community Comments: Dantotsu Comment DB (comments posted under your AniList account subject to Dantotsu Community Rules).",
                    "UI & Library Inspiration: Chimanew and Nuvio.",
                    "Tracking, Metadata & Reading Services: AniList, MyAnimeList, Kitsu, MangaUpdates, Bangumi, VNDB, RanobeDB, Hardcover, Open Library, Goodreads, Apple Books, Google Books, TMDB, TVMaze, SeriesGraph, OMDb, MDBList, Wikidata, IGDB, Steam, Comic Vine, Metron, Google Gemini, KLIPY, Archive of Our Own (AO3), FanFiction.net, SpaceBattles, Sufficient Velocity, Questionable Questing, and Wattpad."
                ).joinToString("\n\n")
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            AboutSectionBlock(
                eyebrow = "OPEN-SOURCE LICENSE",
                title = "GNU General Public License v3.0 (GPL-3.0)",
                body = listOf(
                    "OmniTrack is free open-source software licensed under GPL-3.0.",
                    "Core Libraries:",
                    "• Android Jetpack (Compose, Material 3, Navigation, Room, DataStore, Lifecycle, Palette, WorkManager)",
                    "• AndroidX Media3 ExoPlayer (Trailer & video playback)",
                    "• Coil 3 (Image loading & caching)",
                    "• OkHttp, Kotlinx Coroutines & Serialization (Networking & JSON)",
                    "• Jsoup (HTML metadata parsing)",
                    "• Haze & Reorderable (Backdrop blur & drag-to-reorder lists)"
                ).joinToString("\n")
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "PROJECT & LEGAL LINKS",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.1.sp,
                    color = AccentGold
                )
                val repoUrl = "https://github.com/${BuildConfig.GITHUB_REPO}"
                val projectLinks = listOf(
                    "GitHub Repository" to repoUrl,
                    "Report a Bug / Request a Feature" to "$repoUrl/issues",
                    "Chimanew (Inspiration)" to "https://github.com/ExZyO/Chimanew",
                    "GNU GPL v3.0 License" to "$repoUrl/blob/main/LICENSE",
                    "Privacy Policy" to "$repoUrl/blob/main/PRIVACY.md"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DarkSurfaceElevated)
                        .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                ) {
                    projectLinks.forEachIndexed { index, (label, url) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Open link",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (index < projectLinks.lastIndex) {
                            HorizontalDivider(color = GlassBorder, thickness = 0.5.dp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AboutSectionBlock(
    eyebrow: String,
    title: String,
    body: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = eyebrow,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.1.sp,
            color = AccentGold
        )
        Text(
            text = title,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Text(
            text = body,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = TextMuted
        )
    }
}
