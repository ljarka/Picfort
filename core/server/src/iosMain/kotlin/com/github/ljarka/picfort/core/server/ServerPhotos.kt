package com.github.ljarka.picfort.core.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.http.Url

/**
 * The HTTP client for photos, whose addresses come from the servers' answers. The Immich token goes only to
 * [immich] and to the Picfort server, the Picfort key only to the Picfort server: same scheme, host, port and
 * path. Any other address is asked without them. Redirects aren't followed ([serverHttpClient]).
 */
fun photosHttpClient(
    engine: HttpClientEngine = darwinEngine(),
    immich: () -> ServerAccess?,
    picfort: () -> ServerAccess?,
): HttpClient = serverHttpClient(engine).config {
    install(
        createClientPlugin("PhotoAccess") {
            onRequest { request, _ ->
                val access = accessFor(request.url.build(), listOfNotNull(immich(), picfort())) ?: return@onRequest
                request.bearerAuth(access.token)
                if (access.key.isNotEmpty()) request.header(PICFORT_KEY, access.key)
            }
        },
    )
}

/** The server [url] is on. When both are, as "/" and "/picfort" of one host, the longer path decides. */
private fun accessFor(url: Url, servers: List<ServerAccess>): ServerAccess? = servers
    .mapNotNull { access -> serverUrl(access.address)?.let { it to access } }
    .filter { (base, _) -> url.isUnder(base) }
    .maxByOrNull { (base, _) -> base.encodedPath.trimEnd('/').length }
    ?.second

private fun Url.isUnder(base: Url): Boolean {
    val path = base.encodedPath.trimEnd('/')
    return protocol == base.protocol &&
        host.equals(base.host, ignoreCase = true) &&
        port == base.port &&
        encodedPath.startsWith("$path/") &&
        // "/picfort/../other" is somewhere else, also written "%2e%2e".
        segments.none { it == ".." }
}
