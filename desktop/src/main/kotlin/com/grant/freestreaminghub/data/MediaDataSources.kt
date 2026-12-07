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
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import com.sun.jna.Pointer
import uk.co.caprica.vlcj.player.base.callback.AudioCallback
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
        // Sound comes back to us too (VlcStreamPlayer.StreamAudio), also in silent test runs:
        // they measure it without playing it.
        MediaPlayerFactory("--no-video-title-show", "--no-snapshot-preview", "--quiet", "--no-xlib")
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
     * Makes [active] the one you're on; [sound] is the box you hear (a different one while
     * [active] is on a commercial break and the sound follows the game). The rest are muted.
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

/** Sound from VLC: 48 kHz (the 16 kHz copy for the commercial checker averages groups of 3). */
private const val AUDIO_RATE = 48_000

/**
 * One stream in VLC. VLC calls back on its own threads; state changes are moved to the UI
 * thread (SwingUtilities.invokeLater) before the screens hear about them.
 *
 * Sound: VLC hands every block of decoded sound to [StreamAudio], which plays it through Java
 * Sound itself. Before 2026-12-04 VLC played it, and VLC's volume on Windows is the whole app's
 * audio session: muting one Multi-View box (volume 0) muted every stream, and Windows remembered
 * it for the next start. Now each stream has its own volume, the app has one volume and mute on
 * top ([DesktopAudio]), the level meter reads the samples, and the commercial checker hears them.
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
    @Volatile private var wantVolume = 1f
    private val frames = Frames()
    private val audio = StreamAudio()

    /** The newest video frame (Compose state: the video box redraws when it changes). */
    var frame by mutableStateOf<ImageBitmap?>(null)
        private set

    init {
        if (mp == null) {
            SwingUtilities.invokeLater { onError?.invoke("VLC isn't installed") }
        } else {
            DesktopAudio.streams++
            DesktopAudio.sources += audio
            mp.videoSurface().set(factory!!.videoSurfaces().newVideoSurface(frames, frames, true))
            // 48 kHz stereo 16-bit, whatever the stream has (VLC converts).
            mp.audio().callback("S16N", AUDIO_RATE, 2, audio)
            mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun opening(mediaPlayer: MediaPlayer) = ui { buffering = true }
                override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) = ui { buffering = newCache < 100f }
                override fun playing(mediaPlayer: MediaPlayer) = ui {
                    playing = true
                    buffering = false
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

    override fun play() { mp?.controls()?.setPause(false) }
    override fun pause() { mp?.controls()?.setPause(true) }
    // Reopening is how VLC rejoins a live stream at its newest point.
    override fun goLive() = open()
    override fun retry() = open()

    override fun release() {
        if (released) return
        released = true
        frame = null
        checker.stop()
        val mp = mp ?: return
        DesktopAudio.streams--
        DesktopAudio.sources -= audio
        // Stopping VLC can take a moment; don't hold up the screen.
        Thread { runCatching { mp.controls().stop(); mp.release() }; audio.close() }.apply { isDaemon = true }.start()
    }

    override var volume: Float
        get() = wantVolume
        set(v) { wantVolume = v.coerceIn(0f, 1f) }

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

    // ---- Commercial-break detection, as on the TV (its MediaDataSources.kt): every
    // [breakEverySec] seconds the last second of sound and the picture go through the models on
    // BreakAnalysis's thread, then into the detector.
    private var detector: BreakDetector? = null
    private var busy = false
    private var ticks = 0
    private var lastCheckMs = 0L

    private val checker = javax.swing.Timer(1_000) { tick() }

    override var detectBreaks: Boolean = false
        set(on) {
            if (field == on) return
            field = on
            audio.listening = on
            if (on && mp != null && !released) checker.restart() else { checker.stop(); onBreak = false; breakChance = 0f }
        }

    private fun tick() {
        if (released || !detectBreaks) return
        if (++ticks < breakEverySec.coerceAtLeast(1)) return
        // Paused or stalled: nothing new to hear; skip (the detector keeps its state).
        if (busy || !playing) return
        val sound = audio.lastSecond(minFresh = 12_000) ?: return
        ticks = 0
        busy = true
        val now = System.currentTimeMillis()
        val seconds = if (lastCheckMs == 0L) 1 else ((now - lastCheckMs + 500) / 1000).toInt().coerceIn(1, 10)
        lastCheckMs = now
        val picture = frames.picture()
        runCatching {
            BreakAnalysis.thread.execute {
                val chance = runCatching {
                    val d = detector ?: BreakDetector(BreakAnalysis.model).also { detector = it }
                    d.step(BreakAnalysis.soundScores(sound), picture?.let { BreakAnalysis.pictureEmbedding(it) }, seconds, picture)
                    d.chance.toFloat()
                }.getOrNull()
                SwingUtilities.invokeLater {
                    busy = false
                    if (chance == null || released || !detectBreaks) return@invokeLater
                    breakChance = chance
                    onBreak = chance > 0.5f
                }
            }
        }.onFailure { busy = false }
    }

    /**
     * Plays one stream's sound. VLC calls [play] with each block of decoded samples (48 kHz,
     * stereo, 16-bit) at about the time it should be heard; this measures it for the meter,
     * keeps a 16 kHz mono copy for the commercial checker, applies this stream's volume times
     * the app's, and queues it for this stream's own writer thread, which owns its Java Sound
     * line (Windows mixes the lines). VLC's thread never touches the sound device: calling Java
     * Sound from it froze the app (2026-12-04).
     */
    private inner class StreamAudio : AudioCallback, DesktopAudio.Source {
        private var shorts = ShortArray(0)
        private var lastGain = 0f
        private val meter = StreamLevel()
        val leveler = com.grant.freestreaminghub.data.Leveler(AUDIO_RATE, 2)
        override val loudness: String get() = leveler.levelDb?.let { "%.1f dBFS -> gain %+.1f dB".format(it, leveler.gainDb) } ?: "measuring"

        override val level: Float get() = meter.current
        override val heard: Boolean get() = wantVolume > 0.01f && playing
        @Volatile override var output: String = "none"
            private set

        // 16 kHz mono ring for the commercial checker (48 kHz: each step averages 3 samples).
        private val ring = FloatArray(BreakDetector.SAMPLE_RATE * 2)
        private var write = 0
        private var fresh = 0
        private var acc = 0f
        private var accN = 0
        @Volatile var listening = false

        // ---- Hand-off to the writer thread. VLC hands sound over early, each block stamped with
        // when it should be heard (VLC's clock); the writer sends each to the device just in time,
        // so the sound stays in step with the picture. Capped at ~3 s in case the stamps stall.
        private inner class Block(val pts: Long, val bytes: ByteArray)
        private val queue = java.util.concurrent.LinkedBlockingQueue<Block>()
        private val queuedBytes = java.util.concurrent.atomic.AtomicInteger()
        private val maxQueued = AUDIO_RATE * 4 * 3
        @Volatile private var running = true
        @Volatile private var paused = false
        @Volatile private var flushes = 0
        private val playsSound = !DesktopAudio.silent || DesktopAudio.silentLine

        private val writer = Thread({ writeLoop() }, "stream-audio").apply { isDaemon = true; if (playsSound) start() }

        private fun writeLoop() {
            var line: SourceDataLine? = null
            var seenFlushes = 0
            var stopped = false
            val bytesPerUs = AUDIO_RATE * 4 / 1e6
            try {
                while (running) {
                    if (line == null) {
                        line = runCatching {
                            val format = AudioFormat(AUDIO_RATE.toFloat(), 16, 2, true, false)
                            (AudioSystem.getLine(javax.sound.sampled.DataLine.Info(SourceDataLine::class.java, format)) as SourceDataLine).apply {
                                // 200 ms of room on the device: small enough to stay in sync with the picture.
                                open(format, AUDIO_RATE * 4 / 5)
                                start()
                            }
                        }.getOrNull()
                        if (line == null) { output = "no sound device"; return }
                    }
                    if (flushes != seenFlushes) { seenFlushes = flushes; line.flush() }
                    if (paused != stopped) { stopped = paused; if (stopped) line.stop() else line.start() }
                    val block = queue.peek()
                    if (block == null || stopped) { Thread.sleep(5); continue }
                    // How long until this block is due, after what the device already holds.
                    val onDeviceUs = ((line.bufferSize - line.available()) / bytesPerUs).toLong()
                    val lead = if (block.pts > 0) block.pts - uk.co.caprica.vlcj.binding.lib.LibVlc.libvlc_clock() - onDeviceUs else 0L
                    output = "device %d ms, next block due in %d ms".format(onDeviceUs / 1000, lead / 1000)
                    if (lead > 4_000) { Thread.sleep((lead / 1000).coerceIn(1, 20)); continue }
                    queue.poll()
                    queuedBytes.addAndGet(-block.bytes.size)
                    // Over a quarter second late (a stall): skip it rather than fall behind the picture.
                    if (lead < -250_000) continue
                    line.write(block.bytes, 0, block.bytes.size)
                }
            } catch (_: InterruptedException) {
            } finally {
                runCatching { line?.stop(); line?.close() }
            }
        }

        override fun play(mediaPlayer: MediaPlayer, samples: Pointer, sampleCount: Int, pts: Long) {
            if (released) return
            val n = sampleCount * 2
            if (shorts.size < n) shorts = ShortArray(n)
            samples.read(0, shorts, 0, n)

            var sum = 0.0
            for (i in 0 until n) { val v = shorts[i] / 32768.0; sum += v * v }
            meter.add(sum, n)

            if (listening) synchronized(ring) {
                var i = 0
                for (f in 0 until sampleCount) {
                    acc += (shorts[i] + shorts[i + 1]) / 65536f
                    i += 2
                    if (++accN == 3) {
                        ring[write] = acc / 3f
                        write = (write + 1) % ring.size
                        acc = 0f; accN = 0
                        if (fresh < ring.size) fresh++
                    }
                }
            }

            // Loudness evened out between streams (Leveler); measured even for muted boxes and
            // silent test runs, but not during a commercial.
            leveler.hold = onBreak
            leveler.process(shorts, sampleCount)

            if (!playsSound) return
            // Ramp from the last block's volume to this one's, so changes never click.
            val target = if (DesktopAudio.silent) 0f else wantVolume * DesktopAudio.gain
            val from = lastGain
            lastGain = target
            val bytes = ByteArray(n * 2)
            for (f in 0 until sampleCount) {
                val g = from + (target - from) * (f + 1) / sampleCount
                for (c in 0..1) {
                    val i = f * 2 + c
                    val v = (shorts[i] * g).toInt().coerceIn(-32768, 32767)
                    bytes[i * 2] = v.toByte()
                    bytes[i * 2 + 1] = (v shr 8).toByte()
                }
            }
            queue.offer(Block(pts, bytes))
            queuedBytes.addAndGet(bytes.size)
            while (queuedBytes.get() > maxQueued) {
                val old = queue.poll() ?: break
                queuedBytes.addAndGet(-old.bytes.size)
            }
        }

        override fun pause(mediaPlayer: MediaPlayer, pts: Long) { paused = true }
        override fun resume(mediaPlayer: MediaPlayer, pts: Long) { paused = false }
        override fun flush(mediaPlayer: MediaPlayer, pts: Long) {
            dropQueued()
            flushes++
            synchronized(ring) { fresh = 0; acc = 0f; accN = 0 }
        }
        override fun drain(mediaPlayer: MediaPlayer) = Unit
        // Volume is ours (wantVolume x DesktopAudio.gain); VLC's isn't used.
        override fun setVolume(volume: Float, mute: Boolean) = Unit

        private fun dropQueued() {
            while (true) { val b = queue.poll() ?: break; queuedBytes.addAndGet(-b.bytes.size) }
        }

        /** The last 0.975 s at 16 kHz, or null when under [minFresh] new samples came in since last time. */
        fun lastSecond(minFresh: Int): FloatArray? = synchronized(ring) {
            if (fresh < minFresh) return null
            fresh = 0
            val n = BreakDetector.SOUND_SAMPLES
            FloatArray(n) { i -> ring[(write - n + i + ring.size) % ring.size] }
        }

        fun close() {
            meter.reset()
            running = false
            dropQueued()
        }
    }

    /** Receives VLC's decoded frames (BGRA) and turns each into a Compose picture. */
    private inner class Frames : BufferFormatCallback, RenderCallback {
        private var info = ImageInfo(1, 1, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        private var bytes = ByteArray(4)
        private var frameAt = 0L
        // Three pictures in turn, so the one on screen is never the one being filled.
        private val ring = Array(3) { Bitmap() }
        private var next = 0
        private val lock = Any()

        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            synchronized(lock) {
                info = ImageInfo(sourceWidth, sourceHeight, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
                bytes = ByteArray(sourceWidth * sourceHeight * 4)
            }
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
            val bitmap: Bitmap
            synchronized(lock) {
                if (buffer.remaining() < bytes.size) return
                buffer.get(bytes)
                frameAt = System.currentTimeMillis()
                bitmap = ring[next]
                next = (next + 1) % ring.size
                bitmap.installPixels(info, bytes, info.width * 4)
            }
            frame = bitmap.asComposeImageBitmap()
        }

        /**
         * The newest frame shrunk to 224 x 224 (the whole picture, like the TV's PixelCopy of its
         * video surface), as ARGB; null when no frame came in the last second.
         */
        fun picture(): IntArray? = synchronized(lock) {
            val w = info.width
            val h = info.height
            if (w < 2 || h < 2 || System.currentTimeMillis() - frameAt > 1_000) return null
            val n = BreakDetector.PICTURE
            fun ch(x: Int, y: Int, c: Int) = bytes[(y * w + x) * 4 + c].toInt() and 0xFF
            IntArray(n * n) { k ->
                // Bilinear sample at the centre of each output pixel.
                val fx = ((k % n) + 0.5f) * w / n - 0.5f
                val fy = ((k / n) + 0.5f) * h / n - 0.5f
                val x0 = fx.toInt().coerceIn(0, w - 2)
                val y0 = fy.toInt().coerceIn(0, h - 2)
                val ax = (fx - x0).coerceIn(0f, 1f)
                val ay = (fy - y0).coerceIn(0f, 1f)
                var argb = 0xFF shl 24
                // BGRA in memory: channel 2 is red, 1 green, 0 blue.
                for ((c, shift) in listOf(2 to 16, 1 to 8, 0 to 0)) {
                    val top = ch(x0, y0, c) * (1 - ax) + ch(x0 + 1, y0, c) * ax
                    val bottom = ch(x0, y0 + 1, c) * (1 - ax) + ch(x0 + 1, y0 + 1, c) * ax
                    argb = argb or ((top * (1 - ay) + bottom * ay + 0.5f).toInt().coerceIn(0, 255) shl shift)
                }
                argb
            }
        }
    }
}
