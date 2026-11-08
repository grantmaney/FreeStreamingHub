package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Betting
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.ui.components.FocusMemory
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Scores and schedules: pick a league and a day. Today shows the live board (live first, then
 * later, then finals); other days show that day's schedule or results. College football splits
 * into Top 25 and the rest of FBS.
 */
@Composable
fun ScoresTab(viewModel: SportsViewModel, onGame: (Game) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    val board = rememberBoard(state, favs, showBetting, state.league)
    val focusMemory = rememberFocusMemory()
    val today = LocalDate.now()
    val lineFor: (Game) -> String? = { g -> if (showBetting) lineSummary(g, state.picks[Betting.key(g)]) else null }

    // Another day: its games, by league. Today: the live board's rows.
    val dayGames = state.dayGames
    val rows: List<Pair<String, List<Game>>> = remember(state.day, dayGames, board.byLeague, state.league) {
        val source = if (state.day == null) board.byLeague
        else dayGames.orEmpty().filter { state.league == null || it.league == state.league }
            .groupBy { it.league }.toList().sortedBy { it.first.ordinal }.map { (l, list) -> l to list.sortedWith(cardOrder) }
        source.flatMap { (league, list) ->
            if ((league == League.CFB || league == League.CBB) && state.league == league) {
                val (top25, rest) = list.partition { g -> g.teams.any { it.rank != null } }
                listOf("Top 25" to top25, (if (league == League.CFB) "FBS" else "Division I") to rest).filter { it.second.isNotEmpty() }
            } else {
                listOf(league.label to list)
            }
        }
    }

    LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item(key = "filters") {
            Column(Modifier.padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LeagueChips(state.league, viewModel::setLeague, focusMemory)
                    Spacer(Modifier.weight(1f))
                    if (state.day == null) UpdatedAgo(Sports.liveUpdatedAt.takeIf { it > 0 } ?: state.updatedAt)
                }
                DateStrip(state.day ?: today, viewModel::setDay, focusMemory)
            }
        }
        when {
            state.day != null && dayGames == null -> item(key = "loading") { Hint("Loading ${state.day!!.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))}…") }
            state.day == null && state.loading && state.games.isEmpty() -> item(key = "loading") { Hint("Loading scores…") }
            rows.isEmpty() -> item(key = "empty") {
                Hint("No ${state.league?.label?.plus(" ") ?: ""}games ${if (state.day == null) "today or tomorrow" else "on " + state.day!!.format(DateTimeFormatter.ofPattern("EEEE, MMM d"))}.")
            }
        }
        rows.forEach { (title, list) ->
            item(key = "row-$title") {
                GameRow(title, leagueSummary(list, today), list) { g ->
                    GameCard(
                        g,
                        favs = favs,
                        stream = board.streamFor[g.league to g.id],
                        line = lineFor(g),
                        modifier = Modifier.rememberFocus("score-${g.league}-${g.id}", focusMemory),
                    ) { onGame(g) }
                }
            }
        }
    }
}

/** "All sports", NFL, MLB, … The selected one is filled; coming back up lands on it. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LeagueChips(selected: League?, onSelect: (League?) -> Unit, focusMemory: FocusMemory, leagues: List<League> = League.entries) {
    LazyRow(modifier = Modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp)) {
        val chips = listOf<League?>(null) + leagues
        items(chips.size) { i ->
            val l = chips[i]
            HubChip(l?.label ?: "All sports", selected == l, { onSelect(l) }, Modifier.rememberFocus("chip-$i", focusMemory))
        }
    }
}

/** Yesterday through six days ahead. */
@Composable
private fun DateStrip(selected: LocalDate, onSelect: (LocalDate?) -> Unit, focusMemory: FocusMemory) {
    val today = LocalDate.now()
    val days = (-1..6).map { today.plusDays(it.toLong()) }
    LazyRow(modifier = Modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp)) {
        items(days.size) { i ->
            val d = days[i]
            val label = when (d) {
                today -> "Today"
                today.minusDays(1) -> "Yesterday"
                today.plusDays(1) -> "Tomorrow"
                else -> d.format(DateTimeFormatter.ofPattern("EEE MMM d"))
            }
            HubChip(label, d == selected, { onSelect(if (d == today) null else d) }, Modifier.rememberFocus("day-$i", focusMemory))
        }
    }
}

/** The app's filter chip: white when selected or focused. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HubChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        colors = FilterChipDefaults.colors(
            // Light themes (Stardew) fill chips with parchment so the sky doesn't show through.
            containerColor = if (Hub.IsLight) Hub.Surface else androidx.compose.ui.graphics.Color.Transparent,
            selectedContainerColor = Hub.Text.copy(alpha = 0.85f),
            selectedContentColor = Hub.Ink,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
            focusedSelectedContainerColor = Hub.Text,
            focusedSelectedContentColor = Hub.Ink,
        ),
        modifier = modifier,
    ) { Text(label, style = MaterialTheme.typography.labelLarge) }
}
