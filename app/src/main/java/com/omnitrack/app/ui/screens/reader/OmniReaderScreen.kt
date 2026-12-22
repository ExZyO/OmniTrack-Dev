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
import com.omnitrack.app.data.reader.ReadiumParityLogic
import org.json.JSONObject
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.util.AppLogger
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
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

private fun locatorHrefAndProgression(json: String?): Pair<String?, Double?> {
    if (json.isNullOrBlank()) return null to null
    return runCatching {
        val obj = JSONObject(json)
        val href = obj.optString("href").takeIf { it.isNotBlank() }
        val prog = obj.optJSONObject("locations")
            ?.takeIf { it.has("progression") }?.optDouble("progression")
        href to prog
    }.getOrDefault(null to null)
}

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

    // Readium (Build 1) engine state. Per-book override: null inherit the
    // global useReadiumBetaEngine default, 1 Readium, 0 Native. Readium is
    // EPUB-only: explicit non-EPUB extensions (.txt/.pdf/...) stay Native;
    // extensionless content:// SAF URIs count as EPUB since the filename
    // often isn't in the URI.
    val looksLikeEpub = remember(epubUri) {
        val uriPath = epubUri.substringBefore('?').substringBefore('#').lowercase()
        val uriExtension = uriPath.substringAfterLast('.', "")
            .takeIf { it.length in 1..5 && !it.contains('/') }
        uriExtension == null || uriExtension == "epub"
    }
    var readerEngineOverride by remember(epubUri) { mutableStateOf<Int?>(null) }
    var readerEngineOverrideLoaded by remember(epubUri) { mutableStateOf(false) }
    var initialReadiumLocatorJson by remember(epubUri) { mutableStateOf<String?>(null) }
    val readiumController = remember(epubUri) { ReadiumReaderController() }
    var readiumProgression by remember(epubUri) { mutableFloatStateOf(0f) }
    var readiumChapterIndex by remember(epubUri) { mutableIntStateOf(0) }
    var readiumLocatorJson by remember(epubUri) { mutableStateOf<String?>(null) }
    // True after the canvas emits a real locator this session; gates the
    // debounced persist so seeded values never overwrite the native position.
    var readiumLocatorEmitted by remember(epubUri) { mutableStateOf(false) }
    val readiumEnabled = looksLikeEpub && readerEngineOverrideLoaded &&
        ((readerEngineOverride ?: if (liveReaderSettings.useReadiumBetaEngine) 1 else 0) == 1)

    LaunchedEffect(epubUri) {
        runCatching {
            readerEngineOverride = repository.getReaderEngineOverride(epubUri)
            val saved = repository.getLocalEpubByUri(epubUri)
            initialReadiumLocatorJson = saved?.readerLocatorJson
            if (readiumLocatorJson == null) {
                readiumLocatorJson = saved?.readerLocatorJson
                readiumChapterIndex = saved?.readerChapterIndex ?: 0
                readiumProgression = ((saved?.readerProgressPercent ?: 0f) / 100f)
                    .coerceIn(0f, 1f)
            }
        }
        readerEngineOverrideLoaded = true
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

    fun recordCurrentPositionInHistory() {
        if (readiumEnabled) {
            val locatorJson = readiumController.currentLocatorJson()
                ?: readiumLocatorJson
            val top = positionHistory.firstOrNull()
            if (top != null && top.locatorJson == locatorJson &&
                locatorJson != null) return
            val title = session?.chapters?.getOrNull(readiumChapterIndex)
                ?.title ?: currentChapter?.title.orEmpty()
            val entry = ReaderPositionJumpPoint(
                timestampMs = System.currentTimeMillis(),
                chapterIndex = readiumChapterIndex,
                blockIndex = ReadiumParityLogic.blockIndexForProgression(
                    readiumController.chapterProgression,
                    currentChapter?.blocks?.size ?: 0),
                scrollOffsetPx = 0,
                pageRatioLabel = "${(readiumProgression * 100).roundToInt()}%",
                snippet = readiumController.currentLocatorText() ?: title,
                locatorJson = locatorJson
            )
            positionHistory = (listOf(entry) + positionHistory.filterNot {
                it.locatorJson == entry.locatorJson && entry.locatorJson != null
            }).take(10)
            return
        }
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

    // Native chapter load at chapter start, bypassing the Readium branch in
    // navigateToChapter. Used when leaving Readium (toggle off / fallback),
    // where the captured readiumEnabled may still read true.
    fun loadNativeChapterAt(targetIdx: Int) {
        val s = session ?: return
        if (s.chapters.isEmpty()) return
        val safeIdx = targetIdx.coerceIn(0, s.chapters.lastIndex)
        activeSelection = null
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
            listState.requestScrollToItem(0, 0)
            currentChapterIndex = safeIdx
            currentChapter = loaded
            pendingScrollToBottom = false
            pendingBlockScrollIndex = -1
            pendingBlockScrollOffset = 0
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
            currentChapterIndex = safeIdx
            readiumChapterIndex = safeIdx
            if (scrollToBottom) {
                readiumController.goChapterProgression(
                    safeIdx, 0.999, -1, enforceLanding = true)
            } else if (blockIdx > 0) {
                scope.launch {
                    val loaded = withContext(Dispatchers.IO) {
                        s.loadChapter(safeIdx)
                    }
                    if (currentChapterIndex == safeIdx) currentChapter = loaded
                    val prog = if (loaded.blocks.isEmpty()) 0.0 else
                        blockIdx.toDouble() / loaded.blocks.size
                    readiumController.goChapterProgression(safeIdx, prog)
                }
                return
            } else {
                readiumController.goChapter(safeIdx)
            }
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
                if (currentChapterIndex == safeIdx) currentChapter = loaded
            }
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
            currentChapterIndex = safeIdx
            readiumChapterIndex = safeIdx
            if (node.href.isNotBlank()) {
                readiumController.goHref(node.href, node.anchorId)
            } else {
                readiumController.goChapter(safeIdx)
            }
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
                if (currentChapterIndex == safeIdx) currentChapter = loaded
            }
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

    val bookRuleKey = remember(session?.displayFileName) {
        ReaderTextReplacer.normalizeBookRuleKey(session?.displayFileName.orEmpty())
    }
    val activeReplaceRules by remember(bookRuleKey) {
        repository.observeReaderReplaceRulesForBook(bookRuleKey, isTtsFilter = false)
    }.collectAsState(initial = emptyList())
    val compiledReplaceRules = remember(activeReplaceRules) { ReaderTextReplacer.compile(activeReplaceRules) }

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
            currentChapterIndex = safe
            readiumChapterIndex = safe
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { s.loadChapter(safe) }
                if (currentChapterIndex == safe) currentChapter = loaded
                val chapterText = loaded.blocks.joinToString("\n") { b ->
                    ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules)
                        .orEmpty()
                }
                val ctx = ReadiumParityLogic.textContext(chapterText, matchText)
                val prog = if (chapterText.isEmpty()) 0.0 else
                    chapterText.indexOf(ctx.highlight).coerceAtLeast(0)
                        .toDouble() / chapterText.length
                readiumController.goTextContext(
                    safe, prog, ctx.before, ctx.highlight, ctx.after)
            }
            return
        }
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
        listState.firstVisibleItemScrollOffset,
        readiumEnabled,
        readiumChapterIndex,
        readiumProgression
    ) {
        derivedStateOf {
            if (readiumEnabled) {
                val (curHref, curProg) = locatorHrefAndProgression(
                    readiumLocatorJson)
                bookmarks.any { bm ->
                    val (bmHref, bmProg) = locatorHrefAndProgression(bm.locatorJson)
                    ReadiumParityLogic.bookmarkMatches(
                        bmHref, bmProg, bm.locatorJson,
                        curHref, curProg, readiumLocatorJson)
                }
            } else {
                bookmarks.any {
                    it.chapterIndex == currentChapterIndex &&
                        it.blockIndex == listState.firstVisibleItemIndex &&
                        abs(it.scrollOffsetPx - listState.firstVisibleItemScrollOffset) <= 60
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
        readiumProgression
    ) {
        derivedStateOf {
            if (readiumEnabled) {
                readiumProgression.coerceIn(0f, 1f)
            } else {
                val totalCh = session?.chapters?.size?.coerceAtLeast(1) ?: 1
                val blocksCount = currentChapter?.blocks?.size?.coerceAtLeast(1) ?: 1
                val chFrac = listState.firstVisibleItemIndex.toFloat() / blocksCount.toFloat()
                ((currentChapterIndex + chFrac) / totalCh.toFloat()).coerceIn(0f, 1f)
            }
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
        onNavigateToNextChapter = { navigateToChapter(currentChapterIndex + 1, 0) },
        readiumEnabled = readiumEnabled
    )

    // Debounced Readium position persist (650ms, mirroring the native side
    // effect). Declared after ReaderSideEffectsHost so this write lands
    // after the native persist that a chapter-index sync also triggers.
    // progressPercent is stored 0..100, matching the native writer.
    LaunchedEffect(readiumEnabled, readiumProgression, readiumChapterIndex, readiumLocatorJson) {
        if (!readiumEnabled || !readiumLocatorEmitted) return@LaunchedEffect
        val locator = readiumLocatorJson ?: return@LaunchedEffect
        delay(650L)
        runCatching {
            repository.updateLocalEpubReaderPosition(
                uri = epubUri,
                chapterIndex = readiumChapterIndex,
                blockIndex = 0,
                scrollOffsetPx = 0,
                progressPercent = readiumProgression * 100f,
                locatorJson = locator
            )
        }
    }

    // Flush the last Readium position on exit; the 650ms debounce above
    // would otherwise drop a scroll-then-immediately-back. Fire-and-forget
    // on IO (the composition scope is already cancelling during dispose).
    val readiumFlushState by rememberUpdatedState(
        Triple(readiumEnabled && readiumLocatorEmitted, readiumChapterIndex, readiumProgression) to
            readiumLocatorJson
    )
    DisposableEffect(Unit) {
        onDispose {
            val (state, locator) = readiumFlushState
            val (enabled, chapterIndex, progression) = state
            if (enabled && !locator.isNullOrBlank()) {
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        repository.updateLocalEpubReaderPosition(
                            uri = epubUri,
                            chapterIndex = chapterIndex,
                            blockIndex = 0,
                            scrollOffsetPx = 0,
                            progressPercent = progression * 100f,
                            locatorJson = locator
                        )
                    }
                }
            }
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

    // Quick per-book engine switch (bottom panel). Flushes the outgoing
    // engine's position, writes the per-book override only (global setting
    // untouched), and leaves the overlay open.
    fun setReadiumEngineEnabled(enabled: Boolean) {
        if (enabled == readiumEnabled) return
        activeSelection = null
        if (enabled) isAutoScrolling = false
        val wasReadium = readiumEnabled
        val nativeChapter = currentChapterIndex
        val nativeBlock = listState.firstVisibleItemIndex
        val nativeOffset = listState.firstVisibleItemScrollOffset
        val nativeProgress = overallProgressFraction
        scope.launch {
            runCatching {
                if (wasReadium) {
                    repository.updateLocalEpubReaderPosition(
                        uri = epubUri,
                        chapterIndex = readiumChapterIndex,
                        blockIndex = 0,
                        scrollOffsetPx = 0,
                        progressPercent = readiumProgression * 100f,
                        locatorJson = readiumController.currentLocatorJson()
                            ?: readiumLocatorJson
                    )
                } else {
                    // locatorJson null keeps any stored Readium locator.
                    repository.updateLocalEpubReaderPosition(
                        uri = epubUri,
                        chapterIndex = nativeChapter,
                        blockIndex = nativeBlock,
                        scrollOffsetPx = nativeOffset,
                        progressPercent = nativeProgress * 100f
                    )
                }
            }
            runCatching {
                repository.updateReaderEngineOverride(epubUri, if (enabled) 1 else 0)
            }
            if (enabled) {
                // Resume from the last locator only if it belongs to the
                // chapter native reading reached; otherwise the canvas
                // falls back to initialChapterIndex (current chapter).
                initialReadiumLocatorJson = readiumLocatorJson
                    ?.takeIf { readiumChapterIndex == nativeChapter }
                readiumChapterIndex = nativeChapter
                readiumProgression = nativeProgress
                readiumLocatorEmitted = false
                readerEngineOverride = 1
            } else {
                readerEngineOverride = 0
                loadNativeChapterAt(readiumChapterIndex)
            }
            readerEngineOverrideLoaded = true
        }
    }

    // Canvas error fallback: pin this book to Native and show it at the
    // chapter Readium had reached.
    fun fallbackToNativeFromReadium() {
        activeSelection = null
        isAutoScrolling = false
        val flushLocator = readiumController.currentLocatorJson() ?: readiumLocatorJson
        val flushChapter = readiumChapterIndex
        val flushProgression = readiumProgression
        val flushEmitted = readiumLocatorEmitted
        scope.launch {
            if (flushEmitted && !flushLocator.isNullOrBlank()) {
                runCatching {
                    repository.updateLocalEpubReaderPosition(
                        uri = epubUri,
                        chapterIndex = flushChapter,
                        blockIndex = 0,
                        scrollOffsetPx = 0,
                        progressPercent = flushProgression * 100f,
                        locatorJson = flushLocator
                    )
                }
            }
            runCatching { repository.updateReaderEngineOverride(epubUri, 0) }
        }
        readerEngineOverride = 0
        readerEngineOverrideLoaded = true
        loadNativeChapterAt(readiumChapterIndex)
    }

    // Readium image tap: href is the raw img src; resolve by basename
    // against the session illustrations and open the existing viewer.
    fun openReadiumIllustrationHref(href: String) {
        val base = href.substringBefore('#').substringBefore('?')
            .substringAfterLast('/').lowercase()
        val decodedBase = runCatching { Uri.decode(base) }.getOrDefault(base)
        fun findIn(list: List<EpubIllustration>): EpubIllustration? =
            list.firstOrNull { ill ->
                listOf(
                    ill.fileName,
                    ill.resolvedZipHref.substringAfterLast('/'),
                    ill.filePath.substringAfterLast('/')
                ).any { candidate ->
                    candidate.lowercase() == decodedBase ||
                        runCatching { Uri.decode(candidate) }.getOrDefault(candidate)
                            .lowercase() == decodedBase
                }
            }
        // Cold Readium open: illustrationsFlow is only populated once the
        // background buildSearchAndStatsIndex finishes (or from its disk
        // cache), so an early image tap can hit an empty list even though
        // discovery is already running. Fall back to the session snapshot,
        // then await/trigger discovery (indexMutex makes this join the
        // in-flight build instead of duplicating it) and retry once.
        val immediate = findIn(illustrations)
            ?: session?.getCurrentIllustrationsSnapshot()?.let(::findIn)
        scope.launch {
            val illus = immediate ?: run {
                val s = session
                if (s != null) {
                    runCatching { s.buildSearchAndStatsIndex() }
                    findIn(s.getCurrentIllustrationsSnapshot())
                        ?: findIn(s.illustrationsFlow.value)
                } else {
                    null
                }
            }
            if (illus == null) {
                Toast.makeText(context, "Illustration not found", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val path = session?.ensureIllustrationFile(illus)
                ?: illus.filePath.takeIf { it.isNotBlank() }
            if (!path.isNullOrBlank()) {
                viewerIllustrationPath = path
            } else {
                Toast.makeText(context, "Illustration not found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun toggleBookmarkAtCurrentPosition() {
        if (readiumEnabled) {
            val chIdx = readiumChapterIndex
            val curLocator = readiumController.currentLocatorJson()
                ?: readiumLocatorJson
            val (curHref, curProg) = locatorHrefAndProgression(curLocator)
            val existing = bookmarks.firstOrNull { bm ->
                val (bmHref, bmProg) = locatorHrefAndProgression(bm.locatorJson)
                ReadiumParityLogic.bookmarkMatches(
                    bmHref, bmProg, bm.locatorJson, curHref, curProg, curLocator)
            }
            scope.launch {
                if (existing != null) {
                    repository.deleteReaderBookmarkById(existing.id)
                    Toast.makeText(context, "Bookmark removed", Toast.LENGTH_SHORT).show()
                } else {
                    val title = session?.chapters?.getOrNull(chIdx)?.title
                        ?: currentChapter?.title.orEmpty()
                    val snippet = readiumController.currentLocatorText()
                        ?.replace(Regex("\\s+"), " ")?.trim()?.take(280)
                        ?.takeIf { it.isNotBlank() } ?: title
                    repository.insertReaderBookmark(
                        ReaderBookmarkEntity(
                            epubUri = epubUri,
                            mediaId = mediaId.takeIf { it > 0L },
                            chapterIndex = chIdx,
                            blockIndex = ReadiumParityLogic
                                .blockIndexForProgression(
                                    readiumController.chapterProgression,
                                    currentChapter?.blocks?.size ?: 0),
                            scrollOffsetPx = 0,
                            progressPercent = readiumProgression,
                            chapterTitle = title,
                            snippet = snippet,
                            locatorJson = curLocator
                        )
                    )
                    Toast.makeText(context, "Bookmarked", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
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

    fun handleReadiumFootnoteHref(href: String, label: String) {
        val s = session ?: return
        scope.launch {
            when (val target = s.resolveHrefToTarget(readiumChapterIndex, href)) {
                is EpubLinkTarget.Footnote -> activeFootnotePopup =
                    FootnotePopupState(
                        label = label.ifBlank { target.id },
                        bodyText = target.text,
                        anchorOffset = null,
                        targetChapterIndex = target.targetChapterIndex,
                        targetAnchorId = target.targetAnchorId
                    )
                is EpubLinkTarget.InternalChapter -> {
                    // Single goHref (anchor-exact); navigateToChapter here
                    // would fire a second nav.go() to chapter top first.
                    recordCurrentPositionInHistory()
                    activeSelection = null
                    currentChapterIndex = target.chapterIndex
                    readiumChapterIndex = target.chapterIndex
                    readiumController.goHref(href)
                    scope.launch {
                        val loaded = withContext(Dispatchers.IO) {
                            s.loadChapter(target.chapterIndex)
                        }
                        if (currentChapterIndex == target.chapterIndex) {
                            currentChapter = loaded
                        }
                    }
                }
                is EpubLinkTarget.ExternalUrl -> runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
                }
                null -> {
                    // Unresolved footnote: still record + jump by href.
                    recordCurrentPositionInHistory()
                    readiumController.goHref(href)
                }
            }
        }
    }

    // TTS follow in Readium: segment change -> progression locator +
    // sentence decoration. Interim over publication.content() (experimental,
    // unverified element API); native chapter text is the source.
    LaunchedEffect(
        readiumEnabled, ttsState.isActive,
        ttsState.currentSegment?.index, currentChapter
    ) {
        if (!readiumEnabled) return@LaunchedEffect
        if (!ttsState.isActive) {
            // Clear the sentence decoration on stop, else the last
            // spoken sentence stays highlighted forever.
            readiumController.applyTtsDecoration(null, 0)
            return@LaunchedEffect
        }
        val seg = ttsState.currentSegment ?: return@LaunchedEffect
        val ch = currentChapter ?: return@LaunchedEffect
        val blockTexts = ch.blocks.map { b ->
            ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
        }
        val chapterChars = blockTexts.sumOf { it.length + 1 }.coerceAtLeast(1)
        val segChar = blockTexts.take(seg.blockIndex)
            .sumOf { it.length + 1 } + seg.startOffsetInBlock
        val prog = ReadiumParityLogic.progressionForChar(segChar, chapterChars)
        if (kotlin.math.abs(prog - readiumController.chapterProgression) > 0.05 ||
            readiumChapterIndex != currentChapterIndex) {
            readiumController.goChapterProgression(currentChapterIndex, prog)
        }
        val ctx = ReadiumParityLogic.textContext(
            blockTexts.joinToString("\n"), seg.displayText)
        // Locator built inside the controller from readingOrder (session
        // hrefs can differ in OPF prefix and fail to paint).
        readiumController.applyTtsDecoration(
            currentChapterIndex, prog, ctx.before, ctx.highlight, ctx.after,
            liveReaderSettings.ttsHighlightColorArgb)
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

            session != null && currentChapter != null &&
                looksLikeEpub && !readerEngineOverrideLoaded -> {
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
                    onLinkClick = { href, label, anchor -> handleLinkClick(href, label, anchor) },
                    onToggleBookmark = { toggleBookmarkAtCurrentPosition() },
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
                    showReadiumSwitch = looksLikeEpub,
                    readiumController = readiumController,
                    readiumInitialLocatorJson = initialReadiumLocatorJson,
                    onReadiumLocatorChanged = { progression, chapterIndex, locatorJson ->
                        readiumProgression = progression
                        readiumChapterIndex = chapterIndex
                        if (locatorJson.isNotBlank()) readiumLocatorJson = locatorJson
                        readiumLocatorEmitted = true
                        // Chrome title / prev-next follow the locator chapter.
                        // Index only: no native chapter load is keyed on it,
                        // so this cannot loop into the native canvas.
                        if (currentChapterIndex != chapterIndex) {
                            currentChapterIndex = chapterIndex
                        }
                    },
                    onToggleReadiumEngine = { setReadiumEngineEnabled(it) },
                    onReadiumFallbackToNative = { fallbackToNativeFromReadium() },
                    onOpenReadiumIllustrationHref = { openReadiumIllustrationHref(it) },
                    readiumChapterIndex = readiumChapterIndex,
                    readiumChapterProgression = {
                        readiumController.chapterProgression
                    },
                    onReadiumFootnoteHref = { href, label ->
                        handleReadiumFootnoteHref(href, label)
                    },
                    onRestoreHistoryEntry = { entry ->
                        val restored = entry.locatorJson
                            ?.takeIf { it.isNotBlank() && readiumEnabled }
                            ?.let { readiumController.goLocatorJson(it) } == true
                        if (!restored) {
                            navigateToChapter(
                                entry.chapterIndex, entry.blockIndex,
                                entry.scrollOffsetPx, false)
                        } else {
                            currentChapterIndex = entry.chapterIndex
                            readiumChapterIndex = entry.chapterIndex
                        }
                    }
                )
            }
        }
    }
}
