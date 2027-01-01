package com.omnitrack.app.data.feedback

import android.util.Base64
import com.omnitrack.app.data.network.NetworkClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class BugReportArea(val label: String) {
    READER("Reader"), LIBRARY("Library"), SYNC("Sync"), AUDIOBOOK("Audiobook"),
    DISCOVER("Discover"), UI("UI"), OTHER("Other")
}

data class BugReportDraft(
    val area: BugReportArea,
    val description: String,
    val screenshotJpeg: ByteArray? = null,
    val diagnostics: BugReportDiagnostics
)

sealed interface BugReportResult {
    data class Success(val issueNumber: Int?) : BugReportResult
    data class Failure(val message: String, val retryable: Boolean = true) : BugReportResult
}

object BugReportPayload {
    const val MIN_DESCRIPTION = 10
    const val MAX_DESCRIPTION = 2_000
    const val MAX_SCREENSHOT_BYTES = 500_000

    fun validate(draft: BugReportDraft): String? {
        val description = draft.description.trim()
        if (description.length < MIN_DESCRIPTION) {
            return "Please describe the bug in at least $MIN_DESCRIPTION characters."
        }
        if (description.length > MAX_DESCRIPTION) {
            return "Description is too long (max $MAX_DESCRIPTION characters)."
        }
        if ((draft.screenshotJpeg?.size ?: 0) > MAX_SCREENSHOT_BYTES) {
            return "Screenshot is too large. Remove it or try another one."
        }
        return null
    }

    /** Pure JSON builder (kotlinx.serialization) so payload shape is unit-testable on JVM. */
    fun buildJson(draft: BugReportDraft, screenshotBase64: String?): String {
        val d = draft.diagnostics
        return buildJsonObject {
            put("area", draft.area.label)
            put("description", draft.description.trim())
            put("screenshotBase64", screenshotBase64?.takeIf { it.isNotBlank() })
            put("logs", d.logs)
            put("appVersion", d.appVersion)
            put("build", d.build)
            put("android", d.android)
            put("device", d.device)
            put("reader", d.reader)
            putJsonArray("routes") { d.routes.forEach { add(it) } }
        }.toString()
    }
}

object BugReportClient {
    private const val ENDPOINT = "https://omnitrack-bug-relay.exileisty.workers.dev/report"

    private val client by lazy {
        NetworkClient.sharedClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    suspend fun send(draft: BugReportDraft): BugReportResult {
        BugReportPayload.validate(draft)?.let { return BugReportResult.Failure(it, retryable = false) }
        return try {
            withContext(Dispatchers.IO) {
                val screenshotBase64 = draft.screenshotJpeg
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                val body = BugReportPayload.buildJson(draft, screenshotBase64)
                val request = Request.Builder()
                    .url(ENDPOINT)
                    .header("X-OmniTrack-Client", "android")
                    .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    when {
                        response.isSuccessful -> BugReportResult.Success(
                            runCatching {
                                Json.parseToJsonElement(text).jsonObject["issueNumber"]
                                    ?.jsonPrimitive?.intOrNull
                            }.getOrNull()
                        )
                        response.code == 429 -> BugReportResult.Failure(
                            "Too many reports sent recently. Please wait a while and try again."
                        )
                        response.code == 413 -> BugReportResult.Failure(
                            "Report was too large. Remove the screenshot and try again.",
                            retryable = false
                        )
                        response.code in 400..499 -> BugReportResult.Failure(
                            "The report was rejected (${response.code}). Check the description and try again.",
                            retryable = false
                        )
                        else -> BugReportResult.Failure(
                            "Server error (${response.code}). Please try again later."
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            BugReportResult.Failure("No connection. Check your internet and try again.")
        } catch (e: Exception) {
            BugReportResult.Failure("Could not send the report. Please try again.")
        }
    }
}
