package com.omnitrack.app.ui.screens.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
    onOpenGlobalNameReplacement: () -> Unit = {}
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
    var live by remember { mutableStateOf(savedSettings) }
    LaunchedEffect(savedSettings) { live = savedSettings }

    fun commit(next: ReaderThemeSettings) {
        live = next
        scope.launch { prefManager.setReaderThemeSettings(next) }
    }

    val customFontFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            commit(live.copy(customFontFolderUri = uri.toString()))
            Toast.makeText(context, "Custom font folder saved", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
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
                text = "Built-in Reader Settings",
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
                                paragraphSpacingDp = def.paragraphSpacingDp,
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
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { customFontFolderLauncher.launch(null) }
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Custom Fonts Folder", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (live.customFontFolderUri.isNullOrBlank()) "Pick a folder with .ttf or .otf font files" else "Custom font folder linked",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Text("Select", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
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
            ReaderSettingsSliderRow(
                label = "Line Spacing",
                valueText = String.format(Locale.US, "%.2fx", live.lineHeightMultiplier),
                value = live.lineHeightMultiplier,
                range = 1.10f..2.20f,
                onChange = { live = live.copy(lineHeightMultiplier = (it * 20f).roundToInt() / 20f) },
                onCommit = { finalVal -> commit(live.copy(lineHeightMultiplier = (finalVal * 20f).roundToInt() / 20f)) }
            )
            ReaderSettingsSliderRow(
                label = "Paragraph Spacing",
                valueText = "${live.paragraphSpacingDp.roundToInt()} dp",
                value = live.paragraphSpacingDp,
                range = 0f..32f,
                onChange = { live = live.copy(paragraphSpacingDp = it.roundToInt().toFloat()) },
                onCommit = { finalVal -> commit(live.copy(paragraphSpacingDp = finalVal.roundToInt().toFloat())) }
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
                subtitle = "Apply the blurred cover backdrop to the reading page instead of solid black",
                checked = live.useCinematicReaderBackground,
                onToggle = { commit(live.copy(useCinematicReaderBackground = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Justify Body Text",
                subtitle = "Align both left and right edges of body paragraphs",
                checked = live.textJustified,
                onToggle = { commit(live.copy(textJustified = it)) }
            )
            ReaderSettingsToggleRow(
                title = "First-Line Paragraph Indent",
                subtitle = "Indent the opening line of each body paragraph",
                checked = live.paragraphIndent,
                onToggle = { commit(live.copy(paragraphIndent = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Italic Body Text",
                subtitle = "Render body paragraphs in italics by default",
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
                subtitle = "Horizontal swipe anywhere on the page moves to the next or previous chapter",
                checked = live.chapterSwipeToSwitch,
                onToggle = { commit(live.copy(chapterSwipeToSwitch = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Pull Past Chapter End to Switch",
                subtitle = "Require a firm vertical pull at the top or bottom of a chapter (turn off for continuous flow)",
                checked = live.chapterPullToSwitch,
                onToggle = { commit(live.copy(chapterPullToSwitch = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Keep Screen Awake",
                subtitle = "Prevent the display from sleeping while reading",
                checked = live.keepScreenAwake,
                onToggle = { commit(live.copy(keepScreenAwake = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Use Built-in Reader by Default",
                subtitle = "Open local EPUBs in OmniTrack's reader when tapping Read",
                checked = live.useBuiltInReaderByDefault,
                onToggle = { commit(live.copy(useBuiltInReaderByDefault = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Reader Engine: Readium (Beta)",
                subtitle = "Off = Native reader (default). On = Readium engine with publisher formatting, highlights, notes, bookmarks, search jumps, replace rules, and Read Aloud",
                checked = live.useReadiumBetaEngine,
                onToggle = { enabled ->
                    commit(live.copy(useReadiumBetaEngine = enabled))
                    scope.launch {
                        runCatching { repository.clearAllReaderEngineOverrides() }
                    }
                }
            )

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

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            ReaderSettingsSectionHeader("READ ALOUD (TTS)")

            val engineOptions = listOf("EDGE" to "Built-in Edge-TTS", "SYSTEM" to "Android System TTS")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                engineOptions.forEach { (key, label) ->
                    val selected = live.ttsEngine == key
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) Color.White else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = if (selected) 1f else 0.16f), RoundedCornerShape(8.dp))
                            .clickable { commit(live.copy(ttsEngine = key)) }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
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
            Spacer(Modifier.height(8.dp))

            ReaderSettingsSliderRow(
                label = "Volume",
                valueText = "${live.ttsVolume}",
                value = live.ttsVolume.toFloat(),
                range = 0f..15f,
                steps = 14,
                onChange = { live = live.copy(ttsVolume = it.roundToInt().coerceIn(0, 15)) },
                onCommit = { finalVal -> commit(live.copy(ttsVolume = finalVal.roundToInt().coerceIn(0, 15))) }
            )
            ReaderSettingsSliderRow(
                label = "Pitch(Tone)",
                valueText = "${live.ttsPitch}",
                value = live.ttsPitch.toFloat(),
                range = 0f..20f,
                steps = 19,
                onChange = { live = live.copy(ttsPitch = it.roundToInt().coerceIn(0, 20)) },
                onCommit = { finalVal -> commit(live.copy(ttsPitch = finalVal.roundToInt().coerceIn(0, 20))) }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ReaderSettingsSliderRow(
                        label = "Speed",
                        valueText = "${live.ttsSpeed}",
                        value = live.ttsSpeed.toFloat(),
                        range = 5f..35f,
                        steps = 29,
                        onChange = { live = live.copy(ttsSpeed = it.roundToInt().coerceIn(5, 35)) },
                        onCommit = { finalVal -> commit(live.copy(ttsSpeed = finalVal.roundToInt().coerceIn(5, 35))) }
                    )
                }
                IconButton(onClick = { commit(live.copy(ttsSpeed = 10)) }) {
                    Icon(Icons.Filled.Replay, contentDescription = "Reset speed", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }

            var showTtsDivideMenu by remember { mutableStateOf(false) }
            val activeTtsDivide = TtsDivideMode.fromKey(live.ttsDivideBy)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Divide content by", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Box {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                            .clickable { showTtsDivideMenu = true }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(activeTtsDivide.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose split mode", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(
                        expanded = showTtsDivideMenu,
                        onDismissRequest = { showTtsDivideMenu = false },
                        containerColor = Color(0xFF1A1A1A)
                    ) {
                        TtsDivideMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = mode.label,
                                        color = Color.White,
                                        fontWeight = if (mode == activeTtsDivide) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    showTtsDivideMenu = false
                                    commit(live.copy(ttsDivideBy = mode.key))
                                }
                            )
                        }
                    }
                }
            }

            ReaderSettingsSliderRow(
                label = "Speaking interval",
                valueText = "${live.ttsSpeakingIntervalMs} ms",
                value = live.ttsSpeakingIntervalMs.toFloat(),
                range = 0f..1200f,
                onChange = { live = live.copy(ttsSpeakingIntervalMs = ((it / 50f).roundToInt() * 50).coerceIn(0, 1200)) },
                onCommit = { finalVal -> commit(live.copy(ttsSpeakingIntervalMs = ((finalVal / 50f).roundToInt() * 50).coerceIn(0, 1200))) }
            )
            ReaderSettingsSliderRow(
                label = "Stop after (Sleep timer)",
                valueText = if (live.ttsSleepTimerMinutes <= 0) "Off" else "${live.ttsSleepTimerMinutes} min",
                value = live.ttsSleepTimerMinutes.toFloat(),
                range = 0f..180f,
                onChange = { live = live.copy(ttsSleepTimerMinutes = ((it / 5f).roundToInt() * 5).coerceIn(0, 180)) },
                onCommit = { finalVal -> commit(live.copy(ttsSleepTimerMinutes = ((finalVal / 5f).roundToInt() * 5).coerceIn(0, 180))) }
            )

            ReaderSettingsToggleRow(
                title = "Confirm before speaking",
                subtitle = "Ask before starting Read Aloud",
                checked = live.ttsConfirmBeforeSpeak,
                onToggle = { commit(live.copy(ttsConfirmBeforeSpeak = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Disable AudioFocus",
                subtitle = "Keep reading alongside other audio apps",
                checked = live.ttsDisableAudioFocus,
                onToggle = { commit(live.copy(ttsDisableAudioFocus = it)) }
            )
            ReaderSettingsToggleRow(
                title = "Swipe pauses & resumes",
                subtitle = "Drag to pause; release to read from there",
                checked = live.ttsSwipePauseResume,
                onToggle = { commit(live.copy(ttsSwipePauseResume = it)) }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showTtsCharFilters = true }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("TTS Character Filters", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (ttsFilterRules.isEmpty()) "No active rules (applies to both engines)" else "${ttsFilterRules.size} active rules (applies to both engines)",
                        color = TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openAndroidTtsSettings(context) }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Android System TTS settings", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Configure Google or installed device voice packs", color = TextSecondary, fontSize = 11.5.sp)
                }
                Icon(Icons.Filled.OpenInNew, contentDescription = null, tint = AccentGold, modifier = Modifier.size(18.dp))
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            ReaderSettingsSectionHeader("TOOLS & DATA")

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenGlobalNameReplacement)
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Global Name Replacement", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Edit global text replacement rules across all books", color = TextSecondary, fontSize = 11.5.sp)
                }
                Text("Open", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenBackupImport)
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Import Reader Backup (.mrpro)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Import bookmarks, highlights, reading history, and positions", color = TextSecondary, fontSize = 11.5.sp)
                }
                Text("Import", color = AccentGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showTtsCharFilters) {
        ReaderTtsCharFiltersDialog(
            repository = repository,
            onDismiss = { showTtsCharFilters = false }
        )
    }
}

@Composable
private fun ReaderSettingsSectionHeader(title: String) {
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
private fun ReaderSettingsSliderRow(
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
private fun ReaderSettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TextSecondary, fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = Color.White,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.22f)
            )
        )
    }
}
