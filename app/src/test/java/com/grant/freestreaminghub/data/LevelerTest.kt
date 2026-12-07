package com.grant.freestreaminghub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class LevelerTest {
    private val rate = 48_000

    /** [seconds] of a 1 kHz tone at [amp], through [lv] in 20 ms blocks; the last second's RMS in dBFS. */
    private fun run(lv: Leveler, amp: Float, seconds: Int, hold: Boolean = false): Double {
        val block = rate / 50
        var t = 0L
        var lastSum = 0.0
        var lastN = 0
        repeat(seconds * 50) { b ->
            val s = FloatArray(block * 2) { i -> (amp * sin(2 * Math.PI * 1000 * (t + i / 2) / rate)).toFloat() }
            t += block
            lv.hold = hold
            lv.process(s, block)
            if (b >= (seconds - 1) * 50) { s.forEach { lastSum += it * it }; lastN += s.size }
        }
        return 20 * log10(sqrt(lastSum / lastN))
    }

    @Test
    fun quietAndLoudStreamsEndUpAlike() {
        val quiet = run(Leveler(rate, 2), amp = 0.04f, seconds = 15)   // about -31 dBFS
        val loud = run(Leveler(rate, 2), amp = 0.25f, seconds = 15)    // about -15 dBFS
        assertEquals(quiet, loud, 1.0)
        assertEquals(Leveler.TARGET_DB, loud, 1.0)
        // Very quiet: turned up at most 12 dB (-37 + 12 = -25), so silence is never blown up.
        assertEquals(-25.0, run(Leveler(rate, 2), amp = 0.02f, seconds = 15), 1.0)
    }

    @Test
    fun neverClips() {
        val lv = Leveler(rate, 2)
        run(lv, amp = 0.01f, seconds = 10) // turned all the way up
        val s = FloatArray(1920) { if (it % 2 == 0) 0.9f else -0.9f } // a sudden loud block
        lv.process(s, 960)
        assertTrue(s.all { kotlin.math.abs(it) <= Leveler.CEILING + 1e-4f })
    }

    @Test
    fun holdKeepsTheGamesLevel() {
        val lv = Leveler(rate, 2)
        run(lv, amp = 0.05f, seconds = 10)
        val before = lv.levelDb!!
        run(lv, amp = 0.5f, seconds = 10, hold = true) // a loud commercial, not measured
        assertEquals(before, lv.levelDb!!, 0.01)
    }
}
