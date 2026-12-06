package com.github.ljarka.picfort.trash

import com.github.ljarka.picfort.ui.timeline.BucketResponse
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class TrashAssetsTest {

    @Test
    fun `toTrashedGridAssets skips items queued for permanent deletion`() {
        val bucket = BucketResponse(
            id = listOf("trashed-1", "deleting-1", "deleting-2", "legacy-1"),
            ratio = listOf(1.0, 1.0, 1.0, 1.0),
            fileCreatedAt = listOf("2026-12-01", "2026-12-01", "2026-12-01", "2026-12-01"),
            isImage = listOf(true, true, false, false),
            duration = listOf(null, null, JsonPrimitive(5_000L), JsonPrimitive(12_000L)),
            status = listOf("trashed", "deleted", "DELETED", null),
        )

        val grid = bucket.toTrashedGridAssets()

        assertEquals(listOf("trashed-1", "legacy-1"), grid.map { it.id })
        assertEquals(false, grid[0].isVideo)
        assertEquals(true, grid[1].isVideo)
        assertEquals(12_000L, grid[1].durationMs)
    }
}
