package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.ui.events.reminders.eventOfReminder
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

/** The event of a tapped reminder, until the app can open it. */
internal val remindedEvent = MutableStateFlow<Long?>(null)

/** iOS keeps only a weak reference to its delegate; this one lives as long as the app. */
private val notifications = Notifications()

/** Swift calls it before the app finishes launching: later, iOS drops the tap that started the app. */
fun listenToNotifications() {
    UNUserNotificationCenter.currentNotificationCenter().delegate = notifications
}

private class Notifications :
    NSObject(),
    UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        didReceiveNotificationResponse: UNNotificationResponse,
        withCompletionHandler: () -> Unit,
    ) {
        eventOfReminder(didReceiveNotificationResponse.notification.request.identifier)?.let {
            remindedEvent.value = it
        }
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
