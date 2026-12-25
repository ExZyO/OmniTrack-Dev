package com.omnitrack.app.ui.screens.reader

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubSessionOpener
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.util.AppLogger
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

data class FootnotePopupState(
    val label: String,
    val bodyText: String,
    val anchorOffset: Offset?,
    val targetChapterIndex: Int?,
    val targetAnchorId: String?
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OmniReaderScreen(
    epubUri: String,
    mediaId: Long,
    onBack: () -> Unit,
    onOpenDetails: ((Long) -> Unit)? = null,
    onOpenReaderSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val repository = app.repository
    val prefManager = app.preferenceManager
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val readerSettings by prefManager.readerThemeSettings.collectAsState(initial = ReaderThemeSettings())
    var liveReaderSettings by remember { mutableStateOf(readerSettings) }
    LaunchedEffect(readerSettings) { liveReaderSettings = readerSettings }

    val bookmarks by repository.observeReaderBookmarks(epubUri).collectAsState(initial = emptyList())
    val highlights by repository.observeReaderHighlights(epubUri).collectAsState(initial = emptyList())
    val sessions by repository.observeReaderSessions(epubUri).collectAsState(initial = emptyList())
    val totalWordsReadAllBooks by repository.observeTotalWordsReadAllBooks().collectAsState(initial = 0L)
    val searchHistory by prefManager.readerSearchHistory.collectAsState(initial = emptyList())
    val mediaItem by remember(mediaId) {
        if (mediaId > 0L) repository.getMediaById(mediaId) else flowOf(null)
    }.collectAsState(initial = null)

    var session by remember { mutableStateOf<EpubBookSession?>(null) }
    var currentChapter by remember { mutableStateOf<ParsedChapterContent?>(null) }
    var bookIndex by remember { mutableStateOf<EpubBookIndex?>(null) }
    var indexProgress by remember { mutableStateOf(0 to 0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    val illustrations by remember(session) {
        session?.illustrationsFlow ?: MutableStateFlow(emptyList())
    }.collectAsState()

    var currentChapterIndex by remember { mutableIntStateOf(0) }
    var pendingBlockScrollIndex by remember { mutableIntStateOf(-1) }
    var pendingBlockScrollOffset by remember { mutableIntStateOf(0) }
    var pendingScrollToBottom by remember { mutableStateOf(false) }
    var scrollTriggerNonce by remember { mutableIntStateOf(0) }

    // Overlay / submenu visibility
    var showOverlay by remember { mutableStateOf(false) }
    var showTopOverflowMenu by remember { mutableStateOf(false) }
    var showBookInfo by remember { mutableStateOf(false) }
    var navOverlayInitialTab by remember { mutableStateOf<Int?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var searchInitialQuery by remember { mutableStateOf("") }
    var showNameReplacement by remember { mutableStateOf(false) }
    var showTypographySheet by remember { mutableStateOf(false) }
    var showAutoScrollSheet by remember { mutableStateOf(false) }
    var showTtsVoicePicker by remember { mutableStateOf(false) }
    var showTtsOptions by remember { mutableStateOf(false) }
    var showTtsCharFilters by remember { mutableStateOf(false) }
    var showTtsConfirmDialog by remember { mutableStateOf(false) }
    var showTtsControls by remember { mutableStateOf(false) }
    var isTtsScreenLocked by remember { mutableStateOf(false) }
    var isTtsFingerScrubbing by remember { mutableStateOf(false) }
    var ttsScrubEdgeRootPos by remember { mutableStateOf<Offset?>(null) }
    var pendingTtsAutoContinue by remember { mutableStateOf(false) }
    var viewerIllustrationPath by remember { mutableStateOf<String?>(null) }
    var viewerNoteImagePath by remember { mutableStateOf<String?>(null) }
    var activeJumpSession by remember { mutableStateOf<ReaderJumpSession?>(null) }
    var pinchHudFontSize by remember { mutableStateOf<Int?>(null) }
    val selectionRegistry = remember { ReaderSelectionLayoutRegistry() }
    val swipeOffsetX = remember { Animatable(0f) }
    val swipeAlpha = remember { Animatable(1f) }
    var isDraggingSelectionHandle by remember { mutableStateOf(false) }
    var isLongPressDraggingSelection by remember { mutableStateOf(false) }
    var longPressDragRootPos by remember { mutableStateOf<Offset?>(null) }
    var activeJumpJob by remember { mutableStateOf<Job?>(null) }
    var flashJumpBlock by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val chapterSearchHitsCache = remember { HashMap<String, List<com.omnitrack.app.data.reader.LocatedAnnotation>>() }
    var lastSearchCacheKey by remember { mutableStateOf("") }
    LaunchedEffect(activeJumpSession?.query, activeJumpSession?.caseSensitive, activeJumpSession?.wholeWord) {
        val nextKey = "${activeJumpSession?.query.orEmpty()}|${activeJumpSession?.caseSensitive}|${activeJumpSession?.wholeWord}"
        if (nextKey != lastSearchCacheKey) {
            chapterSearchHitsCache.clear()
            lastSearchCacheKey = nextKey
        }
    }
    var canvasRootTopY by remember { mutableFloatStateOf(0f) }
    var canvasHeightPx by remember { mutableFloatStateOf(0f) }

    // Highlight, note, footnote, and back-jump history popups
    var activeSelection by remember { mutableStateOf<ActiveInPlaceSelection?>(null) }
    var activeNotePopup by remember { mutableStateOf<Pair<ReaderHighlightEntity, Offset?>?>(null) }
    var editingNoteHighlight by remember { mutableStateOf<ReaderHighlightEntity?>(null) }
    var activeFootnotePopup by remember { mutableStateOf<FootnotePopupState?>(null) }
    var positionHistory by remember { mutableStateOf<List<ReaderPositionJumpPoint>>(emptyList()) }
    var showPositionHistoryPopup by remember { mutableStateOf(false) }

    // Auto-scroll state
    var isAutoScrolling by remember { mutableStateOf(false) }
    var showRsvpOverlay by remember { mutableStateOf(false) }
    var rollingBlindFraction by remember { mutableFloatStateOf(0f) }

    val sessionStartedAtMs = remember { System.currentTimeMillis() }
    var sessionWordsVisited by remember { mutableIntStateOf(0) }
    var lastChapterSwitchMs by remember { mutableLongStateOf(0L) }
    val listState = rememberLazyListState()

    val bookRuleKey = remember(session?.displayFileName) {
        ReaderTextReplacer.normalizeBookRuleKey(session?.displayFileName.orEmpty())
    }
    val activeReplaceRules by remember(bookRuleKey) {
        repository.observeReaderReplaceRulesForBook(bookRuleKey, isTtsFilter = false)
    }.collectAsState(initial = emptyList())
    val compiledReplaceRules = remember(activeReplaceRules) { ReaderTextReplacer.compile(activeReplaceRules) }

    // Unified Read Aloud controller (zero-gap Edge-TTS + Android System TTS)
    val ttsOnChapterFinishedRef = remember { java.util.concurrent.atomic.AtomicReference<() -> Unit>({}) }
    val ttsController = remember(epubUri) {
        ReaderTtsController(context) { ttsOnChapterFinishedRef.get().invoke() }
    }
    DisposableEffect(ttsController) {
        onDispose { ttsController.release() }
    }
    val ttsState by ttsController.uiState.collectAsState()
    LaunchedEffect(ttsState.isActive) {
        if (!ttsState.isActive) {
            showTtsControls = false
            isTtsScreenLocked = false
        }
    }

    // Readium (Build 1) engine state, held in OmniReaderReadiumBridge.kt.
    val readiumState = rememberOmniReaderReadiumState(
        epubUri = epubUri,
        repository = repository,
        liveReaderSettings = liveReaderSettings,
        ttsState = ttsState,
        currentChapter = currentChapter,
        currentChapterIndex = currentChapterIndex,
        compiledReplaceRules = compiledReplaceRules
    )
    val readiumEnabled = readiumState.isEnabled(liveReaderSettings.useReadiumBetaEngine)

    val customFontFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val updated = liveReaderSettings.copy(customFontFolderUri = treeUri.toString())
            liveReaderSettings = updated
            scope.launch { prefManager.setReaderThemeSettings(updated) }
            Toast.makeText(context, "Custom font folder saved", Toast.LENGTH_SHORT).show()
        }
    }

    fun recordCurrentPositionInHistory() {
        positionHistory = if (readiumEnabled) {
            readiumState.recordPositionInHistory(
                positionHistory,
                session,
                currentChapter,
                totalWords = bookIndex?.totalWords ?: 0
            )
        } else {
            recordNativePositionInHistory(
                positionHistory, session, currentChapter,
                currentChapterIndex, listState, bookIndex
            )
        }
    }

    // Native chapter load at an exact block index, bypassing the Readium branch in
    // navigateToChapter. Used when leaving Readium (toggle off / fallback),
    // where the captured readiumEnabled may still read true.
    fun loadNativeChapterAt(targetIdx: Int, targetBlockIdx: Int = 0) {
        val s = session ?: return
        if (s.chapters.isEmpty()) return
        val safeIdx = targetIdx.coerceIn(0, s.chapters.lastIndex)
        activeSelection = null
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
            val safeBlk = targetBlockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            listState.requestScrollToItem(safeBlk, 0)
            currentChapterIndex = safeIdx
            currentChapter = loaded
            pendingScrollToBottom = false
            pendingBlockScrollIndex = safeBlk
            pendingBlockScrollOffset = 0
            scrollTriggerNonce++
            launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
        }
    }

    fun navigateToChapter(
        targetIdx: Int,
        blockIdx: Int = 0,
        scrollOffsetPx: Int = 0,
        scrollToBottom: Boolean = false
    ) {
        val s = session ?: return
        if (s.chapters.isEmpty()) return
        val safeIdx = targetIdx.coerceIn(0, s.chapters.lastIndex)
        activeSelection = null
        if (readiumEnabled) {
            readiumState.navigateToChapter(
                scope, s, safeIdx, blockIdx, scrollToBottom,
                { currentChapterIndex },
                { currentChapterIndex = it },
                { currentChapter = it }
            )
            return
        }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
            val destBlk = if (scrollToBottom) {
                (loaded.blocks.size - 1).coerceAtLeast(0)
            } else {
                blockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            }
            val destOff = if (scrollToBottom) 100_000 else scrollOffsetPx.coerceAtLeast(0)
            listState.requestScrollToItem(destBlk, destOff)
            currentChapterIndex = safeIdx
            currentChapter = loaded
            sessionWordsVisited += loaded.wordCount
            pendingScrollToBottom = scrollToBottom
            pendingBlockScrollIndex = if (scrollToBottom) destBlk else -1
            pendingBlockScrollOffset = if (scrollToBottom) destOff else 0
            if (scrollToBottom) scrollTriggerNonce++
            launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
        }
    }

    fun navigateToTocNode(node: EpubTocNode) {
        val s = session ?: return
        if (s.chapters.isEmpty()) return
        val resolvedFromHref = if (node.chapterIndex == 0 && node.href.isNotBlank()) {
            s.resolveChapterIndexByHref(node.href)
        } else null
        val safeIdx = (resolvedFromHref ?: node.chapterIndex).coerceIn(0, s.chapters.lastIndex)
        activeSelection = null
        if (readiumEnabled) {
            activeJumpJob?.cancel()
            readiumState.navigateToTocNode(
                scope, s, node, safeIdx,
                { currentChapterIndex },
                { currentChapterIndex = it },
                { currentChapter = it }
            )
            return
        }
        activeJumpJob?.cancel()
        activeJumpJob = scope.launch {
            val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
            val destBlock = node.anchorId?.let { rawAnchor ->
                loaded.anchorToBlockIndex[rawAnchor]
                    ?: loaded.anchorToBlockIndex[Uri.decode(rawAnchor)]
                    ?: loaded.anchorToBlockIndex[rawAnchor.lowercase()]
            } ?: 0
            AppLogger.d("ReaderTOC", "TOC jump '${node.title}' href='${node.href}' anchor='${node.anchorId}' -> ch=$safeIdx blk=$destBlock")
            val safeDest = destBlock.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            listState.requestScrollToItem(safeDest, 0)
            currentChapterIndex = safeIdx
            currentChapter = loaded
            sessionWordsVisited += loaded.wordCount
            pendingScrollToBottom = false
            pendingBlockScrollIndex = -1
            pendingBlockScrollOffset = 0
            launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
        }
    }

    fun jumpToAnnotationAndRepair(
        chapterIdx: Int,
        blockIdx: Int,
        matchText: String,
        scrollOffsetPx: Int = 0,
        onRepair: suspend (resolvedCh: Int, resolvedBlk: Int, startOff: Int, endOff: Int, title: String) -> Unit
    ) {
        val s = session ?: return
        if (s.chapters.isEmpty()) return
        if (readiumEnabled) {
            val safe = chapterIdx.coerceIn(0, s.chapters.lastIndex)
            readiumState.jumpToAnnotation(
                scope, s, safe, matchText, compiledReplaceRules,
                { currentChapterIndex },
                { currentChapterIndex = it },
                { currentChapter = it }
            )
            return
        }
        activeSelection = null
        activeJumpJob?.cancel()
        activeJumpJob = performNativeAnnotationJumpAndRepair(
            scope = scope,
            session = s,
            currentChapter = currentChapter,
            currentChapterIndex = currentChapterIndex,
            bookIndex = bookIndex,
            listState = listState,
            chapterIdx = chapterIdx,
            blockIdx = blockIdx,
            matchText = matchText,
            scrollOffsetPx = scrollOffsetPx,
            onFlashJumpBlock = { flashJumpBlock = it },
            onApplyLoadedChapter = { chIdx, loaded, destBlk ->
                listState.requestScrollToItem(destBlk, 0)
                currentChapterIndex = chIdx
                currentChapter = loaded
                pendingScrollToBottom = false
                pendingBlockScrollIndex = -1
                pendingBlockScrollOffset = 0
            },
            onFallbackNavigate = { base, blk, offPx ->
                navigateToChapter(base, blk, offPx)
            },
            onRepair = onRepair
        )
    }

    val bodyFontFamily = remember(session?.embeddedFonts, liveReaderSettings.overrideFontName) {
        when (liveReaderSettings.overrideFontName ?: "EPUB_DEFAULT") {
            "SERIF" -> FontFamily.Serif
            "SANS" -> FontFamily.SansSerif
            "MONOSPACE" -> FontFamily.Monospace
            else -> {
                val primary = session?.embeddedFonts?.firstOrNull { !it.isItalic && !it.isBold }
                    ?: session?.embeddedFonts?.firstOrNull()
                if (primary != null && File(primary.filePath).exists()) {
                    runCatching { FontFamily(Typeface.createFromFile(primary.filePath)) }.getOrDefault(FontFamily.Serif)
                } else FontFamily.Serif
            }
        }
    }

    val canvasBgColor = remember(liveReaderSettings.bgColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(liveReaderSettings.bgColorHex)) }.getOrDefault(Color.Black)
    }
    val canvasTextColor = remember(liveReaderSettings.textColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(liveReaderSettings.textColorHex)) }.getOrDefault(Color.White)
    }
    val ttsFilterRules by remember(repository) {
        repository.observeReaderReplaceRulesForScope(ReaderTextReplacer.GLOBAL_SCOPE, isTtsFilter = true)
    }.collectAsState(initial = emptyList())
    val compiledTtsFilters = remember(ttsFilterRules) { ReaderTextReplacer.compile(ttsFilterRules) }

    // Lazily pre-build rules-applied mmap store in the background when a book has active replace rules
    LaunchedEffect(session, bookIndex, compiledReplaceRules) {
        val s = session ?: return@LaunchedEffect
        if (bookIndex == null) return@LaunchedEffect
        if (s.getTextMmapStore() == null) return@LaunchedEffect
        s.ensureRulesMmapStore(compiledReplaceRules)
    }

    ttsOnChapterFinishedRef.set {
        val s = session
        if (s != null && currentChapterIndex < s.chapters.lastIndex) {
            pendingTtsAutoContinue = true
            navigateToChapter(currentChapterIndex + 1, 0)
        } else {
            ttsController.stop()
        }
    }

    // Unified Back navigation: overlays -> lock toast -> 2-step Read Aloud pause/stop -> reader history
    OmniReaderBackHandler(
        context = context,
        viewerNoteImagePath = viewerNoteImagePath,
        onClearViewerNoteImagePath = { viewerNoteImagePath = null },
        viewerIllustrationPath = viewerIllustrationPath,
        onClearViewerIllustrationPath = { viewerIllustrationPath = null },
        showRsvpOverlay = showRsvpOverlay,
        onCloseRsvpOverlay = { showRsvpOverlay = false },
        showTtsCharFilters = showTtsCharFilters,
        onCloseTtsCharFilters = { showTtsCharFilters = false },
        showTtsConfirmDialog = showTtsConfirmDialog,
        onCloseTtsConfirmDialog = { showTtsConfirmDialog = false },
        showTtsVoicePicker = showTtsVoicePicker,
        onCloseTtsVoicePicker = { showTtsVoicePicker = false },
        showTtsOptions = showTtsOptions,
        onCloseTtsOptions = { showTtsOptions = false },
        editingNoteHighlight = editingNoteHighlight,
        onClearEditingNoteHighlight = { editingNoteHighlight = null },
        activeSelection = activeSelection,
        onClearActiveSelection = {
            activeSelection = null
            readiumState.controller.clearSelection()
        },
        activeNotePopup = activeNotePopup,
        onClearActiveNotePopup = { activeNotePopup = null },
        activeFootnotePopup = activeFootnotePopup,
        onClearActiveFootnotePopup = { activeFootnotePopup = null },
        showTopOverflowMenu = showTopOverflowMenu,
        onCloseTopOverflowMenu = { showTopOverflowMenu = false },
        showNameReplacement = showNameReplacement,
        onCloseNameReplacement = { showNameReplacement = false },
        showSearch = showSearch,
        onCloseSearch = { showSearch = false },
        showTypographySheet = showTypographySheet,
        onCloseTypographySheet = { showTypographySheet = false },
        showAutoScrollSheet = showAutoScrollSheet,
        onCloseAutoScrollSheet = { showAutoScrollSheet = false },
        navOverlayInitialTab = navOverlayInitialTab,
        onCloseNavOverlay = { navOverlayInitialTab = null },
        showBookInfo = showBookInfo,
        onCloseBookInfo = { showBookInfo = false },
        showOverlay = showOverlay,
        onCloseOverlay = { showOverlay = false },
        activeJumpSession = activeJumpSession,
        onClearActiveJumpSession = { activeJumpSession = null },
        showPositionHistoryPopup = showPositionHistoryPopup,
        onShowPositionHistoryPopupChange = { showPositionHistoryPopup = it },
        hasPositionHistory = positionHistory.isNotEmpty(),
        ttsState = ttsState,
        ttsController = ttsController,
        isTtsScreenLocked = isTtsScreenLocked,
        isAutoScrolling = isAutoScrolling,
        onStopAutoScroll = { isAutoScrolling = false },
        onShowTtsControlsChange = { showTtsControls = it },
        onIsTtsScreenLockedChange = { isTtsScreenLocked = it }
    )
    LaunchedEffect(currentChapter, compiledReplaceRules, compiledTtsFilters) {
        val ch = currentChapter ?: return@LaunchedEffect
        val autoCont = pendingTtsAutoContinue
        pendingTtsAutoContinue = false
        ttsController.updateChapterBlocks(
            blocks = ch.blocks,
            startBlockIndex = 0,
            replaceRules = compiledReplaceRules,
            ttsFilters = compiledTtsFilters,
            autoContinueIfActive = autoCont
        )
    }
    val currentChapterHighlights = remember(highlights, currentChapterIndex) {
        highlights.filter { it.chapterIndex == currentChapterIndex }
    }
    val bookWideHighlights = remember(highlights) {
        highlights.filter { it.applyToEntireBook && it.selectedText.trim().length >= 2 }
    }

    val isCurrentPositionBookmarked by remember(
        bookmarks,
        currentChapterIndex,
        currentChapter?.blocks?.size,
        listState.firstVisibleItemIndex,
        listState.firstVisibleItemScrollOffset,
        readiumEnabled,
        readiumState.locatorJson,
        readiumState.liveChapterProgression
    ) {
        derivedStateOf {
            if (readiumEnabled) {
                readiumState.isPositionBookmarked(
                    bookmarks = bookmarks,
                    currentChapterBlockCount = currentChapter?.blocks?.size ?: 0
                )
            } else {
                bookmarks.any {
                    it.chapterIndex == currentChapterIndex && (
                        (it.blockIndex == listState.firstVisibleItemIndex &&
                            abs(it.scrollOffsetPx - listState.firstVisibleItemScrollOffset) <= 60) ||
                            (!it.locatorJson.isNullOrBlank() && abs(it.blockIndex - listState.firstVisibleItemIndex) <= 1)
                        )
                }
            }
        }
    }

    val overallProgressFraction by remember(
        session,
        currentChapter,
        currentChapterIndex,
        listState.firstVisibleItemIndex,
        readiumEnabled,
        readiumState.progression
    ) {
        derivedStateOf {
            if (readiumEnabled) {
                readiumState.progression.coerceIn(0f, 1f)
            } else {
                val totalCh = session?.chapters?.size?.coerceAtLeast(1) ?: 1
                val blocksCount = currentChapter?.blocks?.size?.coerceAtLeast(1) ?: 1
                val chFrac = listState.firstVisibleItemIndex.toFloat() / blocksCount.toFloat()
                ((currentChapterIndex + chFrac) / totalCh.toFloat()).coerceIn(0f, 1f)
            }
        }
    }

    val boundaryPullRef = remember { BoundaryPullRef() }
    var gestureStartedAtBottom by remember { mutableStateOf(false) }
    var gestureStartedAtTop by remember { mutableStateOf(false) }
    val densityLocal = androidx.compose.ui.platform.LocalDensity.current

    ReaderSideEffectsHost(
        context = context,
        scope = scope,
        epubUri = epubUri,
        mediaId = mediaId,
        repository = repository,
        listState = listState,
        densityLocal = densityLocal,
        session = session,
        onSessionChange = { session = it },
        currentChapter = currentChapter,
        onCurrentChapterChange = { currentChapter = it },
        currentChapterIndex = currentChapterIndex,
        onCurrentChapterIndexChange = { currentChapterIndex = it },
        bookIndex = bookIndex,
        onBookIndexChange = { bookIndex = it },
        onIndexProgressChange = { indexProgress = it },
        onIsLoadingChange = { isLoading = it },
        onLoadErrorChange = { loadError = it },
        pendingBlockScrollIndex = pendingBlockScrollIndex,
        pendingBlockScrollOffset = pendingBlockScrollOffset,
        pendingScrollToBottom = pendingScrollToBottom,
        scrollTriggerNonce = scrollTriggerNonce,
        onClearPendingScroll = {
            pendingScrollToBottom = false
            pendingBlockScrollIndex = -1
            pendingBlockScrollOffset = 0
        },
        onAddSessionWordsVisited = { sessionWordsVisited += it },
        sessionStartedAtMs = sessionStartedAtMs,
        sessionWordsVisitedProvider = { sessionWordsVisited },
        showSearch = showSearch,
        bookmarks = bookmarks,
        highlights = highlights,
        liveReaderSettings = liveReaderSettings,
        compiledReplaceRules = compiledReplaceRules,
        selectionRegistry = selectionRegistry,
        flashJumpBlock = flashJumpBlock,
        onClearFlashJumpBlock = { flashJumpBlock = null },
        activeSelection = activeSelection,
        onActiveSelectionChange = { activeSelection = it },
        activeNotePopup = activeNotePopup,
        onClearNotePopup = { activeNotePopup = null },
        activeFootnotePopup = activeFootnotePopup,
        onClearFootnotePopup = { activeFootnotePopup = null },
        isDraggingSelectionHandle = isDraggingSelectionHandle,
        isLongPressDraggingSelection = isLongPressDraggingSelection,
        longPressDragRootPos = longPressDragRootPos,
        ttsScrubEdgeRootPos = ttsScrubEdgeRootPos,
        ttsController = ttsController,
        canvasRootTopY = canvasRootTopY,
        canvasHeightPx = canvasHeightPx,
        isAutoScrolling = isAutoScrolling,
        onIsAutoScrollingChange = { isAutoScrolling = it },
        onShowRsvpOverlayChange = { showRsvpOverlay = it },
        rollingBlindFractionProvider = { rollingBlindFraction },
        onRollingBlindFractionChange = { rollingBlindFraction = it },
        onNavigateToNextChapter = { navigateToChapter(currentChapterIndex + 1, 0) },
        readiumEnabled = readiumEnabled
    )

    val chapterSwitchNestedScroll = rememberChapterSwitchNestedScroll(
        densityLocal = densityLocal,
        listState = listState,
        haptic = haptic,
        boundaryPullRef = boundaryPullRef,
        liveReaderSettings = liveReaderSettings,
        session = session,
        currentChapterIndex = currentChapterIndex,
        activeSelection = activeSelection,
        ttsActive = ttsState.isActive,
        gestureStartedAtBottomProvider = { gestureStartedAtBottom },
        gestureStartedAtTopProvider = { gestureStartedAtTop },
        lastChapterSwitchMsProvider = { lastChapterSwitchMs },
        onLastChapterSwitchMsChange = { lastChapterSwitchMs = it },
        onNavigateToChapter = { targetIdx, blkIdx, offPx, toBottom ->
            navigateToChapter(targetIdx, blkIdx, offPx, toBottom)
        }
    )

    val effectiveCanvasBg = if (liveReaderSettings.useCinematicReaderBackground) Color.Transparent else canvasBgColor

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (liveReaderSettings.useCinematicReaderBackground) Color.Black else canvasBgColor)
    ) {
        val cinematicCoverModel = session?.coverPath?.takeIf { it.isNotBlank() }
            ?: mediaItem?.customCoverPath?.takeIf { it.isNotBlank() }
            ?: mediaItem?.coverUrl?.takeIf { it.isNotBlank() }
        if (liveReaderSettings.useCinematicReaderBackground && cinematicCoverModel != null) {
            ReaderCinematicBackdrop(coverModel = cinematicCoverModel) { }
        }

        when {
            isLoading -> {
                Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(14.dp))
                    Text("Opening book…", color = Color.White, fontSize = 14.sp)
                }
            }

            loadError != null -> {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Could not open EPUB", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(loadError.orEmpty(), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White)
                            .clickable { onBack() }
                            .padding(horizontal = 22.dp, vertical = 10.dp)
                    ) {
                        Text("Go Back", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }

            session != null && currentChapter != null &&
                readiumState.looksLikeEpub && !readiumState.readerEngineOverrideLoaded -> {
                // Cold-open: don't mount native canvas until engine
                // override is known (avoids native->Readium flash).
                // No spinner: Room lookup is milliseconds, and an opaque
                // box would cover the cinematic backdrop / vanish on
                // light themes. effectiveCanvasBg is transparent in
                // cinematic mode so the backdrop shows through.
                Box(
                    modifier = Modifier.fillMaxSize()
                        .background(effectiveCanvasBg)
                )
            }

            session != null && currentChapter != null -> {
                OmniReaderLoadedContent(
                    context = context,
                    scope = scope,
                    epubUri = epubUri,
                    mediaId = mediaId,
                    mediaItem = mediaItem,
                    bookRuleKey = bookRuleKey,
                    activeSession = session!!,
                    activeChapter = currentChapter!!,
                    currentChapterIndex = currentChapterIndex,
                    currentChapterProvider = { currentChapter },
                    currentChapterIndexProvider = { currentChapterIndex },
                    bookIndex = bookIndex,
                    indexProgress = indexProgress,
                    overallProgressFraction = overallProgressFraction,
                    liveReaderSettings = liveReaderSettings,
                    onUpdateLiveSettings = { liveReaderSettings = it },
                    canvasTextColor = canvasTextColor,
                    effectiveCanvasBg = effectiveCanvasBg,
                    bodyFontFamily = bodyFontFamily,
                    compiledReplaceRules = compiledReplaceRules,
                    compiledTtsFilters = compiledTtsFilters,
                    ttsFilterRules = ttsFilterRules,
                    currentChapterHighlights = currentChapterHighlights,
                    bookWideHighlights = bookWideHighlights,
                    bookmarks = bookmarks,
                    highlights = highlights,
                    sessions = sessions,
                    totalWordsReadAllBooks = totalWordsReadAllBooks,
                    illustrations = illustrations,
                    positionHistory = positionHistory,
                    searchHistory = searchHistory,
                    isCurrentPositionBookmarked = isCurrentPositionBookmarked,
                    listState = listState,
                    selectionRegistry = selectionRegistry,
                    activeSelection = activeSelection,
                    onActiveSelectionChange = { activeSelection = it },
                    hideSelectionToolbar = isDraggingSelectionHandle || isLongPressDraggingSelection,
                    onLongPressDragStateChange = { dragging, rootPos ->
                        isLongPressDraggingSelection = dragging
                        longPressDragRootPos = rootPos
                    },
                    onDraggingSelectionHandleChange = { isDraggingSelectionHandle = it },
                    activeNotePopup = activeNotePopup,
                    onActiveNotePopupChange = { activeNotePopup = it },
                    editingNoteHighlight = editingNoteHighlight,
                    onEditingNoteHighlightChange = { editingNoteHighlight = it },
                    activeFootnotePopup = activeFootnotePopup,
                    onActiveFootnotePopupChange = { activeFootnotePopup = it },
                    showPositionHistoryPopup = showPositionHistoryPopup,
                    onShowPositionHistoryPopupChange = { showPositionHistoryPopup = it },
                    showOverlay = showOverlay,
                    onShowOverlayChange = { showOverlay = it },
                    showTopOverflowMenu = showTopOverflowMenu,
                    onShowTopOverflowMenuChange = { showTopOverflowMenu = it },
                    showBookInfo = showBookInfo,
                    onShowBookInfoChange = { showBookInfo = it },
                    navOverlayInitialTab = navOverlayInitialTab,
                    onNavOverlayInitialTabChange = { navOverlayInitialTab = it },
                    showSearch = showSearch,
                    onShowSearchChange = { showSearch = it },
                    searchInitialQuery = searchInitialQuery,
                    onSearchInitialQueryChange = { searchInitialQuery = it },
                    showNameReplacement = showNameReplacement,
                    onShowNameReplacementChange = { showNameReplacement = it },
                    showTypographySheet = showTypographySheet,
                    onShowTypographySheetChange = { showTypographySheet = it },
                    showAutoScrollSheet = showAutoScrollSheet,
                    onShowAutoScrollSheetChange = { showAutoScrollSheet = it },
                    isAutoScrolling = isAutoScrolling,
                    onIsAutoScrollingChange = { isAutoScrolling = it },
                    showRsvpOverlay = showRsvpOverlay,
                    onShowRsvpOverlayChange = { showRsvpOverlay = it },
                    rollingBlindFraction = rollingBlindFraction,
                    viewerIllustrationPath = viewerIllustrationPath,
                    onViewerIllustrationPathChange = { viewerIllustrationPath = it },
                    viewerNoteImagePath = viewerNoteImagePath,
                    onViewerNoteImagePathChange = { viewerNoteImagePath = it },
                    activeJumpSession = activeJumpSession,
                    activeJumpSessionProvider = { activeJumpSession },
                    onActiveJumpSessionChange = { activeJumpSession = it },
                    activeJumpJobProvider = { activeJumpJob },
                    onActiveJumpJobChange = { activeJumpJob = it },
                    chapterSearchHitsCache = chapterSearchHitsCache,
                    flashJumpBlock = flashJumpBlock,
                    onFlashJumpBlock = { flashJumpBlock = it },
                    pinchHudFontSize = pinchHudFontSize,
                    onPinchHudFontSizeChange = { pinchHudFontSize = it },
                    swipeOffsetX = swipeOffsetX,
                    swipeAlpha = swipeAlpha,
                    chapterSwitchNestedScroll = chapterSwitchNestedScroll,
                    onCanvasBoundsChanged = { topY, hPx ->
                        canvasRootTopY = topY
                        canvasHeightPx = hPx
                    },
                    onGestureStartedAtEdges = { atTop, atBottom ->
                        gestureStartedAtTop = atTop
                        gestureStartedAtBottom = atBottom
                        boundaryPullRef.value = 0f
                        boundaryPullRef.didHaptic = false
                    },
                    lastChapterSwitchMsProvider = { lastChapterSwitchMs },
                    onLastChapterSwitchMsChange = { lastChapterSwitchMs = it },
                    onLoadedChapter = { chIdx, loaded, destBlk ->
                        val safeDest = destBlk.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
                        listState.requestScrollToItem(safeDest, 0)
                        currentChapterIndex = chIdx
                        currentChapter = loaded
                        pendingScrollToBottom = false
                        pendingBlockScrollIndex = -1
                        pendingBlockScrollOffset = 0
                    },
                    onScrubTargetChapterLoaded = { targetCh, targetBlk, loaded ->
                        currentChapterIndex = targetCh
                        currentChapter = loaded
                        pendingScrollToBottom = false
                        pendingBlockScrollIndex = targetBlk
                        pendingBlockScrollOffset = 0
                        scrollTriggerNonce++
                    },
                    onNavigateToChapter = { targetIdx, blkIdx, offPx, toBottom ->
                        navigateToChapter(targetIdx, blkIdx, offPx, toBottom)
                    },
                    onNavigateToTocNode = { node -> navigateToTocNode(node) },
                    onJumpToAnnotationAndRepair = { chIdx, blkIdx, matchText, offPx, onRepair ->
                        jumpToAnnotationAndRepair(chIdx, blkIdx, matchText, offPx, onRepair)
                    },
                    onRecordCurrentPositionInHistory = { recordCurrentPositionInHistory() },
                    onLinkClick = { href, label, anchor ->
                        handleNativeLinkClick(
                            context, scope, session, currentChapterIndex,
                            href, label, anchor,
                            { recordCurrentPositionInHistory() },
                            { ch, blk -> navigateToChapter(ch, blk) },
                            { activeFootnotePopup = it }
                        )
                    },
                    onToggleBookmark = {
                        if (readiumEnabled) {
                            readiumState.toggleBookmark(
                                context, scope, repository, mediaId,
                                bookmarks, session, currentChapter
                            )
                        } else {
                            toggleNativeBookmarkAtCurrentPosition(
                                context, scope, repository, epubUri, mediaId,
                                currentChapter, currentChapterIndex, listState,
                                overallProgressFraction, bookmarks
                            )
                        }
                    },
                    onOpenDetails = onOpenDetails,
                    onOpenReaderSettings = onOpenReaderSettings,
                    onPickCustomFontFolder = { customFontFolderLauncher.launch(null) },
                    onBack = onBack,
                    ttsController = ttsController,
                    ttsState = ttsState,
                    showTtsControls = showTtsControls,
                    onShowTtsControlsChange = { showTtsControls = it },
                    isTtsScreenLocked = isTtsScreenLocked,
                    onIsTtsScreenLockedChange = { isTtsScreenLocked = it },
                    isTtsFingerScrubbing = isTtsFingerScrubbing,
                    onIsTtsFingerScrubbingChange = { isTtsFingerScrubbing = it },
                    onTtsScrubEdgePosChange = { ttsScrubEdgeRootPos = it },
                    showTtsVoicePicker = showTtsVoicePicker,
                    onShowTtsVoicePickerChange = { showTtsVoicePicker = it },
                    showTtsOptions = showTtsOptions,
                    onShowTtsOptionsChange = { showTtsOptions = it },
                    showTtsCharFilters = showTtsCharFilters,
                    onShowTtsCharFiltersChange = { showTtsCharFilters = it },
                    showTtsConfirmDialog = showTtsConfirmDialog,
                    onShowTtsConfirmDialogChange = { showTtsConfirmDialog = it },
                    prefManager = prefManager,
                    repository = repository,
                    haptic = haptic,
                    densityLocal = densityLocal,
                    readiumEnabled = readiumEnabled,
                    showReadiumSwitch = readiumState.looksLikeEpub,
                    readiumController = readiumState.controller,
                    readiumInitialLocatorJson = readiumState.initialLocatorJson,
                    onReadiumLocatorChanged = { prog, chIdx, json ->
                        readiumState.onLocatorChanged(
                            prog, chIdx, json, currentChapterIndex
                        ) { currentChapterIndex = it }
                    },
                    onReadiumLiveChapterProgressionChanged = { liveProg ->
                        readiumState.onLiveChapterProgression(liveProg)
                    },
                    onToggleReadiumEngine = { enabled ->
                        val updatedSettings = liveReaderSettings.copy(useReadiumBetaEngine = enabled)
                        liveReaderSettings = updatedSettings
                        scope.launch { prefManager.setReaderThemeSettings(updatedSettings) }
                        readiumState.setEngineEnabled(
                            enabled = enabled,
                            wasReadium = readiumEnabled,
                            scope = scope,
                            repository = repository,
                            session = session,
                            currentChapter = currentChapter,
                            compiledReplaceRules = compiledReplaceRules,
                            nativeChapter = currentChapterIndex,
                            nativeBlock = listState.firstVisibleItemIndex,
                            nativeOffset = listState.firstVisibleItemScrollOffset,
                            nativeProgress = overallProgressFraction,
                            onClearSelection = { activeSelection = null },
                            onStopAutoScroll = { isAutoScrolling = false },
                            onLoadNativeChapter = { chIdx, blkIdx -> loadNativeChapterAt(chIdx, blkIdx) }
                        )
                    },
                    onReadiumFallbackToNative = {
                        readiumState.fallbackToNative(
                            scope, repository,
                            { activeSelection = null },
                            { isAutoScrolling = false },
                            { loadNativeChapterAt(it) }
                        )
                    },
                    onOpenReadiumIllustrationHref = { href ->
                        readiumState.openIllustrationHref(
                            context, scope, href, illustrations, session
                        ) { viewerIllustrationPath = it }
                    },
                    readiumChapterIndex = readiumState.chapterIndex,
                    readiumChapterProgression = {
                        readiumState.controller.chapterProgression
                    },
                    onReadiumFootnoteHref = { href, label ->
                        readiumState.handleFootnoteHref(
                            context, scope, session, href, label,
                            { currentChapterIndex },
                            { recordCurrentPositionInHistory() },
                            { activeSelection = null },
                            { currentChapterIndex = it },
                            { currentChapter = it },
                            { activeFootnotePopup = it }
                        )
                    },
                    onRestoreHistoryEntry = { entry ->
                        val restored = entry.locatorJson
                            ?.takeIf { it.isNotBlank() && readiumEnabled }
                            ?.let { readiumState.controller.goLocatorJson(it) } == true
                        if (!restored) {
                            navigateToChapter(
                                entry.chapterIndex, entry.blockIndex,
                                entry.scrollOffsetPx, false)
                        } else {
                            currentChapterIndex = entry.chapterIndex
                            readiumState.chapterIndex = entry.chapterIndex
                        }
                    }
                )
            }
        }
    }
}
