package com.github.ljarka.picfort.ui.events.reminders

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.datetime.LocalDateTime
import platform.Foundation.NSUserDefaults
import platform.UserNotifications.UNCalendarNotificationTrigger

class IosReminderAlertsTest {
    @Test
    fun `a planned time is a clock time without a zone`() {
        val at = clockTime(LocalDateTime(2027, 3, 28, 9, 5))
        assertEquals(listOf(2027L, 3L, 28L, 9L, 5L), listOf(at.year, at.month, at.day, at.hour, at.minute))
        assertNull(at.timeZone)
        assertNotNull(UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(at, repeats = false))
    }

    @Test
    fun `a tapped reminder leads to its event`() {
        assertEquals(42L, eventOfReminder(reminderId(42)))
        assertNull(eventOfReminder("shopping-reminder-42"))
        assertNull(eventOfReminder("event-reminder-"))
    }

    @Test
    fun `choices and defaults outlive the app`() {
        val suite = "reminders-test"
        val settings = NSUserDefaults(suiteName = suite)
        settings.removePersistentDomainForName(suite)
        ReminderStore(IosReminderPrefs(settings)).apply {
            setDefault(ReminderKind.TIMED, ReminderPreset.MINUTES_15)
            setChoice(7, ReminderChoice.Off)
        }
        val again = ReminderStore(IosReminderPrefs(settings))
        assertEquals(ReminderPreset.MINUTES_15, again.defaults.value.timed)
        assertEquals(mapOf<Long, ReminderChoice>(7L to ReminderChoice.Off), again.choices.value)
        settings.removePersistentDomainForName(suite)
    }
}
