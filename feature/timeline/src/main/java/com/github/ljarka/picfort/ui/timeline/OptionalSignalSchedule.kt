package com.github.ljarka.picfort.ui.timeline

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * The timeline's optional signals, each fetched on its own interval (T-109): OCR documents and
 * "Best" are Immich searches, the AI labels come from the Picfort server and are cheap to re-check
 * thanks to their ETag.
 */
internal enum class OptionalSignal(val key: String, val intervalMs: Long) {
    Documents("documents", 24L * 60 * 60 * 1000),
    Best("best", 6L * 60 * 60 * 1000),
    AiLabels("ai_labels", 30L * 60 * 1000),

    /** One-time EXIF backfill for videos (T-128); the interval is effectively forever. */
    VideoExif("video_exif", 10L * 365 * 24 * 60 * 60 * 1000),
}

/** The few values [OptionalSignalSchedule] keeps; SharedPreferences in the app, a map in tests. */
internal interface SignalPrefs {
    fun getLong(key: String): Long
    fun getString(key: String): String?
    fun put(values: Map<String, Any?>)
    fun clear()
}

internal class SharedSignalPrefs(private val prefs: SharedPreferences) : SignalPrefs {
    override fun getLong(key: String) = prefs.getLong(key, 0L)
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun put(values: Map<String, Any?>) = prefs.edit {
        values.forEach { (k, v) ->
            when (v) {
                null -> remove(k)
                is Long -> putLong(k, v)
                else -> putString(k, v.toString())
            }
        }
    }

    override fun clear() = prefs.edit { clear() }
}

/**
 * When each [OptionalSignal] was last fetched successfully, kept across process restarts so an
 * app start doesn't re-run every search. Bound to one server + login: another owner starts over.
 */
internal class OptionalSignalSchedule(private val prefs: SignalPrefs, private val now: () -> Long) {
    /** Whether [signal] should be fetched now for [owner]: never fetched, overdue, or the clock went back. */
    fun isDue(signal: OptionalSignal, owner: String): Boolean {
        if (!belongsTo(owner)) return true
        val last = prefs.getLong(atKey(signal))
        val now = now()
        return last == 0L || now - last >= signal.intervalMs || now < last
    }

    @Synchronized
    fun markFetched(signal: OptionalSignal, owner: String) {
        claim(owner)
        prefs.put(mapOf(atKey(signal) to now()))
    }

    /** The AI labels' ETag from the last full download for [owner] (null: download them all). */
    fun labelsEtag(owner: String): String? = if (belongsTo(owner)) prefs.getString(KEY_LABELS_ETAG) else null

    @Synchronized
    fun setLabelsEtag(owner: String, etag: String?) {
        claim(owner)
        prefs.put(mapOf(KEY_LABELS_ETAG to etag))
    }

    /** Forgets everything, e.g. after the sync stream reset the local copy. */
    @Synchronized
    fun reset(owner: String) {
        prefs.clear()
        prefs.put(mapOf(KEY_OWNER to owner))
    }

    private fun belongsTo(owner: String) = prefs.getString(KEY_OWNER) == owner

    private fun claim(owner: String) {
        if (!belongsTo(owner)) reset(owner)
    }

    private fun atKey(signal: OptionalSignal) = "${signal.key}_fetched_at"

    private companion object {
        const val KEY_OWNER = "owner"
        const val KEY_LABELS_ETAG = "ai_labels_etag"
    }
}
