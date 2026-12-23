package com.github.ljarka.picfort.ui.school

import androidx.compose.ui.text.intl.Locale
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import platform.Foundation.NSCalendar
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT

private fun Locale.foundation() = NSLocale(localeIdentifier = toLanguageTag())

/** Foundation's week starts on Sunday. */
internal actual fun dayName(day: DayOfWeek, locale: Locale, short: Boolean): String {
    val formatter = NSDateFormatter().apply { this.locale = locale.foundation() }
    val names = if (short) formatter.shortStandaloneWeekdaySymbols else formatter.standaloneWeekdaySymbols
    return names[(day.ordinal + 1) % 7] as String
}

/** The time of day as an instant of 1 January 1970, written in UTC: no time zone can move it. */
actual fun timeFormatter(is24Hour: Boolean, locale: Locale): (LocalTime) -> String {
    val formatter = NSDateFormatter().apply {
        this.locale = locale.foundation()
        dateFormat = if (is24Hour) "H:mm" else "h:mm a"
        timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
    }
    return { formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(it.toSecondOfDay().toDouble())) }
}

/** In the phone's language, like the day names: `NSLocale.currentLocale` knows only the app's own, English. */
internal actual fun savedAtText(millis: Long): String {
    val at = NSDate.dateWithTimeIntervalSince1970(millis / 1000.0)
    val formatter = NSDateFormatter().apply {
        locale = Locale.current.foundation()
        dateFormat = if (NSCalendar.currentCalendar.isDateInToday(at)) "HH:mm" else "d MMM HH:mm"
    }
    return formatter.stringFromDate(at)
}
