package com.github.ljarka.picfort.ui.shopping.reminders

import com.github.ljarka.picfort.core.model.ShoppingList
import kotlin.time.Clock

/** What a system does with a reminder it shows by itself, without starting the app. */
interface ListReminderAlerts {
    /** Plans the reminder, instead of the one planned for this list so far. */
    fun plan(reminder: ShoppingReminder, text: String)
    fun unplan(listId: Long)

    /** Takes away a reminder already shown. */
    fun dismiss(listId: Long)
}

/**
 * The iPhone's shopping reminders (T-173, ADR 0030). Android reads the list when a reminder goes off; iOS shows it
 * without asking, so its text is written ahead and again each time the list changes.
 */
class PlannedListReminders(
    private val store: ShoppingReminderStore,
    private val alerts: ListReminderAlerts,
    /** The most reminders to plan; the soonest ones. */
    private val limit: Int,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    fun set(list: ShoppingList, at: Long) {
        alerts.dismiss(list.id)
        store.put(ShoppingReminder(list.id, list.title, at))
        plan(mapOf(list.id to list))
    }

    /** Removes the reminder; one already shown stays. */
    fun cancel(listId: Long) {
        store.remove(listId)
        alerts.unplan(listId)
    }

    /** The lists the phone knows changed, by anyone. */
    fun onListsChanged(before: Map<Long, ShoppingList>, after: Map<Long, ShoppingList>) {
        drop(goneLists(store.reminders.value.keys, before, after))
        finishedLists(before, after).forEach(alerts::dismiss)
        plan(after)
    }

    /** [active] is all the server has: a list that isn't there was deleted or archived while the app was closed. */
    fun onListsLoaded(active: Map<Long, ShoppingList>) {
        drop(store.reminders.value.keys.filter { active[it]?.archived != false })
        plan(active)
    }

    fun forget() {
        store.reminders.value.keys.forEach {
            alerts.unplan(it)
            alerts.dismiss(it)
        }
        store.replace(emptyMap())
    }

    private fun drop(gone: Collection<Long>) = gone.forEach {
        cancel(it)
        alerts.dismiss(it)
    }

    /** A list the phone doesn't know keeps the text it has. With nothing left to buy there is nothing to remind of. */
    private fun plan(lists: Map<Long, ShoppingList>) {
        val (ahead, past) = store.reminders.value.values.partition { it.at > now() }
        if (past.isNotEmpty()) store.replace(ahead.associateBy { it.listId })
        val soonest = ahead.sortedBy { it.at }.take(limit).mapTo(HashSet()) { it.listId }
        for (reminder in ahead) {
            val list = lists[reminder.listId]
            val text = reminderText(list)
            when {
                reminder.listId !in soonest || text == null -> alerts.unplan(reminder.listId)
                list != null -> alerts.plan(reminder.copy(title = list.title), text)
            }
        }
    }
}
