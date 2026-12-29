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
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity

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
    val cacheDir: File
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
    val customDir = coverCache.customCoverDir
    val epubCoverDir = File(context.filesDir, "covers/epub")
    val audiobookCoverDir = File(context.filesDir, "covers/audiobooks")
    val readerNoteImagesDir = File(context.filesDir, "reader_note_images")
    val cacheDir = coverCache.cacheDir
    // Stage extracted artwork and sidecars inside a temporary directory first so a
    // wrong password, bad checksum, or aborted restore never mutates live app files.
    val stagingDir = File(context.cacheDir, "omnitrack_restore_stage_${UUID.randomUUID()}")
    val stagedCustomDir = File(stagingDir, "custom")
    val stagedEpubDir = File(stagingDir, "epub")
    val stagedAudiobookDir = File(stagingDir, "audiobooks")
    val stagedNoteImagesDir = File(stagingDir, "note_images")
    val stagedCacheDir = File(stagingDir, "cache")
    val stagedSidecarsDir = File(stagingDir, "sidecars")

    try {
    ZipInputStream(BufferedInputStream(inputStream)).use { zipIn ->
        val copyBuf = ByteArray(16384)
        fun writeStreamToFile(target: File) {
            target.parentFile?.mkdirs()
            FileOutputStream(target).use { fos ->
                while (true) {
                    val r = zipIn.read(copyBuf)
                    if (r <= 0) break
                    fos.write(copyBuf, 0, r)
                }
            }
        }
        var entry: ZipEntry? = zipIn.nextEntry
        while (entry != null) {
            val name = normalizeZipEntryName(entry.name)
            when {
                name == "manifest.json" || (manifestBytes == null && name.endsWith("/manifest.json")) ->
                    manifestBytes = zipIn.readBytes()
                name == "database_dump.json" || (tempRestoreDbFile == null && name.endsWith("/database_dump.json")) ->
                    if (options.includeLibrary || options.includeSubEntries) {
                        val dbFile = File(context.cacheDir, "omnitrack_restore_dump_${UUID.randomUUID()}.json")
                        tempRestoreDbFile = dbFile
                        val digest = MessageDigest.getInstance("SHA-256")
                        DigestOutputStream(BufferedOutputStream(FileOutputStream(dbFile), 32 * 1024), digest).use { dos ->
                            while (true) {
                                val r = zipIn.read(copyBuf)
                                if (r <= 0) break
                                dos.write(copyBuf, 0, r)
                            }
                            dos.flush()
                        }
                        restoreDbSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    }
                name == "preferences.json" || (prefsBytes == null && name.endsWith("/preferences.json")) ->
                    if (options.includeSettings || options.includeCredentials) {
                        prefsBytes = zipIn.readBytes()
                    }
                name == "tracker_tokens.json" || (tokensBytes == null && name.endsWith("/tracker_tokens.json")) ->
                    if (options.includeCredentials) {
                        tokensBytes = zipIn.readBytes()
                        // Fail fast BEFORE unpacking potentially thousands of artwork entries if the
                        // credentials password is missing or wrong.
                        prevalidateRestoredCredentialsImpl(
                            options = options,
                            tokensBytes = tokensBytes,
                            credentialsPassword = credentialsPassword
                        )
                    }
                name.contains("artwork/custom/") && !entry.isDirectory -> {
                    if (options.includeCustomArtwork) {
                        val fileName = File(name.substringAfter("artwork/custom/")).name
                        if (fileName.isNotBlank()) {
                            writeStreamToFile(File(stagedCustomDir, fileName))
                            stagedArtworkCount++
                        }
                    }
                }
                name.contains("artwork/epub/") && !entry.isDirectory -> {
                    if (options.includeCustomArtwork) {
                        val fileName = File(name.substringAfter("artwork/epub/")).name
                        if (fileName.isNotBlank()) {
                            writeStreamToFile(File(stagedEpubDir, fileName))
                            stagedArtworkCount++
                        }
                    }
                }
                name.contains("artwork/audiobooks/") && !entry.isDirectory -> {
                    if (options.includeCustomArtwork) {
                        val fileName = File(name.substringAfter("artwork/audiobooks/")).name
                        if (fileName.isNotBlank()) {
                            writeStreamToFile(File(stagedAudiobookDir, fileName))
                            stagedArtworkCount++
                        }
                    }
                }
                name.contains("reader_note_images/") && !entry.isDirectory -> {
                    if (options.includeSubEntries || options.includeCustomArtwork) {
                        val fileName = File(name.substringAfter("reader_note_images/")).name
                        if (fileName.isNotBlank()) {
                            writeStreamToFile(File(stagedNoteImagesDir, fileName))
                            stagedArtworkCount++
                        }
                    }
                }
                name.contains("artwork/cache/") && !entry.isDirectory -> {
                    if (options.includeCachedCovers) {
                        val fileName = File(name.substringAfter("artwork/cache/")).name
                        if (fileName.isNotBlank()) {
                            writeStreamToFile(File(stagedCacheDir, fileName))
                            stagedArtworkCount++
                            if (stagedArtworkCount % 128 == 0) {
                                onProgress?.invoke("Staging artwork ($stagedArtworkCount)…", 0.35f)
                            }
                        }
                    }
                }
                name.contains("sidecars/") && !entry.isDirectory -> {
                    if (options.includeSettings) {
                        val fileName = File(name.substringAfter("sidecars/")).name
                        if (fileName == "chimanew_duplicates_cache.json" || fileName == "moon_shelf_books.json") {
                            runCatching { writeStreamToFile(File(stagedSidecarsDir, fileName)) }
                        }
                    }
                }
            }
            zipIn.closeEntry()
            entry = zipIn.nextEntry
        }
    }
    } catch (t: Throwable) {
        runCatching { tempRestoreDbFile?.delete() }
        runCatching { stagingDir.deleteRecursively() }
        throw t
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
        cacheDir = cacheDir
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
    // A bare filename is only safe when it is unique on both sides; with
    // duplicates (e.g. two RI.epub copies) stage as pending:// instead of
    // binding annotations to whichever copy is readable first.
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
    // Exact relative paths in every granted tree win over a bare filename
    // at the root of an earlier tree.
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
    // Never leave rows under a dead cross-install URI: a pending key at
    // least stays visible/countable and claimable if the book appears.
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
    // Attach reader data staged as pending:// during the merge to scanned
    // books immediately (filename/title/stem), instead of waiting for a
    // rescan, reader open, or the next app-start heal pass. Ambiguous
    // duplicate matches stay staged until the right copy is opened.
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
