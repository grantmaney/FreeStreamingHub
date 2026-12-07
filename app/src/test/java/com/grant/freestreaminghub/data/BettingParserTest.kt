package com.grant.freestreaminghub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Parsers for the betting sources, with small samples in each site's format. */
class BettingParserTest {
    private fun team(id: String, name: String, short: String, abbr: String) =
        Team(id, name, short, abbr, null, null, null, null, emptyList(), false)

    private val start = ZonedDateTime.of(2026, 10, 8, 20, 15, 0, 0, ZoneId.of("America/New_York"))
    private val game = Game(
        id = "1", league = League.NFL,
        away = team("27", "Tampa Bay Buccaneers", "Buccaneers", "TB"),
        home = team("6", "Dallas Cowboys", "Cowboys", "DAL"),
        state = GameState.Upcoming, detail = "", period = 0, clock = null, start = start,
        venue = null, broadcasts = emptyList(), note = null, odds = null, situation = null,
    )

    @Test
    fun actionNetworkLines() {
        val body = """
            {"games":[{"start_time":"2026-10-09T00:15:00.000Z","home_team_id":140,"away_team_id":149,
              "teams":[{"id":140,"full_name":"Dallas Cowboys"},{"id":149,"full_name":"Tampa Bay Buccaneers"}],
              "odds":[
                {"book_id":15,"spread_home":-8.5,"spread_home_line":-108,"spread_away_line":-112,"total":48.5,"over":-110,"under":-110,"ml_home":-475,"ml_away":360},
                {"book_id":30,"spread_home":-3.5,"spread_home_line":-110,"spread_away_line":-110,"total":52.5,"ml_home":-205,"ml_away":170},
                {"book_id":68,"spread_home":-8.5,"spread_home_line":-115,"spread_away_line":-105,"total":48.5,"ml_home":-470,"ml_away":360},
                {"book_id":69,"spread_home":null,"total":null,"ml_home":null}
              ]}]}
        """.trimIndent()
        val g = Betting.parseActionNetwork(body).single()
        assertTrue(g.matches(game))
        assertEquals(-8.5, g.lines.consensus!!.spreadHome!!, 0.0)
        assertEquals(170, g.lines.open!!.mlAway)
        // A book with no numbers is dropped.
        assertEquals(listOf("DraftKings"), g.lines.books.map { it.book })
    }

    @Test
    fun actionNetworkLinesV2() {
        // The v2 scoreboard (v1 went 404 in Dec 2026): each book's markets, one entry per side.
        fun book(id: Int, spread: Double, sp: Int, total: Double, mlH: Int, mlA: Int) = """
            "$id":{"event":{
              "spread":[{"side":"away","value":${-spread},"odds":-110},{"side":"home","value":$spread,"odds":$sp}],
              "total":[{"side":"under","value":$total,"odds":-108},{"side":"over","value":$total,"odds":-112}],
              "moneyline":[{"side":"home","value":0,"odds":$mlH},{"side":"away","value":0,"odds":$mlA}]}}
        """
        val body = """
            {"games":[{"start_time":"2026-10-09T00:15:00.000Z","home_team_id":140,"away_team_id":149,
              "teams":[{"id":140,"full_name":"Dallas Cowboys"},{"id":149,"full_name":"Tampa Bay Buccaneers"}],
              "markets":{${book(15, -8.5, -108, 48.5, -475, 360)},${book(30, -3.5, -110, 52.5, -205, 170)},${book(68, -8.5, -115, 48.5, -470, 360)},
                "69":{"event":{}}}}]}
        """.trimIndent()
        val g = Betting.parseActionNetwork(body).single()
        assertTrue(g.matches(game))
        assertEquals(-8.5, g.lines.consensus!!.spreadHome!!, 0.0)
        assertEquals(-108, g.lines.consensus!!.spreadHomePrice)
        assertEquals(48.5, g.lines.consensus!!.total!!, 0.0)
        assertEquals(-112, g.lines.consensus!!.overPrice)
        assertEquals(170, g.lines.open!!.mlAway)
        assertEquals(listOf("DraftKings"), g.lines.books.map { it.book })
    }

    @Test
    fun cbsExpertPicks() {
        val html = """
            <table class="TableBase-table TableExpertPicks"><thead>
              Pete Prisco Week: 0-0-0 Overall: 25-37-2 Jared Dubin Week: 0-0-0 Overall: 28-34-2
            </thead><tbody>
            <tr class="TableBase-bodyTr"><td><a class="GameMatchup" href="/nfl/gametracker/preview/NFL_20261008_TB@DAL/"></a></td>
              <td><div class="TableExpertPicks-pickLayout"></div></td>
              <td><button data-config='{"meta":{"bets":[{"expertLabel":"Jared Dubin","position":2}]}}'><div class="BetButton-text"> DAL -8 </div></button></td>
            </tr></tbody></table>
        """.trimIndent()
        val g = Betting.parseCbs(html, "ats").single()
        assertEquals("TB", g.away)
        assertEquals("DAL", g.home)
        val pick = g.picks.getValue("Jared Dubin")
        assertEquals("DAL -8", pick.text)
        assertEquals("28-34-2", pick.record) // position 2 = second record
        assertTrue(g.matches(game))
    }

    @Test
    fun coversConsensus() {
        val html = """
            <table><tr><th>Matchup</th></tr>
            <tr><td><img alt="Tampa Bay Buccaneers Picks" src="x"><a>Tb</a><img alt="Dallas Cowboys Picks" src="y"><a>Dal</a></td>
              <td> Thu. Oct 08<br />8:15 pm ET </td>
              <td><span><span>40%</span></span><br /><span><span>60%</span></span></td>
              <td> +8.5<br />-8.5 </td><td> 426<br />643 </td><td>Details</td></tr></table>
        """.trimIndent()
        val c = Betting.parseCoversConsensus(html).single()
        assertEquals(40, c.awayPct)
        assertEquals(60, c.homePct)
        assertEquals("-8.5", c.homeLine)
        assertEquals(643, c.homeCount)
        assertTrue(c.matches(game))
    }

    @Test
    fun coversComputerPicksBothColumnOrders() {
        fun card(cols: String, away: String, home: String) = """
            <header class="GameCardHeader"><div>Tampa Bay @ Dallas</div>
            <time datetime="2026-10-09T00:15:00.0000000&#x2B;00:00">Today</time>
            <a aria-label="View matchup details for Tampa Bay Buccaneers at Dallas Cowboys">Matchup Stats</a></header>
            <table><tr><th>Team</th><th>Predicted Score</th>$cols</tr>
            <tr>$away</tr><tr>$home</tr></table>
            <ul><li>Cowboys are 5-0-1 ATS in their last 6 games as a home underdog.</li></ul>
            <div>Top Projection</div><div>Dak Prescott o9.5 Rushing Yards (51%)</div>
        """
        // Football order: Spread, Total, ML.
        val football = card(
            "<th>Spread</th><th>Total</th><th>ML</th>",
            "<td>TB</td><td>TB</td><td>19.30</td><td>+9.5</td><td>55%</td><td>Kalshi</td><td>o48.5</td><td>50%</td><td>ProphetX</td><td>20%</td><td>ProphetX</td>",
            "<td>DAL</td><td>DAL</td><td>27.09</td><td>-9.5</td><td>50%</td><td>Kalshi</td><td>u48.5</td><td>51%</td><td>Novig</td><td>81%</td><td>Novig</td>",
        )
        val f = Betting.parseCoversPicks(football).single()
        assertEquals(19.3, f.awayScore!!, 0.001)
        assertEquals(27.09, f.homeScore!!, 0.001)
        assertEquals(20, f.awayMl)
        assertEquals(81, f.homeMl)
        assertEquals("ProphetX", f.venue)
        assertEquals(1, f.trends.size)
        assertEquals("Dak Prescott o9.5 Rushing Yards (51%)", f.topProp)
        assertTrue(f.matches(game))

        // Hockey order: ML, Total, Puck Line (ML has no line value).
        val hockey = card(
            "<th>ML</th><th>Total</th><th>Puck Line</th>",
            "<td>TB</td><td>TB</td><td>2.85</td><td>39%</td><td>Novig</td><td>o6.0</td><td>54%</td><td>ProphetX</td><td>+1.5</td><td>62%</td><td>Novig</td>",
            "<td>DAL</td><td>DAL</td><td>3.68</td><td>62%</td><td>Novig</td><td>u6.5</td><td>53%</td><td>Novig</td><td>-1.5</td><td>39%</td><td>ProphetX</td>",
        )
        val h = Betting.parseCoversPicks(hockey).single()
        assertEquals(2.85, h.awayScore!!, 0.001)
        assertEquals(39, h.awayMl)
        assertEquals(62, h.homeMl)
    }

    @Test
    fun leansCombineSourcesAndNeedALine() {
        val lines = GameLines(BookLine("Consensus", -8.5, -110, -110, 48.5, -110, -110, -475, 360), null, emptyList())
        val experts = (1..4).map { ExpertPick("E$it", null, "DAL -8", "6", null, null) }
        val p = GamePicks(lines = lines, experts = experts, consensus = ConsensusPick(40, 60, "+8.5", "-8.5", 1, 1), model = ModelPick(19.3, 27.09))
        val spread = Betting.spreadLean(game, p)!!
        assertEquals("DAL -8.5", spread.label)
        // The public's side is no longer a reason; one source alone stays a weak lean.
        assertEquals(listOf("4 of 4 experts"), spread.reasons)
        assertTrue(spread.strength <= 0.28)
        val total = Betting.totalLean(game, p)!!
        assertEquals("Under 48.5", total.label)
        // No line, no lean.
        assertNull(Betting.spreadLean(game, p.copy(lines = null)))
        assertNotNull(Betting.spreadLean(game, p.copy(consensus = null)))
    }

    @Test
    fun junkPagesGiveNothing() {
        assertTrue(Betting.parseCbs("<html>nothing</html>", "ats").isEmpty())
        assertTrue(Betting.parseCoversConsensus("<html>nothing</html>").isEmpty())
        assertTrue(Betting.parseCoversPicks("<html>nothing</html>").isEmpty())
        assertTrue(Betting.parseActionNetwork("{}").isEmpty())
    }

    @Test
    fun leansNeedAnEdgeOverTheBooks() {
        // DAL -8.5 opened -6.5; 65% of bettors on TB: the line moved toward DAL against the public.
        val now = BookLine("Consensus", -8.5, -110, -110, 48.5, -110, -110, -400, 310)
        val open = BookLine("Open", -6.5, -110, -110, 46.5, -110, -110, -300, 240)
        val experts = (1..4).map { ExpertPick("E$it", null, "DAL -8", "6", null, null) }
        val p = GamePicks(lines = GameLines(now, open, emptyList()), experts = experts, consensus = ConsensusPick(65, 35, "+8.5", "-8.5", 1, 1),
            markets = MarketOdds(15, 85, "Kalshi"))
        val spread = Betting.spreadLean(game, p)!!
        assertEquals("DAL -8.5", spread.label)
        assertTrue(spread.reasons.any { it.startsWith("Line moved 2 toward DAL against 65%") })
        assertTrue(spread.reasons.any { it.startsWith("Markets DAL 85%") })
        assertTrue(spread.strength > 0.5)
        // Total moved up 2: over.
        assertEquals("Over 48.5", Betting.totalLean(game, p)!!.label)
        // Markets like DAL more than the books, but -400 is too big a favorite to offer.
        assertNull(Betting.moneylineLean(game, p))
        // Live games: pre-game sources say nothing about live lines.
        assertNull(Betting.spreadLean(game.copy(state = GameState.Live), p))
        assertNull(Betting.totalLean(game.copy(state = GameState.Live), p))
        // Books and markets agreeing on the favorite is no lean at all.
        val agreeing = GamePicks(lines = GameLines(now, null, emptyList()), markets = MarketOdds(23, 77, "Kalshi"))
        assertNull(Betting.moneylineLean(game, agreeing))
        assertNull(Betting.spreadLean(game, agreeing))
    }
}
