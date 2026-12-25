package com.github.ljarka.picfort.ui.family

import androidx.compose.ui.text.intl.Locale
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale

/** Birth dates are Gregorian, whatever calendar the iPhone is set to. */
internal actual fun shortMonthName(month: Int, locale: Locale): String {
    val formatter = NSDateFormatter().apply {
        this.locale = NSLocale(localeIdentifier = locale.toLanguageTag())
        calendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian)
    }
    return formatter.shortMonthSymbols[month - 1] as String
}
