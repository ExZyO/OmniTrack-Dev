package com.omnitrack.app.data.reader.tts

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

enum class TtsCacheSortMode(val label: String) {
    LAST_USED("Last used"),
    SIZE_DESC("Largest"),
    BOOK_AZ("Book A–Z")
}

data class TtsProviderSummary(
    val provider: TtsCacheProvider?, // null = grand total
    val totalBytes: Long = 0L,
    val entryCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val oldestCreatedAtMs: Long = 0L,
    val newestCreatedAtMs: Long = 0L,
    val lastUsedAtMs: Long = 0L,
    val pinnedCount: Int = 0
)

data class TtsCachedVariantGroup(
    val variantId: String,
    val bookId: String,
    val bookTitle: String,
    val chapterId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val provider: TtsCacheProvider,
    val voice: String,
    val model: String,
    val settingsSummary: String,
    val totalBytes: Long,
    val totalDurationMs: Long,
    val cachedParts: Int,
    val totalParts: Int,
    val createdAtMs: Long,
    val lastUsedAtMs: Long,
    val isPinned: Boolean,
    val isPartiallyPinned: Boolean,
    val isLegacy: Boolean,
    val isActivePlaying: Boolean,
    val entryIds: List<String>
) {
    val completenessLabel: String
        get() = when {
            isLegacy -> "$cachedParts file${if (cachedParts == 1) "" else "s"} · Legacy"
            provider == TtsCacheProvider.MODAL && totalParts > 0 -> {
                val unit = if (totalParts == 1) "window" else "windows"
                if (cachedParts >= totalParts) "Complete ($cachedParts/$totalParts $unit)"
                else "Partial ($cachedParts/$totalParts $unit)"
            }
            totalParts > 0 -> {
                val unit = if (totalParts == 1) "chunk" else "chunks"
                if (cachedParts >= totalParts) "Complete ($cachedParts/$totalParts $unit)"
                else "Partial ($cachedParts/$totalParts $unit)"
            }
            else -> "$cachedParts cached part${if (cachedParts == 1) "" else "s"}"
        }
}

data class TtsCachedChapterGroup(
    val chapterGroupId: String,
    val bookId: String,
    val bookTitle: String,
    val chapterId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val isLegacy: Boolean,
    val variants: List<TtsCachedVariantGroup>,
    val totalBytes: Long,
    val totalDurationMs: Long,
    val lastUsedAtMs: Long,
    val hasActivePlaying: Boolean,
    val allEntryIds: List<String>
)

data class TtsCachedBookGroup(
    val bookId: String,
    val bookTitle: String,
    val isLegacy: Boolean,
    val chapters: List<TtsCachedChapterGroup>,
    val totalBytes: Long,
    val totalDurationMs: Long,
    val lastUsedAtMs: Long,
    val totalEntries: Int,
    val pinnedEntries: Int,
    val hasActivePlaying: Boolean,
    val allEntryIds: List<String>
)

data class TtsCacheSnapshot(
    val grandTotal: TtsProviderSummary = TtsProviderSummary(null),
    val modalSummary: TtsProviderSummary = TtsProviderSummary(TtsCacheProvider.MODAL),
    val fishApiSummary: TtsProviderSummary = TtsProviderSummary(TtsCacheProvider.FISH_API),
    val edgeSummary: TtsProviderSummary = TtsProviderSummary(TtsCacheProvider.EDGE),
    val books: List<TtsCachedBookGroup> = emptyList()
)

data class TtsCacheDeleteResult(
    val deletedEntries: Int,
    val freedBytes: Long,
    val blockedActiveEntries: Int,
    val skippedPinnedEntries: Int = 0
)

fun interface TtsCacheDeletionListener {
    fun onCacheKeysDeleted(provider: TtsCacheProvider, deletedCacheKeys: Set<String>)
}

object TtsCacheSnapshotBuilder {

    fun build(
        records: List<TtsCacheEntryRecord>,
        activeEntryIds: Set<String> = emptySet(),
        filterProvider: TtsCacheProvider? = null,
        searchQuery: String = "",
        sortMode: TtsCacheSortMode = TtsCacheSortMode.LAST_USED
    ): TtsCacheSnapshot {
        val grandTotal = summarize(null, records)
        val modalSummary = summarize(
            TtsCacheProvider.MODAL,
            records.filter { it.provider == TtsCacheProvider.MODAL.key }
        )
        val fishSummary = summarize(
            TtsCacheProvider.FISH_API,
            records.filter { it.provider == TtsCacheProvider.FISH_API.key }
        )
        val edgeSummary = summarize(
            TtsCacheProvider.EDGE,
            records.filter { it.provider == TtsCacheProvider.EDGE.key }
        )

        val q = searchQuery.trim()
        val filtered = records.filter { rec ->
            val providerOk = filterProvider == null || rec.provider == filterProvider.key
            val queryOk = q.isEmpty() ||
                rec.bookTitle.contains(q, ignoreCase = true) ||
                rec.chapterTitle.contains(q, ignoreCase = true) ||
                rec.voice.contains(q, ignoreCase = true) ||
                rec.model.contains(q, ignoreCase = true) ||
                rec.settingsSummary.contains(q, ignoreCase = true)
            providerOk && queryOk
        }

        val byBook = filtered.groupBy { rec ->
            if (rec.isLegacy || rec.bookId.isBlank()) TtsCacheMetadataIndex.LEGACY_BOOK_ID else rec.bookId
        }

        val bookGroups = byBook.map { (bookId, bookRecs) ->
            val isLegacyBook = bookId == TtsCacheMetadataIndex.LEGACY_BOOK_ID
            val bookTitle = if (isLegacyBook) {
                TtsCacheMetadataIndex.LEGACY_BOOK_TITLE
            } else {
                bookRecs.firstOrNull { it.bookTitle.isNotBlank() }?.bookTitle
                    ?: TtsCacheMetadataIndex.LEGACY_BOOK_TITLE
            }

            val byChapter = bookRecs.groupBy { rec ->
                if (isLegacyBook) "legacy_${rec.provider}"
                else rec.chapterId.ifBlank { "idx:${rec.chapterIndex}" }
            }

            val chapterGroups = byChapter.map { (chapterKey, chRecs) ->
                val chIdx = chRecs.firstOrNull { it.chapterIndex >= 0 }?.chapterIndex ?: -1
                val chTitle = chRecs.firstOrNull { it.chapterTitle.isNotBlank() }?.chapterTitle
                    ?: if (chIdx >= 0) "Chapter ${chIdx + 1}" else "Unlabelled cached audio"

                val byVariant = chRecs.groupBy { rec ->
                    "${rec.provider}|${rec.voice}|${rec.model}|${rec.settingsFingerprint}"
                }

                val variantGroups = byVariant.map { (variantKey, vRecs) ->
                    val first = vRecs.first()
                    val prov = TtsCacheProvider.fromKey(first.provider) ?: TtsCacheProvider.MODAL
                    val distinctParts = vRecs.mapNotNull { it.partIndex.takeIf { idx -> idx >= 0 } }.toSet()
                    val cachedParts = if (distinctParts.isNotEmpty()) distinctParts.size else vRecs.size
                    val maxTotalParts = vRecs.maxOfOrNull { it.totalParts } ?: 0
                    val pinnedCount = vRecs.count { it.pinned }
                    val ids = vRecs.map { it.entryId }
                    TtsCachedVariantGroup(
                        variantId = "$bookId::$chapterKey::$variantKey",
                        bookId = bookId,
                        bookTitle = bookTitle,
                        chapterId = chapterKey,
                        chapterIndex = chIdx,
                        chapterTitle = chTitle,
                        provider = prov,
                        voice = first.voice.ifBlank { "Default" },
                        model = first.model,
                        settingsSummary = first.settingsSummary,
                        totalBytes = vRecs.sumOf { it.bytes },
                        totalDurationMs = vRecs.sumOf { it.durationMs },
                        cachedParts = cachedParts,
                        totalParts = maxTotalParts,
                        createdAtMs = vRecs.mapNotNull { it.createdAtMs.takeIf { t -> t > 0L } }.minOrNull() ?: 0L,
                        lastUsedAtMs = vRecs.maxOfOrNull { it.lastUsedAtMs } ?: 0L,
                        isPinned = pinnedCount == vRecs.size && vRecs.isNotEmpty(),
                        isPartiallyPinned = pinnedCount in 1 until vRecs.size,
                        isLegacy = vRecs.all { it.isLegacy },
                        isActivePlaying = ids.any { it in activeEntryIds },
                        entryIds = ids
                    )
                }.sortedWith(
                    compareByDescending<TtsCachedVariantGroup> { it.isActivePlaying }
                        .thenByDescending { it.isPinned }
                        .thenByDescending { it.lastUsedAtMs }
                )

                TtsCachedChapterGroup(
                    chapterGroupId = "$bookId::$chapterKey",
                    bookId = bookId,
                    bookTitle = bookTitle,
                    chapterId = chapterKey,
                    chapterIndex = chIdx,
                    chapterTitle = chTitle,
                    isLegacy = isLegacyBook,
                    variants = variantGroups,
                    totalBytes = variantGroups.sumOf { it.totalBytes },
                    totalDurationMs = variantGroups.sumOf { it.totalDurationMs },
                    lastUsedAtMs = variantGroups.maxOfOrNull { it.lastUsedAtMs } ?: 0L,
                    hasActivePlaying = variantGroups.any { it.isActivePlaying },
                    allEntryIds = variantGroups.flatMap { it.entryIds }
                )
            }.sortedWith(
                when (sortMode) {
                    TtsCacheSortMode.SIZE_DESC -> compareByDescending<TtsCachedChapterGroup> { it.totalBytes }
                    TtsCacheSortMode.LAST_USED -> compareByDescending<TtsCachedChapterGroup> { it.lastUsedAtMs }
                    TtsCacheSortMode.BOOK_AZ -> compareBy<TtsCachedChapterGroup> {
                        if (it.chapterIndex >= 0) it.chapterIndex else Int.MAX_VALUE
                    }.thenBy { it.chapterTitle.lowercase() }
                }
            )

            TtsCachedBookGroup(
                bookId = bookId,
                bookTitle = bookTitle,
                isLegacy = isLegacyBook,
                chapters = chapterGroups,
                totalBytes = chapterGroups.sumOf { it.totalBytes },
                totalDurationMs = chapterGroups.sumOf { it.totalDurationMs },
                lastUsedAtMs = chapterGroups.maxOfOrNull { it.lastUsedAtMs } ?: 0L,
                totalEntries = bookRecs.size,
                pinnedEntries = bookRecs.count { it.pinned },
                hasActivePlaying = chapterGroups.any { it.hasActivePlaying },
                allEntryIds = chapterGroups.flatMap { it.allEntryIds }
            )
        }.sortedWith(
            when (sortMode) {
                TtsCacheSortMode.SIZE_DESC -> compareBy<TtsCachedBookGroup> { it.isLegacy }
                    .thenByDescending { it.totalBytes }
                    .thenBy { it.bookTitle.lowercase() }
                TtsCacheSortMode.LAST_USED -> compareBy<TtsCachedBookGroup> { it.isLegacy }
                    .thenByDescending { it.lastUsedAtMs }
                    .thenBy { it.bookTitle.lowercase() }
                TtsCacheSortMode.BOOK_AZ -> compareBy<TtsCachedBookGroup> { it.isLegacy }
                    .thenBy { it.bookTitle.lowercase() }
            }
        )

        return TtsCacheSnapshot(
            grandTotal = grandTotal,
            modalSummary = modalSummary,
            fishApiSummary = fishSummary,
            edgeSummary = edgeSummary,
            books = bookGroups
        )
    }

    private fun summarize(provider: TtsCacheProvider?, list: List<TtsCacheEntryRecord>): TtsProviderSummary {
        if (list.isEmpty()) return TtsProviderSummary(provider)
        val created = list.mapNotNull { it.createdAtMs.takeIf { t -> t > 0L } }
        return TtsProviderSummary(
            provider = provider,
            totalBytes = list.sumOf { it.bytes },
            entryCount = list.size,
            totalDurationMs = list.sumOf { it.durationMs },
            oldestCreatedAtMs = created.minOrNull() ?: 0L,
            newestCreatedAtMs = created.maxOrNull() ?: 0L,
            lastUsedAtMs = list.maxOfOrNull { it.lastUsedAtMs } ?: 0L,
            pinnedCount = list.count { it.pinned }
        )
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "—"
        val totalSec = (durationMs / 1000L).coerceAtLeast(1L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            hrs > 0L -> "${hrs}h ${mins}m"
            mins > 0L -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun formatShortDate(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        return SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(epochMs))
    }
}

/**
 * Shared coordinator owning [TtsCacheMetadataIndex] and all three two-tier provider disk caches.
 *
 * - Ephemeral audio lives under [cacheRootDir] (`cacheDir/<provider>/`).
 * - Pinned audio lives under [pinnedRootDir] (`filesDir/tts_pinned/<provider>/`) when configured,
 *   migrating pre-existing pinned entries on first load/reconcile without losing data on failure.
 * - Strict one-way locking: disk cache methods are never called while holding `index.lock`.
 */
class TtsCacheManager internal constructor(
    cacheRootDir: File,
    private val pinnedRootDir: File? = null,
    private val activeKeyChecker: (TtsCacheProvider, String) -> Boolean = TtsActivePlaybackRegistry::isKeyActive,
    private val activeIdsProvider: () -> Set<String> = TtsActivePlaybackRegistry::activeEntryIdsSnapshot,
    modalMaxBytes: Long = TtsModalDiskCache.DEFAULT_MAX_BYTES,
    fishMaxBytes: Long = TtsFishApiDiskCache.DEFAULT_MAX_BYTES,
    edgeMaxBytes: Long = TtsEdgeDiskCache.DEFAULT_MAX_BYTES,
    clockMs: () -> Long = System::currentTimeMillis
) {
    val index = TtsCacheMetadataIndex(
        cacheRootDir = cacheRootDir,
        pinnedRootDir = pinnedRootDir,
        activeKeyChecker = activeKeyChecker,
        clockMs = clockMs
    )

    val modalCache = TtsModalDiskCache(
        cacheDir = File(cacheRootDir, TtsCacheProvider.MODAL.dirName),
        maxBytes = modalMaxBytes,
        pinnedDir = pinnedRootDir?.let { File(it, TtsCacheProvider.MODAL.dirName) },
        isPinnedKey = { key -> index.isPinned(TtsCacheProvider.MODAL, key) },
        isProtectedKey = { key -> index.isProtectedFromEviction(TtsCacheProvider.MODAL, key) },
        onEntryEvicted = { key -> index.removeEvicted(TtsCacheProvider.MODAL, key) }
    )

    val fishApiCache = TtsFishApiDiskCache(
        cacheDir = File(cacheRootDir, TtsCacheProvider.FISH_API.dirName),
        maxBytes = fishMaxBytes,
        pinnedDir = pinnedRootDir?.let { File(it, TtsCacheProvider.FISH_API.dirName) },
        isPinnedKey = { key -> index.isPinned(TtsCacheProvider.FISH_API, key) },
        isProtectedKey = { key -> index.isProtectedFromEviction(TtsCacheProvider.FISH_API, key) },
        onEntryEvicted = { key -> index.removeEvicted(TtsCacheProvider.FISH_API, key) }
    )

    val edgeCache = TtsEdgeDiskCache(
        cacheDir = File(cacheRootDir, TtsCacheProvider.EDGE.dirName),
        maxBytes = edgeMaxBytes,
        pinnedDir = pinnedRootDir?.let { File(it, TtsCacheProvider.EDGE.dirName) },
        isPinnedKey = { key -> index.isPinned(TtsCacheProvider.EDGE, key) },
        isProtectedKey = { key -> index.isProtectedFromEviction(TtsCacheProvider.EDGE, key) },
        onEntryEvicted = { key -> index.removeEvicted(TtsCacheProvider.EDGE, key) }
    )

    private val deletionListeners = CopyOnWriteArrayList<TtsCacheDeletionListener>()

    fun registerDeletionListener(listener: TtsCacheDeletionListener) {
        deletionListeners.addIfAbsent(listener)
    }

    fun unregisterDeletionListener(listener: TtsCacheDeletionListener) {
        deletionListeners.remove(listener)
    }

    fun loadSnapshot(
        filterProvider: TtsCacheProvider? = null,
        searchQuery: String = "",
        sortMode: TtsCacheSortMode = TtsCacheSortMode.LAST_USED
    ): TtsCacheSnapshot {
        val reconciled = reconcileAndMigratePinned()
        return TtsCacheSnapshotBuilder.build(
            records = reconciled,
            activeEntryIds = activeIdsProvider(),
            filterProvider = filterProvider,
            searchQuery = searchQuery,
            sortMode = sortMode
        )
    }

    /**
     * Reconciles both dirs and migrates any pre-existing pinned entries still in `cacheDir`
     * into `filesDir/tts_pinned/<provider>/`. Failed moves leave the file and index intact.
     */
    fun reconcileAndMigratePinned(): List<TtsCacheEntryRecord> {
        val initial = index.reconcile()
        if (pinnedRootDir == null) return initial
        val toMigrate = initial.filter {
            it.pinned && it.storageTier != TtsCacheMetadataIndex.STORAGE_TIER_PINNED
        }
        if (toMigrate.isEmpty()) return initial
        val migratedTiers = HashMap<String, String>()
        for (rec in toMigrate) {
            val prov = TtsCacheProvider.fromKey(rec.provider) ?: continue
            if (moveProviderFile(prov, rec.cacheKey, toPinned = true)) {
                migratedTiers[rec.entryId] = TtsCacheMetadataIndex.STORAGE_TIER_PINNED
            }
        }
        if (migratedTiers.isNotEmpty()) {
            index.updateStorageTiers(migratedTiers)
            return index.snapshotRecords()
        }
        return initial
    }

    /**
     * Pins or unpins the given entries and moves their backing files between `cacheDir` and
     * `filesDir/tts_pinned/<provider>/`. A failed file move keeps the file safely in place.
     */
    fun setPinned(entryIds: Collection<String>, pinned: Boolean): Int {
        if (entryIds.isEmpty()) return 0
        val distinctIds = entryIds.distinct()
        val changed = index.setPinned(distinctIds, pinned)
        if (pinnedRootDir != null) {
            val targets = index.getRecordsByIds(distinctIds)
            val updatedTiers = HashMap<String, String>()
            for (rec in targets) {
                val prov = TtsCacheProvider.fromKey(rec.provider) ?: continue
                if (moveProviderFile(prov, rec.cacheKey, toPinned = pinned)) {
                    updatedTiers[rec.entryId] = if (pinned) {
                        TtsCacheMetadataIndex.STORAGE_TIER_PINNED
                    } else {
                        TtsCacheMetadataIndex.STORAGE_TIER_EPHEMERAL
                    }
                }
            }
            if (updatedTiers.isNotEmpty()) {
                index.updateStorageTiers(updatedTiers)
            }
        }
        return changed
    }

    private fun moveProviderFile(provider: TtsCacheProvider, cacheKey: String, toPinned: Boolean): Boolean =
        when (provider) {
            TtsCacheProvider.MODAL -> modalCache.moveTier(cacheKey, toPinned)
            TtsCacheProvider.FISH_API -> fishApiCache.moveTier(cacheKey, toPinned)
            TtsCacheProvider.EDGE -> edgeCache.moveTier(cacheKey, toPinned)
        }

    fun deleteEntries(
        entryIds: Collection<String>,
        respectPinned: Boolean = false
    ): TtsCacheDeleteResult {
        if (entryIds.isEmpty()) return TtsCacheDeleteResult(0, 0L, 0, 0)
        val targets = index.getRecordsByIds(entryIds.distinct())
        if (targets.isEmpty()) return TtsCacheDeleteResult(0, 0L, 0, 0)

        val keysByProvider = HashMap<TtsCacheProvider, MutableList<TtsCacheEntryRecord>>()
        var blockedActive = 0
        var skippedPinned = 0

        for (rec in targets) {
            val prov = TtsCacheProvider.fromKey(rec.provider) ?: continue
            if (activeKeyChecker(prov, rec.cacheKey)) {
                blockedActive++
                continue
            }
            if (respectPinned && rec.pinned) {
                skippedPinned++
                continue
            }
            keysByProvider.getOrPut(prov) { ArrayList() }.add(rec)
        }

        var freedBytes = 0L
        val deletedIds = ArrayList<String>()

        for ((provider, recs) in keysByProvider) {
            val keys = recs.map { it.cacheKey }
            val freed = when (provider) {
                TtsCacheProvider.MODAL -> modalCache.deleteKeys(keys)
                TtsCacheProvider.FISH_API -> fishApiCache.deleteKeys(keys)
                TtsCacheProvider.EDGE -> edgeCache.deleteKeys(keys)
            }
            freedBytes += freed
            recs.forEach { deletedIds.add(it.entryId) }
            val deletedKeySet = keys.toSet()
            deletionListeners.forEach { listener ->
                runCatching { listener.onCacheKeysDeleted(provider, deletedKeySet) }
            }
        }

        if (deletedIds.isNotEmpty()) {
            index.removeEntries(deletedIds)
        }
        return TtsCacheDeleteResult(
            deletedEntries = deletedIds.size,
            freedBytes = freedBytes,
            blockedActiveEntries = blockedActive,
            skippedPinnedEntries = skippedPinned
        )
    }

    fun clearEngine(provider: TtsCacheProvider, includePinned: Boolean = false): TtsCacheDeleteResult {
        val ids = index.reconcile()
            .filter { it.provider == provider.key }
            .map { it.entryId }
        return deleteEntries(ids, respectPinned = !includePinned)
    }

    fun clearAll(includePinned: Boolean = false): TtsCacheDeleteResult {
        val ids = index.reconcile().map { it.entryId }
        return deleteEntries(ids, respectPinned = !includePinned)
    }

    companion object {
        const val PINNED_ROOT_DIR_NAME = "tts_pinned"

        @Volatile
        private var instance: TtsCacheManager? = null

        fun getInstance(context: Context): TtsCacheManager {
            return instance ?: synchronized(this) {
                val app = context.applicationContext
                instance ?: TtsCacheManager(
                    cacheRootDir = app.cacheDir,
                    pinnedRootDir = File(app.filesDir, PINNED_ROOT_DIR_NAME)
                ).also { instance = it }
            }
        }
    }
}
