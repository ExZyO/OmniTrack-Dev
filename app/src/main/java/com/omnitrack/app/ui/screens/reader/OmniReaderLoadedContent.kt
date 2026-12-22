package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    onScrubTargetChapterLoaded: (targetCh: Int, targetBlk: Int, loaded: ParsedChapterContent) -> Unit,
    onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit,
    onNavigateToTocNode: (EpubTocNode) -> Unit,
    onJumpToAnnotationAndRepair: (Int, Int, String, Int, suspend (Int, Int, Int, Int, String) -> Unit) -> Unit,
    onRecordCurrentPositionInHistory: () -> Unit,
    onLinkClick: (String, String, Offset) -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenDetails: ((Long) -> Unit)?,
    onOpenReaderSettings: () -> Unit,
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
    onToggleReadiumEngine: (Boolean) -> Unit = {},
    onReadiumFallbackToNative: () -> Unit = {},
    onOpenReadiumIllustrationHref: (String) -> Unit = {}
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
    val toggleOverlayOrStopScroll: () -> Unit = {
        when {
            isTtsScreenLocked -> Unit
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
        ReadiumCanvasHost(
            epubUri = epubUri,
            controller = readiumController,
            settings = liveReaderSettings,
            onUpdateLiveSettings = onUpdateLiveSettings,
            onPersistSettings = { next ->
                onUpdateLiveSettings(next)
                scope.launch { prefManager.setReaderThemeSettings(next) }
            },
            effectiveBg = effectiveCanvasBg,
            compiledReplaceRules = compiledReplaceRules,
            initialLocatorJson = readiumInitialLocatorJson,
            initialChapterIndex = currentChapterIndex,
            chapterTitles = readiumChapterTitles,
            chapterHrefs = readiumChapterHrefs,
            totalWords = bookIndex?.totalWords ?: 0,
            isCurrentPositionBookmarked = isCurrentPositionBookmarked,
            onToggleBookmark = onToggleBookmark,
            onToggleOverlayOrStopScroll = toggleOverlayOrStopScroll,
            onOpenIllustrationHref = onOpenReadiumIllustrationHref,
            onLocatorChanged = onReadiumLocatorChanged,
            onFallbackToNative = onReadiumFallbackToNative,
            modifier = Modifier.fillMaxSize()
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
        onTapHighlight = { hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor ->
            if (!hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()) {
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

    ReaderTopBarOverlay(
        visible = showOverlay && !ttsState.isActive,
        bookTitle = activeSession.title,
        keepScreenAwake = liveReaderSettings.keepScreenAwake,
        showOverflowMenu = showTopOverflowMenu,
        onToggleOverflowMenu = onShowTopOverflowMenuChange,
        onBack = onBack,
        onOpenBookInfo = { onShowOverlayChange(false); onShowBookInfoChange(true) },
        onToggleKeepScreenAwake = {
            val updated = liveReaderSettings.copy(keepScreenAwake = !liveReaderSettings.keepScreenAwake)
            onUpdateLiveSettings(updated)
            scope.launch { prefManager.setReaderThemeSettings(updated) }
        },
        onOpenReaderSettings = {
            onShowOverlayChange(false)
            onOpenReaderSettings()
        },
        modifier = Modifier.align(Alignment.TopCenter)
    )

    ReaderBottomControlsOverlay(
        visible = showOverlay && !ttsState.isActive,
        overallProgressFraction = overallProgressFraction,
        chapters = activeSession.chapters,
        currentChapterIndex = currentChapterIndex,
        isCurrentPositionBookmarked = isCurrentPositionBookmarked,
        onPrevChapter = {
            if (currentChapterIndex > 0) {
                if (readiumEnabled) readiumController?.goChapter(currentChapterIndex - 1, direction = -1)
                else onNavigateToChapter(currentChapterIndex - 1, 0, 0, false)
            }
        },
        onNextChapter = {
            if (currentChapterIndex < activeSession.chapters.lastIndex) {
                if (readiumEnabled) readiumController?.goChapter(currentChapterIndex + 1)
                else onNavigateToChapter(currentChapterIndex + 1, 0, 0, false)
            }
        },
        onCommitScrubFraction = { frac ->
            onRecordCurrentPositionInHistory()
            if (readiumEnabled) {
                readiumController?.goFraction(frac)
            } else {
            val totalCh = activeSession.chapters.size.coerceAtLeast(1)
            val exactPos = frac.coerceIn(0f, 0.9999f) * totalCh
            val targetCh = exactPos.toInt().coerceIn(0, totalCh - 1)
            val innerFrac = exactPos - targetCh
            if (targetCh != currentChapterIndex) {
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) { activeSession.loadChapter(targetCh) }
                    val targetBlk = if (loaded.blocks.isNotEmpty()) {
                        (innerFrac * loaded.blocks.size).toInt().coerceIn(0, loaded.blocks.lastIndex)
                    } else 0
                    onScrubTargetChapterLoaded(targetCh, targetBlk, loaded)
                    launch(Dispatchers.IO) { activeSession.prefetchAdjacent(targetCh) }
                }
            } else if (blocks.isNotEmpty()) {
                val targetBlk = (innerFrac * blocks.size).toInt().coerceIn(0, blocks.lastIndex)
                scope.launch { listState.scrollToItem(targetBlk) }
            }
            }
        },
        onOpenMore = { onShowOverlayChange(false); onOpenReaderSettings() },
        onOpenNameReplacement = { onShowOverlayChange(false); onShowNameReplacementChange(true) },
        onOpenArt = { onShowOverlayChange(false); onNavOverlayInitialTabChange(4) },
        onOpenFont = { onShowOverlayChange(false); onShowTypographySheetChange(true) },
        onOpenSearch = { onShowOverlayChange(false); onSearchInitialQueryChange(""); onShowSearchChange(true) },
        onSpeak = {
            onShowOverlayChange(false)
            onIsTtsScreenLockedChange(false)
            onIsAutoScrollingChange(false)
            if (liveReaderSettings.ttsConfirmBeforeSpeak) {
                onShowTtsConfirmDialogChange(true)
            } else {
                onShowTtsControlsChange(true)
                ttsController.startFromBlock(
                    blocks = blocks,
                    startBlockIndex = listState.firstVisibleItemIndex,
                    initialSettings = liveReaderSettings,
                    replaceRules = compiledReplaceRules,
                    ttsFilters = compiledTtsFilters
                )
            }
        },
        onCycleTheme = {
            val nextBg = when (liveReaderSettings.bgColorHex.uppercase()) {
                "#000000" -> "#121212"
                "#121212" -> "#1A1612"
                else -> "#000000"
            }
            val updated = liveReaderSettings.copy(bgColorHex = nextBg)
            onUpdateLiveSettings(updated)
            scope.launch { prefManager.setReaderThemeSettings(updated) }
        },
        onOpenAutoScroll = {
            if (readiumEnabled) {
                // Auto-scroll drives the native listState; no visual effect
                // on the Readium canvas, so don't open a misleading sheet.
                Toast.makeText(
                    context,
                    "Auto-scroll isn't available in Readium mode yet",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                onShowOverlayChange(false); onShowAutoScrollSheetChange(true)
            }
        },
        onOpenBookmarks = { onShowOverlayChange(false); onNavOverlayInitialTabChange(1) },
        onOpenContents = { onShowOverlayChange(false); onNavOverlayInitialTabChange(0) },
        showReadiumSwitch = showReadiumSwitch,
        readiumEnabled = readiumEnabled,
        onToggleReadium = onToggleReadiumEngine,
        modifier = Modifier.align(Alignment.BottomCenter)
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
        modifier = Modifier.fillMaxSize()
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
        onShowTypographySheetChange = onShowTypographySheetChange,
        showAutoScrollSheet = showAutoScrollSheet,
        onShowAutoScrollSheetChange = onShowAutoScrollSheetChange,
        isAutoScrolling = isAutoScrolling,
        onToggleAutoScrolling = { onIsAutoScrollingChange(!isAutoScrolling) },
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
        onJumpToAnnotationAndRepair = { chIdx, blkIdx, matchText, onRepair ->
            onJumpToAnnotationAndRepair(chIdx, blkIdx, matchText, 0, onRepair)
        },
        onJumpToSearchHitTable = { hitIdx, table, cleanQ, caseSens, whole, totalCh, titles ->
            if (readiumEnabled) {
                // Chapter-level jump; no native jump session in Readium mode.
                table.chapterIndices.getOrNull(hitIdx)?.let { chIdx ->
                    onNavigateToChapter(chIdx, 0, 0, false)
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
                onNavigateToChapter(match.chapterIndex, 0, 0, false)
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
                // Exact locator restore when the bookmark was created in
                // Readium mode; chapter state follows via onLocatorChanged.
                // Native/imported bookmarks have no locator: chapter start.
                val restored = bm.locatorJson
                    ?.takeIf { it.isNotBlank() }
                    ?.let { readiumController?.goLocatorJson(it) } == true
                if (!restored) {
                    onNavigateToChapter(bm.chapterIndex, 0, 0, false)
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
                    bookmarkId = b.id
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
            onJumpToAnnotationAndRepair(bm.chapterIndex, bm.blockIndex, bm.snippet, bm.scrollOffsetPx) { chIdx, blkIdx, _, _, title ->
                val cur = activeJumpSessionProvider()
                if (cur != null && cur.mode == ReaderJumpMode.BOOKMARKS && idx in cur.targets.indices) {
                    val updated = cur.targets.toMutableList()
                    updated[idx] = updated[idx].copy(chapterIndex = chIdx, blockIndex = blkIdx)
                    onActiveJumpSessionChange(cur.copy(targets = updated))
                }
                repository.insertReaderBookmark(bm.copy(chapterIndex = chIdx, blockIndex = blkIdx, chapterTitle = title))
            }
            }
        },
        onJumpToHighlightWithContext = { hl, allItems, isNotes ->
            if (readiumEnabled) {
                onNavigateToChapter(hl.chapterIndex, 0, 0, false)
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
                    endOffset = h.endOffset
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
            onJumpToAnnotationAndRepair(hl.chapterIndex, hl.blockIndex, hl.selectedText, 0) { chIdx, blkIdx, sOff, eOff, title ->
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
                startBlockIndex = listState.firstVisibleItemIndex,
                initialSettings = liveReaderSettings,
                replaceRules = compiledReplaceRules,
                ttsFilters = compiledTtsFilters
            )
        },
        previewVoiceShortName = ttsState.previewVoiceShortName,
        isPreviewLoading = ttsState.isPreviewLoading,
        onPreviewTtsVoice = { voiceShortName -> ttsController.previewEdgeVoice(voiceShortName) },
        onStopPreviewTtsVoice = { ttsController.stopPreview() },
        onOpenSystemTtsSettings = { openAndroidTtsSettings(context) }
    )
}
