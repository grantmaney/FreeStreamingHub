package com.grant.freestreaminghub.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.R
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.TeamThemeSpec
import com.grant.freestreaminghub.data.ThemeId
import kotlin.random.Random

/**
 * A theme's full-screen background.
 *
 * Performance (the TV's chip is slow): each background is drawn ONCE, in its own graphics layer,
 * so nothing else on screen redraws because of it. Motion is limited to layers that only move or
 * fade (drifting clouds, twinkling stars): the GPU shifts the already-drawn layer instead of
 * redrawing anything. [animated] = false (theme previews) skips the motion.
 *
 *  Default    a floodlit night (drawn in code)
 *  Stardew    pixel-art farm by day + drifting clouds (res/drawable-nodpi, scripts/make_theme_art.py)
 *  Star Wars  pre-rendered starfield + two twinkling star layers
 *  Team       the league's playing surface (ice, turf, hardwood, diamond, pitch) in the team's
 *             colors, with the team's logo as a faint watermark
 */
@Composable
fun ThemeBackdrop(id: ThemeId, modifier: Modifier = Modifier, animated: Boolean = true, team: TeamThemeSpec? = null) {
    Box(modifier.fillMaxSize().graphicsLayer()) {
        when (id) {
            ThemeId.Default -> {
                val grain = remember { grain(1400) }
                val palette = paletteFor(id)
                Canvas(Modifier.fillMaxSize()) { defaultBackdrop(palette, grain) }
            }
            ThemeId.Stardew -> StardewBackdrop(animated)
            ThemeId.StarWars -> StarWarsBackdrop(animated)
            ThemeId.Team -> team?.let { TeamBackdrop(it) }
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

// ---- Stardew Valley: pixel farm by day ----

@Composable
private fun StardewBackdrop(animated: Boolean) {
    // FilterQuality.None scales the 384x216 art with no smoothing: crisp pixel blocks.
    Image(
        bitmap = ImageBitmapCache.get(R.drawable.bg_stardew),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        filterQuality = FilterQuality.None,
        modifier = Modifier.fillMaxSize(),
    )
    // Clouds: a strip twice the screen width, slid left over 90 s and repeated. Only the layer's
    // position changes each frame (no redraw).
    val drift = if (animated) {
        rememberInfiniteTransition(label = "clouds").animateFloat(0f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "x").value
    } else 0.2f
    // The strip is drawn once at twice the screen width (and again after it, for the wrap-around);
    // the layer then slides left. Drawing outside the canvas is fine: the layer keeps it.
    val clouds = ImageBitmapCache.get(R.drawable.bg_stardew_clouds)
    Canvas(Modifier.fillMaxSize().graphicsLayer { translationX = -drift * size.width * 2 }) {
        val w = size.width * 2
        // Keep the strip's proportions (768x216), anchored to the top, so clouds never stretch.
        val dst = androidx.compose.ui.unit.IntSize(w.toInt(), (w * 216f / 768f).toInt())
        drawImage(clouds, dstSize = dst, filterQuality = FilterQuality.None)
        drawImage(clouds, dstOffset = androidx.compose.ui.unit.IntOffset(w.toInt(), 0), dstSize = dst, filterQuality = FilterQuality.None)
    }
}

// ---- Star Wars: deep space ----

private class Star(val x: Float, val y: Float, val r: Float)

private fun stars(seed: Int, n: Int): List<Star> {
    val r = Random(seed)
    // Right side only (x 0.62-1): the left is where titles and buttons sit.
    return List(n) { Star(0.62f + r.nextFloat() * 0.38f, r.nextFloat(), 1.0f + r.nextFloat() * 1.2f) }
}

@Composable
private fun StarWarsBackdrop(animated: Boolean) {
    Image(
        bitmap = ImageBitmapCache.get(R.drawable.bg_starwars),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
    // Two small sets of brighter stars that fade in and out of step. Each set is drawn once; the
    // animation only changes the layer's alpha.
    val t = if (animated) {
        rememberInfiniteTransition(label = "twinkle").animateFloat(0f, 1f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "a").value
    } else 0.5f
    val a = remember { stars(5, 22) }
    val b = remember { stars(8, 22) }
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 0.15f + 0.55f * t }) { a.forEach { drawStar(it) } }
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 0.7f - 0.55f * t }) { b.forEach { drawStar(it) } }
}

private fun DrawScope.drawStar(s: Star) {
    val c = Offset(s.x * size.width, s.y * size.height)
    val r = s.r * size.height / 540f
    drawCircle(Color(0xFFE8EEFF), r, c)
    drawLine(Color(0x66B8C8FF), Offset(c.x - r * 2.5f, c.y), Offset(c.x + r * 2.5f, c.y), strokeWidth = r * 0.45f)
    drawLine(Color(0x66B8C8FF), Offset(c.x, c.y - r * 2.5f), Offset(c.x, c.y + r * 2.5f), strokeWidth = r * 0.45f)
}

// ---- Team themes: the league's playing surface in the team's colors ----

@Composable
private fun TeamBackdrop(team: TeamThemeSpec) {
    val palette = remember(team) { paletteFor(ThemeId.Team, team) }
    val teamColor = Color(team.color)
    val scratches = remember { grain(260) }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(palette.ink)
        when (team.league) {
            League.NHL -> ice(palette, scratches)
            League.NFL, League.CFB -> gridiron(palette, teamColor, team.shortName)
            League.NBA, League.WNBA -> hardwood(palette, teamColor)
            League.MLB -> diamond(palette)
            League.MLS, League.EPL -> pitch(palette)
        }
        // Darker at the top (the top bar and titles sit there) and at the edges.
        drawRect(Brush.verticalGradient(0f to palette.ink.copy(alpha = 0.85f), 0.32f to palette.ink.copy(alpha = 0.25f), 1f to Color.Transparent))
        drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.15f to Color.Transparent, 0.85f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.25f)))
        // A jersey stripe along the very top in the team's two colors.
        val stripe = size.height * 0.008f
        drawRect(teamColor, Offset.Zero, Size(size.width, stripe))
        drawRect(Color(team.altColor), Offset(0f, stripe), Size(size.width, stripe * 0.6f))
    }
    // The team's logo, big and faint, bottom right.
    team.logo?.let { logo ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
            AsyncImage(
                model = logo,
                contentDescription = null,
                modifier = Modifier.fillMaxHeight(0.62f).fillMaxWidth(0.4f).offset(x = 40.dp, y = 30.dp).alpha(0.08f),
            )
        }
    }
}

/** NHL: a rink seen from above, with frosted ice, red center line, blue lines and faceoff circles. */
private fun DrawScope.ice(p: Palette, scratches: List<Speck>) {
    val w = size.width
    val h = size.height
    drawRect(Brush.radialGradient(listOf(Color(0x30B8D4E8), Color.Transparent), center = Offset(w / 2, h * 0.7f), radius = w * 0.7f))
    val top = h * 0.3f
    val line = h * 0.006f
    drawRoundRect(Color.White.copy(alpha = 0.10f), Offset(w * 0.04f, top), Size(w * 0.92f, h * 0.9f), CornerRadius(h * 0.2f), style = Stroke(line * 1.5f))
    drawRect(Color(0x40D23A3A), Offset(w / 2 - line, top), Size(line * 2.5f, h))
    listOf(0.34f, 0.66f).forEach { x -> drawRect(Color(0x404A86E0), Offset(w * x - line * 1.5f, top), Size(line * 3f, h)) }
    drawCircle(Color(0x304A86E0), w * 0.08f, Offset(w / 2, h * 0.68f), style = Stroke(line))
    listOf(0.17f to 0.5f, 0.17f to 0.88f, 0.83f to 0.5f, 0.83f to 0.88f).forEach { (x, y) ->
        drawCircle(Color(0x30D23A3A), w * 0.06f, Offset(w * x, h * y), style = Stroke(line))
        drawCircle(Color(0x50D23A3A), line * 2, Offset(w * x, h * y))
    }
    listOf(0.065f, 0.935f).forEach { x -> drawCircle(Color(0x2A6EB4E8), h * 0.07f, Offset(w * x, h * 0.69f)) }
    // Skate scratches in the ice.
    scratches.forEach { s ->
        val a = Offset(s.x * w, top + s.y * (h - top))
        drawLine(Color.White.copy(alpha = 0.05f), a, Offset(a.x + w * 0.03f * (if (s.light) 1 else -1), a.y + h * 0.006f), strokeWidth = 1.2f)
    }
}

/** Football: turf with mowing stripes, yard lines, hash marks, and end zones in the team color with its name. */
private fun DrawScope.gridiron(p: Palette, team: Color, name: String) {
    val w = size.width
    val h = size.height
    drawRect(Color(0x55153D22))
    for (i in 0 until 20) if (i % 2 == 0) drawRect(Color.White.copy(alpha = 0.025f), Offset(w * i / 20f, 0f), Size(w / 20f, h))
    val ez = w * 0.09f
    drawRect(team.copy(alpha = 0.32f), Offset.Zero, Size(ez, h))
    drawRect(team.copy(alpha = 0.32f), Offset(w - ez, 0f), Size(ez, h))
    val field = w - ez * 2
    for (i in 0..10) {
        val x = ez + field * i / 10f
        drawRect(Color.White.copy(alpha = if (i == 5) 0.16f else 0.10f), Offset(x - 1.5f, 0f), Size(3f, h))
    }
    for (i in 0..50) {
        val x = ez + field * i / 50f
        listOf(0.4f, 0.6f).forEach { y -> drawRect(Color.White.copy(alpha = 0.08f), Offset(x - 1f, h * y), Size(2f, h * 0.02f)) }
    }
    drawIntoCanvas { c ->
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = h * 0.06f
            color = Color.White.copy(alpha = 0.07f).toArgb()
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = android.graphics.Paint.Align.CENTER
        }
        listOf("10", "20", "30", "40", "50", "40", "30", "20", "10").forEachIndexed { i, n ->
            c.nativeCanvas.drawText(n, ez + field * (i + 1) / 10f, h * 0.92f, paint)
        }
        paint.textSize = ez * 0.55f
        paint.color = Color.White.copy(alpha = 0.16f).toArgb()
        listOf(ez / 2 to -90f, w - ez / 2 to 90f).forEach { (x, angle) ->
            c.nativeCanvas.save()
            c.nativeCanvas.rotate(angle, x, h * 0.62f)
            c.nativeCanvas.drawText(name.uppercase(), x, h * 0.62f + ez * 0.2f, paint)
            c.nativeCanvas.restore()
        }
    }
}

/** Basketball: hardwood planks, the paint in the team color, three-point arcs and center circle. */
private fun DrawScope.hardwood(p: Palette, team: Color) {
    val w = size.width
    val h = size.height
    val r = Random(4)
    val plank = h / 34f
    var y = 0f
    var i = 0
    while (y < h) {
        drawRect(Color(if (i % 2 == 0) 0x22C9874A else 0x14A86A34), Offset(0f, y), Size(w, plank))
        var x = r.nextFloat() * w * 0.3f
        while (x < w) {
            drawRect(Color.Black.copy(alpha = 0.18f), Offset(x, y), Size(2f, plank))
            x += w * (0.18f + r.nextFloat() * 0.25f)
        }
        y += plank; i++
    }
    val line = h * 0.005f
    val white = Color.White.copy(alpha = 0.11f)
    drawRect(white, Offset(w / 2 - line / 2, 0f), Size(line, h))
    drawCircle(white, h * 0.16f, Offset(w / 2, h * 0.62f), style = Stroke(line))
    drawCircle(team.copy(alpha = 0.18f), h * 0.16f, Offset(w / 2, h * 0.62f))
    listOf(0f to 1f, w to -1f).forEach { (edge, dir) ->
        val keyW = w * 0.16f
        val left = if (dir > 0) edge else edge - keyW
        drawRect(team.copy(alpha = 0.26f), Offset(left, h * 0.44f), Size(keyW, h * 0.36f))
        drawRect(white, Offset(left, h * 0.44f), Size(keyW, h * 0.36f), style = Stroke(line))
        drawCircle(white, h * 0.18f, Offset(edge + dir * keyW, h * 0.62f), style = Stroke(line))
        drawArc(white, if (dir > 0) -90f else 90f, 180f, false, Offset(edge - w * 0.27f, h * 0.62f - w * 0.27f), Size(w * 0.54f, w * 0.54f), style = Stroke(line))
    }
}

/** Baseball: a mowed outfield and the infield diamond at the bottom, with dirt, base paths and bases. */
private fun DrawScope.diamond(p: Palette) {
    val w = size.width
    val h = size.height
    drawRect(Color(0x44173A1E))
    // Checkerboard mowing.
    val cell = h / 9f
    var y = 0f
    var row = 0
    while (y < h) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < w) { drawRect(Color.White.copy(alpha = 0.022f), Offset(x, y), Size(cell, cell)); x += cell * 2 }
        y += cell; row++
    }
    val home = Offset(w / 2, h * 1.12f)
    drawCircle(Color(0x664A2E19), h * 0.62f, home)            // infield dirt
    val side = h * 0.42f
    rotate(45f, home) {
        drawRect(Color(0x55194220), Offset(home.x - side, home.y - side), Size(side, side))  // infield grass
        drawRect(Color.White.copy(alpha = 0.16f), Offset(home.x - side, home.y - side), Size(side, side), style = Stroke(h * 0.006f))
    }
    val bases = listOf(Offset(home.x, home.y - side * 1.414f), Offset(home.x - side * 0.707f, home.y - side * 0.707f), Offset(home.x + side * 0.707f, home.y - side * 0.707f))
    bases.forEach { drawRect(Color.White.copy(alpha = 0.35f), Offset(it.x - h * 0.012f, it.y - h * 0.012f), Size(h * 0.024f, h * 0.024f)) }
    drawCircle(Color(0x775A3A20), h * 0.05f, Offset(home.x, home.y - side * 0.707f))  // mound
}

/** Soccer: a striped pitch with halfway line, center circle and both penalty areas. */
private fun DrawScope.pitch(p: Palette) {
    val w = size.width
    val h = size.height
    drawRect(Color(0x44164020))
    for (i in 0 until 14) if (i % 2 == 0) drawRect(Color.White.copy(alpha = 0.025f), Offset(w * i / 14f, 0f), Size(w / 14f, h))
    val line = h * 0.005f
    val white = Color.White.copy(alpha = 0.12f)
    drawRect(white, Offset(w * 0.03f, h * 0.18f), Size(w * 0.94f, h * 0.8f), style = Stroke(line))
    drawRect(white, Offset(w / 2 - line / 2, h * 0.18f), Size(line, h * 0.8f))
    drawCircle(white, h * 0.15f, Offset(w / 2, h * 0.58f), style = Stroke(line))
    listOf(w * 0.03f to 1f, w * 0.97f to -1f).forEach { (x, dir) ->
        val boxW = w * 0.13f
        drawRect(white, Offset(if (dir > 0) x else x - boxW, h * 0.36f), Size(boxW, h * 0.44f), style = Stroke(line))
        val six = w * 0.05f
        drawRect(white, Offset(if (dir > 0) x else x - six, h * 0.48f), Size(six, h * 0.2f), style = Stroke(line))
    }
}

/** Decoded background images, kept for the app's lifetime so a theme switch never decodes them again. */
private object ImageBitmapCache {
    private val cache = mutableMapOf<Int, androidx.compose.ui.graphics.ImageBitmap>()

    @Composable
    fun get(id: Int): androidx.compose.ui.graphics.ImageBitmap {
        cache[id]?.let { return it }
        return ImageBitmap.imageResource(id).also { cache[id] = it }
    }
}
