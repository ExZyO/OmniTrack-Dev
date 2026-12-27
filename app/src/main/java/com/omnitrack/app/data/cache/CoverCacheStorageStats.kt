package com.omnitrack.app.data.cache

import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class ArtworkStorageBreakdown(
    val coversBytes: Long = 0L,
    val bannersBytes: Long = 0L,
    val titleArtBytes: Long = 0L,
    val otherCacheBytes: Long = 0L
) {
    val totalBytes: Long get() = coversBytes + bannersBytes + titleArtBytes + otherCacheBytes
}

/**
 * Computes exact on-disk artwork storage breakdown (Covers, Banners, Title Art, and Other/Image Cache)
 * strictly off the main thread so users can see exactly what uses storage.
 */
object CoverCacheStorageStats {

    suspend fun compute(app: OmniTrackApplication): ArtworkStorageBreakdown = withContext(Dispatchers.IO) {
        val coverCache = app.coverCache
        val items = runCatching { app.repository.getAllMediaOnce() }.getOrDefault(emptyList())
        val heroLogos = runCatching { app.preferenceManager.heroClearLogoCache.first() }.getOrDefault(emptyMap())

        val coverHashes = HashSet<String>(items.size * 2)
        val bannerHashes = HashSet<String>(items.size)
        val logoHashes = HashSet<String>(items.size)

        fun addHash(target: MutableSet<String>, url: String?) {
            val trimmed = url?.trim().orEmpty()
            if (!trimmed.startsWith("http", ignoreCase = true)) return
            coverCache.getCoverFile(trimmed)?.name?.let { target.add(it) }
            val grid = LosslessCoverMapper.toGridThumbnailUrl(trimmed)
            if (grid != trimmed) coverCache.getCoverFile(grid)?.name?.let { target.add(it) }
            val lossless = LosslessCoverMapper.toLosslessUrl(trimmed)
            if (!lossless.isNullOrBlank() && lossless != trimmed) {
                coverCache.getCoverFile(lossless)?.name?.let { target.add(it) }
            }
        }

        for (item in items) {
            addHash(coverHashes, item.coverUrl)
            addHash(coverHashes, item.customCoverPath)
            addHash(bannerHashes, item.bannerUrl)
            addHash(bannerHashes, item.customBannerPath)
            addHash(logoHashes, item.clearartUrl)
        }
        heroLogos.values.forEach { addHash(logoHashes, it) }

        var coversBytes = 0L
        var bannersBytes = 0L
        var titleArtBytes = 0L
        var otherBytes = 0L

        // 1. Permanent CoverCache files (attributed by URL hash into Covers / Banners / Title Art / Other)
        coverCache.cacheDir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val len = f.length().coerceAtLeast(0L)
            when (f.name) {
                in logoHashes -> titleArtBytes += len
                in bannerHashes -> bannersBytes += len
                in coverHashes -> coversBytes += len
                else -> otherBytes += len
            }
        }

        // 2. Custom local gallery covers & banners
        coverCache.customCoverDir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val len = f.length().coerceAtLeast(0L)
            if ("_banner_" in f.name) bannersBytes += len else coversBytes += len
        }

        // 3. Coil disk image_cache (ephemeral banners, logos, discover artwork, etc.)
        val coilCacheDir = File(app.cacheDir, "image_cache")
        if (coilCacheDir.isDirectory) {
            otherBytes += dirSizeBytes(coilCacheDir)
        }

        // 4. Local EPUB extracted covers
        val epubCoversDir = File(app.filesDir, "epub_covers")
        if (epubCoversDir.isDirectory) {
            coversBytes += dirSizeBytes(epubCoversDir)
        }

        ArtworkStorageBreakdown(
            coversBytes = coversBytes,
            bannersBytes = bannersBytes,
            titleArtBytes = titleArtBytes,
            otherCacheBytes = otherBytes
        )
    }

    private fun dirSizeBytes(dir: File): Long {
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length().coerceAtLeast(0L)
        }
        return total
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L ->
                String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L ->
                String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L ->
                String.format(Locale.US, "%.0f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }
}
