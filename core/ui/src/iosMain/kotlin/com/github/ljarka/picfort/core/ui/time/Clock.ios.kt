package com.github.ljarka.picfort.core.ui.time

import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

/** The iPhone's own setting: "j" becomes a pattern with "a" (AM/PM) when it shows 12 hours. */
fun is24HourClock(): Boolean =
    NSDateFormatter.dateFormatFromTemplate("j", options = 0u, locale = NSLocale.currentLocale)?.contains('a') != true
