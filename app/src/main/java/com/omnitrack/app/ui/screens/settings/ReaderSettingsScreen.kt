package com.omnitrack.app.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.omnitrack.app.ui.components.TappableSlider
import com.omnitrack.app.ui.screens.reader.CustomFontsManagerSheet
import com.omnitrack.app.ui.screens.reader.ReaderTtsCharFiltersDialog
import com.omnitrack.app.ui.screens.reader.ReaderTtsVoicePickerScreen
import com.omnitrack.app.ui.screens.reader.openAndroidTtsSettings
import androidx.activity.compose.BackHandler
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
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
    var showVoicesAndEngine by remember { mutableStateOf(false) }
    var showCustomFontsManager by remember { mutableStateOf(false) }
    var pendingGlobalEngineChange by remember { mutableStateOf<Boolean?>(null) }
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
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
                ReaderSettingsTypographySection(
                    context = context,
                    live = live,
                    onLiveChange = { live = it },
                    onCommit = ::commit,
                    onOpenCustomFontsManager = { showCustomFontsManager = true }
                )

                ReaderSettingsThemeLayoutSection(live = live, onCommit = ::commit)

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
                        text = { Text("Keep books you pinned to a specific engine, or switch all books to $engineLabel?") },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    pendingGlobalEngineChange = null
                                    commit(live.copy(useReadiumBetaEngine = targetReadium))
                                    scope.launch { runCatching { repository.clearAllReaderEngineOverrides() } }
                                }
                            ) { Text("All Books", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold) }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    pendingGlobalEngineChange = null
                                    commit(live.copy(useReadiumBetaEngine = targetReadium))
                                }
                            ) { Text("Keep Pins", color = AccentGold, fontWeight = FontWeight.SemiBold) }
                        }
                    )
                }

                ReaderSettingsAutoScrollSection(live = live, onLiveChange = { live = it }, onCommit = ::commit)

                ReaderSettingsTtsAndToolsSection(
                    context = context,
                    live = live,
                    onLiveChange = { live = it },
                    onCommit = ::commit,
                    ttsFilterRuleCount = ttsFilterRules.size,
                    onOpenVoicesAndEngine = { showVoicesAndEngine = true },
                    onOpenTtsCharFilters = { showTtsCharFilters = true },
                    onOpenGlobalNameReplacement = onOpenGlobalNameReplacement,
                    onOpenBackupImport = onOpenBackupImport
                )
            }
        }

        if (showCustomFontsManager) {
            CustomFontsManagerSheet(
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

        if (showVoicesAndEngine) {
            BackHandler(enabled = true) { showVoicesAndEngine = false }
            ReaderTtsVoicePickerScreen(
                coverModel = null,
                settings = live,
                onUpdateSettings = { next -> commit(next) },
                onPreviewVoice = {},
                onStopPreview = {},
                onOpenSystemTtsSettings = { openAndroidTtsSettings(context) },
                onDismiss = { showVoicesAndEngine = false }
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(valueText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (usePublisher) Color.White else Color.White.copy(alpha = 0.10f))
                        .clickable(onClick = onTogglePublisher)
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title,
                    color = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.55f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
