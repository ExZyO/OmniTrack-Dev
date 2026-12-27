package com.omnitrack.app.ui.screens.reader

import android.util.LruCache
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
import androidx.compose.foundation.layout.displayCutoutPadding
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
import com.omnitrack.app.data.reader.BookTextMmapStore
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderSearchDirection
import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.data.reader.ReaderSearchEngine
import com.omnitrack.app.data.reader.ReaderSearchMatch
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.reader.SearchHitTable
import com.omnitrack.app.data.reader.SearchableChapter
import com.omnitrack.app.data.reader.SearchableChapterBlock
import kotlinx.coroutines.CancellationException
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
    onJumpToSearchHitTable: ((hitIndex: Int, table: SearchHitTable, query: String, caseSensitive: Boolean, wholeWord: Boolean, totalChapters: Int, titles: List<String>) -> Unit)? = null,
    textMmapStore: BookTextMmapStore? = null,
    rulesAlreadyAppliedInStore: Boolean = false,
    onEnsureRulesMmapStore: (suspend () -> BookTextMmapStore?)? = null,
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
    var hitTable by remember { mutableStateOf<SearchHitTable?>(null) }
    var fallbackMatches by remember { mutableStateOf<List<ReaderSearchMatch>>(emptyList()) }
    var builtRulesStore by remember(compiledReplaceRules) { mutableStateOf<BookTextMmapStore?>(null) }
    val activeTextStore = builtRulesStore ?: textMmapStore
    val activeRulesAlreadyApplied = (builtRulesStore != null) || rulesAlreadyAppliedInStore
    var lastCompletedQuery by remember { mutableStateOf("") }
    var lastCompletedDir by remember { mutableStateOf(ReaderSearchDirection.ALL) }
    var lastCompletedCase by remember { mutableStateOf(false) }
    var lastCompletedWhole by remember { mutableStateOf(false) }
    var lastCompletedStore by remember { mutableStateOf<BookTextMmapStore?>(null) }
    var lastCompletedTable by remember { mutableStateOf<SearchHitTable?>(null) }
    val snippetCache = remember { LruCache<Int, ReaderSearchMatch>(96) }
    val chapterTextCache = remember {
        object : LruCache<Int, String>(2 * 1024 * 1024) {
            override fun sizeOf(key: Int, value: String): Int = (value.length * 2).coerceAtLeast(1)
        }
    }
    var snippetCacheVersion by remember { mutableStateOf(0) }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val resultsListState = rememberLazyListState()
    val numberFmt = remember { java.text.NumberFormat.getIntegerInstance(java.util.Locale.US) }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(120L)
        runCatching { searchFocusRequester.requestFocus() }
        runCatching { keyboardController?.show() }
    }

    // Lazily ensure rules-applied mmap store exists when opening search on a book with active replace rules
    LaunchedEffect(compiledReplaceRules, textMmapStore) {
        val builder = onEnsureRulesMmapStore
        if (builder != null && textMmapStore != null && builtRulesStore == null) {
            val ready = withContext(Dispatchers.IO) { builder() }
            if (ready != null) {
                builtRulesStore = ready
            }
        }
    }

    // Hint the OS kernel to prefetch the active mmap file into RAM while the keyboard opens
    LaunchedEffect(activeTextStore) {
        val store = activeTextStore ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            com.omnitrack.app.data.reader.NativeBookSearchBridge.prefetchSafely(store.rawMappedBuffer())
        }
    }

    LaunchedEffect(query, direction, caseSensitive, wholeWord, bookIndex, activeTextStore, activeRulesAlreadyApplied, currentChapter, currentChapterIndex, compiledReplaceRules) {
        val q = query.trim()
        val idx = bookIndex
        snippetCache.evictAll()
        snippetCacheVersion++
        if (q.isEmpty()) {
            isSearching = false
            hitTable = null
            fallbackMatches = emptyList()
            lastCompletedQuery = ""
            lastCompletedTable = null
            return@LaunchedEffect
        }
        isSearching = true
        try {
            val canTryIncremental = activeTextStore != null &&
                activeTextStore === lastCompletedStore &&
                lastCompletedTable != null &&
                !lastCompletedTable!!.isTruncated &&
                lastCompletedQuery.isNotEmpty() &&
                q.length > lastCompletedQuery.length &&
                direction == lastCompletedDir &&
                caseSensitive == lastCompletedCase &&
                wholeWord == lastCompletedWhole &&
                q.startsWith(lastCompletedQuery, ignoreCase = !caseSensitive) &&
                (activeRulesAlreadyApplied || compiledReplaceRules.isEmpty())
            kotlinx.coroutines.delay(if (canTryIncremental) 0L else if (q.length == 1) 120L else 80L)
            if (activeTextStore != null && idx != null && idx.totalChars > 0) {
                val effectiveSearchRules = if (activeRulesAlreadyApplied) {
                    emptyList()
                } else {
                    ReaderTextReplacer.filterForSearchQuery(compiledReplaceRules, q)
                }
                val searchStartMs = System.currentTimeMillis()
                var finalStats: com.omnitrack.app.data.reader.ReaderSearchStats? = null
                var finalHits = 0
                var finalTotal = 0
                var usedFts = false
                var usedNarrow = false
                var wasCancelled = false
                val foundTable = try {
                    withContext(Dispatchers.Default) {
                        val narrowed = if (canTryIncremental && effectiveSearchRules.isEmpty()) {
                            ReaderSearchEngine.narrowSearchHits(
                                store = activeTextStore,
                                prevTable = lastCompletedTable!!,
                                prevQuery = lastCompletedQuery,
                                newQuery = q,
                                caseSensitive = caseSensitive,
                                wholeWord = wholeWord,
                                isCancelled = { !coroutineContext.isActive }
                            )
                        } else null
                        if (narrowed != null) {
                            usedNarrow = true
                            finalHits = narrowed.size
                            finalTotal = narrowed.totalMatchCount
                            return@withContext narrowed
                        }
                        val ftsCandidates = if (
                            wholeWord &&
                            effectiveSearchRules.isEmpty() &&
                            !activeRulesAlreadyApplied &&
                            onQueryFtsCandidates != null &&
                            q.length >= 2
                        ) {
                            onQueryFtsCandidates(q)
                        } else null
                        usedFts = ftsCandidates != null
                        val tbl = ReaderSearchEngine.searchMapped(
                            store = activeTextStore,
                            query = q,
                            currentChapterIndex = currentChapterIndex,
                            direction = direction,
                            caseSensitive = caseSensitive,
                            wholeWord = wholeWord,
                            compiledReplaceRules = effectiveSearchRules,
                            candidateChapterIndices = ftsCandidates,
                            maxStoredHits = SearchHitTable.MAX_STORED_HITS,
                            isCancelled = { !coroutineContext.isActive },
                            onBatchUpdate = { snap, isFinal ->
                                if (coroutineContext.isActive) {
                                    withContext(Dispatchers.Main.immediate) {
                                        if (coroutineContext.isActive) {
                                            hitTable = snap
                                            fallbackMatches = emptyList()
                                            if (isFinal) isSearching = false
                                        }
                                    }
                                }
                            },
                            onDetailedStats = { finalStats = it }
                        )
                        finalHits = tbl.size
                        finalTotal = tbl.totalMatchCount
                        if (!coroutineContext.isActive) wasCancelled = true
                        tbl
                    }
                } catch (err: CancellationException) {
                    wasCancelled = true
                    throw err
                } catch (err: Exception) {
                    AppLogger.w("ReaderSearch", "mapped search failed qLen=${q.length}: ${err.javaClass.simpleName}: ${err.message}")
                    SearchHitTable(16)
                } finally {
                    val st = finalStats
                    val elapsed = st?.totalMs ?: (System.currentTimeMillis() - searchStartMs)
                    val engineLabel = if (usedNarrow) "narrow" else (st?.engine ?: "cancelled")
                    AppLogger.d(
                        "ReaderSearch",
                        "engine=$engineLabel mapped=true rulesApplied=$activeRulesAlreadyApplied qLen=${q.length} rules=${effectiveSearchRules.size}/${compiledReplaceRules.size} hits=$finalHits total=$finalTotal fts=$usedFts cancelled=$wasCancelled skippedCh=${st?.asciiSkipped ?: 0}/${st?.totalChapters ?: 0} firstBatchMs=${st?.firstBatchMs ?: if (usedNarrow) elapsed else -1} totalMs=$elapsed"
                    )
                }
                if (coroutineContext.isActive) {
                    hitTable = foundTable
                    fallbackMatches = emptyList()
                    lastCompletedQuery = q
                    lastCompletedDir = direction
                    lastCompletedCase = caseSensitive
                    lastCompletedWhole = wholeWord
                    lastCompletedStore = activeTextStore
                    lastCompletedTable = foundTable
                }
                return@LaunchedEffect
            }

            // Fallback when mmap store is not yet ready (current chapter or legacy in-memory chapters)
            val baseChapters = if (idx != null && idx.searchChapters.isNotEmpty()) {
                if (compiledReplaceRules.isEmpty()) idx.searchChapters
                else idx.searchChapters.map { ch ->
                    ch.copy(
                        blocks = ch.blocks.map { blk ->
                            blk.copy(text = ReaderTextReplacer.apply(blk.text, compiledReplaceRules))
                        }
                    )
                }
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
                    hitTable = null
                    fallbackMatches = emptyList()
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
                hitTable = null
                fallbackMatches = emptyList()
                return@LaunchedEffect
            }
            val fbStartMs = System.currentTimeMillis()
            var fbHits = 0
            var fbCancelled = false
            val found = try {
                withContext(Dispatchers.Default) {
                    val ftsCandidates = if (
                        wholeWord &&
                        compiledReplaceRules.isEmpty() &&
                        idx != null &&
                        onQueryFtsCandidates != null &&
                        q.length >= 2
                    ) {
                        onQueryFtsCandidates(q)
                    } else null

                    val res = ReaderSearchEngine.searchFast(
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
                    fbHits = res.size
                    if (!coroutineContext.isActive) fbCancelled = true
                    res
                }
            } catch (err: CancellationException) {
                fbCancelled = true
                throw err
            } catch (err: Exception) {
                AppLogger.w("ReaderSearch", "fallback search failed qLen=${q.length}: ${err.javaClass.simpleName}: ${err.message}")
                emptyList()
            } finally {
                AppLogger.d(
                    "ReaderSearch",
                    "engine=fallback mapped=false qLen=${q.length} rules=${compiledReplaceRules.size} hits=$fbHits chapters=${baseChapters.size} mmapNull=${textMmapStore == null} cancelled=$fbCancelled totalMs=${System.currentTimeMillis() - fbStartMs}"
                )
            }
            if (coroutineContext.isActive) {
                hitTable = null
                fallbackMatches = found
            }
        } finally {
            if (coroutineContext.isActive) {
                isSearching = false
            }
        }
    }

    // Lazily load visible snippets on Dispatchers.IO (never inside composition!)
    val activeHitTable = hitTable
    val totalStoredRows = activeHitTable?.size ?: fallbackMatches.size
    val totalDisplayMatches = activeHitTable?.totalMatchCount ?: fallbackMatches.size
    val activeEffectiveRules = remember(compiledReplaceRules, query, activeRulesAlreadyApplied) {
        if (activeRulesAlreadyApplied) {
            emptyList()
        } else {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) emptyList() else ReaderTextReplacer.filterForSearchQuery(compiledReplaceRules, trimmed)
        }
    }
    LaunchedEffect(activeEffectiveRules, activeTextStore) {
        chapterTextCache.evictAll()
    }
    LaunchedEffect(activeHitTable, activeTextStore, resultsListState.firstVisibleItemIndex, resultsListState.layoutInfo.visibleItemsInfo.size, activeEffectiveRules) {
        val tbl = activeHitTable ?: return@LaunchedEffect
        val store = activeTextStore ?: return@LaunchedEffect
        if (tbl.size == 0) return@LaunchedEffect
        val first = (resultsListState.firstVisibleItemIndex - 6).coerceAtLeast(0)
        val count = resultsListState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(16)
        val last = (resultsListState.firstVisibleItemIndex + count + 12).coerceAtMost(tbl.size - 1)
        val titles = bookIndex?.chapterTitles.orEmpty()
        val totalCh = store.chapterCount.coerceAtLeast(1)
        val newlyLoaded = withContext(Dispatchers.IO) {
            var added = 0
            for (rowIdx in first..last) {
                if (!coroutineContext.isActive) break
                if (snippetCache.get(rowIdx) != null) continue
                val chIdx = tbl.chapterIndices[rowIdx]
                var chText = chapterTextCache.get(chIdx)
                if (chText == null) {
                    val raw = store.readChapterText(chIdx)
                    chText = if (activeEffectiveRules.isNotEmpty()) ReaderTextReplacer.apply(raw, activeEffectiveRules) else raw
                    chapterTextCache.put(chIdx, chText)
                }
                val title = titles.getOrNull(chIdx)?.takeIf { it.isNotBlank() } ?: "Chapter ${chIdx + 1}"
                val match = ReaderSearchEngine.buildMatchFromChapterText(
                    chapterIndex = chIdx,
                    chapterTitle = title,
                    text = chText,
                    charStart = tbl.charStarts[rowIdx],
                    charEnd = tbl.charEnds[rowIdx],
                    totalChapters = totalCh,
                    isAhead = tbl.isAheadAt(rowIdx),
                    occurrenceInChapter = tbl.occurrencesInChapter[rowIdx]
                )
                snippetCache.put(rowIdx, match)
                added++
            }
            added
        }
        if (newlyLoaded > 0 && coroutineContext.isActive) {
            snippetCacheVersion++
        }
    }

    ReaderCinematicBackdrop(coverModel = coverModel) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding().displayCutoutPadding()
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
                    val countFormatted = numberFmt.format(totalDisplayMatches)
                    val isTruncated = activeHitTable?.isTruncated == true
                    val statusLabel = when {
                        isSearching -> if (bookIndex == null && indexProgress.second > 0) {
                            "Searching… (indexing ${indexProgress.first}/${indexProgress.second})"
                        } else {
                            "Searching…"
                        }
                        bookIndex == null -> {
                            if (totalStoredRows > 0) {
                                "$countFormatted matches in current chapter (indexing ${indexProgress.first}/${indexProgress.second}…)"
                            } else if (indexProgress.second > 0) {
                                "Indexing book (${indexProgress.first}/${indexProgress.second})…"
                            } else {
                                "Indexing book…"
                            }
                        }
                        isTruncated -> "$countFormatted matches (first ${numberFmt.format(totalStoredRows)} browsable)"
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
                        if (activeHitTable != null) {
                            items(count = activeHitTable.size, key = { it }) { rowIdx ->
                                val _ver = snippetCacheVersion
                                val cached = snippetCache.get(rowIdx)
                                val chIdx = activeHitTable.chapterIndices[rowIdx]
                                val fallbackTitle = bookIndex?.chapterTitles?.getOrNull(chIdx)
                                    ?.takeIf { it.isNotBlank() } ?: "Chapter ${chIdx + 1}"
                                val pct = activeHitTable.progressPercentAt(rowIdx, activeTextStore?.chapterCount ?: (bookIndex?.chapterTitles?.size ?: 1)).toInt()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val cleanQ = query.trim()
                                            if (cleanQ.isNotBlank()) onAddSearchHistory(cleanQ)
                                            if (onJumpToSearchHitTable != null) {
                                                onJumpToSearchHitTable(
                                                    rowIdx,
                                                    activeHitTable,
                                                    cleanQ,
                                                    caseSensitive,
                                                    wholeWord,
                                                    activeTextStore?.chapterCount ?: (bookIndex?.chapterTitles?.size ?: 1),
                                                    bookIndex?.chapterTitles.orEmpty()
                                                )
                                            } else if (cached != null) {
                                                onJumpToMatch(cached)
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
                                            text = cached?.chapterTitle ?: fallbackTitle,
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "$pct%",
                                            color = Color.White.copy(alpha = 0.8f),
                                            fontSize = 12.sp
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    val snippetText = cached?.snippet
                                    if (snippetText != null) {
                                        Text(
                                            text = buildHighlightedSearchSnippet(
                                                snippet = snippetText,
                                                matchStart = cached.matchStartInSnippet,
                                                matchEnd = cached.matchEndInSnippet,
                                                fallbackQuery = query.trim(),
                                                caseSensitive = caseSensitive,
                                                accentColor = com.omnitrack.app.ui.theme.AccentGold
                                            ),
                                            color = Color.White.copy(alpha = 0.88f),
                                            fontSize = 13.5.sp,
                                            lineHeight = 20.sp,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    } else {
                                        Text(
                                            text = "Loading preview…",
                                            color = Color.White.copy(alpha = 0.55f),
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            }
                        } else {
                            items(fallbackMatches) { match ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val cleanQ = query.trim()
                                            if (cleanQ.isNotBlank()) onAddSearchHistory(cleanQ)
                                            if (onJumpToMatchWithOptions != null) {
                                                onJumpToMatchWithOptions(match, fallbackMatches, cleanQ, caseSensitive, wholeWord)
                                            } else if (onJumpToMatchWithContext != null) {
                                                onJumpToMatchWithContext(match, fallbackMatches, cleanQ)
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
                                        text = buildHighlightedSearchSnippet(
                                            snippet = match.snippet,
                                            matchStart = match.matchStartInSnippet,
                                            matchEnd = match.matchEndInSnippet,
                                            fallbackQuery = query.trim(),
                                            caseSensitive = caseSensitive,
                                            accentColor = com.omnitrack.app.ui.theme.AccentGold
                                        ),
                                        color = Color.White.copy(alpha = 0.88f),
                                        fontSize = 13.5.sp,
                                        lineHeight = 20.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                            }
                        }
                    }
                    ReaderListFastScrollbar(
                        listState = resultsListState,
                        totalItems = totalStoredRows,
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
    val accent = com.omnitrack.app.ui.theme.AccentGold
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent else Color.White.copy(alpha = 0.10f))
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

private fun buildHighlightedSearchSnippet(
    snippet: String,
    matchStart: Int,
    matchEnd: Int,
    fallbackQuery: String,
    caseSensitive: Boolean,
    accentColor: Color
): androidx.compose.ui.text.AnnotatedString {
    val resolvedStart: Int
    val resolvedEnd: Int
    if (matchStart >= 0 && matchEnd > matchStart && matchEnd <= snippet.length) {
        resolvedStart = matchStart
        resolvedEnd = matchEnd
    } else if (fallbackQuery.isNotEmpty()) {
        val found = snippet.indexOf(fallbackQuery, ignoreCase = !caseSensitive)
        if (found >= 0) {
            resolvedStart = found
            resolvedEnd = (found + fallbackQuery.length).coerceAtMost(snippet.length)
        } else {
            resolvedStart = -1
            resolvedEnd = -1
        }
    } else {
        resolvedStart = -1
        resolvedEnd = -1
    }
    return androidx.compose.ui.text.buildAnnotatedString {
        append(snippet)
        if (resolvedStart >= 0 && resolvedEnd > resolvedStart) {
            addStyle(
                style = androidx.compose.ui.text.SpanStyle(
                    color = accentColor,
                    fontWeight = FontWeight.Bold,
                    background = accentColor.copy(alpha = 0.22f)
                ),
                start = resolvedStart,
                end = resolvedEnd
            )
        }
    }
}
