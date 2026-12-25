package com.github.ljarka.picfort.core.network

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.github.ljarka.picfort.core.server.FormPhoto
import com.github.ljarka.picfort.core.server.PhotoForm
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerReply
import com.github.ljarka.picfort.core.server.ServerRequest
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What shared code relies on (`PicfortServer`, ADR 0028), with OkHttp underneath. */
class PicfortServerClientTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sent = mutableListOf<Request>()

    private object NoCipher : SecureCipher {
        override fun encrypt(plainText: String) = plainText
        override fun decrypt(value: String) = value
        override fun resetKey() = Unit
    }

    /** A client of the server at [address] that answers every call with [code]. */
    private fun client(address: String, code: Int = 200): PicfortServerClient {
        val preferences = SecurePreferencesStore(
            dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "test.preferences_pb") },
            appScope = scope,
            cipher = NoCipher,
            ioDispatcher = Dispatchers.IO,
            onRecovery = {},
            onWriteError = {},
        )
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            sent += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
                .header("ETag", "v1").body("{}".toResponseBody()).build()
        }.build()
        return PicfortServerClient(
            http,
            FrameSettingsStore(preferences).apply { frameUrl = address },
            AccessTokenStore(preferences).apply { accessToken = "token" },
            Json,
        )
    }

    private fun gone() = PicfortServerException.Gone("Someone else deleted it")

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `a call goes to the server's address, encoded and signed`() = runTest {
        val request = ServerRequest(ServerMethod.PATCH, listOf("lists", "a/b"), mapOf("q" to "x & y"), """{"t":"Ż"}""")
        val reply = client("http://192.168.0.10:5050/picfort").call(request, ::gone)

        assertEquals(ServerReply(200, "{}", "v1"), reply)
        with(sent.single()) {
            assertEquals("PATCH", method)
            assertEquals("http://192.168.0.10:5050/picfort/lists/a%2Fb?q=x%20%26%20y", url.toString())
            assertEquals("Bearer token", header("Authorization"))
            assertEquals("application/json; charset=utf-8", body?.contentType().toString())
            assertEquals("""{"t":"Ż"}""", Buffer().also { body?.writeTo(it) }.readUtf8())
        }
    }

    @Test
    fun `without JSON a change sends an empty body and a GET none`() = runTest {
        val client = client("http://192.168.0.10:5050")
        ServerMethod.entries.forEach { client.call(ServerRequest(it, listOf("school")), ::gone) }

        assertEquals(ServerMethod.entries.map { it.name }, sent.map { it.method })
        assertEquals(listOf(null, 0L, 0L, 0L, 0L), sent.map { it.body?.contentLength() })
    }

    @Test
    fun `a photo goes as a form with its fields`() = runTest {
        val form = PhotoForm(mapOf("date" to "2026-12-25", "list_id" to "7"), "JPEG".encodeToByteArray())
        client(
            "http://192.168.0.10:5050",
        ).call(ServerRequest(ServerMethod.POST, listOf("receipts"), form = form), ::gone)

        val body = sent.single().body
        assertTrue(body?.contentType().toString().startsWith("multipart/form-data; boundary="))
        val text = Buffer().also { body?.writeTo(it) }.readUtf8()
        val parts =
            listOf("name=\"date\"", "2026-12-25", "name=\"list_id\"", "filename=\"photo.jpg\"", "image/jpeg", "JPEG")
        parts.forEach { assertTrue(it, it in text) }
    }

    @Test
    fun `a GIF goes as it is, and a form can go without a photo`() = runTest {
        val client = client("http://192.168.0.10:5050")
        suspend fun sent(photo: FormPhoto?): String {
            val form = PhotoForm(mapOf("text" to "Hahaha"), photo)
            client.call(ServerRequest(ServerMethod.POST, listOf("wall"), form = form), ::gone)
            return Buffer().also { sent.last().body?.writeTo(it) }.readUtf8()
        }
        val gif = sent(FormPhoto("GIF89a".encodeToByteArray(), gif = true))
        listOf("filename=\"photo.gif\"", "image/gif", "GIF89a", "Hahaha").forEach { assertTrue(it, it in gif) }
        val text = sent(photo = null)
        assertTrue(text, "Hahaha" in text && "filename" !in text)
    }

    @Test
    fun `asking again names what is already known`() = runTest {
        val client = client("http://192.168.0.10:5050", code = 304)
        val reply = client.call(ServerRequest(ServerMethod.GET, listOf("lists", "7"), ifNoneMatch = "\"7-3\""), ::gone)

        assertEquals(304, reply.code)
        assertEquals("\"7-3\"", sent.single().header("If-None-Match"))
    }

    @Test
    fun `the caller says what a 404 means`() = runTest {
        try {
            client("http://192.168.0.10:5050", code = 404).call(ServerRequest(ServerMethod.GET, listOf("x")), ::gone)
            fail("404 must throw")
        } catch (e: PicfortServerException.Gone) {
            assertEquals("Someone else deleted it", e.message)
        }
    }

    @Test
    fun `a photo's path becomes its full address`() {
        val client = client("192.168.0.10:5050")
        assertTrue(client.isConfigured)
        assertEquals("http://192.168.0.10:5050/wall/photo/a.jpg", client.resolve("/wall/photo/a.jpg"))
    }

    @Test
    fun `nothing is sent when no server is set`() = runTest {
        val client = client(address = "")
        assertFalse(client.isConfigured)
        assertNull(client.resolve("/wall/photo/a.jpg"))
        try {
            client.call(ServerRequest(ServerMethod.GET, listOf("school")), ::gone)
            fail("must throw")
        } catch (e: PicfortServerException.NotConfigured) {
            assertTrue(sent.isEmpty())
        }
    }
}
