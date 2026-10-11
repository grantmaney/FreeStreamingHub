package com.grant.freestreaminghub.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.grant.freestreaminghub.data.ThemeId

/**
 * Theme touches drawn on top of a card's edges (inside its bounds, so they never shift layout):
 *  Stardew    the wooden pixel frame of the game's menus: dark outline, two-tone wood band,
 *             cream highlight (colors sampled from the game's menus)
 *  Star Wars  holographic HUD corner brackets and faint scan lines
 *  Team       a jersey stripe in the team's two colors along the top edge
 *  Default    nothing
 */
fun Modifier.themeCardDecor(): Modifier = drawWithContent {
    drawContent()
    when (Hub.theme) {
        ThemeId.Stardew -> woodFrame()
        ThemeId.StarWars -> holoBrackets()
        ThemeId.Team -> Hub.team?.let { jerseyStripe(Color(it.color), Color(it.altColor)) }
        ThemeId.Default -> Unit
    }
}

private val Outline = Color(0xFF44121C)
private val WoodLight = Color(0xFFB14E05)
private val WoodDark = Color(0xFF853605)
private val Highlight = Color(0xFFFFE5BA)

/** Stardew's menu frame, in "pixels" of 1.5 dp so it reads as pixel art. */
private fun DrawScope.woodFrame() {
    val px = 1.5.dp.toPx()
    val w = size.width
    val h = size.height
    fun ring(inset: Float, thickness: Float, color: Color) {
        drawRect(color, Offset(inset, inset), Size(w - inset * 2, thickness))                  // top
        drawRect(color, Offset(inset, h - inset - thickness), Size(w - inset * 2, thickness))  // bottom
        drawRect(color, Offset(inset, inset), Size(thickness, h - inset * 2))                  // left
        drawRect(color, Offset(w - inset - thickness, inset), Size(thickness, h - inset * 2))  // right
    }
    ring(0f, px * 2, Outline)
    ring(px * 2, px * 2, WoodLight)
    // Bevel: the lower and right sides of the wood band are darker.
    drawRect(WoodDark, Offset(px * 2, h - px * 4), Size(w - px * 4, px * 2))
    drawRect(WoodDark, Offset(w - px * 4, px * 2), Size(px * 2, h - px * 4))
    ring(px * 4, px, Outline.copy(alpha = 0.55f))
    ring(px * 5, px, Highlight)
}

/** Star Wars: HUD brackets at the corners and faint horizontal scan lines. */
private fun DrawScope.holoBrackets() {
    val c = Color(0xFF7CC6F0)
    val len = 18.dp.toPx()
    val t = 2.dp.toPx()
    val w = size.width
    val h = size.height
    val inset = 6.dp.toPx()
    // Scan lines.
    var y = 0f
    val gap = 4.dp.toPx()
    while (y < h) {
        drawRect(c.copy(alpha = 0.035f), Offset(0f, y), Size(w, 1f))
        y += gap
    }
    listOf(
        Offset(inset, inset) to Pair(1f, 1f), Offset(w - inset, inset) to Pair(-1f, 1f),
        Offset(inset, h - inset) to Pair(1f, -1f), Offset(w - inset, h - inset) to Pair(-1f, -1f),
    ).forEach { (o, d) ->
        val (dx, dy) = d
        drawRect(c.copy(alpha = 0.7f), Offset(if (dx > 0) o.x else o.x - len, if (dy > 0) o.y else o.y - t), Size(len, t))
        drawRect(c.copy(alpha = 0.7f), Offset(if (dx > 0) o.x else o.x - t, if (dy > 0) o.y else o.y - len), Size(t, len))
    }
}

/** Team themes: a thin two-color stripe along the top edge, like a jersey trim. */
private fun DrawScope.jerseyStripe(primary: Color, alt: Color) {
    val t = 4.dp.toPx()
    drawRect(primary, Offset.Zero, Size(size.width, t))
    drawRect(alt, Offset(0f, t), Size(size.width, t * 0.5f))
}
