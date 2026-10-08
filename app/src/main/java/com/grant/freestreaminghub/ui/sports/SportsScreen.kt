package com.grant.freestreaminghub.ui.sports

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveFeedResult
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.MediaDataSources
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.Team
import com.grant.freestreaminghub.data.findStream
import com.grant.freestreaminghub.data.Betting
import com.grant.freestreaminghub.data.GamePicks
import kotlinx.coroutines.flow.map
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.HubBackground
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SectionTitle
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.components.hubCardGlow
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.Manrope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class SportsUiState(
    val league: League? = null,
    val games: List<Game> = emptyList(),
    val loading: Boolean = true,
    val updatedAt: Long = 0,
    /** Live streams from SPORTS_STREAM_FEED_URL; null until the first fetch finishes. */
    val streams: LiveFeedResult? = null,
    /** Multi-View pick mode: OK on a card with a live stream adds it to [picked] instead of opening it. */
    val picking: Boolean = false,
    /** Stream ids picked for Multi-View, in the order they were picked (that's their box order). */
    val picked: List<String> = emptyList(),
    /** Lines and picks per game (Betting.key), for upcoming and live games. */
    val picks: Map<String, GamePicks> = emptyMap(),
    /** True once the first picks fetch has finished (until then the Top picks row shows placeholders). */
    val picksLoaded: Boolean = false,
)

class SportsViewModel : ViewModel() {
    private val _state = MutableStateFlow(SportsUiState())
    val state: StateFlow<SportsUiState> = _state.asStateFlow()

    /**
     * Keeps scores and streams fresh while the page is on screen. The page runs this with
     * repeatOnLifecycle, so nothing is fetched while you're on a game page, watching a stream,
     * or out of the app; coming back refreshes right away.
     */
    suspend fun keepFresh(): Unit = coroutineScope {
        // Scores: ask every 15 s while something is live, every minute otherwise. Sports caches
        // each league separately, so a quiet league isn't downloaded again that often anyway.
        launch {
            while (true) {
                refresh()
                delay(if (_state.value.games.any { it.state == GameState.Live }) 15_000 else 60_000)
            }
        }
        // The stream feed changes less often: every 5 minutes, in its own loop so a slow feed
        // never holds up the scores.
        launch {
            while (true) {
                loadStreams(force = _state.value.streams != null)
                if (_state.value.streams is LiveFeedResult.NotConfigured) break
                delay(5 * 60_000)
            }
        }
        // Lines and picks for games that haven't finished, in the next day and a half. Lines are
        // cached a minute and pick pages 20, so this mostly reads from memory.
        launch {
            // Start the moment the first scores arrive, not on a timer.
            state.first { !it.loading }
            while (true) {
                // Football: every unplayed game on this week's board (ESPN lists the week, Tue-Mon).
                // Other sports: the next day and a half.
                val soon = ZonedDateTime.now().plusHours(36)
                val games = _state.value.games.filter { it.state != GameState.Final && (it.league.weekly || it.start == null || it.start.isBefore(soon)) }
                if (games.isNotEmpty() && showBetting.value) {
                    val picks = runCatching { Betting.forGames(games) }.getOrNull()
                    _state.update { it.copy(picks = picks ?: it.picks, picksLoaded = true) }
                } else {
                    _state.update { it.copy(picksLoaded = true) }
                }
                delay(120_000)
            }
        }
    }

    /** Settings → Betting lines & picks. */
    val showBetting: StateFlow<Boolean> = HubApp.settings.playback.map { it.showBetting }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Teams you follow: their games get a row of their own near the top, and a star. */
    val favorites: StateFlow<Set<String>> = HubApp.settings.favoriteTeams
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun setLeague(league: League?) {
        _state.update { it.copy(league = league) }
    }

    private suspend fun refresh() {
        val games = Sports.games()
        // "Updated Xs ago" only moves forward when the fetch actually worked.
        _state.update { it.copy(games = games, loading = false, updatedAt = if (Sports.lastFetchFailed) it.updatedAt else System.currentTimeMillis()) }
    }

    private suspend fun loadStreams(force: Boolean) {
        val result = LiveSportsFeedRepository.events(force = force)
        val liveIds = (result as? LiveFeedResult.Loaded)?.events.orEmpty().filter { it.isBroadcast }.map { it.id }.toSet()
        // A picked stream that dropped out of the feed (or went back to a placeholder) is un-picked.
        _state.update { it.copy(streams = result, picked = it.picked.filter { id -> id in liveIds }) }
    }

    /** OK on a placeholder: check the feed again now, in case its stream has gone live. */
    fun refreshStreams() {
        viewModelScope.launch { loadStreams(force = true) }
    }

    /** Turns Multi-View pick mode on or off. Turning it off forgets the picks. */
    fun setPicking(on: Boolean) {
        _state.update { it.copy(picking = on, picked = if (on) it.picked else emptyList()) }
    }

    /** Adds or removes a stream from the Multi-View picks (at most 4). */
    fun togglePick(id: String) {
        val current = _state.value.picked
        if (id !in current && current.size >= MediaDataSources.MAX_MULTI_VIEW) return
        _state.update { it.copy(picked = if (id in it.picked) it.picked - id else it.picked + id) }
    }
}

/**
 * The Sports page, top to bottom:
 *  - "Live now": every live game, all sports
 *  - "Your teams": games of teams you follow
 *  - one row per sport: its live games first, then upcoming (soonest first), then final scores
 *  - "More live streams": feed streams that didn't match a game
 * OK on a game opens its page (situation, stats, Play). Multi-View picks 2–4 live streams.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SportsScreen(
    onGame: (Game) -> Unit,
    onPlayStream: (LiveEvent) -> Unit,
    onMultiView: (List<LiveEvent>) -> Unit,
    viewModel: SportsViewModel = viewModel(),
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() } }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    val today = LocalDate.now()

    // Rows are only recomputed when their inputs change, not on every recomposition (focus
    // moves, the "Updated" clock ticking), so moving around the page stays light.
    val games = remember(state.games, state.league) { state.games.filter { state.league == null || it.league == state.league } }
    val live = remember(games) { games.filter { it.state == GameState.Live }.sortedBy { it.league.ordinal } }
    val mine = remember(games, favs) { games.filter { it.involves(favs) }.sortedWith(cardOrder) }
    val byLeague = remember(games, today) { games.groupBy { it.league }
        .mapValues { (_, list) -> list.sortedWith(cardOrder) }
        .toList()
        // Sports with something on now first, then those with games later today, then the rest.
        .sortedWith(
            compareBy<Pair<League, List<Game>>> { (_, list) ->
                when {
                    list.any { it.state == GameState.Live } -> 0
                    list.any { it.state == GameState.Upcoming && it.start?.toLocalDate() == today } -> 1
                    else -> 2
                }
            }.thenBy { it.first.ordinal },
        ) }

    // Feed streams: matched to games where the titles line up; the rest get their own row.
    val allStreams = (state.streams as? LiveFeedResult.Loaded)?.events.orEmpty()
    val matched = remember(games, allStreams) { games.associate { g -> (g.league to g.id) to g.findStream(allStreams) } }
    // A stream still listed for a game that's over is stale: don't offer it.
    val streamFor = remember(matched, games) {
        val finals = games.filter { it.state == GameState.Final }.map { it.league to it.id }.toSet()
        matched.filterKeys { it !in finals }
    }
    val otherStreams = remember(matched, allStreams, state.league) {
        val matchedIds = matched.values.mapNotNull { it?.id }.toSet()
        allStreams
            .filter { it.id !in matchedIds }
            .filter { e -> state.league.let { it == null || it.matches(e.category) } }
            .sortedByDescending { it.isBroadcast }
    }
    val playableCount = allStreams.count { it.isBroadcast }

    // Lines and picks (Settings can turn them off).
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    val lineFor: (Game) -> String? = { g -> if (showBetting) lineSummary(g, state.picks[Betting.key(g)]) else null }
    val footballWeek = state.league?.weekly == true
    val topPicks = remember(games, state.picks, showBetting, footballWeek) {
        if (!showBetting) emptyList() else {
            val leans = games.filter { it.state != GameState.Final }.mapNotNull { g ->
                val p = state.picks[Betting.key(g)]
                if (g.league.weekly) {
                    // Football: against the spread only; a game with no clear lean still shows its line.
                    (p?.let { Betting.spreadLean(g, it) } ?: lineOnlyLean(g, p))?.let { g to it }
                } else {
                    p?.let { bestLean(g, it) }?.let { g to it }
                }
            }.sortedByDescending { (_, lean) -> lean.strength }
            // NFL / college filter: every unplayed game this week. Elsewhere: the strongest dozen.
            if (footballWeek) leans else leans.filter { (_, lean) -> lean.strength >= 0.15 }.take(12)
        }
    }

    // Back leaves pick mode before it leaves the page.
    BackHandler(enabled = state.picking) { viewModel.setPicking(false) }

    // Back from a game lands on that game's card again (first visit: the "All sports" chip).
    val focusMemory = rememberFocusMemory(initialKey = "chip-0")

    // OK on a game: its page, or in pick mode, add/remove its stream.
    val onCard: (Game) -> Unit = { g ->
        val stream = streamFor[g.league to g.id]
        when {
            !state.picking -> onGame(g)
            stream != null && stream.isBroadcast -> viewModel.togglePick(stream.id)
        }
    }
    val pickNumber: (Game) -> Int? = { g ->
        if (!state.picking) null else streamFor[g.league to g.id]?.takeIf { it.isBroadcast }?.let { state.picked.indexOf(it.id) }
    }

    HubBackground {
        LazyColumn(contentPadding = PaddingValues(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            item(key = "header") {
                Column(Modifier.padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sports", style = MaterialTheme.typography.displaySmall)
                        Spacer(Modifier.width(18.dp))
                        if (live.isNotEmpty()) LivePill("${live.size} LIVE")
                        Spacer(Modifier.weight(1f))
                        UpdatedAgo(Sports.liveUpdatedAt.takeIf { it > 0 } ?: state.updatedAt)
                    }
                    // Coming back up from the games lands on the league you picked.
                    LazyRow(modifier = Modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)) {
                        val chips = listOf<League?>(null) + League.entries
                        items(chips.size) { i ->
                            val l = chips[i]
                            FilterChip(
                                selected = state.league == l,
                                onClick = { viewModel.setLeague(l) },
                                colors = FilterChipDefaults.colors(
                                    selectedContainerColor = Hub.Text.copy(alpha = 0.85f),
                                    selectedContentColor = Hub.Ink,
                                    focusedContainerColor = Hub.Text,
                                    focusedContentColor = Hub.Ink,
                                    focusedSelectedContainerColor = Hub.Text,
                                    focusedSelectedContentColor = Hub.Ink,
                                ),
                                modifier = Modifier.rememberFocus("chip-$i", focusMemory),
                            ) { Text(l?.label ?: "All sports") }
                        }
                    }
                    if (playableCount >= 2) {
                        MultiViewBar(
                            picking = state.picking,
                            pickedCount = state.picked.size,
                            onStart = { viewModel.setPicking(true) },
                            onCancel = { viewModel.setPicking(false) },
                            onWatch = {
                                val events = state.picked.mapNotNull { id -> allStreams.firstOrNull { it.id == id } }
                                viewModel.setPicking(false)
                                onMultiView(events)
                            },
                        )
                    }
                }
            }
            when {
                state.loading && state.games.isEmpty() -> item(key = "loading") { Hint("Loading scores…") }
                games.isEmpty() && Sports.lastFetchFailed -> item(key = "failed") { Hint("Couldn't reach the scores service. Trying again shortly.") }
                games.isEmpty() -> item(key = "empty") { Hint("No games today or tomorrow${state.league?.let { " in ${it.label}" } ?: ""}.") }
            }
            if (live.isNotEmpty() && state.league != League.CFB) {
                item(key = "live") {
                    GameRow("Live now", "${live.size} on now", live) { g ->
                        GameCard(g, big = true, favs = favs, stream = streamFor[g.league to g.id], pickNumber = pickNumber(g), picking = state.picking, showLeague = true, modifier = Modifier.rememberFocus("live-${g.league}-${g.id}", focusMemory)) { onCard(g) }
                    }
                }
            }
            // College football: Top 25 first, then every other FBS game (live games lead each row).
            if (state.league == League.CFB) {
                val (top25, rest) = games.sortedWith(cardOrder).partition { g -> g.teams.any { it.rank != null } }
                listOf("Top 25" to top25, "FBS" to rest).filter { it.second.isNotEmpty() }.forEach { (title, list) ->
                    item(key = "cfb-$title") {
                        GameRow(title, leagueSummary(list, today), list) { g ->
                            GameCard(g, favs = favs, stream = streamFor[g.league to g.id], pickNumber = pickNumber(g), picking = state.picking, line = lineFor(g), modifier = Modifier.rememberFocus("cfb-${g.id}", focusMemory)) { onCard(g) }
                        }
                    }
                }
            }
            // The row is in place from the first frame (placeholders while picks load), so the
            // rows below never jump down when the picks arrive.
            val picksPending = showBetting && !state.picksLoaded && games.any { it.state != GameState.Final }
            if ((topPicks.isNotEmpty() || picksPending) && !state.picking) {
                item(key = "picks") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionTitle(
                            "Top picks",
                            Modifier.padding(start = 56.dp),
                            subtitle = if (footballWeek) "Every game this week against the spread, strongest lean first"
                            else "Where the experts, bettors and computer models agree",
                        )
                        LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            if (topPicks.isEmpty()) {
                                items(4) { PickCardPlaceholder() }
                            } else {
                                items(topPicks, key = { (g, _) -> "pick-" + g.league.name + g.id }) { (g, lean) ->
                                    PickCard(g, lean, Modifier.rememberFocus("pick-${g.league}-${g.id}", focusMemory)) { onGame(g) }
                                }
                            }
                        }
                    }
                }
            }
            if (mine.isNotEmpty()) {
                item(key = "mine") {
                    GameRow("★  Your teams", null, mine) { g ->
                        GameCard(g, favs = favs, stream = streamFor[g.league to g.id], pickNumber = pickNumber(g), picking = state.picking, showLeague = true, line = lineFor(g), modifier = Modifier.rememberFocus("mine-${g.league}-${g.id}", focusMemory)) { onCard(g) }
                    }
                }
            }
            byLeague.filter { (league, _) -> !(state.league == League.CFB && league == League.CFB) }.forEach { (league, list) ->
                item(key = "league-${league.name}") {
                    GameRow(league.label, leagueSummary(list, today), list) { g ->
                        GameCard(g, favs = favs, stream = streamFor[g.league to g.id], pickNumber = pickNumber(g), picking = state.picking, line = lineFor(g), modifier = Modifier.rememberFocus("row-${g.league}-${g.id}", focusMemory)) { onCard(g) }
                    }
                }
            }
            if (otherStreams.isNotEmpty()) {
                item(key = "streams") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionTitle("More live streams", Modifier.padding(start = 56.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            items(otherStreams, key = { it.id }) { e ->
                                StreamCard(e, pickNumber = if (state.picking) state.picked.indexOf(e.id) else null, modifier = Modifier.rememberFocus("stream-${e.id}", focusMemory)) {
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
            (state.streams as? LiveFeedResult.Failed)?.let { f -> item(key = "streams-error") { Hint("Live streams: ${f.message}") } }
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
}

/** Live first, then later today (soonest first), then finals (most recent first), then future days. */
private val cardOrder = compareBy<Game> { g ->
    when {
        g.state == GameState.Live -> 0
        g.state == GameState.Upcoming && g.start?.toLocalDate() == LocalDate.now() -> 1
        g.state == GameState.Final -> 2
        else -> 3
    }
}.thenBy { g -> (g.start?.toEpochSecond() ?: 0L) * (if (g.state == GameState.Final) -1 else 1) }

/** "2 live · 3 later today" for a sport's row title. */
private fun leagueSummary(list: List<Game>, today: LocalDate): String? {
    val live = list.count { it.state == GameState.Live }
    val later = list.count { it.state == GameState.Upcoming && it.start?.toLocalDate() == today }
    val finals = list.count { it.state == GameState.Final }
    return listOfNotNull(
        live.takeIf { it > 0 }?.let { "$it live" },
        later.takeIf { it > 0 }?.let { "$it later today" },
        finals.takeIf { it > 0 && live == 0 && later == 0 }?.let { "$it final" },
    ).joinToString(" · ").ifBlank { null }
}

@Composable
private fun GameRow(title: String, subtitle: String?, games: List<Game>, card: @Composable (Game) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(title, Modifier.padding(start = 56.dp), subtitle = subtitle)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(games, key = { it.league.name + it.id }) { card(it) }
        }
    }
}

/**
 * A scoreboard card: league and status on top, team logos, names and big scores, and a line
 * about what's happening (bases and outs, down and distance) or when/where it's on. The leading
 * team is bright and the other dimmed; a score that just changed flashes gold. Live games glow
 * red; a ▶ tag means a stream from the feed matches this game.
 */
@Composable
internal fun GameCard(
    g: Game,
    big: Boolean = false,
    favs: Set<String> = emptySet(),
    stream: LiveEvent? = null,
    /** Multi-View pick mode: null = not picking, -1 = not picked, 0..3 = its box. */
    pickNumber: Int? = null,
    /** True in Multi-View pick mode (games without a stream are dimmed). */
    picking: Boolean = pickNumber != null,
    showLeague: Boolean = false,
    /** "DAL -8.5 · O/U 48.5", shown on upcoming games when betting lines are on. */
    line: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val picked = pickNumber != null && pickNumber >= 0
    val dimmed = picking && stream?.isBroadcast != true
    Card(
        onClick = {
            SoundFx.select()
            onClick()
        },
        modifier = modifier
            .size(width = if (big) 380.dp else 320.dp, height = if (big) 216.dp else 172.dp)
            .onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.05f),
        border = CardDefaults.border(
            border = if (picked) Border(BorderStroke(3.dp, Hub.Red), shape = shape) else Border.None,
            focusedBorder = Border(BorderStroke(3.dp, if (picked) Hub.Red else Hub.Text), shape = shape),
        ),
        glow = hubCardGlow(),
        colors = CardDefaults.colors(containerColor = Hub.Surface),
    ) {
        Box(Modifier.fillMaxSize()) {
            val tint = if (g.state == GameState.Live) Hub.Red else Hub.Violet
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(tint.copy(alpha = 0.16f), Color.Transparent), center = Offset(0f, 0f), radius = 650f)))
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (g.state) {
                        GameState.Live -> LivePill(g.detail.ifBlank { "LIVE" }.uppercase())
                        GameState.Final -> Badge(g.detail.ifBlank { "Final" }.uppercase(), color = Hub.SurfaceHigh, textColor = Hub.Text)
                        GameState.Upcoming -> Badge(startLabel(g), color = Hub.Cyan)
                    }
                    Spacer(Modifier.weight(1f))
                    when {
                        picked -> Badge("✓  BOX ${pickNumber!! + 1}", color = Hub.Red, textColor = Color.White)
                        stream?.isBroadcast == true -> Badge("▶ STREAM", color = Hub.Text, textColor = Hub.Ink)
                        showLeague -> Text(g.league.label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.TextDim)
                    }
                }
                Spacer(Modifier.weight(1f))
                val showScores = g.state != GameState.Upcoming
                val a = g.away.score?.toIntOrNull()
                val h = g.home.score?.toIntOrNull()
                // Football: a small ball marks the team with possession.
                val ball = g.situation?.possessionTeamId?.takeIf { g.state == GameState.Live }
                TeamScoreLine(g.away, if (showScores) (g.away.score ?: "0") else null, leading = a == null || h == null || a >= h, big = big, fav = g.away.name in favs, dim = dimmed, hasBall = ball == g.away.id)
                Spacer(Modifier.height(if (big) 8.dp else 5.dp))
                TeamScoreLine(g.home, if (showScores) (g.home.score ?: "0") else null, leading = a == null || h == null || h >= a, big = big, fav = g.home.name in favs, dim = dimmed, hasBall = ball == g.home.id)
                Spacer(Modifier.weight(1f))
                val footer = when (g.state) {
                    GameState.Live -> situationLine(g) ?: g.broadcasts.firstOrNull()
                    GameState.Upcoming -> listOfNotNull(line, g.broadcasts.firstOrNull(), g.note.takeIf { line == null }).joinToString(" · ")
                    GameState.Final -> g.note ?: listOfNotNull(g.away.record, g.home.record).takeIf { it.size == 2 }?.let { "Records ${it[0]} / ${it[1]}" }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Live baseball: a tiny diamond with runners and outs before the text.
                    g.situation?.takeIf { g.state == GameState.Live && it.outs != null && pickNumber == null }?.let { s ->
                        MiniDiamond(s, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        when {
                            dimmed -> "No live stream for this game"
                            picked -> "OK to remove from Multi-View"
                            pickNumber != null -> "OK to add to Multi-View"
                            else -> footer.orEmpty()
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Hub.TextFaint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TeamScoreLine(team: Team, score: String?, leading: Boolean, big: Boolean, fav: Boolean, dim: Boolean, hasBall: Boolean = false) {
    val base = when {
        dim -> Hub.TextFaint.copy(alpha = 0.6f)
        leading -> Hub.Text
        else -> Hub.TextFaint
    }
    // Flash gold when the score changes.
    var last by remember { mutableStateOf(score) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(score) {
        if (score != null && last != null && score != last) {
            flash.snapTo(1f)
            flash.animateTo(0f, tween(1800))
        }
        last = score
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TeamLogo(team, if (big) 40.dp else 32.dp)
        Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            team.rank?.let { r ->
                Text("$r ", style = MaterialTheme.typography.labelLarge, color = Hub.TextFaint)
            }
            Text(
                team.shortName,
                style = if (big) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                color = base,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (fav) Text("  ★", color = Hub.Gold, style = MaterialTheme.typography.titleSmall)
            if (hasBall) {
                Spacer(Modifier.width(8.dp))
                Canvas(Modifier.size(width = 14.dp, height = 9.dp)) { drawOval(Color(0xFFB45309)) }
            }
            if (score == null && team.record != null) {
                Text("  ${team.record}", style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint, maxLines = 1)
            }
        }
        if (score != null) {
            Text(
                score,
                style = TextStyle(
                    fontFamily = Manrope,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = if (big) 44.sp else 32.sp,
                    lineHeight = if (big) 46.sp else 34.sp,
                    fontFeatureSettings = "tnum", // digits all the same width, so scores don't wobble
                ),
                color = lerp(base, Hub.Gold, flash.value),
            )
        }
    }
}

/**
 * A feed stream that didn't match a game. A live broadcast shows the LIVE pill and plays on OK.
 * A placeholder (a web page, usually an event that hasn't started) is dimmed with an "Upcoming"
 * tag; OK re-checks the feed. [pickNumber] is set in Multi-View pick mode: -1 = not picked, 0..3 = its box.
 */
@Composable
private fun StreamCard(e: LiveEvent, pickNumber: Int? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val picked = pickNumber != null && pickNumber >= 0
    Card(
        onClick = {
            SoundFx.select()
            onClick()
        },
        modifier = modifier.size(width = 300.dp, height = 150.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.05f),
        border = CardDefaults.border(
            border = if (picked) Border(BorderStroke(3.dp, Hub.Red), shape = shape) else Border.None,
            focusedBorder = Border(BorderStroke(3.dp, if (picked) Hub.Red else Hub.Text), shape = shape),
        ),
        glow = hubCardGlow(),
        colors = CardDefaults.colors(containerColor = Hub.Surface),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (e.isBroadcast) {
                Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Hub.Red.copy(alpha = 0.16f), Color.Transparent), center = Offset(0f, 0f), radius = 600f)))
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.category.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    when {
                        picked -> Badge("✓  BOX ${pickNumber!! + 1}", color = Hub.Red, textColor = Color.White)
                        e.isBroadcast -> LivePill("LIVE")
                        else -> Badge("UPCOMING", color = Hub.SurfaceHigh, textColor = Hub.TextDim)
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    e.logo?.let {
                        AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(e.title, style = MaterialTheme.typography.titleMedium, color = if (e.isBroadcast) Hub.Text else Hub.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    when {
                        !e.isBroadcast -> if (pickNumber != null) "Not streaming yet" else "Not streaming yet  ·  OK to check again"
                        pickNumber == null -> "▶  Watch here"
                        picked -> "OK to remove from Multi-View"
                        else -> "OK to add to Multi-View"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Hub.TextFaint,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * The Multi-View controls under the league chips. Off: a "Multi-View" button. Picking:
 * "Watch N together" (from 2 picks), Cancel, and how many are picked.
 */
@Composable
private fun MultiViewBar(picking: Boolean, pickedCount: Int, onStart: () -> Unit, onCancel: () -> Unit, onWatch: () -> Unit) {
    // The buttons swap when pick mode turns on or off; keep focus on the bar's first button
    // so it doesn't jump back to the league chips.
    val first = remember { FocusRequester() }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(picking) {
        if (settled) runCatching { first.requestFocus() }
        settled = true
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!picking) {
            SecondaryButton("⊞  Multi-View", onStart, Modifier.focusRequester(first))
            Text("Watch 2 to 4 live streams at once", style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint)
        } else {
            if (pickedCount >= 2) PrimaryButton("Watch $pickedCount together", onWatch, Modifier.focusRequester(first))
            SecondaryButton("Cancel", onCancel, if (pickedCount >= 2) Modifier else Modifier.focusRequester(first))
            Text(
                "Pick up to ${MediaDataSources.MAX_MULTI_VIEW} games with a ▶ stream  ·  $pickedCount picked",
                style = MaterialTheme.typography.bodySmall,
                color = Hub.TextDim,
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = Hub.TextDim, modifier = Modifier.padding(horizontal = 56.dp))
}
