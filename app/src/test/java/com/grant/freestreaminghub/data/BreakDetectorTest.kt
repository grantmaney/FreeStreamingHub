package com.grant.freestreaminghub.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Made-up frames: changing "camera shots" (a smooth pattern that moves every few frames, plus
 * noise), a score bug bar at the bottom while the game is on, and the stream site's watermark in
 * the top corner all the time (in breaks too).
 */
class BreakDetectorTest {
    private val w = BreakDetector.W
    private val h = BreakDetector.H
    private val rnd = Random(7)

    private fun gray(v: Int): Int { val c = v.coerceIn(0, 255); return (0xFF shl 24) or (c shl 16) or (c shl 8) or c }

    private fun frame(shot: Int, bug: Boolean, watermark: Boolean = true): IntArray {
        val shotRnd = Random(shot)
        val fx = shotRnd.nextDouble(0.02, 0.2)
        val fy = shotRnd.nextDouble(0.02, 0.2)
        val base = shotRnd.nextInt(40, 200)
        return IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            var v = base + (60 * kotlin.math.sin(x * fx + y * fy + shot)).toInt() + rnd.nextInt(-6, 7)
            // Score bug: a dark bar with light "text" stripes along the bottom.
            if (bug && y in 74..82 && x in 20..110) v = if ((x / 3) % 2 == 0 && y in 76..80) 230 else 30
            // Watermark: small checker in the top right, always there.
            if (watermark && y in 4..10 && x in 130..150) v = if ((x + y) % 4 < 2) 240 else 20
            gray(v)
        }
    }

    /** Feeds [frames] frames, a new shot every 3 frames, starting at shot [from]. */
    private fun BreakDetector.play(frames: Int, bug: Boolean, from: Int): Int {
        var shot = from
        repeat(frames) { k -> if (k % 3 == 0) shot++; feed(frame(shot, bug)) }
        return shot
    }

    @Test
    fun learnsTheBugThenSeesTheBreakAndTheReturn() {
        val d = BreakDetector()
        var shot = d.play(60, bug = true, from = 0)
        assertTrue("should have learned the bug after 2 min", d.ready)
        assertFalse(d.onBreak)

        // A few seconds without it (a replay): not a break yet.
        shot = d.play(3, bug = false, from = shot)
        assertFalse("3 frames (6 s) is too short for a break", d.onBreak)
        shot = d.play(3, bug = true, from = shot)
        assertFalse(d.onBreak)

        // The break: bug gone for good.
        shot = d.play(8, bug = false, from = shot)
        assertTrue("16 s without the bug is a break", d.onBreak)
        shot = d.play(40, bug = false, from = shot)
        assertTrue("still on break after 1.5 min", d.onBreak)

        // Back to the game.
        shot = d.play(3, bug = true, from = shot)
        assertFalse("bug back for 6 s ends the break", d.onBreak)

        // Second break, now with the watermark learned as "not the bug".
        shot = d.play(30, bug = true, from = shot)
        d.play(8, bug = false, from = shot)
        assertTrue(d.onBreak)
    }

    @Test
    fun noGuessWithoutASteadyBug() {
        val d = BreakDetector()
        var shot = 0
        repeat(80) { k -> if (k % 3 == 0) shot++; d.feed(frame(shot, bug = false, watermark = false)) }
        assertFalse(d.ready)
        assertFalse(d.onBreak)
    }

    @Test
    fun startsOverAfterAVeryLongBreak() {
        val d = BreakDetector()
        val shot = d.play(60, bug = true, from = 0)
        d.play(200, bug = false, from = shot)
        assertFalse("a 6+ minute 'break' resets instead of staying on", d.onBreak)
    }
}
