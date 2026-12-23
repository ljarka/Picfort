package com.github.ljarka.picfort.ui.events

import androidx.compose.ui.text.intl.Locale
import kotlinx.datetime.LocalDate
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT

private const val SECONDS_IN_DAY = 24 * 60 * 60.0

/** Midnight in UTC, written in UTC: no time zone can move the day. */
actual fun formatDate(date: LocalDate, pattern: String, locale: Locale): String {
    val formatter = NSDateFormatter().apply {
        this.locale = NSLocale(localeIdentifier = locale.toLanguageTag())
        calendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian)
        timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
        dateFormat = pattern
    }
    return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(date.toEpochDays() * SECONDS_IN_DAY))
}
