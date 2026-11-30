package com.github.ljarka.picfort.crash

import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal const val MAX_FRAMES_PER_EXCEPTION = 60
internal const val MAX_CAUSES = 10
internal const val MAX_FRAME_LENGTH = 300
internal const val MAX_REPORTS_PER_BATCH = 20

/** The server refuses reports over 64 KB (`MAX_REPORT_BYTES`); stay safely below. */
internal const val MAX_REPORT_BYTES = 60 * 1024

@Serializable
data class CrashCause(val exception: String, val frames: List<String>)

@Serializable
data class CrashReport(
    val time: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("version_code") val versionCode: Int,
    val android: String,
    val device: String,
    val kind: String,
    val thread: String = "",
    val exception: String = "",
    val frames: List<String> = emptyList(),
    val causes: List<CrashCause> = emptyList(),
)

@Serializable
data class CrashBatchRequest(val reports: List<CrashReport>)

/**
 * Builds a privacy-safe crash report from [throwable]: exception class names and stack frames
 * only, never exception messages (ADR 0021).
 */
internal fun buildCrashReport(
    threadName: String,
    throwable: Throwable,
    appVersion: String,
    versionCode: Int,
    android: String,
    device: String,
    timeIso: String,
): CrashReport {
    val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    visited.add(throwable)
    val causes = mutableListOf<CrashCause>()
    var current = throwable.cause
    while (current != null && causes.size < MAX_CAUSES && visited.add(current)) {
        causes.add(
            CrashCause(
                exception = current.javaClass.name.take(200),
                frames = formatFrames(current.stackTrace),
            ),
        )
        current = current.cause
    }
    return CrashReport(
        time = timeIso,
        appVersion = appVersion.take(64),
        versionCode = versionCode.coerceAtLeast(0),
        android = android.take(64),
        device = device.take(128),
        kind = "crash",
        thread = threadName.take(128),
        exception = throwable.javaClass.name.take(200),
        frames = formatFrames(throwable.stackTrace),
        causes = causes,
    )
}

internal fun formatFrames(elements: Array<StackTraceElement>): List<String> =
    elements.take(MAX_FRAMES_PER_EXCEPTION).map { el ->
        val loc = when {
            el.isNativeMethod -> "Native Method"
            el.fileName != null && el.lineNumber >= 0 -> "${el.fileName}:${el.lineNumber}"
            el.fileName != null -> el.fileName
            else -> "Unknown Source"
        }
        "${el.className}.${el.methodName}($loc)".take(MAX_FRAME_LENGTH)
    }

/**
 * Extracts only the `"main"` thread's stack frames from an Android ANR trace (ADR 0021).
 */
internal fun parseAnrMainThreadFrames(traceText: String, maxFrames: Int = MAX_FRAMES_PER_EXCEPTION): List<String> {
    val frames = mutableListOf<String>()
    var inMain = false
    for (rawLine in traceText.lineSequence()) {
        val line = rawLine.trim()
        if (!inMain) {
            if (line.startsWith("\"main\" ")) {
                inMain = true
            }
            continue
        }
        if (line.isEmpty() || line.startsWith("\"")) {
            break
        }
        if (line.startsWith("at ")) {
            val frame = line.removePrefix("at ").trim()
            if (frame.isNotEmpty()) {
                frames.add(frame.take(MAX_FRAME_LENGTH))
                if (frames.size >= maxFrames) break
            }
        }
    }
    return frames
}

private val NATIVE_SIGNAL_REGEX = Regex("""signal\s+\d+\s+\(([A-Z0-9_]+)\)(?:,\s+code\s+-?\d+\s+\(([A-Z0-9_]+)\))?""")
private val NATIVE_FRAME_REGEX = Regex("""^#\d+\s+pc\s+.+""")

/**
 * Extracts the signal name and `#NN pc ...` frames from an Android native crash tombstone trace.
 */
internal fun parseNativeCrashTrace(
    traceText: String,
    maxFrames: Int = MAX_FRAMES_PER_EXCEPTION,
): Pair<String, List<String>> {
    var signal = "NATIVE"
    val frames = mutableListOf<String>()
    for (rawLine in traceText.lineSequence()) {
        val line = rawLine.trim()
        if (signal == "NATIVE") {
            val match = NATIVE_SIGNAL_REGEX.find(line)
            if (match != null) {
                val sig = match.groupValues[1]
                val code = match.groupValues[2]
                signal = if (code.isNotEmpty()) "$sig ($code)" else sig
            }
        }
        if (NATIVE_FRAME_REGEX.matches(line)) {
            frames.add(line.take(MAX_FRAME_LENGTH))
            if (frames.size >= maxFrames) break
        }
    }
    return signal to frames
}

/**
 * Shrinks a report until [encodedSize] fits [maxBytes]: fewer frames per cause, then per
 * exception, then fewer causes. A report the server would refuse (> 64 KB) would otherwise be
 * retried forever.
 */
internal fun CrashReport.fittedTo(maxBytes: Int, encodedSize: (CrashReport) -> Int): CrashReport {
    if (encodedSize(this) <= maxBytes) return this
    for (cap in intArrayOf(30, 15, 5, 0)) {
        val smaller = copy(causes = causes.map { it.copy(frames = it.frames.take(cap)) })
        if (encodedSize(smaller) <= maxBytes) return smaller
    }
    for (cap in intArrayOf(30, 15, 5)) {
        val smaller = copy(frames = frames.take(cap), causes = causes.map { it.copy(frames = emptyList()) }.take(3))
        if (encodedSize(smaller) <= maxBytes) return smaller
    }
    return copy(frames = frames.take(5).map { it.take(120) }, causes = emptyList())
}
