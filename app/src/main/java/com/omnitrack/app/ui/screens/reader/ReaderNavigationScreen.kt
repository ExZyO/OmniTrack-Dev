package com.omnitrack.app.ui.screens.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import com.omnitrack.app.data.reader.ReaderAnnotationsExporter
import com.omnitrack.app.data.reader.ReaderImageExporter
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen Reader Navigation Overlay with cinematic blurred backdrop and 4 tabs:
 * Contents (collapsible tree), Bookmarks (searchable + copy/export), Highlights (searchable + copy/export),
 * and Art (caption-free grid with Select / Select All / Select None / Save), plus a global Reverse Order icon.
 */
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
    onJumpToBookmark: (ReaderBookmarkEntity) -> Unit,
    onDeleteBookmark: (ReaderBookmarkEntity) -> Unit,
    onJumpToHighlight: (ReaderHighlightEntity) -> Unit,
    onDeleteHighlight: (ReaderHighlightEntity) -> Unit,
    onOpenIllustration: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var isReversed by remember { mutableStateOf(false) }

    var bookmarkSearch by remember { mutableStateOf("") }
    var highlightSearch by remember { mutableStateOf("") }
    var showExportMenu by remember { mutableStateOf(false) }
    var pendingExportContent by remember { mutableStateOf<String?>(null) }

    // Art selection mode state
    var isArtSelectionMode by remember { mutableStateOf(false) }
    var selectedArtIndices by remember { mutableStateOf(setOf<Int>()) }
    var isSavingArt by remember { mutableStateOf(false) }

    // Collapsible TOC state (expanded by default)
    val collapsedNodeKeys = remember { mutableStateMapOf<String, Boolean>() }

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

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    val filteredBookmarks = remember(bookmarks, bookmarkSearch, isReversed) {
        val q = bookmarkSearch.trim()
        val list = if (q.isEmpty()) bookmarks else bookmarks.filter { bm ->
            bm.chapterTitle.contains(q, ignoreCase = true) || bm.snippet.contains(q, ignoreCase = true)
        }
        if (isReversed) list.reversed() else list
    }

    val filteredHighlights = remember(highlights, highlightSearch, isReversed) {
        val q = highlightSearch.trim()
        val list = if (q.isEmpty()) highlights else highlights.filter { hl ->
            hl.selectedText.contains(q, ignoreCase = true) ||
                hl.noteText?.contains(q, ignoreCase = true) == true ||
                hl.chapterTitle.contains(q, ignoreCase = true)
        }
        if (isReversed) list.reversed() else list
    }

    val tabTitles = listOf("Contents", "Bookmarks", "Highlights", "Art")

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

                // Global Reverse Order icon (no text) across Contents, Bookmarks, Highlights, Art
                if (!isArtSelectionMode) {
                    IconButton(onClick = { isReversed = !isReversed }) {
                        Icon(
                            imageVector = Icons.Filled.SwapVert,
                            contentDescription = "Reverse order",
                            tint = if (isReversed) Color.White else Color.White.copy(alpha = 0.72f)
                        )
                    }
                }

                // Bookmarks / Highlights Export & Copy menu
                if ((activeTab == 1 && filteredBookmarks.isNotEmpty()) || (activeTab == 2 && filteredHighlights.isNotEmpty())) {
                    Box {
                        IconButton(onClick = { showExportMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Export or copy", tint = Color.White)
                        }
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false },
                            containerColor = Color(0xFF1A1A1A)
                        ) {
                            val safeBase = bookTitle.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(40).ifBlank { "book" }
                            DropdownMenuItem(
                                text = { Text("Copy All as TXT", color = Color.White) },
                                onClick = {
                                    showExportMenu = false
                                    val txt = if (activeTab == 1) {
                                        ReaderAnnotationsExporter.formatBookmarksAsTxt(bookTitle, filteredBookmarks)
                                    } else {
                                        ReaderAnnotationsExporter.formatHighlightsAsTxt(bookTitle, filteredHighlights)
                                    }
                                    copyToClipboard(bookTitle, txt)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy All as HTML", color = Color.White) },
                                onClick = {
                                    showExportMenu = false
                                    val html = if (activeTab == 1) {
                                        ReaderAnnotationsExporter.formatBookmarksAsHtml(bookTitle, filteredBookmarks)
                                    } else {
                                        ReaderAnnotationsExporter.formatHighlightsAsHtml(bookTitle, filteredHighlights)
                                    }
                                    copyToClipboard(bookTitle, html)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export TXT File", color = Color.White) },
                                onClick = {
                                    showExportMenu = false
                                    pendingExportContent = if (activeTab == 1) {
                                        ReaderAnnotationsExporter.formatBookmarksAsTxt(bookTitle, filteredBookmarks)
                                    } else {
                                        ReaderAnnotationsExporter.formatHighlightsAsTxt(bookTitle, filteredHighlights)
                                    }
                                    val suffix = if (activeTab == 1) "bookmarks" else "highlights"
                                    exportTxtLauncher.launch("${safeBase}_$suffix.txt")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export HTML File", color = Color.White) },
                                onClick = {
                                    showExportMenu = false
                                    pendingExportContent = if (activeTab == 1) {
                                        ReaderAnnotationsExporter.formatBookmarksAsHtml(bookTitle, filteredBookmarks)
                                    } else {
                                        ReaderAnnotationsExporter.formatHighlightsAsHtml(bookTitle, filteredHighlights)
                                    }
                                    val suffix = if (activeTab == 1) "bookmarks" else "highlights"
                                    exportHtmlLauncher.launch("${safeBase}_$suffix.html")
                                }
                            )
                        }
                    }
                }

                // Art tab top actions: Select -> Select All / Select None + Save (N)
                if (activeTab == 3 && illustrations.isNotEmpty()) {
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

            // 4-tab bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                tabTitles.forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                activeTab = idx
                                if (idx != 3) {
                                    isArtSelectionMode = false
                                    selectedArtIndices = emptySet()
                                }
                            }
                            .padding(vertical = 10.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.65f),
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.6f)
                                .height(2.dp)
                                .background(if (selected) Color.White else Color.Transparent)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

            when (activeTab) {
                0 -> {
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

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        items(flatVisibleNodes, key = { it.first }) { (key, node) ->
                            val isCurrent = node.chapterIndex == currentChapterIndex
                            val isCollapsed = collapsedNodeKeys[key] == true
                            val hasKids = node.children.isNotEmpty()

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isCurrent) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                                    .clickable {
                                        onSelectChapter(node.chapterIndex)
                                        onDismiss()
                                    }
                                    .padding(start = (16 + node.depth * 24).dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (node.depth > 0) {
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .height(22.dp)
                                            .background(Color.White.copy(alpha = if (isCurrent) 0.9f else 0.3f))
                                    )
                                    Spacer(Modifier.width(12.dp))
                                }
                                Text(
                                    text = node.title,
                                    color = Color.White,
                                    fontSize = when (node.depth) { 0 -> 15.sp; 1 -> 14.sp; else -> 13.sp },
                                    fontWeight = when { isCurrent -> FontWeight.Bold; node.depth == 0 -> FontWeight.SemiBold; else -> FontWeight.Normal },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (hasKids) {
                                    IconButton(onClick = { collapsedNodeKeys[key] = !isCollapsed }, modifier = Modifier.size(34.dp)) {
                                        Icon(
                                            imageVector = if (isCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                            contentDescription = if (isCollapsed) "Expand" else "Collapse",
                                            tint = Color.White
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
                }

                1 -> {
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
                        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
                            items(filteredBookmarks, key = { it.id }) { bm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToBookmark(bm); onDismiss() }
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
                                                color = Color.White.copy(alpha = 0.82f),
                                                fontSize = 13.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(onClick = {
                                        val copyText = bm.snippet.ifBlank { bm.chapterTitle }
                                        copyToClipboard("Bookmark", copyText)
                                    }) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy", tint = Color.White.copy(alpha = 0.82f), modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onDeleteBookmark(bm) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(19.dp))
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                            }
                        }
                    }
                }

                2 -> {
                    NavInlineSearchBar(
                        query = highlightSearch,
                        placeholder = "Search highlights & notes…",
                        onQueryChange = { highlightSearch = it }
                    )
                    if (filteredHighlights.isEmpty()) {
                        EmptyNavMessage(
                            if (highlights.isEmpty()) "No highlights or notes yet. Long-press any paragraph while reading to highlight or add a note."
                            else "No highlights match \"$highlightSearch\"."
                        )
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
                            items(filteredHighlights, key = { it.id }) { hl ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToHighlight(hl); onDismiss() }
                                        .padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(Color(hl.colorArgb))
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = hl.chapterTitle.ifBlank { "Chapter ${hl.chapterIndex + 1}" },
                                            color = Color.White.copy(alpha = 0.78f),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = hl.selectedText,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!hl.noteText.isNullOrBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = "Note: ${hl.noteText}",
                                                color = Color.White.copy(alpha = 0.85f),
                                                fontSize = 12.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(onClick = {
                                        val copyText = buildString {
                                            append(hl.selectedText)
                                            if (!hl.noteText.isNullOrBlank()) append("\n\nNote: ${hl.noteText}")
                                        }
                                        copyToClipboard("Highlight", copyText)
                                    }) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy", tint = Color.White.copy(alpha = 0.82f), modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onDeleteHighlight(hl) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(19.dp))
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                            }
                        }
                    }
                }

                3 -> {
                    val displayIllus = remember(illustrations, isReversed) {
                        val indexed = illustrations.mapIndexed { origIdx, item -> origIdx to item }
                        if (isReversed) indexed.reversed() else indexed
                    }
                    if (displayIllus.isEmpty()) {
                        EmptyNavMessage("No illustrations found in this book yet.")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(displayIllus, key = { _, pair -> "${pair.first}_${pair.second.filePath}" }) { _, (origIdx, illus) ->
                                val isSelected = origIdx in selectedArtIndices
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
                                        .clickable {
                                            if (isArtSelectionMode) {
                                                selectedArtIndices = if (isSelected) selectedArtIndices - origIdx else selectedArtIndices + origIdx
                                            } else {
                                                onOpenIllustration(origIdx)
                                            }
                                        }
                                ) {
                                    AsyncImage(
                                        model = File(illus.filePath),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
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
                    }
                }
            }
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
