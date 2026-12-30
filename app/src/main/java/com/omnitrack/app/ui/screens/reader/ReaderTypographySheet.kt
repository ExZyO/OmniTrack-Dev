package com.omnitrack.app.ui.screens.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.omnitrack.app.data.reader.ReaderAlignmentMode
import com.omnitrack.app.data.reader.ReaderHyphenationMode
import com.omnitrack.app.data.reader.ReaderIndentMode
import com.omnitrack.app.data.reader.ReaderTypographyPolicy
import com.omnitrack.app.ui.components.TappableSlider
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Borderless Pure-OLED / Cinematic-backed Typography & Reading Style sheet matching OmniTrack's
 * modern Audiobook & Reader Menu sheets.
 * - Solid OLED black or live blurred Cinematic Backdrop by default for crisp readability.
 * - While actively dragging ANY slider, fades the backdrop and other controls to 100% transparent
 *   while keeping only the dragged slider subtly visible so you see text changes live on the book.
 * - Zero pills, zero boxy borders, camera-cutout safe, BackHandler wired.
 */
@Composable
fun ReaderTypographySheet(
    coverModel: String?,
    settings: ReaderThemeSettings,
    embeddedFontNames: List<String>,
    readiumEnabled: Boolean = false,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onCommitSettings: (ReaderThemeSettings) -> Unit = onUpdateSettings,
    onPickCustomFontFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }

    val wholeSp = floor(settings.fontSizeSp.toDouble()).toInt().coerceIn(12, 42)
    val fineTenth = (((settings.fontSizeSp - wholeSp) * 10f).roundToInt()).coerceIn(0, 9)
    val accent = AccentGold
    val latestDraft = remember { arrayOf(settings) }
    latestDraft[0] = settings
    var showCustomFontsManager by remember { mutableStateOf(false) }

    var activeDraggingSlider by remember { mutableStateOf<String?>(null) }
    val isDraggingAny = activeDraggingSlider != null
    val scrimAlpha by animateFloatAsState(
        targetValue = if (isDraggingAny) 0f else 0.62f,
        animationSpec = tween(140),
        label = "typoScrimAlpha"
    )
    val sheetBgAlpha by animateFloatAsState(
        targetValue = if (isDraggingAny) 0f else 1f,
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
            )
            .statusBarsPadding()
            .displayCutoutPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        val innerContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.08f * inactiveUiAlpha),
                    thickness = 0.5.dp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = inactiveUiAlpha }
                        .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Typography & Reading",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Reset Sliders",
                        color = accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable {
                                val def = ReaderThemeSettings()
                                val updated = latestDraft[0].copy(
                                    fontSizeSp = def.fontSizeSp,
                                    lineHeightMultiplier = def.lineHeightMultiplier,
                                    usePublisherLineHeight = def.usePublisherLineHeight,
                                    paragraphSpacingDp = def.paragraphSpacingDp,
                                    usePublisherParagraphSpacing = def.usePublisherParagraphSpacing,
                                    horizontalMarginDp = def.horizontalMarginDp
                                )
                                latestDraft[0] = updated
                                onUpdateSettings(updated)
                                onCommitSettings(updated)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.08f * inactiveUiAlpha),
                    thickness = 0.5.dp
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Coarse 1.0 sp Font Size Slider
                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("font_coarse") }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Font Size", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = String.format(Locale.US, "%.1f sp", settings.fontSizeSp),
                                color = accent,
                                fontSize = 13.5.sp,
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
                                thumbColor = TextPrimary,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.14f),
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

                    // Fine 0.1 sp Font Size Slider
                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("font_fine") }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Fine Font Size", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = "+0.$fineTenth sp",
                                color = accent,
                                fontSize = 12.5.sp,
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
                                thumbColor = TextPrimary,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.14f),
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

                    // Line Spacing, Paragraph Spacing & Side Margins (kept directly under Font Size for instant live preview)
                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("line_spacing") }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Line Spacing", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (settings.usePublisherLineHeight) "Book"
                                    else String.format(Locale.US, "%.2fx", settings.lineHeightMultiplier),
                                    color = accent,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                CompactPublisherToggleChip(
                                    selected = settings.usePublisherLineHeight,
                                    onClick = {
                                        val updated = latestDraft[0].copy(
                                            usePublisherLineHeight = !latestDraft[0].usePublisherLineHeight
                                        )
                                        latestDraft[0] = updated
                                        onUpdateSettings(updated)
                                        onCommitSettings(updated)
                                    }
                                )
                            }
                        }
                        TappableSlider(
                            value = settings.lineHeightMultiplier,
                            onValueChange = {
                                val updated = latestDraft[0].copy(
                                    lineHeightMultiplier = it,
                                    usePublisherLineHeight = false
                                )
                                latestDraft[0] = updated
                                onUpdateSettings(updated)
                            },
                            onValueChangeFinished = { finalVal ->
                                val updated = latestDraft[0].copy(
                                    lineHeightMultiplier = finalVal,
                                    usePublisherLineHeight = false
                                )
                                latestDraft[0] = updated
                                onCommitSettings(updated)
                            },
                            onDragStateChange = { dragging ->
                                activeDraggingSlider = if (dragging) "line_spacing" else null
                            },
                            valueRange = 1.1f..2.2f,
                            thumbColor = if (settings.usePublisherLineHeight) TextSecondary else TextPrimary,
                            activeTrackColor = if (settings.usePublisherLineHeight) accent.copy(alpha = 0.42f) else accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                        )
                    }

                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("paragraph_spacing") }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Paragraph Spacing", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (settings.usePublisherParagraphSpacing) "Book"
                                    else "${settings.paragraphSpacingDp.roundToInt()} dp",
                                    color = accent,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                CompactPublisherToggleChip(
                                    selected = settings.usePublisherParagraphSpacing,
                                    onClick = {
                                        val updated = latestDraft[0].copy(
                                            usePublisherParagraphSpacing = !latestDraft[0].usePublisherParagraphSpacing
                                        )
                                        latestDraft[0] = updated
                                        onUpdateSettings(updated)
                                        onCommitSettings(updated)
                                    }
                                )
                            }
                        }
                        TappableSlider(
                            value = settings.paragraphSpacingDp.coerceIn(0f, 32f),
                            onValueChange = {
                                val updated = latestDraft[0].copy(
                                    paragraphSpacingDp = it.roundToInt().coerceIn(0, 32).toFloat(),
                                    usePublisherParagraphSpacing = false
                                )
                                latestDraft[0] = updated
                                onUpdateSettings(updated)
                            },
                            onValueChangeFinished = { finalVal ->
                                val updated = latestDraft[0].copy(
                                    paragraphSpacingDp = finalVal.roundToInt().coerceIn(0, 32).toFloat(),
                                    usePublisherParagraphSpacing = false
                                )
                                latestDraft[0] = updated
                                onCommitSettings(updated)
                            },
                            onDragStateChange = { dragging ->
                                activeDraggingSlider = if (dragging) "paragraph_spacing" else null
                            },
                            valueRange = 0f..32f,
                            thumbColor = if (settings.usePublisherParagraphSpacing) TextSecondary else TextPrimary,
                            activeTrackColor = if (settings.usePublisherParagraphSpacing) accent.copy(alpha = 0.42f) else accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                        )
                    }

                    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("side_margins") }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Side Margins", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = "${settings.horizontalMarginDp.roundToInt()} dp",
                                color = accent,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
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
                            thumbColor = TextPrimary,
                            activeTrackColor = accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                        )
                    }

                    // Non-slider controls (fade cleanly out while sliding)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = inactiveUiAlpha },
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                        Text(
                            text = "LAYOUT & TYPOGRAPHY",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )

                        Text(
                            text = "TEXT ALIGNMENT",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        )
                        val activeAlign = ReaderTypographyPolicy.alignmentMode(settings)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReaderAlignmentMode.entries.forEach { mode ->
                                TypographyOptionChip(
                                    label = mode.label,
                                    selected = activeAlign == mode,
                                    onClick = {
                                        val updated = settings.copy(
                                            textAlignMode = mode.key,
                                            textJustified = mode == ReaderAlignmentMode.JUSTIFY
                                        )
                                        onUpdateSettings(updated)
                                        onCommitSettings(updated)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Text(
                            text = "FIRST-LINE INDENT",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        )
                        val activeIndent = ReaderTypographyPolicy.indentMode(settings)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReaderIndentMode.entries.forEach { mode ->
                                TypographyOptionChip(
                                    label = mode.label,
                                    selected = activeIndent == mode,
                                    onClick = {
                                        val updated = settings.copy(
                                            paragraphIndentMode = mode.key,
                                            paragraphIndent = mode != ReaderIndentMode.NEVER
                                        )
                                        onUpdateSettings(updated)
                                        onCommitSettings(updated)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Text(
                            text = "WORD HYPHENATION",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        )
                        val activeHyphen = ReaderTypographyPolicy.hyphenationMode(settings)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReaderHyphenationMode.entries.forEach { mode ->
                                TypographyOptionChip(
                                    label = mode.label,
                                    selected = activeHyphen == mode,
                                    onClick = {
                                        val updated = settings.copy(
                                            hyphenationMode = mode.key,
                                            hyphenateWords = mode == ReaderHyphenationMode.ON
                                        )
                                        onUpdateSettings(updated)
                                        onCommitSettings(updated)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Text(
                            text = "FONT FAMILY",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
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
                            Text(
                                text = "Embedded fonts: ${embeddedFontNames.distinct().take(4).joinToString(", ")}",
                                color = TextSecondary.copy(alpha = 0.72f),
                                fontSize = 11.5.sp
                            )
                        }

                        val customFontContext = androidx.compose.ui.platform.LocalContext.current
                        val customFontVersion by com.omnitrack.app.data.reader.CustomFontFolderLoader.changeVersion.collectAsState()
                        val cachedCustomFamilies = remember(settings.customFontFolderUri, settings.hiddenCustomFontFamilies, customFontVersion) {
                            com.omnitrack.app.data.reader.CustomFontFolderLoader
                                .getCachedFonts(settings.customFontFolderUri, settings.hiddenCustomFontFamilies)
                                .map { it.familyName }
                                .distinct()
                        }
                        val loadedCustomFamilies by androidx.compose.runtime.produceState(
                            initialValue = cachedCustomFamilies,
                            key1 = settings.customFontFolderUri,
                            key2 = settings.hiddenCustomFontFamilies,
                            key3 = customFontVersion
                        ) {
                            value = com.omnitrack.app.data.reader.CustomFontFolderLoader
                                .loadCustomFontsFromFolder(
                                    customFontContext,
                                    settings.customFontFolderUri,
                                    settings.hiddenCustomFontFamilies
                                )
                                .map { it.familyName }
                                .distinct()
                        }
                        if (loadedCustomFamilies.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val activeFontKey = settings.overrideFontName ?: "EPUB_DEFAULT"
                                loadedCustomFamilies.forEach { familyName ->
                                    TypographyOptionChip(
                                        label = familyName,
                                        selected = activeFontKey.equals(familyName, ignoreCase = true),
                                        onClick = {
                                            val updated = settings.copy(overrideFontName = familyName)
                                            onUpdateSettings(updated)
                                            onCommitSettings(updated)
                                        }
                                    )
                                }
                            }
                        }

                        val hasAnyCustomFonts = loadedCustomFamilies.isNotEmpty() || !settings.customFontFolderUri.isNullOrBlank()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCustomFontsManager = true }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = when {
                                        loadedCustomFamilies.isNotEmpty() -> "Custom Fonts (${loadedCustomFamilies.size})"
                                        !settings.customFontFolderUri.isNullOrBlank() -> "Custom Font Folder Connected"
                                        else -> "Custom Font Folder (.ttf / .otf)"
                                    },
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = if (hasAnyCustomFonts) {
                                        "Import .ttf / .otf files, link a folder, or remove fonts"
                                    } else {
                                        "Tap to select or change your fonts folder"
                                    },
                                    color = TextSecondary.copy(alpha = 0.6f),
                                    fontSize = 11.5.sp
                                )
                            }
                            Text(
                                text = if (hasAnyCustomFonts) "Manage" else "Pick",
                                color = accent,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                        Text(
                            text = "READING BEHAVIOR",
                            color = TextSecondary.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )

                        TypographyToggleRow(
                            label = "Cinematic Cover Backdrop",
                            checked = settings.useCinematicReaderBackground,
                            onCheckedChange = {
                                val updated = settings.copy(
                                    useCinematicReaderBackground = it,
                                    textColorHex = if (it) "#FFFFFF" else settings.textColorHex
                                )
                                onUpdateSettings(updated)
                                onCommitSettings(updated)
                            }
                        )
                        TypographyToggleRow(
                            label = "Continuous Chapter Scroll",
                            badgeText = "Native only",
                            checked = if (readiumEnabled) false else settings.continuousChapterScroll,
                            enabled = !readiumEnabled,
                            onCheckedChange = {
                                val updated = settings.copy(continuousChapterScroll = it)
                                onUpdateSettings(updated)
                                onCommitSettings(updated)
                            }
                        )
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
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        }

        val sheetMod = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.86f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )

        Box(modifier = sheetMod) {
            if (sheetBgAlpha > 0.01f) {
                Box(modifier = Modifier.matchParentSize().graphicsLayer { alpha = sheetBgAlpha }) {
                    if (settings.useCinematicReaderBackground) {
                        ReaderCinematicBackdrop(
                            coverModel = coverModel,
                            topAlpha = 0.34f,
                            fillMaxSize = true,
                            modifier = Modifier.fillMaxSize()
                        ) { }
                    } else {
                        Box(modifier = Modifier.fillMaxSize().background(AmoledBlack))
                    }
                }
            }
            innerContent()
        }

        if (showCustomFontsManager) {
            CustomFontsManagerSheet(
                settings = settings,
                onCommitSettings = { next ->
                    onUpdateSettings(next)
                    onCommitSettings(next)
                },
                onDismiss = { showCustomFontsManager = false }
            )
        }
    }
}

@Composable
private fun CompactPublisherToggleChip(
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) AccentGold else Color.White.copy(alpha = 0.09f))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Publisher",
            color = if (selected) OnAccentColor else TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TypographyOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) AccentGold else Color.White.copy(alpha = 0.07f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) OnAccentColor else TextPrimary,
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
    onCheckedChange: (Boolean) -> Unit,
    badgeText: String? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = label,
                color = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.55f),
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (!badgeText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(AccentGold.copy(alpha = if (enabled) 0.14f else 0.10f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = AccentGold.copy(alpha = if (enabled) 0.92f else 0.65f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked && enabled,
            onCheckedChange = { if (enabled) onCheckedChange(it) },
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                disabledUncheckedThumbColor = TextSecondary.copy(alpha = 0.45f),
                disabledUncheckedTrackColor = Color.White.copy(alpha = 0.08f)
            )
        )
    }
}
