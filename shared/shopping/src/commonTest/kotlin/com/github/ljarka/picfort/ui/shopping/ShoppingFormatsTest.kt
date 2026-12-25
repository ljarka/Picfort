package com.github.ljarka.picfort.ui.shopping

import androidx.compose.ui.text.intl.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.YearMonth

/** Money and dates come from the system, so these run on both: `java.text` and Foundation. */
class ShoppingFormatsTest {
    private val polish = Locale("pl-PL")
    private val american = Locale("en-US")

    /** Without spaces: the systems don't agree on which one goes next to the currency, if any. */
    private fun money(minor: Long, code: String, locale: Locale) =
        formatTotalMinor(minor, code, locale).filterNot { it.isWhitespace() }

    @Test
    fun moneyFollowsTheLanguage() {
        assertEquals("84,10zł", money(8410, "PLN", polish))
        assertEquals("PLN84.10", money(8410, "PLN", american))
        assertEquals("$1,284.05", money(128_405, "USD", american))
        assertEquals("0,05zł", money(5, "PLN", polish))
    }

    @Test
    fun anUnknownCurrencyKeepsItsCode() {
        assertEquals("84.10QQQ", money(8410, "QQQ", polish))
        assertEquals("QQQ", currencySymbol("QQQ", polish))
        assertEquals("zł", currencySymbol("PLN", polish))
    }

    @Test
    fun aTotalIsEditedAsItIsTyped() {
        assertEquals("84,10", formatMinorForInput(8410, polish))
        assertEquals("1284.05", formatMinorForInput(128_405, american))
        assertEquals(128_405, parseTotalMinor(formatMinorForInput(128_405, polish)))
        assertEquals(100_000_000, parseTotalMinor("1000000"))
        val wrong = listOf("1000000.01", "99999999999999999999", "1.", ".5", "1,2,3", "٣")
        wrong.forEach { assertNull(parseTotalMinor(it), it) }
    }

    @Test
    fun datesFollowTheLanguage() {
        assertEquals("15 lis 2026", formatReceiptDate("2026-11-15", polish))
        assertEquals("Nov 15, 2026", formatReceiptDate("2026-11-15", american))
        assertEquals("yesterday", formatReceiptDate("yesterday", american))
        assertEquals("Listopad 2026", formatMonthYear(YearMonth(2026, 11), polish))
        assertEquals("November 2026", formatFullMonthYear("2026-11", american))
        assertEquals("lis", formatShortMonth("2026-11", polish))
        assertEquals("Nov", formatShortMonth("2026-11", american))
        assertTrue(0L.asTime(american).isNotEmpty())
    }
}
