package com.grant.freestreaminghub.data

/**
 * Builds full image URLs from the partial paths TMDB returns (e.g. "/abc.jpg").
 * Images are public and served from a CDN, so no token is needed (or sent).
 */
object TmdbImages {
    private const val BASE = "https://image.tmdb.org/t/p/"

    /** w342 is sharp enough for a ~150dp-wide poster on a 1080p TV. */
    fun poster(path: String?): String? = path?.let { "${BASE}w342$it" }

    /** Streaming-service logos (square). w154 stays sharp at ~64dp. */
    fun logo(path: String?): String? = path?.let { "${BASE}w154$it" }

    /** Episode stills (16:9). w300 suits a ~240dp-wide card. */
    fun still(path: String?): String? = path?.let { "${BASE}w300$it" }

    /** Cast headshots. w185 is plenty for a ~110dp circle. */
    fun profile(path: String?): String? = path?.let { "${BASE}w185$it" }

    /** w1280 for full-screen backgrounds. */
    fun backdrop(path: String?): String? = path?.let { "${BASE}w1280$it" }
}
