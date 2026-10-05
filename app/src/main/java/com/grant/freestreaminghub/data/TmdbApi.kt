package com.grant.freestreaminghub.data

import retrofit2.http.GET

/**
 * TMDB endpoints. Retrofit generates the implementation from these annotations.
 * `suspend` lets callers await the result from a coroutine without blocking a thread.
 */
interface TmdbApi {
    @GET("trending/all/week")
    suspend fun trending(): TmdbPage

    @GET("movie/popular")
    suspend fun popularMovies(): TmdbPage

    @GET("tv/popular")
    suspend fun popularTv(): TmdbPage
}
