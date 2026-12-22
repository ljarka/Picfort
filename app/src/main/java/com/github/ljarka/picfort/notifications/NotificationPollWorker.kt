package com.github.ljarka.picfort.notifications

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.github.ljarka.picfort.core.model.NotificationChecker
import com.github.ljarka.picfort.core.model.NotificationPollTrigger
import dagger.Binds
import dagger.Module
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

private const val WORK_NAME = "notification-poll"
private const val TAG = "NotificationPoll"

/** Old per-feature periodic jobs replaced by [WORK_NAME] so all checks share one JobScheduler session. */
private val LEGACY_WORK_NAMES = listOf("wall-reactions-notify", "school-journal-notify")

internal suspend fun runNotificationCheckers(
    checkers: Collection<NotificationChecker>,
    onError: (id: String, error: Throwable) -> Unit = { id, error ->
        Log.w(TAG, "Notification check '$id' failed: ${error.message}")
    },
) {
    for (checker in checkers.sortedBy { it.runsLast }) {
        if (!checker.isEnabled()) continue
        try {
            checker.check()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(checker.id, e)
        }
    }
}

/**
 * Single 15-minute WorkManager job that runs every enabled [NotificationChecker] in one
 * JobScheduler session, avoiding separate sessions burning Android's App Standby quota.
 */
@HiltWorker
class NotificationPollWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val checkers: Set<@JvmSuppressWildcards NotificationChecker>,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runNotificationCheckers(checkers)
        return Result.success()
    }
}

/** Enqueues or cancels [WORK_NAME] based on whether any [NotificationChecker] is enabled. */
@Singleton
class NotificationPollScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val checkers: Set<@JvmSuppressWildcards NotificationChecker>,
) : NotificationPollTrigger {
    fun start() = refresh()

    override fun refresh() {
        val work = WorkManager.getInstance(context)
        LEGACY_WORK_NAMES.forEach { work.cancelUniqueWork(it) }
        if (checkers.any { it.isEnabled() }) {
            work.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NotificationPollWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        } else {
            work.cancelUniqueWork(WORK_NAME)
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface NotificationPollModule {
    @Multibinds
    fun notificationCheckers(): Set<NotificationChecker>

    @Binds
    fun notificationPollTrigger(impl: NotificationPollScheduler): NotificationPollTrigger
}
