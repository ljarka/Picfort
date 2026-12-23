package com.github.ljarka.picfort.ui.school

import androidx.compose.ui.text.intl.Locale
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toJavaDayOfWeek
import kotlinx.datetime.toJavaLocalTime

internal actual fun dayName(day: DayOfWeek, locale: Locale, short: Boolean): String {
    val style = if (short) TextStyle.SHORT_STANDALONE else TextStyle.FULL_STANDALONE
    return day.toJavaDayOfWeek().getDisplayName(style, locale.platformLocale)
}

actual fun timeFormatter(is24Hour: Boolean, locale: Locale): (LocalTime) -> String {
    val format = DateTimeFormatter.ofPattern(if (is24Hour) "H:mm" else "h:mm a", locale.platformLocale)
    return { it.toJavaLocalTime().format(format) }
}

internal actual fun savedAtText(millis: Long): String {
    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    val pattern = if (at.toLocalDate() == LocalDate.now()) "HH:mm" else "d MMM HH:mm"
    return at.format(DateTimeFormatter.ofPattern(pattern, java.util.Locale.getDefault()))
}
