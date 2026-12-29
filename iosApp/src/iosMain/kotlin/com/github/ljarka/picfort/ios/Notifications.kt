package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.ui.events.reminders.eventOfReminder
import com.github.ljarka.picfort.ui.shopping.reminders.SNOOZE_ACTION
import com.github.ljarka.picfort.ui.shopping.reminders.listOfReminder
import com.github.ljarka.picfort.ui.shopping.reminders.shoppingReminderCategory
import com.github.ljarka.picfort.ui.shopping.reminders.snoozeShoppingReminder
import kotlinx.coroutines.flow.MutableStateFlow
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject

/** What a tapped reminder is about. */
internal sealed interface Reminded {
    data class Event(val id: Long) : Reminded

    data class ShoppingList(val id: Long) : Reminded
}

/** The last reminder tapped, until the app can open it. */
internal val tappedReminder = MutableStateFlow<Reminded?>(null)

/** iOS keeps only a weak reference to its delegate; this one lives as long as the app. */
private val notifications = Notifications()

/** Swift calls it before the app finishes launching: later, iOS drops the tap that started the app. */
fun listenToNotifications() {
    val center = UNUserNotificationCenter.currentNotificationCenter()
    center.delegate = notifications
    center.setNotificationCategories(setOf(shoppingReminderCategory()))
}

private class Notifications :
    NSObject(),
    UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        didReceiveNotificationResponse: UNNotificationResponse,
        withCompletionHandler: () -> Unit,
    ) {
        val notification = didReceiveNotificationResponse.notification
        if (didReceiveNotificationResponse.actionIdentifier == SNOOZE_ACTION) {
            snoozeShoppingReminder(notification, done = withCompletionHandler)
            return
        }
        val id = notification.request.identifier
        val tapped = eventOfReminder(id)?.let(Reminded::Event) ?: listOfReminder(id)?.let(Reminded::ShoppingList)
        if (tapped != null) tappedReminder.value = tapped
        withCompletionHandler()
    }

    /** A reminder also shows while Picfort is on the screen, as on Android. */
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
    ) = withCompletionHandler(
        UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or
            UNNotificationPresentationOptionSound,
    )
}
