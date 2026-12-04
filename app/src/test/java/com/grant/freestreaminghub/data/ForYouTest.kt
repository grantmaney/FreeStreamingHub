package com.grant.freestreaminghub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Home's "for you" choices: the spotlight game, its reason, close games, and the watch log. */
class ForYouTest {
    private fun team(name: String, short: String, score: String?) =
        Team(short.lowercase(), name, short, short.take(3).uppercase(), null, null, null, score, emptyList(), false)

    private val start = ZonedDateTime.of(2026, 10, 25, 17, 20, 0, 0, ZoneId.of("America/Los_Angeles"))

    private fun game(
        id: String, league: League, away: Pair<String, String>, home: Pair<String, String>,
        scores: Pair<Int, Int>?, period: Int, state: GameState = GameState.Live, startAt: ZonedDateTime = start,
    ) = Game(
        id = id, league = league,
        away = team(away.first, away.second, scores?.first?.toString()),
        home = team(home.first, home.second, scores?.second?.toString()),
        state = state, detail = "", period = period, clock = null, start = startAt,
        venue = null, broadcasts = emptyList(), note = null, odds = null, situation = null,
    )

    private val blowout = game("1", League.NFL, "Kansas City Chiefs" to "Chiefs", "Seattle Seahawks" to "Seahawks", 0 to 27, period = 3)
    private val tight = game("2", League.NBA, "Memphis Grizzlies" to "Grizzlies", "Sacramento Kings" to "Kings", 101 to 99, period = 4)
    private val earlyTight = game("3", League.NHL, "Minnesota Wild" to "Wild", "Vancouver Canucks" to "Canucks", 0 to 0, period = 1)
    private val noStream: (Game) -> Boolean = { false }

    @Test
    fun closeMeansOneScoreInTheSecondHalf() {
        assertTrue(ForYou.isClose(tight))
        assertFalse(ForYou.isClose(blowout))
        // 0-0 but only the 1st period: not yet.
        assertFalse(ForYou.isClose(earlyTight))
        // College basketball's 1st half and football's 2nd quarter aren't the second half yet.
        assertFalse(ForYou.isClose(game("4", League.CBB, "Utah Valley Wolverines" to "Utah Valley", "Long Beach State Beach" to "Long Beach St", 38 to 39, period = 1)))
        assertTrue(ForYou.isClose(game("5", League.CBB, "Utah Valley Wolverines" to "Utah Valley", "Long Beach State Beach" to "Long Beach St", 60 to 61, period = 2)))
        assertFalse(ForYou.isClose(game("6", League.NFL, "Dallas Cowboys" to "Cowboys", "Philadelphia Eagles" to "Eagles", 7 to 7, period = 2)))
        assertTrue(ForYou.isClose(game("7", League.NHL, "Dallas Stars" to "Stars", "Seattle Kraken" to "Kraken", 1 to 2, period = 3)))
    }

    @Test
    fun yourTeamBeatsEverything() {
        val pick = ForYou.spotlight(listOf(tight, blowout), setOf("Seattle Seahawks"), WatchLog(), noStream)!!
        assertEquals(blowout, pick.game)
        assertEquals("Your team", pick.reason)
    }

    @Test
    fun noTeamOfYoursLiveMeansNoSpotlight() {
        // Close games and the league you watch most no longer earn the spotlight; only your teams do.
        var log = WatchLog()
        repeat(8) { log = log.plus(League.NFL, emptyList(), 3) }
        assertNull(ForYou.spotlight(listOf(blowout, tight, earlyTight), emptySet(), log, noStream))
        // Your team's next game isn't live yet: nothing either.
        val bills = game("9", League.NFL, "Baltimore Ravens" to "Ravens", "Buffalo Bills" to "Bills", null, 0, GameState.Upcoming, start.plusDays(1))
        assertNull(ForYou.spotlight(listOf(bills, tight), setOf("Buffalo Bills"), WatchLog(), noStream))
    }

    @Test
    fun theBestOfYourLiveGamesWins() {
        val favs = setOf("Seattle Seahawks", "Sacramento Kings")
        assertEquals(tight, ForYou.spotlight(listOf(blowout, tight), favs, WatchLog()) { it == tight }!!.game)
    }

    @Test
    fun watchLogSurvivesSavingAndFades() {
        val log = WatchLog().plus(League.NBA, listOf("Memphis Grizzlies", "Sacramento Kings"), 3).plus(League.NFL, emptyList(), 1)
        val back = WatchLog.decode(log.encode())
        assertEquals(log, back)
        assertEquals(3, back.teamCount("Memphis Grizzlies"))
        // Past 300 the counts are halved, so old habits fade.
        var big = WatchLog()
        repeat(101) { big = big.plus(League.MLB, emptyList(), 3) }
        assertTrue(big.leagues.getValue(League.MLB) < 300)
    }
}
