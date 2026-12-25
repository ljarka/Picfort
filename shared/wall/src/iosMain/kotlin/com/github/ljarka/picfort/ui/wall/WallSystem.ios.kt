package com.github.ljarka.picfort.ui.wall

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.window.DialogProperties
import kotlinx.datetime.LocalDate
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSRelativeDateTimeFormatter
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT

private const val SECONDS_IN_DAY = 24 * 60 * 60.0

private fun Locale.foundation() = NSLocale(localeIdentifier = toLanguageTag())

internal actual fun timeAgo(at: Long, now: Long): String = timeAgo(at, now, Locale.current)

internal fun timeAgo(at: Long, now: Long, locale: Locale): String = NSRelativeDateTimeFormatter()
    .apply { this.locale = locale.foundation() }
    .localizedStringForDate(date(at), relativeToDate = date(now))

private fun date(millis: Long) = NSDate.dateWithTimeIntervalSince1970(millis / 1000.0)

/** Midnight in UTC, written in UTC: no time zone can move the day. */
internal actual fun formatPanelDate(date: LocalDate, locale: Locale): String {
    val formatter = NSDateFormatter().apply {
        this.locale = locale.foundation()
        calendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian)
        timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
        setLocalizedDateFormatFromTemplate("EEEEdMMMM")
    }
    return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(date.toEpochDays() * SECONDS_IN_DAY))
}

/** Whether a GIF moves is decided where it is drawn, in `:iosApp`. */
@Composable
internal actual fun wallImage(url: String?): Any? = url

internal actual fun edgeToEdgeDialog() = DialogProperties(
    usePlatformDefaultWidth = false,
    usePlatformInsets = false,
    useSoftwareKeyboardInset = false,
)

internal actual fun photoDialog() = edgeToEdgeDialog()
