package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.UnknownServiceException

/**
 * The WebDAV drive, from local.properties at build time:
 * WEBDAV_SERVER_URL (the folder to open first), WEBDAV_USERNAME, WEBDAV_PASSWORD.
 */
object WebDavServer {
    /** The starting folder, ending in "/", or null if WEBDAV_SERVER_URL is blank or not a valid address. */
    val baseUrl: HttpUrl? = parseBaseUrl(BuildConfig.WEBDAV_SERVER_URL)
    private val username: String = BuildConfig.WEBDAV_USERNAME
    private val password: String = BuildConfig.WEBDAV_PASSWORD

    /** True when the address is set, so Home can show "Drive". (Some servers allow anonymous access.) */
    val isConfigured: Boolean get() = baseUrl != null

    /** The only host that gets the Basic auth header. Empty = no host gets it. */
    fun allowedHosts(): Set<String> = baseUrl?.let { setOf(it.host) } ?: emptySet()

    /** Client headers plus Basic auth, for PROPFIND listings and for the player's range requests. */
    fun headers(username: String = this.username, password: String = this.password): Map<String, String> =
        MediaDataSources.clientHeaders() +
            if (username.isBlank()) emptyMap() else mapOf("Authorization" to Credentials.basic(username, password, Charsets.UTF_8))

    /** Accepts http(s) URLs only. Adds the trailing "/" WebDAV servers expect on folders. */
    internal fun parseBaseUrl(raw: String): HttpUrl? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        return url.asFolder()
    }
}

/** The same URL with a trailing "/" on its path (WebDAV folders often 301 without one). */
internal fun HttpUrl.asFolder(): HttpUrl =
    if (encodedPath.endsWith("/")) this else newBuilder().addPathSegment("").build()

/** One file or folder in a WebDAV listing. [url] is absolute and carries no credentials. */
data class WebDavEntry(
    val url: HttpUrl,
    /** Decoded path on the server, e.g. "/video/Movies/Night of the Living Dead.mkv". */
    val path: String,
    val name: String,
    val isFolder: Boolean,
    /** Bytes; null for folders and servers that don't report it. */
    val size: Long?,
    val contentType: String?,
)

/**
 * Lists folders on a WebDAV server with PROPFIND (Depth: 1 = the folder and its direct children).
 *
 * [httpClient] must add the auth header for the server's host only; [fromBuildConfig] uses
 * MediaDataSources' client with WebDavServer's headers, the same setup the player uses for streams.
 */
class WebDavClient(
    /** The top folder. Listings outside it are refused, so a folder URL from the UI can't point elsewhere. */
    val rootUrl: HttpUrl,
    private val httpClient: OkHttpClient,
) {
    companion object {
        /** The client for the drive in local.properties, or null if it isn't set up. */
        fun fromBuildConfig(): WebDavClient? {
            val url = WebDavServer.baseUrl ?: return null
            val client = MediaDataSources.mediaHttpClient(WebDavServer.headers(), WebDavServer.allowedHosts())
            return WebDavClient(url, client)
        }

        private val XML = "application/xml; charset=utf-8".toMediaType()

        /** Ask only for the properties we use, instead of the server's full set ("allprop"). */
        private val PROPFIND_BODY = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:displayname/>
                <d:resourcetype/>
                <d:getcontentlength/>
                <d:getcontenttype/>
              </d:prop>
            </d:propfind>
        """.trimIndent()
    }

    /** True if [url] is [rootUrl] or somewhere below it, on the same server. */
    fun isInside(url: HttpUrl): Boolean =
        url.scheme == rootUrl.scheme && url.host == rootUrl.host && url.port == rootUrl.port &&
            url.asFolder().encodedPath.startsWith(rootUrl.encodedPath)

    /**
     * The files and folders directly inside [folder] (not the folder itself), in server order.
     * Network, auth, and parse errors come back as Result.failure with a readable message.
     */
    suspend fun list(folder: HttpUrl = rootUrl): Result<List<WebDavEntry>> = withContext(Dispatchers.IO) {
        try {
            require(isInside(folder)) { "That folder isn't on the drive." }
            val request = Request.Builder()
                .url(folder.asFolder())
                .header("Depth", "1")
                .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML))
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException(httpErrorMessage(response.code))
                // Resolve hrefs against the final URL, in case the server redirected the request.
                val entries = try {
                    WebDavXml.parseMultiStatus(response.body.byteStream(), response.request.url)
                } catch (e: Exception) {
                    throw IOException("The server's reply wasn't a WebDAV folder listing (${e::class.simpleName}).", e)
                }
                Result.success(entries)
            }
        } catch (e: CancellationException) {
            throw e // Let coroutine cancellation through (e.g. the screen closed).
        } catch (e: UnknownServiceException) {
            // Android 9+ refuses plain http:// unless the network security config allows that host.
            Result.failure(IOException("Android blocks unencrypted http:// for this server. Use an https:// address.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun httpErrorMessage(code: Int): String = when (code) {
        401 -> "The drive rejected the username or password (HTTP 401)."
        403 -> "This account can't open that folder (HTTP 403)."
        404 -> "That folder wasn't found on the drive (HTTP 404)."
        405, 501 -> "The server doesn't speak WebDAV at this address (HTTP $code)."
        else -> "The drive returned HTTP $code."
    }
}
