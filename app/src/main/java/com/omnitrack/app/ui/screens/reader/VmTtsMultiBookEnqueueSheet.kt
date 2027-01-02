package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.reader.EpubSessionOpener
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.tts.FishApiChunkFetcher
import com.omnitrack.app.data.reader.tts.FishApiChunkPlanner
import com.omnitrack.app.data.reader.tts.FishApiModelOption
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
import com.omnitrack.app.data.reader.tts.VmTtsDownloadMode
import com.omnitrack.app.data.reader.tts.VmTtsDownloadOptions
import com.omnitrack.app.data.reader.tts.VmTtsEngine
import com.omnitrack.app.data.reader.tts.VmTtsPayloadBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Theme-aware borderless multi-book selection & confirmation sheet for submitting one or more
 * local EPUB books to the user's Remote VM worker (Fish API or Modal).
 * Includes real book cover thumbnails, live library search, per-book TOC multi-range picker,
 * and direct engine/model/voice settings access.
 */
@Composable
fun VmTtsMultiBookEnqueueDialog(
    preselectedMediaIds: Set<Long> = emptySet(),
    onDismiss: () -> Unit,
    onSubmitted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = rememberTtsMenuPalette()
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val vmStore = remember(context) { VmTtsConfigStore(context) }
    val modalStore = remember(context) { ModalTtsConfigStore(context) }
    val cacheManager = remember(context) { TtsCacheManager.getInstance(context) }
    val client = remember { VmTtsClient() }

    val readerSettings by app.preferenceManager.readerThemeSettings.collectAsState(
        initial = PreferenceManager.cachedReaderThemeSettings
    )
    var books by remember { mutableStateOf<List<QueueableBookItem>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedEngine by remember { mutableStateOf(VmTtsEngine.FISH_API) }
    var pinCompleted by remember { mutableStateOf(true) }
    val selectedUris = remember { mutableStateMapOf<String, MultiBookScopeOption>() }
    val customTocIndicesByUri = remember { mutableStateMapOf<String, List<Int>>() }
    val customTocLabelByUri = remember { mutableStateMapOf<String, String>() }

    var tocPickerTarget by remember { mutableStateOf<Pair<QueueableBookItem, List<FishPregenChapterPickerEntry>>?>(null) }
    var isLoadingToc by remember { mutableStateOf(false) }
    var showVoicesAndEngine by remember { mutableStateOf(false) }
    var showPaidConfirmDialog by remember { mutableStateOf(false) }

    var isEstimating by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var prepared by remember { mutableStateOf<PreparedMultiBookBatch?>(null) }

    LaunchedEffect(Unit) {
        val loadedVm = vmStore.loadAsync()
        pinCompleted = loadedVm.defaultPinCompletedAudio
        val loadedBooks = withContext(Dispatchers.IO) {
            val allEpubs = app.repository.getAllLocalEpubsOnce().sortedByDescending { it.readerLastOpenedMs }
            val mediaById = app.repository.getAllMediaOnce().associateBy { it.id }
            allEpubs.map { epub ->
                val media = epub.mediaId?.let { mediaById[it] }
                val title = media?.title?.takeIf { it.isNotBlank() }
                    ?: epub.displayTitle.ifBlank { epub.fileName }
                val cover = resolveReaderCinematicCoverModel(media, epub.coverPath)
                QueueableBookItem(epub = epub, title = title, coverModel = cover)
            }.sortedByDescending { it.epub.mediaId != null && it.epub.mediaId in preselectedMediaIds }
        }
        books = loadedBooks
        if (preselectedMediaIds.isNotEmpty() && selectedUris.isEmpty()) {
            loadedBooks.filter { it.epub.mediaId != null && it.epub.mediaId in preselectedMediaIds }
                .forEach { selectedUris[it.epub.uri] = MultiBookScopeOption.NEXT_20 }
        }
    }

    val filteredBooks = remember(books, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) books
        else books.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.epub.fileName.contains(q, ignoreCase = true)
        }
    }

    fun openTocPickerFor(item: QueueableBookItem) {
        if (isLoadingToc) return
        scope.launch {
            isLoadingToc = true
            val chapters = withContext(Dispatchers.IO) {
                runCatching {
                    EpubSessionOpener.openSession(context, item.epub.uri).use { session ->
                        session.chapters.mapIndexed { idx, ch ->
                            FishPregenChapterPickerEntry(idx, ch.href, ch.title.ifBlank { "Chapter ${idx + 1}" })
                        }
                    }
                }.getOrDefault(emptyList())
            }
            isLoadingToc = false
            if (chapters.isEmpty()) {
                Toast.makeText(context, "Could not read chapters from this book.", Toast.LENGTH_SHORT).show()
            } else {
                tocPickerTarget = item to chapters
            }
        }
    }

    fun runEstimate() {
        val chosen = books.filter { it.epub.uri in selectedUris }
        if (chosen.isEmpty()) {
            errorText = "Select at least one book."
            return
        }
        scope.launch {
            val vmCfg = vmStore.loadAsync()
            if (!vmCfg.isConfigured) {
                errorText = "Configure your VM Worker URL and token first."
                return@launch
            }
            isEstimating = true
            errorText = null
            prepared = null
            statusText = "Planning ${chosen.size} book(s) & checking phone + VM cache…"
            val currentSettings = readerSettings
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val divideMode = TtsDivideMode.fromKey(currentSettings.ttsDivideBy)
                    val submissions = ArrayList<VmTtsBookSubmission>(chosen.size)
                    val allKeys = LinkedHashSet<String>()
                    val phoneCachedKeys = HashSet<String>()
                    var totalChapters = 0
                    var totalUnits = 0
                    var totalUncachedBytes = 0L
                    var totalCost = 0.0

                    val fishParams = FishApiChunkFetcher.buildParamsOrNull(currentSettings)
                    val modalParams = ModalPregenParamsSnapshot.fromSettings(currentSettings)
                    val modalUrl = modalStore.load().ttsUrl

                    if (selectedEngine == VmTtsEngine.FISH_API && fishParams == null) {
                        error("Select a supported Fish API model in Voices & Engine first.")
                    }
                    if (selectedEngine == VmTtsEngine.MODAL_FISH && (modalUrl.isBlank() || modalParams.voiceName.isBlank())) {
                        error("Configure Modal URL and voice in Voices & Engine first.")
                    }
                    val health = client.getHealth(vmCfg.baseUrl, vmCfg.bearerToken)
                    if (selectedEngine == VmTtsEngine.FISH_API && !health.engines.fishApi.configured) {
                        error("Fish API key is not configured on your VM worker yet.")
                    }
                    if (selectedEngine == VmTtsEngine.MODAL_FISH) {
                        if (!health.engines.modalFish.configured) {
                            error("Modal is not configured on your VM worker yet.")
                        }
                        val phoneFp = VmTtsPayloadBuilder.modalServiceFingerprint(modalUrl)
                        if (phoneFp.isNotBlank() && health.modalServiceFingerprint.isNotBlank() && phoneFp != health.modalServiceFingerprint) {
                            error("Phone and VM point to different Modal endpoints — Modal cache keys would not match.")
                        }
                    }

                    val globalReplace = app.repository.getReaderReplaceRulesForScopeOnce(ReaderTextReplacer.GLOBAL_SCOPE, false)
                    val globalTts = app.repository.getReaderReplaceRulesForScopeOnce(ReaderTextReplacer.GLOBAL_SCOPE, true)

                    for (item in chosen) {
                        val epub = item.epub
                        val bookScope = selectedUris[epub.uri] ?: MultiBookScopeOption.NEXT_20
                        val bookRuleKey = ReaderTextReplacer.normalizeBookRuleKey(epub.fileName)
                        val compiledReplace = ReaderTextReplacer.compile(
                            app.repository.getReaderReplaceRulesForScopeOnce(bookRuleKey, false) + globalReplace
                        )
                        val compiledTts = ReaderTextReplacer.compile(
                            app.repository.getReaderReplaceRulesForScopeOnce(bookRuleKey, true) + globalTts
                        )
                        EpubSessionOpener.openSession(context, epub.uri).use { session ->
                            if (session.chapters.isEmpty()) return@use
                            val pickerEntries = session.chapters.mapIndexed { idx, ch ->
                                FishPregenChapterPickerEntry(idx, ch.href, ch.title.ifBlank { "Chapter ${idx + 1}" })
                            }
                            val startCh = epub.readerChapterIndex.coerceIn(0, session.chapters.lastIndex)
                            val chIndices: List<Int> = when (bookScope) {
                                MultiBookScopeOption.WHOLE_BOOK -> session.chapters.indices.toList()
                                MultiBookScopeOption.NEXT_20 -> (startCh..(startCh + 19).coerceAtMost(session.chapters.lastIndex)).toList()
                                MultiBookScopeOption.NEXT_5 -> (startCh..(startCh + 4).coerceAtMost(session.chapters.lastIndex)).toList()
                                MultiBookScopeOption.CURRENT_CH -> listOf(startCh)
                                MultiBookScopeOption.CUSTOM_TOC -> customTocIndicesByUri[epub.uri]
                                    ?.filter { it in session.chapters.indices }
                                    ?.distinct()
                                    ?.sorted()
                                    ?.takeIf { it.isNotEmpty() }
                                    ?: listOf(startCh)
                            }
                            val tocScopeLabel = TtsTocSelectionHelpers.formatScopeLabel(
                                chapters = pickerEntries,
                                selectedIndices = chIndices,
                                isWholeBook = bookScope == MultiBookScopeOption.WHOLE_BOOK
                            )
                            val resolvedTitle = item.title.ifBlank { session.title }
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
                                val plannedChapters = chIndices.map { idx ->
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
                                    scopeLabel = tocScopeLabel,
                                    rawVoiceDisplay = TtsEngineDisplayNames.sanitizedFishVoice(currentSettings),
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
                                val plannedChapters = chIndices.map { idx ->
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
                                    scopeLabel = tocScopeLabel,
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
                    val isPaidFish = selectedEngine == VmTtsEngine.FISH_API &&
                        !(fishParams?.model?.isFreeTier ?: true) &&
                        missing > 0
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
                        vmFreeBytes = vmEst.storage.freeBytes,
                        isPaidFish = isPaidFish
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

    fun executeSubmit() {
        val p = prepared ?: return
        scope.launch {
            val vmCfg = vmStore.loadAsync()
            if (!vmCfg.isConfigured) return@launch
            isSubmitting = true
            errorText = null
            val req = VmTtsCreateBatchRequest(
                engine = p.engine.wireValue,
                pinCompletedAudio = pinCompleted,
                downloadOptions = VmTtsDownloadOptions(
                    wifiOnly = vmCfg.downloadMode != VmTtsDownloadMode.AUTO_ALWAYS,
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
                .onSuccess {
                    Toast.makeText(context, "Queued ${p.books.size} book(s) on VM worker", Toast.LENGTH_SHORT).show()
                    onSubmitted()
                }
                .onFailure { err -> errorText = err.message ?: "Could not submit batch to VM." }
            isSubmitting = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        BackHandler(enabled = true) {
            when {
                showVoicesAndEngine -> showVoicesAndEngine = false
                tocPickerTarget != null -> tocPickerTarget = null
                else -> onDismiss()
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Queue Books on VM", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("${selectedUris.size} selected · ${books.size} local EPUB(s)", color = palette.textSecondary, fontSize = 12.sp)
                }
                IconButton(onClick = { showVoicesAndEngine = true }) {
                    Icon(Icons.Filled.Tune, contentDescription = "Voices & Engine settings", tint = palette.accent)
                }
            }
            HorizontalDivider(color = palette.dividerStrong)

            // Search bar (fixes BUG-05!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.subtleFill)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(palette.accent),
                    decorationBox = { inner ->
                        if (searchQuery.isEmpty()) Text("Search books by title…", color = palette.textMuted, fontSize = 13.5.sp)
                        inner()
                    },
                    modifier = Modifier.weight(1f)
                )
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear", tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                    }
                }
            }

            // Engine + quick Fish Model selector row
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VmTtsEngine.entries.forEach { eng ->
                    val sel = selectedEngine == eng
                    Text(
                        text = eng.label,
                        color = if (sel) palette.accent else palette.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier
                            .clickable { selectedEngine = eng; prepared = null }
                            .padding(vertical = 4.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (selectedEngine == VmTtsEngine.FISH_API) {
                        val m = FishApiModelOption.resolveOrDefault(readerSettings.ttsFishApiModel)
                        "${m.label} · ${TtsEngineDisplayNames.sanitizedFishVoice(readerSettings)}"
                    } else {
                        TtsEngineDisplayNames.sanitizedModalVoice(readerSettings)
                    },
                    color = palette.accent,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { showVoicesAndEngine = true }
                )
            }
            if (selectedEngine == VmTtsEngine.FISH_API) {
                val activeFishModel = FishApiModelOption.resolveOrDefault(readerSettings.ttsFishApiModel)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FishApiModelOption.entries.forEach { opt ->
                        val sel = activeFishModel == opt
                        Text(
                            text = if (opt.isFreeTier) "S3 Free" else opt.label.removePrefix("Fish "),
                            color = if (sel) palette.accent else palette.textMuted,
                            fontSize = 11.5.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .clickable {
                                    scope.launch {
                                        app.preferenceManager.setReaderThemeSettings(
                                            readerSettings.copy(ttsEngine = "FISH_API", ttsFishApiModel = opt.id)
                                        )
                                    }
                                    prepared = null
                                }
                                .padding(vertical = 3.dp)
                        )
                    }
                }
            }
            HorizontalDivider(color = palette.divider)

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                if (filteredBooks.isEmpty()) {
                    item(key = "empty_books") {
                        Text(
                            text = if (books.isEmpty()) "No local EPUB books found in your library." else "No books match \"$searchQuery\".",
                            color = palette.textMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                items(filteredBooks, key = { it.epub.uri }) { item ->
                    val epub = item.epub
                    val chosenScope = selectedUris[epub.uri]
                    MultiBookQueueItemRow(
                        item = item,
                        chosenScope = chosenScope,
                        customTocLabel = customTocLabelByUri[epub.uri],
                        isLoadingToc = isLoadingToc,
                        palette = palette,
                        onToggleSelect = { checked ->
                            if (checked) selectedUris[epub.uri] = MultiBookScopeOption.NEXT_20
                            else selectedUris.remove(epub.uri)
                            prepared = null
                        },
                        onCycleScope = {
                            val cycle = listOf(
                                MultiBookScopeOption.CURRENT_CH,
                                MultiBookScopeOption.NEXT_5,
                                MultiBookScopeOption.NEXT_20,
                                MultiBookScopeOption.WHOLE_BOOK
                            )
                            val cur = selectedUris[epub.uri]
                            val idx = cycle.indexOf(cur)
                            selectedUris[epub.uri] = cycle[(idx + 1) % cycle.size]
                            prepared = null
                        },
                        onOpenTocPicker = { openTocPickerFor(item) }
                    )
                }
            }

            // Pinned Estimate / Status / Error panel right above the bottom action bar so it's always visible!
            Column(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                statusText?.let { st ->
                    HorizontalDivider(color = palette.divider)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = palette.accent, strokeWidth = 2.dp)
                        Text(st, color = palette.textSecondary, fontSize = 12.5.sp)
                    }
                }
                errorText?.let { err ->
                    HorizontalDivider(color = palette.divider)
                    Text(err, color = palette.danger, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
                prepared?.let { p ->
                    HorizontalDivider(color = palette.dividerStrong)
                    MultiBookBatchEstimateBlock(prepared = p, palette = palette)
                }
            }

            HorizontalDivider(color = palette.dividerStrong)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
                Spacer(Modifier.width(8.dp))
                if (prepared == null) {
                    TextButton(enabled = selectedUris.isNotEmpty() && !isEstimating, onClick = ::runEstimate) {
                        Text(
                            text = if (isEstimating) "Estimating…" else "Check Estimate",
                            color = if (selectedUris.isNotEmpty() && !isEstimating) palette.accent else palette.textMuted,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    TextButton(enabled = !isSubmitting, onClick = {
                        val p = prepared ?: return@TextButton
                        if (p.isPaidFish && p.totalChapters > 1) {
                            showPaidConfirmDialog = true
                        } else {
                            executeSubmit()
                        }
                    }) {
                        Text(
                            text = if (isSubmitting) "Submitting…" else "Confirm & Queue on VM",
                            color = if (!isSubmitting) palette.accent else palette.textMuted,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    tocPickerTarget?.let { (item, chapters) ->
        val curSel = customTocIndicesByUri[item.epub.uri]?.toSet()
            ?: setOf(item.epub.readerChapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0)))
        TtsTocChapterPickerDialog(
            bookTitle = item.title,
            chapters = chapters,
            currentChapterIndex = item.epub.readerChapterIndex,
            initialSelectedIndices = curSel,
            onDismiss = { tocPickerTarget = null },
            onConfirm = { picked ->
                customTocIndicesByUri[item.epub.uri] = picked
                customTocLabelByUri[item.epub.uri] = TtsTocSelectionHelpers.formatScopeLabel(chapters, picked)
                selectedUris[item.epub.uri] = MultiBookScopeOption.CUSTOM_TOC
                prepared = null
                tocPickerTarget = null
            }
        )
    }

    if (showVoicesAndEngine) {
        ReaderTtsVoicePickerDialog(
            coverModel = null,
            settings = readerSettings,
            onUpdateSettings = { next ->
                scope.launch { app.preferenceManager.setReaderThemeSettings(next) }
                prepared = null
            },
            onPreviewVoice = {},
            onStopPreview = {},
            onOpenSystemTtsSettings = { openAndroidTtsSettings(context) },
            onDismiss = { showVoicesAndEngine = false }
        )
    }

    if (showPaidConfirmDialog) {
        MultiBookPaidConfirmDialog(
            prepared = prepared,
            palette = palette,
            onDismiss = { showPaidConfirmDialog = false },
            onConfirm = {
                showPaidConfirmDialog = false
                executeSubmit()
            }
        )
    }
}
