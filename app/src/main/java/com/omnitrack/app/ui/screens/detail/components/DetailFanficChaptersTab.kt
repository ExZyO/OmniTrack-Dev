package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.formatWordCount
import com.omnitrack.app.ui.components.MultiSelectBottomActionDock
import com.omnitrack.app.ui.components.MultiSelectCheckBadge
import com.omnitrack.app.ui.components.MultiSelectTopBar
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FanficChaptersTabContent(
    item: MediaItemEntity,
    primarySite: FanficSite,
    selectedCategory: FanficThreadmarkCategory,
    categoryChapters: List<FanficChapterEntity>,
    filteredChapters: List<FanficChapterEntity>,
    chapterFilterMode: String,
    onChapterFilterModeChange: (String) -> Unit,
    sortNewestFirst: Boolean,
    onToggleSortNewestFirst: () -> Unit,
    onShowJumpChapter: () -> Unit,
    onMarkAllChaptersRead: (Boolean) -> Unit,
    isChapterMultiSelect: Boolean,
    selectedChapterIds: Set<Long>,
    onToggleMultiSelect: () -> Unit,
    onUpdateSelectedChapterIds: (Set<Long>) -> Unit,
    onExitMultiSelect: () -> Unit,
    onShowAddChapter: () -> Unit,
    highlightedChapterNumber: Int?,
    onToggleChapterRead: (FanficChapterEntity) -> Unit,
    onToggleSingleChapterRead: ((FanficChapterEntity) -> Unit)?,
    onMarkReadUpTo: (FanficChapterEntity) -> Unit,
    onToggleChapterBookmark: (FanficChapterEntity) -> Unit,
    onEditChapterNote: (FanficChapterEntity) -> Unit,
    onOpenChapterInWebView: (String, FanficSite, FanficChapterEntity?) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onDeleteChapter: (Long) -> Unit
) {
    var actionDialogChapter by remember { mutableStateOf<FanficChapterEntity?>(null) }
    actionDialogChapter?.let { ch ->
        FanficChapterSingleActionDialog(
            chapter = ch,
            onDismiss = { actionDialogChapter = null },
            onToggleSingleRead = {
                (onToggleSingleChapterRead ?: onToggleChapterRead)(ch)
                actionDialogChapter = null
            },
            onMarkReadUpTo = {
                onMarkReadUpTo(ch)
                actionDialogChapter = null
            }
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                "ALL" to "All (${categoryChapters.size})",
                "UNREAD" to "Unread (${categoryChapters.count { !it.isRead }})",
                "BOOKMARKED" to "\u2605 Saved (${categoryChapters.count { it.isBookmarked || !it.userNote.isNullOrBlank() }})"
            ).forEach { (mode, label) ->
                val active = chapterFilterMode == mode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (active) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                        .clickable { onChapterFilterModeChange(mode) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) AccentGold else TextSecondary
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .clickable(onClick = onToggleSortNewestFirst)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (sortNewestFirst) "\u21C5 Newest" else "\u21C5 Oldest",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
            }

            if (categoryChapters.size > 5) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .clickable(onClick = onShowJumpChapter)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Jump to Ch.",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                }
            }

            if (selectedCategory == FanficThreadmarkCategory.MAIN && categoryChapters.isNotEmpty()) {
                val allRead = categoryChapters.all { it.isRead }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .clickable { onMarkAllChaptersRead(!allRead) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (allRead) "Reset All" else "Mark All Read",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (allRead) TextSecondary else AccentJade
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isChapterMultiSelect) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f))
                    .clickable(onClick = onToggleMultiSelect)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (isChapterMultiSelect) "Done (${selectedChapterIds.size})" else "Select",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isChapterMultiSelect) AccentGold else TextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(AccentGold.copy(alpha = 0.14f))
                    .clickable(onClick = onShowAddChapter)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "+ Add",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold
                )
            }
        }

        if (isChapterMultiSelect) {
            MultiSelectTopBar(
                selectedCount = selectedChapterIds.size,
                totalCount = filteredChapters.size,
                onSelectAll = { onUpdateSelectedChapterIds(filteredChapters.map { it.id }.toSet()) },
                onInvertSelection = {
                    val allIds = filteredChapters.map { it.id }.toSet()
                    onUpdateSelectedChapterIds(allIds - selectedChapterIds)
                },
                onClearSelection = { onUpdateSelectedChapterIds(emptySet()) },
                onExitMultiSelect = onExitMultiSelect
            )
            MultiSelectBottomActionDock(
                selectedCount = selectedChapterIds.size,
                onMarkCompleted = {
                    val targets = filteredChapters.filter { it.id in selectedChapterIds && !it.isRead }
                    val maxTarget = targets.maxByOrNull { it.chapterNumber }
                    if (maxTarget != null) {
                        onToggleChapterRead(maxTarget)
                    }
                    onExitMultiSelect()
                },
                onMarkUnread = {
                    val targets = filteredChapters.filter { it.id in selectedChapterIds && it.isRead }
                    targets.forEach { ch -> onToggleChapterRead(ch) }
                    onExitMultiSelect()
                },
                isInline = true
            )
        }

        if (filteredChapters.isEmpty()) {
            Text(
                text = when (chapterFilterMode) {
                    "UNREAD" -> "All chapters in this tab are marked read."
                    "BOOKMARKED" -> "No bookmarked or annotated chapters yet — tap \u2606 on any chapter to save it."
                    else -> "No chapters synced yet. Pull down to refresh or tap '+ Add' to add chapters manually."
                },
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 14.dp)
            )
        } else {
            filteredChapters.forEach { ch ->
                val chUrl = ch.chapterUrl?.takeIf { it.isNotBlank() } ?: item.fanficSourceUrl
                val isPaidChapter = ch.title.contains("[Paid]", ignoreCase = true)
                val displayChapterTitle = ch.title.replace(Regex("""\s*\[Paid\]""", RegexOption.IGNORE_CASE), "").trim()
                val chSite = FanficSite.fromCode(ch.sourceSite).let { if (it == FanficSite.OTHER) primarySite else it }
                val isHighlighted = highlightedChapterNumber == ch.chapterNumber
                val isChapSelected = ch.id in selectedChapterIds
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            when {
                                isChapSelected -> AccentGold.copy(alpha = 0.12f)
                                isHighlighted -> AccentGold.copy(alpha = 0.08f)
                                else -> Color.Transparent
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (isChapterMultiSelect) {
                                        onUpdateSelectedChapterIds(if (isChapSelected) selectedChapterIds - ch.id else selectedChapterIds + ch.id)
                                    } else if (!chUrl.isNullOrBlank()) {
                                        if (chSite == FanficSite.WATTPAD || chSite == FanficSite.ASIANFANFICS) {
                                            onOpenChapterInWebView(chUrl, chSite, ch)
                                        } else {
                                            onOpenExternalUrl(chUrl)
                                        }
                                    } else {
                                        onToggleChapterRead(ch)
                                    }
                                },
                                onLongClick = {
                                    if (!isChapterMultiSelect) {
                                        actionDialogChapter = ch
                                    }
                                }
                            )
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isChapterMultiSelect) {
                            MultiSelectCheckBadge(selected = isChapSelected)
                        }
                        Box(
                            modifier = Modifier
                                .size(21.dp)
                                .clip(CircleShape)
                                .background(if (ch.isRead) AccentJade else Color.Transparent)
                                .border(
                                    1.3.dp,
                                    if (ch.isRead) AccentJade else Color.White.copy(alpha = 0.25f),
                                    CircleShape
                                )
                                .combinedClickable(
                                    onClick = { onToggleChapterRead(ch) },
                                    onLongClick = { actionDialogChapter = ch }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (ch.isRead) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Read",
                                    tint = Color.Black,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${ch.chapterNumber}. $displayChapterTitle",
                                    color = if (ch.isRead) TextSecondary.copy(alpha = 0.72f) else TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (ch.isRead) FontWeight.Medium else FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isPaidChapter) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(AccentGold.copy(alpha = 0.18f))
                                            .border(0.6.dp, AccentGold.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = "PAID",
                                            color = AccentGold,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                            val subParts = listOfNotNull(
                                formatWordCount(ch.wordCount).takeIf { it.isNotBlank() },
                                ch.publishedDate?.takeIf { it.isNotBlank() },
                                ch.userRating?.takeIf { it > 0f }?.let { "\u2605 ${String.format("%.1f", it)}" }
                            )
                            if (subParts.isNotEmpty()) {
                                Text(
                                    text = subParts.joinToString(" \u00B7 "),
                                    color = TextMuted,
                                    fontSize = 10.5.sp
                                )
                            }
                            if (!ch.userNote.isNullOrBlank()) {
                                Text(
                                    text = "\u201C${ch.userNote}\u201D",
                                    color = AccentGold.copy(alpha = 0.9f),
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { onToggleChapterBookmark(ch) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = if (ch.isBookmarked) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = "Bookmark Chapter",
                                tint = if (ch.isBookmarked) AccentGold else TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        IconButton(
                            onClick = { onEditChapterNote(ch) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Chapter Note",
                                tint = if (!ch.userNote.isNullOrBlank()) AccentGold else TextMuted,
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        if (!chUrl.isNullOrBlank()) {
                            IconButton(
                                onClick = { onOpenExternalUrl(chUrl) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = "Open in External Browser",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { onDeleteChapter(ch.id) },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete Chapter",
                                tint = TextMuted.copy(alpha = 0.6f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.05f), thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
internal fun FanficChapterSingleActionDialog(
    chapter: FanficChapterEntity,
    onDismiss: () -> Unit,
    onToggleSingleRead: () -> Unit,
    onMarkReadUpTo: () -> Unit
) {
    val cleanTitle = chapter.title.replace(Regex("""\s*\[Paid\]""", RegexOption.IGNORE_CASE), "").trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AmoledBlack,
        title = {
            Text(
                text = "Chapter ${chapter.chapterNumber}: $cleanTitle",
                color = TextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSurfaceCard)
                        .border(0.75.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleSingleRead)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = if (chapter.isRead) Color(0xFFEF4444) else AccentJade,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (chapter.isRead) "Mark Only Ch. ${chapter.chapterNumber} Unread" else "Mark Only Ch. ${chapter.chapterNumber} Read",
                            color = TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Does not change previous chapters",
                            color = TextMuted,
                            fontSize = 11.5.sp
                        )
                    }
                }
                if (chapter.chapterNumber > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DarkSurfaceCard)
                            .border(0.75.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                            .clickable(onClick = onMarkReadUpTo)
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = null,
                            tint = AccentGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Mark Up to Ch. ${chapter.chapterNumber} Read",
                                color = TextPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Marks chapters 1 through ${chapter.chapterNumber} as read",
                                color = TextMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = TextSecondary)
            }
        }
    )
}
