package com.grant.freestreaminghub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSportsFeedParserTest {
    @Test
    fun parsesExtendedM3u() {
        val feed = """
            #EXTM3U
            #EXTINF:-1 tvg-id="x" tvg-logo="https://img.example/nfl.png" group-title="nfl",Team A vs Team B
            https://cdn.example/live/a.m3u8?token=1
            #EXTINF:-1 group-title="Soccer, Europe | Premier League",Arsenal vs Chelsea
            #EXTVLCOPT:http-user-agent=Foo
            https://cdn.example/live/b.m3u8
            #EXTINF:-1,No Group Game
            #EXTGRP:NBA
            https://cdn.example/live/c.m3u8
            #EXTINF:-1 group-title="NHL",Missing URL
            #EXTINF:-1 group-title="NHL",Dup
            https://cdn.example/live/a.m3u8?token=1
        """.trimIndent()
        val events = LiveSportsFeedRepository.parse(feed)
        assertEquals(listOf("Team A vs Team B", "Arsenal vs Chelsea", "No Group Game"), events.map { it.title })
        assertEquals(listOf("NFL", "Premier League", "NBA"), events.map { it.category })
        assertEquals("https://cdn.example/live/a.m3u8?token=1", events[0].streamUrl)
        assertEquals("https://img.example/nfl.png", events[0].logo)
        assertNull(events[1].logo)
        assertEquals(events.size, events.map { it.id }.toSet().size)
    }

    @Test
    fun parsesPipeLines() {
        val feed = "\uFEFF# comment\nNBA | Lakers vs Celtics | https://x.example/1.m3u8\nbad line\nSoccer|Team C vs Team D|http://x.example/2.m3u8\n"
        val events = LiveSportsFeedRepository.parse(feed)
        assertEquals(2, events.size)
        assertEquals("Lakers vs Celtics", events[0].title)
        assertEquals("Soccer", events[1].category)
    }

    @Test
    fun mediaUrlsAreBroadcastsAndSortFirst() {
        val feed = """
            NFL | Upcoming Game | https://site.example/watch/game-page
            NFL | Broadcast Game | https://cdn.example/live/index.m3u8?token=abc
            NBA | Dash Game | https://cdn.example/live/manifest.mpd
        """.trimIndent()
        val events = LiveSportsFeedRepository.parse(feed)
        assertEquals(listOf("Broadcast Game", "Dash Game", "Upcoming Game"), events.map { it.title })
        assertEquals(listOf(true, true, false), events.map { it.isBroadcast })
        assertTrue(LiveSportsFeedRepository.isDirectMedia("https://x.example/a/b.m3u8/token"))
        assertTrue(!LiveSportsFeedRepository.isDirectMedia("https://x.example/watch?v=m3u8"))
    }

    @Test
    fun readsStreamHeaders() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="NBA",Team A vs Team B
            #EXTVLCOPT:http-referrer=https://player.example/
            #EXTVLCOPT:http-user-agent=TestAgent
            https://cdn.example/a/index.m3u8
            #EXTINF:-1 group-title="NBA",Team C vs Team D
            https://cdn.example/b/index.m3u8
        """.trimIndent()
        val (a, b) = LiveSportsFeedRepository.parse(m3u)
        assertEquals(mapOf("Referer" to "https://player.example/", "User-Agent" to "TestAgent"), a.headers)
        // Headers don't leak into the next entry.
        assertTrue(b.headers.isEmpty())

        val piped = LiveSportsFeedRepository.parse("NFL | Team E vs Team F | https://cdn.example/c/index.m3u8|Referer=https%3A%2F%2Fsite.example%2F&Origin=https://site.example").single()
        assertEquals("https://cdn.example/c/index.m3u8", piped.streamUrl)
        assertTrue(piped.isBroadcast)
        assertEquals(mapOf("Referer" to "https://site.example/", "Origin" to "https://site.example"), piped.headers)
    }

    @Test
    fun hlsFlagMakesAPlaylistWithoutM3u8Playable() {
        val e = LiveSportsFeedRepository.parse("NCAAF | Team G vs Team H | https://cdn.example/playlist/1/load-playlist|Referer=https://player.example/e/1&Origin=https://player.example&Hls=1").single()
        assertTrue(e.isBroadcast)
        assertTrue(e.hls)
        assertEquals("https://cdn.example/playlist/1/load-playlist", e.streamUrl)
        assertEquals(mapOf("Referer" to "https://player.example/e/1", "Origin" to "https://player.example"), e.headers)
        val page = LiveSportsFeedRepository.parse("NCAAF | Team G vs Team H | https://site.example/cfb/g-vs-h/1").single()
        assertTrue(!page.isBroadcast)
        assertTrue(!page.hls)
    }

    @Test
    fun emptyOrJunkGivesNothing() {
        assertTrue(LiveSportsFeedRepository.parse("").isEmpty())
        assertTrue(LiveSportsFeedRepository.parse("<html>not a feed</html>").isEmpty())
    }

    @Test
    fun titlesLoseStatusClocksAndScores() {
        fun c(t: String) = LiveSportsFeedRepository.cleanTitle(t)
        assertEquals("Bengals Dolphins", c("In 7 min Bengals Dolphins"))
        assertEquals("Raiders Patriots", c("Today 7:30 PM Raiders Patriots"))
        assertEquals("Lakers vs Celtics", c("Tomorrow at 1 PM ET Lakers vs Celtics"))
        assertEquals("Man City vs Liverpool", c("LIVE 72' 2 Man City 0 Liverpool"))
        assertEquals("Arsenal vs Chelsea", c("LIVE 45'+2' 1 Arsenal 1 Chelsea"))
        assertEquals("Eagles vs Jaguars", c("LIVE 4th Qtr remaining 14 16 Eagles 14 Jaguars"))
        assertEquals("Real Madrid vs Barcelona", c("Real Madrid 2 Barcelona 1"))
        assertEquals("NFL Redzone", c("In 7 min NFL Redzone"))
        assertEquals("UFC 300: Main Card", c("LIVE UFC 300: Main Card"))
        assertEquals("Dodgers vs Braves", c("Dodgers vs Braves"))
        // The same stream keeps its id when only the countdown changes.
        val a = LiveSportsFeedRepository.parse("NFL | In 7 min Bengals Dolphins | https://cdn.example/s.m3u8").single()
        val b = LiveSportsFeedRepository.parse("NFL | In 2 min Bengals Dolphins | https://cdn.example/s.m3u8").single()
        assertEquals(a.id, b.id)
    }

    @Test
    fun catchAllStreamsGetASportFromKeywords() {
        fun k(t: String) = SportGuess.byKeyword(t)
        assertEquals("Golf", k("Today 1:00 PM Korn Ferry Tour Championship Round 4"))
        assertEquals("Golf", k("LIVE PGA Tour Champions: SAS Championship"))
        assertEquals("Darts", k("LIVE World Grand Prix Darts"))
        assertEquals("Soccer", k("LIVE 72' 2 Real Sociedad 0 Getafe"))
        assertEquals("Soccer", k("Today 7:00 PM Bayer 04 Leverkusen vs SC Freiburg"))
        assertEquals("Tennis", k("LIVE ATP Shanghai: Final"))
        assertEquals(null, k("Today 7:30 PM Something Else"))
        assertTrue(SportGuess.isGeneric("Live Sports"))
        assertTrue(!SportGuess.isGeneric("NFL"))
    }
}
