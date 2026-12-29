package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerCheck
import com.github.ljarka.picfort.core.server.serverHttpClient
import com.github.ljarka.picfort.ui.join.JoinLink
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException

private const val IMMICH = "http://192.168.0.10:2283"

/** What the setup page asks of an iPhone: Immich first, then the Picfort server with that login. */
class IosSetupTest {
    private val sent = mutableListOf<HttpRequestData>()
    private val answers = mutableMapOf(
        "/api/server/ping" to (200 to """{"res":"pong"}"""),
        "/api/auth/login" to
            (201 to """{"accessToken":"t","userId":"u","userEmail":"me@example.com","isAdmin":false}"""),
        "/status" to (200 to """{"status":"ok","immich":"ok"}"""),
        "/wall" to (200 to """{"posts":[]}"""),
        "/join" to (200 to """{"immich_url":"$IMMICH","immich_home_url":"http://nas","api_key":"k","servers":{}}"""),
    )
    private val saved = mutableListOf<Connection>()
    private var keychainWorks = true
    private val setup = IosSetup(
        serverHttpClient(
            MockEngine { request ->
                sent += request
                val (code, body) = answers[request.url.encodedPath] ?: throw IOException("refused")
                respond(body, HttpStatusCode.fromValue(code))
            },
        ),
        save = { connection -> keychainWorks.also { if (it) saved += connection } },
    )

    @Test
    fun `typed addresses`() {
        assertEquals(IMMICH, TypedAddresses.immichTarget(" 192.168.0.10:2283/api/ "))
        assertEquals("https://picfort.example.com", TypedAddresses.picfortTarget("picfort.example.com/"))
        listOf("", "my server", "ftp://nas").forEach { assertNull(TypedAddresses.immichTarget(it), it) }
    }

    @Test
    fun `signs in to Immich and shows the login to the Picfort server`() = runTest {
        assertNull(setup.checkImmich(IMMICH))
        assertNull(setup.signIn(IMMICH, "me@example.com", "pass word"))
        assertTrue(saved.isEmpty(), "nothing is kept without a Picfort server")
        assertEquals(ServerCheck.Works, setup.checkPicfort("192.168.0.10:5000", " k "))

        assertEquals(
            listOf("$IMMICH/api/server/ping", "$IMMICH/api/auth/login") +
                listOf("status", "wall?limit=1").map { "http://192.168.0.10:5000/$it" },
            sent.map { it.url.toString() },
        )
        assertEquals(
            """{"email":"me@example.com","password":"pass word"}""",
            sent[1].body.toByteArray().decodeToString(),
        )
        assertEquals("Bearer t", sent[3].headers["Authorization"])
        assertEquals("k", sent[3].headers["X-Picfort-Key"])
        assertTrue(sent.take(2).all { it.headers["X-Picfort-Key"] == null }, "the key is not for Immich")
        val connection = saved.single()
        assertEquals(connection, setup.connection)
        assertEquals("u" to "me@example.com", connection.userId to connection.email)
        assertEquals(IMMICH to "http://192.168.0.10:5000", connection.immich to connection.picfort)
    }

    @Test
    fun `the password never crosses the internet unencrypted`() = runTest {
        val message = setup.signIn("http://photos.example.com", "me@example.com", "pass word")
        assertTrue(message.orEmpty().startsWith("Unencrypted http://"), message)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `says what is wrong with Immich`() = runTest {
        answers["/api/auth/login"] = 401 to """{"message":"Incorrect email or password"}"""
        assertEquals("Wrong email or password", setup.signIn(IMMICH, "me@example.com", "x"))
        answers["/api/auth/login"] = 200 to "<html>"
        assertEquals("Server error (HTTP 200)", setup.signIn(IMMICH, "me@example.com", "x"))
        answers["/api/server/ping"] = 200 to "<html>"
        assertTrue(setup.checkImmich(IMMICH).orEmpty().startsWith("No Immich server found at $IMMICH"))
        answers.remove("/api/server/ping")
        assertTrue("Local Network" in setup.checkImmich(IMMICH).orEmpty())
        assertTrue("Local Network" !in assertNotNull(setup.checkImmich("https://photos.example.com")))
    }

    @Test
    fun `a login the Keychain refuses is not a connection`() = runTest {
        setup.signIn(IMMICH, "me@example.com", "x")
        keychainWorks = false
        assertIs<ServerCheck.Failed>(setup.checkPicfort("192.168.0.10:5000", ""))
        assertNull(setup.connection)
    }

    @Test
    fun `the code in a QR code goes to its server without any login`() = runTest {
        val link = JoinLink("http://192.168.0.10:5000", "abc")
        val family = setup.join(link)
        assertEquals(Triple(IMMICH, "", "k"), Triple(family.immichUrl, family.immichHomeUrl, family.apiKey))
        with(sent.single()) {
            assertEquals("http://192.168.0.10:5000/join", url.toString())
            assertEquals("""{"code":"abc"}""", body.toByteArray().decodeToString())
            assertNull(headers["Authorization"])
        }

        answers["/join"] = 404 to ""
        assertTrue("already used" in assertFailsWith<PicfortServerException.Other> { setup.join(link) }.message!!)
        answers.remove("/join")
        val unreachable = assertFailsWith<PicfortServerException.Unreachable> { setup.join(link) }
        assertTrue("Local Network" in unreachable.message!!)
    }

    @Test
    fun `an unreachable Picfort server on the LAN mentions Local Network`() = runTest {
        assertNull(setup.signIn(IMMICH, "me@example.com", "x"))
        answers.remove("/status")
        val lan = assertIs<ServerCheck.Failed>(setup.checkPicfort("192.168.0.10:5000", ""))
        assertTrue("Local Network" in lan.message)
        val internet = assertIs<ServerCheck.Failed>(setup.checkPicfort("https://picfort.example.com", ""))
        assertTrue("Local Network" !in internet.message)
    }
}
