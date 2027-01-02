package com.omnitrack.app.data.reader.tts

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Durable crash-safe JSON persistence for the Fish background pre-generation queue.
 *
 * Lives inside `filesDir/tts_pinned/` (already excluded from Android Auto Backup and D2D transfer):
 * - `fish_pregen_queue_v1.json` (+ `.bak` fallback): lightweight job list + preferences.
 * - `fish_pregen_payloads/<jobId>.json`: chunk texts & keys captured at enqueue time; deleted
 *   ONLY after a terminal/remove envelope persist succeeds.
 *
 * Crash safety:
 * - Writes `.tmp` + `fsync` + atomic `Files.move(..., REPLACE_EXISTING, ATOMIC_MOVE)`.
 * - Never deletes the destination before moving and never overwrites a healthy `.bak` with a corrupt primary.
 * - Rolls back in-memory state if disk persistence fails.
 */
internal class FishPregenQueueStore(
    private val baseDir: File,
    private val fsyncEnabled: Boolean = true
) {
    private val lock = Any()

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
    }

    private val queueFile: File get() = File(baseDir, QUEUE_FILE_NAME)
    private val queueBakFile: File get() = File(baseDir, "$QUEUE_FILE_NAME.bak")
    private val queueTmpFile: File get() = File(baseDir, "$QUEUE_FILE_NAME.tmp")
    private val payloadsDir: File get() = File(baseDir, PAYLOADS_DIR_NAME)

    private var loaded = false
    private var envelope = FishPregenQueueEnvelope()

    fun loadSnapshot(): FishPregenQueueEnvelope = synchronized(lock) {
        ensureLoadedLocked()
        envelope
    }

    /**
     * Called once after process startup. Transitions ALL active/pending runnable states
     * (`RUNNING`, `PAUSING`, and `QUEUED`) to `PAUSED` so no job can silently spend after
     * process death or reboot until the user explicitly taps Resume.
     */
    fun recoverAfterProcessRestart(nowMs: Long): FishPregenQueueEnvelope = synchronized(lock) {
        ensureLoadedLocked()
        var changed = false
        val recoveredJobs = envelope.jobs.map { job ->
            when (job.status) {
                FishPregenJobStatus.RUNNING,
                FishPregenJobStatus.QUEUED -> {
                    changed = true
                    job.copy(
                        status = FishPregenJobStatus.PAUSED,
                        statusDetail = "Paused after app restart — tap Resume to continue from cached progress",
                        updatedAtMs = nowMs
                    )
                }
                FishPregenJobStatus.PAUSING -> {
                    changed = true
                    job.copy(
                        status = FishPregenJobStatus.PAUSED,
                        statusDetail = "Paused",
                        updatedAtMs = nowMs
                    )
                }
                else -> job
            }
        }
        if (changed) {
            val prev = envelope
            envelope = envelope.copy(jobs = recoveredJobs)
            if (!persistEnvelopeLocked()) {
                envelope = prev
            }
        }
        pruneOrphanPayloadsLocked()
        envelope
    }

    fun saveJobWithPayload(job: FishPregenJobRecord, payload: FishPregenJobPayload): Boolean = synchronized(lock) {
        ensureLoadedLocked()
        if (!writePayloadLocked(payload)) return@synchronized false
        val prev = envelope
        envelope = envelope.copy(jobs = envelope.jobs.filterNot { it.jobId == job.jobId } + job)
        if (!persistEnvelopeLocked()) {
            envelope = prev
            deletePayloadLocked(job.jobId)
            return@synchronized false
        }
        true
    }

    /**
     * Atomically updates a job on disk. Rolls back in-memory state and returns `null` if
     * persistence fails; never deletes a terminal job's payload unless persistence succeeded.
     */
    fun updateJob(jobId: String, transform: (FishPregenJobRecord) -> FishPregenJobRecord): FishPregenJobRecord? =
        synchronized(lock) {
            ensureLoadedLocked()
            val idx = envelope.jobs.indexOfFirst { it.jobId == jobId }
            if (idx < 0) return@synchronized null
            val current = envelope.jobs[idx]
            val next = transform(current)
            if (next == current) return@synchronized next
            val prev = envelope
            val mutable = envelope.jobs.toMutableList()
            mutable[idx] = next
            envelope = envelope.copy(jobs = mutable)
            if (!persistEnvelopeLocked()) {
                envelope = prev
                return@synchronized null
            }
            if (next.status.isTerminal) {
                deletePayloadLocked(jobId)
            }
            next
        }

    fun removeJob(jobId: String): Boolean = synchronized(lock) {
        ensureLoadedLocked()
        val before = envelope.jobs.size
        val filtered = envelope.jobs.filterNot { it.jobId == jobId }
        if (filtered.size == before) return@synchronized false
        val prev = envelope
        envelope = envelope.copy(jobs = filtered)
        if (!persistEnvelopeLocked()) {
            envelope = prev
            return@synchronized false
        }
        deletePayloadLocked(jobId)
        true
    }

    fun updateDefaultOptions(options: FishPregenOptions): Boolean = synchronized(lock) {
        ensureLoadedLocked()
        if (envelope.defaultOptions == options) return@synchronized true
        val prev = envelope
        envelope = envelope.copy(defaultOptions = options)
        if (!persistEnvelopeLocked()) {
            envelope = prev
            return@synchronized false
        }
        true
    }

    fun setBatteryTipDismissed(dismissed: Boolean): Boolean = synchronized(lock) {
        ensureLoadedLocked()
        if (envelope.batteryTipDismissed == dismissed) return@synchronized true
        val prev = envelope
        envelope = envelope.copy(batteryTipDismissed = dismissed)
        if (!persistEnvelopeLocked()) {
            envelope = prev
            return@synchronized false
        }
        true
    }

    fun loadPayload(jobId: String): FishPregenJobPayload? = synchronized(lock) {
        val file = payloadFileFor(jobId)
        if (!file.exists()) return@synchronized null
        runCatching {
            json.decodeFromString<FishPregenJobPayload>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun deletePayload(jobId: String) = synchronized(lock) {
        deletePayloadLocked(jobId)
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val primary = decodeEnvelopeOrNull(queueFile)
        if (primary != null && primary.version == QUEUE_SCHEMA_VERSION) {
            envelope = primary
            return
        }
        val backup = decodeEnvelopeOrNull(queueBakFile)
        if (backup != null && backup.version == QUEUE_SCHEMA_VERSION) {
            envelope = backup
            // Restore primary WITHOUT copying the corrupt primary over the healthy .bak file.
            persistEnvelopeLocked(updateBackup = false)
            return
        }
        envelope = FishPregenQueueEnvelope()
    }

    private fun decodeEnvelopeOrNull(file: File): FishPregenQueueEnvelope? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            json.decodeFromString<FishPregenQueueEnvelope>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun persistEnvelopeLocked(updateBackup: Boolean = true): Boolean {
        return runCatching {
            baseDir.mkdirs()
            // Only a decodable, current-schema primary may become the backup: copying a
            // corrupt primary over a healthy .bak would destroy the fallback.
            val primaryDecodable = decodeEnvelopeOrNull(queueFile)
                ?.let { it.version == QUEUE_SCHEMA_VERSION } == true
            if (updateBackup && primaryDecodable && queueFile.exists() && queueFile.isFile && queueFile.length() > 0L) {
                val bakTmp = File(baseDir, "$QUEUE_FILE_NAME.bak.tmp")
                runCatching {
                    val existingBytes = queueFile.readBytes()
                    writeBytesAtomic(bakTmp, queueBakFile, existingBytes)
                }.onFailure { runCatching { bakTmp.delete() } }
            }
            val encoded = json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
            writeBytesAtomic(queueTmpFile, queueFile, encoded)
        }.getOrDefault(false)
    }

    private fun writePayloadLocked(payload: FishPregenJobPayload): Boolean {
        return runCatching {
            payloadsDir.mkdirs()
            val dst = payloadFileFor(payload.jobId)
            val tmp = File(payloadsDir, "${dst.name}.tmp")
            val encoded = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            writeBytesAtomic(tmp, dst, encoded)
        }.getOrDefault(false)
    }

    private fun deletePayloadLocked(jobId: String) {
        val dst = payloadFileFor(jobId)
        runCatching { dst.delete() }
        runCatching { File(payloadsDir, "${dst.name}.tmp").delete() }
    }

    private fun pruneOrphanPayloadsLocked() {
        if (!payloadsDir.exists()) return
        val liveIds = envelope.jobs
            .filterNot { it.status.isTerminal }
            .map { sanitizeId(it.jobId) }
            .toSet()
        payloadsDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val id = file.name.removeSuffix(".tmp").removeSuffix(".json")
            if (id !in liveIds) {
                runCatching { file.delete() }
            }
        }
    }

    private fun sanitizeId(jobId: String): String = jobId.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    private fun payloadFileFor(jobId: String): File = File(payloadsDir, "${sanitizeId(jobId)}.json")

    private fun writeBytesAtomic(tmp: File, dst: File, bytes: ByteArray): Boolean {
        if (dst.exists() && dst.isDirectory) return false
        if (tmp.exists() && tmp.isDirectory) return false
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                if (fsyncEnabled) runCatching { fos.fd.sync() }
            }
            val srcPath = tmp.toPath()
            val dstPath = dst.toPath()
            try {
                Files.move(
                    srcPath,
                    dstPath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: UnsupportedOperationException) {
                Files.move(srcPath, dstPath, StandardCopyOption.REPLACE_EXISTING)
            }
            return true
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            return false
        }
    }

    companion object {
        const val QUEUE_FILE_NAME = "fish_pregen_queue_v1.json"
        const val PAYLOADS_DIR_NAME = "fish_pregen_payloads"
        private const val QUEUE_SCHEMA_VERSION = 1
    }
}
