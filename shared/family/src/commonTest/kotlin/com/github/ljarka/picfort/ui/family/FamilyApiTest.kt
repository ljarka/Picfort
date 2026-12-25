package com.github.ljarka.picfort.ui.family

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerReply
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/** Remembers what was asked and always gives the same answer. */
private class RecordingServer(private val answer: String) : PicfortServer {
    val sent = mutableListOf<String>()
    var nothingThere = false

    override val isConfigured = true

    override fun resolve(path: String) = "http://home$path"

    override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply {
        val body = request.json ?: request.form?.let { "${it.fields} ${it.jpeg.decodeToString()}" }
        sent += "${request.method} /${request.path.joinToString("/")} $body"
        if (nothingThere) throw notFound()
        return ServerReply(200, answer, etag = null)
    }
}

private const val OLA = """{"user_id":"ola","display_name":" Ola ","photo_url":"/family/photo/o.jpg","manual":true,
"birth_date":"2017-11-12","updated_by":"mama","new":1}"""

/** What the server gets and how its answers are read. */
class FamilyApiTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun changesHaveTheirMethodPathAndJson() = runTest {
        val server = RecordingServer(OLA)
        val api = FamilyApi(server, json)
        api.addMember(" Ola ", birthDate = "2017-11-12", today = "2026-12-25")
        api.addMember("Kuba")
        api.update("ola", displayName = " ", today = "2026-12-25")
        api.update("ola", "Ola", hidden = true, includeHidden = true, birthDate = null, includeBirthDate = true)
        api.update("ola", "Ola", noPhoto = true)
        api.deleteMember("ola")
        assertEquals(
            listOf(
                """POST /family/members {"display_name":"Ola","birth_date":"2017-11-12","today":"2026-12-25"}""",
                """POST /family/members {"display_name":"Kuba"}""",
                """PATCH /family/ola {"display_name":null,"today":"2026-12-25"}""",
                """PATCH /family/ola {"display_name":"Ola","hidden":true,"birth_date":null}""",
                """PATCH /family/ola {"display_name":"Ola","no_photo":true}""",
                "DELETE /family/ola null",
            ),
            server.sent,
        )
    }

    @Test
    fun photosAndFacesHaveTheirMethodAndPath() = runTest {
        val server = RecordingServer(OLA)
        val api = FamilyApi(server, json)
        api.uploadPhoto("ola", "jpeg".encodeToByteArray())
        api.deletePhoto("ola")
        api.linkPerson("ola", "p1")
        api.unlinkPerson("ola")
        assertEquals(
            listOf(
                "PUT /family/ola/photo {} jpeg",
                "DELETE /family/ola/photo null",
                """PUT /family/ola/person {"person_id":"p1"}""",
                "DELETE /family/ola/person null",
            ),
            server.sent,
        )
    }

    @Test
    fun answersAreReadWithFullPhotoAddresses() = runTest {
        val raw = """{"profiles":[$OLA]}"""
        val (profiles, saved) = FamilyApi(RecordingServer(raw), json).profiles()
        val ola = profiles.single()
        assertEquals("Ola", ola.displayName)
        assertEquals("http://home/family/photo/o.jpg", ola.photoUrl)
        assertEquals("2017-11-12", ola.birthDate)
        assertEquals(raw, saved)
        assertEquals(mapOf("ola" to "p1"), FamilyApi(RecordingServer("""{"people":{"ola":"p1"}}"""), json).myPeople())
    }

    @Test
    fun anOldServerOrSomeoneElsesPageIsAnErrorToShow() = runTest {
        val old = RecordingServer("").apply { nothingThere = true }
        assertFailsWith<PicfortServerException.Outdated> { FamilyApi(old, json).profiles() }
        val hotel = FamilyApi(RecordingServer("<html>"), json)
        assertFailsWith<PicfortServerException.Other> { hotel.profiles() }
        assertFailsWith<PicfortServerException.Other> { hotel.addMember("Ola") }
    }
}
