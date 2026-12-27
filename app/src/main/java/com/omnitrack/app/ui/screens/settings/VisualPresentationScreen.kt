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
fun VisualPresentationScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefManager = remember(context) { (context.applicationContext as OmniTrackApplication).preferenceManager }
    val scope = rememberCoroutineScope()
    val presentationSettings by prefManager.presentationSettings.collectAsState(initial = PresentationSettings())
    val discoverLayoutStyle by prefManager.discoverLayoutStyle.collectAsState(initial = DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT)
    val themeSettings by prefManager.themeSettings.collectAsState(initial = OmniThemeSettings())
    val showHeroTitleLogos by prefManager.showHeroTitleLogos.collectAsState(initial = PreferenceManager.cachedShowHeroTitleLogos)
    var showSplashPreview by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Bar: Circle-free pure white back arrow + Title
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
                    modifier = Modifier
                        .size(24.dp)
                        .shadow(elevation = 8.dp, shape = CircleShape)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp)
            ) {
                Text(
                    text = "Visual Presentation & Colors",
                    color = TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp
                )
                Text(
                    text = "Theme accents, layout styles & atmospheric canvas options",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Live Interactive Preview Mockup Box
            LivePresentationMockup(settings = presentationSettings)

            // App Theme & Custom HSV/Hex Accent Colors
            PresentationSectionTitle("THEME & ACCENT COLORS")
            ThemeColorPickerSection(
                themeSettings = themeSettings,
                onSelectTheme = { theme -> scope.launch { prefManager.updateAppTheme(theme) } },
                onToggleAmoledBlack = { enabled -> scope.launch { prefManager.updateAmoledBlack(enabled) } },
                onCustomFirstColorChange = { hex -> scope.launch { prefManager.updateCustomThemeFirstHex(hex) } },
                onCustomSecondColorChange = { hex -> scope.launch { prefManager.updateCustomThemeSecondHex(hex) } },
                onSplashAccentHexChange = { hex -> scope.launch { prefManager.updateSplashAccentHex(hex) } },
                onPreviewSplash = { showSplashPreview = true }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            // Section 1: Details Page Presentation (Pure visual wireframes â€” no text labels)
            PresentationSectionTitle("DETAILS PAGE LAYOUT")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(
                    DetailsPagePresentation.HERO,
                    DetailsPagePresentation.CENTERED_COVER,
                    DetailsPagePresentation.CLASSIC
                ).forEach { mode ->
                    val isSelected = presentationSettings.detailsPagePresentation == mode
                    val borderColor by animateColorAsState(
                        targetValue = if (isSelected) AccentGold else Color.White.copy(alpha = 0.12f),
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "detailsLayoutTileBorder"
                    )
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) AccentGold.copy(alpha = 0.08f) else DarkSurfaceElevated.copy(alpha = 0.72f),
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "detailsLayoutTileBg"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp)
                            .semantics { contentDescription = mode.displayName }
                            .clip(RoundedCornerShape(10.dp))
                            .background(bgColor)
                            .border(
                                width = if (isSelected) 1.5.dp else 0.8.dp,
                                color = borderColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                scope.launch {
                                    prefManager.updateDetailsPagePresentation(mode)
                                }
                            }
                            .padding(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(7.dp))
                                .background(AmoledBlack)
                                .border(0.6.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(7.dp))
                        ) {
                            DetailsLayoutWireframe(presentation = mode)
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(AccentGold),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = OnAccentColor,
                                        modifier = Modifier.size(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        scope.launch {
                            prefManager.updateAutoCenterCoverWhenNoBanner(!presentationSettings.autoCenterCoverWhenNoBanner)
                        }
                    }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-center cover when no banner",
                        color = TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Automatically center cover art when a title has no wide banner",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = presentationSettings.autoCenterCoverWhenNoBanner,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            prefManager.updateAutoCenterCoverWhenNoBanner(enabled)
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = OnAccentColor,
                        checkedTrackColor = AccentGold,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
                    )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        scope.launch {
                            prefManager.setShowHeroTitleLogos(!showHeroTitleLogos)
                        }
                    }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Hero Title Logo Art",
                        color = TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Display stylized title artwork logos on Home & Discover hero banners",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = showHeroTitleLogos,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            prefManager.setShowHeroTitleLogos(enabled)
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = OnAccentColor,
                        checkedTrackColor = AccentGold,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
                    )
                )
            }

            // Section 1B: Discover Tab Layout (Layout A / B / C)
            PresentationSectionTitle("DISCOVER TAB LAYOUT")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DiscoverLayoutStyle.entries.forEach { style ->
                    val shortTitle = when (style) {
                        DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT -> "Spotlight"
                        DiscoverLayoutStyle.HERO_CAROUSEL -> "Carousel"
                        DiscoverLayoutStyle.MINIMAL_RAILS -> "Minimal"
                    }
                    val shortSub = when (style) {
                        DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT -> "Hero + shelves"
                        DiscoverLayoutStyle.HERO_CAROUSEL -> "Top carousel"
                        DiscoverLayoutStyle.MINIMAL_RAILS -> "Search first"
                    }
                    VisualOptionTile(
                        title = shortTitle,
                        subtitle = shortSub,
                        isSelected = discoverLayoutStyle == style,
                        modifier = Modifier.weight(1f),
                        previewHeight = 68.dp,
                        onClick = {
                            scope.launch {
                                prefManager.updateDiscoverLayoutStyle(style)
                            }
                        }
                    ) {
                        DiscoverLayoutWireframe(style = style)
                    }
                }
            }

            // Section 2: Fallback Ambient Atmosphere
            PresentationSectionTitle("FALLBACK AMBIENT AURA")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val isBlur = presentationSettings.fallbackBackgroundStyle == FallbackBackgroundStyle.CINEMATIC_BLUR
                VisualOptionTile(
                    title = "Cinematic Blur",
                    subtitle = "Soft ambient artwork aura backdrop",
                    isSelected = isBlur,
                    modifier = Modifier.weight(1f),
                    previewHeight = 68.dp,
                    onClick = {
                        scope.launch {
                            prefManager.updateFallbackBackgroundStyle(FallbackBackgroundStyle.CINEMATIC_BLUR)
                        }
                    }
                ) {
                    AmbientAuraWireframe(isBlur = true)
                }

                val isSolidBlack = presentationSettings.fallbackBackgroundStyle == FallbackBackgroundStyle.SOLID_BLACK
                VisualOptionTile(
                    title = "Minimalist OLED",
                    subtitle = "Pure #000000 canvas, zero bleed",
                    isSelected = isSolidBlack,
                    modifier = Modifier.weight(1f),
                    previewHeight = 68.dp,
                    onClick = {
                        scope.launch {
                            prefManager.updateFallbackBackgroundStyle(FallbackBackgroundStyle.SOLID_BLACK)
                        }
                    }
                ) {
                    AmbientAuraWireframe(isBlur = false)
                }
            }

            // Section 3B: Wide Hero Banner Blur (Universal + Per-Category Overrides)
            WideHeroBannerBlurSection(
                presentationSettings = presentationSettings,
                prefManager = prefManager
            )


            VisualPresentationLocalizationAndContentSections(prefManager = prefManager)

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
    if (showSplashPreview) {
        com.omnitrack.app.ui.components.OmniStartupSplashOverlay(
            homeReady = true,
            splashAccentHex = themeSettings.splashAccentHex,
            previewMode = true,
            onPreviewFinished = { showSplashPreview = false }
        )
    }
    }
}
