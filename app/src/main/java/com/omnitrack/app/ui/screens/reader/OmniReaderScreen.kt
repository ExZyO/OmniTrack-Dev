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
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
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
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubLinkTarget
import com.omnitrack.app.data.reader.EpubSessionOpener
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.util.AppLogger
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

private class BoundaryPullRef(var value: Float = 0f, var didHaptic: Boolean = false)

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
    var pendingTtsAutoContinue by remember { mutableStateOf(false) }
    var ttsSettingsSaveJob by remember { mutableStateOf<Job?>(null) }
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

    // Step-by-step Back navigation (+ Reading Position Jump History popup when jump points exist)
    val hasAnyOverlayOpen = viewerNoteImagePath != null ||
        viewerIllustrationPath != null ||
        showRsvpOverlay ||
        showTtsCharFilters ||
        showTtsConfirmDialog ||
        showTtsVoicePicker ||
        showTtsOptions ||
        editingNoteHighlight != null ||
        activeSelection != null ||
        activeNotePopup != null ||
        activeFootnotePopup != null ||
        showTopOverflowMenu ||
        showNameReplacement ||
        showSearch ||
        showTypographySheet ||
        showAutoScrollSheet ||
        navOverlayInitialTab != null ||
        showBookInfo ||
        showOverlay ||
        activeJumpSession != null

    BackHandler(enabled = hasAnyOverlayOpen || showPositionHistoryPopup || positionHistory.isNotEmpty()) {
        when {
            viewerNoteImagePath != null -> viewerNoteImagePath = null
            viewerIllustrationPath != null -> viewerIllustrationPath = null
            showRsvpOverlay -> showRsvpOverlay = false
            showTtsCharFilters -> showTtsCharFilters = false
            showTtsConfirmDialog -> showTtsConfirmDialog = false
            showTtsVoicePicker -> showTtsVoicePicker = false
            showTtsOptions -> showTtsOptions = false
            editingNoteHighlight != null -> editingNoteHighlight = null
            activeSelection != null -> activeSelection = null
            activeNotePopup != null -> activeNotePopup = null
            activeFootnotePopup != null -> activeFootnotePopup = null
            showTopOverflowMenu -> showTopOverflowMenu = false
            showNameReplacement -> showNameReplacement = false
            showSearch -> showSearch = false
            showTypographySheet -> showTypographySheet = false
            showAutoScrollSheet -> showAutoScrollSheet = false
            navOverlayInitialTab != null -> navOverlayInitialTab = null
            showBookInfo -> showBookInfo = false
            showOverlay -> showOverlay = false
            activeJumpSession != null -> activeJumpSession = null
            showPositionHistoryPopup -> showPositionHistoryPopup = false
            positionHistory.isNotEmpty() -> showPositionHistoryPopup = true
        }
    }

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

    DisposableEffect(liveReaderSettings.keepScreenAwake) {
        val window = (context as? Activity)?.window
        if (liveReaderSettings.keepScreenAwake) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // Open session (< 150ms), log to History, build fast text index (~1s), then extract all illustrations in background
    LaunchedEffect(epubUri) {
        isLoading = true
        loadError = null
        bookIndex = null
        indexProgress = 0 to 0
        runCatching {
            val opened = EpubSessionOpener.openSession(context, epubUri)
            runCatching { repository.claimPendingReaderDataForBook(epubUri, opened.displayFileName) }
            val saved = repository.getLocalEpubByUri(epubUri)
            session = opened
            val savedChapter = (saved?.readerChapterIndex ?: 0).coerceIn(0, (opened.chapters.size - 1).coerceAtLeast(0))
            currentChapterIndex = savedChapter
            val loadedChapter = opened.loadChapter(savedChapter)
            currentChapter = loadedChapter
            sessionWordsVisited += loadedChapter.wordCount
            pendingBlockScrollIndex = (saved?.readerBlockIndex ?: 0).coerceIn(0, (loadedChapter.blocks.size - 1).coerceAtLeast(0))
            pendingBlockScrollOffset = saved?.readerScrollOffsetPx ?: 0
            isLoading = false

            // Log reading activity to History & promote Plan-to-Read to In-Progress
            if (mediaId > 0L) {
                launch(Dispatchers.IO) {
                    runCatching {
                        val existing = repository.getMediaByIdOnce(mediaId)
                        if (existing != null) {
                            val nextStatus = if (existing.status == TrackingStatus.PLAN_TO_TRACK) {
                                TrackingStatus.IN_PROGRESS
                            } else {
                                existing.status
                            }
                            repository.updateMedia(
                                existing.copy(
                                    status = nextStatus,
                                    lastUpdated = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
            }

            // Pass 1: Fast text search index in parallel with prefetch (never blocked behind adjacent image I/O)
            launch(Dispatchers.IO) {
                runCatching { opened.prefetchAdjacent(savedChapter) }
            }
            launch(Dispatchers.IO) {
                runCatching {
                    val idx = opened.buildSearchAndStatsIndex { done, total ->
                        launch(Dispatchers.Main) { indexProgress = done to total }
                    }
                    withContext(Dispatchers.Main) { bookIndex = idx }
                    opened.extractAllIllustrationsInBackground()
                }.onFailure { err ->
                    com.omnitrack.app.util.AppLogger.e("OmniReader", "buildSearchAndStatsIndex failed: ${err.message}", err)
                }
            }
        }.onFailure { err ->
            loadError = err.message ?: "Failed to open EPUB"
            isLoading = false
        }
    }

    LaunchedEffect(showSearch, session, bookIndex) {
        if (showSearch && bookIndex == null) {
            val s = session ?: return@LaunchedEffect
            val idx = withContext(Dispatchers.IO) {
                runCatching {
                    s.buildSearchAndStatsIndex { done, total ->
                        scope.launch(Dispatchers.Main) { indexProgress = done to total }
                    }
                }.getOrNull()
            }
            if (idx != null) {
                bookIndex = idx
            }
        }
    }

    // Close session & log reading session on exit
    DisposableEffect(epubUri) {
        onDispose {
            val activeSession = session
            val elapsedSec = ((System.currentTimeMillis() - sessionStartedAtMs) / 1000L).coerceAtLeast(0L)
            val totalChapters = activeSession?.chapters?.size?.coerceAtLeast(1) ?: 1
            val endPct = ((currentChapterIndex + 0.5f) / totalChapters.toFloat()).coerceIn(0f, 1f)
            if (elapsedSec >= 5L) {
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        repository.recordReaderSession(
                            epubUri = epubUri,
                            durationSecondsDelta = elapsedSec.toInt(),
                            wordsReadDelta = sessionWordsVisited.coerceAtLeast(10),
                            progressPercent = endPct * 100f
                        )
                    }
                }
            }
            runCatching { activeSession?.close() }
        }
    }

    // Apply pending block scroll when chapter or trigger nonce changes (supports same-chapter jumps!)
    LaunchedEffect(currentChapter, pendingBlockScrollIndex, scrollTriggerNonce) {
        val ch = currentChapter ?: return@LaunchedEffect
        if (pendingBlockScrollIndex >= 0 && ch.blocks.isNotEmpty()) {
            val target = pendingBlockScrollIndex.coerceIn(0, ch.blocks.lastIndex)
            listState.scrollToItem(target, pendingBlockScrollOffset.coerceAtLeast(0))
            if (pendingScrollToBottom) {
                pendingScrollToBottom = false
                androidx.compose.runtime.withFrameNanos {}
                listState.scrollToItem(ch.blocks.lastIndex, 100_000)
            }
            pendingBlockScrollIndex = -1
            pendingBlockScrollOffset = 0
        }
    }

    // Auto-reconcile ONLY unpositioned imported highlights (blockIndex=0, startOffset=0) so valid highlights are never hijacked
    LaunchedEffect(currentChapter, highlights.size) {
        val ch = currentChapter ?: return@LaunchedEffect
        if (ch.blocks.isEmpty() || highlights.isEmpty()) return@LaunchedEffect
        val candidates = highlights.filter { hl ->
            hl.blockIndex == 0 &&
                hl.startOffset == 0 &&
                abs(hl.chapterIndex - ch.chapterIndex) <= 3 &&
                hl.selectedText.length >= 3
        }
        if (candidates.isEmpty()) return@LaunchedEffect
        launch(Dispatchers.IO) {
            for (hl in candidates) {
                val alreadyMatches = hl.chapterIndex == ch.chapterIndex &&
                    (ch.blocks.getOrNull(hl.blockIndex) as? EpubBlock.Paragraph)?.text
                        ?.contains(hl.selectedText.take(24), ignoreCase = true) == true
                if (alreadyMatches) continue
                val loc = ReaderAnnotationLocator.locateInBlocks(ch.blocks, hl.selectedText) ?: continue
                runCatching {
                    repository.upsertReaderHighlight(
                        hl.copy(
                            chapterIndex = ch.chapterIndex,
                            blockIndex = loc.blockIndex,
                            startOffset = loc.startOffset,
                            endOffset = loc.endOffset,
                            chapterTitle = ch.title
                        )
                    )
                }
            }
        }
    }

    // Background batch-reconcile unpositioned imported bookmarks & highlights once bookIndex is ready
    // so every Jump Bar tap in COTE / ORV already knows its exact chapter & block (0–10ms instant jumps!)
    LaunchedEffect(bookIndex, session) {
        val s = session ?: return@LaunchedEffect
        val idx = bookIndex ?: return@LaunchedEffect
        if (s.chapters.isEmpty()) return@LaunchedEffect
        val unposBookmarks = bookmarks.filter {
            it.chapterIndex == 0 && it.blockIndex == 0 && it.snippet.trim().length >= 6
        }.take(200)
        val unposHighlights = highlights.filter {
            it.chapterIndex == 0 && it.blockIndex == 0 && it.startOffset == 0 && it.selectedText.trim().length >= 6
        }.take(200)
        if (unposBookmarks.isEmpty() && unposHighlights.isEmpty()) return@LaunchedEffect

        launch(Dispatchers.Default) {
            suspend fun findChapterFast(probe: String): Int? {
                val cleaned = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(probe)
                    .map { ReaderAnnotationLocator.normalizeForProbeMatch(it).lowercase(java.util.Locale.ROOT).take(36) }
                    .filter { it.length >= 4 }
                    .distinct()
                    .take(3)
                if (cleaned.isEmpty()) return null
                val ftsHits = s.queryFtsCandidateChapters(cleaned.first())
                if (!ftsHits.isNullOrEmpty()) {
                    for (candCh in ftsHits.sorted().take(8)) {
                        val ch = idx.searchChapters.getOrNull(candCh) ?: continue
                        if (ch.blocks.any { blk -> cleaned.any { p -> blk.probeNormalizedLower().contains(p) } }) {
                            return candCh
                        }
                    }
                }
                for (ch in idx.searchChapters) {
                    if (ch.blocks.any { blk -> cleaned.any { p -> blk.probeNormalizedLower().contains(p) } }) {
                        return ch.chapterIndex
                    }
                }
                return null
            }

            for (bm in unposBookmarks) {
                val candCh = findChapterFast(bm.snippet) ?: continue
                val loaded = runCatching { s.loadChapter(candCh) }.getOrNull() ?: continue
                val loc = ReaderAnnotationLocator.locateInBlocks(loaded.blocks, bm.snippet) ?: continue
                runCatching {
                    repository.insertReaderBookmark(
                        bm.copy(
                            chapterIndex = candCh,
                            blockIndex = loc.blockIndex,
                            chapterTitle = loaded.title
                        )
                    )
                }
            }
            for (hl in unposHighlights) {
                val candCh = findChapterFast(hl.selectedText) ?: continue
                val loaded = runCatching { s.loadChapter(candCh) }.getOrNull() ?: continue
                val loc = ReaderAnnotationLocator.locateInBlocks(loaded.blocks, hl.selectedText) ?: continue
                runCatching {
                    repository.upsertReaderHighlight(
                        hl.copy(
                            chapterIndex = candCh,
                            blockIndex = loc.blockIndex,
                            startOffset = loc.startOffset,
                            endOffset = loc.endOffset,
                            chapterTitle = loaded.title
                        )
                    )
                }
            }
        }
    }

    // Clear selection registry on chapter change so stale coordinates never linger
    LaunchedEffect(currentChapter?.chapterIndex) {
        selectionRegistry.clear()
    }

    // Heal any previously imported Moon+ notes that still hold raw <img src="..."> markup
    LaunchedEffect(epubUri) {
        runCatching {
            com.omnitrack.app.data.reader.ReaderBackupImporter.healExistingInlineNoteImages(
                context = context,
                repository = repository,
                epubUri = epubUri
            )
        }
    }

    // Clear jump flash indicator after 1.6s
    LaunchedEffect(flashJumpBlock) {
        if (flashJumpBlock != null) {
            delay(1600L)
            flashJumpBlock = null
        }
    }

    // Auto-dismiss transient popups AND clear text selection on manual user scroll
    // (keep selection alive while user is actively holding a blue handle or long-press dragging!)
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            if (activeNotePopup != null) activeNotePopup = null
            if (activeFootnotePopup != null) activeFootnotePopup = null
            if (activeSelection != null && !isDraggingSelectionHandle && !isLongPressDraggingSelection) {
                activeSelection = null
            }
        }
    }

    fun recordCurrentPositionInHistory() {
        val s = session ?: return
        val ch = currentChapter ?: return
        val curBlk = listState.firstVisibleItemIndex.coerceIn(0, (ch.blocks.size - 1).coerceAtLeast(0))
        val curOff = listState.firstVisibleItemScrollOffset.coerceAtLeast(0)
        val top = positionHistory.firstOrNull()
        if (top != null && top.chapterIndex == currentChapterIndex && top.blockIndex == curBlk) return

        val totalCh = s.chapters.size.coerceAtLeast(1)
        val chFrac = if (ch.blocks.isNotEmpty()) curBlk.toFloat() / ch.blocks.size.toFloat() else 0f
        val overallPct = ((currentChapterIndex + chFrac) / totalCh.toFloat()).coerceIn(0f, 1f)
        val totalWords = bookIndex?.totalWords ?: max(1, ch.wordCount * totalCh)
        val totalPages = max(1, (totalWords / 250.0).roundToInt())
        val currentPage = (totalPages * overallPct).roundToInt().coerceIn(1, totalPages)

        val rawSnippet = ch.blocks.drop(curBlk).firstNotNullOfOrNull { b ->
            when (b) {
                is EpubBlock.Paragraph -> b.text.takeIf { it.isNotBlank() }
                is EpubBlock.Heading -> b.text.takeIf { it.isNotBlank() }
                is EpubBlock.StyledBox -> b.lines.firstOrNull()?.text?.takeIf { it.isNotBlank() }
                else -> null
            }
        }?.replace(Regex("\\s+"), " ")?.trim()?.take(90) ?: ch.title

        val entry = ReaderPositionJumpPoint(
            timestampMs = System.currentTimeMillis(),
            chapterIndex = currentChapterIndex,
            blockIndex = curBlk,
            scrollOffsetPx = curOff,
            pageRatioLabel = "$currentPage/$totalPages",
            snippet = rawSnippet
        )
        positionHistory = (listOf(entry) + positionHistory.filterNot {
            it.chapterIndex == entry.chapterIndex && it.blockIndex == entry.blockIndex
        }).take(10)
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
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
            currentChapterIndex = safeIdx
            currentChapter = loaded
            sessionWordsVisited += loaded.wordCount
            if (scrollToBottom) {
                pendingBlockScrollIndex = (loaded.blocks.size - 1).coerceAtLeast(0)
                pendingBlockScrollOffset = 100_000
                pendingScrollToBottom = true
            } else {
                pendingScrollToBottom = false
                pendingBlockScrollIndex = blockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
                pendingBlockScrollOffset = scrollOffsetPx.coerceAtLeast(0)
            }
            scrollTriggerNonce++
            launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
        }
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

    fun navigateToTocNode(node: EpubTocNode) {
        val s = session ?: return
        if (s.chapters.isEmpty()) return
        val resolvedFromHref = if (node.chapterIndex == 0 && node.href.isNotBlank()) {
            s.resolveChapterIndexByHref(node.href)
        } else null
        val safeIdx = (resolvedFromHref ?: node.chapterIndex).coerceIn(0, s.chapters.lastIndex)
        activeSelection = null
        activeJumpJob?.cancel()
        activeJumpJob = scope.launch {
            val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
            val destBlock = node.anchorId?.let { rawAnchor ->
                loaded.anchorToBlockIndex[rawAnchor]
                    ?: loaded.anchorToBlockIndex[Uri.decode(rawAnchor)]
                    ?: loaded.anchorToBlockIndex[rawAnchor.lowercase()]
            } ?: 0
            AppLogger.d("ReaderTOC", "TOC jump '${node.title}' href='${node.href}' anchor='${node.anchorId}' -> ch=$safeIdx blk=$destBlock")
            currentChapterIndex = safeIdx
            currentChapter = loaded
            sessionWordsVisited += loaded.wordCount
            pendingScrollToBottom = false
            pendingBlockScrollIndex = destBlock.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            pendingBlockScrollOffset = 0
            scrollTriggerNonce++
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
        activeSelection = null
        activeJumpJob?.cancel()
        val base = chapterIdx.coerceIn(0, s.chapters.lastIndex)
        val probe = matchText.trim()
        // 0ms fast-path when jumping inside the currently loaded chapter!
        val activeCh = currentChapter
        if (base == currentChapterIndex && activeCh != null && activeCh.blocks.isNotEmpty()) {
            val safeHint = blockIdx.coerceIn(0, activeCh.blocks.lastIndex)
            val hintText = when (val b = activeCh.blocks[safeHint]) {
                is EpubBlock.Paragraph -> b.text
                is EpubBlock.Heading -> b.text
                is EpubBlock.StyledBox -> b.combinedPlainText()
                else -> ""
            }
            val normHint = ReaderAnnotationLocator.normalizeForProbeMatch(hintText)
            val normProbeHead = ReaderAnnotationLocator.normalizeForProbeMatch(probe).take(16)
            if (probe.length < 3 || (normProbeHead.isNotEmpty() && normHint.contains(normProbeHead, ignoreCase = true))) {
                flashJumpBlock = base to safeHint
                activeJumpJob = scope.launch { listState.scrollToItem(safeHint, scrollOffsetPx.coerceAtLeast(0)) }
                return
            }
            val directLoc = ReaderAnnotationLocator.locateInBlocks(activeCh.blocks, probe)
            if (directLoc != null) {
                val safeBlk = directLoc.blockIndex.coerceIn(0, activeCh.blocks.lastIndex)
                flashJumpBlock = base to safeBlk
                activeJumpJob = scope.launch {
                    listState.scrollToItem(safeBlk, 0)
                    launch(Dispatchers.IO) {
                        runCatching { onRepair(base, safeBlk, directLoc.startOffset, directLoc.endOffset, activeCh.title) }
                    }
                }
                return
            }
        }
        activeJumpJob = scope.launch {
            if (probe.length >= 3) {
                val resolved = withContext(Dispatchers.Default) {
                    // Check the expected chapter FIRST for instant jumps!
                    val baseLoaded = s.loadChapter(base)
                    val baseLoc = ReaderAnnotationLocator.locateInBlocks(baseLoaded.blocks, probe)
                    if (baseLoc != null) {
                        return@withContext Triple(base, baseLoaded, baseLoc)
                    }
                    // 1–3ms FTS4 candidate lookup + zero-allocation SIMD probeNormalizedLower fallback!
                    val cleanedProbes = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(probe)
                        .map { ReaderAnnotationLocator.normalizeForProbeMatch(it).lowercase(java.util.Locale.ROOT).take(36) }
                        .filter { it.length >= 4 }
                        .distinct()
                        .take(4)
                    val ftsCandidates = if (cleanedProbes.isNotEmpty()) {
                        s.queryFtsCandidateChapters(cleanedProbes.first())
                    } else null
                    val candidateChapters = buildList {
                        val idx = bookIndex
                        if (!ftsCandidates.isNullOrEmpty()) {
                            val orderedFts = ftsCandidates.filter { it != base }.sortedBy { abs(it - base) }
                            if (idx != null && cleanedProbes.isNotEmpty()) {
                                orderedFts.forEach { candCh ->
                                    val ch = idx.searchChapters.getOrNull(candCh)
                                    val hit = ch?.blocks?.any { blk ->
                                        val normBlk = blk.probeNormalizedLower()
                                        cleanedProbes.any { p -> normBlk.contains(p) }
                                    } ?: true
                                    if (hit && candCh !in this) add(candCh)
                                }
                            } else {
                                orderedFts.take(8).forEach { if (it !in this) add(it) }
                            }
                        }
                        if (idx != null && cleanedProbes.isNotEmpty() && isEmpty()) {
                            idx.searchChapters.forEach { ch ->
                                if (ch.chapterIndex != base) {
                                    val hit = ch.blocks.any { blk ->
                                        val normBlk = blk.probeNormalizedLower()
                                        cleanedProbes.any { p -> normBlk.contains(p) }
                                    }
                                    if (hit && ch.chapterIndex !in this) add(ch.chapterIndex)
                                }
                            }
                        }
                        for (delta in 1..4) {
                            val prev = base - delta
                            val next = base + delta
                            if (prev >= 0 && prev !in this) add(prev)
                            if (next <= s.chapters.lastIndex && next !in this) add(next)
                        }
                    }
                    for (candCh in candidateChapters) {
                        val loaded = s.loadChapter(candCh)
                        val loc = ReaderAnnotationLocator.locateInBlocks(loaded.blocks, probe)
                        if (loc != null) return@withContext Triple(candCh, loaded, loc)
                    }
                    null
                }
                if (resolved != null) {
                    val (candCh, loaded, loc) = resolved
                    AppLogger.d("ReaderJump", "Jump ch=$chapterIdx blk=$blockIdx probe='${probe.take(28)}' -> resolvedCh=$candCh blk=${loc.blockIndex}")
                    currentChapterIndex = candCh
                    currentChapter = loaded
                    pendingBlockScrollIndex = loc.blockIndex
                    pendingBlockScrollOffset = 0
                    flashJumpBlock = candCh to loc.blockIndex
                    scrollTriggerNonce++
                    launch(Dispatchers.IO) {
                        runCatching { onRepair(candCh, loc.blockIndex, loc.startOffset, loc.endOffset, loaded.title) }
                        s.prefetchAdjacent(candCh)
                    }
                    return@launch
                }
            }
            AppLogger.d("ReaderJump", "Jump fallback ch=$base blk=$blockIdx probe='${probe.take(28)}'")
            flashJumpBlock = base to blockIdx
            navigateToChapter(base, blockIdx, scrollOffsetPx)
        }
    }

    // Persist reading position & History timestamp whenever scroll settles
    LaunchedEffect(currentChapterIndex, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) {
        val s = session ?: return@LaunchedEffect
        val ch = currentChapter ?: return@LaunchedEffect
        delay(650L)
        val totalCh = s.chapters.size.coerceAtLeast(1)
        val chFrac = if (ch.blocks.isNotEmpty()) listState.firstVisibleItemIndex.toFloat() / ch.blocks.size.toFloat() else 0f
        val overallPct = ((currentChapterIndex + chFrac) / totalCh.toFloat()).coerceIn(0f, 1f)
        runCatching {
            repository.updateLocalEpubReaderPosition(
                uri = epubUri,
                chapterIndex = currentChapterIndex,
                blockIndex = listState.firstVisibleItemIndex,
                scrollOffsetPx = listState.firstVisibleItemScrollOffset,
                progressPercent = overallPct * 100f
            )
            if (mediaId > 0L) {
                repository.getMediaByIdOnce(mediaId)?.let { m ->
                    repository.updateMedia(m.copy(lastUpdated = System.currentTimeMillis()))
                }
            }
        }
    }

    // Auto-scroll loop
    LaunchedEffect(isAutoScrolling, liveReaderSettings.autoScrollMode, liveReaderSettings.autoScrollSpeed, currentChapter) {
        if (!isAutoScrolling) {
            rollingBlindFraction = 0f
            return@LaunchedEffect
        }
        val mode = AutoScrollMode.fromKey(liveReaderSettings.autoScrollMode)
        if (mode == AutoScrollMode.RSVP) {
            showRsvpOverlay = true
            isAutoScrolling = false
            return@LaunchedEffect
        }
        val speed = liveReaderSettings.autoScrollSpeed.coerceIn(1, 100)
        while (isAutoScrolling) {
            val viewport = listState.layoutInfo.viewportSize.height.coerceAtLeast(400)
            val advance: suspend () -> Float = {
                when (mode) {
                    AutoScrollMode.SCROLL_PIXEL -> { delay(16L); listState.scrollBy(0.4f + (speed / 100f) * 5.2f) }
                    AutoScrollMode.SCROLL_LINE -> { delay((1600L - speed * 14L).coerceIn(180L, 1600L)); listState.scrollBy(56f) }
                    AutoScrollMode.SCROLL_PAGE -> { delay((12000L - speed * 100L).coerceIn(1800L, 12000L)); listState.scrollBy(viewport * 0.88f) }
                    AutoScrollMode.ROLLING_BLIND_PIXEL -> {
                        delay(16L)
                        rollingBlindFraction += (0.0008f + (speed / 100f) * 0.005f)
                        if (rollingBlindFraction >= 1f) { rollingBlindFraction = 0f; listState.scrollBy(viewport * 0.9f) } else 1f
                    }
                    AutoScrollMode.ROLLING_BLIND_LINE -> {
                        delay((1200L - speed * 10L).coerceIn(160L, 1200L))
                        rollingBlindFraction += 0.055f
                        if (rollingBlindFraction >= 1f) { rollingBlindFraction = 0f; listState.scrollBy(viewport * 0.9f) } else 1f
                    }
                    AutoScrollMode.RSVP -> 0f
                }
            }
            val consumed = advance()
            if (abs(consumed) < 0.1f) {
                val s = session
                if (s != null && currentChapterIndex < s.chapters.lastIndex) navigateToChapter(currentChapterIndex + 1, 0)
                else isAutoScrolling = false
            }
        }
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
    val bookRuleKey = remember(session?.displayFileName) {
        ReaderTextReplacer.normalizeBookRuleKey(session?.displayFileName.orEmpty())
    }
    val activeReplaceRules by remember(bookRuleKey) {
        repository.observeReaderReplaceRulesForBook(bookRuleKey, isTtsFilter = false)
    }.collectAsState(initial = emptyList())
    val compiledReplaceRules = remember(activeReplaceRules) { ReaderTextReplacer.compile(activeReplaceRules) }
    val ttsFilterRules by remember(repository) {
        repository.observeReaderReplaceRulesForScope(ReaderTextReplacer.GLOBAL_SCOPE, isTtsFilter = true)
    }.collectAsState(initial = emptyList())
    val compiledTtsFilters = remember(ttsFilterRules) { ReaderTextReplacer.compile(ttsFilterRules) }

    // Unified Read Aloud controller (zero-gap Edge-TTS + Android System TTS)
    val ttsOnChapterFinishedRef = remember { java.util.concurrent.atomic.AtomicReference<() -> Unit>({}) }
    val ttsController = remember(epubUri) {
        ReaderTtsController(context) { ttsOnChapterFinishedRef.get().invoke() }
    }
    DisposableEffect(ttsController) {
        onDispose { ttsController.release() }
    }
    val ttsState by ttsController.uiState.collectAsState()
    LaunchedEffect(liveReaderSettings) {
        ttsController.updateSettings(liveReaderSettings)
    }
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
    LaunchedEffect(ttsState.isActive, ttsState.currentSegment?.blockIndex, ttsState.currentSegment?.index) {
        if (!ttsState.isActive) return@LaunchedEffect
        val blkIdx = ttsState.currentSegment?.blockIndex ?: return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val viewportH = listState.layoutInfo.viewportSize.height
        val targetInfo = visible.firstOrNull { it.index == blkIdx }
        val comfortablyVisible = targetInfo != null &&
            targetInfo.offset >= 0 &&
            (targetInfo.offset + minOf(targetInfo.size, viewportH / 3)) < (viewportH - 220).coerceAtLeast(180)
        if (!comfortablyVisible) {
            runCatching { listState.animateScrollToItem(blkIdx, 0) }
        }
    }
    val isUserDraggingList by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isUserDraggingList) {
        if (ttsState.isActive && liveReaderSettings.ttsSwipePauseResume) {
            if (isUserDraggingList) {
                ttsController.pauseForSwipe()
            } else {
                ttsController.resumeAfterSwipe(listState.firstVisibleItemIndex)
            }
        }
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
        listState.firstVisibleItemIndex,
        listState.firstVisibleItemScrollOffset
    ) {
        derivedStateOf {
            bookmarks.any {
                it.chapterIndex == currentChapterIndex &&
                    it.blockIndex == listState.firstVisibleItemIndex &&
                    abs(it.scrollOffsetPx - listState.firstVisibleItemScrollOffset) <= 60
            }
        }
    }

    val overallProgressFraction by remember(session, currentChapter, currentChapterIndex, listState.firstVisibleItemIndex) {
        derivedStateOf {
            val totalCh = session?.chapters?.size?.coerceAtLeast(1) ?: 1
            val blocksCount = currentChapter?.blocks?.size?.coerceAtLeast(1) ?: 1
            val chFrac = listState.firstVisibleItemIndex.toFloat() / blocksCount.toFloat()
            ((currentChapterIndex + chFrac) / totalCh.toFloat()).coerceIn(0f, 1f)
        }
    }

    // Updated state refs so gesture pointerInput blocks NEVER reset mid-pinch or mid-swipe!
    val latestSettings by rememberUpdatedState(liveReaderSettings)
    val latestSession by rememberUpdatedState(session)
    val latestChapterIndex by rememberUpdatedState(currentChapterIndex)
    val latestSelection by rememberUpdatedState(activeSelection)

    val boundaryPullRef = remember { BoundaryPullRef() }
    var gestureStartedAtBottom by remember { mutableStateOf(false) }
    var gestureStartedAtTop by remember { mutableStateOf(false) }
    val densityLocal = androidx.compose.ui.platform.LocalDensity.current

    // 60fps edge auto-scroll during initial long-press drag selection (after densityLocal & compiledReplaceRules)
    val latestLongPressDragPos by rememberUpdatedState(longPressDragRootPos)
    LaunchedEffect(isLongPressDraggingSelection) {
        if (!isLongPressDraggingSelection) return@LaunchedEffect
        val edgeZonePx = with(densityLocal) { 110.dp.toPx() }
        val minStepPx = with(densityLocal) { 2.5.dp.toPx() }
        val maxStepPx = with(densityLocal) { 14.dp.toPx() }
        while (isLongPressDraggingSelection) {
            val finger = latestLongPressDragPos
            val topY = canvasRootTopY
            val botY = canvasRootTopY + canvasHeightPx
            val ch = currentChapter
            val curSel = activeSelection
            if (finger != null && ch != null && curSel != null && canvasHeightPx > 200f) {
                val distFromTop = finger.y - topY
                val distFromBot = botY - finger.y
                val delta = when {
                    distFromBot < edgeZonePx && listState.canScrollForward -> {
                        val frac = ((edgeZonePx - distFromBot) / edgeZonePx).coerceIn(0f, 1f)
                        minStepPx + (maxStepPx - minStepPx) * frac
                    }
                    distFromTop < edgeZonePx && listState.canScrollBackward -> {
                        val frac = ((edgeZonePx - distFromTop) / edgeZonePx).coerceIn(0f, 1f)
                        -(minStepPx + (maxStepPx - minStepPx) * frac)
                    }
                    else -> 0f
                }
                if (delta != 0f) {
                    listState.scrollBy(delta)
                    val hit = selectionRegistry.resolveCharAtRootPos(finger, curSel.endBlockIndex, topY, botY)
                    if (hit != null) {
                        activeSelection = selectionRegistry.buildSelectionBetween(
                            anchorBlock = curSel.blockIndex,
                            anchorOffset = curSel.startOffset,
                            focusBlock = hit.first,
                            focusOffset = hit.second,
                            base = curSel,
                            allBlocks = ch.blocks,
                            compiledReplaceRules = compiledReplaceRules
                        )
                    }
                }
            }
            delay(16L)
        }
    }

    fun resolveBoundaryThresholdPx(startedAtEdge: Boolean): Float = with(densityLocal) {
        when {
            startedAtEdge -> 72.dp.toPx()
            latestSettings.chapterPullToSwitch -> 130.dp.toPx()
            else -> 92.dp.toPx()
        }
    }

    val chapterSwitchNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || latestSelection != null) {
                    return Offset.Zero
                }
                val s = latestSession ?: return Offset.Zero
                val canNext = latestChapterIndex < s.chapters.lastIndex
                val canPrev = latestChapterIndex > 0
                val atBottom = !listState.canScrollForward
                val atTop = !listState.canScrollBackward

                // Continue or start bottom pull for Next Chapter (no UI pill — zero recompositions!)
                if (canNext && (boundaryPullRef.value < 0f || (atBottom && available.y < 0f))) {
                    val next = (boundaryPullRef.value + available.y).coerceAtMost(0f)
                    val threshold = resolveBoundaryThresholdPx(gestureStartedAtBottom)
                    if (abs(next) >= threshold && !boundaryPullRef.didHaptic) {
                        boundaryPullRef.didHaptic = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (abs(next) < threshold) {
                        boundaryPullRef.didHaptic = false
                    }
                    boundaryPullRef.value = next
                    return Offset(0f, available.y)
                }

                // Continue or start top pull for Previous Chapter
                if (canPrev && (boundaryPullRef.value > 0f || (atTop && available.y > 0f))) {
                    val next = (boundaryPullRef.value + available.y).coerceAtLeast(0f)
                    val threshold = resolveBoundaryThresholdPx(gestureStartedAtTop)
                    if (next >= threshold && !boundaryPullRef.didHaptic) {
                        boundaryPullRef.didHaptic = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (next < threshold) {
                        boundaryPullRef.didHaptic = false
                    }
                    boundaryPullRef.value = next
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (abs(consumed.y) > 1f && boundaryPullRef.value != 0f) {
                    boundaryPullRef.value = 0f
                    boundaryPullRef.didHaptic = false
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val pull = boundaryPullRef.value
                boundaryPullRef.value = 0f
                boundaryPullRef.didHaptic = false
                val s = latestSession ?: return Velocity.Zero
                val now = System.currentTimeMillis()
                if (latestSelection == null && now - lastChapterSwitchMs > 500L) {
                    val nextThresh = resolveBoundaryThresholdPx(gestureStartedAtBottom)
                    val prevThresh = resolveBoundaryThresholdPx(gestureStartedAtTop)
                    if (pull <= -nextThresh && latestChapterIndex < s.chapters.lastIndex) {
                        lastChapterSwitchMs = now
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        navigateToChapter(latestChapterIndex + 1, 0)
                        return available
                    } else if (pull >= prevThresh && latestChapterIndex > 0) {
                        lastChapterSwitchMs = now
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        navigateToChapter(latestChapterIndex - 1, 0, scrollToBottom = true)
                        return available
                    }
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                boundaryPullRef.value = 0f
                boundaryPullRef.didHaptic = false
                return Velocity.Zero
            }
        }
    }

    fun toggleBookmarkAtCurrentPosition() {
        val ch = currentChapter ?: return
        val curBlockIdx = listState.firstVisibleItemIndex
        val curOffset = listState.firstVisibleItemScrollOffset
        val existing = bookmarks.firstOrNull {
            it.chapterIndex == currentChapterIndex &&
                it.blockIndex == curBlockIdx &&
                abs(it.scrollOffsetPx - curOffset) <= 60
        }
        scope.launch {
            if (existing != null) {
                repository.deleteReaderBookmarkById(existing.id)
                Toast.makeText(context, "Bookmark removed", Toast.LENGTH_SHORT).show()
            } else {
                val snippetText = buildString {
                    for (offset in 0..2) {
                        val b = ch.blocks.getOrNull(curBlockIdx + offset) ?: break
                        val txt = when (b) {
                            is EpubBlock.Paragraph -> b.text.trim()
                            is EpubBlock.Heading -> b.text.trim()
                            else -> ""
                        }
                        if (txt.isBlank()) continue
                        if (isNotEmpty()) append('\n')
                        append(txt)
                        if (length >= 260) break
                    }
                }.take(280)
                repository.insertReaderBookmark(
                    ReaderBookmarkEntity(
                        epubUri = epubUri,
                        mediaId = mediaId.takeIf { it > 0L },
                        chapterIndex = currentChapterIndex,
                        blockIndex = curBlockIdx,
                        scrollOffsetPx = curOffset,
                        progressPercent = overallProgressFraction,
                        chapterTitle = ch.title,
                        snippet = snippetText
                    )
                )
                Toast.makeText(context, "Bookmarked", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun handleLinkClick(rawHref: String, label: String, anchorOffset: Offset) {
        val s = session ?: return
        scope.launch {
            when (val target = s.resolveHrefToTarget(currentChapterIndex, rawHref)) {
                is EpubLinkTarget.Footnote -> activeFootnotePopup = FootnotePopupState(
                    label = label.ifBlank { target.id },
                    bodyText = target.text,
                    anchorOffset = anchorOffset,
                    targetChapterIndex = target.targetChapterIndex,
                    targetAnchorId = target.targetAnchorId
                )
                is EpubLinkTarget.InternalChapter -> {
                    recordCurrentPositionInHistory()
                    val destCh = withContext(Dispatchers.IO) { s.loadChapter(target.chapterIndex) }
                    val destBlock = target.anchorId?.let {
                        destCh.anchorToBlockIndex[it] ?: destCh.anchorToBlockIndex[Uri.decode(it)]
                    } ?: 0
                    navigateToChapter(target.chapterIndex, destBlock)
                }
                is EpubLinkTarget.ExternalUrl -> runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
                }
                null -> Unit
            }
        }
    }

    val effectiveCanvasBg = if (liveReaderSettings.useCinematicReaderBackground) Color.Transparent else canvasBgColor

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (liveReaderSettings.useCinematicReaderBackground) Color.Black else canvasBgColor)
    ) {
        if (liveReaderSettings.useCinematicReaderBackground && session?.coverPath != null) {
            ReaderCinematicBackdrop(coverModel = session?.coverPath) { }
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

            session != null && currentChapter != null -> {
                val activeSession = session!!
                val activeChapter = currentChapter!!
                val blocks = activeChapter.blocks
                val textAlign = if (liveReaderSettings.textJustified) TextAlign.Justify else TextAlign.Start
                val baseFontStyle = if (liveReaderSettings.italicBody) FontStyle.Italic else FontStyle.Normal
                val indentPrefix = if (liveReaderSettings.paragraphIndent) "\u2003\u2003" else ""

                // Main Reading Canvas: single-owner vertical pull (via nestedScroll) + pinch-to-zoom + horizontal swipe
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            canvasRootTopY = coords.positionInRoot().y
                            canvasHeightPx = coords.size.height.toFloat()
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                gestureStartedAtBottom = !listState.canScrollForward
                                gestureStartedAtTop = !listState.canScrollBackward
                                boundaryPullRef.value = 0f
                                boundaryPullRef.didHaptic = false
                            }
                        }
                        .nestedScroll(chapterSwitchNestedScroll)
                        .pointerInput(Unit) {
                            val touchSlop = viewConfiguration.touchSlop
                            val velocityTracker = VelocityTracker()
                            val distThresholdPx = with(densityLocal) { 56.dp.toPx() }
                            val flickMinDistPx = with(densityLocal) { 24.dp.toPx() }
                            val flickVelPx = with(densityLocal) { 320.dp.toPx() }
                            val exitSlidePx = with(densityLocal) { 160.dp.toPx() }
                            val enterSlidePx = with(densityLocal) { 64.dp.toPx() }
                            awaitEachGesture {
                                val firstDown = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                val gestureBlockedBySelection = latestSelection != null
                                var zoomAccum = 1f
                                var didPinch = false
                                var maxPointers = 1
                                var lockMode = 0 // 0=undecided, 1=horizontal_chapter, 2=vertical_passthrough
                                var dragX = 0f
                                var crossedSwipeThreshold = false
                                velocityTracker.resetTracking()
                                velocityTracker.addPosition(firstDown.uptimeMillis, firstDown.position)

                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.size > maxPointers) maxPointers = pressed.size

                                    if (pressed.size >= 2) {
                                        val z = event.calculateZoom()
                                        if (z != 1f && !z.isNaN()) {
                                            didPinch = true
                                            lockMode = 2
                                            zoomAccum *= z
                                            var curSize = latestSettings.fontSizeSp.roundToInt()
                                            var changed = false
                                            while (zoomAccum >= 1.06f) {
                                                zoomAccum /= 1.06f
                                                val next = (curSize + 1).coerceIn(12, 42)
                                                if (next != curSize) { curSize = next; changed = true }
                                            }
                                            while (zoomAccum <= 0.94f) {
                                                zoomAccum /= 0.94f
                                                val next = (curSize - 1).coerceIn(12, 42)
                                                if (next != curSize) { curSize = next; changed = true }
                                            }
                                            pinchHudFontSize = curSize
                                            if (changed) {
                                                liveReaderSettings = latestSettings.copy(fontSizeSp = curSize.toFloat())
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    } else if (maxPointers == 1 && !gestureBlockedBySelection && latestSelection == null && latestSettings.chapterSwipeToSwitch) {
                                        val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                                        if (change.changedToUpIgnoreConsumed()) {
                                            if (lockMode == 1) {
                                                change.consume()
                                                val vx = velocityTracker.calculateVelocity().x
                                                val s = latestSession
                                                val now = System.currentTimeMillis()
                                                val canGoNext = s != null && latestChapterIndex < s.chapters.lastIndex
                                                val canGoPrev = s != null && latestChapterIndex > 0
                                                val triggerNext = canGoNext && (dragX <= -distThresholdPx || (dragX <= -flickMinDistPx && vx <= -flickVelPx))
                                                val triggerPrev = canGoPrev && (dragX >= distThresholdPx || (dragX >= flickMinDistPx && vx >= flickVelPx))
                                                if (now - lastChapterSwitchMs > 400L && (triggerNext || triggerPrev)) {
                                                    lastChapterSwitchMs = now
                                                    if (!crossedSwipeThreshold) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    val targetIdx = if (triggerNext) latestChapterIndex + 1 else latestChapterIndex - 1
                                                    val outDir = if (triggerNext) -exitSlidePx else exitSlidePx
                                                    val inStart = if (triggerNext) enterSlidePx else -enterSlidePx
                                                    scope.launch {
                                                        launch {
                                                            swipeOffsetX.animateTo(
                                                                outDir,
                                                                androidx.compose.animation.core.tween(
                                                                    durationMillis = 110,
                                                                    easing = androidx.compose.animation.core.FastOutLinearInEasing
                                                                )
                                                            )
                                                        }
                                                        swipeAlpha.animateTo(
                                                            0f,
                                                            androidx.compose.animation.core.tween(
                                                                durationMillis = 110,
                                                                easing = androidx.compose.animation.core.FastOutLinearInEasing
                                                            )
                                                        )
                                                        // Horizontal left/right swipe always lands at the START (top) of the chapter
                                                        navigateToChapter(targetIdx, 0, scrollToBottom = false)
                                                        swipeOffsetX.snapTo(inStart)
                                                        launch {
                                                            swipeOffsetX.animateTo(
                                                                0f,
                                                                androidx.compose.animation.core.tween(
                                                                    durationMillis = 165,
                                                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                                                )
                                                            )
                                                        }
                                                        swipeAlpha.animateTo(
                                                            1f,
                                                            androidx.compose.animation.core.tween(
                                                                durationMillis = 165,
                                                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                                                            )
                                                        )
                                                    }
                                                } else {
                                                    scope.launch {
                                                        swipeOffsetX.animateTo(
                                                            0f,
                                                            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                                                        )
                                                    }
                                                }
                                            }
                                            break
                                        }
                                        val dx = change.position.x - firstDown.position.x
                                        val dy = change.position.y - firstDown.position.y
                                        if (lockMode == 0) {
                                            if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                                                lockMode = 1
                                            } else if (abs(dy) > touchSlop * 1.2f) {
                                                lockMode = 2
                                            }
                                        }
                                        if (lockMode == 1) {
                                            change.consume()
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                                            val s = latestSession
                                            val hasTarget = (dx < 0f && s != null && latestChapterIndex < s.chapters.lastIndex) ||
                                                (dx > 0f && latestChapterIndex > 0)
                                            dragX = if (hasTarget) dx * 0.48f else dx * 0.14f
                                            val nowCrossed = hasTarget && abs(dragX) >= distThresholdPx
                                            if (nowCrossed && !crossedSwipeThreshold) {
                                                crossedSwipeThreshold = true
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            } else if (!nowCrossed && crossedSwipeThreshold) {
                                                crossedSwipeThreshold = false
                                            }
                                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                                swipeOffsetX.snapTo(dragX)
                                            }
                                        }
                                    }
                                    if (event.changes.none { it.pressed }) break
                                }

                                if (didPinch) {
                                    val toCommit = latestSettings
                                    scope.launch {
                                        prefManager.setReaderThemeSettings(toCommit)
                                        delay(650L)
                                        pinchHudFontSize = null
                                    }
                                }
                            }
                        }
                ) {
                    val activeSearchSession = activeJumpSession?.takeIf { it.mode == ReaderJumpMode.SEARCH }
                    val activeSearchQuery = activeSearchSession?.query
                    val activeSearchCaseSens = activeSearchSession?.caseSensitive ?: false
                    val activeSearchWholeWord = activeSearchSession?.wholeWord ?: false
                    val activeSearchBlockIdx = activeSearchSession?.activeBlockIndex ?: -1
                    val activeSearchPrimary = activeSearchSession?.let { s ->
                        if (s.activeMatchStart >= 0 && s.activeMatchEnd > s.activeMatchStart) {
                            s.activeMatchStart until s.activeMatchEnd
                        } else null
                    }
                    CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = swipeOffsetX.value
                                    alpha = swipeAlpha.value
                                }
                                .statusBarsPadding()
                                .padding(
                                    bottom = when {
                                        ttsState.isActive && !showOverlay -> 216.dp
                                        activeJumpSession != null -> 86.dp
                                        else -> 34.dp
                                    }
                                ),
                            contentPadding = PaddingValues(
                                start = liveReaderSettings.horizontalMarginDp.dp,
                                end = liveReaderSettings.horizontalMarginDp.dp,
                                top = 18.dp,
                                bottom = 36.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            itemsIndexed(blocks, key = { idx, _ -> "${activeChapter.chapterIndex}_$idx" }) { idx, block ->
                                val isImg = block is EpubBlock.Illustration
                                val prevIsImg = idx > 0 && blocks[idx - 1] is EpubBlock.Illustration
                                val nextIsImg = idx < blocks.lastIndex && blocks[idx + 1] is EpubBlock.Illustration
                                val gapAfter = if (isImg && nextIsImg) 0.dp else liveReaderSettings.paragraphSpacingDp.dp
                                val projectedHighlights = remember(currentChapterHighlights, idx, blocks) {
                                    currentChapterHighlights.flatMap { hl ->
                                        ReaderAnnotationLocator.projectHighlightForBlock(blocks, idx, hl)
                                            .map { range -> hl to range }
                                    }
                                }
                                Box(modifier = Modifier.fillMaxWidth().padding(bottom = gapAfter)) {
                                    ReaderChapterBlockItem(
                                        block = block,
                                        blockIndex = idx,
                                        settings = liveReaderSettings,
                                        canvasTextColor = canvasTextColor,
                                        bodyFontFamily = bodyFontFamily,
                                        baseFontStyle = baseFontStyle,
                                        textAlign = textAlign,
                                        indentPrefix = indentPrefix,
                                        compiledReplaceRules = compiledReplaceRules,
                                        blockHighlights = currentChapterHighlights.filter { it.blockIndex == idx },
                                        projectedBlockHighlights = projectedHighlights,
                                        bookWideHighlights = bookWideHighlights,
                                        activeSelection = activeSelection,
                                        selectionRegistry = selectionRegistry,
                                        activeSearchHighlightQuery = activeSearchQuery,
                                        activeSearchCaseSensitive = activeSearchCaseSens,
                                        activeSearchWholeWord = activeSearchWholeWord,
                                        activeSearchPrimaryRange = if (activeSearchBlockIdx == idx) activeSearchPrimary else null,
                                        activeTtsSentenceRange = ttsState.currentSegment
                                            ?.takeIf { ttsState.isActive && it.blockIndex == idx }
                                            ?.let { it.startOffsetInBlock until it.endOffsetInBlock },
                                        activeTtsWordRange = ttsState.currentSegment
                                            ?.takeIf {
                                                ttsState.isActive &&
                                                    it.blockIndex == idx &&
                                                    ttsState.activeWordStartInBlock >= 0 &&
                                                    ttsState.activeWordEndInBlock > ttsState.activeWordStartInBlock
                                            }
                                            ?.let { ttsState.activeWordStartInBlock until ttsState.activeWordEndInBlock },
                                        ttsHighlightColor = Color(liveReaderSettings.ttsHighlightColorArgb),
                                        allBlocks = blocks,
                                        isJumpFlashTarget = activeSearchSession == null &&
                                            flashJumpBlock?.let { it.first == activeChapter.chapterIndex && it.second == idx } == true,
                                        onLongPressDragStateChange = { dragging, rootPos ->
                                            isLongPressDraggingSelection = dragging
                                            longPressDragRootPos = rootPos
                                        },
                                        compactPrevImage = isImg && prevIsImg,
                                        compactNextImage = isImg && nextIsImg,
                                        onToggleOverlayOrStopScroll = {
                                            if (isAutoScrolling) isAutoScrolling = false else showOverlay = !showOverlay
                                        },
                                        onLinkClick = { href, label, anchor -> handleLinkClick(href, label, anchor) },
                                        onTapHighlight = { hl, paraText, anchor ->
                                            if (!hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()) {
                                                activeNotePopup = hl to anchor
                                            } else {
                                                activeSelection = ActiveInPlaceSelection(
                                                    blockIndex = idx,
                                                    paragraphText = paraText,
                                                    startOffset = hl.startOffset.coerceIn(0, paraText.length),
                                                    endOffset = hl.endOffset.coerceIn(0, paraText.length),
                                                    style = hl.style,
                                                    colorArgb = hl.colorArgb,
                                                    existingHighlight = hl,
                                                    anchorOffset = anchor
                                                )
                                            }
                                        },
                                        onStartSelection = { sel ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            showOverlay = false
                                            activeSelection = sel.copy(
                                                colorArgb = sel.existingHighlight?.colorArgb ?: liveReaderSettings.customHighlightColorArgb
                                            )
                                        },
                                        onUpdateSelection = { sel -> activeSelection = sel },
                                        onClearSelection = { activeSelection = null },
                                        onOpenIllustration = { path -> viewerIllustrationPath = path }
                                    )
                                }
                            }
                        }
                    }

                    // Hoisted Blue Pentagon Selection Handles Overlay (survives scrolling across paragraphs + 60fps edge auto-scroll!)
                    ReaderSelectionHandlesOverlay(
                        activeSelection = activeSelection,
                        selectionRegistry = selectionRegistry,
                        listState = listState,
                        allBlocks = blocks,
                        compiledReplaceRules = compiledReplaceRules,
                        onUpdateSelection = { sel -> activeSelection = sel },
                        onDraggingChange = { dragging -> isDraggingSelectionHandle = dragging },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isAutoScrolling && rollingBlindFraction > 0f) {
                        ReaderRollingBlindOverlay(progressFraction = rollingBlindFraction)
                    }

                    // Pinch-to-zoom live font-size HUD at the bottom
                    AnimatedVisibility(
                        visible = pinchHudFontSize != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 48.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xDD1A1A1A))
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Font Size ${pinchHudFontSize ?: liveReaderSettings.fontSizeSp.roundToInt()}",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Top-right corner quick-bookmark tap zone
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .size(56.dp)
                            .clickable { toggleBookmarkAtCurrentPosition() },
                        contentAlignment = Alignment.TopEnd
                    ) {
                        if (isCurrentPositionBookmarked) {
                            Icon(
                                imageVector = Icons.Filled.Bookmark,
                                contentDescription = "Bookmarked",
                                tint = Color.White,
                                modifier = Modifier.padding(top = 6.dp, end = 10.dp).size(22.dp)
                            )
                        }
                    }

                    // Persistent Bottom Jump Navigator Bar (Search / Bookmarks / Highlights / Notes)
                    val jumpSes = activeJumpSession
                    if (jumpSes != null) {
                        fun prefetchAroundJumpIndex(ses: ReaderJumpSession, centerIdx: Int) {
                            val s = activeSession
                            val adjTargets = listOfNotNull(
                                ses.targets.getOrNull(centerIdx + 1),
                                ses.targets.getOrNull(centerIdx - 1)
                            )
                            if (adjTargets.isNotEmpty()) {
                                scope.launch(Dispatchers.IO) {
                                    adjTargets.forEach { adj ->
                                        val targetCh = if (adj.chapterIndex == 0 && adj.blockIndex == 0 && adj.matchText.length >= 6) {
                                            val probe = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(adj.matchText)
                                                .firstOrNull()?.take(36).orEmpty()
                                            val ftsHit = if (probe.length >= 4) s.queryFtsCandidateChapters(probe)?.firstOrNull() else null
                                            ftsHit ?: adj.chapterIndex
                                        } else adj.chapterIndex
                                        if (targetCh in s.chapters.indices) runCatching { s.loadChapter(targetCh) }
                                    }
                                }
                            }
                        }
                        fun lookupSearchOccurrenceCached(
                            chIdx: Int,
                            blocksList: List<EpubBlock>,
                            query: String,
                            occIdx: Int,
                            snippetFallback: String,
                            caseSens: Boolean,
                            whole: Boolean
                        ): com.omnitrack.app.data.reader.LocatedAnnotation? {
                            val cacheKey = "$chIdx|$query|$caseSens|$whole"
                            val cachedHits = chapterSearchHitsCache[cacheKey]
                            if (cachedHits != null) {
                                return cachedHits.getOrNull(occIdx.coerceAtLeast(0)) ?: cachedHits.lastOrNull()
                            }
                            val allHits = ArrayList<com.omnitrack.app.data.reader.LocatedAnnotation>()
                            blocksList.forEachIndexed { blkIdx, blk ->
                                val rawText = when (blk) {
                                    is EpubBlock.Paragraph -> blk.text
                                    is EpubBlock.Heading -> blk.text
                                    is EpubBlock.StyledBox -> blk.combinedPlainText()
                                    else -> null
                                } ?: return@forEachIndexed
                                ReaderAnnotationLocator.findSearchMatchesInText(rawText, query, caseSens, whole).forEach { r ->
                                    allHits.add(
                                        com.omnitrack.app.data.reader.LocatedAnnotation(
                                            blkIdx,
                                            r.first,
                                            (r.last + 1).coerceAtMost(rawText.length)
                                        )
                                    )
                                }
                            }
                            if (allHits.isNotEmpty()) {
                                chapterSearchHitsCache[cacheKey] = allHits
                                return allHits.getOrNull(occIdx.coerceAtLeast(0)) ?: allHits.lastOrNull()
                            }
                            return ReaderAnnotationLocator.locateSearchOccurrenceInBlocks(
                                blocks = blocksList,
                                query = query,
                                targetOccurrenceInChapter = occIdx.coerceAtLeast(0),
                                snippetFallback = snippetFallback,
                                caseSensitive = caseSens,
                                wholeWord = whole
                            )
                        }
                        fun stepJumpTo(nextIdx: Int) {
                            val curSes = activeJumpSession ?: return
                            val target = curSes.targets.getOrNull(nextIdx) ?: return
                            if (curSes.mode == ReaderJumpMode.SEARCH && curSes.query.isNotBlank()) {
                                val s = activeSession
                                activeJumpJob?.cancel()
                                // 0ms fast-path when stepping inside the currently open chapter (O(1) cached hit!)
                                val activeCh = currentChapter
                                if (target.chapterIndex == currentChapterIndex && activeCh != null && activeCh.blocks.isNotEmpty()) {
                                    val loc = lookupSearchOccurrenceCached(
                                        chIdx = target.chapterIndex,
                                        blocksList = activeCh.blocks,
                                        query = curSes.query,
                                        occIdx = target.occurrenceInChapter.coerceAtLeast(0),
                                        snippetFallback = target.matchText,
                                        caseSens = curSes.caseSensitive,
                                        whole = curSes.wholeWord
                                    )
                                    val destBlk = (loc?.blockIndex ?: 0).coerceIn(0, activeCh.blocks.lastIndex)
                                    activeJumpSession = curSes.copy(
                                        currentIndex = nextIdx,
                                        activeBlockIndex = destBlk,
                                        activeMatchStart = loc?.startOffset ?: -1,
                                        activeMatchEnd = loc?.endOffset ?: -1
                                    )
                                    activeJumpJob = scope.launch { listState.scrollToItem(destBlk, 0) }
                                    prefetchAroundJumpIndex(curSes, nextIdx)
                                    return
                                }
                                activeJumpSession = curSes.copy(currentIndex = nextIdx)
                                activeJumpJob = scope.launch {
                                    val (loaded, loc) = withContext(Dispatchers.Default) {
                                        val ch = s.loadChapter(target.chapterIndex)
                                        val found = lookupSearchOccurrenceCached(
                                            chIdx = target.chapterIndex,
                                            blocksList = ch.blocks,
                                            query = curSes.query,
                                            occIdx = target.occurrenceInChapter.coerceAtLeast(0),
                                            snippetFallback = target.matchText,
                                            caseSens = curSes.caseSensitive,
                                            whole = curSes.wholeWord
                                        )
                                        ch to found
                                    }
                                    val destBlk = (loc?.blockIndex ?: 0).coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
                                    currentChapterIndex = target.chapterIndex
                                    currentChapter = loaded
                                    pendingScrollToBottom = false
                                    pendingBlockScrollIndex = destBlk
                                    pendingBlockScrollOffset = 0
                                    scrollTriggerNonce++
                                    val latest = activeJumpSession ?: curSes
                                    if (latest.mode == ReaderJumpMode.SEARCH && latest.currentIndex == nextIdx) {
                                        activeJumpSession = latest.copy(
                                            activeBlockIndex = destBlk,
                                            activeMatchStart = loc?.startOffset ?: -1,
                                            activeMatchEnd = loc?.endOffset ?: -1
                                        )
                                    }
                                    prefetchAroundJumpIndex(latest, nextIdx)
                                }
                                return
                            }

                            // Bookmarks / Highlights / Notes: 0ms fast-path whenever target matches the current chapter
                            activeJumpSession = curSes.copy(currentIndex = nextIdx)
                            val activeCh = currentChapter
                            if (target.chapterIndex == currentChapterIndex && activeCh != null && activeCh.blocks.isNotEmpty()) {
                                val safeBlk = target.blockIndex.coerceIn(0, activeCh.blocks.lastIndex)
                                val blockText = when (val b = activeCh.blocks[safeBlk]) {
                                    is EpubBlock.Paragraph -> b.text
                                    is EpubBlock.Heading -> b.text
                                    is EpubBlock.StyledBox -> b.combinedPlainText()
                                    else -> ""
                                }
                                val normProbe = ReaderAnnotationLocator.normalizeForProbeMatch(target.matchText).take(16)
                                val normBlk = ReaderAnnotationLocator.normalizeForProbeMatch(blockText)
                                if (normProbe.length < 3 || normBlk.contains(normProbe, ignoreCase = true)) {
                                    activeJumpJob?.cancel()
                                    flashJumpBlock = null
                                    activeJumpJob = scope.launch {
                                        listState.scrollToItem(safeBlk, target.scrollOffsetPx.coerceAtLeast(0))
                                        flashJumpBlock = target.chapterIndex to safeBlk
                                    }
                                    prefetchAroundJumpIndex(curSes, nextIdx)
                                    return
                                }
                            }
                            jumpToAnnotationAndRepair(
                                chapterIdx = target.chapterIndex,
                                blockIdx = target.blockIndex,
                                matchText = target.matchText,
                                scrollOffsetPx = target.scrollOffsetPx
                            ) { rCh, rBlk, sOff, eOff, rTitle ->
                                val cur = activeJumpSession ?: return@jumpToAnnotationAndRepair
                                if (cur.mode == curSes.mode && nextIdx in cur.targets.indices) {
                                    val updatedTargets = cur.targets.toMutableList()
                                    updatedTargets[nextIdx] = updatedTargets[nextIdx].copy(
                                        chapterIndex = rCh,
                                        blockIndex = rBlk,
                                        startOffset = sOff,
                                        endOffset = eOff
                                    )
                                    activeJumpSession = cur.copy(targets = updatedTargets)
                                }
                                if (target.highlightId > 0L) {
                                    highlights.firstOrNull { it.id == target.highlightId }?.let { orig ->
                                        repository.upsertReaderHighlight(
                                            orig.copy(
                                                chapterIndex = rCh,
                                                blockIndex = rBlk,
                                                startOffset = sOff,
                                                endOffset = eOff,
                                                chapterTitle = rTitle
                                            )
                                        )
                                    }
                                } else if (target.bookmarkId > 0L) {
                                    bookmarks.firstOrNull { it.id == target.bookmarkId }?.let { orig ->
                                        repository.insertReaderBookmark(
                                            orig.copy(
                                                chapterIndex = rCh,
                                                blockIndex = rBlk,
                                                chapterTitle = rTitle
                                            )
                                        )
                                    }
                                }
                            }
                            prefetchAroundJumpIndex(curSes, nextIdx)
                        }
                        ReaderJumpNavigatorBar(
                            session = jumpSes,
                            onPrevious = {
                                val live = activeJumpSession ?: return@ReaderJumpNavigatorBar
                                if (live.targets.isNotEmpty()) {
                                    val nextIdx = if (live.currentIndex > 0) live.currentIndex - 1 else live.targets.lastIndex
                                    stepJumpTo(nextIdx)
                                }
                            },
                            onNext = {
                                val live = activeJumpSession ?: return@ReaderJumpNavigatorBar
                                if (live.targets.isNotEmpty()) {
                                    val nextIdx = (live.currentIndex + 1) % live.targets.size
                                    stepJumpTo(nextIdx)
                                }
                            },
                            onReturnToList = {
                                when (jumpSes.mode) {
                                    ReaderJumpMode.SEARCH -> {
                                        searchInitialQuery = jumpSes.query
                                        showSearch = true
                                    }
                                    ReaderJumpMode.BOOKMARKS -> navOverlayInitialTab = 1
                                    ReaderJumpMode.HIGHLIGHTS -> navOverlayInitialTab = 2
                                    ReaderJumpMode.NOTES -> navOverlayInitialTab = 3
                                }
                            },
                            onReturnToOrigin = {
                                navigateToChapter(jumpSes.originChapterIndex, jumpSes.originBlockIndex, jumpSes.originScrollOffsetPx)
                            },
                            onDismiss = { activeJumpSession = null },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 36.dp)
                        )
                    }

                    // Compact 2-tier OLED bottom status footer
                    val totalWords = bookIndex?.totalWords ?: max(1, activeChapter.wordCount * activeSession.chapters.size)
                    val totalPages = max(1, (totalWords / 250.0).roundToInt())
                    val currentPage = (totalPages * overallProgressFraction).roundToInt().coerceIn(1, totalPages)
                    val chPages = max(1, (activeChapter.wordCount / 250.0).roundToInt())
                    val chFrac = if (blocks.isNotEmpty()) listState.firstVisibleItemIndex.toFloat() / blocks.size.toFloat() else 0f
                    val curChPage = (chPages * chFrac).roundToInt().coerceIn(1, chPages)
                    val chMinsLeft = max(1, ((activeChapter.wordCount * (1f - chFrac)) / 260.0).roundToInt())
                    val bookMinsLeft = max(1, ((totalWords * (1f - overallProgressFraction)) / 260.0).roundToInt())

                    if (!ttsState.isActive) {
                        ReaderBottomStatusFooter(
                            chapterTitle = activeChapter.title,
                            chMinsLeft = chMinsLeft,
                            bookMinsLeft = bookMinsLeft,
                            curChPage = curChPage,
                            chPages = chPages,
                            currentPage = currentPage,
                            totalPages = totalPages,
                            backgroundColor = effectiveCanvasBg,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    // Docked Read Aloud Overlay Bar (live Volume / Pitch(Tone) / Speed + 8-icon transport row)
                    if (ttsState.isActive && !showOverlay) {
                        ReaderTtsOverlayDock(
                            ttsState = ttsState,
                            settings = liveReaderSettings,
                            onVolumeChange = { v ->
                                val next = liveReaderSettings.copy(ttsVolume = v)
                                liveReaderSettings = next
                                ttsController.updateSettings(next)
                                ttsSettingsSaveJob?.cancel()
                                ttsSettingsSaveJob = scope.launch { delay(220L); prefManager.setReaderThemeSettings(next) }
                            },
                            onPitchChange = { p ->
                                val next = liveReaderSettings.copy(ttsPitch = p)
                                liveReaderSettings = next
                                ttsController.updateSettings(next)
                                ttsSettingsSaveJob?.cancel()
                                ttsSettingsSaveJob = scope.launch { delay(220L); prefManager.setReaderThemeSettings(next) }
                            },
                            onSpeedChange = { sp ->
                                val next = liveReaderSettings.copy(ttsSpeed = sp)
                                liveReaderSettings = next
                                ttsController.updateSettings(next)
                                ttsSettingsSaveJob?.cancel()
                                ttsSettingsSaveJob = scope.launch { delay(220L); prefManager.setReaderThemeSettings(next) }
                            },
                            onStop = { ttsController.stop() },
                            onPrevPage = { ttsController.prevPage(listState.firstVisibleItemIndex) },
                            onPrevSentence = { ttsController.prevSentence() },
                            onPlayOrPause = { ttsController.playOrPause() },
                            onNextSentence = { ttsController.nextSentence() },
                            onNextPage = {
                                val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                                    ?: listState.firstVisibleItemIndex
                                ttsController.nextPage(lastVis)
                            },
                            onOpenSystemTtsSettings = { openAndroidTtsSettings(context) },
                            onOpenVoicePicker = { showTtsVoicePicker = true },
                            onOpenOptions = { showTtsOptions = true },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }

                // Top Header Bar
                ReaderTopBarOverlay(
                    visible = showOverlay,
                    bookTitle = activeSession.title,
                    keepScreenAwake = liveReaderSettings.keepScreenAwake,
                    showOverflowMenu = showTopOverflowMenu,
                    onToggleOverflowMenu = { showTopOverflowMenu = it },
                    onBack = onBack,
                    onOpenBookInfo = { showOverlay = false; showBookInfo = true },
                    onToggleKeepScreenAwake = {
                        val updated = liveReaderSettings.copy(keepScreenAwake = !liveReaderSettings.keepScreenAwake)
                        liveReaderSettings = updated
                        scope.launch { prefManager.setReaderThemeSettings(updated) }
                    },
                    onOpenReaderSettings = {
                        showOverlay = false
                        onOpenReaderSettings()
                    },
                    modifier = Modifier.align(Alignment.TopCenter)
                )

                // Edge-to-Edge Bottom Controls
                ReaderBottomControlsOverlay(
                    visible = showOverlay,
                    overallProgressFraction = overallProgressFraction,
                    chapters = activeSession.chapters,
                    currentChapterIndex = currentChapterIndex,
                    isCurrentPositionBookmarked = isCurrentPositionBookmarked,
                    onPrevChapter = { if (currentChapterIndex > 0) navigateToChapter(currentChapterIndex - 1, 0) },
                    onNextChapter = { if (currentChapterIndex < activeSession.chapters.lastIndex) navigateToChapter(currentChapterIndex + 1, 0) },
                    onCommitScrubFraction = { frac ->
                        recordCurrentPositionInHistory()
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
                                currentChapterIndex = targetCh
                                currentChapter = loaded
                                pendingScrollToBottom = false
                                pendingBlockScrollIndex = targetBlk
                                pendingBlockScrollOffset = 0
                                scrollTriggerNonce++
                                launch(Dispatchers.IO) { activeSession.prefetchAdjacent(targetCh) }
                            }
                        } else if (blocks.isNotEmpty()) {
                            val targetBlk = (innerFrac * blocks.size).toInt().coerceIn(0, blocks.lastIndex)
                            scope.launch { listState.scrollToItem(targetBlk) }
                        }
                    },
                    onOpenMore = { showOverlay = false; onOpenReaderSettings() },
                    onOpenNameReplacement = { showOverlay = false; showNameReplacement = true },
                    onOpenArt = { showOverlay = false; navOverlayInitialTab = 4 },
                    onOpenFont = { showOverlay = false; showTypographySheet = true },
                    onOpenSearch = { showOverlay = false; searchInitialQuery = ""; showSearch = true },
                    onSpeak = {
                        showOverlay = false
                        isAutoScrolling = false
                        if (liveReaderSettings.ttsConfirmBeforeSpeak) {
                            showTtsConfirmDialog = true
                        } else {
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
                        liveReaderSettings = updated
                        scope.launch { prefManager.setReaderThemeSettings(updated) }
                    },
                    onOpenAutoScroll = { showOverlay = false; showAutoScrollSheet = true },
                    onOpenBookmarks = { showOverlay = false; navOverlayInitialTab = 1 },
                    onOpenContents = { showOverlay = false; navOverlayInitialTab = 0 },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )

                // Extracted Overlays Host (keeps OmniReaderScreen well below ART's 16,384 DEX instruction limit!)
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
                    onUpdateLiveSettings = { liveReaderSettings = it },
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
                    hideSelectionToolbar = isDraggingSelectionHandle || isLongPressDraggingSelection,
                    onActiveSelectionChange = { activeSelection = it },
                    editingNoteHighlight = editingNoteHighlight,
                    onEditingNoteHighlightChange = { editingNoteHighlight = it },
                    activeNotePopup = activeNotePopup,
                    onActiveNotePopupChange = { activeNotePopup = it },
                    activeFootnotePopup = activeFootnotePopup,
                    onActiveFootnotePopupChange = { activeFootnotePopup = it },
                    showPositionHistoryPopup = showPositionHistoryPopup,
                    onShowPositionHistoryPopupChange = { showPositionHistoryPopup = it },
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
                    onToggleAutoScrolling = { isAutoScrolling = !isAutoScrolling },
                    showRsvpOverlay = showRsvpOverlay,
                    onShowRsvpOverlayChange = { showRsvpOverlay = it },
                    viewerIllustrationPath = viewerIllustrationPath,
                    onViewerIllustrationPathChange = { viewerIllustrationPath = it },
                    viewerNoteImagePath = viewerNoteImagePath,
                    onViewerNoteImagePathChange = { viewerNoteImagePath = it },
                    onOpenDetails = onOpenDetails,
                    onPickCustomFontFolder = { customFontFolderLauncher.launch(null) },
                    onRecordCurrentPositionInHistory = { recordCurrentPositionInHistory() },
                    onNavigateToChapter = { targetIdx, blkIdx, offPx, toBottom ->
                        navigateToChapter(targetIdx, blkIdx, offPx, toBottom)
                    },
                    onNavigateToTocNode = { node -> navigateToTocNode(node) },
                    onJumpToAnnotationAndRepair = { chIdx, blkIdx, matchText, onRepair ->
                        jumpToAnnotationAndRepair(chIdx, blkIdx, matchText, 0, onRepair)
                    },
                    onJumpToSearchMatchWithContext = { match, allMatches, cleanQ, caseSens, whole ->
                        val origCh = currentChapterIndex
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
                        activeJumpSession = ReaderJumpSession(
                            mode = ReaderJumpMode.SEARCH,
                            query = cleanQ,
                            targets = targets,
                            currentIndex = idx,
                            originChapterIndex = origCh,
                            originBlockIndex = origBlk,
                            originScrollOffsetPx = origOff,
                            caseSensitive = caseSens,
                            wholeWord = whole
                        )
                        recordCurrentPositionInHistory()
                        activeJumpJob?.cancel()
                        activeJumpJob = scope.launch {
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
                            currentChapterIndex = match.chapterIndex
                            currentChapter = loaded
                            pendingScrollToBottom = false
                            pendingBlockScrollIndex = destBlk
                            pendingBlockScrollOffset = 0
                            scrollTriggerNonce++
                            val latest = activeJumpSession
                            if (latest != null && latest.mode == ReaderJumpMode.SEARCH && latest.currentIndex == idx) {
                                activeJumpSession = latest.copy(
                                    activeBlockIndex = destBlk,
                                    activeMatchStart = loc?.startOffset ?: -1,
                                    activeMatchEnd = loc?.endOffset ?: -1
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
                    },
                    onJumpToBookmarkWithContext = { bm, allBm ->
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
                        activeJumpSession = ReaderJumpSession(
                            mode = ReaderJumpMode.BOOKMARKS,
                            query = "",
                            targets = targets,
                            currentIndex = idx,
                            originChapterIndex = origCh,
                            originBlockIndex = origBlk,
                            originScrollOffsetPx = origOff
                        )
                        jumpToAnnotationAndRepair(bm.chapterIndex, bm.blockIndex, bm.snippet, bm.scrollOffsetPx) { chIdx, blkIdx, _, _, title ->
                            val cur = activeJumpSession
                            if (cur != null && cur.mode == ReaderJumpMode.BOOKMARKS && idx in cur.targets.indices) {
                                val updated = cur.targets.toMutableList()
                                updated[idx] = updated[idx].copy(chapterIndex = chIdx, blockIndex = blkIdx)
                                activeJumpSession = cur.copy(targets = updated)
                            }
                            repository.insertReaderBookmark(bm.copy(chapterIndex = chIdx, blockIndex = blkIdx, chapterTitle = title))
                        }
                    },
                    onJumpToHighlightWithContext = { hl, allItems, isNotes ->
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
                        activeJumpSession = ReaderJumpSession(
                            mode = mode,
                            query = "",
                            targets = targets,
                            currentIndex = idx,
                            originChapterIndex = origCh,
                            originBlockIndex = origBlk,
                            originScrollOffsetPx = origOff
                        )
                        jumpToAnnotationAndRepair(hl.chapterIndex, hl.blockIndex, hl.selectedText, 0) { chIdx, blkIdx, sOff, eOff, title ->
                            val cur = activeJumpSession
                            if (cur != null && cur.mode == mode && idx in cur.targets.indices) {
                                val updated = cur.targets.toMutableList()
                                updated[idx] = updated[idx].copy(chapterIndex = chIdx, blockIndex = blkIdx, startOffset = sOff, endOffset = eOff)
                                activeJumpSession = cur.copy(targets = updated)
                            }
                            repository.upsertReaderHighlight(
                                hl.copy(chapterIndex = chIdx, blockIndex = blkIdx, startOffset = sOff, endOffset = eOff, chapterTitle = title)
                            )
                        }
                    },
                    onBack = onBack,
                    ttsFilterCount = ttsFilterRules.size,
                    showTtsVoicePicker = showTtsVoicePicker,
                    onShowTtsVoicePickerChange = { showTtsVoicePicker = it },
                    showTtsOptions = showTtsOptions,
                    onShowTtsOptionsChange = { showTtsOptions = it },
                    showTtsCharFilters = showTtsCharFilters,
                    onShowTtsCharFiltersChange = { showTtsCharFilters = it },
                    showTtsConfirmDialog = showTtsConfirmDialog,
                    onShowTtsConfirmDialogChange = { showTtsConfirmDialog = it },
                    onConfirmStartTts = {
                        ttsController.startFromBlock(
                            blocks = blocks,
                            startBlockIndex = listState.firstVisibleItemIndex,
                            initialSettings = liveReaderSettings,
                            replaceRules = compiledReplaceRules,
                            ttsFilters = compiledTtsFilters
                        )
                    },
                    onPreviewTtsVoice = { voiceShortName -> ttsController.previewEdgeVoice(voiceShortName) },
                    onOpenSystemTtsSettings = { openAndroidTtsSettings(context) }
                )
            }
        }
    }
}
