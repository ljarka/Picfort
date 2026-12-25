package com.github.ljarka.picfort.ui.family

import androidx.compose.ui.text.intl.Locale
import com.github.ljarka.picfort.core.model.BirthDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

/** The same words on both systems. */
class BirthDateFormatTest {
    private val today = LocalDate(2026, 5, 17)

    @Test
    fun monthsAreInThePhonesLanguage() {
        assertEquals("17 May · 41", BirthDate(5, 17, 1985).formatDisplay(today, Locale("en")))
        assertEquals("17 maj · 41", BirthDate(5, 17, 1985).formatDisplay(today, Locale("pl")))
        assertEquals("3 wrz", BirthDate(9, 3).formatDisplay(today, Locale("pl")))
    }

    @Test
    fun theAgeChangesOnTheBirthday() {
        assertEquals("18 May · 40", BirthDate(5, 18, 1985).formatDisplay(today, Locale("en")))
        assertEquals("16 May · 41", BirthDate(5, 16, 1985).formatDisplay(today, Locale("en")))
        assertEquals("1 Jun · 40", BirthDate(6, 1, 1985).formatDisplay(today, Locale("en")))
        assertEquals("30 Apr · 41", BirthDate(4, 30, 1985).formatDisplay(today, Locale("en")))
    }
}
