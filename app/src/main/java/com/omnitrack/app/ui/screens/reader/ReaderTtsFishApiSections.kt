package com.omnitrack.app.ui.screens.reader

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.FishApiModelOption
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.FishApiVoiceRecord
import com.omnitrack.app.data.reader.tts.FishPregenEstimator
import com.omnitrack.app.ui.components.TappableSlider
import kotlin.math.roundToInt

/**
 * Modular, theme-aware, borderless sub-sections for [FishApiConfigPanel].
 * Extracted to keep [FishApiConfigPanel] well below Android's DEX compiler instruction limit.
 */
@Composable
internal fun FishApiCredentialsSection(
    palette: TtsMenuPalette,
    apiKey: String,
    showApiKey: Boolean,
    controlsEnabled: Boolean,
    isSaving: Boolean,
    isTesting: Boolean,
    statusMessage: String?,
    statusIsError: Boolean,
    onApiKeyChange: (String) -> Unit,
    onToggleShowApiKey: () -> Unit,
    onSave: () -> Unit,
    onTestAndRefresh: () -> Unit
) {
    Text(
        text = "FISH AUDIO HOSTED API",
        color = palette.accent,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp
    )

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Fish Audio API Key (stored encrypted on device)",
            color = palette.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.subtleFill)
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = apiKey,
                onValueChange = onApiKeyChange,
                singleLine = true,
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                cursorBrush = SolidColor(palette.accent),
                decorationBox = { inner ->
                    if (apiKey.isEmpty()) {
                        Text(
                            text = "Paste Fish Audio Bearer API key",
                            color = palette.textMuted,
                            fontSize = 13.sp
                        )
                    }
                    inner()
                },
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onToggleShowApiKey,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (showApiKey) "Hide API key" else "Show API key",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(palette.subtleFill)
                .clickable(enabled = controlsEnabled) { onSave() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isSaving) "Saving…" else "Save",
                color = palette.textPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.accent)
                .clickable(enabled = controlsEnabled) { onTestAndRefresh() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isTesting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 2.dp,
                    color = palette.onAccent
                )
                Spacer(Modifier.width(8.dp))
                Text("Testing…", color = palette.onAccent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            } else {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = palette.onAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Test & Refresh Voices",
                    color = palette.onAccent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (!statusMessage.isNullOrBlank()) {
        Text(
            text = statusMessage,
            color = if (statusIsError) palette.danger else palette.success,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
internal fun FishApiModelPickerSection(
    palette: TtsMenuPalette,
    selectedModel: FishApiModelOption,
    onSelectModel: (FishApiModelOption) -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "MODEL",
            color = palette.accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
        Text(
            text = "Browse public voices ↗",
            color = palette.accent,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clickable {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://fish.audio/discovery"))
                        )
                    }
                }
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        FishApiModelOption.entries.forEachIndexed { idx, opt ->
            val isSelected = selectedModel == opt
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isSelected) palette.selectedFill else Color.Transparent)
                    .clickable { onSelectModel(opt) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSelected) {
                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = palette.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${opt.label} (${opt.id})",
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                    Text(
                        text = opt.priceHint,
                        color = if (opt.isFreeTier) palette.success else palette.textSecondary,
                        fontSize = 11.5.sp
                    )
                }
            }
            if (idx < FishApiModelOption.entries.lastIndex) {
                HorizontalDivider(color = palette.divider)
            }
        }
    }

    Text(
        text = "Chapter text is sent to Fish Audio servers for synthesis and cached locally so replays cost zero API calls.",
        color = palette.textMuted,
        fontSize = 11.5.sp,
        lineHeight = 16.sp
    )
}

@Composable
internal fun FishApiVoiceListSection(
    palette: TtsMenuPalette,
    selectedVoiceId: String,
    allVoices: List<FishApiVoiceRecord>,
    controlsEnabled: Boolean,
    onCreateVoice: () -> Unit,
    onAddManualId: () -> Unit,
    onSelectDefault: () -> Unit,
    onSelectVoice: (FishApiVoiceRecord) -> Unit,
    onEditWorkspaceVoice: (FishApiVoiceRecord) -> Unit,
    onDeleteWorkspaceVoice: (FishApiVoiceRecord) -> Unit,
    onEditManualVoice: (FishApiVoiceRecord) -> Unit,
    onRemoveManualVoice: (FishApiVoiceRecord) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "VOICES (${allVoices.size})",
            color = palette.accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.accent)
                    .clickable(enabled = controlsEnabled, onClick = onCreateVoice)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = palette.onAccent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Create Voice", color = palette.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.subtleFill)
                    .clickable(enabled = controlsEnabled, onClick = onAddManualId)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = palette.accent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Voice ID", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        val isDefaultSelected = selectedVoiceId.isBlank()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isDefaultSelected) palette.selectedFill else Color.Transparent)
                .clickable(onClick = onSelectDefault)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isDefaultSelected) {
                Icon(Icons.Filled.Check, contentDescription = "Selected", tint = palette.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Default Voice",
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = if (isDefaultSelected) FontWeight.Bold else FontWeight.Medium
                )
                Text(
                    text = "Built-in model default",
                    color = palette.textMuted,
                    fontSize = 11.5.sp
                )
            }
        }

        allVoices.forEach { voice ->
            HorizontalDivider(color = palette.divider)
            val isSelected = selectedVoiceId == voice.id
            val selectable = FishApiProtocol.isVoiceSelectable(voice)
            val safeTitle = FishPregenEstimator.sanitizeVoiceDisplay(voice.title, voice.id)
            val stateLabel = when {
                voice.isManual -> "Saved voice"
                voice.state.equals("trained", ignoreCase = true) -> "trained"
                voice.state.equals("failed", ignoreCase = true) -> "failed — cannot be used"
                voice.state.isNotBlank() -> "${voice.state} — not ready yet"
                else -> "unavailable"
            }
            val stateColor = when {
                voice.isManual -> palette.textSecondary
                voice.state.equals("trained", ignoreCase = true) -> palette.success
                else -> palette.danger
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (selectable) 1f else 0.50f)
                    .background(if (isSelected) palette.selectedFill else Color.Transparent)
                    .clickable(enabled = selectable) { onSelectVoice(voice) }
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSelected) {
                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = palette.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = safeTitle,
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val langPart = if (voice.languages.isNotEmpty()) " · ${voice.languages.joinToString(",")}" else ""
                    val visPart = if (!voice.isManual && voice.visibility.isNotBlank()) " · ${voice.visibility}" else ""
                    Text(
                        text = "$stateLabel$langPart$visPart",
                        color = stateColor,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { if (voice.isManual) onEditManualVoice(voice) else onEditWorkspaceVoice(voice) },
                    enabled = controlsEnabled,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Edit voice",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(
                    onClick = { if (voice.isManual) onRemoveManualVoice(voice) else onDeleteWorkspaceVoice(voice) },
                    enabled = controlsEnabled,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete voice",
                        tint = palette.danger.copy(alpha = 0.85f),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun FishApiAdvancedTuningSection(
    palette: TtsMenuPalette,
    settings: ReaderThemeSettings,
    selectedModel: FishApiModelOption,
    opusSupported: Boolean,
    effectiveFormat: String,
    draftTemp: Float,
    draftTopP: Float,
    draftChunkLen: Int,
    draftMaxTokens: Int,
    draftRepPenalty: Float,
    draftMinChunk: Int,
    draftEarlyStop: Float,
    draftLanguage: String,
    onDraftTempChange: (Float) -> Unit,
    onDraftTopPChange: (Float) -> Unit,
    onDraftChunkLenChange: (Int) -> Unit,
    onDraftMaxTokensChange: (Int) -> Unit,
    onDraftRepPenaltyChange: (Float) -> Unit,
    onDraftMinChunkChange: (Int) -> Unit,
    onDraftEarlyStopChange: (Float) -> Unit,
    onDraftLanguageChange: (String) -> Unit,
    onSelectFormat: (String) -> Unit,
    onSelectOpusBitrate: (Int) -> Unit,
    onSelectMp3Bitrate: (Int) -> Unit,
    onSelectLatency: (String) -> Unit,
    onToggleNormalize: (Boolean) -> Unit,
    onToggleConditionPrev: (Boolean) -> Unit
) {
    FishApiOptionChipRow(
        palette = palette,
        title = "Audio Format",
        options = listOf("opus" to "Opus", "mp3" to "MP3"),
        selectedKey = effectiveFormat,
        disabledKeys = if (opusSupported) emptySet() else setOf("opus"),
        onSelect = { fmt -> if (fmt != "opus" || opusSupported) onSelectFormat(fmt) }
    )
    if (!opusSupported) {
        Text(
            text = "Opus requires Android 10+ on this device; using MP3 instead.",
            color = palette.textSecondary,
            fontSize = 11.5.sp
        )
    }

    if (effectiveFormat == "opus") {
        FishApiOptionChipRow(
            palette = palette,
            title = "Opus Bitrate",
            options = listOf("24000" to "24k", "32000" to "32k", "48000" to "48k", "64000" to "64k", "-1000" to "Auto"),
            selectedKey = FishApiProtocol.normalizeOpusBitrate(settings.ttsFishApiOpusBitrate).toString(),
            onSelect = { onSelectOpusBitrate(it.toInt()) }
        )
    } else {
        FishApiOptionChipRow(
            palette = palette,
            title = "MP3 Bitrate",
            options = listOf("64" to "64k", "128" to "128k", "192" to "192k"),
            selectedKey = FishApiProtocol.normalizeMp3Bitrate(settings.ttsFishApiMp3Bitrate).toString(),
            onSelect = { onSelectMp3Bitrate(it.toInt()) }
        )
    }

    if (selectedModel.isFreeTier) {
        Text(
            text = "Latency mode is locked to server defaults on s3-pro-free.",
            color = palette.textMuted,
            fontSize = 11.5.sp
        )
    } else {
        FishApiOptionChipRow(
            palette = palette,
            title = "Latency Mode",
            options = listOf("low" to "Low", "balanced" to "Balanced", "normal" to "Normal"),
            selectedKey = FishApiProtocol.normalizeLatency(settings.ttsFishApiLatency),
            onSelect = onSelectLatency
        )
    }

    if (selectedModel.isS3Family) {
        Text(
            text = "Temperature, Top-P, and chunk length are managed automatically by ${selectedModel.label}.",
            color = palette.textMuted,
            fontSize = 11.5.sp
        )
    } else {
        FishApiTuningSliderRow(palette, "Temperature", String.format(java.util.Locale.US, "%.2f", draftTemp), draftTemp, 0f..1f) {
            onDraftTempChange(((it * 20f).roundToInt() / 20f).coerceIn(0f, 1f))
        }
        FishApiTuningSliderRow(palette, "Top-P", String.format(java.util.Locale.US, "%.2f", draftTopP), draftTopP, 0f..1f) {
            onDraftTopPChange(((it * 20f).roundToInt() / 20f).coerceIn(0f, 1f))
        }
        FishApiTuningSliderRow(palette, "Server Chunk Length", "$draftChunkLen chars", draftChunkLen.toFloat(), 100f..300f) {
            onDraftChunkLenChange(((it / 25f).roundToInt() * 25).coerceIn(100, 300))
        }
    }

    FishApiTuningSliderRow(palette, "Min Chunk Length", "$draftMinChunk chars", draftMinChunk.toFloat(), 0f..100f) {
        onDraftMinChunkChange(((it / 10f).roundToInt() * 10).coerceIn(0, 100))
    }
    FishApiTuningSliderRow(palette, "Max Tokens per Chunk", "$draftMaxTokens", draftMaxTokens.toFloat(), 128f..2048f) {
        onDraftMaxTokensChange(((it / 128f).roundToInt() * 128).coerceIn(128, 2048))
    }
    FishApiTuningSliderRow(palette, "Repetition Penalty", String.format(java.util.Locale.US, "%.2f", draftRepPenalty), draftRepPenalty, 0.5f..2.0f) {
        onDraftRepPenaltyChange(((it * 20f).roundToInt() / 20f).coerceIn(0.5f, 2.0f))
    }
    FishApiTuningSliderRow(palette, "Early Stop Threshold", String.format(java.util.Locale.US, "%.2f", draftEarlyStop), draftEarlyStop, 0f..1f) {
        onDraftEarlyStopChange(((it * 20f).roundToInt() / 20f).coerceIn(0f, 1f))
    }

    FishApiToggleRow(palette, "Normalize text", "Spell out numbers, dates, and symbols before speaking", settings.ttsFishApiNormalize, onToggleNormalize)
    FishApiToggleRow(palette, "Condition on previous chunks", "Keep voice tone consistent across long chunks", settings.ttsFishApiConditionOnPreviousChunks, onToggleConditionPrev)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Normalization Language Tag (optional, blank = auto)",
            color = palette.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.subtleFill)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            BasicTextField(
                value = draftLanguage,
                onValueChange = onDraftLanguageChange,
                singleLine = true,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                cursorBrush = SolidColor(palette.accent),
                decorationBox = { inner ->
                    if (draftLanguage.isEmpty()) {
                        Text("Auto (e.g. en, ja, es-MX)", color = palette.textMuted, fontSize = 13.sp)
                    }
                    inner()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun FishApiOptionChipRow(
    palette: TtsMenuPalette,
    title: String,
    options: List<Pair<String, String>>,
    selectedKey: String,
    disabledKeys: Set<String> = emptySet(),
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (key, label) ->
                val selected = selectedKey == key
                val disabled = key in disabledKeys
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .alpha(if (disabled) 0.40f else 1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) palette.accent else palette.subtleFill)
                        .clickable(enabled = !disabled) { onSelect(key) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) palette.onAccent else palette.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun FishApiTuningSliderRow(
    palette: TtsMenuPalette,
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Text(valueText, color = palette.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
        TappableSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            thumbColor = palette.accent,
            activeTrackColor = palette.accent,
            inactiveTrackColor = palette.dividerStrong
        )
    }
}

@Composable
internal fun FishApiToggleRow(
    palette: TtsMenuPalette,
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = palette.textMuted, fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.onAccent,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.textPrimary,
                uncheckedTrackColor = palette.subtleFill
            )
        )
    }
}
