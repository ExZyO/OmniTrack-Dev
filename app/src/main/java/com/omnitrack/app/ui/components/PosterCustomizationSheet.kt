package com.omnitrack.app.ui.components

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.PosterCardStyle
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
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
        PosterPresetOption("Compact", 96),
        PosterPresetOption("Dense", 114),
        PosterPresetOption("Standard", 130),
        PosterPresetOption("Comfort", 156),
        PosterPresetOption("Large", 186),
        PosterPresetOption("Full", 240)
    )
    val radiusPresets = listOf(
        PosterPresetOption("Sharp", 0),
        PosterPresetOption("Subtle", 4),
        PosterPresetOption("Classic", 8),
        PosterPresetOption("Rounded", 12),
        PosterPresetOption("Pill", 16),
        PosterPresetOption("Smooth", 20),
        PosterPresetOption("High", 24)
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
            PosterStyleHeaderRow(
                onConfirmReset = { scope.launch { preferenceManager.resetPosterStyle() } }
            )

            PosterLivePreviewCard(
                style = style,
                draftWidth = draftWidth,
                draftRadius = draftRadius,
                draftEdge = draftEdge,
                draftSheen = draftSheen,
                draftCoverage = draftCoverage
            )

            PosterSizingAndRadiusSection(
                draftWidth = draftWidth,
                draftRadius = draftRadius,
                widthPresets = widthPresets,
                radiusPresets = radiusPresets,
                onWidthChange = { draftWidth = it },
                onWidthCommit = { value -> scope.launch { preferenceManager.updatePosterWidthDp(value) } },
                onRadiusChange = { draftRadius = it },
                onRadiusCommit = { value -> scope.launch { preferenceManager.updatePosterCornerRadiusDp(value) } }
            )

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            PosterDisplayAndDepthSection(
                style = style,
                draftEdge = draftEdge,
                draftSheen = draftSheen,
                draftCoverage = draftCoverage,
                onSetLandscape = { scope.launch { preferenceManager.updatePosterLandscape(it) } },
                onSetHideLabels = { scope.launch { preferenceManager.updatePosterHideLabels(it) } },
                onSetAlwaysClearlogo = { scope.launch { preferenceManager.updateAlwaysShowLandscapeClearlogo(it) } },
                onSetShowQuickProgress = { scope.launch { preferenceManager.updatePosterShowQuickProgress(it) } },
                onSetCardDepthEnabled = { scope.launch { preferenceManager.updateCardDepthEnabled(it) } },
                onEdgeSheenChange = { edge, sheen ->
                    draftEdge = edge
                    draftSheen = sheen
                },
                onEdgeSheenCommit = { edge, sheen ->
                    scope.launch { preferenceManager.updateCardDepthSettings(edge, sheen) }
                },
                onCoverageChange = { draftCoverage = it },
                onCoverageCommit = { value -> scope.launch { preferenceManager.updateCardDepthCoverage(value) } },
                onSetDepthSurface = { key, enabled ->
                    scope.launch { preferenceManager.updateCardDepthSurface(key, enabled) }
                }
            )

            PosterRatingVisibilitySection(
                hideUserPosterRatings = hideUserPosterRatings,
                hideUnratedPosterRatings = hideUnratedPosterRatings,
                onSetHideUserRatings = { checked -> scope.launch { preferenceManager.setHideUserPosterRatings(checked) } },
                onSetHideTrackerRatings = { checked -> scope.launch { preferenceManager.setHideUnratedPosterRatings(checked) } }
            )

            CustomPosterUrlEngineSection(
                currentCustomPosterPattern = currentCustomPosterPattern,
                editingPattern = editingPattern,
                onEditingPatternChange = { editingPattern = it },
                onSavePattern = { pattern -> scope.launch { preferenceManager.updateCustomPosterUrlPattern(pattern) } },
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
                Text(text = "✓ ACTIVE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentGold)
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
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color.White),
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

        Text(text = "Tap to insert token:", fontSize = 10.5.sp, color = TextSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("{imdb_id}", "{tmdb_id}", "{type}", "{typed_id}", "{id}", "{anilist_id}", "{mal_id}").forEach { token ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { onEditingPatternChange(editingPattern + token) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(text = token, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = AccentGold)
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
                colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = OnAccentColor),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(text = "Save Template", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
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
                    Text(text = "Clear", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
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
            val gridColor = Color.White.copy(alpha = 0.05f)
            listOf(0.25f, 0.5f, 0.75f).forEach { fraction ->
                drawLine(color = gridColor, start = Offset(w * fraction, 0f), end = Offset(w * fraction, h), strokeWidth = 1.dp.toPx())
                drawLine(color = gridColor, start = Offset(0f, h * fraction), end = Offset(w, h * fraction), strokeWidth = 1.dp.toPx())
            }
            val thumbX = (edgeStrength / 100f) * w
            val thumbY = ((100f - sheenStrength) / 100f) * h
            val guideColor = AccentGold.copy(alpha = 0.35f)
            drawLine(color = guideColor, start = Offset(thumbX, 0f), end = Offset(thumbX, h), strokeWidth = 1.5.dp.toPx())
            drawLine(color = guideColor, start = Offset(0f, thumbY), end = Offset(w, thumbY), strokeWidth = 1.5.dp.toPx())
            drawCircle(color = AccentGold.copy(alpha = 0.25f), radius = 16.dp.toPx(), center = Offset(thumbX, thumbY))
            drawCircle(color = AccentGold, radius = 9.dp.toPx(), center = Offset(thumbX, thumbY))
            drawCircle(color = Color.White, radius = 4.dp.toPx(), center = Offset(thumbX, thumbY))
        }
        Text(
            text = "Sheen: ${sheenStrength.roundToInt()}% ↑",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 8.dp)
        )
        Text(
            text = "Edge Light: ${edgeStrength.roundToInt()}% →",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 8.dp)
        )
    }
}
