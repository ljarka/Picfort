package com.github.ljarka.picfort.local

import org.junit.Assert.assertEquals
import org.junit.Test

class EffectiveDateTakenTest {

    @Test
    fun `uses date taken when present`() {
        assertEquals(1_700_000_000_123L, effectiveDateTaken(1_700_000_000_123L, 1_800_000_000L))
    }

    @Test
    fun `falls back to date modified for a file without EXIF date taken`() {
        assertEquals(1_800_000_000_000L, effectiveDateTaken(null, 1_800_000_000L))
        assertEquals(1_800_000_000_000L, effectiveDateTaken(0L, 1_800_000_000L))
    }

    @Test
    fun `is zero when neither date is known`() {
        assertEquals(0L, effectiveDateTaken(null, null))
    }
}
