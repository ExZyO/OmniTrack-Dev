package com.omnitrack.app.data.backup
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.preferences.dataStore
import com.omnitrack.app.data.sync.TrackerTokenManager
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.flow.first
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
private class Crc32ValidatingInputStream(private val delegate: InputStream, private val expectedCrc: Long, private val entryName: String) : InputStream() {
    private val crc = CRC32(); private var verified = false
    private fun verifyAtEof() { if (verified) return; verified = true; if (expectedCrc >= 0L && crc.value != expectedCrc) throw ZipException("CRC mismatch for $entryName") }
    override fun read(): Int { val b = delegate.read(); if (b >= 0) crc.update(b) else verifyAtEof(); return b }
    override fun read(b: ByteArray, off: Int, len: Int): Int { val n = delegate.read(b, off, len); if (n > 0) crc.update(b, off, n) else if (n < 0) verifyAtEof(); return n }
    override fun close() = delegate.close()
}
internal data class RestoreArchiveContents(
    val manifestBytes: ByteArray?,
    val prefsBytes: ByteArray?,
    val tokensBytes: ByteArray?,
    val stagedFilesDir: File?,
    val tempRestoreDbFile: File?,
    val restoreDbSha256: String?,
    val customDir: File,
    val epubCoverDir: File,
    val audiobookCoverDir: File,
    val readerNoteImagesDir: File,
    val cacheDir: File,
    val skippedCorruptCustomArtworkCount: Int = 0,
    val skippedCorruptCachedArtworkCount: Int = 0
)
internal fun OmniBackupManager.restoreReadArchiveImpl(
    context: Context,
    inputStream: InputStream,
    options: BackupModuleOptions,
    restoreMode: BackupRestoreMode,
    coverCache: CoverCache,
    credentialsPassword: String? = null,
    onProgress: ((label: String, progress: Float?) -> Unit)?
): RestoreArchiveContents {
    var tempRestoreDbFile: File? = null
    var restoreDbSha256: String? = null
    var manifestBytes: ByteArray? = null
    var prefsBytes: ByteArray? = null
    var tokensBytes: ByteArray? = null
    var stagedArtworkCount = 0
    var stagedCustomArtworkCount = 0
    var stagedCachedArtworkCount = 0
    var skippedCorruptCustomArtworkCount = 0
    var skippedCorruptCachedArtworkCount = 0
    val customDir = coverCache.customCoverDir
    val epubCoverDir = File(context.filesDir, "covers/epub")
    val audiobookCoverDir = File(context.filesDir, "covers/audiobooks")
    val readerNoteImagesDir = File(context.filesDir, "reader_note_images")
    val cacheDir = coverCache.cacheDir
    // Stage artwork first so aborted restore never mutates live files.
    val stagingDir = File(context.cacheDir, "omnitrack_restore_stage_${UUID.randomUUID()}")
    val stagedCustomDir = File(stagingDir, "custom")
    val stagedEpubDir = File(stagingDir, "epub")
    val stagedAudiobookDir = File(stagingDir, "audiobooks")
    val stagedNoteImagesDir = File(stagingDir, "note_images")
    val stagedCacheDir = File(stagingDir, "cache")
    val stagedSidecarsDir = File(stagingDir, "sidecars")
    // Temp archive copy for ZipFile salvage; deleted in finally (credentials).
    val tempArchiveFile = File(context.cacheDir, "omnitrack_restore_archive_${UUID.randomUUID()}.omnibk")
    val copyBuf = ByteArray(64 * 1024)
    fun writeStreamToFile(src: InputStream, target: File) {
        target.parentFile?.mkdirs()
        try {
            FileOutputStream(target).use { fos ->
                while (true) { val r = src.read(copyBuf); if (r <= 0) break; fos.write(copyBuf, 0, r) }
            }
        } catch (t: Throwable) { runCatching { target.delete() }; throw t }
    }
    fun writeDbStream(src: InputStream) {
        val dbFile = File(context.cacheDir, "omnitrack_restore_dump_${UUID.randomUUID()}.json")
        tempRestoreDbFile = dbFile
        val digest = MessageDigest.getInstance("SHA-256")
        DigestOutputStream(BufferedOutputStream(FileOutputStream(dbFile), 32 * 1024), digest).use { dos ->
            while (true) {
                val r = src.read(copyBuf)
                if (r <= 0) break
                dos.write(copyBuf, 0, r)
            }
            dos.flush()
        }
        restoreDbSha256 = digest.digest().joinToString("") { "%02x".format(it) }
    }
    fun stageNonCriticalEntry(name: String, src: InputStream) {
        when {
            name.contains("artwork/custom/") -> if (options.includeCustomArtwork) {
                val fileName = File(name.substringAfter("artwork/custom/")).name
                if (fileName.isNotBlank()) {
                    writeStreamToFile(src, File(stagedCustomDir, fileName))
                    stagedArtworkCount++
                    stagedCustomArtworkCount++
                }
            }
            name.contains("artwork/epub/") -> if (options.includeCustomArtwork) {
                val fileName = File(name.substringAfter("artwork/epub/")).name
                if (fileName.isNotBlank()) {
                    writeStreamToFile(src, File(stagedEpubDir, fileName))
                    stagedArtworkCount++
                    stagedCustomArtworkCount++
                }
            }
            name.contains("artwork/audiobooks/") -> if (options.includeCustomArtwork) {
                val fileName = File(name.substringAfter("artwork/audiobooks/")).name
                if (fileName.isNotBlank()) {
                    writeStreamToFile(src, File(stagedAudiobookDir, fileName))
                    stagedArtworkCount++
                    stagedCustomArtworkCount++
                }
            }
            name.contains("reader_note_images/") -> if (options.includeSubEntries || options.includeCustomArtwork) {
                val fileName = File(name.substringAfter("reader_note_images/")).name
                if (fileName.isNotBlank()) {
                    writeStreamToFile(src, File(stagedNoteImagesDir, fileName))
                    stagedArtworkCount++
                    stagedCustomArtworkCount++
                }
            }
            name.contains("artwork/cache/") -> if (options.includeCachedCovers) {
                val fileName = File(name.substringAfter("artwork/cache/")).name
                if (fileName.isNotBlank()) {
                    writeStreamToFile(src, File(stagedCacheDir, fileName))
                    stagedArtworkCount++
                    stagedCachedArtworkCount++
                    if (stagedArtworkCount % 128 == 0) {
                        onProgress?.invoke("Staging artwork ($stagedArtworkCount)…", 0.35f)
                    }
                }
            }
            name.contains("sidecars/") -> if (options.includeSettings) {
                val fileName = File(name.substringAfter("sidecars/")).name
                if (fileName == "chimanew_duplicates_cache.json" || fileName == "moon_shelf_books.json") {
                    runCatching { writeStreamToFile(src, File(stagedSidecarsDir, fileName)) }
                }
            }
        }
    }
    try {
        FileOutputStream(tempArchiveFile).use { fos ->
            val bos = BufferedOutputStream(fos, 64 * 1024)
            while (true) {
                val r = inputStream.read(copyBuf)
                if (r <= 0) break
                bos.write(copyBuf, 0, r)
            }
            bos.flush()
        }
        if (tempArchiveFile.length() == 0L) {
            throw BackupArchiveCorruptException("Selected backup file is empty.")
        }
        val magic = ByteArray(2)
        val magicRead = FileInputStream(tempArchiveFile).use { it.read(magic) }
        if (magicRead < 2 || magic[0] != 0x50.toByte() || magic[1] != 0x4B.toByte()) {
            throw BackupArchiveCorruptException("Selected file is not a valid .omnibk ZIP archive.")
        }
        val openedZipFile = runCatching { ZipFile(tempArchiveFile) }.getOrNull()
        if (openedZipFile != null) {
            // Path A: Central directory intact -> random access allows skipping individual CRC-corrupt artwork.
            openedZipFile.use { zipFile ->
                val allEntries = zipFile.entries().asSequence().toList()
                val totalEntries = allEntries.size
                fun findEntry(exact: String): ZipEntry? = allEntries.firstOrNull {
                    val n = normalizeZipEntryName(it.name)
                    n == exact || n.endsWith("/$exact")
                }
                fun checkedStream(entry: ZipEntry): InputStream = Crc32ValidatingInputStream(zipFile.getInputStream(entry), entry.crc, entry.name)
                val manifestEntry = findEntry("manifest.json")
                if (manifestEntry != null) {
                    try {
                        manifestBytes = checkedStream(manifestEntry).use { it.readBytes() }
                    } catch (e: Exception) {
                        throw BackupArchiveCorruptException(
                            OmniBackupArchiveVerifier.formatFriendlyArchiveError(e, "manifest.json", 1, totalEntries),
                            "manifest.json", e
                        )
                    }
                }
                val tokensEntry = findEntry("tracker_tokens.json")
                if (options.includeCredentials && tokensEntry != null) {
                    try {
                        tokensBytes = checkedStream(tokensEntry).use { it.readBytes() }
                    } catch (e: Exception) {
                        throw BackupArchiveCorruptException(
                            OmniBackupArchiveVerifier.formatFriendlyArchiveError(e, "tracker_tokens.json", 2, totalEntries),
                            "tracker_tokens.json", e
                        )
                    }
                    prevalidateRestoredCredentialsImpl(options, tokensBytes, credentialsPassword)
                }
                val dbEntry = findEntry("database_dump.json")
                if ((options.includeLibrary || options.includeSubEntries) && dbEntry != null) {
                    try {
                        checkedStream(dbEntry).use { writeDbStream(it) }
                    } catch (e: Exception) {
                        throw BackupArchiveCorruptException(
                            OmniBackupArchiveVerifier.formatFriendlyArchiveError(e, "database_dump.json", 3, totalEntries),
                            "database_dump.json", e
                        )
                    }
                }
                val prefsEntry = findEntry("preferences.json")
                if ((options.includeSettings || options.includeCredentials) && prefsEntry != null) {
                    try {
                        prefsBytes = checkedStream(prefsEntry).use { it.readBytes() }
                    } catch (e: Exception) {
                        throw BackupArchiveCorruptException(
                            OmniBackupArchiveVerifier.formatFriendlyArchiveError(e, "preferences.json", 4, totalEntries),
                            "preferences.json", e
                        )
                    }
                }
                for (zEntry in allEntries) {
                    if (zEntry.isDirectory) continue
                    val name = normalizeZipEntryName(zEntry.name)
                    val entryClass = OmniBackupArchiveVerifier.classifyEntry(name)
                    if (entryClass == BackupEntryClass.CRITICAL) continue
                    try {
                        checkedStream(zEntry).use { stageNonCriticalEntry(name, it) }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        when (entryClass) {
                            BackupEntryClass.CUSTOM_ARTWORK -> {
                                skippedCorruptCustomArtworkCount++
                                AppLogger.w("BackupManager", "Skipped corrupt custom artwork entry=$name")
                            }
                            BackupEntryClass.CACHED_ARTWORK -> {
                                skippedCorruptCachedArtworkCount++
                                AppLogger.w("BackupManager", "Skipped corrupt cached artwork entry=$name")
                            }
                            else -> AppLogger.w("BackupManager", "Skipped corrupt non-critical entry=$name")
                        }
                    }
                }
            }
        } else {
            // Path B: Archive truncated before Central Directory -> sequential ZipInputStream salvage.
            var parsedManifest: OmniBackupManifest? = null
            var entryIndex = 0
            var currentEntryName: String? = null
            var currentEntryClass = BackupEntryClass.OTHER
            var truncatedException: Exception? = null
            try {
                ZipInputStream(BufferedInputStream(FileInputStream(tempArchiveFile), 64 * 1024)).use { zipIn ->
                    var entry: ZipEntry? = zipIn.nextEntry
                    while (entry != null) {
                        entryIndex++
                        val name = normalizeZipEntryName(entry.name)
                        currentEntryName = name
                        currentEntryClass = OmniBackupArchiveVerifier.classifyEntry(name)
                        when {
                            name == "manifest.json" || (manifestBytes == null && name.endsWith("/manifest.json")) -> {
                                manifestBytes = zipIn.readBytes()
                                parsedManifest = runCatching {
                                    json.decodeFromString<OmniBackupManifest>(String(manifestBytes!!, StandardCharsets.UTF_8))
                                }.getOrNull()
                            }
                            name == "database_dump.json" || (tempRestoreDbFile == null && name.endsWith("/database_dump.json")) ->
                                if (options.includeLibrary || options.includeSubEntries) writeDbStream(zipIn)
                            name == "preferences.json" || (prefsBytes == null && name.endsWith("/preferences.json")) ->
                                if (options.includeSettings || options.includeCredentials) prefsBytes = zipIn.readBytes()
                            name == "tracker_tokens.json" || (tokensBytes == null && name.endsWith("/tracker_tokens.json")) ->
                                if (options.includeCredentials) {
                                    tokensBytes = zipIn.readBytes()
                                    prevalidateRestoredCredentialsImpl(options, tokensBytes, credentialsPassword)
                                }
                            !entry.isDirectory -> stageNonCriticalEntry(name, zipIn)
                        }
                        zipIn.closeEntry()
                        currentEntryName = null
                        entry = zipIn.nextEntry
                    }
                }
            } catch (e: Exception) {
                if (e is IllegalArgumentException || e is kotlinx.coroutines.CancellationException) throw e
                truncatedException = e
            }
            val needsDb = options.includeLibrary || options.includeSubEntries
            val hasAllCritical = manifestBytes != null &&
                (!needsDb || (tempRestoreDbFile != null && restoreDbSha256 != null)) &&
                (!options.includeSettings || prefsBytes != null || parsedManifest?.includedModules?.includeSettings == false) &&
                (!options.includeCredentials || tokensBytes != null || parsedManifest?.includedModules?.includeCredentials == false)
            if (truncatedException != null) {
                val failedInArtwork = currentEntryClass == BackupEntryClass.CUSTOM_ARTWORK ||
                    currentEntryClass == BackupEntryClass.CACHED_ARTWORK ||
                    (currentEntryName == null && hasAllCritical)
                if (!hasAllCritical || !failedInArtwork) {
                    throw BackupArchiveCorruptException(
                        OmniBackupArchiveVerifier.formatFriendlyArchiveError(
                            throwable = truncatedException,
                            entryName = currentEntryName,
                            entryIndex = entryIndex,
                            estimatedTotalEntries = OmniBackupArchiveVerifier.estimateTotalEntries(parsedManifest)
                        ),
                        currentEntryName,
                        truncatedException
                    )
                }
                val expectedCustom = if (options.includeCustomArtwork) (parsedManifest?.customArtworkCount ?: 0) else 0
                val expectedCached = if (options.includeCachedCovers) (parsedManifest?.cachedArtworkCount ?: 0) else 0
                skippedCorruptCustomArtworkCount = (expectedCustom - stagedCustomArtworkCount).coerceAtLeast(
                    if (currentEntryClass == BackupEntryClass.CUSTOM_ARTWORK) 1 else 0
                )
                skippedCorruptCachedArtworkCount = (expectedCached - stagedCachedArtworkCount).coerceAtLeast(
                    if (currentEntryClass == BackupEntryClass.CACHED_ARTWORK) 1 else 0
                )
                AppLogger.w("BackupManager", "Salvaged truncated archive at entry=${currentEntryName.orEmpty()} skippedCustom=$skippedCorruptCustomArtworkCount skippedCached=$skippedCorruptCachedArtworkCount")
            } else {
                if (!hasAllCritical) throw BackupArchiveCorruptException("Backup file is truncated before required data could be read. Re-export the backup and try again.", currentEntryName)
                val expectedCustom = if (options.includeCustomArtwork) (parsedManifest?.customArtworkCount ?: 0) else 0
                val expectedCached = if (options.includeCachedCovers) (parsedManifest?.cachedArtworkCount ?: 0) else 0
                skippedCorruptCustomArtworkCount = (expectedCustom - stagedCustomArtworkCount).coerceAtLeast(0)
                skippedCorruptCachedArtworkCount = (expectedCached - stagedCachedArtworkCount).coerceAtLeast(0)
                if (skippedCorruptCustomArtworkCount > 0 || skippedCorruptCachedArtworkCount > 0) AppLogger.w("BackupManager", "Salvaged archive missing central directory skippedCustom=$skippedCorruptCustomArtworkCount skippedCached=$skippedCorruptCachedArtworkCount")
            }
        }
    } catch (t: Throwable) {
        runCatching { tempRestoreDbFile?.delete() }
        runCatching { stagingDir.deleteRecursively() }
        throw t
    } finally {
        runCatching { tempArchiveFile.delete() }
    }
    return RestoreArchiveContents(
        manifestBytes = manifestBytes,
        prefsBytes = prefsBytes,
        tokensBytes = tokensBytes,
        stagedFilesDir = stagingDir.takeIf { it.exists() },
        tempRestoreDbFile = tempRestoreDbFile,
        restoreDbSha256 = restoreDbSha256,
        customDir = customDir,
        epubCoverDir = epubCoverDir,
        audiobookCoverDir = audiobookCoverDir,
        readerNoteImagesDir = readerNoteImagesDir,
        cacheDir = cacheDir,
        skippedCorruptCustomArtworkCount = skippedCorruptCustomArtworkCount,
        skippedCorruptCachedArtworkCount = skippedCorruptCachedArtworkCount
    )
}
internal fun OmniBackupManager.restoreEpubPathKeyImpl(epub: LocalEpubFileEntity): String {
    val rawFolder = epub.readablePath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() } ?: epub.folderId
    val decoded = android.net.Uri.decode(rawFolder.replace('\\', '/')).trim().lowercase(Locale.ROOT)
    val documentSuffix = when {
        "/document/" in decoded -> decoded.substringAfterLast("/document/")
        "/tree/" in decoded -> decoded.substringAfterLast("/tree/")
        "://" in decoded -> decoded.substringAfter("://").substringAfter('/', "")
        else -> decoded
    }
    val relativeFolder = documentSuffix.substringAfter(':', documentSuffix)
        .split('/')
        .filter { it.isNotBlank() && it !in setOf("storage", "emulated", "0", "primary") }
        .joinToString("/")
    return "$relativeFolder/${android.net.Uri.decode(epub.fileName.substringAfterLast('/')).trim().lowercase(Locale.ROOT)}"
}
internal fun OmniBackupManager.restoreCanReadUriImpl(context: Context, rawUri: String): Boolean = runCatching {
    context.contentResolver.openAssetFileDescriptor(android.net.Uri.parse(rawUri), "r")?.use { true } ?: false
}.getOrDefault(false)
internal fun OmniBackupManager.restoreResolveReadableEpubInGrantedTreesImpl(
    context: Context,
    source: LocalEpubFileEntity,
    duplicateTargetFileNames: Set<String>,
    duplicateBackupFileNames: Set<String>
): Pair<String, String>? {
    if (source.uri.startsWith("content://", ignoreCase = true) && restoreCanReadUriImpl(context = context, rawUri = source.uri)) {
        return source.uri to source.folderId
    }
    val exactCandidates = LinkedHashSet<String>()
    source.readablePath?.replace('\\', '/')?.trim('/')?.takeIf { it.isNotBlank() }?.let(exactCandidates::add)
    val documentSuffix = runCatching {
        android.provider.DocumentsContract.getDocumentId(android.net.Uri.parse(source.uri))
    }.getOrNull()?.substringAfter(':', "")?.trim('/')
    documentSuffix?.takeIf { it.isNotBlank() }?.let(exactCandidates::add)
    val bareFileName = source.fileName.substringAfterLast('/')
    val normalizedBare = com.omnitrack.app.data.reader.ReaderBackupLineParsers
        .normalizeFileNameKey(bareFileName)
    val bareCandidates = if (
        normalizedBare.isNotBlank() &&
        normalizedBare !in duplicateTargetFileNames &&
        normalizedBare !in duplicateBackupFileNames
    ) {
        listOf(bareFileName)
    } else {
        emptyList()
    }
    val permissions = runCatching { context.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        .filter { it.isReadPermission && android.provider.DocumentsContract.isTreeUri(it.uri) }
    for (candidates in listOf(exactCandidates.toList(), bareCandidates)) {
        for (rawPath in candidates) {
            for (permission in permissions) {
                val candidate = runCatching {
                    val treeId = android.provider.DocumentsContract.getTreeDocumentId(permission.uri)
                    val volume = treeId.substringBefore(':', "primary")
                    val treeRelative = android.net.Uri.decode(treeId.substringAfter(':', "")).replace('\\', '/').trim('/')
                    val relative = android.net.Uri.decode(rawPath).replace('\\', '/').trim('/')
                    val suffix = if (treeRelative.isNotBlank() && relative.startsWith("$treeRelative/", ignoreCase = true)) {
                        relative.substring(treeRelative.length + 1)
                    } else relative
                    if (suffix.isBlank()) return@runCatching null
                    val docId = if (treeRelative.isBlank()) "$volume:$suffix" else "$volume:$treeRelative/$suffix"
                    val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(permission.uri, docId)
                    if (restoreCanReadUriImpl(context = context, rawUri = uri.toString())) uri.toString() to permission.uri.toString() else null
                }.getOrNull()
                if (candidate != null) return candidate
            }
        }
    }
    return null
}

internal fun OmniBackupManager.restoreMappedReaderUriImpl(
    uri: String,
    context: Context,
    backupEpubUriToTargetUri: Map<String, String>,
    restoreMode: BackupRestoreMode,
    targetEpubByUri: Map<String, LocalEpubFileEntity>,
    backupEpubByUri: Map<String, LocalEpubFileEntity>
): String? {
    backupEpubUriToTargetUri[uri]?.let { return it }
    if (uri.startsWith("pending://", ignoreCase = true)) return uri
    if (restoreMode == BackupRestoreMode.REPLACE && restoreCanReadUriImpl(context = context, rawUri = uri)) return uri
    if (uri.startsWith("content://", ignoreCase = true) && targetEpubByUri.containsKey(uri)) return uri
    val backupEpub = backupEpubByUri[uri]
    val fileName = backupEpub?.fileName?.takeIf { it.isNotBlank() }
        ?: backupEpub?.displayTitle?.takeIf { it.isNotBlank() }
        ?: android.net.Uri.decode(uri).substringAfterLast('/').substringAfterLast(':')
    val pendingKey = com.omnitrack.app.data.reader.ReaderBackupLineParsers.normalizeFileNameKey(fileName)
    if (pendingKey.isNotBlank()) return "pending://$pendingKey"
    AppLogger.w("BackupManager", "Reader data staged under fallback pending key for unmapped uri=$uri")
    return "pending://unmatched-${uri.hashCode().toUInt().toString(16)}"
}

internal suspend fun OmniBackupManager.restoreRemapLocalArtworkImpl(
    database: OmniTrackDatabase,
    backupToTargetMediaIds: Map<Long, Long>,
    restoredCustomArtworkByArchiveName: HashMap<String, File>,
    restoreMode: BackupRestoreMode,
    customDir: File,
    epubCoverDir: File,
    audiobookCoverDir: File
) {
    fun remapOrClearLocalArt(rawPath: String?, targetMediaId: Long? = null): String? {
        val raw = rawPath?.trim()?.takeIf { it.isNotBlank() } ?: return rawPath
        if (raw == "NONE" ||
            raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true) ||
            raw.startsWith("content://", ignoreCase = true)
        ) {
            return rawPath
        }
        val stripped = if (raw.startsWith("file://", ignoreCase = true)) {
            raw.substring("file://".length)
        } else {
            raw
        }
        val originalFile = File(stripped)
        val archiveMediaId = originalFile.name.substringBefore('_').toLongOrNull()
        val ownsExtractedCustom = targetMediaId != null && targetMediaId in backupToTargetMediaIds.values &&
            archiveMediaId?.let { backupToTargetMediaIds[it] == targetMediaId } == true
        val extractedCustomFile = if (ownsExtractedCustom) restoredCustomArtworkByArchiveName[originalFile.name] else null
        val existing = extractedCustomFile ?: originalFile.takeIf { it.exists() }
            ?: if (restoreMode == BackupRestoreMode.REPLACE) File(customDir, originalFile.name) else originalFile
        val prefixId = existing.name.substringBefore('_').toLongOrNull()
        val mappedId = prefixId?.let { backupToTargetMediaIds[it] }
        if (extractedCustomFile != null && targetMediaId != null && mappedId == targetMediaId && mappedId != prefixId && existing.exists()) {
            val renamedName = "${mappedId}_${existing.name.substringAfter('_')}"
            var mappedFile = File(customDir, renamedName)
            if (mappedFile.exists()) {
                val ext = mappedFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
                mappedFile = File(customDir, "${mappedId}_restored_${System.currentTimeMillis()}$ext")
            }
            existing.copyTo(mappedFile, overwrite = false)
            existing.delete()
            restoredCustomArtworkByArchiveName[originalFile.name] = mappedFile
            return mappedFile.absolutePath
        }
        if ((extractedCustomFile != null || originalFile.exists()) && existing.exists() && existing.length() > 0L) {
            return if (existing == originalFile) rawPath else existing.absolutePath
        }
        val customCandidate = File(customDir, existing.name)
        if (restoreMode == BackupRestoreMode.REPLACE && customCandidate.exists() && customCandidate.length() > 0L) {
            return customCandidate.absolutePath
        }
        val epubCandidate = File(epubCoverDir, existing.name)
        if (epubCandidate.exists() && epubCandidate.length() > 0L) {
            return epubCandidate.absolutePath
        }
        val audioCandidate = File(audiobookCoverDir, existing.name)
        return if (audioCandidate.exists() && audioCandidate.length() > 0L) {
            audioCandidate.absolutePath
        } else {
            null
        }
    }
    for (mediaItem in database.mediaDao().getAllMediaOnce()) {
        val nextCover = remapOrClearLocalArt(mediaItem.customCoverPath, mediaItem.id)
        val nextBanner = remapOrClearLocalArt(mediaItem.customBannerPath, mediaItem.id)
        val nextMainCover = if (mediaItem.coverUrl.isNotBlank() &&
            !mediaItem.coverUrl.startsWith("http://", ignoreCase = true) &&
            !mediaItem.coverUrl.startsWith("https://", ignoreCase = true) &&
            !mediaItem.coverUrl.startsWith("content://", ignoreCase = true)
        ) {
            remapOrClearLocalArt(mediaItem.coverUrl, mediaItem.id).orEmpty()
        } else {
            mediaItem.coverUrl
        }
        if (nextCover != mediaItem.customCoverPath ||
            nextBanner != mediaItem.customBannerPath ||
            nextMainCover != mediaItem.coverUrl
        ) {
            database.mediaDao().updateMedia(
                mediaItem.copy(
                    coverUrl = nextMainCover,
                    customCoverPath = nextCover,
                    customBannerPath = nextBanner
                )
            )
        }
    }
    val remappedEpubs = database.localEpubDao().getAllOnce().mapNotNull { epub ->
        val nextPath = remapOrClearLocalArt(epub.coverPath, epub.mediaId)
        if (nextPath != epub.coverPath) epub.copy(coverPath = nextPath) else null
    }
    if (remappedEpubs.isNotEmpty()) {
        database.localEpubDao().upsertAll(remappedEpubs)
    }
    val remappedAudiobooks = database.localAudiobookDao().getAllOnce().mapNotNull { ab ->
        val nextPath = remapOrClearLocalArt(ab.coverPath, ab.mediaId)
        if (nextPath != ab.coverPath) ab.copy(coverPath = nextPath) else null
    }
    if (remappedAudiobooks.isNotEmpty()) {
        database.localAudiobookDao().upsertAll(remappedAudiobooks)
    }
    com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(null)
}

internal suspend fun OmniBackupManager.restorePendingRelinkImpl(
    context: Context,
    database: OmniTrackDatabase,
    pendingRelinks: List<PendingEpubRelinkEntry>,
    restoreMode: BackupRestoreMode
) {
    PendingEpubRelinkStore.saveEntries(
        context = context,
        entries = pendingRelinks,
        replace = restoreMode == BackupRestoreMode.REPLACE
    )
    if (pendingRelinks.isNotEmpty()) {
        AppLogger.i("BackupManager", "Saved ${pendingRelinks.size} pending EPUB relink(s) for next folder sync")
    }
    runCatching {
        MediaRepository(
            mediaDao = database.mediaDao(),
            categoryDao = database.categoryDao(),
            localEpubDao = database.localEpubDao(),
            readerBookmarkDao = database.readerBookmarkDao(),
            readerHighlightDao = database.readerHighlightDao(),
            readerSessionDao = database.readerSessionDao(),
            readerReplaceRuleDao = database.readerReplaceRuleDao(),
            readerPendingPositionDao = database.readerPendingPositionDao()
        ).claimPendingReaderDataForAllLocalBooks()
    }.onFailure { err ->
        AppLogger.w("BackupManager", "Post-restore pending claim failed: ${err.message}")
    }
}

internal fun OmniBackupManager.prevalidateRestoredCredentialsImpl(
    options: BackupModuleOptions,
    tokensBytes: ByteArray?,
    credentialsPassword: String?
): Map<String, String>? {
    if (!options.includeCredentials || tokensBytes == null) return null
    val tokensDump = runCatching {
        json.decodeFromString<OmniTrackerTokensDump>(String(tokensBytes, StandardCharsets.UTF_8))
    }.getOrNull() ?: return null
    val v2Payload = tokensDump.takeIf { it.formatVersion == 2 }?.encryptedPayload
    if (v2Payload.isNullOrBlank()) return null
    val pw = credentialsPassword?.trim().orEmpty()
    if (pw.isBlank()) {
        throw IllegalArgumentException("Enter the backup password to decrypt credentials")
    }
    val decryptedJson = TrackerTokenManager.decryptWithPassword(v2Payload, pw.toCharArray())
        ?: throw IllegalArgumentException("Incorrect backup password — could not decrypt credentials")
    return json.decodeFromString<Map<String, String>>(decryptedJson)
}

internal suspend fun OmniBackupManager.restorePrefsAndCredentialsImpl(
    context: Context,
    options: BackupModuleOptions,
    restoreMode: BackupRestoreMode,
    prefsBytes: ByteArray?,
    tokensBytes: ByteArray?,
    credentialsPassword: String?,
    prevalidatedV2Credentials: Map<String, String>? = null
): Pair<Boolean, Boolean> {
    val prefsDump = if (prefsBytes != null) {
        runCatching {
            json.decodeFromString<OmniPreferencesDump>(String(prefsBytes!!, StandardCharsets.UTF_8))
        }.getOrNull()
    } else null

    val tokensDump = if (tokensBytes != null) {
        runCatching {
            json.decodeFromString<OmniTrackerTokensDump>(String(tokensBytes!!, StandardCharsets.UTF_8))
        }.getOrNull()
    } else null

    var restoredSettings = false
    var restoredCredentials = false

    if ((options.includeSettings && prefsDump != null) || (options.includeCredentials && (tokensDump != null || prefsDump != null))) {
        val knownBooleanKeys = setOf(
            "ai_semantic_search_enabled",
            "poster_card_landscape",
            "poster_card_hide_labels",
            "poster_always_landscape_clearlogo",
            "poster_card_depth_enabled",
            "poster_card_depth_posters",
            "poster_card_depth_continue_watching",
            "poster_card_depth_episodes",
            "poster_card_depth_cast",
            "poster_card_depth_trailers",
            "mdblist_tracker_enabled",
            "calendar_hide_dropped_on_hold",
            "local_epub_filter_by_moon_shelf",
            "show_external_launch_button",
            "lib_filter_groups_only",
            "lib_filter_local_epubs_only",
            "prompt_categories_on_add",
            "prompt_group_on_add",
            "prompt_categories_in_queue",
            "prompt_group_in_queue"
        )
        val knownIntKeys = setOf(
            "poster_card_width_dp",
            "poster_card_corner_radius_dp",
            "poster_card_depth_edge_strength",
            "poster_card_depth_sheen_strength",
            "poster_card_depth_edge_coverage",
            "vn_spoiler_level"
        )
        val knownFloatKeys = setOf("episode_layout_scale")

        context.dataStore.edit { prefs ->
            if (options.includeSettings && prefsDump != null) {
                if (restoreMode == BackupRestoreMode.REPLACE) {
                    prefs.asMap().keys.toList().forEach { k ->
                        if (!isSensitiveCredentialKey(k.name)) {
                            prefs.remove(k)
                        }
                    }
                }
                if (prefsDump.typedEntries.isNotEmpty()) {
                    for (entry in prefsDump.typedEntries) {
                        val key = entry.key
                        if (isSensitiveCredentialKey(key)) continue
                        when {
                            entry.type == "STRING_SET" -> {
                                prefs[stringSetPreferencesKey(key)] = (entry.stringSet ?: emptyList()).toSet()
                            }
                            key in knownBooleanKeys || entry.type == "BOOLEAN" -> {
                                prefs[booleanPreferencesKey(key)] = entry.value.toBoolean()
                            }
                            key in knownIntKeys || entry.type == "INT" -> {
                                entry.value.toIntOrNull()?.let { prefs[intPreferencesKey(key)] = it }
                            }
                            key in knownFloatKeys || entry.type == "FLOAT" -> {
                                entry.value.toFloatOrNull()?.let { prefs[floatPreferencesKey(key)] = it }
                            }
                            entry.type == "LONG" -> {
                                entry.value.toLongOrNull()?.let { prefs[longPreferencesKey(key)] = it }
                            }
                            else -> {
                                prefs[stringPreferencesKey(key)] = entry.value
                            }
                        }
                    }
                } else {
                    for ((key, value) in prefsDump.entries) {
                        if (isSensitiveCredentialKey(key)) continue
                        when {
                            key in knownBooleanKeys || value.equals("true", ignoreCase = true) || value.equals("false", ignoreCase = true) -> {
                                prefs[booleanPreferencesKey(key)] = value.toBoolean()
                            }
                            key in knownIntKeys || key.endsWith("_dp") || key.endsWith("_strength") || key.endsWith("_coverage") -> {
                                value.toIntOrNull()?.let { prefs[intPreferencesKey(key)] = it }
                                    ?: run { prefs[stringPreferencesKey(key)] = value }
                            }
                            key in knownFloatKeys || key.endsWith("_scale") -> {
                                value.toFloatOrNull()?.let { prefs[floatPreferencesKey(key)] = it }
                                    ?: run { prefs[stringPreferencesKey(key)] = value }
                            }
                            else -> {
                                prefs[stringPreferencesKey(key)] = value
                            }
                        }
                    }
                }
                restoredSettings = true
                // Mirror restored image disk cache limit into Coil's startup SharedPreferences
                // so the restored budget takes effect on next launch without touching the slider.
                val restoredCacheMb = prefs[intPreferencesKey("image_disk_cache_limit_mb")]
                if (restoredCacheMb != null) {
                    PreferenceManager.mirrorImageDiskCacheLimitMbSync(context, restoredCacheMb)
                }
            }

            if (options.includeCredentials) {
                val legacyTyped = prefsDump?.typedEntries?.filter { isSensitiveCredentialKey(it.key) }.orEmpty()
                val legacyMap = prefsDump?.entries?.filterKeys { isSensitiveCredentialKey(it) }.orEmpty()
                val v2Payload = tokensDump?.takeIf { it.formatVersion == 2 }?.encryptedPayload

                val decryptedV2Map: Map<String, String>? = prevalidatedV2Credentials ?: if (!v2Payload.isNullOrBlank()) {
                    val pw = credentialsPassword?.trim().orEmpty()
                    if (pw.isBlank()) {
                        throw IllegalArgumentException("Enter the backup password to decrypt credentials")
                    }
                    val decryptedJson = TrackerTokenManager.decryptWithPassword(v2Payload, pw.toCharArray())
                        ?: throw IllegalArgumentException("Incorrect backup password — could not decrypt credentials")
                    json.decodeFromString<Map<String, String>>(decryptedJson)
                } else null

                val isPlainV3 = tokensDump?.formatVersion == 3
                val tokenEntries = tokensDump?.encryptedTokens.orEmpty()
                if (decryptedV2Map != null || tokenEntries.isNotEmpty() || legacyTyped.isNotEmpty() || legacyMap.isNotEmpty()) {
                    if (restoreMode == BackupRestoreMode.REPLACE) {
                        prefs.asMap().keys.toList().forEach { k ->
                            if (isSensitiveCredentialKey(k.name)) {
                                prefs.remove(k)
                            }
                        }
                    }
                    fun storeRestoredCredential(k: String, rawVal: String, isAlreadyPlain: Boolean) {
                        val finalVal = if (TrackerTokenManager.isEncryptedTokenKey(k)) {
                            val plain = if (isAlreadyPlain) rawVal else TrackerTokenManager.decrypt(rawVal)
                            if (!plain.isNullOrBlank()) TrackerTokenManager.encrypt(plain) else null
                        } else rawVal
                        if (!finalVal.isNullOrBlank()) {
                            prefs[stringPreferencesKey(k)] = finalVal
                        }
                    }
                    for ((key, value) in legacyMap) {
                        storeRestoredCredential(key, value, isAlreadyPlain = false)
                    }
                    for (entry in legacyTyped) {
                        storeRestoredCredential(entry.key, entry.value, isAlreadyPlain = false)
                    }
                    for ((key, value) in tokenEntries) {
                        storeRestoredCredential(key, value, isAlreadyPlain = isPlainV3)
                    }
                    decryptedV2Map?.forEach { (key, plainVal) ->
                        storeRestoredCredential(key, plainVal, isAlreadyPlain = true)
                    }
                    restoredCredentials = true
                }
            }
        }

        rehydrateCaches(context)
    }
    return restoredSettings to restoredCredentials
}

internal fun OmniBackupManager.restoreHighlightKeyImpl(h: ReaderHighlightEntity): String = buildString {
    append(h.epubUri).append('|').append(h.chapterIndex).append('|').append(h.selectedText.trim().lowercase(Locale.ROOT)).append('|')
    if (h.createdAtMs > 0L) append(h.createdAtMs) else append(h.blockIndex).append('|').append(h.startOffset)
}

internal fun OmniBackupManager.restoreChildKeyImpl(parts: Array<out String>): String = parts.joinToString("|")
