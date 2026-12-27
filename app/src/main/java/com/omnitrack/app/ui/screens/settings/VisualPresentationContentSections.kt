package com.omnitrack.app.ui.screens.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.BannerSizing
import com.omnitrack.app.data.preferences.DetailsPagePresentation
import com.omnitrack.app.data.preferences.DiscoverLayoutStyle
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.HeroBannerBlurLevel
import com.omnitrack.app.data.preferences.PerformanceSettings
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.AmbientAuraWireframe
import com.omnitrack.app.ui.components.BannerSizingWireframe
import com.omnitrack.app.ui.components.DetailsLayoutWireframe
import com.omnitrack.app.ui.components.DiscoverLayoutWireframe
import com.omnitrack.app.ui.components.PerformanceSettingsContent
import com.omnitrack.app.ui.components.VisualOptionTile
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.OmniThemeSettings
import com.omnitrack.app.ui.theme.OmniThemeState
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
internal fun VisualPresentationLocalizationAndContentSections(
    prefManager: PreferenceManager
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Section 4: Preferred Title Localization
            PresentationSectionTitle("PREFERRED TITLE LOCALIZATION")
            val titlePref by prefManager.preferredTitleLanguage.collectAsState(initial = com.omnitrack.app.data.preferences.PreferredTitleLanguage.ROMAJI)
            val englishSynonymFallback by prefManager.anilistEnglishSynonymFallback.collectAsState(initial = true)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                com.omnitrack.app.data.preferences.PreferredTitleLanguage.values().forEach { lang ->
                    PresentationChoiceCard(
                        title = lang.displayName,
                        description = lang.description,
                        isSelected = titlePref == lang,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                prefManager.updatePreferredTitleLanguage(lang)
                            }
                        }
                    )
                }
                if (titlePref == com.omnitrack.app.data.preferences.PreferredTitleLanguage.ENGLISH) {
                    var applyingLibraryEnglish by remember { mutableStateOf(false) }
                    PresentationChoiceCard(
                        title = "English Alternate Title Fallback",
                        description = "When AniList has no official English title, pick an English alternate title instead of falling back to Romaji.",
                        isSelected = englishSynonymFallback,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                prefManager.updateAniListEnglishSynonymFallback(!englishSynonymFallback)
                            }
                        }
                    )
                    if (englishSynonymFallback) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(0.7.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                .clickable(enabled = !applyingLibraryEnglish) {
                                    applyingLibraryEnglish = true
                                    scope.launch {
                                        val app = context.applicationContext as OmniTrackApplication
                                        val repo = app.repository
                                        val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            val allItems = runCatching { repo.getAllMediaOnce() }.getOrDefault(emptyList())
                                            var count = 0
                                            for (m in allItems) {
                                                if (m.mediaType != MediaType.ANIME &&
                                                    m.mediaType != MediaType.MANGA &&
                                                    m.mediaType != MediaType.NOVEL
                                                ) continue
                                                val aliases = m.searchAliases
                                                    ?.split("|", "\n", ";")
                                                    ?.map { it.trim() }
                                                    ?.filter { it.length >= 4 }
                                                    .orEmpty()
                                                if (aliases.isEmpty()) continue
                                                val picked = PreferenceManager.resolvePreferredEnglishTitle(
                                                    officialEnglish = null,
                                                    romaji = m.title,
                                                    synonyms = aliases,
                                                    fallbackEnabled = true
                                                )
                                                if (!picked.isNullOrBlank() && !picked.equals(m.title, ignoreCase = true)) {
                                                    val curTitle = m.title.trim()
                                                    val looksRomaji = curTitle.contains("-") ||
                                                        PreferenceManager.resolvePreferredEnglishTitle(
                                                            officialEnglish = null,
                                                            romaji = null,
                                                            synonyms = listOf(curTitle),
                                                            fallbackEnabled = true
                                                        ) == null
                                                    if (looksRomaji) {
                                                        val merged = com.omnitrack.app.data.search.mergeSearchAliases(m.searchAliases, m.title, picked)
                                                        runCatching { repo.updateMedia(m.copy(title = picked, searchAliases = merged)) }
                                                        count++
                                                    }
                                                }
                                            }
                                            count
                                        }
                                        applyingLibraryEnglish = false
                                        android.widget.Toast.makeText(
                                            context,
                                            if (updated > 0) "Updated $updated library titles to English"
                                            else "Library titles are already up to date (open any entry to fetch fresh aliases)",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Apply English Titles to Existing Library",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Updates stored Romaji entries in Library using saved English alternate titles",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Text(
                                text = if (applyingLibraryEnglish) "Updatingâ€¦" else "Apply",
                                color = AccentGold,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Section 5: Visual Novels (Spoilers & NSFW)
            PresentationSectionTitle("VISUAL NOVELS (SPOILERS & NSFW)")
            val vnSpoilerLevel by prefManager.vnSpoilerLevel.collectAsState(initial = com.omnitrack.app.data.model.VnSpoilerLevel.MINOR)
            val vnNsfwMode by prefManager.vnNsfwFilterMode.collectAsState(initial = com.omnitrack.app.data.model.VnNsfwFilterMode.BLUR_TAP)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Default Spoiler Visibility", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                com.omnitrack.app.data.model.VnSpoilerLevel.entries.forEach { level ->
                    PresentationChoiceCard(
                        title = level.displayName,
                        description = level.description,
                        isSelected = vnSpoilerLevel == level,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch { prefManager.updateVnSpoilerLevel(level) }
                        }
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("NSFW CG & Artwork Filter", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                com.omnitrack.app.data.model.VnNsfwFilterMode.entries.forEach { mode ->
                    PresentationChoiceCard(
                        title = mode.displayName,
                        description = mode.description,
                        isSelected = vnNsfwMode == mode,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch { prefManager.updateVnNsfwFilterMode(mode) }
                        }
                    )
                }
            }

            // Section 6: Fanfiction (Tab Visibility & Mature/Explicit NSFW Filter)
            PresentationSectionTitle("FANFICTION (TAB & NSFW)")
            val mediaCategoryPrefs by prefManager.mediaCategoryPrefs.collectAsState(
                initial = com.omnitrack.app.data.preferences.MediaCategoryPrefs()
            )
            val fanfictionEnabled = !mediaCategoryPrefs.isHidden(MediaType.FANFICTION)
            val fanficNsfwMode by prefManager.fanficNsfwFilterMode.collectAsState(initial = com.omnitrack.app.data.model.VnNsfwFilterMode.BLUR_TAP)
            PresentationChoiceCard(
                title = if (fanfictionEnabled) "Fanfiction Tab Visible" else "Fanfiction Tab Hidden",
                description = "Show or hide the Fanfiction category tab, Discover shelf, and dashboard rail.",
                isSelected = fanfictionEnabled,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch { prefManager.updateFanfictionEnabled(!fanfictionEnabled) }
                }
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mature / Explicit Cover & Tag Filter", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                com.omnitrack.app.data.model.VnNsfwFilterMode.entries.forEach { mode ->
                    PresentationChoiceCard(
                        title = mode.displayName,
                        description = mode.description,
                        isSelected = fanficNsfwMode == mode,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch { prefManager.updateFanficNsfwFilterMode(mode) }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            // Section 7: Performance Mode & Advanced Optimizations
            PresentationSectionTitle("PERFORMANCE & SMOOTHNESS")
            val perfSettings by prefManager.performanceSettings.collectAsState(initial = PerformanceSettings())
            PerformanceSettingsContent(
                preferenceManager = prefManager,
                settings = perfSettings,
                initiallyExpanded = false
            )

    }
}
