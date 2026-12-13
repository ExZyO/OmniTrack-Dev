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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubLinkTarget
import com.omnitrack.app.data.reader.EpubSessionOpener
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderTextReplacer
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LINK_NIGHT_BLUE = Color(0xFF6060E4)
private val NOTE_ACCENT_BAR = Color(0xFFC49A6C)

private data class SelectionTarget(
    val blockIndex: Int,
    val paragraphText: String,
    val existingHighlight: ReaderHighlightEntity? = null
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OmniReaderScreen(
    epubUri: String,
    mediaId: Long,
    onBack: () -> Unit,
    onOpenDetails: ((Long) -> Unit)? = null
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
        if (mediaId > 0L) repository.getMediaById(mediaId) else kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)

    var session by remember { mutableStateOf<EpubBookSession?>(null) }
    var currentChapter by remember { mutableStateOf<ParsedChapterContent?>(null) }
    var bookIndex by remember { mutableStateOf<EpubBookIndex?>(null) }
    var indexProgress by remember { mutableStateOf(0 to 0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var localEpubEntity by remember { mutableStateOf<LocalEpubFileEntity?>(null) }

    var currentChapterIndex by remember { mutableIntStateOf(0) }
    var pendingBlockScrollIndex by remember { mutableIntStateOf(-1) }
    var pendingBlockScrollOffset by remember { mutableIntStateOf(0) }

    // Overlay / submenu visibility states
    var showOverlay by remember { mutableStateOf(false) }
    var showTopOverflowMenu by remember { mutableStateOf(false) }
    var showBookInfo by remember { mutableStateOf(false) }
    var navOverlayInitialTab by remember { mutableStateOf<Int?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var showNameReplacement by remember { mutableStateOf(false) }
    var showTypographySheet by remember { mutableStateOf(false) }
    var showAutoScrollSheet by remember { mutableStateOf(false) }
    var viewerIllustrationPath by remember { mutableStateOf<String?>(null) }

    // Highlight, note, and footnote popups
    var selectionTargetBlock by remember { mutableStateOf<SelectionTarget?>(null) }
    var activeNotePopup by remember { mutableStateOf<ReaderHighlightEntity?>(null) }
    var activeFootnotePopup by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Auto-scroll runtime state
    var isAutoScrolling by remember { mutableStateOf(false) }
    var showRsvpOverlay by remember { mutableStateOf(false) }
    var rollingBlindFraction by remember { mutableFloatStateOf(0f) }

    // Step-by-step Back navigation: dismiss topmost open layer instead of exiting the EPUB
    val hasAnyOverlayOpen = viewerIllustrationPath != null ||
        showRsvpOverlay ||
        selectionTargetBlock != null ||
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

    BackHandler(enabled = hasAnyOverlayOpen) {
        when {
            viewerIllustrationPath != null -> viewerIllustrationPath = null
            showRsvpOverlay -> showRsvpOverlay = false
            selectionTargetBlock != null -> selectionTargetBlock = null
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
        }
    }

    // Session metrics
    val sessionStartedAtMs = remember { System.currentTimeMillis() }
    var sessionWordsVisited by remember { mutableIntStateOf(0) }
    var lastChapterSwitchMs by remember { mutableLongStateOf(0L) }

    val listState = rememberLazyListState()

    val customFontFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            scope.launch {
                val updated = liveReaderSettings.copy(customFontFolderUri = treeUri.toString())
                liveReaderSettings = updated
                prefManager.setReaderThemeSettings(updated)
            }
            Toast.makeText(context, "Custom font folder saved", Toast.LENGTH_SHORT).show()
        }
    }

    // Keep screen awake toggle
    DisposableEffect(liveReaderSettings.keepScreenAwake) {
        val window = (context as? Activity)?.window
        if (liveReaderSettings.keepScreenAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Open instant lazy EPUB session (< 150ms), auto-attach pending imported data, and restore saved position
    LaunchedEffect(epubUri) {
        isLoading = true
        loadError = null
        runCatching {
            val opened = EpubSessionOpener.openSession(context, epubUri)
            runCatching { repository.claimPendingReaderDataForBook(epubUri, opened.displayFileName) }
            val saved = repository.getLocalEpubByUri(epubUri)
            localEpubEntity = saved
            session = opened
            val savedChapter = (saved?.readerChapterIndex ?: 0).coerceIn(0, (opened.chapters.size - 1).coerceAtLeast(0))
            currentChapterIndex = savedChapter
            val loadedChapter = opened.loadChapter(savedChapter)
            currentChapter = loadedChapter
            sessionWordsVisited += loadedChapter.wordCount
            val savedBlock = (saved?.readerBlockIndex ?: 0).coerceIn(0, (loadedChapter.blocks.size - 1).coerceAtLeast(0))
            pendingBlockScrollIndex = savedBlock
            pendingBlockScrollOffset = saved?.readerScrollOffsetPx ?: 0
            isLoading = false

            // Prefetch adjacent chapters & build search/stats/illustration index in background
            launch(Dispatchers.IO) {
                opened.prefetchAdjacent(savedChapter)
                val idx = opened.buildSearchAndStatsIndex { done, total ->
                    indexProgress = done to total
                }
                bookIndex = idx
            }
        }.onFailure { err ->
            loadError = err.message ?: "Failed to open EPUB"
            isLoading = false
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

    // Apply pending block scroll when chapter changes
    LaunchedEffect(currentChapter, pendingBlockScrollIndex) {
        val ch = currentChapter ?: return@LaunchedEffect
        if (pendingBlockScrollIndex >= 0 && ch.blocks.isNotEmpty()) {
            val target = pendingBlockScrollIndex.coerceIn(0, ch.blocks.lastIndex)
            listState.scrollToItem(target, pendingBlockScrollOffset.coerceAtLeast(0))
            pendingBlockScrollIndex = -1
            pendingBlockScrollOffset = 0
        }
    }

    // Dismiss note popup automatically when user scrolls away
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            if (activeNotePopup != null) activeNotePopup = null
            if (selectionTargetBlock != null) selectionTargetBlock = null
        }
    }

    fun navigateToChapter(targetIdx: Int, blockIdx: Int = 0) {
        val s = session ?: return
        if (s.chapters.isEmpty()) return
        val safeIdx = targetIdx.coerceIn(0, s.chapters.lastIndex)
        scope.launch {
            val loaded = s.loadChapter(safeIdx)
            currentChapterIndex = safeIdx
            currentChapter = loaded
            sessionWordsVisited += loaded.wordCount
            pendingBlockScrollIndex = blockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            pendingBlockScrollOffset = 0
            launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
        }
    }

    // Persist position whenever scroll settles
    LaunchedEffect(
        currentChapterIndex,
        listState.firstVisibleItemIndex,
        listState.firstVisibleItemScrollOffset
    ) {
        val s = session ?: return@LaunchedEffect
        val ch = currentChapter ?: return@LaunchedEffect
        delay(650L)
        val totalCh = s.chapters.size.coerceAtLeast(1)
        val chFrac = if (ch.blocks.isNotEmpty()) {
            listState.firstVisibleItemIndex.toFloat() / ch.blocks.size.toFloat()
        } else 0f
        val overallPct = ((currentChapterIndex + chFrac) / totalCh.toFloat()).coerceIn(0f, 1f)
        runCatching {
            repository.updateLocalEpubReaderPosition(
                uri = epubUri,
                chapterIndex = currentChapterIndex,
                blockIndex = listState.firstVisibleItemIndex,
                scrollOffsetPx = listState.firstVisibleItemScrollOffset,
                progressPercent = overallPct * 100f
            )
        }
    }

    // Auto-scroll runtime loop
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
            when (mode) {
                AutoScrollMode.SCROLL_PIXEL -> {
                    val px = (0.4f + (speed / 100f) * 5.2f)
                    val consumed = listState.scrollBy(px)
                    if (abs(consumed) < 0.1f) {
                        val s = session
                        if (s != null && currentChapterIndex < s.chapters.lastIndex) {
                            navigateToChapter(currentChapterIndex + 1, 0)
                        } else {
                            isAutoScrolling = false
                        }
                    }
                    delay(16L)
                }
                AutoScrollMode.SCROLL_LINE -> {
                    val delayMs = (1600L - speed * 14L).coerceIn(180L, 1600L)
                    delay(delayMs)
                    val consumed = listState.scrollBy(56f)
                    if (abs(consumed) < 0.1f) {
                        val s = session
                        if (s != null && currentChapterIndex < s.chapters.lastIndex) {
                            navigateToChapter(currentChapterIndex + 1, 0)
                        } else {
                            isAutoScrolling = false
                        }
                    }
                }
                AutoScrollMode.SCROLL_PAGE -> {
                    val delayMs = (12000L - speed * 100L).coerceIn(1800L, 12000L)
                    delay(delayMs)
                    val viewport = listState.layoutInfo.viewportSize.height.coerceAtLeast(400)
                    val consumed = listState.scrollBy(viewport * 0.88f)
                    if (abs(consumed) < 0.1f) {
                        val s = session
                        if (s != null && currentChapterIndex < s.chapters.lastIndex) {
                            navigateToChapter(currentChapterIndex + 1, 0)
                        } else {
                            isAutoScrolling = false
                        }
                    }
                }
                AutoScrollMode.ROLLING_BLIND_PIXEL -> {
                    val step = (0.0008f + (speed / 100f) * 0.005f)
                    rollingBlindFraction += step
                    if (rollingBlindFraction >= 1f) {
                        rollingBlindFraction = 0f
                        val viewport = listState.layoutInfo.viewportSize.height.coerceAtLeast(400)
                        val consumed = listState.scrollBy(viewport * 0.9f)
                        if (abs(consumed) < 0.1f) {
                            val s = session
                            if (s != null && currentChapterIndex < s.chapters.lastIndex) {
                                navigateToChapter(currentChapterIndex + 1, 0)
                            } else {
                                isAutoScrolling = false
                            }
                        }
                    }
                    delay(16L)
                }
                AutoScrollMode.ROLLING_BLIND_LINE -> {
                    val delayMs = (1200L - speed * 10L).coerceIn(160L, 1200L)
                    delay(delayMs)
                    rollingBlindFraction += 0.055f
                    if (rollingBlindFraction >= 1f) {
                        rollingBlindFraction = 0f
                        val viewport = listState.layoutInfo.viewportSize.height.coerceAtLeast(400)
                        val consumed = listState.scrollBy(viewport * 0.9f)
                        if (abs(consumed) < 0.1f) {
                            val s = session
                            if (s != null && currentChapterIndex < s.chapters.lastIndex) {
                                navigateToChapter(currentChapterIndex + 1, 0)
                            } else {
                                isAutoScrolling = false
                            }
                        }
                    }
                }
                AutoScrollMode.RSVP -> break
            }
        }
    }

    // Resolve body FontFamily (honoring embedded fonts when EPUB_DEFAULT)
    val bodyFontFamily = remember(session?.embeddedFonts, liveReaderSettings.overrideFontName) {
        when (liveReaderSettings.overrideFontName ?: "EPUB_DEFAULT") {
            "SERIF" -> FontFamily.Serif
            "SANS" -> FontFamily.SansSerif
            "MONOSPACE" -> FontFamily.Monospace
            else -> {
                val primaryFont = session?.embeddedFonts?.firstOrNull { !it.isItalic && !it.isBold }
                    ?: session?.embeddedFonts?.firstOrNull()
                if (primaryFont != null && File(primaryFont.filePath).exists()) {
                    runCatching { FontFamily(Typeface.createFromFile(primaryFont.filePath)) }
                        .getOrDefault(FontFamily.Serif)
                } else {
                    FontFamily.Serif
                }
            }
        }
    }

    val canvasBgColor = remember(liveReaderSettings.bgColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(liveReaderSettings.bgColorHex)) }
            .getOrDefault(Color.Black)
    }
    val canvasTextColor = remember(liveReaderSettings.textColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(liveReaderSettings.textColorHex)) }
            .getOrDefault(Color.White)
    }

    val bookRuleKey = remember(session?.displayFileName) {
        ReaderTextReplacer.normalizeBookRuleKey(session?.displayFileName.orEmpty())
    }
    val activeReplaceRules by remember(bookRuleKey) {
        repository.observeReaderReplaceRulesForBook(bookRuleKey, isTtsFilter = false)
    }.collectAsState(initial = emptyList())
    val compiledReplaceRules = remember(activeReplaceRules) {
        ReaderTextReplacer.compile(activeReplaceRules)
    }

    val currentChapterHighlights = remember(highlights, currentChapterIndex) {
        highlights.filter { it.chapterIndex == currentChapterIndex }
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

    // Overscroll chapter switch connection (works reliably even with Android stretch overscroll & 1-screen chapters)
    var overscrollAccum by remember { mutableFloatStateOf(0f) }
    fun trySwitchChapterFromPull(deltaY: Float) {
        val threshold = if (liveReaderSettings.chapterPullToSwitch) 96f else 34f
        val now = System.currentTimeMillis()
        if (now - lastChapterSwitchMs <= 550L) return
        val s = session ?: return
        overscrollAccum += deltaY
        if (overscrollAccum < -threshold && currentChapterIndex < s.chapters.lastIndex) {
            lastChapterSwitchMs = now
            overscrollAccum = 0f
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            navigateToChapter(currentChapterIndex + 1, 0)
        } else if (overscrollAccum > threshold && currentChapterIndex > 0) {
            lastChapterSwitchMs = now
            overscrollAccum = 0f
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            navigateToChapter(currentChapterIndex - 1, 0)
        }
    }

    val chapterSwitchNestedScroll = remember(session, currentChapterIndex, liveReaderSettings.chapterPullToSwitch) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && abs(available.y) > 0.5f) {
                    val pullingPastBottom = !listState.canScrollForward && available.y < 0f
                    val pullingPastTop = !listState.canScrollBackward && available.y > 0f
                    if (pullingPastBottom || pullingPastTop) {
                        trySwitchChapterFromPull(available.y)
                    } else if (overscrollAccum != 0f) {
                        overscrollAccum = 0f
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && abs(available.y) > 0.5f) {
                    trySwitchChapterFromPull(available.y)
                } else if (abs(consumed.y) > 2f) {
                    overscrollAccum = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                overscrollAccum = 0f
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
                        scrollOffsetPx = listState.firstVisibleItemScrollOffset,
                        progressPercent = overallProgressFraction,
                        chapterTitle = ch.title,
                        snippet = snippetText
                    )
                )
                Toast.makeText(context, "Bookmarked", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun handleLinkClick(rawHref: String) {
        val s = session ?: return
        scope.launch {
            when (val target = s.resolveHrefToTarget(currentChapterIndex, rawHref)) {
                is EpubLinkTarget.Footnote -> {
                    activeFootnotePopup = target.id to target.text
                }
                is EpubLinkTarget.InternalChapter -> {
                    val destCh = s.loadChapter(target.chapterIndex)
                    val destBlock = target.anchorId?.let { destCh.anchorToBlockIndex[it] } ?: 0
                    navigateToChapter(target.chapterIndex, destBlock)
                }
                is EpubLinkTarget.ExternalUrl -> {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
                    }
                }
                null -> Unit
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBgColor)
    ) {
        when {
            isLoading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(14.dp))
                    Text("Opening book…", color = Color.White, fontSize = 14.sp)
                }
            }

            loadError != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Could not open EPUB",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = loadError.orEmpty(),
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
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

                // Main Reading Canvas with 1.0 sp whole-number pinch-to-zoom + 1-screen chapter pull fallback
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(chapterSwitchNestedScroll)
                        .pointerInput(currentChapterIndex, liveReaderSettings.chapterPullToSwitch) {
                            detectVerticalDragGestures(
                                onDragEnd = { overscrollAccum = 0f },
                                onDragCancel = { overscrollAccum = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    if (!listState.canScrollForward && !listState.canScrollBackward) {
                                        trySwitchChapterFromPull(dragAmount)
                                    }
                                }
                            )
                        }
                        .pointerInput(liveReaderSettings.fontSizeSp) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var zoomAccum = 1f
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) {
                                        val z = event.calculateZoom()
                                        if (z != 1f) {
                                            zoomAccum *= z
                                            if (zoomAccum >= 1.08f) {
                                                zoomAccum = 1f
                                                val next = (liveReaderSettings.fontSizeSp.roundToInt() + 1).coerceIn(12, 42).toFloat()
                                                val updated = liveReaderSettings.copy(fontSizeSp = next)
                                                liveReaderSettings = updated
                                                scope.launch { prefManager.setReaderThemeSettings(updated) }
                                            } else if (zoomAccum <= 0.92f) {
                                                zoomAccum = 1f
                                                val next = (liveReaderSettings.fontSizeSp.roundToInt() - 1).coerceIn(12, 42).toFloat()
                                                val updated = liveReaderSettings.copy(fontSizeSp = next)
                                                liveReaderSettings = updated
                                                scope.launch { prefManager.setReaderThemeSettings(updated) }
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .padding(bottom = 38.dp),
                        contentPadding = PaddingValues(
                            start = liveReaderSettings.horizontalMarginDp.dp,
                            end = liveReaderSettings.horizontalMarginDp.dp,
                            top = 18.dp,
                            bottom = 36.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(liveReaderSettings.paragraphSpacingDp.dp)
                    ) {
                        itemsIndexed(blocks, key = { idx, _ -> "${activeChapter.chapterIndex}_$idx" }) { idx, block ->
                            when (block) {
                                is EpubBlock.Heading -> {
                                    val headingText = remember(block.text, compiledReplaceRules) {
                                        ReaderTextReplacer.apply(block.text, compiledReplaceRules)
                                    }
                                    val headingSize = when (block.level) {
                                        1 -> liveReaderSettings.fontSizeSp + 6f
                                        2 -> liveReaderSettings.fontSizeSp + 4f
                                        else -> liveReaderSettings.fontSizeSp + 2f
                                    }
                                    Text(
                                        text = headingText,
                                        color = canvasTextColor,
                                        fontSize = headingSize.sp,
                                        lineHeight = (headingSize * 1.32f).sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = bodyFontFamily,
                                        textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 12.dp, bottom = 6.dp)
                                            .clickable {
                                                if (isAutoScrolling) isAutoScrolling = false
                                                else showOverlay = !showOverlay
                                            }
                                    )
                                }

                                is EpubBlock.Paragraph -> {
                                    val effectiveBlock = remember(block, compiledReplaceRules) {
                                        ReaderTextReplacer.applyToParagraph(block, compiledReplaceRules)
                                    }
                                    val effectivePrefix = when {
                                        effectiveBlock.listPrefix != null -> effectiveBlock.listPrefix
                                        effectiveBlock.isCentered || effectiveBlock.isRightAligned || effectiveBlock.isFootnote || effectiveBlock.isBlockquote -> ""
                                        else -> indentPrefix
                                    }
                                    val blockHighlights = currentChapterHighlights.filter { it.blockIndex == idx }
                                    val hasNoteHighlight = blockHighlights.any { !it.noteText.isNullOrBlank() }
                                    val annotated = remember(effectiveBlock, blockHighlights, effectivePrefix) {
                                        buildParagraphAnnotatedString(
                                            block = effectiveBlock,
                                            indentPrefix = effectivePrefix,
                                            highlights = blockHighlights
                                        )
                                    }
                                    val hasLinks = effectiveBlock.spans.any { !it.linkHref.isNullOrBlank() }
                                    val effFontSize = if (effectiveBlock.isFootnote) {
                                        (liveReaderSettings.fontSizeSp - 2.5f).coerceAtLeast(13f)
                                    } else {
                                        liveReaderSettings.fontSizeSp
                                    }
                                    val paragraphStyle = TextStyle(
                                        color = if (effectiveBlock.isFootnote) canvasTextColor.copy(alpha = 0.80f) else canvasTextColor,
                                        fontSize = effFontSize.sp,
                                        lineHeight = (effFontSize * liveReaderSettings.lineHeightMultiplier).sp,
                                        fontFamily = bodyFontFamily,
                                        fontStyle = if (effectiveBlock.isBlockquote) FontStyle.Italic else baseFontStyle,
                                        textAlign = when {
                                            effectiveBlock.isCentered -> TextAlign.Center
                                            effectiveBlock.isRightAligned -> TextAlign.End
                                            else -> textAlign
                                        }
                                    )
                                    val blockModifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            when {
                                                effectiveBlock.isFootnote -> Modifier
                                                    .padding(top = 4.dp, bottom = 4.dp)
                                                    .background(Color.White.copy(alpha = 0.04f), RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                                effectiveBlock.isBlockquote -> Modifier
                                                    .padding(vertical = 4.dp)
                                                    .drawBehind {
                                                        drawRect(
                                                            color = Color.White.copy(alpha = 0.35f),
                                                            topLeft = Offset.Zero,
                                                            size = Size(3.dp.toPx(), size.height)
                                                        )
                                                    }
                                                    .padding(start = 14.dp)
                                                effectiveBlock.listPrefix != null -> Modifier.padding(start = 14.dp)
                                                else -> Modifier
                                            }
                                        )
                                        .then(
                                            if (hasNoteHighlight) {
                                                Modifier
                                                    .drawBehind {
                                                        drawRect(
                                                            color = NOTE_ACCENT_BAR,
                                                            topLeft = Offset.Zero,
                                                            size = Size(2.5.dp.toPx(), size.height)
                                                        )
                                                    }
                                                    .padding(start = 8.dp)
                                            } else {
                                                Modifier
                                            }
                                        )

                                    fun onTapHighlightedBlock() {
                                        val firstHl = blockHighlights.firstOrNull() ?: return
                                        if (!firstHl.noteText.isNullOrBlank()) {
                                            activeNotePopup = firstHl
                                        } else {
                                            selectionTargetBlock = SelectionTarget(
                                                blockIndex = idx,
                                                paragraphText = effectiveBlock.text,
                                                existingHighlight = firstHl
                                            )
                                        }
                                    }

                                    if (hasLinks) {
                                        ClickableText(
                                            text = annotated,
                                            style = paragraphStyle,
                                            modifier = blockModifier,
                                            onClick = { offset ->
                                                val linkAnn = annotated.getStringAnnotations("EPUB_LINK", offset, offset).firstOrNull()
                                                if (linkAnn != null) {
                                                    handleLinkClick(linkAnn.item)
                                                } else if (blockHighlights.isNotEmpty()) {
                                                    onTapHighlightedBlock()
                                                } else if (isAutoScrolling) {
                                                    isAutoScrolling = false
                                                } else {
                                                    showOverlay = !showOverlay
                                                }
                                            }
                                        )
                                    } else {
                                        Text(
                                            text = annotated,
                                            style = paragraphStyle,
                                            modifier = blockModifier
                                                .combinedClickable(
                                                    onClick = {
                                                        if (blockHighlights.isNotEmpty()) {
                                                            onTapHighlightedBlock()
                                                        } else if (isAutoScrolling) {
                                                            isAutoScrolling = false
                                                        } else {
                                                            showOverlay = !showOverlay
                                                        }
                                                    },
                                                    onLongClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        selectionTargetBlock = SelectionTarget(
                                                            blockIndex = idx,
                                                            paragraphText = effectiveBlock.text,
                                                            existingHighlight = blockHighlights.firstOrNull()
                                                        )
                                                    }
                                                )
                                        )
                                    }
                                }

                                is EpubBlock.StyledBox -> {
                                    if (liveReaderSettings.enableHtmlBoxStyling) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.White.copy(alpha = 0.06f))
                                                .border(1.2.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                                .clickable {
                                                    if (isAutoScrolling) isAutoScrolling = false
                                                    else showOverlay = !showOverlay
                                                }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (!block.title.isNullOrBlank()) {
                                                val boxTitleText = remember(block.title, compiledReplaceRules) {
                                                    ReaderTextReplacer.apply(block.title, compiledReplaceRules)
                                                }
                                                Text(
                                                    text = boxTitleText,
                                                    color = canvasTextColor,
                                                    fontSize = (liveReaderSettings.fontSizeSp + 1f).sp,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                            block.lines.forEach { ln ->
                                                val effLn = remember(ln, compiledReplaceRules) {
                                                    ReaderTextReplacer.applyToParagraph(ln, compiledReplaceRules)
                                                }
                                                val lnAnnotated = remember(effLn) {
                                                    buildParagraphAnnotatedString(effLn, "", emptyList())
                                                }
                                                val lnHasLinks = effLn.spans.any { !it.linkHref.isNullOrBlank() }
                                                val lnStyle = TextStyle(
                                                    color = canvasTextColor,
                                                    fontSize = liveReaderSettings.fontSizeSp.sp,
                                                    lineHeight = (liveReaderSettings.fontSizeSp * liveReaderSettings.lineHeightMultiplier).sp,
                                                    fontFamily = bodyFontFamily,
                                                    textAlign = if (block.isCentered || effLn.isCentered) TextAlign.Center else TextAlign.Start
                                                )
                                                if (lnHasLinks) {
                                                    ClickableText(
                                                        text = lnAnnotated,
                                                        style = lnStyle,
                                                        modifier = Modifier.fillMaxWidth(),
                                                        onClick = { off ->
                                                            val ann = lnAnnotated.getStringAnnotations("EPUB_LINK", off, off).firstOrNull()
                                                            if (ann != null) handleLinkClick(ann.item)
                                                            else showOverlay = !showOverlay
                                                        }
                                                    )
                                                } else {
                                                    Text(
                                                        text = lnAnnotated,
                                                        style = lnStyle,
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        block.lines.forEach { ln ->
                                            Text(
                                                text = ln.text,
                                                color = canvasTextColor,
                                                fontSize = liveReaderSettings.fontSizeSp.sp,
                                                lineHeight = (liveReaderSettings.fontSizeSp * liveReaderSettings.lineHeightMultiplier).sp,
                                                fontFamily = bodyFontFamily,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }

                                is EpubBlock.Table -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                    ) {
                                        block.rows.forEachIndexed { rIdx, rowCells ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(
                                                        if (rIdx == 0) Color.White.copy(alpha = 0.08f) else Color.Transparent
                                                    )
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                rowCells.forEach { cell ->
                                                    Text(
                                                        text = cell,
                                                        color = canvasTextColor,
                                                        fontSize = (liveReaderSettings.fontSizeSp - 2f).coerceAtLeast(12f).sp,
                                                        fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                            if (rIdx < block.rows.lastIndex) {
                                                HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                                            }
                                        }
                                    }
                                }

                                is EpubBlock.Illustration -> {
                                    if (block.isIcon) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AsyncImage(
                                                model = File(block.filePath),
                                                contentDescription = null,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .heightIn(max = 88.dp)
                                                    .widthIn(max = 180.dp)
                                            )
                                        }
                                    } else {
                                        AsyncImage(
                                            model = File(block.filePath),
                                            contentDescription = null,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 10.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .combinedClickable(
                                                    onClick = { viewerIllustrationPath = block.filePath },
                                                    onLongClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        viewerIllustrationPath = block.filePath
                                                    }
                                                )
                                        )
                                    }
                                }

                                is EpubBlock.Divider -> {
                                    HorizontalDivider(
                                        color = Color.White.copy(alpha = 0.22f),
                                        modifier = Modifier.padding(vertical = 14.dp, horizontal = 36.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Rolling blind curtain overlay when active
                    if (isAutoScrolling && rollingBlindFraction > 0f) {
                        ReaderRollingBlindOverlay(progressFraction = rollingBlindFraction)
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
                                modifier = Modifier
                                    .padding(top = 6.dp, end = 10.dp)
                                    .size(22.dp)
                            )
                        }
                    }

                    // Compact 2-tier OLED bottom status footer
                    val totalWords = bookIndex?.totalWords ?: max(1, activeChapter.wordCount * activeSession.chapters.size)
                    val totalPages = max(1, (totalWords / 250.0).roundToInt())
                    val currentPage = (totalPages * overallProgressFraction).roundToInt().coerceIn(1, totalPages)
                    val chPages = max(1, (activeChapter.wordCount / 250.0).roundToInt())
                    val chFrac = if (blocks.isNotEmpty()) {
                        listState.firstVisibleItemIndex.toFloat() / blocks.size.toFloat()
                    } else 0f
                    val curChPage = (chPages * chFrac).roundToInt().coerceIn(1, chPages)
                    val chMinsLeft = max(1, ((activeChapter.wordCount * (1f - chFrac)) / 260.0).roundToInt())
                    val bookMinsLeft = max(1, ((totalWords * (1f - overallProgressFraction)) / 260.0).roundToInt())
                    val bookLeftLabel = if (bookMinsLeft >= 60) "${bookMinsLeft / 60}h ${bookMinsLeft % 60}m left" else "${bookMinsLeft}m left"

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(canvasBgColor)
                            .navigationBarsPadding()
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$chMinsLeft min left in chapter",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 10.sp
                            )
                            Text(
                                text = bookLeftLabel,
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 10.sp
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${activeChapter.title} · $curChPage/$chPages",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "$currentPage / $totalPages",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                // Floating Highlight & Word-Range Selection Menu (on long-press or highlight tap)
                val targetBlock = selectionTargetBlock
                if (targetBlock != null) {
                    val existingHl = targetBlock.existingHighlight
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { selectionTargetBlock = null },
                        contentAlignment = Alignment.Center
                    ) {
                        ReaderSelectionHighlightMenu(
                            paragraphText = targetBlock.paragraphText,
                            initialStartOffset = existingHl?.startOffset ?: 0,
                            initialEndOffset = existingHl?.endOffset ?: targetBlock.paragraphText.length,
                            initialStyle = existingHl?.style ?: "HIGHLIGHT",
                            initialColorArgb = existingHl?.colorArgb ?: liveReaderSettings.customHighlightColorArgb,
                            initialNoteText = existingHl?.noteText.orEmpty(),
                            onCopy = { selectedSlice ->
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Quote", selectedSlice))
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            },
                            onHighlight = { startOff, endOff, selectedSlice, style, colorArgb ->
                                scope.launch {
                                    val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = colorArgb)
                                    liveReaderSettings = updatedSettings
                                    prefManager.setReaderThemeSettings(updatedSettings)
                                    repository.upsertReaderHighlight(
                                        ReaderHighlightEntity(
                                            id = existingHl?.id ?: 0L,
                                            epubUri = epubUri,
                                            chapterIndex = currentChapterIndex,
                                            blockIndex = targetBlock.blockIndex,
                                            startOffset = startOff,
                                            endOffset = endOff,
                                            selectedText = selectedSlice,
                                            noteText = existingHl?.noteText,
                                            colorArgb = colorArgb,
                                            style = if (style == "SOLID") "HIGHLIGHT" else style,
                                            progressPercent = overallProgressFraction * 100f,
                                            chapterTitle = activeChapter.title
                                        )
                                    )
                                }
                            },
                            onDictionary = { selectedSlice ->
                                val firstWord = selectedSlice.trim().substringBefore(' ')
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://en.wiktionary.org/wiki/$firstWord"))
                                    )
                                }
                            },
                            onSaveNote = { startOff, endOff, selectedSlice, style, colorArgb, noteText ->
                                scope.launch {
                                    val updatedSettings = liveReaderSettings.copy(customHighlightColorArgb = colorArgb)
                                    liveReaderSettings = updatedSettings
                                    prefManager.setReaderThemeSettings(updatedSettings)
                                    repository.upsertReaderHighlight(
                                        ReaderHighlightEntity(
                                            id = existingHl?.id ?: 0L,
                                            epubUri = epubUri,
                                            chapterIndex = currentChapterIndex,
                                            blockIndex = targetBlock.blockIndex,
                                            startOffset = startOff,
                                            endOffset = endOff,
                                            selectedText = selectedSlice,
                                            noteText = noteText.takeIf { it.isNotBlank() },
                                            colorArgb = colorArgb,
                                            style = if (style == "SOLID") "HIGHLIGHT" else style,
                                            progressPercent = overallProgressFraction * 100f,
                                            chapterTitle = activeChapter.title
                                        )
                                    )
                                }
                            },
                            onShareMore = { selectedSlice ->
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, selectedSlice)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share passage"))
                            },
                            onDelete = existingHl?.let { hl ->
                                {
                                    scope.launch { repository.deleteReaderHighlight(hl.id) }
                                }
                            },
                            onDismiss = { selectionTargetBlock = null }
                        )
                    }
                }

                // Active Highlight Note Popup (floating speech-bubble; auto-dismisses on scroll)
                val noteHl = activeNotePopup
                if (noteHl != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 52.dp)
                    ) {
                        ReaderNotePopupCard(
                            highlight = noteHl,
                            onEdit = {
                                activeNotePopup = null
                                val paraBlock = blocks.getOrNull(noteHl.blockIndex) as? EpubBlock.Paragraph
                                val fullParaText = if (paraBlock != null) {
                                    ReaderTextReplacer.applyToParagraph(paraBlock, compiledReplaceRules).text
                                } else {
                                    noteHl.selectedText
                                }
                                selectionTargetBlock = SelectionTarget(
                                    blockIndex = noteHl.blockIndex,
                                    paragraphText = fullParaText,
                                    existingHighlight = noteHl
                                )
                            },
                            onDelete = {
                                scope.launch { repository.deleteReaderHighlight(noteHl.id) }
                            },
                            onDismiss = { activeNotePopup = null }
                        )
                    }
                }

                // Bottom Footnote Preview Sheet (on clicking footnote link)
                val footnote = activeFootnotePopup
                if (footnote != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(16.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF181818))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Footnote",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { activeFootnotePopup = null }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = footnote.second,
                                color = Color.White,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }

                // Top Header Overlay (Book Name -> Book Info + Distinct Top-Right Overflow Menu)
                AnimatedVisibility(
                    visible = showOverlay,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xF0121212))
                            .statusBarsPadding()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }
                        Text(
                            text = activeSession.title,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    showOverlay = false
                                    showBookInfo = true
                                }
                                .padding(vertical = 8.dp)
                        )
                        Box {
                            IconButton(onClick = { showTopOverflowMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = Color.White)
                            }
                            DropdownMenu(
                                expanded = showTopOverflowMenu,
                                onDismissRequest = { showTopOverflowMenu = false },
                                containerColor = Color(0xFF1A1A1A)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Book Information", color = Color.White) },
                                    onClick = {
                                        showTopOverflowMenu = false
                                        showOverlay = false
                                        showBookInfo = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Search in Book", color = Color.White) },
                                    onClick = {
                                        showTopOverflowMenu = false
                                        showOverlay = false
                                        showSearch = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Name Replacement", color = Color.White) },
                                    onClick = {
                                        showTopOverflowMenu = false
                                        showOverlay = false
                                        showNameReplacement = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("All Illustrations", color = Color.White) },
                                    onClick = {
                                        showTopOverflowMenu = false
                                        showOverlay = false
                                        navOverlayInitialTab = 3
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (liveReaderSettings.keepScreenAwake) "Keep Screen Awake: ON" else "Keep Screen Awake: OFF",
                                            color = Color.White
                                        )
                                    },
                                    onClick = {
                                        showTopOverflowMenu = false
                                        val updated = liveReaderSettings.copy(keepScreenAwake = !liveReaderSettings.keepScreenAwake)
                                        liveReaderSettings = updated
                                        scope.launch { prefManager.setReaderThemeSettings(updated) }
                                    }
                                )
                                if (mediaId > 0L && onOpenDetails != null) {
                                    DropdownMenuItem(
                                        text = { Text("Open Entry Details", color = Color.White) },
                                        onClick = {
                                            showTopOverflowMenu = false
                                            onOpenDetails(mediaId)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Edge-to-Edge Bottom Control Panel (Live Scrubber + Exact 2x5 Button Grid)
                AnimatedVisibility(
                    visible = showOverlay,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xF5121212))
                            .navigationBarsPadding()
                            .padding(top = 8.dp, bottom = 8.dp)
                    ) {
                        // Row 1: Live-Scrubbing Progress Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    if (currentChapterIndex > 0) navigateToChapter(currentChapterIndex - 1, 0)
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous chapter", tint = Color.White)
                            }

                            Slider(
                                value = overallProgressFraction,
                                onValueChange = { frac ->
                                    val totalCh = activeSession.chapters.size.coerceAtLeast(1)
                                    val exactPos = frac.coerceIn(0f, 0.9999f) * totalCh
                                    val targetCh = exactPos.toInt().coerceIn(0, totalCh - 1)
                                    val innerFrac = exactPos - targetCh
                                    if (targetCh != currentChapterIndex) {
                                        navigateToChapter(targetCh, 0)
                                    } else if (blocks.isNotEmpty()) {
                                        val targetBlk = (innerFrac * blocks.size).toInt().coerceIn(0, blocks.lastIndex)
                                        scope.launch { listState.scrollToItem(targetBlk) }
                                    }
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier.weight(1f)
                            )

                            IconButton(
                                onClick = {
                                    if (currentChapterIndex < activeSession.chapters.lastIndex) {
                                        navigateToChapter(currentChapterIndex + 1, 0)
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Filled.ChevronRight, contentDescription = "Next chapter", tint = Color.White)
                            }

                            Text(
                                text = "${(overallProgressFraction * 100f).roundToInt()}%",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                        // Row 2 (Top 5 edge-to-edge): More | Info | Art | Font | Search
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ReaderBottomActionIcon(
                                icon = Icons.Filled.MoreHoriz,
                                label = "More",
                                onClick = {
                                    showOverlay = false
                                    showTypographySheet = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionIcon(
                                icon = Icons.Filled.Info,
                                label = "Info",
                                onClick = {
                                    showOverlay = false
                                    showBookInfo = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionIcon(
                                icon = Icons.Filled.Collections,
                                label = "Art",
                                onClick = {
                                    showOverlay = false
                                    navOverlayInitialTab = 3
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionIcon(
                                icon = Icons.Filled.TextFields,
                                label = "Font",
                                onClick = {
                                    showOverlay = false
                                    showTypographySheet = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionIcon(
                                icon = Icons.Filled.Search,
                                label = "Search",
                                onClick = {
                                    showOverlay = false
                                    showSearch = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Row 3 (Bottom 5 edge-to-edge): Speak | Theme | Auto-Scroll | Bookmark | Contents
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ReaderBottomActionIcon(
                                icon = Icons.AutoMirrored.Filled.VolumeUp,
                                label = "Speak",
                                onClick = {
                                    Toast.makeText(context, "Read Aloud is coming in the next milestone", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionIcon(
                                icon = Icons.Filled.Contrast,
                                label = "Theme",
                                onClick = {
                                    // Quick OLED / Sepia / Dark toggle
                                    val nextBg = when (liveReaderSettings.bgColorHex.uppercase()) {
                                        "#000000" -> "#121212"
                                        "#121212" -> "#1A1612"
                                        else -> "#000000"
                                    }
                                    val updated = liveReaderSettings.copy(bgColorHex = nextBg)
                                    liveReaderSettings = updated
                                    scope.launch { prefManager.setReaderThemeSettings(updated) }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionIcon(
                                icon = Icons.Filled.SwapVert,
                                label = "Auto-Scroll",
                                onClick = {
                                    showOverlay = false
                                    showAutoScrollSheet = true
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionIcon(
                                icon = if (isCurrentPositionBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                label = "Bookmarks",
                                onClick = {
                                    showOverlay = false
                                    navOverlayInitialTab = 1
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ReaderBottomActionIcon(
                                icon = Icons.AutoMirrored.Filled.List,
                                label = "Contents",
                                onClick = {
                                    showOverlay = false
                                    navOverlayInitialTab = 0
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Full-Screen Book Information Overlay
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
                            scope.launch {
                                repository.updateMedia(cur.copy(userRating = rating))
                            }
                        },
                        onToggleFavorite = {
                            val cur = mediaItem ?: return@ReaderBookInfoScreen
                            scope.launch {
                                repository.updateMedia(cur.copy(isFavorite = !cur.isFavorite))
                            }
                        },
                        onOpenDetailsPage = if (mediaId > 0L && onOpenDetails != null) {
                            {
                                showBookInfo = false
                                onOpenDetails(mediaId)
                            }
                        } else null,
                        onDismiss = { showBookInfo = false }
                    )
                }

                // Full-Screen Contents / Bookmarks / Highlights / Art Overlay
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
                        illustrations = activeSession.getCurrentIllustrationsSnapshot(),
                        onSelectChapter = { chIdx -> navigateToChapter(chIdx, 0) },
                        onJumpToBookmark = { bm -> navigateToChapter(bm.chapterIndex, bm.blockIndex) },
                        onDeleteBookmark = { bm -> scope.launch { repository.deleteReaderBookmarkById(bm.id) } },
                        onJumpToHighlight = { hl -> navigateToChapter(hl.chapterIndex, hl.blockIndex) },
                        onDeleteHighlight = { hl -> scope.launch { repository.deleteReaderHighlight(hl.id) } },
                        onOpenIllustration = { illusIdx ->
                            viewerIllustrationPath = activeSession.getCurrentIllustrationsSnapshot()
                                .getOrNull(illusIdx)
                                ?.filePath
                        },
                        onDismiss = { navOverlayInitialTab = null }
                    )
                }

                // Full-Screen Instant Search Overlay
                if (showSearch) {
                    ReaderSearchScreen(
                        coverModel = activeSession.coverPath,
                        bookIndex = bookIndex,
                        indexProgress = indexProgress,
                        currentChapterIndex = currentChapterIndex,
                        searchHistory = searchHistory,
                        onAddSearchHistory = { q -> scope.launch { prefManager.addReaderSearchQuery(q) } },
                        onRemoveSearchHistoryItem = { q -> scope.launch { prefManager.removeReaderSearchQuery(q) } },
                        onClearSearchHistory = { scope.launch { prefManager.clearReaderSearchHistory() } },
                        onJumpToMatch = { match -> navigateToChapter(match.chapterIndex, 0) },
                        onDismiss = { showSearch = false },
                        compiledReplaceRules = compiledReplaceRules
                    )
                }

                // Full-Screen Per-Book & Global Name Replacement Overlay
                if (showNameReplacement) {
                    ReaderNameReplacementScreen(
                        bookTitle = activeSession.title,
                        bookRuleKey = bookRuleKey,
                        coverModel = activeSession.coverPath,
                        onDismiss = { showNameReplacement = false }
                    )
                }

                // Typography & Font Sheet (0 ms live RAM updates + commit on slider release)
                if (showTypographySheet) {
                    ReaderTypographySheet(
                        coverModel = activeSession.coverPath,
                        settings = liveReaderSettings,
                        embeddedFontNames = activeSession.embeddedFonts.map { it.familyName },
                        onUpdateSettings = { next ->
                            liveReaderSettings = next
                        },
                        onCommitSettings = { next ->
                            liveReaderSettings = next
                            scope.launch { prefManager.setReaderThemeSettings(next) }
                        },
                        onPickCustomFontFolder = { customFontFolderLauncher.launch(null) },
                        onDismiss = { showTypographySheet = false }
                    )
                }

                // Auto-Scroll Mode & Speed Sheet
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

                // RSVP Speed-Reading Overlay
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

                // Full-Screen Zoomable Illustration Viewer (exact filePath lookup so it never opens the wrong image)
                val targetIllusPath = viewerIllustrationPath
                if (targetIllusPath != null) {
                    val snapshot = activeSession.getCurrentIllustrationsSnapshot()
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
                    val resolvedInitialIdx = if (foundIdx >= 0) foundIdx else 0
                    ReaderIllustrationViewer(
                        bookTitle = activeSession.title,
                        illustrations = resolvedList,
                        initialIndex = resolvedInitialIdx,
                        onDismiss = { viewerIllustrationPath = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderBottomActionIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}

private fun buildParagraphAnnotatedString(
    block: EpubBlock.Paragraph,
    indentPrefix: String,
    highlights: List<ReaderHighlightEntity>
): AnnotatedString {
    val offsetShift = indentPrefix.length
    val fullText = indentPrefix + block.text
    return buildAnnotatedString {
        append(fullText)
        block.spans.forEach { sp ->
            val s = (sp.start + offsetShift).coerceIn(0, fullText.length)
            val e = (sp.end + offsetShift).coerceIn(s, fullText.length)
            if (e > s) {
                val isLink = !sp.linkHref.isNullOrBlank()
                val textDec = when {
                    (isLink || sp.underline) && sp.strikethrough ->
                        TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                    isLink || sp.underline -> TextDecoration.Underline
                    sp.strikethrough -> TextDecoration.LineThrough
                    else -> null
                }
                val effectiveScale = when {
                    sp.isSuperscript || sp.isSubscript -> sp.fontSizeScale ?: 0.78f
                    else -> sp.fontSizeScale
                }
                addStyle(
                    SpanStyle(
                        fontStyle = if (sp.italic) FontStyle.Italic else null,
                        fontWeight = if (sp.bold) FontWeight.Bold else null,
                        textDecoration = textDec,
                        fontFamily = if (sp.monospace) FontFamily.Monospace else null,
                        fontSize = if (effectiveScale != null) TextUnit(effectiveScale, TextUnitType.Em) else TextUnit.Unspecified,
                        baselineShift = when {
                            sp.isSuperscript -> BaselineShift.Superscript
                            sp.isSubscript -> BaselineShift.Subscript
                            else -> null
                        },
                        fontFeatureSettings = if (sp.isSmallCaps) "smcp" else null,
                        color = when {
                            isLink -> LINK_NIGHT_BLUE
                            sp.textColorArgb != null -> Color(sp.textColorArgb)
                            else -> Color.Unspecified
                        }
                    ),
                    start = s,
                    end = e
                )
                if (isLink) {
                    addStringAnnotation(
                        tag = "EPUB_LINK",
                        annotation = sp.linkHref!!,
                        start = s,
                        end = e
                    )
                }
            }
        }

        highlights.forEach { hl ->
            val s = (hl.startOffset + offsetShift).coerceIn(0, fullText.length)
            val e = (hl.endOffset + offsetShift).coerceIn(s, fullText.length)
            if (e > s) {
                val hlColor = Color(hl.colorArgb)
                when (hl.style) {
                    "UNDERLINE", "WAVY" -> addStyle(
                        SpanStyle(textDecoration = TextDecoration.Underline, color = hlColor),
                        start = s,
                        end = e
                    )
                    "STRIKE" -> addStyle(
                        SpanStyle(textDecoration = TextDecoration.LineThrough),
                        start = s,
                        end = e
                    )
                    else -> addStyle(
                        SpanStyle(background = hlColor.copy(alpha = 0.42f)),
                        start = s,
                        end = e
                    )
                }
            }
        }
    }
}
