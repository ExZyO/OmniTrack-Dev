package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
 * Extracted loaded-reader body (canvas, chrome bars, TTS dock, and overlays) so
 * `OmniReaderScreen` stays well under ART's 16,384 DEX instruction JIT limit.
 */
@Composable
internal fun BoxScope.OmniReaderLoadedContent(
    context: Context,
    scope: CoroutineScope,
    epubUri: String,
    mediaId: Long,
    mediaItem: MediaItemEntity?,
    bookRuleKey: String,
    activeSession: EpubBookSession,
    activeChapter: ParsedChapterContent,
    currentChapterIndex: Int,
    currentChapterProvider: () -> ParsedChapterContent?,
    currentChapterIndexProvider: () -> Int,
    bookIndex: EpubBookIndex?,
    indexProgress: Pair<Int, Int>,
    overallProgressFraction: Float,
    liveReaderSettings: ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    canvasTextColor: Color,
    effectiveCanvasBg: Color,
    bodyFontFamily: FontFamily,
    fontRegistry: ReaderFontRegistry = ReaderFontRegistry.DEFAULT,
    compiledReplaceRules: List<CompiledReplaceRule>,
    compiledTtsFilters: List<CompiledReplaceRule>,
    ttsFilterRules: List<ReaderReplaceRuleEntity>,
    currentChapterHighlights: List<ReaderHighlightEntity>,
    bookWideHighlights: List<ReaderHighlightEntity>,
    bookmarks: List<ReaderBookmarkEntity>,
    highlights: List<ReaderHighlightEntity>,
    sessions: List<ReaderSessionEntity>,
    totalWordsReadAllBooks: Long,
    illustrations: List<EpubIllustration>,
    positionHistory: List<ReaderPositionJumpPoint>,
    searchHistory: List<String>,
    isCurrentPositionBookmarked: Boolean,
    listState: LazyListState,
    selectionRegistry: ReaderSelectionLayoutRegistry,
    activeSelection: ActiveInPlaceSelection?,
    onActiveSelectionChange: (ActiveInPlaceSelection?) -> Unit,
    hideSelectionToolbar: Boolean,
    onLongPressDragStateChange: (Boolean, Offset?) -> Unit,
    onDraggingSelectionHandleChange: (Boolean) -> Unit,
    activeNotePopup: Pair<ReaderHighlightEntity, Offset?>?,
    onActiveNotePopupChange: (Pair<ReaderHighlightEntity, Offset?>?) -> Unit,
    editingNoteHighlight: ReaderHighlightEntity?,
    onEditingNoteHighlightChange: (ReaderHighlightEntity?) -> Unit,
    activeFootnotePopup: FootnotePopupState?,
    onActiveFootnotePopupChange: (FootnotePopupState?) -> Unit,
    showPositionHistoryPopup: Boolean,
    onShowPositionHistoryPopupChange: (Boolean) -> Unit,
    showOverlay: Boolean,
    onShowOverlayChange: (Boolean) -> Unit,
    showTopOverflowMenu: Boolean,
    onShowTopOverflowMenuChange: (Boolean) -> Unit,
    showBookInfo: Boolean,
    onShowBookInfoChange: (Boolean) -> Unit,
    navOverlayInitialTab: Int?,
    onNavOverlayInitialTabChange: (Int?) -> Unit,
    showSearch: Boolean,
    onShowSearchChange: (Boolean) -> Unit,
    searchInitialQuery: String,
    onSearchInitialQueryChange: (String) -> Unit,
    showNameReplacement: Boolean,
    onShowNameReplacementChange: (Boolean) -> Unit,
    showTypographySheet: Boolean,
    onShowTypographySheetChange: (Boolean) -> Unit,
    showAutoScrollSheet: Boolean,
    onShowAutoScrollSheetChange: (Boolean) -> Unit,
    isAutoScrolling: Boolean,
    onIsAutoScrollingChange: (Boolean) -> Unit,
    showRsvpOverlay: Boolean,
    onShowRsvpOverlayChange: (Boolean) -> Unit,
    rollingBlindFraction: Float,
    viewerIllustrationPath: String?,
    onViewerIllustrationPathChange: (String?) -> Unit,
    viewerNoteImagePath: String?,
    onViewerNoteImagePathChange: (String?) -> Unit,
    activeJumpSession: ReaderJumpSession?,
    activeJumpSessionProvider: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    activeJumpJobProvider: () -> Job?,
    onActiveJumpJobChange: (Job?) -> Unit,
    chapterSearchHitsCache: HashMap<String, List<LocatedAnnotation>>,
    flashJumpBlock: Pair<Int, Int>?,
    onFlashJumpBlock: (Pair<Int, Int>?) -> Unit,
    pinchHudFontSize: Int?,
    onPinchHudFontSizeChange: (Int?) -> Unit,
    swipeOffsetX: Animatable<Float, AnimationVector1D>,
    swipeAlpha: Animatable<Float, AnimationVector1D>,
    chapterSwitchNestedScroll: NestedScrollConnection,
    onCanvasBoundsChanged: (Float, Float) -> Unit,
    onGestureStartedAtEdges: (Boolean, Boolean) -> Unit,
    lastChapterSwitchMsProvider: () -> Long,
    onLastChapterSwitchMsChange: (Long) -> Unit,
    onLoadedChapter: (chIdx: Int, loaded: ParsedChapterContent, destBlk: Int) -> Unit,
    onPromoteContinuousChapter: (loaded: ParsedChapterContent, blockIdx: Int, scrollOffsetPx: Int) -> Unit = { _, _, _ -> },
    continuousLeadingOffset: Int = 0,
    onContinuousLeadingOffsetChange: (Int) -> Unit = {},
    continuousResetNonce: Int = 0,
    hasPendingJumpScroll: Boolean = false,
    onScrubTargetChapterLoaded: (targetCh: Int, targetBlk: Int, loaded: ParsedChapterContent) -> Unit,
    onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit,
    onNavigateToTocNode: (EpubTocNode) -> Unit,
    onJumpToAnnotationAndRepair: (Int, Int, String, Int, String?, Boolean, suspend (Int, Int, Int, Int, String) -> Unit) -> Unit,
    onRecordCurrentPositionInHistory: () -> Unit,
    onLinkClick: (String, String, Offset) -> Unit,
    onLinkClickInChapter: ((chapterIndex: Int, href: String, label: String, anchorOffset: Offset) -> Unit)? = null,
    onToggleBookmark: () -> Unit,
    onOpenDetails: ((Long) -> Unit)?,
    onOpenReaderSettings: () -> Unit,
    onOpenBackupImport: () -> Unit = {},
    externalHudNotice: Pair<String, Int>? = null,
    isReaderPositionSettled: Boolean = true,
    onPickCustomFontFolder: () -> Unit,
    onBack: () -> Unit,
    ttsController: ReaderTtsController,
    ttsState: ReaderTtsUiState,
    showTtsControls: Boolean,
    onShowTtsControlsChange: (Boolean) -> Unit,
    isTtsScreenLocked: Boolean,
    onIsTtsScreenLockedChange: (Boolean) -> Unit,
    isTtsFingerScrubbing: Boolean,
    onIsTtsFingerScrubbingChange: (Boolean) -> Unit,
    onTtsScrubEdgePosChange: (Offset?) -> Unit,
    showTtsVoicePicker: Boolean,
    onShowTtsVoicePickerChange: (Boolean) -> Unit,
    showTtsOptions: Boolean,
    onShowTtsOptionsChange: (Boolean) -> Unit,
    showTtsCharFilters: Boolean,
    onShowTtsCharFiltersChange: (Boolean) -> Unit,
    showTtsConfirmDialog: Boolean,
    onShowTtsConfirmDialogChange: (Boolean) -> Unit,
    prefManager: PreferenceManager,
    repository: MediaRepository,
    haptic: HapticFeedback,
    densityLocal: Density,
    // Readium (Build 1) canvas swap; defaults keep native-only call sites valid.
    readiumEnabled: Boolean = false,
    showReadiumSwitch: Boolean = false,
    readiumController: ReadiumReaderController? = null,
    readiumInitialLocatorJson: String? = null,
    onReadiumLocatorChanged: (progression: Float, chapterIndex: Int, locatorJson: String) -> Unit =
        { _, _, _ -> },
    onReadiumLiveChapterProgressionChanged: (Double) -> Unit = {},
    onToggleReadiumEngine: (Boolean) -> Unit = {},
    onReadiumFallbackToNative: () -> Unit = {},
    onOpenReadiumIllustrationHref: (String) -> Unit = {},
    readiumChapterIndex: Int = 0,
    readiumChapterProgression: () -> Double = { 0.0 },
    onReadiumFootnoteHref: (String, String) -> Unit = { _, _ -> },
    onRestoreHistoryEntry: ((ReaderPositionJumpPoint) -> Unit)? = null
) {
    val blocks = activeChapter.blocks
    val chapterHighlightIndex = remember(blocks, currentChapterHighlights, compiledReplaceRules) {
        val index = ReaderAnnotationLocator.buildChapterHighlightIndex(blocks, currentChapterHighlights, compiledReplaceRules)
        val unresolved = currentChapterHighlights.filter { it.id !in index.spanById }
        AppLogger.d(
            "ReaderHighlights",
            "chapterIndex=$currentChapterIndex totalForBook=${highlights.size} chapterHighlights=${currentChapterHighlights.size} resolved=${currentChapterHighlights.size - unresolved.size} unresolved=${unresolved.size}" +
                (unresolved.firstOrNull()?.selectedText?.let { " sampleUnresolved=${it.replace('\n', ' ').take(80)}" } ?: "")
        )
        index
    }

    val readiumChapterTitles = remember(activeSession) {
        activeSession.chapters.map { it.title }
    }
    // Session chapter hrefs: the canvas maps session indices to Readium
    // readingOrder indices by href, since the two lists can differ (ZIP
    // fallback session = full OPF spine; Readium may drop spine items).
    val readiumChapterHrefs = remember(activeSession) {
        activeSession.chapters.map { it.href }
    }
    val currentChapterPlainText = remember(activeChapter, compiledReplaceRules) {
        activeChapter.blocks.joinToString("\n") { b ->
            ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
        }
    }
    var activeNoteAnchorBottomY by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<Float?>(null)
    }
    var showAudiobookControls by remember { mutableStateOf(false) }
    var showListenChooser by remember { mutableStateOf(false) }
    var showMenuEditor by remember { mutableStateOf(false) }
    var audiobookDockedHeightDp by remember { mutableStateOf(0.dp) }
    var readerBottomOverlayHeightDp by remember { mutableStateOf(0.dp) }
    var readerFooterHeightDp by remember { mutableStateOf(44.dp) }

    val startOrFocusReadAloud: () -> Unit = {
        onShowOverlayChange(false)
        onIsTtsScreenLockedChange(false)
        onIsAutoScrollingChange(false)
        if (ttsState.isActive) {
            onShowTtsControlsChange(true)
        } else if (readiumEnabled) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    activeSession.loadChapter(readiumChapterIndex)
                }
                onLoadedChapter(readiumChapterIndex, loaded, 0)
                val startBlock = com.omnitrack.app.data.reader
                    .ReadiumParityLogic.blockIndexForProgression(
                        readiumChapterProgression(), loaded.blocks.size)
                if (liveReaderSettings.ttsConfirmBeforeSpeak) {
                    onShowTtsConfirmDialogChange(true)
                } else {
                    onShowTtsControlsChange(true)
                    ttsController.startFromBlock(
                        blocks = loaded.blocks,
                        startBlockIndex = startBlock,
                        initialSettings = liveReaderSettings,
                        replaceRules = compiledReplaceRules,
                        ttsFilters = compiledTtsFilters
                    )
                }
            }
        } else if (liveReaderSettings.ttsConfirmBeforeSpeak) {
            onShowTtsConfirmDialogChange(true)
        } else {
            onShowTtsControlsChange(true)
            ttsController.startFromBlock(
                blocks = blocks,
                startBlockIndex = (listState.firstVisibleItemIndex - continuousLeadingOffset).coerceIn(0, (blocks.size - 1).coerceAtLeast(0)),
                initialSettings = liveReaderSettings,
                replaceRules = compiledReplaceRules,
                ttsFilters = compiledTtsFilters
            )
        }
    }

    // Readium text-context jump: resolves off-by-one imported chapters (via locateInBlocks +
    // nearby/FTS search + chapter-title match), builds exact locator context, and jumps.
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
            scope = scope,
            controller = readiumController,
            activeSession = activeSession,
            compiledReplaceRules = compiledReplaceRules,
            chIdx = chIdx,
            matchText = matchText,
            recordHistory = recordHistory,
            occurrenceInChapter = occurrenceInChapter,
            caseSensitive = caseSensitive,
            wholeWord = wholeWord,
            expectedChapterTitle = expectedChapterTitle,
            moonPosHint = moonPosHint,
            isBookmarkJump = isBookmarkJump,
            onRecordCurrentPositionInHistory = onRecordCurrentPositionInHistory,
            onLoadedChapter = onLoadedChapter,
            onResolvedChapter = onResolvedChapter
        )
    }
    // Jump-bar prev/next: exact locator if stored, else text-context
    // jump (loads native chapter via onLoadedChapter, query fallback).
    fun readiumJumpToTarget(
        t: ReaderJumpTarget,
        fallbackQuery: String,
        caseSensitive: Boolean = false,
        wholeWord: Boolean = false
    ) {
        val isBmTarget = t.bookmarkId > 0L
        val restored = t.locatorJson
            ?.takeIf { it.isNotBlank() }
            ?.let { readiumController?.goLocatorJson(it, isBookmarkJump = isBmTarget) } == true
        if (!restored) {
            // occurrenceInChapter counts query occurrences, so jump by
            // query (not snippet) when it is known.
            if (t.occurrenceInChapter >= 0 && fallbackQuery.isNotBlank()) {
                readiumTextJump(
                    chIdx = t.chapterIndex,
                    matchText = fallbackQuery,
                    recordHistory = false,
                    occurrenceInChapter = t.occurrenceInChapter,
                    caseSensitive = caseSensitive,
                    wholeWord = wholeWord
                )
            } else {
                readiumTextJump(
                    chIdx = t.chapterIndex,
                    matchText = t.matchText.ifBlank { fallbackQuery },
                    recordHistory = false,
                    caseSensitive = caseSensitive,
                    wholeWord = wholeWord,
                    moonPosHint = ReaderAnnotationLocator.extractMoonPosHint(t.locatorJson)
                        ?: t.scrollOffsetPx.takeIf { t.blockIndex == 0 && it > 120 && t.locatorJson.isNullOrBlank() },
                    isBookmarkJump = isBmTarget
                )
            }
        }
    }
    val toggleOverlayOrStopScroll: () -> Unit = {
        when {
            isTtsScreenLocked -> Unit
            activeNotePopup != null -> onActiveNotePopupChange(null)
            activeFootnotePopup != null -> onActiveFootnotePopupChange(null)
            ttsState.isActive -> {
                if (!showTtsControls) {
                    if (ttsState.isPlaying && !ttsState.isBuffering) ttsController.pause()
                    onShowTtsControlsChange(true)
                } else {
                    onShowTtsControlsChange(false)
                    if (!ttsState.isPlaying) ttsController.playOrPause()
                }
            }
            isAutoScrolling -> onIsAutoScrollingChange(false)
            else -> onShowOverlayChange(!showOverlay)
        }
    }

    if (readiumEnabled && readiumController != null) {
        OmniReaderReadiumCanvasSection(
            epubUri = epubUri,
            scope = scope,
            prefManager = prefManager,
            activeSession = activeSession,
            blocks = blocks,
            currentChapterIndex = currentChapterIndex,
            readiumChapterIndex = readiumChapterIndex,
            readiumChapterTitles = readiumChapterTitles,
            readiumChapterHrefs = readiumChapterHrefs,
            currentChapterPlainText = currentChapterPlainText,
            bookIndex = bookIndex,
            liveReaderSettings = liveReaderSettings,
            onUpdateLiveSettings = onUpdateLiveSettings,
            effectiveCanvasBg = effectiveCanvasBg,
            compiledReplaceRules = compiledReplaceRules,
            readiumController = readiumController,
            readiumInitialLocatorJson = readiumInitialLocatorJson,
            isCurrentPositionBookmarked = isCurrentPositionBookmarked,
            onToggleBookmark = onToggleBookmark,
            toggleOverlayOrStopScroll = toggleOverlayOrStopScroll,
            onOpenReadiumIllustrationHref = onOpenReadiumIllustrationHref,
            onReadiumLocatorChanged = onReadiumLocatorChanged,
            onReadiumLiveChapterProgressionChanged = onReadiumLiveChapterProgressionChanged,
            onReadiumFallbackToNative = onReadiumFallbackToNative,
            highlights = highlights,
            activeSelection = activeSelection,
            onActiveSelectionChange = onActiveSelectionChange,
            onDraggingSelectionHandleChange = onDraggingSelectionHandleChange,
            activeNotePopup = activeNotePopup,
            onActiveNotePopupChange = onActiveNotePopupChange,
            onActiveNoteAnchorBottomYChange = { activeNoteAnchorBottomY = it },
            activeFootnotePopup = activeFootnotePopup,
            onActiveFootnotePopupChange = onActiveFootnotePopupChange,
            onReadiumFootnoteHref = onReadiumFootnoteHref,
            onShowOverlayChange = onShowOverlayChange,
            onBack = onBack,
            pinchHudFontSize = pinchHudFontSize,
            onPinchHudFontSizeChange = onPinchHudFontSizeChange,
            onNavigateToChapter = onNavigateToChapter,
            ttsState = ttsState,
            ttsController = ttsController,
            isTtsScreenLocked = isTtsScreenLocked,
            onIsTtsFingerScrubbingChange = onIsTtsFingerScrubbingChange,
            isAutoScrolling = isAutoScrolling,
            onIsAutoScrollingChange = onIsAutoScrollingChange,
            activeJumpSession = activeJumpSession,
            onActiveJumpSessionChange = onActiveJumpSessionChange,
            onReadiumJumpToTarget = { t, q, cs, ww -> readiumJumpToTarget(t, q, cs, ww) },
            onSearchInitialQueryChange = onSearchInitialQueryChange,
            onShowSearchChange = onShowSearchChange,
            onNavOverlayInitialTabChange = onNavOverlayInitialTabChange,
            audiobookDockedHeightDp = audiobookDockedHeightDp,
            readerFooterHeightDp = readerFooterHeightDp,
            onFooterHeightChanged = { readerFooterHeightDp = it }
        )
    } else {
    ReaderCanvasHost(
        activeSession = activeSession,
        activeChapter = activeChapter,
        currentChapterIndex = currentChapterIndex,
        currentChapterProvider = currentChapterProvider,
        currentChapterIndexProvider = currentChapterIndexProvider,
        bookIndex = bookIndex,
        overallProgressFraction = overallProgressFraction,
        liveReaderSettings = liveReaderSettings,
        onUpdateLiveSettings = onUpdateLiveSettings,
        canvasTextColor = canvasTextColor,
        effectiveCanvasBg = effectiveCanvasBg,
        bodyFontFamily = bodyFontFamily,
        fontRegistry = fontRegistry,
        compiledReplaceRules = compiledReplaceRules,
        chapterHighlightIndex = chapterHighlightIndex,
        bookWideHighlights = bookWideHighlights,
        bookmarks = bookmarks,
        highlights = highlights,
        isCurrentPositionBookmarked = isCurrentPositionBookmarked,
        listState = listState,
        selectionRegistry = selectionRegistry,
        activeSelection = activeSelection,
        onActiveSelectionChange = onActiveSelectionChange,
        onLongPressDragStateChange = onLongPressDragStateChange,
        onDraggingSelectionHandleChange = onDraggingSelectionHandleChange,
        activeJumpSession = activeJumpSession,
        activeJumpSessionProvider = activeJumpSessionProvider,
        onActiveJumpSessionChange = onActiveJumpSessionChange,
        activeJumpJobProvider = activeJumpJobProvider,
        onActiveJumpJobChange = onActiveJumpJobChange,
        chapterSearchHitsCache = chapterSearchHitsCache,
        flashJumpBlock = flashJumpBlock,
        onFlashJumpBlock = onFlashJumpBlock,
        ttsState = ttsState,
        showTtsControls = showTtsControls,
        isTtsScreenLocked = isTtsScreenLocked,
        audiobookDockedHeightDp = audiobookDockedHeightDp,
        onFooterHeightChanged = { readerFooterHeightDp = it },
        onLeadingItemCountChanged = onContinuousLeadingOffsetChange,
        continuousResetNonce = continuousResetNonce,
        hasPendingJumpScroll = hasPendingJumpScroll,
        isAutoScrolling = isAutoScrolling,
        rollingBlindFraction = rollingBlindFraction,
        pinchHudFontSize = pinchHudFontSize,
        onPinchHudFontSizeChange = onPinchHudFontSizeChange,
        swipeOffsetX = swipeOffsetX,
        swipeAlpha = swipeAlpha,
        chapterSwitchNestedScroll = chapterSwitchNestedScroll,
        onCanvasBoundsChanged = onCanvasBoundsChanged,
        onGestureStartedAtEdges = onGestureStartedAtEdges,
        lastChapterSwitchMsProvider = lastChapterSwitchMsProvider,
        onLastChapterSwitchMsChange = onLastChapterSwitchMsChange,
        onLoadedChapter = onLoadedChapter,
        onPromoteContinuousChapter = onPromoteContinuousChapter,
        onNavigateToChapter = onNavigateToChapter,
        onJumpToAnnotationAndRepair = onJumpToAnnotationAndRepair,
        onReturnToList = { ses ->
            when (ses.mode) {
                ReaderJumpMode.SEARCH -> {
                    onSearchInitialQueryChange(ses.query)
                    onShowSearchChange(true)
                }
                ReaderJumpMode.BOOKMARKS -> onNavOverlayInitialTabChange(1)
                ReaderJumpMode.HIGHLIGHTS -> onNavOverlayInitialTabChange(2)
                ReaderJumpMode.NOTES -> onNavOverlayInitialTabChange(3)
            }
        },
        onToggleOverlayOrStopScroll = toggleOverlayOrStopScroll,
        onLinkClick = onLinkClick,
        onLinkClickInChapter = onLinkClickInChapter,
        onTapHighlight = { hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor ->
            if (!hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()) {
                activeNoteAnchorBottomY = anchor.y + with(densityLocal) { 42.dp.toPx() }
                onActiveNotePopupChange(hl to anchor)
            } else {
                onActiveSelectionChange(
                    buildSelectionForExistingHighlight(
                        hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor,
                        blocks, chapterHighlightIndex, compiledReplaceRules
                    )
                )
            }
        },
        onSelectExistingHighlight = { hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onShowOverlayChange(false)
            onActiveNotePopupChange(null)
            onActiveSelectionChange(
                buildSelectionForExistingHighlight(
                    hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor,
                    blocks, chapterHighlightIndex, compiledReplaceRules
                )
            )
        },
        onStartSelection = { sel ->
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onShowOverlayChange(false)
            onActiveSelectionChange(
                sel.copy(colorArgb = sel.existingHighlight?.colorArgb ?: liveReaderSettings.customHighlightColorArgb)
            )
        },
        onBeginTtsFingerScrub = {
            onIsTtsFingerScrubbingChange(true)
            ttsController.beginScrollScrub()
        },
        onMoveTtsFingerScrub = { blkIdx, charOff ->
            ttsController.updateScrubTargetAtChar(blkIdx, charOff)
        },
        onCommitTtsFingerScrub = {
            onIsTtsFingerScrubbingChange(false)
            onTtsScrubEdgePosChange(null)
            ttsController.commitScrollScrub()
        },
        onTtsScrubEdgePosChange = onTtsScrubEdgePosChange,
        onToggleBookmark = onToggleBookmark,
        onOpenIllustration = { path -> onViewerIllustrationPathChange(path) },
        prefManager = prefManager,
        repository = repository,
        scope = scope,
        haptic = haptic,
        densityLocal = densityLocal
    )
    }

    OmniReaderChromeHost(
        context = context,
        scope = scope,
        epubUri = epubUri,
        mediaId = mediaId,
        mediaItem = mediaItem,
        activeSession = activeSession,
        blocks = blocks,
        currentChapterIndex = currentChapterIndex,
        readiumChapterIndex = readiumChapterIndex,
        overallProgressFraction = overallProgressFraction,
        liveReaderSettings = liveReaderSettings,
        onUpdateLiveSettings = onUpdateLiveSettings,
        prefManager = prefManager,
        listState = listState,
        continuousLeadingOffset = continuousLeadingOffset,
        isCurrentPositionBookmarked = isCurrentPositionBookmarked,
        showOverlay = showOverlay,
        onShowOverlayChange = onShowOverlayChange,
        showTopOverflowMenu = showTopOverflowMenu,
        onShowTopOverflowMenuChange = onShowTopOverflowMenuChange,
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
        ttsState = ttsState,
        ttsController = ttsController,
        showTtsControls = showTtsControls,
        isTtsScreenLocked = isTtsScreenLocked,
        onShowTtsControlsChange = onShowTtsControlsChange,
        onShowTtsConfirmDialogChange = onShowTtsConfirmDialogChange,
        onStartOrFocusReadAloud = startOrFocusReadAloud,
        onShowBookInfoChange = onShowBookInfoChange,
        onNavOverlayInitialTabChange = onNavOverlayInitialTabChange,
        onSearchInitialQueryChange = onSearchInitialQueryChange,
        onShowSearchChange = onShowSearchChange,
        onShowNameReplacementChange = onShowNameReplacementChange,
        onShowTypographySheetChange = onShowTypographySheetChange,
        onShowAutoScrollSheetChange = onShowAutoScrollSheetChange,
        onShowRsvpOverlayChange = onShowRsvpOverlayChange,
        onShowPositionHistoryPopupChange = onShowPositionHistoryPopupChange,
        onRecordCurrentPositionInHistory = onRecordCurrentPositionInHistory,
        onNavigateToChapter = onNavigateToChapter,
        onScrubTargetChapterLoaded = onScrubTargetChapterLoaded,
        onToggleBookmark = onToggleBookmark,
        onOpenDetails = onOpenDetails,
        onOpenReaderSettings = onOpenReaderSettings,
        onOpenBackupImport = onOpenBackupImport,
        onBack = onBack,
        readiumEnabled = readiumEnabled,
        showReadiumSwitch = showReadiumSwitch,
        readiumController = readiumController,
        onToggleReadiumEngine = onToggleReadiumEngine,
        externalHudNotice = externalHudNotice,
        isReaderPositionSettled = isReaderPositionSettled
    )

    ReaderTtsDockHost(
        ttsController = ttsController,
        ttsState = ttsState,
        listState = listState,
        liveReaderSettings = liveReaderSettings,
        showTtsControls = showTtsControls,
        isScreenLocked = isTtsScreenLocked,
        isTtsFingerScrubbing = isTtsFingerScrubbing,
        prefManager = prefManager,
        scope = scope,
        onUpdateLiveSettings = onUpdateLiveSettings,
        onOpenVoicePicker = { onShowTtsVoicePickerChange(true) },
        onOpenOptions = { onShowTtsOptionsChange(true) },
        onLockScreen = {
            onIsTtsScreenLockedChange(true)
            onShowTtsControlsChange(false)
        },
        onUnlockScreen = { onIsTtsScreenLockedChange(false) },
        onStopCleanup = {
            onShowTtsControlsChange(false)
            onIsTtsScreenLockedChange(false)
        },
        modifier = Modifier.fillMaxSize(),
        visibleBlockProvider = if (readiumEnabled) {
            {
                com.omnitrack.app.data.reader.ReadiumParityLogic
                    .blockIndexForProgression(
                        readiumChapterProgression(), blocks.size)
            }
        } else null
    )

    OmniReaderOverlaysHost(
        context = context,
        scope = scope,
        epubUri = epubUri,
        mediaId = mediaId,
        mediaItem = mediaItem,
        bookRuleKey = bookRuleKey,
        activeSession = activeSession,
        activeChapter = activeChapter,
        currentChapterIndex = currentChapterIndex,
        overallProgressFraction = overallProgressFraction,
        liveReaderSettings = liveReaderSettings,
        onUpdateLiveSettings = onUpdateLiveSettings,
        repository = repository,
        prefManager = prefManager,
        bookIndex = bookIndex,
        indexProgress = indexProgress,
        searchHistory = searchHistory,
        compiledReplaceRules = compiledReplaceRules,
        bookmarks = bookmarks,
        highlights = highlights,
        sessions = sessions,
        totalWordsReadAllBooks = totalWordsReadAllBooks,
        illustrations = illustrations,
        positionHistory = positionHistory,
        activeSelection = activeSelection,
        hideSelectionToolbar = hideSelectionToolbar,
        onActiveSelectionChange = onActiveSelectionChange,
        editingNoteHighlight = editingNoteHighlight,
        onEditingNoteHighlightChange = onEditingNoteHighlightChange,
        activeNotePopup = activeNotePopup,
        activeNoteAnchorBottomY = activeNoteAnchorBottomY,
        onActiveNotePopupChange = onActiveNotePopupChange,
        onSelectNoteHighlight = { hl, anchor ->
            val resolvedSpan = chapterHighlightIndex.spanById[hl.id]
            val targetBlk = resolvedSpan?.startBlockIndex ?: hl.blockIndex
            val targetStart = resolvedSpan?.startOffset ?: hl.startOffset
            val targetEnd = if (resolvedSpan != null && resolvedSpan.endBlockIndex == resolvedSpan.startBlockIndex) {
                resolvedSpan.endOffset
            } else {
                hl.endOffset
            }
            val fallbackText = blocks.getOrNull(targetBlk)
                ?.let { ReaderAnnotationLocator.blockPlainText(it, compiledReplaceRules) }
                ?: hl.selectedText
            onActiveSelectionChange(
                buildSelectionForExistingHighlight(
                    hl, targetBlk, targetStart, targetEnd, fallbackText, anchor ?: Offset.Zero,
                    blocks, chapterHighlightIndex, compiledReplaceRules
                )
            )
        },
        activeFootnotePopup = activeFootnotePopup,
        onActiveFootnotePopupChange = onActiveFootnotePopupChange,
        showPositionHistoryPopup = showPositionHistoryPopup,
        onShowPositionHistoryPopupChange = onShowPositionHistoryPopupChange,
        showBookInfo = showBookInfo,
        onShowBookInfoChange = onShowBookInfoChange,
        navOverlayInitialTab = navOverlayInitialTab,
        onNavOverlayInitialTabChange = onNavOverlayInitialTabChange,
        showSearch = showSearch,
        onShowSearchChange = onShowSearchChange,
        searchInitialQuery = searchInitialQuery,
        onSearchInitialQueryChange = onSearchInitialQueryChange,
        showNameReplacement = showNameReplacement,
        onShowNameReplacementChange = onShowNameReplacementChange,
        showTypographySheet = showTypographySheet,
        readiumEnabled = readiumEnabled,
        onShowTypographySheetChange = onShowTypographySheetChange,
        showAutoScrollSheet = showAutoScrollSheet,
        onShowAutoScrollSheetChange = onShowAutoScrollSheetChange,
        isAutoScrolling = isAutoScrolling,
        onToggleAutoScrolling = {
            if (readiumEnabled && !isAutoScrolling) {
                // Load native chapter for RSVP words / seed first.
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        activeSession.loadChapter(readiumChapterIndex, extractImages = false)
                    }
                    onLoadedChapter(readiumChapterIndex, loaded, 0)
                    onIsAutoScrollingChange(true)
                }
            } else {
                onIsAutoScrollingChange(!isAutoScrolling)
            }
        },
        showRsvpOverlay = showRsvpOverlay,
        onShowRsvpOverlayChange = onShowRsvpOverlayChange,
        viewerIllustrationPath = viewerIllustrationPath,
        onViewerIllustrationPathChange = onViewerIllustrationPathChange,
        viewerNoteImagePath = viewerNoteImagePath,
        onViewerNoteImagePathChange = onViewerNoteImagePathChange,
        onOpenDetails = onOpenDetails,
        onPickCustomFontFolder = onPickCustomFontFolder,
        onRecordCurrentPositionInHistory = onRecordCurrentPositionInHistory,
        onNavigateToChapter = onNavigateToChapter,
        onNavigateToTocNode = onNavigateToTocNode,
        onJumpToIllustration = { illus ->
            onNavOverlayInitialTabChange(null)
            onRecordCurrentPositionInHistory()
            val targetName = illus.fileName.substringAfterLast('/').lowercase()
            val targetZipTail = illus.resolvedZipHref.substringAfterLast('/').lowercase()
            if (readiumEnabled && readiumController != null) {
                readiumController.goIllustration(
                    chapterIndex = illus.chapterIndex,
                    fileName = targetName,
                    zipHrefTail = targetZipTail
                )
            } else {
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        activeSession.loadChapter(illus.chapterIndex)
                    }
                    val chapterIllusBlocks = loaded.blocks.withIndex().filter { it.value is EpubBlock.Illustration }
                    val matchedBlk = chapterIllusBlocks.firstOrNull { (_, blk) ->
                        val img = blk as EpubBlock.Illustration
                        img.filePath.equals(illus.filePath, ignoreCase = true) ||
                            (targetName.isNotBlank() && img.filePath.substringAfterLast('/').equals(targetName, ignoreCase = true)) ||
                            (targetZipTail.isNotBlank() && img.filePath.lowercase().contains(targetZipTail))
                    }?.index ?: run {
                        val allIllus = illustrations.ifEmpty { activeSession.getCurrentIllustrationsSnapshot() }
                        val sameChapter = allIllus.filter { it.chapterIndex == illus.chapterIndex }
                        val ordinal = sameChapter.indexOfFirst { it.filePath == illus.filePath && it.index == illus.index }
                        chapterIllusBlocks.getOrNull(ordinal)?.index ?: chapterIllusBlocks.firstOrNull()?.index ?: 0
                    }
                    // Jump atomically with pre-loaded chapter & target block so chapter top never flashes
                    onLoadedChapter(illus.chapterIndex, loaded, matchedBlk)
                }
            }
        },
        onJumpToAnnotationAndRepair = { chIdx, blkIdx, matchText, onRepair ->
            onJumpToAnnotationAndRepair(chIdx, blkIdx, matchText, 0, null, false, onRepair)
        },
        onJumpToSearchHitTable = { hitIdx, table, cleanQ, caseSens, whole, totalCh, titles ->
            if (readiumEnabled) {
                table.chapterIndices.getOrNull(hitIdx)?.let { chIdx ->
                    onActiveJumpSessionChange(
                        ReaderJumpSession(
                            mode = ReaderJumpMode.SEARCH, query = cleanQ,
                            targets = emptyList(), currentIndex = hitIdx,
                            originChapterIndex = currentChapterIndex,
                            originBlockIndex = 0, originScrollOffsetPx = 0,
                            caseSensitive = caseSens, wholeWord = whole,
                            searchHitTable = table, totalChapters = totalCh,
                            searchChapterTitles = titles,
                            originLocatorJson = readiumController
                                ?.currentLocatorJson()
                        )
                    )
                    readiumTextJump(
                        chIdx = chIdx,
                        matchText = cleanQ,
                        occurrenceInChapter = table.occurrencesInChapter.getOrNull(hitIdx) ?: -1,
                        caseSensitive = caseSens,
                        wholeWord = whole
                    )
                }
            } else launchSearchHitTableJump(
                hitIdx = hitIdx,
                table = table,
                cleanQ = cleanQ,
                caseSens = caseSens,
                whole = whole,
                totalCh = totalCh,
                titles = titles,
                currentChapterIndex = currentChapterIndex,
                listState = listState,
                activeSession = activeSession,
                scope = scope,
                activeJumpJobProvider = activeJumpJobProvider,
                onActiveJumpJobChange = onActiveJumpJobChange,
                activeJumpSessionProvider = activeJumpSessionProvider,
                onActiveJumpSessionChange = onActiveJumpSessionChange,
                onLoadedChapter = onLoadedChapter,
                onRecordPosition = onRecordCurrentPositionInHistory
            )
        },
        onJumpToSearchMatchWithContext = { match, allMatches, cleanQ, caseSens, whole ->
            if (readiumEnabled) {
                onActiveJumpSessionChange(
                    ReaderJumpSession(
                        mode = ReaderJumpMode.SEARCH, query = cleanQ,
                        targets = allMatches.map { m ->
                            ReaderJumpTarget(
                                chapterIndex = m.chapterIndex, blockIndex = 0,
                                matchText = m.snippet, label = m.chapterTitle,
                                occurrenceInChapter = m.matchOccurrenceInChapter)
                        },
                        currentIndex = allMatches.indexOfFirst {
                            it.chapterIndex == match.chapterIndex &&
                                it.matchOccurrenceInChapter ==
                                match.matchOccurrenceInChapter
                        }.coerceAtLeast(0),
                        originChapterIndex = currentChapterIndex,
                        originBlockIndex = 0, originScrollOffsetPx = 0,
                        caseSensitive = caseSens, wholeWord = whole,
                        originLocatorJson = readiumController
                            ?.currentLocatorJson()
                    )
                )
                readiumTextJump(
                    chIdx = match.chapterIndex,
                    matchText = cleanQ,
                    occurrenceInChapter = match.matchOccurrenceInChapter,
                    caseSensitive = caseSens,
                    wholeWord = whole
                )
            } else launchLegacySearchMatchJump(
                match = match,
                allMatches = allMatches,
                cleanQ = cleanQ,
                caseSens = caseSens,
                whole = whole,
                currentChapterIndex = currentChapterIndex,
                listState = listState,
                activeSession = activeSession,
                scope = scope,
                activeJumpJobProvider = activeJumpJobProvider,
                onActiveJumpJobChange = onActiveJumpJobChange,
                activeJumpSessionProvider = activeJumpSessionProvider,
                onActiveJumpSessionChange = onActiveJumpSessionChange,
                onLoadedChapter = onLoadedChapter,
                onRecordPosition = onRecordCurrentPositionInHistory
            )
        },
        onJumpToBookmarkWithContext = { bm, allBm ->
            if (readiumEnabled) {
                onActiveJumpSessionChange(
                    ReaderJumpSession(
                        mode = ReaderJumpMode.BOOKMARKS, query = "",
                        targets = allBm.map { b ->
                            ReaderJumpTarget(
                                chapterIndex = b.chapterIndex,
                                blockIndex = b.blockIndex,
                                scrollOffsetPx = b.scrollOffsetPx,
                                matchText = b.snippet, label = b.chapterTitle,
                                bookmarkId = b.id, locatorJson = b.locatorJson)
                        },
                        currentIndex = allBm.indexOfFirst { it.id == bm.id }
                            .coerceAtLeast(0),
                        originChapterIndex = currentChapterIndex,
                        originBlockIndex = 0, originScrollOffsetPx = 0,
                        originLocatorJson = readiumController
                            ?.currentLocatorJson()
                    )
                )
                val restored = bm.locatorJson
                    ?.takeIf { it.isNotBlank() }
                    ?.let { readiumController?.goLocatorJson(it, isBookmarkJump = true) } == true
                if (!restored) {
                    val bmMoonPos = ReaderAnnotationLocator.extractMoonPosHint(bm.locatorJson)
                        ?: bm.scrollOffsetPx.takeIf { bm.blockIndex == 0 && it > 120 && bm.locatorJson.isNullOrBlank() }
                    readiumTextJump(
                        chIdx = bm.chapterIndex,
                        matchText = bm.snippet,
                        expectedChapterTitle = bm.chapterTitle,
                        moonPosHint = bmMoonPos,
                        isBookmarkJump = true,
                        onResolvedChapter = { rCh, rBlk, rTitle ->
                            repository.insertReaderBookmark(
                                bm.copy(
                                    chapterIndex = rCh,
                                    blockIndex = rBlk,
                                    scrollOffsetPx = 0,
                                    chapterTitle = rTitle
                                )
                            )
                        }
                    )
                }
            } else {
            val origCh = currentChapterIndex
            val origBlk = listState.firstVisibleItemIndex
            val origOff = listState.firstVisibleItemScrollOffset
            val targets = allBm.map { b ->
                ReaderJumpTarget(
                    chapterIndex = b.chapterIndex,
                    blockIndex = b.blockIndex,
                    scrollOffsetPx = b.scrollOffsetPx,
                    matchText = b.snippet,
                    label = b.chapterTitle,
                    bookmarkId = b.id,
                    locatorJson = b.locatorJson
                )
            }
            val idx = allBm.indexOfFirst { it.id == bm.id }.coerceAtLeast(0)
            onActiveJumpSessionChange(
                ReaderJumpSession(
                    mode = ReaderJumpMode.BOOKMARKS,
                    query = "",
                    targets = targets,
                    currentIndex = idx,
                    originChapterIndex = origCh,
                    originBlockIndex = origBlk,
                    originScrollOffsetPx = origOff
                )
            )
            onJumpToAnnotationAndRepair(bm.chapterIndex, bm.blockIndex, bm.snippet, bm.scrollOffsetPx, bm.locatorJson, true) { chIdx, blkIdx, _, _, title ->
                val keptOffset = if (chIdx == bm.chapterIndex && blkIdx == bm.blockIndex) bm.scrollOffsetPx else 0
                val cur = activeJumpSessionProvider()
                if (cur != null && cur.mode == ReaderJumpMode.BOOKMARKS && idx in cur.targets.indices) {
                    val updated = cur.targets.toMutableList()
                    updated[idx] = updated[idx].copy(chapterIndex = chIdx, blockIndex = blkIdx, scrollOffsetPx = keptOffset)
                    onActiveJumpSessionChange(cur.copy(targets = updated))
                }
                repository.insertReaderBookmark(
                    bm.copy(
                        chapterIndex = chIdx,
                        blockIndex = blkIdx,
                        scrollOffsetPx = keptOffset,
                        chapterTitle = title
                    )
                )
            }
            }
        },
        onJumpToHighlightWithContext = { hl, allItems, isNotes ->
            if (readiumEnabled) {
                onActiveJumpSessionChange(
                    ReaderJumpSession(
                        mode = if (isNotes) ReaderJumpMode.NOTES
                            else ReaderJumpMode.HIGHLIGHTS,
                        query = "",
                        targets = allItems.map { h ->
                            ReaderJumpTarget(
                                chapterIndex = h.chapterIndex,
                                blockIndex = h.blockIndex,
                                matchText = h.selectedText,
                                label = h.chapterTitle, highlightId = h.id,
                                startOffset = h.startOffset,
                                endOffset = h.endOffset,
                                locatorJson = h.locatorJson)
                        },
                        currentIndex = allItems.indexOfFirst { it.id == hl.id }
                            .coerceAtLeast(0),
                        originChapterIndex = currentChapterIndex,
                        originBlockIndex = 0, originScrollOffsetPx = 0,
                        originLocatorJson = readiumController
                            ?.currentLocatorJson()
                    )
                )
                val restored = hl.locatorJson
                    ?.takeIf { it.isNotBlank() }
                    ?.let { readiumController?.goLocatorJson(it) } == true
                if (!restored) {
                    readiumTextJump(
                        chIdx = hl.chapterIndex,
                        matchText = hl.selectedText,
                        expectedChapterTitle = hl.chapterTitle,
                        moonPosHint = ReaderAnnotationLocator.extractMoonPosHint(hl.locatorJson),
                        onResolvedChapter = { rCh, rBlk, rTitle ->
                            repository.upsertReaderHighlight(
                                hl.copy(chapterIndex = rCh, blockIndex = rBlk, chapterTitle = rTitle)
                            )
                        }
                    )
                }
            } else {
            val origCh = currentChapterIndex
            val origBlk = listState.firstVisibleItemIndex
            val origOff = listState.firstVisibleItemScrollOffset
            val targets = allItems.map { h ->
                ReaderJumpTarget(
                    chapterIndex = h.chapterIndex,
                    blockIndex = h.blockIndex,
                    scrollOffsetPx = 0,
                    matchText = h.selectedText,
                    label = h.chapterTitle,
                    highlightId = h.id,
                    startOffset = h.startOffset,
                    endOffset = h.endOffset,
                    locatorJson = h.locatorJson
                )
            }
            val idx = allItems.indexOfFirst { it.id == hl.id }.coerceAtLeast(0)
            val mode = if (isNotes) ReaderJumpMode.NOTES else ReaderJumpMode.HIGHLIGHTS
            onActiveJumpSessionChange(
                ReaderJumpSession(
                    mode = mode,
                    query = "",
                    targets = targets,
                    currentIndex = idx,
                    originChapterIndex = origCh,
                    originBlockIndex = origBlk,
                    originScrollOffsetPx = origOff
                )
            )
            onJumpToAnnotationAndRepair(hl.chapterIndex, hl.blockIndex, hl.selectedText, 0, hl.locatorJson, false) { chIdx, blkIdx, sOff, eOff, title ->
                val cur = activeJumpSessionProvider()
                if (cur != null && cur.mode == mode && idx in cur.targets.indices) {
                    val updated = cur.targets.toMutableList()
                    updated[idx] = updated[idx].copy(chapterIndex = chIdx, blockIndex = blkIdx, startOffset = sOff, endOffset = eOff)
                    onActiveJumpSessionChange(cur.copy(targets = updated))
                }
                repository.upsertReaderHighlight(
                    hl.copy(chapterIndex = chIdx, blockIndex = blkIdx, startOffset = sOff, endOffset = eOff, chapterTitle = title)
                )
            }
            }
        },
        onBack = onBack,
        ttsFilterCount = ttsFilterRules.size,
        showTtsVoicePicker = showTtsVoicePicker,
        onShowTtsVoicePickerChange = onShowTtsVoicePickerChange,
        showTtsOptions = showTtsOptions,
        onShowTtsOptionsChange = onShowTtsOptionsChange,
        showTtsCharFilters = showTtsCharFilters,
        onShowTtsCharFiltersChange = onShowTtsCharFiltersChange,
        showTtsConfirmDialog = showTtsConfirmDialog,
        onShowTtsConfirmDialogChange = onShowTtsConfirmDialogChange,
        onConfirmStartTts = {
            onShowOverlayChange(false)
            onShowTtsControlsChange(true)
            onIsTtsScreenLockedChange(false)
            ttsController.startFromBlock(
                blocks = blocks,
                startBlockIndex = if (readiumEnabled) {
                    com.omnitrack.app.data.reader.ReadiumParityLogic
                        .blockIndexForProgression(
                            readiumChapterProgression(), blocks.size)
                } else (listState.firstVisibleItemIndex - continuousLeadingOffset).coerceIn(0, (blocks.size - 1).coerceAtLeast(0)),
                initialSettings = liveReaderSettings,
                replaceRules = compiledReplaceRules,
                ttsFilters = compiledTtsFilters
            )
        },
        previewVoiceShortName = ttsState.previewVoiceShortName,
        isPreviewLoading = ttsState.isPreviewLoading,
        onPreviewTtsVoice = { voiceShortName -> ttsController.previewEdgeVoice(voiceShortName) },
        onStopPreviewTtsVoice = { ttsController.stopPreview() },
        onOpenSystemTtsSettings = { openAndroidTtsSettings(context) },
        rsvpSeedFraction = if (readiumEnabled) {
            readiumChapterProgression().toFloat()
        } else 0f,
        onRestoreHistoryEntry = onRestoreHistoryEntry,
        onSelectionDismissed = { readiumController?.clearSelection() },
        onSelectParagraphOverride = if (readiumEnabled && readiumController != null) {
            {
                scope.launch {
                    val expanded = readiumController.selectCurrentParagraph() ?: return@launch
                    val (paraText, paraLocator, _) = expanded
                    // Bridge re-emits the final paragraph selection (with its
                    // new anchor) once the expand guard settles; update now too,
                    // building a fresh selection if the toolbar state raced to null.
                    val cur = activeSelection ?: ActiveInPlaceSelection(
                        blockIndex = 0,
                        paragraphText = paraText,
                        startOffset = 0,
                        endOffset = paraText.length
                    )
                    onActiveSelectionChange(
                        cur.copy(
                            blockIndex = 0,
                            paragraphText = paraText,
                            startOffset = 0,
                            endOffset = paraText.length,
                            endBlockIndex = 0,
                            endBlockOffset = paraText.length,
                            multiParagraphText = null,
                            existingHighlight = null,
                            sourceHighlight = null,
                            sourceStartBlockIndex = 0,
                            sourceStartOffset = 0,
                            sourceEndBlockIndex = 0,
                            sourceEndBlockOffset = paraText.length,
                            locatorJson = paraLocator ?: cur.locatorJson,
                            chapterIndexOverride = readiumChapterIndex
                        )
                    )
                }
            }
        } else null
    )
}
