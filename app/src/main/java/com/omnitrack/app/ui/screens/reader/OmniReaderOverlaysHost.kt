package com.omnitrack.app.ui.screens.reader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderSearchMatch
import com.omnitrack.app.data.reader.SearchHitTable
import com.omnitrack.app.data.repository.MediaRepository
import kotlinx.coroutines.CoroutineScope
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
    onRegenerateCurrentTtsLine: (() -> Unit)? = null,
    onRegenerateCurrentTtsChapter: (() -> Unit)? = null,
    rsvpSeedFraction: Float = 0f,
    onRestoreHistoryEntry: ((ReaderPositionJumpPoint) -> Unit)? = null,
    onSelectionDismissed: () -> Unit = {},
    onSelectParagraphOverride: (() -> Unit)? = null
) {
    val resolvedCoverModel = resolveReaderCinematicCoverModel(mediaItem, activeSession.coverPath)

    if (activeSelection != null && !hideSelectionToolbar) {
        OmniReaderSelectionToolbarHost(
            context = context,
            scope = scope,
            curSel = activeSelection,
            epubUri = epubUri,
            currentChapterIndex = currentChapterIndex,
            currentChapterTitle = activeChapter.title,
            overallProgressFraction = overallProgressFraction,
            liveReaderSettings = liveReaderSettings,
            onUpdateLiveSettings = onUpdateLiveSettings,
            repository = repository,
            prefManager = prefManager,
            onActiveSelectionChange = onActiveSelectionChange,
            onSearchInitialQueryChange = onSearchInitialQueryChange,
            onShowSearchChange = onShowSearchChange,
            onSelectionDismissed = onSelectionDismissed,
            onSelectParagraphOverride = onSelectParagraphOverride
        )
    }

    OmniReaderNoteAndPopupOverlays(
        scope = scope,
        repository = repository,
        activeSession = activeSession,
        editingNoteHighlight = editingNoteHighlight,
        onEditingNoteHighlightChange = onEditingNoteHighlightChange,
        activeNotePopup = activeNotePopup,
        activeNoteAnchorBottomY = activeNoteAnchorBottomY,
        onActiveNotePopupChange = onActiveNotePopupChange,
        onSelectNoteHighlight = onSelectNoteHighlight,
        activeFootnotePopup = activeFootnotePopup,
        onActiveFootnotePopupChange = onActiveFootnotePopupChange,
        showPositionHistoryPopup = showPositionHistoryPopup,
        positionHistory = positionHistory,
        onShowPositionHistoryPopupChange = onShowPositionHistoryPopupChange,
        onRecordCurrentPositionInHistory = onRecordCurrentPositionInHistory,
        onNavigateToChapter = onNavigateToChapter,
        onRestoreHistoryEntry = onRestoreHistoryEntry,
        onViewerNoteImagePathChange = onViewerNoteImagePathChange,
        onBack = onBack
    )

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
                if (onNavigateToTocNode != null) onNavigateToTocNode(node)
                else onNavigateToChapter(node.chapterIndex, 0, 0, false)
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
            onOpenNoteImageFullScreen = { imgPath -> onViewerNoteImagePathChange(imgPath) },
            onJumpToIllustrationChapter = { chIdx ->
                onNavOverlayInitialTabChange(null)
                onRecordCurrentPositionInHistory()
                onNavigateToChapter(chIdx, 0, 0, false)
            },
            onJumpToIllustration = onJumpToIllustration,
            onEnsureIllustrationFile = { illus -> activeSession.ensureIllustrationFile(illus) },
            epubUri = epubUri,
            onImportBookmarks = { incoming ->
                val existing = repository.getReaderBookmarksOnce(epubUri)
                val batch = com.omnitrack.app.data.reader.ReaderAnnotationsBackupCodec.filterNewBookmarks(incoming, existing)
                batch.toInsert.forEach { bm ->
                    repository.insertReaderBookmark(bm.copy(id = 0L, epubUri = epubUri, mediaId = mediaId.takeIf { it > 0L }))
                }
                batch.toInsert.size to batch.skippedDuplicates
            },
            onImportHighlights = { incoming ->
                val existing = repository.getReaderHighlightsOnce(epubUri)
                val batch = com.omnitrack.app.data.reader.ReaderAnnotationsBackupCodec.filterNewHighlights(incoming, existing)
                batch.toInsert.forEach { hl ->
                    repository.upsertReaderHighlight(hl.copy(id = 0L, epubUri = epubUri))
                }
                batch.toInsert.size to batch.skippedDuplicates
            },
            onDismiss = { onNavOverlayInitialTabChange(null) }
        )
    }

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
            onJumpToMatch = { match -> onJumpToSearchMatchWithContext(match, listOf(match), searchInitialQuery, false, false) },
            onJumpToMatchWithContext = { match, allMatches, cleanQ -> onJumpToSearchMatchWithContext(match, allMatches, cleanQ, false, false) },
            onJumpToMatchWithOptions = { match, allMatches, cleanQ, caseSens, whole -> onJumpToSearchMatchWithContext(match, allMatches, cleanQ, caseSens, whole) },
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

    if (showNameReplacement) {
        ReaderNameReplacementScreen(
            bookTitle = activeSession.title,
            bookRuleKey = bookRuleKey,
            coverModel = resolvedCoverModel,
            onDismiss = { onShowNameReplacementChange(false) }
        )
    }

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

    OmniReaderViewersAndTtsHost(
        scope = scope,
        repository = repository,
        prefManager = prefManager,
        activeSession = activeSession,
        activeChapter = activeChapter,
        currentChapterIndex = currentChapterIndex,
        resolvedCoverModel = resolvedCoverModel,
        liveReaderSettings = liveReaderSettings,
        onUpdateLiveSettings = onUpdateLiveSettings,
        compiledReplaceRules = compiledReplaceRules,
        highlights = highlights,
        illustrations = illustrations,
        showRsvpOverlay = showRsvpOverlay,
        rsvpSeedFraction = rsvpSeedFraction,
        onShowRsvpOverlayChange = onShowRsvpOverlayChange,
        viewerNoteImagePath = viewerNoteImagePath,
        onViewerNoteImagePathChange = onViewerNoteImagePathChange,
        viewerIllustrationPath = viewerIllustrationPath,
        onViewerIllustrationPathChange = onViewerIllustrationPathChange,
        ttsFilterCount = ttsFilterCount,
        showTtsOptions = showTtsOptions,
        onShowTtsOptionsChange = onShowTtsOptionsChange,
        showTtsVoicePicker = showTtsVoicePicker,
        onShowTtsVoicePickerChange = onShowTtsVoicePickerChange,
        showTtsCharFilters = showTtsCharFilters,
        onShowTtsCharFiltersChange = onShowTtsCharFiltersChange,
        showTtsConfirmDialog = showTtsConfirmDialog,
        onShowTtsConfirmDialogChange = onShowTtsConfirmDialogChange,
        onConfirmStartTts = onConfirmStartTts,
        previewVoiceShortName = previewVoiceShortName,
        isPreviewLoading = isPreviewLoading,
        onPreviewTtsVoice = onPreviewTtsVoice,
        onStopPreviewTtsVoice = onStopPreviewTtsVoice,
        onOpenSystemTtsSettings = onOpenSystemTtsSettings,
        onRegenerateCurrentTtsLine = onRegenerateCurrentTtsLine,
        onRegenerateCurrentTtsChapter = onRegenerateCurrentTtsChapter
    )
}
