package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.Lean
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.themeCardDecor
import java.time.ZonedDateTime
import kotlin.math.roundToInt

private enum class Market(val label: String) { All("All"), Spread("Spread"), Total("Total"), Moneyline("Moneyline") }
private enum class PickSort(val label: String) { Strength("Strongest lean"), Time("By time") }

/**
 * The betting board: every unfinished game with lines (football: the whole week; other sports:
 * the next day and a half), one row each. Choose a league, a market (spread, total, moneyline)
 * and an order. Each row: matchup and time, the consensus line, the best price on each side
 * across the books, the lean with its reasons, and the chance to win. OK opens the game.
 */
@Composable
fun PicksTab(viewModel: SportsViewModel, onGame: (Game) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    var league by rememberSaveable { mutableStateOf<League?>(null) }
    var market by rememberSaveable { mutableStateOf(Market.All) }
    var sort by rememberSaveable { mutableStateOf(PickSort.Strength) }
    val focusMemory = rememberFocusMemory()

    if (!showBetting) {
        Hint("Betting lines and picks are off. Turn them on in Settings → Display & sound.")
        return
    }

    val soon = remember { ZonedDateTime.now().plusHours(36) }
    val rows = remember(state.games, state.picks, league, market, sort) {
        state.games
            .filter { it.state != GameState.Final && (league == null || it.league == league) }
            .filter { it.league.weekly || it.start == null || it.start.isBefore(soon) }
            .mapNotNull { g -> state.picks[Betting.key(g)]?.takeIf { it.lines != null }?.let { g to it } }
            .map { (g, p) -> Triple(g, p, leanFor(market, g, p)) }
            .let { list ->
                when (sort) {
                    PickSort.Strength -> list.sortedWith(compareByDescending<Triple<Game, GamePicks, Lean?>> { it.third?.strength ?: -1.0 }.thenBy { it.first.start })
                    PickSort.Time -> list.sortedBy { it.first.start }
                }
            }
    }
    val leaguesWithLines = remember(state.games, state.picks) {
        League.entries.filter { l -> state.games.any { it.league == l && state.picks[Betting.key(it)]?.lines != null } }
    }

    LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "filters") {
            Column(Modifier.padding(horizontal = 56.dp).padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LeagueChips(league, { league = it }, focusMemory, leaguesWithLines)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Market.entries.forEach { m -> HubChip(m.label, market == m, { market = m }, Modifier.rememberFocus("m-${m.name}", focusMemory)) }
                    Spacer(Modifier.width(24.dp))
                    PickSort.entries.forEach { s -> HubChip(s.label, sort == s, { sort = s }, Modifier.rememberFocus("s-${s.name}", focusMemory)) }
                }
            }
        }
        when {
            !state.picksLoaded -> item(key = "loading") { Hint("Loading lines and picks…") }
            rows.isEmpty() -> item(key = "empty") { Hint("No lines posted ${league?.let { "for ${it.label} " } ?: ""}yet.") }
            else -> item(key = "head") { BoardHeader(market) }
        }
        items(rows, key = { (g, _, _) -> "board-${g.league}-${g.id}" }) { (g, p, lean) ->
            BoardRow(g, p, market, lean, Modifier.rememberFocus("board-${g.league}-${g.id}", focusMemory)) { onGame(g) }
        }
        item(key = "credit") {
            Text(
                "Lines: Action Network (DraftKings, FanDuel, BetMGM, BetRivers) · Picks: CBS Sports, Covers, OddsShark · For entertainment. 21+. Gambling problem? Call 1-800-GAMBLER.",
                style = MaterialTheme.typography.labelSmall,
                color = Hub.TextFaint,
                modifier = Modifier.padding(horizontal = 56.dp, vertical = 8.dp),
            )
        }
    }
}

private fun leanFor(market: Market, g: Game, p: GamePicks): Lean? = when (market) {
    // All: the strongest of the three.
    // All: the stronger of the spread and total leans; the moneyline only when neither has one.
    Market.All -> listOf(Market.Spread, Market.Total).mapNotNull { leanFor(it, g, p) }.maxByOrNull { it.strength } ?: leanFor(Market.Moneyline, g, p)
    Market.Spread -> Betting.spreadLean(g, p)
    Market.Total -> Betting.totalLean(g, p)
    Market.Moneyline -> {
        // The side the model and the market both make the favorite.
        val l = p.lines?.consensus ?: p.lines?.books?.firstOrNull()
        val home = impliedHome(l?.mlHome, l?.mlAway)
        val model = p.model
        if (home == null || model == null) null else {
            val modelHome = model.homeScore > model.awayScore
            val marketHome = home >= 0.5
            // A huge favorite (worse than about -300) isn't a pick worth making.
            val favChance = if (marketHome) home else 1 - home
            if (modelHome != marketHome || favChance > 0.75) null else {
                val side = if (marketHome) g.home else g.away
                val price = if (marketHome) l?.mlHome else l?.mlAway
                Lean("${side.abbr} ${Betting.fmtPrice(price)}", side.id, listOf("Books and model agree"), (kotlin.math.abs(home - 0.5) * 1.2).coerceIn(0.0, 0.5))
            }
        }
    }
}

private val COLS = listOf(170.dp, 230.dp, 150.dp)

@Composable
private fun BoardHeader(market: Market) {
    Row(Modifier.padding(horizontal = 76.dp)) {
        listOf("Game", "", if (market == Market.Total) "Total" else "Line").forEachIndexed { i, h ->
            Text(h, style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint, modifier = Modifier.width(if (i == 2) lineWidth(market) else COLS[i]))
        }
        Text("Lean", style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint, modifier = Modifier.weight(1f))
        Text("Chance to win", style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint)
    }
}

/**
 * One game on the board, in two lines. Top: when, matchup, the line, the lean, the favorite's
 * chance to win. Below: why (the lean's reasons) and the best price on each side.
 */
@Composable
private fun BoardRow(g: Game, p: GamePicks, market: Market, lean: Lean?, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(minOf(Hub.CardRadius, 14.dp))
    val l = p.lines?.consensus ?: p.lines?.books?.firstOrNull()
    Card(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.padding(horizontal = 56.dp).fillMaxWidth().onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.01f),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Hub.Focus), shape = shape)),
        colors = CardDefaults.colors(containerColor = Hub.Surface.copy(alpha = if (Hub.IsLight) 1f else 0.8f)),
    ) {
        Column(Modifier.themeCardDecor().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // When
                Column(Modifier.width(COLS[0])) {
                    when (g.state) {
                        GameState.Live -> LivePill(g.detail.ifBlank { "Live" })
                        else -> Text(startLabel(g), style = MaterialTheme.typography.labelLarge, color = Hub.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(g.league.label, style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, maxLines = 1)
                }
                // Matchup
                Row(Modifier.width(COLS[1]), verticalAlignment = Alignment.CenterVertically) {
                    TeamLogo(g.away, 26.dp)
                    Text(" ${g.away.abbr}", style = MaterialTheme.typography.titleSmall)
                    Text("  @  ", style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint)
                    TeamLogo(g.home, 26.dp)
                    Text(" ${g.home.abbr}", style = MaterialTheme.typography.titleSmall)
                }
                // The line
                Text(lineText(g, l, market), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(lineWidth(market)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Lean
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (lean != null && lean.strength > 0) {
                        Badge("Lean", color = Hub.Mint, textColor = Hub.Ink)
                        Text("  ${lean.label}", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    } else {
                        Text("No clear lean", style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint)
                    }
                }
                // Chance to win (from the moneyline)
                impliedHome(l?.mlHome, l?.mlAway)?.let { h ->
                    val fav = if (h >= 0.5) g.home else g.away
                    val pct = ((if (h >= 0.5) h else 1 - h) * 100).roundToInt()
                    Text("${fav.abbr} $pct%", style = MaterialTheme.typography.labelLarge, color = Hub.TextDim, maxLines = 1, modifier = Modifier.background(Hub.SurfaceHigh, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
            // Why, and where the best price is.
            val why = if (market == Market.All) {
                // Every bet type's lean, so nothing is hidden behind the strongest one.
                listOf(Market.Spread, Market.Total, Market.Moneyline)
                    .mapNotNull { m -> leanFor(m, g, p)?.takeIf { it.strength > 0 }?.let { "${m.label}: ${it.label} (${it.reasons.first()})" } }
                    .joinToString(" · ").ifBlank { null }
            } else {
                lean?.takeIf { it.strength > 0 }?.reasons?.joinToString(" · ")
            }
            val prices = bestPrices(g, p, market)
            Text(
                listOfNotNull(why, prices.ifBlank { null }?.let { "Best: $it" }).joinToString("     "),
                style = MaterialTheme.typography.bodySmall,
                color = Hub.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = COLS[0]),
            )
        }
    }
}

/** The line column is wider in All, where it holds the spread and the total. */
private fun lineWidth(market: Market) = if (market == Market.All) 250.dp else 150.dp

private fun lineText(g: Game, l: BookLine?, market: Market): String = when (market) {
    Market.All -> listOf(lineText(g, l, Market.Spread), lineText(g, l, Market.Total)).filter { it != "–" }.joinToString(" · ").ifBlank { "–" }
    Market.Spread -> l?.spreadHome?.let { s -> if (s <= 0) "${g.home.abbr} ${Betting.fmtSpread(s)}" else "${g.away.abbr} ${Betting.fmtSpread(-s)}" } ?: "–"
    Market.Total -> l?.total?.let { "O/U ${Betting.fmtNum(it)}" } ?: "–"
    Market.Moneyline -> if (l?.mlAway != null && l.mlHome != null) "${Betting.fmtPrice(l.mlAway)} / ${Betting.fmtPrice(l.mlHome)}" else "–"
}

/** "TB +8.5 −105 DraftKings · DAL −8.5 −105 FanDuel": the best price for each side and where. */
private fun bestPrices(g: Game, p: GamePicks, market: Market): String {
    val books = p.lines?.books.orEmpty()
    if (books.isEmpty()) return ""
    fun best(price: (BookLine) -> Int?) = books.filter { price(it) != null }.maxByOrNull { price(it)!! }
    return when (market) {
        // All: the second line already lists every lean; skip prices to keep it to one line.
        Market.All -> emptyList()
        Market.Spread -> listOfNotNull(
            best { it.spreadAwayPrice }?.let { b -> "${g.away.abbr} ${b.spreadHome?.let { Betting.fmtSpread(-it) }} ${Betting.fmtPrice(b.spreadAwayPrice)} ${b.book}" },
            best { it.spreadHomePrice }?.let { b -> "${g.home.abbr} ${b.spreadHome?.let { Betting.fmtSpread(it) }} ${Betting.fmtPrice(b.spreadHomePrice)} ${b.book}" },
        )
        Market.Total -> listOfNotNull(
            best { it.overPrice }?.let { b -> "O ${b.total?.let { Betting.fmtNum(it) }} ${Betting.fmtPrice(b.overPrice)} ${b.book}" },
            best { it.underPrice }?.let { b -> "U ${b.total?.let { Betting.fmtNum(it) }} ${Betting.fmtPrice(b.underPrice)} ${b.book}" },
        )
        Market.Moneyline -> listOfNotNull(
            best { it.mlAway }?.let { b -> "${g.away.abbr} ${Betting.fmtPrice(b.mlAway)} ${b.book}" },
            best { it.mlHome }?.let { b -> "${g.home.abbr} ${Betting.fmtPrice(b.mlHome)} ${b.book}" },
        )
    }.joinToString(" · ")
}
