package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.GameSummary
import com.grant.freestreaminghub.data.GamePicks
import com.grant.freestreaminghub.data.Betting
import kotlinx.coroutines.flow.map
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveFeedResult
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.Sport
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.StandingsGroup
import com.grant.freestreaminghub.data.Team
import com.grant.freestreaminghub.data.WatchProvider
import com.grant.freestreaminghub.data.findStream
import com.grant.freestreaminghub.ui.GameRoute
import com.grant.freestreaminghub.ui.classics.Spinner
import com.grant.freestreaminghub.ui.components.HubBackground
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.detail.AppLauncher
import com.grant.freestreaminghub.ui.detail.LaunchResult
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
import java.time.format.DateTimeFormatter

data class GameUiState(
    val game: Game? = null,
    val summary: GameSummary? = null,
    /** A stream from the feed that matches this game. */
    val stream: LiveEvent? = null,
    /** True once we've looked and the game isn't on ESPN's current boards. */
    val missing: Boolean = false,
    /** Sportsbook lines and picks (null until loaded, or when turned off in Settings). */
    val picks: GamePicks? = null,
)

/**
 * Keeps one game fresh: the score and live situation every 15 s while it's on (every minute
 * otherwise), the box score with it, and the stream feed for a matching stream.
 */
class GameViewModel(savedStateHandle: SavedStateHandle) : ViewModel() {
    private val route = savedStateHandle.toRoute<GameRoute>()
    private val league = League.entries.firstOrNull { it.name == route.league } ?: League.NFL

    private val _state = MutableStateFlow(GameUiState())
    val state: StateFlow<GameUiState> = _state.asStateFlow()

    val favorites: StateFlow<Set<String>> = HubApp.settings.favoriteTeams
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Settings → Betting lines & picks. */
    val showBetting: StateFlow<Boolean> = HubApp.settings.playback.map { it.showBetting }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /**
     * Keeps the game fresh while its page is on screen (the page runs this with
     * repeatOnLifecycle, so it stops while you're watching the stream or the app is in the
     * background, and picks up again when you come back).
     */
    suspend fun keepFresh(): Unit = coroutineScope {
        launch {
            while (true) {
                val game = Sports.game(league, route.id)
                if (game == null) {
                    if (_state.value.game == null) _state.update { it.copy(missing = true) }
                } else {
                    _state.update { it.copy(game = game, missing = false) }
                    val summary = Sports.summary(game)
                    if (summary != null) _state.update { it.copy(summary = summary) }
                }
                delay(if (_state.value.game?.state == GameState.Live) 15_000 else 60_000)
            }
        }
        launch {
            while (true) {
                val events = (LiveSportsFeedRepository.events() as? LiveFeedResult.Loaded)?.events.orEmpty()
                val game = _state.value.game
                // A stream still listed after the game ended is stale: don't offer it.
                if (game != null) _state.update { it.copy(stream = game.takeIf { g -> g.state != GameState.Final }?.findStream(events)) }
                // Fast at first (the game may still be loading), then every 2 minutes.
                delay(if (game == null) 2_000 else 120_000)
            }
        }
        // Lines and picks: every minute (lines move, especially live); pick pages are cached longer.
        launch {
            while (true) {
                val game = _state.value.game
                if (game != null && showBetting.value && game.state != GameState.Final) {
                    val picks = runCatching { Betting.forGame(game) }.getOrNull()
                    if (picks != null) _state.update { it.copy(picks = picks) }
                }
                delay(if (game == null) 2_000 else 60_000)
            }
        }
    }

    fun toggleFavorite(team: String) {
        val follow = team !in favorites.value
        viewModelScope.launch { HubApp.settings.setFavoriteTeam(team, follow) }
    }
}

/**
 * One game: the scoreboard, Play buttons (the feed's stream, then the apps carrying it), the
 * live situation (diamond for baseball, field for football, clock otherwise), score by period,
 * win probability, team stats, top performers and scoring plays.
 *
 * Every section can take focus, so the D-pad scrolls down through them on a TV.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameScreen(onPlayStream: (LiveEvent) -> Unit, viewModel: GameViewModel = viewModel()) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() } }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    val showBetting by viewModel.showBetting.collectAsStateWithLifecycle()
    val g = state.game

    HubBackground {
        when {
            g == null && state.missing -> Text(
                "This game isn't on today's scoreboard anymore.",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.align(Alignment.Center),
            )
            g == null -> Spinner(Modifier.align(Alignment.Center))
            else -> GameContent(g, state.summary, state.stream, state.picks?.takeIf { showBetting && !it.isEmpty }, favs, onPlayStream, viewModel::toggleFavorite)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameContent(
    g: Game,
    summary: GameSummary?,
    stream: LiveEvent?,
    picks: GamePicks?,
    favs: Set<String>,
    onPlayStream: (LiveEvent) -> Unit,
    onToggleFavorite: (String) -> Unit,
) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    val firstButton = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstButton.requestFocus() } }

    val (awayColor, homeColor) = teamColors(g)
    val apps = appsFor(g)

    LazyColumn(
        contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 32.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "header") { Header(g, favs) }
        item(key = "actions") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(4.dp)) {
                    val playable = stream?.isBroadcast == true
                    if (playable) {
                        PrimaryButton("▶  Watch live stream", { onPlayStream(stream!!) }, Modifier.focusRequester(firstButton))
                    }
                    // With a playable stream, the app buttons are just clutter: only Watch and Follow.
                    (if (playable) emptyList() else apps).forEachIndexed { i, name ->
                        SecondaryButton(
                            "Open $name",
                            onClick = {
                                message = null
                                when (val r = AppLauncher.open(context, WatchProvider(0, name))) {
                                    LaunchResult.Opened -> Unit
                                    is LaunchResult.NotInstalled -> AppLauncher.openStorePage(context, r.app.packageName)
                                    is LaunchResult.UnknownApp -> message = "No TV app known for $name."
                                }
                            },
                            modifier = if (!playable && i == 0) Modifier.focusRequester(firstButton) else Modifier,
                        )
                    }
                    g.teams.forEach { t ->
                        val on = t.name in favs
                        SecondaryButton(if (on) "★  Following ${t.shortName}" else "☆  Follow ${t.shortName}", { onToggleFavorite(t.name) })
                    }
                }
                val where = listOfNotNull(
                    g.broadcasts.takeIf { it.isNotEmpty() }?.let { "On " + it.joinToString(", ") },
                    stream?.takeIf { !it.isBroadcast }?.let { "Stream not up yet" },
                    g.venue,
                    summary?.attendance?.takeIf { it > 0 }?.let { "Attendance %,d".format(it) },
                ).joinToString("  ·  ")
                if (where.isNotBlank()) Text(where, style = MaterialTheme.typography.bodySmall, color = Hub.TextDim)
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Hub.Gold) }
            }
        }

        // Live: what's happening now. Before the game: probable pitchers, records, line.
        val panel = situationPanel(g)
        if (panel != null || g.away.periods.isNotEmpty()) {
            item(key = "now") {
                Section(if (g.state == GameState.Live) "Right now" else if (g.state == GameState.Final) "Final" else "Preview") {
                    Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                        if (panel != null) Box(Modifier.weight(1f)) { panel() }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            LineScore(g)
                            val pct = g.situation?.homeWinPct ?: summary?.homeWinPct?.takeIf { g.state == GameState.Live }
                            pct?.let { WinProbability(g, it) }
                            summary?.decisions?.takeIf { it.isNotEmpty() }?.let { d ->
                                Text(d.joinToString("   ") { (k, v) -> "$k: $v" }, style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim)
                            }
                        }
                    }
                    g.situation?.lastPlay?.takeIf { g.state == GameState.Live }?.let {
                        Text("Last play: $it", style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
        }

        picks?.let { p ->
            item(key = "picks") {
                Section(if (g.state == GameState.Live) "Live lines & picks" else "Lines & picks") {
                    LinesAndPicks(g, p, summary?.predictorHome?.takeIf { g.state == GameState.Upcoming })
                }
            }
            if (hasExpertsOrTrends(p)) {
                item(key = "experts") {
                    Section("Experts & trends") { ExpertsAndTrends(g, p, summary?.predictorHome?.takeIf { g.state == GameState.Upcoming }) }
                }
            }
        }

        summary?.stats?.takeIf { it.isNotEmpty() }?.let { stats ->
            item(key = "stats") {
                // Before the game ESPN sends season averages instead of game stats.
                Section(if (g.state == GameState.Upcoming) "Season stats" else "Team stats") {
                    Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TeamLogo(g.away, 26.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(g.away.abbr, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.weight(1f))
                        Text(g.home.abbr, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.width(8.dp))
                        TeamLogo(g.home, 26.dp)
                    }
                    // Two columns of stat lines, so a long list stays short on screen.
                    val half = (stats.size + 1) / 2
                    Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                        listOf(stats.take(half), stats.drop(half)).forEach { col ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                col.forEach { StatCompare(it.label, it.away, it.home, awayColor, homeColor) }
                            }
                        }
                    }
                }
            }
        }

        summary?.leaders?.takeIf { it.isNotEmpty() }?.let { leaders ->
            item(key = "leaders") {
                Section(if (g.state == GameState.Upcoming) "Season leaders" else "Top performers") {
                    Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                        g.teams.forEach { t ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TeamLogo(t, 24.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(t.shortName, style = MaterialTheme.typography.titleSmall)
                                }
                                leaders.filter { it.teamId == t.id }.forEach { l ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        AsyncImage(
                                            model = l.headshot,
                                            contentDescription = null,
                                            modifier = Modifier.size(40.dp).background(Hub.SurfaceHigh, CircleShape).padding(2.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            Text("${l.category.uppercase()}  ·  ${l.athlete}", style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint)
                                            Text(l.value, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        summary?.plays?.takeIf { it.isNotEmpty() }?.let { plays ->
            item(key = "plays") {
                Section(summary.playsTitle) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        plays.forEach { p ->
                            val team = g.teams.firstOrNull { it.id == p.teamId }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (team != null) TeamLogo(team, 26.dp) else Spacer(Modifier.size(26.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    listOfNotNull(p.period.ifBlank { null }, p.clock).joinToString(" "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Hub.TextFaint,
                                    modifier = Modifier.width(110.dp),
                                    maxLines = 1,
                                )
                                Text(p.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (p.awayScore != null && p.homeScore != null) {
                                    Spacer(Modifier.width(12.dp))
                                    Text("${p.awayScore}–${p.homeScore}", style = MaterialTheme.typography.titleSmall, color = Hub.TextDim)
                                }
                            }
                        }
                    }
                }
            }
        }

        summary?.standings?.takeIf { it.isNotEmpty() }?.let { groups ->
            item(key = "standings") {
                Section("Standings") {
                    summary.series?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = Hub.Gold) }
                    Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                        groups.take(2).forEach { grp -> StandingsTable(grp, g.teams.map { it.id }.toSet(), Modifier.weight(1f)) }
                        if (groups.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        item(key = "credit") {
            Text(
                if (g.state == GameState.Live) "Game data from ESPN · updates every 15 seconds" else "Game data from ESPN",
                style = MaterialTheme.typography.bodySmall,
                color = Hub.TextFaint,
            )
        }
    }
}

/** The live-situation drawing for this sport, or the pre-game preview; null when there's nothing to show. */
private fun situationPanel(g: Game): (@Composable () -> Unit)? {
    val s = g.situation
    return when {
        g.state == GameState.Live && g.league.sport == Sport.Baseball && s != null -> { { BaseballSituation(s) } }
        g.state == GameState.Live && g.league.sport == Sport.Football && s != null && (s.possessionText != null || s.downDistance != null) -> { { FootballSituation(g, s) } }
        g.state == GameState.Live -> { { ClockSituation(g) } }
        g.state == GameState.Upcoming -> { { Preview(g) } }
        else -> null
    }
}

@Composable
private fun Preview(g: Game) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        g.start?.let { Text(it.format(DateTimeFormatter.ofPattern("EEEE, MMM d · h:mm a")), style = MaterialTheme.typography.titleLarge) }
        if (g.away.probable != null || g.home.probable != null) {
            Text("PROBABLE PITCHERS", style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, modifier = Modifier.padding(top = 6.dp))
            g.teams.forEach { t -> t.probable?.let { Text("${t.abbr}  $it", style = MaterialTheme.typography.bodyMedium) } }
        }
        g.odds?.let { Text("Line: $it", style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim, modifier = Modifier.padding(top = 6.dp)) }
    }
}

/** A division table; this game's teams are bright, the rest dim. */
@Composable
private fun StandingsTable(group: StandingsGroup, highlight: Set<String>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(group.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row {
            Spacer(Modifier.weight(1f))
            group.columns.forEach { c -> Text(c, style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, textAlign = TextAlign.End, modifier = Modifier.width(52.dp)) }
        }
        group.rows.forEach { r ->
            val on = r.teamId in highlight
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.team, style = if (on) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, color = if (on) Hub.Text else Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                r.values.forEach { v -> Text(v, style = MaterialTheme.typography.bodyMedium, color = if (on) Hub.Text else Hub.TextDim, textAlign = TextAlign.End, modifier = Modifier.width(52.dp)) }
            }
        }
    }
}

/** Away team, the score (or start time) and status in the middle, home team. */
@Composable
private fun Header(g: Game, favs: Set<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.league.label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.Cyan)
            g.note?.let {
                Text("  ·  $it", style = MaterialTheme.typography.labelMedium, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeaderTeam(g.away, fav = g.away.name in favs, Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(300.dp)) {
                if (g.state == GameState.Upcoming) {
                    Text(startLabel(g), style = MaterialTheme.typography.headlineMedium)
                } else {
                    val a = g.away.score?.toIntOrNull()
                    val h = g.home.score?.toIntOrNull()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BigScore(g.away.score ?: "0", dim = g.state == GameState.Final && a != null && h != null && a < h)
                        Text("  –  ", style = MaterialTheme.typography.headlineMedium, color = Hub.TextFaint)
                        BigScore(g.home.score ?: "0", dim = g.state == GameState.Final && a != null && h != null && h < a)
                    }
                }
                Spacer(Modifier.size(6.dp))
                when (g.state) {
                    GameState.Live -> LivePill(g.detail.ifBlank { "LIVE" }.uppercase())
                    // ESPN's pre-game text is the start time in Eastern; we already show it in local time.
                    GameState.Upcoming -> g.broadcasts.firstOrNull()?.let { Text("On $it", style = MaterialTheme.typography.titleSmall, color = Hub.TextDim) }
                    GameState.Final -> Text(g.detail.ifBlank { "Final" }, style = MaterialTheme.typography.titleSmall, color = Hub.TextDim)
                }
            }
            HeaderTeam(g.home, fav = g.home.name in favs, Modifier.weight(1f), alignEnd = true)
        }
    }
}

@Composable
private fun HeaderTeam(t: Team, fav: Boolean, modifier: Modifier = Modifier, alignEnd: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start) {
        if (!alignEnd) {
            TeamLogo(t, 72.dp)
            Spacer(Modifier.width(16.dp))
        }
        Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
            Text(t.shortName + if (fav) "  ★" else "", style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(t.name.takeIf { it != t.shortName }, t.record).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = Hub.TextDim, maxLines = 1, textAlign = if (alignEnd) TextAlign.End else TextAlign.Start)
        }
        if (alignEnd) {
            Spacer(Modifier.width(16.dp))
            TeamLogo(t, 72.dp)
        }
    }
}

@Composable
private fun BigScore(score: String, dim: Boolean) {
    Text(
        score,
        style = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.ExtraBold, fontSize = 60.sp, lineHeight = 62.sp, fontFeatureSettings = "tnum"),
        color = if (dim) Hub.TextFaint else Hub.Text,
    )
}

/**
 * A titled panel that can take focus (a thin outline shows it), so the D-pad can scroll the
 * page down to it on a TV even though nothing inside is clickable.
 */
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .onFocusChanged {
                if (it.isFocused && !focused) SoundFx.move()
                focused = it.isFocused
            }
            .focusable()
            .background(Hub.Surface.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
            .border(BorderStroke(2.dp, if (focused) Hub.Text.copy(alpha = 0.6f) else Color.Transparent), RoundedCornerShape(18.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.TextFaint)
        content()
    }
}
