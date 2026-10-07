package com.grant.freestreaminghub.data

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds a fixed set of headers to outgoing requests.
 *
 * [allowedHosts]: if not null, headers are only added for these hosts; every other host
 * (third-party CDNs, redirect targets) gets the request unchanged. Null = every host,
 * so never put a key or token in [headers] without an allowlist.
 *
 * Attach it with addNetworkInterceptor so the host check runs again on each redirect hop.
 */
class HeaderInterceptor(
    headers: Map<String, String>,
    private val allowedHosts: Set<String>? = null,
) : Interceptor {

    // Copy, so later changes to the caller's map don't leak in.
    private val headers = headers.toMap()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (allowedHosts != null && request.url.host !in allowedHosts) {
            return chain.proceed(request)
        }
        val builder = request.newBuilder()
        headers.forEach { (name, value) -> builder.header(name, value) } // header() replaces any existing value
        return chain.proceed(builder.build())
    }
}
