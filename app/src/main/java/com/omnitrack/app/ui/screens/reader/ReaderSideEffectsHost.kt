package com.omnitrack.app.ui.screens.reader

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubSessionOpener
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReaderBackupImporter
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hosts OmniReader lifecycle, persistence, indexing, background annotation repair, auto-scroll,
 * and selection/TTS edge auto-scroll side effects outside `OmniReaderScreen` so the main screen
 * stays comfortably below ART's 16,384 DEX instruction JIT compilation ceiling.
 */
@Composable
fun ReaderSideEffectsHost(
    context: Context,
    scope: CoroutineScope,
    epubUri: String,
    mediaId: Long,
    repository: MediaRepository,
    listState: LazyListState,
    densityLocal: Density,
    session: EpubBookSession?,
    onSessionChange: (EpubBookSession?) -> Unit,
    currentChapter: ParsedChapterContent?,
    onCurrentChapterChange: (ParsedChapterContent?) -> Unit,
    currentChapterIndex: Int,
    onCurrentChapterIndexChange: (Int) -> Unit,
    bookIndex: EpubBookIndex?,
    onBookIndexChange: (EpubBookIndex?) -> Unit,
    onIndexProgressChange: (Pair<Int, Int>) -> Unit,
    onIsLoadingChange: (Boolean) -> Unit,
    onLoadErrorChange: (String?) -> Unit,
    pendingBlockScrollIndex: Int,
    pendingBlockScrollOffset: Int,
    pendingScrollToBottom: Boolean,
    scrollTriggerNonce: Int,
    onClearPendingScroll: () -> Unit,
    onAddSessionWordsVisited: (Int) -> Unit,
    sessionStartedAtMs: Long,
    sessionWordsVisitedProvider: () -> Int,
    showSearch: Boolean,
    bookmarks: List<ReaderBookmarkEntity>,
    highlights: List<ReaderHighlightEntity>,
    liveReaderSettings: ReaderThemeSettings,
    compiledReplaceRules: List<CompiledReplaceRule>,
    selectionRegistry: ReaderSelectionLayoutRegistry,
    flashJumpBlock: Pair<Int, Int>?,
    onClearFlashJumpBlock: () -> Unit,
    activeSelection: ActiveInPlaceSelection?,
    onActiveSelectionChange: (ActiveInPlaceSelection?) -> Unit,
    activeNotePopup: Pair<ReaderHighlightEntity, Offset?>?,
    onClearNotePopup: () -> Unit,
    activeFootnotePopup: FootnotePopupState?,
    onClearFootnotePopup: () -> Unit,
    isDraggingSelectionHandle: Boolean,
    isLongPressDraggingSelection: Boolean,
    longPressDragRootPos: Offset?,
    ttsScrubEdgeRootPos: Offset?,
    ttsController: ReaderTtsController,
    canvasRootTopY: Float,
    canvasHeightPx: Float,
    isAutoScrolling: Boolean,
    onIsAutoScrollingChange: (Boolean) -> Unit,
    onShowRsvpOverlayChange: (Boolean) -> Unit,
    rollingBlindFractionProvider: () -> Float,
    onRollingBlindFractionChange: (Float) -> Unit,
    onNavigateToNextChapter: () -> Unit,
    // In Readium mode the canvas persist in OmniReaderScreen owns position
    // writes; the native persist below must not race/clobber it with the
    // stale native listState block + chapter-fraction progress.
    readiumEnabled: Boolean = false,
    continuousLeadingOffsetProvider: () -> Int = { 0 },
    onAudiobookInitialSyncApplied: (targetChapterIndex: Int, targetChapterFraction: Float, targetHref: String) -> Unit = { _, _, _ -> }
) {
    val latestLongPressDragPos by rememberUpdatedState(longPressDragRootPos)
    val latestTtsScrubEdgePos by rememberUpdatedState(ttsScrubEdgeRootPos)
    val latestSession by rememberUpdatedState(session)
    val latestChapter by rememberUpdatedState(currentChapter)
    val latestChapterIndex by rememberUpdatedState(currentChapterIndex)
    val latestActiveSelection by rememberUpdatedState(activeSelection)
    val latestCanvasTopY by rememberUpdatedState(canvasRootTopY)
    val latestCanvasHeight by rememberUpdatedState(canvasHeightPx)
    val latestReplaceRules by rememberUpdatedState(compiledReplaceRules)

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val prevCutoutMode = if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode
        } else 0
        if (window != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (window != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = prevCutoutMode
                    }
                }
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(liveReaderSettings.keepScreenAwake) {
        com.omnitrack.app.util.BackgroundWorkGate.isReaderActive = true
        val window = (context as? Activity)?.window
        if (liveReaderSettings.keepScreenAwake) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            com.omnitrack.app.util.BackgroundWorkGate.isReaderActive = false
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Open session (< 150ms), log to History, build fast text index, then extract illustrations
    LaunchedEffect(epubUri) {
        onIsLoadingChange(true)
        onLoadErrorChange(null)
        onBookIndexChange(null)
        onIndexProgressChange(0 to 0)
        runCatching {
            val opened = EpubSessionOpener.openSession(context, epubUri)
            val saved = repository.getLocalEpubByUri(epubUri)
            // Opening a book is the explicit disambiguation for duplicate copies, so
            // claim with every identity we have: file name, display title, media title.
            val mediaTitle = saved?.mediaId?.takeIf { it > 0L }
                ?.let { runCatching { repository.getMediaByIdOnce(it)?.title }.getOrNull() }
            runCatching {
                repository.claimPendingReaderDataForBook(
                    epubUri = epubUri,
                    fileName = saved?.fileName?.takeIf { it.isNotBlank() } ?: opened.displayFileName,
                    displayTitle = saved?.displayTitle,
                    mediaTitle = mediaTitle
                )
            }.onFailure { err ->
                AppLogger.w("ReaderClaim", "Reader-open claim failed: ${err.message}")
            }
            // Re-fetch after pending claim so a freshly claimed reading position opens at
            // the real chapter instead of Chapter 0 (which would otherwise get saved over it).
            val effectiveSaved = runCatching { repository.getLocalEpubByUri(epubUri) }.getOrNull() ?: saved
            onSessionChange(opened)
            val savedChapter = (effectiveSaved?.readerChapterIndex ?: 0).coerceIn(0, (opened.chapters.size - 1).coerceAtLeast(0))
            val savedBlkRaw = (effectiveSaved?.readerBlockIndex ?: 0).coerceAtLeast(0)
            val savedOffRaw = (effectiveSaved?.readerScrollOffsetPx ?: 0).coerceAtLeast(0)

            // Sync to active audiobook position when opening this book while its audiobook is active
            // (e.g., tapping the Book icon in Library mini-bar, Full Cover Player, or Details).
            val audioController = (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.audiobookController
            val activeAudioSnapshot = audioController?.uiState?.value
            val initialAudioTarget = audioController?.computeSyncedReaderTarget(
                epubUri = epubUri,
                mediaId = mediaId,
                readerChapterCount = opened.chapters.size,
                savedReaderChapterIndex = savedChapter,
                savedReaderChapterFraction = null,
                epubChapters = opened.chapters
            )
            if (activeAudioSnapshot?.hasActiveBook == true) {
                AppLogger.i(
                    "AudiobookSync",
                    "OpenBook sync check: audioCh=${activeAudioSnapshot.currentChapterIndex} offset=${activeAudioSnapshot.chapterSyncOffset} mode=${activeAudioSnapshot.syncMode} audioMedia=${activeAudioSnapshot.mediaId} bookMedia=$mediaId savedCh=$savedChapter -> targetCh=${initialAudioTarget?.chapterIndex}"
                )
            }

            val resolvedChapterIdx: Int
            val loadedChapter: ParsedChapterContent
            val destBlk: Int
            val destOff: Int
            val openExtractImages = !readiumEnabled
            if (initialAudioTarget != null) {
                val candidateChapter = opened.loadChapter(initialAudioTarget.chapterIndex, extractImages = openExtractImages)
                val sameChapterSavedFrac = if (initialAudioTarget.chapterIndex == savedChapter && candidateChapter.blocks.isNotEmpty()) {
                    savedBlkRaw.coerceIn(0, candidateChapter.blocks.lastIndex).toFloat() / candidateChapter.blocks.size.toFloat()
                } else null
                val confirmedTarget = audioController.computeSyncedReaderTarget(
                    epubUri = epubUri,
                    mediaId = mediaId,
                    readerChapterCount = opened.chapters.size,
                    savedReaderChapterIndex = savedChapter,
                    savedReaderChapterFraction = sameChapterSavedFrac,
                    epubChapters = opened.chapters
                )
                if (confirmedTarget != null) {
                    resolvedChapterIdx = confirmedTarget.chapterIndex
                    loadedChapter = candidateChapter
                    destBlk = if (loadedChapter.blocks.isNotEmpty()) {
                        (confirmedTarget.chapterFraction * loadedChapter.blocks.size)
                            .toInt()
                            .coerceIn(0, loadedChapter.blocks.lastIndex)
                    } else 0
                    destOff = 0
                    val targetHref = opened.chapters.getOrNull(confirmedTarget.chapterIndex)?.href.orEmpty()
                    onAudiobookInitialSyncApplied(confirmedTarget.chapterIndex, confirmedTarget.chapterFraction, targetHref)
                } else {
                    resolvedChapterIdx = savedChapter
                    loadedChapter = candidateChapter
                    destBlk = savedBlkRaw.coerceIn(0, (loadedChapter.blocks.size - 1).coerceAtLeast(0))
                    destOff = savedOffRaw
                }
            } else {
                resolvedChapterIdx = savedChapter
                loadedChapter = opened.loadChapter(savedChapter, extractImages = openExtractImages)
                destBlk = savedBlkRaw.coerceIn(0, (loadedChapter.blocks.size - 1).coerceAtLeast(0))
                destOff = savedOffRaw
            }

            onCurrentChapterIndexChange(resolvedChapterIdx)
            onCurrentChapterChange(loadedChapter)
            onAddSessionWordsVisited(loadedChapter.wordCount)
            listState.requestScrollToItem(destBlk, destOff)
            onIsLoadingChange(false)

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

            launch(Dispatchers.IO) {
                runCatching { opened.prefetchAdjacent(resolvedChapterIdx, extractImages = !readiumEnabled) }
            }
            launch(Dispatchers.IO) {
                try {
                    val idx = opened.buildSearchAndStatsIndex { done, total ->
                        launch(Dispatchers.Main) { onIndexProgressChange(done to total) }
                    }
                    withContext(Dispatchers.Main) { onBookIndexChange(idx) }
                    opened.extractAllIllustrationsInBackground(skipEagerExtraction = readiumEnabled)
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    AppLogger.e("OmniReader", "buildSearchAndStatsIndex failed: ${err.message}", err)
                }
            }
        }.onFailure { err ->
            onLoadErrorChange(err.message ?: "Failed to open EPUB")
            onIsLoadingChange(false)
        }
    }

    LaunchedEffect(showSearch, session, bookIndex) {
        if (showSearch && bookIndex == null) {
            val s = session ?: return@LaunchedEffect
            val idx = withContext(Dispatchers.IO) {
                runCatching {
                    s.buildSearchAndStatsIndex { done, total ->
                        scope.launch(Dispatchers.Main) { onIndexProgressChange(done to total) }
                    }
                }.getOrNull()
            }
            if (idx != null) {
                onBookIndexChange(idx)
            }
        }
    }

    // Persist position & reading session on pause/backgrounding and clean exit using an
    // app-scoped IO coroutine (so Back-exit disposal or OS process death never cancels writes,
    // and screen-off/background time is never counted as active reading time).
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestReadiumEnabled by rememberUpdatedState(readiumEnabled)
    var activeSegmentStartMs by remember(epubUri) { mutableLongStateOf(sessionStartedAtMs) }
    var flushedWordsBaseline by remember(epubUri) { mutableLongStateOf(0L) }

    fun flushActiveReadingProgressAndSession() {
        val activeSession = latestSession
        val now = System.currentTimeMillis()
        val segStart = activeSegmentStartMs
        val elapsedSec = if (segStart > 0L) ((now - segStart) / 1000L).coerceAtLeast(0L) else 0L
        activeSegmentStartMs = 0L
        val curWords = sessionWordsVisitedProvider().toLong().coerceAtLeast(0L)
        val deltaWords = (curWords - flushedWordsBaseline).coerceAtLeast(0L).toInt()
        flushedWordsBaseline = curWords

        val totalChapters = activeSession?.chapters?.size?.coerceAtLeast(1) ?: 1
        val ch = latestChapter
        val chIdx = latestChapterIndex
        val leadOff = continuousLeadingOffsetProvider().coerceAtLeast(0)
        val blkIdx = (listState.firstVisibleItemIndex - leadOff).coerceIn(0, ((ch?.blocks?.size ?: 1) - 1).coerceAtLeast(0))
        val offPx = listState.firstVisibleItemScrollOffset.coerceAtLeast(0)
        val chFrac = if (ch != null && ch.blocks.isNotEmpty()) {
            computeNativeLazyListChapterFraction(
                listState = listState,
                leadingOffset = leadOff,
                blockWeights = com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBlockWeights(ch.blocks)
            )
        } else 0.5f
        val endPct = com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBookProgressFraction(
            chapterIndex = chIdx,
            chapterFraction = chFrac,
            chapterWordCounts = activeSession?.getCachedIndex()?.chapterWordCounts,
            totalChapters = totalChapters
        )
        val flushNativePos = !latestReadiumEnabled && activeSession != null && ch != null

        if (elapsedSec >= 5L || flushNativePos) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                if (flushNativePos) {
                    runCatching {
                        repository.updateLocalEpubReaderPosition(
                            uri = epubUri,
                            chapterIndex = chIdx,
                            blockIndex = blkIdx,
                            scrollOffsetPx = offPx,
                            progressPercent = endPct * 100f
                        )
                    }
                }
                if (elapsedSec >= 5L) {
                    runCatching {
                        repository.recordReaderSession(
                            epubUri = epubUri,
                            durationSecondsDelta = elapsedSec.toInt(),
                            wordsReadDelta = deltaWords.coerceAtLeast(10),
                            progressPercent = endPct * 100f
                        )
                    }
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner, epubUri) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (activeSegmentStartMs == 0L) {
                        activeSegmentStartMs = System.currentTimeMillis()
                    }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    flushActiveReadingProgressAndSession()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            flushActiveReadingProgressAndSession()
            runCatching { latestSession?.close() }
        }
    }

    // Apply pending block scroll (supports same-chapter jumps, continuous-window resets, & scroll-to-bottom)
    LaunchedEffect(currentChapter, pendingBlockScrollIndex, scrollTriggerNonce) {
        val ch = currentChapter ?: return@LaunchedEffect
        if (pendingBlockScrollIndex >= 0 && ch.blocks.isNotEmpty()) {
            val clampedBlk = pendingBlockScrollIndex.coerceIn(0, ch.blocks.lastIndex)
            // Wait one frame so ReaderCanvasHost has composed the reset continuous window
            // before scrolling (prevents scrolling the outgoing window's items).
            withFrameNanos {}
            var lead = continuousLeadingOffsetProvider().coerceAtLeast(0)
            var target = lead + clampedBlk
            if (listState.layoutInfo.totalItemsCount <= target) {
                withTimeoutOrNull(400L) {
                    snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > target }
                }
                lead = continuousLeadingOffsetProvider().coerceAtLeast(0)
                target = lead + clampedBlk
            }
            listState.scrollToItem(target, pendingBlockScrollOffset)
            if (pendingScrollToBottom) {
                withFrameNanos {}
                val leadAfter = continuousLeadingOffsetProvider().coerceAtLeast(0)
                target = leadAfter + ch.blocks.lastIndex
                listState.scrollToItem(target, 100_000)
                lead = leadAfter
            }
            AppLogger.d(
                "ReaderJump",
                "Applied scroll ch=${ch.chapterIndex} destBlk=$clampedBlk lead=$lead targetItem=$target firstVisible=${listState.firstVisibleItemIndex} offset=${listState.firstVisibleItemScrollOffset} continuous=${liveReaderSettings.continuousChapterScroll}"
            )
            onClearPendingScroll()
        }
    }

    // Auto-reconcile unpositioned highlights near current chapter
    LaunchedEffect(currentChapter, highlights.size) {
        val ch = currentChapter ?: return@LaunchedEffect
        if (ch.blocks.isEmpty() || highlights.isEmpty()) return@LaunchedEffect
        val candidates = highlights.filter { hl ->
            hl.blockIndex == 0 &&
                hl.startOffset == 0 &&
                abs(hl.chapterIndex - ch.chapterIndex) <= 8 &&
                hl.selectedText.length >= 3
        }
        if (candidates.isEmpty()) return@LaunchedEffect
        launch(Dispatchers.IO) {
            for (hl in candidates) {
                val moonPosHint = ReaderAnnotationLocator.extractMoonPosHint(hl.locatorJson)
                val alreadyMatches = hl.chapterIndex == ch.chapterIndex &&
                    (ch.blocks.getOrNull(hl.blockIndex) as? EpubBlock.Paragraph)?.text
                        ?.contains(hl.selectedText.take(24), ignoreCase = true) == true
                if (alreadyMatches && moonPosHint == null) continue
                // Never steal a highlight from its own chapter onto a nearby chapter if its own
                // chapter actually contains the highlighted text!
                if (hl.chapterIndex != ch.chapterIndex) {
                    val ownCh = latestSession?.let { sess ->
                        if (hl.chapterIndex in sess.chapters.indices) {
                            runCatching { sess.loadChapter(hl.chapterIndex) }.getOrNull()
                        } else null
                    }
                    if (ownCh != null) {
                        val ownLoc = ReaderAnnotationLocator.locateInBlocks(
                            blocks = ownCh.blocks,
                            targetText = hl.selectedText,
                            moonPosHint = moonPosHint,
                            compiledReplaceRules = latestReplaceRules
                        )
                        if (ownLoc != null) {
                            runCatching {
                                repository.upsertReaderHighlight(
                                    hl.copy(
                                        chapterIndex = ownCh.chapterIndex,
                                        blockIndex = ownLoc.blockIndex,
                                        startOffset = ownLoc.startOffset,
                                        endOffset = ownLoc.endOffset,
                                        chapterTitle = ownCh.title
                                    )
                                )
                            }
                            continue
                        }
                    }
                }
                val loc = ReaderAnnotationLocator.locateInBlocks(
                    blocks = ch.blocks,
                    targetText = hl.selectedText,
                    moonPosHint = moonPosHint,
                    compiledReplaceRules = latestReplaceRules
                ) ?: continue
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

    // Background batch-reconcile ALL unpositioned / off-by-1 imported bookmarks & highlights
    // (blockIndex == 0 at ANY chapterIndex!) once bookIndex is ready so every jump arrow is instant!
    LaunchedEffect(bookIndex, session) {
        val s = session ?: return@LaunchedEffect
        val idx = bookIndex ?: return@LaunchedEffect
        if (s.chapters.isEmpty()) return@LaunchedEffect
        val unposBookmarks = bookmarks.filter {
            it.blockIndex == 0 && it.scrollOffsetPx == 0 && it.snippet.trim().length >= 6
        }
        val unposHighlights = highlights.filter {
            it.blockIndex == 0 && it.startOffset == 0 && it.selectedText.trim().length >= 6
        }
        if (unposBookmarks.isEmpty() && unposHighlights.isEmpty()) return@LaunchedEffect

        launch(Dispatchers.Default) {
            suspend fun findChapterFast(probe: String, origCh: Int): Int? {
                val baseCleaned = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(probe)
                val extraMid = probe.replace(Regex("\\s+"), " ").trim().let { flat ->
                    if (flat.length >= 48) flat.substring(flat.length / 3, (flat.length / 3 + 36).coerceAtMost(flat.length)).trim() else ""
                }
                val cleaned = (baseCleaned + listOfNotNull(extraMid.takeIf { it.length >= 10 }))
                    .map { ReaderAnnotationLocator.normalizeForProbeMatch(it).lowercase(Locale.ROOT).take(36) }
                    .filter { it.length >= 4 }
                    .distinct()
                    .take(4)
                if (cleaned.isEmpty()) return null
                val mmap = s.getTextMmapStore()
                val totalCh = mmap?.chapterCount ?: idx.searchChapters.size
                if (totalCh <= 0) return null

                fun chapterMatches(candCh: Int): Boolean {
                    val normText = if (mmap != null) {
                        ReaderAnnotationLocator.normalizeForProbeMatch(mmap.readChapterText(candCh)).lowercase(Locale.ROOT)
                    } else {
                        idx.searchChapters.getOrNull(candCh)?.blocks?.firstOrNull()?.probeNormalizedLower().orEmpty()
                    }
                    return normText.isNotEmpty() && cleaned.any { p -> normText.contains(p) }
                }

                // Check origCh, origCh + 1, origCh - 1 first for instant off-by-1 repair
                val nearby = listOf(origCh, origCh + 1, origCh - 1).filter { it in 0 until totalCh }.distinct()
                for (candCh in nearby) {
                    if (chapterMatches(candCh)) return candCh
                }
                val ftsHits = s.queryFtsCandidateChapters(cleaned.first())
                if (!ftsHits.isNullOrEmpty()) {
                    for (candCh in ftsHits.sortedBy { abs(it - origCh) }.take(8)) {
                        if (chapterMatches(candCh)) return candCh
                    }
                }
                for (candCh in 0 until totalCh) {
                    if (chapterMatches(candCh)) return candCh
                }
                return null
            }

            for (bm in unposBookmarks) {
                val candCh = findChapterFast(bm.snippet, bm.chapterIndex) ?: continue
                val loaded = runCatching { s.loadChapter(candCh) }.getOrNull() ?: continue
                val loc = ReaderAnnotationLocator.locateInBlocks(
                    blocks = loaded.blocks,
                    targetText = bm.snippet,
                    moonPosHint = ReaderAnnotationLocator.extractMoonPosHint(bm.locatorJson),
                    compiledReplaceRules = latestReplaceRules
                ) ?: continue
                if (candCh == bm.chapterIndex && loc.blockIndex == 0) continue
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
                val candCh = findChapterFast(hl.selectedText, hl.chapterIndex) ?: continue
                val loaded = runCatching { s.loadChapter(candCh) }.getOrNull() ?: continue
                val loc = ReaderAnnotationLocator.locateInBlocks(
                    blocks = loaded.blocks,
                    targetText = hl.selectedText,
                    moonPosHint = ReaderAnnotationLocator.extractMoonPosHint(hl.locatorJson),
                    compiledReplaceRules = latestReplaceRules
                ) ?: continue
                if (candCh == hl.chapterIndex && loc.blockIndex == 0 && loc.startOffset == 0) continue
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

    LaunchedEffect(currentChapter?.chapterIndex) {
        selectionRegistry.clear()
    }

    LaunchedEffect(epubUri) {
        runCatching {
            ReaderBackupImporter.healExistingInlineNoteImages(
                context = context,
                repository = repository,
                epubUri = epubUri
            )
        }
    }

    LaunchedEffect(flashJumpBlock) {
        if (flashJumpBlock != null) {
            delay(1600L)
            onClearFlashJumpBlock()
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            if (activeNotePopup != null) onClearNotePopup()
            if (activeFootnotePopup != null) onClearFootnotePopup()
            if (activeSelection != null && !isDraggingSelectionHandle && !isLongPressDraggingSelection) {
                onActiveSelectionChange(null)
            }
        }
    }

    // Persist reading position & History timestamp whenever scroll settles
    LaunchedEffect(currentChapterIndex, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, readiumEnabled) {
        if (readiumEnabled || pendingBlockScrollIndex >= 0) return@LaunchedEffect
        val s = session ?: return@LaunchedEffect
        val ch = currentChapter ?: return@LaunchedEffect
        delay(650L)
        val totalCh = s.chapters.size.coerceAtLeast(1)
        val leadOff = continuousLeadingOffsetProvider().coerceAtLeast(0)
        val activeBlk = (listState.firstVisibleItemIndex - leadOff).coerceIn(0, (ch.blocks.size - 1).coerceAtLeast(0))
        val chFrac = computeNativeLazyListChapterFraction(
            listState = listState,
            leadingOffset = leadOff,
            blockWeights = com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBlockWeights(ch.blocks)
        )
        val overallPct = com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBookProgressFraction(
            chapterIndex = currentChapterIndex,
            chapterFraction = chFrac,
            chapterWordCounts = s.getCachedIndex()?.chapterWordCounts,
            totalChapters = totalCh
        )
        runCatching {
            repository.updateLocalEpubReaderPosition(
                uri = epubUri,
                chapterIndex = currentChapterIndex,
                blockIndex = activeBlk,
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
            onRollingBlindFractionChange(0f)
            return@LaunchedEffect
        }
        val mode = AutoScrollMode.fromKey(liveReaderSettings.autoScrollMode)
        if (mode == AutoScrollMode.RSVP) {
            onShowRsvpOverlayChange(true)
            onIsAutoScrollingChange(false)
            return@LaunchedEffect
        }
        // Readium canvas drives its own JS auto-scroll/rolling blind.
        if (readiumEnabled) return@LaunchedEffect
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
                        val nextFrac = rollingBlindFractionProvider() + (0.0008f + (speed / 100f) * 0.005f)
                        if (nextFrac >= 1f) {
                            onRollingBlindFractionChange(0f)
                            listState.scrollBy(viewport * 0.9f)
                        } else {
                            onRollingBlindFractionChange(nextFrac)
                            1f
                        }
                    }
                    AutoScrollMode.ROLLING_BLIND_LINE -> {
                        delay((1200L - speed * 10L).coerceIn(160L, 1200L))
                        val nextFrac = rollingBlindFractionProvider() + 0.055f
                        if (nextFrac >= 1f) {
                            onRollingBlindFractionChange(0f)
                            listState.scrollBy(viewport * 0.9f)
                        } else {
                            onRollingBlindFractionChange(nextFrac)
                            1f
                        }
                    }
                    AutoScrollMode.RSVP -> 0f
                }
            }
            val consumed = advance()
            if (abs(consumed) < 0.1f) {
                val s = latestSession
                if (s != null && latestChapterIndex < s.chapters.lastIndex) onNavigateToNextChapter()
                else onIsAutoScrollingChange(false)
            }
        }
    }

    // 60fps edge auto-scroll during initial long-press drag selection
    LaunchedEffect(isLongPressDraggingSelection) {
        if (!isLongPressDraggingSelection) return@LaunchedEffect
        val edgeZonePx = with(densityLocal) { 52.dp.toPx() }
        val minStepPx = with(densityLocal) { 2.dp.toPx() }
        val maxStepPx = with(densityLocal) { 8.dp.toPx() }
        while (isLongPressDraggingSelection) {
            val finger = latestLongPressDragPos
            val topY = latestCanvasTopY
            val botY = latestCanvasTopY + latestCanvasHeight
            val ch = latestChapter
            val curSel = latestActiveSelection
            if (finger != null && ch != null && curSel != null && latestCanvasHeight > 200f) {
                val distFromTop = finger.y - topY
                val distFromBot = botY - finger.y
                val delta = when {
                    distFromBot < edgeZonePx && listState.canScrollForward -> {
                        val frac = ((edgeZonePx - distFromBot) / edgeZonePx).coerceIn(0f, 1f)
                        minStepPx + (maxStepPx - minStepPx) * (frac * frac)
                    }
                    distFromTop < edgeZonePx && listState.canScrollBackward -> {
                        val frac = ((edgeZonePx - distFromTop) / edgeZonePx).coerceIn(0f, 1f)
                        -(minStepPx + (maxStepPx - minStepPx) * (frac * frac))
                    }
                    else -> 0f
                }
                if (delta != 0f) {
                    listState.scrollBy(delta)
                    withFrameNanos {}
                    val freshFinger = latestLongPressDragPos ?: finger
                    val freshSel = latestActiveSelection ?: curSel
                    val hit = selectionRegistry.resolveCharAtRootPos(freshFinger, freshSel.endBlockIndex, topY, botY)
                    if (hit != null) {
                        onActiveSelectionChange(
                            selectionRegistry.buildSelectionBetween(
                                anchorBlock = freshSel.blockIndex,
                                anchorOffset = freshSel.startOffset,
                                focusBlock = hit.first,
                                focusOffset = hit.second,
                                base = freshSel,
                                allBlocks = ch.blocks,
                                compiledReplaceRules = latestReplaceRules
                            )
                        )
                    }
                }
            }
            delay(16L)
        }
    }

    // Gentle edge auto-scroll when user drags finger to top/bottom 72dp during TTS finger-scrubbing
    LaunchedEffect(ttsScrubEdgeRootPos != null) {
        if (ttsScrubEdgeRootPos == null) return@LaunchedEffect
        val edgeZonePx = with(densityLocal) { 72.dp.toPx() }
        val minStepPx = with(densityLocal) { 2.dp.toPx() }
        val maxStepPx = with(densityLocal) { 11.dp.toPx() }
        while (latestTtsScrubEdgePos != null) {
            val finger = latestTtsScrubEdgePos ?: break
            val topY = latestCanvasTopY
            val botY = latestCanvasTopY + latestCanvasHeight
            if (latestCanvasHeight > 200f) {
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
                    val hit = selectionRegistry.resolveCharAtRootPos(finger, listState.firstVisibleItemIndex, topY, botY)
                    if (hit != null) {
                        ttsController.updateScrubTargetAtChar(hit.first, hit.second)
                    }
                }
            }
            delay(16L)
        }
    }
}
