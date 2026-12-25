package com.github.ljarka.picfort.core.server

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Where the Immich token and the Picfort key go when photos load, and where they never do. */
class ServerPhotosTest {
    private val sent = mutableListOf<HttpRequestData>()

    private fun engine(code: Int = 200, location: String = "") = MockEngine { request ->
        sent += request
        respond("", HttpStatusCode.fromValue(code), headersOf(HttpHeaders.Location, location))
    }

    /** The token and the key [url] was asked with. */
    private suspend fun secretsAt(
        url: String,
        immich: String = "https://photos.example.com",
        picfort: String = "http://192.168.0.10:5000",
        engine: MockEngine = engine(),
    ): Pair<String?, String?> {
        photosHttpClient(engine, { ServerAccess(immich, "token") }, { ServerAccess(picfort, "token", "key") }).get(url)
        return sent.last().headers.let { it["Authorization"] to it["X-Picfort-Key"] }
    }

    private val token = "Bearer token"

    @Test
    fun `Immich gets the token and Picfort also its key`() = runTest {
        assertEquals(token to null, secretsAt("https://photos.example.com/api/people/p/thumbnail"))
        assertEquals(token to null, secretsAt("https://PHOTOS.example.com:443/api/users/u/profile-image?v=1"))
        assertEquals(token to "key", secretsAt("http://192.168.0.10:5000/family/photo/a.jpg"))
    }

    @Test
    fun `any other address gets neither`() = runTest {
        listOf(
            "https://elsewhere.example.com/family/photo/a.jpg",
            "https://photos.example.com.elsewhere.example.com/a.jpg",
            "https://photos.example.com@elsewhere.example.com/a.jpg",
            "https://photos.example.com:8443/a.jpg",
            "http://192.168.0.10:5001/family/photo/a.jpg",
            "https://192.168.0.10:5000/family/photo/a.jpg",
        ).forEach { assertEquals(null to null, secretsAt(it), it) }
    }

    @Test
    fun `two servers on one host are told apart by the path`() = runTest {
        suspend fun at(path: String) = secretsAt("$HOME$path", immich = HOME, picfort = "$HOME/picfort")
        assertEquals(token to null, at("/api/people/p/thumbnail"))
        assertEquals(token to "key", at("/picfort/family/photo/a.jpg"))
        assertEquals(token to null, at("/picfort2/a.jpg"))

        suspend fun below(path: String) = secretsAt("$HOME$path", immich = "$HOME/immich", picfort = "$HOME/picfort")
        assertEquals(null to null, below("/other/a.jpg"))
        assertEquals(null to null, below("/picfort/../other/a.jpg"))
        assertEquals(null to null, below("/picfort/%2e%2e/other/a.jpg"))
    }

    @Test
    fun `a redirect is not followed`() = runTest {
        secretsAt(
            "http://192.168.0.10:5000/family/photo/a.jpg",
            engine = engine(302, "https://elsewhere.example.com/a.jpg"),
        )
        assertEquals("192.168.0.10", sent.single().url.host)
    }

    @Test
    fun `plain http outside the local network sends nothing`() = runTest {
        assertFailsWith<CleartextNotAllowedException> { secretsAt("http://photos.example.com/a.jpg") }
        assertTrue(sent.isEmpty())
    }

    private companion object {
        const val HOME = "https://home.example.com"
    }
}
