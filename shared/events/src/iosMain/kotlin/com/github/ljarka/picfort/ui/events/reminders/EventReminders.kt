package com.github.ljarka.picfort.ui.events.reminders

import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.ui.notifications.NotificationPermission
import com.github.ljarka.picfort.ui.events.EventsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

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
        // In the tab's scope: after signing out no late answer is planned or saved.
        scope.launch {
            repository.refreshUpcoming()
            replan()
        }.join()
    }

    /** iOS asks only the first time; later this does nothing. */
    suspend fun askToNotify() {
        if (NotificationPermission.ask()) replan()
    }

    /** Re-plans with the loaded events once notifications are allowed. */
    suspend fun replan() {
        if (repository.upcomingLoaded.value) planner.replan(repository.upcoming.value)
    }
}
