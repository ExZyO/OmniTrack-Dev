package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.FanficRating
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.FanficSourceLink
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.data.model.decodeFanficMeta
import com.omnitrack.app.ui.components.shouldBlurFanficTags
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

    var chapterFilterMode by remember { mutableStateOf("ALL") }
    var sortNewestFirst by remember { mutableStateOf(false) }
    var highlightedChapterNumber by remember { mutableIntStateOf(-1) }

    val availableCategories = remember(chapters) {
        val present = chapters.map { FanficThreadmarkCategory.fromRaw(it.category) }.toSet()
        listOf(FanficThreadmarkCategory.MAIN) +
            FanficThreadmarkCategory.entries.filter { it != FanficThreadmarkCategory.MAIN && it in present }
    }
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

    val mainChapters = remember(chapters) {
        chapters.filter { FanficThreadmarkCategory.fromRaw(it.category) == FanficThreadmarkCategory.MAIN }
    }
    val curChInt = item.currentProgress.toInt().coerceAtLeast(0)
    val totChInt = item.totalProgress?.toInt()?.takeIf { it > 0 } ?: mainChapters.size.takeIf { it > 0 }
    val progressFraction = remember(curChInt, totChInt) {
        if (totChInt != null && totChInt > 0) (curChInt.toFloat() / totChInt.toFloat()).coerceIn(0f, 1f) else 0f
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
    val readingTimeSubtitle = remember(curChInt, totChInt, progressFraction, totalWords, wordsReadEstimate) {
        buildFanficReadingTimeSubtitle(curChInt, totChInt, progressFraction, totalWords, wordsReadEstimate)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        FanficHeroProgressHeader(
            curChInt = curChInt,
            totChInt = totChInt,
            currentProgress = item.currentProgress,
            progressFraction = progressFraction,
            readingTimeSubtitle = readingTimeSubtitle,
            onOpenMetadataEditor = { showMetadataEditorDialog = true },
            onStepProgress = onStepProgress
        )

        FanficWorkStatusAndActionsRow(
            workStatus = workStatus,
            isCheckingUpdates = isCheckingUpdates,
            hasMirrors = mirrorList.isNotEmpty(),
            updateBannerMessage = updateBannerMessage,
            onUpdateWorkStatus = onUpdateWorkStatus,
            onCheckUpdates = onCheckUpdates,
            onSearchFandomArt = onSearchFandomArt
        )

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

        FanficUnderlineTabsBar(
            availableCategories = availableCategories,
            chapters = chapters,
            mirrorCount = mirrorList.size,
            activeTabIndex = activeTabIndex,
            isSourcesTab = isSourcesTab,
            onSelectTab = { activeTabIndex = it }
        )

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
