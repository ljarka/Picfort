package com.github.ljarka.picfort.ui.events

import androidx.compose.ui.text.intl.Locale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

internal val ENGLISH = Locale("en")

/** [date] by a Unicode pattern such as "d MMM yyyy", with the month names of [locale]. */
expect fun formatDate(date: LocalDate, pattern: String, locale: Locale): String

/** "08:05": how the server writes a time, and how events show it whatever the phone's clock. */
internal fun LocalTime.hhmm(): String = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
