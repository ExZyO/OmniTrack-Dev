package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ChimanewLibrarySettings
import com.omnitrack.app.data.preferences.LibrarySortOption
import com.omnitrack.app.data.preferences.TriStateFilter

internal fun computeLibraryTabItems(
    allSummaries: List<com.omnitrack.app.data.db.dto.MediaCardSummary>,
    tab: LibraryGroupTab,
    selectedStatus: TrackingStatus,
    searchQuery: String,
    libSettings: ChimanewLibrarySettings,
    categoryAssignments: Map<Long, Set<Long>>,
    fanficNsfwMode: com.omnitrack.app.data.model.VnNsfwFilterMode,
    selectedMangaSubtype: String = "ALL",
    selectedNovelSubtype: String = "ALL",
    selectedVnOriginSubtype: String = "ALL",
    selectedVnLengthSubtype: String = "ALL",
    selectedGamePlatform: String = "ALL",
    selectedGameCompletion: String = "ALL",
    selectedBookFormat: String = "ALL",
    selectedBookCategory: String = "ALL",
    combineBooksAndNovels: Boolean = false,
    selectedComicPublisher: String = "ALL",
    selectedComicFormat: String = "ALL",
    selectedFanficSites: Set<String> = emptySet(),
    selectedFanficRating: String = "ALL",
    selectedFanficStatus: String = "ALL",
    selectedFanficMinWords: Int = 0,
    fanficCrossoverOnly: Boolean = false,
    fanficTagFilter: String = "",
    sort: Boolean = true,
    randomShuffleNonce: Int = 0
): List<com.omnitrack.app.data.db.dto.MediaCardSummary> {
    val pageMediaType = tab.mediaTypeFilter
    val shouldGroupSeasons = libSettings.groupAnimeSeasonsInLibrary && searchQuery.isBlank()

    // Phase A: Scope, media subtype, tracker & category filters (evaluated BEFORE status so multi-season statuses merge!)
    val baseScopeMatches = allSummaries.filter { item ->
        if (libSettings.filterLocalEpubsOnly && item.localEpubUri.isNullOrBlank()) {
            return@filter false
        }
        if (item.mediaType == MediaType.FANFICTION && com.omnitrack.app.ui.components.shouldHideFanficItem(item.fanficRating, fanficNsfwMode)) {
            return@filter false
        }
        val tabMatches = when {
            tab.mediaTypeFilter != null -> {
                val typeMatch = tab.mediaTypeFilter == MediaType.ALL ||
                    item.mediaType == tab.mediaTypeFilter ||
                    (combineBooksAndNovels && tab.mediaTypeFilter == MediaType.BOOK && item.mediaType == MediaType.NOVEL)
                val novelSplitMatch = tab.novelSubtypeFilter == null ||
                    (item.mediaType == MediaType.NOVEL &&
                        inferNovelSubtype(item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title, item.fanficSourceSite) == tab.novelSubtypeFilter)
                typeMatch && novelSplitMatch
            }
            tab.categoryId != null -> tab.categoryId in categoryAssignments[item.id].orEmpty()
            tab.isUncategorized -> categoryAssignments[item.id].isNullOrEmpty()
            tab.statusFilter != null -> true // Status checked in Phase C after collapsing multi-season entries
            tab.trackerKey != null -> itemMatchesTrackerKey(item, tab.trackerKey)
            else -> true
        }
        if (!tabMatches) return@filter false

        when (pageMediaType) {
            MediaType.MANGA -> {
                if (selectedMangaSubtype != "ALL") {
                    val selectedSubtypes = selectedMangaSubtype.split(",")
                        .map { it.trim().uppercase() }
                        .filter { it.isNotEmpty() && it != "ALL" }
                        .toSet()
                    if (selectedSubtypes.isNotEmpty() &&
                        inferMangaSubtype(item.originCountry, item.nativeTitle).uppercase() !in selectedSubtypes
                    ) return@filter false
                }
            }
            MediaType.NOVEL -> {
                if (tab.novelSubtypeFilter == null && selectedNovelSubtype != "ALL" &&
                    inferNovelSubtype(item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title, item.fanficSourceSite) != selectedNovelSubtype
                ) return@filter false
            }
            MediaType.VISUAL_NOVEL -> {
                if (selectedVnOriginSubtype != "ALL" && com.omnitrack.app.data.model.inferVnOriginGroup(item.originCountry, item.nativeTitle) != selectedVnOriginSubtype) return@filter false
                if (selectedVnLengthSubtype != "ALL" && com.omnitrack.app.data.model.inferVnLengthGroup(item.runtimeMinutes) != selectedVnLengthSubtype) return@filter false
            }
            MediaType.GAME -> {
                if (selectedGamePlatform != "ALL" && selectedGamePlatform !in com.omnitrack.app.data.model.normalizeGamePlatformGroup(item.platforms, item.platform)) return@filter false
                if (selectedGameCompletion != "ALL") {
                    val compOk = when (selectedGameCompletion) {
                        "MAIN" -> item.gameCompletionTier.equals("MAIN", true) || item.gameCompletionTier.equals("MAIN_PLUS", true)
                        "COMP" -> item.gameCompletionTier.equals("COMPLETIONIST", true) || item.gameCompletionTier.equals("PLATINUM", true)
                        "BEATEN" -> item.status == TrackingStatus.COMPLETED
                        "BACKLOG" -> item.status == TrackingStatus.PLAN_TO_TRACK
                        else -> true
                    }
                    if (!compOk) return@filter false
                }
            }
            MediaType.BOOK -> {
                if (selectedBookFormat != "ALL" && com.omnitrack.app.data.model.normalizeBookFormatGroup(item.bookFormat) != selectedBookFormat) return@filter false
                if (selectedBookCategory != "ALL") {
                    val selectedCats = selectedBookCategory.split(",").filter { it.isNotBlank() && it != "ALL" }.toSet()
                    if (selectedCats.isNotEmpty()) {
                        val subName = com.omnitrack.app.domain.rules.OmniTrackDisplayRules.classifyBookSubcategoryFromSummary(
                            mediaType = item.mediaType,
                            platform = item.platform,
                            originCountry = item.originCountry,
                            fanficSourceSite = item.fanficSourceSite,
                            title = item.title
                        ).name
                        val inferredGroup = lazy { com.omnitrack.app.data.model.inferBookCategoryGroup(item.title, item.platform, null) }
                        val catOk = selectedCats.any { cat ->
                            when (cat) {
                                "BOOK", "LIGHT_NOVEL", "WEB_NOVEL" -> subName == cat
                                else -> inferredGroup.value == cat
                            }
                        }
                        if (!catOk) return@filter false
                    }
                }
            }
            MediaType.COMIC -> {
                if (selectedComicPublisher != "ALL" && com.omnitrack.app.data.model.normalizeComicPublisherGroup(item.comicPublisher, item.platform) != selectedComicPublisher) return@filter false
                if (selectedComicFormat != "ALL" && com.omnitrack.app.data.model.normalizeComicFormatGroup(item.comicFormat) != selectedComicFormat) return@filter false
            }
            MediaType.FANFICTION -> {
                if (selectedFanficSites.isNotEmpty() && selectedFanficSites.none { site -> item.fanficSourceSite.equals(site, ignoreCase = true) }) return@filter false
                if (selectedFanficRating != "ALL" && com.omnitrack.app.data.model.FanficRating.fromRaw(item.fanficRating).code != selectedFanficRating) return@filter false
                if (selectedFanficStatus != "ALL" && com.omnitrack.app.data.model.FanficWorkStatus.fromRaw(item.fanficWorkStatus).name != selectedFanficStatus) return@filter false
                if (selectedFanficMinWords > 0 && (item.fanficWordCount ?: 0) < selectedFanficMinWords) return@filter false
                if (fanficCrossoverOnly && !item.fanficIsCrossover) return@filter false
                if (fanficTagFilter.isNotBlank()) {
                    val primaryHit = item.fanficPrimaryFandom != null && item.fanficPrimaryFandom.contains(fanficTagFilter, ignoreCase = true)
                    val tagsHit = item.fanficTagsSearch != null && item.fanficTagsSearch.contains(fanficTagFilter, ignoreCase = true)
                    if (!primaryHit && !tagsHit) return@filter false
                }
            }
            else -> Unit
        }

        if (libSettings.filterMediaTypes.isNotEmpty() && item.mediaType.name !in libSettings.filterMediaTypes) {
            return@filter false
        }
        if (libSettings.filterTrackers.isNotEmpty() && libSettings.filterTrackers.none { itemMatchesTrackerKey(item, it) }) {
            return@filter false
        }
        val itemCats = categoryAssignments[item.id].orEmpty()
        if (libSettings.filterIncludeCategoryIds.isNotEmpty() && itemCats.none { it in libSettings.filterIncludeCategoryIds }) {
            return@filter false
        }
        if (libSettings.filterExcludeCategoryIds.isNotEmpty() && itemCats.any { it in libSettings.filterExcludeCategoryIds }) {
            return@filter false
        }
        true
    }

    // Pull in manually merged children (e.g. merged Movies/OVAs) whose parent is in baseScopeMatches so they fold into 1 card cleanly
    val scopeIds = baseScopeMatches.mapTo(HashSet()) { it.id }
    val expandedScope = if (shouldGroupSeasons) {
        val extras = allSummaries.filter { candidate ->
            candidate.id !in scopeIds &&
                candidate.linkedParentMediaId != null &&
                candidate.linkedParentMediaId in scopeIds
        }
        if (extras.isEmpty()) baseScopeMatches else baseScopeMatches + extras
    } else {
        baseScopeMatches
    }

    // Phase B: Collapse seasons into 1 card ONLY when Group Anime Seasons is enabled
    val groupedBeforeStatus = if (shouldGroupSeasons) {
        collapseGroupedSeasonsInLibrary(expandedScope)
    } else {
        expandedScope
    }

    // Phase C: Apply status tab / chip, Chimanew Tri-State filters, and search query on collapsed cards
    val groupedItems = groupedBeforeStatus.filter { item ->
        if (tab.statusFilter != null && tab.statusFilter != TrackingStatus.ALL && item.status != tab.statusFilter) {
            return@filter false
        }
        if (tab.statusFilter == null && selectedStatus != TrackingStatus.ALL && item.status != selectedStatus) return@filter false

        val isStarted = item.currentProgress > 0.0 || item.playtimeHours > 0.0 || item.status == TrackingStatus.IN_PROGRESS
        when (libSettings.filterStarted) {
            TriStateFilter.INCLUDE -> if (!isStarted) return@filter false
            TriStateFilter.EXCLUDE -> if (isStarted) return@filter false
            TriStateFilter.OFF -> Unit
        }
        val isCompleted = item.status == TrackingStatus.COMPLETED
        when (libSettings.filterCompleted) {
            TriStateFilter.INCLUDE -> if (!isCompleted) return@filter false
            TriStateFilter.EXCLUDE -> if (isCompleted) return@filter false
            TriStateFilter.OFF -> Unit
        }
        val hasUnreadLeft = (item.totalProgress != null && item.totalProgress > item.currentProgress) ||
            (item.status != TrackingStatus.COMPLETED && item.currentProgress == 0.0)
        when (libSettings.filterUnread) {
            TriStateFilter.INCLUDE -> if (!hasUnreadLeft) return@filter false
            TriStateFilter.EXCLUDE -> if (hasUnreadLeft) return@filter false
            TriStateFilter.OFF -> Unit
        }
        val isRated = (item.userRating ?: 0f) > 0f
        when (libSettings.filterRated) {
            TriStateFilter.INCLUDE -> if (!isRated) return@filter false
            TriStateFilter.EXCLUDE -> if (isRated) return@filter false
            TriStateFilter.OFF -> Unit
        }
        when (libSettings.filterFavorite) {
            TriStateFilter.INCLUDE -> if (!item.isFavorite) return@filter false
            TriStateFilter.EXCLUDE -> if (item.isFavorite) return@filter false
            TriStateFilter.OFF -> Unit
        }

        if (searchQuery.isNotBlank()) {
            var matched = item.title.contains(searchQuery, ignoreCase = true)
            if (!matched) {
                val searchFields = arrayOf(
                    item.nativeTitle,
                    item.searchAliases,
                    item.bookAuthor,
                    item.studioOrNetwork,
                    item.comicPublisher,
                    item.fanficPrimaryFandom,
                    item.fanficTagsSearch,
                    item.fanficSourceSite
                )
                for (f in searchFields) {
                    if (f != null && f.contains(searchQuery, ignoreCase = true)) {
                        matched = true
                        break
                    }
                }
            }
            if (!matched) return@filter false
        }
        true
    }

    if (!sort) return groupedItems

    val asc = libSettings.sortAscending
    return when (libSettings.sortOption) {
        LibrarySortOption.ALPHA -> {
            val base = groupedItems.sortedBy { it.title.lowercase() }
            if (asc) base else base.reversed()
        }
        LibrarySortOption.COMMUNITY_RATING -> {
            if (asc) {
                groupedItems.sortedWith(
                    compareBy<com.omnitrack.app.data.db.dto.MediaCardSummary> { primaryCommunityRating(it) }
                        .thenByDescending { it.lastUpdated }
                )
            } else {
                groupedItems.sortedWith(
                    compareByDescending<com.omnitrack.app.data.db.dto.MediaCardSummary> { primaryCommunityRating(it) }
                        .thenByDescending { it.lastUpdated }
                )
            }
        }
        LibrarySortOption.MY_RATING -> {
            val rated = groupedItems.filter { (it.userRating ?: 0f) > 0f }
            val unrated = groupedItems.filter { (it.userRating ?: 0f) <= 0f }
            val sortedRated = if (asc) {
                rated.sortedWith(
                    compareBy<com.omnitrack.app.data.db.dto.MediaCardSummary> { it.userRating ?: 0f }
                        .thenByDescending { it.lastUpdated }
                )
            } else {
                rated.sortedWith(
                    compareByDescending<com.omnitrack.app.data.db.dto.MediaCardSummary> { it.userRating ?: 0f }
                        .thenByDescending { it.lastUpdated }
                )
            }
            sortedRated + unrated.sortedByDescending { it.lastUpdated }
        }
        LibrarySortOption.TOTAL -> {
            if (asc) groupedItems.sortedBy { it.totalProgress ?: 0.0 }
            else groupedItems.sortedByDescending { it.totalProgress ?: 0.0 }
        }
        LibrarySortOption.REMAINING -> {
            val rem: (com.omnitrack.app.data.db.dto.MediaCardSummary) -> Double = {
                val tot = it.totalProgress ?: 0.0
                if (tot > it.currentProgress) tot - it.currentProgress else 0.0
            }
            if (asc) groupedItems.sortedBy(rem) else groupedItems.sortedByDescending(rem)
        }
        LibrarySortOption.PROGRESS -> {
            val frac: (com.omnitrack.app.data.db.dto.MediaCardSummary) -> Double = {
                val tot = it.totalProgress ?: 0.0
                if (tot > 0.0) (it.currentProgress / tot).coerceIn(0.0, 1.0) else 0.0
            }
            if (asc) groupedItems.sortedBy(frac) else groupedItems.sortedByDescending(frac)
        }
        LibrarySortOption.RANDOM -> {
            val seed = randomShuffleNonce.toLong() * 31337L + groupedItems.size.toLong() * 1337L + if (asc) 1L else 2L
            groupedItems.shuffled(java.util.Random(seed))
        }
        LibrarySortOption.RECENT -> {
            if (asc) groupedItems.sortedBy { it.lastUpdated } else groupedItems.sortedByDescending { it.lastUpdated }
        }
    }
}

internal val ANIME_SEASON_SUFFIX_REGEX = Regex(
    """(?i)(?:\s*[:\-–]?\s*(?:(?:the\s+)?final\s+season|season\s+\d+|\d+(?:st|nd|rd|th)\s+season|part\s+\d+|cour\s+\d+|s\d+|(?:ii|iii|iv|v|vi)|第\s*\d+\s*期)|\s+(?:[2-9]|1[0-5]))\s*$"""
)

internal val ANIME_SEASON_NUM_REGEX = Regex(
    """(?i)(?:season\s+(\d+)|(\d+)(?:st|nd|rd|th)\s+season|s(\d+)|part\s+(\d+)|cour\s+(\d+)|第\s*(\d+)\s*期|\b(ii|iii|iv|v|vi)\b|\s([2-9]|1[0-5]))\s*$"""
)

internal fun detectAnimeSeasonHint(rawTitle: String): Int? {
    val t = rawTitle.trim()
    val m = ANIME_SEASON_NUM_REGEX.find(t) ?: return if (t.contains("final season", ignoreCase = true)) 99 else null
    val roman = m.groupValues[7].uppercase()
    if (roman.isNotEmpty()) {
        return when (roman) {
            "II" -> 2
            "III" -> 3
            "IV" -> 4
            "V" -> 5
            "VI" -> 6
            else -> null
        }
    }
    return listOf(1, 2, 3, 4, 5, 6, 8).firstNotNullOfOrNull { idx ->
        m.groupValues.getOrNull(idx)?.toIntOrNull()
    }
}

internal val ANIME_FRANCHISE_NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{Nd}]")

internal fun parseAnimeFranchiseKey(rawTitle: String): Pair<String, Boolean> {
    var working = rawTitle.trim()
    var hadSuffix = false
    while (true) {
        val next = working.replace(ANIME_SEASON_SUFFIX_REGEX, "").trim()
        if (next == working || next.length < 2) break
        working = next
        hadSuffix = true
    }
    val key = working.lowercase().replace(ANIME_FRANCHISE_NON_ALNUM_REGEX, "")
    return key to hadSuffix
}

internal fun collapseGroupedSeasonsInLibrary(
    items: List<com.omnitrack.app.data.db.dto.MediaCardSummary>
): List<com.omnitrack.app.data.db.dto.MediaCardSummary> {
    if (items.size <= 1) return items
    val byId = items.associateBy { it.id }
    val childrenByParent = mutableMapOf<Long, MutableList<com.omnitrack.app.data.db.dto.MediaCardSummary>>()
    val collapsedIds = HashSet<Long>()

    fun resolveExplicitRootId(item: com.omnitrack.app.data.db.dto.MediaCardSummary): Long {
        var cur = item
        val seen = HashSet<Long>()
        while (cur.linkedParentMediaId != null && cur.linkedParentMediaId in byId && seen.add(cur.id)) {
            val p = byId[cur.linkedParentMediaId] ?: break
            cur = p
        }
        return cur.id
    }

    // 1. Collapse explicitly merged / linked entries (seasons, movies, OVAs) into their root parent
    for (item in items) {
        if (item.linkedParentMediaId == null) continue
        val rootId = resolveExplicitRootId(item)
        if (rootId != item.id && rootId in byId) {
            childrenByParent.getOrPut(rootId) { mutableListOf() }.add(item)
            collapsedIds.add(item.id)
        }
    }

    fun pickDeterministicRoot(group: List<com.omnitrack.app.data.db.dto.MediaCardSummary>): com.omnitrack.app.data.db.dto.MediaCardSummary {
        return group.sortedWith(
            compareBy<com.omnitrack.app.data.db.dto.MediaCardSummary> { parseAnimeFranchiseKey(it.title).second }
                .thenBy { detectAnimeSeasonHint(it.title) ?: 1 }
                .thenBy { it.anilistId ?: Long.MAX_VALUE }
                .thenBy { it.id }
        ).first()
    }

    // 2. Group multi-season Anime sharing the same TMDb TV series ID or IMDb ID (skip 1-ep standalone movies/OVAs unless explicitly linked)
    val tmdbGroups = items
        .filter {
            it.id !in collapsedIds &&
                it.mediaType == MediaType.ANIME &&
                (it.tmdbId ?: 0L) > 0L &&
                (it.totalProgress == null || it.totalProgress > 1.0)
        }
        .groupBy { it.tmdbId!! }
    for ((_, group) in tmdbGroups) {
        if (group.size < 2) continue
        val root = pickDeterministicRoot(group)
        for (member in group) {
            if (member.id != root.id && member.id !in collapsedIds) {
                childrenByParent.getOrPut(root.id) { mutableListOf() }.add(member)
                collapsedIds.add(member.id)
            }
        }
    }

    val imdbGroups = items
        .filter {
            it.id !in collapsedIds &&
                it.mediaType == MediaType.ANIME &&
                !it.imdbId.isNullOrBlank() &&
                (it.totalProgress == null || it.totalProgress > 1.0)
        }
        .groupBy { it.imdbId!!.trim().lowercase() }
    for ((_, group) in imdbGroups) {
        if (group.size < 2) continue
        val root = pickDeterministicRoot(group)
        for (member in group) {
            if (member.id != root.id && member.id !in collapsedIds) {
                childrenByParent.getOrPut(root.id) { mutableListOf() }.add(member)
                collapsedIds.add(member.id)
            }
        }
    }

    // 3. Group remaining Anime by franchise base title (supports S2+S3 even when S1 isn't in library, plus "Base: Arc" subtitles)
    val remainingAnime = items.filter { it.id !in collapsedIds && it.mediaType == MediaType.ANIME }
    val titleKeyGroups = remainingAnime
        .filter { parseAnimeFranchiseKey(it.title).first.length >= 2 }
        .groupBy { parseAnimeFranchiseKey(it.title).first }

    val suffixlessRootsByKey = mutableMapOf<String, com.omnitrack.app.data.db.dto.MediaCardSummary>()
    for ((baseKey, group) in titleKeyGroups) {
        val hasRootOrSeries = group.size >= 2
        if (hasRootOrSeries) {
            val root = pickDeterministicRoot(group)
            for (member in group) {
                if (member.id != root.id && member.id !in collapsedIds) {
                    childrenByParent.getOrPut(root.id) { mutableListOf() }.add(member)
                    collapsedIds.add(member.id)
                }
            }
            suffixlessRootsByKey[baseKey] = root
        } else if (group.size == 1 && !parseAnimeFranchiseKey(group.first().title).second && baseKey.length >= 6) {
            suffixlessRootsByKey[baseKey] = group.first()
        }
    }

    // Match "Franchise Name: Arc Subtitle" into an existing root "Franchise Name" anime entry (unless explicitly unlinked 1-ep movie/OVA)
    for (item in remainingAnime) {
        if (item.id in collapsedIds) continue
        if ((item.totalProgress ?: 0.0) <= 1.0 && item.totalProgress != null) continue
        val colonPrefix = item.title.substringBefore(":").trim()
        if (colonPrefix == item.title.trim()) continue
        val prefixKey = parseAnimeFranchiseKey(colonPrefix).first
        val root = if (prefixKey.length >= 6) suffixlessRootsByKey[prefixKey] else null
        if (root != null && root.id != item.id && root.id !in collapsedIds) {
            childrenByParent.getOrPut(root.id) { mutableListOf() }.add(item)
            collapsedIds.add(item.id)
        }
    }

    if (collapsedIds.isEmpty()) return items

    return items.mapNotNull { item ->
        if (item.id in collapsedIds) return@mapNotNull null
        val children = childrenByParent[item.id] ?: return@mapNotNull item
        val allParts = listOf(item) + children
        val combinedCurrent = allParts.sumOf { it.currentProgress }
        val combinedTotal = if (allParts.any { (it.totalProgress ?: 0.0) > 0.0 }) {
            allParts.sumOf { it.totalProgress ?: it.currentProgress }
        } else {
            item.totalProgress
        }
        val combinedStatus = when {
            allParts.all { it.status == TrackingStatus.COMPLETED } -> TrackingStatus.COMPLETED
            allParts.any { it.status == TrackingStatus.IN_PROGRESS } -> TrackingStatus.IN_PROGRESS
            allParts.any { it.status == TrackingStatus.COMPLETED } -> TrackingStatus.IN_PROGRESS
            allParts.any { it.status == TrackingStatus.ON_HOLD } -> TrackingStatus.ON_HOLD
            allParts.all { it.status == TrackingStatus.PLAN_TO_TRACK } -> TrackingStatus.PLAN_TO_TRACK
            allParts.any { it.status == TrackingStatus.DROPPED } -> TrackingStatus.DROPPED
            combinedCurrent > 0.0 -> TrackingStatus.IN_PROGRESS
            else -> item.status
        }
        item.copy(
            currentProgress = combinedCurrent,
            totalProgress = combinedTotal,
            status = combinedStatus,
            lastUpdated = allParts.maxOf { it.lastUpdated },
            isFavorite = allParts.any { it.isFavorite },
            userRating = item.userRating ?: allParts.mapNotNull { it.userRating }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
        )
    }
}

