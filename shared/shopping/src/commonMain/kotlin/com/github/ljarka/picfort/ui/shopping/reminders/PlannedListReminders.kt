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
    /** Lists seen so far, so canceling or expiring a reminder can promote a waiting one at once. */
    private var knownLists: Map<Long, ShoppingList> = emptyMap()

    fun set(list: ShoppingList, at: Long) {
        knownLists = knownLists + (list.id to list)
        alerts.dismiss(list.id)
        store.put(ShoppingReminder(list.id, list.title, at))
        plan(knownLists)
    }

    /** Removes the reminder; one already shown stays. Promotes a waiting reminder if a slot opened. */
    fun cancel(listId: Long) {
        store.remove(listId)
        alerts.unplan(listId)
        plan(knownLists)
    }

    /** Drops reminders whose time has passed, even offline, and promotes waiting ones if slots opened. */
    fun pruneExpired() {
        val (ahead, past) = store.reminders.value.values.partition { it.at > now() }
        if (past.isEmpty()) return
        past.forEach { alerts.unplan(it.listId) }
        store.replace(ahead.associateBy { it.listId })
        if (ahead.isNotEmpty()) plan(knownLists)
    }

    /**
     * Records a snoozed reminder (whose notification text is already written) and unplans anything pushed
     * past [limit]. Returns true when this reminder fits within [limit] and should be scheduled now.
     */
    fun snooze(listId: Long, title: String, at: Long): Boolean {
        store.put(ShoppingReminder(listId, title, at))
        val (ahead, past) = store.reminders.value.values.partition { it.at > now() }
        if (past.isNotEmpty()) {
            past.forEach { alerts.unplan(it.listId) }
            store.replace(ahead.associateBy { it.listId })
        }
        val soonest = ahead
            .filter { it.listId == listId || reminderText(knownLists[it.listId]) != null }
            .sortedWith(compareBy<ShoppingReminder> { it.at }.thenBy { it.listId })
            .take(limit)
            .mapTo(HashSet()) { it.listId }
        ahead.filter { it.listId !in soonest }.forEach { alerts.unplan(it.listId) }
        return listId in soonest
    }

    /** The lists the phone knows changed, by anyone. */
    fun onListsChanged(before: Map<Long, ShoppingList>, after: Map<Long, ShoppingList>) {
        knownLists = (knownLists - (before.keys - after.keys)) + after
        drop(goneLists(store.reminders.value.keys, before, after))
        finishedLists(before, after).forEach(alerts::dismiss)
        plan(knownLists)
    }

    /** [active] is all the server has: a list that isn't there was deleted or archived while the app was closed. */
    fun onListsLoaded(active: Map<Long, ShoppingList>) {
        knownLists = active
        drop(store.reminders.value.keys.filter { active[it]?.archived != false })
        plan(active)
    }

    fun forget() {
        knownLists = emptyMap()
        store.reminders.value.keys.forEach {
            alerts.unplan(it)
            alerts.dismiss(it)
        }
        store.replace(emptyMap())
    }

    private fun drop(gone: Collection<Long>) = gone.forEach {
        store.remove(it)
        alerts.unplan(it)
        alerts.dismiss(it)
    }

    /** A list the phone doesn't know keeps the text it has. With nothing left to buy there is nothing to remind of. */
    private fun plan(lists: Map<Long, ShoppingList>) {
        val (ahead, past) = store.reminders.value.values.partition { it.at > now() }
        if (past.isNotEmpty()) {
            past.forEach { alerts.unplan(it.listId) }
            store.replace(ahead.associateBy { it.listId })
        }
        val soonest = ahead
            .filter { reminderText(lists[it.listId]) != null }
            .sortedWith(compareBy<ShoppingReminder> { it.at }.thenBy { it.listId })
            .take(limit)
            .mapTo(HashSet()) { it.listId }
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
