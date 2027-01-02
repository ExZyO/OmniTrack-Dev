package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.tts.EdgeTtsClient
import com.omnitrack.app.data.reader.tts.EdgeVoice
import com.omnitrack.app.data.reader.tts.TtsDivideMode
import com.omnitrack.app.data.reader.tts.TtsCacheManager
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.repository.MediaRepository
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/**
 * Full-screen Read Aloud Options menu opened from `...` on the bottom dock.
 */
@Composable
fun ReaderTtsOptionsScreen(
    coverModel: String?,
    settings: ReaderThemeSettings,
    ttsFilterCount: Int,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onOpenVoicePicker: () -> Unit,
    onOpenCharFilters: () -> Unit,
    onOpenSystemTtsSettings: () -> Unit,
    onRegenerateCurrentLine: (() -> Unit)? = null,
    onRegenerateCurrentChapter: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var showDivideMenu by remember { mutableStateOf(false) }
    var showCacheManager by remember { mutableStateOf(false) }
    var pendingRegenerateScope by remember { mutableStateOf<String?>(null) }
    var cacheSummaryText by remember { mutableStateOf("View & manage downloaded chapters") }
    val divideMode = TtsDivideMode.fromKey(settings.ttsDivideBy)

    BackHandler(enabled = true) {
        when {
            showCacheManager -> showCacheManager = false
            showDivideMenu -> showDivideMenu = false
            else -> onDismiss()
        }
    }

    LaunchedEffect(showCacheManager) {
        if (!showCacheManager) {
            val snap = withContext(Dispatchers.IO) { TtsCacheManager.getInstance(context).loadSnapshot() }
            cacheSummaryText = "${TtsCacheSnapshotBuilder.formatBytes(snap.grandTotal.totalBytes)} · ${snap.grandTotal.entryCount} cached files"
        }
    }

    ReaderCinematicBackdrop(coverModel = coverModel) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding().displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text(
                    text = "Read Aloud Options",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
                TtsOptionSectionLabel("VOICE ENGINE")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenVoicePicker)
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Engine & Voice", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = TtsEngineDisplayNames.activeEngineSummary(settings),
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White)
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                TtsOptionSectionLabel("PACING & SPLITTING")
                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDivideMenu = true }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Divide content by", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Tap to choose how speech chunks split", color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                        }
                        Text(divideMode.label, color = ACCENT_GOLD, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = ACCENT_GOLD, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = showDivideMenu, onDismissRequest = { showDivideMenu = false }, containerColor = Color(0xFF18181B)) {
                        TtsDivideMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label, color = if (mode == divideMode) ACCENT_GOLD else Color.White) },
                                onClick = {
                                    showDivideMenu = false
                                    onUpdateSettings(settings.copy(ttsDivideBy = mode.key))
                                }
                            )
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                TtsOptionSliderRow(
                    title = "Speaking interval",
                    valueText = "${settings.ttsSpeakingIntervalMs} ms",
                    subtitle = "Exact silence gap added after trimming built-in dead air.",
                    value = settings.ttsSpeakingIntervalMs.toFloat(),
                    range = 0f..1200f,
                    onChange = { v ->
                        val snapped = ((v / 50f).roundToInt() * 50).coerceIn(0, 1200)
                        onUpdateSettings(settings.copy(ttsSpeakingIntervalMs = snapped))
                    }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                TtsOptionSliderRow(
                    title = "Stop after (Sleep timer)",
                    valueText = if (settings.ttsSleepTimerMinutes <= 0) "Off" else "${settings.ttsSleepTimerMinutes} min",
                    subtitle = "Automatically stop Read Aloud after the timer ends.",
                    value = settings.ttsSleepTimerMinutes.toFloat(),
                    range = 0f..180f,
                    onChange = { v ->
                        val snapped = ((v / 5f).roundToInt() * 5).coerceIn(0, 180)
                        onUpdateSettings(settings.copy(ttsSleepTimerMinutes = snapped))
                    }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                TtsOptionSectionLabel("PLAYBACK & BEHAVIOR")
                TtsOptionToggleRow(
                    title = "Confirm before speaking",
                    subtitle = "Ask before starting Read Aloud",
                    checked = settings.ttsConfirmBeforeSpeak,
                    onToggle = { onUpdateSettings(settings.copy(ttsConfirmBeforeSpeak = it)) }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                TtsOptionToggleRow(
                    title = "Disable AudioFocus",
                    subtitle = "Keep reading alongside other audio apps",
                    checked = settings.ttsDisableAudioFocus,
                    onToggle = { onUpdateSettings(settings.copy(ttsDisableAudioFocus = it)) }
                )
                Text(
                    text = "Tip: Allow unrestricted battery usage and notifications for OmniTrack so background Read Aloud stays uninterrupted when your screen turns off.",
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                TtsOptionToggleRow(
                    title = "Swipe pauses & resumes",
                    subtitle = "Drag to pause; release to read from there",
                    checked = settings.ttsSwipePauseResume,
                    onToggle = { onUpdateSettings(settings.copy(ttsSwipePauseResume = it)) }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                TtsOptionSectionLabel("PRONUNCIATION & SYSTEM")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenCharFilters)
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("TTS Character Filters", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = if (ttsFilterCount == 0) "No active rules (applies to all engines)" else "$ttsFilterCount active rules (applies to all engines)",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White)
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showCacheManager = true }
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("TTS Audio Cache", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(cacheSummaryText, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White)
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                ReaderTtsRegenerateSection(
                    onRequestRedoLine = onRegenerateCurrentLine?.let { { pendingRegenerateScope = "line" } },
                    onRequestRedoChapter = onRegenerateCurrentChapter?.let { { pendingRegenerateScope = "chapter" } }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenSystemTtsSettings)
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Android System TTS settings", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("Configure Google or installed device voice packs", color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                    }
                    Icon(Icons.Filled.OpenInNew, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }

        if (showCacheManager) {
            ReaderTtsCacheManagerDialog(onDismiss = { showCacheManager = false })
        }

        pendingRegenerateScope?.let { scopeTarget ->
            ReaderTtsRegenerateConfirmDialog(
                scopeTarget = scopeTarget,
                settings = settings,
                onDismiss = { pendingRegenerateScope = null },
                onConfirm = {
                    val isChapter = scopeTarget == "chapter"
                    pendingRegenerateScope = null
                    if (isChapter) onRegenerateCurrentChapter?.invoke() else onRegenerateCurrentLine?.invoke()
                    onDismiss()
                }
            )
        }
    }
}

private data class DraftTtsFilterRow(
    val localId: Int,
    val original: String,
    val replacement: String
)

/**
 * Dark modal dialog for TTS Character Filters matching the approved preview:
 * searchable `Original > Replacement` rows, `-` delete, `+` add row, regex checkbox + help,
 * Import / Export / Clear, and CANCEL / OK.
 */
@Composable
fun ReaderTtsCharFiltersDialog(
    repository: MediaRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows = remember { mutableStateListOf<DraftTtsFilterRow>() }
    var nextId by remember { mutableIntStateOf(1) }
    var search by remember { mutableStateOf("") }
    var newOriginal by remember { mutableStateOf("") }
    var newReplacement by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }
    var showRegexHelp by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loaded = repository.getReaderReplaceRulesForScopeOnce(ReaderTextReplacer.GLOBAL_SCOPE, isTtsFilter = true)
        rows.clear()
        loaded.forEach { r -> rows.add(DraftTtsFilterRow(nextId++, r.originalText, r.replacementText)) }
        useRegex = loaded.any { it.isRegex }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val txt = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull()
            }
            if (!txt.isNullOrBlank()) {
                val parsed = ReaderTextReplacer.parseHashArrowFormat(txt, ReaderTextReplacer.GLOBAL_SCOPE, isTtsFilter = true)
                parsed.forEach { rows.add(DraftTtsFilterRow(nextId++, it.originalText, it.replacementText)) }
                Toast.makeText(context, "Imported ${parsed.size} filters", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val serialized = ReaderTextReplacer.exportHashArrowFormat(
            rows.mapIndexed { idx, r ->
                ReaderReplaceRuleEntity(
                    scopeKey = ReaderTextReplacer.GLOBAL_SCOPE,
                    originalText = r.original,
                    replacementText = r.replacement,
                    isRegex = useRegex,
                    isTtsFilter = true,
                    sortOrder = idx
                )
            }
        )
        scope.launch(Dispatchers.IO) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(serialized.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            withContext(Dispatchers.Main) {
                Toast.makeText(context, if (ok) "Exported filters" else "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val visibleRows = remember(rows.toList(), search) {
        val q = search.trim()
        if (q.isEmpty()) rows.toList() else rows.filter {
            it.original.contains(q, ignoreCase = true) || it.replacement.contains(q, ignoreCase = true)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF070709))
                .statusBarsPadding().displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            // Full-screen top bar with Back, Title, Rule Count & Save pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TTS Pronunciation & Filters",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${rows.size} rules · Tap either field to edit live",
                        color = Color.White.copy(alpha = 0.58f),
                        fontSize = 11.5.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ACCENT_GOLD)
                        .clickable {
                            val pendingList = rows.toMutableList()
                            if (newOriginal.isNotEmpty()) {
                                pendingList.add(DraftTtsFilterRow(nextId++, newOriginal, newReplacement))
                            }
                            val entities = pendingList
                                .filter { it.original.isNotEmpty() }
                                .mapIndexed { idx, r ->
                                    ReaderReplaceRuleEntity(
                                        scopeKey = ReaderTextReplacer.GLOBAL_SCOPE,
                                        originalText = r.original,
                                        replacementText = r.replacement,
                                        isRegex = useRegex,
                                        caseSensitive = false,
                                        isTtsFilter = true,
                                        isEnabled = true,
                                        sortOrder = idx
                                    )
                                }
                            scope.launch {
                                repository.saveReaderReplaceRulesForScope(
                                    scopeKey = ReaderTextReplacer.GLOBAL_SCOPE,
                                    isTtsFilter = true,
                                    rules = entities
                                )
                                Toast.makeText(context, "Saved ${entities.size} TTS filters", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text("Save", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Search bar + Regex switch + Import/Export/Clear strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(0.7.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = ACCENT_GOLD, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(ACCENT_GOLD),
                    decorationBox = { inner ->
                        if (search.isEmpty()) Text("Search filters…", color = Color.White.copy(alpha = 0.45f), fontSize = 14.sp)
                        inner()
                    },
                    modifier = Modifier.weight(1f)
                )
                if (search.isNotEmpty()) {
                    IconButton(onClick = { search = "" }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (useRegex) ACCENT_GOLD.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                        .border(0.7.dp, if (useRegex) ACCENT_GOLD else Color.White.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
                        .clickable { useRegex = !useRegex }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (useRegex) "Regex ON" else "Regex OFF",
                        color = if (useRegex) ACCENT_GOLD else Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(onClick = { showRegexHelp = true }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Info, contentDescription = "Regex help", tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(17.dp))
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "Import",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable { importLauncher.launch(arrayOf("text/plain", "*/*")) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
                Text(
                    text = "Export",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable { exportLauncher.launch("omnitrack_tts_filters.txt") }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
                Text(
                    text = "Clear",
                    color = Color(0xFFFF8A80),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable { rows.clear() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Column headers
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "WRITTEN TEXT",
                    color = ACCENT_GOLD.copy(alpha = 0.88f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = "SPEAK AS (BLANK = SKIP)",
                    color = ACCENT_GOLD.copy(alpha = 0.88f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(34.dp))
            }
            Spacer(Modifier.height(6.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (visibleRows.isEmpty()) {
                    item {
                        Text(
                            text = if (rows.isEmpty()) "No pronunciation rules yet. Add a rule below to skip symbols or change how a name is spoken."
                            else "No rules match \"$search\".",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 24.dp, horizontal = 4.dp)
                        )
                    }
                }
                itemsIndexed(visibleRows, key = { _, item -> item.localId }) { _, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.045f))
                            .border(0.7.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BasicTextField(
                            value = row.original,
                            onValueChange = { edited ->
                                val idx = rows.indexOfFirst { it.localId == row.localId }
                                if (idx >= 0) rows[idx] = rows[idx].copy(original = edited)
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                            cursorBrush = SolidColor(ACCENT_GOLD),
                            decorationBox = { inner ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.07f))
                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                ) {
                                    if (row.original.isEmpty()) Text("Written", color = Color.White.copy(alpha = 0.4f), fontSize = 13.sp)
                                    inner()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Text("\u2192", color = ACCENT_GOLD, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        BasicTextField(
                            value = row.replacement,
                            onValueChange = { edited ->
                                val idx = rows.indexOfFirst { it.localId == row.localId }
                                if (idx >= 0) rows[idx] = rows[idx].copy(replacement = edited)
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                            cursorBrush = SolidColor(ACCENT_GOLD),
                            decorationBox = { inner ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.07f))
                                        .padding(horizontal = 10.dp, vertical = 9.dp)
                                ) {
                                    if (row.replacement.isEmpty()) {
                                        Text("(skip)", color = Color.White.copy(alpha = 0.4f), fontStyle = FontStyle.Italic, fontSize = 13.sp)
                                    }
                                    inner()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { rows.removeAll { it.localId == row.localId } },
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.07f))
                        ) {
                            Icon(Icons.Filled.Remove, contentDescription = "Delete", tint = Color(0xFFFF8A80), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

            // Pinned Add Rule bar at bottom
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF101014))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BasicTextField(
                    value = newOriginal,
                    onValueChange = { newOriginal = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(ACCENT_GOLD),
                    decorationBox = { inner ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(9.dp))
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            if (newOriginal.isEmpty()) Text("Written text", color = Color.White.copy(alpha = 0.48f), fontSize = 13.sp)
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                Text("\u2192", color = ACCENT_GOLD, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                BasicTextField(
                    value = newReplacement,
                    onValueChange = { newReplacement = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(ACCENT_GOLD),
                    decorationBox = { inner ->
                        Box(Modifier.clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.08f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(9.dp)).padding(10.dp)) {
                            if (newReplacement.isEmpty()) Text("Speak as (or skip)", color = Color.White.copy(alpha = 0.48f), fontSize = 13.sp)
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (newOriginal.isNotEmpty()) {
                            rows.add(DraftTtsFilterRow(nextId++, newOriginal, newReplacement))
                            newOriginal = ""
                            newReplacement = ""
                        }
                    },
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(9.dp)).background(ACCENT_GOLD)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add filter", tint = Color.Black, modifier = Modifier.size(19.dp))
                }
            }
        }
    }

    if (showRegexHelp) {
        AlertDialog(
            onDismissRequest = { showRegexHelp = false },
            containerColor = Color(0xFF18181B),
            title = { Text("Regular Expression Filters", color = Color.White) },
            text = {
                Text(
                    "When checked, each Original entry is treated as a regular expression pattern so you can match symbols, repeating dashes, or whole words cleanly before speech is generated. Leave Replacement blank to skip reading the match.",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showRegexHelp = false }) { Text("OK", color = ACCENT_GOLD, fontWeight = FontWeight.Bold) }
            }
        )
    }
}
