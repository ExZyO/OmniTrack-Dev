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
    onJumpToAnnotationAndRepair: (chapterIdx: Int, blockIdx: Int, matchText: String, onRepair: suspend (Int, Int, Int, Int, String) -> Unit) -> Unit,
    onJumpToSearchMatchWithContext: (match: ReaderSearchMatch, allMatches: List<ReaderSearchMatch>, query: String, caseSensitive: Boolean, wholeWord: Boolean) -> Unit,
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
    onOpenSystemTtsSettings: () -> Unit = {}
) {
    // Floating In-Place 3-Tier Selection Toolbar (hidden while dragging handles for clear visibility!)
    if (activeSelection != null && !hideSelectionToolbar) {
        val curSel = activeSelection
        val existingHl = curSel.existingHighlight
        ReaderSelectionToolbar(
            selection = curSel,
            onStyleColorChange = { newStyle, newColor ->
                val normStyle = if (newStyle == "SOLID") "HIGHLIGHT" else newStyle
                val targetEntity = ReaderHighlightEntity(
                    id = existingHl?.id ?: 0L,
                    epubUri = epubUri,
                    chapterIndex = currentChapterIndex,
                    blockIndex = curSel.blockIndex,
                    startOffset = curSel.startOffset,
                    endOffset = if (curSel.isMultiParagraph) curSel.endBlockOffset else curSel.endOffset,
                    selectedText = curSel.selectedText,
                    noteText = existingHl?.noteText,
                    imagePath = existingHl?.imagePath,
                    applyToEntireBook = existingHl?.applyToEntireBook ?: false,
                    colorArgb = newColor,
                    style = normStyle,
                    progressPercent = existingHl?.progressPercent ?: (overallProgressFraction * 100f),
                    chapterTitle = existingHl?.chapterTitle ?: activeChapter.title
                )
                onActiveSelectionChange(
                    curSel.copy(
                        style = normStyle,
                        colorArgb = newColor,
                        existingHighlight = existingHl
                    )
                )
                scope.launch {
                    val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = newColor)
                    onUpdateLiveSettings(updatedSettings)
                    prefManager.setReaderThemeSettings(updatedSettings)
                    val savedId = repository.upsertReaderHighlight(targetEntity)
                    val savedEntity = targetEntity.copy(id = if (existingHl != null && existingHl.id > 0L) existingHl.id else savedId)
                    onActiveSelectionChange(
                        curSel.copy(
                            style = normStyle,
                            colorArgb = newColor,
                            existingHighlight = savedEntity
                        )
                    )
                }
            },
            onCopy = { slice ->
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("Quote", slice))
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
            },
            onHighlight = { startOff, endOff, slice, style, colorArgb ->
                val savedSlice = if (curSel.isMultiParagraph) curSel.selectedText else slice
                scope.launch {
                    val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = colorArgb)
                    onUpdateLiveSettings(updatedSettings)
                    prefManager.setReaderThemeSettings(updatedSettings)
                    repository.upsertReaderHighlight(
                        ReaderHighlightEntity(
                            id = existingHl?.id ?: 0L,
                            epubUri = epubUri,
                            chapterIndex = currentChapterIndex,
                            blockIndex = curSel.blockIndex,
                            startOffset = if (curSel.isMultiParagraph) curSel.startOffset else startOff,
                            endOffset = if (curSel.isMultiParagraph) curSel.endBlockOffset else endOff,
                            selectedText = savedSlice,
                            noteText = existingHl?.noteText,
                            imagePath = existingHl?.imagePath,
                            applyToEntireBook = existingHl?.applyToEntireBook ?: false,
                            colorArgb = colorArgb,
                            style = if (style == "SOLID") "HIGHLIGHT" else style,
                            progressPercent = overallProgressFraction * 100f,
                            chapterTitle = activeChapter.title
                        )
                    )
                    Toast.makeText(context, "Highlighted", Toast.LENGTH_SHORT).show()
                }
            },
            onDictionary = { slice ->
                val word = slice.trim().substringBefore(' ')
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://en.wiktionary.org/wiki/$word")))
                }
            },
            onSaveNote = { startOff, endOff, slice, style, colorArgb, noteText, imagePath, applyEverywhere ->
                val savedSlice = if (curSel.isMultiParagraph) curSel.selectedText else slice
                scope.launch {
                    val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = colorArgb)
                    onUpdateLiveSettings(updatedSettings)
                    prefManager.setReaderThemeSettings(updatedSettings)
                    repository.upsertReaderHighlight(
                        ReaderHighlightEntity(
                            id = existingHl?.id ?: 0L,
                            epubUri = epubUri,
                            chapterIndex = currentChapterIndex,
                            blockIndex = curSel.blockIndex,
                            startOffset = if (curSel.isMultiParagraph) curSel.startOffset else startOff,
                            endOffset = if (curSel.isMultiParagraph) curSel.endBlockOffset else endOff,
                            selectedText = savedSlice,
                            noteText = noteText.takeIf { it.isNotBlank() },
                            imagePath = imagePath,
                            applyToEntireBook = applyEverywhere,
                            colorArgb = colorArgb,
                            style = if (style == "SOLID") "HIGHLIGHT" else style,
                            progressPercent = overallProgressFraction * 100f,
                            chapterTitle = activeChapter.title
                        )
                    )
                }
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
                onActiveSelectionChange(
                    curSel.copy(
                        startOffset = 0,
                        endOffset = curSel.paragraphText.length,
                        endBlockIndex = curSel.blockIndex,
                        endBlockOffset = curSel.paragraphText.length,
                        multiParagraphText = null
                    )
                )
            },
            onDelete = existingHl?.let { hl ->
                { scope.launch { repository.deleteReaderHighlight(hl.id) } }
            },
            onDismiss = { onActiveSelectionChange(null) }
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

    // Reading Position Jump History Modal
    if (showPositionHistoryPopup && positionHistory.isNotEmpty()) {
        ReaderPositionHistoryPopup(
            history = positionHistory,
            onSelectPosition = { entry ->
                onShowPositionHistoryPopupChange(false)
                onRecordCurrentPositionInHistory()
                onNavigateToChapter(entry.chapterIndex, entry.blockIndex, entry.scrollOffsetPx, false)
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
                scope.launch { repository.updateMedia(cur.copy(userRating = rating)) }
            },
            onToggleFavorite = {
                val cur = mediaItem ?: return@ReaderBookInfoScreen
                scope.launch { repository.updateMedia(cur.copy(isFavorite = !cur.isFavorite)) }
            },
            onOpenDetailsPage = if (mediaId > 0L && onOpenDetails != null) {
                { onShowBookInfoChange(false); onOpenDetails(mediaId) }
            } else null,
            onDismiss = { onShowBookInfoChange(false) }
        )
    }

    // Navigation Screen (TOC, Bookmarks, Highlights, Notes, Art)
    if (navOverlayInitialTab != null) {
        ReaderNavigationScreen(
            bookTitle = activeSession.title,
            coverModel = activeSession.coverPath,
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
            onEnsureIllustrationFile = { illus -> activeSession.ensureIllustrationFile(illus) },
            onDismiss = { onNavOverlayInitialTabChange(null) }
        )
    }

    // Search Screen
    if (showSearch) {
        ReaderSearchScreen(
            coverModel = activeSession.coverPath,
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
            coverModel = activeSession.coverPath,
            onDismiss = { onShowNameReplacementChange(false) }
        )
    }

    // Typography Sheet
    if (showTypographySheet) {
        ReaderTypographySheet(
            coverModel = activeSession.coverPath,
            settings = liveReaderSettings,
            embeddedFontNames = activeSession.embeddedFonts.map { it.familyName },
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
            coverModel = activeSession.coverPath,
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
        val chapterWords = remember(activeChapter) {
            activeChapter.blocks.mapNotNull { b ->
                when (b) {
                    is EpubBlock.Paragraph -> b.text
                    is EpubBlock.Heading -> b.text
                    is EpubBlock.StyledBox -> b.lines.joinToString(" ") { it.text }
                    else -> null
                }
            }.joinToString(" ").split(Regex("\\s+")).filter { it.isNotBlank() }
        }
        ReaderRsvpOverlay(
            words = chapterWords,
            wpm = liveReaderSettings.rsvpWpm,
            wordsPerChunk = liveReaderSettings.rsvpWordsPerChunk,
            onClose = { onShowRsvpOverlayChange(false) }
        )
    }

    // Dedicated single-image full-screen Note Attachment Viewer (never mixed into book illustrations!)
    if (viewerNoteImagePath != null) {
        ReaderIllustrationViewer(
            bookTitle = "Note Attachment",
            illustrations = listOf(
                EpubIllustration(
                    index = 0,
                    chapterIndex = currentChapterIndex,
                    chapterTitle = "Note Attachment",
                    blockIndexInBook = 0,
                    filePath = viewerNoteImagePath,
                    fileName = File(viewerNoteImagePath).name
                )
            ),
            initialIndex = 0,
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
            coverModel = activeSession.coverPath,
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
            coverModel = activeSession.coverPath,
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
