package com.omnitrack.app.data.backup

import android.content.Context
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.db.OmniTrackDatabase
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.sync.TrackerAccountVerifier
import com.omnitrack.app.data.sync.TrackerTokenManager
import kotlinx.coroutines.flow.first
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
/**
 * 100% Fidelity Full-App & Modular Backup + Atomic Restore Engine (.omnibk).
 * Bundles selected modules (Room database, sub-entries, DataStore preferences,
 * tracker tokens/API keys, custom artwork, cached covers) into a portable archive.
 */
object OmniBackupManager {

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = false
        encodeDefaults = true
    }

    internal fun normalizeZipEntryName(rawName: String): String =
        rawName.replace('\\', '/').trimStart('/').removePrefix("./")

    /**
     * Pure one-to-one target lookup for MERGE restores. Any target ID already present in
     * [claimedTargetIds] is excluded so distinct backup entries that share a title+author
     * never collapse onto the same target entry.
     */
    internal fun findMergeTargetMedia(
        source: MediaItemEntity,
        isLocalBook: Boolean,
        mappedEpubUri: String?,
        targetMediaForLookup: List<MediaItemEntity>,
        targetByLocalUri: Map<String, MediaItemEntity>,
        claimedTargetIds: Set<Long>
    ): MediaItemEntity? = findMergeTargetMediaImpl(
        source = source,
        isLocalBook = isLocalBook,
        mappedEpubUri = mappedEpubUri,
        targetMediaForLookup = targetMediaForLookup,
        targetByLocalUri = targetByLocalUri,
        claimedTargetIds = claimedTargetIds
    )

    /**
     * Reconciles pre-existing `local_epub_files` rows on MERGE: for any restored target media entry
     * that had mapped EPUBs in the backup, unpinned / non-manually-sorted extra rows previously
     * attached to that target (whose URI is absent from the backup entry's restored URIs) are
     * detached (`mediaId = null`) instead of unioning stale wrong volumes back in.
     */
    internal fun findEpubRowsToDetachOnMerge(
        existingTargetEpubs: List<LocalEpubFileEntity>,
        restoredMappedUrisByTargetMediaId: Map<Long, Set<String>>,
        allRestoredMappedUris: Set<String>
    ): List<LocalEpubFileEntity> = findEpubRowsToDetachOnMergeImpl(
        existingTargetEpubs = existingTargetEpubs,
        restoredMappedUrisByTargetMediaId = restoredMappedUrisByTargetMediaId,
        allRestoredMappedUris = allRestoredMappedUris
    )

    internal fun mergeMediaItemForRestore(
        existing: MediaItemEntity,
        incoming: MediaItemEntity,
        includeCustomArtwork: Boolean,
        mappedEpubUri: String?
    ): MediaItemEntity = mergeMediaItemForRestoreImpl(
        existing = existing,
        incoming = incoming,
        includeCustomArtwork = includeCustomArtwork,
        mappedEpubUri = mappedEpubUri
    )

    internal fun isSensitiveCredentialKey(key: String): Boolean {
        val k = key.lowercase(Locale.US)
        return k.startsWith("token_") ||
            k.startsWith("pkce_") ||
            k.startsWith("fanfic_cookie_") ||
            k.contains("tmdb_pending") ||
            k.contains("api_key") ||
            k.contains("access_key") ||
            k.contains("private_key") ||
            k.contains("client_secret") ||
            k.contains("client_id") ||
            k.contains("secret") ||
            k.contains("webhook") ||
            k.contains("telegram_bot") ||
            k.contains("telegram_chat") ||
            k.contains("bot_token") ||
            k.contains("cookie") ||
            k.contains("oauth") ||
            k.contains("bearer") ||
            k.contains("session_id") ||
            k.contains("refresh_token") ||
            k.contains("auth_token") ||
            k.contains("auth_header") ||
            k.contains("vm_tts") ||
            k.contains("vm_worker") ||
            k.contains("_password") ||
            k.contains("_username") ||
            k.contains("_credential") ||
            k.endsWith("_token")
    }

    suspend fun createBackup(
        context: Context,
        database: OmniTrackDatabase,
        coverCache: CoverCache,
        outputStream: OutputStream? = null,
        options: BackupModuleOptions = BackupModuleOptions(),
        credentialsPassword: String? = null,
        onProgress: ((label: String, progress: Float?) -> Unit)? = null
    ): BackupResult = createBackupImpl(
        context = context,
        database = database,
        coverCache = coverCache,
        outputStream = outputStream,
        options = options,
        credentialsPassword = credentialsPassword,
        onProgress = onProgress
    )

    suspend fun inspectBackup(
        inputStream: InputStream,
        sourceName: String? = null,
        fileSizeBytes: Long? = null
    ): BackupInspectionResult = inspectBackupImpl(
        inputStream = inputStream,
        sourceName = sourceName,
        fileSizeBytes = fileSizeBytes
    )

    suspend fun verifyBackupArchive(
        inputStream: InputStream,
        sourceName: String? = null,
        fileSizeBytes: Long? = null,
        onProgress: ((label: String, progress: Float?) -> Unit)? = null
    ): BackupArchiveIntegrityResult = OmniBackupArchiveVerifier.verifyStreamFull(
        inputStream = inputStream,
        sourceName = sourceName,
        fileSizeBytes = fileSizeBytes,
        onProgress = onProgress
    )

    suspend fun restoreBackup(
        context: Context,
        database: OmniTrackDatabase,
        coverCache: CoverCache,
        inputStream: InputStream,
        options: BackupModuleOptions = BackupModuleOptions(),
        restoreMode: BackupRestoreMode = BackupRestoreMode.MERGE,
        credentialsPassword: String? = null,
        onProgress: ((label: String, progress: Float?) -> Unit)? = null
    ): RestoreResult = restoreBackupImpl(
        context = context,
        database = database,
        coverCache = coverCache,
        inputStream = inputStream,
        options = options,
        restoreMode = restoreMode,
        credentialsPassword = credentialsPassword,
        onProgress = onProgress
    )

    internal suspend fun rehydrateCaches(context: Context) {
        val pm = PreferenceManager(context)
        PreferenceManager.cachedPreferredTitleLanguage = pm.preferredTitleLanguage.first()
        PreferenceManager.cachedVnSpoilerLevel = pm.vnSpoilerLevel.first()
        PreferenceManager.cachedVnNsfwFilterMode = pm.vnNsfwFilterMode.first()
        PreferenceManager.cachedShowHeroTitleLogos = pm.showHeroTitleLogos.first()
        PreferenceManager.cachedHeroClearLogos = pm.heroClearLogoCache.first()
        PreferenceManager.cachedTmdbApiKey = pm.tmdbApiKey.first()
        PreferenceManager.cachedSteamGridDbApiKey = pm.steamGridDbApiKey.first()
        PreferenceManager.cachedIgdbClientId = pm.igdbClientId.first()
        PreferenceManager.cachedIgdbClientSecret = pm.igdbClientSecret.first()
        PreferenceManager.cachedComicVineApiKey = pm.comicVineApiKey.first()
        PreferenceManager.cachedMetronUsername = pm.metronUsername.first()
        PreferenceManager.cachedMetronPassword = pm.metronPassword.first()
        PreferenceManager.cachedMdblistApiKey = pm.mdblistApiKey.first()
        PreferenceManager.cachedMdblistTrackerEnabled = pm.mdblistTrackerEnabled.first()
        PreferenceManager.cachedWatchProviderRegion = pm.watchProviderRegion.first()
        PreferenceManager.cachedCategoryAssignments = pm.categoryAssignments.first()
        PreferenceManager.cachedGroupGlobalDefaults = pm.groupGlobalDefaults.first()
        PreferenceManager.cachedPerGroupViewSettings = pm.perGroupViewSettings.first()

        TrackerAccountVerifier.customTraktClientId = pm.customTraktClientId.first()
        TrackerAccountVerifier.customTraktClientSecret = pm.customTraktClientSecret.first()
        TrackerAccountVerifier.customMalClientId = pm.customMalClientId.first()
        TrackerAccountVerifier.customSimklClientId = pm.customSimklClientId.first()
        TrackerAccountVerifier.customSimklClientSecret = pm.customSimklClientSecret.first()
        TrackerAccountVerifier.customMdblistClientId = pm.customMdblistClientId.first()

        val restoredTokens = TrackerTokenManager(context).tokens.first()
        TrackerTokenManager.cachedHardcoverToken = restoredTokens.hardcoverToken.orEmpty().trim()
        PreferenceManager.cachedMdblistAccessToken = restoredTokens.mdblistToken.orEmpty().trim()
    }

    internal fun isAlreadyCompressedMediaFile(file: File, assumeCompressedIfNoExt: Boolean): Boolean {
        val ext = file.extension.lowercase(Locale.US)
        if (ext.isEmpty()) return assumeCompressedIfNoExt
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "avif", "gif", "heic", "heif" -> true
            "json", "txt", "xml", "svg", "bmp", "csv", "html", "css" -> false
            else -> assumeCompressedIfNoExt
        }
    }

    internal fun writeZipEntry(zipOut: ZipOutputStream, name: String, data: ByteArray) {
        val entry = ZipEntry(name)
        zipOut.putNextEntry(entry)
        zipOut.write(data)
        zipOut.closeEntry()
    }

    internal fun sha256(input: String): String =
        sha256Bytes(input.toByteArray(StandardCharsets.UTF_8))

    private fun sha256Bytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(bytes)
        return hash.joinToString("") { "%02x".format(it) }
    }

}
