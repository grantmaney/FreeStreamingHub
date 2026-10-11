package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Betting
import com.grant.freestreaminghub.data.BookLine
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GamePicks
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.Lean
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.Shimmer
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.components.hubCardGlow
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.themeCardDecor
import java.util.Locale
import kotlin.math.roundToInt

/** "DAL -8.5 · O/U 48.5" from the consensus line, for score cards. */
internal fun lineSummary(g: Game, p: GamePicks?): String? {
    val l = p?.lines?.consensus ?: p?.lines?.books?.firstOrNull() ?: return g.odds
    val spread = l.spreadHome?.let { s -> if (s <= 0) "${g.home.abbr} ${Betting.fmtSpread(s)}" else "${g.away.abbr} ${Betting.fmtSpread(-s)}" }
    return listOfNotNull(spread, l.total?.let { "O/U ${Betting.fmtNum(it)}" }).joinToString(" · ").ifBlank { g.odds }
}

/**
 * For football weeks: a card for a game the sources don't agree on (or haven't picked yet),
 * showing the line itself with no lean. Null if there's no line either.
 */
internal fun lineOnlyLean(g: Game, p: GamePicks?): Lean? {
    val l = p?.lines?.consensus ?: p?.lines?.books?.firstOrNull()
    val spread = l?.spreadHome ?: return null
    val label = if (spread <= 0) "${g.home.abbr} ${Betting.fmtSpread(spread)}" else "${g.away.abbr} ${Betting.fmtSpread(-spread)}"
    return Lean(label, null, listOf("Line only \u00B7 no clear lean yet"), 0.0)
}

/** The strongest lean for a game (spread or total), for Top picks. */
internal fun bestLean(g: Game, p: GamePicks): Lean? =
    listOfNotNull(Betting.spreadLean(g, p), Betting.totalLean(g, p)).maxByOrNull { it.strength }

private val Responsible = "For entertainment. 21+. Gambling problem? Call 1-800-GAMBLER."

/**
 * The game page's "Lines & picks": the lines from each sportsbook (with the opening line and
 * the best price highlighted) on the left, and what the pickers say on the right.
 */
@Composable
internal fun LinesAndPicks(g: Game, p: GamePicks, predictorHome: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // The headline: what the sources lean toward.
        val leans = listOfNotNull(Betting.spreadLean(g, p), Betting.totalLean(g, p))
        if (leans.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { leans.forEach { LeanChip(it) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.weight(1.25f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                p.lines?.let { LinesTable(g, it.consensus, it.open, it.books) } ?: g.odds?.let {
                    SubHead("Line")
                    Text(it, style = MaterialTheme.typography.titleMedium)
                }
                movement(g, p)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Hub.Gold) }
                if (g.state == GameState.Live && p.lines != null) {
                    Text("Live lines · refresh every minute", style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                WinChances(g, p, predictorHome)
                p.consensus?.let { c ->
                    SubHead("BETTOR CONSENSUS (COVERS)")
                    SplitBar(
                        leftLabel = "${g.away.abbr} ${c.awayLine.orEmpty()}  ${c.awayPct}%",
                        rightLabel = "${c.homePct}%  ${g.home.abbr} ${c.homeLine.orEmpty()}",
                        left = c.awayPct, right = c.homePct,
                        g = g,
                    )
                    val n = (c.awayCount ?: 0) + (c.homeCount ?: 0)
                    if (n > 0) Text("$n picks", style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint)
                }
                p.model?.let { m ->
                    SubHead("COMPUTER PROJECTION (ODDSSHARK)")
                    Text(
                        "${g.away.abbr} %.1f  –  %.1f ${g.home.abbr}".format(Locale.US, m.awayScore, m.homeScore),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
        if (!hasExpertsOrTrends(p)) Credits(p, predictorHome)
    }
}

internal fun hasExpertsOrTrends(p: GamePicks) = p.experts.isNotEmpty() || p.trends.isNotEmpty() || p.topProp != null

/** The second half of the picks, in its own section so the remote can scroll to it: CBS experts, trends, a top prop. */
@Composable
internal fun ExpertsAndTrends(g: Game, p: GamePicks, predictorHome: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (p.experts.isNotEmpty()) Experts(g, p)
        if (p.trends.isNotEmpty() || p.topProp != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SubHead("Trends")
                p.trends.take(4).forEach { Text("•  $it", style = MaterialTheme.typography.bodySmall, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                p.topProp?.let { Text("Top prop projection: $it", style = MaterialTheme.typography.bodySmall, color = Hub.Text) }
            }
        }
        Credits(p, predictorHome)
    }
}

@Composable
private fun Credits(p: GamePicks, predictorHome: Double?) {
        Text(
            listOfNotNull(
                "Lines: Action Network".takeIf { p.lines != null },
                "Picks: " + listOfNotNull("CBS Sports".takeIf { p.experts.isNotEmpty() }, "Covers".takeIf { p.consensus != null || p.trends.isNotEmpty() }, "OddsShark".takeIf { p.model != null }, "ESPN".takeIf { predictorHome != null }).joinToString(", "),
                Responsible,
            ).joinToString("  ·  "),
            style = MaterialTheme.typography.labelSmall,
            color = Hub.TextFaint,
        )
}

@Composable
private fun SubHead(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint)
}

/** "DAL -8.5" in big type with the reasons under it, on a mint-tinted pill. */
@Composable
private fun LeanChip(l: Lean) {
    Column(
        Modifier
            .background(Hub.Mint.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lean", style = MaterialTheme.typography.labelMedium, color = Hub.Mint)
            Spacer(Modifier.width(10.dp))
            Text(l.label, style = MaterialTheme.typography.titleLarge.copy(fontFamily = Hub.Body), color = Hub.Text)
        }
        Text(l.reasons.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Hub.TextDim)
    }
}

/**
 * Lines by book: each team's spread with its price, the total, and each team's moneyline. The
 * best price for each bet across the books is mint, so you can see where to get the most.
 */
@Composable
private fun LinesTable(g: Game, consensus: BookLine?, open: BookLine?, books: List<BookLine>) {
    val rows = listOfNotNull(open, consensus) + books
    val bestAwayMl = books.mapNotNull { it.mlAway }.maxOrNull()
    val bestHomeMl = books.mapNotNull { it.mlHome }.maxOrNull()
    val bestAwaySpread = books.mapNotNull { it.spreadAwayPrice }.maxOrNull()
    val bestHomeSpread = books.mapNotNull { it.spreadHomePrice }.maxOrNull()
    val headers = listOf("", "${g.away.abbr} spread", "${g.home.abbr} spread", "Total", "${g.away.abbr} ML", "${g.home.abbr} ML")
    val widths = listOf(96.dp, 100.dp, 100.dp, 56.dp, 62.dp, 62.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SubHead("Lines")
        Row { headers.forEachIndexed { i, h -> Text(h, style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(widths[i])) } }
        rows.forEach { r ->
            val main = r === consensus
            val color = when {
                r === open -> Hub.TextFaint
                main -> Hub.Text
                else -> Hub.TextDim
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.book, style = if (main) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.width(widths[0]), maxLines = 1)
                Cell(r.spreadHome?.let { "${Betting.fmtSpread(-it)} ${Betting.fmtPrice(r.spreadAwayPrice)}" }, widths[1], color, best = r !== open && r !== consensus && r.spreadAwayPrice != null && r.spreadAwayPrice == bestAwaySpread && books.size > 1)
                Cell(r.spreadHome?.let { "${Betting.fmtSpread(it)} ${Betting.fmtPrice(r.spreadHomePrice)}" }, widths[2], color, best = r !== open && r !== consensus && r.spreadHomePrice != null && r.spreadHomePrice == bestHomeSpread && books.size > 1)
                Cell(r.total?.let { Betting.fmtNum(it) }, widths[3], color)
                Cell(r.mlAway?.let { Betting.fmtPrice(it) }, widths[4], color, best = r !== open && r !== consensus && r.mlAway != null && r.mlAway == bestAwayMl && books.size > 1)
                Cell(r.mlHome?.let { Betting.fmtPrice(it) }, widths[5], color, best = r !== open && r !== consensus && r.mlHome != null && r.mlHome == bestHomeMl && books.size > 1)
            }
        }
    }
}

@Composable
private fun Cell(text: String?, width: androidx.compose.ui.unit.Dp, color: Color, best: Boolean = false) {
    Text(
        text ?: "–",
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum", fontWeight = if (best) FontWeight.Bold else null),
        color = if (best) Hub.Mint else color,
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.width(width),
    )
}

/** "Line moved: DAL -3.5 → -8.5 · Total 52.5 → 48.5 since it opened." */
private fun movement(g: Game, p: GamePicks): String? {
    val open = p.lines?.open ?: return null
    val now = p.lines.consensus ?: return null
    val parts = mutableListOf<String>()
    if (open.spreadHome != null && now.spreadHome != null && open.spreadHome != now.spreadHome) {
        parts += "${g.home.abbr} ${Betting.fmtSpread(open.spreadHome)} → ${Betting.fmtSpread(now.spreadHome)}"
    }
    if (open.total != null && now.total != null && open.total != now.total) {
        parts += "Total ${Betting.fmtNum(open.total)} → ${Betting.fmtNum(now.total)}"
    }
    return if (parts.isEmpty()) null else "Moved since open: " + parts.joinToString("  ·  ")
}

/** Win chances from every source that has one: sportsbooks (from the moneyline), markets, ESPN, the model. */
@Composable
private fun WinChances(g: Game, p: GamePicks, predictorHome: Double?) {
    val rows = buildList {
        p.lines?.consensus?.let { l -> impliedHome(l.mlHome, l.mlAway)?.let { add("Sportsbooks" to it) } }
        p.markets?.let { m -> if (m.homePct != null && m.awayPct != null && m.homePct + m.awayPct > 0) add("Markets" + (m.venue?.let { " ($it)" } ?: "") to m.homePct.toDouble() / (m.homePct + m.awayPct)) }
        predictorHome?.let { add("ESPN predictor" to it) }
    }
    if (rows.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SubHead("Chance to win")
        rows.forEach { (label, home) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = Hub.TextDim, modifier = Modifier.width(150.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                SplitBar("${g.away.abbr} ${((1 - home) * 100).roundToInt()}%", "${(home * 100).roundToInt()}% ${g.home.abbr}", ((1 - home) * 100).roundToInt(), (home * 100).roundToInt(), g, Modifier.weight(1f))
            }
        }
    }
}

/** The home team's no-vig win chance from American moneylines. */
internal fun impliedHome(home: Int?, away: Int?): Double? {
    fun p(ml: Int) = if (ml < 0) -ml / (-ml + 100.0) else 100.0 / (ml + 100.0)
    if (home == null || away == null) return null
    val h = p(home)
    val a = p(away)
    return h / (h + a)
}

/** Two labels and a bar split in team colors. */
@Composable
private fun SplitBar(leftLabel: String, rightLabel: String, left: Int, right: Int, g: Game, modifier: Modifier = Modifier) {
    val (awayColor, homeColor) = teamColors(g)
    val total = (left + right).coerceAtLeast(1)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text(leftLabel, style = MaterialTheme.typography.labelLarge, color = if (left >= right) Hub.Text else Hub.TextDim, modifier = Modifier.weight(1f))
            Text(rightLabel, style = MaterialTheme.typography.labelLarge, color = if (right >= left) Hub.Text else Hub.TextDim, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
            val split = size.width * left / total
            drawRoundRect(awayColor.copy(alpha = if (left >= right) 1f else 0.45f), size = Size(split - 2f, size.height), cornerRadius = CornerRadius(4f))
            drawRoundRect(homeColor.copy(alpha = if (right >= left) 1f else 0.45f), Offset(split + 2f, 0f), Size(size.width - split - 2f, size.height), cornerRadius = CornerRadius(4f))
        }
    }
}

/** CBS Sports' experts: a tally per side, then each expert's pick and season record. */
@Composable
private fun Experts(g: Game, p: GamePicks) {
    val ats = p.experts.filter { it.ats != null }
    val home = ats.count { it.atsTeamId == g.home.id }
    val away = ats.count { it.atsTeamId == g.away.id }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SubHead("EXPERT PICKS (CBS SPORTS)")
        if (home + away > 0) {
            SplitBar("${g.away.abbr}  $away", "$home  ${g.home.abbr}", away, home, g, Modifier.width(420.dp))
        }
        // Two columns of experts.
        val half = (p.experts.size + 1) / 2
        Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
            listOf(p.experts.take(half), p.experts.drop(half)).forEach { col ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    col.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.expert, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(e.ats, e.straightUp?.takeIf { su -> e.ats == null || !e.ats.startsWith(su) }?.let { "to win: $it" }).joinToString("  ·  "),
                                style = MaterialTheme.typography.titleSmall,
                                color = Hub.Text,
                            )
                            e.record?.let { Text("   $it", style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A Top pick on the Sports page: matchup and time, the lean in big type ("DAL -8.5"), why
 * ("6 of 7 experts · 84% of bettors"), and a bar for how strongly the sources agree.
 */
@Composable
internal fun PickCard(g: Game, lean: Lean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Hub.CardRadius)
    Card(
        onClick = {
            SoundFx.select()
            onClick()
        },
        modifier = modifier.size(width = 300.dp, height = 172.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.05f),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Hub.Focus), shape = shape)),
        glow = hubCardGlow(),
        colors = CardDefaults.colors(containerColor = Hub.Surface),
    ) {
        Box(Modifier.fillMaxSize().themeCardDecor()) {
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Hub.Mint.copy(alpha = 0.14f), Color.Transparent), center = Offset(0f, 0f), radius = 600f)))
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamLogo(g.away, 24.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("${g.away.abbr} @ ${g.home.abbr}", style = MaterialTheme.typography.labelLarge, color = Hub.TextDim)
                    Spacer(Modifier.width(6.dp))
                    TeamLogo(g.home, 24.dp)
                    Spacer(Modifier.weight(1f))
                    if (g.state == GameState.Live) LivePill("Live") else Badge(startLabel(g), color = Hub.SurfaceHigh, textColor = Hub.TextDim)
                }
                Spacer(Modifier.weight(1f))
                // A line with no lean is dimmed so it doesn't read as a pick.
                Text(lean.label, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = Hub.Body), color = if (lean.strength > 0) Hub.Text else Hub.TextDim, maxLines = 1)
                Text(lean.reasons.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    drawRoundRect(Color.White.copy(alpha = 0.1f), size = size, cornerRadius = CornerRadius(2f))
                    drawRoundRect(Hub.Mint, size = Size(size.width * lean.strength.toFloat().coerceIn(0.08f, 1f), size.height), cornerRadius = CornerRadius(2f))
                }
            }
        }
    }
}

/** A shimmering stand-in the size of a [PickCard], shown while picks load. */
@Composable
internal fun PickCardPlaceholder() {
    Shimmer(Modifier.size(width = 300.dp, height = 172.dp), RoundedCornerShape(18.dp))
}
