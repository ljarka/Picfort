package com.github.ljarka.picfort.ui.school

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerReply
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json

/** Remembers what was asked and always gives the same answer. */
private class RecordingServer(private val answer: String, private val address: String? = "http://192.168.0.10:5050") :
    PicfortServer {
    val sent = mutableListOf<String>()
    var nothingThere = false

    override val isConfigured = address != null

    override fun resolve(path: String) = address?.let { it + path }

    override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply {
        sent += "${request.method} /${request.path.joinToString("/")} ${request.json}"
        if (nothingThere) throw notFound()
        return ServerReply(200, answer, etag = null)
    }
}

private const val OLA = """{"id":7,"name":"Ola","color":"pink","photo_url":"/school/photo/ab.jpg","immich_user_id":"m-ola",
"periods":[{"number":1,"start_time":"08:00","end_time":"08:45"}],
"entries":[{"id":3,"kind":"activity","weekday":7,"start_time":"15:00","end_time":"16:05","title":"Swimming","period":null}]}"""

/** What the server gets and how its answers are read (T-028). */
class SchoolApiTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val lesson = EntryDraft(
        kind = EntryKind.LESSON,
        weekday = DayOfWeek.MONDAY,
        title = " Maths ",
        start = LocalTime(8, 0),
        end = LocalTime(9, 5),
        place = " 12 ",
        teacher = "Mrs Nowak",
        note = " ",
    )

    @Test
    fun everyCallHasItsMethodPathAndJson() = runTest {
        val server = RecordingServer(OLA)
        val api = SchoolApi(server, json)
        api.addChild("Ola", "pink", "m-ola")
        api.addChild("Kuba", "blue", memberId = null)
        api.deleteChild(7)
        api.setPeriods(7, listOf(Period(1, LocalTime(8, 0), LocalTime(8, 45))))
        api.copyPeriods(7, fromChild = 9)
        api.addEntry(7, lesson)
        api.addEntry(7, lesson.copy(period = 3))
        api.updateEntry(7, 12, lesson.copy(kind = EntryKind.ACTIVITY, weekday = DayOfWeek.SUNDAY, period = 3))
        api.deleteEntry(7, 12)
        api.copyDay(7, DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY)
        assertEquals(
            listOf(
                """POST /school/children {"name":"Ola","color":"pink","immich_user_id":"m-ola"}""",
                """POST /school/children {"name":"Kuba","color":"blue"}""",
                """DELETE /school/children/7 null""",
                """PUT /school/children/7/periods [{"number":1,"start_time":"08:00","end_time":"08:45"}]""",
                """POST /school/children/7/copy-periods {"from_child":9}""",
                // A custom time; a blank note clears the note.
                """POST /school/children/7/entries {"kind":"lesson","weekday":1,"title":"Maths","period":null,""" +
                    """"start_time":"08:00","end_time":"09:05","place":"12","teacher":"Mrs Nowak","note":null}""",
                // With a period the bell schedule decides the times.
                """POST /school/children/7/entries {"kind":"lesson","weekday":1,"title":"Maths","period":3,""" +
                    """"place":"12","teacher":"Mrs Nowak","note":null}""",
                // An activity has no period and no teacher.
                """PATCH /school/children/7/entries/12 {"kind":"activity","weekday":7,"title":"Maths",""" +
                    """"period":null,"start_time":"08:00","end_time":"09:05","place":"12","teacher":null,"note":null}""",
                """DELETE /school/children/7/entries/12 null""",
                """POST /school/children/7/copy-day {"from":3,"to":7,"kinds":["lesson"]}""",
            ),
            server.sent,
        )
    }

    @Test
    fun readsTheChildren() = runTest {
        val raw = """{"children":[$OLA]}"""
        val server = RecordingServer(raw)
        val ola = Child(
            id = 7,
            name = "Ola",
            color = "pink",
            photoUrl = "http://192.168.0.10:5050/school/photo/ab.jpg",
            memberId = "m-ola",
            periods = listOf(Period(1, LocalTime(8, 0), LocalTime(8, 45))),
            entries = listOf(
                SchoolEntry(3, EntryKind.ACTIVITY, DayOfWeek.SUNDAY, LocalTime(15, 0), LocalTime(16, 5), "Swimming"),
            ),
        )
        assertEquals(listOf(ola) to raw, SchoolApi(server, json).children())
        assertEquals(listOf("GET /school null"), server.sent)

        val noServer = SchoolApi(RecordingServer(raw, address = null), json)
        assertEquals(listOf(ola.copy(photoUrl = "/school/photo/ab.jpg")), noServer.decode(raw))
    }

    @Test
    fun nothingThereMeansAnOldServerOrADeletedChild() = runTest {
        val api = SchoolApi(RecordingServer(OLA).apply { nothingThere = true }, json)
        assertFailsWith<PicfortServerException.Outdated> { api.children() }
        assertFailsWith<PicfortServerException.Gone> { api.deleteChild(7) }
        assertFailsWith<PicfortServerException.Gone> { api.copyPeriods(7, 9) }
    }
}
