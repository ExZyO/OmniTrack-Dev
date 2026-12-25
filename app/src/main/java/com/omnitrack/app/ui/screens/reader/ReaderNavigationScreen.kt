package com.omnitrack.app.ui.screens.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.NativeEpubParser
import com.omnitrack.app.data.reader.ReaderAnnotationsExporter
import com.omnitrack.app.data.reader.ReaderImageExporter
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen Reader Navigation Overlay with cinematic blurred backdrop and 5 tabs:
 * Contents (collapsible tree), Bookmarks, Highlights (full untruncated text), Notes (with images
 * and book-wide badges), and Art (zero-flash on-demand grid with Tap-to-View & Hold-for-Options),
 * plus a global Reverse Order icon, fast draggable scrollbars, and Hold-on-Copy format menus.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderNavigationScreen(
    bookTitle: String,
    coverModel: String?,
    initialTab: Int,
    tocTree: List<EpubTocNode>,
    currentChapterIndex: Int,
    bookmarks: List<ReaderBookmarkEntity>,
    highlights: List<ReaderHighlightEntity>,
    illustrations: List<EpubIllustration>,
    onSelectChapter: (Int) -> Unit,
    onSelectTocNode: ((EpubTocNode) -> Unit)? = null,
    onJumpToBookmark: (ReaderBookmarkEntity) -> Unit,
    onDeleteBookmark: (ReaderBookmarkEntity) -> Unit,
    onJumpToHighlight: (ReaderHighlightEntity) -> Unit,
    onDeleteHighlight: (ReaderHighlightEntity) -> Unit,
    onOpenIllustration: (Int) -> Unit,
    onJumpToIllustrationChapter: (Int) -> Unit = {},
    onJumpToIllustration: ((EpubIllustration) -> Unit)? = null,
    onEnsureIllustrationFile: (suspend (EpubIllustration) -> String?)? = null,
    onJumpToBookmarkWithContext: ((ReaderBookmarkEntity, List<ReaderBookmarkEntity>) -> Unit)? = null,
    onJumpToHighlightWithContext: ((ReaderHighlightEntity, List<ReaderHighlightEntity>, Boolean) -> Unit)? = null,
    onOpenNoteImageFullScreen: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val accent = com.omnitrack.app.ui.theme.AccentGold
    val pagerState = rememberPagerState(initialPage = initialTab.coerceIn(0, 4), pageCount = { 5 })
    val activeTab = pagerState.currentPage
    var isReversed by remember { mutableStateOf(false) }

    var bookmarkSearch by remember { mutableStateOf("") }
    var highlightSearch by remember { mutableStateOf("") }
    var noteSearch by remember { mutableStateOf("") }
    var showExportMenu by remember { mutableStateOf(false) }
    var pendingExportContent by remember { mutableStateOf<String?>(null) }

    // Art selection mode state
    var isArtSelectionMode by remember { mutableStateOf(false) }
    var selectedArtIndices by remember { mutableStateOf(setOf<Int>()) }
    var isSavingArt by remember { mutableStateOf(false) }

    // Collapsible TOC state (expanded by default)
    val collapsedNodeKeys = remember { mutableStateMapOf<String, Boolean>() }

    val tocListState = rememberLazyListState()
    val bookmarksListState = rememberLazyListState()
    val highlightsListState = rememberLazyListState()
    val notesListState = rememberLazyListState()
    val artGridState = rememberLazyGridState()

    // Reset Art selection mode when swiping away from Art tab
    LaunchedEffect(activeTab) {
        if (activeTab != 4 && isArtSelectionMode) {
            isArtSelectionMode = false
            selectedArtIndices = emptySet()
        }
    }

    // Reversing order always jumps cleanly back to the top across all 5 tabs
    var prevReversed by remember { mutableStateOf(isReversed) }
    LaunchedEffect(isReversed) {
        if (prevReversed != isReversed) {
            prevReversed = isReversed
            runCatching { tocListState.scrollToItem(0) }
            runCatching { bookmarksListState.scrollToItem(0) }
            runCatching { highlightsListState.scrollToItem(0) }
            runCatching { notesListState.scrollToItem(0) }
            runCatching { artGridState.scrollToItem(0) }
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingExportContent
        pendingExportContent = null
        if (uri != null && content != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, if (ok) "Exported TXT" else "Export failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val exportHtmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/html")
    ) { uri ->
        val content = pendingExportContent
        pendingExportContent = null
        if (uri != null && content != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, if (ok) "Exported HTML" else "Export failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val safeBase = remember(bookTitle) {
        bookTitle.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(40).ifBlank { "book" }
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    fun launchExportTxt(fileName: String, content: String) {
        pendingExportContent = content
        exportTxtLauncher.launch(fileName)
    }

    fun launchExportHtml(fileName: String, content: String) {
        pendingExportContent = content
        exportHtmlLauncher.launch(fileName)
    }

    val uniqueBookmarks = remember(bookmarks) {
        val seen = HashSet<String>(bookmarks.size * 2)
        bookmarks.filter { bm ->
            seen.add("${bm.chapterIndex}|${bm.blockIndex}|${bm.snippet.trim().lowercase()}")
        }
    }

    val filteredBookmarks = remember(uniqueBookmarks, bookmarkSearch, isReversed) {
        val q = bookmarkSearch.trim()
        val list = if (q.isEmpty()) uniqueBookmarks else uniqueBookmarks.filter { bm ->
            bm.chapterTitle.contains(q, ignoreCase = true) || bm.snippet.contains(q, ignoreCase = true)
        }
        if (isReversed) list.reversed() else list
    }

    val uniqueHighlights = remember(highlights) {
        val seen = LinkedHashMap<String, ReaderHighlightEntity>(highlights.size)
        for (hl in highlights) {
            val k = "${hl.chapterIndex}|${hl.selectedText.trim().lowercase()}|${hl.noteText.orEmpty().trim().lowercase()}|${hl.imagePath.orEmpty()}"
            val existing = seen[k]
            if (existing == null || (existing.imagePath.isNullOrBlank() && !hl.imagePath.isNullOrBlank())) {
                seen[k] = hl
            }
        }
        seen.values.toList()
    }

    val filteredHighlights = remember(uniqueHighlights, highlightSearch, isReversed) {
        val q = highlightSearch.trim()
        val list = if (q.isEmpty()) uniqueHighlights else uniqueHighlights.filter { hl ->
            hl.selectedText.contains(q, ignoreCase = true) ||
                hl.noteText?.contains(q, ignoreCase = true) == true ||
                hl.chapterTitle.contains(q, ignoreCase = true)
        }
        if (isReversed) list.reversed() else list
    }

    val allNotes = remember(uniqueHighlights) {
        uniqueHighlights.filter { !it.noteText.isNullOrBlank() || !it.imagePath.isNullOrBlank() }
    }

    val filteredNotes = remember(allNotes, noteSearch, isReversed) {
        val q = noteSearch.trim()
        val list = if (q.isEmpty()) allNotes else allNotes.filter { hl ->
            hl.noteText?.contains(q, ignoreCase = true) == true ||
                hl.selectedText.contains(q, ignoreCase = true) ||
                hl.chapterTitle.contains(q, ignoreCase = true)
        }
        if (isReversed) list.reversed() else list
    }

    val tabTitles = listOf("Contents", "Bookmarks", "Highlights", "Notes", "Art")

    ReaderCinematicBackdrop(coverModel = coverModel) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar with Global Reverse Order icon + Tab actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (isArtSelectionMode) {
                        isArtSelectionMode = false
                        selectedArtIndices = emptySet()
                    } else {
                        onDismiss()
                    }
                }) {
                    Icon(
                        imageVector = if (isArtSelectionMode) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }

                Text(
                    text = if (isArtSelectionMode) "${selectedArtIndices.size} selected" else bookTitle,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                // Collapse All / Expand All button for TOC tab
                val allTocParentKeys = remember(tocTree) {
                    buildList {
                        fun collect(nodes: List<EpubTocNode>, prefix: String) {
                            nodes.forEachIndexed { idx, node ->
                                val key = "$prefix/$idx:${node.title}"
                                if (node.children.isNotEmpty()) {
                                    add(key)
                                    collect(node.children, key)
                                }
                            }
                        }
                        collect(tocTree, "root")
                    }
                }
                if (activeTab == 0 && allTocParentKeys.isNotEmpty()) {
                    val allCollapsed = allTocParentKeys.all { collapsedNodeKeys[it] == true }
                    IconButton(onClick = {
                        val targetCollapsed = !allCollapsed
                        allTocParentKeys.forEach { k -> collapsedNodeKeys[k] = targetCollapsed }
                    }) {
                        Icon(
                            imageVector = if (allCollapsed) Icons.Filled.UnfoldMore else Icons.Filled.UnfoldLess,
                            contentDescription = if (allCollapsed) "Expand all" else "Collapse all",
                            tint = Color.White
                        )
                    }
                }

                // Global Reverse Order icon (no text) across all 5 tabs
                if (!isArtSelectionMode) {
                    IconButton(onClick = { isReversed = !isReversed }) {
                        Icon(
                            imageVector = Icons.Filled.SwapVert,
                            contentDescription = "Reverse order",
                            tint = if (isReversed) accent else Color.White.copy(alpha = 0.72f)
                        )
                    }
                }

                // Bookmarks / Highlights / Notes Export & Copy menu
                val hasExportableList = (activeTab == 1 && filteredBookmarks.isNotEmpty()) ||
                    (activeTab == 2 && filteredHighlights.isNotEmpty()) ||
                    (activeTab == 3 && filteredNotes.isNotEmpty())
                if (hasExportableList) {
                    Box {
                        IconButton(onClick = { showExportMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Export or copy", tint = Color.White)
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false },
                            containerColor = Color(0xFF1A1A1A)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Copy All as TXT", color = Color.White) },
                                onClick = {
                                    showExportMenu = false
                                    val txt = when (activeTab) {
                                        1 -> ReaderAnnotationsExporter.formatBookmarksAsTxt(bookTitle, filteredBookmarks)
                                        3 -> ReaderAnnotationsExporter.formatHighlightsAsTxt(bookTitle, filteredNotes)
                                        else -> ReaderAnnotationsExporter.formatHighlightsAsTxt(bookTitle, filteredHighlights)
                                    }
                                    copyToClipboard(bookTitle, txt)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy All as HTML", color = Color.White) },
                                onClick = {
                                    showExportMenu = false
                                    val html = when (activeTab) {
                                        1 -> ReaderAnnotationsExporter.formatBookmarksAsHtml(bookTitle, filteredBookmarks)
                                        3 -> ReaderAnnotationsExporter.formatHighlightsAsHtml(bookTitle, filteredNotes)
                                        else -> ReaderAnnotationsExporter.formatHighlightsAsHtml(bookTitle, filteredHighlights)
                                    }
                                    copyToClipboard(bookTitle, html)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export TXT File", color = Color.White) },
                                onClick = {
                                    showExportMenu = false
                                    val (suffix, txt) = when (activeTab) {
                                        1 -> "bookmarks" to ReaderAnnotationsExporter.formatBookmarksAsTxt(bookTitle, filteredBookmarks)
                                        3 -> "notes" to ReaderAnnotationsExporter.formatHighlightsAsTxt(bookTitle, filteredNotes)
                                        else -> "highlights" to ReaderAnnotationsExporter.formatHighlightsAsTxt(bookTitle, filteredHighlights)
                                    }
                                    launchExportTxt("${safeBase}_$suffix.txt", txt)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export HTML File", color = Color.White) },
                                onClick = {
                                    showExportMenu = false
                                    val (suffix, html) = when (activeTab) {
                                        1 -> "bookmarks" to ReaderAnnotationsExporter.formatBookmarksAsHtml(bookTitle, filteredBookmarks)
                                        3 -> "notes" to ReaderAnnotationsExporter.formatHighlightsAsHtml(bookTitle, filteredNotes)
                                        else -> "highlights" to ReaderAnnotationsExporter.formatHighlightsAsHtml(bookTitle, filteredHighlights)
                                    }
                                    launchExportHtml("${safeBase}_$suffix.html", html)
                                }
                            )
                        }
                    }
                }

                // Art tab top actions: Select -> Select All / Select None + Save (N)
                if (activeTab == 4 && illustrations.isNotEmpty()) {
                    if (!isArtSelectionMode) {
                        Text(
                            text = "Select",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { isArtSelectionMode = true }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    } else {
                        val allSelected = selectedArtIndices.size == illustrations.size
                        Text(
                            text = if (allSelected) "Select None" else "Select All",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    selectedArtIndices = if (allSelected) emptySet() else illustrations.indices.toSet()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                        if (selectedArtIndices.isNotEmpty() && !isSavingArt) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .clickable {
                                        isSavingArt = true
                                        val toSave = selectedArtIndices.sorted().mapNotNull { illustrations.getOrNull(it) }
                                        scope.launch {
                                            if (onEnsureIllustrationFile != null) {
                                                toSave.forEach { onEnsureIllustrationFile(it) }
                                            }
                                            val saved = ReaderImageExporter.saveAllIllustrations(
                                                context = context,
                                                bookTitle = bookTitle,
                                                illustrations = toSave
                                            ).getOrDefault(0)
                                            isSavingArt = false
                                            isArtSelectionMode = false
                                            selectedArtIndices = emptySet()
                                            Toast.makeText(
                                                context,
                                                "Saved $saved of ${toSave.size} illustrations",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = "Save", tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save (${selectedArtIndices.size})", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 5-tab bar: Contents | Bookmarks | Highlights | Notes | Art
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                tabTitles.forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                scope.launch { pagerState.animateScrollToPage(idx) }
                                if (idx != 4) {
                                    isArtSelectionMode = false
                                    selectedArtIndices = emptySet()
                                }
                            }
                            .padding(vertical = 10.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) accent else Color.White.copy(alpha = 0.65f),
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.65f)
                                .height(2.dp)
                                .background(if (selected) accent else Color.Transparent)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

            HorizontalPager(
                state = pagerState,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { pageIdx ->
            when (pageIdx) {
                0 -> {
                    val activeTocPath = remember(tocTree, currentChapterIndex) {
                        NativeEpubParser.resolveActiveTocPath(tocTree, currentChapterIndex)
                    }
                    val flatVisibleNodes = remember(tocTree, collapsedNodeKeys.toMap(), isReversed) {
                        val list = buildList<Pair<String, EpubTocNode>> {
                            fun walk(nodes: List<EpubTocNode>, prefix: String) {
                                nodes.forEachIndexed { idx, node ->
                                    val key = "$prefix/$idx:${node.title}"
                                    add(key to node)
                                    val isCollapsed = collapsedNodeKeys[key] == true
                                    if (node.children.isNotEmpty() && !isCollapsed) {
                                        walk(node.children, key)
                                    }
                                }
                            }
                            walk(tocTree, "root")
                        }
                        if (isReversed) list.reversed() else list
                    }

                    var didAutoScrollToc by remember(currentChapterIndex, tocTree) { mutableStateOf(false) }
                    LaunchedEffect(activeTab, flatVisibleNodes.size, activeTocPath.activeNodeKey) {
                        if (activeTab == 0 && !didAutoScrollToc && flatVisibleNodes.isNotEmpty()) {
                            val targetIdx = flatVisibleNodes.indexOfFirst { (k, _) ->
                                k == activeTocPath.activeNodeKey
                            }.takeIf { it >= 0 } ?: flatVisibleNodes.indexOfLast { (k, _) ->
                                k in activeTocPath.ancestorKeys
                            }
                            if (targetIdx >= 0) {
                                tocListState.scrollToItem((targetIdx - 3).coerceAtLeast(0))
                            }
                            didAutoScrollToc = true
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = tocListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp, end = 12.dp)
                        ) {
                            items(flatVisibleNodes, key = { it.first }) { (key, node) ->
                                val isExactCurrent = key == activeTocPath.activeNodeKey
                                val isActiveAncestor = key in activeTocPath.ancestorKeys
                                val isCollapsed = collapsedNodeKeys[key] == true
                                val isCollapsedActiveBranch = isActiveAncestor && isCollapsed
                                val hasKids = node.children.isNotEmpty()
                                val goldAccent = accent

                                val rowBg = when {
                                    isExactCurrent -> Color.White.copy(alpha = 0.16f)
                                    isCollapsedActiveBranch -> Color.White.copy(alpha = 0.13f)
                                    isActiveAncestor -> Color.White.copy(alpha = 0.06f)
                                    else -> Color.Transparent
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(rowBg)
                                        .clickable {
                                            if (onSelectTocNode != null) {
                                                onSelectTocNode(node)
                                            } else {
                                                onSelectChapter(node.chapterIndex)
                                            }
                                            onDismiss()
                                        }
                                        .padding(start = (12 + node.depth * 24).dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    when {
                                        isExactCurrent || isCollapsedActiveBranch -> {
                                            Box(
                                                modifier = Modifier
                                                    .width(3.dp)
                                                    .height(if (isCollapsedActiveBranch) 34.dp else 24.dp)
                                                    .background(goldAccent)
                                            )
                                            Spacer(Modifier.width(10.dp))
                                        }
                                        isActiveAncestor -> {
                                            Box(
                                                modifier = Modifier
                                                    .width(2.5.dp)
                                                    .height(22.dp)
                                                    .background(goldAccent.copy(alpha = 0.75f))
                                            )
                                            Spacer(Modifier.width(10.dp))
                                        }
                                        node.depth > 0 -> {
                                            Box(
                                                modifier = Modifier
                                                    .width(2.dp)
                                                    .height(22.dp)
                                                    .background(Color.White.copy(alpha = 0.3f))
                                            )
                                            Spacer(Modifier.width(12.dp))
                                        }
                                        else -> {
                                            Spacer(Modifier.width(4.dp))
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = node.title,
                                            color = if (isExactCurrent || isCollapsedActiveBranch) Color.White else Color.White.copy(alpha = if (isActiveAncestor) 1f else 0.92f),
                                            fontSize = when (node.depth) { 0 -> 15.sp; 1 -> 14.sp; else -> 13.sp },
                                            fontWeight = when {
                                                isExactCurrent || isCollapsedActiveBranch -> FontWeight.Bold
                                                isActiveAncestor || node.depth == 0 -> FontWeight.SemiBold
                                                else -> FontWeight.Normal
                                            },
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isCollapsedActiveBranch && !activeTocPath.activeNodeTitle.isNullOrBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = "Reading: ${activeTocPath.activeNodeTitle}",
                                                color = goldAccent,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (hasKids) {
                                        IconButton(onClick = { collapsedNodeKeys[key] = !isCollapsed }, modifier = Modifier.size(34.dp)) {
                                            Icon(
                                                imageVector = if (isCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                                contentDescription = if (isCollapsed) "Expand" else "Collapse",
                                                tint = if (isCollapsedActiveBranch || isActiveAncestor) goldAccent else Color.White
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(
                                    color = Color.White.copy(alpha = 0.08f),
                                    modifier = Modifier.padding(start = (16 + node.depth * 24).dp)
                                )
                            }
                        }
                        ReaderListFastScrollbar(
                            listState = tocListState,
                            totalItems = flatVisibleNodes.size,
                            modifier = Modifier.align(Alignment.CenterEnd)
                        )
                    }
                }

                1 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                    NavInlineSearchBar(
                        query = bookmarkSearch,
                        placeholder = "Search bookmarks…",
                        onQueryChange = { bookmarkSearch = it }
                    )
                    if (filteredBookmarks.isEmpty()) {
                        EmptyNavMessage(
                            if (bookmarks.isEmpty()) "No bookmarks yet. Tap the top-right corner while reading to bookmark your exact position."
                            else "No bookmarks match \"$bookmarkSearch\"."
                        )
                    } else {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                state = bookmarksListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp, end = 12.dp)
                            ) {
                                items(filteredBookmarks, key = { it.id }) { bm ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (onJumpToBookmarkWithContext != null) {
                                                    onJumpToBookmarkWithContext(bm, filteredBookmarks)
                                                } else {
                                                    onJumpToBookmark(bm)
                                                }
                                                onDismiss()
                                            }
                                            .padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = bm.chapterTitle.ifBlank { "Chapter ${bm.chapterIndex + 1}" },
                                                color = Color.White,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (bm.snippet.isNotBlank()) {
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = bm.snippet,
                                                    color = Color.White.copy(alpha = 0.88f),
                                                    fontSize = 13.sp,
                                                    lineHeight = 19.sp
                                                )
                                            }
                                        }
                                        HoldableCopyIconButton(
                                            onQuickCopy = {
                                                copyToClipboard("Bookmark", bm.snippet.ifBlank { bm.chapterTitle })
                                            },
                                            onCopyTxt = {
                                                copyToClipboard("Bookmark", ReaderAnnotationsExporter.formatBookmarksAsTxt(bookTitle, listOf(bm)))
                                            },
                                            onCopyHtml = {
                                                copyToClipboard("Bookmark", ReaderAnnotationsExporter.formatBookmarksAsHtml(bookTitle, listOf(bm)))
                                            },
                                            onExportTxt = {
                                                launchExportTxt("${safeBase}_bookmark.txt", ReaderAnnotationsExporter.formatBookmarksAsTxt(bookTitle, listOf(bm)))
                                            },
                                            onExportHtml = {
                                                launchExportHtml("${safeBase}_bookmark.html", ReaderAnnotationsExporter.formatBookmarksAsHtml(bookTitle, listOf(bm)))
                                            }
                                        )
                                        IconButton(onClick = { onDeleteBookmark(bm) }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(19.dp))
                                        }
                                    }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                                }
                            }
                            ReaderListFastScrollbar(
                                listState = bookmarksListState,
                                totalItems = filteredBookmarks.size,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                    }
                }

                2 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                    NavInlineSearchBar(
                        query = highlightSearch,
                        placeholder = "Search highlights…",
                        onQueryChange = { highlightSearch = it }
                    )
                    if (filteredHighlights.isEmpty()) {
                        EmptyNavMessage(
                            if (highlights.isEmpty()) "No highlights yet. Long-press any word while reading to highlight or add a note."
                            else "No highlights match \"$highlightSearch\"."
                        )
                    } else {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                state = highlightsListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp, end = 12.dp)
                            ) {
                                items(filteredHighlights, key = { it.id }) { hl ->
                                    HighlightOrNoteRow(
                                        hl = hl,
                                        bookTitle = bookTitle,
                                        safeBase = safeBase,
                                        onJump = {
                                            if (onJumpToHighlightWithContext != null) {
                                                onJumpToHighlightWithContext(hl, filteredHighlights, false)
                                            } else {
                                                onJumpToHighlight(hl)
                                            }
                                            onDismiss()
                                        },
                                        onOpenImage = onOpenNoteImageFullScreen,
                                        onCopy = ::copyToClipboard,
                                        onExportTxt = ::launchExportTxt,
                                        onExportHtml = ::launchExportHtml,
                                        onDelete = { onDeleteHighlight(hl) }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                                }
                            }
                            ReaderListFastScrollbar(
                                listState = highlightsListState,
                                totalItems = filteredHighlights.size,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                    }
                }

                3 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                    NavInlineSearchBar(
                        query = noteSearch,
                        placeholder = "Search notes…",
                        onQueryChange = { noteSearch = it }
                    )
                    if (filteredNotes.isEmpty()) {
                        EmptyNavMessage(
                            if (allNotes.isEmpty()) "No notes yet. Long-press any word while reading and tap Note to attach text or a picture."
                            else "No notes match \"$noteSearch\"."
                        )
                    } else {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(
                                state = notesListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp, end = 12.dp)
                            ) {
                                items(filteredNotes, key = { "note_${it.id}" }) { hl ->
                                    HighlightOrNoteRow(
                                        hl = hl,
                                        bookTitle = bookTitle,
                                        safeBase = safeBase,
                                        emphasizeNoteFirst = true,
                                        onJump = {
                                            if (onJumpToHighlightWithContext != null) {
                                                onJumpToHighlightWithContext(hl, filteredNotes, true)
                                            } else {
                                                onJumpToHighlight(hl)
                                            }
                                            onDismiss()
                                        },
                                        onOpenImage = onOpenNoteImageFullScreen,
                                        onCopy = ::copyToClipboard,
                                        onExportTxt = ::launchExportTxt,
                                        onExportHtml = ::launchExportHtml,
                                        onDelete = { onDeleteHighlight(hl) }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                                }
                            }
                            ReaderListFastScrollbar(
                                listState = notesListState,
                                totalItems = filteredNotes.size,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                    }
                }

                4 -> {
                    val displayIllus = remember(illustrations, isReversed) {
                        val indexed = illustrations.mapIndexed { origIdx, item -> origIdx to item }
                        if (isReversed) indexed.reversed() else indexed
                    }
                    if (displayIllus.isEmpty()) {
                        EmptyNavMessage("No illustrations found in this book yet.")
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyVerticalGrid(
                                state = artGridState,
                                columns = GridCells.Fixed(2),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(displayIllus, key = { _, pair -> "${pair.first}_${pair.second.filePath}" }) { _, (origIdx, illus) ->
                                    val isSelected = origIdx in selectedArtIndices

                                    val loadState by produceState<Pair<Boolean, String?>>(
                                        initialValue = File(illus.filePath).let { f ->
                                            if (f.exists() && f.length() >= 256L) (false to f.absolutePath) else (true to null)
                                        },
                                        illus.filePath,
                                        illus.resolvedZipHref
                                    ) {
                                        if (value.first && onEnsureIllustrationFile != null) {
                                            value = false to onEnsureIllustrationFile(illus)
                                        } else if (value.first) {
                                            value = false to null
                                        }
                                    }
                                    val isLoadingTile = loadState.first
                                    val resolvedPath = loadState.second

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.72f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFF141414))
                                            .then(
                                                if (isSelected) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                                                else Modifier
                                            )
                                            .combinedClickable(
                                                onClick = {
                                                    if (isArtSelectionMode) {
                                                        selectedArtIndices = if (isSelected) selectedArtIndices - origIdx else selectedArtIndices + origIdx
                                                    } else if (onJumpToIllustration != null) {
                                                        onJumpToIllustration(illus)
                                                    } else {
                                                        onJumpToIllustrationChapter(illus.chapterIndex)
                                                    }
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    if (isArtSelectionMode) {
                                                        selectedArtIndices = if (isSelected) selectedArtIndices - origIdx else selectedArtIndices + origIdx
                                                    } else {
                                                        onOpenIllustration(origIdx)
                                                    }
                                                }
                                            )
                                    ) {
                                        if (resolvedPath != null) {
                                            AsyncImage(
                                                model = File(resolvedPath),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else if (isLoadingTile) {
                                            CircularProgressIndicator(
                                                color = Color.White.copy(alpha = 0.45f),
                                                strokeWidth = 1.8.dp,
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .align(Alignment.Center)
                                            )
                                        }
                                        if (isArtSelectionMode) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(8.dp)
                                                    .size(24.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isSelected) Color.White else Color.Black.copy(alpha = 0.55f))
                                                    .border(1.5.dp, Color.White, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSelected) {
                                                    Icon(Icons.Filled.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            ReaderGridFastScrollbar(
                                gridState = artGridState,
                                totalItems = displayIllus.size,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun HighlightOrNoteRow(
    hl: ReaderHighlightEntity,
    bookTitle: String,
    safeBase: String,
    emphasizeNoteFirst: Boolean = false,
    onJump: () -> Unit,
    onOpenImage: ((String) -> Unit)? = null,
    onCopy: (String, String) -> Unit,
    onExportTxt: (String, String) -> Unit,
    onExportHtml: (String, String) -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable { onJump() }
            .padding(end = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(Color(hl.colorArgb))
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f).padding(vertical = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = hl.chapterTitle.ifBlank { "Chapter ${hl.chapterIndex + 1}" },
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (hl.applyToEntireBook) {
                    Text(
                        text = "Everywhere",
                        color = Color(0xFFF3E58D),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            val rawNote = hl.noteText
            val hasUnresolvedInlineImg = remember(rawNote, hl.imagePath) {
                hl.imagePath.isNullOrBlank() && rawNote?.contains("<img", ignoreCase = true) == true
            }
            val displayNote = remember(rawNote, hasUnresolvedInlineImg) {
                if (hasUnresolvedInlineImg && rawNote != null) {
                    com.omnitrack.app.data.reader.ReaderBackupLineParsers.extractNoteImageTag(rawNote).first.trim()
                } else {
                    rawNote.orEmpty()
                }
            }
            val missingImgFileHint = remember(rawNote, hasUnresolvedInlineImg) {
                if (hasUnresolvedInlineImg && rawNote != null) {
                    com.omnitrack.app.data.reader.ReaderBackupLineParsers.extractNoteImageTag(rawNote).second
                        ?.replace('\\', '/')?.substringAfterLast('/')
                } else null
            }
            if (emphasizeNoteFirst && displayNote.isNotBlank()) {
                Text(
                    text = displayNote,
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "\"${hl.selectedText}\"",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            } else {
                Text(
                    text = hl.selectedText,
                    color = Color.White,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                if (displayNote.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = "Note: $displayNote",
                        color = Color(0xFFF3E58D),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }
            if (hasUnresolvedInlineImg) {
                val noteCtx = LocalContext.current
                val noteScope = rememberCoroutineScope()
                val locateNoteFolderLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { treeUri ->
                    if (treeUri == null) return@rememberLauncherForActivityResult
                    runCatching {
                        noteCtx.contentResolver.takePersistableUriPermission(
                            treeUri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    val repo = (noteCtx.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.repository
                    if (repo != null) {
                        noteScope.launch {
                            val (healed, _) = com.omnitrack.app.data.reader.ReaderBackupImporter.healAllInlineNoteImages(noteCtx, repo)
                            val msg = if (healed > 0) "Loaded $healed note photo(s)" else "Photo not found in that folder"
                            Toast.makeText(noteCtx, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.09f))
                        .clickable { locateNoteFolderLauncher.launch(null) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (!missingImgFileHint.isNullOrBlank()) {
                            "Locate photo folder ($missingImgFileHint)"
                        } else {
                            "Locate note photo folder"
                        },
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            val imgPath = hl.imagePath
            if (!imgPath.isNullOrBlank() && File(imgPath).exists()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 220.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { onOpenImage?.invoke(imgPath) }
                ) {
                    AsyncImage(
                        model = File(imgPath),
                        contentDescription = "Note picture",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 220.dp)
                    )
                    if (onOpenImage != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Fullscreen,
                                contentDescription = "View full screen",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
        Box(modifier = Modifier.padding(top = 6.dp)) {
            HoldableCopyIconButton(
                onQuickCopy = {
                    val copyText = buildString {
                        append(hl.selectedText)
                        if (!hl.noteText.isNullOrBlank()) append("\n\nNote: ${hl.noteText}")
                    }
                    onCopy("Highlight", copyText)
                },
                onCopyTxt = {
                    onCopy("Highlight", ReaderAnnotationsExporter.formatHighlightsAsTxt(bookTitle, listOf(hl)))
                },
                onCopyHtml = {
                    onCopy("Highlight", ReaderAnnotationsExporter.formatHighlightsAsHtml(bookTitle, listOf(hl)))
                },
                onExportTxt = {
                    onExportTxt("${safeBase}_highlight.txt", ReaderAnnotationsExporter.formatHighlightsAsTxt(bookTitle, listOf(hl)))
                },
                onExportHtml = {
                    onExportHtml("${safeBase}_highlight.html", ReaderAnnotationsExporter.formatHighlightsAsHtml(bookTitle, listOf(hl)))
                }
            )
        }
        IconButton(onClick = onDelete, modifier = Modifier.padding(top = 6.dp)) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(19.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HoldableCopyIconButton(
    onQuickCopy: () -> Unit,
    onCopyTxt: () -> Unit,
    onCopyHtml: () -> Unit,
    onExportTxt: () -> Unit,
    onExportHtml: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var showMenu by remember { mutableStateOf(false) }

    Box {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .combinedClickable(
                    onClick = onQuickCopy,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showMenu = true
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "Copy (hold for format options)",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            containerColor = Color(0xFF1A1A1A)
        ) {
            DropdownMenuItem(
                text = { Text("Copy as TXT", color = Color.White) },
                onClick = { showMenu = false; onCopyTxt() }
            )
            DropdownMenuItem(
                text = { Text("Copy as HTML", color = Color.White) },
                onClick = { showMenu = false; onCopyHtml() }
            )
            DropdownMenuItem(
                text = { Text("Export as TXT", color = Color.White) },
                onClick = { showMenu = false; onExportTxt() }
            )
            DropdownMenuItem(
                text = { Text("Export as HTML", color = Color.White) },
                onClick = { showMenu = false; onExportHtml() }
            )
        }
    }
}

@Composable
private fun NavInlineSearchBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
            cursorBrush = SolidColor(Color.White),
            decorationBox = { inner ->
                if (query.isEmpty()) Text(placeholder, color = Color.White.copy(alpha = 0.55f), fontSize = 14.sp)
                inner()
            },
            modifier = Modifier.weight(1f)
        )
        if (query.isNotEmpty()) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Clear",
                tint = Color.White,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onQueryChange("") }
            )
        }
    }
}

@Composable
private fun EmptyNavMessage(text: String) {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 20.sp)
    }
}
