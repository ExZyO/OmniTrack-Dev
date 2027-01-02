package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import com.omnitrack.app.ui.theme.AmoledBlack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
 * Full-screen AMOLED TTS Cache Manager matching OmniTrack's flat, borderless
 * Voices & Engine / Reader Settings layout (hairline dividers only, no cards or boxes).
 */
@Composable
fun ReaderTtsCacheManagerDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = rememberTtsMenuPalette()
    val scope = rememberCoroutineScope()
    val manager = remember(context) { TtsCacheManager.getInstance(context) }

    var snapshot by remember { mutableStateOf(TtsCacheUiSessionCache.lastSnapshot ?: TtsCacheSnapshot()) }
    var isLoading by remember { mutableStateOf(TtsCacheUiSessionCache.lastSnapshot == null) }
    var hasLoadedOnce by remember { mutableStateOf(TtsCacheUiSessionCache.lastSnapshot != null) }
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
    var reloadGeneration by remember { mutableIntStateOf(0) }
    var vmRefreshTrigger by remember { mutableIntStateOf(0) }

    fun reloadCache(
        provider: TtsCacheProvider? = filterProvider,
        query: String = searchQuery,
        sort: TtsCacheSortMode = sortMode,
        silent: Boolean = false
    ) {
        val generation = ++reloadGeneration
        scope.launch {
            // Only show the full-screen loading spinner before the initial load to eliminate flicker (BUG-06)
            if (!silent && !hasLoadedOnce) isLoading = true
            val loaded = withContext(Dispatchers.IO) {
                manager.loadSnapshot(
                    filterProvider = provider,
                    searchQuery = query,
                    sortMode = sort
                )
            }
            if (generation != reloadGeneration) return@launch
            snapshot = loaded
            if (provider == null && query.isEmpty()) TtsCacheUiSessionCache.lastSnapshot = loaded
            hasLoadedOnce = true
            if (expandedBooks.isEmpty() && loaded.books.isNotEmpty()) {
                expandedBooks[loaded.books.first().bookId] = true
            }
            isLoading = false
        }
    }

    LaunchedEffect(filterProvider, searchQuery, sortMode) {
        if (searchQuery.isNotEmpty()) delay(300L)
        reloadCache(filterProvider, searchQuery, sortMode)
    }

    fun reportDeleteOutcome(res: TtsCacheDeleteResult) {
        val parts = ArrayList<String>()
        if (res.deletedEntries > 0) {
            val fileWord = if (res.deletedEntries == 1) "file" else "files"
            parts.add("Deleted ${res.deletedEntries} $fileWord (${TtsCacheSnapshotBuilder.formatBytes(res.freedBytes)})")
        }
        if (res.blockedActiveEntries > 0) {
            parts.add("kept ${res.blockedActiveEntries} actively playing")
        }
        if (res.skippedPinnedEntries > 0) {
            parts.add("kept ${res.skippedPinnedEntries} pinned")
        }
        statusNotice = if (parts.isEmpty()) "Nothing deleted." else parts.joinToString(" · ")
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
                .background(palette.background)
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            // Top bar matching ReaderTtsVoicePickerScreen / ReaderTtsOptionsScreen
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
                        text = "TTS Audio Cache",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    val fileWord = if (snapshot.grandTotal.entryCount == 1) "file" else "files"
                    Text(
                        text = "${TtsCacheSnapshotBuilder.formatBytes(snapshot.grandTotal.totalBytes)} · ${snapshot.grandTotal.entryCount} $fileWord",
                        color = palette.textSecondary,
                        fontSize = 12.sp
                    )
                }
                IconButton(
                    enabled = !isLoading && !isMutating,
                    onClick = {
                        vmRefreshTrigger++
                        reloadCache(silent = true)
                    }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh cache & VM queue", tint = palette.textPrimary)
                }
            }
            HorizontalDivider(color = palette.dividerStrong)

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                // Active / queued / failed Fish & Modal on-phone pre-generation jobs
                item(key = "fish_pregen_queue_section") {
                    FishPregenQueueSection(onJobCompletedRefreshCache = { reloadCache(silent = true) })
                }

                // Remote VM background audio worker queue, storage & multi-book submission
                item(key = "vm_tts_queue_section") {
                    VmTtsQueueSection(
                        refreshTrigger = vmRefreshTrigger,
                        onJobImportedRefreshCache = { reloadCache(silent = true) }
                    )
                }

                // Storage overview section (flat borderless rows)
                item(key = "totals_section") {
                    CacheStorageOverviewSection(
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

                // Inline borderless status notice
                if (!statusNotice.isNullOrBlank()) {
                    item(key = "status_strip") {
                        CacheStatusStrip(
                            message = statusNotice!!,
                            isWarning = statusIsWarning,
                            onDismiss = { statusNotice = null }
                        )
                    }
                }

                // Engine underline tabs (Voices & Engine tab style)
                item(key = "filter_tabs") {
                    CacheFilterTabsRow(
                        selectedProvider = filterProvider,
                        onSelectProvider = { filterProvider = it }
                    )
                }

                // Borderless search field + sort dropdown trigger
                item(key = "search_sort") {
                    CacheSearchAndSortRow(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        sortMode = sortMode,
                        showSortMenu = showSortMenu,
                        onShowSortMenuChange = { showSortMenu = it },
                        onSelectSortMode = { mode ->
                            sortMode = mode
                            showSortMenu = false
                        }
                    )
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
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 28.dp)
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
                                val allActive = book.chapters.all { ch -> ch.variants.all { it.isActivePlaying } }
                                if (allActive) {
                                    statusNotice = "Stop Read Aloud before deleting audio that is currently playing."
                                    statusIsWarning = true
                                } else {
                                    pendingDelete = PendingCacheDeleteAction.Book(book)
                                }
                            },
                            onDeleteChapter = { chapter ->
                                if (chapter.variants.all { it.isActivePlaying }) {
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
            containerColor = Color(0xFF18181B),
            title = { Text("Confirm Delete", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(action.title, color = Color.White.copy(alpha = 0.88f), fontSize = 13.5.sp)
                    val fileWord = if (action.entryCount == 1) "file" else "files"
                    Text(
                        text = "Scope: ${action.entryCount} $fileWord (${TtsCacheSnapshotBuilder.formatBytes(action.bytes)}). Any chapter currently playing will be kept.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                    if (action.supportsPinnedToggle && action.pinnedCount > 0) {
                        val pinnedWord = if (action.pinnedCount == 1) "file" else "files"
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
                                text = "Also delete ${action.pinnedCount} pinned $pinnedWord",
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
