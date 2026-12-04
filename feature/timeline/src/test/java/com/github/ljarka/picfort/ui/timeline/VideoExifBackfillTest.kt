package com.github.ljarka.picfort.ui.timeline

import com.github.ljarka.picfort.assets.ExifInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoExifBackfillTest {

    @Test
    fun `videoExifOf keeps place names, description and camera flag, trimmed`() {
        val entity = videoExifOf(
            "v1",
            ExifInfo(
                make = "Google",
                model = "Pixel 9",
                fileSizeInByte = 12_345L,
                description = " Ola na rowerze ",
                city = " Kraków ",
                state = "małopolskie",
                country = "Polska",
            ),
        )!!
        assertEquals("v1", entity.assetId)
        assertTrue(entity.hasCameraExif)
        assertEquals(12_345L, entity.fileSizeInByte)
        assertEquals("Ola na rowerze", entity.description)
        assertEquals("Kraków", entity.city)
        assertEquals("małopolskie", entity.state)
        assertEquals("Polska", entity.country)
    }

    @Test
    fun `videoExifOf blanks become null and no EXIF gives no row`() {
        val entity = videoExifOf("v1", ExifInfo(city = "  ", description = ""))!!
        assertFalse(entity.hasCameraExif)
        assertNull(entity.city)
        assertNull(entity.description)
        assertNull(videoExifOf("v1", null))
    }
}
