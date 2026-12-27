package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.ParsedChapterContent

/**
 * Pure bidirectional sliding-window planner for Optional Continuous Chapter Scroll in the Native
 * reader (matching top Android continuous readers such as BookStory & Mihon WebtoonReader).
 *
 * Flat LazyColumn layout when continuous scroll is active:
 * - Optional [leadingChapter] (`activeChapterIndex - 1`):
 *   - `0 until leadingChapter.blocks.size`: previous chapter blocks
 *   - `leadingChapter.blocks.size`: divider for the active chapter
 * - `leadingItemCount until leadingItemCount + activeBlocksCount`: active chapter blocks
 * - For each trailing chapter `t` (`N+1`, `N+2`, ...):
 *   - 1 divider item
 *   - `t.blocks.size` content block items
 */
object ReaderContinuousScrollPlanner {

    /** Minimum upcoming chapters buffered ahead so normal chapters never promote mid-fling. */
    const val MIN_TRAILING_CHAPTERS: Int = 2

    /** Chapters continuously appended ahead of the visible chapter (zero fling interruption). */
    const val FORWARD_LOOKAHEAD_CHAPTERS: Int = 3

    /** Chapters pre-buffered above the visible chapter once stationary for effortless upward flings. */
    const val BACKWARD_BUFFER_CHAPTERS: Int = 2

    /** Maximum chapters retained behind the visible chapter before idle trimming frees memory. */
    const val MAX_BEHIND_CHAPTERS_IDLE: Int = 4

    /** Maximum number of trailing chapters buffered below the active chapter at once. */
    const val MAX_TRAILING_CHAPTERS: Int = 8

    /** Cumulative word budget across trailing chapters before stopping lookahead. */
    const val TRAILING_WORD_BUDGET: Int = 1_200

    /** Maximum cumulative trailing blocks to keep LazyColumn composition light. */
    const val TRAILING_BLOCK_BUDGET: Int = 160

    data class WindowChapterSpan(
        val chapter: ParsedChapterContent,
        val startItemIndex: Int,
        val endItemIndexExclusive: Int
    )

    /**
     * Computes exact LazyColumn item index spans for an ordered continuous [windowChapters] list.
     * The first chapter in the window has no divider above it; each subsequent chapter has 1
     * divider item immediately before its blocks.
     */
    fun computeWindowSpans(windowChapters: List<ParsedChapterContent>): List<WindowChapterSpan> {
        if (windowChapters.isEmpty()) return emptyList()
        var cursor = 0
        return windowChapters.mapIndexed { idx, ch ->
            if (idx > 0) cursor += 1
            val start = cursor
            cursor += ch.blocks.size
            WindowChapterSpan(ch, start, cursor)
        }
    }

    /**
     * Maps [firstVisibleItemIndex] inside a multi-chapter continuous LazyColumn to the chapter
     * currently at the top of the viewport, without shifting items or interrupting flings.
     */
    fun resolveVisibleWindowChapter(
        firstVisibleItemIndex: Int,
        windowChapters: List<ParsedChapterContent>
    ): WindowChapterSpan? {
        if (windowChapters.isEmpty()) return null
        val spans = computeWindowSpans(windowChapters)
        for (i in spans.indices) {
            val sp = spans[i]
            val lower = if (i == 0) 0 else sp.startItemIndex - 1
            if (firstVisibleItemIndex in lower until sp.endItemIndexExclusive) {
                return sp
            }
        }
        return spans.last()
    }

    /** Returns the starting LazyColumn item index of [chapterIndex] inside [windowChapters]. */
    fun chapterStartItemIndex(windowChapters: List<ParsedChapterContent>, chapterIndex: Int): Int =
        computeWindowSpans(windowChapters).firstOrNull { it.chapter.chapterIndex == chapterIndex }?.startItemIndex ?: 0

    /** Number of LazyColumn items occupied by prepending or trimming one chapter at the front. */
    fun frontChapterItemDelta(chapter: ParsedChapterContent): Int = chapter.blocks.size + 1

    /**
     * Pure guard deciding whether backward pre-buffering / idle front trimming is safe to mutate
     * the continuous window. Must return false while a programmatic jump scroll is pending or the
     * user is actively scrolling so front shifts never fight an unapplied destination.
     */
    fun shouldAllowBackwardPrebuffer(
        continuousEnabled: Boolean,
        hasPendingJumpScroll: Boolean,
        isScrollInProgress: Boolean
    ): Boolean = continuousEnabled && !hasPendingJumpScroll && !isScrollInProgress

    /**
     * Pure guard deciding whether the silent active-chapter observer may promote a visible chapter.
     * Rejects promotions while a programmatic jump is still pending, before the user scrolls after
     * a reset, while a selection or front shift is active, or during the post-shift settle window.
     */
    fun shouldAllowSilentPromotion(
        hasUserScrolledSinceReset: Boolean,
        hasPendingJumpScroll: Boolean,
        hasActiveSelection: Boolean,
        pendingFrontShiftDelta: Int,
        firstVisibleItemIndex: Int,
        expectedPostShiftIndex: Int,
        isScrollInProgress: Boolean,
        nowMs: Long,
        suppressPromotionUntilMs: Long
    ): Boolean {
        if (!hasUserScrolledSinceReset) return false
        if (hasPendingJumpScroll) return false
        if (hasActiveSelection) return false
        if (pendingFrontShiftDelta != 0) return false
        if (expectedPostShiftIndex >= 0) {
            if (kotlin.math.abs(firstVisibleItemIndex - expectedPostShiftIndex) <= 1) return false
            if (!isScrollInProgress && nowMs < suppressPromotionUntilMs) return false
        } else if (!isScrollInProgress && nowMs < suppressPromotionUntilMs) {
            return false
        }
        return true
    }


    data class PromotedChapterTarget(
        val chapter: ParsedChapterContent,
        val blockIndex: Int,
        val scrollOffsetPx: Int,
        val trailingPosition: Int,
        val isLeading: Boolean = false
    )

    fun leadingItemCount(leadingChapter: ParsedChapterContent?): Int =
        if (leadingChapter != null) leadingChapter.blocks.size + 1 else 0

    suspend fun loadTrailingChapters(
        activeChapterIndex: Int,
        totalChapters: Int,
        loadChapter: suspend (Int) -> ParsedChapterContent
    ): List<ParsedChapterContent> {
        if (totalChapters <= 1 || activeChapterIndex < 0 || activeChapterIndex >= totalChapters - 1) {
            return emptyList()
        }
        val result = ArrayList<ParsedChapterContent>(4)
        var cumulativeWords = 0
        var cumulativeBlocks = 0
        var nextIdx = activeChapterIndex + 1
        while (nextIdx < totalChapters && result.size < MAX_TRAILING_CHAPTERS) {
            val loaded = runCatching { loadChapter(nextIdx) }.getOrNull() ?: break
            result.add(loaded)
            cumulativeWords += loaded.wordCount.coerceAtLeast(1)
            cumulativeBlocks += loaded.blocks.size.coerceAtLeast(1)
            nextIdx++
            if (result.size >= MIN_TRAILING_CHAPTERS &&
                (cumulativeWords >= TRAILING_WORD_BUDGET || cumulativeBlocks >= TRAILING_BLOCK_BUDGET)
            ) {
                break
            }
        }
        return result
    }

    /**
     * Resolves whether [firstVisibleItemIndex] has moved out of the active chapter into either
     * [leadingChapter] (upward continuous scroll) or one of [trailingChapters] (downward scroll).
     */
    fun resolveWindowTarget(
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
        leadingChapter: ParsedChapterContent?,
        activeBlocksCount: Int,
        trailingChapters: List<ParsedChapterContent>
    ): PromotedChapterTarget? {
        val leadCount = leadingItemCount(leadingChapter)
        if (leadingChapter != null && firstVisibleItemIndex < leadingChapter.blocks.size) {
            return PromotedChapterTarget(
                chapter = leadingChapter,
                blockIndex = firstVisibleItemIndex.coerceIn(0, (leadingChapter.blocks.size - 1).coerceAtLeast(0)),
                scrollOffsetPx = firstVisibleItemScrollOffset.coerceAtLeast(0),
                trailingPosition = -1,
                isLeading = true
            )
        }
        if (trailingChapters.isEmpty()) return null
        var cursor = leadCount + activeBlocksCount
        if (firstVisibleItemIndex <= cursor) return null

        trailingChapters.forEachIndexed { trailingIdx, chapter ->
            val dividerIdx = cursor
            val contentStart = dividerIdx + 1
            val contentCount = chapter.blocks.size
            val contentEndExclusive = contentStart + contentCount
            if (firstVisibleItemIndex == dividerIdx) {
                return if (trailingIdx > 0) {
                    PromotedChapterTarget(
                        chapter = chapter,
                        blockIndex = 0,
                        scrollOffsetPx = 0,
                        trailingPosition = trailingIdx,
                        isLeading = false
                    )
                } else {
                    null
                }
            }
            if (firstVisibleItemIndex in contentStart until contentEndExclusive) {
                return PromotedChapterTarget(
                    chapter = chapter,
                    blockIndex = (firstVisibleItemIndex - contentStart).coerceIn(0, (contentCount - 1).coerceAtLeast(0)),
                    scrollOffsetPx = firstVisibleItemScrollOffset.coerceAtLeast(0),
                    trailingPosition = trailingIdx,
                    isLeading = false
                )
            }
            cursor = contentEndExclusive
        }

        val lastIdx = trailingChapters.lastIndex
        val lastChapter = trailingChapters[lastIdx]
        return PromotedChapterTarget(
            chapter = lastChapter,
            blockIndex = (lastChapter.blocks.size - 1).coerceAtLeast(0),
            scrollOffsetPx = 0,
            trailingPosition = lastIdx,
            isLeading = false
        )
    }

    /** Backwards-compatible forward-only overload (when no leading chapter is prepended). */
    fun resolvePromotion(
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
        activeBlocksCount: Int,
        trailingChapters: List<ParsedChapterContent>
    ): PromotedChapterTarget? = resolveWindowTarget(
        firstVisibleItemIndex = firstVisibleItemIndex,
        firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
        leadingChapter = null,
        activeBlocksCount = activeBlocksCount,
        trailingChapters = trailingChapters
    )

    /**
     * Decides when to execute the silent sliding-window shift:
     * - Immediately once scroll settles (`!isScrollInProgress`) so fling momentum is NEVER
     *   interrupted mid-scroll when crossing into the adjacent previous or next chapter, OR
     * - Proactively mid-scroll ONLY when approaching the outer edge of the buffered window
     *   (`trailingPosition >= 1` going down, or `blockIndex <= 1` in leading chapter going up
     *   when an even earlier chapter exists).
     */
    fun shouldPromoteNow(
        target: PromotedChapterTarget,
        isScrollInProgress: Boolean,
        trailingCount: Int,
        totalChapters: Int
    ): Boolean {
        if (!isScrollInProgress) return true
        if (target.isLeading) {
            return target.chapter.chapterIndex > 0 && target.blockIndex <= 1
        }
        return target.trailingPosition >= 1
    }
}

@Composable
internal fun ReaderContinuousChapterDivider(
    chapterTitle: String,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    val cleanTitle = chapterTitle.trim()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                thickness = 0.75.dp,
                color = textColor.copy(alpha = 0.16f)
            )
            if (cleanTitle.isNotEmpty()) {
                Text(
                    text = cleanTitle,
                    color = textColor.copy(alpha = 0.48f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
            HorizontalDivider(
                modifier = Modifier.weight(1f),
                thickness = 0.75.dp,
                color = textColor.copy(alpha = 0.16f)
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}
