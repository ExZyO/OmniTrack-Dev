package com.omnitrack.app.data.localbooks

import android.content.Context
import android.net.Uri
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.preferences.LocalBooksSettings
import com.omnitrack.app.data.preferences.LocalEpubFolderConfig
import com.omnitrack.app.data.repository.MediaRepository
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EpubScanResult(
    val totalEpubs: Int,
    val newlyParsed: Int,
    val linkedEntries: Int,
    val createdEntries: Int,
    val detectedMoonFolderUri: String? = null
)

data class LocalEpubScanState(
    val isScanning: Boolean = false,
    val statusText: String? = null,
    val activeFolderId: String? = null
)

object LocalEpubScanner {

    internal const val STREAM_FALLBACK_MAX_BYTES = 64L * 1024L * 1024L
    internal const val PER_EPUB_TIMEOUT_MS = 12_000L

    internal val scannerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val _scanState = MutableStateFlow(LocalEpubScanState())
    val scanState: StateFlow<LocalEpubScanState> = _scanState.asStateFlow()
    // Atomic claim + generation guard for incremental scan: prevents double-tap race and
    // a cancelled scan's late catch clobbering a restarted scan's state.
    internal val newEntriesScanClaim = AtomicBoolean(false)
    internal val newEntriesScanGeneration = AtomicInteger(0)
    @Volatile
    internal var hasRunLegacyCoverUpgrade: Boolean = false
    @Volatile
    internal var hasRunStartupAutoScan: Boolean = false

    fun hasFolderReadPermission(context: Context, treeUriStr: String): Boolean =
        hasFolderReadPermissionImpl(context = context, treeUriStr = treeUriStr)

    /** GlobalSyncStatusManager task id for the incremental Library scan (cancellable). */
    const val NEW_ENTRIES_SCAN_TASK_ID = "local_import_new_entries"

    /**
     * Incremental scan: only EPUB files whose URI is not already known are parsed/linked/created.
     * Known files are never reparsed, relinked, updated, or deleted. Progress + result are
     * reported through GlobalSyncStatusManager (banner + toast) and [scanState].
     */
    fun startScanNewEntriesInBackground(
        context: Context,
        folders: List<LocalEpubFolderConfig>,
        settings: LocalBooksSettings,
        repository: MediaRepository,
        prefManager: com.omnitrack.app.data.preferences.PreferenceManager
    ) = startScanNewEntriesInBackgroundImpl(
        context = context,
        folders = folders,
        settings = settings,
        repository = repository,
        prefManager = prefManager
    )

    fun cancelScanNewEntries() = cancelScanNewEntriesImpl()

    fun startScanFoldersInBackground(
        context: Context,
        folders: List<LocalEpubFolderConfig>,
        settings: LocalBooksSettings,
        repository: MediaRepository,
        prefManager: com.omnitrack.app.data.preferences.PreferenceManager
    ) = startScanFoldersInBackgroundImpl(
        context = context,
        folders = folders,
        settings = settings,
        repository = repository,
        prefManager = prefManager
    )

    internal data class DiscoveredDoc(
        val documentId: String,
        val uri: Uri,
        val displayName: String,
        val lastModifiedMs: Long,
        val sizeBytes: Long
    )

    data class VolumeToken(
        val volumeNumber: Int?,
        val label: String,
        val sortKey: Float,
        val yearNumber: Int? = null
    )

    internal data class ParsedEpubMeta(
        val displayTitle: String,
        val seriesTitle: String,
        val author: String?,
        val volumeNumber: Int?,
        val volumeLabel: String?,
        val volumeSortKey: Float?,
        val synopsis: String?,
        val coverPath: String?,
        val chapterCount: Int? = null
    )

    suspend fun autoScanNewEpubsSilently(
        context: Context,
        folders: List<LocalEpubFolderConfig>,
        settings: LocalBooksSettings,
        repository: MediaRepository,
        prefManager: com.omnitrack.app.data.preferences.PreferenceManager
    ): Int = autoScanNewEpubsSilentlyImpl(
        context = context,
        folders = folders,
        settings = settings,
        repository = repository,
        prefManager = prefManager
    )

    suspend fun scanFolder(
        context: Context,
        folder: LocalEpubFolderConfig,
        settings: LocalBooksSettings,
        repository: MediaRepository,
        skipIfUnchanged: Boolean = false,
        newEntriesOnly: Boolean = false,
        onProgress: (String) -> Unit = {}
    ): EpubScanResult = scanFolderImpl(
        context = context,
        folder = folder,
        settings = settings,
        repository = repository,
        skipIfUnchanged = skipIfUnchanged,
        newEntriesOnly = newEntriesOnly,
        onProgress = onProgress
    )

    internal fun parseEpubFromUri(
        context: Context,
        uri: Uri,
        fileName: String,
        coverDir: File,
        fileSizeBytes: Long = 0L
    ): ParsedEpubMeta = parseEpubFromUriImpl(
        context = context,
        uri = uri,
        fileName = fileName,
        coverDir = coverDir,
        fileSizeBytes = fileSizeBytes
    )

    /**
     * Parses a single manually-picked EPUB file and binds it to [mediaId].
     */
    suspend fun parseManualEpubForMedia(
        context: Context,
        uri: Uri,
        mediaId: Long
    ): LocalEpubFileEntity? = parseManualEpubForMediaImpl(
        context = context,
        uri = uri,
        mediaId = mediaId
    )

    internal fun parseFilenameHeuristics(fileName: String): ParsedEpubMeta =
        parseFilenameHeuristicsImpl(fileName = fileName)

    fun extractVolumeToken(text: String): VolumeToken? = extractVolumeTokenImpl(text = text)

    fun extractVolumeNumber(text: String): Int? = extractVolumeNumberImpl(text = text)

    fun stripVolumeSuffix(text: String): String = stripVolumeSuffixImpl(text = text)

    fun normalizeMatchKey(raw: String): String = normalizeMatchKeyImpl(raw = raw)

    internal fun extractXmlTag(xml: String, tagName: String): String? =
        extractXmlTagImpl(xml = xml, tagName = tagName)

    internal fun readZipEntryText(zis: java.io.InputStream, maxBytes: Int): String =
        readZipEntryTextImpl(zis = zis, maxBytes = maxBytes)

    internal fun readZipEntryBytes(zis: java.io.InputStream, maxBytes: Int): ByteArray =
        readZipEntryBytesImpl(zis = zis, maxBytes = maxBytes)

    /**
     * Unlinks online metadata (AniList/MAL/Hardcover/OpenLibrary/etc.) from local EPUB entries
     * while preserving all linked EPUB files and reading progress.
     * Pass [targetMediaIds] = null to unlink all local EPUB entries in the library.
     */
    suspend fun unlinkOnlineMetadataForLocalEpubs(
        repository: MediaRepository,
        targetMediaIds: Set<Long>? = null
    ): Int = unlinkOnlineMetadataForLocalEpubsImpl(
        repository = repository,
        targetMediaIds = targetMediaIds
    )

    internal fun isImageEntryName(name: String): Boolean = isImageEntryNameImpl(name = name)

    internal fun resolveRelativeZipPath(baseDir: String?, rawHref: String): String =
        resolveRelativeZipPathImpl(baseDir = baseDir, rawHref = rawHref)

    internal fun findBestCoverZipEntry(
        zf: ZipFile,
        allEntries: List<java.util.zip.ZipEntry>,
        opfXml: String?,
        opfPath: String?
    ): java.util.zip.ZipEntry? = findBestCoverZipEntryImpl(
        zf = zf,
        allEntries = allEntries,
        opfXml = opfXml,
        opfPath = opfPath
    )

    internal fun extractCoverOnlyFromUri(
        context: Context,
        uri: Uri,
        coverDir: File
    ): String? = extractCoverOnlyFromUriImpl(
        context = context,
        uri = uri,
        coverDir = coverDir
    )

    /**
     * Quietly upgrades legacy low-res or missed local EPUB covers to full lossless quality
     * in the background without requiring a manual folder rescan.
     */
    suspend fun upgradeLegacyEpubCoversIfNeeded(
        context: Context,
        repository: MediaRepository
    ) = upgradeLegacyEpubCoversIfNeededImpl(
        context = context,
        repository = repository
    )

    internal fun saveScaledCover(bytes: ByteArray, key: String, coverDir: File): String? =
        saveScaledCoverImpl(bytes = bytes, key = key, coverDir = coverDir)
}
