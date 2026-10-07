package com.grant.freestreaminghub.data

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** WebDavClient and WebDavRepository against a fake WebDAV server. The credentials are made-up test values. */
class WebDavClientTest {
    private val server = MockWebServer()
    private lateinit var root: HttpUrl
    private lateinit var client: WebDavClient

    @Before fun setUp() {
        server.start()
        root = server.url("/dav/video/")
        val http = MediaDataSources.mediaHttpClient(WebDavServer.headers("grant", "test-pass"), setOf(root.host))
        client = WebDavClient(root, http)
    }

    @After fun tearDown() { server.close() }

    // Mixed prefixes (D: and lowercase d:) and a 404 propstat, like real servers send.
    private val listingXml = """
        <?xml version="1.0" encoding="utf-8"?>
        <D:multistatus xmlns:D="DAV:">
          <D:response>
            <D:href>/dav/video/</D:href>
            <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
          </D:response>
          <D:response>
            <D:href>/dav/video/Night%20of%20the%20Living%20Dead.mkv</D:href>
            <D:propstat>
              <D:prop><D:resourcetype/><D:getcontentlength>1468006400</D:getcontentlength><D:getcontenttype>video/x-matroska</D:getcontenttype></D:prop>
              <D:status>HTTP/1.1 200 OK</D:status>
            </D:propstat>
            <D:propstat><D:prop><D:displayname/></D:prop><D:status>HTTP/1.1 404 Not Found</D:status></D:propstat>
          </D:response>
          <d:response xmlns:d="DAV:">
            <d:href>/dav/video/Series/</d:href>
            <d:propstat><d:prop><d:displayname>Series</d:displayname><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
          </d:response>
          <D:response>
            <D:href>/dav/video/notes.txt</D:href>
            <D:propstat><D:prop><D:resourcetype/><D:getcontentlength>12</D:getcontentlength></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
          </D:response>
          <D:response>
            <D:href>/dav/video/.DS_Store</D:href>
            <D:propstat><D:prop><D:resourcetype/><D:getcontentlength>6148</D:getcontentlength></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat>
          </D:response>
        </D:multistatus>
    """.trimIndent()

    private fun multiStatus(body: String = listingXml) = MockResponse.Builder().code(207).body(body).build()

    @Test
    fun listSendsAPropfindWithBasicAuthInTheHeaderOnly() = runBlocking {
        server.enqueue(multiStatus())

        client.list().getOrThrow()

        val r = server.takeRequest()
        assertEquals("PROPFIND", r.method)
        assertEquals("/dav/video/", r.url.encodedPath)
        assertEquals("1", r.headers["Depth"])
        assertEquals(Credentials.basic("grant", "test-pass"), r.headers["Authorization"])
        assertTrue(r.body!!.utf8().contains("getcontentlength"))
        assertNull("credentials never go in the URL", r.url.username.ifEmpty { null })
    }

    @Test
    fun listParsesEntriesAndSkipsTheFolderItself() = runBlocking {
        server.enqueue(multiStatus())

        val entries = client.list().getOrThrow()

        assertEquals(listOf("Night of the Living Dead.mkv", "Series", "notes.txt", ".DS_Store"), entries.map { it.name })
        val film = entries[0]
        assertEquals("/dav/video/Night of the Living Dead.mkv", film.path)
        assertEquals(1_468_006_400L, film.size)
        assertEquals("video/x-matroska", film.contentType)
        assertFalse(film.isFolder)
        assertEquals(root.resolve("Night%20of%20the%20Living%20Dead.mkv"), film.url)
        assertTrue(entries[1].isFolder)
        assertNull(entries[1].size)
    }

    @Test
    fun repositorySortsFoldersFirstHidesDotFilesAndSpotsVideos() = runBlocking {
        server.enqueue(multiStatus())

        val items = WebDavRepository(client).folder().getOrThrow()

        assertEquals(listOf("Series", "Night of the Living Dead.mkv", "notes.txt"), items.map { it.name })
        assertEquals(listOf(DriveItemKind.Folder, DriveItemKind.Video, DriveItemKind.File), items.map { it.kind })
        assertEquals("1.4 GB", items[1].sizeLabel)
        assertEquals("MKV", items[1].extension)
    }

    @Test
    fun foldersOutsideTheDriveAreRefusedWithoutARequest() = runBlocking {
        val result = client.list(server.url("/other/"))

        assertTrue(result.isFailure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aWrongPasswordBecomesAReadableError() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).build())

        val error = client.list().exceptionOrNull()!!

        assertTrue(error.message!!.contains("HTTP 401"))
        assertFalse("the error never echoes the credentials", error.message!!.contains("test-pass"))
    }

    @Test
    fun anHtmlLoginPageIsAnErrorNotAnEmptyFolder() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("<html><body>Login</body></html>").build())

        assertTrue(client.list().exceptionOrNull()!!.message!!.contains("wasn't a WebDAV folder listing"))
    }

    @Test
    fun aDoctypeIsRejectedSoExternalEntitiesNeverLoad() = runBlocking {
        val xxe = """<?xml version="1.0"?><!DOCTYPE m [<!ENTITY x SYSTEM "file:///etc/passwd">]>""" +
            """<D:multistatus xmlns:D="DAV:"><D:response><D:href>&x;</D:href></D:response></D:multistatus>"""
        server.enqueue(multiStatus(xxe))

        assertTrue(client.list().isFailure)
    }

    @Test
    fun baseUrlGetsATrailingSlash() {
        assertEquals("https://nas.example.com/dav/video/", WebDavServer.parseBaseUrl("https://nas.example.com/dav/video").toString())
        assertNull(WebDavServer.parseBaseUrl(""))
        assertNull(WebDavServer.parseBaseUrl("nas.example.com"))
    }

    @Test
    fun videoFilesByExtensionOrContentType() {
        assertTrue(VideoFiles.isVideo("Film.MP4"))
        assertTrue(VideoFiles.isVideo("episode.mkv"))
        assertTrue(VideoFiles.isVideo("clip", "video/quicktime"))
        assertFalse(VideoFiles.isVideo("poster.jpg", "image/jpeg"))
    }

    @Test
    fun fileSizes() {
        assertEquals("512 B", formatFileSize(512))
        assertEquals("1.5 KB", formatFileSize(1536))
        assertEquals("700 MB", formatFileSize(700L * 1024 * 1024))
        assertEquals("4.4 GB", formatFileSize(4_700_000_000))
    }

    @Test
    fun webDavStreamsCarryOnlyTheDrivesHeaders() {
        val config = StreamConfig.forSource(StreamSource.WebDav, "https://nas.example.com/dav/a.mkv", "a")
        assertEquals(WebDavServer.allowedHosts(), config.allowedHosts)
        assertFalse(config.headers.containsKey("X-Emby-Token"))
        assertEquals("https://nas.example.com/dav/a.mkv".toHttpUrl().toString(), config.url)
    }
}
