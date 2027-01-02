package com.omnitrack.app.data.reader.tts

import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class VmTtsApiException(
    val code: String,
    val userMessage: String,
    val httpStatus: Int? = null,
    val retryable: Boolean = false,
    cause: Throwable? = null
) : Exception(userMessage, cause)

/**
 * Authenticated HTTPS-only client for the user's self-hosted Remote VM TTS worker.
 * Never hardcodes any server URL, never logs bearer tokens or configured URLs, and supports
 * stale-socket reconnect recovery and resumable Range downloads with exact SHA-256 verification.
 */
class VmTtsClient(
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun requireHttpsBase(baseUrl: String): String {
        val norm = VmTtsPayloadBuilder.normalizeBaseUrl(baseUrl)
        VmTtsPayloadBuilder.validateWorkerBaseUrl(norm)?.let { msg ->
            throw VmTtsApiException("VALIDATION_FAILED", msg)
        }
        return norm
    }

    private fun requireToken(token: String): String {
        val clean = token.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
        if (clean.isBlank()) {
            throw VmTtsApiException("UNAUTHORIZED", "Enter your VM worker device token in Settings.")
        }
        return clean
    }

    private fun parseError(httpStatus: Int, bodyText: String): VmTtsApiException {
        val parsed = runCatching { json.decodeFromString<VmTtsErrorEnvelope>(bodyText) }.getOrNull()
        val code = parsed?.error?.code ?: when (httpStatus) {
            401 -> "UNAUTHORIZED"
            403 -> "FORBIDDEN"
            404 -> "JOB_NOT_FOUND"
            409 -> "CONFLICT"
            429 -> "PROVIDER_RATE_LIMITED"
            507 -> "STORAGE_QUOTA_EXCEEDED"
            else -> "INTERNAL_ERROR"
        }
        val msg = parsed?.error?.message?.takeIf { it.isNotBlank() } ?: when (httpStatus) {
            401 -> "VM device token rejected. Check your token in VM Worker Settings."
            429 -> "Too many requests to VM worker. Wait a moment and try again."
            507 -> "VM TTS storage quota is full."
            else -> "VM worker returned error ($httpStatus)."
        }
        return VmTtsApiException(
            code = code,
            userMessage = msg,
            httpStatus = httpStatus,
            retryable = parsed?.error?.retryable ?: (httpStatus >= 500 || httpStatus == 429)
        )
    }

    private suspend inline fun <reified T> executeJson(
        baseUrl: String,
        token: String,
        method: String,
        path: String,
        bodyJson: String? = null,
        idempotencyKey: String? = null
    ): T = withContext(Dispatchers.IO) {
        val cleanBase = requireHttpsBase(baseUrl)
        val cleanToken = requireToken(token)
        val reqBuilder = Request.Builder()
            .url("$cleanBase$path")
            .header("Authorization", "Bearer $cleanToken")
            .header("Accept", "application/json")
        if (!idempotencyKey.isNullOrBlank()) {
            reqBuilder.header("Idempotency-Key", idempotencyKey)
        }
        val mediaType = JSON_MEDIA_TYPE
        when (method) {
            "GET" -> reqBuilder.get()
            "DELETE" -> reqBuilder.delete()
            "POST" -> reqBuilder.post((bodyJson ?: "{}").toRequestBody(mediaType))
            "PATCH" -> reqBuilder.patch((bodyJson ?: "{}").toRequestBody(mediaType))
            else -> error("Unsupported HTTP method $method")
        }
        val req = reqBuilder.build()
        val canRetryTransport = method == "GET" || !idempotencyKey.isNullOrBlank() || path == "/api/v1/estimates"
        var attempt = 0
        val resp = run {
            while (true) {
                try {
                    return@run httpClient.newCall(req).execute()
                } catch (err: Throwable) {
                    com.omnitrack.app.util.AppLogger.w(
                        "VmTtsClient",
                        "Transport error on $method $path attempt=$attempt type=${err.javaClass.simpleName}"
                    )
                    // Backgrounding / tailnet DERP transitions often leave a stale pooled socket.
                    // Evict pooled sockets and perform one clean reconnect on safe requests.
                    runCatching { httpClient.connectionPool.evictAll() }
                    if (canRetryTransport && attempt == 0) {
                        attempt++
                        kotlinx.coroutines.delay(350L)
                        continue
                    }
                    throw VmTtsApiException(
                        code = "PROVIDER_UNAVAILABLE",
                        userMessage = "Could not reach VM worker right now. Active jobs keep running on the VM — tap Refresh to reconnect.",
                        retryable = true,
                        cause = err
                    )
                }
            }
            error("unreachable")
        }
        resp.use { r ->
            val raw = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                throw parseError(r.code, raw)
            }
            json.decodeFromString<T>(raw)
        }
    }

    suspend fun getHealth(baseUrl: String, token: String): VmTtsHealthResponse =
        executeJson(baseUrl, token, "GET", "/api/v1/health")

    suspend fun getConfig(baseUrl: String, token: String): VmTtsWorkerRuntimeConfig =
        executeJson(baseUrl, token, "GET", "/api/v1/config")

    suspend fun patchConfig(
        baseUrl: String,
        token: String,
        config: VmTtsWorkerRuntimeConfig
    ): VmTtsWorkerRuntimeConfig =
        executeJson(baseUrl, token, "PATCH", "/api/v1/config", json.encodeToString(config))

    suspend fun estimate(
        baseUrl: String,
        token: String,
        engine: VmTtsEngine,
        cacheKeys: List<String>
    ): VmTtsEstimateResponse {
        if (cacheKeys.size <= 5000) {
            return executeJson(
                baseUrl = baseUrl,
                token = token,
                method = "POST",
                path = "/api/v1/estimates",
                bodyJson = json.encodeToString(VmTtsEstimateRequest(engine.wireValue, cacheKeys))
            )
        }
        val available = LinkedHashSet<String>()
        val missing = LinkedHashSet<String>()
        var latestStorage = VmTtsStorageSnapshot()
        for (slice in cacheKeys.chunked(5000)) {
            val part = executeJson<VmTtsEstimateResponse>(
                baseUrl = baseUrl,
                token = token,
                method = "POST",
                path = "/api/v1/estimates",
                bodyJson = json.encodeToString(VmTtsEstimateRequest(engine.wireValue, slice))
            )
            available.addAll(part.availableCacheKeys)
            missing.addAll(part.missingCacheKeys)
            latestStorage = part.storage
        }
        return VmTtsEstimateResponse(
            engine = engine.wireValue,
            availableCacheKeys = available.toList(),
            missingCacheKeys = missing.toList(),
            storage = latestStorage
        )
    }

    suspend fun createBatch(
        baseUrl: String,
        token: String,
        request: VmTtsCreateBatchRequest,
        idempotencyKey: String = VmTtsPayloadBuilder.newIdempotencyKey()
    ): VmTtsBatchSummary {
        // Automatically slice any huge book (>100 chapters) into smaller parts so no single
        // HTTP POST body ever exceeds the VM server's request size limit.
        val expandedBooks = request.books.flatMap { book ->
            if (book.chapters.size <= 100) {
                listOf(book)
            } else {
                val slices = book.chapters.chunked(100)
                slices.mapIndexed { idx, sliceChapters ->
                    val firstTitle = sliceChapters.firstOrNull()?.chapterTitle?.take(24).orEmpty()
                    val lastTitle = sliceChapters.lastOrNull()?.chapterTitle?.take(24).orEmpty()
                    val partLabel = "Part ${idx + 1}/${slices.size} ($firstTitle – $lastTitle)"
                    book.copy(scopeLabel = partLabel, chapters = sliceChapters)
                }
            }
        }
        val effectiveRequest = if (expandedBooks.size == request.books.size) {
            request
        } else {
            request.copy(books = expandedBooks)
        }
        // For large multi-book queues (>1 book or sliced huge book), upload parts one by one
        // into a draft batch then start atomically so big payloads never time out on mobile links.
        if (effectiveRequest.books.size <= 1) {
            return executeJson(
                baseUrl = baseUrl,
                token = token,
                method = "POST",
                path = "/api/v1/batches",
                bodyJson = json.encodeToString(effectiveRequest),
                idempotencyKey = idempotencyKey
            )
        }
        val draftReq = effectiveRequest.copy(draft = true, books = listOf(effectiveRequest.books.first()))
        val created = executeJson<VmTtsBatchSummary>(
            baseUrl = baseUrl,
            token = token,
            method = "POST",
            path = "/api/v1/batches",
            bodyJson = json.encodeToString(draftReq),
            idempotencyKey = idempotencyKey
        )
        for (idx in 1 until effectiveRequest.books.size) {
            executeJson<VmTtsBatchSummary>(
                baseUrl = baseUrl,
                token = token,
                method = "POST",
                path = "/api/v1/batches/${created.batchId}/books",
                bodyJson = json.encodeToString(effectiveRequest.books[idx])
            )
        }
        val startBody = """{"confirmation":${json.encodeToString(effectiveRequest.confirmation)}}"""
        return executeJson(
            baseUrl = baseUrl,
            token = token,
            method = "POST",
            path = "/api/v1/batches/${created.batchId}/start",
            bodyJson = startBody
        )
    }

    suspend fun listBatches(baseUrl: String, token: String): VmTtsBatchListResponse =
        executeJson(baseUrl, token, "GET", "/api/v1/batches")

    suspend fun controlBatch(baseUrl: String, token: String, batchId: String, action: String): VmTtsBatchSummary =
        executeJson(baseUrl, token, "POST", "/api/v1/batches/$batchId/$action")

    suspend fun controlJob(baseUrl: String, token: String, jobId: String, action: String): VmTtsBookJobSummary =
        executeJson(baseUrl, token, "POST", "/api/v1/jobs/$jobId/$action")

    suspend fun changeJobPriority(
        baseUrl: String,
        token: String,
        jobId: String,
        direction: String
    ): VmTtsBookJobSummary = executeJson(
        baseUrl = baseUrl,
        token = token,
        method = "POST",
        path = "/api/v1/jobs/$jobId/priority",
        bodyJson = json.encodeToString(VmTtsPriorityRequest(direction))
    )

    suspend fun getJobManifest(baseUrl: String, token: String, jobId: String): VmTtsManifestResponse =
        executeJson(baseUrl, token, "GET", "/api/v1/jobs/$jobId/manifest")

    suspend fun markImported(
        baseUrl: String,
        token: String,
        jobId: String,
        cacheKeys: List<String>
    ): VmTtsBookJobSummary = executeJson(
        baseUrl = baseUrl,
        token = token,
        method = "POST",
        path = "/api/v1/jobs/$jobId/imported",
        bodyJson = json.encodeToString(VmTtsMarkImportedRequest(cacheKeys))
    )

    suspend fun deleteJobVmAudio(baseUrl: String, token: String, jobId: String): VmTtsCleanupResponse =
        executeJson(baseUrl, token, "DELETE", "/api/v1/jobs/$jobId/audio")

    suspend fun runCleanup(baseUrl: String, token: String): VmTtsCleanupResponse =
        executeJson(baseUrl, token, "POST", "/api/v1/maintenance/cleanup")

    /**
     * Downloads an audio object into [partFile] using HTTP Range resume when [partFile] already has
     * partial bytes, then verifies exact byte length and SHA-256 before returning the verified bytes.
     * Deletes [partFile] on hash/length mismatch so corrupt data can never enter phone cache.
     */
    suspend fun downloadAudioObjectResumable(
        baseUrl: String,
        token: String,
        audioObjectId: String,
        expectedBytes: Long,
        expectedSha256: String,
        partFile: File
    ): ByteArray = withContext(Dispatchers.IO) {
        val cleanBase = requireHttpsBase(baseUrl)
        val cleanToken = requireToken(token)
        partFile.parentFile?.mkdirs()
        val existingLen = if (partFile.isFile) partFile.length() else 0L
        val resumeFrom = if (existingLen in 1L until expectedBytes) existingLen else {
            if (partFile.exists() && existingLen != expectedBytes) partFile.delete()
            0L
        }

        if (existingLen != expectedBytes) {
            val reqBuilder = Request.Builder()
                .url("$cleanBase/api/v1/audio/$audioObjectId")
                .header("Authorization", "Bearer $cleanToken")
            if (resumeFrom > 0L) {
                reqBuilder.header("Range", "bytes=$resumeFrom-")
            }
            val resp = runCatching { httpClient.newCall(reqBuilder.build()).execute() }.getOrElse { err ->
                throw VmTtsApiException("PROVIDER_UNAVAILABLE", "Download interrupted.", retryable = true, cause = err)
            }
            resp.use { r ->
                if (r.code != 200 && r.code != 206) {
                    throw parseError(r.code, r.body?.string().orEmpty())
                }
                val append = r.code == 206 && resumeFrom > 0L
                val stream = r.body?.byteStream()
                    ?: throw VmTtsApiException("INTERNAL_ERROR", "Empty download stream.")
                FileOutputStream(partFile, append).use { fos ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = stream.read(buf)
                        if (read < 0) break
                        fos.write(buf, 0, read)
                    }
                    fos.flush()
                }
            }
        }

        val bytes = partFile.readBytes()
        if (bytes.size.toLong() != expectedBytes) {
            partFile.delete()
            throw VmTtsApiException(
                "VALIDATION_FAILED",
                "Downloaded size mismatch (${bytes.size} vs $expectedBytes) — discarded.",
                retryable = true
            )
        }
        val actualHash = VmTtsPayloadBuilder.sha256Hex(bytes)
        if (!actualHash.equals(expectedSha256.trim(), ignoreCase = true)) {
            partFile.delete()
            throw VmTtsApiException(
                "VALIDATION_FAILED",
                "Downloaded audio failed SHA-256 verification — discarded.",
                retryable = true
            )
        }
        partFile.delete()
        bytes
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
