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

import com.omnitrack.app.data.enrichment.EnrichmentRepository.*
internal suspend fun EnrichmentRepository.fetchAniListUserProfileImpl(
    username: String? = null,
    userId: Int? = null,
    userAuthToken: String? = null
): UserProfileData? = withContext(Dispatchers.IO) {
    if (username.isNullOrBlank() && (userId == null || userId <= 0)) return@withContext null

    val query = """
        query (${'$'}name: String, ${'$'}id: Int) {
          User(name: ${'$'}name, id: ${'$'}id) {
            id
            name
            about(asHtml: false)
            avatar {
              large
            }
            bannerImage
            isFollowing
            isFollower
            stats {
              activityHistory {
                date
                amount
                level
              }
            }
            statistics {
              anime {
                count
                meanScore
                standardDeviation
                minutesWatched
                episodesWatched
                scores(limit: 30) { count meanScore minutesWatched chaptersRead score }
                formats(limit: 20) { count meanScore minutesWatched chaptersRead format }
                statuses(limit: 10) { count meanScore minutesWatched chaptersRead status }
                lengths(limit: 20) { count meanScore minutesWatched chaptersRead length }
                releaseYears(limit: 30) { count meanScore minutesWatched chaptersRead releaseYear }
                startYears(limit: 30) { count meanScore minutesWatched chaptersRead startYear }
                genres(limit: 30) { count meanScore minutesWatched chaptersRead genre }
                tags(limit: 30) { count meanScore minutesWatched chaptersRead tag { id name } }
                countries(limit: 15) { count meanScore minutesWatched chaptersRead country }
                voiceActors(limit: 25) { count meanScore minutesWatched chaptersRead voiceActor { id name { userPreferred full } } }
                staff(limit: 25) { count meanScore minutesWatched chaptersRead staff { id name { userPreferred full } } }
                studios(limit: 25) { count meanScore minutesWatched chaptersRead studio { id name } }
              }
              manga {
                count
                meanScore
                standardDeviation
                chaptersRead
                volumesRead
                scores(limit: 30) { count meanScore minutesWatched chaptersRead score }
                formats(limit: 20) { count meanScore minutesWatched chaptersRead format }
                statuses(limit: 10) { count meanScore minutesWatched chaptersRead status }
                releaseYears(limit: 30) { count meanScore minutesWatched chaptersRead releaseYear }
                startYears(limit: 30) { count meanScore minutesWatched chaptersRead startYear }
                genres(limit: 30) { count meanScore minutesWatched chaptersRead genre }
                tags(limit: 30) { count meanScore minutesWatched chaptersRead tag { id name } }
                countries(limit: 15) { count meanScore minutesWatched chaptersRead country }
                staff(limit: 25) { count meanScore minutesWatched chaptersRead staff { id name { userPreferred full } } }
              }
            }
            favourites {
              anime {
                nodes {
                  id
                  title { userPreferred english romaji }
                  coverImage { large extraLarge }
                  format
                }
              }
              manga {
                nodes {
                  id
                  title { userPreferred english romaji }
                  coverImage { large extraLarge }
                  format
                }
              }
              characters {
                nodes {
                  id
                  name { full }
                  image { large }
                }
              }
              staff {
                nodes {
                  id
                  name { full }
                  image { large }
                }
              }
            }
          }
          Page(page: 1, perPage: 25) {
            activities(userId: ${'$'}id, sort: ID_DESC) {
              ... on ListActivity {
                id
                type
                status
                progress
                createdAt
                media {
                  id
                  type
                  title { userPreferred english }
                  coverImage { medium large }
                }
              }
              ... on TextActivity {
                id
                type
                text(asHtml: false)
                createdAt
              }
              ... on MessageActivity {
                id
                type
                message(asHtml: false)
                createdAt
                messenger { name }
              }
            }
          }
        }
    """.trimIndent()

    val vars = buildJsonObject {
        if (userId != null && userId > 0) put("id", userId)
        else if (!username.isNullOrBlank()) put("name", username)
    }

    try {
        val jsonPayload = buildJsonObject {
            put("query", query)
            put("variables", vars)
        }.toString()

        val reqBuilder = Request.Builder()
            .url("https://graphql.anilist.co")
            .post(jsonPayload.toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "OmniTrack/1.0")

        if (!userAuthToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $userAuthToken")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body?.string() ?: return@use null
            val root = json.parseToJsonElement(body).jsonObject
            val userObj = root["data"]?.jsonObject?.get("User")?.jsonObject ?: return@use null

            val id = userObj["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@use null
            val name = userObj["name"].cleanString() ?: "User"
            val about = userObj["about"].cleanString()
            val avatar = userObj["avatar"]?.jsonObject?.get("large").cleanString()
            val banner = userObj["bannerImage"].cleanString()
            val isFollowing = userObj["isFollowing"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
            val isFollower = userObj["isFollower"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false

            val stats = userObj["statistics"]?.jsonObject
            val aStats = stats?.get("anime")?.jsonObject
            val aCount = aStats?.get("count")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            val aMean = aStats?.get("meanScore")?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
            val aMins = aStats?.get("minutesWatched")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val aDays = aMins / (60.0 * 24.0)
            val aEps = aStats?.get("episodesWatched")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0

            val mStats = stats?.get("manga")?.jsonObject
            val mCount = mStats?.get("count")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            val mMean = mStats?.get("meanScore")?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f
            val mChaps = mStats?.get("chaptersRead")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0

            val genresList = mutableListOf<Pair<String, Int>>()
            aStats?.get("genres")?.jsonArray.orEmpty().forEach { gElem ->
                val gObj = gElem.jsonObject
                val gName = gObj["genre"].cleanString()
                val gCnt = gObj["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                if (gName != null) genresList.add(gName to gCnt)
            }

            val scoreMap = mutableMapOf<Int, Int>()
            for (i in 1..10) scoreMap[i] = 0
            aStats?.get("scores")?.jsonArray.orEmpty().forEach { sElem ->
                val sObj = sElem.jsonObject
                val sVal = sObj["score"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                val sCnt = sObj["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                if (sVal > 0 && sCnt > 0) {
                    val norm = if (sVal > 10) (sVal / 10).coerceIn(1, 10) else sVal.coerceIn(1, 10)
                    scoreMap[norm] = (scoreMap[norm] ?: 0) + sCnt
                }
            }
            val scoreList = scoreMap.toList().sortedBy { it.first }

            val statusList = mutableListOf<Pair<String, Int>>()
            aStats?.get("statuses")?.jsonArray.orEmpty().forEach { sElem ->
                val sObj = sElem.jsonObject
                val sName = sObj["status"].cleanString() ?: return@forEach
                val sCnt = sObj["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                statusList.add(sName to sCnt)
            }

            val formatList = mutableListOf<Pair<String, Int>>()
            aStats?.get("formats")?.jsonArray.orEmpty().forEach { fElem ->
                val fObj = fElem.jsonObject
                val fName = fObj["format"].cleanString() ?: return@forEach
                val fCnt = fObj["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                formatList.add(fName to fCnt)
            }

            val actList = mutableListOf<com.omnitrack.app.data.model.UserActivityItem>()
            val activitiesJson = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("activities")?.jsonArray.orEmpty()
            activitiesJson.forEach { aElem ->
                val aObj = aElem.jsonObject
                val aId = aObj["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@forEach
                val aType = aObj["type"].cleanString() ?: "ACTIVITY"
                val aCreated = aObj["createdAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                val diff = (System.currentTimeMillis() / 1000) - aCreated
                val timeAgo = when {
                    diff < 60 -> "Just now"
                    diff < 3600 -> "${diff / 60}m ago"
                    diff < 86400 -> "${diff / 3600}h ago"
                    diff < 604800 -> "${diff / 86400}d ago"
                    else -> "${diff / 604800}w ago"
                }
                val mObj = aObj["media"]?.jsonObject
                val mId = mObj?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                val mTypeStr = mObj?.get("type").cleanString()
                val mType = if (mTypeStr.equals("MANGA", ignoreCase = true)) com.omnitrack.app.data.model.MediaType.MANGA else com.omnitrack.app.data.model.MediaType.ANIME
                val mTitle = mObj?.get("title")?.jsonObject?.get("userPreferred").cleanString()
                    ?: mObj?.get("title")?.jsonObject?.get("english").cleanString()
                val mCover = mObj?.get("coverImage")?.jsonObject?.get("medium").cleanString()
                    ?: mObj?.get("coverImage")?.jsonObject?.get("large").cleanString()
                val status = aObj["status"].cleanString()
                val progress = aObj["progress"].cleanString()
                val textBody = aObj["text"].cleanString() ?: aObj["message"].cleanString()

                val text = when {
                    !status.isNullOrBlank() && !progress.isNullOrBlank() -> "${status.replaceFirstChar { it.uppercase() }} $progress of ${mTitle ?: "media"}"
                    !status.isNullOrBlank() -> "${status.replaceFirstChar { it.uppercase() }} ${mTitle ?: "media"}"
                    !textBody.isNullOrBlank() -> textBody
                    else -> "Updated library entry"
                }
                actList.add(com.omnitrack.app.data.model.UserActivityItem(id = aId, type = aType, mediaTitle = mTitle, coverUrl = mCover, mediaId = mId, mediaType = mType, text = text, timeAgo = timeAgo))
            }

            // If opened by username without userId, fetch activities using the resolved user ID
            if (userId == null && id > 0) {
                try {
                    val actQuery = """
                        query (${'$'}uid: Int) {
                          Page(page: 1, perPage: 25) {
                            activities(userId: ${'$'}uid, sort: ID_DESC) {
                              ... on ListActivity {
                                id
                                type
                                status
                                progress
                                createdAt
                                media {
                                  id
                                  type
                                  title { userPreferred english }
                                  coverImage { medium large }
                                }
                              }
                              ... on TextActivity {
                                id
                                type
                                text(asHtml: false)
                                createdAt
                              }
                              ... on MessageActivity {
                                id
                                type
                                message(asHtml: false)
                                createdAt
                                messenger { name }
                              }
                            }
                          }
                        }
                    """.trimIndent()
                    val actPayload = buildJsonObject {
                        put("query", actQuery)
                        put("variables", buildJsonObject { put("uid", id) })
                    }.toString()
                    val actReq = Request.Builder()
                        .url("https://graphql.anilist.co")
                        .post(actPayload.toRequestBody("application/json".toMediaType()))
                        .header("User-Agent", "OmniTrack/1.0")
                        .build()
                    client.newCall(actReq).execute().use { actResp ->
                        if (actResp.isSuccessful) {
                            val actBody = actResp.body?.string()
                            if (!actBody.isNullOrBlank()) {
                                val actRoot = json.parseToJsonElement(actBody).jsonObject
                                val newActs = actRoot["data"]?.jsonObject?.get("Page")?.jsonObject?.get("activities")?.jsonArray.orEmpty()
                                if (newActs.isNotEmpty()) {
                                    actList.clear()
                                    newActs.forEach { aElem ->
                                        val aObj = aElem.jsonObject
                                        val aId = aObj["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@forEach
                                        val aType = aObj["type"].cleanString() ?: "ACTIVITY"
                                        val aCreated = aObj["createdAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                                        val diff = (System.currentTimeMillis() / 1000) - aCreated
                                        val timeAgo = when {
                                            diff < 60 -> "Just now"
                                            diff < 3600 -> "${diff / 60}m ago"
                                            diff < 86400 -> "${diff / 3600}h ago"
                                            diff < 604800 -> "${diff / 86400}d ago"
                                            else -> "${diff / 604800}w ago"
                                        }
                                        val mObj = aObj["media"]?.jsonObject
                                        val mId = mObj?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                                        val mTypeStr = mObj?.get("type").cleanString()
                                        val mType = if (mTypeStr.equals("MANGA", ignoreCase = true)) com.omnitrack.app.data.model.MediaType.MANGA else com.omnitrack.app.data.model.MediaType.ANIME
                                        val mTitle = mObj?.get("title")?.jsonObject?.get("userPreferred").cleanString()
                                            ?: mObj?.get("title")?.jsonObject?.get("english").cleanString()
                                        val mCover = mObj?.get("coverImage")?.jsonObject?.get("medium").cleanString()
                                            ?: mObj?.get("coverImage")?.jsonObject?.get("large").cleanString()
                                        val status = aObj["status"].cleanString()
                                        val progress = aObj["progress"].cleanString()
                                        val textBody = aObj["text"].cleanString() ?: aObj["message"].cleanString()

                                        val text = when {
                                            !status.isNullOrBlank() && !progress.isNullOrBlank() -> "${status.replaceFirstChar { it.uppercase() }} $progress of ${mTitle ?: "media"}"
                                            !status.isNullOrBlank() -> "${status.replaceFirstChar { it.uppercase() }} ${mTitle ?: "media"}"
                                            !textBody.isNullOrBlank() -> textBody
                                            else -> "Updated library entry"
                                        }
                                        actList.add(com.omnitrack.app.data.model.UserActivityItem(id = aId, type = aType, mediaTitle = mTitle, coverUrl = mCover, mediaId = mId, mediaType = mType, text = text, timeAgo = timeAgo))
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    // ignore and use whatever is in actList
                }
            }

            val favs = userObj["favourites"]?.jsonObject
            val favAnime = mutableListOf<UserFavoriteMedia>()
            favs?.get("anime")?.jsonObject?.get("nodes")?.jsonArray.orEmpty().forEach { nElem ->
                val n = nElem.jsonObject
                val mId = n["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@forEach
                val tObj = n["title"]?.jsonObject
                val t = tObj?.get("userPreferred").cleanString() ?: tObj?.get("english").cleanString() ?: tObj?.get("romaji").cleanString() ?: "Anime"
                val c = n["coverImage"]?.jsonObject?.get("large").cleanString() ?: ""
                val fmt = n["format"].cleanString()
                favAnime.add(UserFavoriteMedia(id = mId, title = t, coverUrl = c, format = fmt, mediaType = MediaType.ANIME))
            }

            val favManga = mutableListOf<UserFavoriteMedia>()
            favs?.get("manga")?.jsonObject?.get("nodes")?.jsonArray.orEmpty().forEach { nElem ->
                val n = nElem.jsonObject
                val mId = n["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@forEach
                val tObj = n["title"]?.jsonObject
                val t = tObj?.get("userPreferred").cleanString() ?: tObj?.get("english").cleanString() ?: tObj?.get("romaji").cleanString() ?: "Manga"
                val c = n["coverImage"]?.jsonObject?.get("large").cleanString() ?: ""
                val fmt = n["format"].cleanString()
                favManga.add(UserFavoriteMedia(id = mId, title = t, coverUrl = c, format = fmt, mediaType = MediaType.MANGA))
            }

            val favChars = mutableListOf<UserFavoriteCharacter>()
            favs?.get("characters")?.jsonObject?.get("nodes")?.jsonArray.orEmpty().forEach { nElem ->
                val n = nElem.jsonObject
                val cId = n["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@forEach
                val cName = n["name"]?.jsonObject?.get("full").cleanString() ?: "Character"
                val cImg = n["image"]?.jsonObject?.get("large").cleanString()
                favChars.add(UserFavoriteCharacter(id = cId, name = cName, imageUrl = cImg))
            }

            val favStaff = mutableListOf<UserFavoriteStaff>()
            favs?.get("staff")?.jsonObject?.get("nodes")?.jsonArray.orEmpty().forEach { nElem ->
                val n = nElem.jsonObject
                val sId = n["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return@forEach
                val sName = n["name"]?.jsonObject?.get("full").cleanString() ?: "Staff"
                val sImg = n["image"]?.jsonObject?.get("large").cleanString()
                favStaff.add(UserFavoriteStaff(id = sId, name = sName, imageUrl = sImg))
            }

            val historyList = mutableListOf<UserActivityDay>()
            val histArray = userObj["stats"]?.jsonObject?.get("activityHistory")?.jsonArray
            histArray.orEmpty().forEach { hElem ->
                val h = hElem.jsonObject
                val date = h["date"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                val amount = h["amount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                val level = h["level"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                historyList.add(UserActivityDay(dateEpochSeconds = date, amount = amount, level = level))
            }

            val animeStats = parseUserStatSet(aStats)
            val mangaStats = parseUserStatSet(mStats)

            UserProfileData(
                userId = id,
                username = name,
                avatarUrl = avatar,
                bannerUrl = banner,
                bio = about,
                isFollowing = isFollowing,
                isFollower = isFollower,
                animeCount = aCount,
                episodesWatched = aEps,
                animeDaysWatched = aDays,
                animeMeanScore = aMean,
                mangaCount = mCount,
                chaptersRead = mChaps,
                mangaMeanScore = mMean,
                topGenres = genresList,
                scoreDistribution = scoreList,
                statusBreakdown = statusList,
                formatBreakdown = formatList,
                activities = actList,
                activityHistory = historyList,
                animeStats = animeStats,
                mangaStats = mangaStats,
                favoriteAnime = favAnime,
                favoriteManga = favManga,
                favoriteCharacters = favChars,
                favoriteStaff = favStaff
            )
        }
    } catch (_: Exception) {
        null
    }
}

private fun parseUserStatSet(json: JsonObject?): UserStatSet {
    if (json == null) return UserStatSet()
    val count = json["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
    val meanScore = json["meanScore"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0
    val stdDev = json["standardDeviation"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0
    val minutesWatched = json["minutesWatched"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
    val eps = json["episodesWatched"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
    val chaps = json["chaptersRead"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
    val vols = json["volumesRead"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0

    val catMap = mutableMapOf<String, List<UserStatEntry>>()
    val categoryKeys = listOf(
        "scores" to "score",
        "formats" to "format",
        "statuses" to "status",
        "lengths" to "length",
        "releaseYears" to "releaseYear",
        "startYears" to "startYear",
        "genres" to "genre",
        "tags" to "tag",
        "countries" to "country",
        "voiceActors" to "voiceActor",
        "staff" to "staff",
        "studios" to "studio"
    )

    for ((key, field) in categoryKeys) {
        val array = json[key]?.jsonArray ?: continue
        val entries = mutableListOf<UserStatEntry>()
        for (elem in array) {
            val obj = elem.jsonObject
            val c = obj["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            val mScore = obj["meanScore"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0
            val mins = obj["minutesWatched"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            val ch = obj["chaptersRead"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0

            var label = ""
            var id: String? = null
            val rawVal = obj[field]
            if (rawVal is JsonObject) {
                id = rawVal["id"]?.jsonPrimitive?.contentOrNull
                val nameObj = rawVal["name"]
                if (nameObj is JsonObject) {
                    label = nameObj["userPreferred"].cleanString()
                        ?: nameObj["full"].cleanString()
                        ?: ""
                } else if (nameObj != null) {
                    label = nameObj.cleanString() ?: ""
                } else {
                    label = rawVal["name"].cleanString() ?: ""
                }
            } else {
                label = rawVal.cleanString() ?: ""
            }

            if (label.isNotBlank()) {
                entries.add(
                    UserStatEntry(
                        id = id,
                        label = label.replace("_", " "),
                        count = c,
                        meanScore = mScore,
                        minutesWatched = mins,
                        chaptersRead = ch
                    )
                )
            }
        }
        if (entries.isNotEmpty()) {
            catMap[key] = entries
        }
    }

    return UserStatSet(
        count = count,
        meanScore = meanScore,
        standardDeviation = stdDev,
        minutesWatched = minutesWatched,
        episodesWatched = eps,
        chaptersRead = chaps,
        volumesRead = vols,
        categories = catMap
    )
}

