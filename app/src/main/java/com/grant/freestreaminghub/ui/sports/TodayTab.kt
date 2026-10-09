package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Betting
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.ui.components.SectionTitle
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import java.time.LocalDate

/**
 * Today, across every sport: what's on now, the best picks, your teams, what's next, and how
 * today's finished games ended. OK on any card opens the game.
 */
@Composable
fun TodayTab(viewModel: SportsViewModel, onGame: (Game) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    val board = rememberBoard(state, favs, showBetting)
    val focusMemory = rememberFocusMemory()
    val lineFor: (Game) -> String? = { g -> if (showBetting) lineSummary(g, state.picks[Betting.key(g)]) else null }

    val today = LocalDate.now()
    val laterToday = remember(board.games) {
        board.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate() == today }.sortedBy { it.start }
    }
    // The next couple of days (football's later games are on Scores and Picks).
    val comingUp = remember(board.games) {
        board.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate()?.let { d -> d.isAfter(today) && !d.isAfter(today.plusDays(2)) } == true }
            .sortedBy { it.start }.take(20)
    }
    val finals = remember(board.games) {
        board.games.filter { it.state == GameState.Final && it.start?.toLocalDate() == today }.sortedByDescending { it.start }
    }

    LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        when {
            state.loading && state.games.isEmpty() -> item(key = "loading") { Hint("Loading today's games…") }
            state.games.isEmpty() && Sports.lastFetchFailed -> item(key = "failed") { Hint("Couldn't reach the scores service. Trying again shortly.") }
        }
        if (board.live.isNotEmpty()) {
            item(key = "live") {
                GameRow("Live now", "${board.live.size} on now", board.live) { g ->
                    GameCard(g, big = true, favs = favs, stream = board.streamFor[g.league to g.id], showLeague = true, modifier = Modifier.rememberFocus("live-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                }
            }
        }
        // In place from the first frame (placeholders while loading), so rows below don't jump.
        val picksPending = showBetting && !state.picksLoaded && board.games.any { it.state != GameState.Final }
        if (board.topPicks.isNotEmpty() || picksPending) {
            item(key = "picks") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionTitle("Top picks", Modifier.padding(start = 56.dp), subtitle = "Where the experts, bettors and computer models agree · more on Picks")
                    LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (board.topPicks.isEmpty()) {
                            items(4) { PickCardPlaceholder() }
                        } else {
                            items(board.topPicks, key = { (g, _) -> "pick-" + g.league.name + g.id }) { (g, lean) ->
                                PickCard(g, lean, Modifier.rememberFocus("pick-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                            }
                        }
                    }
                }
            }
        }
        if (board.mine.isNotEmpty()) {
            item(key = "mine") {
                GameRow("★  Your teams", null, board.mine) { g ->
                    GameCard(g, favs = favs, stream = board.streamFor[g.league to g.id], showLeague = true, line = lineFor(g), modifier = Modifier.rememberFocus("mine-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                }
            }
        }
        if (laterToday.isNotEmpty()) {
            item(key = "later") {
                GameRow("Later today", "${laterToday.size} games", laterToday) { g ->
                    GameCard(g, favs = favs, stream = board.streamFor[g.league to g.id], showLeague = true, line = lineFor(g), modifier = Modifier.rememberFocus("later-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                }
            }
        }
        if (comingUp.isNotEmpty()) {
            item(key = "coming") {
                GameRow("Coming up", null, comingUp) { g ->
                    GameCard(g, favs = favs, showLeague = true, line = lineFor(g), modifier = Modifier.rememberFocus("coming-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                }
            }
        }
        if (finals.isNotEmpty()) {
            item(key = "finals") {
                GameRow("Final scores", null, finals) { g ->
                    GameCard(g, favs = favs, showLeague = true, modifier = Modifier.rememberFocus("final-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                }
            }
        }
        if (!state.loading && board.live.isEmpty() && laterToday.isEmpty() && board.mine.isEmpty()) {
            item(key = "quiet") { Hint("Nothing on right now. Scores has the full schedule.") }
        }
        item(key = "credit") {
            Text(
                "Scores and game data from ESPN · updates every 15 seconds during games",
                style = MaterialTheme.typography.bodySmall,
                color = Hub.TextFaint,
                modifier = Modifier.padding(horizontal = 56.dp),
            )
        }
    }
}
