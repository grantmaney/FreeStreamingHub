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
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveFeedResult
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.ui.components.SectionTitle
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay

/**
 * Everything you can watch right now. Games with a working stream play straight from here (OK);
 * games whose stream isn't up yet and leftover streams follow. Multi-View picks 2–4 of them.
 */
@Composable
fun WatchTab(viewModel: SportsViewModel, onGame: (Game) -> Unit, onPlayStream: (LiveEvent) -> Unit, onMultiView: (List<LiveEvent>) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    val board = rememberBoard(state, favs, showBetting)
    val focusMemory = rememberFocusMemory()

    // Games with a playable stream (live first), and ones whose stream isn't up yet.
    val watchable = remember(board.games, board.streamFor) {
        board.games.filter { board.streamFor[it.league to it.id]?.isBroadcast == true }.sortedWith(cardOrder)
    }
    val waiting = remember(board.games, board.streamFor) {
        board.games.filter { g -> board.streamFor[g.league to g.id]?.let { !it.isBroadcast } == true }.sortedWith(cardOrder)
    }
    val playable = board.allStreams.count { it.isBroadcast }

    BackHandler(enabled = state.picking) { viewModel.setPicking(false) }

    val onCard: (Game) -> Unit = { g ->
        val stream = board.streamFor[g.league to g.id]
        when {
            state.picking -> if (stream?.isBroadcast == true) viewModel.togglePick(stream.id)
            stream?.isBroadcast == true -> onPlayStream(stream)
            else -> onGame(g)
        }
    }
    val pickNumber: (Game) -> Int? = { g ->
        if (!state.picking) null else board.streamFor[g.league to g.id]?.takeIf { it.isBroadcast }?.let { state.picked.indexOf(it.id) }
    }

    LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item(key = "status") {
            Column(Modifier.padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FeedStatus(state.streams, playable, board.allStreams.size)
                if (playable >= 2) {
                    MultiViewBar(
                        picking = state.picking,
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
        if (watchable.isNotEmpty()) {
            item(key = "watchable") {
                GameRow("Live streams", "OK to watch · the game page has stats and lines", watchable) { g ->
                    GameCard(
                        g,
                        big = g.state == GameState.Live,
                        favs = favs,
                        stream = board.streamFor[g.league to g.id],
                        pickNumber = pickNumber(g),
                        picking = state.picking,
                        showLeague = true,
                        modifier = Modifier.rememberFocus("w-${g.league}-${g.id}", focusMemory),
                    ) { onCard(g) }
                }
            }
        } else if (state.streams is LiveFeedResult.Loaded) {
            item(key = "none") { Hint("No live streams right now. They appear here as games start.") }
        }
        if (waiting.isNotEmpty() && !state.picking) {
            item(key = "waiting") {
                GameRow("Stream not up yet", "Listed, but the link isn't playable yet · checks again every few minutes", waiting) { g ->
                    GameCard(g, favs = favs, showLeague = true, modifier = Modifier.rememberFocus("wait-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                }
            }
        }
        if (board.otherStreams.isNotEmpty()) {
            item(key = "other") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionTitle("Other streams", Modifier.padding(start = 56.dp), subtitle = "In your list but not matched to a game")
                    LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        items(board.otherStreams, key = { it.id }) { e ->
                            StreamCard(e, pickNumber = if (state.picking) state.picked.indexOf(e.id) else null, modifier = Modifier.rememberFocus("o-${e.id}", focusMemory)) {
                                when {
                                    !e.isBroadcast -> if (!state.picking) viewModel.refreshStreams()
                                    state.picking -> viewModel.togglePick(e.id)
                                    else -> onPlayStream(e)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Stream list updated 12 min ago · 6 of 10 playable" (or why there's no list). */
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
            val at = LiveSportsFeedRepository.lastFetchedAt
            val mins = if (at > 0) ((now - at) / 60_000).coerceAtLeast(0) else null
            listOfNotNull(
                mins?.let { if (it < 1) "Stream list checked just now" else "Stream list checked $it min ago" },
                "$playable of $total playable",
            ).joinToString("  ·  ")
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (playable > 0) {
            LivePill("$playable STREAMS")
            Spacer(Modifier.width(14.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim)
    }
}
