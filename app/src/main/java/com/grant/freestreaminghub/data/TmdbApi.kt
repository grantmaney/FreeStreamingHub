package com.grant.freestreaminghub.data

import retrofit2.http.GET
import retrofit2.http.Path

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

    /** {id} in the path is filled in from the `id` parameter. */
    @GET("movie/{id}")
    suspend fun movieDetail(@Path("id") id: Int): TmdbDetail

    @GET("tv/{id}")
    suspend fun tvDetail(@Path("id") id: Int): TmdbDetail
}
