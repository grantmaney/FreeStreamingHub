package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The self-hosted Jellyfin server, from local.properties at build time:
 * MEDIA_SERVER_HOST (address), MEDIA_SERVER_TOKEN (access token), MEDIA_SERVER_USER_ID (optional).
 */
object MediaServer {
    private const val JELLYFIN_DEFAULT_PORT = 8096

    /** Base URL ending in "/", or null if MEDIA_SERVER_HOST is blank or not a valid address. */
    val baseUrl: HttpUrl? = parseBaseUrl(BuildConfig.MEDIA_SERVER_HOST)
    private val token: String = BuildConfig.MEDIA_SERVER_TOKEN
    val userId: String = BuildConfig.MEDIA_SERVER_USER_ID

    /** True when both the address and the token are set, so the app can show "Play from Server". */
    val isConfigured: Boolean get() = baseUrl != null && token.isNotBlank()

    /** The only host that gets the auth headers. Empty = no host gets them. */
    fun allowedHosts(): Set<String> = baseUrl?.let { setOf(it.host) } ?: emptySet()

    /** Client headers plus the token, for requests to the server (API calls and streams). */
    fun headers(token: String = this.token): Map<String, String> =
        MediaDataSources.clientHeaders() + if (token.isBlank()) emptyMap() else authHeaders(token)

    /**
     * Jellyfin auth. The `Authorization: MediaBrowser ...` header is the current standard; Jellyfin 12
     * turns the legacy X-Emby-Token header off by default, so it's sent too only for older servers.
     */
    private fun authHeaders(token: String): Map<String, String> = mapOf(
        "Authorization" to "MediaBrowser Client=\"hub\", Device=\"Android TV\", DeviceId=\"hub-androidtv\", " +
            "Version=\"${BuildConfig.VERSION_NAME}\", Token=\"$token\"",
        "X-Emby-Token" to token,
    )

    /**
     * Accepts "http://192.168.1.50:8096", "https://jellyfin.example.com/jellyfin", or a bare
     * host/IP ("192.168.1.50" = http on port 8096). Returns a URL ending in "/" for Retrofit.
     */
    internal fun parseBaseUrl(raw: String): HttpUrl? {
        val s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return null
        val hasScheme = "://" in s
        val url = (if (hasScheme) s else "http://$s").toHttpUrlOrNull() ?: return null
        val withPort = if (!hasScheme && ':' !in s) url.newBuilder().port(JELLYFIN_DEFAULT_PORT).build() else url
        return "${withPort.toString().trimEnd('/')}/".toHttpUrlOrNull()
    }
}
