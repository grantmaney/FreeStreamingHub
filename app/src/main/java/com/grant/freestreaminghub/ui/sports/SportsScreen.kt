package com.grant.freestreaminghub.ui.sports

import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import com.grant.freestreaminghub.ui.theme.Manrope
import androidx.tv.material3.Border
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.Channel
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveFeedResult
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.MediaDataSources
import androidx.activity.compose.BackHandler
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.StreamingApps
import com.grant.freestreaminghub.data.WatchProvider
import com.grant.freestreaminghub.ui.components.Badge
import com.grant.freestreaminghub.ui.components.HubBackground
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.components.SectionTitle
import com.grant.freestreaminghub.ui.components.hubCardBorder
import com.grant.freestreaminghub.ui.components.hubCardGlow
import com.grant.freestreaminghub.ui.detail.AppLauncher
import com.grant.freestreaminghub.ui.detail.LaunchResult
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.focus.onFocusChanged
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.ui.components.SoundFx
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

data class SportsUiState(
    val league: League? = null,
    val games: List<Game> = emptyList(),
    val loading: Boolean = true,
    val updatedAt: Long = 0,
    /** Live streams from SPORTS_STREAM_FEED_URL; null until the first fetch finishes. */
    val streams: LiveFeedResult? = null,
    /** Multi-View pick mode: OK on a live stream card adds it to [picked] instead of playing it. */
    val picking: Boolean = false,
    /** Event ids picked for Multi-View, in the order they were picked (that's their box order). */
    val picked: List<String> = emptyList(),
)

class SportsViewModel : ViewModel() {
    private val _state = MutableStateFlow(SportsUiState())
    val state: StateFlow<SportsUiState> = _state.asStateFlow()

    init {
        // Live scores: refresh every 30 s while the page is open (the live feed updates about
        // that often). Stops automatically when you leave the page.
        viewModelScope.launch {
            while (true) {
                refresh()
                delay(30_000)
            }
        }
        // The stream feed changes less often: every 5 minutes, in its own loop so a slow
        // feed never holds up the scores.
        viewModelScope.launch {
            while (true) {
                loadStreams(force = _state.value.streams != null)
                if (_state.value.streams is LiveFeedResult.NotConfigured) break
                delay(5 * 60_000)
            }
        }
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

    /** Adds or removes a stream from the Multi-View picks (at most 4). Returns false if it was already full. */
    fun togglePick(id: String): Boolean {
        val current = _state.value.picked
        if (id !in current && current.size >= MediaDataSources.MAX_MULTI_VIEW) return false
        _state.update { it.copy(picked = if (id in it.picked) it.picked - id else it.picked + id) }
        return true
    }

    /** Teams you follow: their games get a row of their own at the top, and a star. */
    val favorites: StateFlow<Set<String>> = HubApp.settings.favoriteTeams
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun toggleFavorite(team: String) {
        val follow = team !in favorites.value
        viewModelScope.launch { HubApp.settings.setFavoriteTeam(team, follow) }
    }

    fun setLeague(league: League?) {
        _state.update { it.copy(league = league, loading = true) }
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh() {
        val leagues = _state.value.league?.let { listOf(it) } ?: League.entries
        val games = Sports.games(leagues)
        // "Updated Xs ago" only moves forward when the fetch actually worked.
        _state.update { it.copy(games = games, loading = false, updatedAt = if (Sports.lastFetchFailed) it.updatedAt else System.currentTimeMillis()) }
    }
}

private val TimeFmt = DateTimeFormatter.ofPattern("h:mm a")
private val DayFmt = DateTimeFormatter.ofPattern("EEE MMM d")

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SportsScreen(
    onPlayStream: (LiveEvent) -> Unit,
    onMultiView: (List<LiveEvent>) -> Unit,
    viewModel: SportsViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favs by viewModel.favorites.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Game?>(null) }
    val today = LocalDate.now()

    val live = state.games.filter { it.state == GameState.Live }
    val todayGames = state.games.filter { it.state == GameState.Upcoming && (it.start?.toLocalDate() ?: today) == today }.sortedBy { it.start }
    val later = state.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate()?.isAfter(today) == true }.sortedBy { it.start }
    val results = state.games.filter { it.state == GameState.Final }.sortedByDescending { it.start }
    // Your teams: live first, then the next games, then recent results.
    val mine = state.games.filter { it.home in favs || it.away in favs }
        .sortedWith(compareBy<Game> { it.state.ordinal }.thenBy { (it.start?.toEpochSecond() ?: 0L) * (if (it.state == GameState.Final) -1 else 1) })

    // Live streams, one row per category, filtered by the league chip when it matches.
    val streamRows = (state.streams as? LiveFeedResult.Loaded)?.events.orEmpty()
        .filter { e -> state.league.let { it == null || e.category.equals(it.label, ignoreCase = true) || e.category.equals(it.name, ignoreCase = true) } }
        .groupBy { it.category }
        .toList()
        // Rows with something live right now come first; then the usual league order.
        .sortedWith(
            compareByDescending<Pair<String, List<LiveEvent>>> { (_, events) -> events.any { it.isBroadcast } }
                .thenBy { (cat, _) -> League.entries.indexOfFirst { it.label.equals(cat, true) || it.name.equals(cat, true) }.let { if (it < 0) Int.MAX_VALUE else it } },
        )
        // Inside a row: live broadcasts first, placeholders after.
        .map { (cat, events) -> cat to events.sortedByDescending { it.isBroadcast } }
    val allStreams = (state.streams as? LiveFeedResult.Loaded)?.events.orEmpty()
    val broadcastCount = allStreams.count { it.isBroadcast }
    // Back leaves pick mode before it leaves the page.
    BackHandler(enabled = state.picking) { viewModel.setPicking(false) }

    val firstChip = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstChip.requestFocus() } }

    HubBackground {
        LazyColumn(contentPadding = PaddingValues(vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
            item(key = "header") {
                Column(Modifier.padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sports", style = MaterialTheme.typography.displaySmall)
                        Spacer(Modifier.width(20.dp))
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
                                modifier = if (i == 0) Modifier.focusRequester(firstChip) else Modifier,
                            ) { Text(l?.label ?: "All sports") }
                        }
                    }
                    if (broadcastCount >= 2) {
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
                state.loading && state.games.isEmpty() -> item { Hint("Loading scores…") }
                live.isEmpty() && todayGames.isEmpty() && later.isEmpty() && results.isEmpty() && Sports.lastFetchFailed ->
                    item { Hint("Couldn't reach the scores service. Trying again in 30 seconds.") }
                live.isEmpty() && todayGames.isEmpty() && later.isEmpty() && results.isEmpty() ->
                    item { Hint("No games today or tomorrow for this selection.") }
            }
            streamRows.forEach { (category, events) ->
                item(key = "streams-$category") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle("Live streams · $category", Modifier.padding(start = 56.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(22.dp),
                        ) {
                            items(events, key = { it.id }) { e ->
                                StreamCard(e, pickNumber = if (state.picking) state.picked.indexOf(e.id) else null) {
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
            if (mine.isNotEmpty()) {
                item(key = "mine") {
                    GameRow("\u2605  Your teams", mine) { g -> Scoreboard(g, big = g.state == GameState.Live, favs = favs) { selected = g } }
                }
            } else if (favs.isNotEmpty() && !state.loading) {
                item(key = "mine-empty") { Hint("\u2605  Your teams (${favs.size}) have no games today or tomorrow${state.league?.let { " in ${it.label}" } ?: ""}.") }
            }
            if (live.isNotEmpty()) {
                item(key = "live") {
                    GameRow("Live now", live) { g -> Scoreboard(g, big = true, favs = favs) { selected = g } }
                }
            }
            if (todayGames.isNotEmpty()) item(key = "today") { GameRow("Later today", todayGames) { g -> Scoreboard(g, favs = favs) { selected = g } } }
            if (later.isNotEmpty()) item(key = "later") { GameRow("Coming up", later) { g -> Scoreboard(g, favs = favs) { selected = g } } }
            if (results.isNotEmpty()) item(key = "final") { GameRow("Final scores", results) { g -> Scoreboard(g, favs = favs) { selected = g } } }
            item(key = "credit") {
                Text(
                    "Scores from TheSportsDB.com · live scores refresh every 30 seconds · open a game to follow its teams",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hub.TextFaint,
                    modifier = Modifier.padding(horizontal = 56.dp),
                )
            }
        }
    }

    selected?.let { sel ->
        // Keep the dialog's score live too.
        val fresh = state.games.firstOrNull { it.id == sel.id } ?: sel
        GameDialog(fresh, favs, onToggleFavorite = viewModel::toggleFavorite, onDismiss = { selected = null })
    }
}

@Composable
private fun GameRow(title: String, games: List<Game>, card: @Composable (Game) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title, Modifier.padding(start = 56.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(games, key = { it.id }) { card(it) }
        }
    }
}

/**
 * A stream from the feed. A live broadcast shows the LIVE pill and plays on OK. A placeholder
 * (a web page, usually an event that hasn't started) is dimmed with an "Upcoming" tag; OK re-checks the feed.
 * [pickNumber] is set in Multi-View pick mode: -1 = not picked, 0..3 = its box.
 */
@Composable
private fun StreamCard(e: LiveEvent, pickNumber: Int? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val picked = pickNumber != null && pickNumber >= 0
    Card(
        onClick = {
            SoundFx.select()
            onClick()
        },
        modifier = Modifier.size(width = 340.dp, height = 176.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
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
                Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Hub.Red.copy(alpha = 0.18f), Color.Transparent), center = Offset(0f, 0f), radius = 700f)))
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.category.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    when {
                        picked -> Badge("\u2713  Box ${pickNumber!! + 1}", color = Hub.Red, textColor = Color.White)
                        e.isBroadcast -> LivePill("LIVE")
                        else -> Badge("UPCOMING", color = Hub.SurfaceHigh, textColor = Hub.TextDim)
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    e.logo?.let {
                        AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.width(14.dp))
                    }
                    Text(e.title, style = MaterialTheme.typography.titleLarge, color = if (e.isBroadcast) Hub.Text else Hub.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    when {
                        !e.isBroadcast -> if (pickNumber != null) "Not streaming yet" else "Not streaming yet  \u00B7  OK to check again"
                        pickNumber == null -> "\u25B6  Watch here"
                        picked -> "OK to remove from Multi-View"
                        else -> "OK to add to Multi-View"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Hub.TextFaint,
                    modifier = Modifier.padding(top = 8.dp),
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
            SecondaryButton("\u229E  Multi-View", onStart, Modifier.focusRequester(first))
            Text("Watch 2 to 4 live streams at once", style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint)
        } else {
            if (pickedCount >= 2) PrimaryButton("Watch $pickedCount together", onWatch, Modifier.focusRequester(first))
            SecondaryButton("Cancel", onCancel, if (pickedCount >= 2) Modifier else Modifier.focusRequester(first))
            Text(
                "Pick up to ${MediaDataSources.MAX_MULTI_VIEW} live streams below  \u00B7  $pickedCount picked",
                style = MaterialTheme.typography.bodySmall,
                color = Hub.TextDim,
            )
        }
    }
}

/** A red "LIVE" pill with a softly pulsing dot. */
@Composable
internal fun LivePill(text: String) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val a by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Row(
        Modifier.background(Hub.Red, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(Color.White.copy(alpha = a), CircleShape))
        Spacer(Modifier.width(7.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

/** "Updated 12s ago", ticking every second. */
@Composable
private fun UpdatedAgo(at: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    if (at <= 0) return
    val secs = ((now - at) / 1000).coerceAtLeast(0)
    Text(
        if (secs < 60) "Updated ${secs}s ago" else "Updated ${secs / 60}m ago",
        style = MaterialTheme.typography.labelMedium,
        color = Hub.TextFaint,
    )
}

/**
 * A scoreboard card: team logos and names on the left, big scores on the right. The leading
 * team is bright and the other dimmed; a score that just changed flashes gold for a moment.
 * [big] cards (live games) are larger with 54sp scores.
 */
@Composable
private fun Scoreboard(g: Game, big: Boolean = false, favs: Set<String> = emptySet(), onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val w = if (big) 440.dp else 340.dp
    val h = if (big) 230.dp else 176.dp
    Card(
        onClick = {
            SoundFx.select()
            onClick()
        },
        modifier = Modifier.size(width = w, height = h).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.05f),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Hub.Text), shape = shape)),
        glow = hubCardGlow(),
        colors = CardDefaults.colors(containerColor = Hub.Surface),
    ) {
        Box(Modifier.fillMaxSize()) {
            // A clean dark card with a faint glow in the corner; live games glow red.
            val tint = if (g.state == GameState.Live) Hub.Red else Hub.Violet
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(tint.copy(alpha = 0.18f), Color.Transparent), center = Offset(0f, 0f), radius = 700f)))
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.league.label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.TextDim)
                    Spacer(Modifier.weight(1f))
                    when (g.state) {
                        GameState.Live -> LivePill(listOfNotNull("LIVE", periodLabel(g.statusText)).joinToString(" · "))
                        GameState.Final -> Badge("FINAL", color = Hub.SurfaceHigh, textColor = Hub.Text)
                        GameState.Upcoming -> Badge(startLabel(g), color = Hub.Cyan)
                    }
                }
                Spacer(Modifier.weight(1f))
                val showScores = g.state != GameState.Upcoming
                val a = g.awayScore?.toIntOrNull()
                val hs = g.homeScore?.toIntOrNull()
                TeamScoreLine(g.away, g.awayBadge, if (showScores) (g.awayScore ?: "0") else null, leading = a == null || hs == null || a >= hs, big = big, fav = g.away in favs)
                Spacer(Modifier.height(if (big) 10.dp else 6.dp))
                TeamScoreLine(g.home, g.homeBadge, if (showScores) (g.homeScore ?: "0") else null, leading = a == null || hs == null || hs >= a, big = big, fav = g.home in favs)
            }
        }
    }
}

@Composable
private fun TeamScoreLine(name: String, badge: String?, score: String?, leading: Boolean, big: Boolean, fav: Boolean = false) {
    val dim = if (leading) Hub.Text else Hub.TextFaint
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
    val scoreColor = lerp(dim, Hub.Gold, flash.value)
    val logo = if (big) 46.dp else 36.dp
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(logo).background(Color.White.copy(alpha = 0.07f), CircleShape), contentAlignment = Alignment.Center) {
            AsyncImage(model = badge, contentDescription = name, modifier = Modifier.size(logo - 8.dp))
        }
        Spacer(Modifier.width(14.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                style = if (big) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                color = dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (fav) Text("  \u2605", color = Hub.Gold, style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall)
        }
        if (score != null) {
            Text(
                score,
                style = TextStyle(
                    fontFamily = Manrope,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = if (big) 54.sp else 38.sp,
                    lineHeight = if (big) 56.sp else 40.sp,
                    fontFeatureSettings = "tnum", // digits all the same width, so scores don't wobble
                ),
                color = scoreColor,
            )
        }
    }
}

/** Feed codes to short labels: "IN5" -> "INN 5", "Q3" -> "Q3", "P2" -> "P2", "HT" -> "HALF". Unknown codes are hidden. */
private fun periodLabel(status: String): String? {
    val s = status.uppercase().trim()
    return when {
        Regex("IN\\d+").matches(s) -> "INN " + s.removePrefix("IN")
        Regex("Q\\d").matches(s) || Regex("P\\d").matches(s) || s == "OT" -> s
        s == "HT" -> "HALF"
        Regex("\\d+'?").matches(s) -> s.removeSuffix("'") + "'"
        else -> null
    }
}

private fun startLabel(g: Game): String {
    val s = g.start ?: return "SOON"
    val today = LocalDate.now()
    val day = when (s.toLocalDate()) {
        today -> ""
        today.plusDays(1) -> "TMRW "
        else -> s.format(DayFmt).uppercase() + " "
    }
    return day + s.format(TimeFmt)
}

/**
 * Where to watch a game. Shows any US channels TheSportsDB lists, then the apps that usually
 * carry the league. Each app button opens that app (or offers it on Google Play).
 */
@Composable
private fun GameDialog(g: Game, favs: Set<String>, onToggleFavorite: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var channels by remember { mutableStateOf<List<Channel>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(g.id) { channels = Sports.channels(g.id) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val us = channels.orEmpty().filter { it.country == "United States" }
    // Apps: those implied by US channels first, then the league's usual homes.
    val apps = (us.mapNotNull { channelApp(it.name) } + g.league.usuallyOn).distinct()

    // Wider than the platform default, so the app and follow buttons fit on fewer lines.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .width(780.dp)
                .background(Hub.Surface, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(g.league.label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.Cyan)
            Text("${g.away} at ${g.home}", style = MaterialTheme.typography.headlineSmall)
            Text(
                listOfNotNull(
                    when (g.state) {
                        GameState.Live -> "Live now · ${g.awayScore ?: 0}–${g.homeScore ?: 0}"
                        GameState.Final -> "Final · ${g.awayScore}–${g.homeScore}"
                        GameState.Upcoming -> g.start?.format(DateTimeFormatter.ofPattern("EEEE, MMM d · h:mm a"))
                    },
                    g.venue,
                ).joinToString("  ·  "),
                style = MaterialTheme.typography.bodyMedium,
                color = Hub.TextDim,
            )
            Text(
                when {
                    channels == null -> "Checking TV listings…"
                    us.isNotEmpty() -> "On TV: " + us.joinToString(", ") { it.name }
                    else -> "No US channel listed yet. These apps usually carry ${g.league.label}:"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            // Wraps onto a second line instead of running off the edge.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(4.dp)) {
                apps.forEachIndexed { i, name ->
                    SecondaryButton(name, onClick = {
                        when (val r = AppLauncher.open(context, WatchProvider(0, name))) {
                            LaunchResult.Opened -> onDismiss()
                            is LaunchResult.NotInstalled -> AppLauncher.openStorePage(context, r.app.packageName)
                            is LaunchResult.UnknownApp -> message = "No TV app known for $name."
                        }
                    }, modifier = if (i == 0 && g.highlightsUrl == null) Modifier.focusRequester(focus) else Modifier)
                }
            }
            Text("FOLLOW", style = MaterialTheme.typography.labelSmall, color = Hub.TextFaint, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(4.dp)) {
                listOf(g.away, g.home).forEach { team ->
                    val on = team in favs
                    SecondaryButton(if (on) "\u2605  $team" else "\u2606  $team", onClick = { onToggleFavorite(team) })
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Hub.Gold) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                g.highlightsUrl?.let { url ->
                    PrimaryButton("▶  Watch highlights", {
                        // Official highlight videos on YouTube; open them in the YouTube app.
                        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }.onFailure { message = "Couldn't open YouTube." }
                    }, Modifier.focusRequester(focus))
                }
                SecondaryButton("Close", onDismiss)
            }
            Text(
                "Availability depends on your subscriptions and local blackouts.",
                style = MaterialTheme.typography.bodySmall,
                color = Hub.TextFaint,
                textAlign = TextAlign.Start,
            )
        }
    }
}

/** Maps a US TV channel to the app that streams it, when there's an obvious one. */
private fun channelApp(channel: String): String? {
    val c = channel.lowercase()
    return when {
        "espn" in c || c == "abc" -> "ESPN"
        "prime" in c || "amazon" in c -> "Prime Video"
        "peacock" in c || c.startsWith("nbc") -> "Peacock"
        c.startsWith("cbs") || "paramount" in c -> "Paramount+"
        "apple" in c -> "Apple TV"
        c in setOf("tnt", "tbs", "trutv") -> "HBO Max"
        "mlb" in c -> "MLB"
        "nba" in c && "tv" !in c -> "NBA"
        "nhl" in c -> "NHL"
        "nfl+" in c -> "NFL"
        c.startsWith("fox") || c.startsWith("fs1") -> "FOX Sports"
        "youtube" in c || "nfl network" in c || "nba tv" in c -> "YouTube TV"
        else -> null
    }.takeIf { it == null || StreamingApps.appFor(it) != null }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = Hub.TextDim, modifier = Modifier.padding(horizontal = 56.dp))
}

