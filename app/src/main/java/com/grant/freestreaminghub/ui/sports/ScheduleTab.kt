package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.BorderStroke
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
 * league, teams, channel). League chips narrow it to one sport. Today stays live (scores and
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
        (0..6L).map { i ->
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

/** One game on one line: time (or LIVE / FINAL), league, away at home, channel, stream. */
@Composable
private fun ScheduleRow(g: Game, favs: Set<String>, stream: LiveEvent?, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier
            .padding(horizontal = 56.dp)
            .fillMaxWidth()
            .height(64.dp)
            .onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Hub.Surface.copy(alpha = 0.85f), focusedContainerColor = Hub.SurfaceHigh),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Hub.Text), shape = shape)),
    ) {
        Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(150.dp)) {
                when (g.state) {
                    GameState.Live -> LivePill(g.detail.ifBlank { "LIVE" }.uppercase())
                    GameState.Final -> Text(g.detail.ifBlank { "Final" }, style = MaterialTheme.typography.titleSmall, color = Hub.TextFaint, maxLines = 1)
                    GameState.Upcoming -> Text(g.start?.format(TimeOnly) ?: "TBD", style = MaterialTheme.typography.titleMedium, color = Hub.Cyan, maxLines = 1)
                }
            }
            Text(g.league.label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(150.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                val scores = g.state != GameState.Upcoming
                TeamBit(g.away, if (scores) g.away.score else null, g.away.name in favs)
                Text("  at  ", style = MaterialTheme.typography.bodyMedium, color = Hub.TextFaint)
                TeamBit(g.home, if (scores) g.home.score else null, g.home.name in favs)
            }
            Text(
                g.broadcasts.take(2).joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
                color = Hub.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(220.dp),
            )
            Row(Modifier.width(110.dp), horizontalArrangement = Arrangement.End) {
                if (stream?.isBroadcast == true) Badge("▶ STREAM", color = Hub.Text, textColor = Hub.Ink)
            }
        }
    }
}

@Composable
private fun TeamBit(team: Team, score: String?, fav: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TeamLogo(team, 34.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            listOfNotNull(team.rank?.let { "#$it" }, team.shortName.ifBlank { team.name }).joinToString(" ") + if (fav) " ★" else "",
            style = MaterialTheme.typography.titleMedium,
            color = if (fav) Hub.Gold else Hub.Text,
            maxLines = 1,
        )
        if (score != null) {
            Spacer(Modifier.width(10.dp))
            Text(score, style = MaterialTheme.typography.titleMedium, color = Hub.Text)
        }
    }
}
