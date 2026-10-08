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

    /** Most streams the Multi-View screen plays at once. TV chips have a few hardware video decoders; 4 is the safe top. */
    const val MAX_MULTI_VIEW = 4

    /**
     * Players for the Multi-View grid, one per URL (at most [MAX_MULTI_VIEW]). They all start
     * muted (the screen unmutes the focused one) and capped at 720p, so four live streams fit
     * the TV's decoders and bandwidth. [setMultiViewFocus] lifts the cap for the box you're on.
     * The caller owns the players and must release() each one.
     */
    @OptIn(UnstableApi::class)
    fun buildMultiViewPlayers(context: Context, streams: List<Pair<String, String>>): List<ExoPlayer> =
        streams.take(MAX_MULTI_VIEW).map { (url, title) ->
            buildPlayer(context, url, title).apply {
                volume = 0f
                trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(1280, 720).build()
            }
        }

    /**
     * Makes [active] the one you hear: volume up and full resolution for it; the rest muted and
     * back to the 720p cap. A negative [active] mutes all of them.
     */
    @OptIn(UnstableApi::class)
    fun setMultiViewFocus(players: List<ExoPlayer>, active: Int) {
        players.forEachIndexed { i, p ->
            val on = i == active
            p.volume = if (on) 1f else 0f
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .apply { if (on) clearVideoSizeConstraints() else setMaxVideoSize(1280, 720) }
                .build()
        }
    }
}
