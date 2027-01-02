package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.EpubSessionOpener
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.tts.FishApiChunkFetcher
import com.omnitrack.app.data.reader.tts.FishApiChunkPlanner
import com.omnitrack.app.data.reader.tts.FishPregenEstimator
import com.omnitrack.app.data.reader.tts.FishPregenPlannedChapterInput
import com.omnitrack.app.data.reader.tts.ModalPregenEstimator
import com.omnitrack.app.data.reader.tts.ModalPregenParamsSnapshot
import com.omnitrack.app.data.reader.tts.ModalPregenPlannedChapterInput
import com.omnitrack.app.data.reader.tts.ModalTtsBatchPlanner
import com.omnitrack.app.data.reader.tts.ModalTtsConfigStore
import com.omnitrack.app.data.reader.tts.ReaderTtsSegmenter
import com.omnitrack.app.data.reader.tts.TtsCacheManager
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.TtsDivideMode
import com.omnitrack.app.data.reader.tts.TtsPlaybackContext
import com.omnitrack.app.data.reader.tts.VmTtsBookSubmission
import com.omnitrack.app.data.reader.tts.VmTtsClient
import com.omnitrack.app.data.reader.tts.VmTtsConfigStore
import com.omnitrack.app.data.reader.tts.VmTtsConfirmationPayload
import com.omnitrack.app.data.reader.tts.VmTtsCreateBatchRequest
import com.omnitrack.app.data.reader.tts.VmTtsDownloadOptions
import com.omnitrack.app.data.reader.tts.VmTtsEngine
import com.omnitrack.app.data.reader.tts.VmTtsPayloadBuilder
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class MultiBookScopeOption(val label: String) {
    WHOLE_BOOK("Whole book"),
    NEXT_5("Next 5 ch."),
    CURRENT_CH("Current ch.")
}

private data class PreparedMultiBookBatch(
    val engine: VmTtsEngine,
    val books: List<VmTtsBookSubmission>,
    val totalChapters: Int,
    val totalUnits: Int,
    val cachedOnPhoneCount: Int,
    val alreadyOnVmCount: Int,
    val uncachedToGenerateCount: Int,
    val uncachedUtf8Bytes: Long,
    val estimatedCostUsd: Double,
    val vmFreeBytes: Long
)

/**
 * Pure AMOLED borderless multi-book selection & confirmation sheet for submitting one or more
 * local EPUB books to the user's Oracle VM worker (Fish Audio or Modal Fish).
 */
@Composable
fun VmTtsMultiBookEnqueueDialog(
    onDismiss: () -> Unit,
    onSubmitted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val vmStore = remember(context) { VmTtsConfigStore(context) }
    val modalStore = remember(context) { ModalTtsConfigStore(context) }
    val cacheManager = remember(context) { TtsCacheManager.getInstance(context) }
    val client = remember { VmTtsClient() }

    var epubs by remember { mutableStateOf<List<LocalEpubFileEntity>>(emptyList()) }
    var readerSettings by remember { mutableStateOf(ReaderThemeSettings()) }
    var selectedEngine by remember { mutableStateOf(VmTtsEngine.FISH_API) }
    var pinCompleted by remember { mutableStateOf(vmStore.load().defaultPinCompletedAudio) }
    val selectedUris = remember { mutableStateMapOf<String, MultiBookScopeOption>() }

    var isEstimating by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var prepared by remember { mutableStateOf<PreparedMultiBookBatch?>(null) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val all = app.repository.getAllLocalEpubsOnce().sortedByDescending { it.readerLastOpenedMs }
            val cfg = app.preferenceManager.readerThemeSettings.first()
            withContext(Dispatchers.Main) {
                epubs = all
                readerSettings = cfg
            }
        }
    }

    fun runEstimate() {
        val vmCfg = vmStore.load()
        if (!vmCfg.isConfigured) {
            errorText = "Configure your VM Worker URL and token first."
            return
        }
        val chosen = epubs.filter { it.uri in selectedUris }
        if (chosen.isEmpty()) {
            errorText = "Select at least one book."
            return
        }
        scope.launch {
            isEstimating = true
            errorText = null
            prepared = null
            statusText = "Planning ${chosen.size} book(s) & checking phone + VM cache\u2026"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val divideMode = TtsDivideMode.fromKey(readerSettings.ttsDivideBy)
                    val submissions = ArrayList<VmTtsBookSubmission>(chosen.size)
                    val allKeys = LinkedHashSet<String>()
                    val phoneCachedKeys = HashSet<String>()
                    var totalChapters = 0
                    var totalUnits = 0
                    var totalUncachedBytes = 0L
                    var totalCost = 0.0

                    val fishParams = FishApiChunkFetcher.buildParamsOrNull(readerSettings)
                    val modalParams = ModalPregenParamsSnapshot.fromSettings(readerSettings)
                    val modalUrl = modalStore.load().ttsUrl

                    if (selectedEngine == VmTtsEngine.FISH_API && fishParams == null) {
                        error("Select a supported Fish Audio model in Read Aloud settings first.")
                    }
                    if (selectedEngine == VmTtsEngine.MODAL_FISH && (modalUrl.isBlank() || modalParams.voiceName.isBlank())) {
                        error("Configure Modal Fish URL and voice in Read Aloud settings first.")
                    }
                    val health = client.getHealth(vmCfg.baseUrl, vmCfg.bearerToken)
                    if (selectedEngine == VmTtsEngine.FISH_API && !health.engines.fishApi.configured) {
                        error("Fish API key is not configured on your VM worker yet.")
                    }
                    if (selectedEngine == VmTtsEngine.MODAL_FISH) {
                        if (!health.engines.modalFish.configured) {
                            error("Modal Fish is not configured on your VM worker yet.")
                        }
                        val phoneFp = VmTtsPayloadBuilder.modalServiceFingerprint(modalUrl)
                        if (phoneFp.isNotBlank() && health.modalServiceFingerprint.isNotBlank() && phoneFp != health.modalServiceFingerprint) {
                            error("Phone and VM point to different Modal endpoints — Modal cache keys would not match.")
                        }
                    }

                    val globalReplace = app.repository.getReaderReplaceRulesForScopeOnce(ReaderTextReplacer.GLOBAL_SCOPE, false)
                    val globalTts = app.repository.getReaderReplaceRulesForScopeOnce(ReaderTextReplacer.GLOBAL_SCOPE, true)

                    for (epub in chosen) {
                        val bookScope = selectedUris[epub.uri] ?: MultiBookScopeOption.WHOLE_BOOK
                        val bookRuleKey = ReaderTextReplacer.normalizeBookRuleKey(epub.fileName)
                        val compiledReplace = ReaderTextReplacer.compile(
                            app.repository.getReaderReplaceRulesForScopeOnce(bookRuleKey, false) + globalReplace
                        )
                        val compiledTts = ReaderTextReplacer.compile(
                            app.repository.getReaderReplaceRulesForScopeOnce(bookRuleKey, true) + globalTts
                        )
                        EpubSessionOpener.openSession(context, epub.uri).use { session ->
                            if (session.chapters.isEmpty()) return@use
                            val startCh = epub.readerChapterIndex.coerceIn(0, session.chapters.lastIndex)
                            val chRange = when (bookScope) {
                                MultiBookScopeOption.WHOLE_BOOK -> session.chapters.indices
                                MultiBookScopeOption.NEXT_5 -> startCh..(startCh + 4).coerceAtMost(session.chapters.lastIndex)
                                MultiBookScopeOption.CURRENT_CH -> startCh..startCh
                            }
                            val resolvedTitle = epub.displayTitle.ifBlank { session.title }
                            val stableBookId = TtsPlaybackContext.create(
                                mediaId = epub.mediaId,
                                epubUri = epub.uri,
                                mediaTitle = resolvedTitle,
                                sessionTitle = session.title,
                                chapterIndex = startCh,
                                chapterHref = null,
                                chapterTitle = null
                            ).bookId

                            if (selectedEngine == VmTtsEngine.FISH_API) {
                                val p = fishParams!!
                                val plannedChapters = chRange.map { idx ->
                                    val ch = session.chapters[idx]
                                    val blocks = session.loadChapter(idx, extractImages = false).blocks
                                    val segs = ReaderTtsSegmenter.buildSegments(blocks, divideMode, compiledReplace, compiledTts)
                                    val chunks = FishApiChunkPlanner.planSegments(segs)
                                    val ctx = TtsPlaybackContext.create(
                                        mediaId = epub.mediaId,
                                        epubUri = epub.uri,
                                        mediaTitle = resolvedTitle,
                                        sessionTitle = session.title,
                                        chapterIndex = idx,
                                        chapterHref = ch.href,
                                        chapterTitle = ch.title
                                    )
                                    FishPregenPlannedChapterInput(idx, ctx.chapterId, ctx.chapterTitle, chunks)
                                }
                                val plan = FishPregenEstimator.prepareAndEstimate(
                                    bookId = stableBookId,
                                    bookTitle = resolvedTitle,
                                    epubUri = epub.uri,
                                    mediaId = epub.mediaId ?: 0L,
                                    scopeLabel = bookScope.label,
                                    rawVoiceDisplay = readerSettings.ttsFishApiVoiceDisplay.ifBlank { "Custom Voice" },
                                    params = p,
                                    chapters = plannedChapters,
                                    isCachedFn = { k, fmt ->
                                        val hit = cacheManager.fishApiCache.peekMeta(k, fmt) != null
                                        if (hit) phoneCachedKeys.add(k)
                                        hit
                                    }
                                )
                                plan.payloadChunks.forEach { allKeys.add(it.cacheKey) }
                                totalChapters += plan.estimate.chapterCount
                                totalUnits += plan.estimate.totalChunks
                                totalUncachedBytes += plan.estimate.uncachedUtf8Bytes
                                totalCost += plan.estimate.estimatedCostUsd
                                submissions.add(VmTtsPayloadBuilder.buildFishBookSubmission(plan, phoneCachedKeys))
                            } else {
                                val plannedChapters = chRange.map { idx ->
                                    val ch = session.chapters[idx]
                                    val blocks = session.loadChapter(idx, extractImages = false).blocks
                                    val segs = ReaderTtsSegmenter.buildSegments(blocks, divideMode, compiledReplace, compiledTts)
                                    val planned = ModalTtsBatchPlanner.planSegments(segs)
                                    val windows = ModalTtsBatchPlanner.buildWindows(planned)
                                    val ctx = TtsPlaybackContext.create(
                                        mediaId = epub.mediaId,
                                        epubUri = epub.uri,
                                        mediaTitle = resolvedTitle,
                                        sessionTitle = session.title,
                                        chapterIndex = idx,
                                        chapterHref = ch.href,
                                        chapterTitle = ch.title
                                    )
                                    ModalPregenPlannedChapterInput(idx, ctx.chapterId, ctx.chapterTitle, windows)
                                }
                                val plan = ModalPregenEstimator.prepareAndEstimate(
                                    bookId = stableBookId,
                                    bookTitle = resolvedTitle,
                                    epubUri = epub.uri,
                                    mediaId = epub.mediaId ?: 0L,
                                    scopeLabel = bookScope.label,
                                    ttsUrl = modalUrl,
                                    params = modalParams,
                                    chapters = plannedChapters,
                                    isCachedFn = { k, count ->
                                        val hit = cacheManager.modalCache.peekMeta(k, count) != null
                                        if (hit) phoneCachedKeys.add(k)
                                        hit
                                    }
                                )
                                plan.payloadChunks.forEach { allKeys.add(it.cacheKey) }
                                totalChapters += plan.estimate.chapterCount
                                totalUnits += plan.estimate.totalWindows
                                submissions.add(VmTtsPayloadBuilder.buildModalBookSubmission(plan, phoneCachedKeys))
                            }
                        }
                    }

                    val candidateVmKeys = allKeys.filterNot { it in phoneCachedKeys }
                    val vmEst = client.estimate(vmCfg.baseUrl, vmCfg.bearerToken, selectedEngine, candidateVmKeys)
                    val onVm = vmEst.availableCacheKeys.size
                    val missing = vmEst.missingCacheKeys.size
                    PreparedMultiBookBatch(
                        engine = selectedEngine,
                        books = submissions,
                        totalChapters = totalChapters,
                        totalUnits = totalUnits,
                        cachedOnPhoneCount = phoneCachedKeys.size,
                        alreadyOnVmCount = onVm,
                        uncachedToGenerateCount = missing,
                        uncachedUtf8Bytes = totalUncachedBytes,
                        estimatedCostUsd = totalCost,
                        vmFreeBytes = vmEst.storage.freeBytes
                    )
                }
            }
            result.onSuccess { p ->
                prepared = p
                statusText = null
            }.onFailure { err ->
                errorText = err.message ?: "Estimate failed."
                statusText = null
            }
            isEstimating = false
        }
    }

    fun submitBatch() {
        val p = prepared ?: return
        val vmCfg = vmStore.load()
        if (!vmCfg.isConfigured) return
        scope.launch {
            isSubmitting = true
            errorText = null
            val req = VmTtsCreateBatchRequest(
                engine = p.engine.wireValue,
                pinCompletedAudio = pinCompleted,
                downloadOptions = VmTtsDownloadOptions(
                    wifiOnly = vmCfg.downloadMode != com.omnitrack.app.data.reader.tts.VmTtsDownloadMode.AUTO_ALWAYS,
                    chargingOnly = vmCfg.chargingOnlyDownload
                ),
                confirmation = VmTtsConfirmationPayload(
                    confirmedUncachedChunks = p.uncachedToGenerateCount,
                    confirmedUncachedUtf8Bytes = p.uncachedUtf8Bytes,
                    confirmedEstimatedCostUsd = p.estimatedCostUsd
                ),
                books = p.books
            )
            runCatching { client.createBatch(vmCfg.baseUrl, vmCfg.bearerToken, req) }
                .onSuccess { batch ->
                    Toast.makeText(context, "Queued ${batch.totalBooks} book(s) on VM worker", Toast.LENGTH_LONG).show()
                    onSubmitted()
                }
                .onFailure { err ->
                    errorText = err.message ?: "Could not submit batch to VM worker."
                }
            isSubmitting = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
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
                    Text("Queue Books on VM", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("${selectedUris.size} book(s) selected", color = Color.White.copy(alpha = 0.62f), fontSize = 12.sp)
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(key = "engine_choice") {
                    VmSectionHeader("ENGINE")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        VmTtsEngine.entries.forEach { eng ->
                            val active = selectedEngine == eng
                            TextButton(onClick = {
                                selectedEngine = eng
                                prepared = null
                            }) {
                                Text(
                                    text = eng.label,
                                    color = if (active) AccentGold else Color.White.copy(alpha = 0.6f),
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    VmSwitchRow(
                        title = "Pin completed audio on phone",
                        subtitle = "Protects imported chapters from unpinned cache cleanup",
                        checked = pinCompleted,
                        onCheckedChange = { pinCompleted = it }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    VmSectionHeader("SELECT LOCAL BOOKS")
                }

                items(epubs, key = { it.uri }) { epub ->
                    val currentScope = selectedUris[epub.uri]
                    val checked = currentScope != null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                prepared = null
                                if (checked) selectedUris.remove(epub.uri)
                                else selectedUris[epub.uri] = MultiBookScopeOption.WHOLE_BOOK
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { next ->
                                prepared = null
                                if (next) selectedUris[epub.uri] = MultiBookScopeOption.WHOLE_BOOK
                                else selectedUris.remove(epub.uri)
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = AccentGold,
                                checkmarkColor = AmoledBlack,
                                uncheckedColor = Color.White.copy(alpha = 0.6f)
                            )
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = epub.displayTitle.ifBlank { epub.fileName },
                                color = Color.White,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (checked) {
                                Text(
                                    text = "Scope: ${currentScope!!.label} (tap to cycle)",
                                    color = AccentGold,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.clickable {
                                        prepared = null
                                        val all = MultiBookScopeOption.entries
                                        val nextIdx = (all.indexOf(currentScope) + 1) % all.size
                                        selectedUris[epub.uri] = all[nextIdx]
                                    }
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                }

                item(key = "estimate_summary") {
                    if (isEstimating) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(statusText ?: "Estimating\u2026", color = Color.White, fontSize = 13.sp)
                        }
                    }
                    errorText?.let { err ->
                        Text(
                            text = err,
                            color = Color(0xFFF87171),
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                    prepared?.let { p ->
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                        VmSectionHeader("CONFIRMATION ESTIMATE")
                        val unitWord = if (p.engine == VmTtsEngine.MODAL_FISH) "windows" else "chunks"
                        val lines = buildList {
                            add("Books & chapters: ${p.books.size} book(s) · ${p.totalChapters} ch. · ${p.totalUnits} $unitWord")
                            add("Already on phone: ${p.cachedOnPhoneCount} · Ready on VM: ${p.alreadyOnVmCount}")
                            add("Uncached to generate on VM: ${p.uncachedToGenerateCount} $unitWord")
                            if (p.engine == VmTtsEngine.FISH_API) {
                                add("Estimated Fish cost: $${String.format(java.util.Locale.US, "%.4f", p.estimatedCostUsd)}")
                            } else if (p.uncachedToGenerateCount > 0) {
                                add("Modal GPU will wake to generate ${p.uncachedToGenerateCount} uncached window(s).")
                            }
                            add("VM free quota: ${TtsCacheSnapshotBuilder.formatBytes(p.vmFreeBytes)}")
                        }
                        lines.forEach { line ->
                            Text(
                                text = line,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.5.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.72f))
                }
                Spacer(modifier = Modifier.width(8.dp))
                val p = prepared
                if (p == null) {
                    TextButton(
                        enabled = !isEstimating && selectedUris.isNotEmpty(),
                        onClick = { runEstimate() }
                    ) {
                        Text("Estimate Selected", color = AccentGold, fontWeight = FontWeight.Bold)
                    }
                } else {
                    val confirmLabel = when {
                        isSubmitting -> "Submitting\u2026"
                        p.uncachedToGenerateCount == 0 -> "Queue Ready Download"
                        p.engine == VmTtsEngine.MODAL_FISH -> "Confirm GPU Wake & Queue on VM"
                        else -> "Confirm & Queue on VM"
                    }
                    TextButton(
                        enabled = !isSubmitting,
                        onClick = { submitBatch() }
                    ) {
                        Text(confirmLabel, color = AccentGold, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
