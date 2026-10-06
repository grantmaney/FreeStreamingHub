package com.grant.freestreaminghub.data

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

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

    /** One season of a show, with its episodes. */
    @GET("tv/{id}/season/{season}")
    suspend fun tvSeason(@Path("id") id: Int, @Path("season") season: Int): TmdbSeason

    /** Where a title can be watched, per country (data from JustWatch). */
    @GET("movie/{id}/watch/providers")
    suspend fun movieWatchProviders(@Path("id") id: Int): WatchProvidersResponse

    @GET("tv/{id}/watch/providers")
    suspend fun tvWatchProviders(@Path("id") id: Int): WatchProvidersResponse

    /** Searches movies, TV, and people at once. Retrofit URL-encodes the query text. */
    @GET("search/multi")
    suspend fun searchMulti(
        @Query("query") query: String,
        @Query("include_adult") includeAdult: Boolean = false,
    ): TmdbPage
}
