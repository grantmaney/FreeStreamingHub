package com.grant.freestreaminghub.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ESPN scoreboard parsing, with small hand-written payloads in ESPN's shape. */
class SportsParserTest {
    private fun board(events: String): JsonObject = Json.parseToJsonElement("""{"events":[$events]}""").jsonObject

    private fun team(id: String, name: String, short: String, abbr: String, homeAway: String, score: String) = """
        {"id":"$id","homeAway":"$homeAway","score":"$score","winner":false,
         "team":{"id":"$id","displayName":"$name","shortDisplayName":"$short","abbreviation":"$abbr",
                 "logo":"https://a.espncdn.com/i/teamlogos/mlb/500/scoreboard/$abbr.png","color":"005a9c"},
         "records":[{"type":"total","summary":"90-72"}],
         "linescores":[{"displayValue":"1"},{"displayValue":"0"}]}
    """

    @Test
    fun liveBaseballWithSituation() {
        val json = board(
            """
            {"id":"1","date":"2026-10-07T20:00Z",
             "status":{"period":7,"displayClock":"0:00","type":{"state":"in","shortDetail":"Top 7th"}},
             "competitions":[{"competitors":[${team("19", "Los Angeles Dodgers", "Dodgers", "LAD", "away", "3")},${team("15", "Atlanta Braves", "Braves", "ATL", "home", "1")}],
               "broadcasts":[{"names":["FS1"]}],
               "notes":[{"headline":"NLDS - Game 4"}],
               "situation":{"balls":2,"strikes":1,"outs":1,"onFirst":true,"onSecond":false,"onThird":true,
                            "batter":{"athlete":{"shortName":"M. Betts"}},"pitcher":{"athlete":{"shortName":"S. Strider"}},
                            "lastPlay":{"text":"Single to left.","probability":{"homeWinPercentage":0.3}}}}]}
            """,
        )
        val g = Sports.parseBoard(json, League.MLB).single()
        assertEquals(GameState.Live, g.state)
        assertEquals("Top 7th", g.detail)
        assertEquals("Dodgers", g.away.shortName)
        assertEquals("ATL", g.home.abbr)
        assertEquals("3", g.away.score)
        assertEquals("90-72", g.away.record)
        assertEquals(listOf("1", "0"), g.away.periods)
        assertEquals(listOf("FS1"), g.broadcasts)
        assertEquals("NLDS - Game 4", g.note)
        // Dark-background logo variant.
        assertTrue(g.away.logo!!.contains("/500-dark/"))
        val s = g.situation!!
        assertEquals(1, s.outs)
        assertTrue(s.onFirst && !s.onSecond && s.onThird)
        assertEquals("M. Betts", s.batter)
        assertEquals(0.3, s.homeWinPct!!, 0.0001)
    }

    @Test
    fun footballDownAndDistanceAndFinal() {
        val json = board(
            """
            {"id":"2","date":"2026-10-08T00:15Z","status":{"period":3,"type":{"state":"in","shortDetail":"3rd - 4:12"}},
             "competitions":[{"competitors":[${team("21", "Philadelphia Eagles", "Eagles", "PHI", "away", "17")},${team("30", "Jacksonville Jaguars", "Jaguars", "JAX", "home", "14")}],
               "situation":{"downDistanceText":"3rd & 4 at JAX 35","possession":"21","possessionText":"JAX 35","isRedZone":false,"homeTimeouts":2,"awayTimeouts":3}}]},
            {"id":"3","date":"2026-10-07T17:00Z","status":{"type":{"state":"post","shortDetail":"Final"}},
             "competitions":[{"competitors":[${team("1", "A Team", "A", "AAA", "away", "20")},${team("2", "B Team", "B", "BBB", "home", "27")}]}]}
            """,
        )
        val (live, final) = Sports.parseBoard(json, League.NFL)
        assertEquals("3rd & 4 at JAX 35", live.situation?.downDistance)
        assertEquals("21", live.situation?.possessionTeamId)
        assertEquals(GameState.Final, final.state)
        assertNull(final.situation)
    }

    @Test
    fun brokenEventIsSkippedNotFatal() {
        val json = board("""{"id":"9"}, {"no":"id"}""")
        assertTrue(Sports.parseBoard(json, League.NBA).isEmpty())
    }

    @Test
    fun streamsMatchGamesByTeamNames() {
        val json = board(
            """
            {"id":"1","date":"2026-10-07T20:00Z","status":{"type":{"state":"in","shortDetail":"Top 7th"}},
             "competitions":[{"competitors":[${team("19", "Los Angeles Dodgers", "Dodgers", "LAD", "away", "3")},${team("15", "Atlanta Braves", "Braves", "ATL", "home", "1")}]}]}
            """,
        )
        val g = Sports.parseBoard(json, League.MLB).single()
        fun ev(title: String, cat: String, url: String = "https://cdn.example/$title.m3u8") =
            LiveEvent(title.hashCode().toString(), title, cat, url, null, isBroadcast = url.endsWith(".m3u8"))
        val streams = listOf(
            ev("Braves vs Dodgers", "MLB"),
            ev("Lakers vs Celtics", "NBA"),
            ev("Atlanta Braves - New York Mets", "MLB"),
        )
        assertEquals("Braves vs Dodgers", g.findStream(streams)?.title)
        // Filed under the wrong sport: still this game, because it's live and names both teams...
        assertEquals("Dodgers vs Braves", g.findStream(listOf(ev("Dodgers vs Braves", "NFL")))?.title)
        // ...but one team's name isn't enough there.
        assertNull(g.findStream(listOf(ev("Dodgers vs Giants", "NFL"))))
        // A live broadcast wins over a placeholder page for the same game.
        val both = listOf(ev("Dodgers @ Braves", "MLB", "https://site.example/page"), ev("Dodgers vs Braves", "Live"))
        assertEquals("Dodgers vs Braves", g.findStream(both)?.title)
    }

    @Test
    fun oneUniquelyNamedTeamIsEnough() {
        val json = board(
            """
            {"id":"1","date":"2026-10-10T16:00Z","status":{"type":{"state":"in","shortDetail":"1st"}},
             "competitions":[{"competitors":[${team("16", "Sacramento State Hornets", "Sacramento St", "SAC", "away", "3")},${team("189", "Bowling Green Falcons", "Bowling Green", "BGSU", "home", "0")}]}]},
            {"id":"2","date":"2026-10-10T16:00Z","status":{"type":{"state":"in","shortDetail":"1st"}},
             "competitions":[{"competitors":[${team("84", "Indiana Hoosiers", "Indiana", "IU", "away", "0")},${team("158", "Nebraska Cornhuskers", "Nebraska", "NEB", "home", "0")}]}]},
            {"id":"3","date":"2026-10-10T16:00Z","status":{"type":{"state":"in","shortDetail":"1st"}},
             "competitions":[{"competitors":[${team("2", "Auburn Tigers", "Auburn", "AUB", "away", "0")},${team("99", "LSU Tigers", "LSU", "LSU", "home", "0")}]}]}
            """,
        )
        val games = Sports.parseBoard(json, League.CFB)
        fun ev(title: String) = LiveEvent(title.hashCode().toString(), title, "College Football", "https://cdn.example/${title.hashCode()}.m3u8", null, isBroadcast = true)
        val streams = listOf(
            ev("Sacramento State vs BGSU"),   // "St" read as "State"; BGSU isn't an ESPN name: one team is enough
            ev("IU Hoosiers @ Huskers"),      // "Hoosiers" is unique today
            ev("Tigers vs Wildcats"),         // only a shared nickname ("Tigers"): no match
        )
        val m = matchStreams(games, streams)
        assertEquals("Sacramento State vs BGSU", m[League.CFB to "1"]?.title)
        assertEquals("IU Hoosiers @ Huskers", m[League.CFB to "2"]?.title)
        assertNull(m[League.CFB to "3"])
    }

    @Test
    fun mislabelledSportFightsAndCatchAllsMatchSafely() {
        val json = { id: String, a: String, h: String -> """
            {"id":"$id","date":"2026-12-05T20:00Z","status":{"type":{"state":"in","shortDetail":"2nd"}},
             "competitions":[{"competitors":[$a,$h]}]}""" }
        // 2026-12-05: Montana played football (at Tarleton State) and basketball (at Utah State) at once.
        val football = Sports.parseBoard(board(json("10",
            team("149", "Montana Grizzlies", "Montana", "MONT", "away", "7"),
            team("2627", "Tarleton State Texans", "Tarleton St", "TAR", "home", "3"))), League.CFB)
        val hoops = Sports.parseBoard(board(json("20",
            team("149", "Montana Grizzlies", "Montana", "MONT", "away", "30"),
            team("328", "Utah State Aggies", "Utah State", "USU", "home", "35")) + "," + json("21",
            team("2253", "Grand Canyon Lopes", "Grand Canyon", "GC", "away", "40"),
            team("2541", "Santa Clara Broncos", "Santa Clara", "SCU", "home", "38"))), League.CBB)
        val games = football + hoops
        fun ev(title: String, cat: String) = LiveEvent(title.hashCode().toString(), title, cat, "https://cdn.example/${title.hashCode()}.m3u8", null, isBroadcast = true)
        val m = streamsByGame(games, listOf(
            ev("Tarleton State Texans vs Montana Grizzlies", "NCAAF"),
            ev("Utah State Aggies vs Montana Grizzlies", "NCAAF"),   // the site filed basketball as football
            ev("UFC 335: Oliveira vs. Lopes", "UFC"),                 // "Lopes" is Grand Canyon's nickname
            ev("Joao Lopes vs Someone Else", "Live Sports"),          // catch-all, one name only
        ))
        assertEquals(listOf("Tarleton State Texans vs Montana Grizzlies"), m[League.CFB to "10"]?.map { it.first.title })
        assertEquals(listOf("Utah State Aggies vs Montana Grizzlies"), m[League.CBB to "20"]?.map { it.first.title })
        assertNull(m[League.CBB to "21"])
    }

    @Test
    fun aSchoolNameInsideALongerOneDoesNotCount() {
        assertTrue(" south dakota coyotes vs northern arizona ".hasName(" south dakota "))
        assertFalse(" south dakota state vs weber state wildcats ".hasName(" south dakota "))
        assertFalse(" northern arizona vs south dakota ".hasName(" arizona "))
        assertFalse(" texas tech vs houston ".hasName(" texas "))
        assertFalse(" texas a and m vs lsu ".hasName(" texas "))
        assertFalse(" miami oh vs buffalo ".hasName(" miami "))
        assertTrue(" texas state vs houston ".hasName(" texas state "))
        assertTrue(" iowa vs iowa state ".hasName(" iowa "))
        assertTrue(" iowa vs iowa state ".hasName(" iowa state "))
    }
}
