package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.BuildConfig
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Adds the TMDB token as an `Authorization: Bearer` header on every request. */
private class TmdbAuthInterceptor(private val token: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request().newBuilder()
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .build()
        return chain.proceed(request)
    }
}

/** A single shared API instance for the whole app. */
object TmdbClient {
    private const val BASE_URL = "https://api.themoviedb.org/3/"

    // TMDB sends many fields we don't use; ignoreUnknownKeys skips them instead of failing.
    private val json = Json { ignoreUnknownKeys = true }

    private val okHttp = OkHttpClient.Builder()
        .addInterceptor(TmdbAuthInterceptor(BuildConfig.TMDB_READ_TOKEN))
        .build()

    val api: TmdbApi = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(okHttp)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(TmdbApi::class.java)
}
