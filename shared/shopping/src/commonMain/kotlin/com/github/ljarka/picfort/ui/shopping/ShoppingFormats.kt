package com.github.ljarka.picfort.ui.shopping

import androidx.compose.ui.text.intl.Locale
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn

/** [minor] as money with two decimals, or null when the system doesn't know [currencyCode]. */
internal expect fun formatCurrency(minor: Long, currencyCode: String, locale: Locale): String?

/** "zł", or [currencyCode] itself when there is no symbol for it. */
internal expect fun currencySymbol(currencyCode: String, locale: Locale): String

internal expect fun decimalSeparator(locale: Locale): Char

/** [date] by a Unicode pattern such as "LLLL yyyy", with the month names of [locale]. */
internal expect fun formatDate(date: LocalDate, pattern: String, locale: Locale): String

/** "15 Nov 2026", the way [locale] writes it. */
internal expect fun mediumDate(date: LocalDate, locale: Locale): String

/** "14:32" on this phone's clock, for the offline banner. */
internal expect fun Long.asTime(locale: Locale = Locale.current): String

internal fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())
