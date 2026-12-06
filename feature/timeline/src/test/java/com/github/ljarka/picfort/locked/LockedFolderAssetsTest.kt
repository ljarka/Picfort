package com.github.ljarka.picfort.locked

import com.github.ljarka.picfort.ui.timeline.BucketResponse
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class LockedFolderAssetsTest {

    @Test
    fun `toLockedGridAssets maps images and videos with durations`() {
        val bucket = BucketResponse(
            id = listOf("img-1", "vid-1"),
            ratio = listOf(1.0, 0.56),
            fileCreatedAt = listOf("2026-12-01", "2026-12-02"),
            isImage = listOf(true, false),
            duration = listOf(null, JsonPrimitive(18_000L)),
        )

        val grid = bucket.toLockedGridAssets()

        assertEquals(listOf("img-1", "vid-1"), grid.map { it.id })
        assertEquals(false, grid[0].isVideo)
        assertEquals(null, grid[0].durationMs)
        assertEquals(true, grid[1].isVideo)
        assertEquals(18_000L, grid[1].durationMs)
    }

    @Test
    fun `validateNewPin requires 6 matching digits`() {
        assertEquals("PIN must be 6 digits", validateNewPin("1234", "1234"))
        assertEquals("PINs don't match", validateNewPin("123456", "654321"))
        assertEquals(null, validateNewPin("123456", "123456"))
    }
}
