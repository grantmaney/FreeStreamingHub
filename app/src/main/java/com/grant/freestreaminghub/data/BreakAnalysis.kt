package com.grant.freestreaminghub.data

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.grant.freestreaminghub.HubApp
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

/**
 * The TV side of commercial-break detection: the two small on-device models that turn a stream's
 * last second of sound and its picture into numbers for [BreakDetector] (TV only; the desktop app
 * doesn't detect breaks).
 *
 *  - YAMNet (Google, Apache 2.0): 0.975 s of 16 kHz mono sound -> 521 sound-class scores.
 *  - MobileNet V3 small image embedder (Google MediaPipe, Apache 2.0): a 224 x 224 picture -> 1,024 numbers.
 *
 * Both run with LiteRT (TensorFlow Lite) on one background thread shared by every player, so
 * four Multi-View boxes never run four models at once.
 */
object BreakAnalysis {
    /** One thread for all model runs (the models aren't thread-safe, and it bounds the CPU used). */
    val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "break-analysis").apply { priority = Thread.NORM_PRIORITY - 1 } }

    val model: BreakModel by lazy { BreakDetector.parseModel(asset("breaks/model.json").toString(Charsets.UTF_8)) }

    private val yamnet by lazy { interpreter("breaks/yamnet.tflite") }
    private val mobilenet by lazy { interpreter("breaks/mobilenet_v3_small.tflite") }
    private val soundIn by lazy { ByteBuffer.allocateDirect(BreakDetector.SOUND_SAMPLES * 4).order(ByteOrder.nativeOrder()) }
    private val pictureIn by lazy { ByteBuffer.allocateDirect(BreakDetector.PICTURE * BreakDetector.PICTURE * 3 * 4).order(ByteOrder.nativeOrder()) }

    private fun asset(path: String): ByteArray = HubApp.appContext.assets.open(path).use { it.readBytes() }

    private fun interpreter(path: String): Interpreter {
        val bytes = asset(path)
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).also { it.rewind() }
        return Interpreter(buf, Interpreter.Options().setNumThreads(1))
    }

    /** YAMNet's 521 scores for [samples] (16 kHz mono, -1..1). Call on [thread] only. */
    fun soundScores(samples: FloatArray): FloatArray {
        soundIn.rewind()
        soundIn.asFloatBuffer().put(samples, 0, BreakDetector.SOUND_SAMPLES)
        val out = Array(1) { FloatArray(521) }
        yamnet.run(soundIn, out)
        return out[0]
    }

    /** The picture's 1,024-number embedding; [argb] is 224 x 224 pixels. Call on [thread] only. */
    fun pictureEmbedding(argb: IntArray): FloatArray {
        pictureIn.rewind()
        val f = pictureIn.asFloatBuffer()
        for (c in argb) {
            f.put(((c shr 16) and 0xFF) / 255f)
            f.put(((c shr 8) and 0xFF) / 255f)
            f.put((c and 0xFF) / 255f)
        }
        val out = Array(1) { FloatArray(1024) }
        mobilenet.run(pictureIn, out)
        return out[0]
    }
}

/**
 * One line per analysed second in the system log (tag HubBreaks), for checking the detector
 * against what was on screen: player, position in the stream (ms), chance of a break, and the
 * sound / picture / memory scores. No links or titles.
 */
object BreakLog {
    data class Step(val chance: Float, val sound: Float, val picture: Float?, val memory: Float)

    fun record(player: Int, positionMs: Long, s: Step) {
        // Test builds only: a line a second per stream is too chatty for everyday use.
        if (!com.grant.freestreaminghub.BuildConfig.DEBUG) return
        android.util.Log.i(
            "HubBreaks",
            "p=%08x t=%d c=%.3f a=%.2f v=%s k=%.2f".format(player, positionMs, s.chance, s.sound, s.picture?.let { "%.2f".format(it) } ?: "-", s.memory),
        )
    }
}

/**
 * Keeps a copy of the last second of a player's sound, as 16 kHz mono, for [BreakAnalysis]. It
 * sits in ExoPlayer's audio chain and passes the sound through untouched. It hears the sound even
 * while the player is muted (volume is applied after it), so muted Multi-View boxes are analysed too.
 */
@OptIn(UnstableApi::class)
class SoundTap : BaseAudioProcessor() {
    private val ring = FloatArray(BreakDetector.SAMPLE_RATE * 2)
    private var write = 0
    /** 16 kHz samples taken in since the last [lastSecond]. */
    @Volatile var fresh = 0
        private set
    private var channels = 2
    private var step = 3.0
    private var phase = 0.0
    private var acc = 0f
    private var accN = 0
    private var float = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        step = inputAudioFormat.sampleRate / BreakDetector.SAMPLE_RATE.toDouble()
        phase = 0.0; acc = 0f; accN = 0
        // Same format out: this only listens.
        return inputAudioFormat
    }

    /**
     * Off while nothing is checking for commercials: the sound then passes straight through.
     * Turning it on starts filling the ring again (the first check waits for fresh sound).
     */
    @Volatile var listening = false

    // Reused copies of one buffer's samples: reading them one at a time from the audio buffer was
    // a noticeable share of each player's playback thread on the TV (2026-12-02).
    private var shorts = ShortArray(0)
    private var floats = FloatArray(0)

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        if (!listening) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val bytesPerSample = if (float) 4 else 2
        val frames = size / (bytesPerSample * channels)
        val n = frames * channels
        val view = inputBuffer.duplicate().order(java.nio.ByteOrder.nativeOrder())
        if (float) {
            if (floats.size < n) floats = FloatArray(n)
            view.asFloatBuffer().get(floats, 0, n)
        } else {
            if (shorts.size < n) shorts = ShortArray(n)
            view.asShortBuffer().get(shorts, 0, n)
        }
        synchronized(ring) {
            var i = 0
            for (f in 0 until frames) {
                var mono = 0f
                for (c in 0 until channels) {
                    mono += if (float) floats[i] else shorts[i] / 32768f
                    i++
                }
                // Average the input samples that fall in each 16 kHz step (48 kHz: groups of 3).
                acc += mono / channels; accN++
                phase += 1.0
                if (phase >= step) {
                    phase -= step
                    ring[write] = acc / accN
                    write = (write + 1) % ring.size
                    acc = 0f; accN = 0
                    if (fresh < ring.size) fresh++
                }
            }
        }
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        synchronized(ring) { fresh = 0; acc = 0f; accN = 0; phase = 0.0 }
    }

    /** The last 0.975 s, or null when less than [minFresh] new samples came in since last time (paused, stalled). */
    fun lastSecond(minFresh: Int): FloatArray? = synchronized(ring) {
        if (fresh < minFresh) return null
        fresh = 0
        val n = BreakDetector.SOUND_SAMPLES
        FloatArray(n) { i -> ring[(write - n + i + ring.size) % ring.size] }
    }
}

/**
 * The TV's per-stream loudness leveler ([Leveler]) in ExoPlayer's audio chain, after [SoundTap]
 * (so commercial detection hears the stream as it is) and before the player's volume (so a muted
 * Multi-View box keeps measuring and is at the right level the moment you move to it).
 */
@OptIn(UnstableApi::class)
class LevelerProcessor : BaseAudioProcessor() {
    private var leveler: Leveler? = null
    private var float = false
    private var channels = 2
    private var shorts = ShortArray(0)
    private var floats = FloatArray(0)

    /** True while the stream is on a commercial break (the level isn't measured then). */
    @Volatile var hold = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        // A new format (another quality level, same stream) keeps the level measured so far only
        // if it's the same shape; otherwise start over.
        if (leveler == null || leveler?.let { it.shape != inputAudioFormat.sampleRate to channels } == true) {
            leveler = Leveler(inputAudioFormat.sampleRate, channels)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size).order(java.nio.ByteOrder.nativeOrder())
        val lv = leveler
        if (lv == null) {
            out.put(inputBuffer); out.flip(); return
        }
        lv.hold = hold
        val view = inputBuffer.order(java.nio.ByteOrder.nativeOrder())
        if (float) {
            val n = size / 4
            if (floats.size < n) floats = FloatArray(n)
            view.asFloatBuffer().get(floats, 0, n)
            lv.process(floats, n / channels)
            out.asFloatBuffer().put(floats, 0, n)
        } else {
            val n = size / 2
            if (shorts.size < n) shorts = ShortArray(n)
            view.asShortBuffer().get(shorts, 0, n)
            lv.process(shorts, n / channels)
            out.asShortBuffer().put(shorts, 0, n)
        }
        inputBuffer.position(inputBuffer.limit())
        out.position(size)
        out.flip()
    }
}
