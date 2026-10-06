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

data class SportsUiState(
    val league: League? = null,
    val games: List<Game> = emptyList(),
    val loading: Boolean = true,
    val updatedAt: Long = 0,
)

class SportsViewModel : ViewModel() {
    private val _state = MutableStateFlow(SportsUiState())
    val state: StateFlow<SportsUiState> = _state.asStateFlow()

    init {
        // Refresh every 2 minutes while the screen is open, so live scores keep moving
        // (the free feed limits how often we can ask).
        viewModelScope.launch {
            while (true) {
                refresh()
                delay(120_000)
            }
        }
    }

    fun setLeague(league: League?) {
        _state.update { it.copy(league = league, loading = true) }
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh() {
        val leagues = _state.value.league?.let { listOf(it) } ?: League.entries
        val games = Sports.games(leagues)
        _state.update { it.copy(games = games, loading = false, updatedAt = System.currentTimeMillis()) }
    }
}

private val TimeFmt = DateTimeFormatter.ofPattern("h:mm a")
private val DayFmt = DateTimeFormatter.ofPattern("EEE MMM d")

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SportsScreen(viewModel: SportsViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Game?>(null) }
    val today = LocalDate.now()

    val live = state.games.filter { it.state == GameState.Live }
    val todayGames = state.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate() == today }.sortedBy { it.start }
    val later = state.games.filter { it.state == GameState.Upcoming && it.start?.toLocalDate()?.isAfter(today) == true }.sortedBy { it.start }
    val results = state.games.filter { it.state == GameState.Final }.sortedByDescending { it.start }
    val sections = listOf("Live now" to live, "Today" to todayGames, "Coming up" to later, "Final scores" to results)
        .filter { it.second.isNotEmpty() }

    val firstChip = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstChip.requestFocus() } }

    HubBackground {
        LazyColumn(contentPadding = PaddingValues(vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            item(key = "header") {
                Column(Modifier.padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("Sports", style = MaterialTheme.typography.displaySmall)
                        Spacer(Modifier.width(16.dp))
                        if (live.isNotEmpty()) Badge("${live.size} LIVE", Modifier.padding(bottom = 8.dp), color = Hub.Red, textColor = Color.White)
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        val chips = listOf<League?>(null) + League.entries
                        items(chips.size) { i ->
                            val l = chips[i]
                            FilterChip(
                                selected = state.league == l,
                                onClick = { viewModel.setLeague(l) },
                                colors = FilterChipDefaults.colors(selectedContainerColor = Hub.Text, selectedContentColor = Hub.Ink),
                                modifier = if (i == 0) Modifier.focusRequester(firstChip) else Modifier,
                            ) { Text(l?.label ?: "All sports") }
                        }
                    }
                }
            }
            when {
                state.loading && state.games.isEmpty() -> item { Hint("Loading scores…") }
                sections.isEmpty() && Sports.lastFetchFailed -> item { Hint("Couldn't reach the scores service. Trying again in a couple of minutes.") }
                sections.isEmpty() -> item { Hint("No games today or tomorrow for this selection.") }
            }
            sections.forEach { (title, games) ->
                item(key = title) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle(title, Modifier.padding(start = 56.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            items(games, key = { it.id }) { g -> GameCard(g, onClick = { selected = g }) }
                        }
                    }
                }
            }
            item(key = "credit") {
                Text(
                    "Scores and schedules from TheSportsDB.com · updates every 2 minutes",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hub.TextFaint,
                    modifier = Modifier.padding(horizontal = 56.dp),
                )
            }
        }
    }

    selected?.let { GameDialog(it, onDismiss = { selected = null }) }
}

/** A poster-style game card: event art, both teams' logos, and the score or start time. */
@Composable
private fun GameCard(g: Game, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Card(
        onClick = onClick,
        modifier = Modifier.size(width = 320.dp, height = 180.dp),
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.06f),
        border = hubCardBorder(),
        glow = hubCardGlow(),
    ) {
        Box(Modifier.fillMaxSize().background(Hub.Surface)) {
            AsyncImage(model = g.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Hub.Ink.copy(alpha = 0.55f), Hub.Ink.copy(alpha = 0.92f)))))
            Column(Modifier.fillMaxSize().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(g.league.label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Hub.TextDim)
                    Spacer(Modifier.weight(1f))
                    when (g.state) {
                        GameState.Live -> Badge(listOfNotNull("● LIVE", periodLabel(g.statusText)).joinToString(" · "), color = Hub.Red, textColor = Color.White)
                        GameState.Final -> Badge("FINAL", color = Hub.SurfaceHigh, textColor = Hub.Text)
                        GameState.Upcoming -> Badge(startLabel(g), color = Hub.Cyan)
                    }
                }
                Spacer(Modifier.weight(1f))
                TeamLine(g.away, g.awayBadge, g.awayScore ?: g.homeScore?.let { "0" }, g.state != GameState.Upcoming, winner = isWinner(g.awayScore, g.homeScore, g))
                Spacer(Modifier.height(6.dp))
                TeamLine(g.home, g.homeBadge, g.homeScore ?: g.awayScore?.let { "0" }, g.state != GameState.Upcoming, winner = isWinner(g.homeScore, g.awayScore, g))
            }
        }
    }
}

private fun isWinner(mine: String?, theirs: String?, g: Game): Boolean {
    if (g.state != GameState.Final) return true
    val a = mine?.toIntOrNull() ?: return true
    val b = theirs?.toIntOrNull() ?: return true
    return a >= b
}

@Composable
private fun TeamLine(name: String, badge: String?, score: String?, showScore: Boolean, winner: Boolean) {
    val color = if (winner) Hub.Text else Hub.TextFaint
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).background(Color.White.copy(alpha = 0.08f), CircleShape), contentAlignment = Alignment.Center) {
            AsyncImage(model = badge, contentDescription = name, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(name, style = MaterialTheme.typography.titleSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (showScore && score != null) {
            Text(score, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), color = color)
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
private fun GameDialog(g: Game, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var channels by remember { mutableStateOf<List<Channel>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(g.id) { channels = Sports.channels(g.id) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val us = channels.orEmpty().filter { it.country == "United States" }
    // Apps: those implied by US channels first, then the league's usual homes.
    val apps = (us.mapNotNull { channelApp(it.name) } + g.league.usuallyOn).distinct()

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(640.dp).background(Hub.Surface, RoundedCornerShape(24.dp)).padding(28.dp),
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
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)) {
                items(apps.size) { i ->
                    val name = apps[i]
                    val button: @Composable () -> Unit = {
                        SecondaryButton(name, onClick = {
                            when (val r = AppLauncher.open(context, WatchProvider(0, name))) {
                                LaunchResult.Opened -> onDismiss()
                                is LaunchResult.NotInstalled -> AppLauncher.openStorePage(context, r.app.packageName)
                                is LaunchResult.UnknownApp -> message = "No TV app known for $name."
                            }
                        }, modifier = if (i == 0 && g.highlightsUrl == null) Modifier.focusRequester(focus) else Modifier)
                    }
                    button()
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

