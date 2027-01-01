package com.omnitrack.app.ui.screens.reader

import android.Manifest
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.tts.FishApiChunkFetcher
import com.omnitrack.app.data.reader.tts.FishApiChunkPlanner
import com.omnitrack.app.data.reader.tts.FishApiConfigStore
import com.omnitrack.app.data.reader.tts.FishApiProtocol
import com.omnitrack.app.data.reader.tts.FishPregenBatteryHelper
import com.omnitrack.app.data.reader.tts.FishPregenCoordinator
import com.omnitrack.app.data.reader.tts.FishPregenEstimator
import com.omnitrack.app.data.reader.tts.FishPregenJobRecord
import com.omnitrack.app.data.reader.tts.FishPregenPlannedChapterInput
import com.omnitrack.app.data.reader.tts.FishPregenPreparedPlan
import com.omnitrack.app.data.reader.tts.FishPregenScope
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
import com.omnitrack.app.data.reader.tts.TtsCacheProvider
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.TtsDivideMode
import com.omnitrack.app.data.reader.tts.TtsPlaybackContext
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class FishPregenChapterPickerEntry(
    val chapterIndex: Int,
    val href: String?,
    val title: String
)

/**
 * Full-screen AMOLED dialog to select chapter scope, inspect exact cached vs uncached cost/storage
 * estimates, configure options, and confirm background Fish Audio pre-generation.
 *
 * Matches OmniTrack's flat borderless AMOLED style (hairline dividers only, no bordered cards,
 * never displays raw Fish voice IDs). All-cached scopes work offline without an API key.
 */
@Composable
fun FishPregenEnqueueDialog(
    bookId: String,
    bookTitle: String,
    epubUri: String,
    mediaId: Long,
    chapters: List<FishPregenChapterPickerEntry>,
    currentChapterIndex: Int,
    settings: ReaderThemeSettings,
    replaceRules: List<CompiledReplaceRule>,
    ttsFilters: List<CompiledReplaceRule>,
    loadChapterBlocks: suspend (chapterIndex: Int) -> List<EpubBlock>,
    onDismiss: () -> Unit,
    onEnqueued: (FishPregenJobRecord) -> Unit = {}
) {
    val context = LocalContext.current
    val coordinator = remember(context) { FishPregenCoordinator.getInstance(context) }
    val chunkFetcher = remember(context) { FishApiChunkFetcher.getInstance(context) }
    val cacheManager = remember(context) { TtsCacheManager.getInstance(context) }
    val pregenSnap by coordinator.uiState.collectAsState()

    val maxIndex = (chapters.size - 1).coerceAtLeast(0)
    val safeCurrentIdx = currentChapterIndex.coerceIn(0, maxIndex)
    val remainingFromCurrent = (chapters.size - safeCurrentIdx).coerceAtLeast(1)

    var selectedEngine by remember {
        mutableStateOf(
            if (settings.ttsEngine.equals("MODAL", ignoreCase = true)) {
                TtsCacheProvider.MODAL
            } else {
                TtsCacheProvider.FISH_API
            }
        )
    }
    var selectedScope by remember { mutableStateOf(FishPregenScope.CURRENT_CHAPTER) }
    var nextNCount by remember { mutableIntStateOf(5.coerceAtMost(remainingFromCurrent)) }
    var rangeStart by remember { mutableIntStateOf(safeCurrentIdx) }
    var rangeEnd by remember { mutableIntStateOf((safeCurrentIdx + 2).coerceAtMost(maxIndex)) }
    var options by remember { mutableStateOf(pregenSnap.defaultOptions) }

    var isEstimating by remember { mutableStateOf(true) }
    var scanProgressText by remember { mutableStateOf("Preparing estimate\u2026") }
    var configError by remember { mutableStateOf<String?>(null) }
    var preparedPlan by remember { mutableStateOf<FishPregenPreparedPlan?>(null) }
    var preparedModalPlan by remember { mutableStateOf<ModalPregenPreparedPlan?>(null) }
    var pendingEnqueueAfterNotifPerm by remember { mutableStateOf(false) }

    val params = remember(settings) { FishApiChunkFetcher.buildParamsOrNull(settings) }
    val modalParams = remember(settings) { ModalPregenParamsSnapshot.fromSettings(settings) }
    val safeVoiceDisplay = remember(settings.ttsFishApiVoiceDisplay, settings.ttsFishApiVoiceId) {
        FishPregenEstimator.sanitizeVoiceDisplay(
            rawDisplay = settings.ttsFishApiVoiceDisplay,
            rawReferenceId = settings.ttsFishApiVoiceId
        )
    }
    val safeModalVoiceDisplay = remember(settings.ttsModalVoiceName) {
        FishPregenEstimator.sanitizeVoiceDisplay(settings.ttsModalVoiceName, null)
    }

    val selectedIndices: List<Int> = remember(selectedScope, nextNCount, rangeStart, rangeEnd, safeCurrentIdx, maxIndex) {
        if (chapters.isEmpty()) emptyList()
        else when (selectedScope) {
            FishPregenScope.CURRENT_CHAPTER -> listOf(safeCurrentIdx)
            FishPregenScope.NEXT_N_CHAPTERS -> {
                val end = (safeCurrentIdx + nextNCount.coerceAtLeast(1) - 1).coerceAtMost(maxIndex)
                (safeCurrentIdx..end).toList()
            }
            FishPregenScope.CHAPTER_RANGE -> {
                val s = rangeStart.coerceIn(0, maxIndex)
                val e = rangeEnd.coerceIn(s, maxIndex)
                (s..e).toList()
            }
            FishPregenScope.WHOLE_BOOK -> (0..maxIndex).toList()
        }
    }

    val scopeLabel = remember(selectedScope, selectedIndices) {
        when {
            selectedIndices.isEmpty() -> "No chapters"
            selectedIndices.size == 1 -> "Ch. ${selectedIndices.first() + 1}"
            selectedScope == FishPregenScope.WHOLE_BOOK -> "Whole book (${selectedIndices.size} ch.)"
            else -> "Ch. ${selectedIndices.first() + 1}–${selectedIndices.last() + 1} (${selectedIndices.size} ch.)"
        }
    }

    LaunchedEffect(selectedEngine, selectedIndices, params, modalParams, replaceRules, ttsFilters, settings.ttsDivideBy) {
        isEstimating = true
        preparedPlan = null
        preparedModalPlan = null
        configError = null
        if (selectedIndices.isEmpty()) {
            configError = "No chapters available to pre-generate."
            isEstimating = false
            return@LaunchedEffect
        }
        try {
            val divideMode = TtsDivideMode.fromKey(settings.ttsDivideBy)
            if (selectedEngine == TtsCacheProvider.MODAL) {
                val (plan, err) = prepareModalPregenPlan(
                    context = context,
                    cacheManager = cacheManager,
                    bookId = bookId,
                    bookTitle = bookTitle,
                    epubUri = epubUri,
                    mediaId = mediaId,
                    scopeLabel = scopeLabel,
                    chapters = chapters,
                    selectedIndices = selectedIndices,
                    modalParams = modalParams,
                    divideMode = divideMode,
                    replaceRules = replaceRules,
                    ttsFilters = ttsFilters,
                    loadChapterBlocks = loadChapterBlocks,
                    onProgress = { scanProgressText = it }
                )
                preparedModalPlan = plan
                configError = err
            } else {
                val (plan, err) = prepareFishPregenPlan(
                    context = context,
                    chunkFetcher = chunkFetcher,
                    bookId = bookId,
                    bookTitle = bookTitle,
                    epubUri = epubUri,
                    mediaId = mediaId,
                    scopeLabel = scopeLabel,
                    safeVoiceDisplay = safeVoiceDisplay,
                    chapters = chapters,
                    selectedIndices = selectedIndices,
                    params = params,
                    divideMode = divideMode,
                    replaceRules = replaceRules,
                    ttsFilters = ttsFilters,
                    loadChapterBlocks = loadChapterBlocks,
                    onProgress = { scanProgressText = it }
                )
                preparedPlan = plan
                configError = err
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            configError = e.message ?: "Could not prepare chapters for pre-generation."
        } finally {
            isEstimating = false
        }
    }

    fun submitEnqueue() {
        if (selectedEngine == TtsCacheProvider.MODAL) {
            val modalPlan = preparedModalPlan ?: return
            val res = coordinator.enqueueModalJob(
                plan = modalPlan,
                options = options,
                confirmedUncachedWindows = modalPlan.estimate.uncachedWindows
            )
            res.onSuccess { job ->
                val msg = if (modalPlan.estimate.allAlreadyCached) {
                    "All batches already cached \u2014 pinning offline audio\u2026"
                } else {
                    "Queued ${modalPlan.scopeLabel} for Modal Fish generation"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                onEnqueued(job)
                onDismiss()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "Could not queue Modal generation", Toast.LENGTH_LONG).show()
            }
            return
        }
        val plan = preparedPlan ?: return
        val res = coordinator.enqueueJob(
            plan = plan,
            options = options,
            confirmedUncachedChunks = plan.estimate.uncachedChunks
        )
        res.onSuccess { job ->
            val msg = if (plan.estimate.allAlreadyCached) {
                "All chunks already cached \u2014 pinning audio\u2026"
            } else {
                "Queued ${plan.scopeLabel} for background generation"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            onEnqueued(job)
            onDismiss()
        }.onFailure { err ->
            Toast.makeText(context, err.message ?: "Could not queue background generation", Toast.LENGTH_LONG).show()
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        coordinator.refreshUiState()
        if (!granted) {
            Toast.makeText(
                context,
                "Notifications denied — generation will still run; view progress in TTS Audio Cache",
                Toast.LENGTH_LONG
            ).show()
        }
        if (pendingEnqueueAfterNotifPerm) {
            pendingEnqueueAfterNotifPerm = false
            submitEnqueue()
        }
    }

    fun onConfirmClick() {
        val hasPlan = if (selectedEngine == TtsCacheProvider.MODAL) preparedModalPlan != null else preparedPlan != null
        if (!hasPlan || isEstimating) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !FishPregenBatteryHelper.areNotificationsAllowed(context)
        ) {
            pendingEnqueueAfterNotifPerm = true
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            submitEnqueue()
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
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedEngine == TtsCacheProvider.MODAL) {
                            "Pre-generate Modal Audio"
                        } else {
                            "Pre-generate Fish Audio"
                        },
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = bookTitle,
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(key = "engine_section") {
                    SectionLabel("VOICE ENGINE")
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ScopeOptionRow(
                            title = "Fish Audio",
                            subtitle = safeVoiceDisplay,
                            selected = selectedEngine == TtsCacheProvider.FISH_API,
                            onClick = { selectedEngine = TtsCacheProvider.FISH_API }
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        ScopeOptionRow(
                            title = "Modal Fish (S2 Pro)",
                            subtitle = if (modalParams.voiceName.isBlank()) "No voice selected" else safeModalVoiceDisplay,
                            selected = selectedEngine == TtsCacheProvider.MODAL,
                            onClick = { selectedEngine = TtsCacheProvider.MODAL }
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    }
                }

                item(key = "scope_header") {
                    SectionLabel("CHAPTER SCOPE")
                }

                item(key = "scope_options") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ScopeOptionRow(
                            title = "Current chapter",
                            subtitle = chapters.getOrNull(safeCurrentIdx)?.title ?: "Chapter ${safeCurrentIdx + 1}",
                            selected = selectedScope == FishPregenScope.CURRENT_CHAPTER,
                            onClick = { selectedScope = FishPregenScope.CURRENT_CHAPTER }
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                        ScopeOptionRow(
                            title = "Next $nextNCount chapter${if (nextNCount == 1) "" else "s"}",
                            subtitle = "Starting from Ch. ${safeCurrentIdx + 1}",
                            selected = selectedScope == FishPregenScope.NEXT_N_CHAPTERS,
                            onClick = { selectedScope = FishPregenScope.NEXT_N_CHAPTERS },
                            trailing = if (selectedScope == FishPregenScope.NEXT_N_CHAPTERS && remainingFromCurrent > 1) {
                                {
                                    CompactStepper(
                                        value = nextNCount,
                                        minValue = 1,
                                        maxValue = remainingFromCurrent,
                                        onChange = { nextNCount = it }
                                    )
                                }
                            } else null
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                        ScopeOptionRow(
                            title = "Selected range",
                            subtitle = "Ch. ${rangeStart + 1} to Ch. ${rangeEnd + 1}",
                            selected = selectedScope == FishPregenScope.CHAPTER_RANGE,
                            onClick = { selectedScope = FishPregenScope.CHAPTER_RANGE }
                        )
                        if (selectedScope == FishPregenScope.CHAPTER_RANGE && chapters.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("From", color = Color.White.copy(alpha = 0.65f), fontSize = 12.5.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    CompactStepper(
                                        value = rangeStart + 1,
                                        minValue = 1,
                                        maxValue = maxIndex + 1,
                                        onChange = { newFrom ->
                                            rangeStart = (newFrom - 1).coerceIn(0, maxIndex)
                                            if (rangeEnd < rangeStart) rangeEnd = rangeStart
                                        }
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("To", color = Color.White.copy(alpha = 0.65f), fontSize = 12.5.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    CompactStepper(
                                        value = rangeEnd + 1,
                                        minValue = rangeStart + 1,
                                        maxValue = maxIndex + 1,
                                        onChange = { newTo ->
                                            rangeEnd = (newTo - 1).coerceIn(rangeStart, maxIndex)
                                        }
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                        ScopeOptionRow(
                            title = "Whole book",
                            subtitle = "${chapters.size} chapter${if (chapters.size == 1) "" else "s"}",
                            selected = selectedScope == FishPregenScope.WHOLE_BOOK,
                            onClick = { selectedScope = FishPregenScope.WHOLE_BOOK }
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    }
                }

                item(key = "estimate_section") {
                    SectionLabel("ESTIMATE & CONFIRMATION")
                    if (isEstimating) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = AccentGold,
                                strokeWidth = 2.dp
                            )
                            Text(scanProgressText, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp)
                        }
                    } else if (configError != null) {
                        Text(
                            text = configError!!,
                            color = Color(0xFFFF8A80),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    } else if (selectedEngine == TtsCacheProvider.MODAL) {
                        val modalPlan = preparedModalPlan
                        if (modalPlan != null) {
                            ModalPregenEstimateRows(
                                voiceDisplay = safeModalVoiceDisplay,
                                plan = modalPlan
                            )
                        }
                    } else {
                        val plan = preparedPlan
                        if (plan != null) {
                            val est = plan.estimate
                            val numFmt = remember { NumberFormat.getIntegerInstance() }
                            EstimateMetricRow(
                                label = "Voice & model",
                                value = "$safeVoiceDisplay · ${est.modelLabel} · ${FishApiChunkFetcher.fishSettingsSummary(plan.params)}"
                            )
                            EstimateMetricRow(
                                label = "Scope",
                                value = "${est.chapterCount} ch. · ${est.totalChunks} chunks"
                            )
                            EstimateMetricRow(
                                label = "Already cached",
                                value = "${est.cachedChunks} chunks (skipped, $0.00)",
                                valueColor = if (est.cachedChunks > 0) Color(0xFF81C784) else Color.White.copy(alpha = 0.65f)
                            )
                            EstimateMetricRow(
                                label = "To generate",
                                value = "${est.uncachedChunks} chunks · ${numFmt.format(est.uncachedChars)} chars (${TtsCacheSnapshotBuilder.formatBytes(est.uncachedUtf8Bytes)} text)"
                            )
                            EstimateMetricRow(
                                label = "Estimated storage",
                                value = if (est.uncachedChunks == 0) "0 B new" else "~${TtsCacheSnapshotBuilder.formatBytes(est.estimatedStorageBytes)} (${TtsCacheSnapshotBuilder.formatDuration(est.estimatedDurationMs)})"
                            )
                            EstimateMetricRow(
                                label = "Estimated cost",
                                value = est.formattedCostSummary(),
                                valueColor = if (!est.isFreeTier && est.uncachedChunks > 0) AccentGold else Color(0xFF81C784)
                            )
                            Text(
                                text = est.pricingNote,
                                color = Color.White.copy(alpha = 0.56f),
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                }

                item(key = "options_section") {
                    SectionLabel("BACKGROUND OPTIONS")
                    OptionToggleRow(
                        title = "Pin completed audio",
                        subtitle = "Stores finished chunks in protected storage so clearing cache or LRU limits won't erase them",
                        checked = options.pinCompletedAudio,
                        onCheckedChange = { options = options.copy(pinCompletedAudio = it) }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    OptionToggleRow(
                        title = "Wi-Fi only",
                        subtitle = "Pauses automatically on metered mobile data and resumes on Wi-Fi",
                        checked = options.wifiOnly,
                        onCheckedChange = { options = options.copy(wifiOnly = it) }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    OptionToggleRow(
                        title = "Charging only",
                        subtitle = "Runs only while plugged in; pauses automatically when unplugged",
                        checked = options.chargingOnly,
                        onCheckedChange = { options = options.copy(chargingOnly = it) }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    Text(
                        text = "Runs in a background foreground service so leaving the reader or turning the screen off won't stop generation. Live playback always takes priority and shares cached chunks.",
                        color = Color.White.copy(alpha = 0.54f),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.72f))
                }
                Spacer(modifier = Modifier.width(8.dp))
                val plan = preparedPlan
                val modalPlan = preparedModalPlan
                val canConfirm = !isEstimating && configError == null &&
                    (if (selectedEngine == TtsCacheProvider.MODAL) modalPlan != null else plan != null)
                val actionLabel = when {
                    isEstimating -> "Estimating\u2026"
                    selectedEngine == TtsCacheProvider.MODAL -> when {
                        modalPlan?.estimate?.allAlreadyCached == true ->
                            if (options.pinCompletedAudio) "Pin Cached Audio" else "Already Cached"
                        else -> "Wake GPU & Generate"
                    }
                    plan?.estimate?.allAlreadyCached == true -> if (options.pinCompletedAudio) "Pin Cached Audio" else "Already Cached"
                    plan?.estimate?.isFreeTier == false -> "Confirm & Generate (${plan.estimate.formattedCostSummary()})"
                    else -> "Confirm & Generate"
                }
                TextButton(
                    enabled = canConfirm,
                    onClick = { onConfirmClick() }
                ) {
                    Text(
                        text = actionLabel,
                        color = if (canConfirm) AccentGold else Color.White.copy(alpha = 0.35f),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun ModalPregenEstimateRows(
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
private fun SectionLabel(text: String) {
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
private fun ScopeOptionRow(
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
private fun CompactStepper(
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
            text = "−",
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
private fun EstimateMetricRow(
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
private fun OptionToggleRow(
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

private suspend fun prepareModalPregenPlan(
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
    onProgress: (String) -> Unit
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
            ?: ModalTtsProtocol.validateApiKey(ModalTtsProtocol.sanitizeApiKey(modalCfg.apiKey))
            ?: ModalTtsProtocol.validateVoiceName(modalParams.voiceName)
        if (err != null) return null to err
    }
    return builtModal to null
}

private suspend fun prepareFishPregenPlan(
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
    onProgress: (String) -> Unit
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
            val cfg = FishApiConfigStore(context.applicationContext).load()
            val cleanKey = FishApiProtocol.sanitizeApiKey(cfg.apiKey)
            FishApiProtocol.validateApiKey(cleanKey)
                ?: if (params.referenceId.isNotEmpty()) FishApiProtocol.validateReferenceId(params.referenceId) else null
        }
        if (validationErr != null) return null to validationErr
    }
    return built to null
}
