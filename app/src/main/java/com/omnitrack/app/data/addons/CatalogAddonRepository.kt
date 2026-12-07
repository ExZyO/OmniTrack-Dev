package com.omnitrack.app.data.addons

import androidx.compose.runtime.Immutable
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.data.preferences.CatalogAddonCatalogDef
import com.omnitrack.app.data.preferences.CatalogAddonsSettings
import com.omnitrack.app.data.preferences.InstalledCatalogAddon
import com.omnitrack.app.data.search.OmniSearchRepository
import com.omnitrack.app.data.search.SearchResultItem
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

@Immutable
data class AddonCatalogRail(
    val railId: String,
    val addonId: String,
    val addonName: String,
    val title: String,
    val mediaType: MediaType,
    val showOnHome: Boolean,
    val showInDiscover: Boolean,
    val items: List<SearchResultItem>
)

data class AddonMetaEnrichment(
    val synopsis: String? = null,
    val bannerUrl: String? = null,
    val clearartUrl: String? = null,
    val imdbId: String? = null,
    val releaseYear: String? = null,
    val communityScore: Float? = null
)

/**
 * Strictly Catalog & Metadata-ONLY Stremio-protocol addon client (e.g. AIOMetadata, BingeCat Recommendations).
 * Supports ONLY manifest.json, catalog, and meta resources — ZERO video streaming or debrid endpoints.
 */
object CatalogAddonRepository {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client: OkHttpClient get() = NetworkClient.sharedClient

    @Volatile
    private var cachedRailsSignature: String = ""

    @Volatile
    private var cachedRailsAtMs: Long = 0L

    @Volatile
    private var cachedRails: List<AddonCatalogRail> = emptyList()

    fun buildConfigureUrl(manifestUrl: String): String {
        val normalized = normalizeManifestUrl(manifestUrl)
        val qIdx = normalized.indexOf('?')
        val pathPart = if (qIdx >= 0) normalized.substring(0, qIdx) else normalized
        val queryPart = if (qIdx >= 0) normalized.substring(qIdx) else ""
        val base = pathPart.removeSuffix("/manifest.json").trimEnd('/')
        return "$base/configure$queryPart"
    }

    fun clearRailsCache() {
        cachedRailsSignature = ""
        cachedRailsAtMs = 0L
        cachedRails = emptyList()
    }

    fun normalizeManifestUrl(rawUrl: String): String {
        var cleaned = rawUrl.trim()
        if (cleaned.startsWith("stremio://", ignoreCase = true)) {
            cleaned = "https://" + cleaned.removePrefix("stremio://").removePrefix("STREMIO://")
        }
        if (!cleaned.startsWith("http://", ignoreCase = true) && !cleaned.startsWith("https://", ignoreCase = true)) {
            cleaned = "https://$cleaned"
        }
        val qIdx = cleaned.indexOf('?')
        val pathPart = if (qIdx >= 0) cleaned.substring(0, qIdx) else cleaned
        val queryPart = if (qIdx >= 0) cleaned.substring(qIdx) else ""
        val normalizedPath = if (pathPart.endsWith("/manifest.json", ignoreCase = true)) {
            pathPart
        } else {
            pathPart.trimEnd('/') + "/manifest.json"
        }
        return normalizedPath + queryPart
    }

    suspend fun fetchManifest(rawUrl: String): Result<InstalledCatalogAddon> = withContext(Dispatchers.IO) {
        runCatching {
            val manifestUrl = normalizeManifestUrl(rawUrl)
            val qIdx = manifestUrl.indexOf('?')
            val pathPart = if (qIdx >= 0) manifestUrl.substring(0, qIdx) else manifestUrl
            val queryString = if (qIdx >= 0) manifestUrl.substring(qIdx) else ""
            val baseUrl = pathPart.removeSuffix("/manifest.json").trimEnd('/')

            val req = Request.Builder()
                .url(manifestUrl)
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            val root = json.parseToJsonElement(body) as? JsonObject
                ?: error("Invalid manifest.json")
            val addonId = (root["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                .ifBlank { baseUrl.hashCode().toString() }
            val addonName = (root["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                .ifBlank { "Catalog Addon" }

            // Strictly check ONLY catalog & meta resources (ignore stream completely)
            val resourcesArr = root["resources"] as? JsonArray
            var supportsMeta = false
            resourcesArr?.forEach { el ->
                val resName = when (el) {
                    is JsonPrimitive -> el.contentOrNull
                    is JsonObject -> (el["name"] as? JsonPrimitive)?.contentOrNull
                    else -> null
                }
                if (resName.equals("meta", ignoreCase = true)) {
                    supportsMeta = true
                }
            }

            val catalogsArr = root["catalogs"] as? JsonArray
            val catalogs = catalogsArr?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val type = (o["type"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifBlank { id }
                val extraArr = o["extra"] as? JsonArray
                var supportsSearch = false
                var searchRequired = false
                extraArr?.forEach { exEl ->
                    val exObj = exEl as? JsonObject ?: return@forEach
                    val exName = (exObj["name"] as? JsonPrimitive)?.contentOrNull
                    if (exName.equals("search", ignoreCase = true)) {
                        supportsSearch = true
                        if ((exObj["isRequired"] as? JsonPrimitive)?.booleanOrNull == true) {
                            searchRequired = true
                        }
                    }
                }
                CatalogAddonCatalogDef(
                    type = type,
                    id = id,
                    name = name,
                    supportsSearch = supportsSearch,
                    isSearchOnly = searchRequired
                )
            }.orEmpty()

            if (catalogs.isEmpty() && !supportsMeta) {
                error("This addon has no catalogs or metadata (streaming-only addons are not supported).")
            }

            InstalledCatalogAddon(
                id = addonId,
                name = addonName,
                manifestUrl = manifestUrl,
                baseUrl = baseUrl,
                queryString = queryString,
                enabled = true,
                showOnHome = true,
                showInDiscover = true,
                supportsMeta = supportsMeta,
                catalogs = catalogs
            )
        }
    }

    suspend fun fetchCatalogItems(
        addon: InstalledCatalogAddon,
        catalog: CatalogAddonCatalogDef,
        searchQuery: String? = null
    ): List<SearchResultItem> = withContext(Dispatchers.IO) {
        try {
            val encType = URLEncoder.encode(catalog.type, "UTF-8").replace("+", "%20")
            val encId = URLEncoder.encode(catalog.id, "UTF-8").replace("+", "%20")
            val url = if (!searchQuery.isNullOrBlank()) {
                val encQ = URLEncoder.encode(searchQuery.trim(), "UTF-8").replace("+", "%20")
                "${addon.baseUrl}/catalog/$encType/$encId/search=$encQ.json${addon.queryString}"
            } else {
                "${addon.baseUrl}/catalog/$encType/$encId.json${addon.queryString}"
            }
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "OmniTrack/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject
                    ?: return@withContext emptyList()
                val metas = root["metas"] as? JsonArray ?: return@withContext emptyList()
                metas.take(30).mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    parseMetaToSearchResult(o, catalog.type, addon.name)
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
    }

    suspend fun fetchAllAddonRails(
        settings: CatalogAddonsSettings,
        forceRefresh: Boolean = false
    ): List<AddonCatalogRail> = withContext(Dispatchers.IO) {
        val activeAddons = settings.addons.filter { it.enabled && (it.showOnHome || it.showInDiscover) }
        if (activeAddons.isEmpty()) return@withContext emptyList()

        val sig = activeAddons.joinToString("|") {
            "${it.id}:${it.manifestUrl}:${it.showOnHome}:${it.showInDiscover}"
        }
        val now = System.currentTimeMillis()
        if (!forceRefresh && sig == cachedRailsSignature && cachedRails.isNotEmpty() && now - cachedRailsAtMs < 5 * 60_000L) {
            return@withContext cachedRails
        }

        val targets = activeAddons.flatMap { addon ->
            addon.catalogs.filterNot { it.isSearchOnly }.take(6).map { addon to it }
        }.take(12)

        val result = coroutineScope {
            targets.map { (addon, cat) ->
                async {
                    val items = withTimeoutOrNull(8_000L) {
                        fetchCatalogItems(addon, cat, searchQuery = null)
                    }.orEmpty()
                    if (items.isEmpty()) null
                    else AddonCatalogRail(
                        railId = "addon_${addon.id}_${cat.type}_${cat.id}",
                        addonId = addon.id,
                        addonName = addon.name,
                        title = cat.name,
                        mediaType = mapStremioTypeToMediaType(cat.type, items.firstOrNull()),
                        showOnHome = addon.showOnHome,
                        showInDiscover = addon.showInDiscover,
                        items = items
                    )
                }
            }.awaitAll().filterNotNull()
        }
        cachedRailsSignature = sig
        cachedRailsAtMs = now
        cachedRails = result
        result
    }

    suspend fun searchEnabledAddons(
        settings: CatalogAddonsSettings,
        query: String,
        mediaType: MediaType
    ): List<SearchResultItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val searchTargets = settings.addons
            .filter { it.enabled }
            .flatMap { addon ->
                addon.catalogs.filter { cat ->
                    cat.supportsSearch && (
                        mediaType == MediaType.ALL ||
                            mapStremioTypeToMediaType(cat.type, null) == mediaType ||
                            (mediaType == MediaType.ANIME && cat.type.equals("series", ignoreCase = true))
                        )
                }.take(3).map { addon to it }
            }.take(6)

        if (searchTargets.isEmpty()) return@withContext emptyList()

        coroutineScope {
            searchTargets.map { (addon, cat) ->
                async {
                    withTimeoutOrNull(6_000L) {
                        fetchCatalogItems(addon, cat, searchQuery = trimmed)
                    }.orEmpty()
                }
            }.awaitAll().flatten()
        }.distinctBy { "${it.mediaType.name}_${it.imdbId ?: it.tmdbId ?: it.anilistId ?: it.title.lowercase()}" }
    }

    /**
     * Bridges an addon item into OmniTrack's native AniList / MAL / Bangumi / TMDB / IMDb IDs
     * so opening Details or adding to Library from an addon shelf gives full OmniTrack metadata & tracker sync.
     */
    suspend fun enrichAddonItemForLibraryOrPreview(item: SearchResultItem): SearchResultItem = withContext(Dispatchers.IO) {
        val needsAnimeBridge = item.mediaType == MediaType.ANIME && item.anilistId == null && item.malId == null
        val needsTmdbBridge = (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SHOW) && item.tmdbId == null
        if (!needsAnimeBridge && !needsTmdbBridge) return@withContext item

        runCatching {
            val tmdbKey = com.omnitrack.app.data.preferences.PreferenceManager.cachedTmdbApiKey.ifBlank { null }
            val matches = OmniSearchRepository().searchAll(
                query = item.title,
                filter = item.mediaType,
                tmdbApiKey = tmdbKey
            )
            val normTarget = item.title.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
            val best = matches.firstOrNull { m ->
                (!item.imdbId.isNullOrBlank() && m.imdbId.equals(item.imdbId, ignoreCase = true)) ||
                    m.title.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim() == normTarget
            } ?: matches.firstOrNull() ?: return@withContext item

            item.copy(
                nativeTitle = item.nativeTitle ?: best.nativeTitle,
                synopsis = item.synopsis?.takeIf { it.isNotBlank() } ?: best.synopsis,
                coverUrl = item.coverUrl.ifBlank { best.coverUrl },
                bannerUrl = item.bannerUrl ?: best.bannerUrl,
                releaseYear = item.releaseYear ?: best.releaseYear,
                communityScore = item.communityScore ?: best.communityScore,
                anilistId = item.anilistId ?: best.anilistId,
                malId = item.malId ?: best.malId,
                bangumiId = item.bangumiId ?: best.bangumiId,
                tmdbId = item.tmdbId ?: best.tmdbId,
                imdbId = item.imdbId ?: best.imdbId,
                totalProgress = item.totalProgress ?: best.totalProgress,
                searchAliases = item.searchAliases ?: best.searchAliases
            )
        }.getOrDefault(item)
    }

    /**
     * Optional non-destructive Details metadata enrichment via `{baseUrl}/meta/{type}/{id}.json`.
     */
    suspend fun fetchMetaDetails(
        settings: CatalogAddonsSettings,
        item: MediaItemEntity
    ): AddonMetaEnrichment? = withContext(Dispatchers.IO) {
        if (!settings.useAddonsForDetailsMeta) return@withContext null
        val metaAddons = settings.addons.filter { it.enabled && it.supportsMeta }
        if (metaAddons.isEmpty()) return@withContext null

        val stremioType = when (item.mediaType) {
            MediaType.MOVIE -> "movie"
            MediaType.SHOW -> "series"
            MediaType.ANIME -> if ((item.totalProgress ?: 0.0) == 1.0) "movie" else "series"
            else -> return@withContext null
        }
        val metaId = item.imdbId?.trim()?.takeIf { it.startsWith("tt") }
            ?: item.tmdbId?.let { "tmdb:$it" }
            ?: item.anilistId?.let { "anilist:$it" }
            ?: item.malId?.let { "mal:$it" }
            ?: return@withContext null

        val encId = URLEncoder.encode(metaId, "UTF-8").replace("+", "%20")
        for (addon in metaAddons) {
            val url = "${addon.baseUrl}/meta/$stremioType/$encId.json${addon.queryString}"
            val enriched = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", "OmniTrack/1.0").get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonObject ?: return@use null
                    val meta = root["meta"] as? JsonObject ?: return@use null
                    val syn = (meta["description"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
                    val bg = (meta["background"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
                    val logo = (meta["logo"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
                    val imdb = (meta["imdb_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("tt") }
                    val relYear = (meta["releaseInfo"] as? JsonPrimitive)?.contentOrNull?.let {
                        Regex("""(19|20)\d{2}""").find(it)?.value
                    }
                    val score = (meta["imdbRating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
                    if (syn.isNullOrBlank() && bg.isNullOrBlank() && logo.isNullOrBlank() && imdb.isNullOrBlank()) {
                        null
                    } else {
                        AddonMetaEnrichment(
                            synopsis = syn,
                            bannerUrl = bg?.let { LosslessCoverMapper.toLosslessUrl(it) },
                            clearartUrl = logo,
                            imdbId = imdb,
                            releaseYear = relYear,
                            communityScore = score
                        )
                    }
                }
            }.getOrNull()
            if (enriched != null) return@withContext enriched
        }
        null
    }

    private fun parseMetaToSearchResult(
        o: JsonObject,
        catalogType: String,
        addonName: String
    ): SearchResultItem? {
        val name = (o["name"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
            ?: return null
        if (name.isBlank()) return null

        val rawId = (o["id"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim().orEmpty()
        val rawImdb = (o["imdb_id"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
        val imdbId = rawImdb?.takeIf { it.startsWith("tt") } ?: rawId.takeIf { it.startsWith("tt") }
        val tmdbId = (o["tmdb_id"] as? JsonPrimitive)?.longOrNull
            ?: rawId.takeIf { it.startsWith("tmdb:", true) }?.substringAfter(':')?.toLongOrNull()
        val anilistId = (o["anilist_id"] as? JsonPrimitive)?.longOrNull
            ?: rawId.takeIf { it.startsWith("anilist:", true) }?.substringAfter(':')?.toLongOrNull()
        val malId = (o["mal_id"] as? JsonPrimitive)?.longOrNull
            ?: rawId.takeIf { it.startsWith("mal:", true) }?.substringAfter(':')?.toLongOrNull()

        val rawType = (o["type"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifBlank { catalogType }
        val mediaType = when {
            rawType.equals("anime", ignoreCase = true) || anilistId != null || malId != null || rawId.startsWith("kitsu:", true) -> MediaType.ANIME
            rawType.equals("movie", ignoreCase = true) -> MediaType.MOVIE
            else -> MediaType.SHOW
        }

        val poster = (o["poster"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim().orEmpty()
            .let { if (it.isNotBlank()) LosslessCoverMapper.toLosslessUrl(it) else "" }
        val banner = (o["background"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
            ?.takeIf { it.isNotBlank() }?.let { LosslessCoverMapper.toLosslessUrl(it) }
        val synopsis = (o["description"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()
            ?.takeIf { it.isNotBlank() }
        val year = (o["releaseInfo"] as? JsonPrimitive)?.contentOrNull?.let {
            Regex("""(19|20)\d{2}""").find(it)?.value
        } ?: (o["year"] as? JsonPrimitive)?.contentOrNull?.take(4)
        val rating = (o["imdbRating"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
            ?: (o["imdbRating"] as? JsonPrimitive)?.floatOrNull

        return SearchResultItem(
            title = name,
            synopsis = synopsis,
            coverUrl = poster,
            bannerUrl = banner,
            mediaType = mediaType,
            releaseYear = year,
            communityScore = rating,
            sourceProvider = addonName,
            anilistId = anilistId,
            malId = malId,
            tmdbId = tmdbId,
            imdbId = imdbId
        )
    }

    private fun mapStremioTypeToMediaType(stremioType: String, sample: SearchResultItem?): MediaType {
        if (sample != null) return sample.mediaType
        return when (stremioType.lowercase()) {
            "movie" -> MediaType.MOVIE
            "anime" -> MediaType.ANIME
            else -> MediaType.SHOW
        }
    }
}
