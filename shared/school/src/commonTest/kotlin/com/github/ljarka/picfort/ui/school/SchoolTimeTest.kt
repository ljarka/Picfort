package com.github.ljarka.picfort.ui.school

import androidx.compose.ui.text.intl.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

/** Day names and times come from the system, so these run on both: `java.time` and Foundation. */
class SchoolTimeTest {
    @Test
    fun plusMinutesWrapsPastMidnight() {
        assertEquals(LocalTime(8, 45), LocalTime(8, 0).plusMinutes(45))
        assertEquals(LocalTime(0, 0), LocalTime(23, 15).plusMinutes(45))
        assertEquals(LocalTime(0, 30), LocalTime(23, 45).plusMinutes(45))
    }

    @Test
    fun minutesUntilTheEnd() {
        assertEquals(45, LocalTime(9, 50).minutesUntil(LocalTime(10, 35)))
    }

    @Test
    fun everyDayHasItsName() {
        assertEquals(
            listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"),
            DayOfWeek.entries.map { dayName(it, Locale("en")) },
        )
        assertEquals(
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
            DayOfWeek.entries.map { dayName(it, Locale("en"), short = true) },
        )
        assertEquals(
            listOf("poniedziałek", "wtorek", "środa", "czwartek", "piątek", "sobota", "niedziela"),
            DayOfWeek.entries.map { dayName(it, Locale("pl-PL")) },
        )
    }

    @Test
    fun timesFollowTheClockSetting() {
        val times = listOf(LocalTime(0, 0), LocalTime(8, 5), LocalTime(13, 40), LocalTime(23, 59))
        assertEquals(listOf("0:00", "8:05", "13:40", "23:59"), times.map(timeFormatter(true, Locale("pl-PL"))))
        assertEquals(
            listOf("12:00 AM", "8:05 AM", "1:40 PM", "11:59 PM"),
            times.map(timeFormatter(false, Locale("en-US"))),
        )
    }

    @Test
    fun savedAtNamesTheDayOnlyWhenNotToday() {
        val now = Clock.System.now()
        val today = savedAtText(now.toEpochMilliseconds())
        val earlier = savedAtText((now - 3.days).toEpochMilliseconds())
        assertTrue(Regex("""\d\d:\d\d""").matches(today), today)
        assertTrue(Regex("""\d{1,2} \S+ \d\d:\d\d""").matches(earlier), earlier)
    }
}
