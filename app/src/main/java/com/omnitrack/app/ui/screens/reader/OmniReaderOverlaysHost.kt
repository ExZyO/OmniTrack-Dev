package com.omnitrack.app.ui.screens.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderSearchMatch
import com.omnitrack.app.data.reader.SearchHitTable
import com.omnitrack.app.data.repository.MediaRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Hosts all OmniReader modal overlays, sheets, popups, and full-screen viewers outside
 * `OmniReaderScreen` so both functions stay comfortably below ART's 16,384 DEX instruction limit.
 */
@Composable
fun OmniReaderOverlaysHost(
    context: Context,
    scope: CoroutineScope,
    epubUri: String,
    mediaId: Long,
    mediaItem: MediaItemEntity?,
    bookRuleKey: String,
    activeSession: EpubBookSession,
    activeChapter: ParsedChapterContent,
    currentChapterIndex: Int,
    overallProgressFraction: Float,
    liveReaderSettings: ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    repository: MediaRepository,
    prefManager: PreferenceManager,
    bookIndex: EpubBookIndex?,
    indexProgress: Pair<Int, Int>,
    searchHistory: List<String>,
    compiledReplaceRules: List<CompiledReplaceRule>,
    bookmarks: List<ReaderBookmarkEntity>,
    highlights: List<ReaderHighlightEntity>,
    sessions: List<ReaderSessionEntity>,
    totalWordsReadAllBooks: Long,
    illustrations: List<EpubIllustration>,
    positionHistory: List<ReaderPositionJumpPoint>,
    activeSelection: ActiveInPlaceSelection?,
    hideSelectionToolbar: Boolean = false,
    onActiveSelectionChange: (ActiveInPlaceSelection?) -> Unit,
    editingNoteHighlight: ReaderHighlightEntity?,
    onEditingNoteHighlightChange: (ReaderHighlightEntity?) -> Unit,
    activeNotePopup: Pair<ReaderHighlightEntity, Offset?>?,
    activeNoteAnchorBottomY: Float? = null,
    onActiveNotePopupChange: (Pair<ReaderHighlightEntity, Offset?>?) -> Unit,
    onSelectNoteHighlight: (ReaderHighlightEntity, Offset?) -> Unit = { _, _ -> },
    activeFootnotePopup: FootnotePopupState?,
    onActiveFootnotePopupChange: (FootnotePopupState?) -> Unit,
    showPositionHistoryPopup: Boolean,
    onShowPositionHistoryPopupChange: (Boolean) -> Unit,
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
    readiumEnabled: Boolean = false,
    onShowTypographySheetChange: (Boolean) -> Unit,
    showAutoScrollSheet: Boolean,
    onShowAutoScrollSheetChange: (Boolean) -> Unit,
    isAutoScrolling: Boolean,
    onToggleAutoScrolling: () -> Unit,
    showRsvpOverlay: Boolean,
    onShowRsvpOverlayChange: (Boolean) -> Unit,
    viewerIllustrationPath: String?,
    onViewerIllustrationPathChange: (String?) -> Unit,
    viewerNoteImagePath: String?,
    onViewerNoteImagePathChange: (String?) -> Unit,
    onOpenDetails: ((Long) -> Unit)?,
    onPickCustomFontFolder: () -> Unit,
    onRecordCurrentPositionInHistory: () -> Unit,
    onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit,
    onNavigateToTocNode: ((EpubTocNode) -> Unit)? = null,
    onJumpToIllustration: ((EpubIllustration) -> Unit)? = null,
    onJumpToAnnotationAndRepair: (chapterIdx: Int, blockIdx: Int, matchText: String, onRepair: suspend (Int, Int, Int, Int, String) -> Unit) -> Unit,
    onJumpToSearchMatchWithContext: (match: ReaderSearchMatch, allMatches: List<ReaderSearchMatch>, query: String, caseSensitive: Boolean, wholeWord: Boolean) -> Unit,
    onJumpToSearchHitTable: ((hitIndex: Int, table: SearchHitTable, query: String, caseSensitive: Boolean, wholeWord: Boolean, totalChapters: Int, titles: List<String>) -> Unit)? = null,
    onJumpToBookmarkWithContext: (bm: ReaderBookmarkEntity, allBookmarks: List<ReaderBookmarkEntity>) -> Unit,
    onJumpToHighlightWithContext: (hl: ReaderHighlightEntity, allItems: List<ReaderHighlightEntity>, isNotesTab: Boolean) -> Unit,
    onBack: () -> Unit,
    ttsFilterCount: Int = 0,
    showTtsVoicePicker: Boolean = false,
    onShowTtsVoicePickerChange: (Boolean) -> Unit = {},
    showTtsOptions: Boolean = false,
    onShowTtsOptionsChange: (Boolean) -> Unit = {},
    showTtsCharFilters: Boolean = false,
    onShowTtsCharFiltersChange: (Boolean) -> Unit = {},
    showTtsConfirmDialog: Boolean = false,
    onShowTtsConfirmDialogChange: (Boolean) -> Unit = {},
    onConfirmStartTts: () -> Unit = {},
    previewVoiceShortName: String? = null,
    isPreviewLoading: Boolean = false,
    onPreviewTtsVoice: (String) -> Unit = {},
    onStopPreviewTtsVoice: () -> Unit = {},
    onOpenSystemTtsSettings: () -> Unit = {},
    // Readium parity: RSVP seed fraction + history locator restore.
    rsvpSeedFraction: Float = 0f,
    onRestoreHistoryEntry: ((ReaderPositionJumpPoint) -> Unit)? = null,
    onSelectionDismissed: () -> Unit = {},
    onSelectParagraphOverride: (() -> Unit)? = null
) {
    val resolvedCoverModel = resolveReaderCinematicCoverModel(mediaItem, activeSession.coverPath)
    // Floating In-Place 3-Tier Selection Toolbar (hidden while dragging handles for clear visibility!)
    if (activeSelection != null && !hideSelectionToolbar) {
        val curSel = activeSelection
        // Menu actions (highlight/note/copy) dismiss right after firing;
        // the async save below must not resurrect the selection (which
        // would leave controller.selectionActive stuck, blocking
        // pull/swipe gestures in Readium mode).
        val selectionDismissed = remember(curSel) { mutableStateOf(false) }
        val matchedSourceHl = if (curSel.matchesSourceHighlightBounds()) curSel.sourceHighlight else null

        fun saveSelectionHighlight(
            startOff: Int,
            endOff: Int,
            slice: String,
            style: String,
            colorArgb: Int,
            showToast: Boolean
        ) {
            val resolved = resolveSelectionHighlightSave(
                selection = curSel,
                epubUri = epubUri,
                chapterIndex = curSel.chapterIndexOverride.takeIf { it >= 0 } ?: currentChapterIndex,
                chapterTitle = activeChapter.title,
                overallProgressFraction = overallProgressFraction,
                style = style,
                colorArgb = colorArgb,
                startOffsetOverride = startOff,
                endOffsetOverride = endOff,
                sliceOverride = slice
            )
            val normStyle = resolved.entity.style
            val pendingExisting = if (resolved.isUpdatingExisting) resolved.entity else null
            onActiveSelectionChange(
                curSel.copy(
                    style = normStyle,
                    colorArgb = colorArgb,
                    existingHighlight = pendingExisting
                )
            )
            scope.launch {
                val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = colorArgb)
                onUpdateLiveSettings(updatedSettings)
                prefManager.setReaderThemeSettings(updatedSettings)
                val savedId = repository.upsertReaderHighlight(resolved.entity)
                val finalId = if (resolved.isUpdatingExisting && resolved.entity.id > 0L) resolved.entity.id else savedId
                val savedEntity = resolved.entity.copy(id = finalId)
                if (!selectionDismissed.value) {
                    onActiveSelectionChange(
                        curSel.copy(
                            style = normStyle,
                            colorArgb = colorArgb,
                            existingHighlight = savedEntity,
                            sourceHighlight = savedEntity,
                            sourceStartBlockIndex = curSel.blockIndex,
                            sourceStartOffset = curSel.startOffset,
                            sourceEndBlockIndex = curSel.endBlockIndex,
                            sourceEndBlockOffset = curSel.endBlockOffset
                        )
                    )
                }
                if (showToast) {
                    Toast.makeText(context, "Highlighted", Toast.LENGTH_SHORT).show()
                }
            }
        }

        ReaderSelectionToolbar(
            selection = curSel,
            onStyleColorChange = { newStyle, newColor ->
                saveSelectionHighlight(
                    startOff = curSel.startOffset,
                    endOff = if (curSel.isMultiParagraph) curSel.endBlockOffset else curSel.endOffset,
                    slice = curSel.selectedText,
                    style = newStyle,
                    colorArgb = newColor,
                    showToast = false
                )
                selectionDismissed.value = true
                onActiveSelectionChange(null)
                onSelectionDismissed()
            },
            onCopy = { slice ->
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("Quote", slice))
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                onSelectionDismissed()
            },
            onHighlight = { startOff, endOff, slice, style, colorArgb ->
                saveSelectionHighlight(
                    startOff = startOff,
                    endOff = endOff,
                    slice = slice,
                    style = style,
                    colorArgb = colorArgb,
                    showToast = true
                )
                onSelectionDismissed()
            },
            onDictionary = { slice ->
                val url = buildDictionaryLookupUrl(slice, liveReaderSettings.dictUseGoogleDefine)
                if (url != null) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                }
            },
            onSaveNote = { startOff, endOff, slice, style, colorArgb, noteText, imagePath, applyEverywhere ->
                // Creating a fresh Note on unhighlighted text uses style = "NOTE" (clean underline only,
                // no colored highlight fill); adding a note to an existing highlight keeps its highlight style.
                val effectiveNoteStyle = if (curSel.sourceHighlight == null && curSel.existingHighlight == null) {
                    "NOTE"
                } else {
                    style
                }
                val resolved = resolveSelectionHighlightSave(
                    selection = curSel,
                    epubUri = epubUri,
                    chapterIndex = curSel.chapterIndexOverride.takeIf { it >= 0 } ?: currentChapterIndex,
                    chapterTitle = activeChapter.title,
                    overallProgressFraction = overallProgressFraction,
                    style = effectiveNoteStyle,
                    colorArgb = colorArgb,
                    startOffsetOverride = startOff,
                    endOffsetOverride = endOff,
                    sliceOverride = slice
                )
                scope.launch {
                    val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = colorArgb)
                    onUpdateLiveSettings(updatedSettings)
                    prefManager.setReaderThemeSettings(updatedSettings)
                    repository.upsertReaderHighlight(
                        resolved.entity.copy(
                            noteText = noteText.takeIf { it.isNotBlank() },
                            imagePath = imagePath,
                            applyToEntireBook = applyEverywhere
                        )
                    )
                }
                onSelectionDismissed()
            },
            onShare = { slice ->
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, slice)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Share passage"))
            },
            onSearchInBook = { slice ->
                onSearchInitialQueryChange(slice.trim())
                onShowSearchChange(true)
            },
            onTranslate = { slice ->
                runCatching {
                    val url = "https://translate.google.com/?sl=auto&tl=en&text=${Uri.encode(slice)}"
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            },
            onWebSearch = { slice ->
                runCatching {
                    val url = "https://www.google.com/search?q=${Uri.encode(slice)}"
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            },
            onSelectParagraph = {
                if (onSelectParagraphOverride != null) {
                    onSelectParagraphOverride()
                } else {
                    onActiveSelectionChange(
                        curSel.copy(
                            startOffset = 0,
                            endOffset = curSel.paragraphText.length,
                            endBlockIndex = curSel.blockIndex,
                            endBlockOffset = curSel.paragraphText.length,
                            multiParagraphText = null
                        )
                    )
                }
            },
            onDelete = matchedSourceHl?.let { hl ->
                { scope.launch { repository.deleteReaderHighlight(hl.id) } }
            },
            onDismiss = {
                selectionDismissed.value = true
                onActiveSelectionChange(null)
                onSelectionDismissed()
            }
        )
    }

    // Direct Note Editor Dialog
    if (editingNoteHighlight != null) {
        ReaderNoteEditorDialog(
            selectedSlice = editingNoteHighlight.selectedText,
            initialNoteText = editingNoteHighlight.noteText.orEmpty(),
            initialImagePath = editingNoteHighlight.imagePath,
            initialApplyToEntireBook = editingNoteHighlight.applyToEntireBook,
            onDismiss = { onEditingNoteHighlightChange(null) },
            onSave = { noteText, imagePath, applyEverywhere ->
                scope.launch {
                    repository.upsertReaderHighlight(
                        editingNoteHighlight.copy(
                            noteText = noteText.takeIf { it.isNotBlank() },
                            imagePath = imagePath,
                            applyToEntireBook = applyEverywhere
                        )
                    )
                }
                onEditingNoteHighlightChange(null)
            }
        )
    }

    // Floating Speech-Bubble Highlight Note Popup (dedicated note image viewer!)
    if (activeNotePopup != null) {
        val (noteHl, noteAnchor) = activeNotePopup
        ReaderNotePopupCard(
            highlight = noteHl,
            anchorOffset = noteAnchor,
            anchorBottomY = activeNoteAnchorBottomY,
            onEdit = {
                onActiveNotePopupChange(null)
                onEditingNoteHighlightChange(noteHl)
            },
            onSelectHighlight = {
                onActiveNotePopupChange(null)
                onSelectNoteHighlight(noteHl, noteAnchor)
            },
            onDelete = { scope.launch { repository.deleteReaderHighlight(noteHl.id) } },
            onOpenImage = { imgPath ->
                onActiveNotePopupChange(null)
                onViewerNoteImagePathChange(imgPath)
            },
            onDismiss = { onActiveNotePopupChange(null) }
        )
    }

    // Adaptive Footnote / Endnote Pop-up Card
    if (activeFootnotePopup != null) {
        val footnote = activeFootnotePopup
        val destChIdx = footnote.targetChapterIndex
        ReaderFootnotePopover(
            label = footnote.label,
            bodyText = footnote.bodyText,
            anchorOffset = footnote.anchorOffset,
            onOpenFullNote = if (destChIdx != null) {
                {
                    onActiveFootnotePopupChange(null)
                    onRecordCurrentPositionInHistory()
                    scope.launch {
                        val destCh = activeSession.loadChapter(destChIdx)
                        val destBlock = footnote.targetAnchorId?.let { destCh.anchorToBlockIndex[it] } ?: 0
                        onNavigateToChapter(destChIdx, destBlock, 0, false)
                    }
                }
            } else null,
            onDismiss = { onActiveFootnotePopupChange(null) }
        )
    }

    // Reading Position Jump History Modal (opens even when empty to explain jump history cleanly)
    if (showPositionHistoryPopup) {
        ReaderPositionHistoryPopup(
            history = positionHistory,
            onSelectPosition = { entry ->
                onShowPositionHistoryPopupChange(false)
                onRecordCurrentPositionInHistory()
                if (onRestoreHistoryEntry != null) onRestoreHistoryEntry(entry)
                else onNavigateToChapter(entry.chapterIndex, entry.blockIndex, entry.scrollOffsetPx, false)
            },
            onExitReader = {
                onShowPositionHistoryPopupChange(false)
                onBack()
            },
            onDismiss = { onShowPositionHistoryPopupChange(false) }
        )
    }

    // Book Information Screen (with Word Count Stats!)
    if (showBookInfo) {
        ReaderBookInfoScreen(
            session = activeSession,
            bookIndex = bookIndex,
            currentChapterIndex = currentChapterIndex,
            currentChapterTitle = activeChapter.title,
            overallPercent = overallProgressFraction,
            sessions = sessions,
            userRatingOutOf10 = mediaItem?.userRating,
            isFavorite = mediaItem?.isFavorite == true,
            hasLinkedMediaEntry = mediaId > 0L,
            totalWordsReadAllBooks = totalWordsReadAllBooks,
            onSetRatingOutOf10 = { rating ->
                val cur = mediaItem ?: return@ReaderBookInfoScreen
                scope.launch { repository.updateMedia(cur.copy(userRating = rating, lastUpdated = System.currentTimeMillis())) }
            },
            onToggleFavorite = {
                val cur = mediaItem ?: return@ReaderBookInfoScreen
                scope.launch { repository.updateMedia(cur.copy(isFavorite = !cur.isFavorite, lastUpdated = System.currentTimeMillis())) }
            },
            onOpenDetailsPage = if (mediaId > 0L && onOpenDetails != null) {
                { onShowBookInfoChange(false); onOpenDetails(mediaId) }
            } else null,
            onDismiss = { onShowBookInfoChange(false) },
            coverModelOverride = resolvedCoverModel
        )
    }

    // Navigation Screen (TOC, Bookmarks, Highlights, Notes, Art)
    if (navOverlayInitialTab != null) {
        ReaderNavigationScreen(
            bookTitle = activeSession.title,
            coverModel = resolvedCoverModel,
            initialTab = navOverlayInitialTab,
            tocTree = activeSession.tocTree,
            currentChapterIndex = currentChapterIndex,
            bookmarks = bookmarks,
            highlights = highlights,
            illustrations = illustrations.ifEmpty { activeSession.getCurrentIllustrationsSnapshot() },
            onSelectChapter = { chIdx ->
                onRecordCurrentPositionInHistory()
                onNavigateToChapter(chIdx, 0, 0, false)
            },
            onSelectTocNode = { node ->
                onRecordCurrentPositionInHistory()
                if (onNavigateToTocNode != null) {
                    onNavigateToTocNode(node)
                } else {
                    onNavigateToChapter(node.chapterIndex, 0, 0, false)
                }
            },
            onJumpToBookmark = { bm ->
                onRecordCurrentPositionInHistory()
                onJumpToAnnotationAndRepair(bm.chapterIndex, bm.blockIndex, bm.snippet) { chIdx, blkIdx, _, _, title ->
                    repository.insertReaderBookmark(bm.copy(chapterIndex = chIdx, blockIndex = blkIdx, chapterTitle = title))
                }
            },
            onJumpToBookmarkWithContext = { bm, allBm ->
                onRecordCurrentPositionInHistory()
                onJumpToBookmarkWithContext(bm, allBm)
            },
            onDeleteBookmark = { bm -> scope.launch { repository.deleteReaderBookmarkById(bm.id) } },
            onJumpToHighlight = { hl ->
                onRecordCurrentPositionInHistory()
                onJumpToAnnotationAndRepair(hl.chapterIndex, hl.blockIndex, hl.selectedText) { chIdx, blkIdx, sOff, eOff, title ->
                    repository.upsertReaderHighlight(
                        hl.copy(chapterIndex = chIdx, blockIndex = blkIdx, startOffset = sOff, endOffset = eOff, chapterTitle = title)
                    )
                }
            },
            onJumpToHighlightWithContext = { hl, allItems, isNotes ->
                onRecordCurrentPositionInHistory()
                onJumpToHighlightWithContext(hl, allItems, isNotes)
            },
            onDeleteHighlight = { hl -> scope.launch { repository.deleteReaderHighlight(hl.id) } },
            onOpenIllustration = { illusIdx ->
                val list = illustrations.ifEmpty { activeSession.getCurrentIllustrationsSnapshot() }
                onViewerIllustrationPathChange(list.getOrNull(illusIdx)?.filePath)
            },
            onOpenNoteImageFullScreen = { imgPath ->
                onViewerNoteImagePathChange(imgPath)
            },
            onJumpToIllustrationChapter = { chIdx ->
                onNavOverlayInitialTabChange(null)
                onRecordCurrentPositionInHistory()
                onNavigateToChapter(chIdx, 0, 0, false)
            },
            onJumpToIllustration = onJumpToIllustration,
            onEnsureIllustrationFile = { illus -> activeSession.ensureIllustrationFile(illus) },
            onDismiss = { onNavOverlayInitialTabChange(null) }
        )
    }

    // Search Screen
    if (showSearch) {
        val (effectiveMmapStore, rulesAlreadyApplied) = activeSession.getEffectiveTextMmapStore(compiledReplaceRules)
        ReaderSearchScreen(
            coverModel = resolvedCoverModel,
            bookIndex = bookIndex,
            indexProgress = indexProgress,
            currentChapter = activeChapter,
            currentChapterIndex = currentChapterIndex,
            searchHistory = searchHistory,
            onAddSearchHistory = { q -> scope.launch { prefManager.addReaderSearchQuery(q) } },
            onRemoveSearchHistoryItem = { q -> scope.launch { prefManager.removeReaderSearchQuery(q) } },
            onClearSearchHistory = { scope.launch { prefManager.clearReaderSearchHistory() } },
            onJumpToMatch = { match ->
                onJumpToSearchMatchWithContext(match, listOf(match), searchInitialQuery, false, false)
            },
            onJumpToMatchWithContext = { match, allMatches, cleanQ ->
                onJumpToSearchMatchWithContext(match, allMatches, cleanQ, false, false)
            },
            onJumpToMatchWithOptions = { match, allMatches, cleanQ, caseSens, whole ->
                onJumpToSearchMatchWithContext(match, allMatches, cleanQ, caseSens, whole)
            },
            onJumpToSearchHitTable = onJumpToSearchHitTable,
            textMmapStore = effectiveMmapStore,
            rulesAlreadyAppliedInStore = rulesAlreadyApplied,
            onEnsureRulesMmapStore = if (compiledReplaceRules.isNotEmpty() && !rulesAlreadyApplied) {
                { activeSession.ensureRulesMmapStore(compiledReplaceRules) }
            } else null,
            onQueryFtsCandidates = { q -> activeSession.queryFtsCandidateChapters(q) },
            onDismiss = { onShowSearchChange(false) },
            compiledReplaceRules = compiledReplaceRules,
            initialQuery = searchInitialQuery
        )
    }

    // Name Replacement Screen
    if (showNameReplacement) {
        ReaderNameReplacementScreen(
            bookTitle = activeSession.title,
            bookRuleKey = bookRuleKey,
            coverModel = resolvedCoverModel,
            onDismiss = { onShowNameReplacementChange(false) }
        )
    }

    // Typography Sheet
    if (showTypographySheet) {
        ReaderTypographySheet(
            coverModel = resolvedCoverModel,
            settings = liveReaderSettings,
            embeddedFontNames = activeSession.embeddedFonts.map { it.familyName },
            readiumEnabled = readiumEnabled,
            onUpdateSettings = onUpdateLiveSettings,
            onCommitSettings = { next ->
                onUpdateLiveSettings(next)
                scope.launch { prefManager.setReaderThemeSettings(next) }
            },
            onPickCustomFontFolder = onPickCustomFontFolder,
            onDismiss = { onShowTypographySheetChange(false) }
        )
    }

    // Auto-Scroll Sheet
    if (showAutoScrollSheet) {
        ReaderAutoScrollSheet(
            coverModel = resolvedCoverModel,
            settings = liveReaderSettings,
            isRunning = isAutoScrolling,
            onUpdateSettings = { next ->
                onUpdateLiveSettings(next)
                scope.launch { prefManager.setReaderThemeSettings(next) }
            },
            onToggleRunning = onToggleAutoScrolling,
            onDismiss = { onShowAutoScrollSheetChange(false) }
        )
    }

    // RSVP Overlay
    if (showRsvpOverlay) {
        val chapterWords = remember(activeChapter, compiledReplaceRules) {
            val joined = activeChapter.blocks.mapNotNull { b ->
                when (b) {
                    is EpubBlock.Paragraph -> b.text
                    is EpubBlock.Heading -> b.text
                    is EpubBlock.StyledBox -> b.lines.joinToString(" ") { it.text }
                    else -> null
                }
            }.joinToString(" ")
            val replaced = if (compiledReplaceRules.isEmpty()) joined
                else com.omnitrack.app.data.reader.ReaderTextReplacer
                    .apply(joined, compiledReplaceRules)
            replaced.split(Regex("\\s+")).filter { it.isNotBlank() }
        }
        ReaderRsvpOverlay(
            words = chapterWords,
            initialCursor = (rsvpSeedFraction.coerceIn(0f, 1f) *
                chapterWords.size).toInt()
                .coerceIn(0, (chapterWords.size - 1).coerceAtLeast(0)),
            wpm = liveReaderSettings.rsvpWpm,
            wordsPerChunk = liveReaderSettings.rsvpWordsPerChunk,
            onClose = { onShowRsvpOverlayChange(false) }
        )
    }

    // Full-screen Note Attachment Gallery: swipes through all note photos in exact reading order
    if (viewerNoteImagePath != null) {
        val notePhotoItems = remember(highlights, viewerNoteImagePath) {
            val ordered = highlights
                .asSequence()
                .filter { !it.imagePath.isNullOrBlank() }
                .sortedWith(compareBy<ReaderHighlightEntity> { it.chapterIndex }.thenBy { it.blockIndex }.thenBy { it.startOffset })
                .mapIndexed { idx, hl ->
                    val path = hl.imagePath!!
                    EpubIllustration(
                        index = idx,
                        chapterIndex = hl.chapterIndex,
                        chapterTitle = hl.chapterTitle.ifBlank { "Note Attachment" },
                        blockIndexInBook = hl.blockIndex,
                        filePath = path,
                        fileName = File(path).name
                    )
                }
                .distinctBy { it.filePath }
                .toList()
            if (ordered.any { it.filePath == viewerNoteImagePath }) {
                ordered
            } else {
                listOf(
                    EpubIllustration(
                        index = 0,
                        chapterIndex = currentChapterIndex,
                        chapterTitle = "Note Attachment",
                        blockIndexInBook = 0,
                        filePath = viewerNoteImagePath,
                        fileName = File(viewerNoteImagePath).name
                    )
                ) + ordered
            }
        }
        val initialNotePhotoIdx = notePhotoItems.indexOfFirst { it.filePath == viewerNoteImagePath }.coerceAtLeast(0)
        ReaderIllustrationViewer(
            bookTitle = "${activeSession.title} — Note Photos",
            illustrations = notePhotoItems,
            initialIndex = initialNotePhotoIdx,
            onDismiss = { onViewerNoteImagePathChange(null) }
        )
    } else if (viewerIllustrationPath != null) {
        val snapshot = illustrations.ifEmpty { activeSession.getCurrentIllustrationsSnapshot() }
        val foundIdx = snapshot.indexOfFirst { it.filePath == viewerIllustrationPath }
        val resolvedList = if (foundIdx >= 0) {
            snapshot
        } else {
            listOf(
                EpubIllustration(
                    index = 0,
                    chapterIndex = currentChapterIndex,
                    chapterTitle = activeChapter.title,
                    blockIndexInBook = 0,
                    filePath = viewerIllustrationPath,
                    fileName = File(viewerIllustrationPath).name
                )
            ) + snapshot
        }
        ReaderIllustrationViewer(
            bookTitle = activeSession.title,
            illustrations = resolvedList,
            initialIndex = if (foundIdx >= 0) foundIdx else 0,
            onEnsureIllustrationFile = { illus -> activeSession.ensureIllustrationFile(illus) },
            onDismiss = { onViewerIllustrationPathChange(null) }
        )
    }

    // Read Aloud Options Screen
    if (showTtsOptions) {
        ReaderTtsOptionsScreen(
            coverModel = resolvedCoverModel,
            settings = liveReaderSettings,
            ttsFilterCount = ttsFilterCount,
            onUpdateSettings = { next ->
                onUpdateLiveSettings(next)
                scope.launch { prefManager.setReaderThemeSettings(next) }
            },
            onOpenVoicePicker = {
                onShowTtsOptionsChange(false)
                onShowTtsVoicePickerChange(true)
            },
            onOpenCharFilters = { onShowTtsCharFiltersChange(true) },
            onOpenSystemTtsSettings = onOpenSystemTtsSettings,
            onDismiss = { onShowTtsOptionsChange(false) }
        )
    }

    // Read Aloud Voice & Engine Picker Screen
    if (showTtsVoicePicker) {
        ReaderTtsVoicePickerScreen(
            coverModel = resolvedCoverModel,
            settings = liveReaderSettings,
            previewVoiceShortName = previewVoiceShortName,
            isPreviewLoading = isPreviewLoading,
            onUpdateSettings = { next ->
                onUpdateLiveSettings(next)
                scope.launch { prefManager.setReaderThemeSettings(next) }
            },
            onPreviewVoice = onPreviewTtsVoice,
            onStopPreview = onStopPreviewTtsVoice,
            onOpenSystemTtsSettings = onOpenSystemTtsSettings,
            onDismiss = { onShowTtsVoicePickerChange(false) }
        )
    }

    // TTS Character Filters Modal Dialog
    if (showTtsCharFilters) {
        ReaderTtsCharFiltersDialog(
            repository = repository,
            onDismiss = { onShowTtsCharFiltersChange(false) }
        )
    }

    // Confirm before speaking dialog
    if (showTtsConfirmDialog) {
        AlertDialog(
            onDismissRequest = { onShowTtsConfirmDialogChange(false) },
            containerColor = Color(0xFF141416),
            title = { Text("Start Read Aloud?", color = Color.White) },
            text = {
                val engineName = if (liveReaderSettings.ttsEngine == "SYSTEM") {
                    "Android System TTS"
                } else {
                    "Built-in Edge-TTS (${liveReaderSettings.ttsEdgeVoiceDisplay.ifBlank { "Andrew (US)" }})"
                }
                Text("Begin reading aloud from here using $engineName?", color = Color.White.copy(alpha = 0.85f))
            },
            dismissButton = {
                TextButton(onClick = { onShowTtsConfirmDialogChange(false) }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onShowTtsConfirmDialogChange(false)
                        onConfirmStartTts()
                    }
                ) {
                    Text("Start", color = Color(0xFFE2B747))
                }
            }
        )
    }
}
