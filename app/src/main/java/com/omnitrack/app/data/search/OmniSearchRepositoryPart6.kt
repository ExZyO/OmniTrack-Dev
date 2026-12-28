package com.omnitrack.app.data.search

import androidx.compose.runtime.Immutable
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// Split from OmniSearchRepository.kt (pure move, no behaviour change). See review packet.

internal suspend fun OmniSearchRepository.fetchDailyCriticsPickImpl(
    tmdbApiKey: String? = null,
    mediaType: MediaType = MediaType.ALL
): SearchResultItem? = withContext(Dispatchers.IO) {
    if (mediaType == MediaType.FANFICTION) return@withContext null
    val dayKey = java.time.LocalDate.now().toEpochDay()
    val pref = com.omnitrack.app.data.preferences.PreferenceManager.cachedPreferredTitleLanguage
    val cacheKey = "${dayKey}_${mediaType.name}_${pref.name}"
    OmniSearchRepository.cachedCriticsPickByKey[cacheKey]?.let { return@withContext it }

    val rawPool: List<SearchResultItem> = when (mediaType) {
        MediaType.ALL -> {
            coroutineScope {
                val moviesDef = async {
                    NetworkPacer.withTmdbPacing {
                        runCatching {
                            val req = buildTmdbRequest("movie/top_rated?language=en-US&page=1", tmdbApiKey)
                                ?: return@runCatching emptyList()
                            client.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) emptyList()
                                else {
                                    val arr = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                                        ?.get("results") as? JsonArray ?: return@use emptyList()
                                    parseTmdbDiscoverItems(arr, MediaType.MOVIE)
                                }
                            }
                        }.getOrDefault(emptyList())
                    }
                }
                val showsDef = async {
                    NetworkPacer.withTmdbPacing {
                        runCatching {
                            val req = buildTmdbRequest("tv/top_rated?language=en-US&page=1", tmdbApiKey)
                                ?: return@runCatching emptyList()
                            client.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) emptyList()
                                else {
                                    val arr = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject)
                                        ?.get("results") as? JsonArray ?: return@use emptyList()
                                    parseTmdbDiscoverItems(arr, MediaType.SHOW)
                                }
                            }
                        }.getOrDefault(emptyList())
                    }
                }
                val movies = moviesDef.await()
                val shows = showsDef.await()
                buildList {
                    val maxLen = maxOf(movies.size, shows.size)
                    for (i in 0 until maxLen) {
                        movies.getOrNull(i)?.let { add(it) }
                        shows.getOrNull(i)?.let { add(it) }
                    }
                }
            }
        }
        MediaType.MOVIE -> fetchDiscoverMoviesShelves("top_rated", tmdbApiKey)
        MediaType.SHOW -> fetchDiscoverShowsShelves("top_rated", tmdbApiKey)
        MediaType.ANIME -> fetchDiscoverAnimeShelves("top_rated")
        MediaType.MANGA -> fetchDiscoverMangaShelves("top_rated")
        MediaType.NOVEL -> fetchDiscoverNovelsShelves("top_rated_ln")
        MediaType.VISUAL_NOVEL -> fetchDiscoverVisualNovelsShelves("top_rated")
        MediaType.GAME -> fetchDiscoverGamesShelves("top_rated")
        MediaType.BOOK -> fetchDiscoverBooksShelves("classics_poetry")
        MediaType.COMIC -> fetchDiscoverComicsShelves("indie")
        MediaType.FANFICTION -> emptyList()
    }

    val withCleanBanner = rawPool.filter {
        !it.bannerUrl.isNullOrBlank() &&
            it.bannerUrl != it.coverUrl &&
            !com.omnitrack.app.data.artwork.ArtworkModelResolver.isAutoScreenshotUrl(it.bannerUrl)
    }
    val pool = withCleanBanner.ifEmpty { rawPool.filter { it.coverUrl.isNotBlank() } }
    val pick = if (pool.isNotEmpty()) {
        val offset = ((dayKey + mediaType.ordinal * 7L) % pool.size).toInt().let {
            if (it < 0) it + pool.size else it
        }
        pool[offset]
    } else null
    if (pick != null) {
        OmniSearchRepository.cachedCriticsPickByKey[cacheKey] = pick
    }
    pick
}

internal fun OmniSearchRepository.cleanSynopsis(raw: String?): String? = OmniSearchRepository.Companion.cleanSynopsis(raw)
