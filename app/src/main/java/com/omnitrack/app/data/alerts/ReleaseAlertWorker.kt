package com.omnitrack.app.data.alerts

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.enrichment.CalendarReleaseItem
import com.omnitrack.app.data.enrichment.ReleaseCalendarRepository
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

object ReleaseAlertScheduler {
    private const val UNIQUE_WORK_NAME = "omnitrack_release_alerts_periodic"

    fun syncSchedule(context: Context, enabled: Boolean) {
        runCatching {
            val wm = WorkManager.getInstance(context.applicationContext)
            if (!enabled) {
                wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            } else {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val req = PeriodicWorkRequestBuilder<ReleaseAlertWorker>(6, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    req
                )
            }
        }
    }
}

class ReleaseAlertWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runCatching {
            val app = applicationContext as? OmniTrackApplication ?: return@runCatching Result.success()
            val settings = app.preferenceManager.releaseAlertSettings.first()
            if (!settings.enabled) return@runCatching Result.success()
            val hasDestination = settings.discordWebhookUrl.isNotBlank() ||
                (settings.telegramBotToken.isNotBlank() && settings.telegramChatId.isNotBlank())
            if (!hasDestination) return@runCatching Result.success()

            val activeLibrary = app.repository.getAllMedia().first().filter {
                if (settings.currentlyTrackingOnly) {
                    it.status == TrackingStatus.IN_PROGRESS
                } else {
                    it.status != TrackingStatus.DROPPED && it.status != TrackingStatus.ON_HOLD
                }
            }
            if (activeLibrary.isEmpty()) return@runCatching Result.success()

            val calendarRepo = ReleaseCalendarRepository()
            val baseSchedule = calendarRepo.fetchWeeklyAiringSchedule(force = true, daysAhead = 14)
            val novelVolumes = if (MediaType.NOVEL.name in settings.enabledMediaTypes) {
                calendarRepo.fetchLibraryNovelVolumeReleases(activeLibrary, daysAhead = 14)
            } else {
                emptyList()
            }
            val schedule = baseSchedule + novelVolumes

            val nowSec = System.currentTimeMillis() / 1000L
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)

            val duePairs = schedule
                .filter { rel ->
                    rel.isVerifiedRelease && rel.mediaType.name in settings.enabledMediaTypes
                }
                .mapNotNull { rel ->
                    val matchedLib = findMatchingLibraryItem(activeLibrary, rel) ?: return@mapNotNull null
                    val isDue = if (rel.isDateOnly) {
                        val relDate = Instant.ofEpochSecond(rel.airingAtEpochSec).atZone(zone).toLocalDate()
                        relDate == today
                    } else {
                        val ageSec = nowSec - rel.airingAtEpochSec
                        ageSec in -3600L..(6L * 3600L)
                    }
                    if (!isDue) return@mapNotNull null
                    val dedupKey = canonicalDedupKey(matchedLib.id, rel, zone)
                    if (dedupKey in settings.notifiedKeys) return@mapNotNull null
                    dedupKey to rel.copy(
                        title = matchedLib.title.ifBlank { rel.title },
                        localMediaId = matchedLib.id
                    )
                }
                .distinctBy { it.first }
                .take(10)

            if (duePairs.isNotEmpty()) {
                val sent = ReleaseAlertDispatcher.dispatchReleaseAlerts(settings, duePairs.map { it.second })
                if (sent > 0) {
                    app.preferenceManager.recordNotifiedReleaseKeys(duePairs.map { it.first }.toSet())
                }
            }
            Result.success()
        }.getOrElse { Result.retry() }
    }

    private fun findMatchingLibraryItem(
        library: List<MediaItemEntity>,
        rel: CalendarReleaseItem
    ): MediaItemEntity? {
        if (rel.localMediaId != null) {
            library.firstOrNull { it.id == rel.localMediaId }?.let { return it }
        }
        val relTitles = listOfNotNull(rel.title, rel.titleEnglish, rel.titleRomaji, rel.titleNative)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        return library.firstOrNull { lib ->
            (rel.anilistId != null && lib.anilistId == rel.anilistId && lib.mediaType == rel.mediaType) ||
                (rel.malId != null && lib.malId == rel.malId && lib.mediaType == rel.mediaType) ||
                (rel.tmdbId != null && lib.tmdbId == rel.tmdbId && lib.mediaType == rel.mediaType) ||
                (!rel.imdbId.isNullOrBlank() && lib.imdbId.equals(rel.imdbId, ignoreCase = true) && lib.mediaType == rel.mediaType) ||
                (rel.steamAppId != null && lib.steamAppId == rel.steamAppId) ||
                (!rel.vndbId.isNullOrBlank() && lib.vndbId == rel.vndbId) ||
                (rel.mediaType == lib.mediaType && (
                    lib.title.trim().lowercase() in relTitles ||
                        (!lib.nativeTitle.isNullOrBlank() && lib.nativeTitle.trim().lowercase() in relTitles) ||
                        (!lib.searchAliases.isNullOrBlank() && lib.searchAliases.split("|").any { alias ->
                            alias.trim().lowercase() in relTitles
                        })
                    ))
        }
    }

    private fun canonicalDedupKey(
        libraryId: Long,
        rel: CalendarReleaseItem,
        zone: ZoneId
    ): String {
        val unitKey = when {
            !rel.chapterLabel.isNullOrBlank() -> rel.chapterLabel.trim().lowercase().replace(Regex("\\s+"), "_")
            rel.episodeNumber != null -> "ep_${rel.episodeNumber}"
            else -> Instant.ofEpochSecond(rel.airingAtEpochSec).atZone(zone).toLocalDate().toString()
        }
        return "lib_${libraryId}_${rel.mediaType.name}_s${rel.seasonNumber ?: 0}_u$unitKey"
    }
}
