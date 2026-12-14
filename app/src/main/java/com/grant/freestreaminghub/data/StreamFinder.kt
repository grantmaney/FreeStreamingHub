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
    /** True while the first pass runs and nothing has been found yet (Home says "Finding streams…"). */
    val searching: Boolean get() = running && foundAt == 0L
    /** True while a pass runs. */
    val running: Boolean get() = job?.isActive == true

    private val _version = MutableStateFlow(0)
    /** Goes up each time [lines] changes, so screens can re-read the list straight away. */
    val version: StateFlow<Int> = _version.asStateFlow()

    /** Last good link per game page, with when it was last confirmed. */
    private val known = ConcurrentHashMap<String, Pair<Player, Long>>()

    /** Starts a pass in the background when the last one is old enough; returns at once. */
    fun refreshIfStale(force: Boolean = false) {
        if (!isConfigured) return
        synchronized(this) {
            if (job?.isActive == true) return
            val since = System.currentTimeMillis() - lastStart
            if (since < (if (force) FORCED_MIN_MS else PASS_EVERY_MS)) return
            lastStart = System.currentTimeMillis()
            job = scope.launch {
                try {
                    pass()
                    lastPassFailed = false
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    lastPassFailed = true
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

        val live = cards.values.filter { stateOf(it.text) in setOf("live", "unknown") }
        val later = cards.values.filter { stateOf(it.text) == "later" && !TOMORROW.containsMatchIn(it.text) }.take(MAX_LATER)

        suspend fun check(list: List<Card>): Map<String, Player?> = list.map { c ->
            async { c.url to gate.withPermit { checkGame(c.url, base) } }
        }.awaitAll().toMap()

        // Live games first, published as soon as they're done; then the ones starting later today.
        val found = check(live).toMutableMap()
        publish(cards.values, found, partial = true)
        found += check(later)
        publish(cards.values, found, partial = false)
    }

    /** The game's playlist, or the last good one within [KEEP_MS], or null. */
    private suspend fun checkGame(gameUrl: String, base: String): Player? {
        val now = System.currentTimeMillis()
        val fresh = runCatching { readPlayer(gameUrl, base)?.takeIf { playable(it) } }.getOrNull()
        if (fresh != null) {
            known[gameUrl] = fresh to now
            return fresh
        }
        val kept = known[gameUrl]
        if (kept != null && now - kept.second < KEEP_MS) return kept.first
        known.remove(gameUrl)
        return null
    }

    private fun publish(cards: Collection<Card>, found: Map<String, Player?>, partial: Boolean) {
        val out = mutableListOf<String>()
        for (c in cards) {
            val league = leagueOf(c.sport)
            val p = found[c.url]
            if (p != null) out += line(league, p.title.ifBlank { titleFromCard(c.text) }, p)
            else if (!partial && stateOf(c.text) == "later") out += "$league | ${titleFromCard(c.text).replace('|', '-')} | ${c.url}"
        }
        // A partial pass only adds: it never drops the previous pass's not-yet-checked links.
        val merged = if (partial) (out + lines.filter { l -> out.none { it.substringAfterLast(" | ") == l.substringAfterLast(" | ") } }).distinct() else out
        if (partial && out.isEmpty()) return
        lines = merged
        foundAt = System.currentTimeMillis()
        _version.value++
    }

    // ---- Requests ----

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

    private fun readPlayer(gameUrl: String, base: String): Player? {
        val (_, page) = get(gameUrl, referer = "$base/") ?: return null
        for (frame in frames(page, gameUrl)) {
            val (frameUrl, code) = runCatching { get(frame, referer = gameUrl) }.getOrNull() ?: continue
            return playerIn(code, frameUrl) ?: continue
        }
        return null
    }

    /** A real playlist whose first quality level (if it has levels) is a real playlist too. */
    private fun playable(p: Player): Boolean {
        val (url, body) = get(p.url, p.referer, p.origin) ?: return false
        if (!body.trimStart().startsWith("#EXTM3U")) return false
        val lines = body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.none { it.startsWith("#EXT-X-STREAM-INF") }) return lines.any { !it.startsWith("#") }
        val first = lines.firstOrNull { !it.startsWith("#") } ?: return false
        val level = resolve(url, first) ?: return false
        val (_, lv) = get(level, p.referer, p.origin) ?: return false
        return lv.trimStart().startsWith("#EXTM3U")
    }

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
