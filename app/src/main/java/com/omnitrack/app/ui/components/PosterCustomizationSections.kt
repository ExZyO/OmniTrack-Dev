package com.omnitrack.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt

internal data class PosterPresetOption<T>(val label: String, val value: T)

@Composable
internal fun PosterStyleHeaderRow(onConfirmReset: () -> Unit) {
    var showResetPosterConfirm by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AccentGold.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.ViewModule,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column {
                Text(
                    text = "Poster Card Style",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Customize grid sizing, corner curvature & layout",
                    fontSize = 11.5.sp,
                    color = TextSecondary
                )
            }
        }

        IconButton(onClick = { showResetPosterConfirm = true }) {
            Icon(
                imageVector = Icons.Default.RestartAlt,
                contentDescription = "Reset to Defaults",
                tint = Color(0xFFEF4444),
                modifier = Modifier.size(22.dp)
            )
        }
    }
    if (showResetPosterConfirm) {
        AlertDialog(
            onDismissRequest = { showResetPosterConfirm = false },
            containerColor = AmoledBlack,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Reset Poster Card Style?", fontWeight = FontWeight.Bold) },
            text = { Text("Restore card width, corner radius, depth lighting, and overlay toggles back to defaults?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetPosterConfirm = false
                        onConfirmReset()
                    }
                ) {
                    Text("Reset", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetPosterConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
internal fun PosterLivePreviewCard(
    style: PosterCardStyle,
    draftWidth: Float,
    draftRadius: Float,
    draftEdge: Float,
    draftSheen: Float,
    draftCoverage: Float
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.02f))
            .border(0.6.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "LIVE PREVIEW • ${draftWidth.roundToInt()}dp × ${if (style.isLandscape) "16:9" else "2:3"} • ${draftRadius.roundToInt()}dp radius",
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = AccentGold,
            letterSpacing = 0.5.sp
        )

        val previewCornerRadius by animateDpAsState(
            targetValue = draftRadius.dp,
            label = "previewCornerRadius"
        )
        val effectivePreviewWidth = if (style.isLandscape) (draftWidth * (180f / 110f)).dp else draftWidth.dp

        Box(
            modifier = Modifier
                .width(effectivePreviewWidth)
                .aspectRatio(if (style.isLandscape) 16f / 9f else 0.68f)
                .shadow(12.dp, RoundedCornerShape(previewCornerRadius))
                .clip(RoundedCornerShape(previewCornerRadius))
                .glassCardDepth(
                    shape = RoundedCornerShape(previewCornerRadius),
                    edgeStrength = draftEdge,
                    sheenStrength = draftSheen,
                    edgeCoverage = draftCoverage,
                    enabled = style.cardDepthEnabled
                )
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF1E293B), Color(0xFF0F172A), Color(0xFF020617))
                    )
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.5f to Color.Transparent,
                            1f to AmoledBlack.copy(alpha = 0.85f)
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
            ) {
                Text(text = "OmniTrack", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                if (!style.hideLabels) {
                    Text(text = "Sample Entry", color = TextSecondary, fontSize = 9.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PosterSizingAndRadiusSection(
    draftWidth: Float,
    draftRadius: Float,
    widthPresets: List<PosterPresetOption<Int>>,
    radiusPresets: List<PosterPresetOption<Int>>,
    onWidthChange: (Float) -> Unit,
    onWidthCommit: (Int) -> Unit,
    onRadiusChange: (Float) -> Unit,
    onRadiusCommit: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Applies to Library & Discover grids. Home shelves use Home Customizer → Home Cover Size.",
            fontSize = 11.sp,
            color = TextSecondary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Card Width", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(
                    text = "Applies to Library & Discover portrait grids (Home shelf size is in Home & Hero Layout)",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
            Text(text = "${draftWidth.roundToInt()} dp", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AccentGold)
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            widthPresets.forEach { preset ->
                val isSelected = draftWidth.roundToInt() == preset.value
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
                        .clickable {
                            onWidthChange(preset.value.toFloat())
                            onWidthCommit(preset.value)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = preset.label,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) AccentGold else TextSecondary
                    )
                }
            }
        }

        Slider(
            value = draftWidth,
            onValueChange = onWidthChange,
            onValueChangeFinished = { onWidthCommit(draftWidth.roundToInt()) },
            valueRange = 90f..240f,
            colors = SliderDefaults.colors(
                thumbColor = AccentGold,
                activeTrackColor = AccentGold,
                inactiveTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Corner Radius", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(text = "${draftRadius.roundToInt()} dp", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AccentGold)
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            radiusPresets.forEach { preset ->
                val isSelected = draftRadius.roundToInt() == preset.value
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
                        .clickable {
                            onRadiusChange(preset.value.toFloat())
                            onRadiusCommit(preset.value)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = preset.label,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) AccentGold else TextSecondary
                    )
                }
            }
        }

        Slider(
            value = draftRadius,
            onValueChange = onRadiusChange,
            onValueChangeFinished = { onRadiusCommit(draftRadius.roundToInt()) },
            valueRange = 0f..24f,
            colors = SliderDefaults.colors(
                thumbColor = AccentGold,
                activeTrackColor = AccentGold,
                inactiveTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PosterDisplayAndDepthSection(
    style: PosterCardStyle,
    draftEdge: Float,
    draftSheen: Float,
    draftCoverage: Float,
    onSetLandscape: (Boolean) -> Unit,
    onSetHideLabels: (Boolean) -> Unit,
    onSetAlwaysClearlogo: (Boolean) -> Unit,
    onSetShowQuickProgress: (Boolean) -> Unit,
    onSetCardDepthEnabled: (Boolean) -> Unit,
    onEdgeSheenChange: (Float, Float) -> Unit,
    onEdgeSheenCommit: (Int, Int) -> Unit,
    onCoverageChange: (Float) -> Unit,
    onCoverageCommit: (Int) -> Unit,
    onSetDepthSurface: (String, Boolean) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PosterSwitchRow(
            title = "16:9 Landscape Mode",
            subtitle = "Switch grid cards from vertical posters to widescreen banners",
            checked = style.isLandscape,
            onCheckedChange = onSetLandscape
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        PosterSwitchRow(
            title = "Hide Card Labels",
            subtitle = "Hide titles & metadata below posters for a pure clean gallery",
            checked = style.hideLabels,
            onCheckedChange = onSetHideLabels
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        PosterSwitchRow(
            title = "Always Backdrop with Title Logo",
            subtitle = "Overlay transparent clearart title logos on landscape 16:9 cards",
            checked = style.alwaysShowLandscapeClearlogo,
            onCheckedChange = onSetAlwaysClearlogo
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        PosterSwitchRow(
            title = "Show Quick +1 Button on Posters",
            subtitle = "Off by default for cleaner posters; toggle on to increment directly from Library cards",
            checked = style.showQuickProgressOnCards,
            onCheckedChange = onSetShowQuickProgress
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        PosterSwitchRow(
            title = "Card Depth & Specular Top Sheen",
            subtitle = "1dp specular edge light gradient and curved glass top-sheen reflection",
            checked = style.cardDepthEnabled,
            onCheckedChange = onSetCardDepthEnabled
        )

        if (style.cardDepthEnabled) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Depth & Sheen 2D Canvas Pad", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AccentGold)
                    Text(text = "Edge: ${draftEdge.roundToInt()}% • Sheen: ${draftSheen.roundToInt()}%", fontSize = 11.sp, color = TextSecondary)
                }

                CardDepthTuningPad(
                    edgeStrength = draftEdge,
                    sheenStrength = draftSheen,
                    onChange = onEdgeSheenChange,
                    onCommit = { edge, sheen -> onEdgeSheenCommit(edge.roundToInt(), sheen.roundToInt()) }
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "Default" to (50 to 35),
                        "Subtle" to (28 to 10),
                        "Balanced" to (42 to 15),
                        "Bold" to (56 to 22),
                        "Glassy" to (70 to 25)
                    ).forEach { (label, values) ->
                        val isSelected = draftEdge.roundToInt() == values.first && draftSheen.roundToInt() == values.second
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isSelected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
                                .clickable {
                                    onEdgeSheenChange(values.first.toFloat(), values.second.toFloat())
                                    onEdgeSheenCommit(values.first, values.second)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) AccentGold else TextSecondary
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Edge Light Coverage", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AccentGold)
                    Text(text = "${draftCoverage.roundToInt()}%", fontSize = 11.sp, color = TextSecondary)
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Top (0%)" to 0, "Half (50%)" to 50, "Full (100%)" to 100).forEach { (label, value) ->
                        val isSelected = draftCoverage.roundToInt() == value
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isSelected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
                                .clickable {
                                    onCoverageChange(value.toFloat())
                                    onCoverageCommit(value)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) AccentGold else TextSecondary
                            )
                        }
                    }
                }

                Slider(
                    value = draftCoverage,
                    onValueChange = onCoverageChange,
                    onValueChangeFinished = { onCoverageCommit(draftCoverage.roundToInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = AccentGold,
                        activeTrackColor = AccentGold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                    )
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                Text(text = "Apply Card Depth To", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)

                listOf(
                    "Posters & Grid Cards" to ("posters" to style.cardDepthPostersEnabled),
                    "Continue Tracking Cards" to ("continue_watching" to style.cardDepthContinueWatchingEnabled)
                ).forEach { (title, pair) ->
                    val (surfaceKey, isEnabled) = pair
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = title, fontSize = 12.sp, color = TextSecondary)
                        Switch(
                            checked = isEnabled,
                            onCheckedChange = { enabled -> onSetDepthSurface(surfaceKey, enabled) },
                            colors = SwitchDefaults.colors(checkedThumbColor = OnAccentColor, checkedTrackColor = AccentGold)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(text = subtitle, fontSize = 11.sp, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = OnAccentColor, checkedTrackColor = AccentGold)
        )
    }
}

@Composable
internal fun PosterRatingVisibilitySection(
    hideUserPosterRatings: Boolean,
    hideUnratedPosterRatings: Boolean,
    onSetHideUserRatings: (Boolean) -> Unit,
    onSetHideTrackerRatings: (Boolean) -> Unit
) {
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSetHideUserRatings(!hideUserPosterRatings) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = "Hide My Rating on Posters", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(
                text = "Hide your personal rating badge across Home, Library, Discover & Details",
                fontSize = 11.5.sp,
                color = TextSecondary
            )
        }
        Switch(
            checked = hideUserPosterRatings,
            onCheckedChange = onSetHideUserRatings,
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
            .clickable { onSetHideTrackerRatings(!hideUnratedPosterRatings) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = "Hide Tracker Ratings on Posters", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(
                text = "Hide community and tracker scores across Home, Library, Discover & Details",
                fontSize = 11.5.sp,
                color = TextSecondary
            )
        }
        Switch(
            checked = hideUnratedPosterRatings,
            onCheckedChange = onSetHideTrackerRatings,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccentColor,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}
