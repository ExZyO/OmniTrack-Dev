package com.omnitrack.app.data.reader.tts

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.omnitrack.app.util.AppLogger
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

data class FishSynthesisResponse(
    val audioBytes: ByteArray,
    val rateLimitLimit: Int? = null,
    val rateLimitCurrent: Int? = null
)

internal data class FishRateLimitHeaders(
    val limit: Int? = null,
    val current: Int? = null,
    val errorCode: String? = null,
    val retryAfterMs: Long? = null
)

private data class FishHttpRawResult(
    val body: ByteArray,
    val headers: FishRateLimitHeaders
)

/**
 * OkHttp client for Fish Audio hosted API (`https://api.fish.audio`).
 *
 * Spend-safety guarantees:
 * - Always sends an explicit validated `model` header (never allows silent fallback to paid `s3-pro`).
 * - `ttsClient` disables automatic OkHttp retries (`retryOnConnectionFailure(false)`) so a dropped
 *   POST that may have already been billed is never blindly re-sent.
 * - Immediately cancels the underlying OkHttp `Call` when the coroutine is cancelled.
 * - Exposes `ratelimit-limit-concurrency`, `ratelimit-current-concurrency`, `x-fish-error-code`,
 *   and `Retry-After` headers for adaptive concurrency control.
 * - Never logs API keys or Authorization headers.
 */
object FishApiClient {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private const val MAX_RETRY_AFTER_MS = 60_000L

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
    }

    private val voicesClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    // Voice create/update/delete: no automatic retries, so a dropped create is never duplicated.
    private val managementClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val ttsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS) // covers s3-pro-free queue + stream duration
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(210, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)    // NEVER auto-retry potentially billed POST
            .build()
    }

    internal fun parseRateLimitHeaders(
        limitHeader: String?,
        currentHeader: String?,
        errorCodeHeader: String?,
        retryAfterHeader: String?,
        nowMs: Long = System.currentTimeMillis()
    ): FishRateLimitHeaders {
        return FishRateLimitHeaders(
            limit = parsePositiveInt(limitHeader),
            current = parseNonNegativeInt(currentHeader),
            errorCode = errorCodeHeader?.trim()?.takeIf { it.isNotEmpty() }?.take(64),
            retryAfterMs = parseRetryAfterMs(retryAfterHeader, nowMs)
        )
    }

    private fun parsePositiveInt(raw: String?): Int? {
        val v = raw?.trim()?.toIntOrNull() ?: return null
        return v.takeIf { it > 0 }
    }

    private fun parseNonNegativeInt(raw: String?): Int? {
        val v = raw?.trim()?.toIntOrNull() ?: return null
        return v.takeIf { it >= 0 }
    }

    private fun parseRetryAfterMs(raw: String?, nowMs: Long): Long? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        trimmed.toDoubleOrNull()?.let { sec ->
            if (!sec.isFinite() || sec <= 0.0) return null
            return (sec * 1000.0).toLong().coerceIn(1L, MAX_RETRY_AFTER_MS)
        }
        val parsedDateMs = runCatching {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }.parse(trimmed)?.time
        }.getOrNull() ?: return null
        val delta = parsedDateMs - nowMs
        return delta.takeIf { it > 0L }?.coerceAtMost(MAX_RETRY_AFTER_MS)
    }

    suspend fun listWorkspaceVoices(apiKey: String): List<FishApiVoiceRecord> = withContext(Dispatchers.IO) {
        val cleanKey = validateKey(apiKey)
        val req = Request.Builder()
            .url("${FishApiProtocol.BASE_URL}/model?self=true&page_size=100&page_number=1")
            .get()
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .build()

        val result = executeCancellable(voicesClient, req, "listWorkspaceVoices")
        val bodyStr = String(result.body, Charsets.UTF_8)
        val parsed = runCatching { json.decodeFromString<FishApiModelListResponse>(bodyStr) }.getOrElse {
            throw FishApiException("Unexpected voice list response from Fish Audio.", cause = it)
        }
        parsed.items
            .filter { it.id.isNotBlank() && (it.type.isBlank() || it.type.equals("tts", ignoreCase = true)) }
            .map { dto ->
                FishApiVoiceRecord(
                    id = dto.id.trim(),
                    title = dto.title.trim().ifBlank { dto.id.trim() },
                    state = dto.state.trim().ifBlank { "unknown" },
                    visibility = dto.visibility.trim().ifBlank { "private" },
                    languages = dto.languages,
                    isManual = false,
                    description = dto.description.trim(),
                    tags = dto.tags
                )
            }
            .distinctBy { it.id }
            .sortedWith(
                compareBy<FishApiVoiceRecord> { it.state != "trained" }
                    .thenBy { it.title.lowercase() }
            )
    }

    /**
     * Creates a hosted voice via `POST /model` multipart (`type=tts`, `train_mode=fast`).
     * [transcript] is optional: when blank Fish runs ASR on the reference clip.
     * Public visibility is downgraded to private by the API; publishing uses the web flow.
     */
    suspend fun createVoice(
        context: Context,
        apiKey: String,
        title: String,
        description: String,
        tags: List<String>,
        visibility: String,
        transcript: String,
        audioUri: Uri
    ): FishApiVoiceRecord = withContext(Dispatchers.IO) {
        val cleanKey = validateKey(apiKey)
        FishApiProtocol.validateVoiceTitle(title)?.let { throw FishApiException(it) }
        val audioBytes = readBoundedAudioBytes(context, audioUri)
        if (audioBytes.isEmpty()) throw FishApiException("Selected audio file is empty.")
        val fileName = queryDisplayName(context, audioUri) ?: "reference.wav"
        val resolvedType = context.contentResolver.getType(audioUri)?.trim()?.lowercase()
        val mime = resolvedType
            ?.takeIf { it.startsWith("audio/") || it == "application/ogg" }
            ?.toMediaTypeOrNull()
            ?: mimeForFileName(fileName).toMediaType()
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("visibility", FishApiProtocol.normalizeVisibility(visibility))
            .addFormDataPart("type", "tts")
            .addFormDataPart("title", title.trim())
            .addFormDataPart("train_mode", "fast")
            .addFormDataPart("voices", fileName, audioBytes.toRequestBody(mime))
            .apply {
                if (description.isNotBlank()) {
                    addFormDataPart("description", description.trim().take(FishApiProtocol.MAX_VOICE_DESCRIPTION_LEN))
                }
                tags.take(FishApiProtocol.MAX_VOICE_TAGS).forEach { addFormDataPart("tags", it) }
                if (transcript.isNotBlank()) addFormDataPart("texts", transcript.trim())
            }
            .build()
        val req = Request.Builder()
            .url("${FishApiProtocol.BASE_URL}/model")
            .post(body)
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .build()
        val result = executeCancellable(managementClient, req, "createVoice")
        val dto = runCatching {
            json.decodeFromString<FishApiModelEntityDto>(String(result.body, Charsets.UTF_8))
        }.getOrElse { throw FishApiException("Unexpected response after creating voice.", cause = it) }
        if (dto.id.isBlank()) throw FishApiException("Fish Audio did not return a voice ID.")
        dto.toRecord()
    }

    /** Updates own workspace voice via `PATCH /model/{id}` (204, no body). */
    suspend fun updateVoice(
        apiKey: String,
        voiceId: String,
        title: String,
        description: String,
        tags: List<String>,
        visibility: String
    ) = withContext(Dispatchers.IO) {
        val cleanKey = validateKey(apiKey)
        FishApiProtocol.validateReferenceId(voiceId)?.let { throw FishApiException(it) }
        FishApiProtocol.validateVoiceTitle(title)?.let { throw FishApiException(it) }
        val payload = FishApiModelUpdateRequest(
            title = title.trim(),
            description = description.trim().take(FishApiProtocol.MAX_VOICE_DESCRIPTION_LEN),
            visibility = FishApiProtocol.normalizeVisibility(visibility),
            tags = tags.take(FishApiProtocol.MAX_VOICE_TAGS)
        )
        val req = Request.Builder()
            .url("${FishApiProtocol.BASE_URL}/model/${voiceId.trim()}")
            .patch(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .build()
        executeCancellable(managementClient, req, "updateVoice")
        Unit
    }

    /** Deletes own workspace voice via `DELETE /model/{id}` (204, no body). */
    suspend fun deleteVoice(apiKey: String, voiceId: String) = withContext(Dispatchers.IO) {
        val cleanKey = validateKey(apiKey)
        FishApiProtocol.validateReferenceId(voiceId)?.let { throw FishApiException(it) }
        val req = Request.Builder()
            .url("${FishApiProtocol.BASE_URL}/model/${voiceId.trim()}")
            .delete()
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .build()
        executeCancellable(managementClient, req, "deleteVoice")
        Unit
    }

    private fun FishApiModelEntityDto.toRecord(): FishApiVoiceRecord = FishApiVoiceRecord(
        id = id.trim(),
        title = title.trim().ifBlank { id.trim() },
        state = state.trim().ifBlank { "unknown" },
        visibility = visibility.trim().ifBlank { "private" },
        languages = languages,
        isManual = false,
        description = description.trim(),
        tags = tags
    )

    private fun readBoundedAudioBytes(context: Context, uri: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw FishApiException("Could not open the selected audio file.")
        return input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            val out = java.io.ByteArrayOutputStream()
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > FishApiProtocol.MAX_REFERENCE_AUDIO_BYTES) {
                    throw FishApiException("Reference audio is too large (maximum 20 MB). Use a shorter clip.")
                }
            }
            out.toByteArray()
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()

    private fun mimeForFileName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        else -> "audio/wav"
    }

    /**
     * Synthesizes one text chunk via `POST /v1/tts`, validates the returned audio container,
     * and returns audio bytes alongside Fish's concurrency rate-limit headers.
     */
    suspend fun synthesizeChunk(
        apiKey: String,
        text: String,
        params: FishRequestParams
    ): FishSynthesisResponse = withContext(Dispatchers.IO) {
        val cleanKey = validateKey(apiKey)
        val validatedModel = FishApiProtocol.requireAllowedModel(params.model.id)
        val normalizedParams = params.copy(
            model = validatedModel,
            format = FishApiProtocol.normalizeFormat(params.format)
        )
        val payload = FishApiProtocol.buildTtsRequest(text, normalizedParams)
        val payloadJson = json.encodeToString(payload)

        val req = Request.Builder()
            .url("${FishApiProtocol.BASE_URL}/v1/tts")
            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $cleanKey")
            .header("model", validatedModel.id)
            .header("Accept", if (normalizedParams.format == "mp3") "audio/mpeg" else "audio/opus")
            .build()

        val t0 = System.currentTimeMillis()
        val result = executeCancellable(ttsClient, req, "tts(${validatedModel.id})")
        val audioBytes = result.body
        if (!FishApiProtocol.isValidContainer(audioBytes, normalizedParams.format)) {
            throw FishApiException(
                "Fish Audio returned an unexpected or incomplete ${normalizedParams.format.uppercase()} audio stream."
            )
        }
        AppLogger.d(
            "FishApiTTS",
            "chunk OK model=${validatedModel.id} fmt=${normalizedParams.format} chars=${text.length} " +
                "bytes=${audioBytes.size} rl=${result.headers.current}/${result.headers.limit} " +
                "wallMs=${System.currentTimeMillis() - t0}"
        )
        FishSynthesisResponse(
            audioBytes = audioBytes,
            rateLimitLimit = result.headers.limit,
            rateLimitCurrent = result.headers.current
        )
    }

    private fun validateKey(rawKey: String): String {
        val cleaned = FishApiProtocol.sanitizeApiKey(rawKey)
        FishApiProtocol.validateApiKey(cleaned)?.let { throw FishApiException(it) }
        return cleaned
    }

    private suspend fun executeCancellable(
        client: OkHttpClient,
        request: Request,
        opName: String
    ): FishHttpRawResult = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation {
            runCatching { call.cancel() }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isActive) return
                if (call.isCanceled()) {
                    cont.resumeWithException(CancellationException("Fish API request cancelled"))
                    return
                }
                AppLogger.w("FishApiTTS", "$opName network failure: ${e.javaClass.simpleName}")
                val msg = when (e) {
                    is SocketTimeoutException -> "Fish Audio timed out. Tap Play to try again or switch engine."
                    is UnknownHostException -> "Could not reach api.fish.audio. Check your internet connection."
                    is ConnectException -> "Could not connect to Fish Audio."
                    else -> "Network error while contacting Fish Audio."
                }
                cont.resumeWithException(FishApiException(msg, cause = e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!cont.isActive) return
                    val headers = parseRateLimitHeaders(
                        limitHeader = resp.header("ratelimit-limit-concurrency"),
                        currentHeader = resp.header("ratelimit-current-concurrency"),
                        errorCodeHeader = resp.header("x-fish-error-code"),
                        retryAfterHeader = resp.header("Retry-After")
                    )
                    val rawBytes = runCatching { resp.body?.bytes() ?: ByteArray(0) }.getOrDefault(ByteArray(0))
                    if (!resp.isSuccessful) {
                        val bodyStr = String(rawBytes, Charsets.UTF_8)
                        val parsedErr = runCatching {
                            json.decodeFromString<FishApiErrorBody>(bodyStr)
                        }.getOrNull()
                        val effectiveReason = parsedErr?.reason?.takeIf { it.isNotBlank() } ?: headers.errorCode
                        AppLogger.w(
                            "FishApiTTS",
                            "$opName HTTP ${resp.code} reason=$effectiveReason code=${headers.errorCode} retryAfterMs=${headers.retryAfterMs}"
                        )
                        cont.resumeWithException(
                            FishApiException(
                                userMessage = FishApiProtocol.mapHttpError(resp.code, effectiveReason),
                                httpCode = resp.code,
                                reason = effectiveReason,
                                errorCode = headers.errorCode,
                                retryAfterMs = headers.retryAfterMs
                            )
                        )
                        return
                    }
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (opName.startsWith("tts(") && contentType.contains("application/json")) {
                        val parsedErr = runCatching {
                            json.decodeFromString<FishApiErrorBody>(String(rawBytes, Charsets.UTF_8))
                        }.getOrNull()
                        val effectiveReason = parsedErr?.reason?.takeIf { it.isNotBlank() } ?: headers.errorCode
                        cont.resumeWithException(
                            FishApiException(
                                userMessage = FishApiProtocol.mapHttpError(parsedErr?.status ?: 500, effectiveReason),
                                httpCode = parsedErr?.status,
                                reason = effectiveReason,
                                errorCode = headers.errorCode,
                                retryAfterMs = headers.retryAfterMs
                            )
                        )
                        return
                    }
                    cont.resume(FishHttpRawResult(body = rawBytes, headers = headers))
                }
            }
        })
    }
}
