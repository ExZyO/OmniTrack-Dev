package com.omnitrack.app.data.model

data class MediaSeason(
    val seasonNumber: Int,
    val name: String,
    val episodeCount: Int,
    val posterUrl: String? = null,
    val airDate: String? = null
)

data class MediaEpisode(
    val id: Long,
    val episodeNumber: Int,
    val seasonNumber: Int,
    val title: String,
    val overview: String? = null,
    val stillUrl: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
    val voteAverage: Float? = null,
    val voteCount: Int? = null,
    val ratingSource: String? = null,
    val isWatched: Boolean = false,
    val isFiller: Boolean = false,
    val isRecap: Boolean = false,
    val ranobeBookId: Long? = null,
    val isExtra: Boolean = false,
    val displayNumber: String? = null
)

data class NextAiringEpisode(
    val seasonNumber: Int?,
    val episodeNumber: Int,
    val title: String? = null,
    val airDate: String? = null,
    val airingAtEpochSec: Long? = null,
    val timeUntilAiringSec: Long? = null
)

data class EpisodeFillerInfo(
    val episodeNumber: Int,
    val isFiller: Boolean,
    val isRecap: Boolean
)
