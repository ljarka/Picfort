package com.github.ljarka.picfort.ui.school

import com.github.ljarka.picfort.core.model.AssistantSchoolEntry
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.DayOfWeek.MONDAY
import kotlinx.datetime.DayOfWeek.TUESDAY
import kotlinx.datetime.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

private fun entry(id: Long, kind: EntryKind, day: DayOfWeek, start: String, end: String, title: String) =
    SchoolEntry(id, kind, day, LocalTime.parse(start), LocalTime.parse(end), title, place = "12")

/** A server that only answers with these children. */
private class ReadOnlySchool(private val list: List<Child>) : SchoolBackend {
    override suspend fun children() = list to ""
    override fun decode(raw: String) = list
    override suspend fun addChild(name: String, color: String, memberId: String?) = error("read only")
    override suspend fun deleteChild(id: Long) = error("read only")
    override suspend fun setPeriods(childId: Long, periods: List<Period>) = error("read only")
    override suspend fun copyPeriods(childId: Long, fromChild: Long) = error("read only")
    override suspend fun addEntry(childId: Long, draft: EntryDraft) = error("read only")
    override suspend fun updateEntry(childId: Long, entryId: Long, draft: EntryDraft) = error("read only")
    override suspend fun deleteEntry(childId: Long, entryId: Long) = error("read only")
    override suspend fun copyDay(childId: Long, from: DayOfWeek, to: DayOfWeek) = error("read only")
}

private object NoCopy : SchoolOfflineCopy {
    override fun save(raw: String) = Unit
    override fun load() = null
}

/** What Gemini is told about a child's day (T-074). 2026-12-21 is a Monday. */
class SchoolAssistantImplTest {
    private val ola = Child(
        1,
        "Ola",
        "pink",
        entries = listOf(
            entry(1, EntryKind.LESSON, MONDAY, "08:00", "13:40", "Maths"),
            entry(2, EntryKind.ACTIVITY, MONDAY, "15:00", "16:05", "Swimming"),
            entry(3, EntryKind.LESSON, TUESDAY, "09:50", "12:25", "Art"),
        ),
    )
    private val assistant =
        SchoolAssistantImpl(SchoolRepository(ReadOnlySchool(listOf(ola, Child(2, "Staś", "blue"))), NoCopy))

    @Test
    fun `lessons and activities of the asked day`() = runTest {
        val monday = assistant.getChildTimetable("ola", "2026-12-21")
        assertEquals(
            listOf(
                AssistantSchoolEntry("Maths", "lesson", "08:00", "13:40", "12"),
                AssistantSchoolEntry("Swimming", "activity", "15:00", "16:05", "12"),
            ),
            monday.entries,
        )
        assertEquals("16:05", monday.finishesAt)
        assertEquals("Ola finishes lessons at 13:40 and activities at 16:05 on 2026-12-21.", monday.message)

        assertEquals(
            "Ola finishes at 12:25 on 2026-12-22.",
            assistant.getChildTimetable("Ola", "2026-12-22").message,
        )
    }

    @Test
    fun `a day without school, asked without Polish letters`() = runTest {
        val day = assistant.getChildTimetable("Stas", "2026-12-26")
        assertEquals("Staś has no classes on 2026-12-26.", day.message)
        assertNull(day.finishesAt)
    }

    @Test
    fun `an unknown child`() = runTest {
        val unknown = assistant.getChildTimetable("Zosia", "2026-12-21")
        assertFalse(unknown.found)
        assertEquals("No child matching \"Zosia\". Available: Ola, Staś.", unknown.message)
    }
}
