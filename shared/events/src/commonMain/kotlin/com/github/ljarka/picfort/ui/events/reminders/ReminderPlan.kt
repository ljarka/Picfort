package com.github.ljarka.picfort.ui.events.reminders

import androidx.compose.ui.text.intl.Locale
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.ui.events.formatDate
import com.github.ljarka.picfort.ui.events.hhmm
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable

/** Clock arithmetic, the same in every time zone: an hour before 17:30 is 16:30 also on the day the clocks change. */
private fun LocalDateTime.minus(duration: Duration): LocalDateTime =
    (toInstant(TimeZone.UTC) - duration).toLocalDateTime(TimeZone.UTC)

/** What kind of event a default reminder applies to (T-039). */
enum class ReminderKind(val label: String) {
    ALL_DAY("Events without a time"),
    TIMED("Events with a time"),
    BIRTHDAY("Birthdays"),
}

/**
 * When to remind, relative to an occurrence's start. Day presets ([daysBefore] at [at]) fit every event;
 * minute presets ([minutesBefore]) only events with a start time.
 */
enum class ReminderPreset(
    val label: String,
    val daysBefore: Int = 0,
    val at: LocalTime? = null,
    val minutesBefore: Long? = null,
) {
    AT_START("At the start time", minutesBefore = 0),
    MINUTES_15("15 minutes before", minutesBefore = 15),
    HOUR_1("1 hour before", minutesBefore = 60),
    ON_THE_DAY("On the day at 9:00", daysBefore = 0, at = LocalTime(9, 0)),
    DAY_BEFORE("The day before at 19:00", daysBefore = 1, at = LocalTime(19, 0)),
    DAYS_3("3 days before at 18:00", daysBefore = 3, at = LocalTime(18, 0)),
    WEEK("A week before at 18:00", daysBefore = 7, at = LocalTime(18, 0)),
    ;

    fun fits(event: FamilyEvent): Boolean = minutesBefore == null || event.startTime != null

    fun fits(kind: ReminderKind): Boolean = minutesBefore == null || kind == ReminderKind.TIMED

    /** When this reminder fires for [event]'s current occurrence (`startDate`), or null if it doesn't fit. */
    fun triggerFor(event: FamilyEvent): LocalDateTime? {
        val startTime = event.startTime
        return when {
            minutesBefore != null -> startTime?.let { event.startDate.atTime(it).minus(minutesBefore.minutes) }
            else -> at?.let { event.startDate.minus(daysBefore, DateTimeUnit.DAY).atTime(it) }
        }
    }
}

/** The phone's defaults; null = no reminder for that kind. */
data class ReminderDefaults(
    val allDay: ReminderPreset? = ReminderPreset.DAY_BEFORE,
    val timed: ReminderPreset? = ReminderPreset.HOUR_1,
    val birthday: ReminderPreset? = ReminderPreset.ON_THE_DAY,
) {
    fun of(kind: ReminderKind): ReminderPreset? = when (kind) {
        ReminderKind.ALL_DAY -> allDay
        ReminderKind.TIMED -> timed
        ReminderKind.BIRTHDAY -> birthday
    }

    fun with(kind: ReminderKind, preset: ReminderPreset?): ReminderDefaults = when (kind) {
        ReminderKind.ALL_DAY -> copy(allDay = preset)
        ReminderKind.TIMED -> copy(timed = preset)
        ReminderKind.BIRTHDAY -> copy(birthday = preset)
    }
}

/** One event's choice on this phone: the default, none, or a preset. */
sealed interface ReminderChoice {
    data object Default : ReminderChoice
    data object Off : ReminderChoice
    data class Preset(val preset: ReminderPreset) : ReminderChoice

    companion object {
        /** Stored as "off" or a preset name; anything else is the default. */
        fun fromStored(value: String?): ReminderChoice = when (value) {
            null -> Default
            OFF -> Off
            else -> ReminderPreset.entries.firstOrNull { it.name == value }?.let(::Preset) ?: Default
        }

        const val OFF = "off"
    }
}

fun ReminderChoice.stored(): String? = when (this) {
    ReminderChoice.Default -> null
    ReminderChoice.Off -> ReminderChoice.OFF
    is ReminderChoice.Preset -> preset.name
}

fun FamilyEvent.reminderKind(): ReminderKind = when {
    isBirthday -> ReminderKind.BIRTHDAY
    startTime != null -> ReminderKind.TIMED
    else -> ReminderKind.ALL_DAY
}

/** The preset that applies to [event]: its own choice, else the phone's default (if it fits the event). */
fun effectivePreset(event: FamilyEvent, choice: ReminderChoice, defaults: ReminderDefaults): ReminderPreset? =
    when (choice) {
        ReminderChoice.Off -> null
        is ReminderChoice.Preset -> choice.preset
        ReminderChoice.Default -> defaults.of(event.reminderKind())
    }?.takeIf { it.fits(event) }

/** A reminder armed on this phone; kept so it can be re-armed after a reboot and shown without network. */
@Serializable
data class PlannedReminder(
    val eventId: Long,
    /** Occurrence start, ISO date. */
    val occurrence: String,
    /** Local date-time, ISO: re-converted to an instant on every arm, so a time zone change follows. */
    val trigger: String,
    val title: String,
    val text: String,
) {
    /** Shown once: a new preset (another [trigger]) or the next occurrence is a new reminder. */
    val key: String get() = "$eventId@$occurrence@$trigger"
}

/**
 * An armed reminder whose time passed (missed while the phone was off) still comes, up to this long late
 * and before the event starts. A time already past when first planned (a new event, a new preset) doesn't.
 */
private val LATE = 12.hours

/**
 * Pure plan (T-039): one reminder per upcoming event, for its current occurrence. Recurring events need no
 * extra logic: once an occurrence is over, the next refresh brings the next one, and its reminder.
 */
fun planReminders(
    events: List<FamilyEvent>,
    defaults: ReminderDefaults,
    choices: Map<Long, ReminderChoice>,
    delivered: Set<String>,
    /** Keys of the reminders armed so far (the previous plan). */
    armed: Set<String>,
    now: LocalDateTime,
    memberName: (String) -> String?,
    locale: Locale,
): List<PlannedReminder> = events.mapNotNull { event ->
    val preset = effectivePreset(event, choices[event.id] ?: ReminderChoice.Default, defaults) ?: return@mapNotNull null
    val trigger = preset.triggerFor(event) ?: return@mapNotNull null
    val starts =
        event.startTime?.let { event.startDate.atTime(it) }
            ?: event.startDate.plus(1, DateTimeUnit.DAY).atTime(0, 0)
    val planned = PlannedReminder(
        eventId = event.id,
        occurrence = event.startDate.toString(),
        trigger = trigger.toString(),
        title = event.displayTitle(memberName),
        text = reminderText(event, trigger.date, memberName, locale),
    )
    val late = trigger <= now
    when {
        starts <= now || planned.key in delivered -> null
        late && (planned.key !in armed || trigger < now.minus(LATE)) -> null
        else -> planned
    }
}

/** "Tomorrow at 17:30 · Clinic", "Ola turns 9 in 3 days", "Today". Relative to the day the reminder fires. */
fun reminderText(event: FamilyEvent, on: LocalDate, memberName: (String) -> String?, locale: Locale): String {
    val days = on.daysUntil(event.startDate)
    val whenText = when (days) {
        0 -> "today"
        1 -> "tomorrow"
        else -> "in $days days, ${formatDate(event.startDate, "EEE d MMM", locale)}"
    }
    val name = event.birthdayOf?.let(memberName)
    if (name != null) {
        return if (event.turns != null) "$name turns ${event.turns} $whenText" else "$name's birthday is $whenText"
    }
    val time = event.startTime?.let { " at ${it.hhmm()}" }.orEmpty()
    val place = event.location?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    return whenText.replaceFirstChar { it.uppercase() } + time + place
}
