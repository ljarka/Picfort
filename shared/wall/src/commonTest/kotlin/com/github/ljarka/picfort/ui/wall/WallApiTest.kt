package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.FormPhoto
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerReply
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/** Answers every call with [answer], or with a 404 when it is null, and writes down what was asked. */
private class RecordingServer(private val answer: String?) : PicfortServer {
    val sent = mutableListOf<String>()

    override val isConfigured = true

    override fun resolve(path: String) = "http://server/picfort$path"

    override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply {
        val query = request.query.takeIf { it.isNotEmpty() }?.toString().orEmpty()
        val body = request.json ?: request.form?.let { form ->
            form.fields.toString() + form.photo?.let { " ${it.fileName} ${it.bytes.decodeToString()}" }.orEmpty()
        }
        sent += listOfNotNull("${request.method} /${request.path.joinToString("/")}$query", body).joinToString(" ")
        return ServerReply(200, answer ?: throw notFound(), etag = null)
    }
}

private const val POST = """{"id":7,"author_id":"mama","author":"Mama","created":"2026-12-25T10:00:00Z",
    "photo_url":"/wall/photo/a.jpg"}"""
private const val COMMENT =
    """{"id":3,"post_id":7,"author_id":"tata","author":"Tata","text":"Super","created":"2026-12-25T10:05:00Z"}"""

/** What the Wall sends to the server, the same on both systems. */
class WallApiTest {

    private suspend fun sent(answer: String = POST, call: suspend WallApi.() -> Unit): String {
        val server = RecordingServer(answer)
        WallApi(server, Json { ignoreUnknownKeys = true }).call()
        return server.sent.single()
    }

    @Test
    fun `every change of a post`() = runTest {
        assertEquals("GET /wall{limit=100}", sent("[$POST]") { posts() })
        assertEquals("GET /wall/7", sent { post(7) })
        assertEquals("DELETE /wall/7", sent("") { delete(7) })
        assertEquals("PUT /wall/7/pin", sent { togglePin(7) })
        assertEquals("DELETE /wall/7/place", sent { removePlace(7) })
        assertEquals("""PUT /wall/7/reactions {"emoji":"🎉"}""", sent { react(7, "🎉", add = true) })
        assertEquals("DELETE /wall/7/reactions{emoji=🎉}", sent { react(7, "🎉", add = false) })
    }

    @Test
    fun `a new post goes as a form with or without a photo and a place`() = runTest {
        val jpeg = FormPhoto("JPEG".encodeToByteArray())
        assertEquals("POST /wall {text=Obiad}", sent { create("Obiad", photo = null) })
        assertEquals("POST /wall {} photo.jpg JPEG", sent { create(text = null, jpeg) })
        assertEquals(
            "POST /wall {text=Las, lat=1.5, lon=2.5, place=Zakopane} photo.gif GIF89a",
            sent {
                create("Las", FormPhoto("GIF89a".encodeToByteArray(), gif = true), PostPlace(1.5, 2.5, "Zakopane"))
            },
        )
    }

    @Test
    fun `comments and news`() = runTest {
        assertEquals("GET /wall/7/comments", sent("""{"items":[$COMMENT]}""") { comments(7) })
        assertEquals("""POST /wall/7/comments {"text":"Super"}""", sent(COMMENT) { addComment(7, "Super") })
        assertEquals("DELETE /wall/7/comments/3", sent("") { deleteComment(7, 3) })
        assertEquals("GET /wall/first-reactions{since=t}", sent("{}") { firstReactions("t") })
        assertEquals("GET /wall/new-comments{since=t}", sent("{}") { newComments("t") })
    }

    @Test
    fun `the photo on the frame has an address for each size`() = runTest {
        fun api(state: String) = WallApi(RecordingServer(state), Json)
        val photo = api("""{"version":4,"shown":true}""").framePhoto()
        assertEquals("http://server/picfort/frame/photo?w=1080&h=1080&v=4", photo?.url)
        assertEquals("http://server/picfort/frame/photo?w=128&h=128&v=4", photo?.backdropUrl)
        assertEquals("http://server/picfort/frame/photo?w=4096&h=4096&v=4", photo?.fullUrl)
        assertNull(api("""{"version":4,"shown":false}""").framePhoto())
    }

    @Test
    fun `a 404 means no wall at all or no such post`() = runTest {
        val api = WallApi(RecordingServer(answer = null), Json)
        assertFailsWith<PicfortServerException.NoWall> { api.posts() }
        val gone = assertFailsWith<PicfortServerException.Other> { api.post(7) }
        assertEquals("This post no longer exists", gone.message)
        assertFailsWith<PicfortServerException.Outdated> { api.newComments("t") }
    }
}
