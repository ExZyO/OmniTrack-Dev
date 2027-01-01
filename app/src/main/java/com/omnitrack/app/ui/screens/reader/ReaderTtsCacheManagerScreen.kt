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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnitrack.app.data.reader.tts.TtsCacheDeleteResult
import com.omnitrack.app.data.reader.tts.TtsCacheManager
import com.omnitrack.app.data.reader.tts.TtsCacheProvider
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshot
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.TtsCacheSortMode
import com.omnitrack.app.data.reader.tts.TtsCachedBookGroup
import com.omnitrack.app.data.reader.tts.TtsCachedChapterGroup
import com.omnitrack.app.data.reader.tts.TtsCachedVariantGroup
import com.omnitrack.app.data.reader.tts.TtsProviderSummary
import com.omnitrack.app.ui.theme.AccentGold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface PendingCacheDeleteAction {
    val title: String
    val entryCount: Int
    val bytes: Long
    val pinnedCount: Int
    val supportsPinnedToggle: Boolean

    data class Variant(val variant: TtsCachedVariantGroup) : PendingCacheDeleteAction {
        override val title = "Delete cached audio for ${variant.chapterTitle} (${variant.provider.label} · ${variant.voice})?"
        override val entryCount = variant.entryIds.size
        override val bytes = variant.totalBytes
        override val pinnedCount = if (variant.isPinned || variant.isPartiallyPinned) variant.entryIds.size else 0
        override val supportsPinnedToggle = false
    }

    data class Chapter(val chapter: TtsCachedChapterGroup) : PendingCacheDeleteAction {
        override val title = "Delete all cached audio variants for ${chapter.chapterTitle}?"
        override val entryCount = chapter.allEntryIds.size
        override val bytes = chapter.totalBytes
        override val pinnedCount = chapter.variants.sumOf { if (it.isPinned) it.entryIds.size else 0 }
        override val supportsPinnedToggle = false
    }

    data class Book(val book: TtsCachedBookGroup) : PendingCacheDeleteAction {
        override val title = "Delete all cached audio for \"${book.bookTitle}\"?"
        override val entryCount = book.allEntryIds.size
        override val bytes = book.totalBytes
        override val pinnedCount = book.pinnedEntries
        override val supportsPinnedToggle = false
    }

    data class ClearEngine(val summary: TtsProviderSummary, val provider: TtsCacheProvider) : PendingCacheDeleteAction {
        override val title = "Clear ${provider.label} audio cache?"
        override val entryCount = summary.entryCount
        override val bytes = summary.totalBytes
        override val pinnedCount = summary.pinnedCount
        override val supportsPinnedToggle = summary.pinnedCount > 0
    }

    data class ClearAll(val summary: TtsProviderSummary) : PendingCacheDeleteAction {
        override val title = "Clear all Read Aloud audio caches?"
        override val entryCount = summary.entryCount
        override val bytes = summary.totalBytes
        override val pinnedCount = summary.pinnedCount
        override val supportsPinnedToggle = summary.pinnedCount > 0
    }
}

/**
 * Full-screen OLED TTS Cache Manager dialog reachable from both Read Aloud settings
 * and Reader Settings without altering external caller signatures.
 */
@Composable
fun ReaderTtsCacheManagerDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { TtsCacheManager.getInstance(context) }

    var snapshot by remember { mutableStateOf(TtsCacheSnapshot()) }
    var isLoading by remember { mutableStateOf(true) }
    var isMutating by remember { mutableStateOf(false) }
    var filterProvider by remember { mutableStateOf<TtsCacheProvider?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(TtsCacheSortMode.LAST_USED) }
    var showSortMenu by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var statusIsWarning by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<PendingCacheDeleteAction?>(null) }
    var includePinnedOnBulkClear by remember { mutableStateOf(false) }
    val expandedBooks = remember { mutableStateMapOf<String, Boolean>() }
    var reloadGeneration by remember { mutableStateOf(0) }

    fun reloadCache(provider: TtsCacheProvider? = filterProvider, query: String = searchQuery, sort: TtsCacheSortMode = sortMode) {
        val generation = ++reloadGeneration
        scope.launch {
            isLoading = true
            val loaded = withContext(Dispatchers.IO) {
                manager.loadSnapshot(
                    filterProvider = provider,
                    searchQuery = query,
                    sortMode = sort
                )
            }
            if (generation != reloadGeneration) return@launch
            snapshot = loaded
            // Auto-expand first book on initial open for immediate visibility
            if (expandedBooks.isEmpty() && loaded.books.isNotEmpty()) {
                expandedBooks[loaded.books.first().bookId] = true
            }
            isLoading = false
        }
    }

    LaunchedEffect(filterProvider, searchQuery, sortMode) {
        // Debounce search typing so reconcile does not run per keystroke;
        // LaunchedEffect cancellation drops superseded reloads.
        if (searchQuery.isNotEmpty()) kotlinx.coroutines.delay(300L)
        reloadCache(filterProvider, searchQuery, sortMode)
    }

    fun reportDeleteOutcome(res: TtsCacheDeleteResult) {
        val parts = ArrayList<String>()
        if (res.deletedEntries > 0) {
            parts.add("Deleted ${res.deletedEntries} file${if (res.deletedEntries == 1) "" else "s"} (${TtsCacheSnapshotBuilder.formatBytes(res.freedBytes)})")
        }
        if (res.blockedActiveEntries > 0) {
            parts.add("kept ${res.blockedActiveEntries} actively playing")
        }
        if (res.skippedPinnedEntries > 0) {
            parts.add("kept ${res.skippedPinnedEntries} pinned")
        }
        statusNotice = if (parts.isEmpty()) {
            "Nothing deleted."
        } else {
            parts.joinToString(" · ")
        }
        statusIsWarning = res.blockedActiveEntries > 0 && res.deletedEntries == 0
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF070709))
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TTS Audio Cache",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${TtsCacheSnapshotBuilder.formatBytes(snapshot.grandTotal.totalBytes)} · ${snapshot.grandTotal.entryCount} files",
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 12.sp
                    )
                }
                IconButton(
                    enabled = !isLoading && !isMutating,
                    onClick = { reloadCache() }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh cache", tint = Color.White)
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Storage totals summary card
                item(key = "totals_card") {
                    CacheTotalsCard(
                        snapshot = snapshot,
                        enabled = !isMutating,
                        onClearEngine = { prov, summary ->
                            includePinnedOnBulkClear = false
                            pendingDelete = PendingCacheDeleteAction.ClearEngine(summary, prov)
                        },
                        onClearAll = {
                            includePinnedOnBulkClear = false
                            pendingDelete = PendingCacheDeleteAction.ClearAll(snapshot.grandTotal)
                        }
                    )
                }

                // Status feedback banner
                if (!statusNotice.isNullOrBlank()) {
                    item(key = "status_banner") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(
                                    1.dp,
                                    if (statusIsWarning) Color(0xFFFF8A80).copy(alpha = 0.5f) else AccentGold.copy(alpha = 0.45f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = statusNotice!!,
                                color = if (statusIsWarning) Color(0xFFFF8A80) else Color.White,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { statusNotice = null },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }

                // Search, Engine filter & Sort controls
                item(key = "controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.07f))
                                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                                    cursorBrush = SolidColor(AccentGold),
                                    decorationBox = { inner ->
                                        if (searchQuery.isEmpty()) {
                                            Text("Search book, chapter, voice…", color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
                                        }
                                        inner()
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(22.dp)) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear", tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }

                            Box {
                                Row(
                                    modifier = Modifier
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.07f))
                                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                        .clickable { showSortMenu = true }
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(sortMode.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Sort", tint = AccentGold, modifier = Modifier.size(16.dp))
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    containerColor = Color(0xFF18181B)
                                ) {
                                    TtsCacheSortMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = mode.label,
                                                    color = if (mode == sortMode) AccentGold else Color.White,
                                                    fontWeight = if (mode == sortMode) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            onClick = {
                                                sortMode = mode
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Engine filter tabs (flat lightly rounded rectangles, never pills)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val tabs: List<Pair<TtsCacheProvider?, String>> = listOf(
                                null to "All",
                                TtsCacheProvider.MODAL to "Modal",
                                TtsCacheProvider.FISH_API to "Fish API",
                                TtsCacheProvider.EDGE to "Edge"
                            )
                            tabs.forEach { (prov, label) ->
                                val selected = filterProvider == prov
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) AccentGold else Color.White.copy(alpha = 0.07f))
                                        .border(1.dp, if (selected) AccentGold else Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                        .clickable { filterProvider = prov }
                                        .padding(vertical = 7.dp),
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
                        }
                    }
                }

                if (isLoading) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp)
                        }
                    }
                } else if (snapshot.books.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = if (snapshot.grandTotal.entryCount == 0) {
                                "No cached Read Aloud audio on disk."
                            } else {
                                "No cached chapters match the current filter."
                            },
                            color = Color.White.copy(alpha = 0.58f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 28.dp)
                        )
                    }
                } else {
                    items(snapshot.books, key = { it.bookId }) { book ->
                        val isExpanded = expandedBooks[book.bookId] == true
                        CachedBookSection(
                            book = book,
                            expanded = isExpanded,
                            enabled = !isMutating,
                            onToggleExpand = { expandedBooks[book.bookId] = !isExpanded },
                            onDeleteBook = {
                                if (book.hasActivePlaying && book.chapters.size == 1 && book.chapters.first().variants.size == 1) {
                                    statusNotice = "Stop Read Aloud before deleting audio that is currently playing."
                                    statusIsWarning = true
                                } else {
                                    pendingDelete = PendingCacheDeleteAction.Book(book)
                                }
                            },
                            onDeleteChapter = { chapter ->
                                if (chapter.hasActivePlaying && chapter.variants.size == 1) {
                                    statusNotice = "Stop Read Aloud before deleting a chapter that is currently playing."
                                    statusIsWarning = true
                                } else {
                                    pendingDelete = PendingCacheDeleteAction.Chapter(chapter)
                                }
                            },
                            onDeleteVariant = { variant ->
                                if (variant.isActivePlaying) {
                                    statusNotice = "Stop Read Aloud before deleting audio that is currently playing."
                                    statusIsWarning = true
                                } else {
                                    pendingDelete = PendingCacheDeleteAction.Variant(variant)
                                }
                            },
                            onTogglePinVariant = { variant ->
                                scope.launch {
                                    isMutating = true
                                    val targetPinned = !variant.isPinned
                                    withContext(Dispatchers.IO) {
                                        manager.setPinned(variant.entryIds, targetPinned)
                                    }
                                    statusNotice = if (targetPinned) {
                                        "Pinned ${variant.chapterTitle} (${variant.provider.label}) — protected from auto-eviction"
                                    } else {
                                        "Unpinned ${variant.chapterTitle} (${variant.provider.label})"
                                    }
                                    statusIsWarning = false
                                    isMutating = false
                                    reloadCache()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    val action = pendingDelete
    if (action != null) {
        AlertDialog(
            onDismissRequest = { if (!isMutating) pendingDelete = null },
            containerColor = Color(0xFF141416),
            title = { Text("Confirm Delete", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(action.title, color = Color.White.copy(alpha = 0.88f), fontSize = 13.5.sp)
                    Text(
                        text = "Scope: ${action.entryCount} file${if (action.entryCount == 1) "" else "s"} (${TtsCacheSnapshotBuilder.formatBytes(action.bytes)}). Any chapter currently playing will be kept.",
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    if (action.supportsPinnedToggle && action.pinnedCount > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { includePinnedOnBulkClear = !includePinnedOnBulkClear }
                        ) {
                            Checkbox(
                                checked = includePinnedOnBulkClear,
                                onCheckedChange = { includePinnedOnBulkClear = it },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = AccentGold,
                                    checkmarkColor = Color.Black,
                                    uncheckedColor = Color.White.copy(alpha = 0.6f)
                                )
                            )
                            Text(
                                text = "Also delete ${action.pinnedCount} pinned file${if (action.pinnedCount == 1) "" else "s"}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !isMutating, onClick = { pendingDelete = null }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isMutating,
                    onClick = {
                        isMutating = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                when (action) {
                                    is PendingCacheDeleteAction.Variant -> manager.deleteEntries(action.variant.entryIds, respectPinned = false)
                                    is PendingCacheDeleteAction.Chapter -> manager.deleteEntries(action.chapter.allEntryIds, respectPinned = false)
                                    is PendingCacheDeleteAction.Book -> manager.deleteEntries(action.book.allEntryIds, respectPinned = false)
                                    is PendingCacheDeleteAction.ClearEngine -> manager.clearEngine(action.provider, includePinned = includePinnedOnBulkClear)
                                    is PendingCacheDeleteAction.ClearAll -> manager.clearAll(includePinned = includePinnedOnBulkClear)
                                }
                            }
                            pendingDelete = null
                            isMutating = false
                            reportDeleteOutcome(result)
                            reloadCache()
                        }
                    }
                ) {
                    Text(if (isMutating) "Deleting…" else "Delete", color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun CacheTotalsCard(
    snapshot: TtsCacheSnapshot,
    enabled: Boolean,
    onClearEngine: (TtsCacheProvider, TtsProviderSummary) -> Unit,
    onClearAll: () -> Unit
) {
    val grand = snapshot.grandTotal
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.045f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("STORAGE OVERVIEW", color = AccentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                Text(
                    text = "${TtsCacheSnapshotBuilder.formatBytes(grand.totalBytes)} · ${TtsCacheSnapshotBuilder.formatDuration(grand.totalDurationMs)} audio",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (grand.entryCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(0xFFFF8A80).copy(alpha = 0.14f))
                        .border(1.dp, Color(0xFFFF8A80).copy(alpha = 0.35f), RoundedCornerShape(7.dp))
                        .clickable(enabled = enabled, onClick = onClearAll)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("Clear All", color = Color(0xFFFF8A80), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (grand.entryCount > 0) {
            Text(
                text = "Oldest ${TtsCacheSnapshotBuilder.formatShortDate(grand.oldestCreatedAtMs)} · Newest ${TtsCacheSnapshotBuilder.formatShortDate(grand.newestCreatedAtMs)} · Last used ${TtsCacheSnapshotBuilder.formatShortDate(grand.lastUsedAtMs)}",
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        listOf(
            TtsCacheProvider.MODAL to snapshot.modalSummary,
            TtsCacheProvider.FISH_API to snapshot.fishApiSummary,
            TtsCacheProvider.EDGE to snapshot.edgeSummary
        ).forEach { (prov, sum) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(prov.label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = "${TtsCacheSnapshotBuilder.formatBytes(sum.totalBytes)} · ${sum.entryCount} files · ${TtsCacheSnapshotBuilder.formatDuration(sum.totalDurationMs)}" +
                            if (sum.pinnedCount > 0) " · ${sum.pinnedCount} pinned" else "",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                }
                if (sum.entryCount > 0) {
                    Text(
                        text = "Clear",
                        color = Color(0xFFFF8A80),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = enabled) { onClearEngine(prov, sum) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CachedBookSection(
    book: TtsCachedBookGroup,
    expanded: Boolean,
    enabled: Boolean,
    onToggleExpand: () -> Unit,
    onDeleteBook: () -> Unit,
    onDeleteChapter: (TtsCachedChapterGroup) -> Unit,
    onDeleteVariant: (TtsCachedVariantGroup) -> Unit,
    onTogglePinVariant: (TtsCachedVariantGroup) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
    ) {
        // Book header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = AccentGold,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.bookTitle,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${book.chapters.size} chapter${if (book.chapters.size == 1) "" else "s"} · ${TtsCacheSnapshotBuilder.formatBytes(book.totalBytes)} · ${TtsCacheSnapshotBuilder.formatDuration(book.totalDurationMs)}" +
                        if (book.hasActivePlaying) " · Playing" else "",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 11.5.sp
                )
            }
            IconButton(
                enabled = enabled,
                onClick = onDeleteBook,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Delete book cache",
                    tint = Color(0xFFFF8A80).copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (expanded) {
            book.chapters.forEach { chapter ->
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val chPrefix = if (chapter.chapterIndex >= 0 && !chapter.chapterTitle.startsWith("Chapter", ignoreCase = true)) {
                                "Ch. ${chapter.chapterIndex + 1} · "
                            } else ""
                            Text(
                                text = "$chPrefix${chapter.chapterTitle}",
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${TtsCacheSnapshotBuilder.formatBytes(chapter.totalBytes)} · ${TtsCacheSnapshotBuilder.formatDuration(chapter.totalDurationMs)}",
                                color = Color.White.copy(alpha = 0.56f),
                                fontSize = 11.sp
                            )
                        }
                        if (chapter.variants.size > 1) {
                            Text(
                                text = "Delete chapter",
                                color = Color(0xFFFF8A80),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = enabled) { onDeleteChapter(chapter) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        chapter.variants.forEach { variant ->
                            CachedVariantRow(
                                variant = variant,
                                enabled = enabled,
                                onTogglePin = { onTogglePinVariant(variant) },
                                onDelete = { onDeleteVariant(variant) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CachedVariantRow(
    variant: TtsCachedVariantGroup,
    enabled: Boolean,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.045f))
            .border(
                1.dp,
                if (variant.isActivePlaying) AccentGold.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(8.dp)
            )
            .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = variant.provider.label,
                    color = if (variant.provider == TtsCacheProvider.EDGE) Color.White else AccentGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = variant.voice + if (variant.model.isNotBlank()) " · ${variant.model}" else "",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (variant.isActivePlaying) {
                    Text(
                        text = "Playing",
                        color = Color(0xFF22D37C),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (variant.settingsSummary.isNotBlank()) {
                Text(
                    text = variant.settingsSummary,
                    color = Color.White.copy(alpha = 0.58f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "${TtsCacheSnapshotBuilder.formatBytes(variant.totalBytes)} · ${TtsCacheSnapshotBuilder.formatDuration(variant.totalDurationMs)} · ${variant.completenessLabel}",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 11.sp
            )
            Text(
                text = "Generated ${TtsCacheSnapshotBuilder.formatShortDate(variant.createdAtMs)} · Used ${TtsCacheSnapshotBuilder.formatShortDate(variant.lastUsedAtMs)}",
                color = Color.White.copy(alpha = 0.50f),
                fontSize = 10.5.sp
            )
        }

        IconButton(
            enabled = enabled,
            onClick = onTogglePin,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = if (variant.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                contentDescription = if (variant.isPinned) "Unpin" else "Pin to keep",
                tint = if (variant.isPinned) AccentGold else Color.White.copy(alpha = 0.65f),
                modifier = Modifier.size(17.dp)
            )
        }

        IconButton(
            enabled = enabled,
            onClick = onDelete,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "Delete cached variant",
                tint = if (variant.isActivePlaying) Color.White.copy(alpha = 0.28f) else Color(0xFFFF8A80),
                modifier = Modifier.size(17.dp)
            )
        }
    }
}
