package com.github.ljarka.picfort.ui.events

import com.github.ljarka.picfort.core.model.EventRepeat
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerReply
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json

/** Remembers what was asked and always gives the same answer. */
private class RecordingServer(private val answer: String) : PicfortServer {
    val sent = mutableListOf<String>()
    var nothingThere = false

    override val isConfigured = true

    override fun resolve(path: String) = path

    override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply {
        sent += "${request.method} /${request.path.joinToString("/")} ${request.query} ${request.json}"
        if (nothingThere) throw notFound()
        return ServerReply(200, answer, etag = null)
    }
}

private const val SWIMMING = """{"id":7,"title":"Swimming","start_date":"2026-09-04","start_time":"16:05",
"album_id":"a-1","repeat":"weekly","repeat_until":"2027-06-25","occurrence_start":"2026-11-13",
"occurrence_end":null,"members":["m-ola"],"created_by":"m-tata"}"""

/** What the server gets and how its answers are read. */
class EventsApiTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val day = LocalDate(2026, 11, 11)

    @Test
    fun readsHaveTheirPathAndQuery() = runTest {
        val server = RecordingServer("[$SWIMMING]")
        val api = EventsApi(server, json)
        api.upcoming(day)
        api.past(day, limit = 50, offset = 100)
        assertEquals(
            listOf("GET /events {after=2026-11-11} null", "GET /events {before=2026-11-11, limit=50, offset=100} null"),
            server.sent,
        )
    }

    @Test
    fun changesHaveTheirMethodPathAndJson() = runTest {
        val server = RecordingServer(SWIMMING)
        val api = EventsApi(server, json)
        val event = api.event(7, on = day)
        api.create(EventDraft(" Party ", day))
        api.create(
            EventDraft(
                title = "Trip",
                startDate = day,
                endDate = LocalDate(2026, 11, 14),
                startTime = LocalTime(8, 5),
                location = " Lake ",
                note = " ",
                albumId = "a-2",
                repeat = EventRepeat.YEARLY,
                repeatUntil = LocalDate(2030, 1, 1),
                memberIds = listOf("m-ola", "m-tata"),
            ),
        )
        api.delete(7)
        assertEquals(
            listOf(
                "GET /events/7 {on=2026-11-11} null",
                """POST /events {} {"title":"Party","start_date":"2026-11-11"}""",
                """POST /events {} {"title":"Trip","start_date":"2026-11-11","end_date":"2026-11-14",""" +
                    """"start_time":"08:05","location":"Lake","album_id":"a-2","repeat":"yearly",""" +
                    """"repeat_until":"2030-01-01","members":["m-ola","m-tata"]}""",
                "DELETE /events/7 {} null",
            ),
            server.sent,
        )
        // Shown on its occurrence, edited from the first one.
        assertEquals(LocalDate(2026, 11, 13), event.startDate)
        assertEquals(LocalDate(2026, 9, 4), event.seriesStartDate)
        assertEquals(LocalTime(16, 5), event.startTime)
        assertEquals(listOf("m-ola"), event.memberIds)
    }

    /** An iPhone knows nothing about albums: changing the title there must not clear one. */
    @Test
    fun aChangeSendsOnlyWhatChanged() = runTest {
        val server = RecordingServer(SWIMMING)
        val api = EventsApi(server, json)
        val event = api.event(7, on = day)
        val same = EventDraft(
            title = event.title,
            startDate = event.seriesStartDate,
            startTime = event.startTime,
            albumId = event.albumId,
            repeat = event.repeat,
            repeatUntil = event.repeatUntil,
            memberIds = event.memberIds,
        )
        server.sent.clear()
        assertEquals(event, api.update(event, same))
        assertEquals(emptyList(), server.sent)
        api.update(event, same.copy(title = "Pool"))
        api.update(event, same.copy(albumId = null, startTime = null))
        assertEquals(
            listOf(
                """PATCH /events/7 {} {"title":"Pool"}""",
                """PATCH /events/7 {} {"start_time":null,"album_id":null}""",
            ),
            server.sent,
        )
    }

    @Test
    fun aMissingEventIsGoneAndAMissingListMeansAnOldServer() = runTest {
        val server = RecordingServer(SWIMMING).apply { nothingThere = true }
        val api = EventsApi(server, json)
        assertFailsWith<PicfortServerException.Outdated> { api.upcoming(day) }
        assertFailsWith<PicfortServerException.Gone> { api.event(7, day) }
        assertFailsWith<PicfortServerException.Gone> { api.delete(7) }
    }
}
