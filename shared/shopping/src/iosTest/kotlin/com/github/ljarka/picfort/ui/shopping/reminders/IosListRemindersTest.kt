package com.github.ljarka.picfort.ui.shopping.reminders

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import platform.UserNotifications.UNNotificationAction

class IosListRemindersTest {
    @Test
    fun `a tapped reminder leads to its list`() {
        assertEquals(42L, listOfReminder(listReminderId(42)))
        assertNull(listOfReminder("event-reminder-42"))
        assertNull(listOfReminder("shopping-reminder-"))
    }

    @Test
    fun `a reminder can be snoozed`() {
        val action = shoppingReminderCategory().actions.single() as UNNotificationAction
        assertEquals(SNOOZE_ACTION, action.identifier)
        assertEquals("Snooze 1h", action.title)
    }
}
