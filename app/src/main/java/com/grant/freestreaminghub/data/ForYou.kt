package com.grant.freestreaminghub.data

import kotlin.math.abs

/**
 * What you've watched, kept on the device: how often you played or opened games of each league
 * and each team. Home uses it to pick the game it puts first for you and to order the rest.
 * Nothing leaves the device.
 */
data class WatchLog(val leagues: Map<League, Int> = emptyMap(), val teams: Map<String, Int> = emptyMap()) {
    private val leagueTotal get() = leagues.values.sum()

    /** This league's share of everything you watched (0..1). */
    fun leagueShare(l: League): Double = if (leagueTotal == 0) 0.0 else (leagues[l] ?: 0).toDouble() / leagueTotal

    /** The league you watch most, once there's enough history to say (5+ plays/opens). */
    val topLeague: League? get() = leagues.maxByOrNull { it.value }?.takeIf { leagueTotal >= 5 && it.value * 3 >= leagueTotal }?.key

    fun teamCount(name: String): Int = teams[name] ?: 0

    /** Adds one watch ([weight]: 3 for playing a stream, 1 for opening a game page). */
    fun plus(league: League?, teamNames: List<String>, weight: Int): WatchLog {
        var l = if (league == null) leagues else leagues + (league to (leagues[league] ?: 0) + weight)
        var t = teams + teamNames.associateWith { (teams[it] ?: 0) + weight }
        // Old habits fade: when the log grows big, everything is halved (and tiny counts dropped).
        if (l.values.sum() > 300) {
            l = l.mapValues { it.value / 2 }.filterValues { it > 0 }
            t = t.mapValues { it.value / 2 }.filterValues { it > 0 }
        }
        // Keep the 60 most-watched teams.
        if (t.size > 60) t = t.entries.sortedByDescending { it.value }.take(60).associate { it.key to it.value }
        return WatchLog(l, t)
    }

    /** One line for DataStore: "L:NFL=12;T:Seattle Seahawks=3". */
    fun encode(): String = (leagues.map { "L:${it.key.name}=${it.value}" } + teams.map { "T:${it.key}=${it.value}" }).joinToString(";")

    companion object {
        fun decode(s: String?): WatchLog {
            if (s.isNullOrBlank()) return WatchLog()
            val leagues = mutableMapOf<League, Int>()
            val teams = mutableMapOf<String, Int>()
            s.split(';').forEach { part ->
                val key = part.substringBeforeLast('=')
                val n = part.substringAfterLast('=').toIntOrNull() ?: return@forEach
                when {
                    key.startsWith("L:") -> League.entries.firstOrNull { it.name == key.drop(2) }?.let { leagues[it] = n }
                    key.startsWith("T:") -> teams[key.drop(2)] = n
                }
            }
            return WatchLog(leagues, teams)
        }
    }
}

/**
 * Picks and orders games for you: your teams first, then close games late on, then the teams
 * and leagues you watch most, then games you can stream. Plain functions, so they're tested
 * without a screen (ForYouTest).
 */
object ForYou {
    /** A game chosen for the top of Home and why ("Your team", "Close game · 4th quarter"). */
    data class Pick(val game: Game, val reason: String)

    /** Regulation periods per league (quarters, periods, innings, halves). */
    private fun periods(l: League) = when (l.sport) {
        Sport.Basketball -> if (l == League.CBB) 2 else 4
        Sport.Football -> 4
        Sport.Hockey -> 3
        Sport.Baseball -> 9
        Sport.Soccer -> 2
    }

    /** A margin that's still "a game" in this sport: one score or so. */
    private fun closeMargin(l: League) = when (l.sport) {
        Sport.Football -> 8
        Sport.Basketball -> 6
        Sport.Baseball -> 2
        else -> 1
    }

    private fun margin(g: Game): Int? {
        val a = g.away.score?.toIntOrNull() ?: return null
        val h = g.home.score?.toIntOrNull() ?: return null
        return abs(a - h)
    }

    /** How far through regulation a live game is (0..1; overtime counts as 1). */
    fun progress(g: Game): Double = if (g.state != GameState.Live) 0.0 else (g.period.toDouble() / periods(g.league)).coerceIn(0.0, 1.0)

    /**
     * In the second half or later: periods already played are at least half of regulation (NFL/NBA
     * from the 3rd quarter, college basketball and soccer in the 2nd half, NHL in the 3rd period,
     * MLB from the 6th). Counting the current period too tagged the 1st half of college games and
     * the 2nd quarter of football as "Close" (2026-12-03).
     */
    private fun late(g: Game) = g.state == GameState.Live && (g.period - 1).toDouble() / periods(g.league) >= 0.5

    /** True for a live game within one score in its second half (or later). */
    fun isClose(g: Game): Boolean {
        val m = margin(g) ?: return false
        return late(g) && m <= closeMargin(g.league)
    }

    /** 0..1: tighter and later is higher. A tie early on doesn't count yet (0-0 in the 1st). */
    private fun closeness(g: Game): Double {
        val m = margin(g) ?: return 0.0
        val limit = closeMargin(g.league)
        if (!late(g) || m > limit) return 0.0
        return (1.0 - m.toDouble() / (limit + 1)) * progress(g)
    }

    fun score(g: Game, favs: Set<String>, log: WatchLog, hasStream: Boolean): Double {
        val watchedTeam = g.teams.maxOf { log.teamCount(it.name) }.coerceAtMost(10)
        return (if (g.involves(favs)) 100.0 else 0.0) +
            (if (g.state == GameState.Live) 20.0 else 0.0) +
            closeness(g) * 40 +
            watchedTeam * 4.0 +
            log.leagueShare(g.league) * 30 +
            (if (hasStream) 12.0 else 0.0) +
            (if (g.situation?.isRedZone == true) 4.0 else 0.0)
    }

    /** "3rd quarter", "2nd period", "Bottom 8th", "2nd half": for the close-game reason. */
    private fun stage(g: Game): String = when (g.league.sport) {
        Sport.Baseball -> g.detail.substringBefore(" -").ifBlank { "Late" }
        Sport.Hockey -> ordinal(g.period) + " period"
        Sport.Soccer -> if (g.period >= 2) "2nd half" else "1st half"
        else -> if (g.period > periods(g.league)) "Overtime" else ordinal(g.period) + if (g.league == League.CBB) " half" else " quarter"
    }

    private fun ordinal(n: Int) = n.toString() + when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }

    fun reason(g: Game, favs: Set<String>, log: WatchLog, hasStream: Boolean): String {
        val watched = g.teams.maxByOrNull { log.teamCount(it.name) }?.takeIf { log.teamCount(it.name) >= 6 }
        return when {
            g.involves(favs) -> if (g.state == GameState.Live) "Your team" else "Your team's next game"
            isClose(g) -> "Close game · ${stage(g)}"
            watched != null -> "You watch the ${watched.shortName} a lot"
            log.topLeague == g.league -> "For you · ${g.league.label} is what you watch most"
            hasStream && g.state == GameState.Live -> "Live with a stream"
            g.state == GameState.Live -> "Live now"
            else -> "Coming up"
        }
    }

    /**
     * The game for the top of Home: a followed team's live game (the best one for you when
     * several are on, a game with a stream first). Null when none of your teams is playing:
     * Home then starts straight with the rows (Grant, 2026-12-03).
     */
    fun spotlight(games: List<Game>, favs: Set<String>, log: WatchLog, hasStream: (Game) -> Boolean): Pick? {
        val best = games.filter { it.state == GameState.Live && it.involves(favs) }
            .maxByOrNull { score(it, favs, log, hasStream(it)) } ?: return null
        return Pick(best, reason(best, favs, log, hasStream(best)))
    }

    /** Live games, best for you first. */
    fun orderLive(live: List<Game>, favs: Set<String>, log: WatchLog, hasStream: (Game) -> Boolean): List<Game> =
        live.sortedByDescending { score(it, favs, log, hasStream(it)) }

    /** Games that haven't started: your teams, then the leagues you watch, soonest first within each. */
    fun upcoming(games: List<Game>, favs: Set<String>, log: WatchLog): List<Game> =
        games.filter { it.state == GameState.Upcoming && it.start != null }
            .sortedWith(
                compareByDescending<Game> { it.involves(favs) }
                    .thenByDescending { g -> g.teams.maxOf { log.teamCount(it.name) } >= 6 }
                    .thenByDescending { (log.leagueShare(it.league) * 4).toInt() }
                    .thenBy { it.start },
            )
}
