package com.omnitrack.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

private data class PresetOption<T>(val label: String, val value: T)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PosterCustomizationSheet(
    preferenceManager: PreferenceManager,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val style by preferenceManager.posterCardStyle.collectAsState(initial = PosterCardStyle())
    val hideUnratedPosterRatings by preferenceManager.hideUnratedPosterRatings.collectAsState(
        initial = PreferenceManager.cachedHideUnratedPosterRatings
    )
    val hideUserPosterRatings by preferenceManager.hideUserPosterRatings.collectAsState(
        initial = PreferenceManager.cachedHideUserPosterRatings
    )
    val currentCustomPosterPattern by preferenceManager.customPosterUrlPattern.collectAsState(initial = "")
    var editingPattern by remember(currentCustomPosterPattern) { mutableStateOf(currentCustomPosterPattern) }

    var draftWidth by remember(style.widthDp) { mutableFloatStateOf(style.widthDp.toFloat()) }
    var draftRadius by remember(style.cornerRadiusDp) { mutableFloatStateOf(style.cornerRadiusDp.toFloat()) }
    var draftEdge by remember(style.cardDepthEdgeStrength) { mutableFloatStateOf(style.cardDepthEdgeStrength.toFloat()) }
    var draftSheen by remember(style.cardDepthSheenStrength) { mutableFloatStateOf(style.cardDepthSheenStrength.toFloat()) }
    var draftCoverage by remember(style.cardDepthEdgeCoverage) { mutableFloatStateOf(style.cardDepthEdgeCoverage.toFloat()) }

    val widthPresets = listOf(
        PresetOption("Compact", 96),
        PresetOption("Dense", 114),
        PresetOption("Standard", 130),
        PresetOption("Comfort", 156),
        PresetOption("Large", 186),
        PresetOption("Full", 240)
    )

    val radiusPresets = listOf(
        PresetOption("Sharp", 0),
        PresetOption("Subtle", 4),
        PresetOption("Classic", 8),
        PresetOption("Rounded", 12),
        PresetOption("Pill", 16),
        PresetOption("Smooth", 20),
        PresetOption("High", 24)
    )

    ModalBottomSheet(

        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Header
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

                var showResetPosterConfirm by remember { mutableStateOf(false) }
                IconButton(
                    onClick = { showResetPosterConfirm = true }
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = "Reset to Defaults",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (showResetPosterConfirm) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showResetPosterConfirm = false },
                        containerColor = AmoledBlack,
                        titleContentColor = TextPrimary,
                        textContentColor = TextSecondary,
                        title = { Text("Reset Poster Card Style?", fontWeight = FontWeight.Bold) },
                        text = { Text("Restore card width, corner radius, depth lighting, and overlay toggles back to defaults?") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    showResetPosterConfirm = false
                                    scope.launch { preferenceManager.resetPosterStyle() }
                                }
                            ) {
                                Text("Reset", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { showResetPosterConfirm = false }) {
                                Text("Cancel", color = TextSecondary)
                            }
                        }
                    )
                }
            }

            // Live Interactive Preview Box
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

                val effectivePreviewWidth = if (style.isLandscape) {
                    (draftWidth * (180f / 110f)).dp
                } else {
                    draftWidth.dp
                }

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
                                colors = listOf(
                                    Color(0xFF1E293B),
                                    Color(0xFF0F172A),
                                    Color(0xFF020617)
                                )
                            )
                        )
                ) {
                    // Ambient gradient aura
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
                        Text(
                            text = "OmniTrack",
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (!style.hideLabels) {
                            Text(
                                text = "Sample Entry",
                                color = TextSecondary,
                                fontSize = 9.sp
                            )
                        }
                    }
                }
            }

            // Section 1: Card Width / Grid Density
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
                        Text(
                            text = "Card Width",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Applies to Library & Discover portrait grids (Home shelf size is in Home & Hero Layout)",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = "${draftWidth.roundToInt()} dp",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentGold
                    )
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
                                .background(
                                    if (isSelected) AccentGold.copy(alpha = 0.16f)
                                    else Color.White.copy(alpha = 0.05f)
                                )
                                .clickable {
                                    draftWidth = preset.value.toFloat()
                                    scope.launch { preferenceManager.updatePosterWidthDp(preset.value) }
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
                    onValueChange = { draftWidth = it },
                    onValueChangeFinished = {
                        scope.launch { preferenceManager.updatePosterWidthDp(draftWidth.roundToInt()) }
                    },
                    valueRange = 90f..240f,
                    colors = SliderDefaults.colors(
                        thumbColor = AccentGold,
                        activeTrackColor = AccentGold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                    )
                )
            }

            // Section 2: Corner Curvature
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Corner Radius",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${draftRadius.roundToInt()} dp",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentGold
                    )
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
                                .background(
                                    if (isSelected) AccentGold.copy(alpha = 0.16f)
                                    else Color.White.copy(alpha = 0.05f)
                                )
                                .clickable {
                                    draftRadius = preset.value.toFloat()
                                    scope.launch { preferenceManager.updatePosterCornerRadiusDp(preset.value) }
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
                    onValueChange = { draftRadius = it },
                    onValueChangeFinished = {
                        scope.launch { preferenceManager.updatePosterCornerRadiusDp(draftRadius.roundToInt()) }
                    },
                    valueRange = 0f..24f,
                    colors = SliderDefaults.colors(
                        thumbColor = AccentGold,
                        activeTrackColor = AccentGold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                    )
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            // Section 3: Layout Options Toggles (Option A hairline list)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Landscape mode toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "16:9 Landscape Mode",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Switch grid cards from vertical posters to widescreen banners",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = style.isLandscape,
                        onCheckedChange = { scope.launch { preferenceManager.updatePosterLandscape(it) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentColor,
                            checkedTrackColor = AccentGold
                        )
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                // Hide labels toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Hide Card Labels",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Hide titles & metadata below posters for a pure clean gallery",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = style.hideLabels,
                        onCheckedChange = { scope.launch { preferenceManager.updatePosterHideLabels(it) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentColor,
                            checkedTrackColor = AccentGold
                        )
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                // Always Backdrop with Logo in Landscape
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Always Backdrop with Title Logo",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Overlay transparent clearart title logos on landscape 16:9 cards",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = style.alwaysShowLandscapeClearlogo,
                        onCheckedChange = { scope.launch { preferenceManager.updateAlwaysShowLandscapeClearlogo(it) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentColor,
                            checkedTrackColor = AccentGold
                        )
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                // Quick +1 Button on Library Posters
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Show Quick +1 Button on Posters",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Off by default for cleaner posters; toggle on to increment directly from Library cards",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = style.showQuickProgressOnCards,
                        onCheckedChange = { scope.launch { preferenceManager.updatePosterShowQuickProgress(it) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentColor,
                            checkedTrackColor = AccentGold
                        )
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                // Card Depth Effect
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Card Depth & Specular Top Sheen",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "1dp specular edge light gradient and curved glass top-sheen reflection",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = style.cardDepthEnabled,
                        onCheckedChange = { scope.launch { preferenceManager.updateCardDepthEnabled(it) } },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentColor,
                            checkedTrackColor = AccentGold
                        )
                    )
                }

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
                            Text(
                                text = "Depth & Sheen 2D Canvas Pad",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentGold
                            )
                            Text(
                                text = "Edge: ${draftEdge.roundToInt()}% • Sheen: ${draftSheen.roundToInt()}%",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }

                        CardDepthTuningPad(
                            edgeStrength = draftEdge,
                            sheenStrength = draftSheen,
                            onChange = { edge, sheen ->
                                draftEdge = edge
                                draftSheen = sheen
                            },
                            onCommit = { edge, sheen ->
                                scope.launch {
                                    preferenceManager.updateCardDepthSettings(
                                        edge.roundToInt(),
                                        sheen.roundToInt()
                                    )
                                }
                            }
                        )

                        // Quick Presets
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
                                        .background(
                                            if (isSelected) AccentGold.copy(alpha = 0.16f)
                                            else Color.White.copy(alpha = 0.05f)
                                        )
                                        .clickable {
                                            draftEdge = values.first.toFloat()
                                            draftSheen = values.second.toFloat()
                                            scope.launch {
                                                preferenceManager.updateCardDepthSettings(values.first, values.second)
                                            }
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

                        // Section: Edge Light Coverage
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Edge Light Coverage",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentGold
                            )
                            Text(
                                text = "${draftCoverage.roundToInt()}%",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "Top (0%)" to 0,
                                "Half (50%)" to 50,
                                "Full (100%)" to 100
                            ).forEach { (label, value) ->
                                val isSelected = draftCoverage.roundToInt() == value
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (isSelected) AccentGold.copy(alpha = 0.16f)
                                            else Color.White.copy(alpha = 0.05f)
                                        )
                                        .clickable {
                                            draftCoverage = value.toFloat()
                                            scope.launch { preferenceManager.updateCardDepthCoverage(value) }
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
                            onValueChange = { draftCoverage = it },
                            onValueChangeFinished = {
                                scope.launch { preferenceManager.updateCardDepthCoverage(draftCoverage.roundToInt()) }
                            },
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = AccentGold,
                                activeTrackColor = AccentGold,
                                inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                            )
                        )

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

                        // Section: Apply Card Depth To (Surfaces)
                        Text(
                            text = "Apply Card Depth To",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )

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
                                Text(
                                    text = title,
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                Switch(
                                    checked = isEnabled,
                                    onCheckedChange = { enabled ->
                                        scope.launch {
                                            preferenceManager.updateCardDepthSurface(surfaceKey, enabled)
                                        }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = OnAccentColor,
                                        checkedTrackColor = AccentGold
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // ----------------------------------------------------
            // POSTER RATING VISIBILITY (INDIVIDUAL TOGGLES)
            // ----------------------------------------------------
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        scope.launch { preferenceManager.setHideUserPosterRatings(!hideUserPosterRatings) }
                    }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Hide My Rating on Posters",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Hide your personal rating badge across Home, Library, Discover & Details",
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = hideUserPosterRatings,
                    onCheckedChange = { checked ->
                        scope.launch { preferenceManager.setHideUserPosterRatings(checked) }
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
                        scope.launch { preferenceManager.setHideUnratedPosterRatings(!hideUnratedPosterRatings) }
                    }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Hide Tracker Ratings on Posters",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Hide community and tracker scores across Home, Library, Discover & Details",
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = hideUnratedPosterRatings,
                    onCheckedChange = { checked ->
                        scope.launch { preferenceManager.setHideUnratedPosterRatings(checked) }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = OnAccentColor,
                        checkedTrackColor = AccentGold,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
                    )
                )
            }

            // ----------------------------------------------------
            // 1:1 NUVIO CUSTOM POSTER URL ENGINE
            // ----------------------------------------------------
            CustomPosterUrlEngineSection(
                currentCustomPosterPattern = currentCustomPosterPattern,
                editingPattern = editingPattern,
                onEditingPatternChange = { editingPattern = it },
                onSavePattern = { pattern ->
                    scope.launch { preferenceManager.updateCustomPosterUrlPattern(pattern) }
                },
                onClearPattern = {
                    editingPattern = ""
                    scope.launch { preferenceManager.updateCustomPosterUrlPattern("") }
                }
            )

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomPosterUrlEngineSection(
    currentCustomPosterPattern: String,
    editingPattern: String,
    onEditingPatternChange: (String) -> Unit,
    onSavePattern: (String) -> Unit,
    onClearPattern: () -> Unit
) {
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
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
                text = "CUSTOM POSTER SOURCE",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold,
                letterSpacing = 1.sp
            )
            if (currentCustomPosterPattern.isNotBlank()) {
                Text(
                    text = "✓ ACTIVE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold
                )
            }
        }

        Text(
            text = "Provide a poster URL pattern from an external service (e.g. BetterPosters, RPDB). Default remains standard unadorned art. If a placeholder has no value or an image fails to load, the original poster is used automatically. Manually selected covers and banners always override this template.",
            fontSize = 11.5.sp,
            color = TextSecondary,
            lineHeight = 16.sp
        )

        OutlinedTextField(
            value = editingPattern,
            onValueChange = onEditingPatternChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    text = "https://btttr.cc/poster/imdb/poster-default/{imdb_id}.jpg?tag=none&rs=IM",
                    fontSize = 12.sp,
                    color = TextSecondary.copy(alpha = 0.7f)
                )
            },
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = Color.White
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentGold,
                unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                focusedContainerColor = Color.White.copy(alpha = 0.04f),
                unfocusedContainerColor = Color.White.copy(alpha = 0.04f)
            ),
            shape = RoundedCornerShape(8.dp),
            minLines = 2,
            maxLines = 4
        )

        // Quick Token Insert Chips
        Text(
            text = "Tap to insert token:",
            fontSize = 10.5.sp,
            color = TextSecondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("{imdb_id}", "{tmdb_id}", "{type}", "{typed_id}", "{id}", "{anilist_id}", "{mal_id}").forEach { token ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable {
                            onEditingPatternChange(editingPattern + token)
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = token,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = AccentGold
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { onSavePattern(editingPattern) },
                enabled = editingPattern.trim() != currentCustomPosterPattern,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentGold,
                    contentColor = OnAccentColor
                ),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Save Template",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (currentCustomPosterPattern.isNotBlank()) {
                Button(
                    onClick = onClearPattern,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "Clear",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * Interactive 2D Graph Tuning Pad:
 * Lets the user slide across X (Edge Light Strength 0..100) and Y (Specular Sheen Strength 0..100)
 * with live crosshairs, glow thumb, and real-time haptic/visual feedback.
 */
@Composable
fun CardDepthTuningPad(
    edgeStrength: Float,
    sheenStrength: Float,
    onChange: (edge: Float, sheen: Float) -> Unit,
    onCommit: (edge: Float, sheen: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentEdge by rememberUpdatedState(edgeStrength)
    val currentSheen by rememberUpdatedState(sheenStrength)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnCommit by rememberUpdatedState(onCommit)

    var padWidth by remember { mutableFloatStateOf(1f) }
    var padHeight by remember { mutableFloatStateOf(1f) }

    fun valuesAt(x: Float, y: Float): Pair<Float, Float> {
        val edge = (x / padWidth * 100f).coerceIn(0f, 100f)
        val sheen = ((padHeight - y) / padHeight * 100f).coerceIn(0f, 100f)
        return edge to sheen
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(170.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF090D14))
            .border(0.6.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
            .onSizeChanged {
                padWidth = it.width.toFloat().coerceAtLeast(1f)
                padHeight = it.height.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    fun emit(pos: Offset) {
                        val (edge, sheen) = valuesAt(pos.x, pos.y)
                        currentOnChange(edge, sheen)
                    }
                    emit(down.position)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            emit(change.position)
                        }
                    } finally {
                        currentOnCommit(currentEdge, currentSheen)
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Grid lines (25%, 50%, 75%)
            val gridColor = Color.White.copy(alpha = 0.05f)
            listOf(0.25f, 0.5f, 0.75f).forEach { fraction ->
                drawLine(
                    color = gridColor,
                    start = Offset(w * fraction, 0f),
                    end = Offset(w * fraction, h),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = gridColor,
                    start = Offset(0f, h * fraction),
                    end = Offset(w, h * fraction),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Crosshair guidelines to thumb
            val thumbX = (edgeStrength / 100f) * w
            val thumbY = ((100f - sheenStrength) / 100f) * h

            val guideColor = AccentGold.copy(alpha = 0.35f)
            drawLine(
                color = guideColor,
                start = Offset(thumbX, 0f),
                end = Offset(thumbX, h),
                strokeWidth = 1.5.dp.toPx()
            )
            drawLine(
                color = guideColor,
                start = Offset(0f, thumbY),
                end = Offset(w, thumbY),
                strokeWidth = 1.5.dp.toPx()
            )

            // Thumb Outer Glow
            drawCircle(
                color = AccentGold.copy(alpha = 0.25f),
                radius = 16.dp.toPx(),
                center = Offset(thumbX, thumbY)
            )
            // Thumb Accent Ring
            drawCircle(
                color = AccentGold,
                radius = 9.dp.toPx(),
                center = Offset(thumbX, thumbY)
            )
            // Thumb Center Core
            drawCircle(
                color = Color.White,
                radius = 4.dp.toPx(),
                center = Offset(thumbX, thumbY)
            )
        }

        // Top Left: Sheen Y-axis indicator
        Text(
            text = "Sheen: ${sheenStrength.roundToInt()}% ↑",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 10.dp, top = 8.dp)
        )

        // Bottom Right: Edge Light X-axis indicator
        Text(
            text = "Edge Light: ${edgeStrength.roundToInt()}% →",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 8.dp)
        )
    }
}
