package com.grant.freestreaminghub.ui.sports

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Betting
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveFeedResult
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.SportGuess
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SectionTitle
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay
import java.time.LocalDate

/**
 * Home, across every sport: the stream list's status and Multi-View, what's on now (OK plays a
 * game's stream, or opens the game when it has none), the best picks, your teams, what's next,
 * and how today's finished games ended.
 *
 * Multi-View: the button turns on pick mode. Then OK on a live game with a ▶ stream (or a stream
 * in "More live streams") adds it to a box; "Watch N together" starts. Back leaves pick mode.
 */
@Composable
fun HomeTab(viewModel: SportsViewModel, onGame: (Game) -> Unit, onPlayStream: (LiveEvent) -> Unit, onMultiView: (List<LiveEvent>) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    val board = rememberBoard(state, favs, showBetting)
    val focusMemory = rememberFocusMemory()
    val lineFor: (Game) -> String? = { g -> if (showBetting) lineSummary(g, state.picks[Betting.key(g)]) else null }
    val picking = state.picking
    val playable = board.allStreams.count { it.isBroadcast }

    BackHandler(enabled = picking) { viewModel.setPicking(false) }

    val today = LocalDate.now()
    val laterToday = remember(board.games) {
        board.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate() == today }.sortedBy { it.start }
    }
    // The next couple of days (the Schedule tab has the whole week).
    val comingUp = remember(board.games) {
        board.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate()?.let { d -> d.isAfter(today) && !d.isAfter(today.plusDays(2)) } == true }
            .sortedBy { it.start }.take(20)
    }
    val finals = remember(board.games) {
        board.games.filter { it.state == GameState.Final && it.start?.toLocalDate() == today }.sortedByDescending { it.start }
    }
    // Live games with a playable stream first, so they're the first cards in the row.
    val live = remember(board.live, board.streamFor) {
        board.live.sortedByDescending { board.streamFor[it.league to it.id]?.isBroadcast == true }
    }

    val onLiveCard: (Game) -> Unit = { g ->
        val stream = board.streamFor[g.league to g.id]
        when {
            picking -> if (stream?.isBroadcast == true) viewModel.togglePick(stream.id)
            stream?.isBroadcast == true -> onPlayStream(stream)
            else -> onGame(g)
        }
    }

    LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item(key = "status") {
            Column(Modifier.padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FeedStatus(state.streams, playable, board.allStreams.size)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!picking && state.streams != LiveFeedResult.NotConfigured) {
                        SecondaryButton(if (state.streamsChecking) "Checking…" else "↻  Refresh streams", { viewModel.refreshStreams() })
                    }
                    if (playable >= 2 || picking) MultiViewBar(
                        picking = picking,
                        pickedCount = state.picked.size,
                        onStart = { viewModel.setPicking(true) },
                        onCancel = { viewModel.setPicking(false) },
                        onWatch = {
                            val events = state.picked.mapNotNull { id -> board.allStreams.firstOrNull { it.id == id } }
                            viewModel.setPicking(false)
                            onMultiView(events)
                        },
                    )
                }
            }
        }
        when {
            state.loading && state.games.isEmpty() -> item(key = "loading") { Hint("Loading today's games…") }
            state.games.isEmpty() && Sports.lastFetchFailed -> item(key = "failed") { Hint("Couldn't reach the scores service. Trying again shortly.") }
        }
        if (live.isNotEmpty()) {
            item(key = "live") {
                val subtitle = if (picking) "OK adds a game with a ▶ stream to Multi-View" else "${live.size} on now · OK to watch when there's a ▶ stream"
                GameRow("Live now", subtitle, live) { g ->
                    val stream = board.streamFor[g.league to g.id]
                    GameCard(
                        g,
                        big = true,
                        favs = favs,
                        stream = stream,
                        pickNumber = if (picking) stream?.takeIf { it.isBroadcast }?.let { state.picked.indexOf(it.id) } else null,
                        picking = picking,
                        showLeague = true,
                        modifier = Modifier.rememberFocus("live-${g.league}-${g.id}", focusMemory),
                    ) { onLiveCard(g) }
                }
            }
        }
        // Playable feed streams that didn't match a game. Unmatched placeholders (no link yet)
        // stay hidden: there's nothing to play, and Refresh streams re-checks the list.
        // One row per sport ("Soccer", "Golf", "Darts"), the busiest first; catch-all
        // categories the sport couldn't be worked out for come last as "Other live streams".
        val bySport = board.otherStreams.filter { it.isBroadcast }
            .groupBy { if (SportGuess.isGeneric(it.category)) "" else it.category }
            .toList()
            .sortedWith(compareBy<Pair<String, List<LiveEvent>>>({ it.first.isEmpty() }, { -it.second.size }))
        bySport.forEach { (sport, streams) ->
            item(key = "other-$sport") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionTitle(
                        sport.ifEmpty { "Other live streams" },
                        Modifier.padding(start = 56.dp),
                        subtitle = "${streams.size} live " + if (streams.size == 1) "stream" else "streams",
                    )
                    LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        items(streams, key = { it.id }) { e ->
                            StreamCard(e, pickNumber = if (picking) state.picked.indexOf(e.id) else null, modifier = Modifier.rememberFocus("o-${e.id}", focusMemory)) {
                                if (picking) viewModel.togglePick(e.id) else onPlayStream(e)
                            }
                        }
                    }
                }
            }
        }
        if (picking) return@LazyColumn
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
                    GameCard(g, favs = favs, stream = board.streamFor[g.league to g.id], showLeague = true, line = lineFor(g), modifier = Modifier.rememberFocus("mine-${g.league}-${g.id}", focusMemory)) {
                        if (g.state == GameState.Live) onLiveCard(g) else onGame(g)
                    }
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
                GameRow("Coming up", "The Schedule tab has the whole week", comingUp) { g ->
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
            item(key = "quiet") { Hint("Nothing on right now. Schedule has the week ahead.") }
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

/**
 * "Stream list updated 9:11 AM (2 min ago) · 6 of 10 playable": when your PC last uploaded the
 * list, so you can see a sync from the phone or the PC has landed. Falls back to when the TV
 * last checked, if the update time isn't known.
 */
@Composable
private fun FeedStatus(result: LiveFeedResult?, playable: Int, total: Int) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val text = when (result) {
        null -> "Loading the stream list…"
        LiveFeedResult.NotConfigured -> "No stream list set up (SPORTS_STREAM_FEED_URL)."
        is LiveFeedResult.Failed -> "Stream list: ${result.message}"
        is LiveFeedResult.Loaded -> {
            val updated = LiveSportsFeedRepository.listUpdatedAt
            val checked = LiveSportsFeedRepository.lastFetchedAt
            fun ago(at: Long) = ((now - at) / 60_000).coerceAtLeast(0).let { if (it < 1) "just now" else if (it < 120) "$it min ago" else "${it / 60} h ago" }
            listOfNotNull(
                when {
                    updated > 0 -> "Stream list updated " + java.time.Instant.ofEpochMilli(updated).atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a")) + " (" + ago(updated) + ")"
                    checked > 0 -> "Stream list checked " + ago(checked)
                    else -> null
                },
                "$playable of $total playable",
            ).joinToString("  ·  ")
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (playable > 0) {
            LivePill(if (playable == 1) "1 STREAM" else "$playable STREAMS")
            Spacer(Modifier.width(14.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim)
    }
}
