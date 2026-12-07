package com.grant.freestreaminghub.ui.sports

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.gameForStream
import com.grant.freestreaminghub.data.StreamingApps
import com.grant.freestreaminghub.data.Team
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val TimeFmt = DateTimeFormatter.ofPattern("h:mm a")
private val DayFmt = DateTimeFormatter.ofPattern("EEE MMM d")

/** A red "LIVE" pill with a softly pulsing dot. */
@Composable
internal fun LivePill(text: String, modifier: Modifier = Modifier) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val a by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Row(
        modifier.background(Hub.Red, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(Color.White.copy(alpha = a), CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
    }
}

/** "Updated 12s ago", ticking every second. */
@Composable
internal fun UpdatedAgo(at: Long) {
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
        maxLines = 1,
        softWrap = false,
    )
}

/** A team logo on a faint round backdrop (dark logos stay visible on the dark cards). */
@Composable
internal fun TeamLogo(team: Team, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(Color.White.copy(alpha = 0.07f), CircleShape), contentAlignment = Alignment.Center) {
        AsyncImage(model = team.logo, contentDescription = team.name, modifier = Modifier.size(size * 0.78f))
    }
}

/** "Final", "Final/OT" or "Final - Pens": ESPN's soccer "FT" reads as "Final" like every other sport. */
internal fun finalLabel(g: Game): String = when {
    g.detail.isBlank() || g.detail.equals("FT", ignoreCase = true) -> "Final"
    g.detail.startsWith("FT", ignoreCase = true) -> "Final" + g.detail.drop(2)
    else -> g.detail
}

/** "7:05 PM", "Tomorrow 1:10 PM", or "Sat Oct 10 12:30 PM". */
internal fun startLabel(g: Game): String {
    val s = g.start ?: return "SOON"
    val today = LocalDate.now()
    val day = when (s.toLocalDate()) {
        today -> ""
        today.plusDays(1) -> "Tomorrow "
        else -> s.format(DayFmt) + " "
    }
    return day + s.format(TimeFmt)
}

/** A one-line "what's going on" for cards: "Top 7th · 2 on, 1 out", "3rd & 4 at NE 35", "Q3 5:32". */
internal fun situationLine(g: Game): String? {
    if (g.state != GameState.Live) return null
    val s = g.situation
    val bases = s?.let { listOf(it.onFirst, it.onSecond, it.onThird).count { b -> b } } ?: 0
    return when {
        s?.outs != null -> buildString {
            append(if (bases == 0) "Bases empty" else "$bases on")
            append(", ${s.outs} out")
            if (s.outs != 1) append("s")
        }
        s?.downDistance != null -> s.downDistance
        else -> null
    }
}

/**
 * Apps to offer for a game, from its own TV listings: every app that carries one of its channels,
 * the network's own app first, then YouTube TV for channels it carries. The league's usual homes
 * only when ESPN lists no channel we know. (Until 2026-12-06 the league's list was always added,
 * so Sunday night football on NBC also offered Prime Video.)
 */
internal fun appsFor(g: Game): List<String> {
    val fromChannels = g.broadcasts.flatMap(::channelApps).distinct()
    return fromChannels.ifEmpty { g.league.usuallyOn.filter { StreamingApps.appFor(it) != null } }
}

/** The first app for a channel (for single-app uses), or null. */
internal fun channelApp(channel: String): String? = channelApps(channel).firstOrNull()

/**
 * The apps that stream a US TV channel or service, best first. YouTube TV is included for the
 * broadcast and cable networks it carries (it has ABC, CBS, FOX, NBC, ESPN's networks, FS1, TNT,
 * the league networks, Big Ten, SEC and ACC Networks, CBS Sports Network, USA, The CW); not for
 * streaming-only services (ESPN+, Prime Video, Peacock exclusives, Apple TV, Netflix) or
 * regional sports networks.
 */
internal fun channelApps(channel: String): List<String> {
    val c = channel.lowercase().trim()
    val yt = "YouTube TV"
    val apps = when {
        // Streaming-only first: "ESPN+" must not read as ESPN the channel, "Prime Video (Local)" is Prime.
        c == "espn+" || c.endsWith("+") && (c.startsWith("secn") || c.startsWith("accn")) || c == "accnx" -> listOf("ESPN")
        "prime" in c || "amazon" in c -> listOf("Prime Video")
        "peacock" in c -> listOf("Peacock")
        "netflix" in c -> listOf("Netflix")
        "apple" in c || "mls season pass" in c -> listOf("Apple TV")
        "paramount" in c -> listOf("Paramount+")
        "youtube" in c -> listOf(yt)
        "nfl+" in c -> listOf("NFL")
        // ESPN's networks and ABC: the ESPN app (TV provider sign-in) or YouTube TV.
        c.startsWith("espn") || c == "abc" || "sec network" in c || c == "secn" || "acc network" in c || c == "accn" || "longhorn" in c -> listOf("ESPN", yt)
        c == "nbc" || c.startsWith("nbc ") && "sports" !in c -> listOf("Peacock", "NBC", yt)
        c == "usa net" || c == "usa network" || c == "usa" -> listOf(yt, "Peacock")
        c == "cbs" -> listOf("Paramount+", "CBS", yt)
        c == "cbssn" || "cbs sports" in c -> listOf(yt)
        c == "fox" || c == "fs1" || c == "fs2" || c == "btn" || "big ten" in c || "fox sports" in c || "fox one" in c -> listOf("FOX Sports", yt)
        c in setOf("tnt", "tbs", "trutv", "max", "hbo max", "tnt sports") -> listOf("HBO Max", yt)
        c == "cw" || c == "the cw" -> listOf("The CW", yt)
        "nfl net" in c || "nfl network" in c || "nba tv" in c || "nhl net" in c || "mlb net" in c || c == "golf" -> listOf(yt)
        "mlb.tv" in c -> listOf("MLB")
        "nba league pass" in c -> listOf("NBA")
        else -> emptyList()
    }
    return apps.filter { StreamingApps.appFor(it) != null }
}

/**
 * The game a feed stream is showing, kept fresh: looked up on ESPN's boards by matching team
 * names, then refreshed every 15 s while live (every minute otherwise). Null if no game matches.
 */
@Composable
internal fun rememberGameFor(event: LiveEvent): Game? {
    val game by produceState<Game?>(null, event.id) {
        while (true) {
            value = gameForStream(event, Sports.games())
            delay(if (value?.state == GameState.Live) 15_000 else 60_000)
        }
    }
    return game
}

/**
 * A TV-style score bug for the corner of a live stream: both teams with logos and scores, and
 * the inning/quarter plus outs or down and distance. [compact] drops the situation line (for
 * small Multi-View boxes).
 */
@Composable
internal fun ScoreBug(g: Game, modifier: Modifier = Modifier, compact: Boolean = false) {
    // Compact (Multi-View): about half size, flush in the box's top-right corner, so only the
    // corner touching the picture is rounded.
    val shape = if (compact) RoundedCornerShape(bottomStart = 8.dp) else RoundedCornerShape(12.dp)
    val textSize = if (compact) 10.sp else 14.sp
    val scoreSize = if (compact) 12.sp else 18.sp
    Column(
        modifier
            .background(Color.Black.copy(alpha = 0.72f), shape)
            .padding(horizontal = if (compact) 6.dp else 12.dp, vertical = if (compact) 3.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf(g.away, g.home).forEachIndexed { i, t ->
                if (i == 1) Spacer(Modifier.width(if (compact) 7.dp else 14.dp))
                TeamLogo(t, if (compact) 13.dp else 26.dp)
                Spacer(Modifier.width(if (compact) 3.dp else 6.dp))
                Text(t.abbr, style = MaterialTheme.typography.labelLarge.copy(fontSize = textSize, lineHeight = textSize), color = Color.White)
                Spacer(Modifier.width(if (compact) 4.dp else 8.dp))
                Text(
                    t.score ?: "0",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = scoreSize, lineHeight = scoreSize, fontFeatureSettings = "tnum"),
                    color = Color.White,
                )
            }
            Spacer(Modifier.width(if (compact) 7.dp else 14.dp))
            Text(
                when (g.state) {
                    GameState.Final -> "Final"
                    GameState.Upcoming -> startLabel(g)
                    GameState.Live -> g.detail
                },
                style = MaterialTheme.typography.labelMedium.copy(fontSize = textSize, lineHeight = textSize),
                color = if (g.state == GameState.Live) Hub.Gold else Hub.TextDim,
                maxLines = 1,
            )
        }
        if (!compact) situationLine(g)?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = Hub.TextDim, maxLines = 1)
        }
    }
}
