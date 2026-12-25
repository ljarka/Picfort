package com.github.ljarka.picfort.ui.shopping

import androidx.compose.ui.text.intl.Locale
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate

private fun currency(code: String): Currency? = runCatching { Currency.getInstance(code) }.getOrNull()

internal actual fun formatCurrency(minor: Long, currencyCode: String, locale: Locale): String? {
    val known = currency(currencyCode) ?: return null
    return NumberFormat.getCurrencyInstance(locale.platformLocale).apply {
        currency = known
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }.format(BigDecimal.valueOf(minor, 2))
}

internal actual fun currencySymbol(currencyCode: String, locale: Locale): String =
    currency(currencyCode)?.getSymbol(locale.platformLocale) ?: currencyCode

internal actual fun decimalSeparator(locale: Locale): Char =
    DecimalFormatSymbols.getInstance(locale.platformLocale).decimalSeparator

internal actual fun formatDate(date: LocalDate, pattern: String, locale: Locale): String =
    date.toJavaLocalDate().format(DateTimeFormatter.ofPattern(pattern, locale.platformLocale))

internal actual fun mediumDate(date: LocalDate, locale: Locale): String = date.toJavaLocalDate().format(
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale.platformLocale),
)

internal actual fun Long.asTime(locale: Locale): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale.platformLocale)
        .format(Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()))
