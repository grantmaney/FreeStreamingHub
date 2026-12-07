package com.grant.freestreaminghub.data

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Evens out loudness between streams (Grant, 2026-12-06: in Multi-View, Sunday night football was
 * much quieter than the Ducks stream, so the volume jumped whenever the sound moved between them).
 * Each stream's own sound is measured over several seconds and turned up or down toward one
 * common level, slowly enough that it never "pumps" with a goal horn or a quiet replay.
 *
 * - Measured: the stream's average power over about 8 s (1 s while it first settles), ignoring
 *   near-silence, on a curve that weights speech-range sound over rumble (a simple high-pass).
 * - Target: -23 dBFS average (broadcast loudness rules aim at -24 LUFS, about the same).
 * - Range: -12 to +12 dB; changes at most 4 dB per second; peaks are held under full scale.
 * - [hold]: not measured while the stream is on a commercial break (ads are made loud, and they're
 *   muted anyway), so the game's own level is kept for when it comes back.
 *
 * Used by the TV's audio chain (LevelerProcessor) and the PC's stream audio; muted Multi-View boxes
 * keep measuring too, so a box is already at the right level when you move to it. One per stream.
 */
class Leveler(private val sampleRate: Int, private val channels: Int) {
    @Volatile var hold = false

    /** (sample rate, channels) this was made for. */
    val shape get() = sampleRate to channels

    /** The stream's measured level, dBFS (null until enough sound). For tests and logs. */
    val levelDb: Double? get() = if (heard < sampleRate / 2) null else 10 * log10(max(power, 1e-12))

    /** The gain being applied now, dB. */
    val gainDb: Double get() = 20 * log10(max(gain, 1e-6f).toDouble())

    private var power = 0.0
    private var heard = 0 // frames of non-silent sound measured so far
    private var gain = 1f
    // High-pass state per channel (one pole at ~150 Hz).
    private val hpPrevIn = FloatArray(channels)
    private val hpPrevOut = FloatArray(channels)
    private val hpA = exp(-2.0 * Math.PI * 150.0 / sampleRate).toFloat()

    /** Turns [samples] (interleaved, -1..1, [frames] frames) up or down in place. */
    fun process(samples: FloatArray, frames: Int) {
        if (frames <= 0) return
        measure(samples, frames)
        apply(frames, { i -> samples[i] }, { i, v -> samples[i] = v })
    }

    /** The same for 16-bit samples. */
    fun process(samples: ShortArray, frames: Int) {
        if (frames <= 0) return
        val f = FloatArray(frames * channels) { samples[it] / 32768f }
        measure(f, frames)
        apply(frames, { i -> f[i] }, { i, v -> samples[i] = (v * 32767f).toInt().coerceIn(-32768, 32767).toShort() })
    }

    private fun measure(s: FloatArray, frames: Int) {
        if (hold) return
        var sum = 0.0
        var i = 0
        for (f in 0 until frames) {
            for (c in 0 until channels) {
                val x = s[i++]
                val y = hpA * (hpPrevOut[c] + x - hpPrevIn[c])
                hpPrevIn[c] = x; hpPrevOut[c] = y
                sum += y * y
            }
        }
        val ms = sum / (frames * channels)
        // Near-silence (pauses, a stalled stream) says nothing about how loud it is.
        if (ms < 1e-6) return // about -60 dBFS
        val seconds = frames / sampleRate.toDouble()
        val tau = if (heard < sampleRate * 3) 1.0 else 8.0
        val k = 1 - exp(-seconds / tau)
        power = if (heard == 0) ms else power + (ms - power) * k
        heard += frames
    }

    private inline fun apply(frames: Int, read: (Int) -> Float, write: (Int, Float) -> Unit) {
        val n = frames * channels
        var peak = 0f
        for (i in 0 until n) peak = max(peak, abs(read(i)))
        val level = levelDb
        var target = if (level == null) 1f else 10.0.pow((TARGET_DB - level).coerceIn(-MAX_DB, MAX_DB) / 20).toFloat()
        // Peaks stay under full scale (no clipping when a quiet stream is turned up).
        if (peak * target > CEILING) target = CEILING / max(peak, 1e-6f)
        val seconds = frames / sampleRate.toFloat()
        val maxStep = 10f.pow(SLEW_DB_PER_S * seconds / 20)
        // Down fast when a peak needs it, otherwise at most 4 dB/s either way.
        val end = when {
            peak * gain > CEILING -> target
            target > gain -> min(target, gain * maxStep)
            else -> max(target, gain / maxStep)
        }
        // A ramp across the block so the change can't click; a loud block starts already turned
        // down (a ramp from the old level would clip its first samples).
        val start = min(gain, CEILING / max(peak, 1e-6f))
        var i = 0
        for (f in 0 until frames) {
            val g = start + (end - start) * (f + 1) / frames
            for (c in 0 until channels) {
                write(i, read(i) * g)
                i++
            }
        }
        gain = end
    }

    companion object {
        const val TARGET_DB = -23.0
        const val MAX_DB = 12.0
        const val SLEW_DB_PER_S = 4f
        const val CEILING = 0.97f
    }
}
