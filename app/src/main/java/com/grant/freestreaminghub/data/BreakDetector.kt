package com.grant.freestreaminghub.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Guesses when a live stream is on a commercial break, from its sound and (when it's on screen)
 * its picture. These streams carry no ad markers (checked 2026-11-07: 1 of 19 had any), and the
 * score bug alone isn't enough: games cut to replays and other cameras without it.
 *
 * Each second, the player hands in two things the TV computes with small on-device models
 * (BreakAnalysis.kt):
 *  - **Sound**: YAMNet's scores (Google's sound classifier, 521 kinds of sound) for the last
 *    second. Commercials are mostly music and studio voices; games are announcers over a crowd,
 *    skates, sneakers, whistles.
 *  - **Picture** (only while drawn): a MobileNet "embedding", 1,024 numbers that describe what an
 *    image looks like. Rinks, courts, fields, benches and crowds look nothing like ads.
 *
 * Three scores come out, each in "log-odds" (above 0 leans break, below 0 leans game):
 *  - sound score: the last 3 s and the 5 s before that, weighed by a model trained on labelled
 *    broadcasts ([BreakModel.audio])
 *  - picture score: the last 2 frames, same idea ([BreakModel.video])
 *  - memory score: how much the current frame looks like this stream's own earlier game frames
 *    versus its own earlier commercial frames (the main camera shot of a game repeats all night).
 *    It fills up from moments the first two scores are sure about, after a minute.
 *
 * When the picture of the last 3 s clearly looks like the game, sound alone can't push the sum
 * up to "break" ([BreakModel.Fuse.gate]): a coach's challenge or a video review is announcers over
 * a quiet arena, which sounds like a commercial (2026-11-12: muted 24 s during an NHL challenge).
 *
 * They're added up with set weights and fed to a two-state filter ("game" / "break") that
 * expects a state to last: one odd second doesn't flip it, a few clear seconds do. [onBreak] is
 * the result. With no picture (a hidden Multi-View box), it uses sound only, which is less sure.
 *
 * Trained and measured on 2.5 hours of real broadcasts recorded 2026-11-11 (NHL on FOX/TNT/NBC
 * and regional networks, college football on ESPN/CBS Sports), each one tested with a model
 * that never saw it: picture + sound muted 1.1% of game seconds and missed 4% of commercial
 * seconds; sound only 3.3% / 15%.
 *
 * Pure Kotlin (no Android), so the desktop app compiles it and tests can run it. Not
 * thread-safe: one detector per stream, fed one second at a time.
 */
class BreakDetector(private val m: BreakModel) {
    private val classes = m.classes.toIntArray()
    private val nc = classes.size
    /** Log scores of the chosen sound classes, newest last (the last 9 s). */
    private val sound = ArrayDeque<FloatArray>()
    private var prevPicture: FloatArray? = null
    /** Picture + memory scores of the last 3 pictured seconds, newest last (for the gate). */
    private val pictureView = ArrayDeque<Float>()
    private val gameMemory = ArrayDeque<FloatArray>()
    private val breakMemory = ArrayDeque<FloatArray>()
    private var pictureSteps = 0
    private var p = 0.5
    /** Hold ([BreakModel.Hold]): seconds into the current break (null = not in one), strong ad checks so far, armed. */
    private var breakSecs: Double? = null
    private var strongChecks = 0
    private var armed = false
    /** This stream's last few break lengths, in seconds. */
    private val breakLengths = ArrayDeque<Double>()

    /** Chance the stream is on a break right now, 0..1. */
    var chance = 0.5
        private set
    var onBreak = false
        private set
    /** Seconds analysed so far (sound). */
    var steps = 0
        private set

    /** Last scores, for testing and the debug overlay. */
    var lastSound = 0f; private set
    var lastPicture = 0f; private set
    var lastMemory = 0f; private set
    /** The last picture showed a known "commercial break" slate ([BreakModel.slates]). */
    var lastSlate = false; private set

    /**
     * One check: [scores] = YAMNet's 521 scores for the last 0.975 s of sound; [embedding] = the
     * picture's MobileNet embedding now, or null when it isn't on screen. [seconds] since the last
     * check (the app checks every 2-5 s, 2026-11-21): the filter's stickiness is per second, so over
     * n seconds a game carries on with chance stay^n (lab: same accuracy as checking every second
     * within ~1%, half to a fifth of the work). [picture]: the same picture as 224 x 224 ARGB, for
     * the slate check. Returns [onBreak].
     */
    fun step(scores: FloatArray, embedding: FloatArray?, seconds: Int = 1, picture: IntArray? = null): Boolean {
        val logs = FloatArray(nc) { ln(scores[classes[it]] + 1e-3f) }
        sound.addLast(logs)
        while (sound.size > 9) sound.removeFirst()
        val n = sound.size
        // [mean over t-2..t, mean over t-8..t-3]; a window with nothing in it is all zeros.
        val features = FloatArray(2 * nc)
        meanInto(features, 0, (n - 3).coerceAtLeast(0), n)
        meanInto(features, nc, (n - 9).coerceAtLeast(0), (n - 3).coerceAtLeast(0))
        val la = m.audio.logit(features).coerceIn(-8f, 8f)
        lastSound = la

        // A "commercial break" slate (NFL+ feeds show one over football clips, which the picture
        // model takes for the game; Grant, 2026-12-06): certain, whatever else says.
        val slate = picture != null && m.slates.any { it.matches(picture) }
        lastSlate = slate

        var lg: Double
        val f: BreakModel.Fuse
        if (embedding != null) {
            val e = normalized(embedding)
            val before = prevPicture
            val avg = if (before == null) e else FloatArray(e.size) { (e[it] + before[it]) / 2f }
            prevPicture = e
            val lv = m.video.logit(avg).coerceIn(-8f, 8f)
            lastPicture = lv
            val kv = memoryScore(e)
            lastMemory = kv
            // Slate seconds teach the memory what this stream's breaks look like.
            remember(e, if (slate) 10f else 0.5f * la + 0.5f * lv)
            pictureSteps++
            f = m.fuseAv
            var sum = f.wa * la + f.wv * lv + f.wk * kv + f.bias
            pictureView.addLast(lv + kv)
            while (pictureView.size > 3) pictureView.removeFirst()
            if (f.gate != null) {
                // Missing seconds count as 0, like the lab's version.
                val view = pictureView.sum() / 3.0
                sum = minOf(sum, maxOf(f.gate + f.gateK * view, -10.0))
            }
            lg = if (slate) SLATE_LOGIT else sum.coerceIn(-10.0, 10.0)
        } else {
            prevPicture = null
            pictureView.clear()
            f = m.fuseA
            lg = if (slate) SLATE_LOGIT else (f.wa * la + f.bias).coerceIn(-10.0, 10.0)
        }
        val dt = seconds.coerceIn(1, 10).toDouble()
        // Hold: early in a break that's clearly ads, game-looking moments (a football-looking ad,
        // a quiet bit) don't give the sound back; only clear game evidence does. "Early" = under
        // [Hold.frac] of this stream's usual break length (Grant's idea, 2026-12-06; lab: ad
        // seconds heard mid-break -15%, same wrongly muted game time).
        val h = m.hold
        val inBreak = breakSecs
        if (h != null && p > 0.5 && inBreak != null) {
            val el = inBreak + dt
            breakSecs = el
            if (lg > h.hi) strongChecks++
            if (slate || strongChecks >= h.arm) armed = true
            val usual = if (breakLengths.isEmpty()) h.prior else breakLengths.average()
            if (armed && el < h.frac * usual && lg > -h.strong) lg = maxOf(lg, 0.0)
        }
        // Chance of a break before this second's evidence: a break carries on with chance
        // [stayBreak], the game with chance [stay].
        val stayBreak = f.stayBreak.pow(dt)
        val stay = f.stay.pow(dt)
        val prior = p * stayBreak + (1 - p) * (1 - stay)
        val lo = ln(prior / (1 - prior)) + lg
        val q = (1.0 / (1.0 + exp(-lo.coerceIn(-30.0, 30.0)))).coerceIn(1e-3, 1 - 1e-3)
        if (h != null) {
            if (q > 0.5 && p <= 0.5) {
                breakSecs = 0.0; strongChecks = 0; armed = false
            } else if (q <= 0.5 && p > 0.5) {
                breakSecs?.let { len ->
                    if (len >= h.minLength) {
                        breakLengths.addLast(len)
                        while (breakLengths.size > h.keep) breakLengths.removeFirst()
                    }
                }
                breakSecs = null
            }
        }
        p = q
        chance = p
        onBreak = p > 0.5
        steps++
        return onBreak
    }

    /** Starts over (a different stream). */
    fun reset() {
        lastSlate = false
        sound.clear(); prevPicture = null; pictureView.clear(); gameMemory.clear(); breakMemory.clear()
        pictureSteps = 0; p = 0.5; chance = 0.5; onBreak = false; steps = 0
        breakSecs = null; strongChecks = 0; armed = false; breakLengths.clear()
    }

    private fun meanInto(out: FloatArray, at: Int, from: Int, to: Int) {
        if (to <= from) return
        for (i in from until to) {
            val v = sound[i]
            for (c in 0 until nc) out[at + c] += v[c]
        }
        val k = (to - from).toFloat()
        for (c in 0 until nc) out[at + c] /= k
    }

    private fun memoryScore(e: FloatArray): Float {
        val k = m.knn
        if (pictureSteps < k.warm || gameMemory.size < 10 || breakMemory.size < 10) return 0f
        return ((topMean(breakMemory, e, k.k) - topMean(gameMemory, e, k.k)) * k.scale).toFloat()
    }

    private fun remember(e: FloatArray, seed: Float) {
        val k = m.knn
        val into = when {
            seed < -k.seed -> gameMemory
            seed > k.seed -> breakMemory
            else -> return
        }
        into.addLast(e)
        while (into.size > k.cap) into.removeFirst()
    }

    private fun topMean(mem: ArrayDeque<FloatArray>, e: FloatArray, k: Int): Double {
        val sims = DoubleArray(mem.size) { i -> dot(mem[i], e) }
        sims.sort()
        val take = minOf(k, sims.size)
        var s = 0.0
        for (i in sims.size - take until sims.size) s += sims[i]
        return s / take
    }

    companion object {
        /** YAMNet's input: 0.975 s of 16 kHz mono sound. */
        const val SOUND_SAMPLES = 15_600
        const val SAMPLE_RATE = 16_000
        /** MobileNet's input: a 224 x 224 picture. */
        const val PICTURE = 224
        /** Evidence from a break slate: two checks in a row take a game to "break". */
        const val SLATE_LOGIT = 6.0

        private val json = Json { ignoreUnknownKeys = true }
        fun parseModel(text: String): BreakModel = json.decodeFromString(BreakModel.serializer(), text)

        internal fun dot(a: FloatArray, b: FloatArray): Double {
            var s = 0.0
            for (i in a.indices) s += a[i] * b[i]
            return s
        }

        internal fun normalized(e: FloatArray): FloatArray {
            val n = sqrt(dot(e, e)).toFloat() + 1e-9f
            return FloatArray(e.size) { e[it] / n }
        }
    }
}

/** The trained numbers (assets/breaks/model.json, made by the break lab's lab_final.py). */
@Serializable
data class BreakModel(
    val version: Int,
    /** Which of YAMNet's 521 sound classes the sound score uses. */
    val classes: List<Int>,
    val audio: Linear,
    val video: Linear,
    @kotlinx.serialization.SerialName("fuse_av") val fuseAv: Fuse,
    @kotlinx.serialization.SerialName("fuse_a") val fuseA: Fuse,
    val knn: Knn,
    /** Known "commercial break" slates (lab_slate.py). */
    val slates: List<Slate> = emptyList(),
    /** Hold early in a break (lab_bug.py "hold only"); null = off. */
    val hold: Hold? = null,
) {
    /**
     * Once a break is "armed" ([arm] checks with a score over [hi], or a slate), a score above
     * -[strong] counts as no evidence (0) until the break is [frac] of this stream's usual length
     * (average of its last [keep] breaks of at least [minLength] s; [prior] s before it has any).
     */
    @Serializable
    data class Hold(
        val hi: Double = 3.0, val arm: Int = 5, val strong: Double = 3.0, val frac: Double = 0.75,
        val prior: Double = 150.0, val minLength: Double = 60.0, val keep: Int = 5,
    )

    /**
     * A slate's fixed white text: [text] and [bg] are pixel indices (row-major) in the 224 x 224
     * picture: the letters, and the darkened box around them. It matches when most letters are
     * clearly brighter than the box (score = brightness gap, 0..1, over [threshold]). Brightness is
     * TV-range luma (16-235), like the lab's ffmpeg frames.
     */
    @Serializable
    data class Slate(val name: String, val text: List<Int>, val bg: List<Int>, val threshold: Float) {
        private val text_ = text.toIntArray()
        private val bg_ = bg.toIntArray()

        fun score(argb: IntArray): Float {
            if (argb.size < PICTURE_PIXELS) return 0f
            val t = FloatArray(text_.size) { luma(argb[text_[it]]) }
            var b = 0f
            for (i in bg_) b += luma(argb[i])
            b /= bg_.size.coerceAtLeast(1)
            val mean = t.average().toFloat()
            t.sort()
            val low = t[(t.size * 0.2).toInt().coerceIn(0, t.size - 1)]
            return (minOf(mean, low + 30f) - b) / 255f
        }

        fun matches(argb: IntArray) = text_.isNotEmpty() && score(argb) >= threshold

        private fun luma(c: Int): Float =
            16f + 0.257f * ((c shr 16) and 0xFF) + 0.504f * ((c shr 8) and 0xFF) + 0.098f * (c and 0xFF)

        private companion object { const val PICTURE_PIXELS = 224 * 224 }
    }

    /** A logistic regression: inputs are standardized ((x - mu) / sd), then w·x + b. */
    @Serializable
    data class Linear(val mu: List<Float>, val sd: List<Float>, val w: List<Float>, val b: Float) {
        private val mu_ = mu.toFloatArray()
        private val sd_ = sd.toFloatArray()
        private val w_ = w.toFloatArray()
        fun logit(x: FloatArray): Float {
            var s = b.toDouble()
            for (i in x.indices) s += (x[i] - mu_[i]) / sd_[i] * w_[i]
            return s.toFloat()
        }
    }

    /**
     * How the scores add up, and how sticky the filter is: [stay] = chance the game carries on
     * another second, [stayBreak] = the same for a break (lower = quicker to give the sound back).
     * [gate] / [gateK] (picture only): the sum can't go above gate + gateK x (average picture +
     * memory score of the last 3 s), so a clearly-game picture overrules break-like sound. Null = off.
     */
    @Serializable
    data class Fuse(
        val wa: Double, val wv: Double, val wk: Double, val bias: Double, val stay: Double, val stayBreak: Double = stay,
        val gate: Double? = null, val gateK: Double = 0.0,
    )

    /** The per-stream memory: [k] nearest frames, starts after [warm] seconds of picture, keeps [cap] of each. */
    @Serializable
    data class Knn(val k: Int, val warm: Int, val cap: Int, val seed: Float, val scale: Float)
}
