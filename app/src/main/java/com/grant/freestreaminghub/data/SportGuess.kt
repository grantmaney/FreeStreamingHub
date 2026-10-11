package com.grant.freestreaminghub.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/**
 * Gives streams filed under a catch-all category ("Live Sports", "Live", blank) a real sport:
 *  1. a team from the app's leagues (NFL, college football, …) in the title → that league;
 *  2. a team, player or event on ESPN's other boards (every soccer league, golf tours, tennis,
 *     racing, UFC) → that sport;
 *  3. keywords ("Korn Ferry", "PGA", "Darts", "ATP", a soccer minute like 72', …).
 * Streams the feed already filed under a sport are left alone. Unknowns keep their category.
 */
object SportGuess {
    private val generic = setOf("live sports", "live sport", "live", "sports", "sport", "other", "others", "misc", "events", "")

    fun isGeneric(category: String) = category.trim().lowercase() in generic

    /** ESPN boards beyond the app's leagues, by sport. All free, no key (same ESPN client as scores). */
    private val boards = mapOf(
        "Soccer" to listOf("soccer/all"),
        "Golf" to listOf("golf/pga", "golf/champions-tour", "golf/lpga", "golf/ntw", "golf/eur", "golf/liv"),
        "Tennis" to listOf("tennis/atp", "tennis/wta"),
        "Motorsport" to listOf("racing/f1", "racing/nascar-premier", "racing/irl"),
        "MMA" to listOf("mma/ufc"),
    )

    private val keywords: List<Pair<String, Regex>> = listOf(
        "Golf" to """\b(pga|lpga|korn ferry|champions tour|tour champions|dp world|liv golf|golf|ryder cup|presidents cup|solheim)\b""",
        "Darts" to """\b(darts?|pdc|bdo)\b""",
        "Tennis" to """\b(atp|wta|tennis|wimbledon|roland garros|davis cup|billie jean king cup|itf)\b""",
        "Motorsport" to """\b(f1|formula ?[12e]|grand prix|nascar|indycar|motogp|moto ?gp|wrc|supercross|motocross|imsa|le mans|supercars)\b""",
        "MMA" to """\b(ufc|mma|bellator|pfl|one championship)\b""",
        "Boxing" to """\b(boxing|heavyweight|welterweight|middleweight|lightweight|featherweight|undercard)\b""",
        "Cricket" to """\b(cricket|ipl|t20|odi|test match|big bash)\b""",
        "Rugby" to """\b(rugby|six nations|super rugby|nrl)\b""",
        "Cycling" to """\b(cycling|tour de france|giro d'italia|vuelta)\b""",
        "Snooker" to """\b(snooker|billiards)\b""",
        "Wrestling" to """\b(wwe|aew|smackdown|wrestling)\b""",
        // Soccer last: club tags, competitions, or a match minute (72', 45'+2').
        "Soccer" to """(\b\d{1,3}'|\b(fc|cf|afc|sc|ssc|vfb|vfl|tsg|psg|uefa|fifa|concacaf|conmebol|champions league|europa league|conference league|la liga|laliga|serie a|bundesliga|ligue 1|eredivisie|premier league|efl|fa cup|copa|libertadores|sudamericana|liga mx|nwsl|wsl|mls|soccer|futbol|football club)\b)""",
    ).map { (sport, rx) -> sport to Regex(rx, RegexOption.IGNORE_CASE) }

    private val lock = Mutex()
    private var names: Map<String, String> = emptyMap()
    private var namesAt = 0L
    private const val NAMES_TTL_MS = 15 * 60_000L

    /** [events] with catch-all categories replaced by a sport where one can be found. */
    suspend fun categorize(events: List<LiveEvent>): List<LiveEvent> {
        if (events.none { isGeneric(it.category) }) return events
        val leagueGames = runCatching { Sports.games() }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
        val otherNames = otherSportNames()
        return events.map { e ->
            if (!isGeneric(e.category)) return@map e
            val sport = gameForStream(e, leagueGames)?.league?.label
                ?: byName(e.title, otherNames)
                ?: byKeyword(e.rawTitle)
            if (sport != null) e.copy(category = sport) else e
        }
    }

    /** The sport a title's keywords point to, or null. */
    internal fun byKeyword(title: String): String? = keywords.firstOrNull { (_, rx) -> rx.containsMatchIn(title) }?.first

    private fun norm(s: String) = " " + s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() + " "

    /** The sport whose longest name appears in [title] (longest wins: "Manchester City" over "City"). */
    private fun byName(title: String, names: Map<String, String>): String? {
        val t = norm(title)
        return names.entries.filter { it.key in t }.maxByOrNull { it.key.length }?.value
    }

    /** Names on ESPN's other boards (normalized → sport), refreshed every 15 minutes. */
    private suspend fun otherSportNames(): Map<String, String> = lock.withLock {
        if (System.currentTimeMillis() - namesAt < NAMES_TTL_MS) return@withLock names
        val fresh = coroutineScope {
            boards.flatMap { (sport, paths) -> paths.map { p -> async { sport to runCatching { Sports.fetch("https://site.api.espn.com/apis/site/v2/sports/$p/scoreboard") }.getOrNull() } } }
                .awaitAll()
        }
        val out = mutableMapOf<String, String>()
        for ((sport, root) in fresh) root?.let { collectNames(it, sport, out) }
        if (out.isNotEmpty()) {
            names = out
            namesAt = System.currentTimeMillis()
        }
        names
    }

    private fun collectNames(root: JsonObject, sport: String, out: MutableMap<String, String>) {
        root.arr("events").orEmpty().forEach { ev ->
            listOfNotNull(ev.str("name"), ev.str("shortName")).filter { it.length >= 5 }.forEach { out[norm(it)] = sport }
            ev.arr("competitions").orEmpty().forEach { comp ->
                comp.arr("competitors").orEmpty().forEach { c ->
                    val who = c.obj("team") ?: c.obj("athlete")
                    // Short names like "City" or "United" are shared by many clubs: full names only, 6+ letters.
                    listOfNotNull(who.str("displayName"), who.str("shortDisplayName")).filter { it.length >= 6 }.forEach { out[norm(it)] = sport }
                }
            }
        }
    }
}
