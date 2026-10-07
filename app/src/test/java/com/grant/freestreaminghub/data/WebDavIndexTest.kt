package com.grant.freestreaminghub.data

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** WebDavIndex against a fake drive with nested folders. The credentials are made-up test values. */
class WebDavIndexTest {
    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var client: WebDavClient
    private lateinit var indexFile: File
    private var now = 1_000_000L

    /** Folder path → its children as (name, isFolder, size). "Broken" answers 403. */
    private val drive = mapOf(
        "/dav/" to listOf(Triple("Movies", true, 0L), Triple("Dune (2021).mkv", false, 2_000L), Triple("notes.txt", false, 10L), Triple(".hidden", true, 0L)),
        "/dav/Movies/" to listOf(Triple("Dune.2021.2160p.mkv", false, 8_000L), Triple("Heat (1995).mp4", false, 3_000L), Triple("Broken", true, 0L)),
        "/dav/.hidden/" to listOf(Triple("Secret (2020).mkv", false, 1L)),
    )

    private fun listing(path: String, children: List<Triple<String, Boolean, Long>>): String = buildString {
        append("""<?xml version="1.0"?><D:multistatus xmlns:D="DAV:">""")
        append("""<D:response><D:href>$path</D:href><D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>""")
        for ((name, isFolder, size) in children) {
            val href = path + name.replace(" ", "%20") + if (isFolder) "/" else ""
            val type = if (isFolder) "<D:collection/>" else ""
            val length = if (isFolder) "" else "<D:getcontentlength>$size</D:getcontentlength>"
            append("""<D:response><D:href>$href</D:href><D:propstat><D:prop><D:resourcetype>$type</D:resourcetype>$length</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>""")
        }
        append("</D:multistatus>")
    }

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val children = drive[path] ?: return MockResponse.Builder().code(if (path == "/dav/Movies/Broken/") 403 else 404).build()
                return MockResponse.Builder().code(207).body(listing(path, children)).build()
            }
        }
        server.start()
        val http = MediaDataSources.mediaHttpClient(WebDavServer.headers("grant", "test-pass"), setOf(server.url("/").host))
        client = WebDavClient(server.url("/dav/"), http)
        indexFile = File(tmp.root, "webdav/index.json")
    }

    @After fun tearDown() { server.close() }

    private fun index(scope: kotlinx.coroutines.CoroutineScope) =
        WebDavIndex(client, indexFile, maxAgeMs = 60_000, clock = { now }, backgroundScope = scope)

    @Test
    fun walksSubfoldersSkipsHiddenAndBrokenOnesAndKeepsOnlyVideos() = runBlocking {
        val videos = index(this).videos()

        assertEquals(setOf("Dune (2021).mkv", "Dune.2021.2160p.mkv", "Heat (1995).mp4"), videos.map { it.name }.toSet())
        assertFalse("hidden folders aren't walked", server.requestPaths().any { it.contains(".hidden") })
        assertTrue(indexFile.exists())
    }

    @Test
    fun findMovieReturnsTheBiggestMatchingFile() = runBlocking {
        val match = index(this).findMovie(listOf("Dune"), 2021)

        assertEquals("Dune.2021.2160p.mkv", match?.name)
        assertEquals("/dav/Movies/Dune.2021.2160p.mkv", match?.path)
    }

    @Test
    fun aSavedIndexAnswersWithoutTheServer() = runBlocking {
        index(this).videos()
        val requestsAfterBuild = server.requestCount

        val heat = index(this).findMovie(listOf("Heat"), 1995) // a new instance, as after an app restart

        assertEquals("Heat (1995).mp4", heat?.name)
        assertEquals(requestsAfterBuild, server.requestCount)
    }

    @Test
    fun aStaleIndexAnswersRightAwayAndRebuildsInTheBackground() {
        var requestsAfterBuild = 0
        runBlocking {
            index(this).videos()
            requestsAfterBuild = server.requestCount
            now += 120_000 // older than maxAgeMs

            assertEquals("answers from the stale index", 3, index(this).videos().size)
        } // runBlocking waits for the background rebuild it launched before returning
        assertTrue("the stale index was rebuilt", server.requestCount > requestsAfterBuild)
    }

    @Test
    fun anUnreachableDriveMeansNoMatchesAndNoSavedIndex() = runBlocking {
        server.close()

        assertTrue(index(this).videos().isEmpty())
        assertFalse(indexFile.exists())
    }

    private fun MockWebServer.requestPaths(): List<String> =
        (0 until requestCount).mapNotNull { takeRequest(0, java.util.concurrent.TimeUnit.SECONDS)?.url?.encodedPath }
}
