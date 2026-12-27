package com.github.ljarka.picfort.ui.shopping.reminders

import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.ui.notifications.NotificationPermission
import com.github.ljarka.picfort.ui.shopping.ShoppingListViewModel
import com.github.ljarka.picfort.ui.shopping.ShoppingRepository
import com.github.ljarka.picfort.ui.shopping.today
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime

/** One shared list plus this iPhone's reminder for it: what `ShoppingListHiltViewModel` is on Android. */
internal class ReminderListViewModel(
    private val repository: ShoppingRepository,
    family: FamilyMemberProvider,
    listId: Long,
    private val reminders: PlannedListReminders,
) : ShoppingListViewModel(repository, family, listId) {
    /** Null also once it went off: iOS shows it without telling the app. */
    val reminderAt: Flow<LocalDateTime?> = shoppingReminders.map { all ->
        all[listId]?.at?.takeIf { it > Clock.System.now().toEpochMilliseconds() }?.toLocalDateTime()
    }

    fun setReminder(at: LocalDateTime) {
        val list = repository.lists.value[listId] ?: return
        reminders.set(list, at.toEpochMillis())
        showMessage("You'll be reminded ${reminderLabel(at, today()).replaceFirstChar { it.lowercase() }}")
        viewModelScope.launch {
            // iOS refused the plan made before the yes.
            if (NotificationPermission.ask()) reminders.set(list, at.toEpochMillis())
            if (NotificationPermission.isDenied()) {
                showMessage("Notifications are off for Picfort: the reminder won't show")
            }
        }
    }

    fun removeReminder() {
        reminders.cancel(listId)
        showMessage("Reminder removed")
    }
}
