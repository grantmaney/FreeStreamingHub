package com.grant.freestreaminghub.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.grant.freestreaminghub.data.ThemeId

/**
 * Theme touches drawn on top of a card's edges (inside its bounds, so they never shift layout):
 *  Team       a jersey stripe in the team's two colors along the top edge
 *  Default    a faint lit top edge
 */
fun Modifier.themeCardDecor(): Modifier = drawWithContent {
    drawContent()
    when (Hub.theme) {
        ThemeId.Team -> Hub.team?.let { jerseyStripe(Color(it.color), Color(it.altColor)) }
        // A one-pixel lit top edge, as if the floodlights were above.
        ThemeId.Default -> drawRect(Color.White.copy(alpha = 0.06f), Offset.Zero, Size(size.width, 1.dp.toPx()))
    }
}

/** Team themes: a thin two-color stripe along the top edge, like a jersey trim. */
private fun DrawScope.jerseyStripe(primary: Color, alt: Color) {
    val t = 4.dp.toPx()
    drawRect(primary, Offset.Zero, Size(size.width, t))
    drawRect(alt, Offset(0f, t), Size(size.width, t * 0.5f))
}
