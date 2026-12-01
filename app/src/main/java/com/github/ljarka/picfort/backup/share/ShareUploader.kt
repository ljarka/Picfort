package com.github.ljarka.picfort.backup.share

import android.util.Log
import com.github.ljarka.picfort.backup.BackupRoute
import com.github.ljarka.picfort.backup.BackupService
import com.github.ljarka.picfort.backup.BackupSettingsStore
import com.github.ljarka.picfort.backup.BulkUploadCheckItem
import com.github.ljarka.picfort.backup.BulkUploadCheckRequest
import com.github.ljarka.picfort.backup.LocalMedia
import com.github.ljarka.picfort.backup.isQuotaExceeded
import com.github.ljarka.picfort.backup.sha1Hex
import com.github.ljarka.picfort.backup.uploadFields
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.ServerUrlStore
import com.github.ljarka.picfort.ui.timeline.TimelineRepository
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException

private const val TAG = "ShareUploader"
private const val BATCH = 50

sealed interface ShareOutcome {
    data class Done(val uploaded: Int, val alreadyInImmich: Int, val refused: Int, val inTrash: Int = 0) :
        ShareOutcome
    data object NotLoggedIn : ShareOutcome
    data class QuotaExceeded(val uploaded: Int) : ShareOutcome
}

/** The line under "Uploaded to Picfort" when the shared files are done. */
fun shareSummary(o: ShareOutcome.Done): String = buildList {
    if (o.uploaded > 0 || (o.alreadyInImmich == 0 && o.refused == 0 && o.inTrash == 0)) add("Uploaded ${o.uploaded}")
    if (o.alreadyInImmich > 0) add("${o.alreadyInImmich} already in Immich")
    if (o.inTrash > 0) add("${o.inTrash} in Immich's trash: restore from Trash")
    if (o.refused > 0) add("${o.refused} not accepted by the server")
}.joinToString(" · ")

private class QuotaExceeded : Exception()

/**
 * Uploads a [ShareBatch] to Immich like the backup does: SHA-1 → bulk-upload-check → upload the
 * rest. Files Immich already has are skipped, so a retried batch doesn't make duplicates.
 * Network errors propagate (the worker retries).
 */
class ShareUploader @Inject constructor(
    private val service: Provider<BackupService>,
    private val route: BackupRoute,
    private val settings: BackupSettingsStore,
    private val accessTokenStore: AccessTokenStore,
    private val serverUrlStore: ServerUrlStore,
    private val timelineRepository: Provider<TimelineRepository>,
) {
    suspend fun upload(batch: ShareBatch, onProgress: suspend (done: Int, total: Int) -> Unit): ShareOutcome {
        if (!accessTokenStore.hasData() || !serverUrlStore.hasData()) return ShareOutcome.NotLoggedIn
        val files = batch.files.filter { File(it.path).isFile }
        val api = route.reachableHome()?.let(route::service) ?: service.get()
        val serverMajor = api.version().major
        var uploaded = 0
        var already = 0
        var inTrash = 0
        var refused = batch.files.size - files.size
        var done = 0
        onProgress(0, files.size)
        try {
            for (chunk in files.chunked(BATCH)) {
                val checksums = withContext(Dispatchers.IO) {
                    chunk.associate { it.path to File(it.path).inputStream().use(::sha1Hex) }
                }
                val results = api.bulkUploadCheck(
                    BulkUploadCheckRequest(chunk.map { BulkUploadCheckItem(it.path, checksums.getValue(it.path)) }),
                ).results.associateBy { it.id }
                for (file in chunk) {
                    coroutineContext.ensureActive()
                    val check = results[file.path]
                    when {
                        check?.action == "reject" && check.assetId != null && check.isTrashed -> inTrash++
                        check?.action == "reject" && check.assetId != null -> already++
                        check?.action == "reject" -> refused++
                        upload(api, file, checksums.getValue(file.path), serverMajor) -> uploaded++
                        else -> refused++
                    }
                    onProgress(++done, files.size)
                }
            }
        } catch (e: QuotaExceeded) {
            if (uploaded > 0) refreshTimeline()
            return ShareOutcome.QuotaExceeded(uploaded)
        }
        if (uploaded > 0) refreshTimeline()
        return ShareOutcome.Done(uploaded, already, refused, inTrash)
    }

    /** True when Immich took the file; false when it refused it for good. */
    private suspend fun upload(api: BackupService, file: SharedFile, checksum: String, serverMajor: Int): Boolean {
        val media = LocalMedia(
            id = 0,
            fileName = file.name,
            mimeType = file.mimeType,
            size = file.size,
            dateTaken = file.takenAt,
            dateModified = file.modifiedAt,
            isVideo = file.mimeType.startsWith("video/"),
            durationMs = null, // Immich reads it from the file
        )
        val fields = uploadFields(media, serverMajor, settings.deviceId)
            .mapValues { (_, v) -> v.toRequestBody(MultipartBody.FORM) }
        val body = File(file.path).asRequestBody(file.mimeType.toMediaTypeOrNull())
        val part = MultipartBody.Part.createFormData("assetData", file.name, body)
        return try {
            api.upload(checksum, fields, part)
            true
        } catch (e: HttpException) {
            if (isQuotaExceeded(e.response()?.errorBody()?.string())) throw QuotaExceeded()
            if (e.code() in listOf(400, 413, 415, 422)) {
                Log.w(TAG, "Immich refused ${file.name}: HTTP ${e.code()}")
                false
            } else {
                throw e
            }
        }
    }

    private suspend fun refreshTimeline() {
        try {
            timelineRepository.get().refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Timeline reload after share upload failed", e)
        }
    }
}
