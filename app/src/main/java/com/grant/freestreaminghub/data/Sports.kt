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

/**
 * Leagues on the Sports page, with TheSportsDB league IDs and the apps that usually carry them
 * in the US (shown when the API has no US channel listing for a game).
 */
enum class League(val id: Int, val label: String, val usuallyOn: List<String>) {
    NFL(4391, "NFL", listOf("YouTube TV", "Prime Video", "Peacock", "Paramount+", "ESPN")),
    NBA(4387, "NBA", listOf("ESPN", "Prime Video", "Peacock", "YouTube TV")),
    MLB(4424, "MLB", listOf("ESPN", "Apple TV", "YouTube TV", "Peacock")),
    NHL(4380, "NHL", listOf("ESPN", "YouTube TV", "HBO Max")),
    CFB(4479, "College Football", listOf("ESPN", "YouTube TV", "Peacock", "Paramount+")),
    MLS(4346, "MLS", listOf("Apple TV")),
    EPL(4328, "Premier League", listOf("Peacock", "YouTube TV")),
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
)

/** A TV channel showing a game. */
data class Channel(val name: String, val country: String)

// ---- TheSportsDB JSON (only the fields we use) ----

@Serializable
private data class SdbEvents(val events: List<SdbEvent>? = null)

@Serializable
private data class SdbEvent(
    val idEvent: String,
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

@Serializable
private data class SdbTvList(val tvevent: List<SdbTv>? = null)

@Serializable
private data class SdbTv(val strChannel: String? = null, val strCountry: String? = null)

private interface SportsDbApi {
    @GET("eventsday.php")
    suspend fun day(@Query("d") date: String, @Query("l") leagueId: Int): SdbEvents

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

    private data class Cached(val at: Long, val games: List<Game>)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Cached>()

    /**
     * Games from yesterday through tomorrow (US days start in UTC "tomorrow" in the evening, so
     * three UTC days cover everything relevant). Each league/day is cached for a minute, which
     * keeps auto-refresh well inside the free tier's rate limit.
     */
    suspend fun games(leagues: List<League>): List<Game> = coroutineScope {
        val today = LocalDate.now(ZoneOffset.UTC)
        val days = listOf(today.minusDays(1), today, today.plusDays(1))
        leagues.flatMap { l -> days.map { d -> async { day(l, d) } } }.awaitAll().flatten()
            .distinctBy { it.id }
    }

    private suspend fun day(league: League, date: LocalDate): List<Game> {
        val key = "${league.id}-$date"
        cache[key]?.takeIf { System.currentTimeMillis() - it.at < 60_000 }?.let { return it.games }
        val games = runCatching { api.day(date.toString(), league.id).events.orEmpty() }.getOrDefault(emptyList())
            .filter { it.strPostponed != "yes" }
            .map { it.toGame(league) }
        cache[key] = Cached(System.currentTimeMillis(), games)
        return games
    }

    /** TV channels for one game, US first. Empty if TheSportsDB has none. */
    suspend fun channels(gameId: String): List<Channel> =
        runCatching { api.tv(gameId).tvevent.orEmpty() }.getOrDefault(emptyList())
            .mapNotNull { t -> t.strChannel?.let { Channel(it, t.strCountry.orEmpty()) } }
            .distinctBy { it.name }
            .sortedByDescending { it.country == "United States" }

    private val FINAL = setOf("FT", "AOT", "AET", "AP", "Match Finished", "Game Finished", "Final", "FT/OT")
    private val NOT_STARTED = setOf("NS", "", "Not Started", "TBD", "PST", "CANC", "Postponed", "Cancelled")

    private fun SdbEvent.toGame(league: League): Game {
        val status = strStatus.orEmpty().trim()
        val start = strTimestamp?.let {
            runCatching { LocalDateTime.parse(it.removeSuffix("Z").substringBefore("+")).atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()
        }
        val state = when {
            status in FINAL -> GameState.Final
            status in NOT_STARTED -> GameState.Upcoming
            else -> GameState.Live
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
