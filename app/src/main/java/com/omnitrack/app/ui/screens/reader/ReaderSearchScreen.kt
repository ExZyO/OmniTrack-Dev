package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderSearchDirection
import com.omnitrack.app.data.reader.ReaderSearchEngine
import com.omnitrack.app.data.reader.ReaderSearchMatch
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.SearchableChapter
import com.omnitrack.app.data.reader.SearchableChapterBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Full-screen Instant Search screen with Details cinematic blurred backdrop,
 * History button beside the search bar (opening full history with Clear All and per-item delete),
 * Search Backwards / Search Ahead, Case Sensitive, and Whole Word toggles.
 */
@Composable
fun ReaderSearchScreen(
    coverModel: String?,
    bookIndex: EpubBookIndex?,
    indexProgress: Pair<Int, Int>,
    currentChapterIndex: Int,
    searchHistory: List<String>,
    onAddSearchHistory: (String) -> Unit,
    onRemoveSearchHistoryItem: (String) -> Unit,
    onClearSearchHistory: () -> Unit,
    onJumpToMatch: (ReaderSearchMatch) -> Unit,
    onDismiss: () -> Unit,
    onJumpToMatchWithContext: ((ReaderSearchMatch, List<ReaderSearchMatch>, String) -> Unit)? = null,
    onJumpToMatchWithOptions: ((ReaderSearchMatch, List<ReaderSearchMatch>, String, Boolean, Boolean) -> Unit)? = null,
    onQueryFtsCandidates: (suspend (String) -> Set<Int>?)? = null,
    compiledReplaceRules: List<CompiledReplaceRule> = emptyList(),
    currentChapter: ParsedChapterContent? = null,
    initialQuery: String = ""
) {
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var direction by remember { mutableStateOf(ReaderSearchDirection.ALL) }
    var caseSensitive by remember { mutableStateOf(false) }
    var wholeWord by remember { mutableStateOf(false) }
    var showHistoryView by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var matches by remember { mutableStateOf<List<ReaderSearchMatch>>(emptyList()) }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val resultsListState = rememberLazyListState()
    val numberFmt = remember { java.text.NumberFormat.getIntegerInstance(java.util.Locale.US) }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(120L)
        runCatching { searchFocusRequester.requestFocus() }
        runCatching { keyboardController?.show() }
    }

    var searchableChaptersWithRules by remember { mutableStateOf<List<SearchableChapter>?>(null) }
    LaunchedEffect(bookIndex, compiledReplaceRules) {
        val idx = bookIndex
        if (idx == null || compiledReplaceRules.isEmpty()) {
            searchableChaptersWithRules = null
            return@LaunchedEffect
        }
        searchableChaptersWithRules = withContext(Dispatchers.Default) {
            idx.searchChapters.map { ch ->
                ch.copy(
                    blocks = ch.blocks.map { blk ->
                        blk.copy(text = ReaderTextReplacer.apply(blk.text, compiledReplaceRules))
                    }
                )
            }
        }
    }

    LaunchedEffect(query, direction, caseSensitive, wholeWord, bookIndex, currentChapter, currentChapterIndex, searchableChaptersWithRules, compiledReplaceRules) {
        val q = query.trim()
        val idx = bookIndex
        if (q.isEmpty()) {
            isSearching = false
            matches = emptyList()
            return@LaunchedEffect
        }
        isSearching = true
        try {
            kotlinx.coroutines.delay(if (q.length == 1) 180L else 80L)
            val baseChapters = if (idx != null && idx.totalChars > 0) {
                if (compiledReplaceRules.isEmpty()) idx.searchChapters
                else searchableChaptersWithRules ?: idx.searchChapters
            } else if (currentChapter != null) {
                val fallbackText = buildString {
                    currentChapter.blocks.forEach { blk ->
                        val piece = when (blk) {
                            is EpubBlock.Paragraph -> blk.text
                            is EpubBlock.Heading -> blk.text
                            is EpubBlock.StyledBox -> blk.combinedPlainText()
                            else -> ""
                        }
                        if (piece.isNotBlank()) {
                            if (isNotEmpty()) append('\n')
                            append(piece)
                        }
                    }
                }
                if (fallbackText.isBlank()) {
                    matches = emptyList()
                    return@LaunchedEffect
                }
                listOf(
                    SearchableChapter(
                        chapterIndex = currentChapter.chapterIndex,
                        chapterTitle = currentChapter.title,
                        blocks = listOf(SearchableChapterBlock(0, fallbackText))
                    )
                )
            } else {
                matches = emptyList()
                return@LaunchedEffect
            }
            val found = withContext(Dispatchers.Default) {
                runCatching {
                    // Use on-disk SQLite FTS4 to narrow whole-word searches across 1,000+ chapters in ~1–3ms
                    val ftsCandidates = if (
                        wholeWord &&
                        compiledReplaceRules.isEmpty() &&
                        idx != null &&
                        onQueryFtsCandidates != null &&
                        q.length >= 2
                    ) {
                        onQueryFtsCandidates(q)
                    } else null

                    ReaderSearchEngine.searchFast(
                        chapters = baseChapters,
                        query = q,
                        currentChapterIndex = currentChapterIndex,
                        currentBlockIndex = 0,
                        direction = direction,
                        caseSensitive = caseSensitive,
                        wholeWord = wholeWord,
                        maxResults = 50_000,
                        candidateChapterIndices = ftsCandidates,
                        isCancelled = { !coroutineContext.isActive }
                    )
                }.getOrDefault(emptyList())
            }
            if (coroutineContext.isActive) {
                matches = found
            }
        } finally {
            if (coroutineContext.isActive) {
                isSearching = false
            }
        }
    }

    ReaderCinematicBackdrop(coverModel = coverModel) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top bar with Back + Search Field + History Clock button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (showHistoryView) showHistoryView = false else onDismiss()
                }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            if (showHistoryView && it.isNotBlank()) showHistoryView = false
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            if (query.isNotBlank()) onAddSearchHistory(query.trim())
                            runCatching { keyboardController?.hide() }
                        }),
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text(
                                    text = "Search in book…",
                                    color = Color.White.copy(alpha = 0.55f),
                                    fontSize = 15.sp
                                )
                            }
                            inner()
                        },
                        modifier = Modifier.weight(1f).focusRequester(searchFocusRequester)
                    )
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                Spacer(Modifier.width(4.dp))

                // History clock button next to search bar
                IconButton(onClick = { showHistoryView = !showHistoryView }) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = "Search History",
                        tint = Color.White
                    )
                }
            }

            // Indexing progress bar if still building
            if (bookIndex == null && indexProgress.second > 0) {
                val frac = (indexProgress.first.toFloat() / indexProgress.second.coerceAtLeast(1)).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            }

            if (showHistoryView) {
                // Full Search History screen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Search History",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (searchHistory.isNotEmpty()) {
                        Text(
                            text = "Clear All",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onClearSearchHistory() }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                if (searchHistory.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No recent searches yet.",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 14.sp
                        )
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(searchHistory, key = { it }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        query = item
                                        showHistoryView = false
                                    }
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onRemoveSearchHistoryItem(item) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Delete history item",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        }
                    }
                }
            } else {
                // Soft Details-style rounded filter controls (2 compact rows)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchFilterOption(
                        label = "All",
                        selected = direction == ReaderSearchDirection.ALL,
                        onClick = { direction = ReaderSearchDirection.ALL },
                        modifier = Modifier.weight(1f)
                    )
                    SearchFilterOption(
                        label = "Backwards",
                        selected = direction == ReaderSearchDirection.BACKWARDS,
                        onClick = { direction = ReaderSearchDirection.BACKWARDS },
                        modifier = Modifier.weight(1f)
                    )
                    SearchFilterOption(
                        label = "Ahead",
                        selected = direction == ReaderSearchDirection.AHEAD,
                        onClick = { direction = ReaderSearchDirection.AHEAD },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchFilterOption(
                        label = "Case Sensitive",
                        selected = caseSensitive,
                        onClick = { caseSensitive = !caseSensitive },
                        modifier = Modifier.weight(1f)
                    )
                    SearchFilterOption(
                        label = "Whole Word",
                        selected = wholeWord,
                        onClick = { wholeWord = !wholeWord },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                if (query.isNotBlank()) {
                    val countFormatted = if (matches.size >= 50_000) "50,000+" else numberFmt.format(matches.size)
                    val statusLabel = when {
                        isSearching -> if (bookIndex == null && indexProgress.second > 0) {
                            "Searching… (indexing ${indexProgress.first}/${indexProgress.second})"
                        } else {
                            "Searching…"
                        }
                        bookIndex == null -> {
                            if (matches.isNotEmpty()) {
                                "$countFormatted matches in current chapter (indexing ${indexProgress.first}/${indexProgress.second}…)"
                            } else if (indexProgress.second > 0) {
                                "Indexing book (${indexProgress.first}/${indexProgress.second})…"
                            } else {
                                "Indexing book…"
                            }
                        }
                        else -> "$countFormatted matches"
                    }
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isSearching || bookIndex == null) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 1.8.dp,
                                color = Color.White
                            )
                        }
                        Text(
                            text = statusLabel,
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 12.sp
                        )
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = resultsListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(end = 12.dp, bottom = 24.dp)
                    ) {
                        items(matches) { match ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val cleanQ = query.trim()
                                        if (cleanQ.isNotBlank()) onAddSearchHistory(cleanQ)
                                        if (onJumpToMatchWithOptions != null) {
                                            onJumpToMatchWithOptions(match, matches, cleanQ, caseSensitive, wholeWord)
                                        } else if (onJumpToMatchWithContext != null) {
                                            onJumpToMatchWithContext(match, matches, cleanQ)
                                        } else {
                                            onJumpToMatch(match)
                                        }
                                        onDismiss()
                                    }
                                    .padding(horizontal = 18.dp, vertical = 12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = match.chapterTitle,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${match.progressPercent.toInt()}%",
                                        color = Color.White.copy(alpha = 0.8f),
                                        fontSize = 12.sp
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = match.snippet,
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        }
                    }
                    ReaderListFastScrollbar(
                        listState = resultsListState,
                        totalItems = matches.size,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchFilterOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.10f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
