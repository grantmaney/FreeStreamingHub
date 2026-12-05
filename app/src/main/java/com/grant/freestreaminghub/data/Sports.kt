package com.grant.freestreaminghub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class Sport { Football, Baseball, Basketball, Hockey, Soccer }

/**
 * Leagues on the Sports page: ESPN's path for each, and the apps that usually carry it in the US
 * (offered when a game has no channel listed). [aliases] are other names a stream feed may use.
 */
enum class League(
    val label: String,
    val path: String,
    val sport: Sport,
    val usuallyOn: List<String>,
    /** NFL and college football list a whole week at a time instead of one day. */
    val weekly: Boolean = false,
    /**
     * Scoreboard queries, merged (one request each). College needs groups, or ESPN returns only
     * ranked teams' games. College football: groups=90 is all of Division I (FBS + FCS) and 35 is
     * Divisions II/III. It was FBS only until 2026-12-05, when FCS playoff and SWAC title games had
     * streams but no game card, so they sat in a College Football row without posters (and, with
     * schools like Montana and Lamar also playing basketball that day, looked like basketball).
     */
    val boardQueries: List<String> = listOf(""),
    val aliases: List<String> = emptyList(),
) {
    NFL("NFL", "football/nfl", Sport.Football, listOf("YouTube TV", "Prime Video", "Peacock", "Paramount+", "ESPN"), weekly = true),
    MLB("MLB", "baseball/mlb", Sport.Baseball, listOf("ESPN", "Apple TV", "YouTube TV", "Peacock")),
    NBA("NBA", "basketball/nba", Sport.Basketball, listOf("ESPN", "Prime Video", "Peacock", "YouTube TV")),
    NHL("NHL", "hockey/nhl", Sport.Hockey, listOf("ESPN", "YouTube TV", "HBO Max")),
    CFB("College Football", "football/college-football", Sport.Football, listOf("ESPN", "YouTube TV", "Peacock", "Paramount+"), weekly = true, boardQueries = listOf("groups=90&limit=400", "groups=35&limit=400"), aliases = listOf("NCAAF", "CFB", "NCAA Football")),
    CBB("College Basketball", "basketball/mens-college-basketball", Sport.Basketball, listOf("ESPN", "Peacock", "Fox One", "Paramount+"), boardQueries = listOf("groups=50&limit=400"), aliases = listOf("NCAAB", "CBB", "NCAA Basketball", "College Basketball")),
    WNBA("WNBA", "basketball/wnba", Sport.Basketball, listOf("ESPN", "Prime Video", "Peacock")),
    MLS("MLS", "soccer/usa.1", Sport.Soccer, listOf("Apple TV")),
    EPL("Premier League", "soccer/eng.1", Sport.Soccer, listOf("Peacock", "YouTube TV"), aliases = listOf("EPL", "English Premier League")),
    ;

    /** True if a stream feed's category ("nfl", "NCAAF", …) means this league. */
    fun matches(category: String): Boolean =
        label.equals(category, true) || name.equals(category, true) || aliases.any { it.equals(category, true) }
}

enum class GameState { Live, Upcoming, Final }

data class Team(
    val id: String,
    /** "San Diego Padres": also the key for favorite teams. */
    val name: String,
    /** "Padres" */
    val shortName: String,
    /** "SD" */
    val abbr: String,
    val logo: String?,
    /** Team color as ARGB, when ESPN has one. */
    val color: Long?,
    /** "91-71" */
    val record: String?,
    val score: String?,
    /** Score per period/inning, in order. */
    val periods: List<String>,
    val winner: Boolean,
    /** Baseball: the probable starting pitcher before the game. */
    val probable: String? = null,
    /** AP/CFP ranking (1-25) for college teams, null when unranked. */
    val rank: Int? = null,
    /** The team's second color as ARGB (team themes use both). */
    val altColor: Long? = null,
)

/**
 * What's happening right now in a live game. Baseball fills the count and bases, football the
 * down, distance and ball position; every sport may have the last play and a win probability.
 */
data class Situation(
    val balls: Int? = null,
    val strikes: Int? = null,
    val outs: Int? = null,
    val onFirst: Boolean = false,
    val onSecond: Boolean = false,
    val onThird: Boolean = false,
    val batter: String? = null,
    val pitcher: String? = null,
    /** "3rd & 4 at NE 35" */
    val downDistance: String? = null,
    /** Team id of the team with the ball. */
    val possessionTeamId: String? = null,
    /** "NE 35": side of the field and yard line. */
    val possessionText: String? = null,
    val isRedZone: Boolean = false,
    val homeTimeouts: Int? = null,
    val awayTimeouts: Int? = null,
    val lastPlay: String? = null,
    /** Home team's chance of winning, 0..1. */
    val homeWinPct: Double? = null,
)

/** One game, ready to draw. Times are in the TV's time zone. */
data class Game(
    val id: String,
    val league: League,
    val away: Team,
    val home: Team,
    val state: GameState,
    /** ESPN's short status: "Top 7th", "Q3 5:32", "Halftime", "Final/10", "10/8 - 8:15 PM EDT". */
    val detail: String,
    val period: Int,
    val clock: String?,
    val start: ZonedDateTime?,
    val venue: String?,
    /** TV and streaming outlets: "FS1", "Prime Video". */
    val broadcasts: List<String>,
    /** "NLDS - Game 4 · MIL wins series 3-1" */
    val note: String?,
    /** Betting line before the game, e.g. "DAL -8.5 · O/U 47.5". */
    val odds: String?,
    val situation: Situation?,
) {
    val teams get() = listOf(away, home)
    fun involves(teamNames: Set<String>) = away.name in teamNames || home.name in teamNames
}

/** A team stat side by side: "Total Yards" 257 vs 317. */
data class StatLine(val label: String, val away: String, val home: String)

/** A team's top performer in one category. */
data class Leader(val teamId: String, val category: String, val athlete: String, val value: String, val headshot: String?)

/** A scoring or recent play. */
data class PlayLine(val text: String, val period: String, val clock: String?, val awayScore: String?, val homeScore: String?, val teamId: String?)

/** One division/conference table, e.g. "2026 NL West Standings". */
data class StandingsGroup(val title: String, val columns: List<String>, val rows: List<StandingRow>)

/** A team's line in a standings table; [values] line up with the group's columns. */
data class StandingRow(val teamId: String, val team: String, val values: List<String>)

/** The extras for a game's page: box-score stats, leaders, plays, win probability. */
data class GameSummary(
    val stats: List<StatLine>,
    val leaders: List<Leader>,
    val playsTitle: String,
    val plays: List<PlayLine>,
    val homeWinPct: Double?,
    /** Baseball decisions after the game, e.g. "W" to "A. Ashby". */
    val decisions: List<Pair<String, String>>,
    val attendance: Int?,
    /** Both teams' division standings (one table if they share a division). */
    val standings: List<StandingsGroup> = emptyList(),
    /** "SD wins series 3-1", "LAD leads season series 2-1". */
    val series: String? = null,
    /** ESPN's matchup predictor before the game: the home team's chance to win, 0..1. */
    val predictorHome: Double? = null,
)

/**
 * Scores, schedules, live game situations and box scores from ESPN's public site API
 * (site.api.espn.com). It's free, needs no key, and updates within seconds of each play.
 * It isn't officially documented, so every field is read defensively: a missing one just
 * leaves that part of the screen out instead of failing the whole page.
 *
 * Its own OkHttp client with no interceptors: no other API's keys ever go to ESPN.
 */
object Sports {
    private const val BASE = "https://site.api.espn.com/apis/site/v2/sports/"
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }
    private val json = Json { ignoreUnknownKeys = true }

    private data class Cached<T>(val at: Long, val ttl: Long, val value: T)
    private val boards = ConcurrentHashMap<String, Cached<List<Game>>>()
    private val summaries = ConcurrentHashMap<String, Cached<GameSummary>>()

    /** True when the last refresh couldn't reach ESPN for any league (shown as a hint). */
    @Volatile var lastFetchFailed = false
        private set

    /** When live scores were last fetched (for "Updated 12s ago"). */
    @Volatile var liveUpdatedAt = 0L
        private set

    /**
     * Games for [leagues]: today's (including anything live) plus tomorrow's for daily sports,
     * or the current week for football. Cached per league for 15 s while a game is live, longer
     * otherwise, so the Sports page can ask every 15 s without re-downloading quiet leagues.
     */
    suspend fun games(leagues: List<League> = League.entries): List<Game> = coroutineScope {
        val results = leagues.map { l -> async { leagueGames(l) } }.awaitAll()
        lastFetchFailed = results.all { it == null }
        results.filterNotNull().flatten().distinctBy { it.league to it.id }
    }

    /**
     * Every game on [date] (the TV's local day), for the Scores tab's date strip. Uses the same
     * per-league, per-day cache as [games].
     */
    suspend fun gamesOn(date: LocalDate, leagues: List<League> = League.entries): List<Game> = coroutineScope {
        // ESPN files games by US Eastern day; ask for the day and its neighbors and keep the
        // ones that start on [date] here.
        leagues.flatMap { l -> listOf(date.minusDays(1), date).map { d -> async { board(l, d) } } }
            .awaitAll().filterNotNull().flatten()
            .filter { it.start?.toLocalDate() == date }
            .distinctBy { it.league to it.id }
    }

    /** One game, from the cached boards (refreshed if stale). Null if it's not on them. */
    suspend fun game(league: League, id: String): Game? = leagueGames(league)?.firstOrNull { it.id == id }

    private suspend fun leagueGames(l: League): List<Game>? {
        val current = board(l, null)
        if (l.weekly) return current
        // ESPN's undated board stays on yesterday until late morning (2026-11-06: at 6:49 AM PT it
        // still had Nov 5), so today's games are asked for by date too. The undated board still
        // counts: it carries last night's games that are still live.
        val today = board(l, LocalDate.now())
        val tomorrow = board(l, LocalDate.now().plusDays(1))
        if (current == null && today == null && tomorrow == null) return null
        return (current.orEmpty() + today.orEmpty() + tomorrow.orEmpty()).distinctBy { it.id }
    }

    private suspend fun board(l: League, date: LocalDate?): List<Game>? {
        val key = l.path + (date?.toString() ?: "")
        val cached = boards[key]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.at < cached.ttl) return cached.value
        val parts = coroutineScope {
            l.boardQueries.map { extra ->
                async {
                    val query = listOfNotNull(date?.let { "dates=" + it.format(DateTimeFormatter.BASIC_ISO_DATE) }, extra.ifBlank { null })
                    val url = BASE + l.path + "/scoreboard" + (if (query.isEmpty()) "" else "?" + query.joinToString("&"))
                    // Parsed off the main thread so scrolling stays smooth while scores refresh.
                    runCatching { fetch(url).let { withContext(Dispatchers.Default) { parseBoard(it, l) } } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                }
            }.awaitAll()
        }
        // All parts or nothing: a half board would drop games (and their streams' cards) until the next refresh.
        val fresh = if (parts.any { it == null }) null else parts.filterNotNull().flatten().distinctBy { it.id }
        if (fresh != null) {
            boards[key] = Cached(now, ttlFor(fresh, date), fresh)
            if (date == null) liveUpdatedAt = now
            return fresh
        }
        return cached?.value
    }

    /** Live games: 15 s. A game about to start: 30 s. Tomorrow's list: 10 min. Otherwise 2 min. */
    private fun ttlFor(games: List<Game>, date: LocalDate?): Long {
        val soon = ZonedDateTime.now().plusMinutes(20)
        return when {
            games.any { it.state == GameState.Live } -> 15_000
            games.any { it.state == GameState.Upcoming && it.start?.isBefore(soon) == true } -> 30_000
            date != null -> 600_000
            else -> 120_000
        }
    }

    private val teamLists = ConcurrentHashMap<League, List<Team>>()

    /**
     * Every team in [league] (A to Z), for picking teams to follow. College football is cut down
     * to the FBS (about 135 teams instead of 760) using ESPN's core API. Kept for the session.
     */
    suspend fun teams(league: League): List<Team>? {
        teamLists[league]?.let { return it }
        val root = runCatching { fetch(BASE + league.path + "/teams?limit=1000") }.getOrNull() ?: return null
        var teams = root.arr("sports")?.firstOrNull().arr("leagues")?.firstOrNull().arr("teams").orEmpty().mapNotNull { e ->
            val t = e.obj("team") ?: return@mapNotNull null
            if (t.bool("isActive") == false) return@mapNotNull null
            Team(
                id = t.str("id") ?: return@mapNotNull null,
                name = t.str("displayName") ?: return@mapNotNull null,
                shortName = t.str("shortDisplayName") ?: t.str("name").orEmpty(),
                abbr = t.str("abbreviation").orEmpty(),
                logo = t.arr("logos")?.firstOrNull().str("href")?.replace("/500/", "/500-dark/"),
                color = t.str("color")?.toLongOrNull(16)?.let { it or 0xFF000000 },
                record = null, score = null, periods = emptyList(), winner = false,
                altColor = t.str("alternateColor")?.toLongOrNull(16)?.let { it or 0xFF000000 },
            )
        }
        if (league == League.CFB) fbsTeamIds()?.let { ids -> teams = teams.filter { it.id in ids } }
        return teams.sortedBy { it.name }.also { teamLists[league] = it }
    }

    /** Ids of the FBS teams this season (or last season early in the year, before it's listed). */
    private suspend fun fbsTeamIds(): Set<String>? {
        val year = LocalDate.now().year
        for (season in listOf(year, year - 1)) {
            val url = "https://sports.core.api.espn.com/v2/sports/football/leagues/college-football/seasons/$season/types/2/groups/80/teams?limit=300"
            val ids = runCatching { fetch(url) }.getOrNull()?.arr("items").orEmpty()
                .mapNotNull { it.str("\$ref")?.let { ref -> Regex("/teams/(\\d+)").find(ref)?.groupValues?.get(1) } }
                .toSet()
            if (ids.size > 50) return ids
        }
        return null
    }

    /** Box score, leaders and plays for one game. Cached 20 s while live, 5 min otherwise. */
    suspend fun summary(game: Game): GameSummary? {
        val key = game.league.path + game.id
        val cached = summaries[key]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.at < cached.ttl) return cached.value
        val fresh = runCatching { fetch(BASE + game.league.path + "/summary?event=" + game.id).let { withContext(Dispatchers.Default) { parseSummary(it, game) } } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        if (fresh != null) {
            summaries[key] = Cached(now, if (game.state == GameState.Live) 20_000 else 300_000, fresh)
            return fresh
        }
        return cached?.value
    }

    internal suspend fun fetch(url: String): JsonObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            json.parseToJsonElement(r.body.string()) as? JsonObject ?: throw IOException("not an object")
        }
    }

    // ---- Scoreboard ----

    internal fun parseBoard(root: JsonObject, league: League): List<Game> =
        root.arr("events").orEmpty().mapNotNull { (it as? JsonObject)?.let { e -> runCatching { parseEvent(e, league) }.getOrNull() } }

    private fun parseEvent(e: JsonObject, league: League): Game? {
        val comp = e.arr("competitions")?.firstOrNull() as? JsonObject ?: return null
        val competitors = comp.arr("competitors").orEmpty().filterIsInstance<JsonObject>()
        val homeJ = competitors.firstOrNull { it.str("homeAway") == "home" } ?: competitors.getOrNull(0) ?: return null
        val awayJ = competitors.firstOrNull { it.str("homeAway") == "away" } ?: competitors.getOrNull(1) ?: return null
        val status = e.obj("status") ?: comp.obj("status")
        val type = status.obj("type")
        val state = when (type.str("state")) {
            "in" -> GameState.Live
            "post" -> GameState.Final
            else -> GameState.Upcoming
        }
        val broadcasts = (
            comp.arr("broadcasts").orEmpty().flatMap { b -> b.arr("names").orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull } } +
                comp.arr("geoBroadcasts").orEmpty().mapNotNull { it.obj("media").str("shortName") }
            ).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val note = listOfNotNull(
            comp.arr("notes")?.firstOrNull().str("headline"),
            comp.obj("series").str("summary"),
        ).distinct().joinToString(" · ").ifBlank { null }
        val odds = comp.arr("odds")?.firstOrNull()?.let { o ->
            listOfNotNull(o.str("details"), o.str("overUnder")?.let { "O/U $it" }).joinToString(" · ").ifBlank { null }
        }
        return Game(
            id = e.str("id") ?: return null,
            league = league,
            away = parseTeam(awayJ),
            home = parseTeam(homeJ),
            state = state,
            detail = type.str("shortDetail") ?: type.str("detail") ?: "",
            period = status.int("period") ?: 0,
            clock = status.str("displayClock"),
            start = parseTime(e.str("date") ?: comp.str("date")),
            venue = comp.obj("venue").str("fullName"),
            broadcasts = broadcasts,
            note = note,
            odds = odds,
            situation = comp.obj("situation")?.let(::parseSituation),
        )
    }

    private fun parseTeam(c: JsonObject): Team {
        val t = c.obj("team")
        return Team(
            id = c.str("id") ?: t.str("id").orEmpty(),
            name = t.str("displayName") ?: t.str("name").orEmpty(),
            shortName = t.str("shortDisplayName") ?: t.str("name") ?: t.str("abbreviation").orEmpty(),
            abbr = t.str("abbreviation").orEmpty(),
            // ESPN's dark-background logos keep navy and black teams (Yankees, Raiders) visible on our dark cards.
            logo = t.str("logoDark") ?: (t.str("logo") ?: t.arr("logos")?.firstOrNull().str("href"))?.replace("/500/", "/500-dark/"),
            color = t.str("color")?.toLongOrNull(16)?.let { it or 0xFF000000 },
            record = (c.arr("records") ?: c.arr("record"))?.firstOrNull()?.let { it.str("summary") ?: it.str("displayValue") },
            score = c.str("score"),
            periods = c.arr("linescores").orEmpty().map { it.str("displayValue") ?: it.str("value")?.substringBefore(".").orEmpty() },
            winner = c.bool("winner") == true,
            probable = c.arr("probables")?.firstOrNull().obj("athlete").str("shortName"),
            rank = c.obj("curatedRank").int("current")?.takeIf { it in 1..25 },
        )
    }

    private fun parseSituation(s: JsonObject): Situation = Situation(
        balls = s.int("balls"),
        strikes = s.int("strikes"),
        outs = s.int("outs"),
        onFirst = s.bool("onFirst") == true,
        onSecond = s.bool("onSecond") == true,
        onThird = s.bool("onThird") == true,
        batter = s.obj("batter").obj("athlete").str("shortName"),
        pitcher = s.obj("pitcher").obj("athlete").str("shortName"),
        downDistance = s.str("downDistanceText") ?: s.str("shortDownDistanceText"),
        possessionTeamId = s.str("possession"),
        possessionText = s.str("possessionText"),
        isRedZone = s.bool("isRedZone") == true,
        homeTimeouts = s.int("homeTimeouts"),
        awayTimeouts = s.int("awayTimeouts"),
        lastPlay = s.obj("lastPlay").str("text"),
        homeWinPct = s.obj("lastPlay").obj("probability").dbl("homeWinPercentage"),
    )

    // ---- Summary ----

    private fun parseSummary(root: JsonObject, game: Game): GameSummary {
        val box = root.obj("boxscore")
        val teams = box.arr("teams").orEmpty().filterIsInstance<JsonObject>()
        val awayStats = teams.firstOrNull { it.obj("team").str("id") == game.away.id } ?: teams.getOrNull(0)
        val homeStats = teams.firstOrNull { it.obj("team").str("id") == game.home.id } ?: teams.getOrNull(1)
        val stats = if (awayStats != null && homeStats != null) teamStats(game.league.sport, awayStats, homeStats) else emptyList()

        val leaders = root.arr("leaders").orEmpty().flatMap { team ->
            val teamId = team.obj("team").str("id").orEmpty()
            team.arr("leaders").orEmpty().take(3).mapNotNull { cat ->
                val top = cat.arr("leaders")?.firstOrNull() ?: return@mapNotNull null
                val athlete = top.obj("athlete")
                Leader(
                    teamId = teamId,
                    category = cat.str("displayName") ?: cat.str("name").orEmpty(),
                    athlete = athlete.str("shortName") ?: athlete.str("displayName") ?: return@mapNotNull null,
                    value = top.str("displayValue").orEmpty(),
                    headshot = athlete.obj("headshot").str("href") ?: athlete.str("headshot"),
                )
            }
        }

        val (title, plays) = when {
            root.arr("scoringPlays") != null -> "Scoring" to root.arr("scoringPlays").orEmpty().map(::parsePlay).asReversed()
            game.league.sport == Sport.Soccer -> "Key moments" to root.arr("keyEvents").orEmpty().map(::parsePlay).asReversed()
            game.league.sport == Sport.Basketball -> "Latest plays" to root.arr("plays").orEmpty().takeLast(8).map(::parsePlay).asReversed()
            else -> "Scoring" to root.arr("plays").orEmpty().filter { it.bool("scoringPlay") == true }.map(::parsePlay).asReversed()
        }

        val decisions = root.obj("header").arr("competitions")?.firstOrNull().obj("status").arr("featuredAthletes").orEmpty().mapNotNull { f ->
            val who = f.obj("athlete").str("shortName") ?: return@mapNotNull null
            val label = when (f.str("name")) {
                "winningPitcher" -> "W"
                "losingPitcher" -> "L"
                "savingPitcher" -> "SV"
                else -> f.str("abbreviation") ?: return@mapNotNull null
            }
            label to who
        }

        return GameSummary(
            stats = stats,
            leaders = leaders,
            playsTitle = title,
            plays = plays.take(12),
            homeWinPct = root.arr("winprobability")?.lastOrNull().dbl("homeWinPercentage"),
            decisions = decisions,
            attendance = root.obj("gameInfo").int("attendance"),
            standings = parseStandings(root.obj("standings")),
            series = root.arr("seasonseries")?.firstOrNull()?.let { it.str("summary") ?: it.str("shortSummary") },
            predictorHome = root.obj("predictor").obj("homeTeam").dbl("gameProjection")?.div(100),
        )
    }

    /** Columns worth showing, in this order, by ESPN's abbreviation. */
    private val standingColumns = listOf("W", "L", "T", "PCT", "GB", "PF", "PA", "STRK")

    private fun parseStandings(root: JsonObject?): List<StandingsGroup> = root.arr("groups").orEmpty().mapNotNull { g ->
        val entries = g.obj("standings").arr("entries").orEmpty()
        if (entries.isEmpty()) return@mapNotNull null
        val stats = entries.map { e -> e.arr("stats").orEmpty().associate { (it.str("abbreviation") ?: "") to (it.str("displayValue") ?: "") } }
        // Only columns every team has (and skip ties in leagues that never have any).
        val columns = standingColumns.filter { c -> stats.all { c in it } && !(c == "T" && stats.all { it[c] == "0" }) }.take(6)
        StandingsGroup(
            title = (g.str("header") ?: "Standings").replace(Regex("^\\d{4}(-\\d{2})?\\s+"), "").removeSuffix(" Standings"),
            columns = columns,
            rows = entries.mapIndexed { i, e -> StandingRow(e.str("id").orEmpty(), e.str("team").orEmpty(), columns.map { stats[i][it].orEmpty() }) },
        )
    }

    private fun parsePlay(p: JsonElement): PlayLine {
        val period = p.obj("period")
        val periodLabel = period.str("displayValue") ?: period.int("number")?.let { n -> "P$n" }.orEmpty()
        return PlayLine(
            text = p.str("text") ?: p.str("shortText") ?: p.obj("type").str("text").orEmpty(),
            period = periodLabel,
            clock = p.obj("clock").str("displayValue"),
            awayScore = p.str("awayScore"),
            homeScore = p.str("homeScore"),
            teamId = p.obj("team").str("id"),
        )
    }

    /** The stats worth showing for each sport, by ESPN's label (or "group:abbreviation" for baseball). */
    private val curated = mapOf(
        Sport.Football to listOf(
            "Total Yards", "Passing", "Rushing", "1st Downs", "3rd down efficiency", "4th down efficiency",
            "Comp/Att", "Yards per Play", "Red Zone (Made-Att)", "Sacks-Yards Lost", "Turnovers", "Penalties", "Possession",
        ),
        Sport.Basketball to listOf(
            "FG", "Field Goal %", "3PT", "Three Point %", "FT", "Rebounds", "Assists", "Steals", "Blocks",
            "Total Turnovers", "Points in Paint", "Fast Break Points", "Largest Lead",
        ),
        Sport.Hockey to listOf(
            "Shots", "Power Play Goals", "Power Play Opportunities", "Faceoff Win Percent", "Hits",
            "Blocked Shots", "Takeaways", "Giveaways", "Penalty Minutes",
        ),
    )

    private val baseballStats = listOf(
        "batting:H" to "Hits", "batting:HR" to "Home runs", "batting:RBI" to "Runs batted in", "batting:BB" to "Walks",
        "batting:SO" to "Strikeouts", "batting:LOB" to "Left on base", "batting:AVG" to "Batting average",
        "fielding:E" to "Errors", "pitching:P" to "Pitches thrown",
    )

    private fun teamStats(sport: Sport, away: JsonObject, home: JsonObject): List<StatLine> {
        val a = flatStats(away)
        val h = flatStats(home)
        if (sport == Sport.Baseball) {
            return baseballStats.mapNotNull { (key, label) ->
                val av = a[key] ?: return@mapNotNull null
                val hv = h[key] ?: return@mapNotNull null
                StatLine(label, av, hv)
            }
        }
        val wanted = curated[sport]
        val picked = wanted?.mapNotNull { label -> a[label]?.let { av -> h[label]?.let { hv -> StatLine(label, av, hv) } } }.orEmpty()
        if (picked.size >= 4) return picked
        // Unknown layout (or soccer): everything both teams have, up to 14 lines.
        return a.keys.filter { ':' !in it && it in h }.take(14).map { StatLine(it, a.getValue(it), h.getValue(it)) }
    }

    /** "label" -> value for flat stat lists, plus "group:ABBR" -> value for grouped ones (baseball). */
    private fun flatStats(team: JsonObject): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        team.arr("statistics").orEmpty().forEach { s ->
            val group = s.arr("stats")
            if (group != null) {
                val name = s.str("name").orEmpty()
                group.forEach { g ->
                    val abbr = g.str("abbreviation") ?: return@forEach
                    val v = g.str("displayValue") ?: return@forEach
                    out.putIfAbsent("$name:$abbr", v)
                }
            } else {
                val label = s.str("label") ?: s.str("name") ?: return@forEach
                val v = s.str("displayValue") ?: return@forEach
                out.putIfAbsent(label, v)
            }
        }
        return out
    }

    /** "2026-10-07T20:00Z" (UTC) in the TV's time zone. */
    private fun parseTime(s: String?): ZonedDateTime? = s?.let {
        runCatching { Instant.parse(it) }.recoverCatching { _ -> Instant.parse(it.removeSuffix("Z") + ":00Z") }
            .getOrNull()?.atZone(ZoneId.systemDefault())
    }
}

/**
 * The feed stream for this game, if one matches: both teams named in the stream's title (by
 * nickname like "Padres" or full name), in this league or an unlabeled category. Live
 * broadcasts are preferred over placeholders.
 */
/** This game's stream from the feed, or null. Pass the day's [board] so one-team matches can be checked against every other team playing. */
fun Game.findStream(events: List<LiveEvent>, board: List<Game> = listOf(this)): LiveEvent? =
    matchStreams(if (board.any { it.league == league && it.id == id }) board else board + this, events)[league to id]

/** The game a stream is showing, from [board], or null. */
fun gameForStream(event: LiveEvent, board: List<Game>): Game? {
    val key = matchStreams(board, listOf(event)).entries.firstOrNull { it.value != null }?.key ?: return null
    return board.firstOrNull { it.league to it.id == key }
}

/**
 * Pairs games with streams from the feed (league to id → stream; games without one are left out).
 *
 * A stream belongs to a game when its category fits the league (or is "Live" or unknown) and:
 *  1. its title names both teams, or
 *  2. it names one team by a name no other team on [games] uses. A team plays once a day, so
 *     "Sacramento State vs BGSU" is still the Sacramento State game even though "BGSU" isn't a
 *     name ESPN uses. Shared names ("State", "Tigers") never count on their own.
 * Names are compared as whole words, ignoring case and punctuation, with "St" read as "State"
 * and "&" as "and". When a game has several streams, a playable one wins, then one naming both
 * teams.
 */
fun matchStreams(games: List<Game>, events: List<LiveEvent>): Map<Pair<League, String>, LiveEvent> =
    streamsByGame(games, events).mapValues { (_, list) ->
        // A real video link beats a second-site web page, which beats a not-up-yet placeholder.
        list.maxBy { (e, both) -> (if (e.isBroadcast) 2 else 0) + (if (e.isBroadcast && !e.webPage) 2 else 0) + (if (both) 1 else 0) }.first
    }

/**
 * Every stream that belongs to each game (see [matchStreams]), with whether it named both teams.
 * A game can have several (two sources, or a link kept from an earlier list); only one goes on its
 * card, and the others must not show up as streams without a game (2026-11-14).
 */
fun streamsByGame(games: List<Game>, events: List<LiveEvent>): Map<Pair<League, String>, List<Pair<LiveEvent, Boolean>>> {
    val teamKeys = games.flatMap { g -> g.teams.map { (g.league to it.id) to it } }.distinctBy { it.first }
        .associate { (id, team) -> id to team.nameKeys() }
    // Which teams use each name today; a name used by one team only identifies that team.
    val owners = mutableMapOf<String, MutableSet<Pair<League, String>>>()
    teamKeys.forEach { (id, keys) -> keys.forEach { owners.getOrPut(it) { mutableSetOf() } += id } }

    // For each game: (stream, matched by both teams).
    val found = mutableMapOf<Pair<League, String>, MutableList<Pair<LiveEvent, Boolean>>>()
    val soon = ZonedDateTime.now().plusMinutes(90)
    for (e in events) {
        // Fights, races and golf are never a team game, whatever names they share: "UFC 335:
        // Oliveira vs. Lopes" was matched to Grand Canyon (the "Lopes") on 2026-12-05.
        if (notTeamSport(e.category)) continue
        val title = normName(e.title)
        val own = League.entries.firstOrNull { it.matches(e.category) }
        fun named(g: Game, t: Team, uniqueOnly: Boolean): Boolean {
            // A name both teams share (Auburn and LSU are both "Tigers") identifies neither.
            val opponent = g.teams.firstOrNull { it.id != t.id }?.let { teamKeys[g.league to it.id] }.orEmpty()
            return teamKeys[g.league to t.id].orEmpty()
                // Unique within its league: a school plays football and basketball on the same
                // day (Weber State, 2026-12-05), and the stream's category already says which.
                .any { k -> title.hasName(k) && k !in opponent && (!uniqueOnly || owners[k]?.count { it.first == g.league } == 1) }
        }
        fun namesBoth(g: Game) = g.teams.isNotEmpty() && g.teams.all { named(g, it, uniqueOnly = false) }
        val candidates = if (own != null) {
            val fits = games.filter { it.league == own }
            fits.filter(::namesBoth)
                // The site filed it under the wrong sport (college basketball as football): a game
                // in another league that's on now and whose two teams are both named is the one.
                // Checked before one-name matches, or "Utah State vs Montana" filed as football
                // would take Montana's football game.
                .ifEmpty {
                    games.filter { g -> g.league != own && (g.state == GameState.Live || (g.state == GameState.Upcoming && g.start?.isBefore(soon) == true)) && namesBoth(g) }
                }
                .ifEmpty { fits.filter { g -> g.teams.any { named(g, it, uniqueOnly = true) } } }
        } else {
            // A catch-all category ("Live", "Live Sports"): both teams must be named, since one
            // name alone (a player's surname, a city) can belong to anyone.
            games.filter(::namesBoth)
        }
        val both = candidates.filter(::namesBoth)
        // One stream shows one game: if a team is on the board twice (today and tomorrow), the
        // live one, else the next one to start.
        val game = candidates.minWithOrNull(
            compareBy<Game>({ if (it.state == GameState.Live) 0 else if (it.state == GameState.Upcoming) 1 else 2 }, { it.start }),
        ) ?: continue
        found.getOrPut(game.league to game.id) { mutableListOf() } += e to (game in both)
    }
    return found
}

/** Feed categories that are never a team game (fights, racing, golf, tennis, wrestling). */
private val individualSports = setOf(
    "ufc", "mma", "boxing", "fight", "fights", "f1", "formula 1", "formula-1", "nascar", "indycar", "motogp", "racing",
    "pga", "golf", "liv", "tennis", "wwe", "aew", "wrestling", "darts", "snooker",
)

internal fun notTeamSport(category: String): Boolean = category.trim().lowercase() in individualSports

/**
 * Words that make a school name a different school: "South Dakota" inside "South Dakota State",
 * "Arizona" inside "Northern Arizona", "Texas" inside "Texas Tech", "Miami" inside "Miami (OH)".
 * "South Dakota State vs Weber State" was paired with the South Dakota Coyotes game (2026-12-05).
 */
private val longerAfter = setOf("state", "tech", "a", "southern", "christian", "baptist", "wesleyan", "international", "oh", "ohio", "chicago")
private val longerBefore = setOf("north", "south", "east", "west", "northern", "southern", "eastern", "western", "central", "new", "ut")

/** True if this normalized title names [key] ("␠name␠") on its own, not as part of a longer school name. */
internal fun String.hasName(key: String): Boolean {
    var from = 0
    while (true) {
        val at = indexOf(key, from)
        if (at < 0) return false
        from = at + 1
        val after = substring(at + key.length).substringBefore(' ')
        val before = substring(0, at + 1).trimEnd().substringAfterLast(' ')
        // A longer school name around it ("Georgia State" is its own key, so it still finds itself).
        if (after in longerAfter || before in longerBefore) continue
        return true
    }
}

private val stateWord = Regex("""\bst\b\.?""")
private val notAlnum = Regex("[^a-z0-9]+")

/** " sacramento state hornets " style: lower case, words only, padded so `" key "` finds whole words. */
private fun normName(s: String): String =
    " " + s.lowercase().replace("&", " and ").replace(stateWord, "state").replace(notAlnum, " ").trim() + " "

/**
 * A team's names for matching: full ("Indiana Hoosiers"), short ("Indiana"), nickname ("Hoosiers").
 * Remembered per team: every match recomputed them for every team on the boards with regexes, and
 * a Saturday's few hundred teams times each stream in Multi-View's games panel took 10-15 s on the
 * TV (2026-11-07).
 */
private val nameKeyCache = ConcurrentHashMap<String, Set<String>>()

private fun Team.nameKeys(): Set<String> = nameKeyCache.getOrPut("$name\u0000$shortName") {
    listOf(name, shortName, name.substringAfterLast(' ')).map(::normName).filter { it.trim().length >= 3 }.toSet()
}

// ---- Small helpers for reading ESPN's JSON without a schema ----

internal fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
internal fun JsonElement?.arr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray
internal fun JsonElement?.str(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull
internal fun JsonElement?.int(key: String): Int? = str(key)?.toDoubleOrNull()?.toInt()
internal fun JsonElement?.dbl(key: String): Double? = str(key)?.toDoubleOrNull()
internal fun JsonElement?.bool(key: String): Boolean? = str(key)?.toBooleanStrictOrNull()
