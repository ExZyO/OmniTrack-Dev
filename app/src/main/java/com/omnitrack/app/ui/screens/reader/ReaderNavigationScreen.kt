package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ReaderImageExporter
import java.io.File
import kotlinx.coroutines.launch

/**
 * Full-screen Reader Navigation Overlay with Details cinematic blurred backdrop and 4 tabs:
 * Contents (pronounced collapsible tree), Bookmarks, Highlights, and Art (caption-free grid
 * with Select / Select All / Select None / Save (N) batch export).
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

    // Art selection mode state
    var isArtSelectionMode by remember { mutableStateOf(false) }
    var selectedArtIndices by remember { mutableStateOf(setOf<Int>()) }
    var isSavingArt by remember { mutableStateOf(false) }

    // Collapsible TOC state (expanded by default)
    val collapsedNodeKeys = remember { mutableStateMapOf<String, Boolean>() }

    val tabTitles = listOf("Contents", "Bookmarks", "Highlights", "Art")

    ReaderCinematicBackdrop(coverModel = coverModel) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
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
                                    selectedArtIndices = if (allSelected) {
                                        emptySet()
                                    } else {
                                        illustrations.indices.toSet()
                                    }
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
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = "Save selected",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Save (${selectedArtIndices.size})",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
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

            // Tab Content
            when (activeTab) {
                0 -> {
                    // Pronounced collapsible hierarchical Contents tree
                    val flatVisibleNodes = remember(tocTree, collapsedNodeKeys.toMap()) {
                        buildList<Pair<String, EpubTocNode>> {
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
                                    .padding(
                                        start = (16 + node.depth * 24).dp,
                                        end = 12.dp,
                                        top = 12.dp,
                                        bottom = 12.dp
                                    ),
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
                                    fontSize = when (node.depth) {
                                        0 -> 15.sp
                                        1 -> 14.sp
                                        else -> 13.sp
                                    },
                                    fontWeight = when {
                                        isCurrent -> FontWeight.Bold
                                        node.depth == 0 -> FontWeight.SemiBold
                                        else -> FontWeight.Normal
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )

                                if (hasKids) {
                                    IconButton(
                                        onClick = { collapsedNodeKeys[key] = !isCollapsed },
                                        modifier = Modifier.size(34.dp)
                                    ) {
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
                    // Bookmarks
                    if (bookmarks.isEmpty()) {
                        EmptyNavMessage("No bookmarks yet. Tap the top-right corner while reading to bookmark your exact position.")
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(bookmarks, key = { it.id }) { bm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onJumpToBookmark(bm)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 18.dp, vertical = 14.dp),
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
                                    IconButton(onClick = { onDeleteBookmark(bm) }) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Delete bookmark",
                                            tint = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                            }
                        }
                    }
                }

                2 -> {
                    // Highlights & Notes
                    if (highlights.isEmpty()) {
                        EmptyNavMessage("No highlights or notes yet. Long-press any paragraph while reading to highlight or add a note.")
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(highlights, key = { it.id }) { hl ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onJumpToHighlight(hl)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 18.dp, vertical = 12.dp),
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
                                    IconButton(onClick = { onDeleteHighlight(hl) }) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Delete highlight",
                                            tint = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                            }
                        }
                    }
                }

                3 -> {
                    // Caption-free Illustrations Grid in exact book reading order
                    if (illustrations.isEmpty()) {
                        EmptyNavMessage("No illustrations found in this book yet.")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(illustrations, key = { idx, item -> "${idx}_${item.filePath}" }) { idx, illus ->
                                val isSelected = idx in selectedArtIndices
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
                                                selectedArtIndices = if (isSelected) {
                                                    selectedArtIndices - idx
                                                } else {
                                                    selectedArtIndices + idx
                                                }
                                            } else {
                                                onOpenIllustration(idx)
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
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = Color.Black,
                                                    modifier = Modifier.size(16.dp)
                                                )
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
private fun EmptyNavMessage(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
    }
}
