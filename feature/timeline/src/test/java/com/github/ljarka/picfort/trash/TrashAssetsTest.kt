package com.github.ljarka.picfort.trash

import com.github.ljarka.picfort.collections.SearchAssetDto
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class TrashAssetsTest {

    @Test
    fun `toTrashedGridAssets skips items queued for permanent deletion`() {
        val raw = listOf(
            SearchAssetDto(id = "trashed-1", type = "IMAGE", status = "trashed"),
            SearchAssetDto(id = "deleting-1", type = "IMAGE", status = "deleted"),
            SearchAssetDto(id = "deleting-2", type = "VIDEO", status = "DELETED"),
            SearchAssetDto(id = "legacy-1", type = "VIDEO", duration = JsonPrimitive(12_000L), status = null),
        )

        val grid = raw.toTrashedGridAssets()

        assertEquals(listOf("trashed-1", "legacy-1"), grid.map { it.id })
        assertEquals(false, grid[0].isVideo)
        assertEquals(true, grid[1].isVideo)
        assertEquals(12_000L, grid[1].durationMs)
    }
}
