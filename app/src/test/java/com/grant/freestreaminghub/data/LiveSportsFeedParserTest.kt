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
    fun emptyOrJunkGivesNothing() {
        assertTrue(LiveSportsFeedRepository.parse("").isEmpty())
        assertTrue(LiveSportsFeedRepository.parse("<html>not a feed</html>").isEmpty())
    }
}
