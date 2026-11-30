package com.github.ljarka.picfort.crash

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val PERIODIC_WORK_NAME = "crash-upload-periodic"
private const val STARTUP_WORK_NAME = "crash-upload-startup"

@HiltWorker
class CrashUploadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val uploader: CrashUploader,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        uploader.uploadPending()
        return Result.success()
    }
}

@Singleton
class CrashUploadScheduler @Inject constructor(@ApplicationContext context: Context) {
    private val workManager = WorkManager.getInstance(context)

    fun start() {
        val connected = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val startup = OneTimeWorkRequestBuilder<CrashUploadWorker>()
            .setConstraints(connected)
            .build()
        workManager.enqueueUniqueWork(STARTUP_WORK_NAME, ExistingWorkPolicy.REPLACE, startup)

        val periodic = PeriodicWorkRequestBuilder<CrashUploadWorker>(6, TimeUnit.HOURS)
            .setConstraints(connected)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, periodic)
    }
}
