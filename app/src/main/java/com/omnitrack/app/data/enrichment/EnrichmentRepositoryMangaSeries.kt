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
/**
 * Resolves the total chapter count for a manga/manhwa series.
 * - When the user manually locked their chapter total (`preferKnownTotalOnly`), returns that
 *   exact count without letting MangaDex/Comick/MangaUpdates/feed inflate it.
 * - When linked to AniList with a known positive chapter count (`hasAniListAuthority`),
 *   trusts AniList over noisy/duplicate-prone secondary sources like MangaDex (only allowing
 *   the user's own already-read progress floor to exceed it).
 * - Otherwise falls back to the highest count found across available sources.
 */
internal fun resolveMangaTotalChapters(
    knownTotalChapters: Int?,
    preferKnownTotalOnly: Boolean,
    hasAniListAuthority: Boolean,
    mdLastCh: Int?,
    mdAggMaxCh: Int,
    muLatestChapter: Int?,
    muTotalStatusChapters: Int?,
    comickLastCh: Int?,
    feedMaxCh: Int,
    currentProgressFloor: Int
): Int {
    val known = knownTotalChapters ?: 0
    if (preferKnownTotalOnly && known > 0) {
        return known.coerceIn(0, 2000)
    }
    if (hasAniListAuthority && known > 0) {
        return maxOf(known, currentProgressFloor).coerceIn(0, 2000)
    }
    return maxOf(
        known,
        mdLastCh ?: 0,
        mdAggMaxCh,
        muLatestChapter ?: 0,
        muTotalStatusChapters ?: 0,
        comickLastCh ?: 0,
        feedMaxCh,
        currentProgressFloor
    ).coerceIn(0, 2000)
}

internal suspend fun EnrichmentRepository.fetchMangaVolumesAndChaptersImpl(
    title: String,
    anilistId: Long? = null,
    malId: Long? = null,
    mangadexId: String? = null,
    knownTotalChapters: Int? = null,
    knownTotalVolumes: Int? = null,
    fallbackCoverUrl: String? = null,
    englishTitle: String? = null,
    romajiTitle: String? = null,
    nativeTitle: String? = null,
    currentProgressFloor: Int = 0,
    mangaUpdatesId: String? = null,
    aliases: List<String> = emptyList(),
    preferKnownTotalOnly: Boolean = false,
    hasAniListAuthority: Boolean = false
): MangaSeriesContent = withContext(Dispatchers.IO) {
    val hasLatinChars = { s: String? -> !s.isNullOrBlank() && s.any { it in 'a'..'z' || it in 'A'..'Z' } }
    val candidateTitles = (listOf(englishTitle, romajiTitle, title) + aliases + listOf(nativeTitle))
        .mapNotNull { it?.trim()?.takeIf { s -> s.isNotBlank() } }
        .distinctBy { it.lowercase() }
    val primarySearchTitle = candidateTitles.firstOrNull { hasLatinChars(it) } ?: title.trim()
    val fallbackAliases = candidateTitles
        .filter { !it.equals(primarySearchTitle, ignoreCase = true) && !it.equals(title.trim(), ignoreCase = true) }
        .sortedByDescending { if (hasLatinChars(it)) 1 else 0 }
        .take(2)
    val cacheKey = "${anilistId ?: malId ?: mangadexId ?: mangaUpdatesId ?: primarySearchTitle.lowercase()}"
    val requiredFloor = if (preferKnownTotalOnly && (knownTotalChapters ?: 0) > 0) {
        knownTotalChapters ?: 0
    } else {
        maxOf(currentProgressFloor, knownTotalChapters ?: 0)
    }
    val strictTotalMatch = (preferKnownTotalOnly || hasAniListAuthority) && (knownTotalChapters ?: 0) > 0
    mangaSeriesContentCache[cacheKey]?.let { cached ->
        val cachedTotal = cached.totalChapters ?: 0
        val countMatches = if (strictTotalMatch) cachedTotal == requiredFloor else cachedTotal >= requiredFloor
        if (cached.seasons.isNotEmpty() && cachedTotal > 0 && countMatches) {
            return@withContext cached
        }
    }

    NetworkPacer.coalesce("manga_vols_chaps_$cacheKey") {
        var mdPair: Pair<String, JsonObject>? = null
        var muInfo: MangaUpdatesSeriesInfo? = null
        var kitsuChaps: Map<Int, Pair<Int?, String>> = emptyMap()
        var comickLastCh: Int? = null
        coroutineScope {
            val mdDef = async {
                kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                    var found = resolveMangaDexManga(primarySearchTitle, anilistId, malId, mangadexId)
                    if (found == null && !primarySearchTitle.equals(title, ignoreCase = true)) {
                        found = resolveMangaDexManga(title, anilistId, malId, mangadexId)
                    }
                    if (found == null) {
                        for (alias in fallbackAliases) {
                            found = resolveMangaDexManga(alias, anilistId, malId, mangadexId)
                            if (found != null) break
                        }
                    }
                    found
                }
            }
            val muDef = async {
                kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                    var found = fetchMangaUpdatesInfo(primarySearchTitle, directSeriesId = mangaUpdatesId)
                    if (found == null && !primarySearchTitle.equals(title, ignoreCase = true)) {
                        found = fetchMangaUpdatesInfo(title)
                    }
                    if (found == null) {
                        for (alias in fallbackAliases) {
                            found = fetchMangaUpdatesInfo(alias)
                            if (found != null) break
                        }
                    }
                    found
                }
            }
            val kitsuDef = async {
                kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                    fetchKitsuMangaChapters(primarySearchTitle, limit = 20)
                }.orEmpty()
            }
            val comickDef = async {
                kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                    fetchComickMaxChapter(primarySearchTitle)
                        ?: if (!primarySearchTitle.equals(title, ignoreCase = true)) fetchComickMaxChapter(title) else null
                }
            }
            mdPair = mdDef.await()
            muInfo = muDef.await()
            kitsuChaps = kitsuDef.await()
            comickLastCh = comickDef.await()
        }

        val resolvedMdId = mdPair?.first
        val mdAttrs = mdPair?.second?.get("attributes")?.jsonObject
        val mdLastCh = mdAttrs?.get("lastChapter")?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.toInt()
        val mdLastVol = mdAttrs?.get("lastVolume")?.jsonPrimitive?.contentOrNull?.toIntOrNull()

        val volumeCovers = mutableMapOf<Int, String>()
        data class RawFeedChap(val volNum: Int?, val chNum: Int, val title: String?, val date: String?, val pages: Int?)
        data class RawExtraChap(val volNum: Int, val rawCh: Double, val label: String, val title: String, val date: String?, val pages: Int?)
        val feedChaps = mutableMapOf<Int, RawFeedChap>()
        val volumeExtras = mutableMapOf<Int, MutableList<RawExtraChap>>()
        val extraTitleRegex = Regex("""(?i)\b(extras?|omake|bonus|afterword|side\s*story|interlude|special|echoes)\b""")

        if (resolvedMdId != null) {
            coroutineScope {
                val covDef = async {
                    kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                        NetworkPacer.withMangaDexPacing {
                            try {
                                val req = Request.Builder()
                                    .url("https://api.mangadex.org/cover?manga[]=$resolvedMdId&limit=100&order[volume]=asc")
                                    .header("User-Agent", "OmniTrack/1.0")
                                    .get()
                                    .build()
                                client.newCall(req).execute().use { resp ->
                                    if (!resp.isSuccessful) return@withMangaDexPacing
                                    val body = resp.body?.string() ?: return@withMangaDexPacing
                                    val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray.orEmpty()
                                    for (node in data) {
                                        val attrs = node.jsonObject["attributes"]?.jsonObject ?: continue
                                        val volNum = attrs["volume"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.toInt()
                                            ?: continue
                                        val fileName = attrs["fileName"].cleanString() ?: continue
                                        if (volNum > 0 && !volumeCovers.containsKey(volNum)) {
                                            volumeCovers[volNum] = "https://uploads.mangadex.org/covers/$resolvedMdId/$fileName.256.jpg"
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                            }
                        }
                    }
                }
                val feedDef = async {
                    kotlinx.coroutines.withTimeoutOrNull(4_500L) {
                        NetworkPacer.withMangaDexPacing {
                            try {
                                val req = Request.Builder()
                                    .url("https://api.mangadex.org/manga/$resolvedMdId/feed?translatedLanguage[]=en&limit=500&order[chapter]=asc")
                                    .header("User-Agent", "OmniTrack/1.0")
                                    .get()
                                    .build()
                                client.newCall(req).execute().use { resp ->
                                    if (!resp.isSuccessful) return@withMangaDexPacing
                                    val body = resp.body?.string() ?: return@withMangaDexPacing
                                    val data = json.parseToJsonElement(body).jsonObject["data"]?.jsonArray.orEmpty()
                                    for (node in data) {
                                        val attrs = node.jsonObject["attributes"]?.jsonObject ?: continue
                                        val rawChStr = attrs["chapter"]?.jsonPrimitive?.contentOrNull?.trim()
                                        val rawChDouble = rawChStr?.toDoubleOrNull()
                                        val volNum = attrs["volume"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()?.toInt()
                                            ?: null
                                        val cTitle = attrs["title"].cleanString()
                                        val date = attrs["publishAt"].cleanString()?.take(10)
                                        val pages = attrs["pages"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                                        val isFractional = rawChDouble != null && rawChDouble != kotlin.math.floor(rawChDouble)
                                        val isExtraTitle = !cTitle.isNullOrBlank() && extraTitleRegex.containsMatchIn(cTitle)
                                        if (rawChDouble == null || rawChDouble <= 0.0 || isFractional || isExtraTitle) {
                                            if (volNum != null && volNum > 0) {
                                                val extras = volumeExtras.getOrPut(volNum) { mutableListOf() }
                                                val labelStr = rawChStr?.takeIf { it.isNotBlank() } ?: "Extra"
                                                val titleStr = cTitle?.takeIf { it.isNotBlank() } ?: "Volume $volNum Extra"
                                                val alreadyPresent = extras.any {
                                                    it.label.equals(labelStr, ignoreCase = true) &&
                                                        it.title.equals(titleStr, ignoreCase = true)
                                                }
                                                if (!alreadyPresent) {
                                                    extras.add(
                                                        RawExtraChap(
                                                            volNum = volNum,
                                                            rawCh = rawChDouble ?: Double.MAX_VALUE,
                                                            label = labelStr,
                                                            title = titleStr,
                                                            date = date,
                                                            pages = pages
                                                        )
                                                    )
                                                }
                                            }
                                            continue
                                        }
                                        val chNum = rawChDouble.toInt()
                                        val existing = feedChaps[chNum]
                                        if (existing == null || (existing.title.isNullOrBlank() && !cTitle.isNullOrBlank())) {
                                            feedChaps[chNum] = RawFeedChap(volNum ?: existing?.volNum, chNum, cTitle ?: existing?.title, date ?: existing?.date, pages ?: existing?.pages)
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                            }
                        }
                    }
                }
                covDef.await()
                feedDef.await()
            }
        }

        val feedMaxCh = feedChaps.keys.maxOrNull() ?: 0
        val mdAggMaxCh = if (resolvedMdId != null && maxOf(feedMaxCh, mdLastCh ?: 0) < 15) {
            fetchMangaDexAggregateMaxChapter(resolvedMdId) ?: 0
        } else 0

        val totalChapters = resolveMangaTotalChapters(
            knownTotalChapters = knownTotalChapters,
            preferKnownTotalOnly = preferKnownTotalOnly,
            hasAniListAuthority = hasAniListAuthority,
            mdLastCh = mdLastCh,
            mdAggMaxCh = mdAggMaxCh,
            muLatestChapter = muInfo?.latestChapter,
            muTotalStatusChapters = muInfo?.totalStatusChapters,
            comickLastCh = comickLastCh,
            feedMaxCh = feedMaxCh,
            currentProgressFloor = currentProgressFloor
        )

        val totalVolCount = maxOf(
            volumeCovers.keys.maxOrNull() ?: 0,
            knownTotalVolumes ?: 0,
            mdLastVol ?: 0,
            muInfo?.totalVolumes ?: 0
        )

        val seasonsList = mutableListOf<com.omnitrack.app.data.model.MediaSeason>()
        val epMap = mutableMapOf<Int, MutableList<com.omnitrack.app.data.model.MediaEpisode>>()
        val useMuSeasons = totalVolCount < 2 && (muInfo?.seasons?.isNotEmpty() == true)

        if (totalChapters > 0) {
            if (useMuSeasons && muInfo != null) {
                val muSeasons = muInfo.seasons.sortedBy { it.first }
                for ((sNum, sLabel, range) in muSeasons) {
                    val validRangeEnd = range.last.coerceAtMost(totalChapters)
                    if (range.first > totalChapters) continue
                    val sCover = volumeCovers[sNum]
                    seasonsList.add(
                        com.omnitrack.app.data.model.MediaSeason(
                            seasonNumber = sNum,
                            name = sLabel,
                            episodeCount = (validRangeEnd - range.first + 1).coerceAtLeast(1),
                            posterUrl = sCover
                        )
                    )
                    val list = mutableListOf<com.omnitrack.app.data.model.MediaEpisode>()
                    for (ch in range.first..validRangeEnd) {
                        val feed = feedChaps[ch]
                        val kitsu = kitsuChaps[ch]
                        val chTitle = feed?.title ?: kitsu?.second ?: "Chapter $ch"
                        list.add(
                            com.omnitrack.app.data.model.MediaEpisode(
                                id = ch.toLong(),
                                episodeNumber = ch,
                                seasonNumber = sNum,
                                title = chTitle,
                                overview = feed?.pages?.let { "$it pages" },
                                stillUrl = sCover,
                                airDate = feed?.date,
                                runtimeMinutes = null
                            )
                        )
                    }
                    epMap[sNum] = list
                }
            } else if (totalVolCount >= 2) {
                val approxPerVol = (totalChapters.toDouble() / totalVolCount.toDouble()).coerceAtLeast(1.0)
                for (vol in 1..totalVolCount) {
                    val vCover = volumeCovers[vol]
                    seasonsList.add(
                        com.omnitrack.app.data.model.MediaSeason(
                            seasonNumber = vol,
                            name = "Volume $vol",
                            episodeCount = 0,
                            posterUrl = vCover
                        )
                    )
                    epMap[vol] = mutableListOf()
                }
                for (ch in 1..totalChapters) {
                    val feed = feedChaps[ch]
                    val kitsu = kitsuChaps[ch]
                    val mappedVol = (feed?.volNum ?: kitsu?.first)
                        ?.takeIf { it in 1..totalVolCount }
                        ?: kotlin.math.ceil(ch / approxPerVol).toInt().coerceIn(1, totalVolCount)
                    val vCover = volumeCovers[mappedVol]
                    val chTitle = feed?.title ?: kitsu?.second ?: "Chapter $ch"
                    epMap[mappedVol]?.add(
                        com.omnitrack.app.data.model.MediaEpisode(
                            id = ch.toLong(),
                            episodeNumber = ch,
                            seasonNumber = mappedVol,
                            title = chTitle,
                            overview = feed?.pages?.let { "$it pages" },
                            stillUrl = vCover,
                            airDate = feed?.date,
                            runtimeMinutes = null
                        )
                    )
                }
                // Append any volume extras/omakes cleanly at the END of each volume
                for (vol in 1..totalVolCount) {
                    val extras = volumeExtras[vol]?.sortedBy { it.rawCh }.orEmpty()
                    if (extras.isEmpty()) continue
                    val vCover = volumeCovers[vol]
                    val targetList = epMap.getOrPut(vol) { mutableListOf() }
                    extras.forEachIndexed { extraIdx, extra ->
                        val synthNum = 100_000 + vol * 100 + extraIdx + 1
                        targetList.add(
                            com.omnitrack.app.data.model.MediaEpisode(
                                id = -synthNum.toLong(),
                                episodeNumber = synthNum,
                                seasonNumber = vol,
                                title = extra.title,
                                overview = extra.pages?.let { "$it pages" },
                                stillUrl = vCover,
                                airDate = extra.date,
                                runtimeMinutes = null,
                                isExtra = true,
                                displayNumber = if (extra.rawCh > 0.0 && extra.rawCh < Double.MAX_VALUE) "Ch. ${extra.label}" else "Extra"
                            )
                        )
                    }
                }
                // Sync accurate regular chapter counts & drop empty tail volumes if any
                for (idx in seasonsList.indices) {
                    val s = seasonsList[idx]
                    val cnt = epMap[s.seasonNumber]?.count { !it.isExtra } ?: 0
                    seasonsList[idx] = s.copy(episodeCount = cnt)
                }
                seasonsList.removeAll { (epMap[it.seasonNumber]?.isEmpty()) == true }
            } else {
                val sCover = volumeCovers[1]
                seasonsList.add(
                    com.omnitrack.app.data.model.MediaSeason(
                        seasonNumber = 1,
                        name = "Chapters",
                        episodeCount = totalChapters,
                        posterUrl = sCover
                    )
                )
                val list = mutableListOf<com.omnitrack.app.data.model.MediaEpisode>()
                for (ch in 1..totalChapters) {
                    val feed = feedChaps[ch]
                    val kitsu = kitsuChaps[ch]
                    val chTitle = feed?.title ?: kitsu?.second ?: "Chapter $ch"
                    list.add(
                        com.omnitrack.app.data.model.MediaEpisode(
                            id = ch.toLong(),
                            episodeNumber = ch,
                            seasonNumber = 1,
                            title = chTitle,
                            overview = feed?.pages?.let { "$it pages" },
                            stillUrl = sCover,
                            airDate = feed?.date,
                            runtimeMinutes = null
                        )
                    )
                }
                epMap[1] = list
            }
        }

        val result = MangaSeriesContent(
            seasons = seasonsList,
            episodesBySeason = epMap,
            isSeasonGrouped = useMuSeasons,
            resolvedMangaDexId = resolvedMdId,
            totalChapters = totalChapters.takeIf { it > 0 },
            publishers = muInfo?.publishers.orEmpty()
        )
        if (seasonsList.isNotEmpty() || totalChapters > 0) {
            mangaSeriesContentCache[cacheKey] = result
        }
        result
    }
}

