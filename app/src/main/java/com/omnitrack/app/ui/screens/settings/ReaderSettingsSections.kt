package com.omnitrack.app.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.omnitrack.app.ui.screens.reader.AutoScrollMode
import com.omnitrack.app.ui.screens.reader.READER_AUTO_SCROLL_SPEED_MAX
import com.omnitrack.app.ui.screens.reader.READER_AUTO_SCROLL_SPEED_MIN
import com.omnitrack.app.ui.screens.reader.READER_RSVP_WPM_MAX
import com.omnitrack.app.ui.screens.reader.READER_RSVP_WPM_MIN
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun ReaderSettingsTypographySection(
    context: Context,
    live: ReaderThemeSettings,
    onLiveChange: (ReaderThemeSettings) -> Unit,
    onCommit: (ReaderThemeSettings) -> Unit,
    onOpenCustomFontsManager: () -> Unit
) {
    ReaderSettingsSectionHeader("TYPOGRAPHY & FONTS")
    val fontOptions = listOf("EPUB_DEFAULT" to "Book", "SERIF" to "Serif", "SANS" to "Sans", "MONOSPACE" to "Mono")
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        fontOptions.forEach { (key, label) ->
            val selected = (live.overrideFontName ?: "EPUB_DEFAULT") == key
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = if (selected) 1f else 0.16f), RoundedCornerShape(8.dp))
                    .clickable { onCommit(live.copy(overrideFontName = key.takeUnless { it == "EPUB_DEFAULT" })) }
                    .padding(horizontal = 4.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (selected) Color.Black else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    val customFontVersion by CustomFontFolderLoader.changeVersion.collectAsState()
    val cachedCustomFontFamilies = remember(live.customFontFolderUri, live.hiddenCustomFontFamilies, customFontVersion) {
        CustomFontFolderLoader
            .getCachedFonts(live.customFontFolderUri, live.hiddenCustomFontFamilies)
            .map { it.familyName }
            .distinct()
    }
    val loadedCustomFontFamilies by produceState(
        initialValue = cachedCustomFontFamilies,
        key1 = live.customFontFolderUri,
        key2 = live.hiddenCustomFontFamilies,
        key3 = customFontVersion
    ) {
        value = CustomFontFolderLoader
            .loadCustomFontsFromFolder(context, live.customFontFolderUri, live.hiddenCustomFontFamilies)
            .map { it.familyName }
            .distinct()
    }
    if (loadedCustomFontFamilies.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            loadedCustomFontFamilies.forEach { fam ->
                val selected = (live.overrideFontName ?: "").equals(fam, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = if (selected) 1f else 0.16f), RoundedCornerShape(8.dp))
                        .clickable { onCommit(live.copy(overrideFontName = fam)) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = fam,
                        color = if (selected) Color.Black else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenCustomFontsManager)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text("Custom Fonts (.ttf / .otf)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = when {
                    loadedCustomFontFamilies.isNotEmpty() -> "${loadedCustomFontFamilies.size} custom font(s) installed \u00B7 Add or remove"
                    !live.customFontFolderUri.isNullOrBlank() -> "Fonts folder linked (no .ttf/.otf found yet)"
                    else -> "Import font files or link a folder"
                },
                color = TextSecondary,
                fontSize = 11.5.sp
            )
        }
        Text("Manage", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }

    val wholeSp = live.fontSizeSp.toInt().coerceIn(12, 42)
    val fineTenth = (((live.fontSizeSp - wholeSp) * 10f).roundToInt()).coerceIn(0, 9)
    ReaderSettingsSliderRow(
        label = "Font Size (1.0 steps)",
        valueText = "$wholeSp sp",
        value = wholeSp.toFloat(),
        range = 12f..42f,
        steps = 29,
        onChange = { onLiveChange(live.copy(fontSizeSp = it.roundToInt().coerceIn(12, 42) + fineTenth / 10f)) },
        onCommit = { finalVal -> onCommit(live.copy(fontSizeSp = finalVal.roundToInt().coerceIn(12, 42) + fineTenth / 10f)) }
    )
    ReaderSettingsSliderRow(
        label = "Font Size Fine-Tune (0.1)",
        valueText = "+0.$fineTenth sp (${String.format(Locale.US, "%.1f", live.fontSizeSp)} sp)",
        value = fineTenth.toFloat(),
        range = 0f..9f,
        steps = 8,
        onChange = { onLiveChange(live.copy(fontSizeSp = (wholeSp + it.roundToInt().coerceIn(0, 9) / 10f))) },
        onCommit = { finalVal -> onCommit(live.copy(fontSizeSp = (wholeSp + finalVal.roundToInt().coerceIn(0, 9) / 10f))) }
    )
    ReaderSettingsPublisherSliderRow(
        label = "Line Spacing",
        valueText = if (live.usePublisherLineHeight) "Book" else String.format(Locale.US, "%.2fx", live.lineHeightMultiplier),
        value = live.lineHeightMultiplier,
        range = 1.10f..2.20f,
        usePublisher = live.usePublisherLineHeight,
        onTogglePublisher = { onCommit(live.copy(usePublisherLineHeight = !live.usePublisherLineHeight)) },
        onChange = { onLiveChange(live.copy(lineHeightMultiplier = (it * 20f).roundToInt() / 20f, usePublisherLineHeight = false)) },
        onCommit = { finalVal -> onCommit(live.copy(lineHeightMultiplier = (finalVal * 20f).roundToInt() / 20f, usePublisherLineHeight = false)) }
    )
    ReaderSettingsPublisherSliderRow(
        label = "Paragraph Spacing",
        valueText = if (live.usePublisherParagraphSpacing) "Book" else "${live.paragraphSpacingDp.roundToInt()} dp",
        value = live.paragraphSpacingDp,
        range = 0f..32f,
        usePublisher = live.usePublisherParagraphSpacing,
        onTogglePublisher = { onCommit(live.copy(usePublisherParagraphSpacing = !live.usePublisherParagraphSpacing)) },
        onChange = { onLiveChange(live.copy(paragraphSpacingDp = it.roundToInt().toFloat(), usePublisherParagraphSpacing = false)) },
        onCommit = { finalVal -> onCommit(live.copy(paragraphSpacingDp = finalVal.roundToInt().toFloat(), usePublisherParagraphSpacing = false)) }
    )
    ReaderSettingsSliderRow(
        label = "Side Margins",
        valueText = "${live.horizontalMarginDp.roundToInt()} dp",
        value = live.horizontalMarginDp,
        range = 6f..48f,
        onChange = { onLiveChange(live.copy(horizontalMarginDp = it.roundToInt().toFloat())) },
        onCommit = { finalVal -> onCommit(live.copy(horizontalMarginDp = finalVal.roundToInt().toFloat())) }
    )
}

@Composable
internal fun ReaderSettingsThemeLayoutSection(
    live: ReaderThemeSettings,
    onCommit: (ReaderThemeSettings) -> Unit
) {
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    ReaderSettingsSectionHeader("THEME & LAYOUT")

    ReaderSettingsToggleRow(
        title = "Cinematic Cover Backdrop While Reading",
        checked = live.useCinematicReaderBackground,
        onToggle = { onCommit(live.copy(useCinematicReaderBackground = it)) }
    )
    ReaderSettingsTriChoiceRow(
        title = "Text Alignment",
        options = ReaderAlignmentMode.entries.map { it.key to it.label },
        selectedKey = ReaderTypographyPolicy.alignmentMode(live).key,
        onSelect = { key ->
            val mode = ReaderAlignmentMode.fromKey(key)
            onCommit(live.copy(textAlignMode = mode.key, textJustified = mode == ReaderAlignmentMode.JUSTIFY))
        }
    )
    ReaderSettingsTriChoiceRow(
        title = "First-Line Paragraph Indent",
        options = ReaderIndentMode.entries.map { it.key to it.label },
        selectedKey = ReaderTypographyPolicy.indentMode(live).key,
        onSelect = { key ->
            val mode = ReaderIndentMode.fromKey(key)
            onCommit(live.copy(paragraphIndentMode = mode.key, paragraphIndent = mode != ReaderIndentMode.NEVER))
        }
    )
    ReaderSettingsTriChoiceRow(
        title = "Word Hyphenation",
        options = ReaderHyphenationMode.entries.map { it.key to it.label },
        selectedKey = ReaderTypographyPolicy.hyphenationMode(live).key,
        onSelect = { key ->
            val mode = ReaderHyphenationMode.fromKey(key)
            onCommit(live.copy(hyphenationMode = mode.key, hyphenateWords = mode == ReaderHyphenationMode.ON))
        }
    )
    ReaderSettingsToggleRow(
        title = "Italic Body Text",
        checked = live.italicBody,
        onToggle = { onCommit(live.copy(italicBody = it)) }
    )
    ReaderSettingsToggleRow(
        title = "HTML Scenario & Status Boxes",
        subtitle = "Render bordered novel/system boxes cleanly",
        checked = live.enableHtmlBoxStyling,
        onToggle = { onCommit(live.copy(enableHtmlBoxStyling = it)) }
    )
}

@Composable
internal fun ReaderSettingsAutoScrollSection(
    live: ReaderThemeSettings,
    onLiveChange: (ReaderThemeSettings) -> Unit,
    onCommit: (ReaderThemeSettings) -> Unit
) {
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    ReaderSettingsSectionHeader("AUTO-SCROLL")

    var showAutoScrollModeMenu by remember { mutableStateOf(false) }
    val activeAutoScrollMode = AutoScrollMode.fromKey(live.autoScrollMode)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Mode", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                    .clickable { showAutoScrollModeMenu = true }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(text = activeAutoScrollMode.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                Icon(imageVector = Icons.Filled.ArrowDropDown, contentDescription = "Choose mode", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(
                expanded = showAutoScrollModeMenu,
                onDismissRequest = { showAutoScrollModeMenu = false },
                containerColor = Color(0xFF1A1A1A)
            ) {
                AutoScrollMode.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = mode.label,
                                color = Color.White,
                                fontWeight = if (mode == activeAutoScrollMode) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            showAutoScrollModeMenu = false
                            onCommit(live.copy(autoScrollMode = mode.key))
                        }
                    )
                }
            }
        }
    }

    ReaderSettingsSliderRow(
        label = "Scroll Speed",
        valueText = "${live.autoScrollSpeed}",
        value = live.autoScrollSpeed.toFloat(),
        range = READER_AUTO_SCROLL_SPEED_MIN.toFloat()..READER_AUTO_SCROLL_SPEED_MAX.toFloat(),
        onChange = { onLiveChange(live.copy(autoScrollSpeed = it.roundToInt().coerceIn(READER_AUTO_SCROLL_SPEED_MIN, READER_AUTO_SCROLL_SPEED_MAX))) },
        onCommit = { onCommit(live) }
    )
    ReaderSettingsSliderRow(
        label = "Speed Read (RSVP) Pace",
        valueText = "${live.rsvpWpm} WPM",
        value = live.rsvpWpm.toFloat(),
        range = READER_RSVP_WPM_MIN.toFloat()..READER_RSVP_WPM_MAX.toFloat(),
        onChange = { onLiveChange(live.copy(rsvpWpm = ((it.roundToInt() / 10) * 10).coerceIn(READER_RSVP_WPM_MIN, READER_RSVP_WPM_MAX))) },
        onCommit = { onCommit(live) }
    )

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Words per Flash (RSVP)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 2, 3).forEach { count ->
                val sel = live.rsvpWordsPerChunk == count
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) Color.White else Color.White.copy(alpha = 0.10f))
                        .clickable { onCommit(live.copy(rsvpWordsPerChunk = count)) }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "$count", color = if (sel) Color.Black else Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}
