package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.Situation
import com.grant.freestreaminghub.data.Sport
import com.grant.freestreaminghub.data.Team
import com.grant.freestreaminghub.ui.theme.Hub
import kotlin.math.roundToInt

/** A team's color, or a fallback when ESPN has none or it's too dark to see on our background. */
internal fun teamColor(team: Team, fallback: Color): Color {
    val c = team.color?.let { Color(it) } ?: return fallback
    val luminance = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
    return if (luminance < 0.2f) fallback else c
}

/**
 * Colors for the two teams that are visible and tell apart: each team's own color when it
 * works, otherwise violet (away) and cyan (home).
 */
internal fun teamColors(g: Game): Pair<Color, Color> {
    val away = teamColor(g.away, Hub.Violet)
    var home = teamColor(g.home, Hub.Cyan)
    val diff = kotlin.math.abs(away.red - home.red) + kotlin.math.abs(away.green - home.green) + kotlin.math.abs(away.blue - home.blue)
    if (diff < 0.45f) home = if (away == Hub.Cyan) Hub.Violet else Hub.Cyan
    return away to home
}

/**
 * Baseball right now: the diamond with runners (gold = runner on), balls/strikes/outs as dots,
 * and who's pitching and batting.
 */
@Composable
internal fun BaseballSituation(s: Situation, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Canvas(Modifier.size(150.dp)) { drawDiamond(s) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CountDots("Balls", s.balls ?: 0, 4, Hub.Mint)
            CountDots("Strikes", s.strikes ?: 0, 3, Hub.Gold)
            CountDots("Outs", s.outs ?: 0, 3, Hub.Red)
            Spacer(Modifier.height(4.dp))
            s.pitcher?.let { LabeledLine("Pitching", it) }
            s.batter?.let { LabeledLine("At bat", it) }
        }
    }
}

private fun DrawScope.drawDiamond(s: Situation) {
    val w = size.width
    val cx = w / 2
    // Infield grass and the base paths (a square turned 45°).
    val path = Path().apply {
        moveTo(cx, w * 0.12f)
        lineTo(w * 0.88f, w * 0.5f)
        lineTo(cx, w * 0.88f)
        lineTo(w * 0.12f, w * 0.5f)
        close()
    }
    drawPath(path, Color(0xFF1F5F3A))
    drawPath(path, Color.White.copy(alpha = 0.5f), style = Stroke(width = 2.dp.toPx()))
    // Pitcher's mound.
    drawCircle(Color(0xFF8B6B4A), radius = w * 0.05f, center = Offset(cx, w * 0.5f))
    val baseSize = w * 0.13f
    fun base(center: Offset, on: Boolean) {
        rotate(45f, center) {
            val topLeft = Offset(center.x - baseSize / 2, center.y - baseSize / 2)
            if (on) {
                drawRect(Hub.Gold, topLeft, Size(baseSize, baseSize))
            } else {
                drawRect(Hub.Ink, topLeft, Size(baseSize, baseSize))
                drawRect(Color.White.copy(alpha = 0.85f), topLeft, Size(baseSize, baseSize), style = Stroke(width = 2.dp.toPx()))
            }
        }
    }
    base(Offset(w * 0.88f, w * 0.5f), s.onFirst)
    base(Offset(cx, w * 0.12f), s.onSecond)
    base(Offset(w * 0.12f, w * 0.5f), s.onThird)
    // Home plate.
    drawCircle(Color.White, radius = w * 0.04f, center = Offset(cx, w * 0.88f))
}

@Composable
private fun CountDots(label: String, count: Int, max: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, modifier = Modifier.width(64.dp))
        repeat(max) { i ->
            Box(
                Modifier
                    .padding(end = 6.dp)
                    .size(14.dp)
                    .background(if (i < count) color else Color.White.copy(alpha = 0.12f), CircleShape),
            )
        }
    }
}

@Composable
private fun LabeledLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, modifier = Modifier.width(64.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Football right now: a field with each team's end zone in its color (away on the left, home on
 * the right), the line of scrimmage (blue), the first-down line (yellow), and the ball. Below:
 * down and distance, who has it, and timeouts left.
 */
@Composable
internal fun FootballSituation(g: Game, s: Situation, modifier: Modifier = Modifier) {
    val (awayColor, homeColor) = teamColors(g)
    val spot = ballSpot(g, s)
    val awayHasBall = s.possessionTeamId != null && s.possessionTeamId == g.away.id
    val homeHasBall = s.possessionTeamId != null && s.possessionTeamId == g.home.id
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            drawField(awayColor, homeColor, spot, toGo(s), attackingRight = awayHasBall || (!homeHasBall && spot != null), redZone = s.isRedZone)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val holder = when {
                awayHasBall -> g.away
                homeHasBall -> g.home
                else -> null
            }
            holder?.let {
                TeamLogo(it, 26.dp)
                Spacer(Modifier.width(8.dp))
                Text("${it.shortName} ball", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.width(14.dp))
            }
            s.downDistance?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Hub.Gold) }
            if (s.isRedZone) {
                Spacer(Modifier.width(10.dp))
                Text("Red zone", style = MaterialTheme.typography.labelMedium, color = Color.White, modifier = Modifier.background(Hub.Red, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            s.awayTimeouts?.let { Timeouts(g.away.abbr, it) }
            s.homeTimeouts?.let { Timeouts(g.home.abbr, it) }
        }
    }
}

@Composable
private fun Timeouts(abbr: String, left: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$abbr timeouts", style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint)
        Spacer(Modifier.width(8.dp))
        repeat(3) { i ->
            Box(Modifier.padding(end = 4.dp).size(width = 14.dp, height = 5.dp).background(if (i < left) Hub.Text else Color.White.copy(alpha = 0.15f), RoundedCornerShape(2.dp)))
        }
    }
}

/**
 * Where the ball is, in yards from the left goal line (0..100). "NE 35" means New England's own
 * 35-yard line: 35 from New England's goal. The away team defends the left end zone here.
 */
private fun ballSpot(g: Game, s: Situation): Float? {
    val text = s.possessionText?.trim() ?: return null
    val yard = Regex("(\\d+)$").find(text)?.groupValues?.get(1)?.toFloatOrNull() ?: return null
    val side = text.substringBefore(' ').uppercase()
    return when {
        yard >= 50f -> 50f
        side == g.away.abbr.uppercase() -> yard
        side == g.home.abbr.uppercase() -> 100f - yard
        else -> null
    }
}

/** Yards to go from "3rd & 4", or null for "& Goal" (the goal line is the target). */
private fun toGo(s: Situation): Float? =
    s.downDistance?.let { Regex("&\\s*(\\d+)").find(it)?.groupValues?.get(1)?.toFloatOrNull() }

private fun DrawScope.drawField(awayColor: Color, homeColor: Color, spot: Float?, toGo: Float?, attackingRight: Boolean, redZone: Boolean) {
    val w = size.width
    val h = size.height
    val yard = w / 120f // 100 yards plus two 10-yard end zones
    val corner = CornerRadius(10.dp.toPx())
    drawRoundRect(Color(0xFF1E6B3A), size = size, cornerRadius = corner)
    drawRect(awayColor.copy(alpha = 0.85f), Offset.Zero, Size(10 * yard, h))
    drawRect(homeColor.copy(alpha = 0.85f), Offset(110 * yard, 0f), Size(10 * yard, h))
    // Yard lines every 10, brighter at midfield; hash marks every 5.
    for (y in 0..100 step 5) {
        val x = (10 + y) * yard
        val major = y % 10 == 0
        drawLine(
            Color.White.copy(alpha = if (y == 50) 0.8f else if (major) 0.45f else 0.18f),
            Offset(x, if (major) 0f else h * 0.35f),
            Offset(x, if (major) h else h * 0.65f),
            strokeWidth = if (y == 50) 3f else 2f,
        )
    }
    if (redZone) {
        val start = if (attackingRight) 90 * yard else 10 * yard
        drawRect(Hub.Red.copy(alpha = 0.18f), Offset(start, 0f), Size(20 * yard, h))
    }
    if (spot != null) {
        val lineX = (10 + spot) * yard
        drawLine(Color(0xFF3B82F6), Offset(lineX, 0f), Offset(lineX, h), strokeWidth = 4f)
        toGo?.let {
            val target = (if (attackingRight) spot + it else spot - it).coerceIn(0f, 100f)
            val fx = (10 + target) * yard
            drawLine(Color(0xFFFDE047), Offset(fx, 0f), Offset(fx, h), strokeWidth = 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)))
        }
        // The ball, pointing the way the offense is going.
        val bw = 3.2f * yard
        val bh = h * 0.16f
        drawOval(Color(0xFF8B4513), Offset(lineX - bw / 2, h / 2 - bh / 2), Size(bw, bh))
        drawLine(Color.White, Offset(lineX - bw * 0.2f, h / 2), Offset(lineX + bw * 0.2f, h / 2), strokeWidth = 2f)
        val dir = if (attackingRight) 1 else -1
        val tip = Offset(lineX + dir * (bw / 2 + 14f), h * 0.22f)
        drawLine(Color.White.copy(alpha = 0.9f), Offset(lineX, h * 0.22f), tip, strokeWidth = 3f)
        drawLine(Color.White.copy(alpha = 0.9f), tip, Offset(tip.x - dir * 8f, tip.y - 6f), strokeWidth = 3f)
        drawLine(Color.White.copy(alpha = 0.9f), tip, Offset(tip.x - dir * 8f, tip.y + 6f), strokeWidth = 3f)
    }
}

/** Clock-based sports (basketball, hockey, soccer): period and clock, big, plus the last play. */
@Composable
internal fun ClockSituation(g: Game, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(g.detail, style = MaterialTheme.typography.displaySmall, color = Hub.Text)
        val period = when (g.league.sport) {
            Sport.Basketball -> if (g.league == League.CBB) { if (g.period > 2) "Overtime" else if (g.period == 1) "First half" else "Second half" } else if (g.period > 4) "Overtime" else "Quarter ${g.period}"
            Sport.Hockey -> if (g.period > 3) "Overtime" else "Period ${g.period}"
            Sport.Soccer -> if (g.period <= 1) "First half" else "Second half"
            else -> null
        }
        period?.takeIf { g.period > 0 }?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = Hub.TextDim) }
    }
}

/**
 * Score by period: one column per inning/quarter, then the total. Baseball always shows 9
 * innings (blank until played) so the table doesn't grow mid-game.
 */
@Composable
internal fun LineScore(g: Game, modifier: Modifier = Modifier) {
    val minCols = when (g.league.sport) {
        Sport.Baseball -> 9
        Sport.Hockey -> 3
        Sport.Soccer -> 2
        else -> if (g.league == League.CBB) 2 else 4
    }
    val cols = maxOf(minCols, g.away.periods.size, g.home.periods.size)
    if (g.away.periods.isEmpty() && g.home.periods.isEmpty()) return
    val cellW = if (cols > 9) 30.dp else 36.dp
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Spacer(Modifier.width(70.dp))
            for (i in 1..cols) {
                val label = when {
                    g.league.sport == Sport.Baseball -> "$i"
                    i > minCols -> if (g.league.sport == Sport.Soccer) "ET" else "OT"
                    g.league.sport == Sport.Soccer -> if (i == 1) "1H" else "2H"
                    else -> "$i"
                }
                Text(label, style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, textAlign = TextAlign.Center, modifier = Modifier.width(cellW))
            }
            Text(if (g.league.sport == Sport.Baseball) "R" else "T", style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
        }
        listOf(g.away, g.home).forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.width(70.dp), verticalAlignment = Alignment.CenterVertically) {
                    TeamLogo(t, 22.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(t.abbr, style = MaterialTheme.typography.labelLarge)
                }
                for (i in 0 until cols) {
                    Text(t.periods.getOrNull(i).orEmpty(), style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim, textAlign = TextAlign.Center, modifier = Modifier.width(cellW))
                }
                Text(t.score.orEmpty(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
            }
        }
    }
}

/** Who's likely to win: a bar split in the two team colors, with percentages. */
@Composable
internal fun WinProbability(g: Game, homePct: Double, modifier: Modifier = Modifier) {
    val home = homePct.coerceIn(0.0, 1.0).toFloat()
    val (awayColor, homeColor) = teamColors(g)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Win probability", style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${g.away.abbr} ${((1 - home) * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(84.dp))
            Canvas(Modifier.weight(1f).height(10.dp)) {
                val split = size.width * (1 - home)
                drawRoundRect(awayColor, size = Size(split, size.height), cornerRadius = CornerRadius(5f))
                drawRoundRect(homeColor, Offset(split, 0f), Size(size.width - split, size.height), cornerRadius = CornerRadius(5f))
            }
            Text("${(home * 100).roundToInt()}% ${g.home.abbr}", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End, modifier = Modifier.width(84.dp))
        }
    }
}

/** One team stat, side by side: values at the ends, label in the middle, a split bar under it. */
@Composable
internal fun StatCompare(label: String, away: String, home: String, awayColor: Color, homeColor: Color, modifier: Modifier = Modifier) {
    val a = statNumber(away)
    val h = statNumber(home)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(away, style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(70.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = Hub.TextDim, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(home, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End, modifier = Modifier.width(70.dp))
        }
        if (a != null && h != null && a + h > 0) {
            Canvas(Modifier.fillMaxWidth().height(5.dp)) {
                val split = size.width * (a / (a + h))
                val gap = 3f
                drawRoundRect(awayColor.copy(alpha = if (a >= h) 1f else 0.45f), size = Size((split - gap).coerceAtLeast(0f), size.height), cornerRadius = CornerRadius(3f))
                drawRoundRect(homeColor.copy(alpha = if (h >= a) 1f else 0.45f), Offset(split + gap, 0f), Size((size.width - split - gap).coerceAtLeast(0f), size.height), cornerRadius = CornerRadius(3f))
            }
        }
    }
}

/** The number a stat bar should compare: "37-85" → 37, "44%" → 44, "30:40" → 30.67, ".294" → 0.294. */
private fun statNumber(s: String): Float? {
    val t = s.trim()
    Regex("^(\\d+):(\\d{2})$").find(t)?.let { return it.groupValues[1].toFloat() + it.groupValues[2].toFloat() / 60f }
    return Regex("-?\\d*\\.?\\d+").find(t)?.value?.toFloatOrNull()?.let { kotlin.math.abs(it) }
}

/** A tiny diamond for score cards: three bases (gold = runner on) and up to three out dots. */
@Composable
internal fun MiniDiamond(s: Situation, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(modifier) {
            val w = size.width
            val b = w * 0.3f
            fun base(cx: Float, cy: Float, on: Boolean) {
                rotate(45f, Offset(cx, cy)) {
                    val tl = Offset(cx - b / 2, cy - b / 2)
                    if (on) drawRect(Hub.Gold, tl, Size(b, b)) else drawRect(Color.White.copy(alpha = 0.45f), tl, Size(b, b), style = Stroke(1.5f))
                }
            }
            base(w * 0.78f, w * 0.55f, s.onFirst)
            base(w * 0.5f, w * 0.25f, s.onSecond)
            base(w * 0.22f, w * 0.55f, s.onThird)
        }
        Spacer(Modifier.width(5.dp))
        repeat(3) { i ->
            Box(Modifier.padding(end = 3.dp).size(6.dp).background(if (i < (s.outs ?: 0)) Hub.Red else Color.White.copy(alpha = 0.18f), CircleShape))
        }
    }
}
