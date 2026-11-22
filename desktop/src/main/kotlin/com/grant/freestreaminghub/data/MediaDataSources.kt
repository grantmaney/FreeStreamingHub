package com.grant.freestreaminghub.data

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.nio.ByteBuffer
import javax.swing.SwingUtilities
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat

/**
 * Builds the desktop app's stream players: VLC (the installed VLC app's engine, through the
 * vlcj library) behind the shared [StreamPlayer] interface. The TV app's MediaDataSources.kt
 * uses ExoPlayer instead; the player screens are shared.
 *
 * VLC hands each decoded frame to [VlcStreamPlayer], which turns it into a picture Compose
 * draws, so the screens' overlays (score bug, title bar, spinner) sit on top of the video just
 * like on the TV.
 */
object MediaDataSources {
    /** The TV app logs a few debug lines (commercial-break decisions); the desktop app has no use for them. */
    @Suppress("UNUSED_PARAMETER")
    fun debugLog(tag: String, line: String) {}

    /** One VLC engine for every player; null when VLC isn't installed. */
    private val factory: MediaPlayerFactory? by lazy {
        if (!NativeDiscovery().discover()) return@lazy null
        // No title overlay, no VLC window, no hardware-decoder surfaces (frames come back to us).
        val args = mutableListOf("--no-video-title-show", "--no-snapshot-preview", "--quiet", "--no-xlib")
        // The off-screen test tool (Snapshot.kt) runs silent.
        if (System.getProperty("hub.silent") == "true") args += "--no-audio"
        MediaPlayerFactory(*args.toTypedArray())
    }

    /** Most streams the Multi-View screen plays at once (same as the TV). */
    const val MAX_MULTI_VIEW = 4

    private const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"

    /**
     * A player that starts loading [url] right after the current UI frame (so a [StreamPlayer.setQuality]
     * call made straight after this one still applies). The caller must release() it.
     */
    fun buildPlayer(url: String, title: String, headers: Map<String, String> = emptyMap(), @Suppress("UNUSED_PARAMETER") hls: Boolean = false): StreamPlayer {
        // Live stream hosts refuse requests that don't come from their own web player (403), so
        // send the player page as Referer (the list names it; else the stream's own site) and a
        // browser User-Agent. VLC can't send an Origin header; these hosts accept requests
        // without one. Header values are never logged.
        fun siteOf(u: String) = u.substringBefore("://") + "://" + u.substringAfter("://").substringBefore('/').substringBefore('?')
        val referer = headers["Referer"] ?: (siteOf(url) + "/")
        return VlcStreamPlayer(factory, url, referer, headers["User-Agent"] ?: BROWSER_UA)
    }

    /** A player for a Multi-View box: muted (the screen unmutes the one you're on) and capped at 720p. */
    fun buildMultiViewPlayer(e: LiveEvent): StreamPlayer =
        buildPlayer(e.streamUrl, e.title, e.headers).apply {
            volume = 0f
            setQuality(maxHeight = 720, best = false)
        }

    /**
     * Makes [active] the one you hear; the rest are muted. A negative [active] mutes all of them.
     * [sound] is the box you hear when that isn't [active] (same API as the TV app; the desktop
     * app doesn't detect commercial breaks, so it's always [active] here).
     */
    fun setMultiViewFocus(players: List<StreamPlayer>, active: Int, fullScreen: Boolean = false, sound: Int = active) {
        players.forEachIndexed { i, p ->
            val on = i == active
            p.volume = if (i == sound) 1f else 0f
            p.setQuality(maxHeight = if (on) null else 720, best = on && fullScreen)
        }
    }

    /** Where a player's picture is drawn: the latest frame, scaled to fit, centered. */
    @Composable
    fun VideoSurface(player: StreamPlayer, modifier: Modifier = Modifier) {
        val p = player as VlcStreamPlayer
        Canvas(modifier) {
            val img = p.frame ?: return@Canvas
            val scale = minOf(size.width / img.width, size.height / img.height)
            val w = (img.width * scale).toInt()
            val h = (img.height * scale).toInt()
            drawImage(
                img,
                dstOffset = IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
                dstSize = IntSize(w, h),
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}

/**
 * One stream in VLC. VLC calls back on its own threads; state changes are moved to the UI
 * thread (SwingUtilities.invokeLater) before the screens hear about them.
 */
private class VlcStreamPlayer(
    factory: MediaPlayerFactory?,
    private val url: String,
    private val referer: String,
    private val userAgent: String,
) : StreamPlayer() {
    private val mp: EmbeddedMediaPlayer? = factory?.mediaPlayers()?.newEmbeddedMediaPlayer()
    @Volatile private var released = false
    private var maxHeight: Int? = null
    private var best = false
    private var opened = false
    private var wantVolume = 1f

    /** The newest video frame (Compose state: the video box redraws when it changes). */
    var frame by mutableStateOf<ImageBitmap?>(null)
        private set

    init {
        if (mp == null) {
            SwingUtilities.invokeLater { onError?.invoke("VLC isn't installed") }
        } else {
            val frames = Frames()
            mp.videoSurface().set(factory!!.videoSurfaces().newVideoSurface(frames, frames, true))
            mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun opening(mediaPlayer: MediaPlayer) = ui { buffering = true }
                override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) = ui { buffering = newCache < 100f }
                override fun playing(mediaPlayer: MediaPlayer) = ui {
                    playing = true
                    buffering = false
                    applyVolume() // VLC's audio output only exists once it plays
                }
                override fun paused(mediaPlayer: MediaPlayer) = ui { playing = false }
                override fun stopped(mediaPlayer: MediaPlayer) = ui { playing = false }
                // A live broadcast that "finishes" has stopped arriving.
                override fun finished(mediaPlayer: MediaPlayer) = ui { playing = false; onError?.invoke("stream ended") }
                override fun error(mediaPlayer: MediaPlayer) = ui { playing = false; onError?.invoke("stream error") }
            })
            // Open after this UI frame, so quality set right after building applies.
            SwingUtilities.invokeLater { if (!opened) open() }
        }
    }

    private fun ui(block: () -> Unit) = SwingUtilities.invokeLater { if (!released) block() }

    /** (Re)opens the link at the live edge. */
    private fun open() {
        val mp = mp ?: return
        if (released) return
        opened = true
        buffering = true
        val options = buildList {
            add(":http-referrer=$referer")
            add(":http-user-agent=$userAgent")
            // A 3 s cushion against a slow stream server.
            add(":network-caching=3000")
            maxHeight?.let { add(":adaptive-maxheight=$it") }
            if (best) add(":adaptive-logic=highest")
        }
        mp.media().play(url, *options.toTypedArray())
    }

    private fun applyVolume() {
        // Test runs (hub.silent) stay at 0 even if VLC ignored --no-audio.
        mp?.audio()?.setVolume(if (System.getProperty("hub.silent") == "true") 0 else (wantVolume * 100).toInt())
    }

    override fun play() { mp?.controls()?.setPause(false) }
    override fun pause() { mp?.controls()?.setPause(true) }
    // Reopening is how VLC rejoins a live stream at its newest point.
    override fun goLive() = open()
    override fun retry() = open()

    override fun release() {
        if (released) return
        released = true
        frame = null
        // Stopping VLC can take a moment; don't hold up the screen.
        val mp = mp ?: return
        Thread { runCatching { mp.controls().stop(); mp.release() } }.apply { isDaemon = true }.start()
    }

    override var volume: Float
        get() = wantVolume
        set(v) {
            wantVolume = v
            applyVolume()
        }

    /**
     * VLC picks the stream's quality when it opens it; changing it means reopening (a short
     * gap), so new settings apply from the next (re)open and focus moves never interrupt video.
     */
    override fun setQuality(maxHeight: Int?, best: Boolean) {
        this.maxHeight = maxHeight
        this.best = best
    }

    override fun stats(): StreamStats {
        val mp = mp ?: return StreamStats(0, 0, -1, 0, best)
        val s = runCatching { mp.media().info().statistics() }.getOrNull()
        // VLC reports bitrates in kilobytes per millisecond.
        fun bps(f: Float?) = ((f ?: 0f) * 8_000_000).toLong()
        return StreamStats(
            downloadBps = bps(s?.inputBitrate()),
            needBps = bps(s?.demuxBitrate()),
            bufferedMs = -1, // VLC doesn't say
            height = mp.video().videoDimension()?.height ?: 0,
            best = best,
        )
    }

    /** Receives VLC's decoded frames (BGRA) and turns each into a Compose picture. */
    private inner class Frames : BufferFormatCallback, RenderCallback {
        private var info = ImageInfo(1, 1, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        private var bytes = ByteArray(4)
        // Three pictures in turn, so the one on screen is never the one being filled.
        private val ring = Array(3) { Bitmap() }
        private var next = 0

        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            info = ImageInfo(sourceWidth, sourceHeight, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
            bytes = ByteArray(sourceWidth * sourceHeight * 4)
            return RV32BufferFormat(sourceWidth, sourceHeight)
        }

        override fun newFormatSize(bufferWidth: Int, bufferHeight: Int, displayWidth: Int, displayHeight: Int) = Unit
        override fun allocatedBuffers(buffers: Array<out ByteBuffer>) = Unit
        override fun lock(mediaPlayer: MediaPlayer) = Unit
        override fun unlock(mediaPlayer: MediaPlayer) = Unit

        override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat, displayWidth: Int, displayHeight: Int) {
            if (released) return
            val buffer = nativeBuffers[0]
            buffer.rewind()
            if (buffer.remaining() < bytes.size) return
            buffer.get(bytes)
            val bitmap = ring[next]
            next = (next + 1) % ring.size
            bitmap.installPixels(info, bytes, info.width * 4)
            frame = bitmap.asComposeImageBitmap()
        }
    }
}
