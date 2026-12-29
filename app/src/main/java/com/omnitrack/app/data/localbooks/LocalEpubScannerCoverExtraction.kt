package com.omnitrack.app.data.localbooks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.repository.MediaRepository
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull


internal fun LocalEpubScanner.isImageEntryNameImpl(name: String): Boolean {
    val lower = name.lowercase()
    return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
        lower.endsWith(".png") || lower.endsWith(".webp") ||
        lower.endsWith(".gif") || lower.endsWith(".bmp")
}

internal fun LocalEpubScanner.resolveRelativeZipPathImpl(baseDir: String?, rawHref: String): String {
    val clean = Uri.decode(rawHref.substringBefore('#').substringBefore('?')).trim().removePrefix("/")
    val combined = if (!baseDir.isNullOrBlank() && !clean.startsWith("$baseDir/")) "$baseDir/$clean" else clean
    val stack = ArrayDeque<String>()
    for (seg in combined.split('/')) {
        when (seg) {
            "", "." -> continue
            ".." -> if (stack.isNotEmpty()) stack.removeLast()
            else -> stack.addLast(seg)
        }
    }
    return stack.joinToString("/")
}

internal fun LocalEpubScanner.findBestCoverZipEntryImpl(
    zf: ZipFile,
    allEntries: List<java.util.zip.ZipEntry>,
    opfXml: String?,
    opfPath: String?
): java.util.zip.ZipEntry? {
    fun findEntryByPath(target: String): java.util.zip.ZipEntry? {
        zf.getEntry(target)?.takeIf { !it.isDirectory }?.let { return it }
        val fileName = target.substringAfterLast('/')
        return allEntries.firstOrNull { !it.isDirectory && it.name.equals(target, ignoreCase = true) }
            ?: allEntries.firstOrNull {
                !it.isDirectory && (it.name.equals(fileName, ignoreCase = true) ||
                    it.name.endsWith("/$fileName", ignoreCase = true))
            }
    }

    val opfDir = opfPath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() }
    if (!opfXml.isNullOrBlank()) {
        val coverMetaId = Regex("""name\s*=\s*["']cover["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(opfXml)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex("""content\s*=\s*["']([^"']+)["'][^>]*name\s*=\s*["']cover["']""", RegexOption.IGNORE_CASE)
                .find(opfXml)?.groupValues?.getOrNull(1)?.trim()

        val items = Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(opfXml).map { it.value }.toList()
        fun extractHref(tag: String): String? =
            Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.getOrNull(1)
        fun isImageItem(tag: String): Boolean {
            val href = extractHref(tag).orEmpty()
            return tag.contains("image/", ignoreCase = true) || isImageEntryName(href)
        }

        // 1. Direct image item matching properties="cover-image" or meta cover id/href
        val directImageTag = items.firstOrNull { tag ->
            isImageItem(tag) && (
                tag.contains("cover-image", ignoreCase = true) ||
                    (coverMetaId != null && (
                        Regex("""id\s*=\s*["']${Regex.escape(coverMetaId)}["']""", RegexOption.IGNORE_CASE).containsMatchIn(tag) ||
                            extractHref(tag)?.substringAfterLast('/')?.equals(coverMetaId.substringAfterLast('/'), ignoreCase = true) == true
                        ))
                )
        }
        directImageTag?.let(::extractHref)?.let { href ->
            findEntryByPath(resolveRelativeZipPath(opfDir, href))?.takeIf { isImageEntryName(it.name) }?.let { return it }
        }

        // 2. If meta cover pointed directly to a filename in the zip (without matching <item id>)
        if (coverMetaId != null && isImageEntryName(coverMetaId)) {
            findEntryByPath(resolveRelativeZipPath(opfDir, coverMetaId))?.let { return it }
        }

        // 3. If meta cover pointed to an XHTML cover page (e.g. cover.xhtml), extract its first <img> / <image>
        val xhtmlCoverTag = if (coverMetaId != null) {
            items.firstOrNull { tag ->
                !isImageItem(tag) &&
                    Regex("""id\s*=\s*["']${Regex.escape(coverMetaId)}["']""", RegexOption.IGNORE_CASE).containsMatchIn(tag)
            }
        } else null
        val xhtmlHref = xhtmlCoverTag?.let(::extractHref)
            ?: items.firstOrNull { tag ->
                !isImageItem(tag) &&
                    (tag.contains("xhtml", ignoreCase = true) || tag.contains("html", ignoreCase = true)) &&
                    (tag.contains("cover", ignoreCase = true) || tag.contains("titlepage", ignoreCase = true))
            }?.let(::extractHref)
        if (xhtmlHref != null) {
            val xhtmlPath = resolveRelativeZipPath(opfDir, xhtmlHref)
            val xhtmlEntry = findEntryByPath(xhtmlPath)
            if (xhtmlEntry != null) {
                val xhtmlText = runCatching {
                    zf.getInputStream(xhtmlEntry).use { readZipEntryText(it, maxBytes = 64 * 1024) }
                }.getOrNull()
                if (!xhtmlText.isNullOrBlank()) {
                    val imgSrc = Regex("""(?:src|xlink:href|href)\s*=\s*["']([^"']+\.(?:jpe?g|png|webp|gif|bmp))["']""", RegexOption.IGNORE_CASE)
                        .find(xhtmlText)?.groupValues?.getOrNull(1)
                    if (!imgSrc.isNullOrBlank()) {
                        val xhtmlDir = xhtmlEntry.name.substringBeforeLast('/', "").takeIf { it.isNotBlank() }
                        findEntryByPath(resolveRelativeZipPath(xhtmlDir, imgSrc))?.let { return it }
                    }
                }
            }
        }

        // 4. Image item in OPF manifest with cover/jacket/front/title in id or href
        val namedImageTag = items.firstOrNull { tag ->
            isImageItem(tag) && (
                tag.contains("cover", ignoreCase = true) ||
                    tag.contains("jacket", ignoreCase = true) ||
                    tag.contains("front", ignoreCase = true) ||
                    tag.contains("title", ignoreCase = true)
                )
        }
        namedImageTag?.let(::extractHref)?.let { href ->
            findEntryByPath(resolveRelativeZipPath(opfDir, href))?.let { return it }
        }

        // 5. First image declared in the OPF manifest (matches Moon+ Reader Pro fallback)
        val firstManifestImage = items.firstOrNull { tag ->
            isImageItem(tag) && !tag.contains("logo", ignoreCase = true) && !tag.contains("icon", ignoreCase = true)
        }
        firstManifestImage?.let(::extractHref)?.let { href ->
            findEntryByPath(resolveRelativeZipPath(opfDir, href))?.let { return it }
        }
    }

    // 6. Final archive fallback: named cover image, else first non-icon image in the archive
    return allEntries.firstOrNull {
        !it.isDirectory && isImageEntryName(it.name) && it.name.contains("cover", ignoreCase = true)
    } ?: allEntries.firstOrNull {
        !it.isDirectory && isImageEntryName(it.name) &&
            !it.name.contains("favicon", ignoreCase = true) &&
            !it.name.contains("logo", ignoreCase = true) &&
            !it.name.contains("icon", ignoreCase = true)
    }
}

internal fun LocalEpubScanner.extractCoverOnlyFromUriImpl(
    context: Context,
    uri: Uri,
    coverDir: File
): String? = runCatching {
    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
        val fdFile = File("/proc/self/fd/${pfd.fd}")
        if (!fdFile.exists()) return@runCatching null
        ZipFile(fdFile).use { zf ->
            val allEntries = zf.entries().asSequence().toList()
            var opfPath: String? = null
            val containerEntry = zf.getEntry("META-INF/container.xml")
                ?: allEntries.firstOrNull { it.name.equals("META-INF/container.xml", ignoreCase = true) }
            if (containerEntry != null) {
                val containerXml = zf.getInputStream(containerEntry).use { readZipEntryText(it, maxBytes = 64 * 1024) }
                opfPath = Regex("""full-path\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(containerXml)?.groupValues?.getOrNull(1)
            }
            val opfEntry = (opfPath?.let { p -> zf.getEntry(p) ?: allEntries.firstOrNull { it.name.equals(p, ignoreCase = true) } })
                ?: allEntries.firstOrNull { it.name.endsWith(".opf", ignoreCase = true) }
            val opfXml = opfEntry?.let { entry ->
                opfPath = entry.name
                zf.getInputStream(entry).use { readZipEntryText(it, maxBytes = 256 * 1024) }
            }
            val coverEntry = findBestCoverZipEntry(zf, allEntries, opfXml, opfPath) ?: return@use null
            val bytes = zf.getInputStream(coverEntry).use { readZipEntryBytes(it, maxBytes = 10 * 1024 * 1024) }
            if (bytes.isNotEmpty()) saveScaledCover(bytes, uri.toString(), coverDir) else null
        }
    }
}.getOrNull()

/**
 * Quietly upgrades legacy low-res or missed local EPUB covers to full lossless quality
 * in the background without requiring a manual folder rescan.
 */
internal suspend fun LocalEpubScanner.upgradeLegacyEpubCoversIfNeededImpl(
    context: Context,
    repository: MediaRepository
) = withContext(Dispatchers.IO) {
    if (hasRunLegacyCoverUpgrade) return@withContext
    hasRunLegacyCoverUpgrade = true
    val allEpubs = runCatching { repository.getAllLocalEpubsOnce() }.getOrDefault(emptyList())
    val targets = allEpubs.filter { epub ->
        val p = epub.coverPath
        p.isNullOrBlank() || !p.contains("_hq.") || !File(p).exists()
    }
    if (targets.isEmpty()) return@withContext

    val coverDir = File(context.filesDir, "covers/epub").apply { mkdirs() }
    val gate = Semaphore(4)
    val updatedEpubs = mutableListOf<LocalEpubFileEntity>()
    val mediaCoverUpgrades = java.util.concurrent.ConcurrentHashMap<Long, String>()

    coroutineScope {
        targets.map { epub ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val newPath = withTimeoutOrNull(LocalEpubScanner.PER_EPUB_TIMEOUT_MS) {
                        extractCoverOnlyFromUri(context, Uri.parse(epub.uri), coverDir)
                    } ?: return@withPermit
                    val oldPath = epub.coverPath
                    if (!oldPath.isNullOrBlank() && oldPath != newPath) {
                        runCatching { File(oldPath).delete() }
                        com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(oldPath)
                    }
                    synchronized(updatedEpubs) {
                        updatedEpubs.add(epub.copy(coverPath = newPath))
                    }
                    epub.mediaId?.let { mId -> mediaCoverUpgrades.putIfAbsent(mId, newPath) }
                }
            }
        }.awaitAll()
    }

    if (updatedEpubs.isNotEmpty()) {
        repository.upsertLocalEpubs(updatedEpubs)
    }
    for ((mediaId, newPath) in mediaCoverUpgrades) {
        val media = repository.getMediaByIdOnce(mediaId) ?: continue
        val canUpgradeCover = media.coverUrl.isBlank() ||
            (media.coverUrl.contains("/covers/epub/") && media.coverUrl != newPath)
        if (canUpgradeCover) {
            repository.updateMedia(media.copy(coverUrl = newPath))
        }
    }
}

internal fun LocalEpubScanner.saveScaledCoverImpl(bytes: ByteArray, key: String, coverDir: File): String? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        val ext = when (bounds.outMimeType?.lowercase()) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }

        // Lossless zero-decode fast path: preserve exact original EPUB cover quality (identical to Moon+ Reader Pro)
        if (bounds.outWidth <= 1800 && bounds.outHeight <= 2600 && bytes.size <= 3_500_000) {
            val outFile = File(coverDir, "${digest}_hq.$ext")
            FileOutputStream(outFile).use { fos -> fos.write(bytes) }
            com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(outFile.absolutePath)
            return outFile.absolutePath
        }

        // Oversized image path: conservative downsample keeping high sharpness
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1200 && bounds.outHeight / (sample * 2) >= 1800) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val finalBmp = if (decoded.width > 1800) {
            val targetH = ((decoded.height.toLong() * 1800L) / decoded.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, 1800, targetH, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
        val outFile = File(coverDir, "${digest}_hq.jpg")
        FileOutputStream(outFile).use { fos ->
            finalBmp.compress(Bitmap.CompressFormat.JPEG, 94, fos)
        }
        finalBmp.recycle()
        com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(outFile.absolutePath)
        outFile.absolutePath
    }.getOrNull()
}
