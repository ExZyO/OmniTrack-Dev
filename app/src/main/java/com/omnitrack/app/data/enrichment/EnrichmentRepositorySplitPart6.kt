package com.omnitrack.app.data.enrichment

import com.omnitrack.app.util.AppLogger
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.AnimeAiringSchedule
import com.omnitrack.app.data.model.AnimeCharacterDetail
import com.omnitrack.app.data.model.AnimeCharacterAppearance
import com.omnitrack.app.data.model.AnimeCharacterVoiceActor
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeEnrichedDetails
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.AnimeVoiceActorDetail
import com.omnitrack.app.data.model.StaffProductionCreditItem
import com.omnitrack.app.data.model.VoiceActorRoleItem
import com.omnitrack.app.data.model.UserProfileData
import com.omnitrack.app.data.model.UserFavoriteMedia
import com.omnitrack.app.data.model.UserFavoriteCharacter
import com.omnitrack.app.data.model.UserFavoriteStaff
import com.omnitrack.app.data.model.UserActivityDay
import com.omnitrack.app.data.model.UserStatSet
import com.omnitrack.app.data.model.UserStatEntry
import com.omnitrack.app.data.model.UserMediaListItem
import com.omnitrack.app.data.network.NetworkPacer
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.sync.TrackerTokenManager
import com.omnitrack.app.ui.screens.detail.components.MediaTrailer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// Split from EnrichmentRepository.kt (pure move, no behaviour change). See review packet.

internal suspend fun EnrichmentRepository.fetchAnimeDetailsImpl(
    anilistId: Long? = null,
    malId: Long? = null,
    title: String? = null,
    existingSeasonsCount: Int = 1,
    mediaType: MediaType = MediaType.ANIME
): AnimeEnrichedDetails? = withContext(Dispatchers.IO) {
    try {
        fun buildMediaQuery(withNovelFormat: Boolean): String {
            val formatClause = if (withNovelFormat) ", format: NOVEL" else ""
            return """
            query (${'$'}id: Int, ${'$'}idMal: Int, ${'$'}search: String, ${'$'}type: MediaType) {
              Media(id: ${'$'}id, idMal: ${'$'}idMal, search: ${'$'}search, type: ${'$'}type$formatClause) {
                id
                idMal
                title {
                  romaji
                  english
                  native
                }
                format
                status
                season
                seasonYear
                source
                countryOfOrigin
                startDate {
                  year
                  month
                  day
                }
                endDate {
                  year
                  month
                  day
                }
                externalLinks {
                  id
                  url
                  site
                  type
                  icon
                  color
                }
                synonyms
                duration
                popularity
                favourites
                description(asHtml: false)
                bannerImage
                coverImage {
                  large
                  extraLarge
                }
                averageScore
                episodes
                chapters
                volumes
                genres
                tags {
                  id
                  name
                  rank
                  isMediaSpoiler
                  isGeneralSpoiler
                }
                nextAiringEpisode {
                  episode
                  airingAt
                  timeUntilAiring
                }
                characters(sort: [ROLE, RELEVANCE, ID], perPage: 25) {
                  edges {
                    role
                    node {
                      id
                      name {
                        full
                      }
                      image {
                        large
                      }
                    }
                    voiceActors(language: JAPANESE) {
                      id
                      name {
                        full
                      }
                      image {
                        large
                      }
                      languageV2
                    }
                  }
                }
                staff(sort: [RELEVANCE, ID], perPage: 25) {
                  edges {
                    role
                    node {
                      id
                      name {
                        full
                        native
                      }
                      image {
                        large
                      }
                    }
                  }
                }
                relations {
                  edges {
                    relationType
                    node {
                      id
                      idMal
                      title {
                        romaji
                        english
                      }
                      format
                      type
                      status
                      startDate {
                        year
                        month
                      }
                      bannerImage
                      coverImage {
                        large
                        extraLarge
                      }
                      relations {
                        edges {
                          relationType
                          node {
                            id
                            idMal
                            title {
                              romaji
                              english
                            }
                            format
                            type
                            status
                            startDate {
                              year
                              month
                            }
                            bannerImage
                            coverImage {
                              large
                              extraLarge
                            }
                          }
                        }
                      }
                    }
                  }
                }
                studios {
                  edges {
                    isMain
                    node {
                      id
                      name
                      isAnimationStudio
                    }
                  }
                }
              }
            }
        """.trimIndent()
        }

        val anilistMediaType = if (mediaType == MediaType.MANGA || mediaType == MediaType.NOVEL) "MANGA" else "ANIME"

        // Safe lookup: Only send ONE mutually exclusive variable to avoid AND-filtering in AniList
        val candidateVars = mutableListOf<JsonObject>()
        if (anilistId != null && anilistId > 0) {
            candidateVars.add(buildJsonObject {
                put("id", anilistId)
                put("type", anilistMediaType)
            })
        }
        if (malId != null && malId > 0) {
            candidateVars.add(buildJsonObject {
                put("idMal", malId)
                put("type", anilistMediaType)
            })
        }
        if (!title.isNullOrBlank()) {
            val strippedTitle = title.replace(Regex("""\s*\((Light Novel|Web Novel|Novel|LN|WN)\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
            val cleanTitle = strippedTitle.replace(Regex("[:\\-_–]"), " ").trim()
            val baseTitle = extractSeriesBaseTitle(strippedTitle)
            candidateVars.add(buildJsonObject {
                put("search", strippedTitle)
                put("type", anilistMediaType)
            })
            if (cleanTitle != strippedTitle) {
                candidateVars.add(buildJsonObject {
                    put("search", cleanTitle)
                    put("type", anilistMediaType)
                })
            }
            if (baseTitle != strippedTitle && baseTitle.length >= 3) {
                candidateVars.add(buildJsonObject {
                    put("search", baseTitle)
                    put("type", anilistMediaType)
                })
            }
        }

        for (vars in candidateVars) {
            val useNovelFormat = mediaType == MediaType.NOVEL && vars.containsKey("search")
            val jsonPayload = buildJsonObject {
                put("query", buildMediaQuery(useNovelFormat))
                put("variables", vars)
            }.toString()

            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(jsonPayload.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "OmniTrack/1.0")
                .build()

            val result = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val root = json.parseToJsonElement(body).jsonObject
                val media = root["data"]?.jsonObject?.get("Media")?.jsonObject ?: return@use null

                val resolvedId = media["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                val resolvedMalId = media["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()

                val mediaTitleObj = media["title"]?.jsonObject
                val mediaSynonyms = media["synonyms"]?.jsonArray.orEmpty().mapNotNull { it.cleanString() }
                val rawEnglishTitle = mediaTitleObj?.get("english").cleanString()
                val mediaRomajiTitle = mediaTitleObj?.get("romaji").cleanString()
                val mediaEnglishTitle = com.omnitrack.app.data.preferences.PreferenceManager.resolvePreferredEnglishTitle(
                    officialEnglish = rawEnglishTitle,
                    romaji = mediaRomajiTitle,
                    synonyms = mediaSynonyms
                )
                val mediaNativeTitle = mediaTitleObj?.get("native").cleanString()

                val mediaSynopsis = media["description"].cleanString()
                val mediaBanner = media["bannerImage"].cleanString()
                val mediaCover = media["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                    ?: media["coverImage"]?.jsonObject?.get("large").cleanString()
                val mediaScore = media["averageScore"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.let { it / 10f }
                val mediaEpisodes = media["episodes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaChapters = media["chapters"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaVolumes = media["volumes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaGenres = media["genres"]?.jsonArray.orEmpty().mapNotNull { it.cleanString() }
                if (vars.containsKey("search") && !title.isNullOrBlank()) {
                    val strippedQuery = title.replace(Regex("""\s*\((Light Novel|Web Novel|Novel|LN|WN)\)\s*$""", RegexOption.IGNORE_CASE), "").trim()
                    val candTitles = listOfNotNull(mediaEnglishTitle, mediaRomajiTitle, mediaNativeTitle) + mediaSynonyms
                    if (!isStrictAniListTitleMatch(strippedQuery, candTitles)) {
                        com.omnitrack.app.util.AppLogger.d(
                            "EnrichmentRepository",
                            "Rejected AniList fuzzy mismatch for '$title': got '$mediaEnglishTitle' / '$mediaRomajiTitle' (id=$resolvedId)"
                        )
                        return@use null
                    }
                }
                val mediaPopularity = media["popularity"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaFavourites = media["favourites"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaDuration = media["duration"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaFormat = media["format"].cleanString()
                val mediaStatus = media["status"].cleanString()
                val mediaSeason = media["season"].cleanString()
                val mediaSeasonYear = media["seasonYear"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaSource = media["source"].cleanString()
                val mediaCountryOfOrigin = media["countryOfOrigin"].cleanString()

                val startObj = media["startDate"]?.jsonObject
                val sYear = startObj?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val sMonth = startObj?.get("month")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val sDay = startObj?.get("day")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaStartDate = formatAniListDate(sYear, sMonth, sDay)

                val endObj = media["endDate"]?.jsonObject
                val eYear = endObj?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val eMonth = endObj?.get("month")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val eDay = endObj?.get("day")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                val mediaEndDate = formatAniListDate(eYear, eMonth, eDay)

                val externalLinkList = mutableListOf<com.omnitrack.app.data.model.ExternalLinkItem>()
                val extEdges = media["externalLinks"]?.jsonArray.orEmpty()
                for (elem in extEdges) {
                    val obj = elem.jsonObject
                    val eId = obj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    val eUrl = obj["url"].cleanString() ?: continue
                    val eSite = obj["site"].cleanString() ?: continue
                    val eType = obj["type"].cleanString()
                    val eIcon = obj["icon"].cleanString()
                    val eColor = obj["color"].cleanString()
                    externalLinkList.add(
                        com.omnitrack.app.data.model.ExternalLinkItem(
                            id = eId,
                            url = eUrl,
                            site = eSite,
                            type = eType,
                            icon = eIcon,
                            color = eColor
                        )
                    )
                }

                val tagList = mutableListOf<com.omnitrack.app.data.model.AnimeTagItem>()
                val tagsArray = media["tags"]?.jsonArray.orEmpty()
                for (tElem in tagsArray) {
                    val tObj = tElem.jsonObject
                    val tId = tObj["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    val tName = tObj["name"].cleanString() ?: continue
                    val tRank = tObj["rank"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val isMediaSpoiler = tObj["isMediaSpoiler"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                    val isGeneralSpoiler = tObj["isGeneralSpoiler"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                    tagList.add(
                        com.omnitrack.app.data.model.AnimeTagItem(
                            id = tId,
                            name = tName,
                            rank = tRank,
                            isMediaSpoiler = isMediaSpoiler,
                            isGeneralSpoiler = isGeneralSpoiler
                        )
                    )
                }

                // 1. Next Airing
                val nextAiringObj = media["nextAiringEpisode"]?.let { if (it is JsonObject) it else null }
                val airingSchedule = if (nextAiringObj != null) {
                    val ep = nextAiringObj["episode"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val at = nextAiringObj["airingAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    if (ep != null && at != null) {
                        AnimeAiringSchedule(episodeNumber = ep, airingAtEpochSeconds = at)
                    } else null
                } else null

                // 2. Characters & Seiyuu (sort: [ROLE, RELEVANCE, ID])
                val charList = mutableListOf<AnimeCharacterItem>()
                val charEdges = media["characters"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                for (edgeElem in charEdges) {
                    val edge = edgeElem.jsonObject
                    val role = edge["role"].cleanString() ?: "SUPPORT"
                    val node = edge["node"]?.jsonObject ?: continue
                    val charId = node["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    val charName = node["name"]?.jsonObject?.get("full").cleanString() ?: continue
                    val charImg = node["image"]?.jsonObject?.get("large").cleanString()

                    val vaEdges = edge["voiceActors"]?.jsonArray.orEmpty()
                    val primaryVa = vaEdges.firstOrNull()?.jsonObject
                    val vaId = primaryVa?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    val vaName = primaryVa?.get("name")?.jsonObject?.get("full").cleanString()
                    val vaImg = primaryVa?.get("image")?.jsonObject?.get("large").cleanString()
                    val vaLang = primaryVa?.get("languageV2").cleanString() ?: "Japanese"

                    charList.add(
                        AnimeCharacterItem(
                            characterId = charId,
                            characterName = charName,
                            characterRole = role,
                            characterImageUrl = charImg,
                            voiceActorId = vaId,
                            voiceActorName = vaName,
                            voiceActorImageUrl = vaImg,
                            voiceActorLanguage = if (vaLang.contains("Japan", ignoreCase = true)) "JP" else vaLang.take(2).uppercase()
                        )
                    )
                }

                // 2b. Production Staff (Director, Original Creator, Music, Character Design, etc.)
                val staffList = mutableListOf<AnimeStaffItem>()
                val staffEdges = media["staff"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                for (edgeElem in staffEdges) {
                    val edge = edgeElem.jsonObject
                    val sRole = edge["role"].cleanString() ?: continue
                    val node = edge["node"]?.jsonObject ?: continue
                    val sId = node["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    val sName = node["name"]?.jsonObject?.get("full").cleanString() ?: continue
                    val sNative = node["name"]?.jsonObject?.get("native").cleanString()
                    val sImg = node["image"]?.jsonObject?.get("large").cleanString()

                    staffList.add(
                        AnimeStaffItem(
                            staffId = sId,
                            name = sName,
                            nativeName = sNative,
                            role = sRole,
                            imageUrl = sImg
                        )
                    )
                }

                // 3. Franchise & Relations with smart season deduplication and multi-season mapping
                val relationList = mutableListOf<AnimeRelationItem>()
                val relEdges = media["relations"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                val baseTitleNorm = (title ?: "").lowercase().replace(Regex("[^a-z0-9]"), "")
                val seasonAniListMap = mutableMapOf<Int, Long>()
                val seasonMalMap = mutableMapOf<Int, Long>()

                fun parseSeasonNumber(text: String?): Int? {
                    if (text.isNullOrBlank()) return null
                    val m1 = Regex("""(?i)\bseason\s*(\d+)\b""").find(text)
                    if (m1 != null) return m1.groupValues[1].toIntOrNull()
                    val m2 = Regex("""(?i)\b(\d+)(?:st|nd|rd|th)\s*season\b""").find(text)
                    if (m2 != null) return m2.groupValues[1].toIntOrNull()
                    return null
                }

                val rootTitle = mediaEnglishTitle ?: mediaRomajiTitle ?: title ?: ""
                val rootSeason = parseSeasonNumber(rootTitle) ?: 1
                if (resolvedId != null && resolvedId > 0) {
                    seasonAniListMap[rootSeason] = resolvedId
                }
                if (resolvedMalId != null && resolvedMalId > 0) {
                    seasonMalMap[rootSeason] = resolvedMalId
                }

                for (edgeElem in relEdges) {
                    val edge = edgeElem.jsonObject
                    val relType = edge["relationType"].cleanString() ?: continue
                    val node = edge["node"]?.jsonObject ?: continue
                    val relId = node["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    val relIdMal = node["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    val relFormat = node["format"].cleanString() ?: "TV"
                    val relTypeCategory = node["type"].cleanString() ?: "ANIME"
                    val english = node["title"]?.jsonObject?.get("english").cleanString()
                    val romaji = node["title"]?.jsonObject?.get("romaji").cleanString()
                    val relTitle = english ?: romaji ?: "Unknown Title"
                    val relBanner = node["bannerImage"].cleanString()
                    val cover = node["coverImage"]?.jsonObject?.get("extraLarge").cleanString()
                        ?: node["coverImage"]?.jsonObject?.get("large").cleanString()
                    val year = node["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()

                    // Extract per-season AniList ID from Level 1 relation
                    val sNum = parseSeasonNumber(relTitle)
                    var assignedParentSeason: Int? = sNum
                    if (sNum != null && sNum > 0) {
                        if (!seasonAniListMap.containsKey(sNum)) {
                            seasonAniListMap[sNum] = relId
                        }
                        if (relIdMal != null && relIdMal > 0 && !seasonMalMap.containsKey(sNum)) {
                            seasonMalMap[sNum] = relIdMal
                        }
                    } else if (relFormat in listOf("TV", "TV_SHORT", "ONA") && relType == "SEQUEL") {
                        val seqNum = if (!seasonAniListMap.containsKey(2)) 2 else ((seasonAniListMap.keys.maxOrNull() ?: 1) + 1)
                        assignedParentSeason = seqNum
                        seasonAniListMap[seqNum] = relId
                        if (relIdMal != null && relIdMal > 0 && !seasonMalMap.containsKey(seqNum)) {
                            seasonMalMap[seqNum] = relIdMal
                        }
                    } else if (relType in listOf("SIDE_STORY", "SPECIAL", "OVA")) {
                        if (!seasonAniListMap.containsKey(0)) {
                            seasonAniListMap[0] = relId
                        }
                        if (relIdMal != null && relIdMal > 0 && !seasonMalMap.containsKey(0)) {
                            seasonMalMap[0] = relIdMal
                        }
                    }

                    // Inspect Level 2 nested relations for multi-season TV anime:
                    // Traversed on ADAPTATION (e.g. Manga/Novel linking all seasons) or SEQUEL/PREQUEL/PARENT
                    if (relType in listOf("ADAPTATION", "SEQUEL", "PREQUEL", "PARENT")) {
                        val childEdges = node["relations"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                        for (childElem in childEdges) {
                            val cEdge = childElem.jsonObject
                            val cRelType = cEdge["relationType"].cleanString() ?: continue
                            val cNode = cEdge["node"]?.jsonObject ?: continue
                            val cId = cNode["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                            val cIdMal = cNode["idMal"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                            val cFormat = cNode["format"].cleanString() ?: "TV"
                            val cType = cNode["type"].cleanString() ?: "ANIME"
                            val cEng = cNode["title"]?.jsonObject?.get("english").cleanString()
                            val cRom = cNode["title"]?.jsonObject?.get("romaji").cleanString()
                            val cTitle = cEng ?: cRom ?: ""

                            if (cType.equals("ANIME", ignoreCase = true) && cFormat in listOf("TV", "TV_SHORT", "ONA")) {
                                val cNum = parseSeasonNumber(cTitle)
                                if (cNum != null && cNum > 0) {
                                    if (!seasonAniListMap.containsKey(cNum)) {
                                        seasonAniListMap[cNum] = cId
                                    }
                                    if (cIdMal != null && cIdMal > 0 && !seasonMalMap.containsKey(cNum)) {
                                        seasonMalMap[cNum] = cIdMal
                                    }
                                } else if (cRelType == "SEQUEL" && relType == "SEQUEL" && assignedParentSeason != null) {
                                    val nextSeqSeason = assignedParentSeason + 1
                                    if (!seasonAniListMap.containsKey(nextSeqSeason)) {
                                        seasonAniListMap[nextSeqSeason] = cId
                                    }
                                    if (cIdMal != null && cIdMal > 0 && !seasonMalMap.containsKey(nextSeqSeason)) {
                                        seasonMalMap[nextSeqSeason] = cIdMal
                                    }
                                } else if (cRelType in listOf("ADAPTATION", "PREQUEL") && !seasonAniListMap.containsKey(1)) {
                                    val cYear = cNode["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                                    if (cYear == null || (year != null && cYear <= year)) {
                                        seasonAniListMap[1] = cId
                                        if (cIdMal != null && cIdMal > 0 && !seasonMalMap.containsKey(1)) {
                                            seasonMalMap[1] = cIdMal
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Determine Target MediaType
                    val targetMediaType = when (relTypeCategory.uppercase()) {
                        "MANGA" -> if (relFormat.equals("NOVEL", ignoreCase = true)) MediaType.NOVEL else MediaType.MANGA
                        else -> if (relFormat.equals("MOVIE", ignoreCase = true)) MediaType.MOVIE else MediaType.ANIME
                    }

                    // Smart Season Deduplication (Safeguard 3):
                    // If multi-season TMDb data exists (existingSeasonsCount > 1), filter out TV relations where
                    // relType is SEQUEL, PREQUEL, or PARENT UNLESS the base franchise title differs (e.g. Naruto -> Boruto).
                    if (existingSeasonsCount > 1 && relFormat.equals("TV", ignoreCase = true)) {
                        val isStandardSeasonRel = relType in listOf("SEQUEL", "PREQUEL", "PARENT")
                        if (isStandardSeasonRel) {
                            val relTitleNorm = relTitle.lowercase().replace(Regex("[^a-z0-9]"), "")
                            val isSameFranchiseBase = relTitleNorm.startsWith(baseTitleNorm) || baseTitleNorm.startsWith(relTitleNorm)
                            if (isSameFranchiseBase) {
                                // Skip redundant season already handled by seasons dropdown
                                continue
                            }
                        }
                    }

                    relationList.add(
                        AnimeRelationItem(
                            id = relId,
                            title = relTitle,
                            relationType = relType,
                            format = relFormat,
                            coverUrl = cover,
                            bannerUrl = relBanner,
                            year = year,
                            mediaType = targetMediaType
                        )
                    )
                }

                AppLogger.d("EnrichmentRepository", "Discovered seasonAniListIds for '$title': $seasonAniListMap, seasonMalIds: $seasonMalMap")

                // 4. Studios & Networks
                val studioList = mutableListOf<String>()
                val allStudioList = mutableListOf<com.omnitrack.app.data.model.AnimeStudioItem>()
                val studioEdges = media["studios"]?.jsonObject?.get("edges")?.jsonArray.orEmpty()
                for (edgeElem in studioEdges) {
                    val edgeObj = edgeElem.jsonObject
                    val isMain = edgeObj["isMain"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                    val node = edgeObj["node"]?.jsonObject ?: continue
                    val stId = node["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: continue
                    val isAnim = node["isAnimationStudio"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                    val studioName = node["name"].cleanString() ?: continue
                    if (isAnim && studioName.isNotBlank()) {
                        studioList.add(studioName)
                    }
                    allStudioList.add(
                        com.omnitrack.app.data.model.AnimeStudioItem(
                            id = stId,
                            name = studioName,
                            isAnimationStudio = isAnim,
                            isMain = isMain
                        )
                    )
                }

                AnimeEnrichedDetails(
                    anilistId = resolvedId,
                    malId = resolvedMalId,
                    englishTitle = mediaEnglishTitle,
                    romajiTitle = mediaRomajiTitle,
                    nativeTitle = mediaNativeTitle,
                    synonyms = mediaSynonyms,
                    characters = charList,
                    staff = staffList,
                    relations = relationList,
                    nextAiring = airingSchedule,
                    animationStudios = studioList,
                    allStudios = allStudioList,
                    synopsis = mediaSynopsis,
                    bannerUrl = mediaBanner,
                    coverUrl = mediaCover,
                    averageScore = mediaScore,
                    popularity = mediaPopularity,
                    favourites = mediaFavourites,
                    durationMinutes = mediaDuration,
                    totalEpisodes = mediaEpisodes,
                    totalChapters = mediaChapters,
                    totalVolumes = mediaVolumes,
                    genres = mediaGenres,
                    tags = tagList,
                    seasonAniListIds = seasonAniListMap,
                    seasonMalIds = seasonMalMap,
                    format = mediaFormat,
                    season = mediaSeason,
                    seasonYear = mediaSeasonYear,
                    source = mediaSource,
                    countryOfOrigin = mediaCountryOfOrigin,
                    startDate = mediaStartDate,
                    endDate = mediaEndDate,
                    externalLinks = externalLinkList
                )
            }

            if (result != null) return@withContext result
        }

        null
    } catch (_: Exception) {
        null
    }
}

internal fun EnrichmentRepository.stripNovelEditionSuffix(title: String): String {
    return title.replace(Regex("""\s*[\(\[](Light Novel|Web Novel|Novel|LN|WN)[\)\]]\s*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*\(Novel\)\s*""", RegexOption.IGNORE_CASE), " ")
        .trim()
}
