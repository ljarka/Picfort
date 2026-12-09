package com.github.ljarka.picfort.memories

import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-145: the Memories screen must not keep yesterday's fetch on screen. */
class MemoriesRefreshTest {

    private val today = LocalDate.of(2026, 12, 8)
    private val noon = 1_765_000_000_000L

    @Test
    fun `a new day always refreshes, even right after a fetch`() {
        assertTrue(memoriesNeedRefresh(noon, today.minusDays(1), noon + 1_000, today))
    }

    @Test
    fun `never fetched refreshes`() {
        assertTrue(memoriesNeedRefresh(0, null, noon, today))
    }

    @Test
    fun `same day within a minute keeps the state`() {
        assertFalse(memoriesNeedRefresh(noon, today, noon + 30_000, today))
    }

    @Test
    fun `same day after a minute refreshes`() {
        assertTrue(memoriesNeedRefresh(noon, today, noon + 61_000, today))
    }
}
