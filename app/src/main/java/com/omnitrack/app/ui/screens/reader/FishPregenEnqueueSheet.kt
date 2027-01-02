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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.omnitrack.app.data.reader.tts.FishPregenBatteryHelper
import com.omnitrack.app.data.reader.tts.FishPregenCoordinator
import com.omnitrack.app.data.reader.tts.FishPregenEstimator
import com.omnitrack.app.data.reader.tts.FishPregenJobRecord
import com.omnitrack.app.data.reader.tts.FishPregenPreparedPlan
import com.omnitrack.app.data.reader.tts.FishPregenScope
import com.omnitrack.app.data.reader.tts.ModalPregenParamsSnapshot
import com.omnitrack.app.data.reader.tts.ModalPregenPreparedPlan
import com.omnitrack.app.data.reader.tts.TtsCacheManager
import com.omnitrack.app.data.reader.tts.TtsCacheProvider
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.TtsDivideMode
import com.omnitrack.app.data.reader.tts.VmTtsClient
import com.omnitrack.app.data.reader.tts.VmTtsConfigStore
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    val scope = rememberCoroutineScope()
    val coordinator = remember(context) { FishPregenCoordinator.getInstance(context) }
    val chunkFetcher = remember(context) { FishApiChunkFetcher.getInstance(context) }
    val cacheManager = remember(context) { TtsCacheManager.getInstance(context) }
    val vmStore = remember(context) { VmTtsConfigStore(context) }
    val vmClient = remember { VmTtsClient() }
    val pregenSnap by coordinator.uiState.collectAsState()
    var vmConfig by remember { mutableStateOf(vmStore.load()) }
    var useVmWorker by remember { mutableStateOf(false) }
    var isSubmittingToVm by remember { mutableStateOf(false) }
    var showVmSettings by remember { mutableStateOf(false) }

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

    LaunchedEffect(selectedEngine, selectedIndices, params, modalParams, replaceRules, ttsFilters, settings.ttsDivideBy, useVmWorker) {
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
                    onProgress = { scanProgressText = it },
                    skipPhoneApiKeyCheck = useVmWorker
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
                    onProgress = { scanProgressText = it },
                    skipPhoneApiKeyCheck = useVmWorker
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
        if (useVmWorker) {
            if (isSubmittingToVm) return
            scope.launch {
                isSubmittingToVm = true
                val res = submitSingleBookPlanToVm(
                    context = context,
                    vmCfg = vmStore.load(),
                    client = vmClient,
                    options = options,
                    fishPlan = if (selectedEngine == TtsCacheProvider.FISH_API) preparedPlan else null,
                    modalPlan = if (selectedEngine == TtsCacheProvider.MODAL) preparedModalPlan else null,
                    cacheManager = cacheManager
                )
                isSubmittingToVm = false
                res.onSuccess {
                    Toast.makeText(context, "Queued on VM worker — view progress in TTS Audio Cache", Toast.LENGTH_LONG).show()
                    onDismiss()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Could not queue on VM worker", Toast.LENGTH_LONG).show()
                }
            }
            return
        }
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
                    SectionLabel("RUN LOCATION")
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ScopeOptionRow(
                            title = "This Phone",
                            subtitle = "Runs in background service on this device",
                            selected = !useVmWorker,
                            onClick = { useVmWorker = false }
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        ScopeOptionRow(
                            title = "Oracle VM Worker",
                            subtitle = if (vmConfig.isConfigured) {
                                "Generates off-phone while app is closed or offline"
                            } else {
                                "Tap to configure your self-hosted VM worker URL & token"
                            },
                            selected = useVmWorker,
                            onClick = {
                                if (vmConfig.isConfigured) useVmWorker = true
                                else showVmSettings = true
                            }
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
                val canConfirm = !isEstimating && !isSubmittingToVm && configError == null &&
                    (if (selectedEngine == TtsCacheProvider.MODAL) modalPlan != null else plan != null)
                val targetSuffix = if (useVmWorker) " on VM" else ""
                val actionLabel = when {
                    isSubmittingToVm -> "Submitting\u2026"
                    isEstimating -> "Estimating\u2026"
                    selectedEngine == TtsCacheProvider.MODAL -> when {
                        modalPlan?.estimate?.allAlreadyCached == true ->
                            if (options.pinCompletedAudio) "Pin Cached Audio" else "Already Cached"
                        else -> "Wake GPU & Generate$targetSuffix"
                    }
                    plan?.estimate?.allAlreadyCached == true -> if (options.pinCompletedAudio) "Pin Cached Audio" else "Already Cached"
                    plan?.estimate?.isFreeTier == false -> "Confirm & Generate$targetSuffix (${plan.estimate.formattedCostSummary()})"
                    else -> "Confirm & Generate$targetSuffix"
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

    if (showVmSettings) {
        VmTtsSettingsDialog(
            onDismiss = { showVmSettings = false },
            onSaved = {
                vmConfig = vmStore.load()
                if (vmConfig.isConfigured) useVmWorker = true
            }
        )
    }
}
