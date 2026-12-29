package com.omnitrack.app.data.sync

import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dao.SyncQueueDao
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.SyncQueueEntity
import com.omnitrack.app.data.enrichment.HardcoverApiClient
import com.omnitrack.app.data.enrichment.IgdbApiClient
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class SteamImportSummary(
    val imported: Int,
    val updated: Int,
    val error: String? = null
)

data class TrackerImportResult(
    val imported: Int,
    val updated: Int,
    val skipped: Int,
    val error: String? = null
)

data class TrackerDrainSummary(
    val trackerKey: String?,
    val totalPending: Int,
    val pushed: Int,
    val failed: Int,
    val expiredAuth: Boolean,
    val lastError: String? = null
)

@Serializable
data class TrackerSyncOutcome(
    val trackerKey: String,
    val success: Boolean,
    val httpCode: Int? = null,
    val message: String
)

@Serializable
data class RemoteTrackerEntrySnapshot(
    val trackerKey: String,
    val remoteId: String,
    val title: String,
    val coverUrl: String? = null,
    val format: String? = null,
    val year: String? = null,
    val remoteStatus: TrackingStatus? = null,
    val remoteProgress: Double? = null,
    val remoteTotal: Double? = null,
    val remoteVolumes: Int? = null,
    val remoteScore10: Float? = null,
    val remoteNote: String? = null,
    val isFavorite: Boolean? = null,
    val rewatches: Int? = null,
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
    val lastSyncedMs: Long = System.currentTimeMillis()
)

@Serializable
data class TrackerOverrideConfig(
    val useCustomNote: Boolean = false,
    val customNote: String? = null,
    val episodeOffset: Int = 0,
    val isPrivate: Boolean? = null
)

object TrackerMetadataCodec {
    private val codecJson = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    fun decodeMatchedSnapshots(raw: String?): Map<String, RemoteTrackerEntrySnapshot> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { codecJson.decodeFromString<Map<String, RemoteTrackerEntrySnapshot>>(raw) }
            .getOrDefault(emptyMap())
    }

    fun encodeMatchedSnapshots(map: Map<String, RemoteTrackerEntrySnapshot>): String? {
        if (map.isEmpty()) return null
        return runCatching { codecJson.encodeToString(map) }.getOrNull()
    }

    fun decodeOverrides(raw: String?): Map<String, TrackerOverrideConfig> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { codecJson.decodeFromString<Map<String, TrackerOverrideConfig>>(raw) }
            .getOrDefault(emptyMap())
    }

    fun encodeOverrides(map: Map<String, TrackerOverrideConfig>): String? {
        val pruned = map.filterValues {
            it.useCustomNote || !it.customNote.isNullOrBlank() || it.episodeOffset != 0 || it.isPrivate != null
        }
        if (pruned.isEmpty()) return null
        return runCatching { codecJson.encodeToString(pruned) }.getOrNull()
    }

    fun resolveEffectiveNote(item: MediaItemEntity, trackerKey: String, maxChars: Int): String? {
        val ov = decodeOverrides(item.trackerOverridesJson)[trackerKey.uppercase()]
        val legacy = when (trackerKey.uppercase()) {
            "ANILIST" -> item.anilistNotes
            "MAL" -> item.malComments
            "BANGUMI" -> item.bangumiComment
            "SIMKL" -> item.simklMemo
            else -> null
        }
        val raw = if (ov?.useCustomNote == true) {
            ov.customNote?.takeIf { it.isNotBlank() } ?: legacy
        } else {
            item.personalNotes?.takeIf { it.isNotBlank() } ?: legacy
        }?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return if (maxChars > 0) raw.take(maxChars) else raw
    }

    fun resolveEffectiveProgress(item: MediaItemEntity, trackerKey: String, overrideProgress: Double? = null): Int {
        val base = overrideProgress ?: item.currentProgress
        val offset = decodeOverrides(item.trackerOverridesJson)[trackerKey.uppercase()]?.episodeOffset ?: 0
        return (base.toInt() + offset).coerceAtLeast(0)
    }
}

/**
 * Background multi-tracker synchronization engine.
 * Drains the offline-first [SyncQueueDao] queue asynchronously through [NetworkPacer].
 */
class TrackerSyncEngine(
    internal val repository: MediaRepository,
    internal val syncQueueDao: SyncQueueDao,
    internal val tokenManager: TrackerTokenManager,
    internal val client: OkHttpClient = com.omnitrack.app.data.network.NetworkClient.sharedClient
) {
    internal val json = Json { ignoreUnknownKeys = true; isLenient = true }

    internal val pushMutex = Mutex()

    internal fun kotlinx.serialization.json.JsonObjectBuilder.putMdblistRating(rating: Double) {
        if (rating % 1.0 == 0.0) put("rating", rating.toInt()) else put("rating", rating)
    }

    internal val mdblistReadCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<JsonObject>>>()

    internal fun JsonElement?.asSafeObj(): JsonObject? = this as? JsonObject

    internal fun JsonElement?.asSafeArr(): JsonArray? = this as? JsonArray

    internal fun JsonElement?.asSafeStr(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    internal fun JsonElement?.asSafeLong(): Long? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

    internal fun JsonElement?.asSafeInt(): Int? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    internal enum class MergeOutcome { IMPORTED, UPDATED, SKIPPED }

    // Delegating wrappers: bodies moved to TrackerSyncEngine*.kt extension files (pure move).
    suspend fun enqueueProgressUpdate(item: MediaItemEntity, newProgress: Double) = enqueueProgressUpdateImpl(item, newProgress)
    suspend fun enqueueFullSync(item: MediaItemEntity, specificTrackerKeys: Collection<String>? = null) = enqueueFullSyncImpl(item, specificTrackerKeys)
    suspend fun pushSingleEpisodeWatched(item: MediaItemEntity, seasonNumber: Int, episodeNumber: Int, isWatched: Boolean, isContiguous: Boolean, newSequentialProgress: Double) = pushSingleEpisodeWatchedImpl(item, seasonNumber, episodeNumber, isWatched, isContiguous, newSequentialProgress)
    suspend fun drainQueue() = drainQueueImpl()
    suspend fun drainQueueDetailed(targetTrackerKey: String? = null) : TrackerDrainSummary = drainQueueDetailedImpl(targetTrackerKey)
    suspend fun pushItemToTrackers(item: MediaItemEntity, targetTrackerKey: String? = null, selectedTrackerKeys: Set<String>? = null) : List<TrackerSyncOutcome> = pushItemToTrackersImpl(item, targetTrackerKey, selectedTrackerKeys)
    suspend fun pushSeasonRatingToTrakt(item: MediaItemEntity, seasonNumber: Int, rating: Float?) : TrackerSyncOutcome = pushSeasonRatingToTraktImpl(item, seasonNumber, rating)
    suspend fun pushEpisodeRatingToTrakt(item: MediaItemEntity, seasonNumber: Int, episodeNumber: Int, rating: Float?) : TrackerSyncOutcome = pushEpisodeRatingToTraktImpl(item, seasonNumber, episodeNumber, rating)
    suspend fun syncSingleItemFromNuvioReturn(item: MediaItemEntity) : String? = syncSingleItemFromNuvioReturnImpl(item)
    suspend fun pushEpisodeRatingToMdblist(item: MediaItemEntity, seasonNumber: Int, episodeNumber: Int, rating: Float?) : Boolean = pushEpisodeRatingToMdblistImpl(item, seasonNumber, episodeNumber, rating)
    suspend fun importMdblistLibrary(onStatus: (String) -> Unit) : TrackerImportResult = importMdblistLibraryImpl(onStatus)
    suspend fun pullTraktRatingsForItem(item: MediaItemEntity) : String? = pullTraktRatingsForItemImpl(item)
    suspend fun pushEpisodeCommentToTrakt(item: MediaItemEntity, seasonNumber: Int, episodeNumber: Int, comment: String, spoiler: Boolean) : TrackerSyncOutcome = pushEpisodeCommentToTraktImpl(item, seasonNumber, episodeNumber, comment, spoiler)
    suspend fun pullRemoteLibraries(onStatus: (String) -> Unit) : Int = pullRemoteLibrariesImpl(onStatus)
    suspend fun importHardcoverLibrary(onStatus: (String) -> Unit = {}) : BookImportSummary = importHardcoverLibraryImpl(onStatus)
    suspend fun importSteamLibrary(onStatus: (String) -> Unit = {}) : SteamImportSummary = importSteamLibraryImpl(onStatus)
    suspend fun importSteamLibraryDetailed(onStatus: (String) -> Unit = {}) : TrackerImportResult = importSteamLibraryDetailedImpl(onStatus)
    suspend fun importHardcoverLibraryDetailed(onStatus: (String) -> Unit = {}) : TrackerImportResult = importHardcoverLibraryDetailedImpl(onStatus)
    suspend fun importAniListLibrary(onStatus: (String) -> Unit = {}) : TrackerImportResult = importAniListLibraryImpl(onStatus)
    suspend fun importMalLibrary(onStatus: (String) -> Unit = {}) : TrackerImportResult = importMalLibraryImpl(onStatus)
    suspend fun importTraktLibrary(onStatus: (String) -> Unit = {}) : TrackerImportResult = importTraktLibraryImpl(onStatus)
    suspend fun importSimklLibrary(onStatus: (String) -> Unit = {}) : TrackerImportResult = importSimklLibraryImpl(onStatus)
    suspend fun importBangumiLibrary(onStatus: (String) -> Unit = {}) : TrackerImportResult = importBangumiLibraryImpl(onStatus)
    suspend fun importVndbLibrary(onStatus: (String) -> Unit = {}) : TrackerImportResult = importVndbLibraryImpl(onStatus)
    suspend fun searchTrackerDirectly(trackerKey: String, query: String, mediaType: MediaType) : List<RemoteTrackerEntrySnapshot> = searchTrackerDirectlyImpl(trackerKey, query, mediaType)
    suspend fun fetchMatchedTrackerSnapshot(trackerKey: String, item: MediaItemEntity) : RemoteTrackerEntrySnapshot? = fetchMatchedTrackerSnapshotImpl(trackerKey, item)
    suspend fun pullFromTracker(trackerKey: String, item: MediaItemEntity) : Pair<MediaItemEntity?, TrackerSyncOutcome> = pullFromTrackerImpl(trackerKey, item)
    suspend fun deleteRemoteEntry(trackerKey: String, item: MediaItemEntity) : TrackerSyncOutcome = deleteRemoteEntryImpl(trackerKey, item)

}
