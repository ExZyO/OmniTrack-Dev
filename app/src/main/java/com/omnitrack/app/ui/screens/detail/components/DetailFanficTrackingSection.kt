package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.FanficRating
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.FanficSourceLink
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.data.model.decodeFanficMeta
import com.omnitrack.app.data.model.formatWordCount
import com.omnitrack.app.ui.components.repeatingClickable
import com.omnitrack.app.ui.components.shouldBlurFanficTags
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt

/**
 * Option A — Frameless Nuvio Editorial Fanfiction Tracking Section.
 * Pure tracker-first UI matching Books & Comics (zero boxed cards, zero opaque card borders,
 * cumulative chapter checkmarks, external browser by default, word-count reading time estimate,
 * chapter filtering/sorting/jumping/bookmarks/notes, and clickable tags).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailFanficTrackingSection(
    item: MediaItemEntity,
    chapters: List<FanficChapterEntity>,
    isCheckingUpdates: Boolean,
    updateBannerMessage: String?,
    onCheckUpdates: () -> Unit,
    onLinkMirrorUrl: (String) -> Unit,
    onRemoveMirror: (FanficSourceLink) -> Unit,
    onToggleChapterRead: (FanficChapterEntity) -> Unit,
    onToggleSingleChapterRead: ((FanficChapterEntity) -> Unit)? = null,
    onMarkReadUpTo: (FanficChapterEntity) -> Unit,
    onMarkAllChaptersRead: (Boolean) -> Unit = {},
    onToggleChapterBookmark: (FanficChapterEntity) -> Unit = {},
    onUpdateChapterNote: (FanficChapterEntity, String?, Float?) -> Unit = { _, _, _ -> },
    onUpdateQuickMetadata: (
        currentCh: Double,
        totalCh: Double?,
        wordCount: Int?,
        author: String?,
        primaryFandom: String?,
        ratingCode: String,
        workStatus: FanficWorkStatus
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onTagClick: (String) -> Unit = {},
    onAddManualChapter: (Int, String, String, String?) -> Unit,
    onDeleteChapter: (Long) -> Unit,
    onStepProgress: (Double) -> Unit,
    onUpdateWorkStatus: (FanficWorkStatus) -> Unit,
    onOpenChapterInWebView: (url: String, site: FanficSite, chapter: FanficChapterEntity?) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onSearchFandomArt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val meta = remember(item.fanficMetaJson) { decodeFanficMeta(item.fanficMetaJson) }
    val primarySite = remember(item.fanficSourceSite) { FanficSite.fromCode(item.fanficSourceSite) }
    val rating = remember(item.fanficRating) { FanficRating.fromRaw(item.fanficRating) }
    val workStatus = remember(item.fanficWorkStatus) { FanficWorkStatus.fromRaw(item.fanficWorkStatus) }
    val blurSensitive = remember(item.fanficRating) { shouldBlurFanficTags(item.fanficRating) }

    var revealSensitiveTags by remember(item.id, blurSensitive) { mutableStateOf(!blurSensitive) }
    var expandAllFreeform by remember(item.id) { mutableStateOf(false) }

    // Dialog states
    var showAddMirrorDialog by remember { mutableStateOf(false) }
    var mirrorUrlInput by remember { mutableStateOf("") }
    var showAddChapterDialog by remember { mutableStateOf(false) }
    var manualChapNumber by remember(chapters.size) {
        mutableStateOf(((chapters.maxOfOrNull { it.chapterNumber } ?: 0) + 1).toString())
    }
    var manualChapTitle by remember { mutableStateOf("") }
    var manualChapUrl by remember { mutableStateOf("") }
    var manualChapCategory by remember { mutableStateOf(FanficThreadmarkCategory.MAIN) }

    var showMetadataEditorDialog by remember { mutableStateOf(false) }
    var showJumpChapterDialog by remember { mutableStateOf(false) }
    var jumpChapterInput by remember { mutableStateOf("") }
    var editingNoteChapter by remember { mutableStateOf<FanficChapterEntity?>(null) }
    var isChapterMultiSelect by remember { mutableStateOf(false) }
    var selectedChapterIds by remember { mutableStateOf(setOf<Long>()) }

    // Chapter filter & sort states
    var chapterFilterMode by remember { mutableStateOf("ALL") } // "ALL", "UNREAD", "BOOKMARKED"
    var sortNewestFirst by remember { mutableStateOf(false) }
    var highlightedChapterNumber by remember { mutableIntStateOf(-1) }

    // Dynamic underline tabs: Main Chapters + any present XenForo categories + Sources
    val availableCategories = remember(chapters) {
        val present = chapters.map { FanficThreadmarkCategory.fromRaw(it.category) }.toSet()
        listOf(FanficThreadmarkCategory.MAIN) +
            FanficThreadmarkCategory.entries.filter { it != FanficThreadmarkCategory.MAIN && it in present }
    }
    // activeTabIndex: 0 until availableCategories.size -> category tab; availableCategories.size -> Sources tab
    var activeTabIndex by remember(availableCategories.size) { mutableIntStateOf(0) }
    val isSourcesTab = activeTabIndex >= availableCategories.size
    val selectedCategory = availableCategories.getOrElse(activeTabIndex) { FanficThreadmarkCategory.MAIN }

    val categoryChapters = remember(chapters, selectedCategory) {
        chapters.filter { FanficThreadmarkCategory.fromRaw(it.category) == selectedCategory }
    }
    val filteredChapters = remember(categoryChapters, chapterFilterMode, sortNewestFirst) {
        val base = when (chapterFilterMode) {
            "UNREAD" -> categoryChapters.filter { !it.isRead }
            "BOOKMARKED" -> categoryChapters.filter { it.isBookmarked || !it.userNote.isNullOrBlank() }
            else -> categoryChapters
        }
        if (sortNewestFirst) {
            base.sortedWith(compareByDescending<FanficChapterEntity> { it.sortOrder }.thenByDescending { it.chapterNumber })
        } else {
            base.sortedWith(compareBy<FanficChapterEntity> { it.sortOrder }.thenBy { it.chapterNumber })
        }
    }

    val mirrorList = remember(item.fanficSourceUrl, item.fanficSourceSite, meta.mirrorSources) {
        val primary = item.fanficSourceUrl?.takeIf { it.isNotBlank() }?.let { u ->
            FanficSourceLink(
                site = item.fanficSourceSite ?: FanficSite.fromUrl(u).code,
                url = u,
                externalId = item.fanficWorkId,
                isPrimary = true
            )
        }
        buildList {
            if (primary != null) add(primary)
            addAll(meta.mirrorSources.filterNot { m ->
                primary != null && m.site == primary.site && m.url.equals(primary.url, ignoreCase = true)
            })
        }
    }

    // Word-count progress & reading time calculation (~250 wpm)
    val mainChapters = remember(chapters) {
        chapters.filter { FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN }
    }
    val curChInt = item.currentProgress.toInt().coerceAtLeast(0)
    val totChInt = item.totalProgress?.toInt()?.takeIf { it > 0 }
        ?: mainChapters.size.takeIf { it > 0 }
    val progressFraction = remember(curChInt, totChInt) {
        if (totChInt != null && totChInt > 0) {
            (curChInt.toFloat() / totChInt.toFloat()).coerceIn(0f, 1f)
        } else 0f
    }
    val totalWords = item.fanficWordCount?.takeIf { it > 0 }
        ?: mainChapters.sumOf { it.wordCount ?: 0 }.takeIf { it > 0 }
    val wordsReadEstimate = remember(totalWords, mainChapters, curChInt, progressFraction) {
        val explicitReadWords = mainChapters.filter { it.isRead }.sumOf { it.wordCount ?: 0 }
        when {
            explicitReadWords > 0 -> explicitReadWords
            totalWords != null && totChInt != null && totChInt > 0 -> (totalWords * progressFraction).roundToInt()
            else -> null
        }
    }
    val readingTimeSubtitle = remember(progressFraction, totalWords, wordsReadEstimate, totChInt) {
        val parts = mutableListOf<String>()
        if (totChInt != null && totChInt > 0) {
            parts.add("${(progressFraction * 100f).roundToInt()}%")
        }
        if (totalWords != null && totalWords > 0) {
            val readFmt = formatWordCount(wordsReadEstimate ?: 0).ifBlank { "0w" }.removeSuffix(" words")
            val totFmt = formatWordCount(totalWords)
            parts.add("~$readFmt of $totFmt read")
            val remainingWords = (totalWords - (wordsReadEstimate ?: 0)).coerceAtLeast(0)
            if (remainingWords > 0) {
                val minsLeft = (remainingWords / 250.0).roundToInt().coerceAtLeast(1)
                val timeStr = if (minsLeft >= 60) {
                    val h = minsLeft / 60
                    val m = minsLeft % 60
                    if (m > 0) "~${h}h ${m}m left" else "~${h}h left"
                } else {
                    "~${minsLeft}m left"
                }
                parts.add(timeStr)
            } else if (curChInt > 0) {
                parts.add("Caught up")
            }
        }
        parts.joinToString(" \u00B7 ")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. FRAMELESS HERO PROGRESS READOUT & STEPPERS (Matches Books & Comics 1:1)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { showMetadataEditorDialog = true }
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (totChInt != null && totChInt > 0) "$curChInt / $totChInt Ch" else "$curChInt Ch",
                        fontSize = 23.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = TextPrimary,
                        letterSpacing = (-0.5).sp
                    )
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit Progress & Story Info",
                        tint = TextSecondary.copy(alpha = 0.65f),
                        modifier = Modifier
                            .padding(bottom = 4.dp)
                            .size(14.dp)
                    )
                }
                if (readingTimeSubtitle.isNotBlank()) {
                    Text(
                        text = readingTimeSubtitle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.07f))
                        .repeatingClickable(
                            enabled = item.currentProgress > 0.0,
                            onClick = { onStepProgress(-1.0) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = "-1 Chapter",
                        tint = if (item.currentProgress > 0.0) TextPrimary else TextSecondary.copy(alpha = 0.35f),
                        modifier = Modifier.size(17.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(AccentGold.copy(alpha = 0.18f))
                        .repeatingClickable(onClick = { onStepProgress(1.0) }),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "+1 Chapter",
                        tint = AccentGold,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        // Slim 3dp frameless gold progress bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progressFraction)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(AccentGold)
            )
        }

        // 2. FRAMELESS WORK STATUS SELECTOR & QUICK ACTION LINKS
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FanficWorkStatus.entries.forEach { st ->
                val sel = workStatus == st
                val stColor = when (st) {
                    FanficWorkStatus.COMPLETE -> AccentJade
                    FanficWorkStatus.ONGOING -> AccentGold
                    FanficWorkStatus.HIATUS -> Color(0xFFF59E0B)
                    FanficWorkStatus.DEAD -> Color(0xFFEF4444)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sel) stColor.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                        .clickable { onUpdateWorkStatus(st) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = st.label,
                        color = if (sel) stColor else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Frameless Check Updates action
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(AccentGold.copy(alpha = 0.14f))
                    .clickable(enabled = !isCheckingUpdates && mirrorList.isNotEmpty(), onClick = onCheckUpdates)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isCheckingUpdates) {
                        CircularProgressIndicator(modifier = Modifier.size(11.dp), strokeWidth = 1.6.dp, color = AccentGold)
                        Text("Checking...", color = AccentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = AccentGold, modifier = Modifier.size(12.dp))
                        Text("Check Updates", color = AccentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Frameless Fandom Art lookup
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .clickable(onClick = onSearchFandomArt)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(12.dp))
                    Text("Fandom Art", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (!updateBannerMessage.isNullOrBlank()) {
            Text(
                text = updateBannerMessage,
                color = AccentJade,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        FanficMetadataAndTagsSection(
            item = item,
            meta = meta,
            primarySite = primarySite,
            rating = rating,
            revealSensitiveTags = revealSensitiveTags,
            onRevealSensitiveTags = { revealSensitiveTags = true },
            expandAllFreeform = expandAllFreeform,
            onToggleExpandFreeform = { expandAllFreeform = !expandAllFreeform },
            onTagClick = onTagClick
        )

        // 5. FRAMELESS UNDERLINE TABS: CHAPTERS (N) | [XENFORO CATEGORIES] | SOURCES (M)
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                availableCategories.forEachIndexed { idx, cat ->
                    val count = chapters.count { FanficThreadmarkCategory.fromRaw(it.category) == cat }
                    val selected = activeTabIndex == idx
                    val tabTitle = if (cat == FanficThreadmarkCategory.MAIN) "Chapters ($count)" else "${cat.label} ($count)"
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable { activeTabIndex = idx },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = tabTitle,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AccentGold else TextSecondary,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (selected) AccentGold else Color.Transparent)
                        )
                    }
                }

                // Sources Tab
                val sourcesSelected = isSourcesTab
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { activeTabIndex = availableCategories.size },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Sources (${mirrorList.size})",
                        fontSize = 13.sp,
                        fontWeight = if (sourcesSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (sourcesSelected) AccentGold else TextSecondary,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (sourcesSelected) AccentGold else Color.Transparent)
                    )
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        }

        if (isSourcesTab) {
            FanficSourcesTabContent(
                mirrorList = mirrorList,
                isCheckingUpdates = isCheckingUpdates,
                onShowAddMirror = { showAddMirrorDialog = true },
                onCheckUpdates = onCheckUpdates,
                onOpenExternalUrl = onOpenExternalUrl,
                onOpenChapterInWebView = onOpenChapterInWebView,
                onRemoveMirror = onRemoveMirror
            )
        } else {
            FanficChaptersTabContent(
                item = item,
                primarySite = primarySite,
                selectedCategory = selectedCategory,
                categoryChapters = categoryChapters,
                filteredChapters = filteredChapters,
                chapterFilterMode = chapterFilterMode,
                onChapterFilterModeChange = { chapterFilterMode = it },
                sortNewestFirst = sortNewestFirst,
                onToggleSortNewestFirst = { sortNewestFirst = !sortNewestFirst },
                onShowJumpChapter = { showJumpChapterDialog = true },
                onMarkAllChaptersRead = onMarkAllChaptersRead,
                isChapterMultiSelect = isChapterMultiSelect,
                selectedChapterIds = selectedChapterIds,
                onToggleMultiSelect = {
                    isChapterMultiSelect = !isChapterMultiSelect
                    if (!isChapterMultiSelect) selectedChapterIds = emptySet()
                },
                onUpdateSelectedChapterIds = { selectedChapterIds = it },
                onExitMultiSelect = {
                    isChapterMultiSelect = false
                    selectedChapterIds = emptySet()
                },
                onShowAddChapter = {
                    manualChapCategory = selectedCategory
                    showAddChapterDialog = true
                },
                highlightedChapterNumber = highlightedChapterNumber,
                onToggleChapterRead = onToggleChapterRead,
                onToggleSingleChapterRead = onToggleSingleChapterRead,
                onMarkReadUpTo = onMarkReadUpTo,
                onToggleChapterBookmark = onToggleChapterBookmark,
                onEditChapterNote = { editingNoteChapter = it },
                onOpenChapterInWebView = onOpenChapterInWebView,
                onOpenExternalUrl = onOpenExternalUrl,
                onDeleteChapter = onDeleteChapter
            )
        }
    }

    FanficTrackingDialogsHost(
        item = item,
        chapters = chapters,
        categoryChapters = categoryChapters,
        rating = rating,
        workStatus = workStatus,
        showMetadataEditorDialog = showMetadataEditorDialog,
        onDismissMetadataEditor = { showMetadataEditorDialog = false },
        onUpdateQuickMetadata = onUpdateQuickMetadata,
        showJumpChapterDialog = showJumpChapterDialog,
        jumpChapterInput = jumpChapterInput,
        onJumpChapterInputChange = { jumpChapterInput = it },
        onDismissJumpChapter = { showJumpChapterDialog = false },
        onHighlightChapter = { highlightedChapterNumber = it },
        onMarkReadUpTo = onMarkReadUpTo,
        onOpenExternalUrl = onOpenExternalUrl,
        editingNoteChapter = editingNoteChapter,
        onDismissEditNote = { editingNoteChapter = null },
        onUpdateChapterNote = onUpdateChapterNote,
        showAddMirrorDialog = showAddMirrorDialog,
        mirrorUrlInput = mirrorUrlInput,
        onMirrorUrlInputChange = { mirrorUrlInput = it },
        onDismissAddMirror = { showAddMirrorDialog = false },
        onLinkMirrorUrl = onLinkMirrorUrl,
        showAddChapterDialog = showAddChapterDialog,
        manualChapNumber = manualChapNumber,
        onManualChapNumberChange = { manualChapNumber = it },
        manualChapTitle = manualChapTitle,
        onManualChapTitleChange = { manualChapTitle = it },
        manualChapUrl = manualChapUrl,
        onManualChapUrlChange = { manualChapUrl = it },
        manualChapCategory = manualChapCategory,
        onManualChapCategoryChange = { manualChapCategory = it },
        onDismissAddChapter = { showAddChapterDialog = false },
        onAddManualChapter = onAddManualChapter
    )
}
