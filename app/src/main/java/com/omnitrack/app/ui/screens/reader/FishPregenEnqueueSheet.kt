package com.omnitrack.app.ui.screens.reader

import android.Manifest
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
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
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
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
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.tts.FishApiChunkFetcher
import com.omnitrack.app.data.reader.tts.FishApiModelOption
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
    val palette = rememberTtsMenuPalette()
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val liveSettings by app.preferenceManager.readerThemeSettings.collectAsState(initial = settings)
    val coordinator = remember(context) { FishPregenCoordinator.getInstance(context) }
    val chunkFetcher = remember(context) { FishApiChunkFetcher.getInstance(context) }
    val cacheManager = remember(context) { TtsCacheManager.getInstance(context) }
    val vmStore = remember(context) { VmTtsConfigStore(context) }
    val vmClient = remember { VmTtsClient() }
    val pregenSnap by coordinator.uiState.collectAsState()
    var vmConfig by remember { mutableStateOf(com.omnitrack.app.data.reader.tts.VmTtsLocalConfig()) }
    var useVmWorker by remember { mutableStateOf(false) }
    var isSubmittingToVm by remember { mutableStateOf(false) }
    var showVmSettings by remember { mutableStateOf(false) }
    var showTocRangePicker by remember { mutableStateOf(false) }
    var showVoicesAndEngine by remember { mutableStateOf(false) }
    var showPaidLargeConfirm by remember { mutableStateOf(false) }
    var customTocIndices by remember { mutableStateOf<List<Int>>(emptyList()) }

    LaunchedEffect(Unit) {
        vmConfig = vmStore.loadAsync()
    }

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

    val params = remember(liveSettings) { FishApiChunkFetcher.buildParamsOrNull(liveSettings) }
    val modalParams = remember(liveSettings) { ModalPregenParamsSnapshot.fromSettings(liveSettings) }
    val safeVoiceDisplay = remember(liveSettings.ttsFishApiVoiceDisplay, liveSettings.ttsFishApiVoiceId) {
        TtsEngineDisplayNames.sanitizedFishVoice(liveSettings)
    }
    val safeModalVoiceDisplay = remember(liveSettings.ttsModalVoiceName) {
        TtsEngineDisplayNames.sanitizedModalVoice(liveSettings)
    }

    val selectedIndices: List<Int> = remember(selectedScope, nextNCount, rangeStart, rangeEnd, customTocIndices, safeCurrentIdx, maxIndex) {
        if (chapters.isEmpty()) emptyList()
        else when (selectedScope) {
            FishPregenScope.CURRENT_CHAPTER -> listOf(safeCurrentIdx)
            FishPregenScope.NEXT_N_CHAPTERS -> {
                val end = (safeCurrentIdx + nextNCount.coerceAtLeast(1) - 1).coerceAtMost(maxIndex)
                (safeCurrentIdx..end).toList()
            }
            FishPregenScope.CHAPTER_RANGE -> {
                if (customTocIndices.isNotEmpty()) {
                    customTocIndices.filter { it in 0..maxIndex }.distinct().sorted()
                } else {
                    val s = rangeStart.coerceIn(0, maxIndex)
                    val e = rangeEnd.coerceIn(s, maxIndex)
                    (s..e).toList()
                }
            }
            FishPregenScope.WHOLE_BOOK -> (0..maxIndex).toList()
        }
    }

    val scopeLabel = remember(selectedScope, selectedIndices, chapters) {
        TtsTocSelectionHelpers.formatScopeLabel(
            chapters = chapters,
            selectedIndices = selectedIndices,
            isWholeBook = selectedScope == FishPregenScope.WHOLE_BOOK
        )
    }

    val chapterBlocksCache = remember(epubUri) { java.util.concurrent.ConcurrentHashMap<Int, List<EpubBlock>>() }
    var lastPlanSignature by remember { mutableStateOf("") }
    LaunchedEffect(selectedEngine, selectedIndices, params, modalParams, replaceRules, ttsFilters, liveSettings.ttsDivideBy, useVmWorker) {
        // Gentle debounce when stepping Next-N chapters so rapid +/- taps don't restart estimation repeatedly
        if (selectedScope == FishPregenScope.NEXT_N_CHAPTERS && (preparedPlan != null || preparedModalPlan != null)) {
            kotlinx.coroutines.delay(320L)
        }
        val sig = "$selectedEngine|${selectedIndices.hashCode()}|$params|$modalParams|${liveSettings.ttsDivideBy}"
        val keepExistingVisible = preparedPlan != null || preparedModalPlan != null
        val targetOnlyChanged = sig == lastPlanSignature && keepExistingVisible
        lastPlanSignature = sig
        isEstimating = true
        if (!keepExistingVisible && !targetOnlyChanged) {
            preparedPlan = null
            preparedModalPlan = null
        }
        configError = null
        if (selectedIndices.isEmpty()) {
            configError = "No chapters available to pre-generate."
            isEstimating = false
            return@LaunchedEffect
        }
        try {
            val divideMode = TtsDivideMode.fromKey(liveSettings.ttsDivideBy)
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
                    onProgress = { scanProgressText = it }, skipPhoneApiKeyCheck = useVmWorker, chapterBlocksCache = chapterBlocksCache
                )
                preparedModalPlan = plan; configError = err
            } else {
                val (plan, err) = prepareFishPregenPlan(
                    context = context, chunkFetcher = chunkFetcher, bookId = bookId, bookTitle = bookTitle,
                    epubUri = epubUri, mediaId = mediaId, scopeLabel = scopeLabel, safeVoiceDisplay = safeVoiceDisplay,
                    chapters = chapters, selectedIndices = selectedIndices, params = params, divideMode = divideMode,
                    replaceRules = replaceRules, ttsFilters = ttsFilters, loadChapterBlocks = loadChapterBlocks,
                    onProgress = { scanProgressText = it }, skipPhoneApiKeyCheck = useVmWorker, chapterBlocksCache = chapterBlocksCache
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
                    vmCfg = vmStore.loadAsync(),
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
                    "Queued ${modalPlan.scopeLabel} for Modal generation"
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
        val paidFish = selectedEngine == TtsCacheProvider.FISH_API &&
            preparedPlan?.estimate?.let { !it.isFreeTier && it.uncachedChunks > 0 && it.chapterCount > 1 } == true
        if (paidFish && !showPaidLargeConfirm) {
            showPaidLargeConfirm = true
            return
        }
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
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = bookTitle,
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { showVoicesAndEngine = true }) {
                    Icon(Icons.Filled.Tune, contentDescription = "Voices & Engine settings", tint = palette.accent)
                }
            }
            HorizontalDivider(color = palette.dividerStrong)

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(key = "engine_section") {
                    SectionLabel("VOICE ENGINE & MODEL")
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val activeFishModel = FishApiModelOption.resolveOrDefault(liveSettings.ttsFishApiModel)
                        ScopeOptionRow(
                            title = "Fish API",
                            subtitle = "$safeVoiceDisplay · ${activeFishModel.label} (${if (activeFishModel.isFreeTier) "Free" else activeFishModel.priceHint})",
                            selected = selectedEngine == TtsCacheProvider.FISH_API,
                            onClick = { selectedEngine = TtsCacheProvider.FISH_API }
                        )
                        if (selectedEngine == TtsCacheProvider.FISH_API) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FishApiModelOption.entries.forEach { opt ->
                                    val sel = activeFishModel == opt
                                    Text(
                                        text = if (opt.isFreeTier) "S3 Free" else opt.label.removePrefix("Fish "),
                                        color = if (sel) palette.accent else palette.textMuted,
                                        fontSize = 12.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier
                                            .clickable {
                                                scope.launch {
                                                    app.preferenceManager.setReaderThemeSettings(
                                                        liveSettings.copy(ttsEngine = "FISH_API", ttsFishApiModel = opt.id)
                                                    )
                                                }
                                            }
                                            .padding(vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = palette.divider)
                        ScopeOptionRow(
                            title = "Modal (S2 Pro)",
                            subtitle = if (modalParams.voiceName.isBlank()) "No voice selected" else safeModalVoiceDisplay,
                            selected = selectedEngine == TtsCacheProvider.MODAL,
                            onClick = { selectedEngine = TtsCacheProvider.MODAL }
                        )
                        HorizontalDivider(color = palette.divider)
                        ScopeOptionRow(
                            title = "All Voice & Engine Settings",
                            subtitle = "Change voice, API key, bitrate, tuning, or server URL",
                            selected = false,
                            onClick = { showVoicesAndEngine = true }
                        )
                        HorizontalDivider(color = palette.dividerStrong)
                    }
                    SectionLabel("RUN LOCATION")
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ScopeOptionRow(
                            title = "This Phone",
                            subtitle = "Runs in background service on this device",
                            selected = !useVmWorker,
                            onClick = { useVmWorker = false }
                        )
                        HorizontalDivider(color = palette.divider)
                        ScopeOptionRow(
                            title = "Remote VM Worker",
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
                        HorizontalDivider(color = palette.dividerStrong)
                    }
                }

                item(key = "scope_header") {
                    SectionLabel("CHAPTER SCOPE")
                }

                item(key = "scope_options") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val currentTocTitle = TtsTocSelectionHelpers.cleanChapterTitle(
                            chapters.getOrNull(safeCurrentIdx),
                            safeCurrentIdx
                        )
                        ScopeOptionRow(
                            title = "Current chapter",
                            subtitle = currentTocTitle,
                            selected = selectedScope == FishPregenScope.CURRENT_CHAPTER,
                            onClick = { selectedScope = FishPregenScope.CURRENT_CHAPTER }
                        )
                        HorizontalDivider(color = palette.divider)

                        ScopeOptionRow(
                            title = "Next $nextNCount chapter${if (nextNCount == 1) "" else "s"}",
                            subtitle = "Starting from $currentTocTitle",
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
                        HorizontalDivider(color = palette.divider)

                        val customRangeSubtitle = if (selectedScope == FishPregenScope.CHAPTER_RANGE) {
                            scopeLabel
                        } else {
                            "Pick individual chapters or hold to select ranges from TOC"
                        }
                        ScopeOptionRow(
                            title = "Select from TOC (Range / Skip)",
                            subtitle = customRangeSubtitle,
                            selected = selectedScope == FishPregenScope.CHAPTER_RANGE,
                            onClick = {
                                selectedScope = FishPregenScope.CHAPTER_RANGE
                                showTocRangePicker = true
                            },
                            trailing = {
                                TextButton(onClick = {
                                    selectedScope = FishPregenScope.CHAPTER_RANGE
                                    showTocRangePicker = true
                                }) {
                                    Text("Open TOC", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        )
                        HorizontalDivider(color = palette.divider)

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
                    Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SectionLabel("ESTIMATE & CONFIRMATION")
                        if (isEstimating && (preparedPlan != null || preparedModalPlan != null)) {
                            Text(scanProgressText, color = AccentGold, fontSize = 11.sp)
                        }
                    }
                    val hasExistingPlan = if (selectedEngine == TtsCacheProvider.MODAL) preparedModalPlan != null else preparedPlan != null
                    if (isEstimating && !hasExistingPlan) {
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
                }

                item(key = "options_section") {
                    Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                    SectionLabel(if (useVmWorker) "REMOTE VM OPTIONS" else "BACKGROUND OPTIONS")
                    OptionToggleRow(
                        title = "Pin completed audio",
                        subtitle = "Stores finished chunks in protected storage so clearing cache or LRU limits won't erase them",
                        checked = options.pinCompletedAudio,
                        onCheckedChange = { options = options.copy(pinCompletedAudio = it) }
                    )
                    if (!useVmWorker) {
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
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    Text(
                        text = if (useVmWorker) {
                            "Generates off-phone on your Remote VM worker while the app is closed or locked, then imports into this phone's audio cache according to your VM download policy."
                        } else {
                            "Runs in a background foreground service so leaving the reader or turning the screen off won't stop generation. Live playback always takes priority and shares cached chunks."
                        },
                        color = Color.White.copy(alpha = 0.54f),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                    }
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
            onSaved = { scope.launch { vmConfig = vmStore.loadAsync(); if (vmConfig.isConfigured) useVmWorker = true } }
        )
    }

    if (showTocRangePicker) {
        TtsTocChapterPickerDialog(
            bookTitle = bookTitle, chapters = chapters, currentChapterIndex = safeCurrentIdx,
            initialSelectedIndices = selectedIndices.toSet(), onDismiss = { showTocRangePicker = false },
            onConfirm = { picked -> customTocIndices = picked; selectedScope = FishPregenScope.CHAPTER_RANGE; showTocRangePicker = false }
        )
    }

    if (showVoicesAndEngine) {
        ReaderTtsVoicePickerDialog(
            coverModel = null, settings = liveSettings,
            onUpdateSettings = { next -> scope.launch { app.preferenceManager.setReaderThemeSettings(next) } },
            onOpenSystemTtsSettings = { openAndroidTtsSettings(context) }, onDismiss = { showVoicesAndEngine = false }
        )
    }

    if (showPaidLargeConfirm) {
        val est = preparedPlan?.estimate
        AlertDialog(
            onDismissRequest = { showPaidLargeConfirm = false },
            containerColor = palette.surface,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Confirm Paid Fish Generation?") },
            text = {
                Text(
                    text = "You selected paid model ${est?.modelLabel ?: ""} across ${est?.chapterCount ?: 0} chapters (${est?.formattedCostSummary() ?: ""}). Switch to S3 Pro Free for \$0.00, or confirm to spend from your Fish Audio balance.",
                    fontSize = 13.sp, lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showPaidLargeConfirm = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !FishPregenBatteryHelper.areNotificationsAllowed(context)) {
                        pendingEnqueueAfterNotifPerm = true; notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else submitEnqueue()
                }) { Text("Confirm Paid Spend", color = palette.danger, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showPaidLargeConfirm = false }) { Text("Cancel", color = palette.textSecondary) } }
        )
    }
}
