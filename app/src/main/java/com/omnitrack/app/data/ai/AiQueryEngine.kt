package com.omnitrack.app.data.ai

import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.network.NetworkPacer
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

/**
 * AI Natural Language Query Engine.
 * Resolves conversational, descriptive, or vague queries into top 3-5 matching canonical media
 * titles using Google Gemini 4 (Interactions API + generateContent fallback) or OpenRouter,
 * with local heuristic fallback and clean user-facing error diagnostics.
 */
class AiQueryEngine(
    private val client: OkHttpClient = com.omnitrack.app.data.network.NetworkClient.sharedClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun resolveQuery(
        rawQuery: String,
        geminiApiKey: String? = null,
        openRouterApiKey: String? = null,
        geminiModel: String? = null
    ): AiQueryResult = withContext(Dispatchers.IO) {
        val trimmed = rawQuery.trim()
        if (trimmed.length < 3) return@withContext AiQueryResult(resolvedTitle = trimmed)

        var lastErrorMsg: String? = null

        // 1. Try Gemini API first if configured
        val cleanGeminiKey = geminiApiKey?.trim().orEmpty()
        if (cleanGeminiKey.isNotEmpty()) {
            val (geminiResult, geminiError) = resolveWithGemini(trimmed, cleanGeminiKey, geminiModel)
            if (geminiResult != null) return@withContext geminiResult
            lastErrorMsg = geminiError
        }

        // 2. Try OpenRouter API if configured
        val cleanOpenRouterKey = openRouterApiKey?.trim().orEmpty()
        if (cleanOpenRouterKey.isNotEmpty() && lastErrorMsg?.contains("timed out", ignoreCase = true) != true) {
            val (openRouterResult, openRouterError) = resolveWithOpenRouter(trimmed, cleanOpenRouterKey)
            if (openRouterResult != null) return@withContext openRouterResult
            if (lastErrorMsg == null) lastErrorMsg = openRouterError
        }

        // 3. Smart Local Heuristic Fallback (preserving any API error message for clean UI notice)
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
    ): Pair<AiQueryResult?, String?> =
        NetworkPacer.withGeneralPacing {
            var bestError: String? = null
            try {
                val prompt = buildSearchPrompt(query)
                val preferred = preferredModel?.trim()?.takeIf { it.isNotBlank() } ?: "gemini-4-hydrogen"
                // One fast fallback only. Trying every model sequentially made one
                // slow response turn into minutes of waiting.
                val modelsToTry = listOf(preferred, "gemini-2.5-flash").distinct()

                for (modelName in modelsToTry) {
                    val isGemini4 = modelName.startsWith("gemini-4")
                    val isGemini3Or4 = isGemini4 || modelName.startsWith("gemini-3")

                    // A) Official Interactions API for Gemini 4 models (supports explicit low thinking_level)
                    if (isGemini4) {
                        val interOutcome = callGeminiInteractions(prompt, modelName, apiKey)
                        if (interOutcome.first != null) return@withGeneralPacing interOutcome.first to null
                        if (interOutcome.second != null && bestError == null) {
                            bestError = interOutcome.second
                        }
                        if (interOutcome.second?.contains("timed out", ignoreCase = true) == true) {
                            return@withGeneralPacing null to interOutcome.second
                        }
                    }

                    // B) Standard generateContent REST API with low thinking + generous token budget
                    val genOutcome = callGeminiGenerateContent(
                        prompt = prompt,
                        modelName = modelName,
                        apiKey = apiKey,
                        useThinkingLevelLow = isGemini3Or4,
                        disableThinkingBudget25 = modelName.startsWith("gemini-2.5")
                    )
                    if (genOutcome.first != null) return@withGeneralPacing genOutcome.first to null
                    if (genOutcome.second?.contains("timed out", ignoreCase = true) == true) {
                        return@withGeneralPacing null to genOutcome.second
                    }
                    if (genOutcome.second != null) {
                        // Prefer quota/auth message over generic 404s if a fallback fails too
                        val candidateErr = genOutcome.second!!
                        if (bestError == null || "limit" in candidateErr.lowercase() || "key" in candidateErr.lowercase()) {
                            bestError = candidateErr
                        }
                    }
                }
                null to (bestError ?: "AI returned an unreadable response — showing standard search")
            } catch (e: Exception) {
                val msg = when (e) {
                    is SocketTimeoutException, is InterruptedIOException ->
                        "AI search timed out — showing standard search"
                    else -> {
                        AppLogger.w("AiQueryEngine", "Gemini resolve failed: ${e.message}")
                        "AI search could not connect — showing standard search"
                    }
                }
                null to msg
            }
        }

    private fun callGeminiInteractions(
        prompt: String,
        modelName: String,
        apiKey: String
    ): Pair<AiQueryResult?, String?> {
        return try {
            val payload = buildJsonObject {
                put("model", modelName)
                put("input", prompt)
                put("generation_config", buildJsonObject {
                    put("thinking_level", "low")
                    put("temperature", 0.2)
                    put("max_output_tokens", 512)
                })
            }
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/interactions")
                .header("x-goog-api-key", apiKey)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val err = classifyHttpError(response.code, rawBody)
                    AppLogger.w("AiQueryEngine", "Interactions HTTP ${response.code} for $modelName: ${rawBody.take(300)}")
                    return null to err
                }
                val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                    ?: return null to "AI returned an unreadable response — showing standard search"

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
                    return null to "AI returned an unreadable response — showing standard search"
                }

                val parsed = parseAiResponseJson(finalText, usedModel = modelName)
                if (parsed != null) parsed to null
                else {
                    AppLogger.w("AiQueryEngine", "Interactions unparseable JSON for $modelName: ${finalText.take(300)}")
                    null to "AI returned an unreadable response — showing standard search"
                }
            }
        } catch (e: Exception) {
            if (e is SocketTimeoutException || e is InterruptedIOException) {
                null to "AI search timed out — showing standard search"
            } else {
                AppLogger.w("AiQueryEngine", "Interactions error for $modelName: ${e.message}")
                null to null
            }
        }
    }

    private fun callGeminiGenerateContent(
        prompt: String,
        modelName: String,
        apiKey: String,
        useThinkingLevelLow: Boolean,
        disableThinkingBudget25: Boolean
    ): Pair<AiQueryResult?, String?> {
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
                    put("maxOutputTokens", 512)
                    if (useThinkingLevelLow) {
                        put("thinkingConfig", buildJsonObject {
                            put("thinkingLevel", "LOW")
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

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val err = classifyHttpError(response.code, rawBody)
                    AppLogger.w("AiQueryEngine", "generateContent HTTP ${response.code} for $modelName: ${rawBody.take(300)}")
                    return null to err
                }
                val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                    ?: return null to "AI returned an unreadable response — showing standard search"
                val candidates = root["candidates"]?.jsonArray
                if (candidates.isNullOrEmpty()) {
                    AppLogger.w("AiQueryEngine", "generateContent no candidates for $modelName: ${rawBody.take(300)}")
                    return null to "AI returned an unreadable response — showing standard search"
                }
                val candidate = candidates.firstOrNull()?.jsonObject
                val parts = candidate?.get("content")?.jsonObject?.get("parts")?.jsonArray
                if (parts.isNullOrEmpty()) {
                    AppLogger.w("AiQueryEngine", "generateContent empty parts for $modelName: ${rawBody.take(300)}")
                    return null to "AI returned an unreadable response — showing standard search"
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
                    return null to "AI returned an unreadable response — showing standard search"
                }

                val parsed = parseAiResponseJson(nonThoughtText, usedModel = modelName)
                if (parsed != null) parsed to null
                else {
                    AppLogger.w("AiQueryEngine", "generateContent unparseable JSON for $modelName: ${nonThoughtText.take(300)}")
                    null to "AI returned an unreadable response — showing standard search"
                }
            }
        } catch (e: Exception) {
            if (e is SocketTimeoutException || e is InterruptedIOException) {
                null to "AI search timed out — showing standard search"
            } else {
                AppLogger.w("AiQueryEngine", "generateContent exception for $modelName: ${e.message}")
                null to "AI search could not connect — showing standard search"
            }
        }
    }

    private suspend fun resolveWithOpenRouter(
        query: String,
        apiKey: String
    ): Pair<AiQueryResult?, String?> =
        NetworkPacer.withGeneralPacing {
            try {
                val prompt = buildSearchPrompt(query)

                val payload = buildJsonObject {
                    put("model", "google/gemini-2.0-flash-001")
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

                client.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val err = classifyHttpError(response.code, rawBody)
                        AppLogger.w("AiQueryEngine", "OpenRouter HTTP ${response.code}: ${rawBody.take(300)}")
                        return@withGeneralPacing null to err
                    }
                    val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                        ?: return@withGeneralPacing null to "AI returned an unreadable response — showing standard search"
                    val choices = root["choices"]?.jsonArray
                        ?: return@withGeneralPacing null to "AI returned an unreadable response — showing standard search"
                    val content = choices.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                        ?.get("content")?.jsonPrimitive?.contentOrNull
                        ?: return@withGeneralPacing null to "AI returned an unreadable response — showing standard search"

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
