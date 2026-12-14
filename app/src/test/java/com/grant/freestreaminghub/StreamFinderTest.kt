package com.grant.freestreaminghub

import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.StreamFinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The in-app stream search's parsing, on made-up pages shaped like the site's. */
class StreamFinderTest {
    private val base = "https://sports.example"

    private val listing = """
        <nav><a href="/nbastreams2">NBA</a> <a href="https://sports.example/soccer-live-streams/">Soccer</a>
        <a href="https://elsewhere.example/nflstreams2">Other site</a></nav>
        <a class="card" href="/nba/lakers-vs-celtics/123">
          <div>Los Angeles Lakers</div><span>IN PROGRESS</span><div>Boston Celtics</div><small>Live Streams</small>
        </a>
        <a href="/nhl/ducks-vs-kings/456"><b>Anaheim Ducks</b> 07:30 PM <b>Los Angeles Kings</b> Live Streams</a>
        <a href="/ufc-335/ufc/main-card">UFC 335 - 05:00 PM ET 2 hours ago Live Streams</a>
        <a href="/nfl/old-game/789">Team A FINAL Team B</a>
        <a href="/about">About</a>
        <a href="https://elsewhere.example/nba/x-vs-y/1">Not this site</a>
        <a href="/cfb/a-vs-b/9">A &amp; M Aggies 10:00 AM Tomorrow B Live Streams</a>
    """.trimIndent()

    @Test fun findsGameCardsOnTheSiteOnly() {
        val cards = StreamFinder.parseCards(listing, base)
        assertEquals(listOf("nba", "nhl", "ufc", "nfl", "cfb"), cards.map { it.sport })
        assertEquals("$base/nba/lakers-vs-celtics/123", cards[0].url)
        assertEquals("Los Angeles Lakers IN PROGRESS Boston Celtics Live Streams", cards[0].text)
        assertTrue(cards[4].text.startsWith("A & M Aggies"))
    }

    @Test fun findsSportPages() {
        assertEquals(listOf("$base/nbastreams2", "$base/soccer-live-streams/"), StreamFinder.sportPages(listing, base))
    }

    @Test fun readsCardStates() {
        val states = StreamFinder.parseCards(listing, base).map { StreamFinder.stateOf(it.text) }
        assertEquals(listOf("live", "later", "live", "final", "later"), states)
        assertEquals("final", StreamFinder.stateOf("UFC 330 - 08:00 PM ET 9 hours ago Live Streams"))
        assertEquals("unknown", StreamFinder.stateOf("Team A Team B Live Streams"))
    }

    @Test fun cardTitles() {
        assertEquals("Los Angeles Lakers vs Boston Celtics", StreamFinder.titleFromCard("Los Angeles Lakers IN PROGRESS Boston Celtics Live Streams"))
        assertEquals("Anaheim Ducks vs Los Angeles Kings", StreamFinder.titleFromCard("Anaheim Ducks 07:30 PM Los Angeles Kings Live Streams"))
        assertEquals("UFC 335", StreamFinder.titleFromCard("UFC 335 - 05:00 PM ET 2 hours ago Live Streams"))
    }

    @Test fun playerFrameAndPlaylist() {
        val game = """<div><iframe width="100%" src="//player.example/embed/abc?x=1&amp;y=2"></iframe></div>"""
        assertEquals(listOf("https://player.example/embed/abc?x=1&y=2"), StreamFinder.frames(game, "$base/nba/lakers-vs-celtics/123"))
        val code = """var TITLE = "Montréal vs Boston"; var SOURCE = "\/hls\/abc\/load-playlist";"""
        val p = StreamFinder.playerIn(code, "https://player.example/embed/abc")!!
        assertEquals("https://player.example/hls/abc/load-playlist", p.url)
        assertEquals("https://player.example/embed/abc", p.referer)
        assertEquals("https://player.example", p.origin)
        assertEquals("Montréal vs Boston", p.title)
        assertNull(StreamFinder.playerIn("var nothing = 1;", "https://player.example/embed/abc"))
    }

    @Test fun linesReadBackAsPlayableStreams() {
        val p = StreamFinder.playerIn("SOURCE = 'https://cdn.example/live/load-playlist?t=1&u=2'", "https://player.example/embed/abc")!!
        val line = StreamFinder.line(StreamFinder.leagueOf("nba"), "Lakers | Celtics", p)
        val e = LiveSportsFeedRepository.parse(line).single()
        assertEquals("NBA", e.category)
        assertEquals("https://cdn.example/live/load-playlist?t=1&u=2", e.streamUrl)
        assertTrue(e.isBroadcast && e.hls && !e.webPage)
        assertEquals("https://player.example/embed/abc", e.headers["Referer"])
        assertEquals("https://player.example", e.headers["Origin"])
        assertEquals("Live Sports", StreamFinder.leagueOf("boxing"))
    }

    @Test fun readsWhetherAPlaylistIsLive() {
        val live = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:1201
            #EXT-X-PROGRAM-DATE-TIME:2026-12-14T01:00:00.000Z
            #EXTINF:6.0,
            seg1201.ts?t=abc
            #EXTINF:6.0,
            seg1202.ts?t=abc
            #EXTINF:6.0,
            seg1203.ts?t=abc
        """.trimIndent()
        val f = StreamFinder.mediaFacts(live)!!
        assertEquals(false, f.ended)
        assertEquals("seg1203.ts?t=abc", f.newest)
        assertEquals(6, f.targetSeconds)
        // The newest piece starts 12 s after the dated one.
        assertEquals(java.time.Instant.parse("2026-12-14T01:00:12Z").toEpochMilli(), f.newestAt)

        assertTrue(StreamFinder.mediaFacts("$live\n#EXT-X-ENDLIST")!!.ended)
        assertTrue(StreamFinder.mediaFacts(live.replace("#EXT-X-TARGETDURATION:6", "#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-TARGETDURATION:6"))!!.ended)
        assertNull(StreamFinder.mediaFacts("#EXTM3U\n#EXT-X-TARGETDURATION:6"))
        assertNull(StreamFinder.mediaFacts("<html>offline</html>"))
        // No date lines: no time, still a playlist.
        assertNull(StreamFinder.mediaFacts("#EXTM3U\n#EXTINF:4,\na.ts")!!.newestAt)
        // "+0000" style offsets are read too.
        assertEquals(java.time.Instant.parse("2026-12-14T01:00:00Z").toEpochMilli(),
            StreamFinder.mediaFacts("#EXTM3U\n#EXT-X-PROGRAM-DATE-TIME:2026-12-14T01:00:00.000+0000\n#EXTINF:4,\na.ts")!!.newestAt)
    }
}
