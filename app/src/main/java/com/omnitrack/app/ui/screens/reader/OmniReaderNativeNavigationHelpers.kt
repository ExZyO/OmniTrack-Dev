package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubLinkTarget
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReadiumParityLogic
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject


@Composable
internal fun rememberChapterSwitchNestedScroll(
    densityLocal: Density,
    listState: LazyListState,
    haptic: HapticFeedback,
    boundaryPullRef: BoundaryPullRef,
    liveReaderSettings: ReaderThemeSettings,
    session: EpubBookSession?,
    currentChapterIndex: Int,
    activeSelection: ActiveInPlaceSelection?,
    ttsActive: Boolean,
    gestureStartedAtBottomProvider: () -> Boolean,
    gestureStartedAtTopProvider: () -> Boolean,
    lastChapterSwitchMsProvider: () -> Long,
    onLastChapterSwitchMsChange: (Long) -> Unit,
    onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit
): NestedScrollConnection {
    val latestSettings by rememberUpdatedState(liveReaderSettings)
    val latestSession by rememberUpdatedState(session)
    val latestChapterIndex by rememberUpdatedState(currentChapterIndex)
    val latestSelection by rememberUpdatedState(activeSelection)
    val latestTtsActive by rememberUpdatedState(ttsActive)

    return remember(densityLocal, listState, haptic, boundaryPullRef) {
        fun resolveThresholdPx(startedAtEdge: Boolean): Float = with(densityLocal) {
            when {
                latestSettings.continuousChapterScroll -> 40.dp.toPx()
                startedAtEdge -> 72.dp.toPx()
                latestSettings.chapterPullToSwitch -> 130.dp.toPx()
                else -> 92.dp.toPx()
            }
        }
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput ||
                    latestSelection != null ||
                    latestTtsActive ||
                    latestSettings.continuousChapterScroll ||
                    !latestSettings.chapterPullToSwitch
                ) {
                    return Offset.Zero
                }
                val s = latestSession ?: return Offset.Zero
                val canNext = latestChapterIndex < s.chapters.lastIndex
                val canPrev = latestChapterIndex > 0
                val atBottom = !listState.canScrollForward
                val atTop = !listState.canScrollBackward

                if (canNext && (boundaryPullRef.value < 0f || (atBottom && available.y < 0f))) {
                    val next = (boundaryPullRef.value + available.y).coerceAtMost(0f)
                    val threshold = resolveThresholdPx(gestureStartedAtBottomProvider())
                    if (abs(next) >= threshold && !boundaryPullRef.didHaptic) {
                        boundaryPullRef.didHaptic = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (abs(next) < threshold) {
                        boundaryPullRef.didHaptic = false
                    }
                    boundaryPullRef.value = next
                    return Offset(0f, available.y)
                }

                if (canPrev && (boundaryPullRef.value > 0f || (atTop && available.y > 0f))) {
                    val next = (boundaryPullRef.value + available.y).coerceAtLeast(0f)
                    val threshold = resolveThresholdPx(gestureStartedAtTopProvider())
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
                if (latestSettings.continuousChapterScroll || !latestSettings.chapterPullToSwitch) return Velocity.Zero
                val s = latestSession ?: return Velocity.Zero
                val now = System.currentTimeMillis()
                if (latestSelection == null && now - lastChapterSwitchMsProvider() > 500L) {
                    val nextThresh = resolveThresholdPx(gestureStartedAtBottomProvider())
                    val prevThresh = resolveThresholdPx(gestureStartedAtTopProvider())
                    if (pull <= -nextThresh && latestChapterIndex < s.chapters.lastIndex) {
                        onLastChapterSwitchMsChange(now)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNavigateToChapter(latestChapterIndex + 1, 0, 0, false)
                        return available
                    } else if (pull >= prevThresh && latestChapterIndex > 0) {
                        onLastChapterSwitchMsChange(now)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNavigateToChapter(latestChapterIndex - 1, 0, 0, true)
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
}

internal fun recordNativePositionInHistory(
    currentHistory: List<ReaderPositionJumpPoint>,
    session: EpubBookSession?,
    currentChapter: ParsedChapterContent?,
    currentChapterIndex: Int,
    listState: LazyListState,
    bookIndex: EpubBookIndex?,
    continuousLeadingOffset: Int = 0
): List<ReaderPositionJumpPoint> {
    val s = session ?: return currentHistory
    val ch = currentChapter ?: return currentHistory
    val curBlk = (listState.firstVisibleItemIndex - continuousLeadingOffset).coerceIn(0, (ch.blocks.size - 1).coerceAtLeast(0))
    val curOff = listState.firstVisibleItemScrollOffset.coerceAtLeast(0)
    val top = currentHistory.firstOrNull()
    if (top != null && top.chapterIndex == currentChapterIndex && top.blockIndex == curBlk) {
        return currentHistory
    }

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
    return (listOf(entry) + currentHistory.filterNot {
        it.chapterIndex == entry.chapterIndex && it.blockIndex == entry.blockIndex
    }).take(10)
}

internal fun ReaderBookmarkEntity.matchesNativePosition(
    currentChapterIndex: Int,
    activeBlockIndex: Int,
    scrollOffsetPx: Int
): Boolean {
    if (chapterIndex != currentChapterIndex) return false
    if (blockIndex != activeBlockIndex) return false
    return abs(this.scrollOffsetPx - scrollOffsetPx) <= 80
}

internal fun toggleNativeBookmarkAtCurrentPosition(
    context: Context,
    scope: CoroutineScope,
    repository: MediaRepository,
    epubUri: String,
    mediaId: Long,
    currentChapter: ParsedChapterContent?,
    currentChapterIndex: Int,
    listState: LazyListState,
    overallProgressFraction: Float,
    bookmarks: List<ReaderBookmarkEntity>,
    continuousLeadingOffset: Int = 0
) {
    val ch = currentChapter ?: return
    val curBlockIdx = (listState.firstVisibleItemIndex - continuousLeadingOffset).coerceIn(0, (ch.blocks.size - 1).coerceAtLeast(0))
    val curOffset = listState.firstVisibleItemScrollOffset
    val matching = bookmarks.filter {
        it.matchesNativePosition(
            currentChapterIndex = currentChapterIndex,
            activeBlockIndex = curBlockIdx,
            scrollOffsetPx = curOffset
        )
    }
    scope.launch {
        if (matching.isNotEmpty()) {
            matching.forEach { repository.deleteReaderBookmarkById(it.id) }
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

/**
 * Pure JVM-safe anchor lookup mirroring TOC anchor parity: exact -> percent-decoded -> lowercase ->
 * case-insensitive match. Returns null when the fragment does not exist in [anchorToBlockIndex].
 */
internal fun resolveAnchorBlockIndex(
    anchorToBlockIndex: Map<String, Int>,
    rawAnchor: String
): Int? {
    if (rawAnchor.isBlank() || anchorToBlockIndex.isEmpty()) return null
    anchorToBlockIndex[rawAnchor]?.let { return it }
    val decoded = com.omnitrack.app.data.reader.EpubHrefResolver.decodePercentPath(rawAnchor)
    anchorToBlockIndex[decoded]?.let { return it }
    val lowerRaw = rawAnchor.lowercase(Locale.ROOT)
    anchorToBlockIndex[lowerRaw]?.let { return it }
    val lowerDecoded = decoded.lowercase(Locale.ROOT)
    anchorToBlockIndex[lowerDecoded]?.let { return it }
    return anchorToBlockIndex.entries.firstOrNull { (k, _) ->
        k.equals(rawAnchor, ignoreCase = true) || k.equals(decoded, ignoreCase = true)
    }?.value
}

internal fun handleNativeLinkClick(
    context: Context,
    scope: CoroutineScope,
    session: EpubBookSession?,
    currentChapterIndex: Int,
    rawHref: String,
    label: String,
    anchorOffset: Offset,
    onRecordHistory: () -> Unit,
    onNavigateToChapter: (Int, Int) -> Unit,
    onShowFootnotePopup: (FootnotePopupState) -> Unit
) {
    val s = session ?: return
    scope.launch {
        when (val target = s.resolveHrefToTarget(currentChapterIndex, rawHref)) {
            is EpubLinkTarget.Footnote -> {
                AppLogger.d(
                    "ReaderLink",
                    "Link '$rawHref' from ch=$currentChapterIndex -> footnote id='${target.id}' targetCh=${target.targetChapterIndex} anchor='${target.targetAnchorId}'"
                )
                onShowFootnotePopup(
                    FootnotePopupState(
                        label = label.ifBlank { target.id },
                        bodyText = target.text,
                        anchorOffset = anchorOffset,
                        targetChapterIndex = target.targetChapterIndex,
                        targetAnchorId = target.targetAnchorId
                    )
                )
            }
            is EpubLinkTarget.InternalChapter -> {
                val destCh = withContext(Dispatchers.IO) { s.loadChapter(target.chapterIndex) }
                val rawAnchor = target.anchorId
                val destBlock = if (rawAnchor != null) {
                    val found = resolveAnchorBlockIndex(destCh.anchorToBlockIndex, rawAnchor)
                    if (found == null) {
                        AppLogger.d(
                            "ReaderLink",
                            "Link '$rawHref' from ch=$currentChapterIndex -> unresolved anchor='$rawAnchor' in ch=${target.chapterIndex} (staying put)"
                        )
                        return@launch
                    }
                    found
                } else {
                    0
                }
                AppLogger.d(
                    "ReaderLink",
                    "Link '$rawHref' from ch=$currentChapterIndex -> ch=${target.chapterIndex} blk=$destBlock anchor='$rawAnchor'"
                )
                onRecordHistory()
                onNavigateToChapter(target.chapterIndex, destBlock)
            }
            is EpubLinkTarget.ExternalUrl -> {
                AppLogger.d("ReaderLink", "Link '$rawHref' from ch=$currentChapterIndex -> external url='${target.url}'")
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
                }
            }
            null -> {
                AppLogger.d("ReaderLink", "Link '$rawHref' from ch=$currentChapterIndex -> unresolved target (staying put)")
            }
        }
    }
}

/**
 * Returns a negative LazyListState scroll offset that places a jumped-to paragraph/highlight
 * comfortably near the vertical center (~36% down from top), keeping it completely clear of
 * both top status/camera chrome and the bottom Jump Navigator bar / footer / audiobook dock.
 */
internal fun centeredScrollOffsetForList(listState: LazyListState): Int {
    val viewportH = listState.layoutInfo.viewportSize.height
    return if (viewportH > 0) -(viewportH * 0.36f).toInt() else 0
}

internal fun performNativeAnnotationJumpAndRepair(
    scope: CoroutineScope,
    session: EpubBookSession,
    currentChapter: ParsedChapterContent?,
    currentChapterIndex: Int,
    bookIndex: EpubBookIndex?,
    listState: LazyListState,
    chapterIdx: Int,
    blockIdx: Int,
    matchText: String,
    scrollOffsetPx: Int,
    continuousLeadingOffset: Int = 0,
    locatorJson: String? = null,
    compiledReplaceRules: List<CompiledReplaceRule> = emptyList(),
    isBookmarkJump: Boolean = false,
    onFlashJumpBlock: (Pair<Int, Int>) -> Unit,
    onApplyLoadedChapter: (chIdx: Int, loaded: ParsedChapterContent, destBlk: Int, destOffsetPx: Int) -> Unit,
    onFallbackNavigate: (base: Int, blockIdx: Int, scrollOffsetPx: Int) -> Unit,
    onRepair: suspend (resolvedCh: Int, resolvedBlk: Int, startOff: Int, endOff: Int, title: String) -> Unit
): Job {
    val base = chapterIdx.coerceIn(0, session.chapters.lastIndex)
    val probe = matchText.trim()
    val moonPosHint = ReaderAnnotationLocator.extractMoonPosHint(locatorJson)
        ?: scrollOffsetPx.takeIf { blockIdx == 0 && it > 120 && locatorJson.isNullOrBlank() }
    val activeCh = currentChapter
    val lead = continuousLeadingOffset.coerceAtLeast(0)
    if (base == currentChapterIndex && activeCh != null && activeCh.blocks.isNotEmpty()) {
        val safeHint = blockIdx.coerceIn(0, activeCh.blocks.lastIndex)
        val hintText = ReaderAnnotationLocator.blockPlainText(activeCh.blocks[safeHint], compiledReplaceRules).orEmpty()
        val normHint = ReaderAnnotationLocator.normalizeForProbeMatch(hintText)
        val normProbeHead = ReaderAnnotationLocator.normalizeForProbeMatch(probe).take(16)
        val needsUnanchoredLocate = blockIdx == 0 && (moonPosHint != null || scrollOffsetPx > 120) && probe.length >= 3
        val exactNativeBookmark = isBookmarkJump && !needsUnanchoredLocate && (
            probe.length < 3 ||
                normProbeHead.isEmpty() ||
                normHint.contains(normProbeHead, ignoreCase = true) ||
                blockIdx > 0
            )
        if (exactNativeBookmark || (!needsUnanchoredLocate && (probe.length < 3 || (normProbeHead.isNotEmpty() && normHint.contains(normProbeHead, ignoreCase = true))))) {
            if (!isBookmarkJump) {
                onFlashJumpBlock(base to safeHint)
            }
            val targetOffset = if (isBookmarkJump) scrollOffsetPx.coerceAtLeast(0) else centeredScrollOffsetForList(listState)
            return scope.launch { listState.scrollToItem(lead + safeHint, targetOffset) }
        }
        val directLoc = ReaderAnnotationLocator.locateInBlocks(
            blocks = activeCh.blocks,
            targetText = probe,
            moonPosHint = moonPosHint,
            compiledReplaceRules = compiledReplaceRules
        )
        if (directLoc != null) {
            val safeBlk = directLoc.blockIndex.coerceIn(0, activeCh.blocks.lastIndex)
            if (!isBookmarkJump) {
                onFlashJumpBlock(base to safeBlk)
            }
            val targetOffset = if (isBookmarkJump) {
                if (safeBlk == blockIdx) scrollOffsetPx.coerceAtLeast(0) else 0
            } else {
                centeredScrollOffsetForList(listState)
            }
            return scope.launch {
                listState.scrollToItem(lead + safeBlk, targetOffset)
                launch(Dispatchers.IO) {
                    runCatching { onRepair(base, safeBlk, directLoc.startOffset, directLoc.endOffset, activeCh.title) }
                }
            }
        }
    }
    return scope.launch {
        if (isBookmarkJump && blockIdx > 0 && moonPosHint == null) {
            val loaded = withContext(Dispatchers.Default) { session.loadChapter(base) }
            val safeDest = blockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            val hintText = ReaderAnnotationLocator.blockPlainText(loaded.blocks[safeDest], compiledReplaceRules).orEmpty()
            val normHint = ReaderAnnotationLocator.normalizeForProbeMatch(hintText)
            val normProbeHead = ReaderAnnotationLocator.normalizeForProbeMatch(probe).take(16)
            if (probe.length < 3 || normProbeHead.isEmpty() || normHint.contains(normProbeHead, ignoreCase = true)) {
                onApplyLoadedChapter(base, loaded, safeDest, scrollOffsetPx.coerceAtLeast(0))
                launch(Dispatchers.IO) { session.prefetchAdjacent(base) }
                return@launch
            }
        }
        if (probe.length >= 3) {
            val resolved = withContext(Dispatchers.Default) {
                val baseLoaded = session.loadChapter(base)
                val baseLoc = ReaderAnnotationLocator.locateInBlocks(
                    blocks = baseLoaded.blocks,
                    targetText = probe,
                    moonPosHint = moonPosHint,
                    compiledReplaceRules = compiledReplaceRules
                )
                if (baseLoc != null) return@withContext Triple(base, baseLoaded, baseLoc)

                val cleanedProbes = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(probe)
                    .map { ReaderAnnotationLocator.normalizeForProbeMatch(it).lowercase(Locale.ROOT).take(36) }
                    .filter { it.length >= 4 }
                    .distinct()
                    .take(4)
                val ftsCandidates = if (cleanedProbes.isNotEmpty()) {
                    session.queryFtsCandidateChapters(cleanedProbes.first())
                } else null
                val candidateChapters = buildList {
                    val mmap = session.getTextMmapStore()
                    val totalCh = mmap?.chapterCount ?: bookIndex?.searchChapters?.size ?: 0
                    if (!ftsCandidates.isNullOrEmpty()) {
                        val orderedFts = ftsCandidates.filter { it != base }.sortedBy { abs(it - base) }
                        if (cleanedProbes.isNotEmpty() && (mmap != null || bookIndex != null)) {
                            orderedFts.forEach { candCh ->
                                val normText = if (mmap != null) {
                                    ReaderAnnotationLocator.normalizeForProbeMatch(
                                        mmap.readChapterText(candCh)
                                    ).lowercase(Locale.ROOT)
                                } else {
                                    bookIndex?.searchChapters?.getOrNull(candCh)?.blocks?.firstOrNull()
                                        ?.probeNormalizedLower().orEmpty()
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
                                ReaderAnnotationLocator.normalizeForProbeMatch(
                                    mmap.readChapterText(candCh)
                                ).lowercase(Locale.ROOT)
                            } else {
                                bookIndex?.searchChapters?.getOrNull(candCh)?.blocks?.firstOrNull()
                                    ?.probeNormalizedLower().orEmpty()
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
                        if (next <= session.chapters.lastIndex && next !in this) add(next)
                    }
                }
                for (candCh in candidateChapters) {
                    val loaded = session.loadChapter(candCh)
                    val loc = ReaderAnnotationLocator.locateInBlocks(
                        blocks = loaded.blocks,
                        targetText = probe,
                        moonPosHint = moonPosHint,
                        compiledReplaceRules = compiledReplaceRules
                    )
                    if (loc != null) return@withContext Triple(candCh, loaded, loc)
                }
                null
            }
            if (resolved != null) {
                val (candCh, loaded, loc) = resolved
                AppLogger.d("ReaderJump", "Jump ch=$chapterIdx blk=$blockIdx probe='${probe.take(28)}' -> resolvedCh=$candCh blk=${loc.blockIndex}")
                val safeDest = loc.blockIndex.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
                val destOffsetPx = if (isBookmarkJump) {
                    if (candCh == base && safeDest == blockIdx) scrollOffsetPx.coerceAtLeast(0) else 0
                } else {
                    centeredScrollOffsetForList(listState)
                }
                onApplyLoadedChapter(candCh, loaded, safeDest, destOffsetPx)
                if (!isBookmarkJump) {
                    onFlashJumpBlock(candCh to safeDest)
                }
                launch(Dispatchers.IO) {
                    runCatching { onRepair(candCh, safeDest, loc.startOffset, loc.endOffset, loaded.title) }
                    session.prefetchAdjacent(candCh)
                }
                return@launch
            }
        }
        AppLogger.d("ReaderJump", "Jump fallback ch=$base blk=$blockIdx probe='${probe.take(28)}'")
        if (!isBookmarkJump) {
            onFlashJumpBlock(base to blockIdx)
        }
        onFallbackNavigate(base, blockIdx, if (blockIdx == 0 && scrollOffsetPx > 120) 0 else scrollOffsetPx)
    }
}
