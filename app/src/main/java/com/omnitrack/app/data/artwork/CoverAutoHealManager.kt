package com.omnitrack.app.data.artwork

import android.content.Context
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Automatically repairs broken or stale library cover URLs in the background when UI image loads
 * fail (e.g., rotated AniList CDN links or dead remote covers), verifying the replacement via HEAD/GET
 * before persisting it to Room so all surfaces update reactively.
 */
object CoverAutoHealManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val healSemaphore = Semaphore(2)
    private val attemptedKeys = ConcurrentHashMap<String, Boolean>()

    private fun isImageUrlReachable(client: OkHttpClient, rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val probeClient = client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        fun isImageContentType(header: String?): Boolean {
            if (header.isNullOrBlank()) return true
            val lower = header.lowercase()
            return lower.startsWith("image/") || lower.startsWith("application/octet-stream")
        }
        val headResult = runCatching {
            val req = Request.Builder().url(url).head().build()
            probeClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    isImageContentType(resp.header("Content-Type"))
                } else if (resp.code == 405 || resp.code == 403) {
                    null // Retry with ranged GET
                } else {
                    false
                }
            }
        }.getOrNull()
        if (headResult != null) return headResult

        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-64")
                .get()
                .build()
            probeClient.newCall(req).execute().use { resp ->
                (resp.isSuccessful || resp.code == 206) &&
                    isImageContentType(resp.header("Content-Type"))
            }
        }.getOrDefault(false)
    }

    fun requestHealLibraryCover(
        context: Context,
        mediaId: Long,
        failedUrl: String?
    ) {
        if (mediaId <= 0L) return
        val normalizedFailed = failedUrl?.trim().orEmpty()
        val dedupKey = "$mediaId:$normalizedFailed"
        if (attemptedKeys.putIfAbsent(dedupKey, true) != null) return

        val appContext = context.applicationContext
        scope.launch {
            healSemaphore.withPermit {
                try {
                    val app = appContext as? OmniTrackApplication ?: return@withPermit
                    if (normalizedFailed.startsWith("http://", ignoreCase = true) ||
                        normalizedFailed.startsWith("https://", ignoreCase = true)
                    ) {
                        app.coverCache.deleteCover(normalizedFailed)
                        app.coverCache.deleteCover(LosslessCoverMapper.toLosslessUrl(normalizedFailed))
                        app.coverCache.deleteCover(LosslessCoverMapper.toGridThumbnailUrl(normalizedFailed))
                    }

                    val entity = app.repository.getMediaByIdOnce(mediaId) ?: return@withPermit
                    val httpClient = NetworkClient.getClient(appContext)

                    val isFailedDead = when {
                        normalizedFailed.isBlank() -> true
                        normalizedFailed.startsWith("http://", ignoreCase = true) ||
                            normalizedFailed.startsWith("https://", ignoreCase = true) ->
                            !isImageUrlReachable(httpClient, normalizedFailed)
                        else -> !ArtworkModelResolver.isUsableArtworkPath(normalizedFailed)
                    }
                    if (!isFailedDead) return@withPermit

                    val deadVariants = buildSet {
                        if (normalizedFailed.isNotBlank()) {
                            add(normalizedFailed)
                            if (normalizedFailed.startsWith("http://", ignoreCase = true) ||
                                normalizedFailed.startsWith("https://", ignoreCase = true)
                            ) {
                                add(LosslessCoverMapper.toLosslessUrl(normalizedFailed))
                                add(LosslessCoverMapper.toGridThumbnailUrl(normalizedFailed))
                            }
                        }
                    }

                    val artRepo = ArtworkWaterfallRepository(preferenceManager = app.preferenceManager)
                    val candidates = artRepo.searchArtworkCandidates(
                        title = entity.title,
                        mediaType = entity.mediaType,
                        anilistId = entity.anilistId,
                        malId = entity.malId,
                        mangadexId = entity.mangadexId,
                        nativeTitle = entity.nativeTitle,
                        originCountry = entity.originCountry,
                        defaultCoverUrl = null,
                        forceRefresh = true,
                        vndbId = entity.vndbId,
                        steamAppId = entity.steamAppId,
                        openLibraryId = entity.openLibraryId,
                        bookAuthor = entity.bookAuthor,
                        comicVineId = entity.comicVineId
                    )

                    val replacement = candidates
                        .asSequence()
                        .filter { !it.isBanner && it.url.isNotBlank() }
                        .filter { cand ->
                            cand.url !in deadVariants &&
                                LosslessCoverMapper.toLosslessUrl(cand.url) !in deadVariants
                        }
                        .take(12)
                        .firstOrNull { cand -> isImageUrlReachable(httpClient, cand.url) }
                        ?: return@withPermit

                    val latest = app.repository.getMediaByIdOnce(mediaId) ?: return@withPermit
                    val healedUrl = replacement.url
                    val shouldUpdateCustom = !latest.customCoverPath.isNullOrBlank() && (
                        latest.customCoverPath == normalizedFailed ||
                            LosslessCoverMapper.toLosslessUrl(latest.customCoverPath) == normalizedFailed ||
                            LosslessCoverMapper.toGridThumbnailUrl(latest.customCoverPath) == normalizedFailed ||
                            !ArtworkModelResolver.isUsableArtworkPath(latest.customCoverPath)
                        )
                    app.repository.updateMedia(
                        latest.copy(
                            coverUrl = healedUrl,
                            customCoverPath = if (shouldUpdateCustom) healedUrl else latest.customCoverPath
                        )
                    )
                    AppLogger.i("CoverAutoHeal", "Healed cover for '${latest.title}' (id=$mediaId) -> ${replacement.sourceName}")
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    AppLogger.w("CoverAutoHeal", "Failed auto-healing cover for mediaId=$mediaId: ${e.message}")
                }
            }
        }
    }
}
