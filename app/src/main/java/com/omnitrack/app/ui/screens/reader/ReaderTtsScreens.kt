package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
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

private val ACCENT_GOLD: Color
    get() = com.omnitrack.app.ui.theme.AccentGold

/**
 * Full-screen Voices & Engine picker with cinematic blurred cover backdrop.
 * Zero duplicate Volume/Pitch/Speed sliders (they stay live on the main Read Aloud bar).
 */
@Composable
fun ReaderTtsVoicePickerScreen(
    coverModel: String?,
    settings: ReaderThemeSettings,
    previewVoiceShortName: String? = null,
    isPreviewLoading: Boolean = false,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onStopPreview: () -> Unit = {},
    onOpenSystemTtsSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        onDispose { onStopPreview() }
    }
    var voices by remember { mutableStateOf(EdgeTtsClient.FALLBACK_VOICES) }
    var search by remember { mutableStateOf("") }
    var selectedLang by remember { mutableStateOf("English") }
    var selectedGender by remember { mutableStateOf("All") }
    var showLangMenu by remember { mutableStateOf(false) }
    var showGenderMenu by remember { mutableStateOf(false) }
    var showCacheManager by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        voices = EdgeTtsClient.fetchVoices(context)
    }

    val languageOptions = remember(voices) {
        val prefixes = voices.map { it.locale.substringBefore('-').uppercase() }.distinct().sorted()
        buildList {
            add("English")
            add("All Languages")
            prefixes.filter { it != "EN" }.forEach { add(it) }
        }
    }

    val filteredVoices = remember(voices, search, selectedLang, selectedGender) {
        val q = search.trim()
        voices.filter { v ->
            val langOk = when (selectedLang) {
                "All Languages" -> true
                "English" -> v.locale.startsWith("en-", ignoreCase = true)
                else -> v.locale.startsWith("$selectedLang-", ignoreCase = true) ||
                    v.locale.equals(selectedLang, ignoreCase = true)
            }
            val genderOk = selectedGender == "All" || v.gender.equals(selectedGender, ignoreCase = true)
            val queryOk = q.isEmpty() ||
                v.displayLabel.contains(q, ignoreCase = true) ||
                v.shortName.contains(q, ignoreCase = true) ||
                v.locale.contains(q, ignoreCase = true)
            langOk && genderOk && queryOk
        }
    }

    val favSet = remember(settings.ttsFavoriteVoices) { settings.ttsFavoriteVoices.toSet() }
    val favoriteVoices = remember(filteredVoices, favSet) { filteredVoices.filter { it.shortName in favSet } }
    val otherVoices = remember(filteredVoices, favSet) { filteredVoices.filterNot { it.shortName in favSet } }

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
                    text = "Voices & Engine",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showCacheManager = true }) {
                    Icon(Icons.Filled.Storage, contentDescription = "TTS Audio Cache", tint = ACCENT_GOLD)
                }
                IconButton(onClick = onOpenSystemTtsSettings) {
                    Icon(Icons.Filled.OpenInNew, contentDescription = "Android TTS settings", tint = Color.White)
                }
            }

            // Engine underline tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "EDGE" to "Edge-TTS",
                    "FISH_API" to "Fish API",
                    "MODAL" to "Modal Fish",
                    "SYSTEM" to "System TTS"
                ).forEach { (key, label) ->
                    val selected = settings.ttsEngine == key
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onUpdateSettings(settings.copy(ttsEngine = key)) }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (selected) ACCENT_GOLD else Color.Transparent)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            if (settings.ttsEngine == "MODAL") {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    ModalTtsConfigPanel(
                        settings = settings,
                        onUpdateSettings = onUpdateSettings
                    )
                }
            } else if (settings.ttsEngine == "FISH_API") {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    FishApiConfigPanel(
                        settings = settings,
                        onUpdateSettings = onUpdateSettings
                    )
                }
            } else if (settings.ttsEngine == "SYSTEM") {
                Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Using Android System TTS",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Your installed system voice engine (such as Google Speech Services) handles voice selection. The main Read Aloud bar's Volume, Pitch, and Speed sliders still control it live while reading, and your Character Filters apply automatically.",
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable(onClick = onOpenSystemTtsSettings)
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Open Android System TTS Settings", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Pick Google or another installed voice model", color = Color.White.copy(alpha = 0.70f), fontSize = 12.sp)
                        }
                        Icon(Icons.Filled.OpenInNew, contentDescription = null, tint = ACCENT_GOLD, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                // Search field
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .height(38.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.09f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(ACCENT_GOLD),
                        decorationBox = { inner ->
                            if (search.isEmpty()) Text("Search voices by name or accent…", color = Color.White.copy(alpha = 0.55f), fontSize = 13.5.sp)
                            inner()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear", tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                    }
                }

                // Language & Gender dropdown selectors
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.07f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                .clickable { showLangMenu = true }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(selectedLang, color = Color.White, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                        DropdownMenu(expanded = showLangMenu, onDismissRequest = { showLangMenu = false }, containerColor = Color(0xFF18181B)) {
                            languageOptions.forEach { opt ->
                                DropdownMenuItem(
                                    text = { Text(opt, color = if (opt == selectedLang) ACCENT_GOLD else Color.White) },
                                    onClick = { selectedLang = opt; showLangMenu = false }
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.07f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                .clickable { showGenderMenu = true }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(if (selectedGender == "All") "All Genders" else selectedGender, color = Color.White, fontSize = 12.5.sp, maxLines = 1)
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                        DropdownMenu(expanded = showGenderMenu, onDismissRequest = { showGenderMenu = false }, containerColor = Color(0xFF18181B)) {
                            listOf("All", "Male", "Female").forEach { g ->
                                DropdownMenuItem(
                                    text = { Text(if (g == "All") "All Genders" else g, color = if (g == selectedGender) ACCENT_GOLD else Color.White) },
                                    onClick = { selectedGender = g; showGenderMenu = false }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    if (favoriteVoices.isNotEmpty()) {
                        item {
                            Text(
                                text = "FAVORITES",
                                color = ACCENT_GOLD,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        items(favoriteVoices, key = { "fav_${it.shortName}" }) { voice ->
                            VoiceRowItem(
                                voice = voice,
                                isSelected = settings.ttsEdgeVoiceName == voice.shortName,
                                isFavorite = true,
                                isPreviewing = previewVoiceShortName == voice.shortName,
                                isPreviewLoading = isPreviewLoading,
                                onSelect = {
                                    onUpdateSettings(
                                        settings.copy(
                                            ttsEngine = "EDGE",
                                            ttsEdgeVoiceName = voice.shortName,
                                            ttsEdgeVoiceDisplay = voice.displayLabel
                                        )
                                    )
                                },
                                onPreview = { onPreviewVoice(voice.shortName) },
                                onToggleFav = {
                                    val nextFavs = settings.ttsFavoriteVoices - voice.shortName
                                    onUpdateSettings(settings.copy(ttsFavoriteVoices = nextFavs))
                                }
                            )
                        }
                    }

                    item {
                        Text(
                            text = "ALL VOICES (${otherVoices.size})",
                            color = ACCENT_GOLD,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                    items(otherVoices, key = { it.shortName }) { voice ->
                        VoiceRowItem(
                            voice = voice,
                            isSelected = settings.ttsEdgeVoiceName == voice.shortName,
                            isFavorite = false,
                            isPreviewing = previewVoiceShortName == voice.shortName,
                            isPreviewLoading = isPreviewLoading,
                            onSelect = {
                                onUpdateSettings(
                                    settings.copy(
                                        ttsEngine = "EDGE",
                                        ttsEdgeVoiceName = voice.shortName,
                                        ttsEdgeVoiceDisplay = voice.displayLabel
                                    )
                                )
                            },
                            onPreview = { onPreviewVoice(voice.shortName) },
                            onToggleFav = {
                                val nextFavs = (settings.ttsFavoriteVoices + voice.shortName).distinct()
                                onUpdateSettings(settings.copy(ttsFavoriteVoices = nextFavs))
                            }
                        )
                    }
                }
            }
        }

        if (showCacheManager) {
            ReaderTtsCacheManagerDialog(onDismiss = { showCacheManager = false })
        }
    }
}

@Composable
private fun VoiceRowItem(
    voice: EdgeVoice,
    isSelected: Boolean,
    isFavorite: Boolean,
    isPreviewing: Boolean,
    isPreviewLoading: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit,
    onToggleFav: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) ACCENT_GOLD.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = voice.displayLabel,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val slowerTag = if (voice.shortName.contains("Multilingual", ignoreCase = true)) " · Slower server" else ""
            Text(
                text = "${voice.gender} · ${voice.locale}$slowerTag",
                color = Color.White.copy(alpha = 0.70f),
                fontSize = 11.5.sp
            )
        }
        IconButton(onClick = onPreview, modifier = Modifier.size(40.dp)) {
            when {
                isPreviewing && isPreviewLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = ACCENT_GOLD
                    )
                }
                isPreviewing -> {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = "Stop preview",
                        tint = ACCENT_GOLD,
                        modifier = Modifier.size(19.dp)
                    )
                }
                else -> {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Preview",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
        IconButton(onClick = onToggleFav, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) ACCENT_GOLD else Color.White.copy(alpha = 0.75f),
                modifier = Modifier.size(19.dp)
            )
        }
    }
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
}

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
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var showDivideMenu by remember { mutableStateOf(false) }
    var showCacheManager by remember { mutableStateOf(false) }
    var cacheSummaryText by remember { mutableStateOf("View & manage downloaded chapters") }
    val divideMode = TtsDivideMode.fromKey(settings.ttsDivideBy)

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
                            text = when (settings.ttsEngine) {
                                "SYSTEM" -> "Android System TTS"
                                "FISH_API" -> {
                                    val voice = settings.ttsFishApiVoiceDisplay.ifBlank { settings.ttsFishApiVoiceId.ifBlank { "Default Voice" } }
                                    "Fish API (${settings.ttsFishApiModel}) · $voice"
                                }
                                "MODAL" -> "Modal Fish TTS · ${settings.ttsModalVoiceName.ifBlank { "Not configured" }}"
                                else -> "Built-in Edge-TTS · ${settings.ttsEdgeVoiceDisplay}"
                            },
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(9.dp))
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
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
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(ACCENT_GOLD)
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
                TextButton(onClick = { showRegexHelp = false }) {
                    Text("OK", color = ACCENT_GOLD, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun TtsOptionSectionLabel(text: String) {
    Text(
        text = text,
        color = ACCENT_GOLD,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
    )
}

@Composable
private fun TtsOptionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = ACCENT_GOLD,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.18f)
            )
        )
    }
}

@Composable
private fun TtsOptionSliderRow(
    title: String,
    valueText: String,
    subtitle: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(valueText, color = ACCENT_GOLD, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        TappableSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            thumbColor = ACCENT_GOLD,
            activeTrackColor = ACCENT_GOLD,
            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
        )
        Text(subtitle, color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp)
    }
}
