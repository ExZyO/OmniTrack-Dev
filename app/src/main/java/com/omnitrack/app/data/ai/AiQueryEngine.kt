package com.omnitrack.app.data.ai

import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

data class AiQueryResult(
    val resolvedTitle: String,
    val resolvedTitles: List<String> = listOf(resolvedTitle),
    val detectedType: MediaType? = null,
    val isAiResolved: Boolean = false,
    val explanation: String? = null,
    val usedModel: String? = null,
    val errorMessage: String? = null
)

private data class AiCallOutcome(
    val result: AiQueryResult?,
    val error: String?,
    val isTimeout: Boolean = false
)

/**
 * AI Natural Language Query Engine.
 * Resolves conversational, descriptive, or vague queries into top 3-5 matching canonical media
 * titles using Google Gemini 4 (Interactions API + generateContent fallback) or OpenRouter,
 * with local heuristic fallback and clean user-facing error diagnostics.
 */
class AiQueryEngine(
    private val client: OkHttpClient = com.omnitrack.app.data.network.NetworkClient.sharedClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun resolveQuery(
        rawQuery: String,
        geminiApiKey: String? = null,
        openRouterApiKey: String? = null,
        geminiModel: String? = null,
        cerebrasApiKey: String? = null,
        groqApiKey: String? = null
    ): AiQueryResult = withContext(Dispatchers.IO) {
        val trimmed = rawQuery.trim()
        if (trimmed.length < 3) return@withContext AiQueryResult(resolvedTitle = trimmed)

        var lastErrorMsg: String? = null

        // 1. Nuvio-style fast path: Cerebras (~200-500ms) -> Groq (~300-700ms) -> Gemini Flash -> OpenRouter
        val cleanCerebrasKey = cerebrasApiKey?.trim().orEmpty()
        if (cleanCerebrasKey.isNotEmpty()) {
            val (res, err) = resolveWithOpenAiCompatible(
                query = trimmed,
                endpoint = "https://api.cerebras.ai/v1/chat/completions",
                apiKey = cleanCerebrasKey,
                model = "llama-3.3-70b",
                providerLabel = "Cerebras"
            )
            if (res != null) return@withContext res
            lastErrorMsg = err
        }

        val cleanGroqKey = groqApiKey?.trim().orEmpty()
        if (cleanGroqKey.isNotEmpty()) {
            val (res, err) = resolveWithOpenAiCompatible(
                query = trimmed,
                endpoint = "https://api.groq.com/openai/v1/chat/completions",
                apiKey = cleanGroqKey,
                model = "llama-3.3-70b-versatile",
                providerLabel = "Groq"
            )
            if (res != null) return@withContext res
            if (lastErrorMsg == null) lastErrorMsg = err
        }

        // 2. Gemini API (fast standard generateContent with gemini-2.5-flash default & thinking disabled)
        val cleanGeminiKey = geminiApiKey?.trim().orEmpty()
        if (cleanGeminiKey.isNotEmpty()) {
            val (geminiResult, geminiError) = resolveWithGemini(trimmed, cleanGeminiKey, geminiModel)
            if (geminiResult != null) return@withContext geminiResult
            if (lastErrorMsg == null) lastErrorMsg = geminiError
        }

        // 3. OpenRouter API fallback
        val cleanOpenRouterKey = openRouterApiKey?.trim().orEmpty()
        if (cleanOpenRouterKey.isNotEmpty()) {
            val (openRouterResult, openRouterError) = resolveWithOpenRouter(trimmed, cleanOpenRouterKey)
            if (openRouterResult != null) return@withContext openRouterResult
            if (lastErrorMsg == null) lastErrorMsg = openRouterError
        }

        // 4. Smart Local Heuristic Fallback (preserving any API error message for clean UI notice)
        resolveWithLocalHeuristics(trimmed).copy(errorMessage = lastErrorMsg)
    }

    private fun buildSearchPrompt(query: String): String = """
        You are an expert media identification assistant across ALL 10 verticals: ANIME, MANGA, NOVEL (light/web novels), BOOK, SHOW, MOVIE, GAME, VISUAL_NOVEL, COMIC, and FANFICTION.
        User query: "$query"
        Even if the query is descriptive (e.g. "smart guy with a book of death anime") OR broad (e.g. "psychological mind-game anime"), identify the top 3 to 5 best matching canonical titles ranked most relevant first (#1 must be the strongest match).
        Return ONLY valid JSON with these exact keys:
        {
          "titles": ["Exact Canonical Title 1", "Exact Canonical Title 2", "Exact Canonical Title 3"],
          "mediaType": "ANIME|MANGA|NOVEL|BOOK|SHOW|MOVIE|GAME|VISUAL_NOVEL|COMIC|FANFICTION or null",
          "explanation": "One concise sentence describing the match"
        }
    """.trimIndent()

    private fun classifyHttpError(statusCode: Int, rawBody: String): String {
        val lower = rawBody.lowercase()
        return when {
            statusCode == 429 || "resource_exhausted" in lower || "quota" in lower || "rate limit" in lower ->
                "AI limit reached — try again shortly or switch models"
            statusCode == 401 || statusCode == 403 || "api_key_invalid" in lower || "invalid api key" in lower ->
                "Invalid AI API key — check Settings"
            statusCode == 404 || "not found" in lower || "not supported" in lower ->
                "AI model unavailable — try switching models"
            statusCode >= 500 ->
                "AI service temporarily unavailable — showing standard search"
            else ->
                "AI request failed (HTTP $statusCode) — showing standard search"
        }
    }

    private suspend fun resolveWithGemini(
        query: String,
        apiKey: String,
        preferredModel: String? = null
    ): Pair<AiQueryResult?, String?> {
        // Generous timeouts (22s primary / 18s fallback) so AI Search never cuts off mid-response,
        // while keeping thinking minimal/disabled on Flash & Helium for fast ~1-2s replies.
        val prompt = buildSearchPrompt(query)
        val rawPreferred = preferredModel?.trim()?.takeIf { it.isNotBlank() }
        val preferred = rawPreferred ?: "gemini-helium"

        val primary = if (preferred.startsWith("gemini-4")) {
            callGeminiInteractions(prompt, preferred, apiKey, timeoutSeconds = 22)
        } else {
            callGeminiGenerateContent(
                prompt = prompt,
                modelName = preferred,
                apiKey = apiKey,
                thinkingLevelOverride = when {
                    preferred.contains("helium", ignoreCase = true) -> "MINIMAL"
                    preferred.startsWith("gemini-3") -> "LOW"
                    else -> null
                },
                disableThinkingBudget25 = preferred.startsWith("gemini-2.5"),
                timeoutSeconds = 22
            )
        }
        if (primary.result != null) return primary.result to null

        val fallbackModels = listOf("gemini-2.5-flash", "gemini-helium", "gemini-2.0-flash").filter { it != preferred }
        var lastErr = primary.error
        for (fbModel in fallbackModels) {
            val fb = callGeminiGenerateContent(
                prompt = prompt,
                modelName = fbModel,
                apiKey = apiKey,
                thinkingLevelOverride = if (fbModel.contains("helium", ignoreCase = true)) "MINIMAL" else null,
                disableThinkingBudget25 = fbModel.startsWith("gemini-2.5"),
                timeoutSeconds = 18
            )
            if (fb.result != null) return fb.result to null
            if (lastErr == null || "limit" in (fb.error ?: "").lowercase() || "key" in (fb.error ?: "").lowercase()) {
                lastErr = fb.error ?: lastErr
            }
        }
        return null to (lastErr ?: "AI returned an unreadable response — showing standard search")
    }

    private fun resolveWithOpenAiCompatible(
        query: String,
        endpoint: String,
        apiKey: String,
        model: String,
        providerLabel: String
    ): Pair<AiQueryResult?, String?> {
        return try {
            val prompt = buildSearchPrompt(query)
            val payload = buildJsonObject {
                put("model", model)
                put("temperature", 0.2)
                put("max_tokens", 512)
                put("response_format", buildJsonObject { put("type", "json_object") })
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", prompt)
                    })
                })
            }
            val request = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newBuilder().callTimeout(12, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
                .newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val err = classifyHttpError(response.code, rawBody)
                        AppLogger.w("AiQueryEngine", "$providerLabel HTTP ${response.code}: ${rawBody.take(240)}")
                        return null to err
                    }
                    val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                        ?: return null to "$providerLabel returned an unreadable response"
                    val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val parsed = parseAiResponseJson(content, usedModel = "$providerLabel/$model")
                    if (parsed != null) parsed to null
                    else null to "$providerLabel returned an unreadable response"
                }
        } catch (e: Exception) {
            val msg = if (e is SocketTimeoutException || e is InterruptedIOException) {
                "$providerLabel search timed out"
            } else {
                "$providerLabel could not connect"
            }
            AppLogger.w("AiQueryEngine", "$providerLabel error: ${e.javaClass.simpleName}")
            null to msg
        }
    }

    private fun callGeminiInteractions(
        prompt: String,
        modelName: String,
        apiKey: String,
        timeoutSeconds: Long
    ): AiCallOutcome {
        return try {
            val payload = buildJsonObject {
                put("model", modelName)
                put("input", prompt)
                put("generation_config", buildJsonObject {
                    put("thinking_level", "low")
                    put("temperature", 0.2)
                    put("max_output_tokens", 1024)
                })
            }
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/interactions")
                .header("x-goog-api-key", apiKey)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newBuilder().callTimeout(timeoutSeconds, TimeUnit.SECONDS).readTimeout(timeoutSeconds, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val err = classifyHttpError(response.code, rawBody)
                    AppLogger.w("AiQueryEngine", "Interactions HTTP ${response.code} for $modelName: ${rawBody.take(300)}")
                    return AiCallOutcome(null, err)
                }
                val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                    ?: return AiCallOutcome(null, "AI returned an unreadable response — showing standard search")

                val outputsText = root["outputs"]?.jsonArray
                    ?.mapNotNull { outEl ->
                        val obj = outEl.jsonObject
                        val type = obj["type"]?.jsonPrimitive?.contentOrNull
                        if (type == null || type == "text") {
                            obj["text"]?.jsonPrimitive?.contentOrNull
                        } else null
                    }
                    ?.joinToString("\n")
                    .orEmpty()

                val stepsText = if (outputsText.isBlank()) {
                    root["steps"]?.jsonArray
                        ?.flatMap { stepEl -> stepEl.jsonObject["content"]?.jsonArray.orEmpty() }
                        ?.mapNotNull { cEl ->
                            val cObj = cEl.jsonObject
                            if (cObj["type"]?.jsonPrimitive?.contentOrNull != "thought") {
                                cObj["text"]?.jsonPrimitive?.contentOrNull
                            } else null
                        }
                        ?.joinToString("\n")
                        .orEmpty()
                } else outputsText

                val finalText = stepsText.ifBlank {
                    root["output_text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }
                if (finalText.isBlank()) {
                    AppLogger.w("AiQueryEngine", "Interactions empty text for $modelName: ${rawBody.take(300)}")
                    return AiCallOutcome(null, "AI returned an unreadable response — showing standard search")
                }

                val parsed = parseAiResponseJson(finalText, usedModel = modelName)
                if (parsed != null) AiCallOutcome(parsed, null)
                else {
                    AppLogger.w("AiQueryEngine", "Interactions unparseable JSON for $modelName: ${finalText.take(300)}")
                    AiCallOutcome(null, "AI returned an unreadable response — showing standard search")
                }
            }
        } catch (e: Exception) {
            if (e is SocketTimeoutException || e is InterruptedIOException) {
                AiCallOutcome(null, "AI search timed out — showing standard search", isTimeout = true)
            } else {
                AppLogger.w("AiQueryEngine", "Interactions error for $modelName: ${e.message}")
                AiCallOutcome(null, null)
            }
        }
    }

    private fun callGeminiGenerateContent(
        prompt: String,
        modelName: String,
        apiKey: String,
        thinkingLevelOverride: String?,
        disableThinkingBudget25: Boolean,
        timeoutSeconds: Long
    ): AiCallOutcome {
        return try {
            val payload = buildJsonObject {
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("parts", buildJsonArray {
                            add(buildJsonObject {
                                put("text", prompt)
                            })
                        })
                    })
                })
                put("generationConfig", buildJsonObject {
                    put("responseMimeType", "application/json")
                    put("temperature", 0.2)
                    put("maxOutputTokens", if (disableThinkingBudget25) 512 else 1024)
                    if (!thinkingLevelOverride.isNullOrBlank()) {
                        put("thinkingConfig", buildJsonObject {
                            put("thinkingLevel", thinkingLevelOverride)
                        })
                    } else if (disableThinkingBudget25) {
                        put("thinkingConfig", buildJsonObject {
                            put("thinkingBudget", 0)
                        })
                    }
                })
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent"
            val request = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newBuilder().callTimeout(timeoutSeconds, TimeUnit.SECONDS).readTimeout(timeoutSeconds, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val err = classifyHttpError(response.code, rawBody)
                    AppLogger.w("AiQueryEngine", "generateContent HTTP ${response.code} for $modelName: ${rawBody.take(300)}")
                    return AiCallOutcome(null, err)
                }
                val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                    ?: return AiCallOutcome(null, "AI returned an unreadable response — showing standard search")
                val candidates = root["candidates"]?.jsonArray
                if (candidates.isNullOrEmpty()) {
                    AppLogger.w("AiQueryEngine", "generateContent no candidates for $modelName: ${rawBody.take(300)}")
                    return AiCallOutcome(null, "AI returned an unreadable response — showing standard search")
                }
                val candidate = candidates.firstOrNull()?.jsonObject
                val parts = candidate?.get("content")?.jsonObject?.get("parts")?.jsonArray
                if (parts.isNullOrEmpty()) {
                    AppLogger.w("AiQueryEngine", "generateContent empty parts for $modelName: ${rawBody.take(300)}")
                    return AiCallOutcome(null, "AI returned an unreadable response — showing standard search")
                }

                val nonThoughtText = parts
                    .filter { it.jsonObject["thought"]?.jsonPrimitive?.booleanOrNull != true }
                    .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                    .joinToString("\n")
                    .ifBlank {
                        parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }.joinToString("\n")
                    }
                if (nonThoughtText.isBlank()) {
                    AppLogger.w("AiQueryEngine", "generateContent blank text for $modelName: ${rawBody.take(300)}")
                    return AiCallOutcome(null, "AI returned an unreadable response — showing standard search")
                }

                val parsed = parseAiResponseJson(nonThoughtText, usedModel = modelName)
                if (parsed != null) AiCallOutcome(parsed, null)
                else {
                    AppLogger.w("AiQueryEngine", "generateContent unparseable JSON for $modelName: ${nonThoughtText.take(300)}")
                    AiCallOutcome(null, "AI returned an unreadable response — showing standard search")
                }
            }
        } catch (e: Exception) {
            if (e is SocketTimeoutException || e is InterruptedIOException) {
                AiCallOutcome(null, "AI search timed out — showing standard search", isTimeout = true)
            } else {
                AppLogger.w("AiQueryEngine", "generateContent exception for $modelName: ${e.message}")
                AiCallOutcome(null, "AI search could not connect — showing standard search")
            }
        }
    }

    private suspend fun resolveWithOpenRouter(
        query: String,
        apiKey: String
    ): Pair<AiQueryResult?, String?> {
            return try {
                val prompt = buildSearchPrompt(query)

                val payload = buildJsonObject {
                    put("model", "google/gemini-2.0-flash-001")
                    put("max_tokens", 512)
                    put("messages", buildJsonArray {
                        add(buildJsonObject {
                            put("role", "user")
                            put("content", prompt)
                        })
                    })
                }

                val request = Request.Builder()
                    .url("https://openrouter.ai/api/v1/chat/completions")
                    .header("Authorization", "Bearer $apiKey")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                client.newBuilder().callTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val err = classifyHttpError(response.code, rawBody)
                        AppLogger.w("AiQueryEngine", "OpenRouter HTTP ${response.code}: ${rawBody.take(300)}")
                        return null to err
                    }
                    val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                        ?: return null to "AI returned an unreadable response — showing standard search"
                    val choices = root["choices"]?.jsonArray
                        ?: return null to "AI returned an unreadable response — showing standard search"
                    val content = choices.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                        ?.get("content")?.jsonPrimitive?.contentOrNull
                        ?: return null to "AI returned an unreadable response — showing standard search"

                    val parsed = parseAiResponseJson(content, usedModel = "openrouter")
                    if (parsed != null) parsed to null
                    else null to "AI returned an unreadable response — showing standard search"
                }
            } catch (e: Exception) {
                val msg = if (e is SocketTimeoutException || e is InterruptedIOException) {
                    "AI search timed out — showing standard search"
                } else {
                    AppLogger.w("AiQueryEngine", "OpenRouter error: ${e.message}")
                    "AI search could not connect — showing standard search"
                }
                null to msg
            }
    }

    private fun extractFirstJsonObject(raw: String): String? {
        val cleaned = raw
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until cleaned.length) {
            val ch = cleaned[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) return cleaned.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun parseAiResponseJson(rawText: String, usedModel: String? = null): AiQueryResult? {
        return try {
            val jsonSlice = extractFirstJsonObject(rawText) ?: rawText.trim()
            val obj: JsonObject = json.parseToJsonElement(jsonSlice).jsonObject

            val titleList = buildList {
                val arr = obj["titles"] as? JsonArray
                arr?.forEach { el ->
                    el.jsonPrimitive.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
                obj["title"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let { single ->
                    if (none { it.equals(single, ignoreCase = true) }) add(0, single)
                }
            }.distinctBy { it.lowercase() }.take(5)

            if (titleList.isEmpty()) return null

            val typeStr = obj["mediaType"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase()
            val detectedType = typeStr?.takeIf { it != "NULL" && it != "ALL" }?.let {
                runCatching { MediaType.valueOf(it) }.getOrNull()
            }
            val explanation = obj["explanation"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }

            AiQueryResult(
                resolvedTitle = titleList.first(),
                resolvedTitles = titleList,
                detectedType = detectedType,
                isAiResolved = true,
                explanation = explanation,
                usedModel = usedModel
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveWithLocalHeuristics(query: String): AiQueryResult {
        var cleaned = query.trim()
        var detectedType: MediaType? = null

        val lower = query.lowercase()
        when {
            "fanfic" in lower || "ao3" in lower || "spacebattles" in lower || "sufficient velocity" in lower || "ff.net" in lower ->
                detectedType = MediaType.FANFICTION
            "visual novel" in lower || Regex("\\bvn\\b").containsMatchIn(lower) ->
                detectedType = MediaType.VISUAL_NOVEL
            "anime" in lower -> detectedType = MediaType.ANIME
            "manga" in lower || "manhwa" in lower || "manhua" in lower -> detectedType = MediaType.MANGA
            "novel" in lower || "light novel" in lower || "web novel" in lower -> detectedType = MediaType.NOVEL
            "book" in lower -> detectedType = MediaType.BOOK
            "comic" in lower -> detectedType = MediaType.COMIC
            "show" in lower || "series" in lower || "tv" in lower -> detectedType = MediaType.SHOW
            "movie" in lower || "film" in lower -> detectedType = MediaType.MOVIE
            "game" in lower || "rpg" in lower -> detectedType = MediaType.GAME
        }

        val prefixes = listOf(
            "that anime where", "the anime where", "anime with", "anime about",
            "that manga where", "the manga where", "manga about", "manga with",
            "that novel where", "the novel where", "novel about", "novel with",
            "that book where", "the book where", "book about", "book with",
            "that show where", "the show where", "show about", "show with", "tv show about",
            "that movie where", "the movie where", "movie about", "movie with",
            "that game where", "the game where", "game about", "game with",
            "that visual novel where", "vn about", "visual novel with",
            "find me", "search for", "look up", "what is the name of", "what's the name of"
        )

        for (prefix in prefixes) {
            if (cleaned.lowercase().startsWith(prefix)) {
                cleaned = cleaned.substring(prefix.length).trim()
                break
            }
        }

        val finalTitle = if (cleaned.isNotBlank()) cleaned else query
        return AiQueryResult(
            resolvedTitle = finalTitle,
            resolvedTitles = listOf(finalTitle),
            detectedType = detectedType,
            isAiResolved = false
        )
    }
}
