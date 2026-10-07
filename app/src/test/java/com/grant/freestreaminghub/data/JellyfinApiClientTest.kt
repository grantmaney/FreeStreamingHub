package com.grant.freestreaminghub.data

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** JellyfinApiClient against a fake Jellyfin server. The token here is a made-up test value. */
class JellyfinApiClientTest {
    private val server = MockWebServer()
    private lateinit var base: HttpUrl
    private lateinit var client: JellyfinApiClient

    @Before fun setUp() {
        server.start()
        base = server.url("/jellyfin/")
        val http = MediaDataSources.mediaHttpClient(MediaServer.headers("test-token"), setOf(base.host))
        client = JellyfinApiClient(base, http, userId = "user-1")
    }

    @After fun tearDown() { server.close() }

    private val itemsJson = """
        {"Items":[
          {"Id":"m1","Name":"Night of the Living Dead","Type":"Movie","ProductionYear":1968,
           "Overview":"Zombies.","RunTimeTicks":57600000000,"CommunityRating":7.1,
           "ImageTags":{"Primary":"abc"},"UserData":{"Played":false,"PlaybackPositionTicks":6000000000},
           "SomeFieldWeDontUse":42},
          {"Id":"s1","Name":"The Twilight Zone","Type":"Series","UserData":{"Played":true}}
        ],"TotalRecordCount":2}
    """.trimIndent()

    @Test
    fun fetchLibraryItemsSendsTheRightRequest() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(itemsJson).build())

        client.fetchLibraryItems("lib-1", unplayedOnly = true).getOrThrow()

        val r = server.takeRequest()
        assertEquals("/jellyfin/Items", r.url.encodedPath)
        assertEquals("lib-1", r.url.queryParameter("ParentId"))
        assertEquals("Movie,Series", r.url.queryParameter("IncludeItemTypes"))
        assertEquals("true", r.url.queryParameter("Recursive"))
        assertEquals("IsUnplayed", r.url.queryParameter("Filters"))
        assertEquals("user-1", r.url.queryParameter("userId"))
        assertEquals("test-token", r.headers["X-Emby-Token"])
        assertTrue(r.headers["Authorization"]!!.startsWith("MediaBrowser "))
        assertTrue(r.headers["Authorization"]!!.contains("Token=\"test-token\""))
        assertNull("the token never goes in the URL", r.url.queryParameter("api_key"))
    }

    @Test
    fun fetchLibraryItemsWithoutTheUnplayedFilterLeavesItOut() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(itemsJson).build())

        client.fetchLibraryItems("lib-1").getOrThrow()

        assertNull(server.takeRequest().url.queryParameter("Filters"))
    }

    @Test
    fun fetchLibraryItemsMapsToCleanModels() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(itemsJson).build())

        val items = client.fetchLibraryItems("lib-1").getOrThrow()

        assertEquals(2, items.size)
        val movie = items[0]
        assertEquals("m1", movie.id)
        assertEquals("Night of the Living Dead", movie.title)
        assertEquals(MediaKind.Movie, movie.kind)
        assertEquals(1968, movie.year)
        assertEquals(96, movie.runtimeMinutes)
        assertEquals(600_000L, movie.resumePositionMs)
        assertFalse(movie.played)
        assertTrue(movie.isPlayable)
        assertEquals(base.toString() + "Items/m1/Images/Primary?tag=abc&maxHeight=450", movie.posterUrl)

        val series = items[1]
        assertEquals(MediaKind.Series, series.kind)
        assertTrue(series.played)
        assertFalse(series.isPlayable)
        assertNull(series.posterUrl)
        assertEquals("", series.overview)
    }

    @Test
    fun serverErrorsComeBackAsFailure() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).build())

        val result = client.fetchLibraryItems("lib-1")

        assertTrue(result.isFailure)
    }

    @Test
    fun streamUrls() {
        assertEquals(base.toString() + "Videos/m1/stream?static=true", client.getStreamUrl("m1"))
        assertEquals(
            base.toString() + "Videos/m1/master.m3u8?MediaSourceId=m1&VideoCodec=h264&AudioCodec=aac&MaxAudioChannels=2&SegmentContainer=ts",
            client.getStreamUrl("m1", StreamMode.Hls),
        )
    }

    @Test
    fun parseBaseUrlAcceptsTheUsualForms() {
        assertEquals("http://192.168.1.50:8096/", MediaServer.parseBaseUrl("192.168.1.50").toString())
        assertEquals("http://192.168.1.50:8920/", MediaServer.parseBaseUrl("192.168.1.50:8920").toString())
        assertEquals("http://192.168.1.50:8096/", MediaServer.parseBaseUrl("http://192.168.1.50:8096/").toString())
        assertEquals("https://jf.example.com/jellyfin/", MediaServer.parseBaseUrl("https://jf.example.com/jellyfin").toString())
        assertNull(MediaServer.parseBaseUrl(""))
        assertNull(MediaServer.parseBaseUrl("   "))
    }
}
