package com.github.ljarka.picfort.backup.share

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.github.ljarka.picfort.backup.shareUploadFinishedNotification
import com.github.ljarka.picfort.backup.shareUploadForegroundInfo
import com.github.ljarka.picfort.backup.showQuotaExceededNotification
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.io.IOException
import retrofit2.HttpException

private const val KEY_DIR = "dir"
private const val MAX_ATTEMPTS = 6
private const val DIDNT_FINISH = "Upload didn't finish"
const val SHARE_UPLOAD_TAG = "share-upload"

/** How a run ends: a notification (none while it retries, or when the quota has its own). */
private data class ShareEnding(
    val title: String?,
    val text: String?,
    val success: Boolean = true,
    val retry: Boolean = false,
)

/** Uploads one shared batch (T-119); keeps the copies until it ends, so retries can resend them. */
@HiltWorker
class ShareUploadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val files: SharedFiles,
    private val uploader: ShareUploader,
) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = shareUploadForegroundInfo(applicationContext, 0, 0)

    override suspend fun doWork(): Result {
        val dir = inputData.getString(KEY_DIR)?.let(::File) ?: return Result.failure()
        val batch = files.read(dir) ?: return Result.failure().also { files.delete(dir) }
        // Network trouble: try again later, up to MAX_ATTEMPTS, keeping the copies meanwhile.
        val canRetry = runAttemptCount + 1 < MAX_ATTEMPTS
        val ending: ShareEnding = try {
            when (val o = uploader.upload(batch) { done, total -> foreground(done, total) }) {
                is ShareOutcome.Done -> ShareEnding("Uploaded to Picfort", shareSummary(o))

                ShareOutcome.NotLoggedIn -> ShareEnding(DIDNT_FINISH, "Log in to Picfort", success = false)

                is ShareOutcome.QuotaExceeded -> {
                    showQuotaExceededNotification(applicationContext)
                    ShareEnding(null, null, success = false)
                }
            }
        } catch (e: IOException) {
            Log.w("ShareUploadWorker", "Upload interrupted", e)
            ShareEnding(DIDNT_FINISH, "No connection to the server", success = false, retry = canRetry)
        } catch (e: HttpException) {
            Log.w("ShareUploadWorker", "Upload failed", e)
            val retry = e.code() >= 500 && canRetry
            ShareEnding(DIDNT_FINISH, "Server error (HTTP ${e.code()})", success = false, retry = retry)
        }
        if (ending.retry) return Result.retry()
        files.delete(dir)
        if (ending.title != null && ending.text != null) {
            shareUploadFinishedNotification(applicationContext, ending.title, ending.text)
        }
        return if (ending.success) Result.success() else Result.failure()
    }

    private suspend fun foreground(done: Int, total: Int) {
        try {
            setForeground(shareUploadForegroundInfo(applicationContext, done, total))
        } catch (e: IllegalStateException) {
            if (done == 0) Log.i("ShareUploadWorker", "Can't run in the foreground now: ${e.message}")
        }
    }

    companion object {
        fun enqueue(context: Context, dir: File) {
            val request = OneTimeWorkRequestBuilder<ShareUploadWorker>()
                .setInputData(workDataOf(KEY_DIR to dir.absolutePath))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(SHARE_UPLOAD_TAG)
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}
