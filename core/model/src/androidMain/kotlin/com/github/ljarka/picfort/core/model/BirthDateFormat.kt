package com.github.ljarka.picfort.core.model

import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/** Formats for display: e.g. "17 May" or "17 May · 36" */
fun BirthDate.formatDisplay(today: LocalDate = LocalDate.now()): String {
    val monthName = Month.of(month).getDisplayName(TextStyle.SHORT, Locale.getDefault())
    val dateText = "$day $monthName"
    val birthYear = year ?: return dateText
    val age =
        today.year - birthYear -
            if (today.monthValue < month || (today.monthValue == month && today.dayOfMonth < day)) 1 else 0
    return "$dateText · $age"
}
