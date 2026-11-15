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
import com.grant.freestreaminghub.data.matchStreams
import com.grant.freestreaminghub.data.streamsByGame
import com.grant.freestreaminghub.data.Betting
import com.grant.freestreaminghub.data.GamePicks
import com.grant.freestreaminghub.data.Lean
import kotlinx.coroutines.flow.map
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.HubBackground
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SectionTitle
import com.grant.freestreaminghub.ui.components.Keys
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.components.hubCardGlow
import com.grant.freestreaminghub.ui.components.rememberFocus
import com.grant.freestreaminghub.ui.components.rememberFocusMemory
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.themeCardDecor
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
    /** True while Refresh is re-reading the stream list. */
    val streamsChecking: Boolean = false,
    /** When Refresh asked the PC for a new list (0 = not waiting); cleared when it lands. */
    val syncRequestedAt: Long = 0,
    /** The last Refresh couldn't reach the PC's relay (no internet, ntfy down). */
    val syncRequestFailed: Boolean = false,
    /** Multi-View pick mode: OK on a card with a live stream adds it to [picked] instead of opening it. */
    val picking: Boolean = false,
    /** Stream ids picked for Multi-View, in the order they were picked (that's their box order). */
    val picked: List<String> = emptyList(),
    /** Lines and picks per game (Betting.key), for upcoming and live games. */
    val picks: Map<String, GamePicks> = emptyMap(),
    /** True once the first picks fetch has finished (until then the Top picks row shows placeholders). */
    val picksLoaded: Boolean = false,
    /** Scores tab: the day being looked at (null = today's live board). */
    val day: LocalDate? = null,
    /** Games on [day], once loaded. */
    val dayGames: List<Game>? = null,
    /** Schedule tab: each coming day's games (tomorrow on), filled in one day at a time. */
    val week: Map<LocalDate, List<Game>> = emptyMap(),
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
        // The stream list: every 2 minutes, in its own loop so a slow feed never holds up the
        // scores. A sync from the PC or the phone shows up within about 2-3 minutes.
        launch {
            while (true) {
                loadStreams(force = _state.value.streams != null)
                if (_state.value.streams is LiveFeedResult.NotConfigured) break
                delay(2 * 60_000)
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
                    // Cancelled (screen left) = stop here; never save a half-done result over good picks.
                    val picks = runCatching { Betting.forGames(games) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                    _state.update { it.copy(picks = picks ?: it.picks, picksLoaded = true) }
                } else {
                    _state.update { it.copy(picksLoaded = true) }
                }
                delay(120_000)
            }
        }
    }

    /** Settings → Betting lines & picks. */
    val showBetting: StateFlow<Boolean> = HubApp.settings.prefs.map { it.showBetting }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** What you've played and opened: Home's spotlight and live row are ordered by it. */
    val watchLog: StateFlow<com.grant.freestreaminghub.data.WatchLog> = HubApp.settings.watchLog
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.grant.freestreaminghub.data.WatchLog())

    /** Teams you follow: their games get a row of their own near the top, and a star. */
    val favorites: StateFlow<Set<String>> = HubApp.settings.favoriteTeams
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun setLeague(league: League?) {
        _state.update { it.copy(league = league) }
    }

    /** Scores tab date strip: today (null) or another day, loaded from ESPN. */
    fun setDay(day: LocalDate?) {
        val d = day?.takeIf { it != LocalDate.now() }
        _state.update { it.copy(day = d, dayGames = null) }
        if (d != null) viewModelScope.launch {
            val games = Sports.gamesOn(d)
            if (_state.value.day == d) _state.update { it.copy(dayGames = games) }
        }
    }

    /**
     * Schedule tab: loads the next six days (after today) one day at a time, so the first days
     * show up quickly. Each day is cached 10 minutes by [Sports.gamesOn], so reopening is instant.
     */
    fun loadWeek() {
        if (weekJob?.isActive == true) return
        weekJob = viewModelScope.launch {
            val today = LocalDate.now()
            for (i in 1..6L) {
                val d = today.plusDays(i)
                val games = Sports.gamesOn(d)
                _state.update { it.copy(week = it.week.filterKeys { k -> k.isAfter(today) } + (d to games)) }
            }
        }
    }
    private var weekJob: kotlinx.coroutines.Job? = null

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

    /**
     * Refresh (or OK on a placeholder): reads the stream list again now, and asks the PC to build
     * a new one (like the phone shortcut). While the PC works (about 4-5 min), the list is
     * re-read every 30 s until the new upload lands, so streams appear without pressing again.
     */
    fun refreshStreams() {
        if (_state.value.streamsChecking) return
        viewModelScope.launch {
            _state.update { it.copy(streamsChecking = true) }
            try {
                loadStreams(force = true)
            } finally {
                _state.update { it.copy(streamsChecking = false) }
            }
        }
        // Already waiting on the PC: pressing again just re-reads.
        if (_state.value.syncRequestedAt > 0 || !LiveSportsFeedRepository.canRequestSync) return
        val asked = System.currentTimeMillis()
        _state.update { it.copy(syncRequestedAt = asked, syncRequestFailed = false) }
        viewModelScope.launch {
            if (!LiveSportsFeedRepository.requestSync()) {
                _state.update { it.copy(syncRequestedAt = 0, syncRequestFailed = true) }
                return@launch
            }
            try {
                // A list uploaded after the press is the new one. 12 minutes covers a slow sync
                // (a busy Sunday) or a PC that was asleep and woke for the request.
                val until = asked + 12 * 60_000
                while (System.currentTimeMillis() < until && LiveSportsFeedRepository.listUpdatedAt < asked) {
                    delay(30_000)
                    loadStreams(force = true)
                }
            } finally {
                _state.update { it.copy(syncRequestedAt = 0) }
            }
        }
    }

    fun toggleFavorite(team: String) {
        val follow = team !in favorites.value
        viewModelScope.launch { HubApp.settings.setFavoriteTeam(team, follow) }
    }

    /** Turns Multi-View pick mode on or off. Turning it off forgets the picks. */
    fun setPicking(on: Boolean) {
        _state.update { it.copy(picking = on, picked = if (on) it.picked else emptyList()) }
    }

    /** Adds or removes a stream from the Multi-View picks (at most 4). */
    fun togglePick(id: String) {
        val current = _state.value.picked
        // Web-page streams play in the built-in browser only, not in a Multi-View box.
        if (id !in current && LiveSportsFeedRepository.find(id)?.webPage == true) return
        if (id !in current && current.size >= MediaDataSources.MAX_MULTI_VIEW) return
        _state.update { it.copy(picked = if (id in it.picked) it.picked - id else it.picked + id) }
    }
}

/** How far ahead a game with a stream already on counts as "starting" (shown with the live games). */
const val STARTING_SOON_MIN = 90L

/** Everything the tabs show, worked out once from the shared state (see [rememberBoard]). */
data class SportsBoard(
    /** Today's board (all leagues, or the chosen one): today, tomorrow, and football's week. */
    val games: List<Game>,
    val live: List<Game>,
    val mine: List<Game>,
    /** League rows: live sports first, then those with games later today. */
    val byLeague: List<Pair<League, List<Game>>>,
    /** The feed stream matched to each unfinished game (league to id). */
    val streamFor: Map<Pair<League, String>, LiveEvent?>,
    /** Feed streams that didn't match a game. */
    val otherStreams: List<LiveEvent>,
    /** Games not started yet whose stream is already on (pre-game shows), starting within [STARTING_SOON_MIN]. */
    val startingWithStream: List<Game>,
    val allStreams: List<LiveEvent>,
    /** Strongest leans: football against the spread (whole week), others their best lean. */
    val topPicks: List<Pair<Game, Lean>>,
)

/**
 * Derives the rows every tab uses. Recomputed only when its inputs change (not on every focus
 * move), so moving around stays light. [league] narrows everything to one league.
 */
@Composable
fun rememberBoard(state: SportsUiState, favs: Set<String>, showBetting: Boolean, league: League? = null): SportsBoard {
    val today = LocalDate.now()
    val games = remember(state.games, league) { state.games.filter { league == null || it.league == league } }
    val live = remember(games) { games.filter { it.state == GameState.Live }.sortedBy { it.league.ordinal } }
    val mine = remember(games, favs) { games.filter { it.involves(favs) }.sortedWith(cardOrder) }
    val byLeague = remember(games, today) {
        games.groupBy { it.league }
            .mapValues { (_, list) -> list.sortedWith(cardOrder) }
            .toList()
            .sortedWith(
                compareBy<Pair<League, List<Game>>> { (_, list) ->
                    when {
                        list.any { it.state == GameState.Live } -> 0
                        list.any { it.state == GameState.Upcoming && it.start?.toLocalDate() == today } -> 1
                        else -> 2
                    }
                }.thenBy { it.first.ordinal },
            )
    }
    val allStreams = (state.streams as? LiveFeedResult.Loaded)?.events.orEmpty()
    // Matched against every game on the board (not just this tab's league), so a name shared
    // with a team in another sport isn't mistaken for a one-team match.
    val byGame = remember(state.games, allStreams) { streamsByGame(state.games, allStreams) }
    val matched: Map<Pair<League, String>, LiveEvent?> = remember(byGame, league) {
        byGame.mapValues { (_, list) ->
            list.maxBy { (e, both) -> (if (e.isBroadcast) 2 else 0) + (if (e.isBroadcast && !e.webPage) 2 else 0) + (if (both) 1 else 0) }.first
        }.filterKeys { (l, _) -> league == null || l == league }
    }
    // A stream still listed for a game that's over is stale: don't offer it.
    val streamFor = remember(matched, games) {
        val finals = games.filter { it.state == GameState.Final }.map { it.league to it.id }.toSet()
        matched.filterKeys { it !in finals }
    }
    // Games about to start whose stream is already playing: the source runs the pre-game show,
    // and these used to sit in a leftover "NCAAF" row with no game card (2026-11-07, the
    // 7:30 PM ET college games at 4:30 PT). Home shows them in Live now with their start time.
    val startingWithStream = remember(matched, games) {
        val soon = java.time.ZonedDateTime.now().plusMinutes(STARTING_SOON_MIN)
        games.filter { g ->
            g.state == GameState.Upcoming && g.start?.isBefore(soon) == true && matched[g.league to g.id]?.isBroadcast == true
        }.sortedBy { it.start }
    }
    // Everything not on a game card in Live now and not for a game that's over (the source keeps
    // finished games listed for a while; they showed as a leftover "NCAAF" row). A stream matched
    // to a later game (tomorrow's rematch) still plays, so it stays listed instead of disappearing.
    val otherStreams = remember(byGame, allStreams, league, games, startingWithStream) {
        val liveKeys = games.filter { it.state == GameState.Live || it.state == GameState.Final }.map { it.league to it.id }.toSet() +
            startingWithStream.map { it.league to it.id }
        // Every stream of a game on a card, not just the one the card plays: a game's second stream
        // showed as a separate tile with no game (2026-11-14).
        val matchedIds = byGame.filterKeys { it in liveKeys }.values.flatten().map { it.first.id }.toSet()
        allStreams.filter { it.id !in matchedIds }
            .filter { e -> league == null || league.matches(e.category) }
            .sortedByDescending { it.isBroadcast }
    }
    val topPicks = remember(games, state.picks, showBetting, league) {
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
            // One football league: every unplayed game this week. Otherwise: the strongest dozen.
            if (league?.weekly == true) leans else leans.filter { (_, lean) -> lean.strength >= 0.15 }.take(12)
        }
    }
    return SportsBoard(games, live, mine, byLeague, streamFor, otherStreams, startingWithStream, allStreams, topPicks)
}

/** Live first, then later today (soonest first), then finals (most recent first), then future days. */
internal val cardOrder = compareBy<Game> { g ->
    when {
        g.state == GameState.Live -> 0
        g.state == GameState.Upcoming && g.start?.toLocalDate() == LocalDate.now() -> 1
        g.state == GameState.Final -> 2
        else -> 3
    }
}.thenBy { g -> (g.start?.toEpochSecond() ?: 0L) * (if (g.state == GameState.Final) -1 else 1) }

/** "2 live · 3 later today" for a sport's row title. */
internal fun leagueSummary(list: List<Game>, today: LocalDate): String? {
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
internal fun GameRow(
    title: String,
    subtitle: String?,
    games: List<Game>,
    /** Streams shown before the games (a league's streams that aren't one game, like NFL RedZone). */
    streams: List<LiveEvent> = emptyList(),
    streamCard: @Composable (LiveEvent) -> Unit = {},
    card: @Composable (Game) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(title, Modifier.padding(start = 56.dp), subtitle = subtitle)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(streams, key = { "s-" + it.id }) { streamCard(it) }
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
    val shape = RoundedCornerShape(Hub.CardRadius)
    val picked = pickNumber != null && pickNumber >= 0
    val dimmed = picking && (stream?.isBroadcast != true || stream.webPage)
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
            focusedBorder = Border(BorderStroke(3.dp, if (picked) Hub.Red else Hub.Focus), shape = shape),
        ),
        glow = hubCardGlow(),
        colors = CardDefaults.colors(containerColor = Hub.Surface),
    ) {
        Box(Modifier.fillMaxSize().themeCardDecor()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (g.state) {
                        GameState.Live -> LivePill(g.detail.ifBlank { "Live" })
                        GameState.Final -> Badge(finalLabel(g), color = Hub.SurfaceHigh, textColor = Hub.TextDim)
                        GameState.Upcoming -> Badge(startLabel(g), color = Hub.SurfaceHigh, textColor = Hub.Text)
                    }
                    // Within one score in the second half: worth switching to.
                    if (com.grant.freestreaminghub.data.ForYou.isClose(g)) {
                        Spacer(Modifier.width(8.dp))
                        Text("Close", style = MaterialTheme.typography.labelMedium, color = Hub.Gold)
                    }
                    Spacer(Modifier.weight(1f))
                    when {
                        picked -> Badge("✓ Box ${pickNumber!! + 1}", color = Hub.Red, textColor = Color.White)
                        stream?.isBroadcast == true -> Badge("▶ Stream", color = Hub.Text, textColor = if (Hub.IsLight) Hub.Surface else Hub.Ink)
                        stream != null && g.state == GameState.Live -> Badge("Stream soon", color = Hub.SurfaceHigh, textColor = Hub.TextDim)
                        showLeague -> Text(g.league.label, style = MaterialTheme.typography.labelMedium, color = Hub.TextDim)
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
                            picked -> "${Keys.OK} to remove from Multi-View"
                            pickNumber != null -> "${Keys.OK} to add to Multi-View"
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

/**
 * One team's line on a score card: a mark in the team's color, logo, name, score. Names are
 * always in the readable body font (theme display fonts made "Chiefs" read as "Ohiefs").
 * [hero] is the bigger size of Home's spotlight card.
 */
@Composable
internal fun TeamScoreLine(team: Team, score: String?, leading: Boolean, big: Boolean, fav: Boolean, dim: Boolean, hasBall: Boolean = false, hero: Boolean = false) {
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
    val logo = if (hero) 46.dp else if (big) 40.dp else 32.dp
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 3.dp, height = logo * 0.85f).background(Hub.teamMark(team.color, team.altColor).copy(alpha = if (dim) 0.4f else 1f), RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(10.dp))
        TeamLogo(team, logo)
        Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            team.rank?.let { r ->
                Text("$r ", style = MaterialTheme.typography.labelLarge, color = Hub.TextFaint)
            }
            Text(
                team.shortName,
                style = when {
                    hero -> TextStyle(fontFamily = Hub.Body, fontSize = 27.sp, fontWeight = if (leading) FontWeight.Bold else FontWeight.SemiBold)
                    big -> MaterialTheme.typography.titleLarge.copy(fontFamily = Hub.Body, fontWeight = if (leading) FontWeight.Bold else FontWeight.SemiBold)
                    else -> MaterialTheme.typography.titleMedium.copy(fontWeight = if (leading) FontWeight.Bold else FontWeight.SemiBold)
                },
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
                    fontFamily = Hub.Body,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = if (hero) 54.sp else if (big) 44.sp else 32.sp,
                    lineHeight = if (hero) 56.sp else if (big) 46.sp else 34.sp,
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
internal fun StreamCard(e: LiveEvent, pickNumber: Int? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Hub.CardRadius)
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
            focusedBorder = Border(BorderStroke(3.dp, if (picked) Hub.Red else Hub.Focus), shape = shape),
        ),
        glow = hubCardGlow(),
        colors = CardDefaults.colors(containerColor = Hub.Surface),
    ) {
        Box(Modifier.fillMaxSize().themeCardDecor()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.category, style = MaterialTheme.typography.labelMedium, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    when {
                        picked -> Badge("✓ Box ${pickNumber!! + 1}", color = Hub.Red, textColor = Color.White)
                        e.isBroadcast -> LivePill("Live")
                        else -> Badge("Upcoming", color = Hub.SurfaceHigh, textColor = Hub.TextDim)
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
                        !e.isBroadcast -> if (pickNumber != null) "Not streaming yet" else "Not streaming yet  ·  ${Keys.OK} to check again"
                        pickNumber == null -> "▶  Watch here"
                        picked -> "${Keys.OK} to remove from Multi-View"
                        else -> "${Keys.OK} to add to Multi-View"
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
 * The Multi-View controls at the top of Home. Off: a "Multi-View" button. Picking: Cancel,
 * "Watch N together" (from 2 picks), and how many are picked.
 */
@Composable
internal fun MultiViewBar(picking: Boolean, pickedCount: Int, onStart: () -> Unit, onCancel: () -> Unit, onWatch: () -> Unit) {
    // The first button is the same button in both modes (only its label and action change), so
    // the focus stays on it when pick mode turns on or off. Swapping in a different button left
    // nothing focused for a moment, and the TV moved focus to the top bar (which switches tabs).
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryButton(if (picking) "Cancel" else "⊞  Multi-View", if (picking) onCancel else onStart)
        if (picking && pickedCount >= 2) PrimaryButton("Watch $pickedCount together", onWatch)
        // Instructions only while picking; the button's name says what it does.
        if (picking) {
            Text(
                "$pickedCount of up to ${MediaDataSources.MAX_MULTI_VIEW} picked",
                style = MaterialTheme.typography.bodyMedium,
                color = Hub.TextDim,
            )
        }
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = Hub.TextDim, modifier = Modifier.padding(horizontal = 56.dp))
}
