package com.github.ljarka.picfort.core.server

import com.github.ljarka.picfort.core.network.cleartextNotAllowedMessage
import com.github.ljarka.picfort.core.network.defaultSchemeFor
import com.github.ljarka.picfort.core.network.isLocalNetworkHost
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.SendingRequest
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.isSecure
import io.ktor.http.parseUrl
import kotlinx.io.IOException

/** NSURLSession has one limit for connecting and for waiting between pieces of the answer. */
private const val TIMEOUT_MILLIS = 15_000L

private val HOST = Regex("""[A-Za-z0-9._-]+|\[[0-9A-Fa-f:.]+]""")

/** Plain http to an address outside the local network: nothing was sent. */
class CleartextNotAllowedException(host: String) : IOException(cleartextNotAllowedMessage(host))

/** The same rule as `CleartextPolicyInterceptor` on Android, for every request of the client. */
private val CleartextPolicy = createClientPlugin("CleartextPolicy") {
    on(SendingRequest) { request, _ ->
        val url = request.url
        if (!url.protocol.isSecure() && !isLocalNetworkHost(url.host)) throw CleartextNotAllowedException(url.host)
    }
}

/**
 * The HTTP client for Immich and the Picfort server on iOS. It doesn't follow redirects (they would take the
 * token and the key to another address) and keeps no answers on disk (Ktor turns cookies off itself).
 */
fun serverHttpClient(engine: HttpClientEngine = darwinEngine()): HttpClient = HttpClient(engine) {
    followRedirects = false
    install(HttpTimeout) { socketTimeoutMillis = TIMEOUT_MILLIS }
    install(CleartextPolicy)
}

/** NSURLSession without a cache of its own. */
fun darwinEngine(): HttpClientEngine = Darwin.create { configureSession { setURLCache(null) } }

/**
 * What people type as a server's address ("192.168.0.10:5000", "picfort.example.com/"), or null when it isn't
 * one. Without a scheme, the local network gets http:// and everything else https:// ([defaultSchemeFor]).
 */
fun serverUrl(input: String): Url? {
    val typed = input.trim().trimEnd('/')
    val url = parseUrl(if ("://" in input) typed else defaultSchemeFor(typed) + typed) ?: return null
    val web = url.protocol == URLProtocol.HTTP || url.protocol == URLProtocol.HTTPS
    return url.takeIf { web && HOST.matches(it.host) && it.user == null }
}
