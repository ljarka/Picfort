package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.server.serverHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Signing in on the pilot's form: Immich first, then the Picfort server with that login. */
class ConnectorTest {
    private val sent = mutableListOf<HttpRequestData>()
    private val answers = mutableMapOf(
        "/api/server/ping" to (200 to """{"res":"pong"}"""),
        "/api/auth/login" to
            (201 to """{"accessToken":"t","userId":"u","userEmail":"me@example.com","isAdmin":false}"""),
        "/school" to (200 to """{"children":[]}"""),
    )
    private val connector = Connector(
        serverHttpClient(
            MockEngine { request ->
                sent += request
                val (code, body) = answers[request.url.encodedPath] ?: (404 to "")
                respond(body, HttpStatusCode.fromValue(code))
            },
        ),
    )
    private val form =
        ConnectForm("192.168.0.10:2283/api/", " me@example.com ", "pass word", "192.168.0.10:5000", " k ")

    private suspend fun failure(form: ConnectForm) = assertFailsWith<ConnectException> {
        connector.connect(form)
    }.message

    @Test
    fun `signs in to Immich and shows the login to the Picfort server`() = runTest {
        val connection = connector.connect(form)

        assertEquals(
            listOf(
                "http://192.168.0.10:2283/api/server/ping",
                "http://192.168.0.10:2283/api/auth/login",
                "http://192.168.0.10:5000/school",
            ),
            sent.map { it.url.toString() },
        )
        assertEquals(
            """{"email":"me@example.com","password":"pass word"}""",
            sent[1].body.toByteArray().decodeToString(),
        )
        assertEquals("Bearer t", sent[2].headers["Authorization"])
        assertEquals("k", sent[2].headers["X-Picfort-Key"])
        assertTrue(sent.take(2).all { it.headers["X-Picfort-Key"] == null }, "the key is not for Immich")
        assertEquals("u" to "me@example.com", connection.userId to connection.email)
    }

    @Test
    fun `the password never crosses the internet unencrypted`() = runTest {
        val message = failure(form.copy(immich = "http://photos.example.com"))
        assertTrue(message.orEmpty().startsWith("Unencrypted http://"), message)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `says what is wrong`() = runTest {
        assertEquals("The Immich address doesn't look like a server address", failure(form.copy(immich = "my server")))
        assertEquals(
            "The Picfort address doesn't look like a server address",
            failure(form.copy(picfort = "ftp://nas")),
        )
        answers["/api/auth/login"] = 401 to """{"message":"Incorrect email or password"}"""
        assertEquals("Wrong email or password", failure(form))
        answers["/api/server/ping"] = 200 to "<html>"
        assertTrue(failure(form).orEmpty().startsWith("No Immich server found at http://192.168.0.10:2283"))
    }

    @Test
    fun `trying again after a Picfort mistake does not sign in twice`() = runTest {
        answers["/school"] = 404 to ""
        assertEquals("This Picfort server has no school timetables yet, update it", failure(form))
        answers["/school"] = 200 to """{"children":[]}"""
        connector.connect(form)
        assertEquals(1, sent.count { it.url.encodedPath == "/api/auth/login" })
        connector.connect(form.copy(password = "another"))
        assertEquals(2, sent.count { it.url.encodedPath == "/api/auth/login" })
    }
}
