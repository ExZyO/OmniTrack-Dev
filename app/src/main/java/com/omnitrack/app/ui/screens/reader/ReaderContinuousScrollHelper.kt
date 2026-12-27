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
 * Pure planner & promotion math for Optional Continuous Chapter Scroll in the Native reader.
 *
 * Appends upcoming spine chapters below the active chapter inside the same LazyColumn so
 * tiny front-matter pages (Copyright, Title Page, Epigraph, Dramatis Personae) and normal
 * consecutive chapters scroll as one uninterrupted stream without altering any chapterIndex
 * or blockIndex stored in bookmarks, highlights, notes, TOC, or Readium handoffs.
 */
object ReaderContinuousScrollPlanner {

    /** Minimum upcoming chapters buffered ahead so normal chapters never promote mid-fling. */
    const val MIN_TRAILING_CHAPTERS: Int = 2

    /** Maximum number of trailing chapters buffered below the active chapter at once. */
    const val MAX_TRAILING_CHAPTERS: Int = 8

    /** Cumulative word budget across trailing chapters before stopping lookahead. */
    const val TRAILING_WORD_BUDGET: Int = 1_200

    /** Maximum cumulative trailing blocks to keep LazyColumn composition light. */
    const val TRAILING_BLOCK_BUDGET: Int = 160

    data class PromotedChapterTarget(
        val chapter: ParsedChapterContent,
        val blockIndex: Int,
        val scrollOffsetPx: Int,
        val trailingPosition: Int
    )

    /**
     * Loads at least 1 following chapter (if available) and continues appending short
     * consecutive spine chapters (such as split front-matter pages) until the word, block,
     * or chapter budget is reached.
     */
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
     * Resolves whether [firstVisibleItemIndex] has scrolled past the active chapter's
     * [activeBlocksCount] blocks into one of the [trailingChapters].
     *
     * Flat LazyColumn layout:
     * - `0 until activeBlocksCount`: active chapter blocks
     * - For each trailing chapter `t`:
     *   - 1 divider item
     *   - `t.blocks.size` content block items
     *
     * Returns `null` while the viewport is still inside the active chapter or sitting on
     * the very first divider before entering the next chapter's content.
     */
    fun resolvePromotion(
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
        activeBlocksCount: Int,
        trailingChapters: List<ParsedChapterContent>
    ): PromotedChapterTarget? {
        if (trailingChapters.isEmpty()) return null
        var cursor = activeBlocksCount
        if (firstVisibleItemIndex <= cursor) return null

        trailingChapters.forEachIndexed { trailingIdx, chapter ->
            val dividerIdx = cursor
            val contentStart = dividerIdx + 1
            val contentCount = chapter.blocks.size
            val contentEndExclusive = contentStart + contentCount
            if (firstVisibleItemIndex == dividerIdx) {
                // Sitting on the divider of a later trailing chapter (trailingIdx >= 1)
                return if (trailingIdx > 0) {
                    PromotedChapterTarget(
                        chapter = chapter,
                        blockIndex = 0,
                        scrollOffsetPx = 0,
                        trailingPosition = trailingIdx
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
                    trailingPosition = trailingIdx
                )
            }
            cursor = contentEndExclusive
        }

        // Scrolled all the way past the last trailing chapter item
        val lastIdx = trailingChapters.lastIndex
        val lastChapter = trailingChapters[lastIdx]
        return PromotedChapterTarget(
            chapter = lastChapter,
            blockIndex = (lastChapter.blocks.size - 1).coerceAtLeast(0),
            scrollOffsetPx = 0,
            trailingPosition = lastIdx
        )
    }

    /**
     * Decides when to execute the silent chapter promotion:
     * - Immediately once scroll settles (`!isScrollInProgress`) so fling momentum is NEVER
     *   interrupted mid-scroll when crossing into the immediate next chapter, OR
     * - Proactively mid-scroll ONLY once the reader has already scrolled past the first trailing
     *   chapter into the 2nd trailing chapter (`trailingPosition >= 1`).
     */
    fun shouldPromoteNow(
        target: PromotedChapterTarget,
        isScrollInProgress: Boolean,
        trailingCount: Int,
        totalChapters: Int
    ): Boolean {
        if (!isScrollInProgress) return true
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
