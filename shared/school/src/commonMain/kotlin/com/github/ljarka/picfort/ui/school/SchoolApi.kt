package com.github.ljarka.picfort.ui.school

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class PeriodDto(
    val number: Int,
    @SerialName("start_time") val startTime: String,
    @SerialName("end_time") val endTime: String,
)

@Serializable
data class EntryDto(
    val id: Long,
    val kind: String,
    val weekday: Int,
    @SerialName("start_time") val startTime: String,
    @SerialName("end_time") val endTime: String,
    val title: String,
    val period: Int? = null,
    val place: String? = null,
    val teacher: String? = null,
    val note: String? = null,
)

@Serializable
data class ChildDto(
    val id: Long,
    val name: String,
    val color: String,
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("my_person_id") val myPersonId: String? = null,
    @SerialName("immich_user_id") val memberId: String? = null,
    val periods: List<PeriodDto> = emptyList(),
    val entries: List<EntryDto> = emptyList(),
)

@Serializable
data class SchoolDto(val children: List<ChildDto> = emptyList())

private fun time(text: String): LocalTime = LocalTime.parse(text)
private fun LocalTime.wire(): String = "${twoDigits(hour)}:${twoDigits(minute)}"
private fun twoDigits(number: Int): String = number.toString().padStart(2, '0')

/** [resolve] gives the server's relative photo path its full address; null keeps it as is (no server set). */
fun ChildDto.toChild(resolve: (String) -> String?): Child = Child(
    id = id,
    name = name,
    color = color,
    photoUrl = photoUrl?.let { resolve(it) ?: it },
    myPersonId = myPersonId,
    memberId = memberId,
    periods = periods.map { Period(it.number, time(it.startTime), time(it.endTime)) },
    entries = entries.map {
        SchoolEntry(
            id = it.id,
            kind = EntryKind.fromWire(it.kind),
            weekday = DayOfWeek(it.weekday),
            start = time(it.startTime),
            end = time(it.endTime),
            title = it.title,
            period = it.period,
            place = it.place,
            teacher = it.teacher,
            note = it.note,
        )
    },
)

/** A lesson or activity as the form saves it. A lesson with [period] takes the bell schedule's times. */
data class EntryDraft(
    val kind: EntryKind,
    val weekday: DayOfWeek,
    val title: String,
    val period: Int? = null,
    val start: LocalTime? = null,
    val end: LocalTime? = null,
    val place: String? = null,
    val teacher: String? = null,
    val note: String? = null,
)

/** The school timetables on the Picfort server (T-028). Changes answer with the changed child. */
interface SchoolBackend {
    /** The children and the raw JSON, for the offline copy. */
    suspend fun children(): Pair<List<Child>, String>
    fun decode(raw: String): List<Child>

    /** [memberId]: the family member the child is. */
    suspend fun addChild(name: String, color: String, memberId: String?): Child
    suspend fun deleteChild(id: Long)
    suspend fun setPeriods(childId: Long, periods: List<Period>): Child
    suspend fun copyPeriods(childId: Long, fromChild: Long): Child
    suspend fun addEntry(childId: Long, draft: EntryDraft)
    suspend fun updateEntry(childId: Long, entryId: Long, draft: EntryDraft)
    suspend fun deleteEntry(childId: Long, entryId: Long)
    suspend fun copyDay(childId: Long, from: DayOfWeek, to: DayOfWeek): Child
}

class SchoolApi(private val server: PicfortServer, private val json: Json) : SchoolBackend {

    override suspend fun children(): Pair<List<Child>, String> {
        val request = ServerRequest(ServerMethod.GET, listOf("school"))
        val raw = server.call(request) { PicfortServerException.Outdated("school timetables") }.body
        return decode(raw) to raw
    }

    override fun decode(raw: String): List<Child> =
        json.decodeFromString<SchoolDto>(raw).children.map { it.toChild(server::resolve) }

    override suspend fun addChild(name: String, color: String, memberId: String?) = childCall(
        ServerMethod.POST,
        listOf("school", "children"),
        buildJsonObject {
            put("name", name)
            put("color", color)
            memberId?.let { put("immich_user_id", it) }
        },
    )

    override suspend fun deleteChild(id: Long) {
        call(ServerMethod.DELETE, child(id))
    }

    override suspend fun setPeriods(childId: Long, periods: List<Period>) = childCall(
        ServerMethod.PUT,
        child(childId, "periods"),
        buildJsonArray {
            periods.forEach { p ->
                add(
                    buildJsonObject {
                        put("number", p.number)
                        put("start_time", p.start.wire())
                        put("end_time", p.end.wire())
                    },
                )
            }
        },
    )

    override suspend fun copyPeriods(childId: Long, fromChild: Long) = childCall(
        ServerMethod.POST,
        child(childId, "copy-periods"),
        buildJsonObject { put("from_child", fromChild) },
    )

    override suspend fun addEntry(childId: Long, draft: EntryDraft) {
        call(ServerMethod.POST, child(childId, "entries"), draft.wire())
    }

    override suspend fun updateEntry(childId: Long, entryId: Long, draft: EntryDraft) {
        call(ServerMethod.PATCH, child(childId, "entries", "$entryId"), draft.wire())
    }

    override suspend fun deleteEntry(childId: Long, entryId: Long) {
        call(ServerMethod.DELETE, child(childId, "entries", "$entryId"))
    }

    override suspend fun copyDay(childId: Long, from: DayOfWeek, to: DayOfWeek) = childCall(
        ServerMethod.POST,
        child(childId, "copy-day"),
        buildJsonObject {
            put("from", from.isoDayNumber)
            put("to", to.isoDayNumber)
            put("kinds", JsonArray(listOf(JsonPrimitive(EntryKind.LESSON.wire))))
        },
    )

    /** Every field, `null` clearing the optional ones; times only without a period. */
    private fun EntryDraft.wire() = buildJsonObject {
        put("kind", kind.wire)
        put("weekday", weekday.isoDayNumber)
        put("title", title.trim())
        val byPeriod = kind == EntryKind.LESSON && period != null
        put("period", if (byPeriod) JsonPrimitive(period) else JsonNull)
        if (!byPeriod) {
            put("start_time", start?.wire())
            put("end_time", end?.wire())
        }
        put("place", place.orNullIfBlank())
        put("teacher", if (kind == EntryKind.LESSON) teacher.orNullIfBlank() else JsonNull)
        put("note", note.orNullIfBlank())
    }

    private fun String?.orNullIfBlank(): JsonElement = this?.trim()?.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive)
        ?: JsonNull

    private fun child(id: Long, vararg path: String) = listOf("school", "children", "$id", *path)

    /** A change to one child. A 404 means someone else deleted the child or the entry. */
    private suspend fun call(method: ServerMethod, path: List<String>, body: JsonElement? = null): String =
        server.call(ServerRequest(method, path, json = body?.toString())) {
            PicfortServerException.Gone("Someone else changed this timetable")
        }.body

    private suspend fun childCall(method: ServerMethod, path: List<String>, body: JsonElement) =
        json.decodeFromString<ChildDto>(call(method, path, body)).toChild(server::resolve)
}
