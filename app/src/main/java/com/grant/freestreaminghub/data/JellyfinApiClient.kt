package com.grant.freestreaminghub.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

/** Jellyfin REST endpoints we use. Paths are relative to the server's base URL. */
interface JellyfinApi {
    /** Library items. Retrofit leaves out query parameters that are null. */
    @GET("Items")
    suspend fun items(
        @Query("ParentId") parentId: String,
        @Query("IncludeItemTypes") includeItemTypes: String,
        @Query("Recursive") recursive: Boolean = true,
        @Query("Filters") filters: String? = null,
        @Query("userId") userId: String? = null,
        @Query("Fields") fields: String = "Overview",
        @Query("SortBy") sortBy: String = "SortName",
        @Query("EnableUserData") enableUserData: Boolean = true,
    ): JellyfinItemsResponse
}

/** How the player gets the video: the original file, or an HLS stream the server transcodes. */
enum class StreamMode {
    /** The original file as-is. Least work for the server; the TV must support its codecs. */
    Direct,

    /** HLS transcoded to H.264/AAC: plays everywhere, but uses the server's CPU. */
    Hls,
}

/**
 * Talks to a self-hosted Jellyfin server.
 *
 * [httpClient] must add the auth headers for the server's host only; [fromBuildConfig] uses
 * MediaDataSources' client with MediaServer's headers, the same setup the player uses for streams.
 */
class JellyfinApiClient(
    private val baseUrl: HttpUrl,
    httpClient: OkHttpClient,
    private val userId: String = "",
) {
    companion object {
        private const val TICKS_PER_MS = 10_000L

        /** The client for the server in local.properties, or null if it isn't set up. */
        fun fromBuildConfig(): JellyfinApiClient? {
            val url = MediaServer.baseUrl ?: return null
            if (!MediaServer.isConfigured) return null
            val client = MediaDataSources.mediaHttpClient(MediaServer.headers(), MediaServer.allowedHosts())
            return JellyfinApiClient(url, client, MediaServer.userId)
        }
    }

    // Jellyfin sends many fields we don't use; ignoreUnknownKeys skips them instead of failing.
    private val json = Json { ignoreUnknownKeys = true }

    private val api: JellyfinApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(httpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(JellyfinApi::class.java)

    /**
     * Movies and shows in a library (a Jellyfin collection/folder id), sorted by name.
     * [unplayedOnly] = only what the user hasn't watched (needs a user: a user token, or MEDIA_SERVER_USER_ID).
     * Network and server errors come back as Result.failure instead of throwing.
     */
    suspend fun fetchLibraryItems(collectionId: String, unplayedOnly: Boolean = false): Result<List<MediaItemDto>> =
        try {
            val response = api.items(
                parentId = collectionId,
                includeItemTypes = "Movie,Series",
                filters = if (unplayedOnly) "IsUnplayed" else null,
                userId = userId.ifBlank { null },
            )
            Result.success(response.items.map { it.toMediaItem() })
        } catch (e: CancellationException) {
            throw e // Let coroutine cancellation through (e.g. the screen closed).
        } catch (e: Exception) {
            Result.failure(e)
        }

    /**
     * The URL to pass to PlayerRoute(streamUrl = ...). It carries no token: the player's OkHttp
     * client adds the auth headers, and only for this server's host.
     */
    fun getStreamUrl(itemId: String, mode: StreamMode = StreamMode.Direct): String {
        val url = baseUrl.newBuilder().addPathSegment("Videos").addPathSegment(itemId)
        when (mode) {
            StreamMode.Direct -> url.addPathSegment("stream").addQueryParameter("static", "true")
            StreamMode.Hls -> url.addPathSegment("master.m3u8")
                .addQueryParameter("MediaSourceId", itemId)
                .addQueryParameter("VideoCodec", "h264")
                .addQueryParameter("AudioCodec", "aac")
                .addQueryParameter("MaxAudioChannels", "2")
                .addQueryParameter("SegmentContainer", "ts")
        }
        return url.build().toString()
    }

    private fun JellyfinItem.toMediaItem() = MediaItemDto(
        id = id,
        title = name,
        kind = when (type) {
            "Movie" -> MediaKind.Movie
            "Series" -> MediaKind.Series
            "Episode" -> MediaKind.Episode
            else -> MediaKind.Other
        },
        year = productionYear,
        overview = overview.orEmpty(),
        runtimeMinutes = runTimeTicks?.let { (it / TICKS_PER_MS / 60_000).toInt() },
        rating = communityRating,
        posterUrl = imageTags["Primary"]?.let { tag ->
            baseUrl.newBuilder()
                .addPathSegments("Items/$id/Images/Primary")
                .addQueryParameter("tag", tag)
                .addQueryParameter("maxHeight", "450")
                .build()
                .toString()
        },
        played = userData?.played ?: false,
        resumePositionMs = (userData?.playbackPositionTicks ?: 0) / TICKS_PER_MS,
    )
}
