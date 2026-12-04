package com.grant.freestreaminghub.ui.sports

import androidx.activity.compose.BackHandler
import com.grant.freestreaminghub.data.MediaDataSources
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Betting
import com.grant.freestreaminghub.data.ForYou
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveFeedResult
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.SportGuess
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.Keys
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SectionTitle
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.components.hubCardGlow
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.themeCardDecor
import kotlinx.coroutines.delay
import java.time.LocalDate

/**
 * Home, across every sport.
 *
 * Top: when one of your teams is playing, its game big (the spotlight); OK plays its stream.
 * Beside it (or alone, with nothing of yours on) Multi-View and the stream count. Below: the
 * other live games (best for you first), streams without a game, the best picks, your teams,
 * what's next, and finals.
 *
 * Multi-View: the button turns on pick mode. Then OK on a live game with a ▶ stream (or a stream
 * in a sport's row) adds it to a box; the Multi-View button turns into "Watch N together", and a
 * bar fixed at the bottom shows the picks with the same button (Back jumps there from anywhere,
 * Back again takes off the last pick; the play key starts too).
 */
@Composable
fun HomeTab(viewModel: SportsViewModel, onGame: (Game) -> Unit, onPlayStream: (LiveEvent) -> Unit, onMultiView: (List<LiveEvent>) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    val log by viewModel.watchLog.collectAsStateWithLifecycle()
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    val board = rememberBoard(state, favs, showBetting)
    val focusMemory = rememberFocusMemory()
    val lineFor: (Game) -> String? = { g -> if (showBetting) lineSummary(g, state.picks[Betting.key(g)]) else null }
    val picking = state.picking
    val playable = board.allStreams.count { it.isBroadcast }

    val today = LocalDate.now()
    val hasStream: (Game) -> Boolean = { g -> board.streamFor[g.league to g.id]?.isBroadcast == true }
    val spotlight = remember(board.games, favs, log, board.streamFor) { ForYou.spotlight(board.games, favs, log, hasStream) }
    // The other live games, best for you first (the spotlight's game isn't repeated), then games
    // about to start whose stream (the pre-game show) is already on, soonest first.
    val live = remember(board.live, board.startingWithStream, board.streamFor, favs, log, spotlight) {
        (ForYou.orderLive(board.live, favs, log, hasStream) + board.startingWithStream).filter { it != spotlight?.game }
    }
    val laterToday = remember(board.games, board.startingWithStream) {
        board.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate() == today && it !in board.startingWithStream }.sortedBy { it.start }
    }
    // The next couple of days (the Schedule tab has the whole week).
    val comingUp = remember(board.games) {
        board.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate()?.let { d -> d.isAfter(today) && !d.isAfter(today.plusDays(2)) } == true }
            .sortedBy { it.start }.take(20)
    }
    val finals = remember(board.games) {
        board.games.filter { it.state == GameState.Final && it.start?.toLocalDate() == today }.sortedByDescending { it.start }
    }

    val onLiveCard: (Game) -> Unit = { g ->
        val stream = board.streamFor[g.league to g.id]
        when {
            picking -> if (stream?.isBroadcast == true) viewModel.togglePick(stream.id)
            stream?.isBroadcast == true -> onPlayStream(stream)
            else -> onGame(g)
        }
    }
    val pickNumberFor: (Game) -> Int? = { g ->
        if (picking) board.streamFor[g.league to g.id]?.takeIf { it.isBroadcast }?.let { state.picked.indexOf(it.id) } else null
    }

    val watchTogether = {
        val events = state.picked.mapNotNull { id -> board.allStreams.firstOrNull { it.id == id } }
        if (events.size >= 2) {
            viewModel.setPicking(false)
            onMultiView(events)
        }
    }
    // Pick mode's bar sits under the rows, always on screen, and the Multi-View button at the top
    // turns into the same Watch button. Back: first to the bar's Watch button from anywhere; then
    // each Back takes off the most recent pick; with none left, out of pick mode.
    val pickBarFocus = remember { FocusRequester() }
    var pickBarHasFocus by remember { mutableStateOf(false) }
    var refocusMultiView by remember { mutableStateOf(false) }
    BackHandler(enabled = picking) {
        when {
            state.picked.isEmpty() -> { refocusMultiView = pickBarHasFocus; viewModel.setPicking(false) }
            !pickBarHasFocus -> runCatching { pickBarFocus.requestFocus() }
            else -> viewModel.togglePick(state.picked.last())
        }
    }
    // Leaving pick mode from the bottom bar (it disappears): back to the Multi-View button, so the
    // focus doesn't fall to the top bar (which would switch tabs).
    val multiViewFocus = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(picking) {
        if (!picking && refocusMultiView) {
            refocusMultiView = false
            // The button may have scrolled off; bring the top back first so it can take the focus.
            listState.scrollToItem(0)
            runCatching { multiViewFocus.requestFocus() }
        }
    }
    // The 4th pick fills Multi-View: straight to Watch.
    LaunchedEffect(state.picked.size) {
        if (picking && state.picked.size >= MediaDataSources.MAX_MULTI_VIEW) runCatching { pickBarFocus.requestFocus() }
    }

    Column(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            // The remote's play key starts watching what's picked.
            if (picking && e.type == KeyEventType.KeyUp && (e.key == Key.MediaPlay || e.key == Key.MediaPlayPause) && state.picked.size >= 2) {
                watchTogether(); true
            } else false
        },
    ) {
    LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(top = 14.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item(key = "spotlight") {
            // Your team's live game, big, when one is on. Otherwise just the Multi-View button and
            // the stream count, and the rows start right below.
            Row(Modifier.padding(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Bottom) {
                spotlight?.let { pick ->
                    val g = pick.game
                    SpotlightCard(
                        pick,
                        favs = favs,
                        stream = board.streamFor[g.league to g.id],
                        pickNumber = pickNumberFor(g),
                        picking = picking,
                        modifier = Modifier.rememberFocus("spot-${g.league}-${g.id}", focusMemory),
                    ) { if (g.state == GameState.Live) onLiveCard(g) else onGame(g) }
                }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (playable >= 2 || picking) {
                        // The same button in both modes (only its label and action change), so
                        // focus stays put when pick mode turns on or off.
                        // One button, three jobs: start picking, Cancel (under 2 picked), Watch (2+).
                        val canWatch = picking && state.picked.size >= 2
                        SecondaryButton(
                            when {
                                !picking -> "⊞  Multi-View"
                                canWatch -> "▶  Watch ${state.picked.size} together"
                                else -> "Cancel"
                            },
                            {
                                when {
                                    !picking -> viewModel.setPicking(true)
                                    canWatch -> watchTogether()
                                    else -> viewModel.setPicking(false)
                                }
                            },
                            modifier = Modifier.focusRequester(multiViewFocus).rememberFocus("multiview", focusMemory),
                            primary = canWatch,
                        )
                        if (canWatch) SecondaryButton("Cancel", { viewModel.setPicking(false) })
                    }
                    if (picking) {
                        Text(
                            if (state.picked.size < 2) "Pick 2 to 4 games with a ▶ stream" else "${state.picked.size} of ${MediaDataSources.MAX_MULTI_VIEW} picked",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Hub.TextDim,
                        )
                    } else {
                        FeedStatus(state.streams, playable, Modifier.weight(1f))
                    }
                }
            }
        }
        when {
            state.loading && state.games.isEmpty() -> item(key = "loading") { Hint("Loading today's games…") }
            state.games.isEmpty() && Sports.lastFetchFailed -> item(key = "failed") { Hint("Couldn't reach the scores service. Trying again shortly.") }
        }
        // Live games in rows: your teams first, then one row per league (the league with the game
        // best for you first; within a row, live games best for you first, then ones starting
        // soon with a stream). One long row was hard to get around on a busy Saturday.
        // A league's playable streams that aren't one game (NFL RedZone) lead that league's row.
        val leagueStreams = board.otherStreams.filter { it.isBroadcast }
            .mapNotNull { e -> League.entries.firstOrNull { it.matches(e.category) }?.let { it to e } }
            .groupBy({ it.first }, { it.second })
        val liveRows = run {
            val mineLive = live.filter { it.involves(favs) }
            val byLeague = live.filterNot { it.involves(favs) }.groupBy { it.league }
            buildList {
                if (mineLive.isNotEmpty()) add(Triple("Your teams", mineLive, emptyList<LiveEvent>()))
                byLeague.forEach { (l, gs) -> add(Triple(l.label, gs, leagueStreams[l].orEmpty())) }
                // RedZone on before any NFL game is live elsewhere on Home still gets its league row.
                leagueStreams.filterKeys { it !in byLeague }.forEach { (l, s) -> add(Triple(l.label, emptyList<Game>(), s)) }
            }
        }
        liveRows.forEachIndexed { rowIndex, (title, games, streams) ->
            item(key = "live-$title") {
                val liveCount = games.count { it.state == GameState.Live }
                val soon = games.size - liveCount
                val subtitle = when {
                    else -> listOfNotNull(
                        liveCount.takeIf { it > 0 }?.let { "$it live" },
                        soon.takeIf { it > 0 }?.let { "$it starting soon" },
                        streams.size.takeIf { it > 0 }?.let { if (it == 1) "1 stream" else "$it streams" },
                    ).joinToString(" · ")
                }
                GameRow(
                    if (rowIndex == 0 && title == "Your teams") "Your teams · live" else title,
                    subtitle,
                    games,
                    streams = streams,
                    streamCard = { e ->
                        StreamCard(e, pickNumber = if (picking) state.picked.indexOf(e.id) else null, modifier = Modifier.rememberFocus("o-${e.id}", focusMemory)) {
                            if (picking) viewModel.togglePick(e.id) else onPlayStream(e)
                        }
                    },
                ) { g ->
                    GameCard(
                        g,
                        favs = favs,
                        stream = board.streamFor[g.league to g.id],
                        pickNumber = pickNumberFor(g),
                        picking = picking,
                        // A league row's title already says the league.
                        showLeague = title == "Your teams",
                        modifier = Modifier.rememberFocus("live-${g.league}-${g.id}", focusMemory),
                    ) { onLiveCard(g) }
                }
            }
        }
        // Playable feed streams that didn't match a game. Unmatched placeholders (no link yet)
        // stay hidden: there's nothing to play, and Refresh re-checks the list.
        // One row per sport ("Soccer", "Golf", "Darts"), the busiest first; catch-all
        // categories the sport couldn't be worked out for come last as "Other live streams".
        val bySport = board.otherStreams.filter { it.isBroadcast }
            .filter { e -> League.entries.none { it.matches(e.category) } }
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
                    SectionTitle("Top picks", Modifier.padding(start = 56.dp), subtitle = "Where experts, bettors and models agree")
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
    if (picking) {
        PickBar(
            picked = state.picked.mapNotNull { id -> board.allStreams.firstOrNull { it.id == id } },
            gameFor = { e -> board.streamFor.entries.firstOrNull { it.value?.id == e.id }?.key?.let { k -> board.games.firstOrNull { it.league == k.first && it.id == k.second } } },
            focus = pickBarFocus,
            onFocusChanged = { pickBarHasFocus = it },
            onWatch = watchTogether,
            onCancel = { refocusMultiView = true; viewModel.setPicking(false) },
        )
    }
    }
}

private val SpotlightHeight = 208.dp

/**
 * The spotlight: one game, big, with why it's here ("Your team", "Close game · 4th quarter",
 * "For you · NFL is what you watch most"). A faint wash of each team's color from its side.
 */
@Composable
private fun SpotlightCard(
    pick: ForYou.Pick,
    favs: Set<String>,
    stream: LiveEvent?,
    pickNumber: Int?,
    picking: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val g = pick.game
    val shape = RoundedCornerShape(Hub.CardRadius + 4.dp)
    val picked = pickNumber != null && pickNumber >= 0
    val dimmed = picking && (stream?.isBroadcast != true || stream.webPage)
    val awayTint = Hub.teamMark(g.away.color, g.away.altColor)
    val homeTint = Hub.teamMark(g.home.color, g.home.altColor)
    Card(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.size(width = 560.dp, height = SpotlightHeight).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.025f),
        border = CardDefaults.border(
            border = if (picked) Border(BorderStroke(3.dp, Hub.Red), shape = shape) else Border.None,
            focusedBorder = Border(BorderStroke(3.dp, if (picked) Hub.Red else Hub.Focus), shape = shape),
        ),
        glow = hubCardGlow(),
        colors = CardDefaults.colors(containerColor = Hub.Surface),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(Brush.horizontalGradient(0f to awayTint.copy(alpha = 0.14f), 0.4f to Color.Transparent))
                    drawRect(Brush.horizontalGradient(0.6f to Color.Transparent, 1f to homeTint.copy(alpha = 0.10f)))
                }
                .themeCardDecor(),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // (The "why it's here" tag, "Close game · 3rd period", was removed: Grant found it confusing.)
                    when (g.state) {
                        GameState.Live -> LivePill(g.detail.ifBlank { "Live" })
                        GameState.Final -> Badge(finalLabel(g), color = Hub.SurfaceHigh, textColor = Hub.TextDim)
                        GameState.Upcoming -> Badge(startLabel(g), color = Hub.SurfaceHigh, textColor = Hub.Text)
                    }
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    when {
                        picked -> Badge("✓ Box ${pickNumber!! + 1}", color = Hub.Red, textColor = Color.White)
                        stream?.isBroadcast == true -> Badge("▶ Stream", color = Hub.Text, textColor = Hub.Ink)
                        else -> Text(g.league.label, style = MaterialTheme.typography.labelMedium, color = Hub.TextDim)
                    }
                }
                Spacer(Modifier.weight(1f))
                val showScores = g.state != GameState.Upcoming
                val a = g.away.score?.toIntOrNull()
                val h = g.home.score?.toIntOrNull()
                val ball = g.situation?.possessionTeamId?.takeIf { g.state == GameState.Live }
                TeamScoreLine(g.away, if (showScores) (g.away.score ?: "0") else null, leading = a == null || h == null || a >= h, big = true, hero = true, fav = g.away.name in favs, dim = dimmed, hasBall = ball == g.away.id)
                Spacer(Modifier.height(8.dp))
                TeamScoreLine(g.home, if (showScores) (g.home.score ?: "0") else null, leading = a == null || h == null || h >= a, big = true, hero = true, fav = g.home.name in favs, dim = dimmed, hasBall = ball == g.home.id)
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    g.situation?.takeIf { g.state == GameState.Live && it.outs != null }?.let { s ->
                        MiniDiamond(s, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    val about = listOfNotNull(situationLine(g), g.broadcasts.firstOrNull()).joinToString("  ·  ")
                    Text(about, style = MaterialTheme.typography.labelMedium, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(
                        when {
                            dimmed -> "No live stream for this game"
                            picked -> "${Keys.OK} to remove"
                            pickNumber != null -> "${Keys.OK} to add"
                            stream?.isBroadcast == true && g.state == GameState.Live -> "${Keys.OK} to watch"
                            else -> "${Keys.OK} for the game"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Hub.TextFaint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * "12 streams live · updated 3 min ago": one quiet line beside Multi-View. The list refreshes by
 * itself (the TV re-reads it every 2 minutes), so there's no refresh button any more.
 */
@Composable
private fun FeedStatus(result: LiveFeedResult?, playable: Int, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val text = when (result) {
        null -> "Loading streams…"
        LiveFeedResult.NotConfigured -> return
        is LiveFeedResult.Failed -> "Streams unavailable right now"
        is LiveFeedResult.Loaded -> {
            val updated = LiveSportsFeedRepository.listUpdatedAt.takeIf { it > 0 } ?: LiveSportsFeedRepository.lastFetchedAt
            val mins = ((now - updated) / 60_000).coerceAtLeast(0)
            val age = when {
                updated <= 0 -> null
                mins < 1 -> "updated just now"
                mins < 120 -> "updated $mins min ago"
                else -> "updated ${mins / 60} h ago"
            }
            listOfNotNull(
                when (playable) { 0 -> "No streams live yet"; 1 -> "1 stream live"; else -> "$playable streams live" },
                age,
            ).joinToString("  ·  ")
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (playable > 0) {
            Box(Modifier.size(7.dp).background(Hub.Red, CircleShape))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Multi-View pick mode's bar, fixed under the rows: what's picked so far (box 1, 2, …), Watch and
 * Cancel. Back from anywhere on Home jumps here, Back here takes off the last pick; the 4th pick
 * jumps here by itself.
 */
@Composable
private fun PickBar(
    picked: List<LiveEvent>,
    gameFor: (LiveEvent) -> Game?,
    focus: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onWatch: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Hub.Surface)
            .drawBehind { drawRect(Hub.Line, size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx())) }
            .padding(horizontal = 56.dp, vertical = 14.dp)
            .onFocusChanged { onFocusChanged(it.hasFocus) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Multi-View", style = MaterialTheme.typography.titleMedium, color = Hub.Text)
        if (picked.isEmpty()) {
            Text("Pick 2 to 4 games with a ▶ stream  ·  Back leaves", style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim, modifier = Modifier.weight(1f))
        } else {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                picked.forEachIndexed { i, e ->
                    val g = gameFor(e)
                    val label = g?.let { "${it.away.abbr} @ ${it.home.abbr}" } ?: e.title
                    Badge("${i + 1}  $label", color = Hub.SurfaceHigh, textColor = Hub.Text)
                }
                Text(
                    if (picked.size < 2) "Pick one more  ·  Back removes the last pick" else "Back removes the last pick",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hub.TextDim,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
        // The first button never changes identity (only its label and job), so when Back takes a
        // pick off and Watch turns into Cancel, the focus stays on it instead of jumping away.
        val canWatch = picked.size >= 2
        SecondaryButton(
            if (canWatch) "▶  Watch ${picked.size} together" else "Cancel",
            if (canWatch) onWatch else onCancel,
            Modifier.focusRequester(focus),
            primary = canWatch,
        )
        if (canWatch) SecondaryButton("Cancel", onCancel)
    }
}
