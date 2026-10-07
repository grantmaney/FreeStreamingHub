package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.BuildConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import com.grant.freestreaminghub.HubApp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/**
 * Leagues on the Sports page, with TheSportsDB league IDs and the apps that usually carry them
 * in the US (shown when the API has no US channel listing for a game).
 */
enum class League(val id: Int, val label: String, val sport: String, val usuallyOn: List<String>, val typicalMinutes: Long) {
    NFL(4391, "NFL", "American Football", listOf("YouTube TV", "Prime Video", "Peacock", "Paramount+", "ESPN"), 210),
    NBA(4387, "NBA", "Basketball", listOf("ESPN", "Prime Video", "Peacock", "YouTube TV"), 150),
    MLB(4424, "MLB", "Baseball", listOf("ESPN", "Apple TV", "YouTube TV", "Peacock"), 200),
    NHL(4380, "NHL", "Ice Hockey", listOf("ESPN", "YouTube TV", "HBO Max"), 165),
    CFB(4479, "College Football", "American Football", listOf("ESPN", "YouTube TV", "Peacock", "Paramount+"), 225),
    MLS(4346, "MLS", "Soccer", listOf("Apple TV"), 120),
    EPL(4328, "Premier League", "Soccer", listOf("Peacock", "YouTube TV"), 120),
}

enum class GameState { Live, Upcoming, Final }

/** One game, ready to draw. Times are already in the TV's time zone. */
data class Game(
    val id: String,
    val league: League,
    val home: String,
    val away: String,
    val homeBadge: String?,
    val awayBadge: String?,
    val homeScore: String?,
    val awayScore: String?,
    val state: GameState,
    /** Raw status for live games, e.g. "Q3", "IN7", "HT". */
    val statusText: String,
    val start: ZonedDateTime?,
    val image: String?,
    val venue: String?,
    val highlightsUrl: String?,
    /** True when the score came from the live feed (seconds-fresh), not the schedule. */
    val liveFed: Boolean = false,
)

/** A TV channel showing a game. */
data class Channel(val name: String, val country: String)

// ---- TheSportsDB JSON (only the fields we use) ----

@Serializable
private data class SdbEvents(val events: List<SdbEvent>? = null)

@Serializable
private data class SdbEvent(
    val idEvent: String,
    val idLeague: String? = null,
    val strHomeTeam: String? = null,
    val strAwayTeam: String? = null,
    val strHomeTeamBadge: String? = null,
    val strAwayTeamBadge: String? = null,
    val intHomeScore: String? = null,
    val intAwayScore: String? = null,
    val strStatus: String? = null,
    val strTimestamp: String? = null,
    val strThumb: String? = null,
    val strPoster: String? = null,
    val strVenue: String? = null,
    val strVideo: String? = null,
    val strPostponed: String? = null,
)

/** One entry of the live-score feed (updates about every 30 s during games). */
@Serializable
private data class SdbLive(
    val idEvent: String,
    val idLeague: String? = null,
    val strHomeTeam: String? = null,
    val strAwayTeam: String? = null,
    val strHomeTeamBadge: String? = null,
    val strAwayTeamBadge: String? = null,
    val intHomeScore: String? = null,
    val intAwayScore: String? = null,
    val strStatus: String? = null,
    val strProgress: String? = null,
    val strTimestamp: String? = null,
)

@Serializable
private data class SdbLiveList(val livescore: List<SdbLive>? = null)

@Serializable
private data class SdbTvList(val tvevent: List<SdbTv>? = null)

@Serializable
private data class SdbTv(val strChannel: String? = null, val strCountry: String? = null)

private interface SportsDbApi {
    @GET("eventsday.php")
    suspend fun day(@Query("d") date: String, @Query("l") leagueId: Int): SdbEvents

    @GET("livescore.php")
    suspend fun live(@Query("s") sport: String): SdbLiveList

    @GET("lookuptv.php")
    suspend fun tv(@Query("id") eventId: String): SdbTvList
}

/**
 * Scores and schedules from TheSportsDB (thesportsdb.com), a documented sports API with a free tier.
 *
 * Its key goes in the URL path (that's the only way this API accepts keys). The default "123" is
 * TheSportsDB's public free key, not a secret; a personal key can be set as SPORTSDB_KEY in
 * local.properties. This client has no logging, so URLs are never printed.
 */
object Sports {
    private val json = Json { ignoreUnknownKeys = true }

    private val api: SportsDbApi by lazy {
        val key = BuildConfig.SPORTSDB_KEY.ifBlank { "123" }
        Retrofit.Builder()
            .baseUrl("https://www.thesportsdb.com/api/v1/json/$key/")
            .client(OkHttpClient())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SportsDbApi::class.java)
    }

    private data class Cached(val at: Long, val events: List<SdbEvent>)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Cached>()

    /** True when the last refresh couldn't reach TheSportsDB at all (shown as a hint on screen). */
    @Volatile var lastFetchFailed = false
        private set

    private data class CachedLive(val at: Long, val items: List<SdbLive>)
    private val liveCache = java.util.concurrent.ConcurrentHashMap<String, CachedLive>()

    /** When the live feed last answered (for "Updated 12s ago"). */
    @Volatile var liveUpdatedAt = 0L
        private set

    /**
     * Today's and tomorrow's schedule (cached 5 minutes) with live scores laid on top. The live
     * feed is one request per sport, cached 25 s, so the Sports page can refresh every 30 s and
     * stay far inside the free tier's ~30 requests/minute.
     */
    suspend fun games(leagues: List<League>): List<Game> = coroutineScope {
        // The API files games by UTC date. US viewers are behind UTC, so asking for the TV's local
        // today and tomorrow covers all of tonight (a 9 PM Eastern game is filed under tomorrow's UTC date).
        val today = LocalDate.now()
        val days = listOf(today, today.plusDays(1))
        val schedule = leagues.flatMap { l -> days.map { d -> async { l to leagueDay(l, d) } } }
        val live = leagues.map { it.sport }.distinct().map { sport -> async { liveFor(sport) } }
        val scheduled = schedule.awaitAll()
        val liveItems = live.awaitAll().filterNotNull().flatten()
        lastFetchFailed = scheduled.all { it.second == null } && liveItems.isEmpty()

        val byLeague = leagues.associateBy { it.id.toString() }
        val liveById = liveItems.associateBy { it.idEvent }
        val games = scheduled.flatMap { (league, events) ->
            events.orEmpty().filter { it.strPostponed != "yes" }.map { e ->
                val g = e.toGame(league)
                liveById[e.idEvent]?.let { g.withLive(it) } ?: g
            }
        }.toMutableList()
        // Live games for our leagues that the schedule didn't list (e.g. late-night day rollover).
        val known = games.map { it.id }.toSet()
        liveItems.filter { it.idEvent !in known && byLeague[it.idLeague] != null }.forEach { l ->
            val league = byLeague.getValue(l.idLeague!!)
            games += Game(
                id = l.idEvent, league = league, home = l.strHomeTeam.orEmpty(), away = l.strAwayTeam.orEmpty(),
                homeBadge = l.strHomeTeamBadge?.ifBlank { null }?.let { "$it/small" },
                awayBadge = l.strAwayTeamBadge?.ifBlank { null }?.let { "$it/small" },
                homeScore = null, awayScore = null, state = GameState.Upcoming, statusText = "",
                start = parseUtc(l.strTimestamp), image = null, venue = null, highlightsUrl = null,
            ).withLive(l)
        }
        games.distinctBy { it.id }
    }

    private suspend fun liveFor(sport: String): List<SdbLive>? {
        val cached = liveCache[sport]
        if (cached != null && System.currentTimeMillis() - cached.at < 25_000) return cached.items
        val fresh = runCatching { api.live(sport).livescore.orEmpty() }.getOrNull()
        if (fresh != null) {
            liveCache[sport] = CachedLive(System.currentTimeMillis(), fresh)
            liveUpdatedAt = System.currentTimeMillis()
            return fresh
        }
        return cached?.items
    }

    private fun Game.withLive(l: SdbLive): Game {
        val status = (l.strStatus ?: l.strProgress).orEmpty().trim()
        val state = when {
            status in FINAL || l.strProgress.equals("Final", true) -> GameState.Final
            status in NOT_STARTED -> state // keep our own start-time inference
            tooLongForLive(start, league) -> GameState.Final
            else -> GameState.Live
        }
        return copy(
            homeScore = l.intHomeScore ?: homeScore,
            awayScore = l.intAwayScore ?: awayScore,
            state = state,
            statusText = status.ifBlank { statusText },
            liveFed = true,
        )
    }

    /**
     * Events for one league on one UTC day, or null if it couldn't be fetched and nothing is cached.
     * Also saved to the app's cache folder, so the page opens instantly after a restart and still
     * shows the schedule if TheSportsDB is briefly unreachable or rate-limited.
     */
    private suspend fun leagueDay(league: League, date: LocalDate): List<SdbEvent>? {
        val key = "${league.id}-$date"
        val cached = cache[key] ?: readDisk(key)?.also { cache[key] = it }
        if (cached != null && System.currentTimeMillis() - cached.at < 300_000) return cached.events
        val fresh = runCatching { api.day(date.toString(), league.id).events.orEmpty() }.getOrNull()
        if (fresh != null) {
            cache[key] = Cached(System.currentTimeMillis(), fresh)
            writeDisk(key, fresh)
            return fresh
        }
        return cached?.events
    }

    private val eventList = ListSerializer(SdbEvent.serializer())

    private fun diskFile(key: String) = File(HubApp.appContext.cacheDir, "sportsdb/$key.json")

    private suspend fun readDisk(key: String): Cached? = withContext(Dispatchers.IO) {
        runCatching {
            val f = diskFile(key)
            if (f.exists()) Cached(f.lastModified(), json.decodeFromString(eventList, f.readText())) else null
        }.getOrNull()
    }

    private suspend fun writeDisk(key: String, events: List<SdbEvent>) = withContext(Dispatchers.IO) {
        runCatching {
            val f = diskFile(key)
            f.parentFile?.mkdirs()
            f.writeText(json.encodeToString(eventList, events))
            // Drop files from past days so the folder doesn't grow.
            val today = LocalDate.now(ZoneOffset.UTC).minusDays(1).toString()
            f.parentFile?.listFiles()?.filter { it.name.substringAfter('-').removeSuffix(".json") < today }?.forEach { it.delete() }
        }
    }

    /** TV channels for one game, US first. Empty if TheSportsDB has none. */
    suspend fun channels(gameId: String): List<Channel> =
        runCatching { api.tv(gameId).tvevent.orEmpty() }.getOrDefault(emptyList())
            .mapNotNull { t -> t.strChannel?.let { Channel(it, t.strCountry.orEmpty()) } }
            .distinctBy { it.name }
            .sortedByDescending { it.country == "United States" }

    private val FINAL = setOf("FT", "AOT", "AET", "AP", "Match Finished", "Game Finished", "Final", "FT/OT")
    private val NOT_STARTED = setOf("NS", "", "Not Started", "TBD", "PST", "CANC", "Postponed", "Cancelled")

    /**
     * A game far past its sport's usual length (1.6x, e.g. 5h20m for MLB) can't still be on.
     * The free feed sometimes never marks a finished game final, so we do it here.
     */
    private fun tooLongForLive(start: ZonedDateTime?, league: League): Boolean =
        start != null && ZonedDateTime.now().isAfter(start.plusMinutes(league.typicalMinutes * 8 / 5))

    /** "2026-10-06T22:00:00" (UTC) to the TV's time zone. */
    private fun parseUtc(ts: String?): ZonedDateTime? = ts?.let {
        runCatching { LocalDateTime.parse(it.removeSuffix("Z").substringBefore("+")).atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()
    }

    private fun SdbEvent.toGame(league: League): Game {
        val status = strStatus.orEmpty().trim()
        val start = parseUtc(strTimestamp)
        val reported = when {
            status in FINAL -> GameState.Final
            status in NOT_STARTED -> GameState.Upcoming
            tooLongForLive(start, league) -> GameState.Final
            else -> GameState.Live
        }
        // The free feed often doesn't update a game's status while it's being played, so a game
        // that has started can still say "not started". If the start time has passed and we're
        // within the sport's usual length, treat it as live.
        val now = ZonedDateTime.now()
        val state = if (reported == GameState.Upcoming && start != null && now.isAfter(start) &&
            now.isBefore(start.plusMinutes(league.typicalMinutes))
        ) {
            GameState.Live
        } else {
            reported
        }
        return Game(
            id = idEvent,
            league = league,
            home = strHomeTeam.orEmpty(),
            away = strAwayTeam.orEmpty(),
            homeBadge = strHomeTeamBadge?.ifBlank { null }?.let { "$it/small" },
            awayBadge = strAwayTeamBadge?.ifBlank { null }?.let { "$it/small" },
            homeScore = intHomeScore,
            awayScore = intAwayScore,
            state = state,
            statusText = status,
            start = start,
            image = strThumb?.ifBlank { null } ?: strPoster?.ifBlank { null },
            venue = strVenue?.ifBlank { null },
            highlightsUrl = strVideo?.ifBlank { null },
        )
    }
}
