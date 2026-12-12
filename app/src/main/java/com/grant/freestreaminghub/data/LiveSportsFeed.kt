package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** One live broadcast from the stream feed: "Team A vs Team B" in "NFL", playable from [streamUrl]. */
data class LiveEvent(
    /** Stable id for navigation (a hash, so the stream URL itself never goes into a route). */
    val id: String,
    val title: String,
    val category: String,
    /** The stream's address: an HLS playlist (.m3u8) or similar for a broadcast, a web page for a placeholder. */
    val streamUrl: String,
    /** Optional logo from the feed (tvg-logo). */
    val logo: String?,
    /**
     * True when [streamUrl] points straight at a media file the in-app player can open
     * (.m3u8, .mpd, .mp4, .ts): an active broadcast. False for a web-page wrapper, which
     * usually means the event hasn't started yet: a placeholder that can't be played here.
     */
    val isBroadcast: Boolean = true,
    /**
     * Request headers this stream needs (Referer, Origin, User-Agent), from the playlist's
     * #EXTVLCOPT lines or a "link|Referer=..." suffix. Empty = the player's defaults.
     */
    val headers: Map<String, String> = emptyMap(),
    /**
     * True when [streamUrl] is a game page to watch in the built-in browser ("link|Web=1" in the
     * list): the second site's games, whose player only runs inside its own page. Counts as
     * playable ([isBroadcast]) but can't go in a Multi-View box.
     */
    val webPage: Boolean = false,
    /**
     * True when [streamUrl] is an HLS playlist whose address doesn't end in .m3u8 ("link|Hls=1" in
     * the list; the fourth site's ".../load-playlist" links, 2026-11-14), so the player is told.
     */
    val hls: Boolean = false,
    /** The feed's own title before clean-up ("LIVE 72' 2 Man City 0 Liverpool"); used only to work out the sport. */
    val rawTitle: String = title,
)

/** What the Sports page gets back from the feed. */
sealed interface LiveFeedResult {
    /** Neither SPORTS_STREAM_FEED_URL nor SPORTS_FEED_SOURCE_4 is set in local.properties. */
    data object NotConfigured : LiveFeedResult
    data class Loaded(val events: List<LiveEvent>) : LiveFeedResult
    /** [message] is safe to show: it never contains the feed URL. */
    data class Failed(val message: String) : LiveFeedResult
}

/**
 * The live-stream list: links this device finds on the stream site itself ([StreamSite],
 * SPORTS_FEED_SOURCE_4, since 2026-12-12) first, then the manifest a PC may still upload to the
 * gist in local.properties (SPORTS_STREAM_FEED_URL). Either one alone is enough.
 * The gist The URL is treated like a key: it may carry an access token,
 * so it's never logged, shown, or put into error messages, and it has its own OkHttp client
 * with no interceptors (no other API's keys are ever sent to it).
 *
 * Feed formats understood:
 *  - Extended M3U, the usual live-playlist format:
 *      #EXTINF:-1 tvg-logo="https://…/logo.png" group-title="NFL",Team A vs Team B
 *      https://example.com/live/abc.m3u8
 *    (a `#EXTGRP:NFL` line before the URL also sets the category)
 *  - Simple lines:  NFL | Team A vs Team B | https://example.com/live/abc.m3u8
 */
object LiveSportsFeedRepository {
    private val feedUrl: String = BuildConfig.SPORTS_STREAM_FEED_URL

    /**
     * Test builds only: extra "Category | Title | URL" lines added to the list (recorded games the
     * break lab replays as if live). The TV's debug build reads them from a file; null = none.
     */
    var testStreams: () -> String? = { null }
    val isConfigured: Boolean get() = feedUrl.isNotBlank() || StreamSite.isConfigured

    /** Goes up when this device's own scraper finds new links; Home re-reads the list right away. */
    val changes get() = StreamSite.version

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** Re-fetch at most every minute; Home asks every 2 minutes, or right away on Refresh. */
    private const val CACHE_MS = 60_000L
    /** Feeds are small text files; anything bigger than this is not a playlist. */
    private const val MAX_BYTES = 2L * 1024 * 1024

    private val lock = Mutex()
    private var cached: List<LiveEvent> = emptyList()
    private var cachedAt = 0L
    /** The gist's text from the last good download, and when; re-read at most every [CACHE_MS]. */
    private var gistText = ""
    private var gistAt = 0L
    /** [StreamSite.version] the cached list was built from. */
    private var siteVersion = -1

    /** When the stream list was last downloaded successfully (0 = never). */
    val lastFetchedAt: Long get() = cachedAt

    /**
     * When the list itself last changed (this device's own find, or the PC's last upload to the
     * gist), in epoch ms; 0 when unknown. Home shows it so you can tell the list is current.
     */
    val listUpdatedAt: Long get() = maxOf(gistUpdatedAt, StreamSite.updatedAt)

    /** The gist's last change (0 when not a gist, or read through the plain link). */
    @Volatile private var gistUpdatedAt: Long = 0L

    /**
     * A gist feed (gist.githubusercontent.com/<user>/<id>/raw/.../<file>) is read through
     * GitHub's API instead of the plain link: the plain link can be up to 5 minutes stale, the
     * API about a minute, and it says when the gist last changed. No key is needed (GitHub
     * allows 60 such reads an hour per home connection); if it refuses, the plain link is used.
     */
    private val gist: Pair<String, String>? = run {
        val parts = feedUrl.substringBefore('?').trimEnd('/').split('/')
        if (parts.size >= 7 && parts[2].contains("gist.githubusercontent.com") && parts[5] == "raw") parts[4] to parts.last() else null
    }

    /**
     * The events, from cache when fresh. [force] re-downloads the gist (pull-to-refresh style).
     * Each call also lets [StreamSite] start a new pass in the background when due; its finds
     * are in the list as soon as they come in (see [changes]).
     */
    suspend fun events(force: Boolean = false): LiveFeedResult {
        if (!isConfigured) return LiveFeedResult.NotConfigured
        StreamSite.refreshIfStale()
        return lock.withLock {
            val now = System.currentTimeMillis()
            val gistDue = feedUrl.isNotBlank() && (force || now - gistAt >= CACHE_MS)
            if (!gistDue && cachedAt > 0 && siteVersion == StreamSite.version.value) return@withLock LiveFeedResult.Loaded(cached)
            var failure: Exception? = null
            if (gistDue) {
                try {
                    gistText = download()
                    gistAt = System.currentTimeMillis()
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    failure = e
                }
            }
            val version = StreamSite.version.value
            val site = StreamSite.lines
            if (gistAt == 0L && site.isEmpty() && cached.isEmpty()) {
                // Nothing yet: the gist failed (or isn't set) and the site's first pass hasn't landed.
                return@withLock if (failure != null && !StreamSite.isConfigured) LiveFeedResult.Failed(safeMessage(failure))
                else LiveFeedResult.Loaded(emptyList())
            }
            // This device's finds first: for a game in both, the fresher link wins the match.
            // Grant (2026-11-08): never open a site's web page; only real video links count.
            val text = site + "\n" + gistText + (runCatching { testStreams() }.getOrNull()?.let { "\n" + it } ?: "")
            val events = SportGuess.categorize(parse(text).filterNot { it.webPage })
            cached = events
            cachedAt = System.currentTimeMillis()
            siteVersion = version
            LiveFeedResult.Loaded(events)
        }
    }

    /**
     * The newest link for the same broadcast as [old] (same title), for when a stream dies
     * mid-game because the feed moved it. Re-downloads the feed (at most every 20 s). Prefers a
     * different link than [old]'s; returns [old]'s own entry if that's all there is, or null.
     */
    suspend fun freshFor(old: LiveEvent): LiveEvent? {
        // A link this device found: read its game page again first (the site may have moved it).
        runCatching { StreamSite.recheck(old.streamUrl) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        val r = events(force = System.currentTimeMillis() - gistAt > 20_000)
        val list = (r as? LiveFeedResult.Loaded)?.events ?: return null
        fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        val same = list.filter { it.isBroadcast && norm(it.title) == norm(old.title) }
        return same.firstOrNull { it.streamUrl != old.streamUrl } ?: same.firstOrNull()
    }

    /** Looks up an event from the last fetch (the player screen uses this). */
    fun find(id: String): LiveEvent? = cached.firstOrNull { it.id == id }

    /** The last downloaded list, without checking for a newer one (empty before the first). */
    fun cachedEvents(): List<LiveEvent> = cached

    private suspend fun download(): String {
        gist?.let { (id, file) ->
            runCatching { return fromGistApi(id, file) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
        return fromUrl(feedUrl)
    }

    private suspend fun fromGistApi(id: String, file: String): String = withContext(Dispatchers.IO) {
        val body = fromUrl("https://api.github.com/gists/$id", accept = "application/vnd.github+json")
        val root = Json.parseToJsonElement(body).jsonObject
        val entry = root["files"]?.jsonObject?.get(file)?.jsonObject ?: throw IOException("file not in gist")
        // Very large files come back cut short; the plain link has all of it.
        if (entry["truncated"]?.jsonPrimitive?.booleanOrNull == true) throw IOException("truncated")
        val content = entry["content"]?.jsonPrimitive?.contentOrNull ?: throw IOException("no content")
        root["updated_at"]?.jsonPrimitive?.contentOrNull?.let { at ->
            runCatching { gistUpdatedAt = java.time.Instant.parse(at).toEpochMilli() }
        }
        content
    }

    private suspend fun fromUrl(url: String, accept: String = "*/*"): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", accept).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw FeedHttpException(response.code)
            val body = response.body
            if (body.contentLength() > MAX_BYTES) throw IOException("too large")
            val source = body.source()
            source.request(MAX_BYTES + 1)
            if (source.buffer.size > MAX_BYTES) throw IOException("too large")
            source.buffer.readUtf8()
        }
    }

    private class FeedHttpException(val code: Int) : IOException("HTTP $code")

    /** Error text for the screen, built only from the error type (never from the URL or the exception message). */
    private fun safeMessage(e: Exception): String = when (e) {
        is FeedHttpException -> "The stream feed answered with error ${e.code}."
        is UnknownHostException -> "Couldn't find the stream feed's server. Check the URL or the TV's internet."
        is java.net.UnknownServiceException -> "The stream feed uses http://, which Android blocks. Use an https:// URL."
        is IllegalArgumentException -> "SPORTS_STREAM_FEED_URL isn't a valid http(s) URL."
        is java.net.SocketTimeoutException -> "The stream feed took too long to answer."
        is javax.net.ssl.SSLException -> "Secure connection to the stream feed failed (check the TV's clock)."
        else -> "Couldn't load the stream feed (${e::class.simpleName})."
    }

    // ---- Parsing ----

    /** "LIVE", "In 7 min", "Today 7:30 PM", "Tomorrow at 1 PM ET", "Starts in 2h" at the front. */
    private val statusPrefix = Regex(
        """^(?:live\b|(?:starts?\s+)?in\s+\d+\s*(?:min(?:ute)?s?|m|h|hrs?|hours?)\b\.?|(?:today|tonight|tomorrow|tmrw)\b(?:\s+at)?(?:\s+\d{1,2}(?::\d{2})?(?:\s*[ap]\.?m\.?)?(?:\s+[ecmp][sd]?t\b)?)?)[\s:•·|\-–—]*""",
        RegexOption.IGNORE_CASE,
    )
    /** A soccer minute at the front: 72'  45'+2'  90+3'. */
    private val matchMinute = Regex("""^\d{1,3}'?(?:\s*\+\s*\d{1,2})?'\s*""")
    /** A scoreline at the end: "2 Man City 0 Liverpool" (score first) … */
    private val scoreFirst = Regex("""(?:^|\s)\d{1,3}\s+([A-Za-z][^\d]*?)\s+\d{1,3}\s+([A-Za-z][^\d]*?)\s*$""")
    /** … or "Man City 2 Liverpool 0" (score after). */
    private val scoreAfter = Regex("""^([A-Za-z][^\d]*?)\s+\d{1,3}\s+([A-Za-z][^\d]*?)\s+\d{1,3}\s*$""")

    /**
     * Readable stream titles. Feeds often put the status in the title ("In 7 min Bengals
     * Dolphins", "Today 7:30 PM …", "LIVE 72' 2 Man City 0 Liverpool", "LIVE 4th … 14 16 Eagles
     * 14 Jaguars"); this keeps the teams ("Bengals Dolphins", "Man City vs Liverpool",
     * "Eagles vs Jaguars"). Streams matched to a game show that game's names instead.
     */
    internal fun cleanTitle(raw: String): String {
        var t = raw.trim()
        while (true) {
            val next = t.replace(statusPrefix, "").trim()
            if (next == t) break
            t = next
        }
        t = t.replace(matchMinute, "").trim()
        val score = scoreAfter.find(t) ?: scoreFirst.find(t)
        if (score != null) t = "${score.groupValues[1].trim()} vs ${score.groupValues[2].trim()}"
        return t.replace(Regex("""\s+"""), " ").trim().trim('-', '|', '•', '·', ':', '–', '—').trim().ifBlank { raw.trim() }
    }

    private val attrRegex = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")

    /** Parses either feed format into events, skipping anything without an http(s) stream URL. */
    internal fun parse(text: String): List<LiveEvent> {
        val lines = text.lineSequence().map { it.trim().removePrefix("﻿") }.filter { it.isNotEmpty() }.toList()
        val events = if (lines.any { it.startsWith("#EXTINF", ignoreCase = true) }) parseM3u(lines) else parsePipes(lines)
        // Same stream listed twice (common in merged feeds): keep the first.
        // Active broadcasts go first, placeholders after (stable sort keeps the feed's own order otherwise).
        return events.distinctBy { it.streamUrl }.sortedByDescending { it.isBroadcast }
    }

    /** File endings that mean "this is the media itself", not a page that wraps a player. */
    private val mediaExtensions = listOf(".m3u8", ".m3u", ".mpd", ".mp4", ".ts", ".m4s")

    /** True if [url]'s path (query and fragment ignored) ends in a media file, or names one mid-path (e.g. …/index.m3u8/token). */
    internal fun isDirectMedia(url: String): Boolean {
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        return mediaExtensions.any { path.endsWith(it) } || ".m3u8/" in path || ".mpd/" in path
    }

    private fun parseM3u(lines: List<String>): List<LiveEvent> {
        val out = mutableListOf<LiveEvent>()
        var title: String? = null
        var category: String? = null
        var logo: String? = null
        var headers = mutableMapOf<String, String>()
        for (line in lines) {
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val info = line.substringAfter(':')
                    val attrs = attrRegex.findAll(info).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }
                    // The title is after the first comma that isn't inside a quoted attribute.
                    title = info.replace(attrRegex, "").substringAfter(',', "").trim().ifEmpty { attrs["tvg-name"] }
                    category = attrs["group-title"]
                    logo = attrs["tvg-logo"]?.takeIf { it.startsWith("http") }
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> category = line.substringAfter(':').trim()
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':')
                    val name = opt.substringBefore('=').trim().lowercase()
                    val value = opt.substringAfter('=', "").trim()
                    VLC_HEADERS[name]?.let { if (value.isNotEmpty()) headers[it] = value }
                }
                line.startsWith("#") -> Unit // other tags (#EXTM3U, #EXTVLCOPT, …)
                else -> {
                    val t = title
                    if (t != null && isStreamUrl(line)) out += event(t, category, line, logo, headers)
                    title = null; category = null; logo = null; headers = mutableMapOf()
                }
            }
        }
        return out
    }

    private fun parsePipes(lines: List<String>): List<LiveEvent> = lines
        .filterNot { it.startsWith("#") }
        .mapNotNull { line ->
            // "Category | Title | URL", where the URL may carry its own "|Referer=…" suffix.
            val parts = line.split('|').map { it.trim() }
            val urlAt = parts.indexOfFirst { isStreamUrl(it) }
            if (urlAt < 2) return@mapNotNull null
            event(title = parts[1], category = parts[0], rawUrl = parts.drop(urlAt).joinToString("|"), logo = null)
        }

    private fun isStreamUrl(s: String) = s.startsWith("https://", ignoreCase = true) || s.startsWith("http://", ignoreCase = true)

    /** #EXTVLCOPT option names to the HTTP header they set. */
    private val VLC_HEADERS = mapOf("http-referrer" to "Referer", "http-referer" to "Referer", "http-user-agent" to "User-Agent", "http-origin" to "Origin")

    private fun event(title: String, category: String?, rawUrl: String, logo: String?, extra: Map<String, String> = emptyMap()): LiveEvent {
        // Kodi/IPTV style: "https://…/index.m3u8|Referer=https://…&User-Agent=…"
        val url = rawUrl.substringBefore('|').trim()
        val flags = rawUrl.substringAfter('|', "").split('&').map { it.trim().lowercase() }
        val web = "web=1" in flags
        val hls = "hls=1" in flags
        val piped = rawUrl.substringAfter('|', "").split('&').mapNotNull { kv ->
            val k = kv.substringBefore('=').trim()
            val v = java.net.URLDecoder.decode(kv.substringAfter('=', "").trim(), "UTF-8")
            val header = when (k.lowercase()) { "referer", "referrer" -> "Referer"; "origin" -> "Origin"; "user-agent" -> "User-Agent"; else -> null }
            if (header != null && v.isNotEmpty()) header to v else null
        }.toMap()
        // Cleaned before the id is made, so "In 7 min …" becoming "In 5 min …" on the next sync
        // is still the same stream.
        val clean = cleanTitle(title)
        return LiveEvent(
            id = Integer.toHexString(url.hashCode()) + Integer.toHexString(clean.hashCode()),
            title = clean.ifBlank { "Live event" },
            category = normalizeCategory(category),
            streamUrl = url,
            logo = logo,
            isBroadcast = web || hls || isDirectMedia(url),
            headers = extra + piped,
            webPage = web,
            hls = hls,
            rawTitle = title,
        )
    }

    /** "nfl" → "NFL", "american football | nfl" → "NFL", blank → "Live". Unknown names keep their own spelling. */
    private fun normalizeCategory(raw: String?): String {
        val c = raw?.substringAfterLast('|')?.substringAfterLast(';')?.trim().orEmpty()
        if (c.isEmpty()) return "Live"
        val known = listOf("NFL", "NBA", "MLB", "NHL", "NCAAF", "NCAAB", "MLS", "WNBA", "UFC", "F1", "NASCAR", "PGA")
        return known.firstOrNull { it.equals(c, ignoreCase = true) } ?: c
    }
}
