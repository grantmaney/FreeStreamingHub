package com.grant.freestreaminghub.data

import kotlin.math.abs

/**
 * Guesses when a live stream is on a commercial break, from its picture alone (these streams
 * carry no ad markers: checked 2026-11-07, 1 of 19 had any).
 *
 * The idea: while the game is on, the network's score bug sits in the same spot for minutes
 * while everything else moves. During a break it's gone. Every [EVERY_MS] the screen hands in
 * a tiny copy of the picture ([W] x [H]); for each pixel the detector keeps a slow running
 * average and spread of its brightness, and how often it sits on an outline. Pixels that stay
 * the same (low spread, next to an outline) in the top or bottom part of the picture are the
 * "bug". [presence] = the share of them that still look as learned. When that drops to under
 * half of its usual level for about 10 s, it's a break; it's over once they're back for 4 s.
 *
 * Things that stay on screen during breaks too (the stream site's own watermark, black bars)
 * are learned during the first break and left out after that. A "break" over 6 minutes means
 * the bug probably changed (halftime show, a new graphics package), so it starts learning again.
 *
 * Not thread-safe: one detector per stream, fed one frame at a time.
 */
class BreakDetector(private val width: Int = W, private val height: Int = H) {
    companion object {
        const val W = 160
        const val H = 90
        const val EVERY_MS = 2_000L

        /** Learning speed per frame: about a minute of memory at one frame every 2 s. */
        private const val RATE = 0.03f
        /** Frames before it guesses at all (~1 min). */
        private const val MIN_LEARNED = 30
        /** Fewest bug pixels to go on (out of 14,400). */
        private const val MIN_MASK = 30
        /** Brightness spread (0-255 scale) a bug pixel stays under. */
        private const val STEADY = 12f
        /** How close (brightness) a pixel must be to its learned value to count as "still there". */
        private const val MATCH = 22f
        private const val EDGE = 36f
        /** Low frames in a row before it's a break (~10 s), and good frames to end one (~4 s). */
        private const val LOW_FRAMES = 5
        private const val HIGH_FRAMES = 2
        /** Frames of break before starting over (~6 min). */
        private const val MAX_BREAK_FRAMES = 180
    }

    private val n = width * height
    private val mean = FloatArray(n)
    private val spread2 = FloatArray(n)
    private val edgeRate = FloatArray(n)
    /** How often each pixel still matched during breaks: high = there in breaks too, not the bug. */
    private val inBreaks = FloatArray(n)
    private var learned = 0
    /** Usual [presence] while the game is on. */
    private var normal = 0f
    private var lowRun = 0
    private var highRun = 0
    private var breakFrames = 0

    /** Enough learned to guess (there's a steady bug to watch). */
    var ready = false
        private set
    var onBreak = false
        private set
    /** Share of bug pixels that still look as learned, 0..1 (NaN while not [ready]). */
    var presence = Float.NaN
        private set

    fun reset() {
        mean.fill(0f); spread2.fill(0f); edgeRate.fill(0f); inBreaks.fill(0f)
        learned = 0; normal = 0f; lowRun = 0; highRun = 0; breakFrames = 0
        ready = false; onBreak = false; presence = Float.NaN
    }

    /** One frame, [width] x [height] ARGB pixels, row by row. */
    fun feed(argb: IntArray) {
        require(argb.size == n) { "frame is ${argb.size} pixels, expected $n" }
        val l = FloatArray(n) { i ->
            val p = argb[i]
            (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 150 + (p and 255) * 29) / 256f
        }
        if (learned == 0) {
            // Start each pixel at its first value, with a wide spread so nothing counts as steady yet.
            for (i in 0 until n) { mean[i] = l[i]; spread2[i] = 400f }
        }

        // The bug: steady pixels next to an outline, in the top or bottom part, not there in breaks.
        var mask = 0
        var hit = 0
        if (learned >= MIN_LEARNED) {
            for (y in 2 until height - 2) {
                if (y > height * 0.3f && y < height * 0.68f) continue
                for (x in 2 until width - 2) {
                    val i = y * width + x
                    if (inBreaks[i] > 0.5f || spread2[i] > STEADY * STEADY) continue
                    if (edgeRate[i] < 0.5f && edgeRate[i - 1] < 0.5f && edgeRate[i + 1] < 0.5f && edgeRate[i - width] < 0.5f && edgeRate[i + width] < 0.5f) continue
                    mask++
                    if (abs(l[i] - mean[i]) < MATCH) hit++
                }
            }
        }
        ready = mask >= MIN_MASK
        presence = if (ready) hit.toFloat() / mask else Float.NaN

        var low = false
        if (ready) {
            if (normal <= 0f) normal = presence
            low = presence < maxOf(0.2f, normal * 0.5f)
            val high = presence > normal * 0.75f
            if (low) { lowRun++; highRun = 0 } else if (high) { highRun++; lowRun = 0 }
            if (!onBreak && lowRun >= LOW_FRAMES) { onBreak = true; breakFrames = 0 }
            else if (onBreak && highRun >= HIGH_FRAMES) onBreak = false
        } else {
            onBreak = false; lowRun = 0; highRun = 0
        }

        if (onBreak) {
            // Whatever still matches now is on screen in breaks too.
            for (i in 0 until n) inBreaks[i] = inBreaks[i] * 0.9f + (if (abs(l[i] - mean[i]) < MATCH) 0.1f else 0f)
            if (++breakFrames > MAX_BREAK_FRAMES) reset()
            return
        }
        for (i in 0 until n) inBreaks[i] *= 0.995f
        if (low || lowRun > 0) return // maybe a break starting: don't learn from it

        // Learn this frame (the game is on).
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                val d = l[i] - mean[i]
                mean[i] += RATE * d
                spread2[i] = (1 - RATE) * (spread2[i] + RATE * d * d)
                val edge = x < width - 1 && y < height - 1 && abs(l[i + 1] - l[i]) + abs(l[i + width] - l[i]) > EDGE
                edgeRate[i] = edgeRate[i] * (1 - RATE) + (if (edge) RATE else 0f)
            }
        }
        learned++
        if (ready) normal += 0.05f * (presence - normal)
    }
}
