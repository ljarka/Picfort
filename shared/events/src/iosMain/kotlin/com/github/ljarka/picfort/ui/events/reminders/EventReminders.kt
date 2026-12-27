package com.github.ljarka.picfort.ui.events.reminders

import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.ui.events.EventsRepository
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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

/** Event reminders of someone signed in (ADR 0030): what `ReminderScheduler` is on Android. */
internal class EventReminders(private val repository: EventsRepository, family: FamilyMemberProvider) {
    val store = ReminderStore(IosReminderPrefs())
    private val alerts = IosReminderAlerts()
    private val planner = ReminderPlanner(repository, family, store, alerts)

    // The main thread, so that nothing is planned any more once [stop] returns.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start() {
        scope.launch { planner.follow() }
    }

    fun stop() = scope.cancel()

    /** After signing out: that server's reminders neither come nor stay in the notification center. */
    fun forget() {
        stop()
        alerts.clear()
        store.forgetEvents()
    }

    /**
     * Each time the app opens, on any tab: others may have added events, and iOS drops what is planned while
     * notifications are off.
     */
    suspend fun refresh() {
        repository.refreshUpcoming()
        replan()
    }

    /** iOS asks only the first time; later this does nothing. */
    suspend fun askToNotify() {
        if (authorization() != UNAuthorizationStatusNotDetermined) return
        if (ask()) replan()
    }

    /** False after a no, in the question or in the iPhone's Settings. */
    suspend fun canNotify(): Boolean = authorization() != UNAuthorizationStatusDenied

    fun openNotificationSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenNotificationSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
    }

    private suspend fun replan() {
        if (repository.upcomingLoaded.value) planner.replan(repository.upcoming.value)
    }

    private suspend fun authorization(): UNAuthorizationStatus = suspendCancellableCoroutine { waiting ->
        UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler {
            waiting.resume(it?.authorizationStatus ?: UNAuthorizationStatusNotDetermined)
        }
    }

    private suspend fun ask(): Boolean = suspendCancellableCoroutine { waiting ->
        UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
            UNAuthorizationOptionAlert or UNAuthorizationOptionSound,
        ) { granted, _ -> waiting.resume(granted) }
    }
}
