package com.github.ljarka.picfort.core.server

import com.github.ljarka.picfort.core.network.NEEDS_API_KEY
import com.github.ljarka.picfort.core.network.ServerCheck
import com.github.ljarka.picfort.core.network.picfortUnreachableMessage
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException

/** The setup page's check of the Picfort server on iOS (T-086, T-169). */
class CheckPicfortServerTest {
    private val sent = mutableListOf<HttpRequestData>()

    private suspend fun check(
        address: String = "192.168.0.10:5000",
        wall: Int = 200,
        status: MockRequestHandleScope.() -> HttpResponseData,
    ): ServerCheck {
        val engine = MockEngine { request ->
            sent += request
            if (request.url.encodedPath == "/status") status() else respond("{}", HttpStatusCode.fromValue(wall))
        }
        return checkPicfortServer(serverHttpClient(engine), ServerAccess(address, "t", "k"))
    }

    @Test
    fun `asks for the status and then for the Wall with the login`() = runTest {
        assertEquals(ServerCheck.Works, check { respond("""{"status":"ok","immich":"ok"}""") })
        assertEquals(
            listOf("http://192.168.0.10:5000/status", "http://192.168.0.10:5000/wall?limit=1"),
            sent.map { it.url.toString() },
        )
        assertTrue(sent.all { it.headers["X-Picfort-Key"] == "k" })
        assertNull(sent[0].headers["Authorization"], "nobody knows yet that this is a Picfort server")
        assertEquals("Bearer t", sent[1].headers["Authorization"])
    }

    @Test
    fun `a server with a problem of its own`() = runTest {
        val immich = check { respond("""{"status":"ok","immich":"key_rejected"}""") }
        assertTrue("IMMICH_API_KEY" in assertIs<ServerCheck.Problem>(immich).message)
        assertEquals(1, sent.size, "the Wall would fail too")

        val wall = check(wall = 401) { respond("""{"status":"ok"}""") }
        assertTrue("IMMICH_URL" in assertIs<ServerCheck.Problem>(wall).message)
    }

    @Test
    fun `an address that is not a Picfort server`() = runTest {
        val airPlay = check {
            respond("", HttpStatusCode.Forbidden, headersOf(HttpHeaders.Server, "AirTunes/860.7.1"))
        }
        assertTrue("AirPlay" in assertIs<ServerCheck.Failed>(airPlay).message)
        assertEquals(
            ServerCheck.Failed(NEEDS_API_KEY),
            check { respond("", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.WWWAuthenticate, "Picfort-Key")) },
        )
        val lanUnreachable = assertIs<ServerCheck.Failed>(check { throw IOException("refused") })
        assertEquals("${picfortUnreachableMessage("192.168.0.10", 5000)} $LOCAL_NETWORK_HINT", lanUnreachable.message)
        val internetUnreachable = assertIs<ServerCheck.Failed>(
            check(address = "https://picfort.example.com") { throw IOException("refused") },
        )
        assertEquals(picfortUnreachableMessage("picfort.example.com", 443), internetUnreachable.message)
        assertTrue("Local Network" !in internetUnreachable.message)
        sent.clear()
        val plain = check(address = "http://picfort.example.com") { respond("""{"status":"ok"}""") }
        assertTrue(assertIs<ServerCheck.Failed>(plain).message.startsWith("Unencrypted http://"))
        assertTrue(sent.isEmpty())
    }
}
