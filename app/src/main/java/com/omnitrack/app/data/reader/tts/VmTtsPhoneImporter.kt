package com.omnitrack.app.data.reader.tts

import java.io.File
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class VmPackedModalChunkDto(
    val index: Int = -1,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    @SerialName("audio_b64") val audioB64: String = ""
)

@Serializable
private data class VmPackedModalWindowPayload(
    val version: Int = 1,
    val chunks: List<VmPackedModalChunkDto> = emptyList()
)

data class VmJobImportOutcome(
    val importedCount: Int = 0,
    val alreadyCachedCount: Int = 0,
    val failedCount: Int = 0,
    val bytesImported: Long = 0L,
    val errorMessage: String? = null
)

/**
 * Atomically imports verified VM-generated Fish & Modal audio objects into OmniTrack's existing
 * disk caches and metadata index so imported audio behaves identically to phone-generated audio.
 */
class VmTtsPhoneImporter(
    private val cacheManager: TtsCacheManager,
    private val tempDir: File,
    private val decodeFishDurationMs: (bytes: ByteArray, format: String, fallbackMs: Long) -> Long =
        { _, _, fallback -> fallback.coerceAtLeast(500L) },
    private val availablePhoneBytesProvider: () -> Long = { tempDir.usableSpace }
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun decodePackedModalWindow(rawBytes: ByteArray): List<ModalValidatedChunk> {
        val payload = runCatching {
            json.decodeFromString<VmPackedModalWindowPayload>(String(rawBytes, Charsets.UTF_8))
        }.getOrElse { err ->
            throw VmTtsApiException("VALIDATION_FAILED", "Corrupt Modal window payload.", cause = err)
        }
        if (payload.version != 1 || payload.chunks.isEmpty()) {
            throw VmTtsApiException("VALIDATION_FAILED", "Empty or unsupported Modal window payload.")
        }
        val ordered = arrayOfNulls<ModalValidatedChunk>(payload.chunks.size)
        for (dto in payload.chunks) {
            if (dto.index !in ordered.indices || ordered[dto.index] != null) {
                throw VmTtsApiException("VALIDATION_FAILED", "Invalid Modal chunk index during phone import.")
            }
            if (dto.audioB64.isBlank()) {
                ordered[dto.index] = ModalValidatedChunk(dto.index, 0L, ByteArray(0))
                continue
            }
            if (dto.durationMs <= 0L) {
                throw VmTtsApiException("VALIDATION_FAILED", "Invalid Modal chunk duration during phone import.")
            }
            val decoded = runCatching { Base64.getDecoder().decode(dto.audioB64) }.getOrElse { err ->
                throw VmTtsApiException("VALIDATION_FAILED", "Invalid base64 in Modal window.", cause = err)
            }
            if (!ModalTtsProtocol.isOggHeader(decoded)) {
                throw VmTtsApiException("VALIDATION_FAILED", "Non-OGG audio in Modal window — refused.")
            }
            ordered[dto.index] = ModalValidatedChunk(dto.index, dto.durationMs, decoded)
        }
        return ordered.map { it ?: throw VmTtsApiException("VALIDATION_FAILED", "Incomplete Modal window.") }
    }

    /**
     * Imports a single verified byte payload into the matching phone disk cache + metadata index.
     * Throws [VmTtsApiException] on any format, duration, or write failure without polluting cache.
     */
    fun importVerifiedItem(
        manifest: VmTtsManifestResponse,
        item: VmTtsManifestItem,
        rawBytes: ByteArray
    ): Long {
        if (manifest.bookId.isBlank() || manifest.bookTitle.isBlank()) {
            throw VmTtsApiException("VALIDATION_FAILED", "Missing book metadata — refusing silent Unknown import.")
        }
        val engine = VmTtsEngine.fromWire(manifest.engine)
            ?: throw VmTtsApiException("VALIDATION_FAILED", "Unsupported engine in manifest.")
        val safeVoice = FishPregenEstimator.sanitizeVoiceDisplay(
            rawDisplay = manifest.voiceDisplay,
            rawReferenceId = manifest.voiceDisplay.takeIf { FishPregenEstimator.looksLikeRawVoiceId(it) }
        )
        val ctx = TtsPlaybackContext(
            bookId = manifest.bookId,
            bookTitle = manifest.bookTitle,
            chapterId = item.chapterId,
            chapterIndex = item.chapterIndex,
            chapterTitle = item.chapterTitle.ifBlank { "Chapter ${item.chapterIndex + 1}" }
        )
        val pinned = manifest.pinCompletedAudio

        return when (engine) {
            VmTtsEngine.FISH_API -> {
                val fmt = FishApiProtocol.normalizeFormat(item.format)
                if (!FishApiProtocol.isValidContainer(rawBytes, fmt)) {
                    throw VmTtsApiException("VALIDATION_FAILED", "Invalid Fish audio container — refused.")
                }
                val durMs = decodeFishDurationMs(rawBytes, fmt, item.durationMs)
                val writtenBytes = cacheManager.fishApiCache.put(
                    key = item.cacheKey,
                    chunk = FishCachedChunk(format = fmt, durationMs = durMs, audioBytes = rawBytes),
                    pinned = pinned
                )
                if (writtenBytes <= 0L) {
                    throw VmTtsApiException("STORAGE_QUOTA_EXCEEDED", "Could not write Fish audio to phone cache.")
                }
                cacheManager.index.recordWrite(
                    provider = TtsCacheProvider.FISH_API,
                    cacheKey = item.cacheKey,
                    playbackContext = ctx,
                    voice = safeVoice,
                    model = manifest.modelId.ifBlank { "s3-pro-free" },
                    settingsFingerprint = "vm_import",
                    settingsSummary = manifest.settingsSummary.ifBlank { fmt.uppercase() },
                    bytes = writtenBytes,
                    durationMs = durMs,
                    partIndex = item.partIndex,
                    totalParts = item.totalParts
                )
                if (pinned) {
                    cacheManager.setPinned(
                        listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.FISH_API.key, item.cacheKey)),
                        true
                    )
                }
                writtenBytes
            }
            VmTtsEngine.MODAL_FISH -> {
                val validated = decodePackedModalWindow(rawBytes)
                val totalDur = validated.sumOf { it.durationMs }.coerceAtLeast(item.durationMs)
                val writtenBytes = cacheManager.modalCache.put(
                    key = item.cacheKey,
                    validatedChunks = validated,
                    pinned = pinned
                )
                if (writtenBytes <= 0L) {
                    throw VmTtsApiException("STORAGE_QUOTA_EXCEEDED", "Could not write Modal window to phone cache.")
                }
                cacheManager.index.recordWrite(
                    provider = TtsCacheProvider.MODAL,
                    cacheKey = item.cacheKey,
                    playbackContext = ctx,
                    voice = safeVoice,
                    model = "s2-pro",
                    settingsFingerprint = "vm_import",
                    settingsSummary = manifest.settingsSummary.ifBlank { "Modal S2 Pro" },
                    bytes = writtenBytes,
                    durationMs = totalDur,
                    partIndex = item.partIndex,
                    totalParts = item.totalParts
                )
                if (pinned) {
                    cacheManager.setPinned(
                        listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.MODAL.key, item.cacheKey)),
                        true
                    )
                }
                writtenBytes
            }
        }
    }

    fun isItemAlreadyCachedOnPhone(engine: VmTtsEngine, item: VmTtsManifestItem): Boolean {
        return when (engine) {
            VmTtsEngine.FISH_API ->
                cacheManager.fishApiCache.peekMeta(item.cacheKey, FishApiProtocol.normalizeFormat(item.format)) != null
            VmTtsEngine.MODAL_FISH ->
                cacheManager.modalCache.isStoredInPinnedDir(item.cacheKey) ||
                    cacheManager.index.getRecordsByIds(
                        listOf(TtsCacheMetadataIndex.entryId(TtsCacheProvider.MODAL.key, item.cacheKey))
                    ).isNotEmpty()
        }
    }

    suspend fun downloadAndImportJob(
        client: VmTtsClient,
        baseUrl: String,
        token: String,
        jobId: String,
        onItemProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): VmJobImportOutcome = withContext(Dispatchers.IO) {
        val manifest = client.getJobManifest(baseUrl, token, jobId)
        val engine = VmTtsEngine.fromWire(manifest.engine)
            ?: return@withContext VmJobImportOutcome(failedCount = 1, errorMessage = "Unsupported engine in manifest.")
        val pendingItems = manifest.items.filterNot { it.imported }
        if (pendingItems.isEmpty()) {
            return@withContext VmJobImportOutcome(alreadyCachedCount = manifest.items.size)
        }

        // Phone storage precheck for pinned imports (keep >= 150 MiB safety headroom)
        val neededBytes = pendingItems.sumOf { it.bytes }
        val freeBytes = availablePhoneBytesProvider()
        if (manifest.pinCompletedAudio && freeBytes > 0L && freeBytes < neededBytes + MIN_PHONE_FREE_HEADROOM_BYTES) {
            return@withContext VmJobImportOutcome(
                errorMessage = "Not enough free phone storage for pinned import — audio stays ready on VM."
            )
        }

        var imported = 0
        var alreadyCached = 0
        var failed = 0
        var totalBytes = 0L
        var lastError: String? = null
        val newlyImportedKeys = ArrayList<String>(pendingItems.size)

        pendingItems.forEachIndexed { idx, item ->
            if (isItemAlreadyCachedOnPhone(engine, item)) {
                alreadyCached++
                newlyImportedKeys.add(item.cacheKey)
                onItemProgress(idx + 1, pendingItems.size)
                return@forEachIndexed
            }
            val partFile = File(tempDir, "${item.audioObjectId}.part")
            val res = runCatching {
                val raw = client.downloadAudioObjectResumable(
                    baseUrl = baseUrl,
                    token = token,
                    audioObjectId = item.audioObjectId,
                    expectedBytes = item.bytes,
                    expectedSha256 = item.sha256,
                    partFile = partFile
                )
                importVerifiedItem(manifest, item, raw)
            }
            res.onSuccess { written ->
                imported++
                totalBytes += written
                newlyImportedKeys.add(item.cacheKey)
            }.onFailure { err ->
                failed++
                lastError = err.message ?: "Import failed"
            }
            onItemProgress(idx + 1, pendingItems.size)
        }

        if (newlyImportedKeys.isNotEmpty()) {
            runCatching { client.markImported(baseUrl, token, jobId, newlyImportedKeys) }
        }
        VmJobImportOutcome(
            importedCount = imported,
            alreadyCachedCount = alreadyCached,
            failedCount = failed,
            bytesImported = totalBytes,
            errorMessage = lastError
        )
    }

    companion object {
        private const val MIN_PHONE_FREE_HEADROOM_BYTES = 150L * 1024L * 1024L
    }
}
