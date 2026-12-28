package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Extracted Readium canvas + pinch HUD / jump-bar section so `OmniReaderLoadedContent` stays
 * comfortably under Android ART's 16,384 DEX instruction JIT limit.
 */
@Composable
internal fun BoxScope.OmniReaderReadiumCanvasSection(
    epubUri: String,
    scope: CoroutineScope,
    prefManager: PreferenceManager,
    activeSession: EpubBookSession,
    blocks: List<EpubBlock>,
    currentChapterIndex: Int,
    readiumChapterIndex: Int,
    readiumChapterTitles: List<String>,
    readiumChapterHrefs: List<String>,
    currentChapterPlainText: String,
    bookIndex: EpubBookIndex?,
    liveReaderSettings: ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    effectiveCanvasBg: Color,
    compiledReplaceRules: List<CompiledReplaceRule>,
    readiumController: ReadiumReaderController,
    readiumInitialLocatorJson: String?,
    isCurrentPositionBookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    toggleOverlayOrStopScroll: () -> Unit,
    onOpenReadiumIllustrationHref: (String) -> Unit,
    onReadiumLocatorChanged: (Float, Int, String) -> Unit,
    onReadiumLiveChapterProgressionChanged: (Double) -> Unit,
    onReadiumFallbackToNative: () -> Unit,
    highlights: List<ReaderHighlightEntity>,
    activeSelection: ActiveInPlaceSelection?,
    onActiveSelectionChange: (ActiveInPlaceSelection?) -> Unit,
    onDraggingSelectionHandleChange: (Boolean) -> Unit,
    activeNotePopup: Pair<ReaderHighlightEntity, Offset?>?,
    onActiveNotePopupChange: (Pair<ReaderHighlightEntity, Offset?>?) -> Unit,
    onActiveNoteAnchorBottomYChange: (Float?) -> Unit,
    activeFootnotePopup: FootnotePopupState?,
    onActiveFootnotePopupChange: (FootnotePopupState?) -> Unit,
    onReadiumFootnoteHref: (String, String) -> Unit,
    onShowOverlayChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    pinchHudFontSize: Int?,
    onPinchHudFontSizeChange: (Int?) -> Unit,
    onNavigateToChapter: (Int, Int, Int, Boolean) -> Unit,
    ttsState: ReaderTtsUiState,
    ttsController: ReaderTtsController,
    isTtsScreenLocked: Boolean,
    onIsTtsFingerScrubbingChange: (Boolean) -> Unit,
    isAutoScrolling: Boolean,
    onIsAutoScrollingChange: (Boolean) -> Unit,
    activeJumpSession: ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    onReadiumJumpToTarget: (ReaderJumpTarget, String, Boolean, Boolean) -> Unit,
    onSearchInitialQueryChange: (String) -> Unit,
    onShowSearchChange: (Boolean) -> Unit,
    onNavOverlayInitialTabChange: (Int?) -> Unit,
    audiobookDockedHeightDp: Dp = 0.dp,
    readerFooterHeightDp: Dp = 44.dp,
    onFooterHeightChanged: (Dp) -> Unit = {}
) {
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
        onLiveChapterProgressionChanged = onReadiumLiveChapterProgressionChanged,
        onFallbackToNative = onReadiumFallbackToNative,
        onFooterHeightChanged = onFooterHeightChanged,
        chapterWordCounts = bookIndex?.chapterWordCounts?.toList() ?: emptyList(),
        highlights = highlights,
        onHighlightTap = { hl, anchorOffset, anchorBottomY ->
            onDraggingSelectionHandleChange(false)
            if (!hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()) {
                onActiveNoteAnchorBottomYChange(anchorBottomY)
                onActiveNotePopupChange(hl to anchorOffset)
            } else {
                onActiveSelectionChange(
                    ActiveInPlaceSelection(
                        blockIndex = hl.blockIndex,
                        paragraphText = hl.selectedText,
                        startOffset = 0,
                        endOffset = hl.selectedText.length,
                        style = hl.style,
                        colorArgb = hl.colorArgb,
                        existingHighlight = hl,
                        anchorOffset = anchorOffset,
                        anchorBottomY = anchorBottomY,
                        locatorJson = hl.locatorJson,
                        chapterIndexOverride = hl.chapterIndex
                    )
                )
            }
        },
        onFootnoteHref = onReadiumFootnoteHref,
        onSelectionChanging = { onDraggingSelectionHandleChange(true) },
        onSelectionText = { text, locatorJson, anchorOffset, anchorBottomY ->
            onDraggingSelectionHandleChange(false)
            onShowOverlayChange(false)
            val selection = resolveReadiumSelection(
                text = text,
                locatorJson = locatorJson,
                anchorOffset = anchorOffset,
                anchorBottomY = anchorBottomY,
                readiumChapterIndex = readiumChapterIndex,
                readiumChapterHrefs = readiumChapterHrefs,
                currentChapterPlainText = currentChapterPlainText,
                blocks = blocks,
                compiledReplaceRules = compiledReplaceRules,
                highlights = highlights,
                defaultHighlightColorArgb = liveReaderSettings.customHighlightColorArgb
            )
            onActiveSelectionChange(selection)
        },
        onSelectionCleared = {
            onDraggingSelectionHandleChange(false)
            if (activeSelection != null) {
                onActiveSelectionChange(null)
            }
        },
        onBack = onBack,
        onContentScrolled = {
            if (readiumController.isDraggingSelectionHandle) return@ReadiumCanvasHost
            onDraggingSelectionHandleChange(false)
            if (activeNotePopup != null) onActiveNotePopupChange(null)
            if (activeFootnotePopup != null) onActiveFootnotePopupChange(null)
            if (activeSelection != null) {
                readiumController.clearSelection()
                onActiveSelectionChange(null)
            }
        },
        onPinchHud = { size ->
            onPinchHudFontSizeChange(size)
            if (size != null) {
                scope.launch {
                    delay(900L)
                    onPinchHudFontSizeChange(null)
                }
            }
        },
        onChapterGesture = { target, toBottom ->
            onNavigateToChapter(target, 0, 0, toBottom)
        },
        gesturesBlocked = { activeSelection != null || ttsState.isActive },
        hasActiveHighlightToolbar = activeSelection != null,
        currentChapterPlainText = currentChapterPlainText,
        activeSearchQuery = activeJumpSession?.takeIf { it.mode == ReaderJumpMode.SEARCH }?.query,
        activeSearchOccurrence = activeJumpSession?.takeIf { it.mode == ReaderJumpMode.SEARCH }
            ?.targetAt(activeJumpSession.currentIndex)
            ?.takeIf { it.chapterIndex == readiumChapterIndex }
            ?.occurrenceInChapter ?: -1,
        activeSearchCaseSensitive = activeJumpSession?.caseSensitive ?: false,
        activeSearchWholeWord = activeJumpSession?.wholeWord ?: false,
        isTtsActive = ttsState.isActive,
        isTtsScreenLocked = isTtsScreenLocked,
        onBeginTtsScrub = {
            onIsTtsFingerScrubbingChange(true)
            ttsController.beginScrollScrub()
        },
        onTtsScrubAtText = { paraText, charOff ->
            val clean = paraText.replace(Regex("\\s+"), " ").trim()
            val probe = clean.take(48)
            val matchedBlk = if (probe.length >= 6) {
                blocks.indexOfFirst { blk ->
                    val bt = ReaderAnnotationLocator.blockPlainText(blk, compiledReplaceRules)
                        ?.replace(Regex("\\s+"), " ")
                        ?.trim()
                        .orEmpty()
                    bt.isNotEmpty() && (bt.contains(probe, ignoreCase = true) || clean.contains(bt.take(48), ignoreCase = true))
                }
            } else -1
            if (matchedBlk >= 0) {
                ttsController.updateScrubTargetAtChar(matchedBlk, charOff)
            }
        },
        onCommitTtsScrub = {
            readiumController.lastTtsScrubCommitMs = System.currentTimeMillis()
            onIsTtsFingerScrubbingChange(false)
            ttsController.commitScrollScrub()
        },
        isAutoScrolling = isAutoScrolling,
        onAutoScrollChapterEnd = {
            if (currentChapterIndex < activeSession.chapters.lastIndex) {
                onNavigateToChapter(currentChapterIndex + 1, 0, 0, false)
            }
        },
        onStopAutoScroll = { onIsAutoScrollingChange(false) },
        modifier = Modifier.fillMaxSize()
    )
    ReadiumPinchHudAndJumpBar(
        pinchHudFontSize = pinchHudFontSize,
        fallbackFontSizeSp = liveReaderSettings.fontSizeSp.roundToInt(),
        activeJumpSession = activeJumpSession,
        readiumController = readiumController,
        onActiveJumpSessionChange = onActiveJumpSessionChange,
        onReadiumJumpToTarget = onReadiumJumpToTarget,
        onSearchInitialQueryChange = onSearchInitialQueryChange,
        onShowSearchChange = onShowSearchChange,
        onNavOverlayInitialTabChange = onNavOverlayInitialTabChange,
        onNavigateToChapter = onNavigateToChapter,
        audiobookDockedHeightDp = audiobookDockedHeightDp,
        readerFooterHeightDp = readerFooterHeightDp
    )
}

private fun resolveReadiumSelection(
    text: String,
    locatorJson: String?,
    anchorOffset: Offset?,
    anchorBottomY: Float?,
    readiumChapterIndex: Int,
    readiumChapterHrefs: List<String>,
    currentChapterPlainText: String,
    blocks: List<EpubBlock>,
    compiledReplaceRules: List<CompiledReplaceRule>,
    highlights: List<ReaderHighlightEntity>,
    defaultHighlightColorArgb: Int
): ActiveInPlaceSelection {
    val extractBA: (String?) -> Pair<String?, String?> = { json ->
        if (json.isNullOrBlank()) null to null
        else runCatching {
            val t = org.json.JSONObject(json).optJSONObject("text")
            t?.optString("before") to t?.optString("after")
        }.getOrDefault(null to null)
    }
    val (selBefore, selAfter) = extractBA(locatorJson)
    val existingMatch = com.omnitrack.app.data.reader.ReadiumParityLogic.findExactHighlightMatch(
        chapterIndex = readiumChapterIndex,
        selectedText = text,
        selectionBefore = selBefore,
        selectionAfter = selAfter,
        selectionLocatorJson = locatorJson,
        highlights = highlights,
        hlChapterIndex = { it.chapterIndex },
        hlSelectedText = { it.selectedText },
        hlLocatorJson = { it.locatorJson },
        extractBeforeAfter = extractBA
    )
    val nativeLoc = if (existingMatch != null) null else ReaderAnnotationLocator.locateInBlocks(blocks, text)
    val resolvedBlockIdx = existingMatch?.blockIndex ?: nativeLoc?.blockIndex ?: 0
    val resolvedBlockText = blocks.getOrNull(resolvedBlockIdx)?.let { blk ->
        ReaderAnnotationLocator.blockPlainText(blk, compiledReplaceRules)
    }
    val resolvedParaText = if (nativeLoc != null && !resolvedBlockText.isNullOrBlank() &&
        nativeLoc.startOffset in 0 until resolvedBlockText.length &&
        nativeLoc.endOffset in (nativeLoc.startOffset + 1)..resolvedBlockText.length
    ) {
        resolvedBlockText
    } else {
        text
    }
    val resolvedStartOff = if (nativeLoc != null && resolvedParaText === resolvedBlockText) {
        nativeLoc.startOffset
    } else {
        existingMatch?.startOffset?.coerceIn(0, resolvedParaText.length) ?: 0
    }
    val resolvedEndOff = if (nativeLoc != null && resolvedParaText === resolvedBlockText) {
        nativeLoc.endOffset
    } else {
        existingMatch?.endOffset?.coerceIn(resolvedStartOff, resolvedParaText.length)
            ?.takeIf { it > resolvedStartOff }
            ?: resolvedParaText.length
    }
    val effectiveLocatorJson = locatorJson?.takeIf { it.isNotBlank() }
        ?: existingMatch?.locatorJson?.takeIf { it.isNotBlank() }
        ?: run {
            val baseHref = readiumChapterHrefs.getOrNull(readiumChapterIndex)?.takeIf { it.isNotBlank() }
            if (baseHref != null && currentChapterPlainText.isNotEmpty()) {
                val logic = com.omnitrack.app.data.reader.ReadiumParityLogic
                val approxChar = if (nativeLoc != null) {
                    blocks.take(resolvedBlockIdx).sumOf { b ->
                        (ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules)?.length ?: 0) + 1
                    } + resolvedStartOff
                } else {
                    currentChapterPlainText.indexOf(text.trim(), ignoreCase = true).coerceAtLeast(0)
                }
                val ctx = logic.textContext(currentChapterPlainText, text.trim(), startIndex = approxChar)
                val prog = logic.progressionForChar(approxChar, currentChapterPlainText.length.coerceAtLeast(1))
                org.json.JSONObject()
                    .put("href", baseHref)
                    .put("type", "application/xhtml+xml")
                    .put("locations", org.json.JSONObject().put("progression", prog))
                    .put(
                        "text",
                        org.json.JSONObject()
                            .put("before", ctx.before)
                            .put("highlight", ctx.highlight)
                            .put("after", ctx.after)
                    )
                    .toString()
            } else null
        }
    return ActiveInPlaceSelection(
        blockIndex = resolvedBlockIdx,
        paragraphText = resolvedParaText,
        startOffset = resolvedStartOff,
        endOffset = resolvedEndOff,
        style = existingMatch?.style ?: "HIGHLIGHT",
        colorArgb = existingMatch?.colorArgb ?: defaultHighlightColorArgb,
        existingHighlight = existingMatch,
        anchorOffset = anchorOffset,
        anchorBottomY = anchorBottomY,
        locatorJson = effectiveLocatorJson,
        chapterIndexOverride = existingMatch?.chapterIndex ?: readiumChapterIndex
    )
}
