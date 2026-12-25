package com.github.ljarka.picfort.ui.shopping

import androidx.compose.ui.text.intl.Locale
import kotlin.math.abs

private const val MAX_TOTAL_MINOR = 100_000_000L
private val AMOUNT = Regex("([0-9]+)(?:\\.([0-9]{1,2}))?")

/**
 * Parses a user-typed total (accepting `,` or `.` as decimal separator, at most two decimals,
 * strictly greater than zero) into minor units, or null if invalid. Never through a `Double`.
 */
fun parseTotalMinor(input: String): Long? {
    val normalized = input.trim().replace(" ", "").replace(',', '.')
    val (whole, cents) = AMOUNT.matchEntire(normalized)?.destructured ?: return null
    val units = whole.toLongOrNull()?.takeIf { it <= MAX_TOTAL_MINOR / 100 } ?: return null
    return (units * 100 + cents.padEnd(2, '0').toLong()).takeIf { it in 1..MAX_TOTAL_MINOR }
}

/** Minor units (e.g. `8410`) as an amount of [currencyCode], the way [locale] writes it. */
fun formatTotalMinor(totalMinor: Long, currencyCode: String = "PLN", locale: Locale = Locale.current): String =
    formatCurrency(totalMinor, currencyCode, locale) ?: "${plainAmount(totalMinor)} $currencyCode"

/** Formats minor units for editing in a decimal text field using the locale's decimal separator. */
fun formatMinorForInput(totalMinor: Long, locale: Locale = Locale.current): String =
    plainAmount(totalMinor).replace('.', decimalSeparator(locale))

/** `8410` → "84.10". */
private fun plainAmount(minor: Long): String {
    val sign = if (minor < 0) "-" else ""
    return "$sign${abs(minor / 100)}.${abs(minor % 100).toString().padStart(2, '0')}"
}
