package com.github.ljarka.picfort.ui.shopping.reminders

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

const val SNOOZE_MILLIS = 60 * 60 * 1000L

/** One list's reminder on this phone; the title is kept for a notification without any copy of the list. */
@Serializable
data class ShoppingReminder(val listId: Long, val title: String, val at: Long)

/** This phone's shopping reminders, one per list (T-040), kept as text in the phone's preferences. */
class ShoppingReminderStore(private val load: () -> String?, private val save: (String) -> Unit) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(ShoppingReminder.serializer())
    private val _reminders = MutableStateFlow(read())

    /** By list id. */
    val reminders: StateFlow<Map<Long, ShoppingReminder>> = _reminders.asStateFlow()

    fun put(reminder: ShoppingReminder) = replace(_reminders.value + (reminder.listId to reminder))

    fun remove(listId: Long) = replace(_reminders.value - listId)

    fun replace(reminders: Map<Long, ShoppingReminder>) {
        save(json.encodeToString(serializer, reminders.values.toList()))
        _reminders.value = reminders
    }

    /** What is saved, also when another process wrote it. */
    fun read(): Map<Long, ShoppingReminder> = load()
        ?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }
        .orEmpty()
        .associateBy { it.listId }
}
