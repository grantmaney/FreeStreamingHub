package com.grant.freestreaminghub.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.grant.freestreaminghub.data.ThemeId
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * A theme's full-screen background, drawn in code (no images): Default's soft glows, a dusk farm
 * for Stardew Valley, a starfield for Star Wars. [animated] = gentle motion (fireflies, twinkling
 * stars); previews turn it off. Kept dark enough that text and cards stay easy to read.
 */
@Composable
fun ThemeBackdrop(id: ThemeId, modifier: Modifier = Modifier, animated: Boolean = true) {
    // Only themes with motion (fireflies, twinkling stars) animate; Default is still, so it
    // never redraws (lighter on the TV).
    val t = if (animated && id != ThemeId.Default) {
        val transition = rememberInfiniteTransition(label = "backdrop")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart), label = "t")
    } else {
        null
    }
    val stars = remember { starfield(170) }
    val grain = remember { grain(1400) }
    val flies = remember { fireflies(14) }
    val palette = paletteFor(id)
    Canvas(modifier.fillMaxSize()) {
        // Read the animation only while drawing, so motion redraws without recomposing.
        val phase = t?.value ?: 0.3f
        when (id) {
            ThemeId.Default -> defaultBackdrop(palette, grain)
            ThemeId.Stardew -> farmBackdrop(phase, flies)
            ThemeId.StarWars -> spaceBackdrop(phase, stars)
        }
    }
}

// ---- Default: a floodlit night ----

private class Speck(val x: Float, val y: Float, val light: Boolean)

private fun grain(n: Int): List<Speck> {
    val r = Random(7)
    return List(n) { Speck(r.nextFloat(), r.nextFloat(), r.nextBoolean()) }
}

/**
 * Charcoal with the cool wash of stadium floodlights from the top left, and a faint grain so the
 * big dark areas don't look flat. No color: the theme's one accent is saved for what matters.
 */
private fun DrawScope.defaultBackdrop(p: Palette, grain: List<Speck>) {
    val w = size.width
    val h = size.height
    drawRect(p.ink)
    val light = Offset(w * 0.18f, -h * 0.25f)
    drawCircle(
        Brush.radialGradient(listOf(Color(0x1AD8E4FF), Color(0x08D8E4FF), Color.Transparent), center = light, radius = w * 0.75f),
        radius = w * 0.75f, center = light,
    )
    // Darker toward the bottom edge, like the stands.
    drawRect(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f)))
    val px = h / 900f
    grain.forEach { g ->
        drawRect(
            if (g.light) Color.White.copy(alpha = 0.025f) else Color.Black.copy(alpha = 0.08f),
            Offset(g.x * w, g.y * h), Size(px * 2f, px * 2f),
        )
    }
}

// ---- Stardew Valley: dusk on the farm ----

private class Fly(val x: Float, val y: Float, val phase: Float, val drift: Float)

private fun fireflies(n: Int): List<Fly> {
    val r = Random(11)
    return List(n) { Fly(r.nextFloat(), 0.55f + r.nextFloat() * 0.4f, r.nextFloat(), 0.01f + r.nextFloat() * 0.02f) }
}

private fun DrawScope.farmBackdrop(phase: Float, flies: List<Fly>) {
    val w = size.width
    val h = size.height
    // Sky: deep dusk purple at the top, warm amber near the horizon.
    drawRect(Brush.verticalGradient(0f to Color(0xFF1C1430), 0.42f to Color(0xFF3A2236), 0.62f to Color(0xFF6A3A2A), 1f to Color(0xFF1A120B)))
    // Setting sun, low on the right, with a soft glow.
    val sun = Offset(w * 0.78f, h * 0.60f)
    drawCircle(Brush.radialGradient(listOf(Color(0x55FFB347), Color.Transparent), center = sun, radius = h * 0.35f), radius = h * 0.35f, center = sun)
    drawCircle(Color(0xCCFFC46B), radius = h * 0.06f, center = sun)
    // Pixel clouds: chunky blocks, like sprite art.
    val px = h / 90f
    fun cloud(cx: Float, cy: Float, scale: Float) {
        val c = Color(0x1FFFD9B0)
        val rows = listOf(listOf(3 to 6), listOf(1 to 10), listOf(0 to 13))
        rows.forEachIndexed { row, spans ->
            spans.forEach { (start, len) ->
                drawRect(c, Offset(cx + start * px * scale, cy + row * px * scale), Size(len * px * scale, px * scale))
            }
        }
    }
    cloud(w * 0.12f, h * 0.16f, 2.2f)
    cloud(w * 0.48f, h * 0.10f, 1.6f)
    cloud(w * 0.66f, h * 0.24f, 1.9f)
    // Rolling hills, two layers.
    fun hills(baseY: Float, amp: Float, freq: Float, shift: Float, color: Color) {
        val path = Path().apply {
            moveTo(0f, h)
            var x = 0f
            while (x <= w) {
                lineTo(x, baseY + amp * sin((x / w) * freq * 2 * PI.toFloat() + shift))
                x += w / 60
            }
            lineTo(w, h)
            close()
        }
        drawPath(path, color)
    }
    hills(h * 0.70f, h * 0.035f, 1.3f, 0.8f, Color(0xFF26361B))
    hills(h * 0.80f, h * 0.025f, 2.1f, 2.2f, Color(0xFF1A2A12))
    // A fence along the field.
    val fenceY = h * 0.86f
    val post = Color(0xFF3A2614)
    drawRect(post, Offset(0f, fenceY), Size(w, px * 1.6f))
    drawRect(post, Offset(0f, fenceY + px * 4.5f), Size(w, px * 1.6f))
    var x = w * 0.02f
    while (x < w) {
        drawRect(post, Offset(x, fenceY - px * 3f), Size(px * 2.2f, px * 11f))
        x += w / 14
    }
    // Ground.
    drawRect(Color(0xFF140E08), Offset(0f, h * 0.93f), Size(w, h * 0.07f))
    // Fireflies blinking over the field.
    flies.forEach { f ->
        val a = (0.5f + 0.5f * sin(2 * PI.toFloat() * (phase + f.phase))).let { it * it }
        val pos = Offset((f.x + f.drift * sin(2 * PI.toFloat() * (phase * 0.5f + f.phase))) * w, f.y * h)
        val glow = px * 1.8f
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE082).copy(alpha = 0.35f * a), Color.Transparent), center = pos, radius = glow), radius = glow, center = pos)
        drawCircle(Color(0xFFFFF3B0).copy(alpha = 0.9f * a), radius = px * 0.45f, center = pos)
    }
    // A shade over everything keeps cards and text readable.
    drawRect(Color.Black.copy(alpha = 0.28f))
}

// ---- Star Wars: a galaxy far, far away ----

private class Star(val x: Float, val y: Float, val r: Float, val twinkle: Float, val warm: Boolean)

private fun starfield(n: Int): List<Star> {
    val r = Random(42)
    return List(n) {
        Star(r.nextFloat(), r.nextFloat(), 0.5f + r.nextFloat() * r.nextFloat() * 1.8f, if (r.nextFloat() < 0.35f) r.nextFloat() else -1f, r.nextFloat() < 0.15f)
    }
}

private fun DrawScope.spaceBackdrop(phase: Float, stars: List<Star>) {
    val w = size.width
    val h = size.height
    drawRect(Color(0xFF04050A))
    // Faint nebula clouds.
    drawCircle(Brush.radialGradient(listOf(Color(0x2A4B2C83), Color.Transparent), center = Offset(w * 0.18f, h * 0.22f), radius = w * 0.38f), radius = w * 0.38f, center = Offset(w * 0.18f, h * 0.22f))
    drawCircle(Brush.radialGradient(listOf(Color(0x1E1E4F8A), Color.Transparent), center = Offset(w * 0.62f, h * 0.70f), radius = w * 0.42f), radius = w * 0.42f, center = Offset(w * 0.62f, h * 0.70f))
    // Stars; about a third twinkle.
    val unit = h / 540f
    stars.forEach { s ->
        // Dim enough that stars never compete with text sitting on top of them.
        val alpha = if (s.twinkle < 0f) 0.45f else 0.2f + 0.4f * (0.5f + 0.5f * sin(2 * PI.toFloat() * (phase * 2 + s.twinkle)))
        val c = if (s.warm) Color(0xFFFFE6B0) else Color.White
        drawCircle(c.copy(alpha = alpha), radius = s.r * unit, center = Offset(s.x * w, s.y * h))
    }
    // A ringed planet, half off the bottom-right edge.
    val planet = Offset(w * 0.90f, h * 1.02f)
    val pr = h * 0.34f
    drawCircle(Brush.radialGradient(listOf(Color(0x332B6CB0), Color.Transparent), center = planet, radius = pr * 1.6f), radius = pr * 1.6f, center = planet)
    drawCircle(
        Brush.linearGradient(listOf(Color(0xFF3A5A8C), Color(0xFF14213A), Color(0xFF05070D)), start = Offset(planet.x - pr, planet.y - pr), end = Offset(planet.x + pr * 0.6f, planet.y + pr * 0.6f)),
        radius = pr, center = planet,
    )
    rotate(-14f, planet) {
        drawOval(Color(0x664FC3F7), topLeft = Offset(planet.x - pr * 1.7f, planet.y - pr * 0.28f), size = Size(pr * 3.4f, pr * 0.56f), style = Stroke(width = unit * 2.2f))
        drawOval(Color(0x334FC3F7), topLeft = Offset(planet.x - pr * 1.9f, planet.y - pr * 0.34f), size = Size(pr * 3.8f, pr * 0.68f), style = Stroke(width = unit * 1.2f))
    }
}
