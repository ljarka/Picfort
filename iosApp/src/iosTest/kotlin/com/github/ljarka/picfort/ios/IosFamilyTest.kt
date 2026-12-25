package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.KtorPicfortServer
import com.github.ljarka.picfort.core.server.serverHttpClient
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID

private const val SYNC = "/api/sync/stream"

/** The family from both servers, as Android shows it, and what is left of it without them. */
@OptIn(ExperimentalForeignApi::class)
class IosFamilyTest {
    private val file = NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString)
    private val connection = Connection("http://nas:2283", "http://nas:5000", "me", "me@example.com", "t", "k")
    private val sent = mutableListOf<HttpRequestData>()
    private var online = true
    private val answers = mutableMapOf(
        SYNC to listOf(
            """{"type":"UserV1","data":{"id":"me","name":"Anna Nowak","avatarColor":null,"deletedAt":null,""" +
                """"hasProfileImage":true,"profileChangedAt":"1970-01-01T00:00:00.042Z"},"ack":"UserV1|1"}""",
            """{"type":"UserV1","data":{"id":"dad","name":"Piotr","avatarColor":"green"},"ack":"UserV1|2"}""",
            """{"type":"UserV1","data":{"id":"x","name":"Gone","deletedAt":"2026-01-01T00:00:00Z"},"ack":"a"}""",
            """{"type":"UserV1","data":{"id":"t","name":"Test"},"ack":"UserV1|3"}""",
            """{"type":"SyncCompleteV1","data":{},"ack":"SyncCompleteV1|4"}""",
        ).joinToString("\n"),
        "/family" to """{"profiles":[
            {"user_id":"dad","display_name":"Dad","photo_url":"/family/photo/d.jpg","hidden":null,"manual":false},
            {"user_id":"ola","display_name":"Ola","manual":true,"birth_date":"2017-11-12"}]}""",
        "/family/people" to """{"people":{"ola":"p1"}}""",
    )
    private val http = serverHttpClient(
        MockEngine { request ->
            sent += request
            if (!online) throw IOException("no connection")
            val body = answers[request.url.encodedPath]
            respond(body.orEmpty(), if (body == null) HttpStatusCode.NotFound else HttpStatusCode.OK)
        },
    )

    private fun family(user: String = "me") = IosFamily(
        server = KtorPicfortServer(http) { connection.access() },
        immichUsers = ImmichUsers(http) { connection.immichAccess() }::all,
        people = ImmichPeople(http) { connection.immichAccess() },
        saved = SavedFamily("nas", user, file),
        immich = connection.immich,
        myId = user,
    )

    @AfterTest
    fun tearDown() {
        NSFileManager.defaultManager.removeItemAtURL(file, error = null)
    }

    @Test
    fun `names and colors and photos come from both servers`() = runTest {
        val family = family()
        assertNull(family.refresh())
        val (me, dad, ola) = family.allMembers.first()

        assertEquals(listOf("Anna Nowak", "Dad", "Ola"), listOf(me.name, dad.name, ola.name))
        assertEquals("http://nas:2283/api/users/me/profile-image?v=42", me.avatarUrl)
        assertEquals("http://nas:5000/family/photo/d.jpg", dad.avatarUrl)
        assertEquals("http://nas:2283/api/people/p1/thumbnail", ola.avatarUrl)
        // Nobody picked a color for "me", "ola" and the hidden "t": they get them in the order of their ids.
        assertEquals(
            listOf(avatarColor(null, 0), avatarColor("green"), avatarColor(null, 1)),
            listOf(me, dad, ola).map { it.color },
        )
        assertEquals(listOf("me", "dad"), family.members.first().map { it.id })
        assertEquals(setOf("t"), family.hiddenIds.first())
    }

    @Test
    fun `Immich gets the token and never the Picfort key`() = runTest {
        family().refresh()
        val sync = sent.single { it.url.encodedPath == SYNC }
        assertEquals("nas:2283", "${sync.url.host}:${sync.url.port}")
        assertEquals("Bearer t", sync.headers["Authorization"])
        assertNull(sync.headers["X-Picfort-Key"])
        assertEquals("""{"types":["UsersV1"]}""", sync.body.toByteArray().decodeToString())
    }

    @Test
    fun `without a connection the last family is there but not for someone else`() = runTest {
        family().refresh()
        online = false
        val later = family()
        assertIs<PicfortServerException.Unreachable>(later.refresh())
        val last = later.allMembers.first()
        assertEquals(listOf("me", "dad", "ola"), last.map { it.id })
        assertEquals("http://nas:2283/api/people/p1/thumbnail", last[2].avatarUrl)

        assertTrue(family(user = "other").allMembers.first().isEmpty())
        assertTrue(family().allMembers.first().isEmpty(), "and the file is gone")
    }

    @Test
    fun `an answer from one server does not take away what the other said`() = runTest {
        val family = family()
        family.refresh()
        answers[SYNC] = "<html>"
        answers["/family"] = """{"profiles":[{"user_id":"dad","display_name":"Tata"}]}"""
        assertNull(family.refresh())
        assertEquals(listOf("Anna Nowak", "Tata"), family.allMembers.first().map { it.name })
    }

    @Test
    fun `nobody shows before Immich has answered once`() = runTest {
        answers -= SYNC
        val family = family()
        assertNull(family.refresh())
        assertTrue(family.allMembers.first().isEmpty())
    }

    @Test
    fun `a new member shows everywhere and is there after a restart`() = runTest {
        val family = family()
        family.refresh()
        answers["/family/members"] = """{"user_id":"kuba","display_name":"Kuba","manual":true}"""
        answers["/family"] = """{"profiles":[{"user_id":"kuba","display_name":"Kuba","manual":true}]}"""
        family.repository.addMember("Kuba")
        assertEquals(listOf("Anna Nowak", "Kuba", "Piotr"), family.allMembers.first().map { it.name })

        online = false
        assertEquals(listOf("Anna Nowak", "Kuba", "Piotr"), family().allMembers.first().map { it.name })
    }

    @Test
    fun `a sync that has to start over is asked for again`() = runTest {
        answers[SYNC] = """{"type":"SyncResetV1","data":{},"ack":"SyncResetV1|reset"}"""
        assertNull(ImmichUsers(http) { connection.immichAccess() }.all())
        assertEquals("""{"types":["UsersV1"],"reset":true}""", sent.last().body.toByteArray().decodeToString())
        assertEquals(2, sent.size)
    }
}
