package com.grant.freestreaminghub.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.grant.freestreaminghub.HubApp
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/**
 * Builds the TV app's stream players: ExoPlayer behind the shared [StreamPlayer] interface (the
 * desktop app has its own MediaDataSources.kt, with VLC). With the media3-exoplayer-hls module
 * on the classpath, DefaultMediaSourceFactory plays HLS (.m3u8) playlists, including live ones.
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
    private fun bandwidthMeter(context: Context): DefaultBandwidthMeter =
        meter ?: synchronized(this) {
            meter ?: DefaultBandwidthMeter.Builder(context.applicationContext).setInitialBitrateEstimate(8_000_000).build().also { meter = it }
        }

    /**
     * A player already loading [url] and set to start as soon as it can. For live HLS it
     * starts at the live edge. The caller owns the player and must release() it.
     */
    @OptIn(UnstableApi::class)
    fun buildPlayer(url: String, title: String, headers: Map<String, String> = emptyMap()): StreamPlayer {
        val context = HubApp.appContext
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
        val exo = ExoPlayer.Builder(context)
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
        return ExoStreamPlayer(exo, bandwidthMeter(context)).apply {
            exo.setMediaItem(media)
            exo.prepare()
            exo.playWhenReady = true
        }
    }

    private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"

    /** Most streams the Multi-View screen plays at once. TV chips have a few hardware video decoders; 4 is the safe top. */
    const val MAX_MULTI_VIEW = 4

    /**
     * A player for a Multi-View box. It starts muted (the screen unmutes the focused one) and
     * capped at 720p, so four live streams fit the TV's decoders and bandwidth.
     * [setMultiViewFocus] lifts the cap for the box you're on. The caller must release() it.
     */
    fun buildMultiViewPlayer(e: LiveEvent): StreamPlayer =
        buildPlayer(e.streamUrl, e.title, e.headers).apply {
            volume = 0f
            setQuality(maxHeight = 720, best = false)
        }

    /**
     * Makes [active] the one you hear: volume up and full resolution for it; the rest muted and
     * back to the 720p cap. With [fullScreen] (that box fills the screen) it also plays at best
     * quality. A negative [active] mutes all of them.
     */
    fun setMultiViewFocus(players: List<StreamPlayer>, active: Int, fullScreen: Boolean = false) {
        players.forEachIndexed { i, p ->
            val on = i == active
            p.volume = if (on) 1f else 0f
            p.setQuality(maxHeight = if (on) null else 720, best = on && fullScreen)
        }
    }

    /** Where a player's picture is drawn (no controls; the screens draw their own). */
    @OptIn(UnstableApi::class)
    @Composable
    fun VideoSurface(player: StreamPlayer, modifier: Modifier = Modifier) {
        val exo = (player as ExoStreamPlayer).exo
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    isFocusable = false
                }
            },
            // Set in update (not factory) so a box re-attached after full screen gets its player back.
            update = { it.player = exo },
            onRelease = { it.player = null },
        )
    }
}

/** ExoPlayer as a [StreamPlayer]. */
@OptIn(UnstableApi::class)
private class ExoStreamPlayer(val exo: ExoPlayer, private val meter: DefaultBandwidthMeter) : StreamPlayer() {
    init {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) { buffering = state == Player.STATE_BUFFERING }
            override fun onPlayerError(e: PlaybackException) {
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // Fell too far behind the broadcast (e.g. after a long pause): jump back to live.
                    exo.seekToDefaultPosition()
                    exo.prepare()
                } else {
                    // The error's name only (e.g. "io bad http status"); its message can contain the stream URL.
                    onError?.invoke(e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' '))
                }
            }
        })
    }

    override fun play() = exo.play()
    override fun pause() = exo.pause()
    override fun goLive() { exo.seekToDefaultPosition(); exo.play() }
    override fun retry() { exo.seekToDefaultPosition(); exo.prepare(); exo.play() }
    override fun release() = exo.release()

    override var volume: Float
        get() = exo.volume
        set(v) { exo.volume = v }

    override fun setQuality(maxHeight: Int?, best: Boolean) {
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .apply { if (maxHeight == null) clearVideoSizeConstraints() else setMaxVideoSize(maxHeight * 16 / 9, maxHeight) }
            .setForceHighestSupportedBitrate(best)
            .build()
    }

    override fun stats() = StreamStats(
        downloadBps = meter.bitrateEstimate,
        needBps = exo.videoFormat?.bitrate?.takeIf { it != Format.NO_VALUE }?.toLong() ?: 0L,
        bufferedMs = exo.totalBufferedDuration,
        height = exo.videoSize.height,
        best = exo.trackSelectionParameters.forceHighestSupportedBitrate,
    )
}
