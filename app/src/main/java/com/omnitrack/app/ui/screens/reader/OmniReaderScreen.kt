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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReaderTextReplacer
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private data class FootnotePopupState(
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
    var viewerIllustrationPath by remember { mutableStateOf<String?>(null) }
    var pinchHudFontSize by remember { mutableStateOf<Int?>(null) }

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
    val hasAnyOverlayOpen = viewerIllustrationPath != null ||
        showRsvpOverlay ||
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
        showOverlay

    BackHandler(enabled = hasAnyOverlayOpen || showPositionHistoryPopup || positionHistory.isNotEmpty()) {
        when {
            viewerIllustrationPath != null -> viewerIllustrationPath = null
            showRsvpOverlay -> showRsvpOverlay = false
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

    // Auto-dismiss transient popups on scroll (keep active text selection alive during micro-scrolls!)
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            if (activeNotePopup != null) activeNotePopup = null
            if (activeFootnotePopup != null) activeFootnotePopup = null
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

    fun jumpToAnnotationAndRepair(
        chapterIdx: Int,
        blockIdx: Int,
        matchText: String,
        onRepair: suspend (resolvedCh: Int, resolvedBlk: Int, startOff: Int, endOff: Int, title: String) -> Unit
    ) {
        val s = session ?: return
        if (s.chapters.isEmpty()) return
        activeSelection = null
        val base = chapterIdx.coerceIn(0, s.chapters.lastIndex)
        val probe = matchText.trim()
        // 0ms fast-path when jumping inside the currently loaded chapter!
        val activeCh = currentChapter
        if (base == currentChapterIndex && activeCh != null && activeCh.blocks.isNotEmpty()) {
            val safeHint = blockIdx.coerceIn(0, activeCh.blocks.lastIndex)
            val hintText = when (val b = activeCh.blocks[safeHint]) {
                is EpubBlock.Paragraph -> b.text
                is EpubBlock.Heading -> b.text
                is EpubBlock.StyledBox -> b.lines.joinToString(" ") { it.text }
                else -> ""
            }
            if (probe.length < 3 || hintText.contains(probe.take(16), ignoreCase = true)) {
                scope.launch { listState.scrollToItem(safeHint, 0) }
                return
            }
            val directLoc = ReaderAnnotationLocator.locateInBlocks(activeCh.blocks, probe)
            if (directLoc != null) {
                scope.launch {
                    listState.scrollToItem(directLoc.blockIndex.coerceIn(0, activeCh.blocks.lastIndex), 0)
                    launch(Dispatchers.IO) {
                        runCatching { onRepair(base, directLoc.blockIndex, directLoc.startOffset, directLoc.endOffset, activeCh.title) }
                    }
                }
                return
            }
        }
        scope.launch {
            if (probe.length >= 3) {
                val resolved = withContext(Dispatchers.Default) {
                    // Check the expected chapter FIRST for instant jumps!
                    val baseLoaded = s.loadChapter(base)
                    val baseLoc = ReaderAnnotationLocator.locateInBlocks(baseLoaded.blocks, probe)
                    if (baseLoc != null) {
                        return@withContext Triple(base, baseLoaded, baseLoc)
                    }
                    // <2ms in-memory bookIndex-first lookup BEFORE touching neighbor chapters on disk!
                    val cleanedProbes = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(probe)
                    val candidateChapters = buildList {
                        val idx = bookIndex
                        if (idx != null && cleanedProbes.isNotEmpty()) {
                            val fastProbe = cleanedProbes.first().take(36)
                            if (fastProbe.length >= 4) {
                                idx.searchChapters.forEach { ch ->
                                    if (ch.chapterIndex != base && ch.blocks.any { it.text.contains(fastProbe, ignoreCase = true) }) {
                                        if (ch.chapterIndex !in this) add(ch.chapterIndex)
                                    }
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
                    currentChapterIndex = candCh
                    currentChapter = loaded
                    pendingBlockScrollIndex = loc.blockIndex
                    pendingBlockScrollOffset = 0
                    scrollTriggerNonce++
                    launch(Dispatchers.IO) {
                        runCatching { onRepair(candCh, loc.blockIndex, loc.startOffset, loc.endOffset, loaded.title) }
                        s.prefetchAdjacent(candCh)
                    }
                    return@launch
                }
            }
            navigateToChapter(base, blockIdx)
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

    var boundaryPullPx by remember { mutableFloatStateOf(0f) }
    var didBoundaryHaptic by remember { mutableStateOf(false) }
    var gestureStartedAtBottom by remember { mutableStateOf(false) }
    var gestureStartedAtTop by remember { mutableStateOf(false) }
    val densityLocal = androidx.compose.ui.platform.LocalDensity.current

    fun resolveBoundaryThresholdPx(startedAtEdge: Boolean): Float = with(densityLocal) {
        when {
            startedAtEdge -> 76.dp.toPx()
            latestSettings.chapterPullToSwitch -> 140.dp.toPx()
            else -> 96.dp.toPx()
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

                // Continue or start bottom pull for Next Chapter
                if (canNext && (boundaryPullPx < 0f || (atBottom && available.y < 0f))) {
                    val next = (boundaryPullPx + available.y).coerceAtMost(0f)
                    val threshold = resolveBoundaryThresholdPx(gestureStartedAtBottom)
                    if (abs(next) >= threshold && !didBoundaryHaptic) {
                        didBoundaryHaptic = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (abs(next) < threshold) {
                        didBoundaryHaptic = false
                    }
                    boundaryPullPx = next
                    return Offset(0f, available.y)
                }

                // Continue or start top pull for Previous Chapter
                if (canPrev && (boundaryPullPx > 0f || (atTop && available.y > 0f))) {
                    val next = (boundaryPullPx + available.y).coerceAtLeast(0f)
                    val threshold = resolveBoundaryThresholdPx(gestureStartedAtTop)
                    if (next >= threshold && !didBoundaryHaptic) {
                        didBoundaryHaptic = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (next < threshold) {
                        didBoundaryHaptic = false
                    }
                    boundaryPullPx = next
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (abs(consumed.y) > 1f && boundaryPullPx != 0f) {
                    boundaryPullPx = 0f
                    didBoundaryHaptic = false
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val pull = boundaryPullPx
                boundaryPullPx = 0f
                didBoundaryHaptic = false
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
                boundaryPullPx = 0f
                didBoundaryHaptic = false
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
                val snippetText = (ch.blocks.getOrNull(curBlockIdx) as? EpubBlock.Paragraph)?.text?.take(120).orEmpty()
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
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                gestureStartedAtBottom = !listState.canScrollForward
                                gestureStartedAtTop = !listState.canScrollBackward
                                boundaryPullPx = 0f
                                didBoundaryHaptic = false
                            }
                        }
                        .nestedScroll(chapterSwitchNestedScroll)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val firstDown = awaitFirstDown(requireUnconsumed = false)
                                val gestureBlockedBySelection = latestSelection != null
                                var anyConsumed = false
                                var zoomAccum = 1f
                                var didPinch = false
                                var totalDx = 0f
                                var totalDy = 0f
                                var lastPos = firstDown.position
                                var maxPointers = 1

                                do {
                                    val event = awaitPointerEvent(PointerEventPass.Final)
                                    if (event.changes.any { it.isConsumed }) anyConsumed = true
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.size > maxPointers) maxPointers = pressed.size

                                    if (pressed.size >= 2) {
                                        val z = event.calculateZoom()
                                        if (z != 1f && !z.isNaN()) {
                                            didPinch = true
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
                                    } else if (pressed.size == 1 && maxPointers == 1 && !gestureBlockedBySelection && latestSelection == null) {
                                        val cur = pressed.first().position
                                        totalDx += cur.x - lastPos.x
                                        totalDy += cur.y - lastPos.y
                                        lastPos = cur
                                    }
                                } while (event.changes.any { it.pressed })

                                if (didPinch) {
                                    val toCommit = latestSettings
                                    scope.launch {
                                        prefManager.setReaderThemeSettings(toCommit)
                                        delay(650L)
                                        pinchHudFontSize = null
                                    }
                                } else if (maxPointers == 1 && !gestureBlockedBySelection && !anyConsumed && latestSelection == null) {
                                    val now = System.currentTimeMillis()
                                    val s = latestSession
                                    val horizontalSwipeThreshold = with(densityLocal) { 88.dp.toPx() }
                                    if (s != null && now - lastChapterSwitchMs > 600L && latestSettings.chapterSwipeToSwitch && abs(totalDx) > horizontalSwipeThreshold && abs(totalDx) > abs(totalDy) * 1.8f) {
                                        if (totalDx < 0f && latestChapterIndex < s.chapters.lastIndex) {
                                            lastChapterSwitchMs = now
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            navigateToChapter(latestChapterIndex + 1, 0)
                                        } else if (totalDx > 0f && latestChapterIndex > 0) {
                                            lastChapterSwitchMs = now
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            navigateToChapter(latestChapterIndex - 1, 0, scrollToBottom = true)
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .padding(bottom = 34.dp),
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
                                        bookWideHighlights = bookWideHighlights,
                                        activeSelection = activeSelection,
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
                            if (currentChapterIndex < activeSession.chapters.lastIndex) {
                                item(key = "next_chapter_footer_${activeChapter.chapterIndex}") {
                                    ReaderNextChapterFooter(
                                        nextChapterTitle = activeSession.chapters[currentChapterIndex + 1].title,
                                        textColor = canvasTextColor,
                                        onNextChapter = {
                                            lastChapterSwitchMs = System.currentTimeMillis()
                                            navigateToChapter(currentChapterIndex + 1, 0)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (abs(boundaryPullPx) > 12f) {
                        val isPullingNext = boundaryPullPx < 0f
                        val thresh = resolveBoundaryThresholdPx(
                            if (isPullingNext) gestureStartedAtBottom else gestureStartedAtTop
                        ).coerceAtLeast(1f)
                        val progress = (abs(boundaryPullPx) / thresh).coerceIn(0f, 1f)
                        val ready = progress >= 1f
                        ChapterBoundaryPullPill(
                            label = if (isPullingNext) {
                                if (ready) "Release for Next Chapter" else "Pull for Next Chapter"
                            } else {
                                if (ready) "Release for Previous Chapter" else "Pull for Previous Chapter"
                            },
                            progress = progress,
                            ready = ready,
                            modifier = Modifier
                                .align(if (isPullingNext) Alignment.BottomCenter else Alignment.TopCenter)
                                .then(
                                    if (isPullingNext) Modifier.navigationBarsPadding().padding(bottom = 54.dp)
                                    else Modifier.statusBarsPadding().padding(top = 18.dp)
                                )
                        )
                    }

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

                    // Compact 2-tier OLED bottom status footer
                    val totalWords = bookIndex?.totalWords ?: max(1, activeChapter.wordCount * activeSession.chapters.size)
                    val totalPages = max(1, (totalWords / 250.0).roundToInt())
                    val currentPage = (totalPages * overallProgressFraction).roundToInt().coerceIn(1, totalPages)
                    val chPages = max(1, (activeChapter.wordCount / 250.0).roundToInt())
                    val chFrac = if (blocks.isNotEmpty()) listState.firstVisibleItemIndex.toFloat() / blocks.size.toFloat() else 0f
                    val curChPage = (chPages * chFrac).roundToInt().coerceIn(1, chPages)
                    val chMinsLeft = max(1, ((activeChapter.wordCount * (1f - chFrac)) / 260.0).roundToInt())
                    val bookMinsLeft = max(1, ((totalWords * (1f - overallProgressFraction)) / 260.0).roundToInt())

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

                // Floating In-Place 3-Tier Selection Toolbar
                val curSel = activeSelection
                if (curSel != null) {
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
                                endOffset = curSel.endOffset,
                                selectedText = curSel.selectedText,
                                noteText = existingHl?.noteText,
                                imagePath = existingHl?.imagePath,
                                applyToEntireBook = existingHl?.applyToEntireBook ?: false,
                                colorArgb = newColor,
                                style = normStyle,
                                progressPercent = existingHl?.progressPercent ?: (overallProgressFraction * 100f),
                                chapterTitle = existingHl?.chapterTitle ?: activeChapter.title
                            )
                            activeSelection = curSel.copy(
                                style = normStyle,
                                colorArgb = newColor,
                                existingHighlight = existingHl
                            )
                            scope.launch {
                                val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = newColor)
                                liveReaderSettings = updatedSettings
                                prefManager.setReaderThemeSettings(updatedSettings)
                                val savedId = repository.upsertReaderHighlight(targetEntity)
                                val savedEntity = targetEntity.copy(id = if (existingHl != null && existingHl.id > 0L) existingHl.id else savedId)
                                val liveSel = activeSelection
                                if (liveSel != null && liveSel.blockIndex == curSel.blockIndex) {
                                    activeSelection = liveSel.copy(
                                        style = normStyle,
                                        colorArgb = newColor,
                                        existingHighlight = savedEntity
                                    )
                                }
                            }
                        },
                        onCopy = { slice ->
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText("Quote", slice))
                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                        },
                        onHighlight = { startOff, endOff, slice, style, colorArgb ->
                            scope.launch {
                                val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = colorArgb)
                                liveReaderSettings = updatedSettings
                                prefManager.setReaderThemeSettings(updatedSettings)
                                repository.upsertReaderHighlight(
                                    ReaderHighlightEntity(
                                        id = existingHl?.id ?: 0L,
                                        epubUri = epubUri,
                                        chapterIndex = currentChapterIndex,
                                        blockIndex = curSel.blockIndex,
                                        startOffset = startOff,
                                        endOffset = endOff,
                                        selectedText = slice,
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
                            scope.launch {
                                val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = colorArgb)
                                liveReaderSettings = updatedSettings
                                prefManager.setReaderThemeSettings(updatedSettings)
                                repository.upsertReaderHighlight(
                                    ReaderHighlightEntity(
                                        id = existingHl?.id ?: 0L,
                                        epubUri = epubUri,
                                        chapterIndex = currentChapterIndex,
                                        blockIndex = curSel.blockIndex,
                                        startOffset = startOff,
                                        endOffset = endOff,
                                        selectedText = slice,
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
                            searchInitialQuery = slice.trim()
                            showSearch = true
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
                            activeSelection = curSel.copy(
                                startOffset = 0,
                                endOffset = curSel.paragraphText.length
                            )
                        },
                        onDelete = existingHl?.let { hl ->
                            { scope.launch { repository.deleteReaderHighlight(hl.id) } }
                        },
                        onDismiss = { activeSelection = null }
                    )
                }

                // Direct Note Editor Dialog when editing from a note speech-bubble
                val editingHl = editingNoteHighlight
                if (editingHl != null) {
                    ReaderNoteEditorDialog(
                        selectedSlice = editingHl.selectedText,
                        initialNoteText = editingHl.noteText.orEmpty(),
                        initialImagePath = editingHl.imagePath,
                        initialApplyToEntireBook = editingHl.applyToEntireBook,
                        onDismiss = { editingNoteHighlight = null },
                        onSave = { noteText, imagePath, applyEverywhere ->
                            scope.launch {
                                repository.upsertReaderHighlight(
                                    editingHl.copy(
                                        noteText = noteText.takeIf { it.isNotBlank() },
                                        imagePath = imagePath,
                                        applyToEntireBook = applyEverywhere
                                    )
                                )
                            }
                            editingNoteHighlight = null
                        }
                    )
                }

                // Floating Speech-Bubble Highlight Note Popup (anchored directly above/below the tapped word)
                val notePair = activeNotePopup
                if (notePair != null) {
                    val (noteHl, noteAnchor) = notePair
                    ReaderNotePopupCard(
                        highlight = noteHl,
                        anchorOffset = noteAnchor,
                        onEdit = {
                            activeNotePopup = null
                            editingNoteHighlight = noteHl
                        },
                        onDelete = { scope.launch { repository.deleteReaderHighlight(noteHl.id) } },
                        onOpenImage = { imgPath ->
                            activeNotePopup = null
                            viewerIllustrationPath = imgPath
                        },
                        onDismiss = { activeNotePopup = null }
                    )
                }

                // Adaptive Footnote / Endnote Pop-up Card (#F3E68F pastel yellow with OPEN action)
                val footnote = activeFootnotePopup
                if (footnote != null) {
                    val destChIdx = footnote.targetChapterIndex
                    ReaderFootnotePopover(
                        label = footnote.label,
                        bodyText = footnote.bodyText,
                        anchorOffset = footnote.anchorOffset,
                        onOpenFullNote = if (destChIdx != null) {
                            {
                                activeFootnotePopup = null
                                recordCurrentPositionInHistory()
                                scope.launch {
                                    val destCh = activeSession.loadChapter(destChIdx)
                                    val destBlock = footnote.targetAnchorId?.let { destCh.anchorToBlockIndex[it] } ?: 0
                                    navigateToChapter(destChIdx, destBlock)
                                }
                            }
                        } else null,
                        onDismiss = { activeFootnotePopup = null }
                    )
                }

                // Reading Position Jump History Modal on Android Back gesture
                if (showPositionHistoryPopup && positionHistory.isNotEmpty()) {
                    ReaderPositionHistoryPopup(
                        history = positionHistory,
                        onSelectPosition = { entry ->
                            showPositionHistoryPopup = false
                            recordCurrentPositionInHistory()
                            navigateToChapter(entry.chapterIndex, entry.blockIndex, entry.scrollOffsetPx)
                        },
                        onExitReader = {
                            showPositionHistoryPopup = false
                            onBack()
                        },
                        onDismiss = { showPositionHistoryPopup = false }
                    )
                }

                // Top Header Bar (Zero-duplicate overflow menu)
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

                // Edge-to-Edge Bottom Controls (Lag-free scrubber + More | Replace | Art | Font | Search)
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
                    onSpeak = { Toast.makeText(context, "Read Aloud is coming in the next milestone", Toast.LENGTH_SHORT).show() },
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

                // Full-screen Overlays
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
                        onSetRatingOutOf10 = { rating ->
                            val cur = mediaItem ?: return@ReaderBookInfoScreen
                            scope.launch { repository.updateMedia(cur.copy(userRating = rating)) }
                        },
                        onToggleFavorite = {
                            val cur = mediaItem ?: return@ReaderBookInfoScreen
                            scope.launch { repository.updateMedia(cur.copy(isFavorite = !cur.isFavorite)) }
                        },
                        onOpenDetailsPage = if (mediaId > 0L && onOpenDetails != null) {
                            { showBookInfo = false; onOpenDetails(mediaId) }
                        } else null,
                        onDismiss = { showBookInfo = false }
                    )
                }

                val navTab = navOverlayInitialTab
                if (navTab != null) {
                    ReaderNavigationScreen(
                        bookTitle = activeSession.title,
                        coverModel = activeSession.coverPath,
                        initialTab = navTab,
                        tocTree = activeSession.tocTree,
                        currentChapterIndex = currentChapterIndex,
                        bookmarks = bookmarks,
                        highlights = highlights,
                        illustrations = illustrations.ifEmpty { activeSession.getCurrentIllustrationsSnapshot() },
                        onSelectChapter = { chIdx ->
                            recordCurrentPositionInHistory()
                            navigateToChapter(chIdx, 0)
                        },
                        onJumpToBookmark = { bm ->
                            recordCurrentPositionInHistory()
                            jumpToAnnotationAndRepair(bm.chapterIndex, bm.blockIndex, bm.snippet) { chIdx, blkIdx, _, _, title ->
                                repository.insertReaderBookmark(bm.copy(chapterIndex = chIdx, blockIndex = blkIdx, chapterTitle = title))
                            }
                        },
                        onDeleteBookmark = { bm -> scope.launch { repository.deleteReaderBookmarkById(bm.id) } },
                        onJumpToHighlight = { hl ->
                            recordCurrentPositionInHistory()
                            jumpToAnnotationAndRepair(hl.chapterIndex, hl.blockIndex, hl.selectedText) { chIdx, blkIdx, sOff, eOff, title ->
                                repository.upsertReaderHighlight(
                                    hl.copy(chapterIndex = chIdx, blockIndex = blkIdx, startOffset = sOff, endOffset = eOff, chapterTitle = title)
                                )
                            }
                        },
                        onDeleteHighlight = { hl -> scope.launch { repository.deleteReaderHighlight(hl.id) } },
                        onOpenIllustration = { illusIdx ->
                            val list = illustrations.ifEmpty { activeSession.getCurrentIllustrationsSnapshot() }
                            viewerIllustrationPath = list.getOrNull(illusIdx)?.filePath
                        },
                        onJumpToIllustrationChapter = { chIdx ->
                            navOverlayInitialTab = null
                            recordCurrentPositionInHistory()
                            navigateToChapter(chIdx, 0)
                        },
                        onEnsureIllustrationFile = { illus -> activeSession.ensureIllustrationFile(illus) },
                        onDismiss = { navOverlayInitialTab = null }
                    )
                }

                if (showSearch) {
                    ReaderSearchScreen(
                        coverModel = activeSession.coverPath,
                        bookIndex = bookIndex,
                        indexProgress = indexProgress,
                        currentChapter = currentChapter,
                        currentChapterIndex = currentChapterIndex,
                        searchHistory = searchHistory,
                        onAddSearchHistory = { q -> scope.launch { prefManager.addReaderSearchQuery(q) } },
                        onRemoveSearchHistoryItem = { q -> scope.launch { prefManager.removeReaderSearchQuery(q) } },
                        onClearSearchHistory = { scope.launch { prefManager.clearReaderSearchHistory() } },
                        onJumpToMatch = { match ->
                            recordCurrentPositionInHistory()
                            scope.launch {
                                val (loaded, loc) = withContext(Dispatchers.Default) {
                                    val ch = activeSession.loadChapter(match.chapterIndex)
                                    ch to ReaderAnnotationLocator.locateInBlocks(ch.blocks, match.snippet)
                                }
                                currentChapterIndex = match.chapterIndex
                                currentChapter = loaded
                                pendingBlockScrollIndex = loc?.blockIndex ?: 0
                                pendingBlockScrollOffset = 0
                                scrollTriggerNonce++
                                launch(Dispatchers.IO) { activeSession.prefetchAdjacent(match.chapterIndex) }
                            }
                        },
                        onDismiss = { showSearch = false },
                        compiledReplaceRules = compiledReplaceRules,
                        initialQuery = searchInitialQuery
                    )
                }

                if (showNameReplacement) {
                    ReaderNameReplacementScreen(
                        bookTitle = activeSession.title,
                        bookRuleKey = bookRuleKey,
                        coverModel = activeSession.coverPath,
                        onDismiss = { showNameReplacement = false }
                    )
                }

                if (showTypographySheet) {
                    ReaderTypographySheet(
                        coverModel = activeSession.coverPath,
                        settings = liveReaderSettings,
                        embeddedFontNames = activeSession.embeddedFonts.map { it.familyName },
                        onUpdateSettings = { next -> liveReaderSettings = next },
                        onCommitSettings = { next ->
                            liveReaderSettings = next
                            scope.launch { prefManager.setReaderThemeSettings(next) }
                        },
                        onPickCustomFontFolder = { customFontFolderLauncher.launch(null) },
                        onDismiss = { showTypographySheet = false }
                    )
                }

                if (showAutoScrollSheet) {
                    ReaderAutoScrollSheet(
                        coverModel = activeSession.coverPath,
                        settings = liveReaderSettings,
                        isRunning = isAutoScrolling,
                        onUpdateSettings = { next ->
                            liveReaderSettings = next
                            scope.launch { prefManager.setReaderThemeSettings(next) }
                        },
                        onToggleRunning = { isAutoScrolling = !isAutoScrolling },
                        onDismiss = { showAutoScrollSheet = false }
                    )
                }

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
                        onClose = { showRsvpOverlay = false }
                    )
                }

                val targetIllusPath = viewerIllustrationPath
                if (targetIllusPath != null) {
                    val snapshot = illustrations.ifEmpty { activeSession.getCurrentIllustrationsSnapshot() }
                    val foundIdx = snapshot.indexOfFirst { it.filePath == targetIllusPath }
                    val resolvedList = if (foundIdx >= 0) {
                        snapshot
                    } else {
                        listOf(
                            EpubIllustration(
                                index = 0,
                                chapterIndex = currentChapterIndex,
                                chapterTitle = activeChapter.title,
                                blockIndexInBook = 0,
                                filePath = targetIllusPath,
                                fileName = File(targetIllusPath).name
                            )
                        ) + snapshot
                    }
                    ReaderIllustrationViewer(
                        bookTitle = activeSession.title,
                        illustrations = resolvedList,
                        initialIndex = if (foundIdx >= 0) foundIdx else 0,
                        onEnsureIllustrationFile = { illus -> activeSession.ensureIllustrationFile(illus) },
                        onDismiss = { viewerIllustrationPath = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderNextChapterFooter(
    nextChapterTitle: String,
    textColor: Color,
    onNextChapter: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 28.dp, bottom = 18.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(0.8.dp, textColor.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
            .clickable { onNextChapter() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "Next Chapter →",
            color = textColor,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (nextChapterTitle.isNotBlank()) {
            Text(
                text = nextChapterTitle,
                color = textColor.copy(alpha = 0.68f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun ChapterBoundaryPullPill(
    label: String,
    progress: Float,
    ready: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xEE181818))
            .border(1.dp, if (ready) Color.White else Color.White.copy(alpha = 0.25f), RoundedCornerShape(999.dp))
            .padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = if (ready) FontWeight.Bold else FontWeight.Medium
        )
        LinearProgressIndicator(
            progress = { progress },
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.22f),
            modifier = Modifier
                .width(110.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(999.dp))
        )
    }
}
