package com.omnitrack.app.ui.components

data class Season(
    val name: String,
    val episodes: List<Episode>
)

data class Episode(
    val number: Int,
    val title: String = "Episode $number",
    val isWatched: Boolean = false,
    val watchDate: String? = null
)
