package com.grant.freestreaminghub.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One page of results, the wrapper TMDB uses for every list endpoint. */
@Serializable
data class TmdbPage(
    val page: Int = 1,
    val results: List<TmdbItem> = emptyList(),
)

/**
 * A movie or TV show from a TMDB list.
 * Movies use `title`/`release_date`; TV shows use `name`/`first_air_date`.
 * Every field has a default so a missing key in the JSON can't crash parsing.
 */
@Serializable
data class TmdbItem(
    val id: Int,
    @SerialName("media_type") val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    val overview: String = "",
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
) {
    /** The title to show, whichever field TMDB filled in. */
    val displayTitle: String get() = title ?: name ?: "Untitled"
}

@Serializable
data class TmdbGenre(val id: Int, val name: String)

/**
 * Full details for one movie or TV show (from movie/{id} or tv/{id}).
 * Movie-only fields (runtime) and TV-only fields (seasons) are nullable.
 */
@Serializable
data class TmdbDetail(
    val id: Int,
    val title: String? = null,
    val name: String? = null,
    val tagline: String? = null,
    val overview: String = "",
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    val runtime: Int? = null,
    @SerialName("number_of_seasons") val numberOfSeasons: Int? = null,
    val genres: List<TmdbGenre> = emptyList(),
) {
    val displayTitle: String get() = title ?: name ?: "Untitled"

    /** "2025" from "2025-07-18"; null if TMDB has no date. */
    val year: String? get() = (releaseDate ?: firstAirDate)?.take(4)?.takeIf { it.isNotBlank() }
}
