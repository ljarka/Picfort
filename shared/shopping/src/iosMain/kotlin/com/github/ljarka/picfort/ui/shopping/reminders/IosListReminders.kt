package com.github.ljarka.picfort.ui.shopping.reminders

import kotlin.math.max
import kotlin.time.Clock
import platform.Foundation.NSUserDefaults
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationAction
import platform.UserNotifications.UNNotificationActionOptionNone
import platform.UserNotifications.UNNotificationCategory
import platform.UserNotifications.UNNotificationCategoryOptionNone
import platform.UserNotifications.UNNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private const val ID_PREFIX = "shopping-reminder-"
private const val CATEGORY = "shopping-reminder"
private const val KEY_REMINDERS = "shopping_reminders"

/** iOS holds 64 planned notifications of an app; event reminders take 48 (ADR 0030). */
private const val MAX_PLANNED = 16

const val SNOOZE_ACTION = "snooze"

/** One for the whole app: "Snooze 1h" changes it also when nobody opened Shopping. */
private val store by lazy {
    val settings = NSUserDefaults.standardUserDefaults
    ShoppingReminderStore(
        load = { settings.stringForKey(KEY_REMINDERS) },
        save = { settings.setObject(it, KEY_REMINDERS) },
    )
}

internal val shoppingReminders get() = store.reminders

internal fun plannedListReminders() = PlannedListReminders(store, IosListReminderAlerts, MAX_PLANNED)

/** The list of a tapped reminder; null for any other notification. */
fun listOfReminder(notificationId: String): Long? =
    if (notificationId.startsWith(ID_PREFIX)) notificationId.removePrefix(ID_PREFIX).toLongOrNull() else null

internal fun listReminderId(listId: Long) = "$ID_PREFIX$listId"

/** The button under a shopping reminder. It works without opening the app. */
fun shoppingReminderCategory(): UNNotificationCategory = UNNotificationCategory.categoryWithIdentifier(
    CATEGORY,
    actions = listOf(
        UNNotificationAction.actionWithIdentifier(SNOOZE_ACTION, "Snooze 1h", UNNotificationActionOptionNone),
    ),
    intentIdentifiers = emptyList<String>(),
    options = UNNotificationCategoryOptionNone,
)

/** The same reminder an hour from now; [done] tells iOS that the app may sleep again. */
fun snoozeShoppingReminder(notification: UNNotification, done: () -> Unit) {
    val listId = listOfReminder(notification.request.identifier) ?: return done()
    val content = notification.request.content
    val title = content.title.removePrefix(reminderTitle(""))
    val at = Clock.System.now().toEpochMilliseconds() + SNOOZE_MILLIS
    if (!plannedListReminders().snooze(listId, title, at)) return done()
    UNUserNotificationCenter.currentNotificationCenter()
        .addNotificationRequest(request(listId, content, at)) {
            dispatch_async(dispatch_get_main_queue(), done)
        }
}

private fun request(listId: Long, content: UNNotificationContent, at: Long): UNNotificationRequest {
    // iOS takes only a time ahead.
    val seconds = max(1.0, (at - Clock.System.now().toEpochMilliseconds()) / 1000.0)
    val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(seconds, repeats = false)
    return UNNotificationRequest.requestWithIdentifier(listReminderId(listId), content, trigger)
}

private object IosListReminderAlerts : ListReminderAlerts {
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    override fun plan(reminder: ShoppingReminder, text: String) {
        val content = UNMutableNotificationContent().apply {
            setTitle(reminderTitle(reminder.title))
            setBody(text)
            setSound(UNNotificationSound.defaultSound)
            setCategoryIdentifier(CATEGORY)
        }
        center.addNotificationRequest(request(reminder.listId, content, reminder.at), withCompletionHandler = null)
    }

    override fun unplan(listId: Long) =
        center.removePendingNotificationRequestsWithIdentifiers(listOf(listReminderId(listId)))

    override fun dismiss(listId: Long) =
        center.removeDeliveredNotificationsWithIdentifiers(listOf(listReminderId(listId)))
}
