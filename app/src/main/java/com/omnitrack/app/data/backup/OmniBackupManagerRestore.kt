package com.omnitrack.app.data.backup

import android.content.Context
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.util.BackgroundWorkGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets

internal suspend fun OmniBackupManager.restoreBackupImpl(
    context: Context,
    database: OmniTrackDatabase,
    coverCache: CoverCache,
    inputStream: InputStream,
    options: BackupModuleOptions = BackupModuleOptions(),
    restoreMode: BackupRestoreMode = BackupRestoreMode.MERGE,
    credentialsPassword: String? = null,
    onProgress: ((label: String, progress: Float?) -> Unit)? = null
): RestoreResult = withContext(Dispatchers.IO) {
    var tempRestoreDbFile: File? = null
    var stagedFilesDir: File? = null
    BackgroundWorkGate.isBackupActive = true
    try {
        onProgress?.invoke("Reading backup archive…", 0.08f)
        AppLogger.i(
            "BackupManager",
            "restoreBackup start: mode=$restoreMode lib=${options.includeLibrary}, sub=${options.includeSubEntries}, settings=${options.includeSettings}, creds=${options.includeCredentials}, customArt=${options.includeCustomArtwork}, cachedArt=${options.includeCachedCovers}"
        )
        val archive = restoreReadArchiveImpl(
            context = context,
            inputStream = inputStream,
            options = options,
            restoreMode = restoreMode,
            coverCache = coverCache,
            credentialsPassword = credentialsPassword,
            onProgress = onProgress
        )
        var manifestBytes = archive.manifestBytes
        val prefsBytes = archive.prefsBytes
        val tokensBytes = archive.tokensBytes
        stagedFilesDir = archive.stagedFilesDir
        tempRestoreDbFile = archive.tempRestoreDbFile
        val restoreDbSha256 = archive.restoreDbSha256

        if (manifestBytes == null) {
            AppLogger.w("BackupManager", "restoreBackup missing manifest.json")
            return@withContext RestoreResult(
                success = false,
                errorMessage = "Invalid .omnibk backup file: manifest.json missing"
            )
        }

        val manifest = json.decodeFromString<OmniBackupManifest>(String(manifestBytes, StandardCharsets.UTF_8))
        manifestBytes = null

        val dbFileToRestore = tempRestoreDbFile
        val wantsDbRestore = options.includeLibrary || options.includeSubEntries
        if (wantsDbRestore && restoreMode == BackupRestoreMode.REPLACE && (dbFileToRestore == null || !dbFileToRestore.exists())) {
            return@withContext RestoreResult(
                success = false,
                errorMessage = "Full Replace aborted: database_dump.json is missing from the backup archive"
            )
        }
        if (dbFileToRestore != null && dbFileToRestore.exists() && wantsDbRestore) {
            if (dbFileToRestore.length() < 10L) {
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Restore aborted: backup database dump is empty or truncated"
                )
            }
            val calculatedChecksum = restoreDbSha256.orEmpty()
            if (manifest.databaseChecksumSha256.isNotBlank() && manifest.databaseChecksumSha256 != calculatedChecksum) {
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Integrity check failed: database checksum does not match manifest"
                )
            }
            if (restoreMode == BackupRestoreMode.REPLACE && manifest.databaseChecksumSha256.isBlank()) {
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Full Replace requires a verified backup checksum — use Merge mode or create a new backup first"
                )
            }
        }

        // Validate encrypted credentials password BEFORE mutating Room DB or live artwork/sidecar files.
        val prevalidatedV2Credentials = prevalidateRestoredCredentialsImpl(
            options = options,
            tokensBytes = tokensBytes,
            credentialsPassword = credentialsPassword
        )

        var summary = BackupDbRestoreSummary(0, 0, 0, 0, emptyMap())
        var hasRestoredDb = false
        val pendingRelinks = ArrayList<PendingEpubRelinkEntry>()

        if (dbFileToRestore != null && dbFileToRestore.exists() && wantsDbRestore) {
            onProgress?.invoke("Verifying backup contents…", 0.50f)
            val dumpPresence = try {
                prescanBackupDumpImpl(dbFileToRestore, json)
            } catch (e: Exception) {
                return@withContext RestoreResult(
                    success = false,
                    errorMessage = "Restore aborted: ${e.message ?: "backup database dump is corrupted or truncated"}"
                )
            }
            if (restoreMode == BackupRestoreMode.REPLACE) {
                val validationError = validateReplaceRestorePrecondition(
                    dbDumpExists = true,
                    dbDumpSizeBytes = dbFileToRestore.length(),
                    expectedChecksumSha256 = manifest.databaseChecksumSha256,
                    actualChecksumSha256 = restoreDbSha256.orEmpty(),
                    manifestMediaCount = manifest.mediaCount,
                    manifestCategoryCount = manifest.categoryCount,
                    parsedMediaCount = dumpPresence.parsedMediaCount,
                    parsedCategoryCount = dumpPresence.parsedCategoryCount
                )
                if (validationError != null) {
                    return@withContext RestoreResult(success = false, errorMessage = validationError)
                }
            }
            onProgress?.invoke("Restoring database…", 0.55f)
            hasRestoredDb = true
            summary = restoreDatabaseDumpTransactionImpl(
                context = context,
                database = database,
                json = json,
                dbFileToRestore = dbFileToRestore,
                dumpPresence = dumpPresence,
                options = options,
                restoreMode = restoreMode,
                stagedFilesDir = stagedFilesDir,
                readerNoteImagesDir = archive.readerNoteImagesDir,
                pendingRelinks = pendingRelinks
            )
        }

        // Commit staged artwork & sidecar files only after validation and Room transaction succeed.
        val (restoredArtworkCount, restoredCustomArtworkByArchiveName) = commitStagedRestoreFilesImpl(
            stagedDir = stagedFilesDir,
            restoreMode = restoreMode,
            customDir = archive.customDir,
            epubCoverDir = archive.epubCoverDir,
            audiobookCoverDir = archive.audiobookCoverDir,
            readerNoteImagesDir = archive.readerNoteImagesDir,
            cacheDir = archive.cacheDir,
            filesDir = context.filesDir
        )

        if (options.includeLibrary && hasRestoredDb) {
            restoreRemapLocalArtworkImpl(
                database = database,
                backupToTargetMediaIds = summary.backupToTargetMediaIds,
                restoredCustomArtworkByArchiveName = restoredCustomArtworkByArchiveName,
                restoreMode = restoreMode,
                customDir = archive.customDir,
                epubCoverDir = archive.epubCoverDir,
                audiobookCoverDir = archive.audiobookCoverDir
            )
        }

        coverCache.refreshIndex()
        com.omnitrack.app.data.artwork.ArtworkModelResolver.invalidateLocalPathCache(null)

        if (hasRestoredDb) {
            restorePendingRelinkImpl(
                context = context,
                database = database,
                pendingRelinks = pendingRelinks,
                restoreMode = restoreMode
            )
            runCatching {
                com.omnitrack.app.data.localbooks.LocalEpubLinkHealer.healAllMissingLinks(
                    context = context,
                    database = database
                )
            }
        }

        val (restoredSettings, restoredCredentials) = restorePrefsAndCredentialsImpl(
            context = context,
            options = options,
            restoreMode = restoreMode,
            prefsBytes = prefsBytes,
            tokensBytes = tokensBytes,
            credentialsPassword = credentialsPassword,
            prevalidatedV2Credentials = prevalidatedV2Credentials
        )

        AppLogger.i(
            "BackupManager",
            "restoreBackup completed: items=${summary.mediaCount} cats=${summary.categoryCount} eps=${summary.episodeCount} comics=${summary.comicCount} settings=$restoredSettings creds=$restoredCredentials art=$restoredArtworkCount skippedCustomArt=${archive.skippedCorruptCustomArtworkCount} skippedCachedArt=${archive.skippedCorruptCachedArtworkCount}"
        )
        RestoreResult(
            success = true,
            mediaCount = summary.mediaCount,
            categoryCount = summary.categoryCount,
            episodeProgressCount = summary.episodeCount,
            comicIssueCount = summary.comicCount,
            restoredSettings = restoredSettings,
            restoredCredentials = restoredCredentials,
            restoredArtworkCount = restoredArtworkCount,
            skippedCorruptCustomArtworkCount = archive.skippedCorruptCustomArtworkCount,
            skippedCorruptCachedArtworkCount = archive.skippedCorruptCachedArtworkCount
        )
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        val userMsg = (e as? BackupArchiveCorruptException)?.userMessage
            ?: e.message
            ?: "Failed to restore .omnibk backup"
        AppLogger.e("BackupManager", "restoreBackup failed: ${e.javaClass.simpleName}")
        RestoreResult(
            success = false,
            errorMessage = userMsg
        )
    } finally {
        BackgroundWorkGate.isBackupActive = false
        runCatching { tempRestoreDbFile?.delete() }
        runCatching { stagedFilesDir?.deleteRecursively() }
    }
}
