package com.omnitrack.app.ui.screens.reader

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.tts.FishApiChunkFetcher
import com.omnitrack.app.data.reader.tts.FishApiChunkPlanner
import com.omnitrack.app.data.reader.tts.FishApiConfigStore
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.FishPregenEstimator
import com.omnitrack.app.data.reader.tts.FishPregenOptions
import com.omnitrack.app.data.reader.tts.FishPregenPlannedChapterInput
import com.omnitrack.app.data.reader.tts.FishPregenPreparedPlan
import com.omnitrack.app.data.reader.tts.FishRequestParams
import com.omnitrack.app.data.reader.tts.ModalPregenEstimator
import com.omnitrack.app.data.reader.tts.ModalPregenParamsSnapshot
import com.omnitrack.app.data.reader.tts.ModalPregenPlannedChapterInput
import com.omnitrack.app.data.reader.tts.ModalPregenPreparedPlan
import com.omnitrack.app.data.reader.tts.ModalTtsBatchPlanner
import com.omnitrack.app.data.reader.tts.ModalTtsConfigStore
import com.omnitrack.app.data.reader.tts.ModalTtsProtocol
import com.omnitrack.app.data.reader.tts.ReaderTtsSegmenter
import com.omnitrack.app.data.reader.tts.TtsCacheManager
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.TtsDivideMode
import com.omnitrack.app.data.reader.tts.TtsPlaybackContext
import com.omnitrack.app.data.reader.tts.VmTtsBatchSummary
import com.omnitrack.app.data.reader.tts.VmTtsClient
import com.omnitrack.app.data.reader.tts.VmTtsConfirmationPayload
import com.omnitrack.app.data.reader.tts.VmTtsCreateBatchRequest
import com.omnitrack.app.data.reader.tts.VmTtsDownloadOptions
import com.omnitrack.app.data.reader.tts.VmTtsEngine
import com.omnitrack.app.data.reader.tts.VmTtsLocalConfig
import com.omnitrack.app.data.reader.tts.VmTtsPayloadBuilder
import com.omnitrack.app.ui.theme.AccentGold
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ModalPregenEstimateRows(
    voiceDisplay: String,
    plan: ModalPregenPreparedPlan
) {
    val est = plan.estimate
    val numFmt = remember { NumberFormat.getIntegerInstance() }
    EstimateMetricRow(
        label = "Voice & model",
        value = "$voiceDisplay \u00B7 Fish S2 Pro \u00B7 ${plan.params.settingsSummary()}"
    )
    EstimateMetricRow(
        label = "Scope",
        value = "${est.chapterCount} ch. \u00B7 ${est.totalWindows} batch${if (est.totalWindows == 1) "" else "es"} (${est.totalSentences} chunks)"
    )
    EstimateMetricRow(
        label = "Already cached",
        value = "${est.cachedWindows} batch${if (est.cachedWindows == 1) "" else "es"} (skipped, no GPU wake)",
        valueColor = if (est.cachedWindows > 0) Color(0xFF81C784) else Color.White.copy(alpha = 0.65f)
    )
    EstimateMetricRow(
        label = "To generate",
        value = "${est.uncachedWindows} batch${if (est.uncachedWindows == 1) "" else "es"} \u00B7 ${est.uncachedSentences} chunks \u00B7 ${numFmt.format(est.uncachedChars)} chars"
    )
    EstimateMetricRow(
        label = "Estimated storage",
        value = if (est.uncachedWindows == 0) {
            "0 B new"
        } else {
            "~${TtsCacheSnapshotBuilder.formatBytes(est.estimatedStorageBytes)} (${TtsCacheSnapshotBuilder.formatDuration(est.estimatedAudioDurationMs)})"
        }
    )
    EstimateMetricRow(
        label = "GPU run",
        value = est.formattedGpuSummary(),
        valueColor = if (est.uncachedWindows > 0) AccentGold else Color(0xFF81C784)
    )
    Text(
        text = est.gpuNote,
        color = Color.White.copy(alpha = 0.56f),
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        color = AccentGold,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)
    )
}

@Composable
internal fun ScopeOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (selected) AccentGold else Color.White,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailing != null) {
            trailing()
        } else if (selected) {
            Text("Selected", color = AccentGold, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun CompactStepper(
    value: Int,
    minValue: Int,
    maxValue: Int,
    onChange: (Int) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "\u2212",
            color = if (value > minValue) Color.White else Color.White.copy(alpha = 0.3f),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clickable(enabled = value > minValue) { onChange((value - 1).coerceAtLeast(minValue)) }
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
        Text(
            text = value.toString(),
            color = AccentGold,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "+",
            color = if (value < maxValue) Color.White else Color.White.copy(alpha = 0.3f),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clickable(enabled = value < maxValue) { onChange((value + 1).coerceAtMost(maxValue)) }
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
internal fun EstimateMetricRow(
    label: String,
    value: String,
    valueColor: Color = Color.White.copy(alpha = 0.88f)
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.58f),
            fontSize = 12.5.sp,
            modifier = Modifier.width(126.dp)
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun OptionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, color = Color.White, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = Color.White.copy(alpha = 0.7f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f)
            )
        )
    }
}

internal suspend fun prepareModalPregenPlan(
    context: Context,
    cacheManager: TtsCacheManager,
    bookId: String,
    bookTitle: String,
    epubUri: String,
    mediaId: Long,
    scopeLabel: String,
    chapters: List<FishPregenChapterPickerEntry>,
    selectedIndices: List<Int>,
    modalParams: ModalPregenParamsSnapshot,
    divideMode: TtsDivideMode,
    replaceRules: List<CompiledReplaceRule>,
    ttsFilters: List<CompiledReplaceRule>,
    loadChapterBlocks: suspend (Int) -> List<EpubBlock>,
    onProgress: (String) -> Unit,
    skipPhoneApiKeyCheck: Boolean = false
): Pair<ModalPregenPreparedPlan?, String?> {
    if (modalParams.voiceName.isBlank()) {
        return null to "Choose a Modal voice in Voices & Engine settings first."
    }
    val modalCfg = withContext(Dispatchers.IO) {
        ModalTtsConfigStore(context.applicationContext).load()
    }
    if (modalCfg.ttsUrl.isBlank()) {
        return null to "Configure your Modal TTS Server URL in Voices & Engine settings first."
    }
    val plannedModalChapters = ArrayList<ModalPregenPlannedChapterInput>(selectedIndices.size)
    for ((pos, chIdx) in selectedIndices.withIndex()) {
        onProgress(
            if (selectedIndices.size > 1) {
                "Scanning chapter ${pos + 1} of ${selectedIndices.size}\u2026"
            } else {
                "Scanning chapter text & cache\u2026"
            }
        )
        val entry = chapters.getOrNull(chIdx) ?: continue
        val blocks = withContext(Dispatchers.IO) { loadChapterBlocks(chIdx) }
        val windows = withContext(Dispatchers.IO) {
            val segs = ReaderTtsSegmenter.buildSegments(blocks, divideMode, replaceRules, ttsFilters)
            val planned = ModalTtsBatchPlanner.planSegments(segs)
            ModalTtsBatchPlanner.buildWindows(planned)
        }
        val ctx = TtsPlaybackContext.create(
            mediaId = mediaId,
            epubUri = epubUri,
            mediaTitle = bookTitle,
            sessionTitle = bookTitle,
            chapterIndex = chIdx,
            chapterHref = entry.href,
            chapterTitle = entry.title
        )
        plannedModalChapters.add(
            ModalPregenPlannedChapterInput(
                chapterIndex = chIdx,
                chapterId = ctx.chapterId,
                chapterTitle = ctx.chapterTitle,
                windows = windows
            )
        )
    }
    val builtModal = withContext(Dispatchers.IO) {
        ModalPregenEstimator.prepareAndEstimate(
            bookId = bookId,
            bookTitle = bookTitle,
            epubUri = epubUri,
            mediaId = mediaId,
            scopeLabel = scopeLabel,
            ttsUrl = modalCfg.ttsUrl,
            params = modalParams,
            chapters = plannedModalChapters,
            isCachedFn = { key, count -> cacheManager.modalCache.peekMeta(key, count) != null }
        )
    }
    if (builtModal.payloadChunks.isEmpty()) {
        return null to "Selected chapters have no readable text after filters."
    }
    if (!builtModal.estimate.allAlreadyCached) {
        val err = ModalTtsProtocol.validateUrl(modalCfg.ttsUrl, "TTS Server URL")
            ?: (if (skipPhoneApiKeyCheck) null else ModalTtsProtocol.validateApiKey(ModalTtsProtocol.sanitizeApiKey(modalCfg.apiKey)))
            ?: ModalTtsProtocol.validateVoiceName(modalParams.voiceName)
        if (err != null) return null to err
    }
    return builtModal to null
}

internal suspend fun prepareFishPregenPlan(
    context: Context,
    chunkFetcher: FishApiChunkFetcher,
    bookId: String,
    bookTitle: String,
    epubUri: String,
    mediaId: Long,
    scopeLabel: String,
    safeVoiceDisplay: String,
    chapters: List<FishPregenChapterPickerEntry>,
    selectedIndices: List<Int>,
    params: FishRequestParams?,
    divideMode: TtsDivideMode,
    replaceRules: List<CompiledReplaceRule>,
    ttsFilters: List<CompiledReplaceRule>,
    loadChapterBlocks: suspend (Int) -> List<EpubBlock>,
    onProgress: (String) -> Unit,
    skipPhoneApiKeyCheck: Boolean = false
): Pair<FishPregenPreparedPlan?, String?> {
    if (params == null) {
        return null to "Unsupported Fish Audio model selected. Choose a model in Fish API settings."
    }
    val plannedInputs = ArrayList<FishPregenPlannedChapterInput>(selectedIndices.size)
    for ((pos, chIdx) in selectedIndices.withIndex()) {
        onProgress(
            if (selectedIndices.size > 1) {
                "Scanning chapter ${pos + 1} of ${selectedIndices.size}\u2026"
            } else {
                "Scanning chapter text & cache\u2026"
            }
        )
        val entry = chapters.getOrNull(chIdx) ?: continue
        val blocks = withContext(Dispatchers.IO) { loadChapterBlocks(chIdx) }
        val planned = withContext(Dispatchers.IO) {
            val segs = ReaderTtsSegmenter.buildSegments(blocks, divideMode, replaceRules, ttsFilters)
            FishApiChunkPlanner.planSegments(segs)
        }
        val ctx = TtsPlaybackContext.create(
            mediaId = mediaId,
            epubUri = epubUri,
            mediaTitle = bookTitle,
            sessionTitle = bookTitle,
            chapterIndex = chIdx,
            chapterHref = entry.href,
            chapterTitle = entry.title
        )
        plannedInputs.add(
            FishPregenPlannedChapterInput(
                chapterIndex = chIdx,
                chapterId = ctx.chapterId,
                chapterTitle = ctx.chapterTitle,
                chunks = planned
            )
        )
    }
    val built = withContext(Dispatchers.IO) {
        FishPregenEstimator.prepareAndEstimate(
            bookId = bookId,
            bookTitle = bookTitle,
            epubUri = epubUri,
            mediaId = mediaId,
            scopeLabel = scopeLabel,
            rawVoiceDisplay = safeVoiceDisplay,
            params = params,
            chapters = plannedInputs,
            isCachedFn = { key, fmt -> chunkFetcher.peekDiskMeta(key, fmt) != null }
        )
    }
    if (built.payloadChunks.isEmpty()) {
        return null to "Selected chapters have no readable text after filters."
    }
    if (!built.estimate.allAlreadyCached) {
        val validationErr = withContext(Dispatchers.IO) {
            val apiErr = if (skipPhoneApiKeyCheck) null else {
                val cfg = FishApiConfigStore(context.applicationContext).load()
                FishApiProtocol.validateApiKey(FishApiProtocol.sanitizeApiKey(cfg.apiKey))
            }
            apiErr ?: if (params.referenceId.isNotEmpty()) FishApiProtocol.validateReferenceId(params.referenceId) else null
        }
        if (validationErr != null) return null to validationErr
    }
    return built to null
}

internal suspend fun submitSingleBookPlanToVm(
    context: Context,
    vmCfg: VmTtsLocalConfig,
    client: VmTtsClient,
    options: FishPregenOptions,
    fishPlan: FishPregenPreparedPlan?,
    modalPlan: ModalPregenPreparedPlan?,
    cacheManager: TtsCacheManager
): Result<VmTtsBatchSummary> = runCatching {
    if (!vmCfg.isConfigured) {
        error("Configure your VM Worker URL and token in TTS Audio Cache -> Set Up VM first.")
    }
    if (modalPlan != null) {
        val health = client.getHealth(vmCfg.baseUrl, vmCfg.bearerToken)
        if (!health.engines.modalFish.configured) {
            error("Modal Fish is not configured on your VM worker yet.")
        }
        val phoneFp = VmTtsPayloadBuilder.modalServiceFingerprint(ModalTtsConfigStore(context.applicationContext).load().ttsUrl)
        if (phoneFp.isNotBlank() && health.modalServiceFingerprint.isNotBlank() && phoneFp != health.modalServiceFingerprint) {
            error("Phone and VM point to different Modal endpoints — cache keys would not match.")
        }
        val phoneCached = modalPlan.payloadChunks
            .filter { cacheManager.modalCache.peekMeta(it.cacheKey, it.batchTexts.size.coerceAtLeast(1)) != null }
            .mapTo(HashSet()) { it.cacheKey }
        val book = VmTtsPayloadBuilder.buildModalBookSubmission(modalPlan, phoneCached)
        val req = VmTtsCreateBatchRequest(
            engine = VmTtsEngine.MODAL_FISH.wireValue,
            pinCompletedAudio = options.pinCompletedAudio,
            downloadOptions = VmTtsDownloadOptions(wifiOnly = options.wifiOnly, chargingOnly = options.chargingOnly),
            confirmation = VmTtsConfirmationPayload(
                confirmedUncachedChunks = modalPlan.estimate.uncachedWindows,
                confirmedUncachedUtf8Bytes = modalPlan.estimate.uncachedChars,
                confirmedEstimatedCostUsd = 0.0
            ),
            books = listOf(book)
        )
        client.createBatch(vmCfg.baseUrl, vmCfg.bearerToken, req)
    } else {
        val plan = fishPlan ?: error("No generation plan ready.")
        val health = client.getHealth(vmCfg.baseUrl, vmCfg.bearerToken)
        if (!health.engines.fishApi.configured) {
            error("Fish API key is not configured on your VM worker yet.")
        }
        val fmt = FishApiProtocol.normalizeFormat(plan.params.format)
        val phoneCached = plan.payloadChunks
            .filter { cacheManager.fishApiCache.peekMeta(it.cacheKey, fmt) != null }
            .mapTo(HashSet()) { it.cacheKey }
        val book = VmTtsPayloadBuilder.buildFishBookSubmission(plan, phoneCached)
        val req = VmTtsCreateBatchRequest(
            engine = VmTtsEngine.FISH_API.wireValue,
            pinCompletedAudio = options.pinCompletedAudio,
            downloadOptions = VmTtsDownloadOptions(wifiOnly = options.wifiOnly, chargingOnly = options.chargingOnly),
            confirmation = VmTtsConfirmationPayload(
                confirmedUncachedChunks = plan.estimate.uncachedChunks,
                confirmedUncachedUtf8Bytes = plan.estimate.uncachedUtf8Bytes,
                confirmedEstimatedCostUsd = plan.estimate.estimatedCostUsd
            ),
            books = listOf(book)
        )
        client.createBatch(vmCfg.baseUrl, vmCfg.bearerToken, req)
    }
}
