package com.github.ljarka.picfort.ui.events

import androidx.compose.ui.text.intl.Locale
import java.time.format.DateTimeFormatter
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate

actual fun formatDate(date: LocalDate, pattern: String, locale: Locale): String =
    date.toJavaLocalDate().format(DateTimeFormatter.ofPattern(pattern, locale.platformLocale))
