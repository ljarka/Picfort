package com.github.ljarka.picfort.ui.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 60L * 60 * 1000

private class MapPrefs : SignalPrefs {
    val values = HashMap<String, Any>()
    override fun getLong(key: String) = values[key] as? Long ?: 0L
    override fun getString(key: String) = values[key] as? String
    override fun put(values: Map<String, Any?>) = values.forEach { (k, v) ->
        if (v == null) this.values.remove(k) else this.values[k] = v
    }

    override fun clear() = values.clear()
}

class OptionalSignalScheduleTest {
    private var now = 1_000L * HOUR
    private val prefs = MapPrefs()
    private fun schedule() = OptionalSignalSchedule(prefs, now = { now })

    @Test
    fun everythingIsDueBeforeTheFirstFetch() {
        OptionalSignal.entries.forEach { assertTrue(it.name, schedule().isDue(it, "me")) }
    }

    @Test
    fun signalsHaveIndependentIntervals() {
        val s = schedule()
        OptionalSignal.entries.forEach { s.markFetched(it, "me") }
        now += HOUR
        assertTrue(s.isDue(OptionalSignal.AiLabels, "me"))
        assertFalse(s.isDue(OptionalSignal.Best, "me"))
        assertFalse(s.isDue(OptionalSignal.Documents, "me"))
        now += 6 * HOUR
        assertTrue(s.isDue(OptionalSignal.Best, "me"))
        assertFalse(s.isDue(OptionalSignal.Documents, "me"))
        now += 24 * HOUR
        assertTrue(s.isDue(OptionalSignal.Documents, "me"))
    }

    @Test
    fun aFailedFetchStaysDue() {
        val s = schedule()
        s.markFetched(OptionalSignal.AiLabels, "me")
        // Documents failed (never marked): still due on the next refresh, labels are not.
        assertTrue(s.isDue(OptionalSignal.Documents, "me"))
        assertFalse(s.isDue(OptionalSignal.AiLabels, "me"))
    }

    @Test
    fun survivesAProcessRestart() {
        schedule().markFetched(OptionalSignal.Documents, "me")
        schedule().setLabelsEtag("me", "\"abc\"")
        now += HOUR
        val restarted = schedule()
        assertFalse(restarted.isDue(OptionalSignal.Documents, "me"))
        assertEquals("\"abc\"", restarted.labelsEtag("me"))
    }

    @Test
    fun anotherOwnerStartsOver() {
        val s = schedule()
        s.markFetched(OptionalSignal.Documents, "me")
        s.setLabelsEtag("me", "\"abc\"")
        assertTrue(s.isDue(OptionalSignal.Documents, "someone else"))
        assertNull(s.labelsEtag("someone else"))
        s.markFetched(OptionalSignal.Best, "someone else")
        assertTrue(s.isDue(OptionalSignal.Documents, "me"))
        assertNull(s.labelsEtag("me"))
    }

    @Test
    fun resetMakesEverythingDueAndDropsTheEtag() {
        val s = schedule()
        OptionalSignal.entries.forEach { s.markFetched(it, "me") }
        s.setLabelsEtag("me", "\"abc\"")
        s.reset("me")
        OptionalSignal.entries.forEach { assertTrue(it.name, s.isDue(it, "me")) }
        assertNull(s.labelsEtag("me"))
    }

    @Test
    fun aClockSetBackMakesSignalsDue() {
        val s = schedule()
        s.markFetched(OptionalSignal.Documents, "me")
        now -= HOUR
        assertTrue(s.isDue(OptionalSignal.Documents, "me"))
    }
}
