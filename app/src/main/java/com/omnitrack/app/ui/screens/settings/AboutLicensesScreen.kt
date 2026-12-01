package com.omnitrack.app.ui.screens.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.BuildConfig
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Full-screen About, Privacy / BYOK Notice, Disclaimers, Credits, and Open-Source Licenses page.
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
                    text = "OmniTrack v${BuildConfig.VERSION_NAME}",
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
                title = "OmniTrack v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                body = "Room Database Schema v26 • Tracking ${allMedia.size} titles across your personal library."
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            AboutSectionBlock(
                eyebrow = "PRIVACY & BYOK",
                title = "Bring-Your-Own-Key & On-Device Storage",
                body = "Your library, custom artwork, notes, tracker tokens, and optional personal API keys (such as TMDb, OMDb, MDBList, IGDB, and Comic Vine) are stored locally on your device and sent only to the services you explicitly enable."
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
                    "Community Comments: Dantotsu Comment DB API (comments posted under your AniList account subject to Dantotsu Community Rules).",
                    "UI & Library Inspiration: Aniyomi / Mihon and Nuvio.",
                    "Tracking & Metadata APIs: AniList, MyAnimeList, Kitsu, MangaUpdates, Bangumi, VNDB, RanobeDB, Hardcover, Open Library, TMDB, TVMaze, SeriesGraph, OMDb, MDBList, IGDB, Steam, Comic Vine, and Metron."
                ).joinToString("\n\n")
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            AboutSectionBlock(
                eyebrow = "OPEN-SOURCE LICENSE",
                title = "GNU General Public License v3.0 (GPL-3.0)",
                body = listOf(
                    "OmniTrack is free open-source software licensed under GPL-3.0.",
                    "Core Libraries:",
                    "• Android Jetpack (Compose, Material 3, Navigation, Room, DataStore, Lifecycle)",
                    "• Coil 3 (Image loading & caching)",
                    "• OkHttp & Kotlinx Serialization (Networking & JSON)",
                    "• Reorderable (Drag-to-reorder lists)",
                    "• Accompanist / Haze (Visual effects)"
                ).joinToString("\n")
            )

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
