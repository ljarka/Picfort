package com.github.ljarka.picfort.ui.shopping

import androidx.compose.ui.text.intl.Locale
import kotlin.math.absoluteValue
import kotlinx.datetime.LocalDate
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSDecimalNumber
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCurrencySymbol
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterCurrencyStyle
import platform.Foundation.NSTimeZone
import platform.Foundation.commonISOCurrencyCodes
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT

private const val SECONDS_IN_DAY = 24 * 60 * 60.0

private fun Locale.foundation() = NSLocale(localeIdentifier = toLanguageTag())

internal actual fun formatCurrency(minor: Long, currencyCode: String, locale: Locale): String? {
    if (currencyCode !in NSLocale.commonISOCurrencyCodes) return null
    val formatter = NSNumberFormatter().apply {
        this.locale = locale.foundation()
        numberStyle = NSNumberFormatterCurrencyStyle
        this.currencyCode = currencyCode
        minimumFractionDigits = 2u
        maximumFractionDigits = 2u
    }
    return formatter.stringFromNumber(
        NSDecimalNumber(mantissa = minor.absoluteValue.toULong(), exponent = -2, isNegative = minor < 0),
    )
}

internal actual fun currencySymbol(currencyCode: String, locale: Locale): String =
    locale.foundation().displayNameForKey(NSLocaleCurrencySymbol, value = currencyCode) ?: currencyCode

internal actual fun decimalSeparator(locale: Locale): Char =
    NSNumberFormatter().apply { this.locale = locale.foundation() }.decimalSeparator.firstOrNull() ?: '.'

internal actual fun formatDate(date: LocalDate, pattern: String, locale: Locale): String =
    dayFormatter(locale).apply { dateFormat = pattern }.stringFromDate(date.utcMidnight())

internal actual fun mediumDate(date: LocalDate, locale: Locale): String = dayFormatter(locale).apply {
    dateStyle = NSDateFormatterMediumStyle
    timeStyle = NSDateFormatterNoStyle
}.stringFromDate(date.utcMidnight())

internal actual fun Long.asTime(locale: Locale): String = NSDateFormatter().apply {
    this.locale = locale.foundation()
    dateStyle = NSDateFormatterNoStyle
    timeStyle = NSDateFormatterShortStyle
}.stringFromDate(NSDate.dateWithTimeIntervalSince1970(this / 1000.0))

/** Midnight in UTC, written in UTC: no time zone can move the day. */
private fun LocalDate.utcMidnight() = NSDate.dateWithTimeIntervalSince1970(toEpochDays() * SECONDS_IN_DAY)

private fun dayFormatter(locale: Locale) = NSDateFormatter().apply {
    this.locale = locale.foundation()
    calendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian)
    timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
}
