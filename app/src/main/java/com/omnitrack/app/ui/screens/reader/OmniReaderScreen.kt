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
import androidx.compose.runtime.produceState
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
    onOpenReaderSettings: () -> Unit = {},
    onOpenBackupImport: () -> Unit = {}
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

    var activeEpubUri by remember(epubUri) { mutableStateOf(epubUri) }

    val bookmarks by repository.observeReaderBookmarks(activeEpubUri).collectAsState(initial = emptyList())
    val highlights by repository.observeReaderHighlights(activeEpubUri).collectAsState(initial = emptyList())
    val sessions by repository.observeReaderSessions(activeEpubUri).collectAsState(initial = emptyList())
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
    var externalHudNotice by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var externalHudNoticeNonce by remember { mutableIntStateOf(0) }
    var continuousLeadingOffset by remember { mutableIntStateOf(0) }
    var continuousResetNonce by remember { mutableIntStateOf(0) }
    var pendingBlockScrollIndex by remember { mutableIntStateOf(-1) }
    var pendingBlockScrollOffset by remember { mutableIntStateOf(0) }
    var pendingScrollToBottom by remember { mutableStateOf(false) }
    var scrollTriggerNonce by remember { mutableIntStateOf(0) }

    val ui = remember { OmniReaderOverlayUiState() }
    val selectionRegistry = remember { ReaderSelectionLayoutRegistry() }
    val swipeOffsetX = remember { Animatable(0f) }
    val swipeAlpha = remember { Animatable(1f) }
    val chapterSearchHitsCache = remember { HashMap<String, List<com.omnitrack.app.data.reader.LocatedAnnotation>>() }
    var lastSearchCacheKey by remember { mutableStateOf("") }
    LaunchedEffect(ui.activeJumpSession?.query, ui.activeJumpSession?.caseSensitive, ui.activeJumpSession?.wholeWord) {
        val nextKey = "${ui.activeJumpSession?.query.orEmpty()}|${ui.activeJumpSession?.caseSensitive}|${ui.activeJumpSession?.wholeWord}"
        if (nextKey != lastSearchCacheKey) {
            chapterSearchHitsCache.clear()
            lastSearchCacheKey = nextKey
        }
    }
    var canvasRootTopY by remember { mutableFloatStateOf(0f) }
    var canvasHeightPx by remember { mutableFloatStateOf(0f) }
    var positionHistory by remember { mutableStateOf<List<ReaderPositionJumpPoint>>(emptyList()) }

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
    val ttsController = remember(activeEpubUri) {
        ReaderTtsController(context) { ttsOnChapterFinishedRef.get().invoke() }
    }
    DisposableEffect(ttsController) {
        onDispose { ttsController.release() }
    }
    val ttsState by ttsController.uiState.collectAsState()
    LaunchedEffect(ttsState.isActive) {
        if (!ttsState.isActive) {
            ui.showTtsControls = false
            ui.isTtsScreenLocked = false
        }
    }

    // Readium (Build 1) engine state, held in OmniReaderReadiumBridge.kt.
    val readiumState = rememberOmniReaderReadiumState(
        epubUri = activeEpubUri,
        repository = repository,
        liveReaderSettings = liveReaderSettings,
        ttsState = ttsState,
        showTtsControls = ui.showTtsControls && !ui.isTtsScreenLocked,
        currentChapter = currentChapter,
        currentChapterIndex = currentChapterIndex,
        compiledReplaceRules = compiledReplaceRules
    )
    val readiumEnabled = readiumState.isEnabled(liveReaderSettings.useReadiumBetaEngine)
    LaunchedEffect(session?.displayFileName, activeEpubUri) {
        val detected = com.omnitrack.app.data.reader.TextBookFormat.detectFromNameOrUri(
            session?.displayFileName,
            activeEpubUri
        )
        if (detected != null) {
            readiumState.looksLikeEpub = detected.isEpub
        }
    }

    val locateEpubLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val newUriStr = pickedUri.toString()
        scope.launch {
            val pickedName = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(
                        pickedUri,
                        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                        null, null, null
                    )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull()
            }
            withContext(Dispatchers.IO) {
                runCatching {
                    repository.relinkSingleEpubUri(
                        oldUri = activeEpubUri,
                        newUri = newUriStr,
                        mediaId = mediaId,
                        newFileName = pickedName
                    )
                }
            }
            activeEpubUri = newUriStr
            Toast.makeText(context, "EPUB relinked", Toast.LENGTH_SHORT).show()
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
                currentChapterIndex, listState, bookIndex,
                continuousLeadingOffset = continuousLeadingOffset
            )
        }
    }

    // Native chapter load at an exact block index, bypassing the Readium branch in
    // navigateToChapter. Used when leaving Readium (toggle off / fallback),
    // where the captured readiumEnabled may still read true.
    fun loadNativeChapterAt(targetIdx: Int, targetBlockIdx: Int = 0) {
        performLoadNativeChapterAt(
            scope = scope,
            session = session,
            listState = listState,
            targetIdx = targetIdx,
            targetBlockIdx = targetBlockIdx,
            continuousScrollEnabled = liveReaderSettings.continuousChapterScroll,
            onClearSelection = { ui.activeSelection = null },
            onApplyLoaded = { safeIdx, loaded, safeBlk ->
                continuousResetNonce++
                continuousLeadingOffset = 0
                currentChapterIndex = safeIdx
                currentChapter = loaded
                pendingScrollToBottom = false
                pendingBlockScrollIndex = safeBlk
                pendingBlockScrollOffset = 0
                scrollTriggerNonce++
            }
        )
    }

    fun navigateToChapter(
        targetIdx: Int,
        blockIdx: Int = 0,
        scrollOffsetPx: Int = 0,
        scrollToBottom: Boolean = false
    ) {
        performNavigateToChapter(
            scope = scope,
            session = session,
            readiumEnabled = readiumEnabled,
            readiumState = readiumState,
            listState = listState,
            targetIdx = targetIdx,
            blockIdx = blockIdx,
            scrollOffsetPx = scrollOffsetPx,
            scrollToBottom = scrollToBottom,
            continuousScrollEnabled = liveReaderSettings.continuousChapterScroll && !readiumEnabled,
            currentChapterIndexProvider = { currentChapterIndex },
            onClearSelection = { ui.activeSelection = null },
            onSetChapterIndex = { currentChapterIndex = it },
            onSetChapter = { currentChapter = it },
            onApplyNativeLoaded = { safeIdx, loaded, destBlk, toBottom ->
                continuousResetNonce++
                continuousLeadingOffset = 0
                currentChapterIndex = safeIdx
                currentChapter = loaded
                sessionWordsVisited += loaded.wordCount
                val stayInChapterBounds = toBottom && liveReaderSettings.continuousChapterScroll
                pendingScrollToBottom = toBottom && !stayInChapterBounds
                pendingBlockScrollIndex = destBlk
                pendingBlockScrollOffset = if (toBottom && !stayInChapterBounds) 100_000 else scrollOffsetPx.coerceAtLeast(0)
                scrollTriggerNonce++
            }
        )
    }

    fun navigateToTocNode(node: EpubTocNode) {
        performNavigateToTocNode(
            scope = scope,
            session = session,
            readiumEnabled = readiumEnabled,
            readiumState = readiumState,
            listState = listState,
            node = node,
            continuousScrollEnabled = liveReaderSettings.continuousChapterScroll && !readiumEnabled,
            currentChapterIndexProvider = { currentChapterIndex },
            onCancelActiveJump = { ui.activeJumpJob?.cancel() },
            onSetActiveJumpJob = { ui.activeJumpJob = it },
            onClearSelection = { ui.activeSelection = null },
            onSetChapterIndex = { currentChapterIndex = it },
            onSetChapter = { currentChapter = it },
            onApplyNativeTocLoaded = { safeIdx, loaded, safeDest ->
                continuousResetNonce++
                continuousLeadingOffset = 0
                currentChapterIndex = safeIdx
                currentChapter = loaded
                sessionWordsVisited += loaded.wordCount
                pendingScrollToBottom = false
                pendingBlockScrollIndex = safeDest
                pendingBlockScrollOffset = 0
                scrollTriggerNonce++
            }
        )
    }

    fun jumpToAnnotationAndRepair(
        chapterIdx: Int,
        blockIdx: Int,
        matchText: String,
        scrollOffsetPx: Int = 0,
        locatorJson: String? = null,
        isBookmarkJump: Boolean = false,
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
        ui.activeSelection = null
        ui.activeJumpJob?.cancel()
        if (isBookmarkJump) ui.flashJumpBlock = null
        ui.activeJumpJob = performNativeAnnotationJumpAndRepair(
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
            continuousLeadingOffset = continuousLeadingOffset,
            locatorJson = locatorJson,
            compiledReplaceRules = compiledReplaceRules,
            isBookmarkJump = isBookmarkJump,
            onFlashJumpBlock = { ui.flashJumpBlock = it },
            onApplyLoadedChapter = { chIdx, loaded, destBlk, destOffsetPx ->
                continuousResetNonce++
                continuousLeadingOffset = 0
                currentChapterIndex = chIdx
                currentChapter = loaded
                pendingScrollToBottom = false
                pendingBlockScrollIndex = destBlk
                pendingBlockScrollOffset = destOffsetPx
                scrollTriggerNonce++
            },
            onFallbackNavigate = { base, blk, offPx ->
                navigateToChapter(base, blk, offPx)
            },
            onRepair = onRepair
        )
    }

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
    val customFontVersion by com.omnitrack.app.data.reader.CustomFontFolderLoader.changeVersion.collectAsState()
    val customFontsState by produceState(
        initialValue = com.omnitrack.app.data.reader.CustomFontFolderLoader.getCachedFonts(
            liveReaderSettings.customFontFolderUri,
            liveReaderSettings.hiddenCustomFontFamilies
        ),
        key1 = liveReaderSettings.customFontFolderUri,
        key2 = liveReaderSettings.hiddenCustomFontFamilies,
        key3 = customFontVersion
    ) {
        value = com.omnitrack.app.data.reader.CustomFontFolderLoader.loadCustomFontsFromFolder(
            context = context,
            folderUriStr = liveReaderSettings.customFontFolderUri,
            hiddenFamilies = liveReaderSettings.hiddenCustomFontFamilies
        )
    }
    // Offload embedded & custom font File.exists()/length() checks onto Dispatchers.IO so composition
    // causes zero StrictMode DiskReadViolations on the main thread.
    val fontRegistry by produceState(
        initialValue = quickFallbackFontRegistry,
        key1 = session?.embeddedFonts,
        key2 = liveReaderSettings.overrideFontName,
        key3 = liveReaderSettings.useEmbeddedFonts to customFontsState
    ) {
        val embedded = session?.embeddedFonts.orEmpty()
        val hasEmbedded = liveReaderSettings.useEmbeddedFonts && embedded.isNotEmpty()
        val hasCustom = customFontsState.isNotEmpty()
        if (!hasEmbedded && !hasCustom) {
            value = quickFallbackFontRegistry
        } else {
            value = withContext(Dispatchers.IO) {
                ReaderFontRegistry.build(
                    embeddedFonts = embedded,
                    overrideFontName = liveReaderSettings.overrideFontName,
                    useEmbeddedFonts = liveReaderSettings.useEmbeddedFonts,
                    customFonts = customFontsState
                )
            }
        }
    }
    val bodyFontFamily = fontRegistry.primaryBodyFont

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
            ui.pendingTtsAutoContinue = true
            navigateToChapter(currentChapterIndex + 1, 0)
        } else {
            ttsController.stop()
        }
    }

    // Unified Back navigation: overlays -> lock toast -> 2-step Read Aloud pause/stop -> reader history
    OmniReaderScreenBackBridge(
        context = context,
        ui = ui,
        readiumState = readiumState,
        hasPositionHistory = positionHistory.isNotEmpty(),
        ttsState = ttsState,
        ttsController = ttsController
    )
    LaunchedEffect(currentChapter, compiledReplaceRules, compiledTtsFilters) {
        val ch = currentChapter ?: return@LaunchedEffect
        val autoCont = ui.pendingTtsAutoContinue
        ui.pendingTtsAutoContinue = false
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
        continuousLeadingOffset,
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
                val activeBlk = (listState.firstVisibleItemIndex - continuousLeadingOffset).coerceAtLeast(0)
                val activeScrollOffset = listState.firstVisibleItemScrollOffset
                bookmarks.any {
                    it.matchesNativePosition(
                        currentChapterIndex = currentChapterIndex,
                        activeBlockIndex = activeBlk,
                        scrollOffsetPx = activeScrollOffset
                    )
                }
            }
        }
    }

    val currentChapterBlockWeights = remember(currentChapter) {
        currentChapter?.let { com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBlockWeights(it.blocks) }
            ?: IntArray(0)
    }

    val overallProgressFraction by remember(
        session,
        currentChapter,
        currentChapterIndex,
        currentChapterBlockWeights,
        bookIndex,
        continuousLeadingOffset,
        readiumEnabled,
        readiumState.chapterIndex,
        readiumState.progression,
        readiumState.liveChapterProgression
    ) {
        derivedStateOf {
            val totalCh = session?.chapters?.size?.coerceAtLeast(1) ?: 1
            val wordCounts = bookIndex?.chapterWordCounts
            if (readiumEnabled) {
                val liveChFrac = readiumState.liveChapterProgression
                    .takeIf { it.isFinite() && it >= 0.0 }
                    ?.toFloat()
                    ?: readiumState.controller.chapterProgression.toFloat()
                com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBookProgressFraction(
                    chapterIndex = readiumState.chapterIndex,
                    chapterFraction = liveChFrac,
                    chapterWordCounts = wordCounts,
                    totalChapters = totalCh,
                    fallbackBookFraction = readiumState.progression.coerceIn(0f, 1f)
                )
            } else {
                val chFrac = computeNativeLazyListChapterFraction(
                    listState = listState,
                    leadingOffset = continuousLeadingOffset,
                    blockWeights = currentChapterBlockWeights
                )
                com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBookProgressFraction(
                    chapterIndex = currentChapterIndex,
                    chapterFraction = chFrac,
                    chapterWordCounts = wordCounts,
                    totalChapters = totalCh
                )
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
        epubUri = activeEpubUri,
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
        showSearch = ui.showSearch,
        bookmarks = bookmarks,
        highlights = highlights,
        liveReaderSettings = liveReaderSettings,
        compiledReplaceRules = compiledReplaceRules,
        selectionRegistry = selectionRegistry,
        flashJumpBlock = ui.flashJumpBlock,
        onClearFlashJumpBlock = { ui.flashJumpBlock = null },
        activeSelection = ui.activeSelection,
        onActiveSelectionChange = { ui.activeSelection = it },
        activeNotePopup = ui.activeNotePopup,
        onClearNotePopup = { ui.activeNotePopup = null },
        activeFootnotePopup = ui.activeFootnotePopup,
        onClearFootnotePopup = { ui.activeFootnotePopup = null },
        isDraggingSelectionHandle = ui.isDraggingSelectionHandle,
        isLongPressDraggingSelection = ui.isLongPressDraggingSelection,
        longPressDragRootPos = ui.longPressDragRootPos,
        ttsScrubEdgeRootPos = ui.ttsScrubEdgeRootPos,
        ttsController = ttsController,
        canvasRootTopY = canvasRootTopY,
        canvasHeightPx = canvasHeightPx,
        isAutoScrolling = ui.isAutoScrolling,
        onIsAutoScrollingChange = { ui.isAutoScrolling = it },
        onShowRsvpOverlayChange = { ui.showRsvpOverlay = it },
        rollingBlindFractionProvider = { ui.rollingBlindFraction },
        onRollingBlindFractionChange = { ui.rollingBlindFraction = it },
        onNavigateToNextChapter = { navigateToChapter(currentChapterIndex + 1, 0) },
        readiumEnabled = readiumEnabled,
        continuousLeadingOffsetProvider = { continuousLeadingOffset },
        onAudiobookInitialSyncApplied = { targetCh, targetFrac, targetHref ->
            if (!readiumState.locatorEmitted && targetHref.isNotBlank()) {
                val synth = runCatching {
                    org.json.JSONObject()
                        .put("href", targetHref)
                        .put("type", "application/xhtml+xml")
                        .put("locations", org.json.JSONObject().put("progression", targetFrac.toDouble()))
                        .toString()
                }.getOrNull()
                if (synth != null) readiumState.initialLocatorJson = synth
            }
            readiumState.pendingAudiobookReadiumSync = targetCh to targetFrac.toDouble()
            externalHudNoticeNonce++
            externalHudNotice = "Synced to audiobook · Ch. ${targetCh + 1}" to externalHudNoticeNonce
        }
    )

    val chapterSwitchNestedScroll = rememberChapterSwitchNestedScroll(
        densityLocal = densityLocal,
        listState = listState,
        haptic = haptic,
        boundaryPullRef = boundaryPullRef,
        liveReaderSettings = liveReaderSettings,
        session = session,
        currentChapterIndex = currentChapterIndex,
        activeSelection = ui.activeSelection,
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
        val cinematicCoverModel = resolveReaderCinematicCoverModel(mediaItem, session?.coverPath)
        if (liveReaderSettings.useCinematicReaderBackground && cinematicCoverModel != null) {
            ReaderCinematicBackdrop(coverModel = cinematicCoverModel) { }
        }

        when {
            isLoading -> OmniReaderLoadingState()

            loadError != null -> OmniReaderLoadErrorState(
                loadError = loadError.orEmpty(),
                onLocateEpub = { locateEpubLauncher.launch(arrayOf("application/epub+zip", "*/*")) },
                onBack = onBack
            )

            session != null && currentChapter != null &&
                readiumState.looksLikeEpub && !readiumState.readerEngineOverrideLoaded -> {
                Box(
                    modifier = Modifier.fillMaxSize()
                        .background(effectiveCanvasBg)
                )
            }

            session != null && currentChapter != null -> {
                OmniReaderLoadedContent(
                    context = context,
                    scope = scope,
                    epubUri = activeEpubUri,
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
                    fontRegistry = fontRegistry,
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
                    activeSelection = ui.activeSelection,
                    onActiveSelectionChange = { ui.activeSelection = it },
                    hideSelectionToolbar = ui.isDraggingSelectionHandle || ui.isLongPressDraggingSelection,
                    onLongPressDragStateChange = { dragging, rootPos ->
                        ui.isLongPressDraggingSelection = dragging
                        ui.longPressDragRootPos = rootPos
                    },
                    onDraggingSelectionHandleChange = { ui.isDraggingSelectionHandle = it },
                    activeNotePopup = ui.activeNotePopup,
                    onActiveNotePopupChange = { ui.activeNotePopup = it },
                    editingNoteHighlight = ui.editingNoteHighlight,
                    onEditingNoteHighlightChange = { ui.editingNoteHighlight = it },
                    activeFootnotePopup = ui.activeFootnotePopup,
                    onActiveFootnotePopupChange = { ui.activeFootnotePopup = it },
                    showPositionHistoryPopup = ui.showPositionHistoryPopup,
                    onShowPositionHistoryPopupChange = { ui.showPositionHistoryPopup = it },
                    showOverlay = ui.showOverlay,
                    onShowOverlayChange = { ui.showOverlay = it },
                    showTopOverflowMenu = ui.showTopOverflowMenu,
                    onShowTopOverflowMenuChange = { ui.showTopOverflowMenu = it },
                    showBookInfo = ui.showBookInfo,
                    onShowBookInfoChange = { ui.showBookInfo = it },
                    navOverlayInitialTab = ui.navOverlayInitialTab,
                    onNavOverlayInitialTabChange = { ui.navOverlayInitialTab = it },
                    showSearch = ui.showSearch,
                    onShowSearchChange = { ui.showSearch = it },
                    searchInitialQuery = ui.searchInitialQuery,
                    onSearchInitialQueryChange = { ui.searchInitialQuery = it },
                    showNameReplacement = ui.showNameReplacement,
                    onShowNameReplacementChange = { ui.showNameReplacement = it },
                    showTypographySheet = ui.showTypographySheet,
                    onShowTypographySheetChange = { ui.showTypographySheet = it },
                    showAutoScrollSheet = ui.showAutoScrollSheet,
                    onShowAutoScrollSheetChange = { ui.showAutoScrollSheet = it },
                    isAutoScrolling = ui.isAutoScrolling,
                    onIsAutoScrollingChange = { ui.isAutoScrolling = it },
                    showRsvpOverlay = ui.showRsvpOverlay,
                    onShowRsvpOverlayChange = { ui.showRsvpOverlay = it },
                    rollingBlindFraction = ui.rollingBlindFraction,
                    viewerIllustrationPath = ui.viewerIllustrationPath,
                    onViewerIllustrationPathChange = { ui.viewerIllustrationPath = it },
                    viewerNoteImagePath = ui.viewerNoteImagePath,
                    onViewerNoteImagePathChange = { ui.viewerNoteImagePath = it },
                    activeJumpSession = ui.activeJumpSession,
                    activeJumpSessionProvider = { ui.activeJumpSession },
                    onActiveJumpSessionChange = { ui.activeJumpSession = it },
                    activeJumpJobProvider = { ui.activeJumpJob },
                    onActiveJumpJobChange = { ui.activeJumpJob = it },
                    chapterSearchHitsCache = chapterSearchHitsCache,
                    flashJumpBlock = ui.flashJumpBlock,
                    onFlashJumpBlock = { ui.flashJumpBlock = it },
                    pinchHudFontSize = ui.pinchHudFontSize,
                    onPinchHudFontSizeChange = { ui.pinchHudFontSize = it },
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
                        continuousResetNonce++
                        continuousLeadingOffset = 0
                        currentChapterIndex = chIdx
                        currentChapter = loaded
                        pendingScrollToBottom = false
                        if (liveReaderSettings.continuousChapterScroll && !readiumEnabled) {
                            pendingBlockScrollIndex = safeDest
                            pendingBlockScrollOffset = if (safeDest > 0) centeredScrollOffsetForList(listState) else 0
                            scrollTriggerNonce++
                        } else {
                            listState.requestScrollToItem(safeDest, 0)
                            pendingBlockScrollIndex = -1
                            pendingBlockScrollOffset = 0
                        }
                    },
                    onPromoteContinuousChapter = { loaded, rawItemIdx, scrollOffsetPx ->
                        // Never allow a silent continuous-scroll promotion to cancel or overwrite
                        // an in-flight programmatic chapter/TOC/annotation jump!
                        if (pendingBlockScrollIndex >= 0) return@OmniReaderLoadedContent
                        // rawItemIdx < 0 means silent in-window chapter update during continuous scroll
                        // — NEVER call requestScrollToItem so 120Hz fling velocity continues uninterrupted!
                        if (rawItemIdx >= 0) {
                            listState.requestScrollToItem(rawItemIdx.coerceAtLeast(0), scrollOffsetPx.coerceAtLeast(0))
                        }
                        currentChapterIndex = loaded.chapterIndex
                        currentChapter = loaded
                        sessionWordsVisited += loaded.wordCount
                    },
                    continuousLeadingOffset = continuousLeadingOffset,
                    onContinuousLeadingOffsetChange = { continuousLeadingOffset = it },
                    continuousResetNonce = continuousResetNonce,
                    hasPendingJumpScroll = pendingBlockScrollIndex >= 0,
                    onScrubTargetChapterLoaded = { targetCh, targetBlk, loaded ->
                        continuousResetNonce++
                        continuousLeadingOffset = 0
                        currentChapterIndex = targetCh
                        currentChapter = loaded
                        pendingScrollToBottom = false
                        pendingBlockScrollIndex = targetBlk
                        pendingBlockScrollOffset = if (targetBlk > 0) centeredScrollOffsetForList(listState) else 0
                        scrollTriggerNonce++
                    },
                    onNavigateToChapter = { targetIdx, blkIdx, offPx, toBottom ->
                        navigateToChapter(targetIdx, blkIdx, offPx, toBottom)
                    },
                    onNavigateToTocNode = { node -> navigateToTocNode(node) },
                    onJumpToAnnotationAndRepair = { chIdx, blkIdx, matchText, offPx, locJson, isBm, onRepair ->
                        jumpToAnnotationAndRepair(chIdx, blkIdx, matchText, offPx, locJson, isBm, onRepair)
                    },
                    onRecordCurrentPositionInHistory = { recordCurrentPositionInHistory() },
                    onLinkClick = { href, label, anchor ->
                        handleNativeLinkClick(
                            context, scope, session, currentChapterIndex,
                            href, label, anchor,
                            { recordCurrentPositionInHistory() },
                            { ch, blk -> navigateToChapter(ch, blk) },
                            { ui.activeFootnotePopup = it }
                        )
                    },
                    onLinkClickInChapter = { fromChIdx, href, label, anchor ->
                        handleNativeLinkClick(
                            context, scope, session, fromChIdx,
                            href, label, anchor,
                            { recordCurrentPositionInHistory() },
                            { ch, blk -> navigateToChapter(ch, blk) },
                            { ui.activeFootnotePopup = it }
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
                                context, scope, repository, activeEpubUri, mediaId,
                                currentChapter, currentChapterIndex, listState,
                                overallProgressFraction, bookmarks,
                                continuousLeadingOffset = continuousLeadingOffset
                            )
                        }
                    },
                    onOpenDetails = onOpenDetails,
                    onOpenReaderSettings = onOpenReaderSettings,
                    onOpenBackupImport = onOpenBackupImport,
                    externalHudNotice = externalHudNotice,
                    isReaderPositionSettled = !isLoading && (!readiumEnabled || (readiumState.locatorEmitted && readiumState.pendingAudiobookReadiumSync == null)),
                    onPickCustomFontFolder = { customFontFolderLauncher.launch(null) },
                    onBack = onBack,
                    ttsController = ttsController,
                    ttsState = ttsState,
                    showTtsControls = ui.showTtsControls,
                    onShowTtsControlsChange = { ui.showTtsControls = it },
                    isTtsScreenLocked = ui.isTtsScreenLocked,
                    onIsTtsScreenLockedChange = { ui.isTtsScreenLocked = it },
                    isTtsFingerScrubbing = ui.isTtsFingerScrubbing,
                    onIsTtsFingerScrubbingChange = { ui.isTtsFingerScrubbing = it },
                    onTtsScrubEdgePosChange = { ui.ttsScrubEdgeRootPos = it },
                    showTtsVoicePicker = ui.showTtsVoicePicker,
                    onShowTtsVoicePickerChange = { ui.showTtsVoicePicker = it },
                    showTtsOptions = ui.showTtsOptions,
                    onShowTtsOptionsChange = { ui.showTtsOptions = it },
                    showTtsCharFilters = ui.showTtsCharFilters,
                    onShowTtsCharFiltersChange = { ui.showTtsCharFilters = it },
                    showTtsConfirmDialog = ui.showTtsConfirmDialog,
                    onShowTtsConfirmDialogChange = { ui.showTtsConfirmDialog = it },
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
                        readiumState.setEngineEnabled(
                            enabled = enabled,
                            wasReadium = readiumEnabled,
                            scope = scope,
                            repository = repository,
                            session = session,
                            currentChapter = currentChapter,
                            compiledReplaceRules = compiledReplaceRules,
                            nativeChapter = currentChapterIndex,
                            nativeBlock = (listState.firstVisibleItemIndex - continuousLeadingOffset).coerceAtLeast(0),
                            nativeOffset = listState.firstVisibleItemScrollOffset,
                            nativeProgress = overallProgressFraction,
                            onClearSelection = { ui.activeSelection = null },
                            onStopAutoScroll = { ui.isAutoScrolling = false },
                            onLoadNativeChapter = { chIdx, blkIdx -> loadNativeChapterAt(chIdx, blkIdx) },
                            onCommitEngineSettings = {
                                liveReaderSettings = updatedSettings
                                scope.launch { prefManager.setReaderThemeSettings(updatedSettings) }
                            }
                        )
                    },
                    onReadiumFallbackToNative = {
                        readiumState.fallbackToNative(
                            scope, repository,
                            { ui.activeSelection = null },
                            { ui.isAutoScrolling = false },
                            { loadNativeChapterAt(it) }
                        )
                    },
                    onOpenReadiumIllustrationHref = { href ->
                        readiumState.openIllustrationHref(
                            context, scope, href, illustrations, session
                        ) { ui.viewerIllustrationPath = it }
                    },
                    readiumChapterIndex = readiumState.chapterIndex,
                    readiumChapterProgression = {
                        readiumState.liveChapterProgression.takeIf { it.isFinite() && it > 0.0 }
                            ?: readiumState.controller.chapterProgression
                    },
                    onReadiumFootnoteHref = { href, label ->
                        readiumState.handleFootnoteHref(
                            context, scope, session, href, label,
                            { currentChapterIndex },
                            { recordCurrentPositionInHistory() },
                            { ui.activeSelection = null },
                            { currentChapterIndex = it },
                            { currentChapter = it },
                            { ui.activeFootnotePopup = it }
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
