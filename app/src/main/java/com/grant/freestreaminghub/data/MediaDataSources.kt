package com.grant.freestreaminghub.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.grant.freestreaminghub.BuildConfig
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * A stream for the player: what to play and which headers to send with it.
 * Headers only go to [allowedHosts]; every other host (CDNs, cross-host redirects) gets none.
 * The defaults are the media server's: its auth headers, sent only to its host.
 */
data class StreamConfig(
    val url: String,
    val title: String,
    val headers: Map<String, String> = MediaServer.headers(),
    val allowedHosts: Set<String> = MediaServer.allowedHosts(),
)

@OptIn(UnstableApi::class)
object MediaDataSources {

    /** Client identification headers. Nothing secret, so they're safe to send to any host. */
    fun clientHeaders(): Map<String, String> = mapOf(
        "X-Client-Name" to "hub",
        "X-Client-Version" to BuildConfig.VERSION_NAME,
        "X-Client-Platform" to "androidtv",
    )

    /** A separate OkHttp client just for media, so it never shares interceptors (or keys) with the API clients. */
    fun mediaHttpClient(httpHeadersMap: Map<String, String>, allowedHosts: Set<String>): OkHttpClient =
        OkHttpClient.Builder()
            // Network interceptor: runs for every network hop, so each redirect target is checked against the allowlist.
            .addNetworkInterceptor(HeaderInterceptor(httpHeadersMap, allowedHosts))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

    fun okHttpDataSourceFactory(httpHeadersMap: Map<String, String>, allowedHosts: Set<String>): OkHttpDataSource.Factory =
        OkHttpDataSource.Factory(mediaHttpClient(httpHeadersMap, allowedHosts))
            .setUserAgent("FreeStreamingHub/${BuildConfig.VERSION_NAME} (Android TV)")

    /**
     * A player whose every HTTP fetch goes through OkHttp: for HLS that's the master playlist,
     * variant playlists, segments, and keys. DefaultMediaSourceFactory picks HLS for .m3u8 URLs
     * (or MimeTypes.APPLICATION_M3U8); DefaultDataSource still handles file:// (local captions).
     */
    fun buildPlayer(context: Context, config: StreamConfig): ExoPlayer {
        val http = okHttpDataSourceFactory(config.headers, config.allowedHosts)
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .build()
    }
}
