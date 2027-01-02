package com.omnitrack.app.ui.screens.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Pure helper functions for TOC chapter labeling and multi-range selection.
 * Always displays real EPUB TOC titles instead of raw internal spine offsets.
 */
object TtsTocSelectionHelpers {

    fun cleanChapterTitle(entry: FishPregenChapterPickerEntry?, fallbackIndex: Int): String {
        val raw = entry?.title?.trim().orEmpty()
        return raw.ifBlank { "Chapter ${fallbackIndex + 1}" }
    }

    fun formatScopeLabel(
        chapters: List<FishPregenChapterPickerEntry>,
        selectedIndices: List<Int>,
        isWholeBook: Boolean = false
    ): String {
        if (selectedIndices.isEmpty()) return "No chapters"
        val sorted = selectedIndices.distinct().sorted()
        val byIndex = chapters.associateBy { it.chapterIndex }
        if (sorted.size == 1) {
            val idx = sorted.first()
            return cleanChapterTitle(byIndex[idx], idx)
        }
        if (isWholeBook || (chapters.isNotEmpty() && sorted.size == chapters.size)) {
            return "Whole book (${sorted.size} ch.)"
        }
        val firstTitle = compactTitle(cleanChapterTitle(byIndex[sorted.first()], sorted.first()), 28)
        val lastTitle = compactTitle(cleanChapterTitle(byIndex[sorted.last()], sorted.last()), 28)
        val isContiguous = sorted.last() - sorted.first() + 1 == sorted.size
        return if (isContiguous) {
            "$firstTitle \u2013 $lastTitle (${sorted.size} ch.)"
        } else {
            "$firstTitle + ${sorted.size - 1} more (${sorted.size} ch.)"
        }
    }

    fun toggleSingle(selected: Set<Int>, index: Int): Set<Int> =
        if (index in selected) selected - index else selected + index

    fun applyRangeSelection(selected: Set<Int>, anchorIndex: Int, targetIndex: Int): Set<Int> {
        val lo = minOf(anchorIndex, targetIndex)
        val hi = maxOf(anchorIndex, targetIndex)
        return selected + (lo..hi)
    }

    /**
     * Progressively selects the next [step] chapters:
     * - If nothing is selected yet (or only a single chapter before [currentIndex]), selects [currentIndex]..+step-1.
     * - On repeated taps, extends by another [step] chapters past the highest currently selected chapter.
     */
    fun extendNextChapters(selected: Set<Int>, currentIndex: Int, maxIndex: Int, step: Int = 20): Set<Int> {
        if (maxIndex < 0 || step <= 0) return selected
        val safeCur = currentIndex.coerceIn(0, maxIndex)
        if (selected.isEmpty()) {
            val end = (safeCur + step - 1).coerceAtMost(maxIndex)
            return (safeCur..end).toSet()
        }
        val highest = selected.maxOrNull() ?: safeCur
        val start = if (highest < safeCur) safeCur else (highest + 1).coerceAtMost(maxIndex)
        val end = (start + step - 1).coerceAtMost(maxIndex)
        return selected + (start..end)
    }

    private fun compactTitle(title: String, maxLen: Int): String =
        if (title.length <= maxLen) title else title.take(maxLen - 1).trimEnd() + "\u2026"
}

/**
 * Full-screen TOC-style chapter selector supporting single toggles, long-press range selection,
 * skipping chapters, and selecting multiple separate ranges.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TtsTocChapterPickerDialog(
    bookTitle: String,
    chapters: List<FishPregenChapterPickerEntry>,
    currentChapterIndex: Int,
    initialSelectedIndices: Set<Int>,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit
) {
    val palette = rememberTtsMenuPalette()
    var selected by remember(initialSelectedIndices) { mutableStateOf(initialSelectedIndices) }
    var rangeAnchor by remember { mutableStateOf<Int?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val filtered = remember(chapters, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) chapters
        else chapters.filter {
            it.title.contains(q, ignoreCase = true) ||
                (it.chapterIndex + 1).toString() == q
        }
    }

    LaunchedEffect(Unit) {
        val targetPos = chapters.indexOfFirst { it.chapterIndex == currentChapterIndex }.coerceAtLeast(0)
        if (targetPos > 2) {
            listState.scrollToItem((targetPos - 2).coerceAtLeast(0))
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        BackHandler(enabled = true) {
            if (rangeAnchor != null) {
                rangeAnchor = null
            } else {
                onDismiss()
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.textPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Select Chapters (TOC)",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$bookTitle · ${selected.size} selected",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    enabled = selected.isNotEmpty(),
                    onClick = { onConfirm(selected.sorted()) }
                ) {
                    Text(
                        text = "Done (${selected.size})",
                        color = if (selected.isNotEmpty()) palette.accent else palette.textMuted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            HorizontalDivider(color = palette.dividerStrong)

            // Search bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.subtleFill)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(palette.accent),
                    decorationBox = { inner ->
                        if (searchQuery.isEmpty()) {
                            Text("Search chapters by TOC title…", color = palette.textMuted, fontSize = 13.5.sp)
                        }
                        inner()
                    },
                    modifier = Modifier.weight(1f)
                )
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear", tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                    }
                }
            }

            // Quick shortcuts row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val maxIdx = (chapters.size - 1).coerceAtLeast(0)
                val safeCur = currentChapterIndex.coerceIn(0, maxIdx)
                TextButton(onClick = {
                    rangeAnchor = null
                    selected = setOf(safeCur)
                }) { Text("Current", color = palette.accent, fontSize = 12.sp, maxLines = 1, softWrap = false) }
                TextButton(onClick = {
                    rangeAnchor = null
                    selected = TtsTocSelectionHelpers.extendNextChapters(selected, safeCur, maxIdx, step = 20)
                }) { Text("+20 Ch.", color = palette.accent, fontSize = 12.sp, maxLines = 1, softWrap = false) }
                TextButton(onClick = {
                    rangeAnchor = null
                    selected = chapters.map { it.chapterIndex }.toSet()
                }) { Text("All", color = palette.textPrimary, fontSize = 12.sp, maxLines = 1, softWrap = false) }
                TextButton(onClick = {
                    rangeAnchor = null
                    selected = emptySet()
                }) { Text("Clear", color = palette.textSecondary, fontSize = 12.sp, maxLines = 1, softWrap = false) }
            }

            // Range-anchor helper banner
            val anchor = rangeAnchor
            val helperText = if (anchor != null) {
                val anchorEntry = chapters.firstOrNull { it.chapterIndex == anchor }
                val anchorTitle = TtsTocSelectionHelpers.cleanChapterTitle(anchorEntry, anchor)
                "Range start: $anchorTitle — tap or long-press the end chapter"
            } else {
                "Tap to toggle · Long-press any chapter to select a range (skip or add multiple ranges)"
            }
            Text(
                text = helperText,
                color = if (anchor != null) palette.accent else palette.textMuted,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            HorizontalDivider(color = palette.divider)

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                items(filtered, key = { it.chapterIndex }) { ch ->
                    val isSel = ch.chapterIndex in selected
                    val isAnchor = rangeAnchor == ch.chapterIndex
                    val isCurrent = ch.chapterIndex == currentChapterIndex
                    val title = TtsTocSelectionHelpers.cleanChapterTitle(ch, ch.chapterIndex)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                when {
                                    isAnchor -> palette.accent.copy(alpha = 0.24f)
                                    isSel -> palette.selectedFill
                                    else -> Color.Transparent
                                }
                            )
                            .combinedClickable(
                                onClick = {
                                    val curAnchor = rangeAnchor
                                    if (curAnchor != null) {
                                        selected = TtsTocSelectionHelpers.applyRangeSelection(selected, curAnchor, ch.chapterIndex)
                                        rangeAnchor = null
                                    } else {
                                        selected = TtsTocSelectionHelpers.toggleSingle(selected, ch.chapterIndex)
                                    }
                                },
                                onLongClick = {
                                    val curAnchor = rangeAnchor
                                    if (curAnchor != null) {
                                        selected = TtsTocSelectionHelpers.applyRangeSelection(selected, curAnchor, ch.chapterIndex)
                                        rangeAnchor = null
                                    } else {
                                        rangeAnchor = ch.chapterIndex
                                        selected = selected + ch.chapterIndex
                                    }
                                }
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                color = if (isSel || isAnchor) palette.accent else palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = if (isSel || isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isCurrent || isAnchor) {
                                Text(
                                    text = if (isAnchor) "Range anchor — pick end chapter" else "Current reading chapter",
                                    color = palette.accent,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        if (isSel) {
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Selected",
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = palette.divider)
                }
            }
        }
    }
}
