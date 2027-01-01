package com.omnitrack.app.data.backup

import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.DataFormatException
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

internal enum class BackupEntryClass {
    CRITICAL,
    CUSTOM_ARTWORK,
    CACHED_ARTWORK,
    OTHER
}

data class BackupArchiveIntegrityResult(
    val valid: Boolean,
    val errorMessage: String? = null,
    val manifest: OmniBackupManifest? = null,
    val hasDatabase: Boolean = false,
    val hasSettings: Boolean = false,
    val hasCredentials: Boolean = false,
    val entryCount: Int = 0,
    val totalUncompressedBytes: Long = 0L,
    val failingEntryName: String? = null
)

internal class BackupArchiveCorruptException(
    val userMessage: String,
    val failingEntryName: String? = null,
    cause: Throwable? = null
) : Exception(userMessage, cause)

internal object OmniBackupArchiveVerifier {

    fun classifyEntry(normalizedName: String): BackupEntryClass = when {
        normalizedName == "manifest.json" || normalizedName.endsWith("/manifest.json") ||
            normalizedName == "database_dump.json" || normalizedName.endsWith("/database_dump.json") ||
            normalizedName == "preferences.json" || normalizedName.endsWith("/preferences.json") ||
            normalizedName == "tracker_tokens.json" || normalizedName.endsWith("/tracker_tokens.json") ->
            BackupEntryClass.CRITICAL

        normalizedName.contains("artwork/custom/") ||
            normalizedName.contains("artwork/epub/") ||
            normalizedName.contains("artwork/audiobooks/") ||
            normalizedName.contains("reader_note_images/") ->
            BackupEntryClass.CUSTOM_ARTWORK

        normalizedName.contains("artwork/cache/") ->
            BackupEntryClass.CACHED_ARTWORK

        else -> BackupEntryClass.OTHER
    }

    fun estimateTotalEntries(manifest: OmniBackupManifest?): Int {
        if (manifest == null) return 0
        var count = 1 // manifest.json
        val inc = manifest.includedModules
        if (inc == null || inc.includeLibrary || inc.includeSubEntries || manifest.mediaCount > 0) count++
        if (inc == null || inc.includeSettings || manifest.settingsCount > 0) count++
        if (inc?.includeCredentials == true || manifest.credentialsCount > 0) count++
        count += manifest.customArtworkCount.coerceAtLeast(0)
        count += manifest.cachedArtworkCount.coerceAtLeast(0)
        return count
    }

    fun formatFriendlyArchiveError(
        throwable: Throwable?,
        entryName: String?,
        entryIndex: Int,
        estimatedTotalEntries: Int,
        sourceName: String? = null
    ): String {
        val rawMsg = throwable?.message.orEmpty().lowercase(Locale.US)
        val location = buildEntryLocation(entryName, entryIndex, estimatedTotalEntries)
        val fileLabel = sourceName?.takeIf { it.isNotBlank() }?.let { " '$it'" }.orEmpty()

        return when {
            isEncryptedEntryError(rawMsg) ->
                "Backup file$fileLabel contains an unsupported encrypted ZIP entry$location. Re-export the backup from OmniTrack and try again."
            isCrcMismatchError(rawMsg) ->
                "Backup file$fileLabel failed checksum verification$location. Re-export the backup and try again."
            throwable is EOFException || isTruncationError(rawMsg) ->
                "Backup file$fileLabel is truncated or corrupt$location. Re-export the backup and try again."
            throwable is ZipException || throwable is DataFormatException ->
                "Backup file$fileLabel is corrupt or not a valid .omnibk archive$location. Re-export the backup and try again."
            else ->
                "Backup file$fileLabel could not be read$location. Re-export the backup and try again."
        }
    }

    private fun buildEntryLocation(entryName: String?, entryIndex: Int, estimatedTotal: Int): String {
        if (entryName.isNullOrBlank()) return ""
        val countPart = when {
            entryIndex > 0 && estimatedTotal > 0 -> " (entry $entryIndex of ~$estimatedTotal)"
            entryIndex > 0 -> " (entry $entryIndex)"
            else -> ""
        }
        return " at $entryName$countPart"
    }

    private fun isEncryptedEntryError(lowerMsg: String): Boolean =
        "encrypted" in lowerMsg || "only deflat" in lowerMsg

    private fun isCrcMismatchError(lowerMsg: String): Boolean =
        "crc" in lowerMsg || "checksum" in lowerMsg

    private fun isTruncationError(lowerMsg: String): Boolean =
        "unexpected end" in lowerMsg || "eof" in lowerMsg || "truncat" in lowerMsg || "premature" in lowerMsg

    suspend fun verifyFileFull(
        file: File,
        sourceName: String? = file.name,
        onProgress: ((label: String, progress: Float?) -> Unit)? = null
    ): BackupArchiveIntegrityResult {
        if (!file.exists() || file.length() == 0L) {
            return BackupArchiveIntegrityResult(
                valid = false,
                errorMessage = "Backup file '${sourceName ?: file.name}' is empty or missing."
            )
        }
        val streamRes = FileInputStream(file).use { fis ->
            verifyStreamFull(
                inputStream = fis,
                sourceName = sourceName,
                fileSizeBytes = file.length(),
                onProgress = onProgress
            )
        }
        if (!streamRes.valid) return streamRes
        val cdValid = runCatching {
            ZipFile(file).use { zf -> zf.size() == streamRes.entryCount }
        }.getOrDefault(false)
        if (!cdValid) {
            return streamRes.copy(
                valid = false,
                errorMessage = "Backup file '${sourceName ?: file.name}' has a missing or corrupt ZIP directory. Re-export the backup and try again."
            )
        }
        return streamRes
    }

    /**
     * Streams EVERY entry in the `.omnibk` ZIP to EOF (forcing ZLIB decompression and CRC-32
     * verification on every byte). Never buffers large entries in RAM and never logs contents.
     */
    suspend fun verifyStreamFull(
        inputStream: InputStream,
        sourceName: String? = null,
        fileSizeBytes: Long? = null,
        onProgress: ((label: String, progress: Float?) -> Unit)? = null
    ): BackupArchiveIntegrityResult = withContext(Dispatchers.IO) {
        var manifestBytes: ByteArray? = null
        var parsedManifest: OmniBackupManifest? = null
        var hasDatabase = false
        var hasSettings = false
        var hasCredentials = false
        var entryCount = 0
        var totalUncompressedBytes = 0L
        var isApk = false
        var currentEntryName: String? = null
        val discardBuf = ByteArray(64 * 1024)
        val tracker = TailTrackingInputStream(inputStream)

        try {
            val buffered = BufferedInputStream(tracker, 64 * 1024)
            buffered.mark(4)
            val sig = ByteArray(4)
            var sigRead = 0
            while (sigRead < sig.size) {
                val r = buffered.read(sig, sigRead, sig.size - sigRead)
                if (r <= 0) break
                sigRead += r
            }
            if (sigRead <= 0) {
                return@withContext BackupArchiveIntegrityResult(
                    valid = false,
                    errorMessage = "Backup file '${sourceName ?: "archive"}' is empty."
                )
            }
            val isZipMagic = sigRead >= 2 && sig[0] == 0x50.toByte() && sig[1] == 0x4B.toByte()
            buffered.reset()
            if (!isZipMagic) {
                return@withContext BackupArchiveIntegrityResult(
                    valid = false,
                    errorMessage = "Backup file '${sourceName ?: "archive"}' is not a valid .omnibk ZIP archive."
                )
            }

            buffered.use {
                val zipIn = ZipInputStream(buffered)
                try {
                var entry: ZipEntry? = zipIn.nextEntry
                while (entry != null) {
                    currentCoroutineContext().ensureActive()
                    entryCount++
                    val name = OmniBackupManager.normalizeZipEntryName(entry.name)
                    currentEntryName = name
                    if (name == "AndroidManifest.xml" || name == "classes.dex") {
                        isApk = true
                    }
                    when {
                        name == "manifest.json" || (manifestBytes == null && name.endsWith("/manifest.json")) -> {
                            val bytes = zipIn.readBytes()
                            totalUncompressedBytes += bytes.size.toLong()
                            manifestBytes = bytes
                            parsedManifest = runCatching {
                                OmniBackupManager.json.decodeFromString<OmniBackupManifest>(
                                    String(bytes, StandardCharsets.UTF_8)
                                )
                            }.getOrNull()
                        }
                        else -> {
                            if (name == "database_dump.json" || name.endsWith("/database_dump.json")) hasDatabase = true
                            if (name == "preferences.json" || name.endsWith("/preferences.json")) hasSettings = true
                            if (name == "tracker_tokens.json" || name.endsWith("/tracker_tokens.json")) hasCredentials = true
                            while (true) {
                                val r = zipIn.read(discardBuf)
                                if (r <= 0) break
                                totalUncompressedBytes += r.toLong()
                            }
                        }
                    }
                    zipIn.closeEntry()
                    currentEntryName = null
                    if (onProgress != null && (entryCount == 1 || entryCount % 64 == 0)) {
                        val est = estimateTotalEntries(parsedManifest)
                        val frac = if (est > 0) (entryCount.toFloat() / est.toFloat()).coerceIn(0.05f, 0.99f) else null
                        onProgress("Verifying backup ($entryCount entries)…", frac)
                    }
                    entry = zipIn.nextEntry
                }
                    while (buffered.read(discardBuf) > 0) {
                        currentCoroutineContext().ensureActive()
                    }
                } finally {
                    runCatching { zipIn.close() }
                }
            }

            if (manifestBytes == null || parsedManifest == null) {
                val errorMsg = when {
                    isApk -> "Selected file '${sourceName ?: "archive"}' is an Android APK, not an .omnibk backup."
                    entryCount == 0 -> "Backup file '${sourceName ?: "archive"}'${fileSizeBytes?.let { " ($it bytes)" }.orEmpty()} is empty or not a valid .omnibk ZIP archive."
                    manifestBytes == null -> "Invalid .omnibk archive ('${sourceName ?: "archive"}'): missing manifest.json ($entryCount entries found)."
                    else -> "Invalid .omnibk archive ('${sourceName ?: "archive"}'): manifest.json is malformed."
                }
                return@withContext BackupArchiveIntegrityResult(
                    valid = false,
                    errorMessage = errorMsg,
                    entryCount = entryCount,
                    totalUncompressedBytes = totalUncompressedBytes
                )
            }

            if (!hasValidEocd(tracker.tailBytes(), entryCount)) {
                return@withContext BackupArchiveIntegrityResult(
                    valid = false,
                    errorMessage = "Backup file '${sourceName ?: "archive"}' is truncated or missing its ZIP directory. Re-export the backup and try again.",
                    entryCount = entryCount,
                    totalUncompressedBytes = totalUncompressedBytes
                )
            }
            if (fileSizeBytes != null && fileSizeBytes > 0L && tracker.totalBytesRead != fileSizeBytes) {
                return@withContext BackupArchiveIntegrityResult(
                    valid = false,
                    errorMessage = "Backup file '${sourceName ?: "archive"}' is truncated (${tracker.totalBytesRead} of $fileSizeBytes bytes read). Re-export the backup and try again.",
                    entryCount = entryCount,
                    totalUncompressedBytes = totalUncompressedBytes
                )
            }
            AppLogger.i(
                "BackupManager",
                "verifyStreamFull OK entries=$entryCount uncompressedBytes=$totalUncompressedBytes"
            )
            BackupArchiveIntegrityResult(
                valid = true,
                manifest = parsedManifest,
                hasDatabase = hasDatabase,
                hasSettings = hasSettings,
                hasCredentials = hasCredentials,
                entryCount = entryCount,
                totalUncompressedBytes = totalUncompressedBytes
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val friendly = formatFriendlyArchiveError(
                throwable = e,
                entryName = currentEntryName,
                entryIndex = entryCount,
                estimatedTotalEntries = estimateTotalEntries(parsedManifest),
                sourceName = sourceName
            )
            AppLogger.w(
                "BackupManager",
                "verifyStreamFull failed entry=${currentEntryName ?: "unknown"} index=$entryCount err=${e.javaClass.simpleName}"
            )
            BackupArchiveIntegrityResult(
                valid = false,
                errorMessage = friendly,
                manifest = parsedManifest,
                hasDatabase = hasDatabase,
                hasSettings = hasSettings,
                hasCredentials = hasCredentials,
                entryCount = entryCount,
                totalUncompressedBytes = totalUncompressedBytes,
                failingEntryName = currentEntryName
            )
        }
    }
    private fun hasValidEocd(tail: ByteArray, streamedEntries: Int): Boolean {
        if (tail.size < 22) return false
        for (i in (tail.size - 22) downTo 0) {
            if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4B.toByte() &&
                tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
            ) {
                val commentLen = (tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8)
                if (i + 22 + commentLen == tail.size) {
                    val cdEntries = (tail[i + 10].toInt() and 0xFF) or ((tail[i + 11].toInt() and 0xFF) shl 8)
                    return cdEntries == 0xFFFF || cdEntries == streamedEntries
                }
            }
        }
        return false
    }

    private class TailTrackingInputStream(private val delegate: InputStream) : InputStream() {
        var totalBytesRead: Long = 0L
            private set
        private val ring = ByteArray(TAIL_CAPACITY)
        private var ringPos = 0
        private var filled = false
        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) {
                totalBytesRead++
                ring[ringPos] = b.toByte()
                ringPos = (ringPos + 1) % TAIL_CAPACITY
                if (ringPos == 0) filled = true
            }
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) {
                totalBytesRead += n.toLong()
                if (n >= TAIL_CAPACITY) {
                    System.arraycopy(b, off + n - TAIL_CAPACITY, ring, 0, TAIL_CAPACITY)
                    ringPos = 0; filled = true
                } else {
                    val firstPart = minOf(n, TAIL_CAPACITY - ringPos)
                    System.arraycopy(b, off, ring, ringPos, firstPart)
                    val secondPart = n - firstPart
                    if (secondPart > 0) System.arraycopy(b, off + firstPart, ring, 0, secondPart)
                    val prevPos = ringPos
                    ringPos = (ringPos + n) % TAIL_CAPACITY
                    if (prevPos + n >= TAIL_CAPACITY) filled = true
                }
            }
            return n
        }
        override fun close() = delegate.close()
        fun tailBytes(): ByteArray {
            if (!filled) return ring.copyOf(ringPos)
            val out = ByteArray(TAIL_CAPACITY)
            val firstPart = TAIL_CAPACITY - ringPos
            System.arraycopy(ring, ringPos, out, 0, firstPart)
            System.arraycopy(ring, 0, out, firstPart, ringPos)
            return out
        }
        companion object { private const val TAIL_CAPACITY = 66 * 1024 }
    }

}
