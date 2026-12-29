package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.LocatedAnnotation
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.SearchHitTable
import com.omnitrack.app.data.repository.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReaderJumpMode {
    SEARCH,
    BOOKMARKS,
    HIGHLIGHTS,
    NOTES
}

data class ReaderJumpTarget(
    val chapterIndex: Int,
    val blockIndex: Int,
    val scrollOffsetPx: Int = 0,
    val matchText: String = "",
    val label: String = "",
    val occurrenceInChapter: Int = -1,
    val highlightId: Long = 0L,
    val startOffset: Int = -1,
    val endOffset: Int = -1,
    val bookmarkId: Long = 0L,
    val locatorJson: String? = null
)

data class ReaderJumpSession(
    val mode: ReaderJumpMode,
    val query: String,
    val targets: List<ReaderJumpTarget>,
    val currentIndex: Int,
    val originChapterIndex: Int,
    val originBlockIndex: Int,
    val originScrollOffsetPx: Int,
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
    val activeBlockIndex: Int = -1,
    val activeMatchStart: Int = -1,
    val activeMatchEnd: Int = -1,
    val searchHitTable: SearchHitTable? = null,
    val totalChapters: Int = 1,
    val searchChapterTitles: List<String> = emptyList(),
    val originLocatorJson: String? = null
) {
    val totalCount: Int
        get() = searchHitTable?.size ?: targets.size

    fun targetAt(index: Int): ReaderJumpTarget? {
        val tbl = searchHitTable
        if (tbl != null) {
            if (index !in 0 until tbl.size) return null
            val chIdx = tbl.chapterIndices[index]
            return ReaderJumpTarget(
                chapterIndex = chIdx,
                blockIndex = 0,
                matchText = "",
                label = searchChapterTitles.getOrNull(chIdx).orEmpty(),
                occurrenceInChapter = tbl.occurrencesInChapter[index]
            )
        }
        return targets.getOrNull(index)
    }
}

/**
 * Persistent OLED bottom navigator bar docked above the reading footer when jumping from
 * Search, Bookmarks, Highlights, or Notes. Dismissed ONLY by tapping X or pressing Back.
 */
@Composable
fun ReaderJumpNavigatorBar(
    session: ReaderJumpSession,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onReturnToList: () -> Unit,
    onReturnToOrigin: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val total = session.totalCount
    val displayPos = if (total > 0) "${(session.currentIndex + 1).coerceIn(1, total)} / $total" else "0 / 0"

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xF0121212))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
            .height(44.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Return to origin reading position button (where the user was before jumping)
        IconButton(onClick = onReturnToOrigin, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Undo,
                contentDescription = "Back to where I was",
                tint = Color(0xFFF3E58D),
                modifier = Modifier.size(20.dp)
            )
        }

        // Return to full Search / Bookmarks / Highlights / Notes list (icon only)
        IconButton(onClick = onReturnToList, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = if (session.mode == ReaderJumpMode.SEARCH) {
                    Icons.Filled.Search
                } else {
                    Icons.AutoMirrored.Filled.FormatListBulleted
                },
                contentDescription = "Return to list",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        // Prev / Counter / Next stepper
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = onPrevious,
                enabled = total > 1,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = "Previous",
                    tint = if (total > 1) Color.White else Color.White.copy(alpha = 0.3f),
                    modifier = Modifier.size(22.dp)
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = total > 0) { onReturnToList() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = displayPos,
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            IconButton(
                onClick = onNext,
                enabled = total > 1,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Next",
                    tint = if (total > 1) Color.White else Color.White.copy(alpha = 0.3f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Close (X) button
        IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Close navigator",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Hosts jump-bar stepping, search-hit caching, adjacent chapter prefetching, and annotation repair
 * outside `OmniReaderScreen` so the main reader stays well below ART's 16,384 DEX instruction limit.
 */
@Composable
fun ReaderJumpBarHost(
    jumpSes: ReaderJumpSession,
    activeJumpSession: () -> ReaderJumpSession?,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    activeJumpJob: () -> Job?,
    onActiveJumpJobChange: (Job?) -> Unit,
    activeSession: EpubBookSession,
    currentChapter: () -> com.omnitrack.app.data.reader.ParsedChapterContent?,
    currentChapterIndex: () -> Int,
    onLoadedChapter: (chIdx: Int, loaded: com.omnitrack.app.data.reader.ParsedChapterContent, destBlk: Int) -> Unit,
    chapterSearchHitsCache: HashMap<String, List<LocatedAnnotation>>,
    listState: LazyListState,
    scope: CoroutineScope,
    repository: MediaRepository,
    bookmarks: List<ReaderBookmarkEntity>,
    highlights: List<ReaderHighlightEntity>,
    onFlashJumpBlock: (Pair<Int, Int>?) -> Unit,
    onJumpToAnnotationAndRepair: (
        chapterIdx: Int,
        blockIdx: Int,
        matchText: String,
        scrollOffsetPx: Int,
        locatorJson: String?,
        isBookmarkJump: Boolean,
        onRepair: suspend (Int, Int, Int, Int, String) -> Unit
    ) -> Unit,
    continuousLeadingOffsetProvider: () -> Int = { 0 },
    onReturnToList: (ReaderJumpSession) -> Unit,
    onReturnToOrigin: (ReaderJumpSession) -> Unit,
    modifier: Modifier = Modifier
) {
    fun prefetchAroundJumpIndex(ses: ReaderJumpSession, centerIdx: Int) {
        val adjTargets = listOfNotNull(
            ses.targetAt(centerIdx + 1),
            ses.targetAt(centerIdx - 1)
        )
        if (adjTargets.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                adjTargets.forEach { adj ->
                    val targetCh = if (adj.chapterIndex == 0 && adj.blockIndex == 0 && adj.matchText.length >= 6) {
                        val probe = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(adj.matchText)
                            .firstOrNull()?.take(36).orEmpty()
                        val ftsHit = if (probe.length >= 4) activeSession.queryFtsCandidateChapters(probe)?.firstOrNull() else null
                        ftsHit ?: adj.chapterIndex
                    } else adj.chapterIndex
                    if (targetCh in activeSession.chapters.indices) runCatching { activeSession.loadChapter(targetCh) }
                    if (adj.blockIndex == 0) {
                        if (targetCh + 1 in activeSession.chapters.indices) runCatching { activeSession.loadChapter(targetCh + 1) }
                        if (targetCh - 1 in activeSession.chapters.indices) runCatching { activeSession.loadChapter(targetCh - 1) }
                    }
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
    ): LocatedAnnotation? {
        val cacheKey = "$chIdx|$query|$caseSens|$whole"
        val cachedHits = chapterSearchHitsCache[cacheKey]
        if (cachedHits != null) {
            return cachedHits.getOrNull(occIdx.coerceAtLeast(0)) ?: cachedHits.lastOrNull()
        }
        val allHits = ArrayList<LocatedAnnotation>()
        blocksList.forEachIndexed { blkIdx, blk ->
            val rawText = when (blk) {
                is EpubBlock.Paragraph -> blk.text
                is EpubBlock.Heading -> blk.text
                is EpubBlock.StyledBox -> blk.combinedPlainText()
                else -> null
            } ?: return@forEachIndexed
            ReaderAnnotationLocator.findSearchMatchesInText(rawText, query, caseSens, whole).forEach { r ->
                allHits.add(
                    LocatedAnnotation(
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
        val curSes = activeJumpSession() ?: return
        val target = curSes.targetAt(nextIdx) ?: return
        if (curSes.mode == ReaderJumpMode.SEARCH && curSes.query.isNotBlank()) {
            activeJumpJob()?.cancel()
            val activeCh = currentChapter()
            if (target.chapterIndex == currentChapterIndex() && activeCh != null && activeCh.blocks.isNotEmpty()) {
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
                onActiveJumpSessionChange(
                    curSes.copy(
                        currentIndex = nextIdx,
                        activeBlockIndex = destBlk,
                        activeMatchStart = loc?.startOffset ?: -1,
                        activeMatchEnd = loc?.endOffset ?: -1
                    )
                )
                onActiveJumpJobChange(
                    scope.launch {
                        val lead = continuousLeadingOffsetProvider().coerceAtLeast(0)
                        val targetItem = lead + destBlk
                        val centerOff = centeredScrollOffsetForList(listState)
                        val dist = kotlin.math.abs(targetItem - listState.firstVisibleItemIndex)
                        if (dist <= 24) {
                            listState.animateScrollToItem(targetItem, centerOff)
                        } else {
                            listState.scrollToItem(targetItem, centerOff)
                        }
                    }
                )
                prefetchAroundJumpIndex(curSes, nextIdx)
                return
            }
            onActiveJumpSessionChange(curSes.copy(currentIndex = nextIdx))
            onActiveJumpJobChange(
                scope.launch {
                    val (loaded, loc) = withContext(Dispatchers.Default) {
                        val ch = activeSession.loadChapter(target.chapterIndex)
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
                    onLoadedChapter(target.chapterIndex, loaded, destBlk)
                    val latest = activeJumpSession() ?: curSes
                    if (latest.mode == ReaderJumpMode.SEARCH && latest.currentIndex == nextIdx) {
                        onActiveJumpSessionChange(
                            latest.copy(
                                activeBlockIndex = destBlk,
                                activeMatchStart = loc?.startOffset ?: -1,
                                activeMatchEnd = loc?.endOffset ?: -1
                            )
                        )
                    }
                    prefetchAroundJumpIndex(latest, nextIdx)
                }
            )
            return
        }

        val isBmTarget = curSes.mode == ReaderJumpMode.BOOKMARKS || target.bookmarkId > 0L
        onActiveJumpSessionChange(curSes.copy(currentIndex = nextIdx))
        val activeCh = currentChapter()
        if (target.chapterIndex == currentChapterIndex() && activeCh != null && activeCh.blocks.isNotEmpty()) {
            val safeBlk = target.blockIndex.coerceIn(0, activeCh.blocks.lastIndex)
            val blockText = when (val b = activeCh.blocks[safeBlk]) {
                is EpubBlock.Paragraph -> b.text
                is EpubBlock.Heading -> b.text
                is EpubBlock.StyledBox -> b.combinedPlainText()
                else -> ""
            }
            val normProbe = ReaderAnnotationLocator.normalizeForProbeMatch(target.matchText).take(16)
            val normBlk = ReaderAnnotationLocator.normalizeForProbeMatch(blockText)
            val needsUnanchoredLocate = target.blockIndex == 0 &&
                (target.scrollOffsetPx > 120 || ReaderAnnotationLocator.extractMoonPosHint(target.locatorJson) != null) &&
                target.matchText.trim().length >= 3
            val exactNativeBookmark = isBmTarget && !needsUnanchoredLocate && (
                normProbe.length < 3 || normBlk.contains(normProbe, ignoreCase = true) || target.blockIndex > 0
            )
            if (exactNativeBookmark || (!needsUnanchoredLocate && (normProbe.length < 3 || normBlk.contains(normProbe, ignoreCase = true)))) {
                activeJumpJob()?.cancel()
                onFlashJumpBlock(null)
                onActiveJumpJobChange(
                    scope.launch {
                        val lead = continuousLeadingOffsetProvider().coerceAtLeast(0)
                        val targetItem = lead + safeBlk
                        val targetOff = if (isBmTarget) target.scrollOffsetPx.coerceAtLeast(0) else centeredScrollOffsetForList(listState)
                        val dist = kotlin.math.abs(targetItem - listState.firstVisibleItemIndex)
                        if (dist <= 24) {
                            listState.animateScrollToItem(targetItem, targetOff)
                        } else {
                            listState.scrollToItem(targetItem, targetOff)
                        }
                        if (!isBmTarget) {
                            onFlashJumpBlock(target.chapterIndex to safeBlk)
                        }
                    }
                )
                prefetchAroundJumpIndex(curSes, nextIdx)
                return
            }
        }
        onJumpToAnnotationAndRepair(
            target.chapterIndex,
            target.blockIndex,
            target.matchText,
            target.scrollOffsetPx,
            target.locatorJson,
            isBmTarget
        ) { rCh, rBlk, sOff, eOff, rTitle ->
            val keptOff = if (isBmTarget && rCh == target.chapterIndex && rBlk == target.blockIndex) target.scrollOffsetPx else 0
            val cur = activeJumpSession() ?: return@onJumpToAnnotationAndRepair
            if (cur.mode == curSes.mode && nextIdx in cur.targets.indices) {
                val updatedTargets = cur.targets.toMutableList()
                updatedTargets[nextIdx] = updatedTargets[nextIdx].copy(
                    chapterIndex = rCh,
                    blockIndex = rBlk,
                    scrollOffsetPx = keptOff,
                    startOffset = sOff,
                    endOffset = eOff
                )
                onActiveJumpSessionChange(cur.copy(targets = updatedTargets))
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
                            scrollOffsetPx = 0,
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
            val live = activeJumpSession() ?: return@ReaderJumpNavigatorBar
            val total = live.totalCount
            if (total > 0) {
                val nextIdx = if (live.currentIndex > 0) live.currentIndex - 1 else total - 1
                stepJumpTo(nextIdx)
            }
        },
        onNext = {
            val live = activeJumpSession() ?: return@ReaderJumpNavigatorBar
            val total = live.totalCount
            if (total > 0) {
                val nextIdx = (live.currentIndex + 1) % total
                stepJumpTo(nextIdx)
            }
        },
        onReturnToList = { onReturnToList(jumpSes) },
        onReturnToOrigin = { onReturnToOrigin(jumpSes) },
        onDismiss = { onActiveJumpSessionChange(null) },
        modifier = modifier
    )
}
