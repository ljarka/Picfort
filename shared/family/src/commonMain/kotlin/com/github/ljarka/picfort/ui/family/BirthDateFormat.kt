package com.github.ljarka.picfort.ui.family

import androidx.compose.ui.text.intl.Locale
import com.github.ljarka.picfort.core.model.BirthDate
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.number
import kotlinx.datetime.todayIn

/** "May", "maj": the short name of a [month] (1 to 12) as it stands in a date. */
internal expect fun shortMonthName(month: Int, locale: Locale): String

/** Formats for display: e.g. "17 May" or "17 May · 36" */
fun BirthDate.formatDisplay(
    today: LocalDate = Clock.System.todayIn(TimeZoneContext.System.currentTimeZone()),
    locale: Locale = Locale.current,
): String {
    val dateText = "$day ${shortMonthName(month, locale)}"
    val birthYear = year ?: return dateText
    val hadBirthday = today.month.number > month || (today.month.number == month && today.day >= day)
    val age = today.year - birthYear - if (hadBirthday) 0 else 1
    return "$dateText · $age"
}
