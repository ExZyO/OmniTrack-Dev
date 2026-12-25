package com.omnitrack.app.data.reader.tts

import android.content.Context
import com.omnitrack.app.util.AppLogger
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class EdgeVoice(
    val shortName: String,
    val friendlyName: String,
    val locale: String,
    val gender: String,
    val displayLabel: String
)

data class TtsWordTiming(
    val offsetMs: Long,
    val durationMs: Long,
    val text: String
)

data class EdgeTtsSynthesisResult(
    val mp3Bytes: ByteArray,
    val wordTimings: List<TtsWordTiming>
)

/**
 * Pure JVM-testable adaptive concurrency guard (circuit breaker) for Edge-TTS.
 * Keeps up to 2 workers running normally, dropping to 1 with a short cooldown after
 * consecutive network/throttle drops, and recovering cleanly on the next success.
 */
class EdgeTtsCircuitBreaker(
    private val normalWorkers: Int = 2,
    private val failThreshold: Int = 3,
    private val cooldownMs: Long = 1_500L
) {
    private val consecutiveFailures = AtomicInteger(0)
    private val cooldownUntilMs = AtomicLong(0L)

    fun recordSuccess() {
        consecutiveFailures.set(0)
        cooldownUntilMs.set(0L)
    }

    fun recordFailure(nowMs: Long = System.currentTimeMillis()) {
        val count = consecutiveFailures.incrementAndGet()
        if (count >= failThreshold) {
            cooldownUntilMs.set(nowMs + cooldownMs)
        }
    }

    fun maxAllowedWorkers(nowMs: Long = System.currentTimeMillis()): Int {
        return if (consecutiveFailures.get() >= failThreshold || nowMs < cooldownUntilMs.get()) 1 else normalWorkers
    }

    fun remainingCooldownMs(nowMs: Long = System.currentTimeMillis()): Long {
        return (cooldownUntilMs.get() - nowMs).coerceAtLeast(0L)
    }

    fun reset() {
        consecutiveFailures.set(0)
        cooldownUntilMs.set(0L)
    }
}

/**
 * Lightweight OkHttp WebSocket client for Edge-TTS neural voices with v2 `Sec-MS-GEC` auth,
 * 403 HTTP Date clock-skew adjustment, jittered exponential-backoff retries, `WordBoundary` parsing,
 * and 7-day cached voice list loading with offline fallback.
 */
object EdgeTtsClient {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    // Dual persistent keep-alive WebSocket slots:
    // - prioritySlot serves playIdx / playIdx+1 immediately without ever waiting behind prefetch.
    // - prefetchSlot keeps lookahead chunks streaming in parallel (2x throughput on short dialogue).
    private class PersistentSlot {
        val mutex = Mutex()
        @Volatile var activeWs: WebSocket? = null
        @Volatile var activeWsConfigSent = false
        @Volatile var sessionMuid: String = EdgeTtsDrm.generateMuid()
        @Volatile var activeTurnHandler: TurnHandler? = null
        @Volatile var wsConsecutiveEofs = 0
        @Volatile var isIntentionalClose = false

        fun close() {
            val ws = activeWs
            if (ws != null) isIntentionalClose = true
            activeWs = null
            activeWsConfigSent = false
            activeTurnHandler = null
            runCatching { ws?.close(1000, "reset") }
        }

        fun refreshMuid() {
            sessionMuid = EdgeTtsDrm.generateMuid()
        }
    }

    private val prioritySlot = PersistentSlot()
    private val prefetchSlot = PersistentSlot()

    private interface TurnHandler {
        fun onText(textMsg: String)
        fun onBinary(bytes: ByteString)
        fun onClosed(code: Int, reason: String)
        fun onFailure(err: Throwable, response: Response?)
    }

    fun closePersistentSession() {
        prioritySlot.close()
        prefetchSlot.close()
    }

    private fun describeError(err: Throwable): String {
        val cause = err.cause
        val causePart = if (cause != null) " | cause=${cause.javaClass.simpleName}: ${cause.message}" else ""
        return "${err.javaClass.name}: ${err.message}$causePart"
    }

    val FALLBACK_VOICES: List<EdgeVoice> = listOf(
        EdgeVoice("en-US-AndrewNeural", "Andrew", "en-US", "Male", "Andrew (US)"),
        EdgeVoice("en-US-GuyNeural", "Guy", "en-US", "Male", "Guy (US)"),
        EdgeVoice("en-US-AvaNeural", "Ava", "en-US", "Female", "Ava (US)"),
        EdgeVoice("en-US-JennyNeural", "Jenny", "en-US", "Female", "Jenny (US)"),
        EdgeVoice("en-GB-RyanNeural", "Ryan", "en-GB", "Male", "Ryan (UK)"),
        EdgeVoice("en-US-AriaNeural", "Aria", "en-US", "Female", "Aria (US)"),
        EdgeVoice("en-US-BrianNeural", "Brian", "en-US", "Male", "Brian (US)"),
        EdgeVoice("en-US-ChristopherNeural", "Christopher", "en-US", "Male", "Christopher (US)"),
        EdgeVoice("en-GB-SoniaNeural", "Sonia", "en-GB", "Female", "Sonia (UK)"),
        EdgeVoice("en-GB-LibbyNeural", "Libby", "en-GB", "Female", "Libby (UK)"),
        EdgeVoice("en-AU-NatashaNeural", "Natasha", "en-AU", "Female", "Natasha (AU)"),
        EdgeVoice("en-AU-WilliamNeural", "William", "en-AU", "Male", "William (AU)"),
        EdgeVoice("en-CA-ClaraNeural", "Clara", "en-CA", "Female", "Clara (CA)"),
        EdgeVoice("en-IE-EmilyNeural", "Emily", "en-IE", "Female", "Emily (IE)"),
        EdgeVoice("ja-JP-NanamiNeural", "Nanami", "ja-JP", "Female", "Nanami (JP)"),
        EdgeVoice("en-US-AndrewMultilingualNeural", "Andrew Multilingual", "en-US", "Male", "Andrew Multilingual (US)"),
        EdgeVoice("en-US-AvaMultilingualNeural", "Ava Multilingual", "en-US", "Female", "Ava Multilingual (US)"),
        EdgeVoice("en-US-BrianMultilingualNeural", "Brian Multilingual", "en-US", "Male", "Brian Multilingual (US)"),
        EdgeVoice("en-US-EmmaMultilingualNeural", "Emma Multilingual", "en-US", "Female", "Emma Multilingual (US)")
    )

    suspend fun fetchVoices(context: Context): List<EdgeVoice> = withContext(Dispatchers.IO) {
        val cacheFile = File(context.cacheDir, "edge_tts_voices_v1.json")
        val maxAgeMs = 7L * 24L * 60L * 60L * 1000L
        if (cacheFile.exists() && System.currentTimeMillis() - cacheFile.lastModified() < maxAgeMs) {
            parseVoicesJson(runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull())
                ?.takeIf { it.isNotEmpty() }
                ?.let { return@withContext it }
        }
        val fetched = runCatching {
            val t0 = System.currentTimeMillis()
            val reqBuilder = Request.Builder()
                .url(EdgeTtsDrm.VOICE_LIST_URL)
                .get()
            EdgeTtsDrm.VOICE_HEADERS.forEach { (k, v) -> reqBuilder.addHeader(k, v) }
            reqBuilder.addHeader("Cookie", "muid=${EdgeTtsDrm.generateMuid()};")
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    AppLogger.w("ReaderTTS", "fetchVoices HTTP ${resp.code} in ${System.currentTimeMillis() - t0}ms")
                    if (resp.code == 403) {
                        EdgeTtsDrm.adjustClockSkewFromHttpDate(resp.header("Date"))
                    }
                    return@use null
                }
                val body = resp.body?.string()
                AppLogger.d("ReaderTTS", "fetchVoices HTTP 200 (${body?.length ?: 0} chars) in ${System.currentTimeMillis() - t0}ms")
                body
            }
        }.onFailure { err ->
            AppLogger.w("ReaderTTS", "fetchVoices failed: ${err.message}")
        }.getOrNull()

        val parsed = parseVoicesJson(fetched)
        if (!parsed.isNullOrEmpty()) {
            runCatching { cacheFile.writeText(fetched!!, Charsets.UTF_8) }
            return@withContext parsed
        }
        if (cacheFile.exists()) {
            parseVoicesJson(runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull())
                ?.takeIf { it.isNotEmpty() }
                ?.let { return@withContext it }
        }
        FALLBACK_VOICES
    }

    private fun parseVoicesJson(raw: String?): List<EdgeVoice>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<EdgeVoice>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val shortName = obj.optString("ShortName").trim()
                if (shortName.isEmpty()) continue
                val locale = obj.optString("Locale").trim()
                val gender = obj.optString("Gender").trim().ifBlank { "Neutral" }
                val rawFriendly = obj.optString("FriendlyName").trim()
                val baseName = shortName.substringAfterLast('-', shortName)
                    .replace("MultilingualNeural", " Multilingual")
                    .replace("Neural", "")
                    .trim()
                    .ifBlank { shortName }
                val region = locale.substringAfter('-', locale)
                list.add(
                    EdgeVoice(
                        shortName = shortName,
                        friendlyName = rawFriendly.ifBlank { baseName },
                        locale = locale,
                        gender = gender,
                        displayLabel = if (region.isNotBlank()) "$baseName ($region)" else baseName
                    )
                )
            }
            list.sortedWith(compareBy<EdgeVoice> { !it.locale.startsWith("en-") }.thenBy { it.displayLabel })
        }.getOrNull()
    }

    suspend fun synthesize(
        text: String,
        voiceShortName: String,
        speedInt: Int,
        pitchInt: Int,
        isPriority: Boolean = false
    ): EdgeTtsSynthesisResult {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Empty text for synthesis" }
        val isMultilingual = voiceShortName.contains("Multilingual", ignoreCase = true)
        val timeoutMs = if (isMultilingual) 20_000L else 9_000L
        val backoffs = when {
            isMultilingual -> longArrayOf(180L, 500L, 1_100L, 2_000L)
            isPriority -> longArrayOf(150L, 450L, 1_100L)
            else -> longArrayOf(250L, 900L)
        }
        val slot = if (isPriority) prioritySlot else prefetchSlot
        var lastError: Throwable? = null
        for (attempt in 0..backoffs.size) {
            try {
                return withTimeout(timeoutMs) {
                    slot.mutex.withLock {
                        synthesizePersistentTurn(slot, cleanText, voiceShortName, speedInt, pitchInt, attempt)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                lastError = err
                AppLogger.w(
                    "ReaderTTS",
                    "Edge synth attempt #$attempt failed (prio=$isPriority, $voiceShortName, ${cleanText.length} chars): ${describeError(err)}"
                )
                if (attempt < backoffs.size) {
                    val jitterMs = ThreadLocalRandom.current().nextLong(0L, 160L)
                    delay(backoffs[attempt] + jitterMs)
                }
            }
        }
        throw lastError ?: IllegalStateException("Edge-TTS synthesis failed")
    }

    private suspend fun ensurePersistentWebSocketOpen(
        slot: PersistentSlot,
        startMs: Long
    ): Pair<WebSocket, Long> {
        slot.activeWs?.let { existing ->
            return existing to 0L
        }
        return suspendCancellableCoroutine { cont ->
            val connId = EdgeTtsDrm.connectId()
            val gec = EdgeTtsDrm.generateSecMsGecV2()
            val url = "${EdgeTtsDrm.WSS_URL}&ConnectionId=$connId&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=${EdgeTtsDrm.SEC_MS_GEC_VERSION}"
            val reqBuilder = Request.Builder().url(url)
            EdgeTtsDrm.WSS_HEADERS.forEach { (k, v) -> reqBuilder.addHeader(k, v) }
            reqBuilder.addHeader("Cookie", "muid=${slot.sessionMuid};")

            val openFinished = java.util.concurrent.atomic.AtomicBoolean(false)
            var createdWs: WebSocket? = null
            createdWs = client.newWebSocket(
                reqBuilder.build(),
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        val openMs = System.currentTimeMillis() - startMs
                        slot.isIntentionalClose = false
                        slot.activeWs = webSocket
                        slot.activeWsConfigSent = false
                        if (openFinished.compareAndSet(false, true) && cont.isActive) {
                            cont.resume(webSocket to openMs)
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, textMsg: String) {
                        slot.activeTurnHandler?.onText(textMsg)
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        slot.activeTurnHandler?.onBinary(bytes)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        if (slot.activeWs === webSocket) {
                            slot.activeWs = null
                            slot.activeWsConfigSent = false
                        }
                        runCatching { webSocket.close(code, reason) }
                        slot.activeTurnHandler?.onClosed(code, reason)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (slot.activeWs === webSocket) {
                            slot.activeWs = null
                            slot.activeWsConfigSent = false
                        }
                        if (response?.code == 403) {
                            EdgeTtsDrm.adjustClockSkewFromHttpDate(response.header("Date"))
                            slot.refreshMuid()
                        }
                        if (openFinished.compareAndSet(false, true) && cont.isActive) {
                            if (!slot.isIntentionalClose) {
                                AppLogger.w(
                                    "ReaderTTS",
                                    "Edge WS open failure (opened=false, http=${response?.code}, openMs=${System.currentTimeMillis() - startMs}): ${describeError(t)}"
                                )
                            }
                            cont.resumeWithException(t)
                        } else {
                            slot.activeTurnHandler?.onFailure(t, response)
                        }
                    }
                }
            )
            cont.invokeOnCancellation {
                if (openFinished.compareAndSet(false, true)) {
                    runCatching { createdWs?.cancel() }
                }
            }
        }
    }

    private suspend fun synthesizePersistentTurn(
        slot: PersistentSlot,
        text: String,
        voiceShortName: String,
        speedInt: Int,
        pitchInt: Int,
        attempt: Int
    ): EdgeTtsSynthesisResult {
        val startMs = System.currentTimeMillis()
        val (ws, wsOpenMs) = ensurePersistentWebSocketOpen(slot, startMs)
        val reusedSocket = wsOpenMs == 0L
        var firstAudioMs = -1L
        var rxFrames = 0
        val audioBuffer = ByteArrayOutputStream(32 * 1024)
        val wordTimings = ArrayList<TtsWordTiming>(32)
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)

        return suspendCancellableCoroutine { cont ->
            fun finishOk() {
                if (finished.compareAndSet(false, true) && cont.isActive) {
                    slot.activeTurnHandler = null
                    val bytes = audioBuffer.toByteArray()
                    val totalMs = System.currentTimeMillis() - startMs
                    if (bytes.isEmpty()) {
                        AppLogger.w("ReaderTTS", "Edge empty audio ($voiceShortName, reused=$reusedSocket, attempt=$attempt, total=${totalMs}ms, chars=${text.length})")
                        cont.resumeWithException(IllegalStateException("Edge-TTS returned empty audio"))
                    } else {
                        slot.wsConsecutiveEofs = 0
                        AppLogger.d("ReaderTTS", "Edge OK ($voiceShortName, reused=$reusedSocket, attempt=$attempt, ws=${wsOpenMs}ms, first=${firstAudioMs}ms, total=${totalMs}ms, bytes=${bytes.size}, words=${wordTimings.size})")
                        cont.resume(EdgeTtsSynthesisResult(bytes, wordTimings.toList()))
                    }
                }
            }

            fun finishErr(err: Throwable) {
                if (finished.compareAndSet(false, true) && cont.isActive) {
                    slot.activeTurnHandler = null
                    if (rxFrames == 0 || err is java.io.EOFException || err is java.net.SocketException) {
                        slot.wsConsecutiveEofs++
                        if (slot.wsConsecutiveEofs >= 2 || (rxFrames == 0 && err is java.net.SocketException)) {
                            slot.refreshMuid()
                            slot.wsConsecutiveEofs = 0
                        }
                    }
                    cont.resumeWithException(err)
                }
            }

            slot.activeTurnHandler = object : TurnHandler {
                override fun onText(textMsg: String) {
                    val sep = textMsg.indexOf("\r\n\r\n")
                    if (sep < 0) return
                    val header = textMsg.substring(0, sep)
                    val body = textMsg.substring(sep + 4)
                    when {
                        header.contains("Path:turn.end") -> finishOk()
                        header.contains("Path:audio.metadata") -> {
                            runCatching {
                                val root = JSONObject(body)
                                val metaArr = root.optJSONArray("Metadata") ?: return@runCatching
                                for (i in 0 until metaArr.length()) {
                                    val entry = metaArr.optJSONObject(i) ?: continue
                                    if (entry.optString("Type") == "WordBoundary") {
                                        val data = entry.optJSONObject("Data") ?: continue
                                        val offsetMs = data.optLong("Offset", 0L) / 10_000L
                                        val durationMs = data.optLong("Duration", 0L) / 10_000L
                                        val word = data.optJSONObject("text")?.optString("Text").orEmpty()
                                        if (word.isNotEmpty()) {
                                            wordTimings.add(TtsWordTiming(offsetMs, durationMs, word))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                override fun onBinary(bytes: ByteString) {
                    val raw = bytes.toByteArray()
                    if (raw.size < 2) return
                    val headerLen = ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
                    val payloadStart = 2 + headerLen
                    if (payloadStart > raw.size) return
                    val headerStr = String(raw, 2, headerLen, Charsets.UTF_8)
                    if (headerStr.contains("Path:audio") && payloadStart < raw.size) {
                        rxFrames++
                        if (firstAudioMs < 0L) firstAudioMs = System.currentTimeMillis() - startMs
                        audioBuffer.write(raw, payloadStart, raw.size - payloadStart)
                    }
                }

                override fun onClosed(code: Int, reason: String) {
                    if (audioBuffer.size() > 0) finishOk()
                    else finishErr(IllegalStateException("WebSocket closed ($code): $reason"))
                }

                override fun onFailure(err: Throwable, response: Response?) {
                    val isAbort = slot.isIntentionalClose ||
                        err.message?.contains("Canceled", ignoreCase = true) == true ||
                        err.message?.contains("Socket closed", ignoreCase = true) == true
                    if (!isAbort) {
                        AppLogger.w(
                            "ReaderTTS",
                            "Edge WS failure (opened=true, reused=$reusedSocket, openMs=$wsOpenMs, rxFrames=$rxFrames, rxBytes=${audioBuffer.size()}, http=${response?.code}, first=$firstAudioMs, elapsedMs=${System.currentTimeMillis() - startMs}, $voiceShortName): ${describeError(err)}"
                        )
                    }
                    finishErr(err)
                }
            }

            if (!slot.activeWsConfigSent) {
                val configMsg = "X-Timestamp:${EdgeTtsDrm.formatJsTimestamp()}\r\n" +
                    "Content-Type:application/json; charset=utf-8\r\n" +
                    "Path:speech.config\r\n\r\n" +
                    "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{" +
                    "\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"true\"" +
                    "},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n"
                if (!ws.send(configMsg)) {
                    slot.close()
                    finishErr(java.io.IOException("Failed to send speech.config"))
                    return@suspendCancellableCoroutine
                }
                slot.activeWsConfigSent = true
            }

            val ssml = EdgeTtsDrm.buildSsml(
                voiceShortName = voiceShortName,
                rate = EdgeTtsDrm.formatEdgeRate(speedInt),
                pitch = EdgeTtsDrm.formatEdgePitch(pitchInt),
                text = text
            )
            val ssmlMsg = "X-RequestId:${EdgeTtsDrm.connectId()}\r\n" +
                "Content-Type:application/ssml+xml\r\n" +
                "X-Timestamp:${EdgeTtsDrm.formatJsTimestamp()}\r\n" +
                "Path:ssml\r\n\r\n" +
                ssml
            if (!ws.send(ssmlMsg)) {
                slot.close()
                finishErr(java.io.IOException("Failed to send SSML"))
                return@suspendCancellableCoroutine
            }

            cont.invokeOnCancellation {
                if (finished.compareAndSet(false, true)) {
                    slot.activeTurnHandler = null
                    // Cancel socket cleanly so stale trailing audio never leaks into the next turn
                    slot.close()
                }
            }
        }
    }
}
