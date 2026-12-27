package com.github.ljarka.picfort.ui.events.reminders

import android.content.Context
import androidx.compose.ui.text.intl.Locale
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.ui.events.EventsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val PERIODIC = "event-reminders"

/**
 * Runs the shared [ReminderPlanner] with this phone's alarms (T-039), and every 6 hours in the background
 * ([EventRemindersWorker]), so new events from others get their reminder without opening the app.
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    repository: EventsRepository,
    family: FamilyMemberProvider,
    store: ReminderStore,
) {
    private val alarms = ReminderAlarms(context)
    private val planner =
        ReminderPlanner(repository, family, store, alarms, locale = { Locale(java.util.Locale.getDefault()) })
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** Called once from `Application.onCreate`. */
    fun start() {
        if (started) return
        started = true
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<EventRemindersWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
        scope.launch { planner.follow() }
    }

    /** Re-plans from [events]; the background worker calls it directly after its refresh. */
    suspend fun reschedule(events: List<FamilyEvent>) = planner.replan(events)

    fun exactAllowed(): Boolean = alarms.exactAllowed()
}

/** Every 6 hours: fetch upcoming events and re-plan the reminders. */
@HiltWorker
class EventRemindersWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: EventsRepository,
    private val family: FamilyMemberProvider,
    private val scheduler: ReminderScheduler,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { family.refresh() }
        repository.refreshUpcoming()
        if (repository.upcomingLoaded.value) scheduler.reschedule(repository.upcoming.value)
        return Result.success()
    }
}
