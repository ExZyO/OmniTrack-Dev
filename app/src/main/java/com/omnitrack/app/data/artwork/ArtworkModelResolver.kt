package com.omnitrack.app.data.artwork

import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves user-selected custom artwork paths/URLs and matches library items
 * so manually chosen covers and banners appear consistently across the app.
 */
object ArtworkModelResolver {

    private val TRAILING_SEASON_REGEX = Regex(
        "\\s+(?:season\\s+\\d+|part\\s+\\d+|cour\\s+\\d+|\\d+(?:st|nd|rd|th)\\s+season|s\\d+|final\\s+season|the\\s+final)$",
        RegexOption.IGNORE_CASE
    )

    private val localPathUsableCache = ConcurrentHashMap<String, Boolean>()
    private val inFlightPathChecks = ConcurrentHashMap.newKeySet<String>()
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun invalidateLocalPathCache(path: String? = null) {
        if (path == null) {
            localPathUsableCache.clear()
            inFlightPathChecks.clear()
            return
        }
        val clean = path.trim()
        val stripped = if (clean.startsWith("file://", ignoreCase = true)) {
            clean.substring("file://".length)
        } else {
            clean
        }
        if (stripped.isNotBlank()) {
            localPathUsableCache.remove(stripped)
            inFlightPathChecks.remove(stripped)
        }
    }

    fun isUsableArtworkPath(pathOrUrl: String?): Boolean {
        val raw = pathOrUrl?.trim()?.takeIf { it.isNotBlank() && it != "NONE" } ?: return false
        if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true) ||
            raw.startsWith("content://", ignoreCase = true)
        ) {
            return true
        }
        val filePath = if (raw.startsWith("file://", ignoreCase = true)) {
            raw.substring("file://".length)
        } else {
            raw
        }
        if (filePath.isBlank()) return false
        localPathUsableCache[filePath]?.let { return it }
        // Never block the Android UI thread with synchronous stat() syscalls during composition,
        // but queue a single background IO check so missing/0-byte local files fall back cleanly.
        val isMainThread = runCatching {
            android.os.Looper.getMainLooper()?.thread === Thread.currentThread()
        }.getOrDefault(false)
        if (isMainThread) {
            if (inFlightPathChecks.add(filePath)) {
                probeScope.launch {
                    try {
                        val file = File(filePath)
                        localPathUsableCache[filePath] = file.exists() && file.isFile && file.length() > 0L
                    } finally {
                        inFlightPathChecks.remove(filePath)
                    }
                }
            }
            return true
        }
        val file = File(filePath)
        val usable = file.exists() && file.isFile && file.length() > 0L
        localPathUsableCache[filePath] = usable
        return usable
    }

    fun toCoilModel(pathOrUrl: String?, preferGridThumbnail: Boolean = false): Any? {
        val raw = pathOrUrl?.trim()?.takeIf { isUsableArtworkPath(it) } ?: return null
        return when {
            raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) ->
                if (preferGridThumbnail) LosslessCoverMapper.toGridThumbnailUrl(raw)
                else LosslessCoverMapper.toLosslessUrl(raw)
            raw.startsWith("content://", ignoreCase = true) || raw.startsWith("file://", ignoreCase = true) ->
                raw
            else -> File(raw)
        }
    }

    /**
     * Resolves Home/Discover Hero backdrop models capped cleanly at HD width (`w1280` on TMDb)
     * so mobile carousels never pull 4K `/original/` bitmaps while Details stays untouched.
     */
    fun toHeroBackdropModel(pathOrUrl: String?): Any? {
        val raw = pathOrUrl?.trim()?.takeIf { isUsableArtworkPath(it) } ?: return null
        return when {
            raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) ->
                LosslessCoverMapper.toHeroBackdropUrl(raw)
            raw.startsWith("content://", ignoreCase = true) || raw.startsWith("file://", ignoreCase = true) ->
                raw
            else -> File(raw)
        }
    }

    fun preferredCover(summary: MediaCardSummary): String {
        summary.customCoverPath?.takeIf { isUsableArtworkPath(it) }?.let { return it }
        if (summary.artworkRole == "BANNER_AS_COVER") {
            summary.customBannerPath?.takeIf { isUsableArtworkPath(it) }?.let { return it }
            summary.bannerUrl?.takeIf { isUsableArtworkPath(it) }?.let { return it }
        }
        // Never hand back a dead local path / "NONE" sentinel: callers overlay this
        // over a working remote cover (e.g. Screen Adaptations) and the dead path
        // then renders as a permanently blank box. Blank lets them keep their cover.
        return summary.coverUrl.takeIf { isUsableArtworkPath(it) }.orEmpty()
    }

    /**
     * Rejects VN gameplay screenshots or Steam store screenshot stills as automatic
     * hero/Discover banners. Manual custom banners explicitly chosen by the user bypass this.
     */
    fun isAutoScreenshotUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        return lower.contains("t.vndb.org/sf/") ||
            lower.contains("t.vndb.org/st/") ||
            (lower.contains("steamstatic.com") && lower.contains("ss_"))
    }

    fun isBannerDisabled(summary: MediaCardSummary): Boolean =
        summary.customBannerPath == "NONE" || summary.artworkRole == "DISABLE_BANNER"

    fun preferredBanner(summary: MediaCardSummary): String? {
        if (isBannerDisabled(summary)) return null
        summary.customBannerPath?.takeIf { isUsableArtworkPath(it) }?.let { return it }
        return when (summary.artworkRole) {
            "COVER_AS_BANNER" -> preferredCover(summary).takeIf { it.isNotBlank() }
            else -> summary.bannerUrl?.takeIf {
                it.isNotBlank() && it != summary.coverUrl && !isAutoScreenshotUrl(it)
            }
        }
    }

    private fun isTypeCompatible(queryType: MediaType?, summaryType: MediaType): Boolean {
        if (queryType == null || queryType == MediaType.ALL || summaryType == queryType) return true
        return (queryType == MediaType.ANIME && (summaryType == MediaType.SHOW || summaryType == MediaType.MOVIE)) ||
            ((queryType == MediaType.SHOW || queryType == MediaType.MOVIE) && summaryType == MediaType.ANIME)
    }

    private fun normalizeTitleFast(raw: String): String {
        if (raw.isBlank()) return ""
        val sb = StringBuilder(raw.length)
        var pendingSpace = false
        for (i in raw.indices) {
            val ch = raw[i]
            if (Character.isLetterOrDigit(ch)) {
                if (pendingSpace && sb.isNotEmpty()) sb.append(' ')
                pendingSpace = false
                sb.append(Character.toLowerCase(ch))
            } else {
                pendingSpace = true
            }
        }
        return sb.toString()
    }

    private fun stripSeasonFast(norm: String): String {
        var cur = norm.trim()
        while (true) {
            val next = cur.replace(TRAILING_SEASON_REGEX, "").trim()
            if (next == cur || next.length < 3) break
            cur = next
        }
        return cur
    }

    private class LibraryMatchIndex(library: List<MediaCardSummary>) {
        val byFanficWork = HashMap<String, MutableList<MediaCardSummary>>()
        val byFanficUrl = HashMap<String, MutableList<MediaCardSummary>>()
        val byAnilistId = HashMap<Long, MutableList<MediaCardSummary>>()
        val byMalId = HashMap<Long, MutableList<MediaCardSummary>>()
        val byTmdbId = HashMap<Long, MutableList<MediaCardSummary>>()
        val byImdbId = HashMap<String, MutableList<MediaCardSummary>>()
        val byVndbId = HashMap<String, MutableList<MediaCardSummary>>()
        val bySteamId = HashMap<Long, MutableList<MediaCardSummary>>()
        val byComicVineId = HashMap<Long, MutableList<MediaCardSummary>>()
        val byMetronId = HashMap<Long, MutableList<MediaCardSummary>>()
        val byOpenLibId = HashMap<String, MutableList<MediaCardSummary>>()
        val byNormTitle = HashMap<String, MutableList<MediaCardSummary>>()
        val byBaseSeriesTitle = HashMap<String, MutableList<MediaCardSummary>>()

        init {
            val sorted = library.sortedWith(
                compareByDescending<MediaCardSummary> {
                    isUsableArtworkPath(it.customCoverPath) || isUsableArtworkPath(it.customBannerPath)
                }
                    .thenByDescending { it.linkedParentMediaId == null }
                    .thenByDescending { it.lastUpdated }
            )
            for (summary in sorted) {
                summary.fanficWorkId?.trim()?.takeIf { it.isNotBlank() }?.let {
                    byFanficWork.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.fanficSourceUrl?.trim()?.takeIf { it.isNotBlank() }?.let {
                    byFanficUrl.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.anilistId?.let {
                    byAnilistId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.malId?.let {
                    byMalId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.tmdbId?.let {
                    byTmdbId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.imdbId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let {
                    byImdbId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.vndbId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let {
                    byVndbId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.steamAppId?.let {
                    bySteamId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.comicVineId?.let {
                    byComicVineId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.metronId?.let {
                    byMetronId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                summary.openLibraryId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let {
                    byOpenLibId.getOrPut(it) { ArrayList(2) }.add(summary)
                }
                val normTitle = normalizeTitleFast(summary.title)
                if (normTitle.isNotEmpty()) {
                    byNormTitle.getOrPut(normTitle) { ArrayList(2) }.add(summary)
                    if (summary.mediaType == MediaType.ANIME ||
                        summary.mediaType == MediaType.SHOW ||
                        summary.mediaType == MediaType.MOVIE
                    ) {
                        val base = stripSeasonFast(normTitle)
                        if (base.length >= 5) {
                            byBaseSeriesTitle.getOrPut(base) { ArrayList(2) }.add(summary)
                        }
                    }
                }
                summary.nativeTitle?.let { nat ->
                    val normNative = normalizeTitleFast(nat)
                    if (normNative.isNotEmpty() && normNative != normTitle) {
                        byNormTitle.getOrPut(normNative) { ArrayList(2) }.add(summary)
                    }
                }
            }
        }
    }

    private val indexCacheLock = Any()
    @Volatile private var cachedLibRef0: List<MediaCardSummary>? = null
    @Volatile private var cachedIdx0: LibraryMatchIndex? = null
    @Volatile private var cachedLibRef1: List<MediaCardSummary>? = null
    @Volatile private var cachedIdx1: LibraryMatchIndex? = null

    private fun getIndex(library: List<MediaCardSummary>): LibraryMatchIndex {
        val r0 = cachedLibRef0
        if (r0 === library) {
            cachedIdx0?.let { return it }
        }
        val r1 = cachedLibRef1
        if (r1 === library) {
            cachedIdx1?.let { return it }
        }
        val built = LibraryMatchIndex(library)
        synchronized(indexCacheLock) {
            if (cachedLibRef0 === library) {
                cachedIdx0?.let { return it }
            }
            if (cachedLibRef1 === library) {
                cachedIdx1?.let { return it }
            }
            cachedLibRef1 = cachedLibRef0
            cachedIdx1 = cachedIdx0
            cachedLibRef0 = library
            cachedIdx0 = built
        }
        return built
    }

    private fun firstCompatible(
        bucket: List<MediaCardSummary>?,
        queryType: MediaType?
    ): MediaCardSummary? {
        if (bucket.isNullOrEmpty()) return null
        if (queryType == null || queryType == MediaType.ALL) return bucket[0]
        var compatFallback: MediaCardSummary? = null
        for (i in bucket.indices) {
            val s = bucket[i]
            if (s.mediaType == queryType) return s
            if (compatFallback == null && isTypeCompatible(queryType, s.mediaType)) {
                compatFallback = s
            }
        }
        return compatFallback
    }

    fun findLibraryMatch(
        library: List<MediaCardSummary>,
        mediaType: MediaType? = null,
        anilistId: Long? = null,
        malId: Long? = null,
        tmdbId: Long? = null,
        imdbId: String? = null,
        vndbId: String? = null,
        steamAppId: Long? = null,
        comicVineId: Long? = null,
        metronId: Long? = null,
        openLibraryId: String? = null,
        fanficWorkId: String? = null,
        fanficSourceUrl: String? = null,
        title: String? = null,
        nativeTitle: String? = null
    ): MediaCardSummary? {
        if (library.isEmpty()) return null
        val index = getIndex(library)

        // Pass 1: O(1) external ID match
        fanficWorkId?.trim()?.takeIf { it.isNotBlank() }?.let { key ->
            firstCompatible(index.byFanficWork[key], mediaType)?.let { return it }
        }
        fanficSourceUrl?.trim()?.takeIf { it.isNotBlank() }?.let { key ->
            firstCompatible(index.byFanficUrl[key], mediaType)?.let { return it }
        }
        if (anilistId != null) {
            firstCompatible(index.byAnilistId[anilistId], mediaType)?.let { return it }
        }
        if (malId != null) {
            firstCompatible(index.byMalId[malId], mediaType)?.let { return it }
        }
        if (tmdbId != null) {
            firstCompatible(index.byTmdbId[tmdbId], mediaType)?.let { return it }
        }
        imdbId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let { key ->
            firstCompatible(index.byImdbId[key], mediaType)?.let { return it }
        }
        vndbId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let { key ->
            firstCompatible(index.byVndbId[key], mediaType)?.let { return it }
        }
        if (steamAppId != null) {
            firstCompatible(index.bySteamId[steamAppId], mediaType)?.let { return it }
        }
        if (comicVineId != null) {
            firstCompatible(index.byComicVineId[comicVineId], mediaType)?.let { return it }
        }
        if (metronId != null) {
            firstCompatible(index.byMetronId[metronId], mediaType)?.let { return it }
        }
        openLibraryId?.trim()?.takeIf { it.isNotBlank() }?.lowercase()?.let { key ->
            firstCompatible(index.byOpenLibId[key], mediaType)?.let { return it }
        }

        // Pass 2: O(1) normalized title / nativeTitle match
        val normTitle = title?.let(::normalizeTitleFast)?.takeIf { it.isNotEmpty() }
        if (normTitle != null) {
            firstCompatible(index.byNormTitle[normTitle], mediaType)?.let { return it }
        }
        val normNative = nativeTitle?.let(::normalizeTitleFast)?.takeIf { it.isNotEmpty() }
        if (normNative != null) {
            firstCompatible(index.byNormTitle[normNative], mediaType)?.let { return it }
        }

        // Pass 3: O(1) season-base fallback for ANIME / SHOW / MOVIE
        val isSeriesMatchable = mediaType == null ||
            mediaType == MediaType.ALL ||
            mediaType == MediaType.ANIME ||
            mediaType == MediaType.SHOW ||
            mediaType == MediaType.MOVIE
        if (isSeriesMatchable && normTitle != null) {
            val baseQuery = stripSeasonFast(normTitle)
            if (baseQuery.length >= 5) {
                firstCompatible(index.byBaseSeriesTitle[baseQuery], mediaType)?.let { return it }
            }
        }
        return null
    }
}
