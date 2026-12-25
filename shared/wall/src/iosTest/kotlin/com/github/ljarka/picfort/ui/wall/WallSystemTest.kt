package com.github.ljarka.picfort.ui.wall

import androidx.compose.ui.text.intl.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

/** Times and dates as iOS writes them. */
class WallSystemTest {
    @Test
    fun `how long ago is written in the language of the phone`() {
        val hour = 60 * 60 * 1000L
        assertEquals("2 hours ago", timeAgo(at = hour, now = 3 * hour, locale = Locale("en-US")))
        assertEquals("2 godziny temu", timeAgo(at = hour, now = 3 * hour, locale = Locale("pl-PL")))
    }

    @Test
    fun `the day of the panel stays the same in every time zone`() {
        val day = LocalDate(2026, 12, 24)
        assertEquals("Thursday, December 24", formatPanelDate(day, Locale("en-US")))
        assertEquals("czwartek, 24 grudnia", formatPanelDate(day, Locale("pl-PL")))
    }
}
