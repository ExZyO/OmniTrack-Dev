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
internal fun WideHeroBannerBlurSection(
    presentationSettings: PresentationSettings,
    prefManager: PreferenceManager
) {
    val scope = rememberCoroutineScope()
    PresentationSectionTitle("WIDE HERO BANNER BLUR (HOME, DISCOVER & DETAILS)")
    var selectedBlurCategory by remember { mutableStateOf(MediaType.ANIME) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Universal Banner Blur",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Default blur applied to wide hero banners unless overridden by a category",
                    fontSize = 11.5.sp,
                    color = TextSecondary
                )
            }
            if (presentationSettings.categoryBannerBlurOverrides.isNotEmpty()) {
                Text(
                    text = "Reset (${presentationSettings.categoryBannerBlurOverrides.size})",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold,
                    modifier = Modifier
                        .clickable {
                            scope.launch { prefManager.clearAllCategoryHeroBannerBlurOverrides() }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HeroBannerBlurLevel.entries.forEach { level ->
                val active = presentationSettings.universalBannerBlur == level
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                        .border(
                            0.7.dp,
                            if (active) AccentGold else Color.White.copy(alpha = 0.08f),
                            RoundedCornerShape(6.dp)
                        )
                        .clickable {
                            scope.launch { prefManager.updateUniversalHeroBannerBlur(level) }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = level.shortLabel,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) AccentGold else TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

        Text(
            text = "Per-Category Override",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MediaType.filterTabs.filter { it != MediaType.ALL }.forEach { cat ->
                val hasOverride = presentationSettings.categoryBannerBlurOverrides.containsKey(cat.name)
                val isSelected = selectedBlurCategory == cat
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                isSelected -> AccentGold.copy(alpha = 0.18f)
                                hasOverride -> AccentGold.copy(alpha = 0.07f)
                                else -> Color.White.copy(alpha = 0.04f)
                            }
                        )
                        .border(
                            0.7.dp,
                            when {
                                isSelected -> AccentGold
                                hasOverride -> AccentGold.copy(alpha = 0.40f)
                                else -> Color.White.copy(alpha = 0.07f)
                            },
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { selectedBlurCategory = cat }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    val overrideLvl = presentationSettings.categoryBannerBlurOverrides[cat.name]
                    Text(
                        text = if (overrideLvl != null) "${cat.displayName} \u00B7 ${overrideLvl.shortLabel}" else cat.displayName,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected || hasOverride) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected || hasOverride) AccentGold else TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        val currentCatOverride = presentationSettings.categoryBannerBlurOverrides[selectedBlurCategory.name]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val inheritActive = currentCatOverride == null
            Box(
                modifier = Modifier
                    .weight(1.45f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (inheritActive) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                    .border(
                        0.7.dp,
                        if (inheritActive) AccentGold else Color.White.copy(alpha = 0.08f),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable {
                        scope.launch { prefManager.updateCategoryHeroBannerBlurOverride(selectedBlurCategory, null) }
                    }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Inherit (${presentationSettings.universalBannerBlur.shortLabel})",
                    fontSize = 11.sp,
                    fontWeight = if (inheritActive) FontWeight.Bold else FontWeight.Medium,
                    color = if (inheritActive) AccentGold else TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HeroBannerBlurLevel.entries.forEach { level ->
                val active = currentCatOverride == level
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                        .border(
                            0.7.dp,
                            if (active) AccentGold else Color.White.copy(alpha = 0.08f),
                            RoundedCornerShape(6.dp)
                        )
                        .clickable {
                            scope.launch { prefManager.updateCategoryHeroBannerBlurOverride(selectedBlurCategory, level) }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = level.shortLabel,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) AccentGold else TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

