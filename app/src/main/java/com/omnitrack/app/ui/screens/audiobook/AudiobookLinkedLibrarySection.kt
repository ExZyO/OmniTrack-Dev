package com.omnitrack.app.ui.screens.audiobook

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.components.safeSheetInsets
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
internal fun AudiobookScannedLinksSection(
    allAudiobooks: List<LocalAudiobookEntity>,
    summaryById: Map<Long, MediaCardSummary>,
    onPlay: (LocalAudiobookEntity) -> Unit,
    onOpenMediaDetail: (Long) -> Unit,
    onRequestLink: (LocalAudiobookEntity) -> Unit,
    onUnlink: (LocalAudiobookEntity) -> Unit
) {
    val context = LocalContext.current
    val linkedCount = remember(allAudiobooks, summaryById) {
        allAudiobooks.count { book ->
            (book.mediaId != null && summaryById.containsKey(book.mediaId)) || !book.epubUri.isNullOrBlank()
        }
    }
    val unlinkedCount = (allAudiobooks.size - linkedCount).coerceAtLeast(0)

    // Auto-collapse when there are many audiobooks so settings below stay easy to reach
    var isExpanded by remember(allAudiobooks.isEmpty()) { mutableStateOf(allAudiobooks.size in 1..4) }
    var filterMode by remember { mutableStateOf("ALL") }
    var searchQuery by remember { mutableStateOf("") }
    var visibleLimit by remember(filterMode, searchQuery) { mutableIntStateOf(20) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = allAudiobooks.isNotEmpty()) { isExpanded = !isExpanded }
            .padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = "SCANNED & LINKED AUDIOBOOKS (${allAudiobooks.size})",
                color = TextMuted,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp
            )
            if (allAudiobooks.isNotEmpty()) {
                Text(
                    text = "$linkedCount linked \u00B7 $unlinkedCount unlinked",
                    color = AccentGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (allAudiobooks.isNotEmpty()) {
            Icon(
                imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (isExpanded) "Collapse audiobooks" else "Expand audiobooks",
                tint = TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }

    if (allAudiobooks.isEmpty()) {
        Text(
            text = "Add an audiobook folder above to scan your files. Linked books also show a headphones badge on their cover and appear in each book's details and reader Listen menu.",
            color = TextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
        )
        return
    }

    AnimatedVisibility(visible = isExpanded) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val filterOptions = listOf(
                    "ALL" to "All (${allAudiobooks.size})",
                    "LINKED" to "Linked ($linkedCount)",
                    "UNLINKED" to "Unlinked ($unlinkedCount)"
                )
                filterOptions.forEach { (key, label) ->
                    val selected = filterMode == key
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                            .clickable { filterMode = key }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) AccentGold else TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            if (allAudiobooks.size > 5) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = { Text("Search scanned audiobooks...", color = TextMuted, fontSize = 12.5.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                        cursorColor = AccentGold
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                )
            }

            val visibleAudiobooks = remember(allAudiobooks, summaryById, filterMode, searchQuery) {
                val q = searchQuery.trim()
                allAudiobooks.filter { book ->
                    val linkedMedia = book.mediaId?.let { summaryById[it] }
                    val isLinked = linkedMedia != null || !book.epubUri.isNullOrBlank()
                    val matchesTab = when (filterMode) {
                        "LINKED" -> isLinked
                        "UNLINKED" -> !isLinked
                        else -> true
                    }
                    val matchesQuery = q.isBlank() ||
                        book.displayTitle.contains(q, ignoreCase = true) ||
                        (book.author?.contains(q, ignoreCase = true) == true) ||
                        (linkedMedia?.title?.contains(q, ignoreCase = true) == true)
                    matchesTab && matchesQuery
                }
            }

            if (visibleAudiobooks.isEmpty()) {
                Text(
                    text = "No audiobooks match this filter.",
                    color = TextMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            } else {
                val shown = visibleAudiobooks.take(visibleLimit)
                shown.forEach { book ->
                    val linkedMedia = book.mediaId?.let { summaryById[it] }
                    val hasStaleMediaLink = book.mediaId != null && linkedMedia == null
                    val hasAnyLink = linkedMedia != null || hasStaleMediaLink || !book.epubUri.isNullOrBlank()
                    val durationLabel = remember(book.durationMs) { formatAudiobookDurationShort(book.durationMs) }
                    val coverModel = remember(book.coverPath, linkedMedia?.id, linkedMedia?.customCoverPath, linkedMedia?.coverUrl) {
                        val audioCover = book.coverPath?.takeIf { it.isNotBlank() }?.let { ArtworkModelResolver.toCoilModel(it) }
                        val mediaCover = linkedMedia?.let { ArtworkModelResolver.toCoilModel(ArtworkModelResolver.preferredCover(it), preferGridThumbnail = true) }
                        audioCover ?: mediaCover
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .width(46.dp)
                                .height(66.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(DarkSurfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            if (coverModel != null) {
                                AsyncImage(
                                    model = coverModel,
                                    contentDescription = book.displayTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Headphones,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = book.displayTitle,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subMeta = listOfNotNull(
                                book.author?.takeIf { it.isNotBlank() },
                                durationLabel.takeIf { it.isNotBlank() }
                            ).joinToString(" \u00B7 ")
                            if (subMeta.isNotBlank()) {
                                Text(
                                    text = subMeta,
                                    color = TextMuted,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            when {
                                linkedMedia != null -> {
                                    Text(
                                        text = "Linked to: ${linkedMedia.title}",
                                        color = AccentGold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { onOpenMediaDetail(linkedMedia.id) }
                                    )
                                }
                                hasStaleMediaLink -> {
                                    Text(
                                        text = "Linked book was removed from library",
                                        color = TextMuted,
                                        fontSize = 11.5.sp
                                    )
                                }
                                !book.epubUri.isNullOrBlank() -> {
                                    Text(
                                        text = "Linked to local EPUB",
                                        color = AccentGold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                else -> {
                                    Text(
                                        text = "Not linked to a library book",
                                        color = TextMuted,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AudiobookInlineActionChip(
                                    label = "Play",
                                    accent = true,
                                    onClick = {
                                        onPlay(book)
                                        Toast.makeText(context, "Playing ${book.displayTitle}", Toast.LENGTH_SHORT).show()
                                    }
                                )
                                if (linkedMedia != null) {
                                    AudiobookInlineActionChip(
                                        label = "Open",
                                        onClick = { onOpenMediaDetail(linkedMedia.id) }
                                    )
                                }
                                AudiobookInlineActionChip(
                                    label = if (linkedMedia != null) "Change" else "Link",
                                    onClick = { onRequestLink(book) }
                                )
                                if (hasAnyLink) {
                                    AudiobookInlineActionChip(
                                        label = "Unlink",
                                        danger = true,
                                        onClick = { onUnlink(book) }
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.06f),
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }

                val remaining = visibleAudiobooks.size - shown.size
                if (remaining > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { visibleLimit += 25 }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Show more ($remaining remaining)",
                            color = AccentGold,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AudiobookInlineActionChip(
    label: String,
    accent: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val fg = when {
        danger -> Color(0xFFEF4444)
        accent -> AccentGold
        else -> TextSecondary
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(
                when {
                    danger -> Color(0xFFEF4444).copy(alpha = 0.12f)
                    accent -> AccentGold.copy(alpha = 0.14f)
                    else -> Color.White.copy(alpha = 0.06f)
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinkAudiobookToLibrarySheet(
    audiobook: LocalAudiobookEntity,
    allSummaries: List<MediaCardSummary>,
    onDismiss: () -> Unit,
    onSelectLibraryBook: (MediaCardSummary) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var booksOnly by remember { mutableStateOf(true) }
    val filtered = remember(allSummaries, query, booksOnly) {
        val q = query.trim()
        val base = if (booksOnly) {
            allSummaries.filter {
                it.mediaType == MediaType.BOOK ||
                    it.mediaType == MediaType.NOVEL ||
                    it.mediaType == MediaType.FANFICTION
            }
        } else {
            allSummaries
        }
        val matched = if (q.isBlank()) base else base.filter {
            it.title.contains(q, ignoreCase = true) ||
                (it.nativeTitle?.contains(q, ignoreCase = true) == true) ||
                (it.bookAuthor?.contains(q, ignoreCase = true) == true)
        }
        matched.sortedBy { it.title.lowercase() }
    }
    val audioCoverModel = remember(audiobook.coverPath) {
        audiobook.coverPath?.takeIf { it.isNotBlank() }?.let { ArtworkModelResolver.toCoilModel(it) }
    }

    ModalBottomSheet(
        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Audiobook preview header with cover art
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(58.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(DarkSurfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    if (audioCoverModel != null) {
                        AsyncImage(
                            model = audioCoverModel,
                            contentDescription = audiobook.displayTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Headphones,
                            contentDescription = null,
                            tint = AccentGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Link Audiobook to Library Book",
                        color = TextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = audiobook.displayTitle,
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    audiobook.author?.takeIf { it.isNotBlank() }?.let { author ->
                        Text(
                            text = author,
                            color = TextMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Search your library by title or author...", color = TextMuted, fontSize = 13.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedBorderColor = AccentGold,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                    cursorColor = AccentGold
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to "Books & Novels", false to "All Media").forEach { (onlyBooks, label) ->
                    val selected = booksOnly == onlyBooks
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                            .clickable { booksOnly = onlyBooks }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) AccentGold else TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            if (filtered.isEmpty()) {
                Text(
                    text = "No matching entries in your library.",
                    color = TextMuted,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    items(filtered, key = { it.id }) { summary ->
                        val isCurrent = summary.id == audiobook.mediaId
                        val bookCoverModel = remember(summary.id, summary.customCoverPath, summary.coverUrl) {
                            ArtworkModelResolver.toCoilModel(
                                ArtworkModelResolver.preferredCover(summary),
                                preferGridThumbnail = true
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectLibraryBook(summary) }
                                .padding(vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(64.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(DarkSurfaceElevated)
                                    .then(
                                        if (isCurrent) Modifier.border(1.5.dp, AccentGold, RoundedCornerShape(6.dp))
                                        else Modifier
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (bookCoverModel != null) {
                                    AsyncImage(
                                        model = bookCoverModel,
                                        contentDescription = summary.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.MenuBook,
                                        contentDescription = null,
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = summary.title,
                                    color = if (isCurrent) AccentGold else TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                summary.bookAuthor?.takeIf { it.isNotBlank() }?.let { author ->
                                    Text(
                                        text = author,
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = summary.mediaType.displayName,
                                            color = TextSecondary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    if (!summary.localEpubUri.isNullOrBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(AccentGold.copy(alpha = 0.14f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "EPUB",
                                                color = AccentGold,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                            if (isCurrent) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Currently linked",
                                    tint = AccentGold,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

private fun formatAudiobookDurationShort(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalMin = (durationMs / 60_000L).toInt()
    val hours = totalMin / 60
    val mins = totalMin % 60
    return if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
}
