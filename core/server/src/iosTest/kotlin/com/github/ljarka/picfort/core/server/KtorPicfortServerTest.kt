package com.github.ljarka.picfort.core.server

import com.github.ljarka.picfort.core.network.PicfortServerException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** What shared code relies on (`PicfortServer`, ADR 0028), on iOS. The cases of `PicfortServerClientTest`. */
class KtorPicfortServerTest {
    private val sent = mutableListOf<HttpRequestData>()

    private fun server(
        address: String,
        key: String = "",
        code: Int = 200,
        body: String = "{}",
        headers: Headers = headersOf(HttpHeaders.ETag, "v1"),
    ): KtorPicfortServer {
        val engine = MockEngine { request ->
            sent += request
            respond(body, HttpStatusCode.fromValue(code), headers)
        }
        return KtorPicfortServer(serverHttpClient(engine)) { ServerAccess(address, "token", key) }
    }

    private val school = ServerRequest(ServerMethod.GET, listOf("school"))

    private fun gone() = PicfortServerException.Gone("Someone else deleted it")

    private suspend inline fun <reified E : PicfortServerException> failure(server: KtorPicfortServer): String? =
        assertFailsWith<E> { server.call(school, ::gone) }.message

    @Test
    fun `a call goes to the server address encoded and signed`() = runTest {
        val request = ServerRequest(ServerMethod.PATCH, listOf("lists", "a/b"), mapOf("q" to "x & y"), """{"t":"Ż"}""")
        val reply = server("http://192.168.0.10:5050/picfort", key = "k").call(request, ::gone)

        assertEquals(ServerReply(200, "{}", "v1"), reply)
        with(sent.single()) {
            assertEquals("PATCH", method.value)
            assertEquals("http://192.168.0.10:5050/picfort/lists/a%2Fb?q=x+%26+y", url.toString())
            assertEquals("Bearer token", headers["Authorization"])
            assertEquals("k", headers["X-Picfort-Key"])
            assertEquals("application/json", body.contentType.toString())
            assertEquals("""{"t":"Ż"}""", body.toByteArray().decodeToString())
        }
    }

    @Test
    fun `without a key or JSON none is sent`() = runTest {
        val server = server("http://192.168.0.10:5050")
        ServerMethod.entries.forEach { server.call(ServerRequest(it, listOf("school")), ::gone) }

        assertEquals(ServerMethod.entries.map { it.name }, sent.map { it.method.value })
        assertTrue(sent.all { it.body.toByteArray().isEmpty() && it.headers["X-Picfort-Key"] == null })
    }

    @Test
    fun `before signing in no token is sent`() = runTest {
        val engine = MockEngine { request ->
            sent += request
            respond("{}")
        }
        KtorPicfortServer(serverHttpClient(engine)) { ServerAccess("http://192.168.0.10:5050", token = "") }
            .call(ServerRequest(ServerMethod.POST, listOf("join")), ::gone)

        assertNull(sent.single().headers["Authorization"])
    }

    @Test
    fun `a photo goes as a form with its fields`() = runTest {
        val form = PhotoForm(mapOf("date" to "2026-12-25", "list_id" to "7"), "JPEG".encodeToByteArray())
        val request = ServerRequest(ServerMethod.POST, listOf("receipts"), form = form)
        server("http://192.168.0.10:5050").call(request, ::gone)

        val body = sent.single().body
        assertTrue(body.contentType.toString().startsWith("multipart/form-data; boundary="))
        val text = body.toByteArray().decodeToString()
        // Python's Flask reads a part as a file only when its Content-Disposition has a file name.
        assertTrue(Regex("form-data; name=\"?photo\"?; filename=\"?photo.jpg").containsMatchIn(text), text)
        listOf("2026-12-25", "list_id", "image/jpeg", "JPEG").forEach { assertTrue(it in text, it) }
    }

    @Test
    fun `a GIF goes as it is and a form can go without a photo`() = runTest {
        val server = server("http://192.168.0.10:5050")
        suspend fun sent(photo: FormPhoto?): String {
            val form = PhotoForm(mapOf("text" to "Hahaha"), photo)
            server.call(ServerRequest(ServerMethod.POST, listOf("wall"), form = form), ::gone)
            return sent.last().body.toByteArray().decodeToString()
        }
        val gif = sent(FormPhoto("GIF89a".encodeToByteArray(), gif = true))
        assertTrue(Regex("form-data; name=\"?photo\"?; filename=\"?photo.gif").containsMatchIn(gif), gif)
        listOf("image/gif", "GIF89a", "Hahaha").forEach { assertTrue(it in gif, it) }
        val text = sent(photo = null)
        assertTrue("Hahaha" in text && "filename" !in text, text)
    }

    @Test
    fun `asking again names what is already known`() = runTest {
        val request = ServerRequest(ServerMethod.GET, listOf("lists", "7"), ifNoneMatch = "\"7-3\"")
        val reply = server("http://192.168.0.10:5050", code = 304, body = "").call(request, ::gone)

        assertEquals(304, reply.code)
        assertEquals("\"7-3\"", sent.single().headers[HttpHeaders.IfNoneMatch])
    }

    @Test
    fun `every answer means the same as on Android`() = runTest {
        val home = "http://192.168.0.10:5050"
        assertEquals(304, server(home, code = 304, body = "").call(school, ::gone).code)
        assertEquals("Someone else deleted it", failure<PicfortServerException.Gone>(server(home, code = 404)))
        failure<PicfortServerException.NotAccepted>(server(home, code = 401))
        val wantsKey = headersOf(HttpHeaders.WWWAuthenticate, "Picfort-Key realm=\"picfort\"")
        failure<PicfortServerException.WrongApiKey>(server(home, code = 401, headers = wantsKey))
        failure<PicfortServerException.ImmichUnreachable>(server(home, code = 502))
        assertEquals("Not allowed", failure<PicfortServerException.Forbidden>(server(home, code = 403)))
        val said = """{"message":"Bad period"}"""
        assertEquals("Bad period", failure<PicfortServerException.Other>(server(home, code = 400, body = said)))
        val html = server(home, code = 500, body = "<html>")
        assertEquals("The Picfort server returned HTTP 500", failure<PicfortServerException.Other>(html))
    }

    @Test
    fun `plain http outside the local network sends nothing`() = runTest {
        val message = failure<PicfortServerException.Other>(server("http://picfort.example.com"))
        assertTrue(message.orEmpty().startsWith("Unencrypted http:// is only allowed on your local network"), message)
        assertTrue(sent.isEmpty())
        server("https://picfort.example.com").call(school, ::gone)
        assertEquals("https://picfort.example.com/school", sent.single().url.toString())
    }

    @Test
    fun `a redirect does not take the token and the key along`() = runTest {
        val elsewhere = headersOf(HttpHeaders.Location, "https://elsewhere.example.com/school")
        failure<PicfortServerException.Other>(server("http://192.168.0.10:5050", "k", 302, headers = elsewhere))
        assertEquals("192.168.0.10", sent.single().url.host)
    }

    @Test
    fun `nothing listening is unreachable`() = runTest {
        val server = KtorPicfortServer(serverHttpClient()) { ServerAccess("127.0.0.1:1", "token") }
        assertEquals(
            "Can't reach the Picfort server at 127.0.0.1",
            failure<PicfortServerException.Unreachable>(server),
        )
    }

    @Test
    fun `the photo path becomes its full address`() {
        val server = server("192.168.0.10:5050")
        assertTrue(server.isConfigured)
        assertEquals("http://192.168.0.10:5050/wall/photo/a.jpg", server.resolve("/wall/photo/a.jpg"))
    }

    @Test
    fun `nothing is sent when no server is set`() = runTest {
        listOf(server(""), KtorPicfortServer(serverHttpClient()) { null }).forEach {
            assertFalse(it.isConfigured)
            assertNull(it.resolve("/wall/photo/a.jpg"))
            failure<PicfortServerException.NotConfigured>(it)
        }
        assertTrue(sent.isEmpty())
    }
}
