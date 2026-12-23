package com.github.ljarka.picfort.ui.events

import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toUpperCase
import com.github.ljarka.picfort.core.model.FamilyEvent
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

private const val MILLIS_IN_DAY = 24 * 60 * 60 * 1000L

data class EventSection(val title: String, val isNow: Boolean = false, val events: List<FamilyEvent>)

data class DateBadgeText(val top: String, val bottom: String)

/**
 * Converts Material3 DatePicker UTC milliseconds to a [LocalDate] without shifting by time zone.
 */
fun pickerMillisToLocalDate(utcMillis: Long): LocalDate = LocalDate.fromEpochDays(utcMillis.floorDiv(MILLIS_IN_DAY))

fun localDateToPickerMillis(date: LocalDate): Long = date.toEpochDays() * MILLIS_IN_DAY

/**
 * Relative label for upcoming events: "Today", "Tomorrow", "in N days" (up to 60 days; null after).
 * Ongoing multi-day events and past events return null.
 */
fun relativeEventLabel(event: FamilyEvent, today: LocalDate): String? {
    if (event.isOngoingOn(today)) return null
    val days = today.daysUntil(event.startDate)
    return when {
        days < 0 -> null
        days == 0 -> "Today"
        days == 1 -> "Tomorrow"
        days <= 60 -> "in $days days"
        else -> null
    }
}

/**
 * Formats an event's date or date range for display.
 * Within one month: "10–14 Nov"; across months: "28 Dec – 3 Jan".
 * Shows the year when it differs from [today]'s year.
 */
fun formatEventDateRange(
    startDate: LocalDate,
    endDate: LocalDate?,
    today: LocalDate,
    locale: Locale = ENGLISH,
): String {
    val effectiveEnd = endDate?.takeIf { it > startDate }
    val showStartYear = startDate.year != today.year || (effectiveEnd != null && effectiveEnd.year != startDate.year)
    if (effectiveEnd == null) {
        val pattern = if (showStartYear) "d MMM yyyy" else "d MMM"
        return formatDate(startDate, pattern, locale)
    }
    val showEndYear = effectiveEnd.year != today.year || effectiveEnd.year != startDate.year
    return if (startDate.year == effectiveEnd.year && startDate.month == effectiveEnd.month) {
        val monthPattern = if (showEndYear) "MMM yyyy" else "MMM"
        val month = formatDate(effectiveEnd, monthPattern, locale)
        "${startDate.day}–${effectiveEnd.day} $month"
    } else {
        val startPattern = if (showStartYear) "d MMM yyyy" else "d MMM"
        val endPattern = if (showEndYear) "d MMM yyyy" else "d MMM"
        val startStr = formatDate(startDate, startPattern, locale)
        val endStr = formatDate(effectiveEnd, endPattern, locale)
        "$startStr – $endStr"
    }
}

fun formatEventDateBadge(startDate: LocalDate, endDate: LocalDate?, locale: Locale = ENGLISH): DateBadgeText {
    fun month(date: LocalDate) = formatDate(date, "MMM", locale).toUpperCase(locale)
    val effectiveEnd = endDate?.takeIf { it > startDate }
    if (effectiveEnd == null) {
        return DateBadgeText(
            top = startDate.day.toString(),
            bottom = month(startDate),
        )
    }
    return if (startDate.month == effectiveEnd.month && startDate.year == effectiveEnd.year) {
        DateBadgeText(
            top = "${startDate.day}–${effectiveEnd.day}",
            bottom = month(startDate),
        )
    } else {
        val sMon = month(startDate)
        val eMon = month(effectiveEnd)
        DateBadgeText(
            top = "${startDate.day} $sMon",
            bottom = "– ${effectiveEnd.day} $eMon",
        )
    }
}

/** "NOVEMBER 2026" for any day of that month. */
fun formatMonthHeader(day: LocalDate, locale: Locale = ENGLISH): String =
    formatDate(day, "MMMM yyyy", locale).toUpperCase(locale)

/**
 * Groups upcoming events into an optional "NOW" section (ongoing multi-day events where
 * start <= today <= end) followed by month sections ordered by start date, then start time
 * (untimed first), then id.
 */
fun groupUpcomingEvents(events: List<FamilyEvent>, today: LocalDate, locale: Locale = ENGLISH): List<EventSection> {
    val upcoming = events.filter { it.effectiveEndDate >= today }
    val comparator = compareBy<FamilyEvent>(
        { it.startDate },
        { it.startTime != null },
        { it.startTime },
        { it.id },
    )
    val (ongoing, futureOrTodayOneDay) = upcoming.sortedWith(comparator).partition { it.isOngoingOn(today) }
    val sections = mutableListOf<EventSection>()
    if (ongoing.isNotEmpty()) {
        sections += EventSection(title = "NOW", isNow = true, events = ongoing)
    }
    futureOrTodayOneDay
        .groupBy { it.startDate.year to it.startDate.month }
        .forEach { (_, monthEvents) ->
            sections += EventSection(
                title = formatMonthHeader(monthEvents.first().startDate, locale),
                isNow = false,
                events = monthEvents,
            )
        }
    return sections
}

/**
 * Groups past events (latest effective end date first) into month sections by start date's month.
 */
fun groupPastEvents(events: List<FamilyEvent>, today: LocalDate, locale: Locale = ENGLISH): List<EventSection> {
    val past = events
        .filter { it.effectiveEndDate < today }
        .sortedWith(
            compareByDescending<FamilyEvent> { it.effectiveEndDate }
                .thenByDescending { it.startDate }
                .thenByDescending { it.id },
        )
    val sections = mutableListOf<EventSection>()
    for (event in past) {
        val header = formatMonthHeader(event.startDate, locale)
        val last = sections.lastOrNull()
        if (last != null && last.title == header) {
            sections[sections.lastIndex] = last.copy(events = last.events + event)
        } else {
            sections += EventSection(title = header, isNow = false, events = listOf(event))
        }
    }
    return sections
}

/** "turns 9" for a birthday whose birth year is known; null otherwise. */
fun turnsLabel(event: FamilyEvent): String? = event.turns?.takeIf { event.isBirthday && it > 0 }?.let { "turns $it" }

/** "Every week", or "Every week · until 20 Dec 2026"; null for an event that doesn't repeat. */
fun repeatSummary(event: FamilyEvent, today: LocalDate, locale: Locale = ENGLISH): String? {
    val repeat = event.repeat ?: return null
    val until = event.repeatUntil ?: return repeat.label
    val pattern = if (until.year != today.year) "d MMM yyyy" else "d MMM"
    return "${repeat.label} · until ${formatDate(until, pattern, locale)}"
}
