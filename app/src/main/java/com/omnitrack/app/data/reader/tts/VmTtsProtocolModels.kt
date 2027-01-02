package com.omnitrack.app.data.reader.tts

import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.Serializable

enum class VmTtsEngine(val wireValue: String, val label: String) {
    FISH_API("FISH_API", "Fish API"),
    MODAL_FISH("MODAL_FISH", "Modal");

    companion object {
        fun fromWire(raw: String?): VmTtsEngine? =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) }
    }
}

enum class VmTtsUnitKind(val wireValue: String) {
    FISH_CHUNK("FISH_CHUNK"),
    MODAL_WINDOW("MODAL_WINDOW")
}

enum class VmTtsDownloadMode(val wireValue: String, val label: String) {
    AUTO_WIFI("AUTO_WIFI", "Automatic on Wi-Fi"),
    AUTO_ALWAYS("AUTO_ALWAYS", "Automatic (Wi-Fi or mobile)"),
    MANUAL_ONLY("MANUAL_ONLY", "Manual download only");

    companion object {
        fun fromWire(raw: String?): VmTtsDownloadMode =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: AUTO_WIFI
    }
}

@Serializable
data class VmTtsStorageSnapshot(
    val usedBytes: Long = 0L,
    val quotaBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val fishUsedBytes: Long = 0L,
    val modalUsedBytes: Long = 0L
)

@Serializable
data class VmTtsEngineHealth(
    val configured: Boolean = false,
    val healthy: Boolean = false
)

@Serializable
data class VmTtsEnginesHealth(
    val fishApi: VmTtsEngineHealth = VmTtsEngineHealth(),
    val modalFish: VmTtsEngineHealth = VmTtsEngineHealth()
)

@Serializable
data class VmTtsQueueCounts(
    val queuedJobs: Int = 0,
    val runningJobs: Int = 0,
    val pausedJobs: Int = 0,
    val readyJobs: Int = 0
)

@Serializable
data class VmTtsWorkerRuntimeConfig(
    val globalQuotaBytes: Long = 20L * 1024L * 1024L * 1024L,
    val fishQuotaBytes: Long = 15L * 1024L * 1024L * 1024L,
    val modalQuotaBytes: Long = 15L * 1024L * 1024L * 1024L,
    val readyRetentionDays: Int = 14,
    val downloadedRetentionDays: Int = 7,
    val deleteTextOnTerminal: Boolean = true,
    val fishConcurrency: Int = 3,
    val modalConcurrency: Int = 1,
    val modalMaxWindowsPerJob: Int = 120,
    val modalMaxWindowsPerDay: Int = 300,
    val pauseOnRestart: Boolean = true
)

@Serializable
data class VmTtsHealthResponse(
    val ok: Boolean = false,
    val workerVersion: String = "",
    val modalServiceFingerprint: String = "",
    val activeFishWorkers: Int = 0,
    val activeModalWorkers: Int = 0,
    val effectiveFishConcurrency: Int = 0,
    val engines: VmTtsEnginesHealth = VmTtsEnginesHealth(),
    val storage: VmTtsStorageSnapshot = VmTtsStorageSnapshot(),
    val queue: VmTtsQueueCounts = VmTtsQueueCounts(),
    val config: VmTtsWorkerRuntimeConfig = VmTtsWorkerRuntimeConfig()
)

@Serializable
data class VmTtsEstimateRequest(
    val engine: String,
    val cacheKeys: List<String>
)

@Serializable
data class VmTtsEstimateResponse(
    val engine: String = "",
    val availableCacheKeys: List<String> = emptyList(),
    val missingCacheKeys: List<String> = emptyList(),
    val storage: VmTtsStorageSnapshot = VmTtsStorageSnapshot()
)

@Serializable
data class VmTtsDownloadOptions(
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false
)

@Serializable
data class VmTtsConfirmationPayload(
    val confirmedUncachedChunks: Int,
    val confirmedUncachedUtf8Bytes: Long = 0L,
    val confirmedEstimatedCostUsd: Double = 0.0,
    val confirmedAt: String = Instant.now().toString()
)

@Serializable
data class VmTtsSettingsSnapshotDto(
    val modelId: String = "",
    val referenceId: String = "",
    val voiceName: String = "",
    val format: String = "opus",
    val opusBitrate: Int = 32000,
    val mp3Bitrate: Int = 128,
    val bitrateKbps: Int = 32,
    val temperature: Float = 0.7f,
    val topP: Float = 0.8f,
    val chunkLength: Int = 200,
    val normalize: Boolean = true,
    val language: String = "",
    val latency: String = "balanced",
    val maxNewTokens: Int = 1024,
    val repetitionPenalty: Float = 1.2f,
    val minChunkLength: Int = 50,
    val conditionOnPreviousChunks: Boolean = true,
    val earlyStopThreshold: Float = 1.0f
)

@Serializable
data class VmTtsChunkSubmission(
    val partIndex: Int,
    val totalParts: Int,
    val unitKind: String,
    val cacheKey: String,
    val text: String = "",
    val batchTexts: List<String> = emptyList(),
    val textSha256: String,
    val alreadyCachedOnPhone: Boolean = false
)

@Serializable
data class VmTtsChapterSubmission(
    val chapterId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val chunks: List<VmTtsChunkSubmission>
)

@Serializable
data class VmTtsBookSubmission(
    val bookId: String,
    val bookTitle: String,
    val scopeLabel: String,
    val voiceDisplay: String,
    val settingsSnapshot: VmTtsSettingsSnapshotDto,
    val chapters: List<VmTtsChapterSubmission>
)

@Serializable
data class VmTtsCreateBatchRequest(
    val engine: String,
    val pinCompletedAudio: Boolean = true,
    val downloadOptions: VmTtsDownloadOptions = VmTtsDownloadOptions(),
    val confirmation: VmTtsConfirmationPayload,
    val draft: Boolean = false,
    val books: List<VmTtsBookSubmission>
)

@Serializable
data class VmTtsBookJobSummary(
    val jobId: String = "",
    val batchId: String? = null,
    val engine: String = "",
    val bookId: String = "",
    val bookTitle: String = "",
    val scopeLabel: String = "",
    val voiceDisplay: String = "",
    val status: String = "QUEUED",
    val priority: Int = 0,
    val totalChapters: Int = 0,
    val completedChapters: Int = 0,
    val totalChunks: Int = 0,
    val completedChunks: Int = 0,
    val skippedCachedChunks: Int = 0,
    val importedChunks: Int = 0,
    val failedChunks: Int = 0,
    val runningChunks: Int = 0,
    val confirmedUncachedChunks: Int = 0,
    val confirmedEstimatedCostUsd: Double = 0.0,
    val currentChapterTitle: String = "",
    val pinCompletedAudio: Boolean = true,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val downloadState: String = "WAITING",
    val vmAudioBytes: Long = 0L,
    val createdAt: String = "",
    val updatedAt: String = ""
)

@Serializable
data class VmTtsBatchSummary(
    val batchId: String = "",
    val engine: String = "",
    val status: String = "QUEUED",
    val totalBooks: Int = 0,
    val totalChapters: Int = 0,
    val totalChunks: Int = 0,
    val completedChunks: Int = 0,
    val cachedChunks: Int = 0,
    val failedChunks: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val pinCompletedAudio: Boolean = true,
    val createdAt: String = "",
    val updatedAt: String = "",
    val jobs: List<VmTtsBookJobSummary> = emptyList()
)

@Serializable
data class VmTtsBatchListResponse(
    val batches: List<VmTtsBatchSummary> = emptyList(),
    val storage: VmTtsStorageSnapshot = VmTtsStorageSnapshot()
)

@Serializable
data class VmTtsManifestItem(
    val cacheKey: String = "",
    val audioObjectId: String = "",
    val bytes: Long = 0L,
    val sha256: String = "",
    val contentType: String = "application/octet-stream",
    val chapterId: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val partIndex: Int = 0,
    val totalParts: Int = 1,
    val format: String = "opus",
    val durationMs: Long = 0L,
    val imported: Boolean = false
)

@Serializable
data class VmTtsManifestResponse(
    val jobId: String = "",
    val engine: String = "",
    val bookId: String = "",
    val bookTitle: String = "",
    val voiceDisplay: String = "",
    val modelId: String = "",
    val settingsSummary: String = "",
    val pinCompletedAudio: Boolean = true,
    val items: List<VmTtsManifestItem> = emptyList()
)

@Serializable
data class VmTtsMarkImportedRequest(
    val cacheKeys: List<String>
)

@Serializable
data class VmTtsPriorityRequest(
    val direction: String
)

@Serializable
data class VmTtsErrorBody(
    val code: String = "INTERNAL_ERROR",
    val message: String = "Request failed",
    val retryable: Boolean = false
)

@Serializable
data class VmTtsErrorEnvelope(
    val error: VmTtsErrorBody = VmTtsErrorBody()
)

@Serializable
data class VmTtsCleanupResponse(
    val deletedObjects: Int = 0,
    val freedBytes: Long = 0L,
    val storage: VmTtsStorageSnapshot = VmTtsStorageSnapshot()
)

/**
 * Pure JVM-testable payload builder, URL validator, and SHA-256 helper bridging Android's
 * existing Fish & Modal chunk/window planners to the Remote VM worker without key drift.
 */
object VmTtsPayloadBuilder {

    fun validateWorkerBaseUrl(raw: String): String? =
        ModalTtsProtocol.validateUrl(raw, "VM Worker URL")

    fun normalizeBaseUrl(raw: String): String =
        ModalTtsProtocol.normalizeBaseUrl(raw)

    fun newIdempotencyKey(): String = UUID.randomUUID().toString()

    /**
     * One-way fingerprint matching the normalized URL hash inside [TtsModalDiskCache.buildWindowCacheKey].
     * Safe to compare with the VM health endpoint without exposing or logging raw Modal URLs.
     */
    fun modalServiceFingerprint(ttsUrl: String): String {
        val norm = ModalTtsProtocol.normalizeBaseUrl(ttsUrl).lowercase()
        if (norm.isBlank()) return ""
        return sha256Hex(norm)
    }

    fun sha256Hex(value: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun computeModalWindowTextHash(batchTexts: List<String>): String {
        val joined = batchTexts.mapIndexed { idx, txt -> "$idx:${txt.trim()}" }.joinToString("\n")
        return sha256Hex(joined)
    }

    fun buildFishBookSubmission(
        plan: FishPregenPreparedPlan,
        cachedOnPhoneKeys: Set<String> = emptySet()
    ): VmTtsBookSubmission {
        val p = plan.params
        val snapshot = VmTtsSettingsSnapshotDto(
            modelId = p.model.id,
            referenceId = p.referenceId.trim(),
            format = FishApiProtocol.normalizeFormat(p.format),
            opusBitrate = p.opusBitrate,
            mp3Bitrate = p.mp3Bitrate,
            temperature = p.temperature,
            topP = p.topP,
            chunkLength = p.chunkLength,
            normalize = p.normalize,
            language = FishApiProtocol.normalizeLanguage(p.language),
            latency = p.latency,
            maxNewTokens = p.maxNewTokens,
            repetitionPenalty = p.repetitionPenalty,
            minChunkLength = p.minChunkLength,
            conditionOnPreviousChunks = p.conditionOnPreviousChunks,
            earlyStopThreshold = p.earlyStopThreshold
        )
        val byChapter = plan.payloadChunks.groupBy { it.chapterIndex }
        val chapters = plan.chapters.map { ch ->
            val items = byChapter[ch.chapterIndex].orEmpty().map { chunk ->
                VmTtsChunkSubmission(
                    partIndex = chunk.partIndex,
                    totalParts = chunk.totalParts,
                    unitKind = VmTtsUnitKind.FISH_CHUNK.wireValue,
                    cacheKey = chunk.cacheKey,
                    text = chunk.text,
                    textSha256 = sha256Hex(chunk.text),
                    alreadyCachedOnPhone = chunk.cacheKey in cachedOnPhoneKeys
                )
            }
            VmTtsChapterSubmission(
                chapterId = ch.chapterId,
                chapterIndex = ch.chapterIndex,
                chapterTitle = ch.chapterTitle,
                chunks = items
            )
        }
        return VmTtsBookSubmission(
            bookId = plan.bookId,
            bookTitle = plan.bookTitle,
            scopeLabel = plan.scopeLabel,
            voiceDisplay = FishPregenEstimator.sanitizeVoiceDisplay(plan.voiceDisplay, p.referenceId),
            settingsSnapshot = snapshot,
            chapters = chapters
        )
    }

    fun buildModalBookSubmission(
        plan: ModalPregenPreparedPlan,
        cachedOnPhoneKeys: Set<String> = emptySet()
    ): VmTtsBookSubmission {
        val p = plan.params
        val snapshot = VmTtsSettingsSnapshotDto(
            modelId = "s2-pro",
            voiceName = p.voiceName.trim(),
            format = "opus",
            bitrateKbps = p.bitrateKbps,
            temperature = p.temperature,
            topP = p.topP,
            maxNewTokens = p.maxNewTokens
        )
        val byChapter = plan.payloadChunks.groupBy { it.chapterIndex }
        val chapters = plan.chapters.map { ch ->
            val items = byChapter[ch.chapterIndex].orEmpty().map { chunk ->
                val texts = chunk.batchTexts.ifEmpty { listOf(chunk.text) }
                VmTtsChunkSubmission(
                    partIndex = chunk.partIndex,
                    totalParts = chunk.totalParts,
                    unitKind = VmTtsUnitKind.MODAL_WINDOW.wireValue,
                    cacheKey = chunk.cacheKey,
                    text = "",
                    batchTexts = texts,
                    textSha256 = computeModalWindowTextHash(texts),
                    alreadyCachedOnPhone = chunk.cacheKey in cachedOnPhoneKeys
                )
            }
            VmTtsChapterSubmission(
                chapterId = ch.chapterId,
                chapterIndex = ch.chapterIndex,
                chapterTitle = ch.chapterTitle,
                chunks = items
            )
        }
        return VmTtsBookSubmission(
            bookId = plan.bookId,
            bookTitle = plan.bookTitle,
            scopeLabel = plan.scopeLabel,
            voiceDisplay = FishPregenEstimator.sanitizeVoiceDisplay(plan.voiceDisplay, null),
            settingsSnapshot = snapshot,
            chapters = chapters
        )
    }
}
