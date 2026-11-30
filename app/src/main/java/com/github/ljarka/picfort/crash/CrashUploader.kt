package com.github.ljarka.picfort.crash

import android.content.Context
import android.util.Log
import com.github.ljarka.picfort.BuildConfig
import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val TAG = "CrashUploader"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/**
 * Collects Android 11+ ANR/native exit reasons and uploads pending crash files to `POST /crashes`
 * on the family's Picfort server (T-116, ADR 0021). Failures are swallowed so startup is never
 * blocked.
 */
@Singleton
class CrashUploader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val server: PicfortServerClient,
    private val json: Json,
) {
    private val recorder = CrashRecorder(
        crashesDir = CrashRecorder.defaultDir(context),
        appVersion = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
    )

    suspend fun uploadPending() = withContext(Dispatchers.IO) {
        recorder.collectExitReasons(context)
        if (!server.isConfigured) return@withContext

        val files = recorder.pendingFiles().take(MAX_REPORTS_PER_BATCH)
        if (files.isEmpty()) return@withContext

        val validPairs = mutableListOf<Pair<File, CrashReport>>()
        for (file in files) {
            try {
                val report = json.decodeFromString<CrashReport>(file.readText())
                    .fittedTo(MAX_REPORT_BYTES) { json.encodeToString(it).toByteArray().size }
                validPairs.add(file to report)
            } catch (e: Exception) {
                Log.w(TAG, "Dropping unreadable crash file ${file.name}", e)
                file.delete()
            }
        }
        if (validPairs.isEmpty()) return@withContext

        try {
            val payload = json.encodeToString(CrashBatchRequest(validPairs.map { it.second }))
            val url = server.base().newBuilder().addPathSegment("crashes").build()
            val request = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            server.execute(request) {
                PicfortServerException.Other("Crash reporting not supported by server", httpCode = 404)
            }
            validPairs.forEach { (file, _) -> file.delete() }
        } catch (e: PicfortServerException.Other) {
            if (e.httpCode == 400 || e.httpCode == 413) {
                // The server will never take this batch; keeping it would block every later upload.
                Log.w(TAG, "Server refused ${validPairs.size} crash report(s) (HTTP ${e.httpCode}), dropping them")
                validPairs.forEach { (file, _) -> file.delete() }
            } else {
                Log.d(TAG, "Could not upload ${validPairs.size} crash report(s): ${e.message}")
            }
        } catch (e: Exception) {
            // Keep files for the next attempt (offline, older server 404, auth expired).
            Log.d(TAG, "Could not upload ${validPairs.size} crash report(s): ${e.message}")
        }
    }
}
