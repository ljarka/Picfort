package com.github.ljarka.picfort.core.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class AccentTest {

    @Test
    fun `ids go around the aperture, negative ones (not saved yet) too`() {
        assertEquals(BrandAccent.entries, (0L..4L).map { BrandAccent.forKey(it) })
        assertEquals(BrandAccent.Coral, BrandAccent.forKey(5))
        assertEquals(BrandAccent.Periwinkle, BrandAccent.forKey(-1))
    }
}
