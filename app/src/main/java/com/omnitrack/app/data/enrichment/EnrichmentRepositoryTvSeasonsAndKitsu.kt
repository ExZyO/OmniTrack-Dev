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

internal suspend fun EnrichmentRepository.fetchTvSeasonsImpl(
    tmdbId: Long,
    apiKey: String,
    showTitle: String? = null,
    imdbId: String? = null,
    anilistId: Long? = null
): List<com.omnitrack.app.data.model.MediaSeason> {
    if (anilistId != null && anilistId > 0) {
        val azMap = fetchAniZipMapping(anilistId)
        if (azMap?.isMovie == true) return emptyList()
        if (!isTmdbTvCompatibleWithAnime(tmdbId, apiKey, showTitle)) return emptyList()
    }
    val rawSeasons = fetchTmdbRawSeasonMeta(tmdbId, apiKey)
    val tmdbSeasons = rawSeasons.mapNotNull { meta ->
        if (meta.seasonNumber == 0 && meta.episodeCount <= 0) return@mapNotNull null
        com.omnitrack.app.data.model.MediaSeason(
            seasonNumber = meta.seasonNumber,
            name = if (meta.seasonNumber <= 0) "Specials" else "Season ${meta.seasonNumber}",
            episodeCount = meta.episodeCount,
            posterUrl = meta.posterUrl,
            airDate = meta.airDate
        )
    }

    // Sub-Series Detection (e.g. "BLEACH: Thousand-Year Blood War" matching TMDb Season 2 on umbrella tmdbId=30984)
    val matchedSubSeason = findMatchedSubSeason(rawSeasons, showTitle)
    if (matchedSubSeason != null && !showTitle.isNullOrBlank()) {
        val (rawEps, aniListCours) = coroutineScope {
            val epsDeferred = async { fetchTmdbRawSeasonEpisodes(tmdbId, matchedSubSeason.seasonNumber, apiKey) }
            val coursDeferred = async { fetchAniListSubSeriesCours(showTitle) }
            epsDeferred.await() to coursDeferred.await()
        }
        val cours = splitEpisodesIntoCours(rawEps)
        if (cours.isNotEmpty()) {
            return cours.mapIndexed { idx, courEps ->
                val courNum = idx + 1
                com.omnitrack.app.data.model.MediaSeason(
                    seasonNumber = courNum,
                    name = "Season $courNum",
                    episodeCount = courEps.size,
                    posterUrl = aniListCours.getOrNull(idx)?.second ?: matchedSubSeason.posterUrl,
                    airDate = courEps.firstOrNull()?.airDate
                )
            }
        }
    }

    // Fast path: if TMDb returned multiple regular seasons with episodes (e.g. standard multi-season TV shows like Breaking Bad), return immediately.
    // If TMDb only returned <= 1 regular season or Season 1 has > 26 episodes (lumped anime runs like Bungo Stray Dogs / Bleach / The Apothecary Diaries),
    // consult TMDb Episode Groups (Seasons / TV Cours) and Cinemeta + TVDB!
    val hasMultiSeasonTmdb = tmdbSeasons.count { it.seasonNumber > 0 && it.episodeCount > 0 } > 1
    val hasLumpedSeason1 = tmdbSeasons.any { it.seasonNumber == 1 && it.episodeCount > 26 }
    if (hasMultiSeasonTmdb && !hasLumpedSeason1) {
        return tmdbSeasons
            .distinctBy { it.seasonNumber }
            .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }))
    }

    val effectiveImdbId = imdbId ?: fetchTmdbImdbId(tmdbId, false, apiKey)
    val isAnimeLookup = anilistId != null && anilistId > 0L
    val (epGroupSeasons, tvdbId, cinemetaVideos) = coroutineScope {
        val egDeferred = async {
            if (isAnimeLookup) fetchBestTmdbAnimeEpisodeGroup(tmdbId, apiKey) else emptyList()
        }
        val tvdbDeferred = async { resolveTvdbId(tmdbId, apiKey, effectiveImdbId, anilistId) }
        val cmDeferred = async {
            if (!effectiveImdbId.isNullOrBlank()) fetchCinemetaVideos(effectiveImdbId) else emptyList()
        }
        Triple(egDeferred.await(), tvdbDeferred.await(), cmDeferred.await())
    }
    val skyHook = if (tvdbId != null && tvdbId > 0L) fetchSkyHookShow(tvdbId) else null
    val tmdbSeason1Poster = tmdbSeasons.find { it.seasonNumber == 1 }?.posterUrl
    val tmdbRegularCount = tmdbSeasons.count { it.seasonNumber > 0 && it.episodeCount > 0 }
    val cinemetaRegularCount = cinemetaVideos.map { it.seasonNumber }.filter { it > 0 }.distinct().size

    // Prefer curated TMDb "Seasons"/"TV Cours" episode groups when Cinemeta/TVDB still collapses multi-cour runs (e.g. Bungo Stray Dogs 3 -> 5 seasons)
    if (epGroupSeasons.size >= 2 && epGroupSeasons.size > maxOf(cinemetaRegularCount, tmdbRegularCount)) {
        val postersBySeason: Map<Int, String?> = if (!showTitle.isNullOrBlank()) {
            coroutineScope {
                epGroupSeasons.map { s ->
                    async {
                        val poster = skyHook?.seasonPosters?.get(s.seasonNumber)?.takeIf { epGroupSeasons.size == cinemetaRegularCount }
                            ?: fetchAniListSeasonPoster(showTitle, s.seasonNumber)
                            ?: fetchKitsuSeasonData(showTitle, s.seasonNumber)?.posterUrl
                            ?: skyHook?.seasonPosters?.get(s.seasonNumber)
                            ?: tmdbSeason1Poster
                        s.seasonNumber to poster
                    }
                }.awaitAll().toMap()
            }
        } else emptyMap()

        val splitSeasons = epGroupSeasons.map { grp ->
            com.omnitrack.app.data.model.MediaSeason(
                seasonNumber = grp.seasonNumber,
                name = grp.name,
                episodeCount = grp.episodes.size,
                posterUrl = postersBySeason[grp.seasonNumber] ?: tmdbSeason1Poster,
                airDate = grp.airDate
            )
        }.toMutableList()
        tmdbSeasons.find { it.seasonNumber == 0 && it.episodeCount > 0 }?.let { specials ->
            splitSeasons.add(specials)
        }
        return splitSeasons
            .distinctBy { it.seasonNumber }
            .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }))
    }

    // Cinemeta + TVDB (SkyHook) merge for multi-season anime (e.g. Frieren S2, Bleach S1-16, Apothecary Diaries S2/3)
    if (!effectiveImdbId.isNullOrBlank()) {
        if (cinemetaVideos.isNotEmpty()) {
            val cinemetaSeasons = cinemetaVideos.groupBy { it.seasonNumber }
            val mergedList = tmdbSeasons.toMutableList()

            // Parallel AniList/Kitsu poster discovery for any seasons still missing a SkyHook TVDB poster (up to 20 seasons)
            val seasonsNeedingPosters = cinemetaSeasons.keys.filter { sNum ->
                sNum > 0 &&
                    mergedList.find { it.seasonNumber == sNum }?.posterUrl.isNullOrBlank() &&
                    skyHook?.seasonPosters?.get(sNum).isNullOrBlank()
            }
            val seasonPosters: Map<Int, String?> = if (!showTitle.isNullOrBlank() && seasonsNeedingPosters.isNotEmpty() && seasonsNeedingPosters.size <= 20) {
                coroutineScope {
                    seasonsNeedingPosters.map { sNum ->
                        async {
                            val poster = fetchAniListSeasonPoster(showTitle, sNum)
                                ?: fetchKitsuSeasonData(showTitle, sNum)?.posterUrl
                            sNum to poster
                        }
                    }.awaitAll().toMap()
                }
            } else emptyMap()

            cinemetaSeasons.forEach { (sNum, eps) ->
                // 1. Sanity check: Discard empty or unreleased dummy phantom seasons
                val isPhantom = eps.isEmpty() || (
                    eps.size <= 1 &&
                    eps.all { it.airDate.isNullOrBlank() } &&
                    (eps.firstOrNull()?.title.isNullOrBlank() || eps.firstOrNull()?.title.equals("Episode 1", ignoreCase = true))
                )
                if (isPhantom) return@forEach

                // 2. Specials (sNum <= 0) Sanity Check
                if (sNum <= 0) {
                    val tmdbHasSpecials = tmdbSeasons.any { it.seasonNumber == 0 && it.episodeCount > 0 }
                    val isPromoOnly = eps.all { ep ->
                        val lower = ep.title.lowercase()
                        lower.contains("interview") || lower.contains("breakdown") || lower.contains("screening") || lower.contains("commemorative")
                    }
                    if (!tmdbHasSpecials && (isPromoOnly || eps.all { it.airDate.isNullOrBlank() })) return@forEach
                }

                val existing = mergedList.find { it.seasonNumber == sNum }
                val existingYear = existing?.airDate?.take(4)?.toIntOrNull()
                val cmYear = eps.firstOrNull()?.airDate?.take(4)?.toIntOrNull()
                val isYearMismatch = existing != null && sNum >= 2 && existingYear != null && cmYear != null &&
                    kotlin.math.abs(existingYear - cmYear) > 1
                val skyHookPoster = skyHook?.seasonPosters?.get(sNum)

                if (existing == null) {
                    val resolvedPoster = skyHookPoster ?: seasonPosters[sNum]
                    val posterUrl = if (sNum <= 0) {
                        mergedList.find { it.seasonNumber == 0 }?.posterUrl ?: resolvedPoster
                    } else if (sNum == 1) {
                        mergedList.find { it.seasonNumber == 1 }?.posterUrl ?: resolvedPoster
                    } else {
                        // Prefer distinct TVDB/AniList season poster; only fall back to Season 1 poster if none exists
                        resolvedPoster ?: if (hasLumpedSeason1) tmdbSeason1Poster else null
                    }
                    mergedList.add(
                        com.omnitrack.app.data.model.MediaSeason(
                            seasonNumber = sNum,
                            name = if (sNum <= 0) "Specials" else "Season $sNum",
                            episodeCount = eps.size,
                            posterUrl = posterUrl,
                            airDate = eps.firstOrNull()?.airDate
                        )
                    )
                } else if (isYearMismatch) {
                    // Replace colliding TMDb sequel sub-season (e.g. 2022 TYBW stored as Season 2 on 2004 Bleach) with Cinemeta Season 2 (2005)
                    val idx = mergedList.indexOf(existing)
                    val resolvedPoster = skyHookPoster ?: seasonPosters[sNum] ?: if (hasLumpedSeason1) tmdbSeason1Poster else existing.posterUrl
                    mergedList[idx] = existing.copy(
                        name = "Season $sNum",
                        episodeCount = eps.size,
                        posterUrl = resolvedPoster,
                        airDate = eps.firstOrNull()?.airDate
                    )
                } else if (sNum == 1 && cinemetaSeasons.keys.any { it > 1 } && existing.episodeCount > eps.size && eps.isNotEmpty()) {
                    // TMDb lumped Season 1 and Season 2+ together (e.g. Apothecary Diaries 60 eps vs Cinemeta 24 eps)
                    val idx = mergedList.indexOf(existing)
                    val resolvedPoster = skyHookPoster ?: existing.posterUrl
                    mergedList[idx] = existing.copy(episodeCount = eps.size, posterUrl = resolvedPoster)
                } else {
                    val idx = mergedList.indexOf(existing)
                    val nextCount = if (existing.episodeCount <= 0 && eps.isNotEmpty()) eps.size else existing.episodeCount
                    val nextPoster = skyHookPoster ?: existing.posterUrl?.takeIf { it.isNotBlank() } ?: seasonPosters[sNum]
                    if (nextCount != existing.episodeCount || nextPoster != existing.posterUrl) {
                        mergedList[idx] = existing.copy(episodeCount = nextCount, posterUrl = nextPoster)
                    }
                }
            }
            return mergedList
                .distinctBy { it.seasonNumber }
                .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }))
        }
    }

    return tmdbSeasons
        .distinctBy { it.seasonNumber }
        .sortedWith(compareBy({ it.seasonNumber == 0 }, { it.seasonNumber }))
}

internal suspend fun EnrichmentRepository.isTmdbTvCompatibleWithAnime(tmdbId: Long, apiKey: String, animeTitle: String?): Boolean {
    if (apiKey.isBlank()) return true
    val key = "$tmdbId:${animeTitle?.lowercase()?.trim().orEmpty()}"
    tmdbTvAnimeCompatCache[key]?.let { return it }
    val result = NetworkPacer.withTmdbPacing {
        try {
            val url = "https://api.themoviedb.org/3/tv/$tmdbId?api_key=$apiKey"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withTmdbPacing false
                val body = resp.body?.string() ?: return@withTmdbPacing false
                val root = json.parseToJsonElement(body).jsonObject
                val genreIds = root["genres"]?.jsonArray?.mapNotNull {
                    it.jsonObject["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                }.orEmpty()
                if (16 in genreIds) return@withTmdbPacing true
                val tvName = root["name"].cleanString().orEmpty().lowercase()
                val tvOrig = root["original_name"].cleanString().orEmpty().lowercase()
                val normQuery = animeTitle?.lowercase()?.replace(Regex("[^a-z0-9 ]"), " ")?.trim().orEmpty()
                val normTokens = normQuery.split(Regex("\\s+")).filter { it.length >= 3 }
                val titleMatches = normTokens.isNotEmpty() && normTokens.all { tok ->
                    tvName.contains(tok) || tvOrig.contains(tok)
                }
                titleMatches && genreIds.isEmpty()
            }
        } catch (_: Exception) {
            true
        }
    }
    tmdbTvAnimeCompatCache[key] = result
    return result
}

internal suspend fun EnrichmentRepository.fetchTvSeasonEpisodesImpl(
    tmdbId: Long,
    seasonNumber: Int,
    apiKey: String,
    imdbId: String? = null,
    showTitle: String? = null,
    anilistId: Long? = null
): List<com.omnitrack.app.data.model.MediaEpisode> {
    if (anilistId != null && anilistId > 0) {
        val azMap = fetchAniZipMapping(anilistId)
        if (azMap?.isMovie == true) return emptyList()
        if (!isTmdbTvCompatibleWithAnime(tmdbId, apiKey, showTitle)) return emptyList()
    }
    val rawSeasons = fetchTmdbRawSeasonMeta(tmdbId, apiKey)
    val effectiveImdbId = imdbId ?: fetchTmdbImdbId(tmdbId, false, apiKey)

    // Sub-Series Detection (e.g. "BLEACH: Thousand-Year Blood War" cours 1..4 inside TMDb Season 2)
    val matchedSubSeason = findMatchedSubSeason(rawSeasons, showTitle)
    if (matchedSubSeason != null && seasonNumber > 0) {
        val rawEps = fetchTmdbRawSeasonEpisodes(tmdbId, matchedSubSeason.seasonNumber, apiKey)
        val cours = splitEpisodesIntoCours(rawEps)
        val targetCour = cours.getOrNull(seasonNumber - 1) ?: return emptyList()
        val mapped = targetCour.mapIndexed { idx, ep ->
            ep.copy(
                seasonNumber = seasonNumber,
                episodeNumber = idx + 1
            )
        }
        return enrichEpisodesWithAccurateRatings(mapped, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
    }

    val cinemetaVideos = if (!effectiveImdbId.isNullOrBlank()) fetchCinemetaVideos(effectiveImdbId) else emptyList()
    val hasMultiSeasonTmdb = rawSeasons.count { it.seasonNumber > 0 && it.episodeCount > 0 } > 1
    val hasLumpedSeason1 = rawSeasons.any { it.seasonNumber == 1 && it.episodeCount > 26 }
    val isAnimeLookup = anilistId != null && anilistId > 0L

    if (isAnimeLookup && seasonNumber > 0 && (hasLumpedSeason1 || !hasMultiSeasonTmdb)) {
        val epGroupSeasons = fetchBestTmdbAnimeEpisodeGroup(tmdbId, apiKey)
        val tmdbRegularCount = rawSeasons.count { it.seasonNumber > 0 && it.episodeCount > 0 }
        val cinemetaRegularCount = cinemetaVideos.map { it.seasonNumber }.filter { it > 0 }.distinct().size
        if (epGroupSeasons.size >= 2 && epGroupSeasons.size > maxOf(cinemetaRegularCount, tmdbRegularCount)) {
            val matchedGroup = epGroupSeasons.firstOrNull { it.seasonNumber == seasonNumber }
            if (matchedGroup != null && matchedGroup.episodes.isNotEmpty()) {
                return enrichEpisodesWithAccurateRatings(matchedGroup.episodes, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
            }
        }
    }

    val tvdbId = resolveTvdbId(tmdbId, apiKey, effectiveImdbId, anilistId)
    val skyHookEps = if (tvdbId != null && tvdbId > 0L) {
        (skyHookShowCache[tvdbId] ?: fetchSkyHookShow(tvdbId))?.episodesBySeason?.get(seasonNumber).orEmpty()
    } else emptyList()
    val cmSeasonEps = cinemetaVideos.filter { it.seasonNumber == seasonNumber }.sortedBy { it.episodeNumber }
    val hasCinemetaS2 = cinemetaVideos.any { it.seasonNumber == 2 }

    val tmdbRawMeta = rawSeasons.firstOrNull { it.seasonNumber == seasonNumber }
    val metaYear = tmdbRawMeta?.airDate?.take(4)?.toIntOrNull()
    val cmSeasonYear = cmSeasonEps.firstOrNull()?.airDate?.take(4)?.toIntOrNull()
    val isMetaYearMismatch = seasonNumber >= 2 && hasCinemetaS2 && cmSeasonEps.isNotEmpty() &&
        metaYear != null && cmSeasonYear != null && kotlin.math.abs(metaYear - cmSeasonYear) > 1
    val hasTmdbSeasonInMeta = (rawSeasons.isEmpty() || (tmdbRawMeta != null && tmdbRawMeta.episodeCount > 0)) && !isMetaYearMismatch

    if (hasTmdbSeasonInMeta) {
        val tmdbEpisodes = fetchTmdbRawSeasonEpisodes(tmdbId, seasonNumber, apiKey)
        if (tmdbEpisodes.isNotEmpty()) {
            val sliced = if (seasonNumber == 1 && cinemetaVideos.isNotEmpty()) {
                val cinemetaS1Count = cinemetaVideos.count { it.seasonNumber == 1 }
                if (hasCinemetaS2 && cinemetaS1Count in 1 until tmdbEpisodes.size) {
                    tmdbEpisodes.filter { it.episodeNumber <= cinemetaS1Count }
                } else tmdbEpisodes
            } else {
                val epYear = tmdbEpisodes.firstOrNull()?.airDate?.take(4)?.toIntOrNull()
                val isEpYearMismatch = seasonNumber >= 2 && hasCinemetaS2 && cmSeasonEps.isNotEmpty() &&
                    epYear != null && cmSeasonYear != null && kotlin.math.abs(epYear - cmSeasonYear) > 1
                if (!isEpYearMismatch) tmdbEpisodes else null
            }
            if (sliced != null) {
                val base = sliced.map { ep ->
                    val shMatch = skyHookEps.firstOrNull { it.episodeNumber == ep.episodeNumber }
                    ep.copy(
                        stillUrl = ep.stillUrl ?: shMatch?.stillUrl,
                        overview = ep.overview?.takeIf { it.isNotBlank() } ?: shMatch?.overview,
                        runtimeMinutes = ep.runtimeMinutes ?: shMatch?.runtimeMinutes
                    )
                }
                return enrichEpisodesWithAccurateRatings(base, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
            }
        }
    }

    // Cinemeta + TMDb Season 1 + TVDB (SkyHook) cumulative & title/date enrichment (e.g. Bleach S2-16, Apothecary Diaries S2/3)
    if (cmSeasonEps.isNotEmpty()) {
        val tmdbSeason1Eps = tmdbSeason1StillsCache[tmdbId] ?: fetchTmdbRawSeasonEpisodes(tmdbId, 1, apiKey)
        val cinemetaS1Count = cinemetaVideos.count { it.seasonNumber == 1 }
        val isLumpedSeries = tmdbSeason1Eps.size > cinemetaS1Count && cinemetaS1Count > 0
        val priorCinemetaEpsCount = if (seasonNumber > 0) {
            cinemetaVideos.count { it.seasonNumber in 1 until seasonNumber }
        } else 0

        val merged = cmSeasonEps.mapIndexed { idx, ep ->
            val cumulativeEpNum = if (seasonNumber > 0) priorCinemetaEpsCount + idx + 1 else -1
            val byCumulative = if (isLumpedSeries && cumulativeEpNum in 1..tmdbSeason1Eps.size) {
                tmdbSeason1Eps.firstOrNull { it.episodeNumber == cumulativeEpNum }
            } else null
            val byTitle = if (byCumulative == null) {
                tmdbSeason1Eps.firstOrNull { t ->
                    t.title.isNotBlank() && t.title.trim().equals(ep.title.trim(), ignoreCase = true)
                }
            } else null
            val byDate = if (byCumulative == null && byTitle == null) {
                tmdbSeason1Eps.firstOrNull { t -> isAirDateWithinDays(t.airDate, ep.airDate, 3L) }
            } else null

            val tmdbMatch = byCumulative ?: byTitle ?: byDate
            val shMatch = skyHookEps.firstOrNull { it.episodeNumber == ep.episodeNumber }
            val resolvedStill = tmdbMatch?.stillUrl ?: shMatch?.stillUrl ?: ep.stillUrl
            val resolvedOverview = if (ep.overview.isNullOrBlank()) (tmdbMatch?.overview ?: shMatch?.overview) else ep.overview
            val resolvedRuntime = ep.runtimeMinutes ?: tmdbMatch?.runtimeMinutes ?: shMatch?.runtimeMinutes

            ep.copy(
                stillUrl = resolvedStill,
                overview = resolvedOverview,
                runtimeMinutes = resolvedRuntime,
                voteAverage = tmdbMatch?.voteAverage ?: ep.voteAverage,
                voteCount = tmdbMatch?.voteCount ?: ep.voteCount,
                ratingSource = if (tmdbMatch?.voteAverage != null) tmdbMatch.ratingSource else ep.ratingSource
            )
        }
        return enrichEpisodesWithAccurateRatings(merged, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
    }

    if (skyHookEps.isNotEmpty()) {
        return enrichEpisodesWithAccurateRatings(skyHookEps, effectiveImdbId, seasonNumber, showTitle = showTitle, tmdbId = tmdbId)
    }

    return emptyList()
}

internal fun EnrichmentRepository.extractSeriesBaseTitle(title: String): String {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return trimmed
    val stripped = trimmed
        .replace(
            Regex("(?i)(?:\\s*[:\\-–]\\s*|\\s+)(?:(?:the\\s+)?final\\s+season|season\\s*\\d+|\\d+(?:st|nd|rd|th)\\s+season|part\\s*\\d+|cour\\s*\\d+).*$"),
            ""
        )
        .trim()
        .trimEnd(':', '-', '–')
        .trim()
    return stripped.takeIf { it.length >= 2 } ?: trimmed
}

internal fun EnrichmentRepository.isTitleMatchingBase(baseTitle: String, vararg candidates: String?): Boolean {
    val stopwords = setOf(
        "the", "and", "of", "in", "to", "a", "an", "no", "wa", "ga", "ni", "wo", "de",
        "season", "part", "cour", "final", "tv", "ova", "movie", "special", "specials",
        "2nd", "3rd", "4th", "5th"
    )
    fun tokenize(raw: String): Pair<String, List<String>> {
        val cleaned = raw.lowercase()
            .replace(Regex("(?<=[a-z0-9])[:;](?=[a-z0-9])"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        val compact = cleaned.replace(" ", "")
        val words = cleaned.split(Regex("\\s+"))
            .filter { it.length >= 2 && it !in stopwords }
            .distinct()
        return compact to words
    }
    val (compactBase, baseWords) = tokenize(baseTitle)
    val dashPrefixRaw = Regex("""^(.+?)\s+[-–]\s*.*$""").find(baseTitle.trim())?.groupValues?.getOrNull(1)?.trim()
    val prefixCompact = dashPrefixRaw?.let { tokenize(it).first }?.takeIf { it.length >= 6 }

    for (rawCand in candidates) {
        val cand = rawCand?.trim()?.takeIf { it.isNotEmpty() } ?: continue
        val (candCompact, candWordsList) = tokenize(cand)
        val candWords = candWordsList.toSet()
        if (compactBase.length >= 4 && (candCompact.contains(compactBase) || (candCompact.length >= 4 && compactBase.contains(candCompact)))) {
            return true
        }
        if (prefixCompact != null && candCompact.startsWith(prefixCompact)) {
            return true
        }
        if (baseWords.isNotEmpty()) {
            val anchor = baseWords.first()
            val anchorMatch = anchor in candWords || (anchor.length >= 4 && candCompact.contains(anchor))
            if (anchorMatch) {
                if (baseWords.size == 1) return true
                val matchedCount = baseWords.count { it in candWords || (it.length >= 4 && candCompact.contains(it)) }
                if (matchedCount >= minOf(2, baseWords.size)) return true
            }
        } else if (compactBase.length >= 3 && candCompact.contains(compactBase)) {
            return true
        }
    }
    return false
}

internal suspend fun EnrichmentRepository.fetchKitsuSeasonDataImpl(title: String, seasonNumber: Int): EnrichmentRepository.KitsuSeasonData? = withContext(Dispatchers.IO) {
    val cacheKey = "$title:$seasonNumber"
    kitsuSeasonDataCache[cacheKey]?.let { return@withContext it }
    try {
        val baseTitle = extractSeriesBaseTitle(title)
        val candidateQueries = if (seasonNumber > 1) {
            listOfNotNull(
                "$baseTitle Season $seasonNumber",
                "$baseTitle $seasonNumber",
                baseTitle
            ).distinct()
        } else {
            listOf(baseTitle, title).distinct()
        }

        var matchedAnime: kotlinx.serialization.json.JsonObject? = null

        for (query in candidateQueries) {
            val encoded = java.net.URLEncoder.encode(query, "UTF-8")
            val url = "https://kitsu.io/api/edge/anime?filter[text]=$encoded&page[limit]=10"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.api+json")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()

            val items = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string() ?: return@use emptyList()
                val root = json.parseToJsonElement(body) as? JsonObject ?: return@use emptyList()
                (root["data"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
            }

            if (items.isEmpty()) continue

            if (seasonNumber <= 1) {
                matchedAnime = items.firstOrNull { item ->
                    val attrs = item["attributes"] as? JsonObject
                    val canonical = (attrs?.get("canonicalTitle") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val titlesObj = attrs?.get("titles") as? JsonObject
                    val allTitles = titlesObj?.values?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty() + canonical
                    isTitleMatchingBase(baseTitle, *allTitles.toTypedArray())
                }
                if (matchedAnime != null) break
            } else {
                for (item in items) {
                    val attrs = item["attributes"] as? JsonObject
                    val canonical = (attrs?.get("canonicalTitle") as? JsonPrimitive)?.contentOrNull?.lowercase() ?: ""
                    val titlesObj = attrs?.get("titles") as? JsonObject
                    val allTitlesRaw = titlesObj?.values?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty() + canonical
                    if (!isTitleMatchingBase(baseTitle, *allTitlesRaw.toTypedArray())) continue
                    val allTitles = allTitlesRaw.map { it.lowercase() }
                    val posterObj = attrs?.get("posterImage") as? JsonObject
                    val hasPoster = (posterObj?.get("large") as? JsonPrimitive)?.contentOrNull != null ||
                        (posterObj?.get("original") as? JsonPrimitive)?.contentOrNull != null
                    val isSeasonMatch = allTitles.any { t ->
                        t.contains("${seasonNumber}nd") ||
                        t.contains("${seasonNumber}rd") ||
                        t.contains("${seasonNumber}th") ||
                        t.contains("season $seasonNumber") ||
                        t.contains(" $seasonNumber") ||
                        t.contains("第${seasonNumber}期") ||
                        t.contains("s$seasonNumber")
                    }
                    if (isSeasonMatch && hasPoster) {
                        matchedAnime = item
                        break
                    } else if (isSeasonMatch && matchedAnime == null) {
                        matchedAnime = item
                    }
                }
                if (matchedAnime != null) break
            }
        }

        if (matchedAnime == null) return@withContext null

        val posterObj = (matchedAnime["attributes"] as? JsonObject)?.get("posterImage") as? JsonObject
        val posterUrl = (posterObj?.get("large") as? JsonPrimitive)?.contentOrNull
            ?: (posterObj?.get("original") as? JsonPrimitive)?.contentOrNull
            ?: (posterObj?.get("medium") as? JsonPrimitive)?.contentOrNull

        val result = EnrichmentRepository.KitsuSeasonData(posterUrl = posterUrl, stills = emptyMap())
        kitsuSeasonDataCache[cacheKey] = result
        result
    } catch (_: Exception) {
        null
    }
}

internal suspend fun EnrichmentRepository.fetchAniListSeasonPosterImpl(title: String, seasonNumber: Int): String? = withContext(Dispatchers.IO) {
    val strippedTitle = extractSeriesBaseTitle(title)
    val cacheKey = "$strippedTitle:$seasonNumber"
    aniListSeasonPosterCache[cacheKey]?.let { return@withContext it }

    try {
        val query = """
            query (${'$'}search: String) {
              Page(page: 1, perPage: 6) {
                media(search: ${'$'}search, type: ANIME) {
                  title { romaji english }
                  coverImage { extraLarge large }
                }
              }
            }
        """.trimIndent()
        val suffix = if (seasonNumber in 11..13) "th" else when (seasonNumber % 10) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
        val searchQueries = if (seasonNumber <= 1) {
            listOf(strippedTitle)
        } else {
            listOf(
                "$strippedTitle Season $seasonNumber",
                "$strippedTitle $seasonNumber$suffix Season"
            ).distinct()
        }
        for (sq in searchQueries) {
            val jsonPayload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("search", sq)
                }
            }.toString()
            val req = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(jsonPayload.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "OmniTrack/1.0")
                .build()
            val foundImg = NetworkPacer.withAniListPacing {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withAniListPacing null
                    val body = resp.body?.string() ?: return@withAniListPacing null
                    val root = json.parseToJsonElement(body).jsonObject
                    val mediaList = root["data"]?.jsonObject?.get("Page")?.jsonObject?.get("media")?.jsonArray.orEmpty()
                    for (itemElem in mediaList) {
                        val media = itemElem.jsonObject
                        val titleObj = media["title"]?.jsonObject
                        val rTitle = titleObj?.get("romaji")?.jsonPrimitive?.contentOrNull.orEmpty()
                        val eTitle = titleObj?.get("english")?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (!isTitleMatchingBase(strippedTitle, rTitle, eTitle)) continue
                        if (seasonNumber >= 2) {
                            val combined = "$rTitle $eTitle".lowercase()
                            val hasSeason = combined.contains("season $seasonNumber") ||
                                combined.contains("${seasonNumber}nd") ||
                                combined.contains("${seasonNumber}rd") ||
                                combined.contains("${seasonNumber}th") ||
                                combined.contains("part $seasonNumber") ||
                                combined.contains(" $seasonNumber")
                            if (!hasSeason) continue
                        }
                        val cover = media["coverImage"]?.jsonObject
                        val url = cover?.get("extraLarge")?.jsonPrimitive?.contentOrNull
                            ?: cover?.get("large")?.jsonPrimitive?.contentOrNull
                        if (!url.isNullOrBlank()) return@withAniListPacing url
                    }
                    null
                }
            }
            if (!foundImg.isNullOrBlank()) {
                aniListSeasonPosterCache[cacheKey] = foundImg
                return@withContext foundImg
            }
        }
        null
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        null
    }
}
