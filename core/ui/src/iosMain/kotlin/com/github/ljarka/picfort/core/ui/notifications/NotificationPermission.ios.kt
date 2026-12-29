package com.github.ljarka.picfort.core.ui.notifications

import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenNotificationSettingsURLString
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatus
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNUserNotificationCenter

/** May Picfort show notifications (ADR 0030)? iOS asks once; after a no only its Settings can change it. */
object NotificationPermission {
    /** Asks if iOS hasn't yet. True when this question was just answered with a yes. */
    suspend fun ask(): Boolean {
        if (status() != UNAuthorizationStatusNotDetermined) return false
        return suspendCancellableCoroutine { waiting ->
            UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
                UNAuthorizationOptionAlert or UNAuthorizationOptionSound,
            ) { granted, _ -> waiting.resume(granted) }
        }
    }

    /** True after a no, in the question or in the iPhone's Settings. */
    suspend fun isDenied(): Boolean = status() == UNAuthorizationStatusDenied

    fun openSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenNotificationSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
    }

    private suspend fun status(): UNAuthorizationStatus = suspendCancellableCoroutine { waiting ->
        UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler {
            waiting.resume(it?.authorizationStatus ?: UNAuthorizationStatusNotDetermined)
        }
    }
}
