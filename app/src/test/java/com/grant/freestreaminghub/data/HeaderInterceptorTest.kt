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
 * different host names ("localhost" = the sandbox host, "127.0.0.1" = some other host).
 */
class HeaderInterceptorTest {
    private val headers = mapOf("X-Client-Name" to "hub", "X-Client-Platform" to "androidtv")
    private val sandbox = MockWebServer()
    private val other = MockWebServer()

    @Before fun setUp() { sandbox.start(); other.start() }
    @After fun tearDown() { sandbox.close(); other.close() }

    private fun MockWebServer.urlAt(host: String, path: String): HttpUrl = url(path).newBuilder().host(host).build()
    private fun redirectTo(location: String) = MockResponse.Builder().code(302).addHeader("Location", location).build()
    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()

    private fun OkHttpClient.fetch(url: HttpUrl): String =
        newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }

    @Test
    fun headersPersistThroughRedirectsOnTheSandboxHost() {
        // master.m3u8 -> 302 -> variant.m3u8 -> 302 -> segment.ts, all on the sandbox host
        sandbox.enqueue(redirectTo("/variant.m3u8"))
        sandbox.enqueue(redirectTo("/segment.ts"))
        sandbox.enqueue(ok("segment"))
        val client = MediaDataSources.mediaHttpClient(headers, setOf("localhost"))

        assertEquals("segment", client.fetch(sandbox.urlAt("localhost", "/master.m3u8")))
        repeat(3) { hop ->
            val r = sandbox.takeRequest()
            assertEquals("hop $hop", "hub", r.headers["X-Client-Name"])
            assertEquals("hop $hop", "androidtv", r.headers["X-Client-Platform"])
        }
    }

    @Test
    fun headersAreDroppedWhenARedirectLeavesTheSandboxHost() {
        sandbox.enqueue(redirectTo(other.urlAt("127.0.0.1", "/cdn/segment.ts").toString()))
        other.enqueue(ok("cdn"))
        val client = MediaDataSources.mediaHttpClient(headers, setOf("localhost"))

        assertEquals("cdn", client.fetch(sandbox.urlAt("localhost", "/master.m3u8")))
        assertEquals("hub", sandbox.takeRequest().headers["X-Client-Name"])
        assertNull(other.takeRequest().headers["X-Client-Name"])
    }

    @Test
    fun blankSandboxHostSendsNoHeaders() {
        sandbox.enqueue(ok("plain"))
        val client = MediaDataSources.mediaHttpClient(headers, emptySet())

        assertEquals("plain", client.fetch(sandbox.urlAt("localhost", "/master.m3u8")))
        assertNull(sandbox.takeRequest().headers["X-Client-Name"])
    }
}
