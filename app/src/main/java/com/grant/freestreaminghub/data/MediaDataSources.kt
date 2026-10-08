package com.grant.freestreaminghub.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * Builds ExoPlayers for network streams. With the media3-exoplayer-hls module on the classpath,
 * DefaultMediaSourceFactory plays HLS (.m3u8) playlists, including live ones.
 */
object MediaDataSources {
    /**
     * A player already loading [url] and set to start as soon as it can. For live HLS it
     * starts at the live edge. The caller owns the player and must release() it.
     */
    @OptIn(UnstableApi::class)
    fun buildPlayer(context: Context, url: String, title: String): ExoPlayer {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("FreeStreamingHub/1.0 (Android TV)")
            // Live CDNs often redirect between http and https.
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        val media = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            // Say it's HLS when the URL shows it; otherwise let ExoPlayer work it out.
            .apply { if (".m3u8" in url.substringBefore('?').lowercase()) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .build()
            .apply {
                setMediaItem(media)
                prepare()
                playWhenReady = true
            }
    }
}
