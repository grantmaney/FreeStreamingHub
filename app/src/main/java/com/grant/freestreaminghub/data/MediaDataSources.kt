package com.grant.freestreaminghub.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/**
 * Builds ExoPlayers for network streams. With the media3-exoplayer-hls module on the classpath,
 * DefaultMediaSourceFactory plays HLS (.m3u8) playlists, including live ones.
 *
 * Tuned for smooth playback over low delay: these streams come from busy servers that often
 * deliver video barely faster than it plays, so the player keeps a cushion:
 *  - each stall moves playback 3 s further behind live (up to what the stream allows), and it
 *    never speeds up to catch back up, so the cushion it gained stays
 *  - after a stall it waits for 6 s of video before playing again (instead of 5 s), so it doesn't
 *    stutter play-stall-play
 *  - downloads go through one shared OkHttp client, which keeps connections open between the
 *    small video chunks (a live stream fetches one every 2-6 s)
 */
object MediaDataSources {
    /** Stream downloads only (no keys). Shared so connections are reused across chunks and players. */
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            // Live CDNs often redirect between http and https.
            .followSslRedirects(true)
            .build()
    }

    @Volatile private var meter: DefaultBandwidthMeter? = null

    /**
     * The download-speed estimate every player shares (the player screen shows it). It starts at
     * 8 Mbps instead of ExoPlayer's cautious guess, so a stream opens in HD on a good connection
     * instead of starting blurry and creeping up; it corrects itself after the first chunks.
     */
    @OptIn(UnstableApi::class)
    fun bandwidthMeter(context: Context): DefaultBandwidthMeter =
        meter ?: synchronized(this) {
            meter ?: DefaultBandwidthMeter.Builder(context.applicationContext).setInitialBitrateEstimate(8_000_000).build().also { meter = it }
        }

    /**
     * Best quality on or off. On: always the stream's sharpest version, whatever the speed
     * estimate says (busy stream servers make the estimate read low, which kept full screen
     * blurrier than it needed to be). Off: ExoPlayer picks by measured speed (fewer stalls).
     */
    @OptIn(UnstableApi::class)
    fun setBestQuality(player: ExoPlayer, on: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(on).build()
    }

    /**
     * A player already loading [url] and set to start as soon as it can. For live HLS it
     * starts at the live edge. The caller owns the player and must release() it.
     */
    @OptIn(UnstableApi::class)
    fun buildPlayer(context: Context, url: String, title: String, headers: Map<String, String> = emptyMap()): ExoPlayer {
        // Live stream hosts refuse requests that don't look like their own web player (403), so
        // send a browser User-Agent and the stream's own site as Referer/Origin, unless the
        // playlist named other values. A named Referer (the player page) also sets the Origin to
        // that page's site, as a browser would; some hosts refuse their own site as Origin.
        // Header values are never logged.
        fun siteOf(u: String) = u.substringBefore("://") + "://" + u.substringAfter("://").substringBefore('/').substringBefore('?')
        val referer = headers["Referer"] ?: (siteOf(url) + "/")
        val sent = mapOf("Referer" to referer, "Origin" to siteOf(referer)) + headers.filterKeys { it != "User-Agent" }
        val http = OkHttpDataSource.Factory(client)
            .setUserAgent(headers["User-Agent"] ?: BROWSER_UA)
            .setDefaultRequestProperties(sent)
        val media = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            // Say it's HLS when the URL shows it; otherwise let ExoPlayer work it out.
            .apply { if (".m3u8" in url.substringBefore('?').lowercase()) setMimeType(MimeTypes.APPLICATION_M3U8) }
            // Slow down a touch (unnoticeable) to grow the cushion; never speed up to chase live.
            .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(0.97f).setMaxPlaybackSpeed(1f).build())
            .build()
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setBandwidthMeter(bandwidthMeter(context))
            .setLoadControl(
                DefaultLoadControl.Builder()
                    // Buffer 30-60 s ahead when the stream allows; start after 2.5 s; after a stall, 6 s.
                    .setBufferDurationsMs(30_000, 60_000, 2_500, 6_000)
                    .build(),
            )
            .setLivePlaybackSpeedControl(
                DefaultLivePlaybackSpeedControl.Builder().setTargetLiveOffsetIncrementOnRebufferMs(3_000).build(),
            )
            .build()
            .apply {
                setMediaItem(media)
                prepare()
                playWhenReady = true
            }
    }

    private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"

    /** Most streams the Multi-View screen plays at once. TV chips have a few hardware video decoders; 4 is the safe top. */
    const val MAX_MULTI_VIEW = 4

    /**
     * Players for the Multi-View grid, one per URL (at most [MAX_MULTI_VIEW]). They all start
     * muted (the screen unmutes the focused one) and capped at 720p, so four live streams fit
     * the TV's decoders and bandwidth. [setMultiViewFocus] lifts the cap for the box you're on.
     * The caller owns the players and must release() each one.
     */
    @OptIn(UnstableApi::class)
    fun buildMultiViewPlayers(context: Context, streams: List<LiveEvent>): List<ExoPlayer> =
        streams.take(MAX_MULTI_VIEW).map { e ->
            buildPlayer(context, e.streamUrl, e.title, e.headers).apply {
                volume = 0f
                trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(1280, 720).build()
            }
        }

    /**
     * Makes [active] the one you hear: volume up and full resolution for it; the rest muted and
     * back to the 720p cap. With [fullScreen] (that box fills the screen) it also plays at best
     * quality. A negative [active] mutes all of them.
     */
    @OptIn(UnstableApi::class)
    fun setMultiViewFocus(players: List<ExoPlayer>, active: Int, fullScreen: Boolean = false) {
        players.forEachIndexed { i, p ->
            val on = i == active
            p.volume = if (on) 1f else 0f
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .apply { if (on) clearVideoSizeConstraints() else setMaxVideoSize(1280, 720) }
                .setForceHighestSupportedBitrate(on && fullScreen)
                .build()
        }
    }
}
