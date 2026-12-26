package com.github.ljarka.picfort.ui.events.reminders

import androidx.compose.ui.text.intl.Locale
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.ui.events.EventsRepository
import kotlin.time.Clock
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** How a system shows the planned reminders: AlarmManager on Android, planned notifications on iOS. */
interface ReminderAlerts {
    /** The most reminders the system can hold; the soonest ones are planned. */
    val limit: Int get() = Int.MAX_VALUE

    /** True when the system shows a planned reminder by itself, without telling the app. */
    val showsWithoutApp: Boolean get() = false

    /** Replaces the armed plan with [next]: those of events no longer in it are cancelled. */
    fun apply(previous: List<PlannedReminder>, next: List<PlannedReminder>)

    /** Takes away a reminder already shown. */
    fun dismiss(eventId: Long)
}

/**
 * Keeps this phone's reminders in line with the upcoming events (T-039): re-plans whenever the list, the
 * defaults, an event's choice or a member's name changes.
 */
class ReminderPlanner(
    private val repository: EventsRepository,
    private val family: FamilyMemberProvider,
    private val store: ReminderStore,
    private val alerts: ReminderAlerts,
    private val locale: () -> Locale = { Locale.current },
    private val now: () -> LocalDateTime = { Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()) },
) {
    private val lock = Mutex()

    /** Runs as long as its caller. Waits for the first list: an empty one before it means "not known". */
    suspend fun follow() {
        combine(
            repository.upcoming,
            repository.upcomingLoaded,
            store.defaults,
            store.choices,
            family.allMembers.onStart { emit(emptyList()) },
        ) { events, loaded, _, _, members -> Triple(events, loaded, members) }
            .filter { (_, loaded, _) -> loaded }
            .collect { (events, _, members) -> replan(events, members) }
    }

    suspend fun replan(events: List<FamilyEvent>, members: List<FamilyMember>? = null) = lock.withLock {
        val names = (members ?: runCatching { family.allMembers.first() }.getOrDefault(emptyList()))
            .associate { it.id to it.name }
        val at = now()
        val previous = store.plan
        if (alerts.showsWithoutApp) {
            store.markDelivered(previous.filter { LocalDateTime.parse(it.trigger) <= at }.map { it.key })
        }
        store.keepChoicesFor(events.mapTo(HashSet()) { it.id })
        val next = planReminders(
            events = events,
            defaults = store.defaults.value,
            choices = store.choices.value,
            delivered = store.delivered,
            armed = previous.mapTo(HashSet()) { it.key },
            now = at,
            memberName = names::get,
            locale = locale(),
        ).soonest(alerts.limit)
        alerts.apply(previous, next)
        store.plan = next
        // A reminder already shown for an event that's gone (deleted) goes away.
        val ids = events.mapTo(HashSet()) { it.id }
        previous.filter { it.eventId !in ids }.forEach { alerts.dismiss(it.eventId) }
    }

    private fun List<PlannedReminder>.soonest(limit: Int) =
        if (size <= limit) this else sortedBy { LocalDateTime.parse(it.trigger) }.take(limit)
}
