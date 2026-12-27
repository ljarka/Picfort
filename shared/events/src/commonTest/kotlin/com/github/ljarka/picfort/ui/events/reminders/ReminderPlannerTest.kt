package com.github.ljarka.picfort.ui.events.reminders

import androidx.compose.ui.text.intl.Locale
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.ui.events.EventDraft
import com.github.ljarka.picfort.ui.events.EventsBackend
import com.github.ljarka.picfort.ui.events.EventsRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime

private class MemoryPrefs : ReminderPrefs {
    private val values = mutableMapOf<String, Any?>()
    override fun getString(key: String) = values[key] as String?
    override fun putString(key: String, value: String?) = values.set(key, value)
    override fun getBoolean(key: String) = values[key] == true
    override fun putBoolean(key: String, value: Boolean) = values.set(key, value)
}

private class RecordingAlerts(override val limit: Int = Int.MAX_VALUE, override val showsWithoutApp: Boolean = false) :
    ReminderAlerts {
    var planned = emptyList<PlannedReminder>()
    val dismissed = mutableListOf<Long>()

    override fun apply(previous: List<PlannedReminder>, next: List<PlannedReminder>) {
        planned = next
    }

    override fun dismiss(eventId: Long) {
        dismissed += eventId
    }
}

private object NoFamily : FamilyMemberProvider {
    override val myId = "me"
    override val members = flowOf(emptyList<FamilyMember>())
    override suspend fun refresh(): Any? = null
}

private class Events(var list: List<FamilyEvent>) : EventsBackend {
    override suspend fun upcoming(after: LocalDate) = list
    override suspend fun past(before: LocalDate, limit: Int, offset: Int) = emptyList<FamilyEvent>()
    override suspend fun event(id: Long, on: LocalDate) = list.first { it.id == id }
    override suspend fun create(draft: EventDraft) = error("not used")
    override suspend fun update(original: FamilyEvent, draft: EventDraft) = error("not used")
    override suspend fun delete(id: Long) = error("not used")
}

/** The planning both systems share, and what iOS needs from it: it shows a reminder without telling the app. */
class ReminderPlannerTest {
    private val trip = FamilyEvent(1, "School trip", LocalDate(2026, 11, 20))
    private val dentist = FamilyEvent(2, "Dentist", LocalDate(2026, 11, 16), startTime = LocalTime(0, 30))

    private var now = LocalDateTime(2026, 11, 15, 12, 0)
    private val store = ReminderStore(MemoryPrefs())
    private val backend = Events(listOf(trip, dentist))
    private val repository = EventsRepository(backend, todayProvider = { now.date })

    private fun planner(alerts: ReminderAlerts) =
        ReminderPlanner(repository, NoFamily, store, alerts, locale = { Locale("en") }, now = { now })

    @Test
    fun plansOnlyOnceTheListIsKnownAndFollowsChoices() = runTest {
        val alerts = RecordingAlerts()
        val following = launch { planner(alerts).follow() }
        runCurrent()
        assertTrue(alerts.planned.isEmpty())

        repository.refreshUpcoming()
        runCurrent()
        // An hour before 00:30 is the evening before.
        assertEquals(
            mapOf(1L to "2026-11-19T19:00", 2L to "2026-11-15T23:30"),
            alerts.planned.associate { it.eventId to it.trigger },
        )

        store.setChoice(1, ReminderChoice.Off)
        runCurrent()
        assertEquals(listOf(2L), alerts.planned.map { it.eventId })
        following.cancel()
    }

    @Test
    fun theSoonestRemindersFitTheLimit() = runTest {
        val alerts = RecordingAlerts(limit = 1)
        planner(alerts).replan(listOf(trip, dentist))
        assertEquals(listOf(2L), alerts.planned.map { it.eventId })
        assertEquals(alerts.planned, store.plan)
    }

    @Test
    fun aReminderTheSystemShowedByItselfDoesNotComeAgain() = runTest {
        val alerts = RecordingAlerts(showsWithoutApp = true)
        val planner = planner(alerts)
        planner.replan(listOf(trip))
        now = LocalDateTime(2026, 11, 19, 20, 0)
        planner.replan(listOf(trip))
        assertTrue(alerts.planned.isEmpty())

        // Another choice is a new reminder.
        store.setChoice(1, ReminderChoice.Preset(ReminderPreset.ON_THE_DAY))
        planner.replan(listOf(trip))
        assertEquals("2026-11-20T09:00", alerts.planned.single().trigger)
    }

    @Test
    fun aMissedAlarmStillComesWhereTheAppShowsItItself() = runTest {
        val alerts = RecordingAlerts()
        val planner = planner(alerts)
        planner.replan(listOf(trip))
        now = LocalDateTime(2026, 11, 19, 20, 0)
        planner.replan(listOf(trip))
        assertEquals("2026-11-19T19:00", alerts.planned.single().trigger)
    }

    @Test
    fun aDeletedEventLosesItsReminderAndItsChoice() = runTest {
        val alerts = RecordingAlerts()
        val planner = planner(alerts)
        store.setChoice(1, ReminderChoice.Preset(ReminderPreset.WEEK))
        store.setChoice(2, ReminderChoice.Preset(ReminderPreset.MINUTES_15))
        planner.replan(listOf(trip, dentist))
        planner.replan(listOf(trip))
        assertEquals(listOf(2L), alerts.dismissed)
        assertEquals(setOf(1L), store.choices.value.keys)
    }

    @Test
    fun signingOutForgetsTheEventsAndKeepsTheDefaults() {
        val prefs = MemoryPrefs()
        ReminderStore(prefs).apply {
            setDefault(ReminderKind.BIRTHDAY, null)
            setChoice(1, ReminderChoice.Off)
            markDelivered("1@2026-11-20@2026-11-19T19:00")
            plan = listOf(PlannedReminder(1, "2026-11-20", "2026-11-19T19:00", "School trip", "Tomorrow"))
            forgetEvents()
        }
        val again = ReminderStore(prefs)
        assertEquals(ReminderDefaults(birthday = null), again.defaults.value)
        assertTrue(again.choices.value.isEmpty() && again.delivered.isEmpty() && again.plan.isEmpty())
    }
}
