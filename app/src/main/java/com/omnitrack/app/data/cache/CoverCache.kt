package com.omnitrack.app.data.cache

import android.content.Context
import android.util.LruCache
import coil3.disk.DiskCache
import com.omnitrack.app.data.artwork.ArtworkCacheInvalidator
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Dedicated two-tiered cover cache engine inspired by reference manga/media trackers.
 * Stores library covers permanently in the application's files directory,
 * isolated from ephemeral HTTP / LRU cache eviction so that library artwork is 100% offline-first.
 */
class CoverCache(private val context: Context) {

    companion object {
        private const val COVERS_DIR = "covers"
        private const val CUSTOM_COVERS_DIR = "covers/custom"
    }

    val cacheDir: File = getStorageDir(COVERS_DIR)
    val customCoverDir: File = getStorageDir(CUSTOM_COVERS_DIR)

    private val hashCache = LruCache<String, String>(2048)
    private val knownCoverHashes = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var indexInitialized: Boolean = false

    init {
        kotlin.concurrent.thread(name = "CoverCacheIndexInit", isDaemon = true) {
            try {
                cacheDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.length() > 0L) {
                        knownCoverHashes.add(file.name)
                    } else if (file.isFile && file.length() == 0L) {
                        runCatching { file.delete() }
                    }
                }
            } catch (_: Exception) {
            } finally {
                indexInitialized = true
            }
        }
    }

    /**
     * Refreshes the in-memory index of permanently cached cover files after a backup restore
     * writes new files directly into [cacheDir].
     */
    fun refreshIndex() {
        val fresh = HashSet<String>()
        try {
            cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.length() > 0L) {
                    fresh.add(file.name)
                } else if (file.isFile && file.length() == 0L) {
                    runCatching { file.delete() }
                }
            }
        } catch (_: Exception) {
        }
        knownCoverHashes.clear()
        knownCoverHashes.addAll(fresh)
        indexInitialized = true
    }

    /**
     * Returns the permanent cover cache file for a given thumbnail URL.
     */
    fun getCoverFile(thumbnailUrl: String?): File? {
        if (thumbnailUrl.isNullOrBlank()) return null
        return File(cacheDir, hashKey(thumbnailUrl))
    }

    /**
     * O(1) RAM check without disk stat() syscalls once background index initialization completes.
     */
    fun hasCachedCoverFast(thumbnailUrl: String?): Boolean {
        if (thumbnailUrl.isNullOrBlank()) return false
        val key = hashKey(thumbnailUrl)
        if (indexInitialized) return key in knownCoverHashes
        if (android.os.Looper.getMainLooper().thread === Thread.currentThread()) return false
        val file = File(cacheDir, key)
        val exists = file.exists() && file.length() > 0
        if (exists) knownCoverHashes.add(key)
        return exists
    }

    fun getCachedCoverFileFast(thumbnailUrl: String?): File? {
        if (thumbnailUrl.isNullOrBlank()) return null
        val key = hashKey(thumbnailUrl)
        if (indexInitialized) {
            if (key !in knownCoverHashes) return null
            val file = File(cacheDir, key)
            if (android.os.Looper.getMainLooper().thread !== Thread.currentThread()) {
                if (!file.isFile || file.length() <= 0L) {
                    knownCoverHashes.remove(key)
                    runCatching { if (file.exists()) file.delete() }
                    return null
                }
            }
            return file
        }
        if (android.os.Looper.getMainLooper().thread === Thread.currentThread()) return null
        val file = File(cacheDir, key)
        return if (file.exists() && file.length() > 0) {
            knownCoverHashes.add(key)
            file
        } else {
            knownCoverHashes.remove(key)
            null
        }
    }

    /**
     * Returns the custom cover file for a specific media item.
     * Looks for timestamped files first (${mediaId}_*.jpg).
     */
    fun getCustomCoverFile(mediaId: Long): File {
        val matching = customCoverDir.listFiles()?.filter {
            it.isFile && (it.name.startsWith("${mediaId}_") || it.name == "$mediaId.jpg")
        }?.maxByOrNull { it.lastModified() }

        return matching ?: File(customCoverDir, "${mediaId}_${System.currentTimeMillis()}.jpg")
    }

    /**
     * Checks if a custom cover override exists for this media item.
     */
    fun hasCustomCover(mediaId: Long): Boolean {
        return customCoverDir.listFiles()?.any {
            it.isFile && (it.name.startsWith("${mediaId}_") || it.name == "$mediaId.jpg")
        } == true
    }

    /**
     * Imports a user-selected local image Uri via ActivityResultContracts into covers/custom/.
     * Decodes with allowHardware=false (ARGB_8888 software bitmap) to prevent compression crashes.
     * Cleans up previous versions and saves with a fresh timestamp for zero-syscall cache busting.
     */
    private fun decodeBoundedSoftwareBitmap(
        uri: android.net.Uri,
        maxDimensionPx: Int = 2560
    ): android.graphics.Bitmap? {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
                android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val maxSide = maxOf(w, h)
                    if (maxSide > maxDimensionPx && w > 0 && h > 0) {
                        val scale = maxDimensionPx.toFloat() / maxSide.toFloat()
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            }.getOrNull()
            if (decoded != null) return decoded
        }
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream, null, bounds)
        }
        var sampleSize = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide > 0 && maxSide / sampleSize > maxDimensionPx) {
            sampleSize *= 2
        }
        val options = android.graphics.BitmapFactory.Options().apply {
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            inSampleSize = sampleSize
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            android.graphics.BitmapFactory.decodeStream(stream, null, options)
        }
    }

    suspend fun saveCustomCoverUri(mediaId: Long, uri: android.net.Uri): String? = withContext(Dispatchers.IO) {
        try {
            val bitmap = decodeBoundedSoftwareBitmap(uri) ?: return@withContext null
            val nonce = UUID.randomUUID().toString().take(8)
            val timestampedFile = File(customCoverDir, "${mediaId}_cover_${System.currentTimeMillis()}_$nonce.webp")
            timestampedFile.parentFile?.mkdirs()
            try {
                java.io.FileOutputStream(timestampedFile).use { out ->
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.WEBP_LOSSY, 95, out)
                    } else {
                        @Suppress("DEPRECATION")
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.WEBP, 95, out)
                    }
                }
            } finally {
                bitmap.recycle()
            }
            if (!timestampedFile.isFile || timestampedFile.length() <= 0L) {
                timestampedFile.delete()
                return@withContext null
            }

            // Clean up previous custom cover versions after new write succeeds (strictly preserve banners)
            val deletedPaths = mutableListOf<String>()
            customCoverDir.listFiles()?.forEach { file ->
                if (file.isFile &&
                    file.absolutePath != timestampedFile.absolutePath &&
                    (file.name.startsWith("${mediaId}_") || file.name == "$mediaId.jpg") &&
                    !file.name.startsWith("${mediaId}_banner_")
                ) {
                    file.delete()
                    deletedPaths.add(file.absolutePath)
                }
            }
            ArtworkCacheInvalidator.invalidate(context, timestampedFile.absolutePath, *deletedPaths.toTypedArray())
            com.omnitrack.app.util.AppLogger.i("CoverCache", "Saved custom cover for media $mediaId -> ${timestampedFile.absolutePath}")
            timestampedFile.absolutePath
        } catch (e: Exception) {
            com.omnitrack.app.util.AppLogger.e("CoverCache", "Failed to save custom cover for $mediaId", e)
            null
        }
    }

    /**
     * Imports a user-selected local banner Uri into covers/custom/ as a widescreen WebP
     * (falling back to a direct timestamped byte copy if bitmap decoding rejects an exotic format).
     */
    suspend fun saveCustomBannerUri(mediaId: Long, uri: android.net.Uri): String? = withContext(Dispatchers.IO) {
        try {
            val nonce = UUID.randomUUID().toString().take(8)
            val bitmap = runCatching { decodeBoundedSoftwareBitmap(uri) }.getOrNull()
            val timestampedFile = if (bitmap != null) {
                File(customCoverDir, "${mediaId}_banner_${System.currentTimeMillis()}_$nonce.webp").also { dest ->
                    dest.parentFile?.mkdirs()
                    try {
                        java.io.FileOutputStream(dest).use { out ->
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                                bitmap.compress(android.graphics.Bitmap.CompressFormat.WEBP_LOSSY, 95, out)
                            } else {
                                @Suppress("DEPRECATION")
                                bitmap.compress(android.graphics.Bitmap.CompressFormat.WEBP, 95, out)
                            }
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            } else {
                val rawDest = File(customCoverDir, "${mediaId}_banner_${System.currentTimeMillis()}_$nonce.img")
                rawDest.parentFile?.mkdirs()
                val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                    java.io.FileOutputStream(rawDest).use { out -> input.copyTo(out) }
                } ?: 0L
                if (copied <= 0L) {
                    rawDest.delete()
                    return@withContext null
                }
                rawDest
            }
            if (!timestampedFile.isFile || timestampedFile.length() <= 0L) {
                timestampedFile.delete()
                return@withContext null
            }

            // Clean up previous custom banner versions after new write succeeds
            val deletedPaths = mutableListOf<String>()
            customCoverDir.listFiles()?.forEach { file ->
                if (file.isFile &&
                    file.absolutePath != timestampedFile.absolutePath &&
                    file.name.startsWith("${mediaId}_banner_")
                ) {
                    file.delete()
                    deletedPaths.add(file.absolutePath)
                }
            }
            ArtworkCacheInvalidator.invalidate(context, timestampedFile.absolutePath, *deletedPaths.toTypedArray())
            com.omnitrack.app.util.AppLogger.i("CoverCache", "Saved custom banner for media $mediaId -> ${timestampedFile.absolutePath}")
            timestampedFile.absolutePath
        } catch (e: Exception) {
            com.omnitrack.app.util.AppLogger.e("CoverCache", "Failed to save custom banner for $mediaId", e)
            null
        }
    }

    /**
     * Copies an input stream to a new timestamped custom cover file (${mediaId}_${timestamp}.jpg).
     * Deletes previous custom cover files for this media item so old files don't accumulate.
     */
    fun setCustomCover(mediaId: Long, inputStream: InputStream): File {
        // Clean up previous custom cover versions for this item (strictly preserve any custom banner)
        val deletedPaths = mutableListOf<String>()
        customCoverDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.startsWith("${mediaId}_") || file.name == "$mediaId.jpg") && !file.name.startsWith("${mediaId}_banner_")) {
                file.delete()
                deletedPaths.add(file.absolutePath)
            }
        }

        // Save with fresh timestamp in filename for zero-cost cache busting
        val timestampedFile = File(customCoverDir, "${mediaId}_${System.currentTimeMillis()}.jpg")
        timestampedFile.parentFile?.mkdirs()
        timestampedFile.outputStream().use { out ->
            inputStream.copyTo(out)
        }
        ArtworkCacheInvalidator.invalidate(context, timestampedFile.absolutePath, *deletedPaths.toTypedArray())
        return timestampedFile
    }

    /**
     * Promotes an image from Coil's DiskCache snapshot into permanent CoverCache.
     */
    fun promoteFromDiskCache(thumbnailUrl: String, diskCache: DiskCache?): File? {
        if (diskCache == null || thumbnailUrl.isBlank()) return null
        val targetFile = getCoverFile(thumbnailUrl) ?: return null
        if (indexInitialized && targetFile.name in knownCoverHashes) return targetFile
        if (targetFile.exists() && targetFile.length() > 0) {
            knownCoverHashes.add(targetFile.name)
            return targetFile
        }
        val snapshot = diskCache.openSnapshot(thumbnailUrl) ?: return null
        return try {
            snapshot.use { snap ->
                val sourceFile = snap.data.toFile()
                if (sourceFile.exists() && sourceFile.length() > 0) {
                    targetFile.parentFile?.mkdirs()
                    sourceFile.inputStream().use { input ->
                        targetFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    knownCoverHashes.add(targetFile.name)
                    targetFile
                } else null
            }
        } catch (_: Exception) {
            targetFile.delete()
            knownCoverHashes.remove(targetFile.name)
            null
        }
    }

    /**
     * Promotes an image from Coil's DiskCache snapshot into permanent CoverCache.
     */
    fun promoteFromDiskCache(thumbnailUrl: String, snapshotFile: File): File? {
        val targetFile = getCoverFile(thumbnailUrl) ?: return null
        if (indexInitialized && targetFile.name in knownCoverHashes) return targetFile
        if (targetFile.exists() && targetFile.length() > 0) {
            knownCoverHashes.add(targetFile.name)
            return targetFile
        }
        return try {
            targetFile.parentFile?.mkdirs()
            snapshotFile.inputStream().use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (!targetFile.isFile || targetFile.length() <= 0L) {
                targetFile.delete()
                knownCoverHashes.remove(targetFile.name)
                return null
            }
            knownCoverHashes.add(targetFile.name)
            targetFile
        } catch (_: Exception) {
            targetFile.delete()
            knownCoverHashes.remove(targetFile.name)
            null
        }
    }

    /**
     * Saves raw image bytes for a thumbnail URL into the permanent cache directory.
     */
    fun saveCover(thumbnailUrl: String, inputStream: InputStream): File? {
        val file = getCoverFile(thumbnailUrl) ?: return null
        return try {
            file.parentFile?.mkdirs()
            file.outputStream().use { out ->
                inputStream.copyTo(out)
            }
            if (!file.isFile || file.length() <= 0L) {
                file.delete()
                knownCoverHashes.remove(file.name)
                return null
            }
            knownCoverHashes.add(file.name)
            file
        } catch (_: Exception) {
            file.delete()
            knownCoverHashes.remove(file.name)
            null
        }
    }

    /**
     * Deletes a cached cover from disk.
     */
    fun deleteCover(thumbnailUrl: String?): Boolean {
        val file = getCoverFile(thumbnailUrl) ?: return false
        knownCoverHashes.remove(file.name)
        return if (file.exists()) file.delete() else false
    }

    /**
     * Deletes a custom cover from disk.
     */
    fun deleteCustomCover(mediaId: Long): Boolean {
        var deleted = false
        customCoverDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.startsWith("${mediaId}_cover_") || file.name.startsWith("${mediaId}_") || file.name == "$mediaId.jpg") && !file.name.startsWith("${mediaId}_banner_")) {
                if (file.delete()) {
                    ArtworkModelResolver.invalidateLocalPathCache(file.absolutePath)
                    deleted = true
                }
            }
        }
        return deleted
    }

    /**
     * Deletes a custom banner from disk.
     */
    fun deleteCustomBanner(mediaId: Long): Boolean {
        var deleted = false
        customCoverDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("${mediaId}_banner_")) {
                if (file.delete()) {
                    ArtworkModelResolver.invalidateLocalPathCache(file.absolutePath)
                    deleted = true
                }
            }
        }
        return deleted
    }

    /**
     * Prunes orphaned cover files that are no longer referenced by any item in the library.
     * Prevents unbounded storage growth over time. Runs strictly on Dispatchers.IO.
     */
    suspend fun pruneOrphans(activeCoverUrls: Set<String>, activeMediaIds: Set<Long>) = withContext(Dispatchers.IO) {
        val activeHashes = activeCoverUrls.map { hashKey(it) }.toSet()
        // Clean covers/
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in activeHashes) {
                if (file.delete()) knownCoverHashes.remove(file.name)
            }
        }
        // Clean covers/custom/
        customCoverDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                val idStr = file.name.substringBefore("_").substringBefore(".jpg")
                val id = idStr.toLongOrNull()
                if (id == null || id !in activeMediaIds) {
                    file.delete()
                }
            }
        }
    }

    /**
     * Clears non-custom cached covers from covers/ while strictly preserving covers/custom/.
     */
    suspend fun clearNonCustomCache(): Long = withContext(Dispatchers.IO) {
        var reclaimedBytes = 0L
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file != customCoverDir) {
                val len = file.length()
                if (file.delete()) {
                    reclaimedBytes += len
                    knownCoverHashes.remove(file.name)
                }
            }
        }
        reclaimedBytes
    }

    /**
     * Calculates total disk space occupied by permanent covers.
     */
    fun getTotalCacheSizeBytes(): Long {
        return getDirectorySize(cacheDir)
    }

    private fun getStorageDir(dir: String): File {
        return context.getExternalFilesDir(dir)
            ?: File(context.filesDir, dir).also { it.mkdirs() }
    }

    private fun getDirectorySize(dir: File): Long {
        var size: Long = 0
        dir.listFiles()?.forEach { file ->
            size += if (file.isDirectory) getDirectorySize(file) else file.length()
        }
        return size
    }

    private fun hashKey(key: String): String {
        hashCache.get(key)?.let { return it }
        val md = MessageDigest.getInstance("MD5")
        val bytes = md.digest(key.toByteArray(Charsets.UTF_8))
        val hex = bytes.joinToString("") { "%02x".format(it) }
        hashCache.put(key, hex)
        return hex
    }
}
