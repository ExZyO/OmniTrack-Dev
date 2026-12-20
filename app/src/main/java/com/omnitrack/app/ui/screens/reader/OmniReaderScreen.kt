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
                        val mmap = s.getTextMmapStore()
                        val totalCh = mmap?.chapterCount ?: idx?.searchChapters?.size ?: 0
                        if (!ftsCandidates.isNullOrEmpty()) {
                            val orderedFts = ftsCandidates.filter { it != base }.sortedBy { abs(it - base) }
                            if (cleanedProbes.isNotEmpty() && (mmap != null || idx != null)) {
                                orderedFts.forEach { candCh ->
                                    val normText = if (mmap != null) {
                                        com.omnitrack.app.data.reader.ReaderAnnotationLocator.normalizeForProbeMatch(
                                            mmap.readChapterText(candCh)
                                        ).lowercase(java.util.Locale.ROOT)
                                    } else {
                                        idx?.searchChapters?.getOrNull(candCh)?.blocks?.firstOrNull()?.probeNormalizedLower().orEmpty()
                                    }
                                    val hit = normText.isNotEmpty() && cleanedProbes.any { p -> normText.contains(p) }
                                    if (hit && candCh !in this) add(candCh)
                                }
                            } else {
                                orderedFts.take(8).forEach { if (it !in this) add(it) }
                            }
                        }
                        if (cleanedProbes.isNotEmpty() && isEmpty() && totalCh > 0) {
                            for (candCh in 0 until totalCh) {
                                if (candCh == base) continue
                                val normText = if (mmap != null) {
                                    com.omnitrack.app.data.reader.ReaderAnnotationLocator.normalizeForProbeMatch(
                                        mmap.readChapterText(candCh)
                                    ).lowercase(java.util.Locale.ROOT)
                                } else {
                                    idx?.searchChapters?.getOrNull(candCh)?.blocks?.firstOrNull()?.probeNormalizedLower().orEmpty()
                                }
                                if (normText.isNotEmpty() && cleanedProbes.any { p -> normText.contains(p) } && candCh !in this) {
                                    add(candCh)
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
                    val safeDest = loc.blockIndex.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
                    listState.requestScrollToItem(safeDest, 0)
                    currentChapterIndex = candCh
                    currentChapter = loaded
                    pendingScrollToBottom = false
                    pendingBlockScrollIndex = -1
                    pendingBlockScrollOffset = 0
                    flashJumpBlock = candCh to safeDest
                    launch(Dispatchers.IO) {
                        runCatching { onRepair(candCh, safeDest, loc.startOffset, loc.endOffset, loaded.title) }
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
    ttsOnChapterFinishedRef.set {
        val s = session
        if (s != null && currentChapterIndex < s.chapters.lastIndex) {
            pendingTtsAutoContinue = true
            navigateToChapter(currentChapterIndex + 1, 0)
        } else {
            ttsController.stop()
        }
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

    // Unified Back navigation: overlays -> lock toast -> 2-step Read Aloud pause/stop -> reader history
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

    BackHandler(enabled = hasAnyOverlayOpen || ttsState.isActive || isTtsScreenLocked || showPositionHistoryPopup || positionHistory.isNotEmpty()) {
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
            isTtsScreenLocked -> Toast.makeText(context, "Screen locked — tap Unlock", Toast.LENGTH_SHORT).show()
            ttsState.isActive && ttsState.isPlaying -> {
                ttsController.pause()
                showTtsControls = true
                Toast.makeText(context, "Read Aloud paused — press Back again to stop", Toast.LENGTH_SHORT).show()
            }
            ttsState.isActive && !ttsState.isPlaying -> {
                ttsController.stop()
                showTtsControls = false
                isTtsScreenLocked = false
            }
            showOverlay -> showOverlay = false
            activeJumpSession != null -> activeJumpSession = null
            showPositionHistoryPopup -> showPositionHistoryPopup = false
            positionHistory.isNotEmpty() -> showPositionHistoryPopup = true
        }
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
    val latestTtsActive by rememberUpdatedState(ttsState.isActive)
    val latestTtsLocked by rememberUpdatedState(isTtsScreenLocked)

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
        onNavigateToNextChapter = { navigateToChapter(currentChapterIndex + 1, 0) }
    )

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
                if (source != NestedScrollSource.UserInput || latestSelection != null || latestTtsActive) {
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
                val chapterHighlightIndex = remember(blocks, currentChapterHighlights, compiledReplaceRules) {
                    ReaderAnnotationLocator.buildChapterHighlightIndex(blocks, currentChapterHighlights, compiledReplaceRules)
                }

                fun buildSelectionForExistingHighlight(
                    hl: ReaderHighlightEntity,
                    hitBlockIdx: Int,
                    hitStart: Int,
                    hitEnd: Int,
                    hitBlockText: String,
                    anchor: Offset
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
                        return ActiveInPlaceSelection(
                            blockIndex = span.startBlockIndex,
                            paragraphText = startText,
                            startOffset = span.startOffset.coerceIn(0, startText.length),
                            endOffset = if (isMulti) startText.length else span.endOffset.coerceIn(span.startOffset.coerceIn(0, startText.length), startText.length),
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

                // Extracted Reading Canvas Host (keeps OmniReaderScreen comfortably under ART's 16,384 DEX JIT ceiling)
                ReaderCanvasHost(
                    activeSession = activeSession,
                    activeChapter = activeChapter,
                    currentChapterIndex = currentChapterIndex,
                    currentChapterProvider = { currentChapter },
                    currentChapterIndexProvider = { currentChapterIndex },
                    bookIndex = bookIndex,
                    overallProgressFraction = overallProgressFraction,
                    liveReaderSettings = liveReaderSettings,
                    onUpdateLiveSettings = { liveReaderSettings = it },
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
                    onActiveSelectionChange = { activeSelection = it },
                    onLongPressDragStateChange = { dragging, rootPos ->
                        isLongPressDraggingSelection = dragging
                        longPressDragRootPos = rootPos
                    },
                    onDraggingSelectionHandleChange = { dragging -> isDraggingSelectionHandle = dragging },
                    activeJumpSession = activeJumpSession,
                    activeJumpSessionProvider = { activeJumpSession },
                    onActiveJumpSessionChange = { activeJumpSession = it },
                    activeJumpJobProvider = { activeJumpJob },
                    onActiveJumpJobChange = { activeJumpJob = it },
                    chapterSearchHitsCache = chapterSearchHitsCache,
                    flashJumpBlock = flashJumpBlock,
                    onFlashJumpBlock = { flashJumpBlock = it },
                    ttsState = ttsState,
                    showTtsControls = showTtsControls,
                    isTtsScreenLocked = isTtsScreenLocked,
                    isAutoScrolling = isAutoScrolling,
                    rollingBlindFraction = rollingBlindFraction,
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
                    onNavigateToChapter = { targetIdx, blkIdx, offPx, toBottom ->
                        navigateToChapter(targetIdx, blkIdx, offPx, toBottom)
                    },
                    onJumpToAnnotationAndRepair = { chIdx, blkIdx, matchText, offPx, onRepair ->
                        jumpToAnnotationAndRepair(chIdx, blkIdx, matchText, offPx, onRepair)
                    },
                    onReturnToList = { ses ->
                        when (ses.mode) {
                            ReaderJumpMode.SEARCH -> {
                                searchInitialQuery = ses.query
                                showSearch = true
                            }
                            ReaderJumpMode.BOOKMARKS -> navOverlayInitialTab = 1
                            ReaderJumpMode.HIGHLIGHTS -> navOverlayInitialTab = 2
                            ReaderJumpMode.NOTES -> navOverlayInitialTab = 3
                        }
                    },
                    onToggleOverlayOrStopScroll = {
                        when {
                            isTtsScreenLocked -> Unit
                            ttsState.isActive -> {
                                if (!showTtsControls) {
                                    if (ttsState.isPlaying) ttsController.pause()
                                    showTtsControls = true
                                } else {
                                    showTtsControls = false
                                    if (!ttsState.isPlaying) ttsController.playOrPause()
                                }
                            }
                            isAutoScrolling -> isAutoScrolling = false
                            else -> showOverlay = !showOverlay
                        }
                    },
                    onLinkClick = { href, label, anchor -> handleLinkClick(href, label, anchor) },
                    onTapHighlight = { hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor ->
                        if (!hl.noteText.isNullOrBlank() || !hl.imagePath.isNullOrBlank()) {
                            activeNotePopup = hl to anchor
                        } else {
                            activeSelection = buildSelectionForExistingHighlight(hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor)
                        }
                    },
                    onSelectExistingHighlight = { hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showOverlay = false
                        activeNotePopup = null
                        activeSelection = buildSelectionForExistingHighlight(hl, hitBlockIdx, hitStart, hitEnd, blockText, anchor)
                    },
                    onStartSelection = { sel ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showOverlay = false
                        activeSelection = sel.copy(
                            colorArgb = sel.existingHighlight?.colorArgb ?: liveReaderSettings.customHighlightColorArgb
                        )
                    },
                    onBeginTtsFingerScrub = {
                        isTtsFingerScrubbing = true
                        ttsController.beginScrollScrub()
                    },
                    onMoveTtsFingerScrub = { blkIdx, charOff ->
                        ttsController.updateScrubTargetAtChar(blkIdx, charOff)
                    },
                    onCommitTtsFingerScrub = {
                        isTtsFingerScrubbing = false
                        ttsScrubEdgeRootPos = null
                        ttsController.commitScrollScrub()
                    },
                    onTtsScrubEdgePosChange = { pos -> ttsScrubEdgeRootPos = pos },
                    onToggleBookmark = { toggleBookmarkAtCurrentPosition() },
                    onOpenIllustration = { path -> viewerIllustrationPath = path },
                    prefManager = prefManager,
                    repository = repository,
                    scope = scope,
                    haptic = haptic,
                    densityLocal = densityLocal
                )

                // Top Header Bar (never shown while Read Aloud is active)
                ReaderTopBarOverlay(
                    visible = showOverlay && !ttsState.isActive,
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

                // Edge-to-Edge Bottom Controls (never shown while Read Aloud is active)
                ReaderBottomControlsOverlay(
                    visible = showOverlay && !ttsState.isActive,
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
                        showTtsControls = false
                        isTtsScreenLocked = false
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

                // Docked Read Aloud Host & Screen Lock Overlay (outside canvas gesture box so sliders never trigger swipe-step, and lock absorbs all touches!)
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
                    onUpdateLiveSettings = { liveReaderSettings = it },
                    onOpenVoicePicker = { showTtsVoicePicker = true },
                    onOpenOptions = { showTtsOptions = true },
                    onLockScreen = {
                        isTtsScreenLocked = true
                        showTtsControls = false
                    },
                    onUnlockScreen = { isTtsScreenLocked = false },
                    onStopCleanup = {
                        showTtsControls = false
                        isTtsScreenLocked = false
                    },
                    modifier = Modifier.fillMaxSize()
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
                        activeSelection = buildSelectionForExistingHighlight(
                            hl = hl,
                            hitBlockIdx = targetBlk,
                            hitStart = targetStart,
                            hitEnd = targetEnd,
                            hitBlockText = fallbackText,
                            anchor = anchor ?: Offset.Zero
                        )
                    },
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
                    onJumpToSearchHitTable = { hitIdx, table, cleanQ, caseSens, whole, totalCh, titles ->
                        val origCh = currentChapterIndex
                        val origBlk = listState.firstVisibleItemIndex
                        val origOff = listState.firstVisibleItemScrollOffset
                        val chIdx = table.chapterIndices.getOrNull(hitIdx) ?: 0
                        val occIdx = table.occurrencesInChapter.getOrNull(hitIdx) ?: 0
                        activeJumpSession = ReaderJumpSession(
                            mode = ReaderJumpMode.SEARCH,
                            query = cleanQ,
                            targets = emptyList(),
                            currentIndex = hitIdx,
                            originChapterIndex = origCh,
                            originBlockIndex = origBlk,
                            originScrollOffsetPx = origOff,
                            caseSensitive = caseSens,
                            wholeWord = whole,
                            searchHitTable = table,
                            totalChapters = totalCh,
                            searchChapterTitles = titles
                        )
                        recordCurrentPositionInHistory()
                        activeJumpJob?.cancel()
                        activeJumpJob = scope.launch {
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
                            listState.requestScrollToItem(destBlk, 0)
                            currentChapterIndex = chIdx
                            currentChapter = loaded
                            pendingScrollToBottom = false
                            pendingBlockScrollIndex = -1
                            pendingBlockScrollOffset = 0
                            val latest = activeJumpSession
                            if (latest != null && latest.mode == ReaderJumpMode.SEARCH && latest.currentIndex == hitIdx) {
                                activeJumpSession = latest.copy(
                                    activeBlockIndex = destBlk,
                                    activeMatchStart = loc?.startOffset ?: -1,
                                    activeMatchEnd = loc?.endOffset ?: -1
                                )
                            }
                            launch(Dispatchers.IO) {
                                activeSession.prefetchAdjacent(chIdx)
                                activeJumpSession?.targetAt(hitIdx + 1)?.chapterIndex?.let { nextCh ->
                                    if (nextCh in activeSession.chapters.indices) runCatching { activeSession.loadChapter(nextCh) }
                                }
                                activeJumpSession?.targetAt(hitIdx - 1)?.chapterIndex?.let { prevCh ->
                                    if (prevCh in activeSession.chapters.indices) runCatching { activeSession.loadChapter(prevCh) }
                                }
                            }
                        }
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
                            listState.requestScrollToItem(destBlk, 0)
                            currentChapterIndex = match.chapterIndex
                            currentChapter = loaded
                            pendingScrollToBottom = false
                            pendingBlockScrollIndex = -1
                            pendingBlockScrollOffset = 0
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
                        showOverlay = false
                        showTtsControls = false
                        isTtsScreenLocked = false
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
        }
    }
}
