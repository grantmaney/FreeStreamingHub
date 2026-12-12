package com.grant.freestreaminghub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The on-device scraper's parsing, checked against the laptop script's (sync_source4.py) behavior. */
class StreamSiteTest {
    @Test
    fun gameLinksAndSports() {
        assertEquals("nba", StreamSite.gameSport("https://site.example/nba/lakers-vs-celtics/123"))
        assertEquals("ufc", StreamSite.gameSport("https://site.example/ufc-334/ufc/main-card"))
        assertNull(StreamSite.gameSport("https://site.example/nba/"))
        assertNull(StreamSite.gameSport("https://site.example/nbastreams"))
        assertNull(StreamSite.gameSport("https://site.example/about/us/now"))
    }

    @Test
    fun cardStates() {
        assertEquals("live", StreamSite.stateOf("Brigham Young Cougars IN PROGRESS Baylor Bears Live Streams"))
        assertEquals("live", StreamSite.stateOf("Duke 9:20 - 2ND HALF UNC Live Streams"))
        assertEquals("later", StreamSite.stateOf("Texans 8:20 PM Steelers Live Streams"))
        assertEquals("final", StreamSite.stateOf("Kings FINAL Ducks Live Streams"))
        assertEquals("live", StreamSite.stateOf("UFC 334 - 05:00 PM ET 2 hours ago"))
        assertEquals("final", StreamSite.stateOf("UFC 333 - 05:00 PM ET 9 hours ago"))
        assertEquals("unknown", StreamSite.stateOf("Something Live Streams"))
    }

    @Test
    fun cardTitles() {
        assertEquals("Brigham Young Cougars vs Baylor Bears", StreamSite.titleFromCard("Brigham Young Cougars IN PROGRESS Baylor Bears Live Streams"))
        assertEquals("Houston Texans vs Pittsburgh Steelers", StreamSite.titleFromCard("Houston Texans 8:20 PM Pittsburgh Steelers Live Streams"))
        assertEquals("UFC 334", StreamSite.titleFromCard("UFC 334 - 05:00 PM ET 2 hours ago Live Streams"))
    }

    @Test
    fun anchorsGiveAbsoluteLinksAndVisibleText() {
        val html = """
            <nav><a href="/nbastreams">NBA</a><a href='https://site.example/nflstreams#top'>NFL</a></nav>
            <a class="card" href="/nba/lakers-vs-celtics/123">
              <div><span>Los Angeles Lakers</span><span class="s">IN PROGRESS</span></div>
              <span>Boston Celtics</span> <em>Live Streams</em>
            </a>
            <a href="javascript:void(0)">x</a>
            <a href="/cfb/a-vs-b/9">Texas A&amp;M <b>3:30 PM</b> LSU</a>
        """.trimIndent()
        val links = StreamSite.anchors(html, "https://site.example/")
        assertEquals("https://site.example/nbastreams", links[0].first)
        assertEquals("https://site.example/nflstreams", links[1].first)
        assertEquals("https://site.example/nba/lakers-vs-celtics/123" to "Los Angeles Lakers IN PROGRESS Boston Celtics Live Streams", links[2])
        assertEquals("Texas A&M 3:30 PM LSU", links.last().second)
        assertEquals(4, links.size)
    }

    @Test
    fun playerFrameAndPlaylist() {
        val page = """<div><iframe width="100%" src="https://player.example/embed/abc?x=1&amp;y=2" allowfullscreen></iframe></div>"""
        assertEquals(listOf("https://player.example/embed/abc?x=1&y=2"), StreamSite.iframes(page))

        val code = """<script>var TITLE = "Montréal Canadiens vs Boston Bruins"; var SOURCE = "https:\/\/cdn.example\/playlist\/77\/load-playlist";</script>"""
        val p = StreamSite.playerIn(code, "https://player.example/embed/abc")!!
        assertEquals("https://cdn.example/playlist/77/load-playlist", p.url)
        assertEquals("https://player.example/embed/abc", p.referer)
        assertEquals("https://player.example", p.origin)
        assertEquals("Montréal Canadiens vs Boston Bruins", p.title)
        assertNull(StreamSite.playerIn("<script>var x = 1;</script>", "https://player.example/e"))

        val relative = StreamSite.playerIn("""SOURCE = '/hls/live.m3u8'""", "https://player.example/embed/abc")!!
        assertEquals("https://player.example/hls/live.m3u8", relative.url)
    }

    @Test
    fun linesParseBackIntoPlayableEvents() {
        val p = StreamSite.Player("https://cdn.example/playlist/77/load-playlist", "https://player.example/embed/abc", "https://player.example", "A vs B")
        val line = "NHL | A vs B | ${p.url}|${StreamSite.linkSuffix(p)}"
        val e = LiveSportsFeedRepository.parse(line).single()
        assertEquals(p.url, e.streamUrl)
        assertEquals(true, e.hls)
        assertEquals(true, e.isBroadcast)
        assertEquals(mapOf("Referer" to p.referer, "Origin" to p.origin), e.headers)

        val m3u8 = p.copy(url = "https://cdn.example/live/index.m3u8?t=1")
        val e2 = LiveSportsFeedRepository.parse("NHL | A vs B | ${m3u8.url}|${StreamSite.linkSuffix(m3u8)}").single()
        assertEquals(false, e2.hls)
        assertEquals(true, e2.isBroadcast)
    }
}
