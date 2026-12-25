package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.FamilyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus

class TodayPanelTest {
    private val today = LocalDate(2026, 11, 11)
    private val noon = LocalTime(12, 0)

    private fun event(
        id: Long,
        start: LocalDate = today,
        end: LocalDate? = null,
        time: LocalTime? = null,
        created: String = "2026-11-01T10:00:00Z",
    ) = FamilyEvent(
        id = id,
        title = "e$id",
        startDate = start,
        endDate = end,
        startTime = time,
        created = created,
    )

    private fun panel(vararg events: FamilyEvent, now: LocalTime = noon) = todayPanel(events.toList(), today, now)

    @Test
    fun `empty input is date only`() {
        val p = panel()
        assertEquals(today, p.date)
        assertNull(p.event)
        assertNull(p.next)
        assertEquals(0, p.moreToday)
    }

    @Test
    fun `one-day event without a time`() {
        val p = panel(event(1))
        assertEquals(1L, p.event?.id)
        assertNull(p.dayOfTrip)
        assertEquals(0, p.moreToday)
    }

    @Test
    fun `timed event that has not started wins over ongoing trip and untimed`() {
        val trip = event(1, today.minus(1, DateTimeUnit.DAY), today.plus(3, DateTimeUnit.DAY))
        val timed = event(2, time = LocalTime(18, 0))
        assertEquals(2L, panel(trip, event(3), timed).event?.id)
        assertEquals(2, panel(trip, event(3), timed).moreToday)
    }

    @Test
    fun `earliest not-yet-started timed event else the latest`() {
        val a = event(1, time = LocalTime(9, 0))
        val b = event(2, time = LocalTime(15, 0))
        val c = event(3, time = LocalTime(18, 0))
        assertEquals(2L, panel(c, b, a, now = LocalTime(10, 0)).event?.id)
        assertEquals(3L, panel(a, b, c, now = LocalTime(19, 0)).event?.id)
        assertEquals(1L, panel(a, b, c, now = LocalTime(8, 0)).event?.id)
    }

    @Test
    fun `ongoing multi-day beats a one-day event without a time`() {
        val trip = event(5, today.minus(1, DateTimeUnit.DAY), today.plus(1, DateTimeUnit.DAY))
        assertEquals(5L, panel(event(1), trip).event?.id)
    }

    @Test
    fun `start time counts only on the start day`() {
        val trip = event(1, today.minus(1, DateTimeUnit.DAY), today.plus(1, DateTimeUnit.DAY), time = LocalTime(23, 0))
        val timed = event(2, time = LocalTime(8, 0))
        assertEquals(2L, panel(trip, timed, now = LocalTime(7, 0)).event?.id)
        // The trip's 23:00 start was yesterday, so it is an ordinary ongoing event: the timed one still wins.
        assertEquals(2L, panel(trip, timed, now = LocalTime(20, 0)).event?.id)
        assertEquals(1L, panel(trip).event?.id)
    }

    @Test
    fun `ties go to earliest created then lowest id`() {
        val older = event(9, created = "2026-10-01T00:00:00Z")
        val newer = event(1, created = "2026-10-02T00:00:00Z")
        assertEquals(9L, panel(newer, older).event?.id)
        val a = event(3)
        val b = event(2)
        assertEquals(2L, panel(a, b).event?.id)
    }

    @Test
    fun `day of trip counts across months`() {
        val trip = event(1, LocalDate(2026, 10, 30), LocalDate(2026, 11, 13))
        assertEquals(13 to 15, panel(trip).dayOfTrip)
        val first = event(2, today, today.plus(4, DateTimeUnit.DAY))
        assertEquals(1 to 5, panel(first).dayOfTrip)
        val last = event(3, today.minus(4, DateTimeUnit.DAY), today)
        assertEquals(5 to 5, panel(last).dayOfTrip)
    }

    @Test
    fun `next event within 30 days`() {
        val p = panel(event(2, today.plus(30, DateTimeUnit.DAY)), event(1, today.plus(12, DateTimeUnit.DAY)))
        assertNull(p.event)
        assertEquals(1L, p.next?.id)
        assertEquals(12, p.nextInDays)
        assertEquals("Next: e1 · in 12 days", p.nextLine())
        assertEquals("Next: e3 · tomorrow", panel(event(3, today.plus(1, DateTimeUnit.DAY))).nextLine())
        assertEquals(30, panel(event(2, today.plus(30, DateTimeUnit.DAY))).nextInDays)
    }

    @Test
    fun `next event further than 30 days is date only`() {
        val p = panel(event(1, today.plus(31, DateTimeUnit.DAY)))
        assertNull(p.next)
        assertNull(p.nextInDays)
        assertNull(p.nextLine())
    }

    @Test
    fun `time and day text`() {
        assertEquals("18:00", panel(event(1, time = LocalTime(18, 0))).eventTimeAndDay())
        assertEquals(
            "Day 2 of 5",
            panel(event(1, today.minus(1, DateTimeUnit.DAY), today.plus(3, DateTimeUnit.DAY))).eventTimeAndDay(),
        )
        assertEquals(
            "18:00 · Day 1 of 3",
            panel(event(1, today, today.plus(2, DateTimeUnit.DAY), LocalTime(18, 0))).eventTimeAndDay(),
        )
        assertNull(panel(event(1)).eventTimeAndDay())
    }

    @Test
    fun `birthday shows the member name and age today and as next`() {
        val birthday =
            FamilyEvent(
                id = 9,
                title = "Ola's birthday",
                startDate = today,
                birthdayOf = "ola",
                turns = 9,
            )
        val names = mapOf("ola" to "Aleksandra")

        val onTheDay = panel(birthday)
        assertEquals("Aleksandra's birthday", onTheDay.event?.displayTitle(names::get))
        assertEquals("turns 9", onTheDay.eventTimeAndDay())

        val ahead = panel(birthday.copy(startDate = today.plus(5, DateTimeUnit.DAY)))
        assertEquals("Next: Aleksandra's birthday, turns 9 · in 5 days", ahead.nextLine(names::get))
    }

    @Test
    fun `a birthday beats an older one-day event without a time`() {
        val birthday = FamilyEvent(
            id = 9,
            title = "b",
            startDate = today,
            birthdayOf = "ola",
            turns = 9,
            created = "2026-11-10T10:00:00Z",
        )
        val p = panel(event(1), birthday)
        assertEquals(9L, p.event?.id)
        assertEquals(1, p.moreToday)
    }
}
