package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.tts.TtsCacheProvider
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshot
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.TtsCacheSortMode
import com.omnitrack.app.data.reader.tts.TtsCachedBookGroup
import com.omnitrack.app.data.reader.tts.TtsCachedChapterGroup
import com.omnitrack.app.data.reader.tts.TtsCachedVariantGroup
import com.omnitrack.app.data.reader.tts.TtsProviderSummary
import com.omnitrack.app.ui.theme.AccentGold

private val DESTRUCTIVE_RED = Color(0xFFFF8A80)
private val PLAYING_GREEN = Color(0xFF22D37C)

@Composable
internal fun CacheStorageOverviewSection(
    snapshot: TtsCacheSnapshot,
    enabled: Boolean,
    onClearEngine: (TtsCacheProvider, TtsProviderSummary) -> Unit,
    onClearAll: () -> Unit
) {
    val grand = snapshot.grandTotal
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "STORAGE OVERVIEW",
                color = AccentGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            if (grand.entryCount > 0) {
                Text(
                    text = "Clear All",
                    color = DESTRUCTIVE_RED,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable(enabled = enabled, onClick = onClearAll)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "${TtsCacheSnapshotBuilder.formatBytes(grand.totalBytes)} · ${TtsCacheSnapshotBuilder.formatDuration(grand.totalDurationMs)} audio",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (grand.entryCount > 0) {
                Text(
                    text = "Oldest ${TtsCacheSnapshotBuilder.formatShortDate(grand.oldestCreatedAtMs)} · Newest ${TtsCacheSnapshotBuilder.formatShortDate(grand.newestCreatedAtMs)} · Last used ${TtsCacheSnapshotBuilder.formatShortDate(grand.lastUsedAtMs)}",
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        val providerRows = listOf(
            TtsCacheProvider.MODAL to snapshot.modalSummary,
            TtsCacheProvider.FISH_API to snapshot.fishApiSummary,
            TtsCacheProvider.EDGE to snapshot.edgeSummary
        )
        providerRows.forEachIndexed { idx, (prov, sum) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = prov.label,
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                    val fileWord = if (sum.entryCount == 1) "file" else "files"
                    val pinnedPart = if (sum.pinnedCount > 0) " · ${sum.pinnedCount} pinned" else ""
                    Text(
                        text = "${TtsCacheSnapshotBuilder.formatBytes(sum.totalBytes)} · ${sum.entryCount} $fileWord · ${TtsCacheSnapshotBuilder.formatDuration(sum.totalDurationMs)}$pinnedPart",
                        color = Color.White.copy(alpha = 0.60f),
                        fontSize = 11.5.sp
                    )
                }
                if (sum.entryCount > 0) {
                    Text(
                        text = "Clear",
                        color = DESTRUCTIVE_RED,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(enabled = enabled) { onClearEngine(prov, sum) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
            if (idx < providerRows.lastIndex) {
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.06f),
                    modifier = Modifier.padding(start = 16.dp)
                )
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
    }
}

@Composable
internal fun CacheStatusStrip(
    message: String,
    isWarning: Boolean,
    onDismiss: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                color = if (isWarning) DESTRUCTIVE_RED else PLAYING_GREEN,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dismiss",
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    }
}

@Composable
internal fun CacheFilterTabsRow(
    selectedProvider: TtsCacheProvider?,
    onSelectProvider: (TtsCacheProvider?) -> Unit
) {
    val tabs: List<Pair<TtsCacheProvider?, String>> = listOf(
        null to "All",
        TtsCacheProvider.MODAL to "Modal",
        TtsCacheProvider.FISH_API to "Fish API",
        TtsCacheProvider.EDGE to "Edge"
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEach { (prov, label) ->
                val selected = selectedProvider == prov
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectProvider(prov) }
                        .padding(top = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = label,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.60f),
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(7.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (selected) AccentGold else Color.Transparent)
                    )
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
    }
}

@Composable
internal fun CacheSearchAndSortRow(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    sortMode: TtsCacheSortMode,
    showSortMenu: Boolean,
    onShowSortMenuChange: (Boolean) -> Unit,
    onSelectSortMode: (TtsCacheSortMode) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 13.5.sp),
                cursorBrush = SolidColor(AccentGold),
                decorationBox = { inner ->
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search book, chapter, voice…",
                            color = Color.White.copy(alpha = 0.45f),
                            fontSize = 13.5.sp
                        )
                    }
                    inner()
                },
                modifier = Modifier.weight(1f)
            )
            if (searchQuery.isNotEmpty()) {
                IconButton(
                    onClick = { onSearchQueryChange("") },
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(18.dp)
                    .background(Color.White.copy(alpha = 0.14f))
            )
            Spacer(Modifier.width(10.dp))
            Box {
                Row(
                    modifier = Modifier
                        .clickable { onShowSortMenuChange(true) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = sortMode.label,
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Sort",
                        tint = AccentGold,
                        modifier = Modifier.size(17.dp)
                    )
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { onShowSortMenuChange(false) },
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
                            onClick = { onSelectSortMode(mode) }
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
    }
}

@Composable
internal fun CachedBookSection(
    book: TtsCachedBookGroup,
    expanded: Boolean,
    enabled: Boolean,
    onToggleExpand: () -> Unit,
    onDeleteBook: () -> Unit,
    onDeleteChapter: (TtsCachedChapterGroup) -> Unit,
    onDeleteVariant: (TtsCachedVariantGroup) -> Unit,
    onTogglePinVariant: (TtsCachedVariantGroup) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Book header row (flat, borderless)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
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
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val chWord = if (book.chapters.size == 1) "chapter" else "chapters"
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${book.chapters.size} $chWord · ${TtsCacheSnapshotBuilder.formatBytes(book.totalBytes)} · ${TtsCacheSnapshotBuilder.formatDuration(book.totalDurationMs)}",
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (book.hasActivePlaying) {
                        Text(
                            text = "· Playing",
                            color = PLAYING_GREEN,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            IconButton(
                enabled = enabled,
                onClick = onDeleteBook,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Delete book cache",
                    tint = DESTRUCTIVE_RED.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (expanded) {
            book.chapters.forEach { chapter ->
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.06f),
                    modifier = Modifier.padding(start = 28.dp)
                )
                CachedChapterBlock(
                    chapter = chapter,
                    enabled = enabled,
                    onDeleteChapter = { onDeleteChapter(chapter) },
                    onDeleteVariant = onDeleteVariant,
                    onTogglePinVariant = onTogglePinVariant
                )
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
    }
}

@Composable
private fun CachedChapterBlock(
    chapter: TtsCachedChapterGroup,
    enabled: Boolean,
    onDeleteChapter: () -> Unit,
    onDeleteVariant: (TtsCachedVariantGroup) -> Unit,
    onTogglePinVariant: (TtsCachedVariantGroup) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 28.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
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
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.5.sp
                )
            }
            if (chapter.variants.size > 1) {
                Text(
                    text = "Delete chapter",
                    color = DESTRUCTIVE_RED,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable(enabled = enabled, onClick = onDeleteChapter)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

        chapter.variants.forEachIndexed { idx, variant ->
            CachedVariantRow(
                variant = variant,
                enabled = enabled,
                onTogglePin = { onTogglePinVariant(variant) },
                onDelete = { onDeleteVariant(variant) }
            )
            if (idx < chapter.variants.lastIndex) {
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.06f),
                    modifier = Modifier.padding(start = 40.dp)
                )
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
            .padding(start = 40.dp, end = 6.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = variant.provider.label,
                    color = if (variant.provider == TtsCacheProvider.EDGE) Color.White else AccentGold,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = variant.voice + if (variant.model.isNotBlank()) " · ${variant.model}" else "",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (variant.isActivePlaying) {
                    Text(
                        text = "Playing",
                        color = PLAYING_GREEN,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (variant.settingsSummary.isNotBlank()) {
                Text(
                    text = variant.settingsSummary,
                    color = Color.White.copy(alpha = 0.56f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "${TtsCacheSnapshotBuilder.formatBytes(variant.totalBytes)} · ${TtsCacheSnapshotBuilder.formatDuration(variant.totalDurationMs)} · ${variant.completenessLabel}",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 11.5.sp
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
                tint = if (variant.isPinned) AccentGold else Color.White.copy(alpha = 0.62f),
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
                tint = if (variant.isActivePlaying) Color.White.copy(alpha = 0.28f) else DESTRUCTIVE_RED,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}
