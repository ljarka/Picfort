package com.github.ljarka.picfort.ui.timeline

import com.github.ljarka.picfort.assets.ExifInfo
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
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

class VideoExifBackfillChunksTest {

    @Test
    fun `failure mid-run keeps the chunks saved before it`() = runBlocking {
        val saved = mutableListOf<List<String>>()
        val ids = (1..5).map { "v$it" }
        val result = runCatching {
            backfillInChunks(
                ids = ids,
                fetch = { id -> if (id == "v5") throw IOException("offline") else id.takeIf { it != "v2" } },
                save = { saved += it },
                chunkSize = 2,
            )
        }
        assertTrue(result.isFailure)
        assertEquals(listOf(listOf("v1"), listOf("v3", "v4")), saved)
    }

    @Test
    fun `a signal already in flight is not started again`() = runBlocking {
        val running = RunningSignals()
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val first = async {
            running.runOnce(OptionalSignal.VideoExif) {
                runs++
                gate.await()
            }
        }
        yield()
        assertFalse(running.runOnce(OptionalSignal.VideoExif) { runs++ })
        assertTrue(running.runOnce(OptionalSignal.Best) { runs++ })
        gate.complete(Unit)
        assertTrue(first.await())
        assertTrue(running.runOnce(OptionalSignal.VideoExif) { runs++ })
        assertEquals(3, runs)
    }
}
