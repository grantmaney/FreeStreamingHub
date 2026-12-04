package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.BorderStroke
import com.grant.freestreaminghub.ui.components.FocusMemory
import com.grant.freestreaminghub.data.League
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.Team
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val TimeOnly = DateTimeFormatter.ofPattern("h:mm a")
private val MonthDay = DateTimeFormatter.ofPattern("MMM d")

/**
 * The schedule: today's games, then each day of the coming week, one line per game (time,
 * league, teams, channel), and yesterday's results last. (This took over the
 * Scores tab's date strip when that tab was removed, 2026-12-03: Home has today's scores.) League chips narrow it to one sport. Today stays live (scores and
 * status update as games go); later days load one at a time. OK opens the game.
 */
@Composable
fun ScheduleTab(viewModel: SportsViewModel, onGame: (Game) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    val board = rememberBoard(state, favs, showBetting)
    val focusMemory = rememberFocusMemory()
    LaunchedEffect(Unit) { viewModel.loadWeek() }

    val today = LocalDate.now()
    val days: List<Pair<LocalDate, List<Game>?>> = remember(board.games, state.week, state.league) {
        ((0..6L) + -1L).map { i ->
            val d = today.plusDays(i)
            // Today from the live board (it refreshes); later days from the week's loads.
            val list = if (i == 0L) board.games.filter { it.start?.toLocalDate() == today } else state.week[d]
            d to list?.filter { state.league == null || it.league == state.league }
                ?.sortedWith(compareBy<Game>({ it.start }, { it.league.ordinal }))
        }
    }

    LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "filters") {
            Column(Modifier.padding(horizontal = 56.dp).padding(bottom = 6.dp)) {
                LeagueChips(state.league, viewModel::setLeague, focusMemory)
            }
        }
        days.forEach { (day, games) ->
            item(key = "day-$day") {
                val name = when (day) {
                    today -> "Today"
                    today.minusDays(1) -> "Yesterday"
                    today.plusDays(1) -> "Tomorrow"
                    else -> day.format(DateTimeFormatter.ofPattern("EEEE"))
                }
                Row(Modifier.padding(start = 56.dp, end = 56.dp, top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
                    Text(name, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.width(14.dp))
                    Text(
                        listOfNotNull(day.format(MonthDay), games?.let { "${it.size} games" }).joinToString("  ·  "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Hub.TextDim,
                    )
                }
            }
            when {
                games == null -> item(key = "loading-$day") { Hint("Loading…") }
                games.isEmpty() -> item(key = "empty-$day") { Hint("No ${state.league?.label?.plus(" ") ?: ""}games.") }
                else -> games.forEach { g ->
                    item(key = "g-${g.league}-${g.id}") {
                        ScheduleRow(g, favs, board.streamFor[g.league to g.id], Modifier.rememberFocus("s-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                    }
                }
            }
        }
        item(key = "credit") {
            Text(
                "Schedules from ESPN · times are this TV's time zone",
                style = MaterialTheme.typography.bodySmall,
                color = Hub.TextFaint,
                modifier = Modifier.padding(horizontal = 56.dp, vertical = 16.dp),
            )
        }
    }
}

/**
 * One game on one line, in fixed columns so names, scores and channels always line up:
 * status | league | away + score | at | home + score | channel | stream. Rows are flat (no card)
 * until focused; long names cut off with "…" instead of wrapping into the next column.
 */
@Composable
private fun ScheduleRow(g: Game, favs: Set<String>, stream: LiveEvent?, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier
            .padding(horizontal = 40.dp)
            .fillMaxWidth()
            .height(60.dp)
            .onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Hub.SurfaceHigh),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Hub.Focus), shape = shape)),
    ) {
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(124.dp)) {
                when (g.state) {
                    GameState.Live -> LivePill(g.detail.ifBlank { "Live" })
                    GameState.Final -> Text(finalLabel(g), style = MaterialTheme.typography.titleSmall, color = Hub.TextFaint, maxLines = 1)
                    GameState.Upcoming -> Text(g.start?.format(TimeOnly) ?: "TBD", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = Hub.Text, maxLines = 1)
                }
            }
            Text(g.league.label, style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(124.dp))
            val scores = g.state != GameState.Upcoming
            val a = g.away.score?.toIntOrNull()
            val h = g.home.score?.toIntOrNull()
            // After the final whistle the losing side dims; during play both stay bright.
            fun dim(mine: Int?, other: Int?) = g.state == GameState.Final && mine != null && other != null && mine < other
            TeamBit(g.away, if (scores) g.away.score else null, g.away.name in favs, dim(a, h), Modifier.weight(1f))
            Text("at", style = MaterialTheme.typography.bodyMedium, color = Hub.TextFaint, modifier = Modifier.width(36.dp), textAlign = TextAlign.Center)
            TeamBit(g.home, if (scores) g.home.score else null, g.home.name in favs, dim(h, a), Modifier.weight(1f))
            Text(
                g.broadcasts.take(2).joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
                color = Hub.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp).width(170.dp),
            )
            Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterEnd) {
                if (stream?.isBroadcast == true) Badge("▶ Stream", color = Hub.Text, textColor = Hub.Ink)
            }
        }
    }
}

/** Logo, name (cut off with "…" if long), star for a followed team, and the score in its own column. */
@Composable
private fun TeamBit(team: Team, score: String?, fav: Boolean, dim: Boolean, modifier: Modifier) {
    val color = if (dim) Hub.TextFaint else Hub.Text
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TeamLogo(team, 34.dp)
        Spacer(Modifier.width(12.dp))
        // Name and star share the flexible space; the score keeps its own column at the end.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(team.rank?.let { "#$it" }, team.shortName.ifBlank { team.name }).joinToString(" "),
                style = MaterialTheme.typography.titleMedium,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (fav) Text("  ★", style = MaterialTheme.typography.titleSmall, color = Hub.Gold)
        }
        if (score != null) {
            Text(
                score,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold, fontFeatureSettings = "tnum"),
                color = color,
                textAlign = TextAlign.End,
                modifier = Modifier.width(48.dp),
            )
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

/** The app's filter chip: white when selected or focused. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun HubChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        colors = FilterChipDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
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
