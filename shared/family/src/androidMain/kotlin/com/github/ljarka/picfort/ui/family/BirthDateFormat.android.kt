package com.github.ljarka.picfort.ui.family

import androidx.compose.ui.text.intl.Locale
import java.time.Month
import java.time.format.TextStyle

internal actual fun shortMonthName(month: Int, locale: Locale): String =
    Month.of(month).getDisplayName(TextStyle.SHORT, locale.platformLocale)
