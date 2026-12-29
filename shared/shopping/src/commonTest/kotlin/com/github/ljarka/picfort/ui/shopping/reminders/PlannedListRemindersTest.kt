package com.github.ljarka.picfort.ui.shopping.reminders

import com.github.ljarka.picfort.core.model.ShoppingItem
import com.github.ljarka.picfort.core.model.ShoppingList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class RecordingAlerts : ListReminderAlerts {
    val planned = mutableMapOf<Long, String>()
    val dismissed = mutableListOf<Long>()

    override fun plan(reminder: ShoppingReminder, text: String) {
        planned[reminder.listId] = "${reminder.title}, $text"
    }

    override fun unplan(listId: Long) {
        planned -= listId
    }

    override fun dismiss(listId: Long) {
        dismissed += listId
    }
}

/** Reminders whose text is written ahead, as iOS needs them. */
class PlannedListRemindersTest {
    private var saved: String? = null
    private var now = 1_000L
    private val store = ShoppingReminderStore(load = { saved }, save = { saved = it })
    private val alerts = RecordingAlerts()
    private val reminders = PlannedListReminders(store, alerts, limit = 2, now = { now })

    private fun list(id: Long, vararg items: Pair<String, Boolean>, archived: Boolean = false) = ShoppingList(
        id = id,
        title = "List $id",
        archived = archived,
        items = items.mapIndexed { i, (text, checked) -> ShoppingItem(i + 1L, text, checked, position = i.toDouble()) },
    )

    private fun lists(vararg lists: ShoppingList) = lists.associateBy { it.id }

    @Test
    fun theTextFollowsTheList() {
        val milk = list(1, "Milk" to false, "Eggs" to false)
        reminders.set(milk, at = 5_000)
        assertEquals("List 1, 2 items left to buy: Milk, Eggs", alerts.planned[1])

        val oneLeft = list(1, "Milk" to true, "Eggs" to false)
        reminders.onListsChanged(lists(milk), lists(oneLeft))
        assertEquals("List 1, 1 item left to buy: Eggs", alerts.planned[1])

        val done = list(1, "Milk" to true, "Eggs" to true)
        alerts.dismissed.clear()
        reminders.onListsChanged(lists(oneLeft), lists(done))
        assertTrue(alerts.planned.isEmpty())
        assertEquals(listOf(1L), alerts.dismissed)

        // Something new to buy brings the reminder back.
        reminders.onListsChanged(lists(done), lists(milk))
        assertEquals("List 1, 2 items left to buy: Milk, Eggs", alerts.planned[1])
    }

    @Test
    fun aListNotLoadedYetKeepsItsReminder() {
        val milk = list(1, "Milk" to false)
        reminders.set(milk, at = 5_000)
        reminders.onListsChanged(emptyMap(), lists(list(2, "Bread" to false)))
        assertEquals("List 1, 1 item left to buy: Milk", alerts.planned[1])
    }

    @Test
    fun aListDeletedOrArchivedWhileTheAppWasClosedLosesIt() {
        reminders.set(list(1, "Milk" to false), at = 5_000)
        reminders.set(list(2, "Bread" to false), at = 5_000)
        reminders.onListsLoaded(lists(list(2, "Bread" to false, archived = true)))
        assertTrue(alerts.planned.isEmpty())
        assertTrue(store.reminders.value.isEmpty())
    }

    @Test
    fun oneThatWentOffIsUsedUp() {
        val milk = list(1, "Milk" to false)
        reminders.set(milk, at = 5_000)
        now = 6_000
        reminders.onListsLoaded(lists(milk))
        assertTrue(store.reminders.value.isEmpty())
    }

    @Test
    fun theSoonestFitTheLimitAndTheOthersWait() {
        val all = (1L..3L).map { list(it, "Milk" to false) }
        all.forEach { reminders.set(it, at = 10_000 - it.id * 1_000) }
        reminders.onListsLoaded(all.associateBy { it.id })
        assertEquals(setOf(2L, 3L), alerts.planned.keys)
        assertEquals(setOf(1L, 2L, 3L), store.reminders.value.keys)

        reminders.cancel(3)
        reminders.onListsLoaded(all.associateBy { it.id })
        assertEquals(setOf(1L, 2L), alerts.planned.keys)
    }

    @Test
    fun signingOutLeavesNothing() {
        reminders.set(list(1, "Milk" to false), at = 5_000)
        reminders.forget()
        assertTrue(alerts.planned.isEmpty())
        assertTrue(store.read().isEmpty())
    }
}
