package com.grant.freestreaminghub.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.grant.freestreaminghub.HubApp
import java.io.File
import java.util.Properties
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The desktop app's own volume and mute for stream sound (the volume control in the window's
 * corner, M and +/- on the keyboard). Each stream's sound goes through the app (see
 * VlcStreamPlayer's StreamAudio), so this, each player's own volume (Multi-View, commercial
 * fades) and the level meter all work on the actual samples, not on VLC's or Windows' settings.
 * Saved in %APPDATA%\HubSports\audio.properties.
 */
object DesktopAudio {
    /** 0..1, the app's stream volume. */
    var volume by mutableStateOf(0.8f)
        private set
    var muted by mutableStateOf(false)
        private set

    /** Last time the volume or mute changed (the control shows itself for a moment). */
    var changedAt by mutableLongStateOf(0L)
        private set

    /** Streams playing right now (the control only shows while there's one). */
    var streams by mutableIntStateOf(0)
        internal set

    /** What the samples get multiplied by, read on the audio threads. */
    @Volatile var gain = 0.8f
        private set

    /** Off-screen test runs never make a sound (they still measure it). */
    val silent = System.getProperty("hub.silent") == "true"

    /** Test runs only: open the real sound device but send it silence (proves the output path works without a sound). */
    val silentLine = System.getProperty("hub.silentLine") == "true"

    private val file by lazy { File(HubApp.dataDir, "audio.properties") }

    fun load() {
        runCatching {
            val p = Properties().apply { file.inputStream().use { load(it) } }
            volume = p.getProperty("volume")?.toFloatOrNull()?.coerceIn(0f, 1f) ?: volume
            muted = p.getProperty("muted") == "true"
        }
        update(save = false)
    }

    fun changeVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        // Turning it up from muted unmutes, like any volume control.
        if (muted && v > 0f) muted = false
        update()
    }

    fun step(by: Float) = changeVolume(((volume + by) * 20).let { Math.round(it) } / 20f)

    fun toggleMute() {
        muted = !muted
        // Unmuting at 0 would still be silent; come back at a quarter.
        if (!muted && volume == 0f) volume = 0.25f
        update()
    }

    private fun update(save: Boolean = true) {
        // Volume on a curve (x^2) so the slider's middle sounds like the middle.
        gain = if (muted) 0f else volume * volume
        changedAt = System.currentTimeMillis()
        if (save) runCatching {
            Properties().apply {
                setProperty("volume", volume.toString())
                setProperty("muted", muted.toString())
                file.outputStream().use { store(it, "Sports LIVE stream volume") }
            }
        }
    }

    // ---- Level meter: every playing stream reports its sound level; the meter shows the loudest
    // one you can hear (a muted Multi-View box doesn't count).

    internal interface Source {
        /** The sound's level before any volume, 0..1 (see [StreamLevel]). */
        val level: Float
        /** This stream's own volume is up (the box you hear; not faded out for a commercial). */
        val heard: Boolean
        /** Where its sound goes, for test runs: the sound device and how much is queued, or why not. */
        val output: String
        /** The stream's measured loudness and the leveler's gain, for test runs. */
        val loudness: String get() = ""
    }

    internal val sources = CopyOnWriteArraySet<Source>()

    /** The meter's reading, 0..1, of what you hear (before the app's volume, so muting still shows the stream has sound). */
    fun meter(): Float = sources.filter { it.heard }.maxOfOrNull { it.level } ?: 0f

    /** Whether any stream is giving the app sound at all right now (for the "no sound in the stream" hint). */
    fun anyHeard(): Boolean = sources.any { it.heard }
}

/**
 * A stream's sound level for the meter: RMS of each block of samples, on a dB scale where
 * -50 dBFS (or quieter) is 0 and 0 dBFS is 1. Quick to rise, slow to fall, like a real meter.
 */
internal class StreamLevel {
    @Volatile private var value = 0f
    @Volatile private var lastAt = System.nanoTime()

    /** The current level; 0 once no sound has arrived for 0.3 s (paused, stalled). */
    val current: Float get() = if (System.nanoTime() - lastAt > 300_000_000L) 0f else value

    fun add(sumSquares: Double, count: Int) {
        if (count == 0) return
        val rms = kotlin.math.sqrt(sumSquares / count)
        val db = if (rms <= 1e-6) -100.0 else 20 * kotlin.math.log10(rms)
        val target = ((db + 50) / 50).coerceIn(0.0, 1.0).toFloat()
        val now = System.nanoTime()
        val dt = (now - lastAt) / 1e9f
        lastAt = now
        // Falls about 1.5 full scales a second.
        value = if (target >= value) target else maxOf(target, value - 1.5f * dt)
    }

    fun reset() { value = 0f; lastAt = 0L }
}
