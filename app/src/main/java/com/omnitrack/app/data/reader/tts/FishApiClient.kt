package com.omnitrack.app.data.reader.tts

import com.omnitrack.app.util.AppLogger
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * OkHttp client for Fish Audio hosted API (`https://api.fish.audio`).
 *
 * Spend-safety guarantees:
 * - Always sends an explicit validated `model` header (never allows silent fallback to paid `s3-pro`).
 * - `ttsClient` disables automatic OkHttp retries (`retryOnConnectionFailure(false)`) so a dropped
 *   POST that may have already been billed is never blindly re-sent.
 * - Immediately cancels the underlying OkHttp `Call` when the coroutine is cancelled.
 * - Never logs API keys or Authorization headers.
 */
object FishApiClient {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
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

    private val ttsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS) // covers s3-pro-free queue + stream duration
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(210, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)    // NEVER auto-retry potentially billed POST
            .build()
    }

    suspend fun listWorkspaceVoices(apiKey: String): List<FishApiVoiceRecord> = withContext(Dispatchers.IO) {
        val cleanKey = validateKey(apiKey)
        val req = Request.Builder()
            .url("${FishApiProtocol.BASE_URL}/model?self=true&page_size=100&page_number=1")
            .get()
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .build()

        val bytes = executeCancellable(voicesClient, req, "listWorkspaceVoices")
        val bodyStr = String(bytes, Charsets.UTF_8)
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
                    isManual = false
                )
            }
            .distinctBy { it.id }
            .sortedWith(
                compareBy<FishApiVoiceRecord> { it.state != "trained" }
                    .thenBy { it.title.lowercase() }
            )
    }

    /**
     * Synthesizes one text chunk via `POST /v1/tts` and validates the returned audio container.
     * Caller is responsible for decoding and measuring exact PCM duration before caching.
     */
    suspend fun synthesizeChunk(
        apiKey: String,
        text: String,
        params: FishRequestParams
    ): ByteArray = withContext(Dispatchers.IO) {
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
        val audioBytes = executeCancellable(ttsClient, req, "tts(${validatedModel.id})")
        if (!FishApiProtocol.isValidContainer(audioBytes, normalizedParams.format)) {
            throw FishApiException(
                "Fish Audio returned an unexpected or incomplete ${normalizedParams.format.uppercase()} audio stream."
            )
        }
        AppLogger.d(
            "FishApiTTS",
            "chunk OK model=${validatedModel.id} fmt=${normalizedParams.format} chars=${text.length} bytes=${audioBytes.size} wallMs=${System.currentTimeMillis() - t0}"
        )
        audioBytes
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
    ): ByteArray = suspendCancellableCoroutine { cont ->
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
                    val rawBytes = runCatching { resp.body?.bytes() ?: ByteArray(0) }.getOrDefault(ByteArray(0))
                    if (!resp.isSuccessful) {
                        val bodyStr = String(rawBytes, Charsets.UTF_8)
                        val parsedErr = runCatching {
                            json.decodeFromString<FishApiErrorBody>(bodyStr)
                        }.getOrNull()
                        AppLogger.w("FishApiTTS", "$opName HTTP ${resp.code} reason=${parsedErr?.reason}")
                        cont.resumeWithException(
                            FishApiException(
                                userMessage = FishApiProtocol.mapHttpError(resp.code, parsedErr?.reason),
                                httpCode = resp.code,
                                reason = parsedErr?.reason
                            )
                        )
                        return
                    }
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (opName.startsWith("tts(") && contentType.contains("application/json")) {
                        val parsedErr = runCatching {
                            json.decodeFromString<FishApiErrorBody>(String(rawBytes, Charsets.UTF_8))
                        }.getOrNull()
                        cont.resumeWithException(
                            FishApiException(
                                userMessage = FishApiProtocol.mapHttpError(parsedErr?.status ?: 500, parsedErr?.reason),
                                httpCode = parsedErr?.status,
                                reason = parsedErr?.reason
                            )
                        )
                        return
                    }
                    cont.resume(rawBytes)
                }
            }
        })
    }
}
