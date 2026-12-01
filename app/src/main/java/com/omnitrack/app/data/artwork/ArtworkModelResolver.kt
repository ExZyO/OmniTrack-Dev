package com.omnitrack.app.data.artwork

import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import java.io.File

/**
 * Resolves user-selected custom artwork paths/URLs and matches library items
 * so manually chosen covers and banners appear consistently across the app.
 */
object ArtworkModelResolver {

    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{Nd}]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val TRAILING_SEASON_REGEX = Regex(
        "\\s+(?:season\\s+\\d+|part\\s+\\d+|cour\\s+\\d+|\\d+(?:st|nd|rd|th)\\s+season|s\\d+|final\\s+season|the\\s+final)$",
        RegexOption.IGNORE_CASE
    )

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
        val file = File(filePath)
        return file.exists() && file.isFile && file.length() > 0L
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

    fun preferredCover(summary: MediaCardSummary): String {
        summary.customCoverPath?.takeIf { isUsableArtworkPath(it) }?.let { return it }
        if (summary.artworkRole == "BANNER_AS_COVER") {
            summary.customBannerPath?.takeIf { isUsableArtworkPath(it) }?.let { return it }
            summary.bannerUrl?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return summary.coverUrl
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

    private fun normalizeTitleForMatch(raw: String): String =
        raw.lowercase()
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    private fun stripSeasonForMatch(norm: String): String {
        var cur = norm.trim()
        while (true) {
            val next = cur.replace(TRAILING_SEASON_REGEX, "").trim()
            if (next == cur || next.length < 3) break
            cur = next
        }
        return cur
    }

    private fun pickBestMatch(candidates: List<MediaCardSummary>): MediaCardSummary? {
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareByDescending<MediaCardSummary> {
                isUsableArtworkPath(it.customCoverPath) || isUsableArtworkPath(it.customBannerPath)
            }
                .thenByDescending { it.linkedParentMediaId == null }
                .thenByDescending { it.lastUpdated }
        ).firstOrNull()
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
        val cleanImdb = imdbId?.trim()?.takeIf { it.isNotBlank() }
        val cleanVndb = vndbId?.trim()?.takeIf { it.isNotBlank() }
        val cleanOpenLib = openLibraryId?.trim()?.takeIf { it.isNotBlank() }
        val cleanFanficWork = fanficWorkId?.trim()?.takeIf { it.isNotBlank() }
        val cleanFanficUrl = fanficSourceUrl?.trim()?.takeIf { it.isNotBlank() }
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() }
        val cleanNative = nativeTitle?.trim()?.takeIf { it.isNotBlank() }

        val compatible = library.filter { isTypeCompatible(mediaType, it.mediaType) }
        if (compatible.isEmpty()) return null

        // Pass 1: Strict external ID match (prefer exact mediaType, then cross-type anime<->show/movie)
        val idMatches = compatible.filter { summary ->
            (cleanFanficWork != null && summary.fanficWorkId == cleanFanficWork) ||
                (cleanFanficUrl != null && summary.fanficSourceUrl == cleanFanficUrl) ||
                (anilistId != null && summary.anilistId == anilistId) ||
                (malId != null && summary.malId == malId) ||
                (tmdbId != null && summary.tmdbId == tmdbId) ||
                (cleanImdb != null && summary.imdbId?.trim()?.equals(cleanImdb, ignoreCase = true) == true) ||
                (cleanVndb != null && summary.vndbId?.trim()?.equals(cleanVndb, ignoreCase = true) == true) ||
                (steamAppId != null && summary.steamAppId == steamAppId) ||
                (comicVineId != null && summary.comicVineId == comicVineId) ||
                (metronId != null && summary.metronId == metronId) ||
                (cleanOpenLib != null && summary.openLibraryId?.trim()?.equals(cleanOpenLib, ignoreCase = true) == true)
        }
        if (idMatches.isNotEmpty()) {
            val exactTypeIds = if (mediaType != null && mediaType != MediaType.ALL) {
                idMatches.filter { it.mediaType == mediaType }
            } else idMatches
            return pickBestMatch(exactTypeIds.ifEmpty { idMatches })
        }

        // Pass 2: Exact or normalized title / nativeTitle match
        val normTitle = cleanTitle?.let(::normalizeTitleForMatch)?.takeIf { it.isNotBlank() }
        val normNative = cleanNative?.let(::normalizeTitleForMatch)?.takeIf { it.isNotBlank() }
        val titleMatches = compatible.filter { summary ->
            val sumTitle = summary.title.trim()
            val sumNative = summary.nativeTitle?.trim().orEmpty()
            val sumNormTitle = normalizeTitleForMatch(sumTitle)
            val sumNormNative = normalizeTitleForMatch(sumNative)
            (cleanTitle != null && sumTitle.equals(cleanTitle, ignoreCase = true)) ||
                (cleanNative != null && sumNative.isNotBlank() && sumNative.equals(cleanNative, ignoreCase = true)) ||
                (cleanTitle != null && sumNative.isNotBlank() && sumNative.equals(cleanTitle, ignoreCase = true)) ||
                (cleanNative != null && sumTitle.equals(cleanNative, ignoreCase = true)) ||
                (normTitle != null && sumNormTitle.isNotBlank() && sumNormTitle == normTitle) ||
                (normNative != null && sumNormNative.isNotBlank() && sumNormNative == normNative) ||
                (normTitle != null && sumNormNative.isNotBlank() && sumNormNative == normTitle) ||
                (normNative != null && sumNormTitle.isNotBlank() && sumNormTitle == normNative)
        }
        if (titleMatches.isNotEmpty()) {
            val exactTypeTitles = if (mediaType != null && mediaType != MediaType.ALL) {
                titleMatches.filter { it.mediaType == mediaType }
            } else titleMatches
            return pickBestMatch(exactTypeTitles.ifEmpty { titleMatches })
        }

        // Pass 3: Season-base fallback for episodic/visual series (ANIME / SHOW / MOVIE)
        val isSeriesMatchable = mediaType == null ||
            mediaType == MediaType.ALL ||
            mediaType == MediaType.ANIME ||
            mediaType == MediaType.SHOW ||
            mediaType == MediaType.MOVIE
        if (isSeriesMatchable && normTitle != null) {
            val baseQuery = stripSeasonForMatch(normTitle)
            if (baseQuery.length >= 5) {
                val baseMatches = compatible.filter { summary ->
                    summary.mediaType in setOf(MediaType.ANIME, MediaType.SHOW, MediaType.MOVIE) &&
                        stripSeasonForMatch(normalizeTitleForMatch(summary.title)) == baseQuery
                }
                if (baseMatches.isNotEmpty()) {
                    return pickBestMatch(baseMatches)
                }
            }
        }
        return null
    }
}
