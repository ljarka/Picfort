package com.github.ljarka.picfort.ui.school

import androidx.compose.ui.text.intl.Locale
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

private const val SECONDS_IN_DAY = 24 * 60 * 60

/** Wraps past midnight, as `java.time` does: [fillBells] relies on it. */
internal fun LocalTime.plusMinutes(minutes: Long): LocalTime =
    LocalTime.fromSecondOfDay((toSecondOfDay() + minutes * 60).mod(SECONDS_IN_DAY))

internal fun LocalTime.minutesUntil(end: LocalTime): Long = (end.toSecondOfDay() - toSecondOfDay()) / 60L

/** "Monday" or, when [short], "Mon", in the language of [locale]. */
internal expect fun dayName(day: DayOfWeek, locale: Locale, short: Boolean = false): String

/** Time as the phone shows it: 13:40 or 1:40 PM. */
expect fun timeFormatter(is24Hour: Boolean, locale: Locale): (LocalTime) -> String

/** When the offline copy was saved, in the phone's language: "14:32", or "12 Nov 14:32" when not today. */
internal expect fun savedAtText(millis: Long): String
