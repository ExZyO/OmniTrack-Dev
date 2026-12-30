package com.omnitrack.app.ui.screens.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.omnitrack.app.ui.components.TappableSlider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.tts.TtsDivideMode
import com.omnitrack.app.ui.screens.reader.AutoScrollMode
import com.omnitrack.app.ui.screens.reader.READER_AUTO_SCROLL_SPEED_MAX
import com.omnitrack.app.ui.screens.reader.READER_AUTO_SCROLL_SPEED_MIN
import com.omnitrack.app.ui.screens.reader.READER_RSVP_WPM_MAX
import com.omnitrack.app.ui.screens.reader.READER_RSVP_WPM_MIN
import com.omnitrack.app.ui.screens.reader.ReaderTtsCharFiltersDialog
import com.omnitrack.app.ui.screens.reader.openAndroidTtsSettings
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun ReaderSettingsScreen(
    onBack: () -> Unit,
    onOpenBackupImport: () -> Unit = {},
    onOpenGlobalNameReplacement: () -> Unit = {},
    onToggleReadiumEngine: ((Boolean) -> Unit)? = null,
    readiumEnabledOverride: Boolean? = null
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager
    val repository = app.repository
    val scope = rememberCoroutineScope()
    val savedSettings by prefManager.readerThemeSettings.collectAsState(initial = PreferenceManager.cachedReaderThemeSettings)
    val ttsFilterRules by repository.observeReaderReplaceRulesForScope(ReaderTextReplacer.GLOBAL_SCOPE, isTtsFilter = true)
        .collectAsState(initial = emptyList())
    var showTtsCharFilters by remember { mutableStateOf(false) }
    var showCustomFontsManager by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(savedSettings) }
    LaunchedEffect(savedSettings) { live = savedSettings }

    fun commit(next: ReaderThemeSettings) {
        live = next
        scope.launch { prefManager.setReaderThemeSettings(next) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .displayCutoutPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = "Built-in Reader Settings (Beta)",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Reset Sliders",
                color = AccentGold,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(AccentGold.copy(alpha = 0.12f))
                    .clickable {
                        val def = ReaderThemeSettings()
                        commit(
                            live.copy(
                                fontSizeSp = def.fontSizeSp,
                                lineHeightMultiplier = def.lineHeightMultiplier,
                                usePublisherLineHeight = def.usePublisherLineHeight,
                                paragraphSpacingDp = def.paragraphSpacingDp,
                                usePublisherParagraphSpacing = def.usePublisherParagraphSpacing,
                                horizontalMarginDp = def.horizontalMarginDp
                            )
                        )
                        Toast.makeText(context, "Typography sliders reset to defaults", Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp)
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
                            .clickable { commit(live.copy(overrideFontName = key.takeUnless { it == "EPUB_DEFAULT" })) }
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
            val customFontVersion by com.omnitrack.app.data.reader.CustomFontFolderLoader.changeVersion.collectAsState()
            val cachedCustomFontFamilies = remember(live.customFontFolderUri, live.hiddenCustomFontFamilies, customFontVersion) {
                com.omnitrack.app.data.reader.CustomFontFolderLoader
                    .getCachedFonts(live.customFontFolderUri, live.hiddenCustomFontFamilies)
                    .map { it.familyName }
                    .distinct()
            }
            val loadedCustomFontFamilies by androidx.compose.runtime.produceState(
                initialValue = cachedCustomFontFamilies,
                key1 = live.customFontFolderUri,
                key2 = live.hiddenCustomFontFamilies,
                key3 = customFontVersion
            ) {
                value = com.omnitrack.app.data.reader.CustomFontFolderLoader
                    .loadCustomFontsFromFolder(context, live.customFontFolderUri, live.hiddenCustomFontFamilies)
                    .map { it.familyName }
                    .distinct()
            }
            if (loadedCustomFontFamilies.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    loadedCustomFontFamilies.forEach { fam ->
                        val selected = (live.overrideFontName ?: "").equals(fam, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = if (selected) 1f else 0.16f), RoundedCornerShape(8.dp))
                                .clickable { commit(live.copy(overrideFontName = fam)) }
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
                    .clickable { showCustomFontsManager = true }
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
                onChange = { live = live.copy(fontSizeSp = it.roundToInt().coerceIn(12, 42) + fineTenth / 10f) },
                onCommit = { finalVal -> commit(live.copy(fontSizeSp = finalVal.roundToInt().coerceIn(12, 42) + fineTenth / 10f)) }
            )
            ReaderSettingsSliderRow(
                label = "Font Size Fine-Tune (0.1)",
                valueText = "+0.$fineTenth sp (${String.format(Locale.US, "%.1f", live.fontSizeSp)} sp)",
                value = fineTenth.toFloat(),
                range = 0f..9f,
                steps = 8,
                onChange = { live = live.copy(fontSizeSp = (wholeSp + it.roundToInt().coerceIn(0, 9) / 10f)) },
                onCommit = { finalVal -> commit(live.copy(fontSizeSp = (wholeSp + finalVal.roundToInt().coerceIn(0, 9) / 10f))) }
            )
            ReaderSettingsPublisherSliderRow(
                label = "Line Spacing",
                valueText = if (live.usePublisherLineHeight) "Book" else String.format(Locale.US, "%.2fx", live.lineHeightMultiplier),
                value = live.lineHeightMultiplier,
                range = 1.10f..2.20f,
                usePublisher = live.usePublisherLineHeight,
                onTogglePublisher = { commit(live.copy(usePublisherLineHeight = !live.usePublisherLineHeight)) },
                onChange = { live = live.copy(lineHeightMultiplier = (it * 20f).roundToInt() / 20f, usePublisherLineHeight = false) },
                onCommit = { finalVal -> commit(live.copy(lineHeightMultiplier = (finalVal * 20f).roundToInt() / 20f, usePublisherLineHeight = false)) }
            )
            ReaderSettingsPublisherSliderRow(
                label = "Paragraph Spacing",
                valueText = if (live.usePublisherParagraphSpacing) "Book" else "${live.paragraphSpacingDp.roundToInt()} dp",
                value = live.paragraphSpacingDp,
                range = 0f..32f,
                usePublisher = live.usePublisherParagraphSpacing,
                onTogglePublisher = { commit(live.copy(usePublisherParagraphSpacing = !live.usePublisherParagraphSpacing)) },
                onChange = { live = live.copy(paragraphSpacingDp = it.roundToInt().toFloat(), usePublisherParagraphSpacing = false) },
                onCommit = { finalVal -> commit(live.copy(paragraphSpacingDp = finalVal.roundToInt().toFloat(), usePublisherParagraphSpacing = false)) }
            )
            ReaderSettingsSliderRow(
                label = "Side Margins",
                valueText = "${live.horizontalMarginDp.roundToInt()} dp",
                value = live.horizontalMarginDp,
                range = 6f..48f,
                onChange = { live = live.copy(horizontalMarginDp = it.roundToInt().toFloat()) },
                onCommit = { finalVal -> commit(live.copy(horizontalMarginDp = finalVal.roundToInt().toFloat())) }
            )

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            ReaderSettingsSectionHeader("THEME & LAYOUT")

            ReaderSettingsToggleRow(
                title = "Cinematic Cover Backdrop While Reading",
                checked = live.useCinematicReaderBackground,
                onToggle = { commit(live.copy(useCinematicReaderBackground = it)) }
            )
            ReaderSettingsTriChoiceRow(
                title = "Text Alignment",
                options = com.omnitrack.app.data.reader.ReaderAlignmentMode.entries.map { it.key to it.label },
                selectedKey = com.omnitrack.app.data.reader.ReaderTypographyPolicy.alignmentMode(live).key,
                onSelect = { key ->
                    val mode = com.omnitrack.app.data.reader.ReaderAlignmentMode.fromKey(key)
                    commit(live.copy(textAlignMode = mode.key, textJustified = mode == com.omnitrack.app.data.reader.ReaderAlignmentMode.JUSTIFY))
                }
            )
            ReaderSettingsTriChoiceRow(
                title = "First-Line Paragraph Indent",
                options = com.omnitrack.app.data.reader.ReaderIndentMode.entries.map { it.key to it.label },
                selectedKey = com.omnitrack.app.data.reader.ReaderTypographyPolicy.indentMode(live).key,
                onSelect = { key ->
                    val mode = com.omnitrack.app.data.reader.ReaderIndentMode.fromKey(key)
                    commit(live.copy(paragraphIndentMode = mode.key, paragraphIndent = mode != com.omnitrack.app.data.reader.ReaderIndentMode.NEVER))
                }
            )
            ReaderSettingsTriChoiceRow(
                title = "Word Hyphenation",
                options = com.omnitrack.app.data.reader.ReaderHyphenationMode.entries.map { it.key to it.label },
                selectedKey = com.omnitrack.app.data.reader.ReaderTypographyPolicy.hyphenationMode(live).key,
                onSelect = { key ->
                    val mode = com.omnitrack.app.data.reader.ReaderHyphenationMode.fromKey(key)
                    commit(live.copy(hyphenationMode = mode.key, hyphenateWords = mode == com.omnitrack.app.data.reader.ReaderHyphenationMode.ON))
                }
            )
            ReaderSettingsToggleRow(
                title = "Italic Body Text",
                checked = live.italicBody,
                onToggle = { commit(live.copy(italicBody = it)) }
            )
            ReaderSettingsToggleRow(
                title = "HTML Scenario & Status Boxes",
                subtitle = "Render bordered novel/system boxes cleanly",
                checked = live.enableHtmlBoxStyling,
                onToggle = { commit(live.copy(enableHtmlBoxStyling = it)) }
            )

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            ReaderSettingsSectionHeader("GESTURES & BEHAVIOR")

            ReaderSettingsToggleRow(
                title = "Swipe Left / Right to Switch Chapters",
                checked = live.chapterSwipeToSwitch,
                onToggle = { commit(live.copy(chapterSwipeToSwitch = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Pull Past Chapter End to Switch",
                subtitle = "Off lets you flow past chapter ends without pulling",
                checked = live.chapterPullToSwitch,
                onToggle = { commit(live.copy(chapterPullToSwitch = it)) }
            )
            val isReadiumActive = readiumEnabledOverride ?: live.useReadiumBetaEngine
            ReaderSettingsToggleRow(
                title = "Continuous Chapter Scroll",
                badgeText = "Native only",
                subtitle = if (isReadiumActive) "Disabled while Readium engine is active" else "Scroll smoothly across chapters without stopping at breaks",
                checked = if (isReadiumActive) false else live.continuousChapterScroll,
                enabled = !isReadiumActive,
                onToggle = { commit(live.copy(continuousChapterScroll = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Keep Screen Awake",
                checked = live.keepScreenAwake,
                onToggle = { commit(live.copy(keepScreenAwake = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Dict. button Googles \"define + word\"",
                subtitle = "Opens a Google definition search instead of Wiktionary",
                checked = live.dictUseGoogleDefine,
                onToggle = { commit(live.copy(dictUseGoogleDefine = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Use Built-in Reader by Default",
                checked = live.useBuiltInReaderByDefault,
                onToggle = { commit(live.copy(useBuiltInReaderByDefault = it)) }
            )
            var pendingGlobalEngineChange by remember { mutableStateOf<Boolean?>(null) }
            ReaderSettingsToggleRow(
                title = "Reader Engine: Readium (Beta)",
                subtitle = "Uses publisher EPUB formatting instead of the default Native reader",
                checked = readiumEnabledOverride ?: live.useReadiumBetaEngine,
                onToggle = { enabled ->
                    if (onToggleReadiumEngine != null) {
                        live = live.copy(useReadiumBetaEngine = enabled)
                        onToggleReadiumEngine(enabled)
                    } else {
                        pendingGlobalEngineChange = enabled
                    }
                }
            )
            pendingGlobalEngineChange?.let { targetReadium ->
                val engineLabel = if (targetReadium) "Readium (Beta)" else "Native Reader"
                AlertDialog(
                    onDismissRequest = { pendingGlobalEngineChange = null },
                    containerColor = AmoledBlack,
                    titleContentColor = TextPrimary,
                    textContentColor = TextSecondary,
                    title = { Text("Switch default engine to $engineLabel?", fontWeight = FontWeight.Bold) },
                    text = {
                        Text("Keep books you pinned to a specific engine, or switch all books to $engineLabel?")
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                pendingGlobalEngineChange = null
                                commit(live.copy(useReadiumBetaEngine = targetReadium))
                                scope.launch {
                                    runCatching { repository.clearAllReaderEngineOverrides() }
                                }
                            }
                        ) {
                            Text("All Books", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                pendingGlobalEngineChange = null
                                commit(live.copy(useReadiumBetaEngine = targetReadium))
                            }
                        ) {
                            Text("Keep Pins", color = AccentGold, fontWeight = FontWeight.SemiBold)
                        }
                    }
                )
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            ReaderSettingsSectionHeader("AUTO-SCROLL")

            var showAutoScrollModeMenu by remember { mutableStateOf(false) }
            val activeAutoScrollMode = AutoScrollMode.fromKey(live.autoScrollMode)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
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
                        Text(
                            text = activeAutoScrollMode.label,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Filled.ArrowDropDown,
                            contentDescription = "Choose mode",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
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
                                    commit(live.copy(autoScrollMode = mode.key))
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
                onChange = { live = live.copy(autoScrollSpeed = it.roundToInt().coerceIn(READER_AUTO_SCROLL_SPEED_MIN, READER_AUTO_SCROLL_SPEED_MAX)) },
                onCommit = { commit(live) }
            )
            ReaderSettingsSliderRow(
                label = "Speed Read (RSVP) Pace",
                valueText = "${live.rsvpWpm} WPM",
                value = live.rsvpWpm.toFloat(),
                range = READER_RSVP_WPM_MIN.toFloat()..READER_RSVP_WPM_MAX.toFloat(),
                onChange = { live = live.copy(rsvpWpm = ((it.roundToInt() / 10) * 10).coerceIn(READER_RSVP_WPM_MIN, READER_RSVP_WPM_MAX)) },
                onCommit = { commit(live) }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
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
                                .clickable { commit(live.copy(rsvpWordsPerChunk = count)) }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$count",
                                color = if (sel) Color.Black else Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            ReaderSettingsTtsAndToolsSection(
                context = context,
                live = live,
                onLiveChange = { live = it },
                onCommit = ::commit,
                ttsFilterRuleCount = ttsFilterRules.size,
                onOpenTtsCharFilters = { showTtsCharFilters = true },
                onOpenGlobalNameReplacement = onOpenGlobalNameReplacement,
                onOpenBackupImport = onOpenBackupImport
            )
        }
    }

    if (showCustomFontsManager) {
        com.omnitrack.app.ui.screens.reader.CustomFontsManagerSheet(
            settings = live,
            onCommitSettings = { next -> commit(next) },
            onDismiss = { showCustomFontsManager = false }
        )
    }

    if (showTtsCharFilters) {
        ReaderTtsCharFiltersDialog(
            repository = repository,
            onDismiss = { showTtsCharFilters = false }
        )
    }
    }
}

@Composable
internal fun ReaderSettingsSectionHeader(title: String) {
    Text(
        text = title,
        color = TextMuted,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.9.sp,
        modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
    )
}

@Composable
internal fun ReaderSettingsPublisherSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    usePublisher: Boolean,
    onTogglePublisher: () -> Unit,
    onChange: (Float) -> Unit,
    onCommit: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(valueText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (usePublisher) Color.White else Color.White.copy(alpha = 0.10f))
                        .clickable { onTogglePublisher() }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Publisher",
                        color = if (usePublisher) Color.Black else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
        TappableSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onCommit,
            valueRange = range,
            thumbColor = if (usePublisher) TextSecondary else Color.White,
            activeTrackColor = if (usePublisher) Color.White.copy(alpha = 0.40f) else Color.White,
            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
        )
    }
}

@Composable
internal fun ReaderSettingsTriChoiceRow(
    title: String,
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (key, label) ->
                val selected = selectedKey.equals(key, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
                        .clickable { onSelect(key) }
                        .padding(horizontal = 6.dp, vertical = 9.dp),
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
    }
}

@Composable
internal fun ReaderSettingsSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
    onCommit: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Text(valueText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        TappableSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onCommit,
            valueRange = range,
            steps = steps,
            thumbColor = Color.White,
            activeTrackColor = Color.White,
            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
        )
    }
}

@Composable
internal fun ReaderSettingsToggleRow(
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onToggle(!checked) }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    title,
                    color = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.55f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!badgeText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = if (enabled) 0.12f else 0.08f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = if (enabled) Color.White.copy(alpha = 0.88f) else TextSecondary.copy(alpha = 0.65f),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    color = if (enabled) TextSecondary else TextSecondary.copy(alpha = 0.50f),
                    fontSize = 11.5.sp
                )
            }
        }
        Switch(
            checked = checked && enabled,
            onCheckedChange = { if (enabled) onToggle(it) },
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = Color.White,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.22f),
                disabledUncheckedThumbColor = TextSecondary.copy(alpha = 0.45f),
                disabledUncheckedTrackColor = Color.White.copy(alpha = 0.10f)
            )
        )
    }
}
