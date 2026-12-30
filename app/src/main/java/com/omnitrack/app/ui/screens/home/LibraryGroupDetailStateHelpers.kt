package com.omnitrack.app.ui.screens.home

import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.GroupViewSettings
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.TriStateFilter
import com.omnitrack.app.ui.components.LibraryGroupCardModel
import com.omnitrack.app.ui.components.LibraryGroupPreviewItem

internal fun hasActiveGroupFilters(effectiveSettings: GroupViewSettings): Boolean =
    effectiveSettings.selectedStatus != TrackingStatus.ALL.name ||
        effectiveSettings.filterMediaTypes.isNotEmpty() ||
        effectiveSettings.filterTrackers.isNotEmpty() ||
        effectiveSettings.filterStarted != TriStateFilter.OFF.name ||
        effectiveSettings.filterCompleted != TriStateFilter.OFF.name ||
        effectiveSettings.filterUnread != TriStateFilter.OFF.name ||
        effectiveSettings.filterRated != TriStateFilter.OFF.name ||
        effectiveSettings.filterFavorite != TriStateFilter.OFF.name

internal fun buildChildGroupCardModels(
    childGroups: List<LibraryGroupEntity>,
    allGroups: List<LibraryGroupEntity>,
    allMemberships: List<LibraryGroupItemEntity>,
    allSummaries: List<MediaCardSummary>,
    matchesGroupFilters: (MediaCardSummary, Boolean) -> Boolean,
    hasAnyNonSearchFilter: Boolean,
    debouncedSearchQuery: String,
    sortOption: String,
    sortAscending: Boolean,
    pinnedGroupIds: Set<Long>
): List<LibraryGroupCardModel> {
    if (childGroups.isEmpty()) return emptyList()
    val summaryById = allSummaries.associateBy { it.id }
    val membersByGid = allMemberships.groupBy { it.groupId }
    val childrenByParent = allGroups.groupBy { it.parentGroupId }
    val q = debouncedSearchQuery.trim()
    val filterActive = hasAnyNonSearchFilter || q.isNotBlank()
    val models = childGroups.mapNotNull { cg ->
        val collectedIds = ArrayList<Long>()
        val seen = HashSet<Long>()
        val queue = ArrayDeque<Long>()
        queue.add(cg.id)
        while (queue.isNotEmpty()) {
            val gid = queue.removeFirst()
            if (!seen.add(gid)) continue
            membersByGid[gid].orEmpty().sortedBy { it.sortOrder }.forEach { collectedIds.add(it.mediaId) }
            childrenByParent[gid].orEmpty().forEach { child ->
                if (child.id !in seen) queue.add(child.id)
            }
        }
        val distinctIds = collectedIds.distinct()
        val summaries = distinctIds.mapNotNull { summaryById[it] }
        val matchingSummaries = if (filterActive) {
            summaries.filter { matchesGroupFilters(it, true) }
        } else {
            summaries
        }
        val nameMatches = q.isNotBlank() && cg.name.contains(q, ignoreCase = true)
        if (filterActive && matchingSummaries.isEmpty() && !nameMatches) {
            return@mapNotNull null
        }
        val displayedSummaries = if (filterActive && matchingSummaries.isNotEmpty()) matchingSummaries else summaries
        val customSubCover = cg.customCoverPath?.takeIf { it.isNotBlank() }
        val previewSummaries = displayedSummaries.take(if (customSubCover != null) 5 else 4)
        val basePreviewItems = previewSummaries.map { s ->
            LibraryGroupPreviewItem(
                coverUrl = ArtworkModelResolver.preferredCover(s).takeIf { it.isNotBlank() },
                title = s.title,
                author = s.bookAuthor,
                mediaType = s.mediaType,
                isCustomEntry = s.isCustomEntry,
                localEpubUri = s.localEpubUri,
                platform = s.platform,
                fanficFandom = s.fanficPrimaryFandom,
                fanficSiteCode = s.fanficSourceSite,
                fanficRating = s.fanficRating,
                fanficWordCount = s.fanficWordCount,
                fanficIsCrossover = s.fanficIsCrossover
            )
        }
        val previewItems = if (customSubCover != null) {
            val lead = LibraryGroupPreviewItem(
                coverUrl = customSubCover,
                title = cg.name,
                mediaType = previewSummaries.firstOrNull()?.mediaType ?: MediaType.BOOK
            )
            (listOf(lead) + basePreviewItems.filter { it.coverUrl != customSubCover }).take(4)
        } else {
            basePreviewItems
        }
        LibraryGroupCardModel(
            groupId = cg.id,
            name = cg.name,
            itemCount = if (filterActive && matchingSummaries.isNotEmpty()) matchingSummaries.size else if (filterActive && nameMatches) summaries.size else distinctIds.size,
            previewCoverUrls = previewItems.mapNotNull { it.coverUrl },
            updatedAtMs = cg.updatedAtMs,
            previewItems = previewItems,
            isPinned = cg.id in pinnedGroupIds
        )
    }
    val sortedModels = when (sortOption) {
        LibrarySortOption.RECENT.name -> if (sortAscending) models.sortedBy { it.updatedAtMs } else models.sortedByDescending { it.updatedAtMs }
        LibrarySortOption.ALPHA.name, "CUSTOM_ORDER" -> if (sortAscending) models.sortedBy { it.name.lowercase() } else models.sortedByDescending { it.name.lowercase() }
        else -> models
    }
    val (pinnedSub, unpinnedSub) = sortedModels.partition { it.isPinned }
    return pinnedSub + unpinnedSub
}

internal fun collectGroupAvailableMediaTypes(
    memberItems: List<MediaCardSummary>,
    childGroups: List<LibraryGroupEntity>,
    allGroups: List<LibraryGroupEntity>,
    allMemberships: List<LibraryGroupItemEntity>,
    allSummaries: List<MediaCardSummary>
): List<MediaType> {
    val summaryById = allSummaries.associateBy { it.id }
    val membersByGid = allMemberships.groupBy { it.groupId }
    val childrenByParent = allGroups.groupBy { it.parentGroupId }
    val types = LinkedHashSet<MediaType>()
    memberItems.forEach { types.add(it.mediaType) }
    val seen = HashSet<Long>()
    val queue = ArrayDeque<Long>()
    childGroups.forEach { queue.add(it.id) }
    while (queue.isNotEmpty()) {
        val gid = queue.removeFirst()
        if (!seen.add(gid)) continue
        membersByGid[gid].orEmpty().forEach { m -> summaryById[m.mediaId]?.mediaType?.let { types.add(it) } }
        childrenByParent[gid].orEmpty().forEach { child ->
            if (child.id !in seen) queue.add(child.id)
        }
    }
    return types.toList()
}

internal fun filterAndSortGroupMembers(
    memberItems: List<MediaCardSummary>,
    matchesGroupFilters: (MediaCardSummary, Boolean) -> Boolean,
    sortOption: String,
    sortAscending: Boolean,
    randomShuffleNonce: Int,
    pinnedMediaIds: Set<Long>
): List<MediaCardSummary> {
    val filtered = memberItems.filter { item -> matchesGroupFilters(item, true) }
    val sorted = when (sortOption) {
        "CUSTOM_ORDER" -> if (sortAscending) filtered else filtered.reversed()
        else -> when (LibrarySortOption.fromName(sortOption)) {
            LibrarySortOption.ALPHA -> {
                val base = filtered.sortedBy { it.title.lowercase() }
                if (sortAscending) base else base.reversed()
            }
            LibrarySortOption.COMMUNITY_RATING -> {
                if (sortAscending) {
                    filtered.sortedWith(compareBy<MediaCardSummary> { primaryCommunityRating(it) }.thenByDescending { it.lastUpdated })
                } else {
                    filtered.sortedWith(compareByDescending<MediaCardSummary> { primaryCommunityRating(it) }.thenByDescending { it.lastUpdated })
                }
            }
            LibrarySortOption.MY_RATING -> {
                val rated = filtered.filter { (it.userRating ?: 0f) > 0f }
                val unrated = filtered.filter { (it.userRating ?: 0f) <= 0f }
                val sortedRated = if (sortAscending) {
                    rated.sortedWith(compareBy<MediaCardSummary> { it.userRating ?: 0f }.thenByDescending { it.lastUpdated })
                } else {
                    rated.sortedWith(compareByDescending<MediaCardSummary> { it.userRating ?: 0f }.thenByDescending { it.lastUpdated })
                }
                sortedRated + unrated.sortedByDescending { it.lastUpdated }
            }
            LibrarySortOption.TOTAL -> {
                if (sortAscending) filtered.sortedBy { it.totalProgress ?: 0.0 }
                else filtered.sortedByDescending { it.totalProgress ?: 0.0 }
            }
            LibrarySortOption.REMAINING -> {
                val rem: (MediaCardSummary) -> Double = {
                    val tot = it.totalProgress ?: 0.0
                    if (tot > it.currentProgress) tot - it.currentProgress else 0.0
                }
                if (sortAscending) filtered.sortedBy(rem) else filtered.sortedByDescending(rem)
            }
            LibrarySortOption.PROGRESS -> {
                val frac: (MediaCardSummary) -> Double = {
                    val tot = it.totalProgress ?: 0.0
                    if (tot > 0.0) (it.currentProgress / tot).coerceIn(0.0, 1.0) else 0.0
                }
                if (sortAscending) filtered.sortedBy(frac) else filtered.sortedByDescending(frac)
            }
            LibrarySortOption.RANDOM -> {
                val seed = randomShuffleNonce.toLong() * 31337L + filtered.size.toLong() * 1337L + if (sortAscending) 1L else 2L
                filtered.shuffled(java.util.Random(seed))
            }
            LibrarySortOption.RECENT -> {
                if (sortAscending) filtered.sortedBy { it.lastUpdated } else filtered.sortedByDescending { it.lastUpdated }
            }
        }
    }
    val (pinnedEntries, unpinnedEntries) = sorted.partition { it.id in pinnedMediaIds }
    return pinnedEntries + unpinnedEntries
}

internal fun collectAllDescendantGroupEntries(
    memberItems: List<MediaCardSummary>,
    childGroups: List<LibraryGroupEntity>,
    allGroups: List<LibraryGroupEntity>,
    allMemberships: List<LibraryGroupItemEntity>,
    allSummaries: List<MediaCardSummary>
): List<MediaCardSummary> {
    val summaryMap = allSummaries.associateBy { it.id }
    val ids = LinkedHashSet<Long>()
    memberItems.forEach { ids.add(it.id) }
    val byParent = allGroups.groupBy { it.parentGroupId }
    val byGid = allMemberships.groupBy { it.groupId }
    val q = ArrayDeque<Long>()
    childGroups.forEach { q.add(it.id) }
    val seen = HashSet<Long>()
    while (q.isNotEmpty()) {
        val cid = q.removeFirst()
        if (!seen.add(cid)) continue
        byGid[cid].orEmpty().forEach { ids.add(it.mediaId) }
        byParent[cid].orEmpty().forEach { q.add(it.id) }
    }
    return ids.mapNotNull { summaryMap[it] }
}
