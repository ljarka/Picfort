package com.github.ljarka.picfort.crash

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val MAX_STORED_CRASH_FILES = 20
private const val MAX_TRACE_READ_BYTES = 256 * 1024
private const val PREFS_NAME = "picfort_crash_recorder"
private const val KEY_LAST_EXIT_TS = "last_exit_timestamp"

/**
 * Installs an [Thread.UncaughtExceptionHandler] that writes a message-free JSON crash report to
 * [crashesDir] and chains to the previous handler (T-116, ADR 0021).
 */
class CrashRecorder(
    private val crashesDir: File,
    private val appVersion: String,
    private val versionCode: Int,
    private val androidVersion: String = "${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})",
    private val device: String = formatDeviceName(Build.MANUFACTURER, Build.MODEL),
    private val clock: () -> Instant = { Instant.now() },
) {
    private val json = Json { encodeDefaults = true }
    private val installed = AtomicBoolean(false)
    private val counter = AtomicInteger(0)

    fun install() {
        if (!installed.compareAndSet(false, true)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                record(thread.name, throwable)
            } catch (_: Throwable) {
                // Never mask the original crash.
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    fun record(threadName: String, throwable: Throwable): File? {
        val now = clock()
        val report = buildCrashReport(
            threadName = threadName,
            throwable = throwable,
            appVersion = appVersion,
            versionCode = versionCode,
            android = androidVersion,
            device = device,
            timeIso = formatIsoUtc(now),
        )
        return writeReport(report, now.toEpochMilli())
    }

    fun writeReport(report: CrashReport, epochMs: Long = clock().toEpochMilli()): File? = try {
        if (!crashesDir.exists()) crashesDir.mkdirs()
        val seq = counter.incrementAndGet()
        val file = File(crashesDir, "%013d-%04d.json".format(epochMs, seq))
        val fitted = report.fittedTo(MAX_REPORT_BYTES) { json.encodeToString(it).toByteArray().size }
        file.writeText(json.encodeToString(fitted))
        pruneOldFiles()
        file
    } catch (_: Throwable) {
        null
    }

    fun pendingFiles(): List<File> = crashesDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
        ?.sortedBy { it.name }
        ?: emptyList()

    /**
     * Android 11+: reads recent [ApplicationExitInfo] entries for ANR and native crashes newer
     * than the last recorded timestamp and writes them to [crashesDir].
     */
    fun collectExitReasons(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastSeen = prefs.getLong(KEY_LAST_EXIT_TS, 0L)
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
            var maxTs = lastSeen
            for (info in reasons.sortedBy { it.timestamp }) {
                if (info.timestamp <= lastSeen) continue
                if (info.timestamp > maxTs) maxTs = info.timestamp
                when (info.reason) {
                    ApplicationExitInfo.REASON_ANR -> {
                        val trace = readTraceBounded(info)
                        val frames = parseAnrMainThreadFrames(trace)
                        writeReport(
                            CrashReport(
                                time = formatIsoUtc(Instant.ofEpochMilli(info.timestamp)),
                                appVersion = appVersion,
                                versionCode = versionCode,
                                android = androidVersion,
                                device = device,
                                kind = "anr",
                                thread = "main",
                                exception = "ANR",
                                frames = frames,
                            ),
                            epochMs = info.timestamp,
                        )
                    }

                    ApplicationExitInfo.REASON_CRASH_NATIVE -> {
                        val trace = readTraceBounded(info)
                        val (signal, frames) = parseNativeCrashTrace(trace)
                        writeReport(
                            CrashReport(
                                time = formatIsoUtc(Instant.ofEpochMilli(info.timestamp)),
                                appVersion = appVersion,
                                versionCode = versionCode,
                                android = androidVersion,
                                device = device,
                                kind = "native",
                                thread = "",
                                exception = signal,
                                frames = frames,
                            ),
                            epochMs = info.timestamp,
                        )
                    }
                }
            }
            if (maxTs > lastSeen) {
                prefs.edit().putLong(KEY_LAST_EXIT_TS, maxTs).apply()
            }
        } catch (_: Throwable) {
            // Never fail app startup or background upload on exit-reason lookup.
        }
    }

    private fun readTraceBounded(info: ApplicationExitInfo): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ""
        return try {
            info.traceInputStream?.use { stream ->
                val buf = ByteArray(MAX_TRACE_READ_BYTES)
                var offset = 0
                while (offset < buf.size) {
                    val read = stream.read(buf, offset, buf.size - offset)
                    if (read <= 0) break
                    offset += read
                }
                String(buf, 0, offset, Charsets.UTF_8)
            } ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    private fun pruneOldFiles() {
        val files = pendingFiles()
        if (files.size <= MAX_STORED_CRASH_FILES) return
        files.take(files.size - MAX_STORED_CRASH_FILES).forEach { it.delete() }
    }

    companion object {
        fun defaultDir(context: Context): File = File(context.filesDir, "crashes")

        internal fun formatIsoUtc(instant: Instant): String = DateTimeFormatter.ISO_INSTANT.format(instant)

        internal fun formatDeviceName(manufacturer: String?, model: String?): String {
            val mfr = manufacturer?.trim().orEmpty()
            val mdl = model?.trim().orEmpty()
            if (mfr.isEmpty()) return mdl.ifEmpty { "Unknown" }
            if (mdl.isEmpty()) return mfr
            return if (mdl.startsWith(mfr, ignoreCase = true)) mdl else "$mfr $mdl"
        }
    }
}
