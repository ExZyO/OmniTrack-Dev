package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CustomFontFolderLoader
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
import kotlin.math.roundToInt

internal fun resetTypographySliders(current: ReaderThemeSettings): ReaderThemeSettings {
    val def = ReaderThemeSettings()
    return current.copy(
        fontSizeSp = def.fontSizeSp,
        lineHeightMultiplier = def.lineHeightMultiplier,
        usePublisherLineHeight = def.usePublisherLineHeight,
        paragraphSpacingDp = def.paragraphSpacingDp,
        usePublisherParagraphSpacing = def.usePublisherParagraphSpacing,
        horizontalMarginDp = def.horizontalMarginDp
    )
}

internal fun stepFontSizeSp(currentSp: Float, deltaSp: Float): Float {
    val next = (currentSp + deltaSp).coerceIn(12f, 42.9f)
    return (next * 10f).roundToInt() / 10f
}

internal fun composeFontSizeSp(wholeSp: Int, tenthSp: Int): Float =
    wholeSp.coerceIn(12, 42) + tenthSp.coerceIn(0, 9) / 10f

@Composable
internal fun TypographySheetHeader(
    inactiveUiAlpha: Float,
    accent: Color,
    onResetSliders: () -> Unit,
    onDismiss: () -> Unit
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
                .clickable(onClick = onResetSliders)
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
}

@Composable
internal fun TypographySlidersSection(
    settings: ReaderThemeSettings,
    wholeSp: Int,
    fineTenth: Int,
    accent: Color,
    latestDraft: Array<ReaderThemeSettings>,
    rowAlpha: (String) -> Float,
    onDragStateChange: (String?) -> Unit,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onCommitSettings: (ReaderThemeSettings) -> Unit
) {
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
                val updated = settings.copy(fontSizeSp = stepFontSizeSp(settings.fontSizeSp, -1f))
                onUpdateSettings(updated)
                onCommitSettings(updated)
            }
            TappableSlider(
                value = wholeSp.toFloat(),
                onValueChange = { newWhole ->
                    val updated = latestDraft[0].copy(fontSizeSp = composeFontSizeSp(newWhole.roundToInt(), fineTenth))
                    latestDraft[0] = updated
                    onUpdateSettings(updated)
                },
                onValueChangeFinished = { finalWhole ->
                    val updated = latestDraft[0].copy(fontSizeSp = composeFontSizeSp(finalWhole.roundToInt(), fineTenth))
                    latestDraft[0] = updated
                    onCommitSettings(updated)
                },
                onDragStateChange = { dragging -> onDragStateChange(if (dragging) "font_coarse" else null) },
                valueRange = 12f..42f,
                steps = 29,
                thumbColor = TextPrimary,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f),
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
            )
            StepButton("+1") {
                val updated = settings.copy(fontSizeSp = stepFontSizeSp(settings.fontSizeSp, 1f))
                onUpdateSettings(updated)
                onCommitSettings(updated)
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("font_fine") }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Fine Font Size", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(text = "+0.$fineTenth sp", color = accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("-0.1") {
                val updated = settings.copy(fontSizeSp = stepFontSizeSp(settings.fontSizeSp, -0.1f))
                onUpdateSettings(updated)
                onCommitSettings(updated)
            }
            TappableSlider(
                value = fineTenth.toFloat(),
                onValueChange = { newTenth ->
                    val updated = latestDraft[0].copy(fontSizeSp = composeFontSizeSp(wholeSp, newTenth.roundToInt()))
                    latestDraft[0] = updated
                    onUpdateSettings(updated)
                },
                onValueChangeFinished = { finalTenth ->
                    val updated = latestDraft[0].copy(fontSizeSp = composeFontSizeSp(wholeSp, finalTenth.roundToInt()))
                    latestDraft[0] = updated
                    onCommitSettings(updated)
                },
                onDragStateChange = { dragging -> onDragStateChange(if (dragging) "font_fine" else null) },
                valueRange = 0f..9f,
                steps = 8,
                thumbColor = TextPrimary,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f),
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
            )
            StepButton("+0.1") {
                val updated = settings.copy(fontSizeSp = stepFontSizeSp(settings.fontSizeSp, 0.1f))
                onUpdateSettings(updated)
                onCommitSettings(updated)
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("line_spacing") }) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Line Spacing", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        val updated = latestDraft[0].copy(usePublisherLineHeight = !latestDraft[0].usePublisherLineHeight)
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
                val updated = latestDraft[0].copy(lineHeightMultiplier = it, usePublisherLineHeight = false)
                latestDraft[0] = updated
                onUpdateSettings(updated)
            },
            onValueChangeFinished = { finalVal ->
                val updated = latestDraft[0].copy(lineHeightMultiplier = finalVal, usePublisherLineHeight = false)
                latestDraft[0] = updated
                onCommitSettings(updated)
            },
            onDragStateChange = { dragging -> onDragStateChange(if (dragging) "line_spacing" else null) },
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        val updated = latestDraft[0].copy(usePublisherParagraphSpacing = !latestDraft[0].usePublisherParagraphSpacing)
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
            onDragStateChange = { dragging -> onDragStateChange(if (dragging) "paragraph_spacing" else null) },
            valueRange = 0f..32f,
            thumbColor = if (settings.usePublisherParagraphSpacing) TextSecondary else TextPrimary,
            activeTrackColor = if (settings.usePublisherParagraphSpacing) accent.copy(alpha = 0.42f) else accent,
            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
        )
    }

    Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = rowAlpha("side_margins") }) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Side Margins", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(text = "${settings.horizontalMarginDp.roundToInt()} dp", color = accent, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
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
            onDragStateChange = { dragging -> onDragStateChange(if (dragging) "side_margins" else null) },
            valueRange = 6f..48f,
            thumbColor = TextPrimary,
            activeTrackColor = accent,
            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
        )
    }
}

@Composable
internal fun TypographyLayoutAndFontSection(
    settings: ReaderThemeSettings,
    embeddedFontNames: List<String>,
    accent: Color,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onCommitSettings: (ReaderThemeSettings) -> Unit,
    onOpenCustomFontsManager: () -> Unit
) {
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

    Text("LAYOUT & TYPOGRAPHY", color = TextSecondary.copy(alpha = 0.55f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)

    Text("TEXT ALIGNMENT", color = TextSecondary.copy(alpha = 0.55f), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
    val activeAlign = ReaderTypographyPolicy.alignmentMode(settings)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

    Text("FIRST-LINE INDENT", color = TextSecondary.copy(alpha = 0.55f), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
    val activeIndent = ReaderTypographyPolicy.indentMode(settings)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

    Text("WORD HYPHENATION", color = TextSecondary.copy(alpha = 0.55f), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
    val activeHyphen = ReaderTypographyPolicy.hyphenationMode(settings)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

    Text("FONT FAMILY", color = TextSecondary.copy(alpha = 0.55f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, modifier = Modifier.padding(top = 4.dp))
    val baseFonts = listOf("EPUB_DEFAULT" to "Book", "SERIF" to "Serif", "SANS" to "Sans", "MONOSPACE" to "Mono")
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

    val customFontContext = LocalContext.current
    val customFontVersion by CustomFontFolderLoader.changeVersion.collectAsState()
    val cachedCustomFamilies = remember(settings.customFontFolderUri, settings.hiddenCustomFontFamilies, customFontVersion) {
        CustomFontFolderLoader
            .getCachedFonts(settings.customFontFolderUri, settings.hiddenCustomFontFamilies)
            .map { it.familyName }
            .distinct()
    }
    val loadedCustomFamilies by produceState(
        initialValue = cachedCustomFamilies,
        key1 = settings.customFontFolderUri,
        key2 = settings.hiddenCustomFontFamilies,
        key3 = customFontVersion
    ) {
        value = CustomFontFolderLoader
            .loadCustomFontsFromFolder(customFontContext, settings.customFontFolderUri, settings.hiddenCustomFontFamilies)
            .map { it.familyName }
            .distinct()
    }
    if (loadedCustomFamilies.isNotEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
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
            .clickable(onClick = onOpenCustomFontsManager)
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
}

@Composable
internal fun TypographyBehaviorSection(
    settings: ReaderThemeSettings,
    readiumEnabled: Boolean,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onCommitSettings: (ReaderThemeSettings) -> Unit
) {
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

    Text("READING BEHAVIOR", color = TextSecondary.copy(alpha = 0.55f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)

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

@Composable
private fun CompactPublisherToggleChip(selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) AccentGold else Color.White.copy(alpha = 0.09f))
            .clickable(onClick = onClick)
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
            .clickable(onClick = onClick)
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
            .clickable(onClick = onClick),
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
