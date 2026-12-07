package com.grant.freestreaminghub.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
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
import androidx.media3.common.Timeline
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.UriUtil
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.grant.freestreaminghub.HubApp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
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
 *  - it plays 30 s behind live (when the stream keeps that much), so there's more to save up
 *  - it downloads the next few video chunks at once ([ChunkPrefetcher]), since busy servers send
 *    each connection video slower than it plays
 *  - downloads go through one shared OkHttp client, which keeps connections open between the
 *    small video chunks (a live stream fetches one every 2-6 s)
 */
object MediaDataSources {
    /** Debug builds only: a line in the device log (the desktop app's copy of this file has its own). */
    fun debugLog(tag: String, line: String) {
        if (com.grant.freestreaminghub.BuildConfig.DEBUG) android.util.Log.i(tag, line)
    }

    /** A test run on the TV: every player stays at volume 0 (see HubApp's silent_test file). */
    @Volatile var silent = false

    /** Stream downloads only (no keys). Shared so connections are reused across chunks and players. */
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            // A whole request, start to end. The read timeout alone never stops a server that
            // trickles a few bytes now and then, and such a download held a player's prefetch
            // slots for good (a Multi-View box spun forever with no error, 2026-11-07).
            // Generous: with 3-4 streams sharing a slow server, one 6-s chunk can take well over
            // 30 s (a 30-s limit cut those off and restarted them, and the boxes stalled every
            // few seconds, 2026-11-07).
            .callTimeout(120, TimeUnit.SECONDS)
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
    fun buildPlayer(url: String, title: String, headers: Map<String, String> = emptyMap(), multiView: Boolean = false, hls: Boolean = false): StreamPlayer {
        val context = HubApp.appContext
        // Live stream hosts refuse requests that don't look like their own web player (403), so
        // send a browser User-Agent and the stream's own site as Referer/Origin, unless the
        // playlist named other values. A named Referer (the player page) also sets the Origin to
        // that page's site, as a browser would; some hosts refuse their own site as Origin.
        // Header values are never logged.
        fun siteOf(u: String) = u.substringBefore("://") + "://" + u.substringAfter("://").substringBefore('/').substringBefore('?')
        val referer = headers["Referer"] ?: (siteOf(url) + "/")
        val sent = mapOf("Referer" to referer, "Origin" to siteOf(referer)) + headers.filterKeys { it != "User-Agent" }
        val ua = headers["User-Agent"] ?: BROWSER_UA
        val http = HeaderFallbackFactory(
            withHeaders = OkHttpDataSource.Factory(client).setUserAgent(ua).setDefaultRequestProperties(sent),
            bare = OkHttpDataSource.Factory(client).setUserAgent(ua),
            ownHost = Uri.parse(url).host.orEmpty(),
        )
        val prefetch = ChunkPrefetcher(http, bandwidthMeter(context))
        val media = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            // Say it's HLS when the URL or the list shows it; otherwise let ExoPlayer work it out.
            .apply { if (hls || ".m3u8" in url.substringBefore('?').lowercase()) setMimeType(MimeTypes.APPLICATION_M3U8) }
            // Play 30 s behind live (or as far back as the stream keeps) for a bigger cushion. Slow
            // down a touch (unnoticeable) to grow it; never speed up to chase live.
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(30_000).setMinPlaybackSpeed(0.97f).setMaxPlaybackSpeed(1f).build(),
            )
            .build()
        // A listener in the audio chain keeps the last second of sound for break detection.
        val tap = SoundTap()
        // Then every stream's loudness evened out (Leveler), before the player's own volume.
        val leveler = LevelerProcessor()
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(tap, leveler))
                    .build()
        }
        val exo = ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DataSource.Factory { PrefetchingDataSource(http.createDataSource(), prefetch) })
                    .setLoadErrorHandlingPolicy(PatientLoadPolicy()),
            )
            .setBandwidthMeter(bandwidthMeter(context))
            .setLoadControl(
                if (multiView) {
                    // The buffered video lives in the app's memory. Four players at 60 s each filled
                    // it on the TV (2026-11-07: 103 of 127 MB, multi-second clean-ups, all four
                    // boxes stuttering). With the larger memory allowance (largeHeap), each box
                    // keeps 20-40 s, at most 24 MB; 15-20 s / 12 MB left too little cushion for
                    // these slow servers (boxes stalled every few seconds).
                    DefaultLoadControl.Builder()
                        .setBufferDurationsMs(20_000, 40_000, 2_500, 6_000)
                        .setTargetBufferBytes(24 * 1024 * 1024)
                        .setPrioritizeTimeOverSizeThresholds(false)
                        .build()
                } else {
                    DefaultLoadControl.Builder()
                        // Buffer 30-60 s ahead when the stream allows; start after 2.5 s; after a stall, 6 s.
                        .setBufferDurationsMs(30_000, 60_000, 2_500, 6_000)
                        .build()
                },
            )
            .setLivePlaybackSpeedControl(
                DefaultLivePlaybackSpeedControl.Builder().setTargetLiveOffsetIncrementOnRebufferMs(3_000).build(),
            )
            .build()
        return ExoStreamPlayer(exo, bandwidthMeter(context), tap, leveler, onRelease = prefetch::close).apply {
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
        buildPlayer(e.streamUrl, e.title, e.headers, multiView = true, hls = e.hls).apply {
            volume = 0f
            setQuality(maxHeight = 720, best = false)
        }

    /**
     * Makes [active] the one you hear: volume up and full resolution for it; the rest muted and
     * capped: 720p, or 540p with 4 on screen (each box is a quarter of the screen then, and four
     * 720p streams were too much for the TV). With [fullScreen] (that box fills the screen) it
     * also plays at best quality. A negative [active] mutes all of them. [sound] is the box you
     * hear when that isn't [active] (a commercial on yours); -1 = none (full screen during a break).
     */
    fun setMultiViewFocus(players: List<StreamPlayer>, active: Int, fullScreen: Boolean = false, sound: Int = active) {
        val cap = if (players.size >= 4) 540 else 720
        players.forEachIndexed { i, p ->
            val on = i == active
            p.volume = if (i == sound) 1f else 0f
            p.setQuality(maxHeight = if (on) null else cap, best = on && fullScreen)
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
            update = {
                it.player = exo
                (player as ExoStreamPlayer).surface = it.videoSurfaceView as? SurfaceView
            },
            onRelease = {
                it.player = null
                val p = player as ExoStreamPlayer
                if (p.surface === it.videoSurfaceView) p.surface = null
            },
        )
    }
}

private val MAIN = Handler(Looper.getMainLooper())

/** ExoPlayer as a [StreamPlayer]. */
@OptIn(UnstableApi::class)
private class ExoStreamPlayer(
    val exo: ExoPlayer,
    private val meter: DefaultBandwidthMeter,
    private val tap: SoundTap,
    private val leveler: LevelerProcessor,
    private val onRelease: () -> Unit,
) : StreamPlayer() {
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
    override fun release() {
        released = true
        MAIN.removeCallbacks(tick)
        exo.release()
        onRelease()
    }

    // ---- Commercial-break detection: once a second, the last second of sound (and the picture,
    // while it's drawn) go through the models on BreakAnalysis's thread, then into the detector.
    private var released = false
    private var detector: BreakDetector? = null
    private var busy = false
    private var ticks = 0
    private var lastCheckMs = 0L // when the last check's sound was taken (for the filter's seconds)

    override var detectBreaks: Boolean = false
        set(on) {
            if (field == on) return
            field = on
            tap.listening = on
            MAIN.removeCallbacks(tick)
            if (on) MAIN.postDelayed(tick, 1_000) else { onBreak = false; breakChance = 0f; leveler.hold = false }
        }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (released || !detectBreaks) return
            MAIN.postDelayed(this, 1_000)
            if (++ticks < breakEverySec.coerceAtLeast(1)) return
            // Paused or stalled: nothing new to hear; skip (the detector keeps its state).
            if (busy || !exo.isPlaying) return
            val sound = tap.lastSecond(minFresh = 12_000) ?: return
            ticks = 0
            busy = true
            val now = android.os.SystemClock.elapsedRealtime()
            val seconds = if (lastCheckMs == 0L) 1 else ((now - lastCheckMs + 500) / 1000).toInt().coerceIn(1, 10)
            lastCheckMs = now
            grabPicture { px -> analyse(sound, px, seconds) }
        }
    }

    private fun analyse(sound: FloatArray, picture: IntArray?, seconds: Int) {
        runCatching {
            BreakAnalysis.thread.execute {
                val result = runCatching {
                    val d = detector ?: BreakDetector(BreakAnalysis.model).also { detector = it }
                    val scores = BreakAnalysis.soundScores(sound)
                    val embedding = picture?.let { BreakAnalysis.pictureEmbedding(it) }
                    d.step(scores, embedding, seconds, picture)
                    BreakLog.Step(d.chance.toFloat(), d.lastSound, if (embedding != null) d.lastPicture else null, d.lastMemory)
                }
                MAIN.post {
                    busy = false
                    val step = result.getOrNull() ?: return@post
                    if (released || !detectBreaks) return@post
                    breakChance = step.chance
                    onBreak = step.chance > 0.5f
                    leveler.hold = onBreak
                    BreakLog.record(System.identityHashCode(this), clockTimeMs(), step)
                }
            }
        }.onFailure { busy = false }
    }

    override fun behindLiveMs(): Long {
        // The stream's own clock at the frame on screen, plus a few seconds for the source's
        // capture; trusted when it's sensible (a wrong clock in the playlist gives nonsense).
        val clock = clockTimeMs()
        if (clock > 0) {
            val d = System.currentTimeMillis() - clock + 3_000
            if (d in 5_000L..300_000L) return d
        }
        // No clock: how far behind the playlist's newest piece we play, plus the source's own lag.
        val offset = runCatching { exo.currentLiveOffset }.getOrDefault(C.TIME_UNSET)
        if (offset != C.TIME_UNSET && offset in 1L..300_000L) return offset + 15_000
        return DEFAULT_BEHIND_LIVE_MS
    }

    /** The broadcast's own clock at the frame on screen (from #EXT-X-PROGRAM-DATE-TIME), or -1. */
    private fun clockTimeMs(): Long = runCatching {
        val tl = exo.currentTimeline
        if (tl.isEmpty) return@runCatching -1L
        val w = tl.getWindow(exo.currentMediaItemIndex, Timeline.Window())
        if (w.windowStartTimeMs == C.TIME_UNSET) -1L else w.windowStartTimeMs + exo.currentPosition
    }.getOrDefault(-1L)

    override var volume: Float = 1f
        set(v) { field = v; exo.volume = if (MediaDataSources.silent) 0f else v }

    override fun setQuality(maxHeight: Int?, best: Boolean) {
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .apply { if (maxHeight == null) clearVideoSizeConstraints() else setMaxVideoSize(maxHeight * 16 / 9, maxHeight) }
            .setForceHighestSupportedBitrate(best)
            .build()
    }

    /** Where this player's picture is drawn right now (set by VideoSurface), for the break detector. */
    var surface: SurfaceView? = null
    private var grabbing = false

    // PixelCopy reads the video surface's current picture, scaled down to 224 x 224 (MobileNet's
    // input). Null when it isn't on screen (a Multi-View box hidden behind a full-screen one).
    private fun grabPicture(onFrame: (IntArray?) -> Unit) {
        val width = BreakDetector.PICTURE
        val height = BreakDetector.PICTURE
        val view = surface
        if (view == null || grabbing || !view.holder.surface.isValid || view.width == 0 || !view.isShown) return onFrame(null)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        grabbing = true
        runCatching {
            PixelCopy.request(view, bmp, { result ->
                grabbing = false
                val px = if (result == PixelCopy.SUCCESS) IntArray(width * height).also { bmp.getPixels(it, 0, width, 0, 0, width, height) } else null
                bmp.recycle()
                onFrame(px)
            }, MAIN)
        }.onFailure { grabbing = false; bmp.recycle(); onFrame(null) }
    }

    override fun stats() = StreamStats(
        downloadBps = meter.bitrateEstimate,
        needBps = exo.videoFormat?.bitrate?.takeIf { it != Format.NO_VALUE }?.toLong() ?: 0L,
        bufferedMs = exo.totalBufferedDuration,
        height = exo.videoSize.height,
        best = exo.trackSelectionParameters.forceHighestSupportedBitrate,
    )
}

/**
 * Downloads a live stream's next few video chunks at the same time instead of one after another.
 * Busy stream servers send each connection video slower than it plays (RedZone, 2026-11-01: a
 * 6-second chunk took 5-18 s on one connection; 4 at once arrived 2-3x faster), and ExoPlayer
 * fetches one chunk at a time, so it kept running dry. [PrefetchingDataSource] shows this every
 * playlist that passes; when the player asks for a chunk, this also starts the [AHEAD] after it,
 * and those requests are then answered from memory.
 * Playlists that cut one file into byte ranges, or use fMP4 init sections or LL-HLS parts, pass
 * straight through (whole-file downloads would be wrong there).
 */
@OptIn(UnstableApi::class)
private class ChunkPrefetcher(private val http: DataSource.Factory, private val meter: TransferListener) {
    private val pool = Executors.newFixedThreadPool(AHEAD + 1)
    /** Each media playlist's chunk links, in play order, and when the player last read it. */
    private val lists = ConcurrentHashMap<String, List<String>>()
    private val readAt = ConcurrentHashMap<String, Long>()
    private val chunks = ConcurrentHashMap<String, Future<ByteArray>>()

    fun onPlaylist(url: String, text: String) {
        if ("#EXTINF" !in text || "#EXT-X-BYTERANGE" in text || "#EXT-X-MAP" in text || "#EXT-X-PART:" in text) return
        // Resolved the way ExoPlayer's HLS parser does, so the links match its requests.
        lists[url] = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { UriUtil.resolve(url, it) }.toList()
        val now = System.currentTimeMillis()
        readAt[url] = now
        // A live player re-reads the playlist it plays every few seconds. One it stopped reading
        // is a quality it left (Multi-View changes quality as focus moves): drop it, and stop its
        // downloads, which would otherwise keep memory and download slots busy.
        readAt.entries.removeAll { (u, t) -> (now - t > STALE_LIST_MS).also { stale -> if (stale) lists.remove(u) } }
        // Forget chunks that have left every playlist.
        chunks.entries.removeAll { (key, task) ->
            lists.values.none { key in it }.also { gone -> if (gone) task.cancel(true) }
        }
    }

    fun isChunk(url: String) = lists.values.any { url in it }

    /** The chunk's bytes (waiting for its download if needed); also starts the next [AHEAD]. */
    fun get(url: String, headers: Map<String, String>): ByteArray {
        val task = start(url, headers)
        lists.values.firstOrNull { url in it }?.let { list ->
            val i = list.indexOf(url)
            list.drop(i + 1).take(AHEAD).forEach { start(it, headers) }
            // Chunks before this one have been read into the player's own buffer: let them go
            // (keeping them held each piece of video twice in memory).
            list.take(i).forEach { chunks.remove(it) }
        }
        return try {
            // Bounded: a chunk that isn't here by then means the player should try again (it
            // retries a failed load, and after repeated failures Multi-View recovers the box),
            // not wait forever behind downloads that are stuck.
            task.get(CHUNK_WAIT_S, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            chunks.remove(url, task)
            task.cancel(true)
            throw IOException("chunk took over $CHUNK_WAIT_S s")
        } catch (e: CancellationException) {
            // Dropped with a playlist the player left; asked again, it downloads again.
            chunks.remove(url, task)
            throw IOException("chunk download was stopped")
        } catch (e: ExecutionException) {
            chunks.remove(url, task)   // asked again later, it downloads again
            throw e.cause as? IOException ?: IOException(e.cause)
        } catch (e: InterruptedException) {
            // ExoPlayer cancelled this load; the download carries on for the next request.
            Thread.currentThread().interrupt()
            throw InterruptedIOException()
        }
    }

    private fun start(url: String, headers: Map<String, String>): Future<ByteArray> =
        chunks.computeIfAbsent(url) { pool.submit(Callable { download(url, headers) }) }

    private fun download(url: String, headers: Map<String, String>): ByteArray {
        // Reports to the shared speed meter, which adds up downloads running at the same time.
        val source = http.createDataSource().apply { addTransferListener(meter) }
        try {
            val length = source.open(DataSpec.Builder().setUri(url).setHttpRequestHeaders(headers).build())
            // Known size (the usual case): read straight into one array of that size. A growing
            // buffer copies a multi-MB chunk several times, and with 4 streams those copies kept
            // the TV busy cleaning up memory.
            if (length != C.LENGTH_UNSET.toLong() && length in 1..64L * 1024 * 1024) {
                val bytes = ByteArray(length.toInt())
                var at = 0
                while (at < bytes.size) {
                    val n = source.read(bytes, at, bytes.size - at)
                    if (n == C.RESULT_END_OF_INPUT) break
                    at += n
                }
                return if (at == bytes.size) bytes else bytes.copyOf(at)
            }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = source.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            source.close()
        }
    }

    fun close() {
        pool.shutdownNow()
        chunks.clear()
    }

    companion object {
        /** Chunks downloaded ahead of the one playing next (so up to 4 at once). */
        const val AHEAD = 3
        /** A playlist not read again for this long is one the player left. */
        const val STALE_LIST_MS = 30_000L
        /** Longest wait for one chunk (the HTTP request itself gives up after 120 s). */
        const val CHUNK_WAIT_S = 125L
    }
}

/**
 * ExoPlayer's view of the network, for one player: chunks [prefetch] knows come from it; anything
 * else goes to [upstream], and playlists are read whole on the way so [prefetch] learns the chunks.
 */
@OptIn(UnstableApi::class)
private class PrefetchingDataSource(private val upstream: DataSource, private val prefetch: ChunkPrefetcher) : DataSource {
    private var passthrough = false
    private var bytes: ByteArray? = null
    private var pos = 0
    private var end = 0
    private var uri: Uri? = null

    // Only direct downloads report here; prefetched chunks reported theirs when they downloaded.
    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val url = dataSpec.uri.toString()
        if (prefetch.isChunk(url)) {
            uri = dataSpec.uri
            return serve(prefetch.get(url, dataSpec.httpRequestHeaders), dataSpec)
        }
        val length = upstream.open(dataSpec)
        val type = upstream.responseHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.firstOrNull().orEmpty()
        if (".m3u8" !in url.substringBefore('?').lowercase() && "mpegurl" !in type.lowercase()) {
            passthrough = true
            return length
        }
        // A playlist (a few KB): read it whole, show it to the prefetcher, then serve the copy.
        // Its links are relative to where it was actually served from (after redirects).
        val real = upstream.uri ?: dataSpec.uri
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val n = upstream.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(buf, 0, n)
            }
        } finally {
            upstream.close()
        }
        val all = out.toByteArray()
        prefetch.onPlaylist(real.toString(), String(all, Charsets.UTF_8))
        uri = real
        bytes = all
        pos = 0
        end = all.size
        return all.size.toLong()
    }

    /** Serves [all] from the requested position (a resumed load asks for the rest of a chunk). */
    private fun serve(all: ByteArray, dataSpec: DataSpec): Long {
        val from = dataSpec.position.coerceAtMost(all.size.toLong()).toInt()
        val left = all.size - from
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) left else minOf(dataSpec.length, left.toLong()).toInt()
        bytes = all
        pos = from
        end = from + length
        return length.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (passthrough) return upstream.read(buffer, offset, length)
        val b = bytes ?: return C.RESULT_END_OF_INPUT
        if (length == 0) return 0
        if (pos >= end) return C.RESULT_END_OF_INPUT
        val n = minOf(length, end - pos)
        System.arraycopy(b, pos, buffer, offset, n)
        pos += n
        return n
    }

    override fun getUri(): Uri? = if (passthrough) upstream.uri else uri

    override fun getResponseHeaders(): Map<String, List<String>> = if (passthrough) upstream.responseHeaders else emptyMap()

    override fun close() {
        if (passthrough) upstream.close()
        passthrough = false
        bytes = null
        uri = null
    }
}

/**
 * The player site's Referer/Origin go with every request, but some streams' video pieces come from
 * another network that refuses them (2026-11-15: an NFL game's pieces answered 404 with the site's
 * Referer and 200 without). When a host other than the stream's own refuses a request (401-404),
 * it is asked again without those headers, and from then on this player asks it without them.
 */
@OptIn(UnstableApi::class)
internal class HeaderFallbackFactory(
    private val withHeaders: DataSource.Factory,
    private val bare: DataSource.Factory,
    private val ownHost: String,
) : DataSource.Factory {
    private val bareHosts = ConcurrentHashMap.newKeySet<String>()

    override fun createDataSource(): DataSource = object : DataSource {
        private val listeners = mutableListOf<TransferListener>()
        private var current: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener }

        private fun make(f: DataSource.Factory) = f.createDataSource().also { s -> listeners.forEach(s::addTransferListener) }

        override fun open(dataSpec: DataSpec): Long {
            val host = dataSpec.uri.host.orEmpty()
            if (host in bareHosts) return make(bare).also { current = it }.open(dataSpec)
            val first = make(withHeaders).also { current = it }
            return try {
                first.open(dataSpec)
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if (host == ownHost || host.isEmpty() || e.responseCode !in 401..404) throw e
                runCatching { first.close() }
                val second = make(bare).also { current = it }
                second.open(dataSpec).also { bareHosts += host }
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            current?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): Uri? = current?.uri

        override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

        override fun close() {
            current?.close()
            current = null
        }
    }
}

/**
 * Some stream servers refuse a piece now and then (403/404/5xx) and serve it a moment later
 * (2026-11-15, an NFL game: about 1 request in 4 refused, the same piece fine seconds later).
 * ExoPlayer's default treats a refused piece as final and stops the stream; this asks again,
 * 1-4 s apart, up to [TRIES] times, without dropping the quality level, before giving up.
 */
@OptIn(UnstableApi::class)
internal class PatientLoadPolicy : DefaultLoadErrorHandlingPolicy(TRIES) {
    private fun flaky(e: java.io.IOException) =
        e is HttpDataSource.InvalidResponseCodeException && e.responseCode in FLAKY_CODES

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (flaky(loadErrorInfo.exception)) minOf(1_000L * loadErrorInfo.errorCount, 4_000L)
        else super.getRetryDelayMsFor(loadErrorInfo)

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? =
        if (flaky(loadErrorInfo.exception) && loadErrorInfo.errorCount < TRIES) null
        else super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)

    companion object {
        const val TRIES = 8
        val FLAKY_CODES = setOf(403, 404, 410, 429, 500, 502, 503, 504)
    }
}
