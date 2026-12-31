package com.omnitrack.app.data.chimanew

import android.content.Context
import android.net.Uri
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import com.omnitrack.app.data.localbooks.LocalEpubScanner
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.ChimanewBridgeSettings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ChimanewSourceCopy(
    val chimanewMangaId: Long,
    val sourceId: Long,
    val sourceName: String,
    val title: String,
    val highestChapterRead: Double,
    val totalChapters: Int,
    val categories: List<String> = emptyList(),
    val coverUrl: String? = null
)

@Serializable
data class UntrackedChimanewEntry(
    val chimanewMangaId: Long,
    val title: String,
    val sourceName: String,
    val highestChapterRead: Double,
    val totalChapters: Int,
    val coverUrl: String? = null,
    val categories: List<String> = emptyList()
)

data class ChimanewSyncReport(
    val syncedManga: Int,
    val updatedChapters: Int,
    val syncedCategories: Int,
    val duplicateGroups: Int,
    val untrackedCount: Int,
    val sourceLabel: String,
    val autoImportedCount: Int = 0,
    val totalInChimanew: Int = 0,
    val duplicateSourcesMerged: Int = 0,
    val dismissedCount: Int = 0
)

object ChimanewBridgeManager {

    private const val DUPLICATES_CACHE_FILE = "chimanew_duplicates_cache.json"
    private const val UNTRACKED_CACHE_FILE = "chimanew_untracked_cache.json"

    // Verified Chimanew TrackerManager IDs
    private const val TRACKER_MAL = 1L
    private const val TRACKER_ANILIST = 2L
    private const val TRACKER_KITSU = 3L
    private const val TRACKER_SHIKIMORI = 4L
    private const val TRACKER_BANGUMI = 5L
    private const val TRACKER_MANGAUPDATES = 7L
    private const val TRACKER_MANGABAKA = 11L
    private const val TRACKER_COMICK = 12L
    private const val TRACKER_SIMKL = 101L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    // Serializes live sync, .tachibk backup import, and live broadcast updates so concurrent
    // writes never race or insert duplicate library entries.
    private val syncMutex = Mutex()

    internal data class ParsedChimanewManga(
        val chimanewMangaId: Long,
        val sourceId: Long,
        val sourceName: String,
        val title: String,
        val coverUrl: String?,
        val highestChapterRead: Double,
        val totalChapters: Int,
        val categories: List<String>,
        val trackerIds: Map<Long, String>, // syncId -> remoteId string
        val trackerTitles: List<String> = emptyList(),
        val genres: List<String> = emptyList()
    )

    private data class DecodedBackupTracking(
        val syncId: Long,
        val mediaId: String,
        val lastRead: Double,
        val trackingUrl: String,
        val trackerTitle: String
    )

    @Volatile
    private var cachedDuplicateMap: Map<String, List<ChimanewSourceCopy>>? = null

    fun getDuplicateCopiesForMedia(context: Context, mediaId: Long): List<ChimanewSourceCopy> {
        if (mediaId <= 0L) return emptyList()
        return loadDuplicateMap(context)[mediaId.toString()].orEmpty()
    }

    fun peekCachedTotalChapters(item: MediaItemEntity): Int {
        val snapshot = cachedLiveSnapshot ?: return 0
        if (snapshot.isEmpty()) return 0
        val index = MangaLookupIndex(listOf(item))
        return snapshot
            .asSequence()
            .filter { index.match(it) != null }
            .maxOfOrNull { it.totalChapters } ?: 0
    }

    suspend fun resolveMangaIdOffMainThread(context: Context, item: MediaItemEntity): Long? =
        withContext(Dispatchers.IO) {
            val snapshot = queryInstalledChimanewLibrary(context, forceRefresh = false) ?: return@withContext null
            if (snapshot.isEmpty()) return@withContext null
            val index = MangaLookupIndex(listOf(item))
            val matches = snapshot.filter { index.match(it) != null }
            matches.maxByOrNull { it.highestChapterRead }?.chimanewMangaId?.takeIf { it > 0L }
                ?: matches.firstOrNull { it.chimanewMangaId > 0L }?.chimanewMangaId
        }

    fun loadUntrackedEntries(context: Context): List<UntrackedChimanewEntry> {
        val file = File(context.filesDir, UNTRACKED_CACHE_FILE)
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<UntrackedChimanewEntry>>(file.readText())
        }.getOrDefault(emptyList())
    }

    fun removeUntrackedEntry(context: Context, title: String, chimanewMangaId: Long) {
        val current = loadUntrackedEntries(context)
        val filtered = current.filterNot {
            (chimanewMangaId > 0L && it.chimanewMangaId == chimanewMangaId) ||
                it.title.equals(title, ignoreCase = true)
        }
        saveUntrackedEntries(context, filtered)
    }

    @Volatile
    private var cachedLiveSnapshot: List<ParsedChimanewManga>? = null

    @Volatile
    private var cachedLiveSnapshotMs: Long = 0L

    private fun queryInstalledChimanewLibrary(
        context: Context,
        forceRefresh: Boolean = false
    ): List<ParsedChimanewManga>? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = cachedLiveSnapshot
            if (cached != null && now - cachedLiveSnapshotMs < 30_000L) {
                return cached
            }
        }
        val pkg = ExternalAppLauncher.findInstalledChimanewPackage(context) ?: return null
        val providerUri = Uri.parse("content://$pkg.omnitrack.bridge/library")
        val parsed = mutableListOf<ParsedChimanewManga>()
        val queried = runCatching {
            context.contentResolver.query(providerUri, null, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex("manga_id")
                val srcIdIdx = c.getColumnIndex("source_id")
                val srcNameIdx = c.getColumnIndex("source_name")
                val titleIdx = c.getColumnIndex("title")
                val coverIdx = c.getColumnIndex("cover_url")
                val readIdx = c.getColumnIndex("highest_chapter_read")
                val totalIdx = c.getColumnIndex("total_chapters")
                val catsIdx = c.getColumnIndex("categories")
                val genresIdx = c.getColumnIndex("genres")
                val malIdx = c.getColumnIndex("mal_id")
                val alIdx = c.getColumnIndex("anilist_id")
                val muIdx = c.getColumnIndex("mangaupdates_id")
                val bgmIdx = c.getColumnIndex("bangumi_id")
                val kitsuIdx = c.getColumnIndex("kitsu_id")
                val simklIdx = c.getColumnIndex("simkl_id")
                val comickIdx = c.getColumnIndex("comick_id")

                while (c.moveToNext()) {
                    val mId = if (idIdx >= 0) c.getLong(idIdx) else 0L
                    val title = if (titleIdx >= 0) c.getString(titleIdx).orEmpty() else ""
                    if (title.isBlank()) continue
                    val trackers = HashMap<Long, String>()
                    if (malIdx >= 0) c.getString(malIdx)?.takeIf { it.isNotBlank() && it != "0" }?.let { trackers[TRACKER_MAL] = it }
                    if (alIdx >= 0) c.getString(alIdx)?.takeIf { it.isNotBlank() && it != "0" }?.let { trackers[TRACKER_ANILIST] = it }
                    if (muIdx >= 0) c.getString(muIdx)?.takeIf { it.isNotBlank() && it != "0" }?.let { trackers[TRACKER_MANGAUPDATES] = it }
                    if (bgmIdx >= 0) c.getString(bgmIdx)?.takeIf { it.isNotBlank() && it != "0" }?.let { trackers[TRACKER_BANGUMI] = it }
                    if (kitsuIdx >= 0) c.getString(kitsuIdx)?.takeIf { it.isNotBlank() && it != "0" }?.let { trackers[TRACKER_KITSU] = it }
                    if (simklIdx >= 0) c.getString(simklIdx)?.takeIf { it.isNotBlank() && it != "0" }?.let { trackers[TRACKER_SIMKL] = it }
                    if (comickIdx >= 0) c.getString(comickIdx)?.takeIf { it.isNotBlank() && it != "0" }?.let { trackers[TRACKER_COMICK] = it }

                    val cats = if (catsIdx >= 0) {
                        c.getString(catsIdx).orEmpty().split("|").map { it.trim() }.filter { it.isNotEmpty() }
                    } else emptyList()
                    val genres = if (genresIdx >= 0) {
                        c.getString(genresIdx).orEmpty().split("|", ",").map { it.trim() }.filter { it.isNotEmpty() }
                    } else emptyList()

                    parsed.add(
                        ParsedChimanewManga(
                            chimanewMangaId = mId,
                            sourceId = if (srcIdIdx >= 0) c.getLong(srcIdIdx) else 0L,
                            sourceName = if (srcNameIdx >= 0) c.getString(srcNameIdx).orEmpty().ifBlank { "Chimanew" } else "Chimanew",
                            title = title,
                            coverUrl = if (coverIdx >= 0) c.getString(coverIdx)?.takeIf { it.isNotBlank() } else null,
                            highestChapterRead = if (readIdx >= 0) c.getDouble(readIdx) else 0.0,
                            totalChapters = if (totalIdx >= 0) c.getInt(totalIdx) else 0,
                            categories = cats,
                            trackerIds = trackers,
                            genres = genres
                        )
                    )
                }
                true
            } ?: false
        }.getOrDefault(false)

        if (!queried) return null
        cachedLiveSnapshot = parsed
        cachedLiveSnapshotMs = now
        return parsed
    }

    /**
     * Lightweight single-item sync against Chimanew's live bridge ContentProvider (30s snapshot cache).
     * Quietly pulls latest read chapter, total chapter count, and categories when opening a Details page.
     */
    suspend fun syncSingleItemFromInstalledChimanew(
        context: Context,
        item: MediaItemEntity,
        repository: MediaRepository,
        preferenceManager: PreferenceManager,
        forceRefresh: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val snapshot = queryInstalledChimanewLibrary(context, forceRefresh = forceRefresh)
        if (snapshot == null) {
            com.omnitrack.app.util.AppLogger.w("ChimanewSync", "singleSync title='${item.title}' snapshot=null")
            return@withContext false
        }
        if (snapshot.isEmpty()) return@withContext false
        val index = MangaLookupIndex(listOf(item))
        val matches = snapshot.filter { index.match(it) != null }
        com.omnitrack.app.util.AppLogger.i(
            "ChimanewSync",
            "singleSync title='${item.title}' snapshot=${snapshot.size} matches=${matches.size}"
        )
        if (matches.isEmpty()) return@withContext false

        val bestRead = matches.maxOf { it.highestChapterRead }
        val bestTotal = matches.maxOf { it.totalChapters }
        val bestCopy = matches.maxByOrNull { it.highestChapterRead } ?: matches.first()
        val nextProgress = maxOf(item.currentProgress, bestRead)
        // Await persisted lock set: quiet startup sync can run before cache hydrates.
        val manualTotalIds = preferenceManager.manualTotalProgressIds.firstOrNull()
            ?: PreferenceManager.cachedManualTotalProgressIds
        val isManualTotalLocked = item.id > 0L && item.id in manualTotalIds
        val nextTotal = when {
            isManualTotalLocked -> item.totalProgress // incl. cleared/unknown total
            bestTotal > 0 -> maxOf(item.totalProgress ?: 0.0, bestTotal.toDouble())
            else -> item.totalProgress
        }
        val nextStatus = when {
            nextTotal != null && nextTotal > 0.0 && nextProgress >= nextTotal -> TrackingStatus.COMPLETED
            nextProgress > 0.0 && item.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
            else -> item.status
        }
        val liveIdStillExists = item.chimanewMangaId != null && matches.any { it.chimanewMangaId == item.chimanewMangaId }
        val nextChimanewId = if (liveIdStillExists) {
            item.chimanewMangaId
        } else {
            bestCopy.chimanewMangaId.takeIf { it > 0L } ?: item.chimanewMangaId
        }
        val changed = nextProgress != item.currentProgress ||
            nextTotal != item.totalProgress ||
            nextStatus != item.status ||
            nextChimanewId != item.chimanewMangaId

        if (changed) {
            val updated = item.copy(
                currentProgress = nextProgress,
                totalProgress = nextTotal,
                status = nextStatus,
                chimanewMangaId = nextChimanewId
            )
            repository.updateMedia(updated)
        }

        val settings = preferenceManager.chimanewBridgeSettings.first()
        if (!settings.syncMangaCategoriesOnly || item.mediaType == MediaType.MANGA) {
            val allCats = matches.flatMap { it.categories }.distinct()
            if (allCats.isNotEmpty()) {
                syncMangaCategories(item.id, allCats, repository, preferenceManager)
            }
        }
        changed
    }

    /**
     * Clears remembered Chimanew source IDs on all library entries so the source picker appears again.
     */
    suspend fun resetAllRememberedSources(repository: MediaRepository): Int = withContext(Dispatchers.IO) {
        val items = repository.getAllMediaOnce().filter { it.chimanewMangaId != null }
        for (item in items) {
            repository.updateMedia(item.copy(chimanewMangaId = null, lastUpdated = System.currentTimeMillis()))
        }
        items.size
    }

    /**
     * Queries Chimanew's live on-device bridge ContentProvider if available.
     */
    suspend fun syncFromInstalledChimanew(
        context: Context,
        repository: MediaRepository,
        preferenceManager: PreferenceManager
    ): Result<ChimanewSyncReport> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            com.omnitrack.app.data.sync.GlobalSyncStatusManager.start(
                id = "chimanew_sync",
                label = "Syncing Chimanew library"
            )
            try {
                ExternalAppLauncher.findInstalledChimanewPackage(context)
                    ?: return@withLock Result.failure(IllegalStateException("Chimanew is not installed on this device"))

                val parsed = queryInstalledChimanewLibrary(context, forceRefresh = true)
                    ?: return@withLock Result.failure(
                        IllegalStateException("Live bridge provider not active in this Chimanew build — use Import .tachibk Backup below")
                    )

                val settings = preferenceManager.chimanewBridgeSettings.first()
                val report = applyParsedLibrary(context, parsed, settings, repository, preferenceManager, "Live Bridge")
                preferenceManager.updateChimanewBridgeSettings { it.copy(lastStartupError = null) }
                Result.success(report)
            } finally {
                com.omnitrack.app.data.sync.GlobalSyncStatusManager.finish("chimanew_sync")
            }
        }
    }

    /**
     * Imports a Chimanew / Mihon `.tachibk` backup (GZIP + Protobuf) from local storage or Google Drive.
     */
    suspend fun importTachibkBackup(
        context: Context,
        uri: Uri,
        repository: MediaRepository,
        preferenceManager: PreferenceManager
    ): Result<ChimanewSyncReport> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            com.omnitrack.app.data.sync.GlobalSyncStatusManager.start(
                id = "chimanew_sync",
                label = "Importing Chimanew backup"
            )
            try {
                val rawBytes = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val all = input.readBytes()
                        if (all.size >= 2 && all[0] == 0x1f.toByte() && all[1] == 0x8b.toByte()) {
                            GZIPInputStream(ByteArrayInputStream(all)).use { it.readBytes() }
                        } else {
                            all
                        }
                    }
                }.getOrNull() ?: return@withLock Result.failure(IllegalStateException("Could not read .tachibk file"))

                val parsed = runCatching { decodeTachibkProtobuf(rawBytes) }.getOrDefault(emptyList())
                if (parsed.isEmpty()) {
                    return@withLock Result.failure(IllegalStateException("No favorite manga found in backup"))
                }

                val settings = preferenceManager.chimanewBridgeSettings.first()
                val report = applyParsedLibrary(context, parsed, settings, repository, preferenceManager, ".tachibk backup")
                Result.success(report)
            } finally {
                com.omnitrack.app.data.sync.GlobalSyncStatusManager.finish("chimanew_sync")
            }
        }
    }

    /**
     * Handles a live single-manga progress broadcast pushed by Chimanew.
     */
    suspend fun applyLiveBroadcastUpdate(
        context: Context,
        title: String,
        chimanewMangaId: Long,
        chapterNumber: Double,
        trackerIds: Map<Long, String>,
        categories: List<String>,
        repository: MediaRepository,
        preferenceManager: PreferenceManager
    ) = withContext(Dispatchers.IO) {
        if (!chapterNumber.isFinite() || chapterNumber < 0.0 || chapterNumber > 100_000.0) return@withContext
        syncMutex.withLock {
            val settings = preferenceManager.chimanewBridgeSettings.first()
            if (!settings.instantChapterSync) return@withLock
            val allManga = repository.getAllMediaOnce().filter { it.mediaType == MediaType.MANGA }
            val entry = ParsedChimanewManga(
                chimanewMangaId = chimanewMangaId,
                sourceId = 0L,
                sourceName = "Chimanew",
                title = title,
                coverUrl = null,
                highestChapterRead = chapterNumber,
                totalChapters = 0,
                categories = categories,
                trackerIds = trackerIds
            )
            val matched = matchLibraryManga(entry, allManga)
            if (matched == null) {
                if (settings.autoImportNewChimanewTitles && title.isNotBlank()) {
                    val now = System.currentTimeMillis()
                    val newId = repository.insertMedia(
                        MediaItemEntity(
                            title = title.trim(),
                            coverUrl = "",
                            mediaType = MediaType.MANGA,
                            status = if (chapterNumber > 0.0) TrackingStatus.IN_PROGRESS else TrackingStatus.PLAN_TO_TRACK,
                            currentProgress = chapterNumber.coerceAtLeast(0.0),
                            chimanewMangaId = chimanewMangaId.takeIf { it > 0L },
                            malId = trackerIds[TRACKER_MAL]?.toLongOrNull(),
                            anilistId = trackerIds[TRACKER_ANILIST]?.toLongOrNull(),
                            mangaUpdatesId = trackerIds[TRACKER_MANGAUPDATES]?.takeIf { it.isNotBlank() },
                            bangumiId = trackerIds[TRACKER_BANGUMI]?.toLongOrNull(),
                            kitsuId = trackerIds[TRACKER_KITSU]?.toLongOrNull(),
                            simklId = trackerIds[TRACKER_SIMKL]?.toLongOrNull(),
                            comickId = trackerIds[TRACKER_COMICK]?.takeIf { it.isNotBlank() },
                            startedAtMs = if (chapterNumber > 0.0) now else null,
                            lastUpdated = now
                        )
                    )
                    if (categories.isNotEmpty() && newId > 0L) {
                        syncMangaCategories(newId, categories, repository, preferenceManager)
                    }
                }
                return@withLock
            }
            val targetChapter = if (settings.keepHighestAcrossDuplicates) {
                maxOf(matched.currentProgress, chapterNumber)
            } else {
                chapterNumber
            }
            val nextStatus = when {
                targetChapter > 0.0 && matched.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                else -> matched.status
            }
            val updated = matched.copy(
                currentProgress = targetChapter,
                status = nextStatus,
                // Live broadcast reflects the active source the user just read in Chimanew (handles source migrations)
                chimanewMangaId = chimanewMangaId.takeIf { it > 0L } ?: matched.chimanewMangaId,
                startedAtMs = matched.startedAtMs ?: if (targetChapter > 0.0) System.currentTimeMillis() else null,
                lastUpdated = System.currentTimeMillis()
            )
            if (updated != matched) {
                repository.updateMedia(updated)
            }
            if (settings.syncMangaCategoriesOnly && categories.isNotEmpty() && matched.mediaType == MediaType.MANGA) {
                syncMangaCategories(matched.id, categories, repository, preferenceManager)
            }
        }
    }

    private suspend fun applyParsedLibrary(
        context: Context,
        parsed: List<ParsedChimanewManga>,
        settings: ChimanewBridgeSettings,
        repository: MediaRepository,
        preferenceManager: PreferenceManager,
        sourceLabel: String
    ): ChimanewSyncReport {
        // Await persisted lock set once: startup sync can run before cache hydrates.
        val manualTotalIds = preferenceManager.manualTotalProgressIds.firstOrNull()
            ?: PreferenceManager.cachedManualTotalProgressIds
        val allManga = repository.getAllMediaOnce().filter { it.mediaType == MediaType.MANGA }
        val lookupIndex = MangaLookupIndex(allManga)
        val allowNameFallback = settings.autoMatchByNameOnly
        val matchedGroups = LinkedHashMap<Long, MutableList<ParsedChimanewManga>>()
        val unmatchedParsed = mutableListOf<ParsedChimanewManga>()
        val unmatched = mutableListOf<UntrackedChimanewEntry>()

        for (entry in parsed) {
            val match = lookupIndex.match(entry, allowNameFallback = allowNameFallback)
            if (match != null) {
                matchedGroups.getOrPut(match.id) { mutableListOf() }.add(entry)
            } else {
                unmatchedParsed.add(entry)
                unmatched.add(
                    UntrackedChimanewEntry(
                        chimanewMangaId = entry.chimanewMangaId,
                        title = entry.title,
                        sourceName = entry.sourceName,
                        highestChapterRead = entry.highestChapterRead,
                        totalChapters = entry.totalChapters,
                        coverUrl = entry.coverUrl,
                        categories = entry.categories
                    )
                )
            }
        }

        val duplicateMap = HashMap<String, List<ChimanewSourceCopy>>()
        var updatedChapters = 0
        var syncedCategories = 0
        var duplicateGroups = 0

        for ((mediaId, copies) in matchedGroups) {
            val live = repository.getMediaByIdOnce(mediaId) ?: continue
            if (live.mediaType != MediaType.MANGA) continue

            if (copies.size > 1) {
                duplicateGroups++
                duplicateMap[mediaId.toString()] = copies.map { c ->
                    ChimanewSourceCopy(
                        chimanewMangaId = c.chimanewMangaId,
                        sourceId = c.sourceId,
                        sourceName = c.sourceName,
                        title = c.title,
                        highestChapterRead = c.highestChapterRead,
                        totalChapters = c.totalChapters,
                        categories = c.categories,
                        coverUrl = c.coverUrl
                    )
                }.sortedByDescending { it.highestChapterRead }
            }

            val highestFromCopies = if (settings.keepHighestAcrossDuplicates) {
                copies.maxOfOrNull { it.highestChapterRead } ?: 0.0
            } else {
                copies.first().highestChapterRead
            }
            val nextProgress = maxOf(live.currentProgress, highestFromCopies)
            val nextStatus = when {
                nextProgress > 0.0 && live.status == TrackingStatus.PLAN_TO_TRACK -> TrackingStatus.IN_PROGRESS
                else -> live.status
            }
            val defaultChimanewId = copies
                .sortedByDescending { it.highestChapterRead }
                .firstOrNull { it.chimanewMangaId > 0L }
                ?.chimanewMangaId

            val liveIdStillExists = live.chimanewMangaId != null && copies.any { it.chimanewMangaId == live.chimanewMangaId }
            val nextChimanewId = if (liveIdStillExists) {
                live.chimanewMangaId
            } else {
                defaultChimanewId ?: live.chimanewMangaId
            }
            val maxChimanewTotal = copies.maxOfOrNull { it.totalChapters }?.takeIf { it > 0 }?.toDouble()
            val inferredOrigin = live.originCountry?.takeIf { it.isNotBlank() } ?: copies.firstNotNullOfOrNull { c ->
                inferChimanewOriginCountry(c.title, c.sourceName, c.categories, c.genres, c.coverUrl)
            }
            // Never overwrite OmniTrack personalNotes, userRating, custom artwork, or History/Continue Tracking timestamp!
            val updated = live.copy(
                currentProgress = nextProgress,
                totalProgress = if (live.id > 0L && live.id in manualTotalIds) {
                    live.totalProgress // incl. cleared/unknown total
                } else {
                    live.totalProgress?.takeIf { it > 0.0 } ?: maxChimanewTotal
                },
                status = nextStatus,
                chimanewMangaId = nextChimanewId,
                originCountry = inferredOrigin,
                startedAtMs = live.startedAtMs ?: if (nextProgress > 0.0) System.currentTimeMillis() else null
            )
            if (updated != live) {
                repository.updateMedia(updated)
                if (nextProgress > live.currentProgress) updatedChapters++
            }

            if (settings.syncMangaCategoriesOnly) {
                val allCats = copies.flatMap { it.categories }.distinct()
                if (allCats.isNotEmpty()) {
                    syncMangaCategories(mediaId, allCats, repository, preferenceManager)
                    syncedCategories++
                }
            }
        }

        // Clear stale chimanewMangaId links on entries that were removed from Chimanew's library
        // so "Open in Chimanew" never launches a dead ID (keeps the OmniTrack entry & progress safe).
        // Guard against partial/truncated library reads: never mass-unlink when a read looks incomplete.
        if (parsed.isNotEmpty()) {
            val liveChimanewIds = parsed.mapNotNullTo(HashSet()) { it.chimanewMangaId.takeIf { id -> id > 0L } }
            val currentlyLinked = allManga.filter { it.chimanewMangaId != null }
            val candidatesToUnlink = currentlyLinked.filter { existing ->
                val linkedId = existing.chimanewMangaId!!
                existing.id !in matchedGroups && linkedId !in liveChimanewIds
            }
            val looksLikePartialRead = currentlyLinked.size >= 5 &&
                candidatesToUnlink.size > (currentlyLinked.size / 2) &&
                (matchedGroups.isEmpty() || parsed.size < currentlyLinked.size / 2)
            if (looksLikePartialRead) {
                com.omnitrack.app.util.AppLogger.w(
                    "ChimanewBridge",
                    "Skipped mass-unlinking ${candidatesToUnlink.size}/${currentlyLinked.size} manga links (parsed=${parsed.size} looks like a partial read)"
                )
            } else {
                for (existing in candidatesToUnlink) {
                    repository.updateMedia(existing.copy(chimanewMangaId = null))
                }
            }
        }

        val dismissedChimanewIds = runCatching { preferenceManager.dismissedChimanewMangaIds.first() }.getOrDefault(emptySet())
        val dismissedCount = unmatched.count { entry ->
            entry.chimanewMangaId > 0L && entry.chimanewMangaId in dismissedChimanewIds
        }
        val eligibleUnmatchedAll = unmatched.filter { entry ->
            entry.chimanewMangaId <= 0L || entry.chimanewMangaId !in dismissedChimanewIds
        }
        var autoImportedCount = 0
        var duplicateSourcesMerged = matchedGroups.values.sumOf { (it.size - 1).coerceAtLeast(0) }
        val remainingUntracked = if (settings.autoImportNewChimanewTitles && unmatchedParsed.isNotEmpty()) {
            val eligibleUnmatched = unmatchedParsed.filter { entry ->
                entry.chimanewMangaId <= 0L || entry.chimanewMangaId !in dismissedChimanewIds
            }
            // Keep no-tracker manga in Unlinked for manual review unless user opted into name-only auto-matching.
            val (toAutoImport, manualReviewList) = if (settings.autoMatchByNameOnly) {
                eligibleUnmatched to emptyList()
            } else {
                eligibleUnmatched.partition { it.trackerIds.isNotEmpty() }
            }
            // Group by canonical tracker ID first (AniList / MAL / MU / BGM / Kitsu / ComicK / SIMKL)
            // so 2 sources of the same manga using English vs Romaji titles merge cleanly into one entry.
            val groupedNew = toAutoImport.groupBy { entry ->
                val al = entry.trackerIds[TRACKER_ANILIST]?.trim().orEmpty()
                val mal = entry.trackerIds[TRACKER_MAL]?.trim().orEmpty()
                val mu = entry.trackerIds[TRACKER_MANGAUPDATES]?.trim().orEmpty()
                val bgm = entry.trackerIds[TRACKER_BANGUMI]?.trim().orEmpty()
                val kitsu = entry.trackerIds[TRACKER_KITSU]?.trim().orEmpty()
                val comick = entry.trackerIds[TRACKER_COMICK]?.trim().orEmpty()
                val simkl = entry.trackerIds[TRACKER_SIMKL]?.trim().orEmpty()
                when {
                    al.isNotEmpty() -> "AL:$al"
                    mal.isNotEmpty() -> "MAL:$mal"
                    mu.isNotEmpty() -> "MU:$mu"
                    bgm.isNotEmpty() -> "BGM:$bgm"
                    kitsu.isNotEmpty() -> "KITSU:$kitsu"
                    comick.isNotEmpty() -> "CK:$comick"
                    simkl.isNotEmpty() -> "SIMKL:$simkl"
                    else -> "T:${LocalEpubScanner.normalizeMatchKey(entry.title).ifBlank { entry.title.trim().lowercase() }}"
                }
            }
            val now = System.currentTimeMillis()
            for ((normKey, groupCopies) in groupedNew) {
                if (normKey.isBlank()) continue
                if (groupCopies.size > 1) {
                    duplicateSourcesMerged += (groupCopies.size - 1)
                }
                val bestCopy = groupCopies.maxByOrNull { it.highestChapterRead } ?: groupCopies.first()
                val bestRead = if (settings.keepHighestAcrossDuplicates) {
                    groupCopies.maxOfOrNull { it.highestChapterRead } ?: 0.0
                } else {
                    bestCopy.highestChapterRead
                }
                val bestTotal = groupCopies.maxOfOrNull { it.totalChapters }?.takeIf { it > 0 }?.toDouble()
                val mergedTrackers = HashMap<Long, String>()
                groupCopies.forEach { c ->
                    c.trackerIds.forEach { (k, v) ->
                        if (v.isNotBlank()) mergedTrackers.putIfAbsent(k, v)
                    }
                }
                val bestCover = groupCopies.firstNotNullOfOrNull { it.coverUrl?.takeIf { u -> u.isNotBlank() } }.orEmpty()
                val inferredOrigin = groupCopies.firstNotNullOfOrNull { c ->
                    inferChimanewOriginCountry(c.title, c.sourceName, c.categories, c.genres, c.coverUrl)
                }
                val status = when {
                    bestTotal != null && bestTotal > 0.0 && bestRead >= bestTotal -> TrackingStatus.COMPLETED
                    bestRead > 0.0 -> TrackingStatus.IN_PROGRESS
                    else -> TrackingStatus.PLAN_TO_TRACK
                }
                val newId = repository.insertMedia(
                    MediaItemEntity(
                        title = bestCopy.title.trim(),
                        mediaType = MediaType.MANGA,
                        originCountry = inferredOrigin,
                        status = status,
                        currentProgress = bestRead.coerceAtLeast(0.0),
                        totalProgress = bestTotal,
                        coverUrl = bestCover,
                        chimanewMangaId = bestCopy.chimanewMangaId.takeIf { it > 0L },
                        malId = mergedTrackers[TRACKER_MAL]?.toLongOrNull(),
                        anilistId = mergedTrackers[TRACKER_ANILIST]?.toLongOrNull(),
                        mangaUpdatesId = mergedTrackers[TRACKER_MANGAUPDATES]?.takeIf { it.isNotBlank() },
                        bangumiId = mergedTrackers[TRACKER_BANGUMI]?.toLongOrNull(),
                        kitsuId = mergedTrackers[TRACKER_KITSU]?.toLongOrNull(),
                        simklId = mergedTrackers[TRACKER_SIMKL]?.toLongOrNull(),
                        comickId = mergedTrackers[TRACKER_COMICK]?.takeIf { it.isNotBlank() },
                        startedAtMs = if (bestRead > 0.0) now else null,
                        // Keep bulk Chimanew imports out of History & Continue Tracking until user interacts/reads live
                        lastUpdated = 0L
                    )
                )
                if (newId > 0L) {
                    autoImportedCount++
                    if (groupCopies.size > 1) {
                        duplicateGroups++
                        duplicateMap[newId.toString()] = groupCopies.map { c ->
                            ChimanewSourceCopy(
                                chimanewMangaId = c.chimanewMangaId,
                                sourceId = c.sourceId,
                                sourceName = c.sourceName,
                                title = c.title,
                                highestChapterRead = c.highestChapterRead,
                                totalChapters = c.totalChapters,
                                categories = c.categories,
                                coverUrl = c.coverUrl
                            )
                        }.sortedByDescending { it.highestChapterRead }
                    }
                    val allCats = groupCopies.flatMap { it.categories }.distinct()
                    if (allCats.isNotEmpty()) {
                        syncMangaCategories(newId, allCats, repository, preferenceManager)
                        syncedCategories++
                    }
                }
            }
            manualReviewList.map { entry ->
                UntrackedChimanewEntry(
                    chimanewMangaId = entry.chimanewMangaId,
                    title = entry.title,
                    sourceName = entry.sourceName,
                    highestChapterRead = entry.highestChapterRead,
                    totalChapters = entry.totalChapters,
                    coverUrl = entry.coverUrl,
                    categories = entry.categories
                )
            }.distinctBy { LocalEpubScanner.normalizeMatchKey(it.title).ifBlank { it.title.trim().lowercase() } }
        } else {
            eligibleUnmatchedAll.distinctBy { LocalEpubScanner.normalizeMatchKey(it.title).ifBlank { it.title.trim().lowercase() } }
        }

        saveDuplicateMap(context, duplicateMap)
        saveUntrackedEntries(context, remainingUntracked)

        val report = ChimanewSyncReport(
            syncedManga = matchedGroups.size,
            updatedChapters = updatedChapters,
            syncedCategories = syncedCategories,
            duplicateGroups = duplicateGroups,
            untrackedCount = remainingUntracked.size,
            sourceLabel = sourceLabel,
            autoImportedCount = autoImportedCount,
            totalInChimanew = parsed.size,
            duplicateSourcesMerged = duplicateSourcesMerged,
            dismissedCount = dismissedCount
        )
        val summary = formatSyncSummary(report, sourceWord = "Chimanew")
        preferenceManager.updateChimanewBridgeSettings {
            it.copy(lastSyncedMs = System.currentTimeMillis(), lastSyncSummary = summary)
        }
        com.omnitrack.app.util.AppLogger.i("ChimanewBridge", "Sync ($sourceLabel): $summary")

        return report
    }

    internal fun formatSyncSummary(
        report: ChimanewSyncReport,
        sourceWord: String = "Chimanew"
    ): String = buildString {
        if (report.totalInChimanew > 0) {
            append("${report.totalInChimanew} in $sourceWord \u00B7 ")
        }
        append("${report.syncedManga} synced")
        if (report.autoImportedCount > 0) append(" \u00B7 ${report.autoImportedCount} added")
        if (report.untrackedCount > 0) append(" \u00B7 ${report.untrackedCount} unlinked")
        if (report.dismissedCount > 0) append(" \u00B7 ${report.dismissedCount} skipped")
        if (report.duplicateSourcesMerged > 0) append(" \u00B7 ${report.duplicateSourcesMerged} dupes merged")
        if (report.updatedChapters > 0) append(" (${report.updatedChapters} ch updated)")
    }

    private class MangaLookupIndex(libraryManga: List<MediaItemEntity>) {
        private val byChimanewId = HashMap<Long, MediaItemEntity>(libraryManga.size)
        private val byMalId = HashMap<Long, MediaItemEntity>(libraryManga.size)
        private val byAnilistId = HashMap<Long, MediaItemEntity>(libraryManga.size)
        private val byMuId = HashMap<String, MediaItemEntity>(libraryManga.size)
        private val byBgmId = HashMap<Long, MediaItemEntity>(libraryManga.size)
        private val bySimklId = HashMap<Long, MediaItemEntity>(libraryManga.size)
        private val byKitsuId = HashMap<Long, MediaItemEntity>(libraryManga.size)
        private val byComickId = HashMap<String, MediaItemEntity>(libraryManga.size)
        private val byNormTitle = HashMap<String, MediaItemEntity>(libraryManga.size * 2)

        init {
            for (lib in libraryManga) {
                lib.chimanewMangaId?.takeIf { it > 0L }?.let { byChimanewId.putIfAbsent(it, lib) }
                lib.malId?.let { byMalId.putIfAbsent(it, lib) }
                lib.anilistId?.let { byAnilistId.putIfAbsent(it, lib) }
                lib.mangaUpdatesId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let { muRaw ->
                    byMuId.putIfAbsent(muRaw, lib)
                    muRaw.toLongOrNull(10)?.toString(36)?.lowercase()?.let { byMuId.putIfAbsent(it, lib) }
                    muRaw.toLongOrNull(36)?.toString(10)?.let { byMuId.putIfAbsent(it, lib) }
                }
                lib.bangumiId?.let { byBgmId.putIfAbsent(it, lib) }
                lib.simklId?.let { bySimklId.putIfAbsent(it, lib) }
                lib.kitsuId?.let { byKitsuId.putIfAbsent(it, lib) }
                lib.comickId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let { byComickId.putIfAbsent(it, lib) }
                LocalEpubScanner.normalizeMatchKey(lib.title).takeIf { it.isNotBlank() }?.let { byNormTitle.putIfAbsent(it, lib) }
                lib.nativeTitle?.let { LocalEpubScanner.normalizeMatchKey(it) }?.takeIf { it.isNotBlank() }?.let { byNormTitle.putIfAbsent(it, lib) }
                lib.searchAliases?.split("|")?.forEach { alias ->
                    LocalEpubScanner.normalizeMatchKey(alias).takeIf { it.isNotBlank() }?.let { byNormTitle.putIfAbsent(it, lib) }
                }
            }
        }

        fun match(entry: ParsedChimanewManga, allowNameFallback: Boolean = true): MediaItemEntity? {
            if (entry.chimanewMangaId > 0L) byChimanewId[entry.chimanewMangaId]?.let { return it }
            entry.trackerIds[TRACKER_MAL]?.toLongOrNull()?.let { byMalId[it] }?.let { return it }
            entry.trackerIds[TRACKER_ANILIST]?.toLongOrNull()?.let { byAnilistId[it] }?.let { return it }
            entry.trackerIds[TRACKER_MANGAUPDATES]?.trim()?.lowercase()?.let { muRaw ->
                byMuId[muRaw]
                    ?: muRaw.toLongOrNull(10)?.toString(36)?.lowercase()?.let { byMuId[it] }
                    ?: muRaw.toLongOrNull(36)?.toString(10)?.let { byMuId[it] }
            }?.let { return it }
            entry.trackerIds[TRACKER_BANGUMI]?.toLongOrNull()?.let { byBgmId[it] }?.let { return it }
            entry.trackerIds[TRACKER_SIMKL]?.toLongOrNull()?.let { bySimklId[it] }?.let { return it }
            entry.trackerIds[TRACKER_KITSU]?.toLongOrNull()?.let { byKitsuId[it] }?.let { return it }
            entry.trackerIds[TRACKER_COMICK]?.trim()?.lowercase()?.let { byComickId[it] }?.let { return it }
            if (!allowNameFallback) return null
            val normTitle = LocalEpubScanner.normalizeMatchKey(entry.title)
            if (normTitle.isNotBlank()) byNormTitle[normTitle]?.let { return it }
            for (tTitle in entry.trackerTitles) {
                val normTrackerTitle = LocalEpubScanner.normalizeMatchKey(tTitle)
                if (normTrackerTitle.isNotBlank()) byNormTitle[normTrackerTitle]?.let { return it }
            }
            return null
        }
    }

    internal fun matchLibraryMangaForSafety(
        entry: ParsedChimanewManga,
        libraryManga: List<MediaItemEntity>,
        allowNameFallback: Boolean
    ): MediaItemEntity? = MangaLookupIndex(libraryManga).match(entry, allowNameFallback = allowNameFallback)

    /**
     * Internal tracker-priority matching:
     * 1) Exact chimanewMangaId
     * 2) MAL (1L) & AniList (2L)
     * 3) MangaUpdates (7L), Bangumi (5L), SIMKL (101L), Kitsu (3L)
     * 4) ComicK (12L) low-priority fallback
     * 5) Normalized title / nativeTitle / searchAliases
     */
    private fun matchLibraryManga(
        entry: ParsedChimanewManga,
        libraryManga: List<MediaItemEntity>
    ): MediaItemEntity? = MangaLookupIndex(libraryManga).match(entry)

    suspend fun syncMangaCategories(
        mediaId: Long,
        categoryNames: List<String>,
        repository: MediaRepository,
        preferenceManager: PreferenceManager
    ) {
        val existingCats = repository.getAllCategories().first().toMutableList()
        val resolvedIds = LinkedHashSet<Long>()
        for (rawName in categoryNames) {
            val clean = rawName.trim()
            if (clean.isBlank()) continue
            val existing = existingCats.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            if (existing != null) {
                resolvedIds.add(existing.id)
            } else {
                val newId = repository.insertCategory(
                    CategoryEntity(name = clean, orderIndex = existingCats.size, isVisible = true)
                )
                if (newId > 0L) {
                    existingCats.add(CategoryEntity(id = newId, name = clean, orderIndex = existingCats.size))
                    resolvedIds.add(newId)
                }
            }
        }
        if (resolvedIds.isNotEmpty()) {
            val existingAssigned = preferenceManager.categoryAssignments.first()[mediaId].orEmpty()
            preferenceManager.setMediaCategories(mediaId, existingAssigned + resolvedIds)
        }
    }

    private fun loadDuplicateMap(context: Context): Map<String, List<ChimanewSourceCopy>> {
        cachedDuplicateMap?.let { return it }
        val file = File(context.filesDir, DUPLICATES_CACHE_FILE)
        if (!file.exists()) {
            cachedDuplicateMap = emptyMap()
            return emptyMap()
        }
        val decoded = runCatching {
            json.decodeFromString<Map<String, List<ChimanewSourceCopy>>>(file.readText())
        }.getOrDefault(emptyMap())
        cachedDuplicateMap = decoded
        return decoded
    }

    private fun saveDuplicateMap(context: Context, map: Map<String, List<ChimanewSourceCopy>>) {
        cachedDuplicateMap = map
        runCatching {
            File(context.filesDir, DUPLICATES_CACHE_FILE).writeText(json.encodeToString(map))
        }
    }

    private fun saveUntrackedEntries(context: Context, list: List<UntrackedChimanewEntry>) {
        runCatching {
            File(context.filesDir, UNTRACKED_CACHE_FILE).writeText(json.encodeToString(list))
        }
    }

    // ---- Lightweight Native Protobuf Wire Decoder for Mihon / Chimanew `.tachibk` ----

    private class ProtoReader(private val data: ByteArray, private val end: Int = data.size) {
        var pos: Int = 0
        fun hasMore(): Boolean = pos < end

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (pos < end && shift < 64) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        fun readFixed32(): Int {
            if (pos + 4 > end) { pos = end; return 0 }
            val v = (data[pos].toInt() and 0xFF) or
                ((data[pos + 1].toInt() and 0xFF) shl 8) or
                ((data[pos + 2].toInt() and 0xFF) shl 16) or
                ((data[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return v
        }

        fun readFixed64(): Long {
            if (pos + 8 > end) { pos = end; return 0L }
            var v = 0L
            for (i in 0..7) {
                v = v or ((data[pos + i].toLong() and 0xFFL) shl (i * 8))
            }
            pos += 8
            return v
        }

        fun readBytes(): ByteArray {
            val len = readVarint().toInt().coerceAtLeast(0)
            val safeEnd = (pos + len).coerceAtMost(end)
            val slice = data.copyOfRange(pos, safeEnd)
            pos = safeEnd
            return slice
        }

        fun readString(): String = readBytes().toString(Charsets.UTF_8)

        fun skipField(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> readFixed64()
                2 -> readBytes()
                5 -> readFixed32()
                else -> pos = end
            }
        }
    }

    private fun decodeTachibkProtobuf(bytes: ByteArray): List<ParsedChimanewManga> {
        val reader = ProtoReader(bytes)
        val rawMangaBytes = mutableListOf<ByteArray>()
        val categoryByOrder = HashMap<Long, String>()
        val sourceNames = HashMap<Long, String>()

        while (reader.hasMore()) {
            val tag = reader.readVarint().toInt()
            val fieldNum = tag ushr 3
            val wireType = tag and 0x7
            when {
                fieldNum == 1 && wireType == 2 -> rawMangaBytes.add(reader.readBytes())
                fieldNum == 2 && wireType == 2 -> {
                    val (order, name) = decodeBackupCategory(reader.readBytes())
                    if (name.isNotBlank()) categoryByOrder[order] = name
                }
                fieldNum == 101 && wireType == 2 -> {
                    val (srcId, name) = decodeBackupSource(reader.readBytes())
                    if (srcId != 0L && name.isNotBlank()) sourceNames[srcId] = name
                }
                else -> reader.skipField(wireType)
            }
        }

        return rawMangaBytes.mapNotNull { mBytes ->
            decodeBackupManga(mBytes, categoryByOrder, sourceNames)
        }
    }

    private fun decodeBackupCategory(bytes: ByteArray): Pair<Long, String> {
        val r = ProtoReader(bytes)
        var name = ""
        var order = 0L
        while (r.hasMore()) {
            val tag = r.readVarint().toInt()
            val f = tag ushr 3
            val w = tag and 0x7
            when {
                f == 1 && w == 2 -> name = r.readString()
                f == 2 && w == 0 -> order = r.readVarint()
                else -> r.skipField(w)
            }
        }
        return order to name
    }

    private fun decodeBackupSource(bytes: ByteArray): Pair<Long, String> {
        val r = ProtoReader(bytes)
        var name = ""
        var id = 0L
        while (r.hasMore()) {
            val tag = r.readVarint().toInt()
            val f = tag ushr 3
            val w = tag and 0x7
            when {
                f == 1 && w == 2 -> name = r.readString()
                f == 2 && w == 0 -> id = r.readVarint()
                else -> r.skipField(w)
            }
        }
        return id to name
    }

    private fun decodeBackupManga(
        bytes: ByteArray,
        categoryByOrder: Map<Long, String>,
        sourceNames: Map<Long, String>
    ): ParsedChimanewManga? {
        val r = ProtoReader(bytes)
        var sourceId = 0L
        var title = ""
        var coverUrl: String? = null
        var favorite = true
        var highestRead = 0.0
        var totalChapters = 0
        val catOrders = mutableListOf<Long>()
        val trackers = HashMap<Long, String>()
        val trackerTitles = mutableListOf<String>()
        val genres = mutableListOf<String>()

        while (r.hasMore()) {
            val tag = r.readVarint().toInt()
            val f = tag ushr 3
            val w = tag and 0x7
            when {
                f == 1 && w == 0 -> sourceId = r.readVarint()
                f == 3 && w == 2 -> title = r.readString()
                f == 7 && w == 2 -> r.readString().trim().takeIf { it.isNotBlank() }?.let { genres.add(it) }
                f == 9 && w == 2 -> coverUrl = r.readString().takeIf { it.isNotBlank() }
                f == 16 && w == 2 -> {
                    totalChapters++
                    val (isRead, chNum) = decodeBackupChapter(r.readBytes())
                    if (isRead && chNum > highestRead) highestRead = chNum
                }
                f == 17 && w == 0 -> catOrders.add(r.readVarint())
                f == 17 && w == 2 -> {
                    val packed = ProtoReader(r.readBytes())
                    while (packed.hasMore()) catOrders.add(packed.readVarint())
                }
                f == 18 && w == 2 -> {
                    val tr = decodeBackupTracking(r.readBytes())
                    if (tr.syncId > 0L && tr.mediaId.isNotBlank() && tr.mediaId != "0") {
                        trackers[tr.syncId] = tr.mediaId
                    }
                    if (tr.trackerTitle.isNotBlank()) {
                        trackerTitles.add(tr.trackerTitle)
                    }
                    if (tr.lastRead > highestRead) highestRead = tr.lastRead
                }
                f == 100 && w == 0 -> favorite = r.readVarint() != 0L
                else -> r.skipField(w)
            }
        }

        if (!favorite || title.isBlank()) return null
        val cats = catOrders.mapNotNull { categoryByOrder[it] }.distinct()
        val srcLabel = sourceNames[sourceId] ?: "Source #$sourceId"
        return ParsedChimanewManga(
            chimanewMangaId = 0L,
            sourceId = sourceId,
            sourceName = srcLabel,
            title = title,
            coverUrl = coverUrl,
            highestChapterRead = highestRead,
            totalChapters = totalChapters,
            categories = cats,
            trackerIds = trackers,
            trackerTitles = trackerTitles.distinct(),
            genres = genres.distinct()
        )
    }

    internal fun inferChimanewOriginCountry(
        title: String,
        sourceName: String,
        categories: List<String>,
        genres: List<String>,
        coverUrl: String?
    ): String? {
        val tokens = (genres + categories).map { it.trim().lowercase() }
        val src = sourceName.trim().lowercase()
        val cov = coverUrl?.lowercase().orEmpty()
        // Explicit genre / Chimanew category wins first
        if (tokens.any { "manhwa" in it || "webtoon" in it || "korea" in it || it == "kr" }) return "KR"
        if (tokens.any { "manhua" in it || "chinese" in it || "china" in it || it == "cn" }) return "CN"
        if (tokens.any { it == "manga" || "japanese" in it || "japan" in it || "seinen" in it || "shounen" in it || "shonen" in it || "shoujo" in it || "josei" in it || it == "jp" }) return "JP"
        // Script hints in title
        if (title.any { it in '\uAC00'..'\uD7A3' }) return "KR"
        if (title.any { it in '\u3040'..'\u30FF' }) return "JP"
        // Source & cover host hints
        val krSources = listOf(
            "asura", "reaper", "flame", "webtoon", "naver", "kakao", "lezhin", "toomics",
            "tappytoon", "tapas", "manta", "pstatic", "newtoki", "void-scans", "hivetoon",
            "vortexscans", "rizz", "rolia", "luminous", "surya", "nightscans", "manhwaclan",
            "manhwatop", "toonily", "zinmanga", "harimanga", "kaliscan", "1stkiss", "astrascans"
        )
        if (krSources.any { it in src || it in cov }) return "KR"
        val cnSources = listOf(
            "manhuaplus", "manhuaus", "manhuafast", "kuaikan", "kkmh", "bilibili", "ac.qq",
            "colamanga", "baozimh", "dmzj", "manhuagui", "drake", "topmanhua", "manhuazong",
            "snowmtl", "mangamtl"
        )
        if (cnSources.any { it in src || it in cov }) return "CN"
        if (tokens.any { "long strip" in it || "full color" in it }) return "KR"
        return null
    }

    private fun decodeBackupChapter(bytes: ByteArray): Pair<Boolean, Double> {
        val r = ProtoReader(bytes)
        var read = false
        var num = 0.0
        while (r.hasMore()) {
            val tag = r.readVarint().toInt()
            val f = tag ushr 3
            val w = tag and 0x7
            when {
                f == 4 && w == 0 -> read = r.readVarint() != 0L
                f == 9 && w == 5 -> num = Float.fromBits(r.readFixed32()).toDouble()
                else -> r.skipField(w)
            }
        }
        return read to num
    }

    private fun decodeBackupTracking(bytes: ByteArray): DecodedBackupTracking {
        val r = ProtoReader(bytes)
        var syncId = 0L
        var legacyMediaId = 0L
        var modernMediaId = 0L
        var trackingUrl = ""
        var trackerTitle = ""
        var lastRead = 0.0
        while (r.hasMore()) {
            val tag = r.readVarint().toInt()
            val f = tag ushr 3
            val w = tag and 0x7
            when {
                f == 1 && w == 0 -> syncId = r.readVarint()
                f == 3 && w == 0 -> legacyMediaId = r.readVarint()
                f == 4 && w == 2 -> trackingUrl = r.readString()
                f == 5 && w == 2 -> trackerTitle = r.readString()
                f == 6 && w == 5 -> lastRead = Float.fromBits(r.readFixed32()).toDouble()
                f == 100 && w == 0 -> modernMediaId = r.readVarint()
                else -> r.skipField(w)
            }
        }
        val numericId = modernMediaId.takeIf { it > 0L } ?: legacyMediaId.takeIf { it > 0L }
        val urlDerivedId = if (numericId == null && trackingUrl.isNotBlank()) {
            when (syncId) {
                TRACKER_MANGAUPDATES -> Regex("""/series/([a-zA-Z0-9]+)""").find(trackingUrl)?.groupValues?.getOrNull(1)
                TRACKER_COMICK -> Regex("""/comic/([^/?#]+)""").find(trackingUrl)?.groupValues?.getOrNull(1)
                else -> Regex("""/(\d+)(?:/|$)""").find(trackingUrl)?.groupValues?.getOrNull(1)
            }
        } else null
        val effectiveId = numericId?.toString() ?: urlDerivedId.orEmpty()
        return DecodedBackupTracking(
            syncId = syncId,
            mediaId = effectiveId,
            lastRead = lastRead,
            trackingUrl = trackingUrl,
            trackerTitle = trackerTitle.trim()
        )
    }
}
