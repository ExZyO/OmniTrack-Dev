package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.ChapterHighlightIndex
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.LocatedAnnotation
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.data.reader.ReaderSearchMatch
import com.omnitrack.app.data.reader.SearchHitTable
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.reader.tts.TtsPlaybackContext
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.ui.screens.audiobook.AudiobookInReaderHost
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pure helper constructing an [ActiveInPlaceSelection] for an existing highlight with immutable
 * `sourceHighlight` provenance preserved for safe nested-highlight editing.
 */
internal fun buildSelectionForExistingHighlight(
    hl: ReaderHighlightEntity,
    hitBlockIdx: Int,
    hitStart: Int,
    hitEnd: Int,
    hitBlockText: String,
    anchor: Offset,
    blocks: List<EpubBlock>,
    chapterHighlightIndex: ChapterHighlightIndex,
    compiledReplaceRules: List<CompiledReplaceRule>
): ActiveInPlaceSelection {
    if (hl.applyToEntireBook) {
        val safeS = hitStart.coerceIn(0, hitBlockText.length)
        val safeE = hitEnd.coerceIn(safeS, hitBlockText.length)
        return ActiveInPlaceSelection(
            blockIndex = hitBlockIdx,
            paragraphText = hitBlockText,
            startOffset = safeS,
            endOffset = safeE,
            endBlockIndex = hitBlockIdx,
            endBlockOffset = safeE,
            multiParagraphText = null,
            style = hl.style,
            colorArgb = hl.colorArgb,
            existingHighlight = hl,
            anchorOffset = anchor
        )
    }
    val span = chapterHighlightIndex.spanById[hl.id]
    if (span != null) {
        val startText = blocks.getOrNull(span.startBlockIndex)
            ?.let { ReaderAnnotationLocator.blockPlainText(it, compiledReplaceRules) }
            ?: hitBlockText
        val isMulti = span.endBlockIndex > span.startBlockIndex
        val sOff = span.startOffset.coerceIn(0, startText.length)
        return ActiveInPlaceSelection(
            blockIndex = span.startBlockIndex,
            paragraphText = startText,
            startOffset = sOff,
            endOffset = if (isMulti) startText.length else span.endOffset.coerceIn(sOff, startText.length),
            endBlockIndex = span.endBlockIndex,
            endBlockOffset = span.endOffset,
            multiParagraphText = if (isMulti) span.fullText else null,
            style = hl.style,
            colorArgb = hl.colorArgb,
            existingHighlight = hl,
            anchorOffset = anchor
        )
    }
    val safeS = hitStart.coerceIn(0, hitBlockText.length)
    val safeE = hitEnd.coerceIn(safeS, hitBlockText.length)
    return ActiveInPlaceSelection(
        blockIndex = hitBlockIdx,
        paragraphText = hitBlockText,
        startOffset = safeS,
        endOffset = safeE,
        endBlockIndex = hitBlockIdx,
        endBlockOffset = safeE,
        multiParagraphText = null,
        style = hl.style,
        colorArgb = hl.colorArgb,
        existingHighlight = hl,
        anchorOffset = anchor
    )
}

/**
 * Pure jump-session builder helper for zero-heap `SearchHitTable` search navigation.
 */
internal fun launchSearchHitTableJump(
    hitIdx: Int,
    table: SearchHitTable,
    cleanQ: String,
    caseSens: Boolean,
    whole: Boolean,
    totalCh: Int,
    titles: List<String>,
    currentChapterIndex: Int,
    listState: LazyListState,
    activeSession: EpubBookSession,
    scope: CoroutineScope,
    activeJumpJobProvider: () -> Job?,
    onActiveJumpJobChange: (Job?) -> Unit,
    activeJumpSessionProvider: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    onLoadedChapter: (chIdx: Int, loaded: ParsedChapterContent, destBlk: Int) -> Unit,
    onRecordPosition: () -> Unit
) {
    val origBlk = listState.firstVisibleItemIndex
    val origOff = listState.firstVisibleItemScrollOffset
    val chIdx = table.chapterIndices.getOrNull(hitIdx) ?: 0
    val occIdx = table.occurrencesInChapter.getOrNull(hitIdx) ?: 0
    onActiveJumpSessionChange(
        ReaderJumpSession(
            mode = ReaderJumpMode.SEARCH,
            query = cleanQ,
            targets = emptyList(),
            currentIndex = hitIdx,
            originChapterIndex = currentChapterIndex,
            originBlockIndex = origBlk,
            originScrollOffsetPx = origOff,
            caseSensitive = caseSens,
            wholeWord = whole,
            searchHitTable = table,
            totalChapters = totalCh,
            searchChapterTitles = titles
        )
    )
    onRecordPosition()
    activeJumpJobProvider()?.cancel()
    onActiveJumpJobChange(
        scope.launch {
            val (loaded, loc) = withContext(Dispatchers.Default) {
                val ch = activeSession.loadChapter(chIdx)
                val found = ReaderAnnotationLocator.locateSearchOccurrenceInBlocks(
                    blocks = ch.blocks,
                    query = cleanQ,
                    targetOccurrenceInChapter = occIdx,
                    snippetFallback = "",
                    caseSensitive = caseSens,
                    wholeWord = whole
                )
                ch to found
            }
            val destBlk = (loc?.blockIndex ?: 0).coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            onLoadedChapter(chIdx, loaded, destBlk)
            val latest = activeJumpSessionProvider()
            if (latest != null && latest.mode == ReaderJumpMode.SEARCH && latest.currentIndex == hitIdx) {
                onActiveJumpSessionChange(
                    latest.copy(
                        activeBlockIndex = destBlk,
                        activeMatchStart = loc?.startOffset ?: -1,
                        activeMatchEnd = loc?.endOffset ?: -1
                    )
                )
            }
            launch(Dispatchers.IO) {
                activeSession.prefetchAdjacent(chIdx)
                activeJumpSessionProvider()?.targetAt(hitIdx + 1)?.chapterIndex?.let { nextCh ->
                    if (nextCh in activeSession.chapters.indices) runCatching { activeSession.loadChapter(nextCh) }
                }
                activeJumpSessionProvider()?.targetAt(hitIdx - 1)?.chapterIndex?.let { prevCh ->
                    if (prevCh in activeSession.chapters.indices) runCatching { activeSession.loadChapter(prevCh) }
                }
            }
        }
    )
}

/**
 * Pure jump-session builder helper for legacy fallback `List<ReaderSearchMatch>` results.
 */
internal fun launchLegacySearchMatchJump(
    match: ReaderSearchMatch,
    allMatches: List<ReaderSearchMatch>,
    cleanQ: String,
    caseSens: Boolean,
    whole: Boolean,
    currentChapterIndex: Int,
    listState: LazyListState,
    activeSession: EpubBookSession,
    scope: CoroutineScope,
    activeJumpJobProvider: () -> Job?,
    onActiveJumpJobChange: (Job?) -> Unit,
    activeJumpSessionProvider: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    onLoadedChapter: (chIdx: Int, loaded: ParsedChapterContent, destBlk: Int) -> Unit,
    onRecordPosition: () -> Unit
) {
    val origBlk = listState.firstVisibleItemIndex
    val origOff = listState.firstVisibleItemScrollOffset
    val targets = allMatches.map { m ->
        ReaderJumpTarget(
            chapterIndex = m.chapterIndex,
            blockIndex = 0,
            matchText = m.snippet,
            label = m.chapterTitle,
            occurrenceInChapter = m.matchOccurrenceInChapter
        )
    }
    val idx = allMatches.indexOfFirst {
        it.chapterIndex == match.chapterIndex &&
            it.matchOccurrenceInChapter == match.matchOccurrenceInChapter
    }.coerceAtLeast(0)
    onActiveJumpSessionChange(
        ReaderJumpSession(
            mode = ReaderJumpMode.SEARCH,
            query = cleanQ,
            targets = targets,
            currentIndex = idx,
            originChapterIndex = currentChapterIndex,
            originBlockIndex = origBlk,
            originScrollOffsetPx = origOff,
            caseSensitive = caseSens,
            wholeWord = whole
        )
    )
    onRecordPosition()
    activeJumpJobProvider()?.cancel()
    onActiveJumpJobChange(
        scope.launch {
            val (loaded, loc) = withContext(Dispatchers.Default) {
                val ch = activeSession.loadChapter(match.chapterIndex)
                val found = ReaderAnnotationLocator.locateSearchOccurrenceInBlocks(
                    blocks = ch.blocks,
                    query = cleanQ,
                    targetOccurrenceInChapter = match.matchOccurrenceInChapter,
                    snippetFallback = match.snippet,
                    caseSensitive = caseSens,
                    wholeWord = whole
                )
                ch to found
            }
            val destBlk = (loc?.blockIndex ?: 0).coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            onLoadedChapter(match.chapterIndex, loaded, destBlk)
            val latest = activeJumpSessionProvider()
            if (latest != null && latest.mode == ReaderJumpMode.SEARCH && latest.currentIndex == idx) {
                onActiveJumpSessionChange(
                    latest.copy(
                        activeBlockIndex = destBlk,
                        activeMatchStart = loc?.startOffset ?: -1,
                        activeMatchEnd = loc?.endOffset ?: -1
                    )
                )
            }
            launch(Dispatchers.IO) {
                activeSession.prefetchAdjacent(match.chapterIndex)
                targets.getOrNull(idx + 1)?.chapterIndex?.let { nextCh ->
                    if (nextCh in activeSession.chapters.indices) runCatching { activeSession.loadChapter(nextCh) }
                }
                targets.getOrNull(idx - 1)?.chapterIndex?.let { prevCh ->
                    if (prevCh in activeSession.chapters.indices) runCatching { activeSession.loadChapter(prevCh) }
                }
            }
        }
    )
}

/**
 * Extracted loaded-reader body (canvas, chrome bars, TTS dock, and overlays) using cohesive
 * parameter bundles so both `OmniReaderScreen` and `OmniReaderLoadedContent` stay well below
 * ART's 16,384 DEX instruction optimization limit in debug and release builds.
 */
@Composable
internal fun BoxScope.OmniReaderLoadedContent(
    data: OmniReaderSessionData,
    canvas: OmniReaderCanvasControls,
    ui: OmniReaderOverlayUiState,
    deps: OmniReaderTtsAndDeps,
    readium: OmniReaderReadiumBridgeParams
) {
    val blocks = data.activeChapter.blocks
    val chapterHighlightIndex = remember(blocks, data.currentChapterHighlights, data.compiledReplaceRules) {
        val index = ReaderAnnotationLocator.buildChapterHighlightIndex(blocks, data.currentChapterHighlights, data.compiledReplaceRules)
        val unresolved = data.currentChapterHighlights.filter { it.id !in index.spanById }
        AppLogger.d(
            "ReaderHighlights",
            "chapterIndex=${data.currentChapterIndex} totalForBook=${data.highlights.size} chapterHighlights=${data.currentChapterHighlights.size} resolved=${data.currentChapterHighlights.size - unresolved.size} unresolved=${unresolved.size}" +
                (unresolved.firstOrNull()?.selectedText?.let { " sampleUnresolved=${it.replace('\n', ' ').take(80)}" } ?: "")
        )
        index
    }

    val readiumChapterTitles = remember(data.activeSession) { data.activeSession.chapters.map { it.title } }
    val readiumChapterHrefs = remember(data.activeSession) { data.activeSession.chapters.map { it.href } }
    val currentChapterPlainText = remember(data.activeChapter, data.compiledReplaceRules) {
        data.activeChapter.blocks.joinToString("\n") { b ->
            ReaderAnnotationLocator.blockPlainText(b, data.compiledReplaceRules).orEmpty()
        }
    }
    var activeNoteAnchorBottomY by remember { mutableStateOf<Float?>(null) }
    var showAudiobookControls by remember { mutableStateOf(false) }
    var showListenChooser by remember { mutableStateOf(false) }
    var showMenuEditor by remember { mutableStateOf(false) }
    var audiobookDockedHeightDp by remember { mutableStateOf(0.dp) }
    var readerBottomOverlayHeightDp by remember { mutableStateOf(0.dp) }
    var readerFooterHeightDp by remember { mutableStateOf(44.dp) }
    var modalStartCheckInFlight by remember { mutableStateOf(false) }
    var showTtsEngineChooser by remember { mutableStateOf(false) }

    fun buildCurrentTtsPlaybackContext(chapterIdx: Int): TtsPlaybackContext {
        val chMeta = data.activeSession.chapters.getOrNull(chapterIdx)
        return TtsPlaybackContext.create(
            mediaId = data.mediaId,
            epubUri = data.epubUri,
            mediaTitle = data.mediaItem?.title,
            sessionTitle = data.activeSession.title,
            chapterIndex = chapterIdx,
            chapterHref = chMeta?.href,
            chapterTitle = chMeta?.title ?: data.activeChapter.title
        )
    }

    // Tapping Read Aloud (menu, Listen chooser, dock entry) always asks which engine
    // first, unless a session is already active (then it just focuses the controls;
    // play/pause of the active session never shows the chooser).
    fun startReadAloudWithEngine(engine: String) {
        val chosenSettings = data.liveReaderSettings.copy(ttsEngine = engine)
        data.onUpdateLiveSettings(chosenSettings)
        data.scope.launch { deps.prefManager.setReaderThemeSettings(chosenSettings) }
        fun startNow(startBlocks: List<EpubBlock>, startBlock: Int, chapterIdx: Int) {
            ui.showTtsControls = true
            deps.ttsController.startFromBlock(
                blocks = startBlocks,
                startBlockIndex = startBlock,
                initialSettings = chosenSettings,
                replaceRules = data.compiledReplaceRules,
                ttsFilters = data.compiledTtsFilters,
                playbackContext = buildCurrentTtsPlaybackContext(chapterIdx)
            )
        }
        fun maybeConfirmThenStart(startBlocks: List<EpubBlock>, startBlock: Int, chapterIdx: Int) {
            when {
                chosenSettings.ttsConfirmBeforeSpeak -> {
                    ui.showTtsConfirmDialog = true
                }
                engine == "MODAL" || engine == "FISH_API" -> {
                    if (modalStartCheckInFlight) return
                    modalStartCheckInFlight = true
                    // Cached external start is instant; uncached generation confirms first.
                    data.scope.launch {
                        try {
                            val cached = deps.ttsController.isExternalTtsStartCached(
                                blocks = startBlocks,
                                startBlockIndex = startBlock,
                                initialSettings = chosenSettings,
                                replaceRules = data.compiledReplaceRules,
                                ttsFilters = data.compiledTtsFilters
                            )
                            if (cached) {
                                startNow(startBlocks, startBlock, chapterIdx)
                            } else {
                                ui.showTtsConfirmDialog = true
                            }
                        } finally {
                            modalStartCheckInFlight = false
                        }
                    }
                }
                else -> startNow(startBlocks, startBlock, chapterIdx)
            }
        }
        if (readium.readiumEnabled) {
            data.scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    data.activeSession.loadChapter(readium.readiumChapterIndex)
                }
                canvas.onLoadedChapter(readium.readiumChapterIndex, loaded, 0)
                val startBlock = com.omnitrack.app.data.reader.ReadiumParityLogic.blockIndexForProgression(
                    readium.readiumChapterProgression(), loaded.blocks.size
                )
                maybeConfirmThenStart(loaded.blocks, startBlock, readium.readiumChapterIndex)
            }
        } else {
            val startBlock = (canvas.listState.firstVisibleItemIndex - canvas.continuousLeadingOffset)
                .coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
            maybeConfirmThenStart(blocks, startBlock, data.currentChapterIndex)
        }
    }

    val startOrFocusReadAloud: () -> Unit = {
        ui.showOverlay = false
        ui.isTtsScreenLocked = false
        ui.isAutoScrolling = false
        if (deps.ttsState.isActive) {
            ui.showTtsControls = true
        } else {
            showTtsEngineChooser = true
        }
    }

    val toggleOverlayOrStopScroll: () -> Unit = {
        when {
            ui.isTtsScreenLocked -> Unit
            ui.activeNotePopup != null -> ui.activeNotePopup = null
            ui.activeFootnotePopup != null -> ui.activeFootnotePopup = null
            deps.ttsState.isActive -> {
                if (!ui.showTtsControls) {
                    if (deps.ttsState.isPlaying && !deps.ttsState.isBuffering) deps.ttsController.pause()
                    ui.showTtsControls = true
                } else {
                    ui.showTtsControls = false
                    if (!deps.ttsState.isPlaying) deps.ttsController.playOrPause()
                }
            }
            ui.isAutoScrolling -> ui.isAutoScrolling = false
            else -> ui.showOverlay = !ui.showOverlay
        }
    }

    if (showTtsEngineChooser) {
        AlertDialog(
            onDismissRequest = { showTtsEngineChooser = false },
            containerColor = Color(0xFF141416),
            title = { Text("Read Aloud", color = Color.White) },
            text = {
                Column {
                    listOf(
                        "EDGE" to ("Edge TTS" to data.liveReaderSettings.ttsEdgeVoiceDisplay.ifBlank { "Andrew (US)" }),
                        "MODAL" to ("Modal Fish" to data.liveReaderSettings.ttsModalVoiceName.ifBlank { "No voice selected" }),
                        "FISH_API" to ("Fish API" to data.liveReaderSettings.ttsFishApiVoiceDisplay.ifBlank {
                            data.liveReaderSettings.ttsFishApiVoiceId.ifBlank { "Default Voice" }
                        }),
                        "SYSTEM" to ("System TTS" to "Android System TTS")
                    ).forEach { (engine, labels) ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (data.liveReaderSettings.ttsEngine == engine) {
                                        Color(0xFFE2B747).copy(alpha = 0.16f)
                                    } else {
                                        Color.White.copy(alpha = 0.06f)
                                    }
                                )
                                .clickable {
                                    showTtsEngineChooser = false
                                    startReadAloudWithEngine(engine)
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(labels.first, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(labels.second, color = Color.White.copy(alpha = 0.70f), fontSize = 12.sp)
                        }
                        androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .clickable {
                                showTtsEngineChooser = false
                                showMenuEditor = true
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text("Reader Editor", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Edit Reader Menu", color = Color.White.copy(alpha = 0.70f), fontSize = 12.sp)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showTtsEngineChooser = false }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                }
            },
            confirmButton = {}
        )
    }

    OmniReaderLoadedCanvasArea(
        data = data,
        canvas = canvas,
        ui = ui,
        deps = deps,
        readium = readium,
        blocks = blocks,
        chapterHighlightIndex = chapterHighlightIndex,
        readiumChapterTitles = readiumChapterTitles,
        readiumChapterHrefs = readiumChapterHrefs,
        currentChapterPlainText = currentChapterPlainText,
        audiobookDockedHeightDp = audiobookDockedHeightDp,
        readerFooterHeightDp = readerFooterHeightDp,
        onFooterHeightChanged = { readerFooterHeightDp = it },
        onActiveNoteAnchorBottomYChange = { activeNoteAnchorBottomY = it },
        toggleOverlayOrStopScroll = toggleOverlayOrStopScroll
    )

    OmniReaderLoadedChromeArea(
        data = data,
        canvas = canvas,
        ui = ui,
        deps = deps,
        readium = readium,
        blocks = blocks,
        showAudiobookControls = showAudiobookControls,
        onShowAudiobookControlsChange = { showAudiobookControls = it },
        showListenChooser = showListenChooser,
        onShowListenChooserChange = { showListenChooser = it },
        showMenuEditor = showMenuEditor,
        onShowMenuEditorChange = { showMenuEditor = it },
        readerFooterHeightDp = readerFooterHeightDp,
        readerBottomOverlayHeightDp = readerBottomOverlayHeightDp,
        onReaderBottomOverlayHeightChanged = { readerBottomOverlayHeightDp = it },
        onAudiobookDockedHeightChanged = { audiobookDockedHeightDp = it },
        onStartOrFocusReadAloud = startOrFocusReadAloud
    )

    OmniReaderLoadedOverlaysArea(
        data = data,
        canvas = canvas,
        ui = ui,
        deps = deps,
        readium = readium,
        blocks = blocks,
        chapterHighlightIndex = chapterHighlightIndex,
        activeNoteAnchorBottomY = activeNoteAnchorBottomY
    )
}

@Composable
private fun BoxScope.OmniReaderLoadedCanvasArea(
    data: OmniReaderSessionData,
    canvas: OmniReaderCanvasControls,
    ui: OmniReaderOverlayUiState,
    deps: OmniReaderTtsAndDeps,
    readium: OmniReaderReadiumBridgeParams,
    blocks: List<EpubBlock>,
    chapterHighlightIndex: ChapterHighlightIndex,
    readiumChapterTitles: List<String>,
    readiumChapterHrefs: List<String>,
    currentChapterPlainText: String,
    audiobookDockedHeightDp: androidx.compose.ui.unit.Dp,
    readerFooterHeightDp: androidx.compose.ui.unit.Dp,
    onFooterHeightChanged: (androidx.compose.ui.unit.Dp) -> Unit,
    onActiveNoteAnchorBottomYChange: (Float?) -> Unit,
    toggleOverlayOrStopScroll: () -> Unit
) {
    val readiumController = readium.readiumController
    fun readiumJumpToTarget(
        t: ReaderJumpTarget,
        fallbackQuery: String,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false
    ) {
        val isBmTarget = t.bookmarkId > 0L
        val restored = t.locatorJson?.takeIf { it.isNotBlank() }?.let { readiumController?.goLocatorJson(it, isBookmarkJump = isBmTarget) } == true
        if (!restored) {
            if (t.occurrenceInChapter >= 0 && fallbackQuery.isNotBlank()) {
                performReadiumTextJump(
                    scope = data.scope,
                    controller = readiumController,
                    activeSession = data.activeSession,
                    compiledReplaceRules = data.compiledReplaceRules,
                    chIdx = t.chapterIndex,
                    matchText = fallbackQuery,
                    recordHistory = false,
                    occurrenceInChapter = t.occurrenceInChapter,
                    caseSensitive = caseSensitive,
                    wholeWord = wholeWord,
                    onRecordCurrentPositionInHistory = canvas.onRecordCurrentPositionInHistory,
                    onLoadedChapter = canvas.onLoadedChapter
                )
            } else {
                performReadiumTextJump(
                    scope = data.scope,
                    controller = readiumController,
                    activeSession = data.activeSession,
                    compiledReplaceRules = data.compiledReplaceRules,
                    chIdx = t.chapterIndex,
                    matchText = t.matchText.ifBlank { fallbackQuery },
                    recordHistory = false,
                    caseSensitive = caseSensitive,
                    wholeWord = wholeWord,
                    moonPosHint = ReaderAnnotationLocator.extractMoonPosHint(t.locatorJson)
                        ?: t.scrollOffsetPx.takeIf { t.blockIndex == 0 && it > 120 && t.locatorJson.isNullOrBlank() },
                    isBookmarkJump = isBmTarget,
                    onRecordCurrentPositionInHistory = canvas.onRecordCurrentPositionInHistory,
                    onLoadedChapter = canvas.onLoadedChapter
                )
            }
        }
    }

    if (readium.readiumEnabled && readiumController != null) {
        OmniReaderReadiumCanvasSection(
            epubUri = data.epubUri,
            scope = data.scope,
            prefManager = deps.prefManager,
            activeSession = data.activeSession,
            blocks = blocks,
            currentChapterIndex = data.currentChapterIndex,
            readiumChapterIndex = readium.readiumChapterIndex,
            readiumChapterTitles = readiumChapterTitles,
            readiumChapterHrefs = readiumChapterHrefs,
            currentChapterPlainText = currentChapterPlainText,
            bookIndex = data.bookIndex,
            liveReaderSettings = data.liveReaderSettings,
            onUpdateLiveSettings = data.onUpdateLiveSettings,
            effectiveCanvasBg = data.effectiveCanvasBg,
            compiledReplaceRules = data.compiledReplaceRules,
            readiumController = readiumController,
            readiumInitialLocatorJson = readium.readiumInitialLocatorJson,
            isCurrentPositionBookmarked = data.isCurrentPositionBookmarked,
            onToggleBookmark = canvas.onToggleBookmark,
            toggleOverlayOrStopScroll = toggleOverlayOrStopScroll,
            onOpenReadiumIllustrationHref = readium.onOpenReadiumIllustrationHref,
            onReadiumLocatorChanged = readium.onReadiumLocatorChanged,
            onReadiumLiveChapterProgressionChanged = readium.onReadiumLiveChapterProgressionChanged,
            onReadiumFallbackToNative = readium.onReadiumFallbackToNative,
            highlights = data.highlights,
            activeSelection = ui.activeSelection,
            onActiveSelectionChange = { ui.activeSelection = it },
            onDraggingSelectionHandleChange = { ui.isDraggingSelectionHandle = it },
            activeNotePopup = ui.activeNotePopup,
            onActiveNotePopupChange = { ui.activeNotePopup = it },
            onActiveNoteAnchorBottomYChange = onActiveNoteAnchorBottomYChange,
            activeFootnotePopup = ui.activeFootnotePopup,
            onActiveFootnotePopupChange = { ui.activeFootnotePopup = it },
            onReadiumFootnoteHref = readium.onReadiumFootnoteHref,
            onShowOverlayChange = { ui.showOverlay = it },
            onBack = canvas.onBack,
            pinchHudFontSize = ui.pinchHudFontSize,
            onPinchHudFontSizeChange = { ui.pinchHudFontSize = it },
            onNavigateToChapter = canvas.onNavigateToChapter,
            ttsState = deps.ttsState,
            ttsController = deps.ttsController,
            isTtsScreenLocked = ui.isTtsScreenLocked,
            onIsTtsFingerScrubbingChange = { ui.isTtsFingerScrubbing = it },
            isAutoScrolling = ui.isAutoScrolling,
            onIsAutoScrollingChange = { ui.isAutoScrolling = it },
            activeJumpSession = ui.activeJumpSession,
            onActiveJumpSessionChange = { ui.activeJumpSession = it },
            onReadiumJumpToTarget = { t, q, cs, ww -> readiumJumpToTarget(t, q, cs, ww) },
            onSearchInitialQueryChange = { ui.searchInitialQuery = it },
            onShowSearchChange = { ui.showSearch = it },
            onNavOverlayInitialTabChange = { ui.navOverlayInitialTab = it },
            audiobookDockedHeightDp = audiobookDockedHeightDp,
            readerFooterHeightDp = readerFooterHeightDp,
            onFooterHeightChanged = onFooterHeightChanged
        )
    } else {
        ReaderCanvasHost(
            activeSession = data.activeSession,
            activeChapter = data.activeChapter,
            currentChapterIndex = data.currentChapterIndex,
            currentChapterProvider = data.currentChapterProvider,
            currentChapterIndexProvider = data.currentChapterIndexProvider,
            bookIndex = data.bookIndex,
            overallProgressFraction = data.overallProgressFraction,
            liveReaderSettings = data.liveReaderSettings,
            onUpdateLiveSettings = data.onUpdateLiveSettings,
            canvasTextColor = data.canvasTextColor,
            effectiveCanvasBg = data.effectiveCanvasBg,
            bodyFontFamily = data.bodyFontFamily,
            fontRegistry = data.fontRegistry,
            compiledReplaceRules = data.compiledReplaceRules,
            chapterHighlightIndex = chapterHighlightIndex,
            bookWideHighlights = data.bookWideHighlights,
            bookmarks = data.bookmarks,
            highlights = data.highlights,
            isCurrentPositionBookmarked = data.isCurrentPositionBookmarked,
            listState = canvas.listState,
            selectionRegistry = canvas.selectionRegistry,
            activeSelection = ui.activeSelection,
            onActiveSelectionChange = { ui.activeSelection = it },
            onLongPressDragStateChange = { dragging, rootPos ->
                ui.isLongPressDraggingSelection = dragging
                ui.longPressDragRootPos = rootPos
            },
            onDraggingSelectionHandleChange = { ui.isDraggingSelectionHandle = it },
            activeJumpSession = ui.activeJumpSession,
            activeJumpSessionProvider = { ui.activeJumpSession },
            onActiveJumpSessionChange = { ui.activeJumpSession = it },
            activeJumpJobProvider = { ui.activeJumpJob },
            onActiveJumpJobChange = { ui.activeJumpJob = it },
            chapterSearchHitsCache = canvas.chapterSearchHitsCache,
            flashJumpBlock = ui.flashJumpBlock,
            onFlashJumpBlock = { ui.flashJumpBlock = it },
            ttsState = deps.ttsState,
            showTtsControls = ui.showTtsControls,
            isTtsScreenLocked = ui.isTtsScreenLocked,
            audiobookDockedHeightDp = audiobookDockedHeightDp,
            onFooterHeightChanged = onFooterHeightChanged,
            onLeadingItemCountChanged = canvas.onContinuousLeadingOffsetChange,
            continuousResetNonce = canvas.continuousResetNonce,
            hasPendingJumpScroll = canvas.hasPendingJumpScroll,
            isAutoScrolling = ui.isAutoScrolling,
            rollingBlindFraction = ui.rollingBlindFraction,
            pinchHudFontSize = ui.pinchHudFontSize,
            onPinchHudFontSizeChange = { ui.pinchHudFontSize = it },
            swipeOffsetX = canvas.swipeOffsetX,
            swipeAlpha = canvas.swipeAlpha,
            chapterSwitchNestedScroll = canvas.chapterSwitchNestedScroll,
            onCanvasBoundsChanged = canvas.onCanvasBoundsChanged,
            onGestureStartedAtEdges = canvas.onGestureStartedAtEdges,
            lastChapterSwitchMsProvider = canvas.lastChapterSwitchMsProvider,
            onLastChapterSwitchMsChange = canvas.onLastChapterSwitchMsChange,
            onLoadedChapter = canvas.onLoadedChapter,
            onPromoteContinuousChapter = canvas.onPromoteContinuousChapter,
            onNavigateToChapter = canvas.onNavigateToChapter,
            onJumpToAnnotationAndRepair = canvas.onJumpToAnnotationAndRepair,
            onReturnToList = { ses ->
                when (ses.mode) {
                    ReaderJumpMode.SEARCH -> {
                        ui.searchInitialQuery = ses.query
                        ui.showSearch = true
                    }
                    ReaderJumpMode.BOOKMARKS -> ui.navOverlayInitialTab = 1
                    ReaderJumpMode.HIGHLIGHTS -> ui.navOverlayInitialTab = 2
                    ReaderJumpMode.NOTES -> ui.navOverlayInitialTab = 3
                }
            },
            onToggleOverlayOrStopScroll = toggleOverlayOrStopScroll,
            onLinkClick = canvas.onLinkClick,
            onLinkClickInChapter = canvas.onLinkClickInChapter,
            onTapHighlight = { hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor ->
                if (!hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()) {
                    onActiveNoteAnchorBottomYChange(anchor.y + with(deps.densityLocal) { 42.dp.toPx() })
                    ui.activeNotePopup = hl to anchor
                } else {
                    ui.activeSelection = buildSelectionForExistingHighlight(
                        hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor,
                        blocks, chapterHighlightIndex, data.compiledReplaceRules
                    )
                }
            },
            onSelectExistingHighlight = { hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor ->
                deps.haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                ui.showOverlay = false
                ui.activeNotePopup = null
                ui.activeSelection = buildSelectionForExistingHighlight(
                    hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor,
                    blocks, chapterHighlightIndex, data.compiledReplaceRules
                )
            },
            onStartSelection = { sel ->
                deps.haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                ui.showOverlay = false
                ui.activeSelection = sel.copy(colorArgb = sel.existingHighlight?.colorArgb ?: data.liveReaderSettings.customHighlightColorArgb)
            },
            onBeginTtsFingerScrub = {
                ui.isTtsFingerScrubbing = true
                deps.ttsController.beginScrollScrub()
            },
            onMoveTtsFingerScrub = { blkIdx, charOff ->
                deps.ttsController.updateScrubTargetAtChar(blkIdx, charOff)
            },
            onCommitTtsFingerScrub = {
                ui.isTtsFingerScrubbing = false
                ui.ttsScrubEdgeRootPos = null
                deps.ttsController.commitScrollScrub()
            },
            onTtsScrubEdgePosChange = { ui.ttsScrubEdgeRootPos = it },
            onToggleBookmark = canvas.onToggleBookmark,
            onOpenIllustration = { path -> ui.viewerIllustrationPath = path },
            prefManager = deps.prefManager,
            repository = deps.repository,
            scope = data.scope,
            haptic = deps.haptic,
            densityLocal = deps.densityLocal
        )
    }
}

@Composable
private fun BoxScope.OmniReaderLoadedChromeArea(
    data: OmniReaderSessionData,
    canvas: OmniReaderCanvasControls,
    ui: OmniReaderOverlayUiState,
    deps: OmniReaderTtsAndDeps,
    readium: OmniReaderReadiumBridgeParams,
    blocks: List<EpubBlock>,
    showAudiobookControls: Boolean,
    onShowAudiobookControlsChange: (Boolean) -> Unit,
    showListenChooser: Boolean,
    onShowListenChooserChange: (Boolean) -> Unit,
    showMenuEditor: Boolean,
    onShowMenuEditorChange: (Boolean) -> Unit,
    readerFooterHeightDp: androidx.compose.ui.unit.Dp,
    readerBottomOverlayHeightDp: androidx.compose.ui.unit.Dp,
    onReaderBottomOverlayHeightChanged: (androidx.compose.ui.unit.Dp) -> Unit,
    onAudiobookDockedHeightChanged: (androidx.compose.ui.unit.Dp) -> Unit,
    onStartOrFocusReadAloud: () -> Unit
) {
    OmniReaderChromeHost(
        context = data.context,
        scope = data.scope,
        epubUri = data.epubUri,
        mediaId = data.mediaId,
        mediaItem = data.mediaItem,
        activeSession = data.activeSession,
        blocks = blocks,
        currentChapterIndex = data.currentChapterIndex,
        readiumChapterIndex = readium.readiumChapterIndex,
        overallProgressFraction = data.overallProgressFraction,
        liveReaderSettings = data.liveReaderSettings,
        onUpdateLiveSettings = data.onUpdateLiveSettings,
        prefManager = deps.prefManager,
        listState = canvas.listState,
        continuousLeadingOffset = canvas.continuousLeadingOffset,
        isCurrentPositionBookmarked = data.isCurrentPositionBookmarked,
        showOverlay = ui.showOverlay,
        onShowOverlayChange = { ui.showOverlay = it },
        showTopOverflowMenu = ui.showTopOverflowMenu,
        onShowTopOverflowMenuChange = { ui.showTopOverflowMenu = it },
        showAudiobookControls = showAudiobookControls,
        onShowAudiobookControlsChange = onShowAudiobookControlsChange,
        showListenChooser = showListenChooser,
        onShowListenChooserChange = onShowListenChooserChange,
        showMenuEditor = showMenuEditor,
        onShowMenuEditorChange = onShowMenuEditorChange,
        readerFooterHeightDp = readerFooterHeightDp,
        readerBottomOverlayHeightDp = readerBottomOverlayHeightDp,
        onReaderBottomOverlayHeightChanged = onReaderBottomOverlayHeightChanged,
        onAudiobookDockedHeightChanged = onAudiobookDockedHeightChanged,
        ttsState = deps.ttsState,
        ttsController = deps.ttsController,
        showTtsControls = ui.showTtsControls,
        isTtsScreenLocked = ui.isTtsScreenLocked,
        onShowTtsControlsChange = { ui.showTtsControls = it },
        onShowTtsConfirmDialogChange = { ui.showTtsConfirmDialog = it },
        onStartOrFocusReadAloud = onStartOrFocusReadAloud,
        onShowBookInfoChange = { ui.showBookInfo = it },
        onNavOverlayInitialTabChange = { ui.navOverlayInitialTab = it },
        onSearchInitialQueryChange = { ui.searchInitialQuery = it },
        onShowSearchChange = { ui.showSearch = it },
        onShowNameReplacementChange = { ui.showNameReplacement = it },
        onShowTypographySheetChange = { ui.showTypographySheet = it },
        onShowAutoScrollSheetChange = { ui.showAutoScrollSheet = it },
        onShowRsvpOverlayChange = { ui.showRsvpOverlay = it },
        onShowPositionHistoryPopupChange = { ui.showPositionHistoryPopup = it },
        onRecordCurrentPositionInHistory = canvas.onRecordCurrentPositionInHistory,
        onNavigateToChapter = canvas.onNavigateToChapter,
        onScrubTargetChapterLoaded = canvas.onScrubTargetChapterLoaded,
        onToggleBookmark = canvas.onToggleBookmark,
        onOpenDetails = canvas.onOpenDetails,
        onOpenReaderSettings = canvas.onOpenReaderSettings,
        onOpenBackupImport = canvas.onOpenBackupImport,
        onBack = canvas.onBack,
        readiumEnabled = readium.readiumEnabled,
        showReadiumSwitch = readium.showReadiumSwitch,
        readiumController = readium.readiumController,
        onToggleReadiumEngine = readium.onToggleReadiumEngine,
        externalHudNotice = data.externalHudNotice,
        isReaderPositionSettled = data.isReaderPositionSettled
    )

    ReaderTtsDockHost(
        ttsController = deps.ttsController,
        ttsState = deps.ttsState,
        listState = canvas.listState,
        liveReaderSettings = data.liveReaderSettings,
        showTtsControls = ui.showTtsControls,
        isScreenLocked = ui.isTtsScreenLocked,
        isTtsFingerScrubbing = ui.isTtsFingerScrubbing,
        prefManager = deps.prefManager,
        scope = data.scope,
        onUpdateLiveSettings = data.onUpdateLiveSettings,
        onOpenVoicePicker = { ui.showTtsVoicePicker = true },
        onOpenOptions = { ui.showTtsOptions = true },
        onLockScreen = {
            ui.isTtsScreenLocked = true
            ui.showTtsControls = false
        },
        onUnlockScreen = { ui.isTtsScreenLocked = false },
        onStopCleanup = {
            ui.showTtsControls = false
            ui.isTtsScreenLocked = false
        },
        modifier = Modifier.fillMaxSize(),
        visibleBlockProvider = if (readium.readiumEnabled) {
            {
                com.omnitrack.app.data.reader.ReadiumParityLogic.blockIndexForProgression(
                    readium.readiumChapterProgression(), blocks.size
                )
            }
        } else null
    )
}

@Composable
private fun OmniReaderLoadedOverlaysArea(
    data: OmniReaderSessionData,
    canvas: OmniReaderCanvasControls,
    ui: OmniReaderOverlayUiState,
    deps: OmniReaderTtsAndDeps,
    readium: OmniReaderReadiumBridgeParams,
    blocks: List<EpubBlock>,
    chapterHighlightIndex: ChapterHighlightIndex,
    activeNoteAnchorBottomY: Float?
) {
    val readiumController = readium.readiumController
    fun readiumTextJump(
        chIdx: Int,
        matchText: String,
        recordHistory: Boolean = true,
        occurrenceInChapter: Int = -1,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false,
        expectedChapterTitle: String = "",
        moonPosHint: Int? = null,
        isBookmarkJump: Boolean = false,
        onResolvedChapter: (suspend (resolvedCh: Int, resolvedBlk: Int, title: String) -> Unit)? = null
    ) {
        performReadiumTextJump(
            scope = data.scope,
            controller = readiumController,
            activeSession = data.activeSession,
            compiledReplaceRules = data.compiledReplaceRules,
            chIdx = chIdx,
            matchText = matchText,
            recordHistory = recordHistory,
            occurrenceInChapter = occurrenceInChapter,
            caseSensitive = caseSensitive,
            wholeWord = wholeWord,
            expectedChapterTitle = expectedChapterTitle,
            moonPosHint = moonPosHint,
            isBookmarkJump = isBookmarkJump,
            onRecordCurrentPositionInHistory = canvas.onRecordCurrentPositionInHistory,
            onLoadedChapter = canvas.onLoadedChapter,
            onResolvedChapter = onResolvedChapter
        )
    }

    OmniReaderOverlaysHost(
        context = data.context,
        scope = data.scope,
        epubUri = data.epubUri,
        mediaId = data.mediaId,
        mediaItem = data.mediaItem,
        bookRuleKey = data.bookRuleKey,
        activeSession = data.activeSession,
        activeChapter = data.activeChapter,
        currentChapterIndex = data.currentChapterIndex,
        overallProgressFraction = data.overallProgressFraction,
        liveReaderSettings = data.liveReaderSettings,
        onUpdateLiveSettings = data.onUpdateLiveSettings,
        repository = deps.repository,
        prefManager = deps.prefManager,
        bookIndex = data.bookIndex,
        indexProgress = data.indexProgress,
        searchHistory = data.searchHistory,
        compiledReplaceRules = data.compiledReplaceRules,
        bookmarks = data.bookmarks,
        highlights = data.highlights,
        sessions = data.sessions,
        totalWordsReadAllBooks = data.totalWordsReadAllBooks,
        illustrations = data.illustrations,
        positionHistory = data.positionHistory,
        activeSelection = ui.activeSelection,
        hideSelectionToolbar = ui.isDraggingSelectionHandle || ui.isLongPressDraggingSelection,
        onActiveSelectionChange = { ui.activeSelection = it },
        editingNoteHighlight = ui.editingNoteHighlight,
        onEditingNoteHighlightChange = { ui.editingNoteHighlight = it },
        activeNotePopup = ui.activeNotePopup,
        activeNoteAnchorBottomY = activeNoteAnchorBottomY,
        onActiveNotePopupChange = { ui.activeNotePopup = it },
        onSelectNoteHighlight = { hl, anchor ->
            val resolvedSpan = chapterHighlightIndex.spanById[hl.id]
            val targetBlk = resolvedSpan?.startBlockIndex ?: hl.blockIndex
            val targetStart = resolvedSpan?.startOffset ?: hl.startOffset
            val targetEnd = if (resolvedSpan != null && resolvedSpan.endBlockIndex == resolvedSpan.startBlockIndex) resolvedSpan.endOffset else hl.endOffset
            val fallbackText = blocks.getOrNull(targetBlk)?.let { ReaderAnnotationLocator.blockPlainText(it, data.compiledReplaceRules) } ?: hl.selectedText
            ui.activeSelection = buildSelectionForExistingHighlight(
                hl, targetBlk, targetStart, targetEnd, fallbackText, anchor ?: Offset.Zero,
                blocks, chapterHighlightIndex, data.compiledReplaceRules
            )
        },
        activeFootnotePopup = ui.activeFootnotePopup,
        onActiveFootnotePopupChange = { ui.activeFootnotePopup = it },
        showPositionHistoryPopup = ui.showPositionHistoryPopup,
        onShowPositionHistoryPopupChange = { ui.showPositionHistoryPopup = it },
        showBookInfo = ui.showBookInfo,
        onShowBookInfoChange = { ui.showBookInfo = it },
        navOverlayInitialTab = ui.navOverlayInitialTab,
        onNavOverlayInitialTabChange = { ui.navOverlayInitialTab = it },
        showSearch = ui.showSearch,
        onShowSearchChange = { ui.showSearch = it },
        searchInitialQuery = ui.searchInitialQuery,
        onSearchInitialQueryChange = { ui.searchInitialQuery = it },
        showNameReplacement = ui.showNameReplacement,
        onShowNameReplacementChange = { ui.showNameReplacement = it },
        showTypographySheet = ui.showTypographySheet,
        readiumEnabled = readium.readiumEnabled,
        onShowTypographySheetChange = { ui.showTypographySheet = it },
        showAutoScrollSheet = ui.showAutoScrollSheet,
        onShowAutoScrollSheetChange = { ui.showAutoScrollSheet = it },
        isAutoScrolling = ui.isAutoScrolling,
        onToggleAutoScrolling = {
            if (readium.readiumEnabled && !ui.isAutoScrolling) {
                data.scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        data.activeSession.loadChapter(readium.readiumChapterIndex, extractImages = false)
                    }
                    canvas.onLoadedChapter(readium.readiumChapterIndex, loaded, 0)
                    ui.isAutoScrolling = true
                }
            } else {
                ui.isAutoScrolling = !ui.isAutoScrolling
            }
        },
        showRsvpOverlay = ui.showRsvpOverlay,
        onShowRsvpOverlayChange = { ui.showRsvpOverlay = it },
        viewerIllustrationPath = ui.viewerIllustrationPath,
        onViewerIllustrationPathChange = { ui.viewerIllustrationPath = it },
        viewerNoteImagePath = ui.viewerNoteImagePath,
        onViewerNoteImagePathChange = { ui.viewerNoteImagePath = it },
        onOpenDetails = canvas.onOpenDetails,
        onPickCustomFontFolder = canvas.onPickCustomFontFolder,
        onRecordCurrentPositionInHistory = canvas.onRecordCurrentPositionInHistory,
        onNavigateToChapter = canvas.onNavigateToChapter,
        onNavigateToTocNode = canvas.onNavigateToTocNode,
        onJumpToIllustration = { illus ->
            dispatchJumpToIllustration(
                illus = illus,
                scope = data.scope,
                readiumEnabled = readium.readiumEnabled,
                readiumController = readiumController,
                activeSession = data.activeSession,
                illustrations = data.illustrations,
                onClearNavOverlay = { ui.navOverlayInitialTab = null },
                onRecordCurrentPositionInHistory = canvas.onRecordCurrentPositionInHistory,
                onLoadedChapter = canvas.onLoadedChapter
            )
        },
        onJumpToAnnotationAndRepair = { chIdx, blkIdx, matchText, onRepair ->
            canvas.onJumpToAnnotationAndRepair(chIdx, blkIdx, matchText, 0, null, false, onRepair)
        },
        onJumpToSearchHitTable = { hitIdx, table, cleanQ, caseSens, whole, totalCh, titles ->
            dispatchSearchHitTableJump(
                hitIdx = hitIdx,
                table = table,
                cleanQ = cleanQ,
                caseSens = caseSens,
                whole = whole,
                totalCh = totalCh,
                titles = titles,
                readiumEnabled = readium.readiumEnabled,
                readiumController = readiumController,
                currentChapterIndex = data.currentChapterIndex,
                listState = canvas.listState,
                activeSession = data.activeSession,
                scope = data.scope,
                activeJumpJobProvider = { ui.activeJumpJob },
                onActiveJumpJobChange = { ui.activeJumpJob = it },
                activeJumpSessionProvider = { ui.activeJumpSession },
                onActiveJumpSessionChange = { ui.activeJumpSession = it },
                onLoadedChapter = canvas.onLoadedChapter,
                onRecordPosition = canvas.onRecordCurrentPositionInHistory,
                onReadiumTextJump = { chIdx, text, occ, cs, ww ->
                    readiumTextJump(chIdx = chIdx, matchText = text, occurrenceInChapter = occ, caseSensitive = cs, wholeWord = ww)
                }
            )
        },
        onJumpToSearchMatchWithContext = { match, allMatches, cleanQ, caseSens, whole ->
            dispatchSearchMatchJump(
                match = match,
                allMatches = allMatches,
                cleanQ = cleanQ,
                caseSens = caseSens,
                whole = whole,
                readiumEnabled = readium.readiumEnabled,
                readiumController = readiumController,
                currentChapterIndex = data.currentChapterIndex,
                listState = canvas.listState,
                activeSession = data.activeSession,
                scope = data.scope,
                activeJumpJobProvider = { ui.activeJumpJob },
                onActiveJumpJobChange = { ui.activeJumpJob = it },
                activeJumpSessionProvider = { ui.activeJumpSession },
                onActiveJumpSessionChange = { ui.activeJumpSession = it },
                onLoadedChapter = canvas.onLoadedChapter,
                onRecordPosition = canvas.onRecordCurrentPositionInHistory,
                onReadiumTextJump = { chIdx, text, occ, cs, ww ->
                    readiumTextJump(chIdx = chIdx, matchText = text, occurrenceInChapter = occ, caseSensitive = cs, wholeWord = ww)
                }
            )
        },
        onJumpToBookmarkWithContext = { bm, allBm ->
            dispatchBookmarkJump(
                bm = bm,
                allBm = allBm,
                readiumEnabled = readium.readiumEnabled,
                readiumController = readiumController,
                currentChapterIndex = data.currentChapterIndex,
                listState = canvas.listState,
                repository = deps.repository,
                activeJumpSessionProvider = { ui.activeJumpSession },
                onActiveJumpSessionChange = { ui.activeJumpSession = it },
                onJumpToAnnotationAndRepair = canvas.onJumpToAnnotationAndRepair,
                onReadiumTextJump = { chIdx, text, expectedTitle, moonPos, isBm, onResolved ->
                    readiumTextJump(
                        chIdx = chIdx,
                        matchText = text,
                        expectedChapterTitle = expectedTitle,
                        moonPosHint = moonPos,
                        isBookmarkJump = isBm,
                        onResolvedChapter = onResolved
                    )
                }
            )
        },
        onJumpToHighlightWithContext = { hl, allItems, isNotes ->
            dispatchHighlightJump(
                hl = hl,
                allItems = allItems,
                isNotes = isNotes,
                readiumEnabled = readium.readiumEnabled,
                readiumController = readiumController,
                currentChapterIndex = data.currentChapterIndex,
                listState = canvas.listState,
                repository = deps.repository,
                activeJumpSessionProvider = { ui.activeJumpSession },
                onActiveJumpSessionChange = { ui.activeJumpSession = it },
                onJumpToAnnotationAndRepair = canvas.onJumpToAnnotationAndRepair,
                onReadiumTextJump = { chIdx, text, expectedTitle, moonPos, onResolved ->
                    readiumTextJump(
                        chIdx = chIdx,
                        matchText = text,
                        expectedChapterTitle = expectedTitle,
                        moonPosHint = moonPos,
                        onResolvedChapter = onResolved
                    )
                }
            )
        },
        onBack = canvas.onBack,
        ttsFilterCount = data.ttsFilterRules.size,
        showTtsVoicePicker = ui.showTtsVoicePicker,
        onShowTtsVoicePickerChange = { ui.showTtsVoicePicker = it },
        showTtsOptions = ui.showTtsOptions,
        onShowTtsOptionsChange = { ui.showTtsOptions = it },
        showTtsCharFilters = ui.showTtsCharFilters,
        onShowTtsCharFiltersChange = { ui.showTtsCharFilters = it },
        showTtsConfirmDialog = ui.showTtsConfirmDialog,
        onShowTtsConfirmDialogChange = { ui.showTtsConfirmDialog = it },
        onConfirmStartTts = {
            ui.showOverlay = false
            ui.showTtsControls = true
            ui.isTtsScreenLocked = false
            val activeChIdx = if (readium.readiumEnabled) readium.readiumChapterIndex else data.currentChapterIndex
            val chMeta = data.activeSession.chapters.getOrNull(activeChIdx)
            deps.ttsController.startFromBlock(
                blocks = blocks,
                startBlockIndex = if (readium.readiumEnabled) {
                    com.omnitrack.app.data.reader.ReadiumParityLogic.blockIndexForProgression(
                        readium.readiumChapterProgression(), blocks.size
                    )
                } else (canvas.listState.firstVisibleItemIndex - canvas.continuousLeadingOffset).coerceIn(0, (blocks.size - 1).coerceAtLeast(0)),
                initialSettings = data.liveReaderSettings,
                replaceRules = data.compiledReplaceRules,
                ttsFilters = data.compiledTtsFilters,
                fishGenerationConfirmed = true,
                playbackContext = TtsPlaybackContext.create(
                    mediaId = data.mediaId,
                    epubUri = data.epubUri,
                    mediaTitle = data.mediaItem?.title,
                    sessionTitle = data.activeSession.title,
                    chapterIndex = activeChIdx,
                    chapterHref = chMeta?.href,
                    chapterTitle = chMeta?.title ?: data.activeChapter.title
                )
            )
        },
        previewVoiceShortName = deps.ttsState.previewVoiceShortName,
        isPreviewLoading = deps.ttsState.isPreviewLoading,
        onPreviewTtsVoice = { voiceShortName -> deps.ttsController.previewEdgeVoice(voiceShortName) },
        onStopPreviewTtsVoice = { deps.ttsController.stopPreview() },
        onOpenSystemTtsSettings = { openAndroidTtsSettings(data.context) },
        rsvpSeedFraction = if (readium.readiumEnabled) readium.readiumChapterProgression().toFloat() else 0f,
        onRestoreHistoryEntry = readium.onRestoreHistoryEntry,
        onSelectionDismissed = { readiumController?.clearSelection() },
        onSelectParagraphOverride = if (readium.readiumEnabled && readiumController != null) {
            {
                dispatchReadiumSelectParagraph(
                    scope = data.scope,
                    readiumController = readiumController,
                    activeSelection = ui.activeSelection,
                    readiumChapterIndex = readium.readiumChapterIndex,
                    onActiveSelectionChange = { ui.activeSelection = it }
                )
            }
        } else null
    )
}
