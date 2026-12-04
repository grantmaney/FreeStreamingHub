package com.grant.freestreaminghub.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

// ---- What the screens get ----

/** One sportsbook's line for a game. Spreads are from the home team's side (-3.5 = home favored). */
data class BookLine(
    val book: String,
    val spreadHome: Double?,
    val spreadHomePrice: Int?,
    val spreadAwayPrice: Int?,
    val total: Double?,
    val overPrice: Int?,
    val underPrice: Int?,
    val mlHome: Int?,
    val mlAway: Int?,
)

/** Lines for a game: the market consensus, where it opened, and each book. */
data class GameLines(val consensus: BookLine?, val open: BookLine?, val books: List<BookLine>)

/** One analyst's picks for a game. [ats]/[straightUp] are what they wrote ("DAL -8", "DAL"). */
data class ExpertPick(
    val expert: String,
    /** Season record against the spread, e.g. "37-25-2". */
    val record: String?,
    val ats: String?,
    val atsTeamId: String?,
    val straightUp: String?,
    val suTeamId: String?,
)

/** Covers contest players' spread picks: share and count on each side, and the line they used. */
data class ConsensusPick(val awayPct: Int, val homePct: Int, val awayLine: String?, val homeLine: String?, val awayCount: Int?, val homeCount: Int?)

/** OddsShark's computer projection. */
data class ModelPick(val awayScore: Double, val homeScore: Double)

/** Win chances from prediction markets (Kalshi, Polymarket, Novig…), as Covers lists them. */
data class MarketOdds(val awayPct: Int?, val homePct: Int?, val venue: String?)

/** Everything betting-related for one game; any part can be missing. */
data class GamePicks(
    val lines: GameLines? = null,
    val experts: List<ExpertPick> = emptyList(),
    val consensus: ConsensusPick? = null,
    val model: ModelPick? = null,
    val markets: MarketOdds? = null,
    val trends: List<String> = emptyList(),
    val topProp: String? = null,
) {
    val isEmpty get() = lines == null && experts.isEmpty() && consensus == null && model == null && markets == null && trends.isEmpty()
}

/**
 * A lean the sources agree on: "DAL -8.5" or "Under 48.5", with the reasons ("6 of 7 experts",
 * "84% of players", "Model by 4.2"). [strength] is 0..1, used to rank Top picks.
 */
data class Lean(val label: String, val teamId: String?, val reasons: List<String>, val strength: Double)

/**
 * Sportsbook lines and publicly posted picks, all free and keyless:
 *  - Lines: Action Network's public odds feed (consensus, opening line, DraftKings, FanDuel,
 *    BetMGM, BetRivers), refreshed every minute; they move live during games.
 *  - Expert picks: CBS Sports' NFL and college football experts (spread and straight up).
 *  - Consensus: Covers contest players' spread picks.
 *  - Computer picks, prediction-market odds, trends, a top prop: Covers' picks pages (OddsShark model).
 *
 * The pick sources are web pages, so their parsers are defensive: if a page changes, that
 * source just disappears from the screen. Pages are cached 20 minutes, lines 1 minute.
 * No keys are involved, so one plain client (with a browser user agent, which some pages need)
 * serves all of them; nothing else's keys ever reach these hosts.
 */
object Betting {
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
    private val json = Json { ignoreUnknownKeys = true }

    private const val LINES_TTL = 60_000L
    private const val PAGE_TTL = 20 * 60_000L

    private class Entry<T>(val at: Long, val value: T)
    private val cache = ConcurrentHashMap<String, Entry<Any>>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Picks for each of [games] that any source covers, keyed by [key]. */
    // Pages are parsed on a background thread (Dispatchers.Default): some are megabytes of
    // HTML, and parsing them on the main thread made the Sports page stutter.
    suspend fun forGames(games: List<Game>): Map<String, GamePicks> = withContext(Dispatchers.Default) {
        val leagues = games.map { it.league }.distinct()
        val perLeague = leagues.map { l -> async { l to sourcesFor(l, games.filter { it.league == l }) } }.awaitAll().toMap()
        games.associate { g -> key(g) to perLeague[g.league]!!.pick(g) }.filterValues { !it.isEmpty }
    }

    /** Picks for one game (the game page). */
    suspend fun forGame(game: Game): GamePicks = withContext(Dispatchers.Default) { sourcesFor(game.league, listOf(game)).pick(game) }

    fun key(g: Game) = g.league.name + ":" + g.id

    // ---- Fetching and caching ----

    private class Sources(
        val lines: List<AnGame>,
        val experts: List<CbsGame>,
        val consensus: List<CoversConsensus>,
        val computer: List<CoversGame>,
    ) {
        fun pick(g: Game): GamePicks {
            val l = lines.firstOrNull { it.matches(g) }
            val e = experts.filter { it.matches(g) }.let { rows ->
                // Straight-up and spread pages are separate; merge them per expert.
                val ats = rows.firstOrNull { it.kind == "ats" }?.picks.orEmpty()
                val su = rows.firstOrNull { it.kind == "su" }?.picks.orEmpty()
                (ats.keys + su.keys).distinct().map { name ->
                    val a = ats[name]
                    val s = su[name]
                    ExpertPick(name, a?.record ?: s?.record, a?.text, a?.let { teamFromText(g, it.text) }, s?.text, s?.let { teamFromText(g, it.text) })
                }
            }
            val c = consensus.firstOrNull { it.matches(g) }
            val m = computer.firstOrNull { it.matches(g) }
            return GamePicks(
                lines = l?.lines,
                experts = e,
                consensus = c?.let { ConsensusPick(it.awayPct, it.homePct, it.awayLine, it.homeLine, it.awayCount, it.homeCount) },
                model = m?.let { mm -> if (mm.awayScore != null && mm.homeScore != null) ModelPick(mm.awayScore, mm.homeScore) else null },
                markets = m?.let { mm -> if (mm.awayMl != null || mm.homeMl != null) MarketOdds(mm.awayMl, mm.homeMl, mm.venue) else null },
                trends = m?.trends.orEmpty(),
                topProp = m?.topProp,
            )
        }
    }

    private suspend fun sourcesFor(league: League, games: List<Game>): Sources = coroutineScope {
        val days = games.mapNotNull { it.start?.toLocalDate() }.distinct().ifEmpty { listOf(LocalDate.now()) }
        val lines = async { anSlug(league)?.let { slug -> if (league.weekly) anGames(slug, null) else days.take(3).flatMap { anGames(slug, it) } }.orEmpty() }
        val experts = async { cbsSlug(league)?.let { cbsGames(it) }.orEmpty() }
        val consensus = async { coversSlug(league)?.let { coversConsensus(it) }.orEmpty() }
        val computer = async { coversSlug(league)?.let { coversPicks(it) }.orEmpty() }
        Sources(lines.await(), experts.await(), consensus.await(), computer.await())
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, ttl: Long, load: suspend () -> T): T? {
        val now = System.currentTimeMillis()
        (cache[key])?.let { if (now - it.at < ttl) return it.value as T }
        return locks.getOrPut(key) { Mutex() }.withLock {
            cache[key]?.let { if (System.currentTimeMillis() - it.at < ttl) return@withLock it.value as T }
            // A cancelled load (you left the screen) isn't a failure: let it cancel, and keep the cache.
            val fresh = runCatching { load() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            if (fresh != null) {
                cache[key] = Entry(System.currentTimeMillis(), fresh)
                fresh
            } else {
                cache[key]?.value as T? // keep showing the last good copy
            }
        }
    }

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "en-US").build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body.string()
        }
    }

    private fun anSlug(l: League) = when (l) {
        League.NFL -> "nfl"; League.CFB -> "ncaaf"; League.MLB -> "mlb"; League.NBA -> "nba"
        League.NHL -> "nhl"; League.WNBA -> "wnba"; League.MLS -> "mls"; League.CBB -> "ncaab"; League.EPL -> null
    }
    private fun coversSlug(l: League) = when (l) {
        League.NFL -> "nfl"; League.CFB -> "ncaaf"; League.MLB -> "mlb"; League.NBA -> "nba"
        League.NHL -> "nhl"; League.WNBA -> "wnba"; League.CBB -> "ncaab"; else -> null
    }
    private fun cbsSlug(l: League) = when (l) {
        League.NFL -> "nfl"; League.CFB -> "college-football"; else -> null
    }

    // ---- Action Network: lines ----

    internal class AnGame(val away: String, val home: String, val start: ZonedDateTime?, val lines: GameLines) {
        fun matches(g: Game) = sameTeam(g.away, away) && sameTeam(g.home, home) && closeInTime(g.start, start)
    }

    private val books = linkedMapOf(68 to "DraftKings", 69 to "FanDuel", 75 to "BetMGM", 71 to "BetRivers")

    private suspend fun anGames(slug: String, date: LocalDate?): List<AnGame> {
        val d = date?.format(DateTimeFormatter.BASIC_ISO_DATE)
        return cached("an:$slug:$d", LINES_TTL) {
            val url = "https://api.actionnetwork.com/web/v2/scoreboard/$slug?period=game&bookIds=15,30,68,69,71,75" + (d?.let { "&date=$it" } ?: "")
            parseActionNetwork(get(url))
        }.orEmpty()
    }

    internal fun parseActionNetwork(body: String): List<AnGame> {
        val root = json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        return root.arr("games").orEmpty().mapNotNull { g ->
            val teams = g.arr("teams").orEmpty().associate { it.str("id") to it.str("full_name") }
            val home = teams[g.str("home_team_id")] ?: return@mapNotNull null
            val away = teams[g.str("away_team_id")] ?: return@mapNotNull null
            // v2 (since late 2026; v1 now answers 404): markets.<book id>.event.{spread,total,moneyline}
            // as one entry per side. v1: odds[] with one flat entry per book.
            val markets = g as? JsonObject
            val v2 = (markets?.get("markets") as? JsonObject)
            val odds = g.arr("odds").orEmpty().associateBy { it.int("book_id") }
            fun v2Line(id: Int, name: String): BookLine? {
                val ev = (v2?.get(id.toString()) as? JsonObject)?.get("event") ?: return null
                fun side(market: String, side: String) = ev.arr(market).orEmpty().firstOrNull { it.str("side") == side }
                return BookLine(
                    book = name,
                    spreadHome = side("spread", "home").dbl("value"),
                    spreadHomePrice = side("spread", "home").int("odds"),
                    spreadAwayPrice = side("spread", "away").int("odds"),
                    total = side("total", "over").dbl("value"),
                    overPrice = side("total", "over").int("odds"),
                    underPrice = side("total", "under").int("odds"),
                    mlHome = side("moneyline", "home").int("odds"),
                    mlAway = side("moneyline", "away").int("odds"),
                )
            }
            fun line(id: Int, name: String) = (if (v2 != null) v2Line(id, name) else odds[id]?.let { o ->
                BookLine(
                    book = name,
                    spreadHome = o.dbl("spread_home"),
                    spreadHomePrice = o.int("spread_home_line"),
                    spreadAwayPrice = o.int("spread_away_line"),
                    total = o.dbl("total"),
                    overPrice = o.int("over"),
                    underPrice = o.int("under"),
                    mlHome = o.int("ml_home"),
                    mlAway = o.int("ml_away"),
                )
            })?.takeIf { it.spreadHome != null || it.total != null || it.mlHome != null }
            val lines = GameLines(
                consensus = line(15, "Consensus"),
                open = line(30, "Open"),
                books = books.mapNotNull { (id, name) -> line(id, name) },
            )
            if (lines.consensus == null && lines.books.isEmpty()) return@mapNotNull null
            AnGame(away, home, g.str("start_time")?.let(::parseInstant), lines)
        }
    }

    // ---- CBS Sports: expert picks ----

    internal class CbsPick(val text: String, val record: String?)
    internal class CbsGame(val kind: String, val date: LocalDate?, val away: String, val home: String, val picks: Map<String, CbsPick>) {
        fun matches(g: Game) = sameAbbr(g.away.abbr, away) && sameAbbr(g.home.abbr, home) &&
            (date == null || g.start == null || abs(g.start.withZoneSameInstant(ET).toLocalDate().toEpochDay() - date.toEpochDay()) <= 1)
    }

    private suspend fun cbsGames(slug: String): List<CbsGame> = cached("cbs:$slug", PAGE_TTL) {
        val ats = get("https://www.cbssports.com/$slug/picks/experts/")
        val atsGames = parseCbs(ats, "ats")
        // The straight-up page needs the week number, which the spread page links to.
        val week = Regex("/$slug/picks/experts/straight-up/(\\d+)/").find(ats)?.groupValues?.get(1)
        val suGames = week?.let { runCatching { parseCbs(get("https://www.cbssports.com/$slug/picks/experts/straight-up/$it/"), "su") }.getOrNull() }.orEmpty()
        atsGames + suGames
    }.orEmpty()

    internal fun parseCbs(html: String, kind: String): List<CbsGame> {
        val table = html.substringAfter("TableExpertPicks", "")
        if (table.isEmpty()) return emptyList()
        // Each expert's season record, in column order (position 1, 2, …).
        val records = Regex("Overall:\\s*(\\d+-\\d+(?:-\\d+)?)").findAll(table.substringBefore("</thead>")).map { it.groupValues[1] }.toList()
        return table.split("TableBase-bodyTr").drop(1).mapNotNull { row ->
            val m = Regex("_(\\d{8})_([A-Z0-9]+)@([A-Z0-9]+)").find(row) ?: return@mapNotNull null
            val date = runCatching { LocalDate.parse(m.groupValues[1], DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
            val picks = Regex("\"expertLabel\":\"([^\"]+)\",\"position\":(\\d+).*?BetButton-text\">\\s*([^<]+?)\\s*<", RegexOption.DOT_MATCHES_ALL)
                .findAll(row)
                .associate { p -> p.groupValues[1] to CbsPick(decode(p.groupValues[3]), records.getOrNull(p.groupValues[2].toInt() - 1)) }
            if (picks.isEmpty()) null else CbsGame(kind, date, m.groupValues[2], m.groupValues[3], picks)
        }
    }

    // ---- Covers: consensus ----

    internal class CoversConsensus(
        val away: String, val home: String, val month: Int?, val day: Int?,
        val awayPct: Int, val homePct: Int, val awayLine: String?, val homeLine: String?, val awayCount: Int?, val homeCount: Int?,
    ) {
        fun matches(g: Game): Boolean {
            if (!sameTeam(g.away, away) || !sameTeam(g.home, home)) return false
            val d = g.start?.withZoneSameInstant(ET)?.toLocalDate() ?: return true
            return month == null || (d.monthValue == month && abs(d.dayOfMonth - (day ?: d.dayOfMonth)) <= 1)
        }
    }

    private suspend fun coversConsensus(slug: String): List<CoversConsensus> =
        cached("cc:$slug", PAGE_TTL) { parseCoversConsensus(get("https://contests.covers.com/consensus/topconsensus/$slug/overall")) }.orEmpty()

    internal fun parseCoversConsensus(html: String): List<CoversConsensus> =
        Regex("<tr[^>]*>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAll(html).mapNotNull { r ->
            val row = r.groupValues[1]
            val names = Regex("alt=\"([^\"]+?) Picks\"").findAll(row).map { decode(it.groupValues[1]) }.toList()
            if (names.size < 2) return@mapNotNull null
            val cells = Regex("<td[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).findAll(row).map { cellText(it.groupValues[1]) }.toList()
            val pcts = Regex("(\\d+)%").findAll(cells.getOrNull(2).orEmpty()).map { it.groupValues[1].toInt() }.toList()
            if (pcts.size < 2) return@mapNotNull null
            val date = Regex("([A-Z][a-z]{2})\\s+(\\d{1,2})").find(cells.getOrNull(1).orEmpty())
            val month = date?.groupValues?.get(1)?.let { mon -> MONTHS.indexOf(mon.lowercase()).takeIf { it >= 0 }?.plus(1) }
            val sides = cells.getOrNull(3).orEmpty().split(' ').filter { it.isNotBlank() }
            val counts = cells.getOrNull(4).orEmpty().split(' ').mapNotNull { it.toIntOrNull() }
            CoversConsensus(names[0], names[1], month, date?.groupValues?.get(2)?.toIntOrNull(), pcts[0], pcts[1], sides.getOrNull(0), sides.getOrNull(1), counts.getOrNull(0), counts.getOrNull(1))
        }.toList()

    // ---- Covers picks pages: computer picks, markets, trends ----

    internal class CoversGame(
        val away: String, val home: String, val start: ZonedDateTime?,
        val awayScore: Double?, val homeScore: Double?, val awayMl: Int?, val homeMl: Int?, val venue: String?,
        val trends: List<String>, val topProp: String?,
    ) {
        fun matches(g: Game) = sameTeam(g.away, away) && sameTeam(g.home, home) && closeInTime(g.start, start)
    }

    private suspend fun coversPicks(slug: String): List<CoversGame> =
        cached("cp:$slug", PAGE_TTL) { parseCoversPicks(get("https://www.covers.com/picks/$slug")) }.orEmpty()

    internal fun parseCoversPicks(html: String): List<CoversGame> =
        html.split("class=\"GameCardHeader\"").drop(1).mapNotNull { chunk ->
            val names = Regex("matchup details for (.+?) at (.+?)\"").find(chunk) ?: return@mapNotNull null
            val start = Regex("datetime=\"([^\"]+)\"").find(chunk)?.groupValues?.get(1)?.let { parseInstant(decode(it)) }
            val t = tokens(chunk)
            // The prediction table: "Team | Predicted Score" then the market columns in this sport's
            // order (football: Spread, Total, ML; hockey: ML, Total, Puck Line), then a block per
            // team: abbr, abbr, predicted score, and per column a line (not for ML), a %, a venue.
            var awayScore: Double? = null
            var homeScore: Double? = null
            var awayMl: Int? = null
            var homeMl: Int? = null
            var venue: String? = null
            val head = t.indices.firstOrNull { i -> t[i] == "Team" && t.getOrNull(i + 1) == "Predicted Score" }
            if (head != null) {
                val cols = t.drop(head + 2).takeWhile { it in MARKET_COLUMNS }
                var i = head + 2 + cols.size
                for (team in 0..1) {
                    // Skip to this team's predicted score.
                    while (i < t.size && !SCORE.matches(t[i])) i++
                    val score = t.getOrNull(i)?.toDoubleOrNull() ?: break
                    i++
                    var ml: Int? = null
                    var mlVenue: String? = null
                    for (c in cols) {
                        if (c != "ML") i++ // the line value ("+9.5", "o48.5")
                        val pct = t.getOrNull(i)?.takeIf { it.endsWith("%") }?.removeSuffix("%")?.toIntOrNull()
                        if (pct != null) i++
                        val v = t.getOrNull(i)?.takeIf { pct != null && !it.endsWith("%") && !SCORE.matches(it) }
                        if (v != null) i++
                        if (c == "ML") { ml = pct; mlVenue = v }
                    }
                    if (team == 0) { awayScore = score; awayMl = ml } else { homeScore = score; homeMl = ml }
                    venue = venue ?: mlVenue
                }
            }
            val trends = t.filter { s -> s.length in 25..160 && "last" in s && (s.contains(" ATS ") || s.startsWith("Over is") || s.startsWith("Under is")) }.distinct().take(6)
            val prop = t.indexOf("Top Projection").takeIf { it >= 0 }?.let { t.getOrNull(it + 1) }
            if (awayScore == null && trends.isEmpty()) null
            else CoversGame(decode(names.groupValues[1]), decode(names.groupValues[2]), start, awayScore, homeScore, awayMl, homeMl, venue, trends, prop)
        }

    private val SCORE = Regex("^\\d{1,3}\\.\\d{1,2}$")
    private val MARKET_COLUMNS = setOf("Spread", "Total", "ML", "Puck Line", "Run Line", "Moneyline")

    // ---- Leans: what the sources agree on ----

    /** The spread side the sources favor, or null if they don't lean. */
    fun spreadLean(g: Game, p: GamePicks): Lean? {
        val line = p.lines?.consensus?.spreadHome ?: p.lines?.books?.firstOrNull()?.spreadHome
        var home = 0.0
        var away = 0.0
        var weight = 0.0
        val reasons = mutableListOf<Pair<String?, String>>() // side team id, reason
        val atsPicks = p.experts.mapNotNull { it.atsTeamId }
        if (atsPicks.size >= 3) {
            val h = atsPicks.count { it == g.home.id }
            val a = atsPicks.size - h
            val share = maxOf(h, a).toDouble() / atsPicks.size
            if (share >= 0.6) {
                val side = if (h > a) g.home else g.away
                reasons += side.id to "${maxOf(h, a)} of ${atsPicks.size} experts"
                if (h > a) home += share else away += share
                weight += 1
            }
        }
        p.consensus?.let { c ->
            val pct = maxOf(c.homePct, c.awayPct)
            if (pct >= 60) {
                val side = if (c.homePct > c.awayPct) g.home else g.away
                reasons += side.id to "$pct% of bettors"
                if (side == g.home) home += pct / 100.0 else away += pct / 100.0
                weight += 1
            }
        }
        if (p.model != null && line != null) {
            // Margin by which the model has the home team beating the spread.
            val edge = (p.model.homeScore - p.model.awayScore) + line
            if (abs(edge) >= 1.5 * scale(g)) {
                val side = if (edge > 0) g.home else g.away
                reasons += side.id to "Model by %.1f".format(Locale.US, abs(edge))
                val s = (0.55 + abs(edge) / (20 * scale(g))).coerceAtMost(0.95)
                if (edge > 0) home += s else away += s
                weight += 1
            }
        }
        if (weight == 0.0 || line == null) return null
        val side = if (home >= away) g.home else g.away
        val agree = reasons.filter { it.first == side.id }.map { it.second }
        if (agree.isEmpty()) return null
        val spread = if (side == g.home) line else -line
        // Strength: how strongly the agreeing sources lean, minus a penalty if any disagree.
        val strength = ((if (side == g.home) home else away) - (if (side == g.home) away else home) * 0.8) / 3.0
        return Lean("${side.abbr} ${fmtSpread(spread)}", side.id, agree, strength.coerceIn(0.0, 1.0))
    }

    /** Over or under, when the model's total is clearly off the line. */
    fun totalLean(g: Game, p: GamePicks): Lean? {
        val total = p.lines?.consensus?.total ?: p.lines?.books?.firstOrNull()?.total ?: return null
        val m = p.model ?: return null
        val diff = m.awayScore + m.homeScore - total
        if (abs(diff) < 2.0 * scale(g)) return null
        val label = (if (diff > 0) "Over " else "Under ") + fmtNum(total)
        return Lean(label, null, listOf("Model total %.1f".format(Locale.US, m.awayScore + m.homeScore)), (abs(diff) / (12 * scale(g))).coerceAtMost(0.8))
    }

    /** How many points count as "a lot" in this sport, relative to football (1.0). */
    private fun scale(g: Game) = when (g.league.sport) {
        Sport.Football, Sport.Basketball -> 1.0
        Sport.Baseball, Sport.Hockey -> 0.3
        Sport.Soccer -> 0.25
    }

    // ---- Helpers ----

    private val ET: ZoneId = ZoneId.of("America/New_York")
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun fmtSpread(s: Double): String = when {
        s == 0.0 -> "PK"
        s > 0 -> "+" + fmtNum(s)
        else -> fmtNum(s)
    }
    fun fmtNum(d: Double): String = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
    fun fmtPrice(p: Int?): String = p?.let { if (it > 0) "+$it" else "$it" } ?: "–"

    /** The team an expert's pick text names ("DAL -8", "JAX"), or null. */
    private fun teamFromText(g: Game, text: String): String? {
        val abbr = text.trim().substringBefore(' ')
        return when {
            sameAbbr(g.home.abbr, abbr) -> g.home.id
            sameAbbr(g.away.abbr, abbr) -> g.away.id
            else -> null
        }
    }

    /** Abbreviations that differ between sites. */
    private val ABBR_ALIASES = mapOf("JAC" to "JAX", "WAS" to "WSH", "LA" to "LAR", "LVR" to "LV", "NOR" to "NO", "GBP" to "GB", "KCC" to "KC", "SFO" to "SF", "TBB" to "TB", "NWE" to "NE")
    private fun canon(a: String) = a.uppercase().let { ABBR_ALIASES[it] ?: it }
    internal fun sameAbbr(espn: String, other: String) = canon(espn) == canon(other)

    private fun norm(s: String) = s.lowercase(Locale.US).replace("&", "and").replace("st.", "state").replace(Regex("[^a-z0-9 ]"), "").replace(Regex("\\s+"), " ").trim()

    /** True if [other] (a full team name from another site) is this ESPN team. */
    internal fun sameTeam(t: Team, other: String): Boolean {
        val a = norm(t.name)
        val b = norm(other)
        if (a == b || a.startsWith("$b ") || b.startsWith("$a ")) return true
        val aw = a.split(' ')
        val bw = b.split(' ')
        // Same city/school word and same nickname word: "LA Clippers" vs "Los Angeles Clippers" won't, but most do.
        return aw.size > 1 && bw.size > 1 && aw.last() == bw.last() && (aw.first() == bw.first() || norm(t.shortName) == bw.first())
    }

    private fun closeInTime(a: ZonedDateTime?, b: ZonedDateTime?) =
        a == null || b == null || abs(a.toEpochSecond() - b.toEpochSecond()) < 18 * 3600

    private fun parseInstant(s: String): ZonedDateTime? = runCatching { OffsetDateTime.parse(s).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()

    private fun decode(s: String) = s.replace("&amp;", "&").replace("&#x2B;", "+").replace("&#39;", "'").replace("&#x27;", "'")
        .replace("&quot;", "\"").replace("&middot;", "·").replace("&#x2022;", "•").replace("&nbsp;", " ").replace("&commat;", "@").trim()

    private fun cellText(html: String) = decode(html.replace(Regex("<br\\s*/?>"), " ").replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    /** A page chunk as the visible text pieces between tags (scripts, styles and drawings removed). */
    private fun tokens(html: String): List<String> =
        html.replace(Regex("<(script|style|svg)\\b.*?</\\1>", RegexOption.DOT_MATCHES_ALL), " ")
            .split(Regex("<[^>]*>"))
            .map { decode(it.replace(Regex("\\s+"), " ")) }
            .filter { it.isNotEmpty() }
}
