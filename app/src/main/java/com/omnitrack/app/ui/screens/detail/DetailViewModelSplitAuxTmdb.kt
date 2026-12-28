package com.omnitrack.app.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.withTimeoutOrNull
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.SeasonMetaEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity
import com.omnitrack.app.data.fanfic.FanficParsedWork
import com.omnitrack.app.data.fanfic.FanficSiteEngine
import com.omnitrack.app.data.enrichment.AwardHonorItem
import com.omnitrack.app.data.enrichment.AwardWinnerEntry
import com.omnitrack.app.data.enrichment.BookEnrichmentSource
import com.omnitrack.app.data.enrichment.ComicEnrichmentSource
import com.omnitrack.app.data.enrichment.ComicIssueSeed
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.enrichment.GameEnrichmentSource
import com.omnitrack.app.data.enrichment.VisualNovelEnrichmentSource
import com.omnitrack.app.data.enrichment.WatchProviderBundle
import com.omnitrack.app.data.enrichment.WatchProvidersAndAwardsClient
import com.omnitrack.app.data.model.BookAuthorProfile
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.BookEditionItem
import com.omnitrack.app.data.model.BookEntryType
import com.omnitrack.app.data.model.BookFormat
import com.omnitrack.app.data.model.BookLiteraryForm
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.ComicEntryType
import com.omnitrack.app.data.model.ComicFormat
import com.omnitrack.app.data.model.ComicTrackingMode
import com.omnitrack.app.data.model.FanficSourceLink
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.data.model.canonicalizeFanficUrl
import com.omnitrack.app.data.model.decodeFanficMeta
import com.omnitrack.app.data.model.encodeFanficMeta
import com.omnitrack.app.data.model.GameCompletionTier
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.GameEntryType
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaSeason
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.NextAiringEpisode
import com.omnitrack.app.data.model.AnimeAiringSchedule
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.preferences.DetailSectionItem
import com.omnitrack.app.data.preferences.DetailsPageLayoutDefaults
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.CachedMultiRatings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.heroRatingsCacheKey
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.data.network.NetworkClient
import com.omnitrack.app.data.sync.TrackerMetadataCodec
import com.omnitrack.app.data.sync.TrackerSyncEngine
import com.omnitrack.app.data.sync.TrackerSyncOutcome
import com.omnitrack.app.data.sync.TrackerTokenManager
import kotlinx.coroutines.Job
import com.omnitrack.app.ui.components.Episode
import com.omnitrack.app.ui.components.Season
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Collections
import com.omnitrack.app.data.model.AnimeTagItem
import com.omnitrack.app.data.preferences.PreferredTitleLanguage
import com.omnitrack.app.data.repository.DantotsuCommentsRepository
import com.omnitrack.app.ui.screens.detail.components.DiscussionComment
import com.omnitrack.app.ui.screens.detail.components.createSampleDiscussionComments
import com.omnitrack.app.ui.screens.detail.components.CastMember
import com.omnitrack.app.ui.screens.detail.components.CommunityReview
import com.omnitrack.app.ui.screens.detail.components.MediaTrailer
import com.omnitrack.app.ui.screens.detail.components.NetworkProductionCompany
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import com.omnitrack.app.data.model.ExternalLinkItem

// Split from DetailViewModel.kt (pure move, no behaviour change). See review packet.

internal suspend fun DetailViewModel.loadTmdbAux(
    scope: kotlinx.coroutines.CoroutineScope,
    item: MediaItemEntity,
    tmdbKey: String,
    recs: MutableList<RecommendationItem>,
    revs: MutableList<CommunityReview>,
    castMembers: MutableList<CastMember>,
    trailerList: MutableList<MediaTrailer>,
    compList: MutableList<NetworkProductionCompany>,
    initialCollName: String?,
    initialCollParts: List<RecommendationItem>,
    isStillCurrentItem: () -> Boolean,
    persistAuxCache: () -> Unit
): Pair<String?, List<RecommendationItem>> {
    return with(scope) {
    var fetchedCollName = initialCollName
    var fetchedCollParts = initialCollParts
        val type = if (item.mediaType == com.omnitrack.app.data.model.MediaType.MOVIE) "movie" else "tv"
        val client = NetworkClient.sharedClient

        // Consolidated 1-Shot TMDb append_to_response (~100ms total for ALL details)
        try {
            val oneShotUrl = "https://api.themoviedb.org/3/$type/${item.tmdbId}?api_key=$tmdbKey&append_to_response=credits,videos,recommendations"
            val oneShotReq = Request.Builder().url(oneShotUrl).get().build()
            client.newCall(oneShotReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string()
                    if (body != null) {
                        if (!isStillCurrentItem()) return@use
                        val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject

                        // 1. Parse Credits (Cast)
                        val castArray = root["credits"]?.jsonObject?.get("cast")?.jsonArray
                        if (castArray != null) {
                            val newCast = mutableListOf<CastMember>()
                            for (elem in castArray.take(15)) {
                                val obj = elem.jsonObject
                                val name = obj["name"]?.jsonPrimitive?.content ?: continue
                                val character = obj["character"]?.jsonPrimitive?.content
                                val profilePath = obj["profile_path"]?.jsonPrimitive?.content
                                val personId = obj["id"]?.jsonPrimitive?.content?.toLongOrNull()
                                newCast.add(
                                    CastMember(
                                        name = name,
                                        character = character,
                                        avatarUrl = profilePath?.let { "https://image.tmdb.org/t/p/w185$it" },
                                        tmdbPersonId = personId
                                    )
                                )
                            }
                            if (newCast.isNotEmpty() && isStillCurrentItem()) {
                                castMembers.clear()
                                castMembers.addAll(newCast)
                                _cast.value = castMembers
                            }
                        }

                        // 2. Parse Videos (Trailers & Teasers)
                        val videoResults = root["videos"]?.jsonObject?.get("results")?.jsonArray
                        if (videoResults != null) {
                            val newTrailers = mutableListOf<MediaTrailer>()
                            for (elem in videoResults) {
                                val obj = elem.jsonObject
                                val site = obj["site"]?.jsonPrimitive?.content ?: ""
                                val key = obj["key"]?.jsonPrimitive?.content ?: continue
                                val title = obj["name"]?.jsonPrimitive?.content ?: "Official Trailer"
                                val typeStr = obj["type"]?.jsonPrimitive?.content ?: "Trailer"
                                if (site.equals("YouTube", ignoreCase = true)) {
                                    newTrailers.add(MediaTrailer(title = title, youtubeKey = key, type = typeStr))
                                }
                            }
                            if (newTrailers.isNotEmpty() && isStillCurrentItem()) {
                                trailerList.clear()
                                trailerList.addAll(newTrailers)
                                _trailers.value = trailerList
                            }
                        }

                        // 3. Parse Recommendations
                        val recResults = root["recommendations"]?.jsonObject?.get("results")?.jsonArray
                        if (recResults != null) {
                            val newRecs = mutableListOf<RecommendationItem>()
                            for (elem in recResults.take(10)) {
                                val obj = elem.jsonObject
                                val title = obj["title"]?.jsonPrimitive?.content ?: obj["name"]?.jsonPrimitive?.content ?: continue
                                val poster = obj["poster_path"]?.jsonPrimitive?.content ?: continue
                                val rating = obj["vote_average"]?.jsonPrimitive?.content?.toFloatOrNull()
                                val year = (obj["release_date"]?.jsonPrimitive?.content ?: obj["first_air_date"]?.jsonPrimitive?.content)?.take(4)
                                val backdrop = obj["backdrop_path"]?.jsonPrimitive?.content
                                val synopsis = obj["overview"]?.jsonPrimitive?.content
                                val recId = obj["id"]?.jsonPrimitive?.content?.toLongOrNull()

                                newRecs.add(
                                    RecommendationItem(
                                        title = title,
                                        coverUrl = "https://image.tmdb.org/t/p/w500$poster",
                                        releaseYear = year,
                                        rating = rating,
                                        mediaType = item.mediaType,
                                        synopsis = synopsis,
                                        tmdbId = recId,
                                        bannerUrl = backdrop?.let { "https://image.tmdb.org/t/p/original$it" }
                                    )
                                )
                            }
                            if (newRecs.isNotEmpty() && isStillCurrentItem()) {
                                recs.clear()
                                recs.addAll(newRecs)
                                _recommendations.value = recs
                            }
                        }

                        // 4. Parse Networks & Production Companies
                        val netList = mutableListOf<NetworkProductionCompany>()
                        val netArray = root["networks"]?.jsonArray
                        netArray?.forEach { nElem ->
                            val nObj = nElem.jsonObject
                            val nId = nObj["id"]?.jsonPrimitive?.content?.toLongOrNull()
                            val nName = nObj["name"]?.jsonPrimitive?.content ?: return@forEach
                            val nLogo = nObj["logo_path"]?.jsonPrimitive?.content?.let { "https://image.tmdb.org/t/p/w300$it" }
                            netList.add(NetworkProductionCompany(id = nId, name = nName, logoUrl = nLogo, kind = "network"))
                        }
                        val prodList = mutableListOf<NetworkProductionCompany>()
                        val prodArray = root["production_companies"]?.jsonArray
                        prodArray?.forEach { pElem ->
                            val pObj = pElem.jsonObject
                            val pId = pObj["id"]?.jsonPrimitive?.content?.toLongOrNull()
                            val pName = pObj["name"]?.jsonPrimitive?.content ?: return@forEach
                            val pLogo = pObj["logo_path"]?.jsonPrimitive?.content?.let { "https://image.tmdb.org/t/p/w300$it" }
                            prodList.add(NetworkProductionCompany(id = pId, name = pName, logoUrl = pLogo, kind = "company"))
                        }
                        compList.clear()
                        if (netList.isNotEmpty()) {
                            compList.addAll(netList)
                        } else {
                            val logosOnly = prodList.filter { !it.logoUrl.isNullOrBlank() }
                            compList.addAll(if (logosOnly.isNotEmpty()) logosOnly else prodList)
                        }
                        if (compList.isNotEmpty() && isStillCurrentItem()) {
                            _companies.value = compList
                        }

                        // 5. Movie Franchise Collection (belongs_to_collection)
                        if (type == "movie") {
                            val collObj = root["belongs_to_collection"]?.let {
                                if (it is kotlinx.serialization.json.JsonObject) it else null
                            }
                            val collId = collObj?.get("id")?.jsonPrimitive?.content?.toLongOrNull()
                            if (collId != null) {
                                launch(Dispatchers.IO) {
                                    val collData = enrichmentRepository.fetchTmdbCollection(collId, tmdbKey)
                                    if (collData != null && isStillCurrentItem()) {
                                        _collectionName.value = collData.name
                                        _collectionItems.value = collData.parts
                                        persistAuxCache()
                                    }
                                }
                            }
                        }

                        val tmdbOverview = root["overview"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { !it.equals("null", ignoreCase = true) }
                        if (!tmdbOverview.isNullOrBlank() && item.id <= 0 && isStillCurrentItem() && _previewItem.value != null) {
                            val cur = _previewItem.value!!
                            if (cur.synopsis.isNullOrBlank()) {
                                val updated = cur.copy(synopsis = tmdbOverview)
                                _previewItem.value = updated
                                _previewStack.update { stack ->
                                    if (stack.isNotEmpty()) stack.dropLast(1) + updated else listOf(updated)
                                }
                            }
                        }

                        persistAuxCache()
                    }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }

        // Parallel Background Fetch: Trakt Community Reviews (does NOT block cast or recommendations!)
        launch(Dispatchers.IO) {
            try {
                val searchType = if (type == "movie") "movie" else "show"
                val commentsEndpointType = if (type == "movie") "movies" else "shows"
                val traktApiKey = com.omnitrack.app.data.sync.TrackerAccountVerifier.TRAKT_CLIENT_ID
                var targetId: String? = null

                if (item.tmdbId != null) {
                    val traktSearchUrl = "https://api.trakt.tv/search/tmdb/${item.tmdbId}?type=$searchType"
                    val traktSearchReq = Request.Builder()
                        .url(traktSearchUrl)
                        .header("Content-Type", "application/json")
                        .header("trakt-api-version", "2")
                        .header("trakt-api-key", traktApiKey)
                        .header("User-Agent", "OmniTrack/1.0.0 (Android)")
                        .get()
                        .build()

                    client.newCall(traktSearchReq).execute().use { searchResp ->
                        if (searchResp.isSuccessful) {
                            val searchBody = searchResp.body?.string().orEmpty()
                            val searchJson = Json { ignoreUnknownKeys = true }.parseToJsonElement(searchBody).jsonArray
                            val firstItem = searchJson.firstOrNull()?.jsonObject
                            val mediaObj = firstItem?.get(if (type == "movie") "movie" else "show")?.jsonObject
                            val ids = mediaObj?.get("ids")?.jsonObject
                            targetId = ids?.get("slug")?.jsonPrimitive?.content
                                ?: ids?.get("trakt")?.jsonPrimitive?.content
                                ?: ids?.get("imdb")?.jsonPrimitive?.content
                        }
                    }
                }

                if (targetId == null && item.title.isNotBlank()) {
                    val titleQueryUrl = "https://api.trakt.tv/search/$searchType?query=" + java.net.URLEncoder.encode(item.title, "UTF-8")
                    val titleSearchReq = Request.Builder()
                        .url(titleQueryUrl)
                        .header("Content-Type", "application/json")
                        .header("trakt-api-version", "2")
                        .header("trakt-api-key", traktApiKey)
                        .header("User-Agent", "OmniTrack/1.0.0 (Android)")
                        .get()
                        .build()

                    client.newCall(titleSearchReq).execute().use { titleResp ->
                        if (titleResp.isSuccessful) {
                            val titleBody = titleResp.body?.string().orEmpty()
                            val titleJson = Json { ignoreUnknownKeys = true }.parseToJsonElement(titleBody).jsonArray
                            val firstItem = titleJson.firstOrNull()?.jsonObject
                            val mediaObj = firstItem?.get(if (type == "movie") "movie" else "show")?.jsonObject
                            val ids = mediaObj?.get("ids")?.jsonObject
                            targetId = ids?.get("slug")?.jsonPrimitive?.content
                                ?: ids?.get("trakt")?.jsonPrimitive?.content
                                ?: ids?.get("imdb")?.jsonPrimitive?.content
                        }
                    }
                }

                if (targetId != null) {
                    val commentsUrl = "https://api.trakt.tv/$commentsEndpointType/$targetId/comments/likes?page=1&limit=100"
                    val commentsReq = Request.Builder()
                        .url(commentsUrl)
                        .header("Content-Type", "application/json")
                        .header("trakt-api-version", "2")
                        .header("trakt-api-key", traktApiKey)
                        .header("User-Agent", "OmniTrack/1.0.0 (Android)")
                        .get()
                        .build()

                    client.newCall(commentsReq).execute().use { commentsResp ->
                        if (commentsResp.isSuccessful) {
                            val commentsBody = commentsResp.body?.string().orEmpty()
                            val commentsArray = Json { ignoreUnknownKeys = true }.parseToJsonElement(commentsBody).jsonArray
                            val traktRevs = mutableListOf<CommunityReview>()
                            for (elem in commentsArray) {
                                val commentObj = elem.jsonObject
                                val commentText = commentObj["comment"]?.jsonPrimitive?.content ?: continue
                                val userObj = commentObj["user"]?.jsonObject
                                val authorName = userObj?.get("name")?.jsonPrimitive?.content
                                    ?: userObj?.get("username")?.jsonPrimitive?.content
                                    ?: "Trakt Member"
                                val userRating = commentObj["user_rating"]?.jsonPrimitive?.content?.toFloatOrNull()
                                val likes = commentObj["likes"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                                val spoiler = commentObj["spoiler"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                                val reviewFlag = commentObj["review"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
                                    ?: (commentText.length > 200)
                                val date = commentObj["created_at"]?.jsonPrimitive?.content?.take(10)

                                val sanitized = sanitizeCommunityComment(commentText)
                                if (sanitized.isNotBlank()) {
                                    traktRevs.add(
                                        CommunityReview(
                                            author = authorName,
                                            username = userObj?.get("username")?.jsonPrimitive?.content,
                                            source = "Trakt",
                                            rating = userRating,
                                            comment = sanitized,
                                            date = date,
                                            hasSpoiler = spoiler || commentText.contains("[spoiler]", ignoreCase = true),
                                            isReview = reviewFlag,
                                            likes = likes
                                        )
                                    )
                                }
                            }
                            if (traktRevs.isNotEmpty() && isStillCurrentItem()) {
                                revs.clear()
                                revs.addAll(traktRevs)
                                _reviews.value = revs
                                persistAuxCache()
                            }
                        }
                    }
                }

                // Fallback to TMDb Community Reviews if Trakt is empty
                if (revs.isEmpty() && isStillCurrentItem()) {
                    val tmdbRevUrl = "https://api.themoviedb.org/3/$type/${item.tmdbId}/reviews?api_key=$tmdbKey"
                    val req = Request.Builder().url(tmdbRevUrl).get().build()
                    client.newCall(req).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string()
                            if (body != null) {
                                val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(body).jsonObject
                                val results = root["results"]?.jsonArray
                                if (results != null) {
                                    val tmdbRevs = mutableListOf<CommunityReview>()
                                    for (elem in results.take(15)) {
                                        val obj = elem.jsonObject
                                        val author = obj["author"]?.jsonPrimitive?.content ?: "Community Member"
                                        val content = obj["content"]?.jsonPrimitive?.content ?: continue
                                        val rating = obj["author_details"]?.jsonObject?.get("rating")?.jsonPrimitive?.content?.toFloatOrNull()
                                        val hasSpoiler = content.contains("[spoiler]", ignoreCase = true) || content.contains("spoiler alert", ignoreCase = true)
                                        tmdbRevs.add(
                                            CommunityReview(
                                                author = author,
                                                username = obj["author_details"]?.jsonObject?.get("username")?.jsonPrimitive?.content,
                                                source = "TMDb Community",
                                                rating = rating,
                                                comment = sanitizeCommunityComment(content),
                                                hasSpoiler = hasSpoiler,
                                                isReview = content.length > 150
                                            )
                                        )
                                    }
                                    if (tmdbRevs.isNotEmpty() && isStillCurrentItem()) {
                                        revs.clear()
                                        revs.addAll(tmdbRevs)
                                        _reviews.value = revs
                                        persistAuxCache()
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    return fetchedCollName to fetchedCollParts
}
}
