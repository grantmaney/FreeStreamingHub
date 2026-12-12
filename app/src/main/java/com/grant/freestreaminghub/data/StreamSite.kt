package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The stream list, made on this device (2026-12-12). Before, a laptop ran
 * scripts/sync_source4.py every 2 hours (plus game-time and phone-press runs) and uploaded the
 * list to the gist; now the app reads the stream site itself while it's open, so no PC has to
 * stay on and a game's stream shows up within a couple of minutes of the site posting it.
 *
 * It's the same method as sync_source4.py, in plain HTTP (no browser):
 *  1. The site's home page (and its sport pages) lists every game as a link
 *     /<sport>/<slug>/<id> whose text holds the status ("IN PROGRESS", "9:20 - 2ND HALF", a start time).
 *  2. A game page holds a player frame from another host; that frame's setup code names the
 *     game's playlist (SOURCE = "..."). The playlist only answers with the frame as Referer.
 *  3. A link counts once the playlist (and its first quality level) really answers.
 * The results are written as the same "Category | Title | link|Referer=…&Origin=…" lines the
 * laptop uploaded, so LiveSportsFeedRepository parses and matches them exactly as before.
 *
 * The site's address is SPORTS_FEED_SOURCE_4 in local.properties (BuildConfig.SPORTS_FEED_SOURCE).
 * Like a key, it and every link found are never logged or shown.
 */
object StreamSite {
    private val base: String = BuildConfig.SPORTS_FEED_SOURCE.trim().trimEnd('/')
    val isConfigured: Boolean get() = base.startsWith("https://") || base.startsWith("http://")

    /** A desktop Chrome, like the laptop's scraper; the site and player answer it normally. */
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    /** Game pages read at once (the laptop used 4 too). */
    private const val AT_ONCE = 4
    /** A new pass at most this often; Home and game pages ask every 2 minutes. */
    private const val PASS_MS = 2 * 60_000L
    /** The sport pages in the site's menu are read again after this long (the home page every pass). */
    private const val MENU_MS = 10 * 60_000L
    /** A working link is re-used this long before its game page is read again. */
    private const val FOUND_MS = 10 * 60_000L
    /** A live game with no link yet is tried again after this long. */
    private const val LIVE_RETRY_MS = 2 * 60_000L
    /** A game later today with no link yet is tried again after this long. */
    private const val LATER_RETRY_MS = 10 * 60_000L
    /** Today's not-started games opened per pass (the site often has a stream up before kickoff). */
    private const val LATER_MAX = 60
    /** Pages and playlists are small; anything bigger isn't what we're looking for. */
    private const val MAX_BYTES = 3L * 1024 * 1024

    /** The site's sport part of a game's address -> the league name the app expects ("ncaa" is college basketball here). */
    private val SPORT_LEAGUE = mapOf(
        "cfb" to "NCAAF", "ncaaf" to "NCAAF", "ncaa" to "NCAAB", "ncaab" to "NCAAB", "nfl" to "NFL", "nba" to "NBA",
        "wnba" to "WNBA", "nhl" to "NHL", "mlb" to "MLB", "mls" to "MLS", "f1" to "F1", "formula-1" to "F1",
        "nascar" to "NASCAR", "ufc" to "UFC", "mma" to "UFC",
    )
    private val SPORTS = SPORT_LEAGUE.keys + setOf("boxing", "aew", "wwe", "soccer", "football", "golf", "tennis", "racing", "motogp", "indycar")

    // ---- State: what the last pass found ----

    /** One game card from the site's lists. */
    internal data class Card(val url: String, val text: String, val sport: String) {
        val title: String get() = titleFromCard(text)
    }

    /** A game's playlist and the headers it needs. */
    internal data class Player(val url: String, val referer: String, val origin: String, val title: String)

    private class Check(val player: Player?, val at: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val passLock = Mutex()
    private var passStartedAt = 0L
    private var menuPages: List<String> = emptyList()
    private var menuCards: Map<String, Card> = emptyMap()
    private var menuReadAt = 0L
    private val checks = ConcurrentHashMap<String, Check>()

    /** The latest list, in the feed's "Category | Title | link" lines; empty before the first pass. */
    @Volatile var lines: String = ""
        private set

    /** When [lines] last changed (epoch ms; 0 = never). */
    @Volatile var updatedAt: Long = 0L
        private set

    private val _version = MutableStateFlow(0)
    /** Goes up each time [lines] changes, so Home can re-read the list right away. */
    val version: StateFlow<Int> = _version

    private val cookies = object : CookieJar {
        private val jar = ConcurrentHashMap<String, List<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            jar[url.host] = (jar[url.host].orEmpty().filterNot { old -> cookies.any { it.name == old.name } } + cookies)
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> = jar[url.host].orEmpty().filter { it.matches(url) }
    }

    /** Its own client: no other API's keys or headers ever reach the site or the player hosts. */
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .cookieJar(cookies)
            .build()
    }

    /**
     * Starts a pass in the background if the last one began over 2 minutes ago (and none is
     * running). Returns at once; [version] goes up as results come in. Nothing runs while the app
     * isn't asking, so a closed app never reads the site.
     */
    fun refreshIfStale() {
        if (!isConfigured || passLock.isLocked) return
        if (System.currentTimeMillis() - passStartedAt < PASS_MS) return
        scope.launch {
            passLock.withLock {
                if (System.currentTimeMillis() - passStartedAt < PASS_MS) return@withLock
                passStartedAt = System.currentTimeMillis()
                runCatching { pass() }
            }
        }
    }

    /**
     * Reads [streamUrl]'s game page again right now (the stream died mid-game: the site may have
     * moved it), then rebuilds the list. False when the link isn't one of ours.
     */
    suspend fun recheck(streamUrl: String): Boolean {
        val game = checks.entries.firstOrNull { it.value.player?.url == streamUrl }?.key ?: return false
        val player = runCatching { checkGame(game) }.getOrNull()
        checks[game] = Check(player, System.currentTimeMillis())
        lastCards?.let { publish(it.first, it.second) }
        return true
    }

    /** The cards and the games opened in the last pass, kept to rebuild the list after a recheck. */
    @Volatile private var lastCards: Pair<Collection<Card>, Set<String>>? = null

    private suspend fun pass() = coroutineScope {
        val cards = readCards()
        if (cards.isEmpty()) return@coroutineScope
        val liveOnEspn = runCatching { espnLive() }.getOrDefault(emptyList())
        val states = cards.associate { c ->
            var s = stateOf(c.text)
            if ((s == "later" || s == "final") && espnSaysLive(c, liveOnEspn)) s = "live"
            c.url to s
        }
        val live = cards.filter { states[it.url] == "live" || states[it.url] == "unknown" }
        val laterToday = cards.filter { states[it.url] == "later" && !Regex("""\btomorrow\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.text) }
            .take(LATER_MAX)
        val opened = (live + laterToday).map { it.url }.toSet()
        // Forget games that left the site's lists.
        checks.keys.retainAll(opened)

        // Placeholders first (Home shows "Stream soon"), then live games, then later ones.
        publish(cards, opened)
        val gate = Semaphore(AT_ONCE)
        suspend fun open(games: List<Card>, retryMs: Long) {
            val now = System.currentTimeMillis()
            games.filter { g ->
                val c = checks[g.url]
                c == null || now - c.at > if (c.player != null) FOUND_MS else retryMs
            }.map { g ->
                async { gate.withPermit { checks[g.url] = Check(runCatching { checkGame(g.url) }.getOrNull(), System.currentTimeMillis()) } }
            }.awaitAll()
        }
        open(live, LIVE_RETRY_MS)
        publish(cards, opened)
        open(laterToday, LATER_RETRY_MS)
        publish(cards, opened)
    }

    /** Writes [lines] from the cards and what's known about each game; bumps [version] if it changed. */
    private fun publish(cards: Collection<Card>, opened: Set<String>) {
        lastCards = cards to opened
        val out = mutableListOf("# Category | Title | StreamURL")
        for (c in cards) {
            val league = SPORT_LEAGUE[c.sport] ?: "Live Sports"
            val p = if (c.url in opened) checks[c.url]?.player else null
            val title = (p?.title?.takeIf { it.isNotBlank() } ?: c.title).replace("|", "-").trim()
            out += if (p != null) "$league | $title | ${p.url}|${linkSuffix(p)}" else "$league | $title | ${c.url}"
        }
        val text = out.joinToString("\n") + "\n"
        if (text != lines) {
            lines = text
            updatedAt = System.currentTimeMillis()
            _version.value++
        }
    }

    /** "Referer=…&Origin=…", plus "&Hls=1" when the playlist's address doesn't end in .m3u8. */
    internal fun linkSuffix(p: Player): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val s = "Referer=${enc(p.referer)}&Origin=${enc(p.origin)}"
        return if (".m3u8" !in p.url.substringBefore('?').lowercase()) "$s&Hls=1" else s
    }

    // ---- Reading the site ----

    /** Every game card on the home page and the sport pages in its menu, one per game link. */
    private suspend fun readCards(): Collection<Card> {
        val (landed, html) = get(base + "/") ?: return emptyList()
        // The address may redirect (another host, www or not); game links use the one it lands on.
        val site = origin(landed)
        val games = LinkedHashMap<String, Card>()
        fun add(page: String, pageHtml: String) {
            for ((href, text) in anchors(pageHtml, page)) {
                if (!href.startsWith(site)) continue
                val sport = gameSport(href) ?: continue
                val old = games[href]
                if (old == null || text.length > old.text.length) games[href] = Card(href, text, sport)
            }
        }
        add(landed, html)
        val now = System.currentTimeMillis()
        if (now - menuReadAt > MENU_MS || menuPages.isEmpty()) {
            menuPages = anchors(html, landed).map { it.first }
                .filter { it.startsWith(site) && Regex("""streams\d*/?$""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                .distinct().sorted()
            val menu = LinkedHashMap<String, Card>()
            val seen = mutableSetOf(landed.trimEnd('/'))
            for (page in menuPages) {
                val (at, body) = get(page, referer = "$site/") ?: continue
                if (!seen.add(at.trimEnd('/'))) continue
                for ((href, text) in anchors(body, at)) {
                    val sport = gameSport(href) ?: continue
                    if (!href.startsWith(site)) continue
                    val old = menu[href]
                    if (old == null || text.length > old.text.length) menu[href] = Card(href, text, sport)
                }
            }
            menuCards = menu
            menuReadAt = now
        }
        for (c in menuCards.values) {
            val old = games[c.url]
            if (old == null || c.text.length > old.text.length) games[c.url] = c
        }
        return games.values
    }

    /** A game page's playlist, or null when it has none that answers. */
    private suspend fun checkGame(gameUrl: String): Player? {
        val player = readPlayer(gameUrl) ?: return null
        return player.takeIf { playable(it) }
    }

    private suspend fun readPlayer(gameUrl: String): Player? {
        val (_, page) = get(gameUrl, referer = origin(gameUrl) + "/") ?: return null
        for (frameSrc in iframes(page)) {
            val frame = resolve(gameUrl, frameSrc) ?: continue
            if (!frame.startsWith("http")) continue
            val (_, code) = get(frame, referer = gameUrl) ?: continue
            playerIn(code, frame)?.let { return it }
        }
        return null
    }

    /** A real playlist whose first quality level (if it has levels) is a real playlist too. */
    private suspend fun playable(p: Player): Boolean {
        val headers = mapOf("Referer" to p.referer, "Origin" to p.origin)
        val (at, body) = get(p.url, headers = headers) ?: return false
        if (!body.trimStart().startsWith("#EXTM3U")) return false
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.none { it.startsWith("#EXT-X-STREAM-INF") }) return lines.any { !it.startsWith("#") }
        val first = lines.firstOrNull { !it.startsWith("#") } ?: return false
        val level = resolve(at, first) ?: return false
        val (_, levelBody) = get(level, headers = headers) ?: return false
        return levelBody.trimStart().startsWith("#EXTM3U")
    }

    /** (final URL, body) of a 200 answer, or null. */
    private suspend fun get(url: String, referer: String? = null, headers: Map<String, String> = emptyMap()): Pair<String, String>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .apply { referer?.let { header("Referer", it) } }
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .build()
                client.newCall(req).execute().use { r ->
                    if (r.code != 200) return@use null
                    val source = r.body.source()
                    source.request(MAX_BYTES + 1)
                    if (source.buffer.size > MAX_BYTES) return@use null
                    r.request.url.toString() to source.buffer.readUtf8()
                }
            }.getOrNull()
        }

    // ---- ESPN: the site's own status can be wrong ----

    /** Live games' team names from ESPN (already loaded for Home): (full names, nicknames) per game. */
    private suspend fun espnLive(): List<Pair<Set<String>, Set<String>>> =
        Sports.games().filter { it.state == GameState.Live }.map { g ->
            setOf(norm(g.away.name), norm(g.home.name)).minus("  ") to setOf(norm(g.away.shortName), norm(g.home.shortName)).minus("  ")
        }

    /**
     * 2026-11-15: a live Sunday night game was listed as starting at "01:20 AM", so a game ESPN
     * has as live is opened whatever its card says: a full team name, or both nicknames, in the
     * card's title or the game's address.
     */
    private fun espnSaysLive(c: Card, live: List<Pair<Set<String>, Set<String>>>): Boolean {
        val text = norm(c.title + " " + runCatching { URI(c.url).path }.getOrDefault("").replace("-", " "))
        return live.any { (full, nick) -> full.any { it in text } || (nick.size == 2 && nick.all { it in text }) }
    }

    // ---- Parsing (internal for tests) ----

    internal fun norm(text: String): String =
        " " + text.lowercase().replace("&", " and ").replace(Regex("[^a-z0-9]+"), " ").trim() + " "

    /** The sport in a game's address (/nba/slug/id or /slug/ufc/slug), or null for any other link. */
    internal fun gameSport(url: String): String? {
        val parts = runCatching { URI(url).path }.getOrNull().orEmpty().split('/').filter { it.isNotEmpty() }
        if (parts.size >= 3 && parts[0].lowercase() in SPORTS) return parts[0].lowercase()
        if (parts.size >= 3 && parts[1].lowercase() in SPORTS) return parts[1].lowercase()
        return null
    }

    private val finalRe = Regex("""\b(final|ft|ended|finished|full time)\b""", RegexOption.IGNORE_CASE)
    private val agoRe = Regex("""(\d+)\s+(minute|hour|day)s?\s+ago""", RegexOption.IGNORE_CASE)
    private val liveWords = Regex("""\bin progress\b|\bhalf\b|\bquarter\b|\bperiod\b|\binning\b|\bovertime\b|\blive\b""")
    private val laterRe = Regex("""\b\d{1,2}:\d{2}\s*[ap]m\b|\bfrom now\b|\btomorrow\b""", RegexOption.IGNORE_CASE)
    private val liveRe = Regex(
        """\b(in progress|live|half|halftime|quarter|q[1-4]|period|[1-3](st|nd|rd) (period|half)|ot|overtime|inning|top|bot|bottom|mid|end of)\b|\bago\b""",
        RegexOption.IGNORE_CASE,
    )

    /** "live", "later", "final" or "unknown", from a card's text. */
    internal fun stateOf(text: String): String {
        // Every card ends in "Live Streams", which says nothing about the game.
        val t = text.lowercase().replace(Regex("""\blive streams?\b"""), " ")
        if (finalRe.containsMatchIn(t)) return "final"
        agoRe.find(t)?.let { m ->
            val n = m.groupValues[1].toDouble()
            val hours = when (m.groupValues[2].lowercase()) { "minute" -> n / 60; "hour" -> n; else -> n * 24 }
            // Fights/shows show their start as "2 hours ago": past ~6 h they're over.
            return if (hours <= 6) "live" else "final"
        }
        if (liveWords.containsMatchIn(t)) return "live"
        if (laterRe.containsMatchIn(t)) return "later"
        return if (liveRe.containsMatchIn(t)) "live" else "unknown"
    }

    private val titleSplit = Regex(
        """\s+(?:IN PROGRESS|FINAL|HALFTIME|\d{1,2}:\d{2}\s*[AP]M|\d{1,2}:\d{2}\s*-\s*[^A-Z]*\d?\w*\s*(?:HALF|QUARTER|PERIOD|QTR|OT)|\d\w*\s+(?:HALF|QUARTER|PERIOD))\s+""",
    )

    /** "Brigham Young Cougars IN PROGRESS Baylor Bears Live Streams" -> "Brigham Young Cougars vs Baylor Bears". */
    internal fun titleFromCard(text: String): String {
        var t = text.trim().replace(Regex("""\s*Live Streams?\s*$""", RegexOption.IGNORE_CASE), "")
        t = t.replace(Regex("""\s+-\s+\d{1,2}:\d{2}\s*[AP]M\s+ET.*$"""), "") // "UFC 334 - 05:00 PM ET 2 hours ago"
        val parts = titleSplit.split(t, limit = 2)
        return if (parts.size == 2 && parts[1].isNotBlank()) "${parts[0].trim()} vs ${parts[1].trim()}" else t
    }

    private val anchorRe = Regex("""<a\b[^>]*?\bhref\s*=\s*(["'])(.*?)\1[^>]*>(.*?)</a\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val iframeRe = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val sourceRe = Regex("""\bSOURCE\s*=\s*["']([^"']+)["']""")
    private val titleRe = Regex("""\bTITLE\s*=\s*["']([^"']+)["']""")

    /** Every link on a page as (absolute address without #fragment, its visible text). */
    internal fun anchors(html: String, pageUrl: String): List<Pair<String, String>> =
        anchorRe.findAll(html).mapNotNull { m ->
            val href = resolve(pageUrl, unescapeHtml(m.groupValues[2]).trim())?.substringBefore('#') ?: return@mapNotNull null
            href to visibleText(m.groupValues[3])
        }.toList()

    internal fun iframes(html: String): List<String> = iframeRe.findAll(html).map { unescapeHtml(it.groupValues[1]) }.toList()

    /** The playlist named in a player frame's code, or null. */
    internal fun playerIn(code: String, frameUrl: String): Player? {
        val src = sourceRe.find(code)?.groupValues?.get(1) ?: return null
        val url = resolve(frameUrl, src.replace("\\/", "/")) ?: return null
        val title = titleRe.find(code)?.groupValues?.get(1)?.let { jsText(it) }.orEmpty()
        return Player(url = url, referer = frameUrl, origin = origin(frameUrl), title = title)
    }

    /** A tag's text as a browser shows it: tags and scripts out, entities decoded, spaces collapsed. */
    private fun visibleText(inner: String): String = unescapeHtml(
        inner.replace(Regex("""<(script|style)\b.*?</\1\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<[^>]+>"), " "),
    ).replace(Regex("""\s+"""), " ").trim()

    private val entityRe = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")
    private val namedEntities = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–", "mdash" to "—")

    internal fun unescapeHtml(s: String): String = entityRe.replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
            else -> namedEntities[e.lowercase()]
        } ?: m.value
    }

    /** A JavaScript string's text: "Montréal" -> "Montréal", "\/" -> "/", HTML entities decoded. */
    internal fun jsText(raw: String): String {
        val s = Regex("""\\u([0-9a-fA-F]{4})""").replace(raw) { it.groupValues[1].toInt(16).toChar().toString() }
            .replace(Regex("""\\(.)""")) { it.groupValues[1] }
        return unescapeHtml(s)
    }

    private fun resolve(base: String, href: String): String? = runCatching {
        if (href.startsWith("javascript:", ignoreCase = true) || href.startsWith("mailto:", ignoreCase = true)) return null
        URI(base).resolve(href.replace(" ", "%20")).toString()
    }.getOrNull()

    /** "https://host" of an address. */
    private fun origin(url: String): String = url.split('/').take(3).joinToString("/")
}
