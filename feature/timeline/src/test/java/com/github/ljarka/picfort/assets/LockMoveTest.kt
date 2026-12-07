package com.github.ljarka.picfort.assets

import com.github.ljarka.picfort.core.database.AssetType
import org.junit.Assert.assertEquals
import org.junit.Test

/** T-144: moving timeline photos to the Locked Folder also deletes their phone copies. */
class LockMoveTest {

    private fun asset(id: String, type: AssetType, isPartner: Boolean = false) =
        SelectedAsset(id, type, bucket = 0, isPartner = isPartner)

    @Test
    fun `only own Immich assets can be locked`() {
        val selected = listOf(
            asset("own", AssetType.REMOTE),
            asset("partner", AssetType.REMOTE, isPartner = true),
            asset("phone", AssetType.LOCAL),
        )
        assertEquals(listOf("own"), lockableAssets(selected).map { it.id })
    }

    @Test
    fun `lock result message counts remote and local deletions`() {
        assertEquals("Moved to locked folder", lockResultMessage(remoteCount = 1, localCount = 0))
        assertEquals("Moved 3 to locked folder", lockResultMessage(remoteCount = 3, localCount = 0))
        assertEquals(
            "Moved to locked folder and deleted from phone",
            lockResultMessage(remoteCount = 1, localCount = 1),
        )
        assertEquals(
            "Moved 3 to locked folder and deleted 2 from phone",
            lockResultMessage(remoteCount = 3, localCount = 2),
        )
    }
}
