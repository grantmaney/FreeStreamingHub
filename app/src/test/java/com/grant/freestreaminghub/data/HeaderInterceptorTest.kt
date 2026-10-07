package com.grant.freestreaminghub.data

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Checks the media client's headers across redirects, using two local servers reached by
 * different host names ("localhost" = the media server host, "127.0.0.1" = some other host).
 */
class HeaderInterceptorTest {
    private val headers = mapOf("X-Client-Name" to "hub", "X-Client-Platform" to "androidtv")
    private val server = MockWebServer()
    private val other = MockWebServer()

    @Before fun setUp() { server.start(); other.start() }
    @After fun tearDown() { server.close(); other.close() }

    private fun MockWebServer.urlAt(host: String, path: String): HttpUrl = url(path).newBuilder().host(host).build()
    private fun redirectTo(location: String) = MockResponse.Builder().code(302).addHeader("Location", location).build()
    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()

    private fun OkHttpClient.fetch(url: HttpUrl): String =
        newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }

    @Test
    fun headersPersistThroughRedirectsOnTheServerHost() {
        // master.m3u8 -> 302 -> variant.m3u8 -> 302 -> segment.ts, all on the media server host
        server.enqueue(redirectTo("/variant.m3u8"))
        server.enqueue(redirectTo("/segment.ts"))
        server.enqueue(ok("segment"))
        val client = MediaDataSources.mediaHttpClient(headers, setOf("localhost"))

        assertEquals("segment", client.fetch(server.urlAt("localhost", "/master.m3u8")))
        repeat(3) { hop ->
            val r = server.takeRequest()
            assertEquals("hop $hop", "hub", r.headers["X-Client-Name"])
            assertEquals("hop $hop", "androidtv", r.headers["X-Client-Platform"])
        }
    }

    @Test
    fun headersAreDroppedWhenARedirectLeavesTheServerHost() {
        server.enqueue(redirectTo(other.urlAt("127.0.0.1", "/cdn/segment.ts").toString()))
        other.enqueue(ok("cdn"))
        val client = MediaDataSources.mediaHttpClient(headers, setOf("localhost"))

        assertEquals("cdn", client.fetch(server.urlAt("localhost", "/master.m3u8")))
        assertEquals("hub", server.takeRequest().headers["X-Client-Name"])
        assertNull(other.takeRequest().headers["X-Client-Name"])
    }

    @Test
    fun blankServerHostSendsNoHeaders() {
        server.enqueue(ok("plain"))
        val client = MediaDataSources.mediaHttpClient(headers, emptySet())

        assertEquals("plain", client.fetch(server.urlAt("localhost", "/master.m3u8")))
        assertNull(server.takeRequest().headers["X-Client-Name"])
    }
}
