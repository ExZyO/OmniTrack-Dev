package com.omnitrack.app.ui.screens.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.omnitrack.app.ui.components.TappableSlider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Typography & Reading Style Sheet with Details cinematic blurred backdrop,
 * dual font-size sliders (Coarse 1.0 sp + Fine 0.1 sp), Left/Justify alignment,
 * embedded/custom fonts, and clean OLED reading toggles.
 */
@Composable
fun ReaderTypographySheet(
    coverModel: String?,
    settings: ReaderThemeSettings,
    embeddedFontNames: List<String>,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onCommitSettings: (ReaderThemeSettings) -> Unit = onUpdateSettings,
    onPickCustomFontFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    val wholeSp = floor(settings.fontSizeSp.toDouble()).toInt().coerceIn(12, 42)
    val fineTenth = (((settings.fontSizeSp - wholeSp) * 10f).roundToInt()).coerceIn(0, 9)
    val accent = com.omnitrack.app.ui.theme.AccentGold
    // Track latest settings synchronously so quick tap-to-seek on Slider tracks commits the NEW value, not stale params!
    val latestDraft = remember { arrayOf(settings) }
    latestDraft[0] = settings

    // Solid dark by default for crisp legibility; while actively dragging any slider,
    // fade the scrim, sheet background, and other controls to 100% transparent while
    // keeping only the active slider subtly visible so the user sees text changes live.
    var activeDraggingSlider by remember { mutableStateOf<String?>(null) }
    val isDraggingAny = activeDraggingSlider != null
    val scrimAlpha by animateFloatAsState(
        targetValue = if (isDraggingAny) 0f else 0.45f,
        animationSpec = tween(140),
        label = "typoScrimAlpha"
    )
    val sheetBgAlpha by animateFloatAsState(
        targetValue = if (isDraggingAny) 0f else 0.96f,
        animationSpec = tween(140),
        label = "typoSheetBgAlpha"
    )
    val inactiveUiAlpha by animateFloatAsState(
        targetValue = if (isDraggingAny) 0f else 1f,
        animationSpec = tween(140),
        label = "typoInactiveUiAlpha"
    )
    fun rowAlpha(key: String): Float = when {
        !isDraggingAny -> 1f
        activeDraggingSlider == key -> 0.48f
        else -> 0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(Color(0xFF121214).copy(alpha = sheetBgAlpha))
                .border(0.8.dp, Color.White.copy(alpha = 0.14f * sheetBgAlpha), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = inactiveUiAlpha },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Typography & Reading",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Reset Sliders",
                        color = accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(accent.copy(alpha = 0.12f))
                            .clickable {
                                val def = ReaderThemeSettings()
                                val updated = latestDraft[0].copy(
                                    fontSizeSp = def.fontSizeSp,
                                    lineHeightMultiplier = def.lineHeightMultiplier,
                                    paragraphSpacingDp = def.paragraphSpacingDp,
                                    horizontalMarginDp = def.horizontalMarginDp
                                )
                                latestDraft[0] = updated
                                onUpdateSettings(updated)
                                onCommitSettings(updated)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                    }
                }

                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.graphicsLayer { alpha = inactiveUiAlpha }
                    )
                    Spacer(Modifier.height(14.dp))

                    // Coarse 1.0 sp Font Size Slider
                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("font_coarse") }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Font Size (1.0 steps)", color = Color.White, fontSize = 14.sp)
                        Text(
                            text = String.format(Locale.US, "%.1f sp", settings.fontSizeSp),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StepButton("-1") {
                            val next = (settings.fontSizeSp - 1f).coerceIn(12f, 42.9f)
                            val updated = settings.copy(fontSizeSp = (next * 10f).roundToInt() / 10f)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                        TappableSlider(
                            value = wholeSp.toFloat(),
                            onValueChange = { newWhole ->
                                val combined = newWhole.roundToInt().coerceIn(12, 42) + fineTenth / 10f
                                val updated = latestDraft[0].copy(fontSizeSp = combined)
                                latestDraft[0] = updated
                                onUpdateSettings(updated)
                            },
                            onValueChangeFinished = { finalWhole ->
                                val combined = finalWhole.roundToInt().coerceIn(12, 42) + fineTenth / 10f
                                val updated = latestDraft[0].copy(fontSizeSp = combined)
                                latestDraft[0] = updated
                                onCommitSettings(updated)
                            },
                            onDragStateChange = { dragging ->
                                activeDraggingSlider = if (dragging) "font_coarse" else null
                            },
                            valueRange = 12f..42f,
                            steps = 29,
                            thumbColor = accent,
                            activeTrackColor = accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                        )
                        StepButton("+1") {
                            val next = (settings.fontSizeSp + 1f).coerceIn(12f, 42.9f)
                            val updated = settings.copy(fontSizeSp = (next * 10f).roundToInt() / 10f)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Fine 0.1 sp Font Size Slider
                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("font_fine") }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Fine Font Size (0.1 steps)", color = Color.White, fontSize = 14.sp)
                        Text(
                            text = "+0.$fineTenth sp",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StepButton("-0.1") {
                            val next = (settings.fontSizeSp - 0.1f).coerceIn(12f, 42.9f)
                            val updated = settings.copy(fontSizeSp = (next * 10f).roundToInt() / 10f)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                        TappableSlider(
                            value = fineTenth.toFloat(),
                            onValueChange = { newTenth ->
                                val combined = wholeSp + newTenth.roundToInt().coerceIn(0, 9) / 10f
                                val updated = latestDraft[0].copy(fontSizeSp = combined)
                                latestDraft[0] = updated
                                onUpdateSettings(updated)
                            },
                            onValueChangeFinished = { finalTenth ->
                                val combined = wholeSp + finalTenth.roundToInt().coerceIn(0, 9) / 10f
                                val updated = latestDraft[0].copy(fontSizeSp = combined)
                                latestDraft[0] = updated
                                onCommitSettings(updated)
                            },
                            onDragStateChange = { dragging ->
                                activeDraggingSlider = if (dragging) "font_fine" else null
                            },
                            valueRange = 0f..9f,
                            steps = 8,
                            thumbColor = accent,
                            activeTrackColor = accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                        )
                        StepButton("+0.1") {
                            val next = (settings.fontSizeSp + 0.1f).coerceIn(12f, 42.9f)
                            val updated = settings.copy(fontSizeSp = (next * 10f).roundToInt() / 10f)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Alignment & Font Choice (fade completely out while dragging a slider)
                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = inactiveUiAlpha }) {
                    // Alignment (Left / Justify)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TypographyOptionChip(
                            label = "Align Left",
                            selected = !settings.textJustified,
                            onClick = {
                                val updated = settings.copy(textJustified = false)
                                onUpdateSettings(updated)
                                onCommitSettings(updated)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TypographyOptionChip(
                            label = "Justify Text",
                            selected = settings.textJustified,
                            onClick = {
                                val updated = settings.copy(textJustified = true)
                                onUpdateSettings(updated)
                                onCommitSettings(updated)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Word Wrapping (No Split vs Hyphenate)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TypographyOptionChip(
                            label = "Wrap Whole Words",
                            selected = !settings.hyphenateWords,
                            onClick = {
                                val updated = settings.copy(hyphenateWords = false)
                                onUpdateSettings(updated)
                                onCommitSettings(updated)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TypographyOptionChip(
                            label = "Hyphenate Words",
                            selected = settings.hyphenateWords,
                            onClick = {
                                val updated = settings.copy(hyphenateWords = true)
                                onUpdateSettings(updated)
                                onCommitSettings(updated)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Font Choice
                    Text("Font Family", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    val baseFonts = listOf(
                        "EPUB_DEFAULT" to "Book",
                        "SERIF" to "Serif",
                        "SANS" to "Sans",
                        "MONOSPACE" to "Mono"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val activeFontKey = settings.overrideFontName ?: "EPUB_DEFAULT"
                        baseFonts.forEach { (key, label) ->
                            TypographyOptionChip(
                                label = label,
                                selected = activeFontKey == key,
                                onClick = {
                                    val updated = settings.copy(overrideFontName = key.takeUnless { it == "EPUB_DEFAULT" })
                                    onUpdateSettings(updated)
                                    onCommitSettings(updated)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (embeddedFontNames.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Embedded fonts: ${embeddedFontNames.distinct().take(4).joinToString(", ")}",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 12.sp
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                            .clickable { onPickCustomFontFolder() }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (settings.customFontFolderUri.isNullOrBlank()) {
                                "Import Custom Font Folder (.ttf / .otf)"
                            } else {
                                "Custom Font Folder Connected (Tap to Change)"
                            },
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Line Height & Margins
                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("line_spacing") }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Line Spacing", color = Color.White, fontSize = 14.sp)
                        Text(String.format(Locale.US, "%.2fx", settings.lineHeightMultiplier), color = Color.White, fontSize = 13.sp)
                    }
                    TappableSlider(
                        value = settings.lineHeightMultiplier,
                        onValueChange = {
                            val updated = latestDraft[0].copy(lineHeightMultiplier = it)
                            latestDraft[0] = updated
                            onUpdateSettings(updated)
                        },
                        onValueChangeFinished = { finalVal ->
                            val updated = latestDraft[0].copy(lineHeightMultiplier = finalVal)
                            latestDraft[0] = updated
                            onCommitSettings(updated)
                        },
                        onDragStateChange = { dragging ->
                            activeDraggingSlider = if (dragging) "line_spacing" else null
                        },
                        valueRange = 1.1f..2.2f,
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                    )
                    }

                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("side_margins") }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Side Margins", color = Color.White, fontSize = 14.sp)
                        Text("${settings.horizontalMarginDp.roundToInt()} dp", color = Color.White, fontSize = 13.sp)
                    }
                    TappableSlider(
                        value = settings.horizontalMarginDp.coerceIn(6f, 48f),
                        onValueChange = {
                            val updated = latestDraft[0].copy(horizontalMarginDp = it.roundToInt().coerceIn(6, 48).toFloat())
                            latestDraft[0] = updated
                            onUpdateSettings(updated)
                        },
                        onValueChangeFinished = { finalVal ->
                            val updated = latestDraft[0].copy(horizontalMarginDp = finalVal.roundToInt().coerceIn(6, 48).toFloat())
                            latestDraft[0] = updated
                            onCommitSettings(updated)
                        },
                        onDragStateChange = { dragging ->
                            activeDraggingSlider = if (dragging) "side_margins" else null
                        },
                        valueRange = 6f..48f,
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                    )
                    }

                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = inactiveUiAlpha }) {
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                    Spacer(Modifier.height(6.dp))

                    // Clean Toggles
                    TypographyToggleRow(
                        label = "Pull at Chapter End to Switch",
                        checked = settings.chapterPullToSwitch,
                        onCheckedChange = {
                            val updated = settings.copy(chapterPullToSwitch = it)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    )
                    TypographyToggleRow(
                        label = "Continuous Chapter Scroll",
                        checked = settings.continuousChapterScroll,
                        onCheckedChange = {
                            val updated = settings.copy(continuousChapterScroll = it)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    )
                    TypographyToggleRow(
                        label = "First-Line Paragraph Indent",
                        checked = settings.paragraphIndent,
                        onCheckedChange = {
                            val updated = settings.copy(paragraphIndent = it)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    )
                    TypographyToggleRow(
                        label = "Italic Body Text",
                        checked = settings.italicBody,
                        onCheckedChange = {
                            val updated = settings.copy(italicBody = it)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    )
                    TypographyToggleRow(
                        label = "HTML5 System Boxes & Tables",
                        checked = settings.enableHtmlBoxStyling,
                        onCheckedChange = {
                            val updated = settings.copy(enableHtmlBoxStyling = it)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    )
                    TypographyToggleRow(
                        label = "Keep Screen Awake",
                        checked = settings.keepScreenAwake,
                        onCheckedChange = {
                            val updated = settings.copy(keepScreenAwake = it)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    )
                    TypographyToggleRow(
                        label = "Readium: Scroll (off = Paginated)",
                        checked = settings.readiumScrollMode,
                        onCheckedChange = {
                            val updated = settings.copy(readiumScrollMode = it)
                            onUpdateSettings(updated)
                            onCommitSettings(updated)
                        }
                    )

                    Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
    }

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TypographyOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = com.omnitrack.app.ui.theme.AccentGold
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent else Color.White.copy(alpha = 0.12f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun TypographyToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val accent = com.omnitrack.app.ui.theme.AccentGold
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.22f)
            )
        )
    }
}
