package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Finds the streams itself, in the app, from the stream site (BuildConfig.STREAM_SOURCE, from
 * SPORTS_FEED_SOURCE_4 in local.properties). Since 2026-12-13 this replaces the laptop's 2-hour
 * sync: every copy of the app does it while it's open, so links are minutes old and nothing at
 * home has to stay on. It's the same work scripts/sync_source4.py did, in plain web requests
 * (the site's pages list their games without a browser; checked against a real browser):
 *
 *  1. the home page and each sport page in its menu list the games as links
 *     /<sport>/<slug>/<id> whose text holds the status ("IN PROGRESS", a start time, ...);
 *  2. a live (or later-today) game's page holds a player frame from another host, whose code
 *     names the playlist (SOURCE = "...");
 *  3. the playlist only answers with that frame as Referer, so it's saved as
 *     `link|Referer=<frame>&Origin=<its site>&Hls=1`, the list format the app already reads.
 *
 * The site address and the links are treated like keys: never logged or shown. The site has its
 * own OkHttp client, so nothing else's headers go to it.
 */
object StreamFinder {
    private val source: String = BuildConfig.STREAM_SOURCE.trim().trimEnd('/')
    val isConfigured: Boolean get() = source.startsWith("https://") || source.startsWith("http://")

    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    /** Pages fetched at once (the laptop managed 4 with a full browser; plain requests are much lighter). */
    private const val AT_ONCE = 4
    /** A new pass at most this often while the app is in use. */
    private const val PASS_EVERY_MS = 3 * 60_000L
    /** A forced pass (Refresh, a dead stream) at most this often. */
    private const val FORCED_MIN_MS = 45_000L
    /** Not-started games opened per pass (the site often has the stream up before its card says so). */
    private const val MAX_LATER = 40
    /** A link that stopped answering is kept this long (one bad check shouldn't drop a game). */
    private const val KEEP_MS = 10 * 60_000L
    private const val MAX_PAGE_BYTES = 3L * 1024 * 1024

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var lastStart = 0L

    /** The streams found, as "League | Title | link|Referer=..." lines (empty before the first pass). */
    @Volatile var lines: List<String> = emptyList()
        private set
    /** When [lines] last changed (0 = never). */
    @Volatile var foundAt: Long = 0L
        private set
    /** True when the last pass couldn't read the site at all. */
    @Volatile var lastPassFailed: Boolean = false
        private set
    /** True while a pass runs. */
    val running: Boolean get() = job?.isActive == true

    private val _busy = MutableStateFlow(false)
    /** True while a pass runs, as state screens can watch (Home shows a small spinner). */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _version = MutableStateFlow(0)
    /** Goes up each time [lines] changes, so screens can re-read the list straight away. */
    val version: StateFlow<Int> = _version.asStateFlow()

    /** Last good links per game page, with when they were last confirmed. */
    private val known = ConcurrentHashMap<String, Pair<List<Player>, Long>>()
    /** The latest pass's game cards, and the working links found per game page. */
    @Volatile private var lastCards: Map<String, Card> = emptyMap()
    private val foundByGame = ConcurrentHashMap<String, List<Player>>()
    /** Which game page each link came from (for [recheck]). */
    private val gameOfStream = ConcurrentHashMap<String, String>()
    /** Links per game: the first that works plus backups the player can switch to. */
    private const val MAX_LINKS = 3

    /** Starts a pass in the background when the last one is old enough; returns at once. */
    fun refreshIfStale(force: Boolean = false) {
        if (!isConfigured) return
        synchronized(this) {
            if (job?.isActive == true) return
            val since = System.currentTimeMillis() - lastStart
            if (since < (if (force) FORCED_MIN_MS else PASS_EVERY_MS)) return
            lastStart = System.currentTimeMillis()
            _busy.value = true
            job = scope.launch {
                try {
                    pass()
                    lastPassFailed = false
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    lastPassFailed = true
                } finally {
                    _busy.value = false
                }
            }
        }
    }

    // ---- One pass ----

    private suspend fun pass() = coroutineScope {
        val gate = Semaphore(AT_ONCE)
        val (homeUrl, home) = get("$source/", referer = null) ?: throw IOException("site unreadable")
        // The address may redirect (another host, www or not); game links use the one it lands on.
        val base = siteOf(homeUrl)
        val cards = LinkedHashMap<String, Card>()
        fun addAll(page: String) = parseCards(page, base).forEach { c ->
            val old = cards[c.url]
            if (old == null || c.text.length > old.text.length) cards[c.url] = c
        }
        addAll(home)
        val landed = mutableSetOf(homeUrl.trimEnd('/'))
        val pages = sportPages(home, base).map { url ->
            async { gate.withPermit { runCatching { get(url, referer = "$base/") }.getOrNull() } }
        }.awaitAll()
        for (p in pages) {
            val (url, html) = p ?: continue
            if (landed.add(url.trimEnd('/'))) addAll(html)
        }

        // A game that had working links stays one more pass when the site's list leaves it out
        // once (a working Steelers-Jaguars stream vanished mid-game, 2026-12-14).
        missedPasses.keys.removeAll(cards.keys)
        for ((url, old) in lastCards) {
            if (url in cards || foundByGame[url].isNullOrEmpty()) continue
            val missed = (missedPasses[url] ?: 0) + 1
            if (missed < DROP_AFTER) { cards[url] = old; missedPasses[url] = missed } else missedPasses.remove(url)
        }

        // Games with working links are checked again unless their card says final, even when the
        // card's text reads as "later" for a moment.
        val live = cards.values.filter {
            val st = stateOf(it.text)
            st in setOf("live", "unknown") || st != "final" && !foundByGame[it.url].isNullOrEmpty()
        }
        val later = cards.values.filter { it !in live && stateOf(it.text) == "later" && !TOMORROW.containsMatchIn(it.text) }.take(MAX_LATER)
        lastCards = cards
        foundByGame.keys.retainAll(cards.keys)

        suspend fun check(list: List<Card>) = list.map { c ->
            async { foundByGame[c.url] = gate.withPermit { checkGame(c.url, base) } }
        }.awaitAll()

        // Live games first, published as soon as they're done; then the ones starting later today.
        check(live)
        publish()
        check(later)
        publish()
    }

    /**
     * Checks one stream's game page again right now (the player calls this when the stream
     * stops), so a new or backup link is ready in seconds instead of at the next pass.
     * False when the link isn't one the search found.
     */
    suspend fun recheck(streamUrl: String): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val gameUrl = gameOfStream[streamUrl] ?: return@withContext false
        if (gameUrl !in lastCards) return@withContext false
        foundByGame[gameUrl] = checkGame(gameUrl, siteOf(gameUrl))
        publish()
        true
    }

    /** The game page a found link came from (null for links the search didn't find). */
    fun gameOf(streamUrl: String): String? = gameOfStream[streamUrl]

    /**
     * The game's links that are on right now (up to [MAX_LINKS]). Streams that are clearly over
     * are dropped at once; when none could be read this time, the last good ones stay [KEEP_MS].
     */
    private suspend fun checkGame(gameUrl: String, base: String): List<Player> = coroutineScope {
        val now = System.currentTimeMillis()
        val players = try {
            readPlayers(gameUrl, base)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList()
        }
        val verdicts = players.map { p ->
            async {
                p to try {
                    liveNow(p)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Live.UNKNOWN
                }
            }
        }.awaitAll()
        report = report + (gameUrl to if (players.isEmpty()) "no players on page" else verdicts.joinToString(" ") { (p, v) -> "$v(${why[p.url.substringBefore('?')] ?: ""})" })
        // A link that worked last time isn't dropped on one bad check (a slow reply, a piece that
        // isn't on the server yet): only when it has clearly ended, or fails [DROP_AFTER] checks in a row.
        val wasGood = known[gameUrl]?.first.orEmpty().map { it.url.substringBefore('?') }.toSet()
        val good = verdicts.filter { (p, v) ->
            val k = p.url.substringBefore('?')
            when (v) {
                Live.YES -> { strikes.remove(k); true }
                Live.ENDED -> { strikes.remove(k); false }
                Live.UNKNOWN -> k in wasGood
                Live.NO -> {
                    val n = (strikes[k] ?: 0) + 1
                    strikes[k] = n
                    k in wasGood && n < DROP_AFTER
                }
            }
        }.map { it.first }.take(MAX_LINKS)
        val unsure = players.isEmpty() || verdicts.any { it.second == Live.UNKNOWN }
        when {
            good.isNotEmpty() -> {
                known[gameUrl] = good to now
                good.forEach { gameOfStream[it.url] = gameUrl }
                good
            }
            unsure -> known[gameUrl]?.takeIf { now - it.second < KEEP_MS }?.first ?: run { known.remove(gameUrl); emptyList() }
            else -> {
                known.remove(gameUrl)
                emptyList()
            }
        }
    }

    @Synchronized
    private fun publish() {
        val out = mutableListOf<String>()
        for (c in lastCards.values) {
            val league = leagueOf(c.sport)
            val players = foundByGame[c.url].orEmpty()
            // One title for all of a game's links, so they're grouped with the same game.
            val title = players.firstOrNull { it.title.isNotBlank() }?.title ?: titleFromCard(c.text)
            players.forEach { p -> out += line(league, title, p) }
            if (players.isEmpty() && stateOf(c.text) == "later") out += "$league | ${titleFromCard(c.text).replace('|', '-')} | ${c.url}"
        }
        lines = out.distinct()
        foundAt = System.currentTimeMillis()
        _version.value++
    }

    // ---- Requests ----

    /** Status code of [url], reading at most its first bytes (video pieces are big). */
    private fun status(url: String, referer: String?, origin: String?): Int {
        fun ask(site: Boolean): Int {
            val b = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Range", "bytes=0-1023")
            if (site) {
                referer?.let { b.header("Referer", it) }
                origin?.let { b.header("Origin", it) }
            }
            return client.newCall(b.build()).execute().use { it.code }
        }
        // Pieces on another network can refuse the player site's Referer/Origin (404) and answer
        // without them; the player already asks again without them (HeaderFallbackFactory), and
        // the check has to do the same (a Steelers-Jaguars stream that played fine was dropped, 2026-12-14).
        val code = ask(site = true)
        return if (code in setOf(200, 206)) code else ask(site = false)
    }

    /** (final URL, body) of a 200 answer, or null. */
    private fun get(url: String, referer: String?, origin: String? = null): Pair<String, String>? {
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        referer?.let { b.header("Referer", it) }
        origin?.let { b.header("Origin", it) }
        return client.newCall(b.build()).execute().use { r ->
            if (r.code != 200) return null
            val body = r.body
            if (body.contentLength() > MAX_PAGE_BYTES) return null
            val src = body.source()
            src.request(MAX_PAGE_BYTES + 1)
            if (src.buffer.size > MAX_PAGE_BYTES) return null
            r.request.url.toString() to src.buffer.readUtf8()
        }
    }

    internal data class Player(val url: String, val referer: String, val origin: String, val title: String)

    /** Every player frame on a game page that names a playlist (one per server, when it has several). */
    private fun readPlayers(gameUrl: String, base: String): List<Player> {
        val (_, page) = get(gameUrl, referer = "$base/") ?: return emptyList()
        val out = mutableListOf<Player>()
        for (frame in frames(page, gameUrl).distinct().take(6)) {
            val (frameUrl, code) = runCatching { get(frame, referer = gameUrl) }.getOrNull() ?: continue
            playerIn(code, frameUrl)?.let { p -> if (out.none { it.url == p.url }) out += p }
        }
        return out
    }

    /** YES = on; NO = failed this check; ENDED = clearly over (dropped at once); UNKNOWN = couldn't tell. */
    internal enum class Live { YES, NO, ENDED, UNKNOWN }

    /** Why each link's last check said what it said (a short word, never the link); for the snapshot tool. */
    private val why = ConcurrentHashMap<String, String>()
    /** Per game page: card state and each link's last verdict + reason (no links). */
    @Volatile private var report: Map<String, String> = emptyMap()

    /** One line per game the site lists: "nfl | Title | live | YES(moving) NO(piece 404)". Never links. */
    fun debugReport(): List<String> = lastCards.values.map { c ->
        "${c.sport} | ${titleFromCard(c.text)} | ${stateOf(c.text)} | ${report[c.url] ?: "not checked"}"
    }

    /** Failed checks in a row per link (without its query). */
    private val strikes = ConcurrentHashMap<String, Int>()
    /** Passes in a row a game with links was missing from the site's list. */
    private val missedPasses = ConcurrentHashMap<String, Int>()
    /** Failed checks / missed passes in a row before a working link is dropped. */
    private const val DROP_AFTER = 2

    /** A stream's newest piece and when it was first seen to change, per link. */
    private data class Moving(val last: String, val changedAt: Long)
    private val moving = ConcurrentHashMap<String, Moving>()

    /**
     * Is the stream on right now? Ended events can keep a playlist that still answers (College
     * GameDay, Wrestlepalooza and late-Sunday RedZone, 2026-12-14), so a playlist only counts
     * when it's live and moving:
     *  - the video playlist isn't finished (#EXT-X-ENDLIST) or a recording (VOD);
     *  - its newest piece is recent when the stream says when it was made (#EXT-X-PROGRAM-DATE-TIME);
     *  - its newest piece downloads;
     *  - new pieces keep coming: the first time a link is seen it's read again one piece later,
     *    after that each pass compares with the last one.
     */
    private suspend fun liveNow(p: Player): Live {
        val wk = p.url.substringBefore('?')
        fun no(reason: String, v: Live = Live.NO): Live { why[wk] = reason; return v }
        why[wk] = "moving"
        val (masterUrl, master) = get(p.url, p.referer, p.origin) ?: return no("master unreadable")
        if (!master.trimStart().startsWith("#EXTM3U")) return no("master not a playlist")
        // A master playlist lists quality levels; the player picks one that works, so the check
        // tries them in turn (a Steelers-Jaguars stream that played fine was dropped because its
        // first level's pieces answered 404, 2026-12-14). A plain playlist is its own only level.
        val levels = if (master.contains("#EXT-X-STREAM-INF")) {
            master.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                .mapNotNull { resolve(masterUrl, it) }.distinct().take(MAX_LEVELS).toList()
        } else listOf(masterUrl)
        if (levels.isEmpty()) return no("no levels")
        var mediaUrl = masterUrl
        var facts: MediaFacts? = null
        var fallback: Pair<String, MediaFacts>? = null
        var failure = "level unreadable"
        val now = System.currentTimeMillis()
        for (level in levels) {
            // Pieces are relative to where the level's address lands (it can redirect to another server).
            val (landed, media) = if (level == masterUrl) masterUrl to master else get(level, p.referer, p.origin) ?: continue
            val f = mediaFacts(media) ?: run { failure = "no pieces"; null } ?: continue
            if (f.ended) return no("endlist", Live.ENDED)
            f.newestAt?.let { if (now - it > STALE_MS) return no("stale ${(now - it) / 60_000} min", Live.ENDED) }
            // The newest piece is often listed a moment before the server has it, and players
            // start a few pieces back anyway: one of the last 3 downloading is enough.
            var code = 0
            for (piece in f.recent) {
                val u = resolve(landed, piece) ?: continue
                code = status(u, p.referer, p.origin)
                if (code in setOf(200, 206)) break
            }
            if (code in setOf(200, 206)) { mediaUrl = landed; facts = f; break }
            if (fallback == null) fallback = landed to f
            failure = "pieces $code"
        }
        // The stream's server is uneven: on a stream that played fine, every level's last pieces
        // answered 404 on some passes and not others (2026-12-14), and players ride that out. So a
        // link that already worked stays on while its playlist keeps moving; a new one must download.
        val linkKey = p.url.substringBefore('?')
        if (facts == null) {
            val fb = fallback
            if (fb == null || moving[linkKey] == null) return no(failure)
            mediaUrl = fb.first
            facts = fb.second
            why[wk] = "moving, $failure"
        }

        // Pieces are compared without their query (some carry a token that changes on every read).
        // Links are remembered the same way: a player address can carry a token that changes on
        // every page load, which made every pass a "first sight" (2026-12-14).
        val key = facts.newest.substringBefore('?')
        val before = moving[linkKey]
        if (before == null || before.last == key && now - before.changedAt > STUCK_MS) {
            // First sight (or no news since): read it again until a new piece shows up. Servers
            // don't always add one right on time, so one quiet re-read isn't enough to call a
            // stream over (a live Sacred Heart game was dropped that way, 2026-12-14).
            val wait = ((facts.targetSeconds + 1) * 1000L).coerceIn(3_000L, 11_000L)
            var reads = 0
            while (reads < FIRST_SIGHT_READS) {
                kotlinx.coroutines.delay(wait)
                reads++
                val again = get(mediaUrl, p.referer, p.origin)?.second?.let { mediaFacts(it) } ?: return no("re-read failed", Live.UNKNOWN)
                if (again.ended) return no("endlist", Live.ENDED)
                val key2 = again.newest.substringBefore('?')
                if (key2 != key) {
                    moving[linkKey] = Moving(key2, System.currentTimeMillis())
                    return Live.YES
                }
            }
            if (before == null) moving[linkKey] = Moving(key, now)
            return no(if (before == null) "no new piece" else "stuck")
        }
        if (before.last != key) {
            moving[linkKey] = Moving(key, now)
            return Live.YES
        }
        // Same newest piece as the last pass, but not for long yet.
        return Live.YES
    }

    /** Quality levels tried per link. */
    private const val MAX_LEVELS = 4
    /** Re-reads on first sight before a link that shows no new piece counts as over. */
    private const val FIRST_SIGHT_READS = 3
    /** Newest piece older than this (by the stream's own clock) = not live. */
    private const val STALE_MS = 15 * 60_000L
    /** No new piece for this long = re-checked like a first sight (and dropped if still stuck). */
    private const val STUCK_MS = 60_000L

    internal data class MediaFacts(val ended: Boolean, val newest: String, val newestAt: Long?, val targetSeconds: Int, val recent: List<String> = listOf(newest))

    /** What a video playlist says about itself, or null when it isn't one (no pieces). */
    internal fun mediaFacts(text: String): MediaFacts? {
        if (!text.trimStart().startsWith("#EXTM3U")) return null
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val pieces = lines.filter { !it.startsWith("#") }
        if (pieces.isEmpty()) return null
        val ended = lines.any { it.startsWith("#EXT-X-ENDLIST") } || lines.any { it.replace(" ", "").equals("#EXT-X-PLAYLIST-TYPE:VOD", ignoreCase = true) }
        // The date line just before the newest piece's #EXTINF, else the last one plus the pieces after it.
        var at: Long? = null
        var after = 0.0
        for (l in lines) {
            when {
                l.startsWith("#EXT-X-PROGRAM-DATE-TIME:") -> {
                    at = parseDate(l.substringAfter(':'))
                    after = 0.0
                }
                l.startsWith("#EXTINF:") -> if (at != null) after += l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
            }
        }
        val lastInf = lines.lastOrNull { it.startsWith("#EXTINF:") }?.substringAfter(':')?.substringBefore(',')?.trim()?.toDoubleOrNull() ?: 0.0
        val newestAt = at?.let { it + ((after - lastInf).coerceAtLeast(0.0) * 1000).toLong() }
        val target = lines.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION:") }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 6
        return MediaFacts(ended, pieces.last(), newestAt, target, pieces.takeLast(3).reversed())
    }

    private fun parseDate(s: String): Long? = runCatching { java.time.OffsetDateTime.parse(s.trim()).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.OffsetDateTime.parse(s.trim(), java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss[.SSS]XX")).toInstant().toEpochMilli() }.getOrNull()

    // ---- Parsing (pure, unit-tested) ----

    internal data class Card(val url: String, val text: String, val sport: String)

    /** The site's sport part of a game's address -> the league name the app expects ("ncaa" is college basketball). */
    private val SPORT_LEAGUE = mapOf(
        "cfb" to "NCAAF", "ncaaf" to "NCAAF", "ncaa" to "NCAAB", "ncaab" to "NCAAB", "nfl" to "NFL", "nba" to "NBA",
        "wnba" to "WNBA", "nhl" to "NHL", "mlb" to "MLB", "mls" to "MLS", "f1" to "F1", "formula-1" to "F1",
        "nascar" to "NASCAR", "ufc" to "UFC", "mma" to "UFC",
    )
    private val SPORTS = SPORT_LEAGUE.keys + setOf("boxing", "aew", "wwe", "soccer", "football", "golf", "tennis", "racing", "motogp", "indycar")

    internal fun leagueOf(sport: String) = SPORT_LEAGUE[sport] ?: "Live Sports"

    private val ANCHOR = Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val HREF = Regex("""\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val TAG = Regex("""<[^>]+>""")
    private val SPACE = Regex("""\s+""")
    private val IFRAME = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val SOURCE_JS = Regex("""\bSOURCE\s*=\s*["']([^"']+)["']""")
    private val TITLE_JS = Regex("""\bTITLE\s*=\s*["']([^"']+)["']""")
    private val SPORT_PAGE = Regex("""streams\d*/?$""", RegexOption.IGNORE_CASE)

    /** "https://site.example/a/b" -> "https://site.example". */
    internal fun siteOf(url: String): String = url.split('/').take(3).joinToString("/")

    private fun resolve(base: String, ref: String): String? = base.toHttpUrlOrNull()?.resolve(ref)?.toString()

    /** The sport of a game link (/<sport>/<slug>/<id>, or /<slug>/<sport>/<slug> for fights and shows), or null. */
    internal fun gameSport(url: String): String? {
        val parts = (url.toHttpUrlOrNull() ?: return null).pathSegments.filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        return parts[0].lowercase().takeIf { it in SPORTS } ?: parts[1].lowercase().takeIf { it in SPORTS }
    }

    /** Every game link on a page with its visible text. */
    internal fun parseCards(page: String, base: String): List<Card> = ANCHOR.findAll(page).mapNotNull { m ->
        val href = HREF.find(m.groupValues[1])?.groupValues?.get(1) ?: return@mapNotNull null
        val url = resolve("$base/", unescape(href))?.substringBefore('#') ?: return@mapNotNull null
        if (!url.startsWith(base)) return@mapNotNull null
        val sport = gameSport(url) ?: return@mapNotNull null
        Card(url, unescape(m.groupValues[2].replace(TAG, " ")).replace(SPACE, " ").trim(), sport)
    }.toList()

    /** The sport pages in the site's menu (…/nbastreams2, …/soccer-live-streams). */
    internal fun sportPages(page: String, base: String): List<String> = ANCHOR.findAll(page).mapNotNull { m ->
        val href = HREF.find(m.groupValues[1])?.groupValues?.get(1) ?: return@mapNotNull null
        resolve("$base/", unescape(href))?.substringBefore('#')?.takeIf { it.startsWith(base) && SPORT_PAGE.containsMatchIn(it) }
    }.distinct().sorted().toList()

    internal fun frames(page: String, pageUrl: String): List<String> =
        IFRAME.findAll(page).mapNotNull { resolve(pageUrl, unescape(it.groupValues[1])) }.filter { it.startsWith("http") }.toList()

    /** The playlist a player frame's code names, or null. */
    internal fun playerIn(code: String, frameUrl: String): Player? {
        val src = SOURCE_JS.find(code)?.groupValues?.get(1) ?: return null
        val url = resolve(frameUrl, src.replace("\\/", "/")) ?: return null
        val title = TITLE_JS.find(code)?.groupValues?.get(1)?.let { jsText(it) }.orEmpty()
        return Player(url, frameUrl, siteOf(frameUrl), title)
    }

    /** One list line in the format LiveSportsFeedRepository reads. */
    internal fun line(league: String, title: String, p: Player): String {
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
        var suffix = "Referer=${enc(p.referer)}&Origin=${enc(p.origin)}"
        // The links end in ".../load-playlist", not ".m3u8": Hls=1 tells the player it's a playlist.
        if (".m3u8" !in p.url.substringBefore('?').lowercase()) suffix += "&Hls=1"
        return "$league | ${title.replace('|', '-').trim()} | ${p.url}|$suffix"
    }

    private val FINAL = Regex("""\b(final|ft|ended|finished|full time)\b""", RegexOption.IGNORE_CASE)
    private val LATER = Regex("""\b\d{1,2}:\d{2}\s*[ap]m\b|\bfrom now\b|\btomorrow\b""", RegexOption.IGNORE_CASE)
    private val TOMORROW = Regex("""\btomorrow\b""", RegexOption.IGNORE_CASE)
    private val AGO = Regex("""(\d+)\s+(minute|hour|day)s?\s+ago""", RegexOption.IGNORE_CASE)
    private val LIVE_WORDS = Regex("""\bin progress\b|\bhalf\b|\bquarter\b|\bperiod\b|\binning\b|\bovertime\b|\blive\b""")
    private val LIVE_HINTS = Regex("""\b(in progress|live|half|halftime|quarter|q[1-4]|period|[1-3](st|nd|rd) (period|half)|ot|overtime|inning|top|bot|bottom|mid|end of)\b|\bago\b""", RegexOption.IGNORE_CASE)
    private val LIVE_STREAMS = Regex("""\blive streams?\b""")

    /** live / later / final / unknown, from a game card's text. */
    internal fun stateOf(text: String): String {
        // Every card ends in "Live Streams", which says nothing about the game.
        val t = text.lowercase().replace(LIVE_STREAMS, " ")
        if (FINAL.containsMatchIn(t)) return "final"
        AGO.find(t)?.let { m ->
            val n = m.groupValues[1].toDouble()
            val hours = when (m.groupValues[2].lowercase()) { "minute" -> n / 60; "hour" -> n; else -> n * 24 }
            // Fights/shows show their start as "2 hours ago": past ~6 h they're over.
            return if (hours <= 6) "live" else "final"
        }
        if (LIVE_WORDS.containsMatchIn(t)) return "live"
        if (LATER.containsMatchIn(t)) return "later"
        return if (LIVE_HINTS.containsMatchIn(t)) "live" else "unknown"
    }

    private val CARD_TAIL = Regex("""\s*Live Streams?\s*$""", RegexOption.IGNORE_CASE)
    private val CARD_TIME = Regex("""\s+-\s+\d{1,2}:\d{2}\s*[AP]M\s+ET.*$""")
    private val CARD_SPLIT = Regex("""\s+(?:IN PROGRESS|FINAL|HALFTIME|\d{1,2}:\d{2}\s*[AP]M|\d{1,2}:\d{2}\s*-\s*[^A-Z]*\d?\w*\s*(?:HALF|QUARTER|PERIOD|QTR|OT)|\d\w*\s+(?:HALF|QUARTER|PERIOD))\s+""")

    /** "Brigham Young Cougars IN PROGRESS Baylor Bears Live Streams" -> "Brigham Young Cougars vs Baylor Bears". */
    internal fun titleFromCard(text: String): String {
        val t = text.trim().replace(CARD_TAIL, "").replace(CARD_TIME, "")
        val m = CARD_SPLIT.find(t)
        if (m != null) {
            val a = t.substring(0, m.range.first).trim()
            val b = t.substring(m.range.last + 1).trim()
            if (b.isNotEmpty()) return "$a vs $b"
        }
        return t
    }

    /** A JavaScript string's text: "Montréal" -> "Montréal", "\/" -> "/", HTML entities decoded. */
    internal fun jsText(raw: String): String {
        val s = Regex("""\\u([0-9a-fA-F]{4})""").replace(raw) { it.groupValues[1].toInt(16).toChar().toString() }
            .replace("\\/", "/").replace("\\'", "'").replace("\\\"", "\"")
        return unescape(s)
    }

    private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos|nbsp|#39);""")

    internal fun unescape(s: String): String = ENTITY.replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos", "#39" -> "'"; "nbsp" -> " "
            else -> runCatching {
                val code = if (e.startsWith("#x")) e.substring(2).toInt(16) else e.substring(1).toInt()
                String(Character.toChars(code))
            }.getOrDefault(m.value)
        }
    }
}
