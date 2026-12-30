package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.CustomFontFolderLoader
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReaderSearchMatch
import com.omnitrack.app.data.reader.SearchHitTable
import com.omnitrack.app.data.repository.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberReaderFontRegistry(
    session: EpubBookSession?,
    liveReaderSettings: ReaderThemeSettings
): ReaderFontRegistry {
    val context = LocalContext.current
    val quickFallbackFontRegistry = remember(liveReaderSettings.overrideFontName) {
        val primary = when (liveReaderSettings.overrideFontName ?: "EPUB_DEFAULT") {
            "SERIF" -> FontFamily.Serif
            "SANS" -> FontFamily.SansSerif
            "MONOSPACE" -> FontFamily.Monospace
            else -> FontFamily.Serif
        }
        ReaderFontRegistry(
            primaryBodyFont = primary,
            familiesByNormName = emptyMap(),
            userOverrodeBodyFont = liveReaderSettings.overrideFontName in setOf("SERIF", "SANS", "MONOSPACE")
        )
    }
    val customFontVersion by CustomFontFolderLoader.changeVersion.collectAsState()
    val customFontsState by produceState(
        initialValue = CustomFontFolderLoader.getCachedFonts(
            liveReaderSettings.customFontFolderUri,
            liveReaderSettings.hiddenCustomFontFamilies
        ),
        key1 = liveReaderSettings.customFontFolderUri,
        key2 = liveReaderSettings.hiddenCustomFontFamilies,
        key3 = customFontVersion
    ) {
        value = CustomFontFolderLoader.loadCustomFontsFromFolder(
            context = context,
            folderUriStr = liveReaderSettings.customFontFolderUri,
            hiddenFamilies = liveReaderSettings.hiddenCustomFontFamilies
        )
    }
    val fontRegistry by produceState(
        initialValue = quickFallbackFontRegistry,
        key1 = session?.embeddedFonts,
        key2 = liveReaderSettings.overrideFontName,
        key3 = liveReaderSettings.useEmbeddedFonts to customFontsState
    ) {
        val embedded = session?.embeddedFonts.orEmpty()
        val hasEmbedded = liveReaderSettings.useEmbeddedFonts && embedded.isNotEmpty()
        val hasCustom = customFontsState.isNotEmpty()
        value = if (!hasEmbedded && !hasCustom) {
            quickFallbackFontRegistry
        } else {
            withContext(Dispatchers.IO) {
                ReaderFontRegistry.build(
                    embeddedFonts = embedded,
                    overrideFontName = liveReaderSettings.overrideFontName,
                    useEmbeddedFonts = liveReaderSettings.useEmbeddedFonts,
                    customFonts = customFontsState
                )
            }
        }
    }
    return fontRegistry
}

internal fun dispatchJumpToIllustration(
    illus: EpubIllustration,
    scope: CoroutineScope,
    readiumEnabled: Boolean,
    readiumController: ReadiumReaderController?,
    activeSession: EpubBookSession,
    illustrations: List<EpubIllustration>,
    onClearNavOverlay: () -> Unit,
    onRecordCurrentPositionInHistory: () -> Unit,
    onLoadedChapter: (chIdx: Int, loaded: ParsedChapterContent, destBlk: Int) -> Unit
) {
    onClearNavOverlay()
    onRecordCurrentPositionInHistory()
    val targetName = illus.fileName.substringAfterLast('/').lowercase()
    val targetZipTail = illus.resolvedZipHref.substringAfterLast('/').lowercase()
    if (readiumEnabled && readiumController != null) {
        readiumController.goIllustration(
            chapterIndex = illus.chapterIndex,
            fileName = targetName,
            zipHrefTail = targetZipTail
        )
        return
    }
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
        onLoadedChapter(illus.chapterIndex, loaded, matchedBlk)
    }
}

internal fun dispatchSearchHitTableJump(
    hitIdx: Int,
    table: SearchHitTable,
    cleanQ: String,
    caseSens: Boolean,
    whole: Boolean,
    totalCh: Int,
    titles: List<String>,
    readiumEnabled: Boolean,
    readiumController: ReadiumReaderController?,
    currentChapterIndex: Int,
    listState: LazyListState,
    activeSession: EpubBookSession,
    scope: CoroutineScope,
    activeJumpJobProvider: () -> Job?,
    onActiveJumpJobChange: (Job?) -> Unit,
    activeJumpSessionProvider: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    onLoadedChapter: (Int, ParsedChapterContent, Int) -> Unit,
    onRecordPosition: () -> Unit,
    onReadiumTextJump: (chIdx: Int, matchText: String, occurrenceInChapter: Int, caseSensitive: Boolean, wholeWord: Boolean) -> Unit
) {
    if (readiumEnabled) {
        table.chapterIndices.getOrNull(hitIdx)?.let { chIdx ->
            onActiveJumpSessionChange(
                ReaderJumpSession(
                    mode = ReaderJumpMode.SEARCH,
                    query = cleanQ,
                    targets = emptyList(),
                    currentIndex = hitIdx,
                    originChapterIndex = currentChapterIndex,
                    originBlockIndex = 0,
                    originScrollOffsetPx = 0,
                    caseSensitive = caseSens,
                    wholeWord = whole,
                    searchHitTable = table,
                    totalChapters = totalCh,
                    searchChapterTitles = titles,
                    originLocatorJson = readiumController?.currentLocatorJson()
                )
            )
            onReadiumTextJump(chIdx, cleanQ, table.occurrencesInChapter.getOrNull(hitIdx) ?: -1, caseSens, whole)
        }
    } else {
        launchSearchHitTableJump(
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
            onRecordPosition = onRecordPosition
        )
    }
}

internal fun dispatchSearchMatchJump(
    match: ReaderSearchMatch,
    allMatches: List<ReaderSearchMatch>,
    cleanQ: String,
    caseSens: Boolean,
    whole: Boolean,
    readiumEnabled: Boolean,
    readiumController: ReadiumReaderController?,
    currentChapterIndex: Int,
    listState: LazyListState,
    activeSession: EpubBookSession,
    scope: CoroutineScope,
    activeJumpJobProvider: () -> Job?,
    onActiveJumpJobChange: (Job?) -> Unit,
    activeJumpSessionProvider: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    onLoadedChapter: (Int, ParsedChapterContent, Int) -> Unit,
    onRecordPosition: () -> Unit,
    onReadiumTextJump: (chIdx: Int, matchText: String, occurrenceInChapter: Int, caseSensitive: Boolean, wholeWord: Boolean) -> Unit
) {
    if (readiumEnabled) {
        onActiveJumpSessionChange(
            ReaderJumpSession(
                mode = ReaderJumpMode.SEARCH,
                query = cleanQ,
                targets = allMatches.map { m ->
                    ReaderJumpTarget(
                        chapterIndex = m.chapterIndex,
                        blockIndex = 0,
                        matchText = m.snippet,
                        label = m.chapterTitle,
                        occurrenceInChapter = m.matchOccurrenceInChapter
                    )
                },
                currentIndex = allMatches.indexOfFirst {
                    it.chapterIndex == match.chapterIndex && it.matchOccurrenceInChapter == match.matchOccurrenceInChapter
                }.coerceAtLeast(0),
                originChapterIndex = currentChapterIndex,
                originBlockIndex = 0,
                originScrollOffsetPx = 0,
                caseSensitive = caseSens,
                wholeWord = whole,
                originLocatorJson = readiumController?.currentLocatorJson()
            )
        )
        onReadiumTextJump(match.chapterIndex, cleanQ, match.matchOccurrenceInChapter, caseSens, whole)
    } else {
        launchLegacySearchMatchJump(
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
            onRecordPosition = onRecordPosition
        )
    }
}

internal fun dispatchBookmarkJump(
    bm: ReaderBookmarkEntity,
    allBm: List<ReaderBookmarkEntity>,
    readiumEnabled: Boolean,
    readiumController: ReadiumReaderController?,
    currentChapterIndex: Int,
    listState: LazyListState,
    repository: MediaRepository,
    activeJumpSessionProvider: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    onJumpToAnnotationAndRepair: (Int, Int, String, Int, String?, Boolean, suspend (Int, Int, Int, Int, String) -> Unit) -> Unit,
    onReadiumTextJump: (chIdx: Int, matchText: String, expectedChapterTitle: String, moonPosHint: Int?, isBookmarkJump: Boolean, onResolved: suspend (Int, Int, String) -> Unit) -> Unit
) {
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
    if (readiumEnabled) {
        onActiveJumpSessionChange(
            ReaderJumpSession(
                mode = ReaderJumpMode.BOOKMARKS,
                query = "",
                targets = targets,
                currentIndex = idx,
                originChapterIndex = currentChapterIndex,
                originBlockIndex = 0,
                originScrollOffsetPx = 0,
                originLocatorJson = readiumController?.currentLocatorJson()
            )
        )
        val restored = bm.locatorJson?.takeIf { it.isNotBlank() }?.let { readiumController?.goLocatorJson(it, isBookmarkJump = true) } == true
        if (!restored) {
            val bmMoonPos = ReaderAnnotationLocator.extractMoonPosHint(bm.locatorJson)
                ?: bm.scrollOffsetPx.takeIf { bm.blockIndex == 0 && it > 120 && bm.locatorJson.isNullOrBlank() }
            onReadiumTextJump(bm.chapterIndex, bm.snippet, bm.chapterTitle, bmMoonPos, true) { rCh, rBlk, rTitle ->
                repository.insertReaderBookmark(bm.copy(chapterIndex = rCh, blockIndex = rBlk, scrollOffsetPx = 0, chapterTitle = rTitle))
            }
        }
    } else {
        onActiveJumpSessionChange(
            ReaderJumpSession(
                mode = ReaderJumpMode.BOOKMARKS,
                query = "",
                targets = targets,
                currentIndex = idx,
                originChapterIndex = currentChapterIndex,
                originBlockIndex = listState.firstVisibleItemIndex,
                originScrollOffsetPx = listState.firstVisibleItemScrollOffset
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
            repository.insertReaderBookmark(bm.copy(chapterIndex = chIdx, blockIndex = blkIdx, scrollOffsetPx = keptOffset, chapterTitle = title))
        }
    }
}

internal fun dispatchHighlightJump(
    hl: ReaderHighlightEntity,
    allItems: List<ReaderHighlightEntity>,
    isNotes: Boolean,
    readiumEnabled: Boolean,
    readiumController: ReadiumReaderController?,
    currentChapterIndex: Int,
    listState: LazyListState,
    repository: MediaRepository,
    activeJumpSessionProvider: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    onJumpToAnnotationAndRepair: (Int, Int, String, Int, String?, Boolean, suspend (Int, Int, Int, Int, String) -> Unit) -> Unit,
    onReadiumTextJump: (chIdx: Int, matchText: String, expectedChapterTitle: String, moonPosHint: Int?, onResolved: suspend (Int, Int, String) -> Unit) -> Unit
) {
    val mode = if (isNotes) ReaderJumpMode.NOTES else ReaderJumpMode.HIGHLIGHTS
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
    if (readiumEnabled) {
        onActiveJumpSessionChange(
            ReaderJumpSession(
                mode = mode,
                query = "",
                targets = targets,
                currentIndex = idx,
                originChapterIndex = currentChapterIndex,
                originBlockIndex = 0,
                originScrollOffsetPx = 0,
                originLocatorJson = readiumController?.currentLocatorJson()
            )
        )
        val restored = hl.locatorJson?.takeIf { it.isNotBlank() }?.let { readiumController?.goLocatorJson(it) } == true
        if (!restored) {
            onReadiumTextJump(hl.chapterIndex, hl.selectedText, hl.chapterTitle, ReaderAnnotationLocator.extractMoonPosHint(hl.locatorJson)) { rCh, rBlk, rTitle ->
                repository.upsertReaderHighlight(hl.copy(chapterIndex = rCh, blockIndex = rBlk, chapterTitle = rTitle))
            }
        }
    } else {
        onActiveJumpSessionChange(
            ReaderJumpSession(
                mode = mode,
                query = "",
                targets = targets,
                currentIndex = idx,
                originChapterIndex = currentChapterIndex,
                originBlockIndex = listState.firstVisibleItemIndex,
                originScrollOffsetPx = listState.firstVisibleItemScrollOffset
            )
        )
        onJumpToAnnotationAndRepair(hl.chapterIndex, hl.blockIndex, hl.selectedText, 0, hl.locatorJson, false) { chIdx, blkIdx, sOff, eOff, title ->
            val cur = activeJumpSessionProvider()
            if (cur != null && cur.mode == mode && idx in cur.targets.indices) {
                val updated = cur.targets.toMutableList()
                updated[idx] = updated[idx].copy(chapterIndex = chIdx, blockIndex = blkIdx, startOffset = sOff, endOffset = eOff)
                onActiveJumpSessionChange(cur.copy(targets = updated))
            }
            repository.upsertReaderHighlight(hl.copy(chapterIndex = chIdx, blockIndex = blkIdx, startOffset = sOff, endOffset = eOff, chapterTitle = title))
        }
    }
}

internal fun dispatchReadiumSelectParagraph(
    scope: CoroutineScope,
    readiumController: ReadiumReaderController,
    activeSelection: ActiveInPlaceSelection?,
    readiumChapterIndex: Int,
    onActiveSelectionChange: (ActiveInPlaceSelection?) -> Unit
) {
    scope.launch {
        val expanded = readiumController.selectCurrentParagraph() ?: return@launch
        val (paraText, paraLocator, _) = expanded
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
