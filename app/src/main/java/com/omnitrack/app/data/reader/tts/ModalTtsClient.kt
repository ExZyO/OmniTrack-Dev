package com.omnitrack.app.data.reader.tts

import android.content.Context
import android.net.Uri
import com.omnitrack.app.util.AppLogger
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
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
 * OkHttp client for self-hosted Modal Fish S2 Pro TTS.
 * - `voicesClient` talks ONLY to the CPU voices URL (short timeouts, never wakes GPU).
 * - `batchClient` talks to the GPU TTS URL with multi-minute timeouts for cold starts and
 *   immediate coroutine cancellation (`call.cancel()`).
 * - Never logs the API key or raw private URLs.
 */
object ModalTtsClient {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val voicesClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val batchClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(360, TimeUnit.SECONDS)   // covers ~90s cold start + up to ~4.5m generation
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(420, TimeUnit.SECONDS)
            .build()
    }

    suspend fun listVoices(voicesUrl: String, apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val baseUrl = validateEndpoint(voicesUrl, "Voices URL")
        val key = validateKey(apiKey)
        val req = Request.Builder()
            .url("$baseUrl/voices")
            .get()
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .build()

        val body = executeCancellable(voicesClient, req, "listVoices")
        val parsed = runCatching { json.decodeFromString<ModalVoicesResponse>(body) }.getOrElse {
            throw ModalTtsException("Unexpected voice list response from server.", cause = it)
        }
        parsed.voices.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    }

    suspend fun uploadVoiceFromUri(
        context: Context,
        voicesUrl: String,
        apiKey: String,
        voiceName: String,
        refText: String,
        audioUri: Uri,
        overwrite: Boolean
    ): ModalVoiceUploadResponse = withContext(Dispatchers.IO) {
        val baseUrl = validateEndpoint(voicesUrl, "Voices URL")
        val key = validateKey(apiKey)
        val trimmedName = voiceName.trim()
        ModalTtsProtocol.validateVoiceName(trimmedName)?.let { throw ModalTtsException(it) }
        val trimmedText = refText.trim()
        if (trimmedText.isEmpty()) throw ModalTtsException("Enter the exact spoken transcript for the reference clip.")
        if (trimmedText.length > 1000) throw ModalTtsException("Transcript is too long (maximum 1000 characters).")

        val audioBytes = readBoundedAudioBytes(context, audioUri, ModalTtsProtocol.MAX_REF_AUDIO_BYTES)
        if (audioBytes.isEmpty()) throw ModalTtsException("Selected audio file is empty.")

        val payload = ModalVoiceUploadRequest(
            name = trimmedName,
            refText = trimmedText,
            refAudioB64 = Base64.getEncoder().encodeToString(audioBytes),
            overwrite = overwrite
        )
        val req = Request.Builder()
            .url("$baseUrl/voices")
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .build()

        val body = executeCancellable(voicesClient, req, "uploadVoice")
        runCatching { json.decodeFromString<ModalVoiceUploadResponse>(body) }.getOrElse {
            throw ModalTtsException("Unexpected response after uploading voice.", cause = it)
        }
    }

    suspend fun deleteVoice(
        voicesUrl: String,
        apiKey: String,
        voiceName: String
    ): ModalVoiceDeleteResponse = withContext(Dispatchers.IO) {
        val baseUrl = validateEndpoint(voicesUrl, "Voices URL")
        val key = validateKey(apiKey)
        val trimmedName = voiceName.trim()
        ModalTtsProtocol.validateVoiceName(trimmedName)?.let { throw ModalTtsException(it) }

        val req = Request.Builder()
            .url("$baseUrl/voices/$trimmedName")
            .delete()
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .build()

        val body = executeCancellable(voicesClient, req, "deleteVoice")
        runCatching { json.decodeFromString<ModalVoiceDeleteResponse>(body) }.getOrElse {
            throw ModalTtsException("Unexpected response after deleting voice.", cause = it)
        }
    }

    suspend fun synthesizeBatch(
        ttsUrl: String,
        apiKey: String,
        voice: String,
        chunks: List<String>,
        bitrateKbps: Int = 32,
        concurrency: Int = ModalTtsProtocol.MAX_CONCURRENCY,
        temperature: Float = 0.7f,
        topP: Float = 0.8f,
        maxNewTokens: Int = 1024
    ): List<ModalValidatedChunk> = withContext(Dispatchers.IO) {
        val baseUrl = validateEndpoint(ttsUrl, "TTS Server URL")
        val key = validateKey(apiKey)
        val trimmedVoice = voice.trim()
        if (trimmedVoice.isEmpty()) throw ModalTtsException("Select a Modal voice before starting Read Aloud.")
        ModalTtsProtocol.validateVoiceName(trimmedVoice)?.let { throw ModalTtsException(it) }
        if (chunks.isEmpty() || chunks.size > ModalTtsProtocol.MAX_BATCH_CHUNKS_SERVER) {
            throw ModalTtsException("Batch size ${chunks.size} exceeds server limit.")
        }

        val payload = ModalBatchRequest(
            voice = trimmedVoice,
            chunks = chunks,
            bitrateKbps = bitrateKbps.coerceIn(16, 96),
            concurrency = concurrency.coerceIn(1, ModalTtsProtocol.MAX_CONCURRENCY),
            temperature = temperature.coerceIn(0.1f, 1.5f),
            topP = topP.coerceIn(0.1f, 1.0f),
            maxNewTokens = maxNewTokens.coerceIn(128, 2048)
        )
        val req = Request.Builder()
            .url("$baseUrl/v1/tts/batch")
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/json")
            .build()

        val t0 = System.currentTimeMillis()
        val body = executeCancellable(batchClient, req, "batch(${chunks.size})")
        val parsed = runCatching { json.decodeFromString<ModalBatchResponse>(body) }.getOrElse {
            throw ModalTtsException("Could not read batch audio response from server.", cause = it)
        }
        val validated = ModalTtsProtocol.validateBatchResponse(parsed, chunks)
        AppLogger.d(
            "ModalTTS",
            "batch OK chunks=${validated.size} audioMs=${parsed.totalDurationMs} serverMs=${parsed.elapsedMs} wallMs=${System.currentTimeMillis() - t0}"
        )
        validated
    }

    private fun validateEndpoint(rawUrl: String, label: String): String {
        ModalTtsProtocol.validateUrl(rawUrl, label)?.let { throw ModalTtsException(it) }
        return ModalTtsProtocol.normalizeBaseUrl(rawUrl)
    }

    private fun validateKey(rawKey: String): String {
        val cleaned = ModalTtsProtocol.sanitizeApiKey(rawKey)
        ModalTtsProtocol.validateApiKey(cleaned)?.let { throw ModalTtsException(it) }
        return cleaned
    }

    private fun readBoundedAudioBytes(context: Context, uri: Uri, maxBytes: Int): ByteArray {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw ModalTtsException("Could not open the selected audio file.")
        return stream.use { input ->
            val out = ByteArrayOutputStream(64 * 1024)
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw ModalTtsException("Reference audio file is too large (maximum 12 MB).", httpCode = 413)
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    private suspend fun executeCancellable(
        client: OkHttpClient,
        request: Request,
        opName: String
    ): String = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation {
            runCatching { call.cancel() }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isActive) return
                if (call.isCanceled()) {
                    cont.resumeWithException(CancellationException("Modal TTS request cancelled"))
                    return
                }
                AppLogger.w("ModalTTS", "$opName network failure: ${e.javaClass.simpleName}")
                val msg = when (e) {
                    is SocketTimeoutException -> "Voice server timed out. First wake-up can take 1–2 minutes; try again."
                    is UnknownHostException -> "Could not reach server. Check your internet connection and server URL."
                    is ConnectException -> "Connection refused by server. Check your server URL."
                    else -> "Network error while contacting voice server."
                }
                cont.resumeWithException(ModalTtsException(msg, cause = e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!cont.isActive) return
                    val bodyStr = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                    if (!resp.isSuccessful) {
                        val detail = runCatching {
                            json.decodeFromString<ModalErrorBody>(bodyStr).detail
                        }.getOrNull()
                        AppLogger.w("ModalTTS", "$opName HTTP ${resp.code}")
                        cont.resumeWithException(
                            ModalTtsException(
                                userMessage = ModalTtsProtocol.mapHttpError(resp.code, detail),
                                httpCode = resp.code
                            )
                        )
                        return
                    }
                    cont.resume(bodyStr)
                }
            }
        })
    }
}
