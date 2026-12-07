package com.grant.freestreaminghub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BreakDetectorTest {
    private val model = BreakDetector.parseModel(File("src/main/assets/breaks/model.json").readText())

    /** Made-up second: high "Music" (class 132) for a commercial, high "Speech" (0) + crowd-ish classes for game. */
    private fun scores(commercial: Boolean) = FloatArray(521).also {
        if (commercial) { it[132] = 0.9f; it[0] = 0.2f } else { it[0] = 0.85f; it[459] = 0.1f }
    }

    @Test
    fun soundOnly_followsMusicVersusSpeech() {
        val d = BreakDetector(model)
        repeat(40) { d.step(scores(commercial = false), null) }
        assertFalse("speech over a crowd is the game", d.onBreak)
        var turned = -1
        for (s in 1..40) {
            d.step(scores(commercial = true), null)
            if (d.onBreak && turned < 0) turned = s
        }
        assertTrue("a run of music is a break", d.onBreak)
        assertTrue("it shouldn't take more than ~20 s", turned in 1..20)
        repeat(30) { d.step(scores(commercial = false), null) }
        assertFalse("and the game comes back", d.onBreak)
    }

    @Test
    fun oneOddSecond_doesNotFlip() {
        val d = BreakDetector(model)
        repeat(60) { d.step(scores(commercial = false), null) }
        d.step(scores(commercial = true), null)
        assertFalse(d.onBreak)
    }

    /**
     * Same answers as the break lab's Python twin (lab_sim.py) on real recorded seconds: YAMNet
     * scores and MobileNet embeddings from a broadcast, with and without pictures. The file lives
     * outside the repo (it's big); the test is skipped when it isn't there.
     */
    @Test
    fun matchesTheLabOnRecordedSeconds() {
        val f = File(System.getenv("BREAK_GOLDEN") ?: "C:/Dev/breaklab/golden.bin")
        assumeTrue("golden file not present", f.exists())
        val buf = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        // Format 2 starts with -2 and gives each check's seconds since the last one (checks every 2-5 s).
        val first = buf.int
        val timed = first == -2
        val n = if (timed) buf.int else first
        val d = BreakDetector(model)
        var worst = 0.0
        var flips = 0
        repeat(n) {
            val seconds = if (timed) buf.int else 1
            val s = FloatArray(521) { buf.float }
            val e = FloatArray(1024) { buf.float }
            val expected = buf.float.toDouble()
            d.step(s, if (e[0].isNaN()) null else e, seconds)
            worst = maxOf(worst, kotlin.math.abs(d.chance - expected))
            if ((d.chance > 0.5) != (expected > 0.5)) flips++
        }
        assertEquals("seconds where the app and the lab disagree", 0, flips)
        assertTrue("largest difference in chance: $worst", worst < 1e-3)
    }

    /** Grey 224 x 224 frame from TV-range luma bytes, as ARGB (the inverse of the slate check's luma). */
    private fun argbFromLuma(y: ByteArray) = IntArray(y.size) {
        val v = (((y[it].toInt() and 0xFF) - 16) * 255 / 219).coerceIn(0, 255)
        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }

    @Test
    fun slate_madeUpFrames() {
        val slate = model.slates.single()
        // Dark box with the slate's white letters on it: a match.
        val frame = IntArray(224 * 224) { 0xFF202020.toInt() }
        slate.text.forEach { frame[it] = 0xFFFFFFFF.toInt() }
        assertTrue(slate.matches(frame))
        // A bright, even picture (snow, a white jersey filling the screen): no match.
        assertFalse(slate.matches(IntArray(224 * 224) { 0xFFF0F0F0.toInt() }))
        // And the detector goes to "break" within two checks of it, whatever the sound says.
        val d = BreakDetector(model)
        repeat(30) { d.step(scores(commercial = false), null) }
        assertFalse(d.onBreak)
        d.step(scores(commercial = false), null, 2, frame)
        d.step(scores(commercial = false), null, 2, frame)
        assertTrue(d.onBreak)
    }

    /** Real frames (C:/Dev/breaklab/slate_golden.bin, from lab_slate.py): NFL+ slates and game pictures. */
    @Test
    fun slate_realFrames() {
        val f = File("C:/Dev/breaklab/slate_golden.bin")
        assumeTrue(f.exists())
        val buf = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val slate = model.slates.single()
        var wrong = 0
        repeat(buf.int) {
            val y = ByteArray(224 * 224).also { buf.get(it) }
            val lab = buf.float
            if (slate.matches(argbFromLuma(y)) != (lab >= slate.threshold)) wrong++
        }
        assertEquals("frames where the app and the lab disagree", 0, wrong)
    }
}
