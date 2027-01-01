package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.EdgeTtsClient
import com.omnitrack.app.data.reader.tts.FishApiConfigStore
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.ModalTtsConfigStore
import com.omnitrack.app.ui.theme.AccentGold
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

private data class ChooserVoice(
    val title: String,
    val subtitle: String,
    val selected: Boolean,
    val enabled: Boolean = true,
    val apply: (ReaderThemeSettings) -> ReaderThemeSettings
)

private fun engineLabel(engine: String): String = when (engine) {
    "MODAL" -> "Modal Fish"
    "FISH_API" -> "Fish API"
    "SYSTEM" -> "System TTS"
    else -> "Edge TTS"
}

private fun currentVoiceLabel(engine: String, s: ReaderThemeSettings): String = when (engine) {
    "MODAL" -> s.ttsModalVoiceName.ifBlank { "No voice selected" }
    "FISH_API" -> s.ttsFishApiVoiceDisplay.ifBlank { "Default Voice" }
    "SYSTEM" -> s.ttsSystemVoiceDisplay.ifBlank { "System default" }
    else -> s.ttsEdgeVoiceDisplay.ifBlank { "Andrew (US)" }
}

/**
 * Two-step Read Aloud start: pick engine, then pick that engine's voice, then start.
 * Borderless rows + hairline dividers only (no cards/squares), matching Voices & Engine.
 * Voice lists come from local caches/config (Edge catalog cache, Modal/Fish cached
 * voices, Android System voices) so choosing never wakes GPU or spends Fish credit;
 * the existing cached/confirmation gate runs after, in the caller.
 */
@Composable
internal fun ReaderTtsEngineVoiceChooserDialog(
    settings: ReaderThemeSettings,
    onDismiss: () -> Unit,
    onStart: (ReaderThemeSettings) -> Unit,
    onPreGenerate: () -> Unit = {}
) {
    val context = LocalContext.current
    var pendingEngine by remember { mutableStateOf<String?>(null) }
    var voices by remember { mutableStateOf<List<ChooserVoice>?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(pendingEngine) {
        val engine = pendingEngine ?: return@LaunchedEffect
        voices = null
        query = ""
        voices = loadChooserVoices(context, engine, settings)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141416),
        title = {
            Text(
                text = pendingEngine?.let { "${engineLabel(it)} voice" } ?: "Read Aloud",
                color = Color.White
            )
        },
        text = {
            val engine = pendingEngine
            if (engine == null) {
                // Fixed height for both steps: the dialog window must not resize
                // between engine and voice lists (that resize stretches/overlaps text).
                Column(modifier = Modifier.height(384.dp)) {
                    listOf("EDGE", "MODAL", "FISH_API", "SYSTEM").forEachIndexed { idx, e ->
                        ChooserRow(
                            title = engineLabel(e),
                            subtitle = currentVoiceLabel(e, settings),
                            selected = settings.ttsEngine == e,
                            enabled = true,
                            onClick = { pendingEngine = e },
                            modifier = Modifier.weight(1f)
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    }
                    ChooserRow(
                        title = "Pre-generate Fish Audio",
                        subtitle = "Download chapters in background · ${currentVoiceLabel("FISH_API", settings)}",
                        selected = false,
                        enabled = true,
                        onClick = onPreGenerate,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Column(modifier = Modifier.height(384.dp)) {
                    val loaded = voices
                    when {
                        loaded == null -> Row(
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = AccentGold, strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Loading voices…", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                        }
                        loaded.isEmpty() -> Text(
                            text = when (engine) {
                                "MODAL" -> "No cached Modal voices yet. Open Voices & Engine, test the server, then try again."
                                "SYSTEM" -> "No System voices found on this device."
                                else -> "No voices available."
                            },
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f).padding(vertical = 16.dp)
                        )
                        else -> {
                            if (loaded.size > 8) {
                                BasicTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                                    cursorBrush = SolidColor(AccentGold),
                                    decorationBox = { inner ->
                                        if (query.isEmpty()) {
                                            Text(
                                                "Search voices…",
                                                color = Color.White.copy(alpha = 0.45f),
                                                fontSize = 13.5.sp
                                            )
                                        }
                                        inner()
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
                                )
                                HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                            }
                            val filtered = if (query.isBlank()) loaded else loaded.filter {
                                it.title.contains(query, ignoreCase = true) ||
                                    it.subtitle.contains(query, ignoreCase = true)
                            }
                            LazyColumn(modifier = Modifier.weight(1f)) {
                                itemsIndexed(filtered, key = { idx, v -> "$idx|${v.title}|${v.subtitle}" }) { _, voice ->
                                    ChooserRow(
                                        title = voice.title,
                                        subtitle = voice.subtitle,
                                        selected = voice.selected,
                                        enabled = voice.enabled,
                                        onClick = {
                                            onStart(voice.apply(settings.copy(ttsEngine = engine)))
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            Row {
                if (pendingEngine != null) {
                    TextButton(onClick = { pendingEngine = null }) {
                        Text("Back", color = Color.White.copy(alpha = 0.78f))
                    }
                } else {
                    // Reserve Back's space so Cancel does not jump between steps.
                    Spacer(Modifier.width(72.dp))
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                }
            }
        },
        confirmButton = {}
    )
}

@Composable
private fun ChooserRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = when {
                    !enabled -> Color.White.copy(alpha = 0.38f)
                    selected -> AccentGold
                    else -> Color.White
                },
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = if (enabled) 0.62f else 0.34f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (selected) {
            Text("Selected", color = AccentGold, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

private suspend fun loadChooserVoices(
    context: Context,
    engine: String,
    settings: ReaderThemeSettings
): List<ChooserVoice> = when (engine) {
    "MODAL" -> withContext(Dispatchers.IO) {
        val cached = runCatching { ModalTtsConfigStore(context).load().cachedVoices }
            .getOrDefault(emptyList())
        val names = (listOf(settings.ttsModalVoiceName) + cached)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        names.map { name ->
            ChooserVoice(
                title = name,
                subtitle = "Modal Fish",
                selected = settings.ttsModalVoiceName == name
            ) { it.copy(ttsModalVoiceName = name) }
        }
    }
    "FISH_API" -> withContext(Dispatchers.IO) {
        val config = runCatching { FishApiConfigStore(context).load() }.getOrNull()
        val manual = config?.manualVoices.orEmpty()
        val manualIds = manual.map { it.id }.toSet()
        val all = manual + config?.cachedWorkspaceVoices.orEmpty().filterNot { it.id in manualIds }
        val rows = ArrayList<ChooserVoice>()
        rows.add(
            ChooserVoice(
                title = "Default Voice",
                subtitle = "Fish API",
                selected = settings.ttsFishApiVoiceId.isBlank()
            ) { it.copy(ttsFishApiVoiceId = "", ttsFishApiVoiceDisplay = "Default Voice") }
        )
        // Current voice first if it is not in the cached lists (e.g. just added).
        if (settings.ttsFishApiVoiceId.isNotBlank() && all.none { it.id == settings.ttsFishApiVoiceId }) {
            rows.add(
                ChooserVoice(
                    title = settings.ttsFishApiVoiceDisplay.ifBlank { "Current voice" },
                    subtitle = "Fish API · current",
                    selected = true
                ) { it }
            )
        }
        all.forEach { voice ->
            val trained = FishApiProtocol.isVoiceSelectable(voice)
            val detail = listOf(
                voice.state.takeIf { it.isNotBlank() && it != "trained" },
                voice.languages.firstOrNull(),
                voice.visibility.takeIf { it.isNotBlank() && it != "manual" }
            ).filterNotNull().joinToString(" · ")
            rows.add(
                ChooserVoice(
                    title = voice.title.ifBlank { "Untitled voice" },
                    subtitle = if (detail.isBlank()) "Fish API" else "Fish API · $detail",
                    selected = settings.ttsFishApiVoiceId == voice.id,
                    enabled = trained
                ) { it.copy(ttsFishApiVoiceId = voice.id, ttsFishApiVoiceDisplay = voice.title) }
            )
        }
        rows
    }
    "SYSTEM" -> loadSystemVoices(context, settings)
    else -> {
        val catalog = runCatching { EdgeTtsClient.fetchVoices(context) }
            .getOrDefault(EdgeTtsClient.FALLBACK_VOICES)
        val favorites = settings.ttsFavoriteVoices.toSet()
        val sorted = catalog.sortedWith(
            compareByDescending<com.omnitrack.app.data.reader.tts.EdgeVoice> {
                it.shortName == settings.ttsEdgeVoiceName
            }.thenByDescending { it.shortName in favorites }
                .thenBy { !it.locale.startsWith("en-") }
                .thenBy { it.displayLabel }
        )
        sorted.map { voice ->
            ChooserVoice(
                title = voice.displayLabel,
                subtitle = listOf(voice.locale, voice.gender).filter { it.isNotBlank() }
                    .joinToString(" · "),
                selected = settings.ttsEdgeVoiceName == voice.shortName
            ) {
                it.copy(
                    ttsEdgeVoiceName = voice.shortName,
                    ttsEdgeVoiceDisplay = voice.displayLabel
                )
            }
        }
    }
}

private suspend fun loadSystemVoices(
    context: Context,
    settings: ReaderThemeSettings
): List<ChooserVoice> {
    val rows = ArrayList<ChooserVoice>()
    rows.add(
        ChooserVoice(
            title = "System default",
            subtitle = "Android System TTS",
            selected = settings.ttsSystemVoiceName.isBlank()
        ) { it.copy(ttsSystemVoiceName = "", ttsSystemVoiceDisplay = "System default") }
    )
    val voices = withTimeoutOrNull(4_000L) {
        suspendCancellableCoroutine<List<Pair<String, String>>> { cont ->
            val finished = AtomicBoolean(false)
            val holder = arrayOfNulls<TextToSpeech>(1)
            val engine = TextToSpeech(context.applicationContext) { status ->
                val instance = holder[0]
                val found = if (status == TextToSpeech.SUCCESS && instance != null) {
                    runCatching {
                        instance.voices.orEmpty()
                            .filter { !it.isNetworkConnectionRequired }
                            .map { v -> v.name to v.locale?.toLanguageTag().orEmpty() }
                            .distinctBy { it.first }
                            .sortedWith(
                                compareBy<Pair<String, String>> { !it.second.startsWith("en") }
                                    .thenBy { it.second }
                                    .thenBy { it.first }
                            )
                    }.getOrDefault(emptyList())
                } else emptyList()
                if (finished.compareAndSet(false, true)) {
                    runCatching { instance?.shutdown() }
                    if (cont.isActive) cont.resume(found)
                }
            }
            holder[0] = engine
            if (finished.get()) {
                runCatching { engine.shutdown() }
            }
            cont.invokeOnCancellation {
                if (finished.compareAndSet(false, true)) {
                    runCatching { holder[0]?.shutdown() }
                }
            }
        }
    }.orEmpty()
    voices.forEach { (name, locale) ->
        val display = if (locale.isBlank()) name else "$name ($locale)"
        rows.add(
            ChooserVoice(
                title = display,
                subtitle = "Android System TTS",
                selected = settings.ttsSystemVoiceName == name
            ) { it.copy(ttsSystemVoiceName = name, ttsSystemVoiceDisplay = display) }
        )
    }
    return rows
}
