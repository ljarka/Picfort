package com.github.ljarka.picfort.ui.events

import androidx.compose.ui.text.intl.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** Month names come from the system, so these run on both: `java.time` and Foundation. */
class EventsTimeTest {
    private val polish = Locale("pl-PL")

    @Test
    fun datesFollowTheLanguage() {
        val date = LocalDate(2027, 3, 1)
        assertEquals("1 Mar 2027", formatDate(date, "d MMM yyyy", ENGLISH))
        assertEquals("1 mar 2027", formatDate(date, "d MMM yyyy", polish))
        assertEquals("MARCH 2027", formatMonthHeader(date))
        assertEquals("MARCA 2027", formatMonthHeader(date, polish))
        assertEquals(
            DateBadgeText("30 GRU", "– 2 STY"),
            formatEventDateBadge(LocalDate(2026, 12, 30), LocalDate(2027, 1, 2), polish),
        )
    }

    @Test
    fun everyMonthHasItsEnglishName() {
        assertEquals(
            listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"),
            (1..12).map { formatDate(LocalDate(2026, it, 1), "MMM", ENGLISH) },
        )
    }

    @Test
    fun datesBefore1970AndAtTheYearsEdgeKeepTheirDay() {
        assertEquals("31 Dec 1969", formatDate(LocalDate(1969, 12, 31), "d MMM yyyy", ENGLISH))
        assertEquals("1 Jan 1940", formatDate(LocalDate(1940, 1, 1), "d MMM yyyy", ENGLISH))
        assertEquals("31 Dec 2026", formatDate(LocalDate(2026, 12, 31), "d MMM yyyy", ENGLISH))
    }

    @Test
    fun timesAreWrittenAsTheServerWantsThem() {
        assertEquals(
            listOf("00:00", "08:05", "17:30"),
            listOf(LocalTime(0, 0), LocalTime(8, 5), LocalTime(17, 30)).map {
                it.hhmm()
            },
        )
    }

    @Test
    fun pickerDaysSurviveTheRoundTrip() {
        listOf(LocalDate(1969, 12, 31), LocalDate(1970, 1, 1), LocalDate(2028, 2, 29)).forEach {
            assertEquals(it, pickerMillisToLocalDate(localDateToPickerMillis(it)))
        }
    }
}
