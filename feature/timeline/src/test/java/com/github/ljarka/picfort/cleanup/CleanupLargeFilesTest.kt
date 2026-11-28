package com.github.ljarka.picfort.cleanup

import com.github.ljarka.picfort.core.database.LargeRemoteAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupLargeFilesTest {

    @Test
    fun `large remote video maps to cleanup candidate with reason and formatted size`() {
        val asset = LargeRemoteAsset(
            id = "vid-1",
            isVideo = true,
            duration = 95_000L,
            originalFileName = "VID_20261114_153000.mp4",
            fileSizeInByte = 260_571_136L, // 248.5 MB
        )

        val candidate = asset.toCleanupCandidate()

        assertEquals("vid-1", candidate.assetId)
        assertEquals("VID_20261114_153000.mp4", candidate.scene)
        assertEquals("large_file", candidate.category)
        assertEquals(0, candidate.quality)
        assertEquals("Large file · 248.5 MB", candidate.cleanupReason)
        assertEquals(260_571_136L, candidate.fileSizeBytes)
        assertTrue(candidate.isVideo)
        assertEquals(95_000L, candidate.durationMs)
    }

    @Test
    fun `large remote asset without filename falls back to media label`() {
        val video = LargeRemoteAsset(
            id = "v",
            isVideo = true,
            duration = null,
            originalFileName = "",
            fileSizeInByte = 2L * (1L shl 30),
        ).toCleanupCandidate()
        val photo = LargeRemoteAsset(
            id = "p",
            isVideo = false,
            duration = null,
            originalFileName = null,
            fileSizeInByte = 15L * (1L shl 20),
        ).toCleanupCandidate()

        assertEquals("Large video", video.scene)
        assertEquals("Large file · 2.0 GB", video.cleanupReason)
        assertEquals("Large photo", photo.scene)
        assertEquals("Large file · 15.0 MB", photo.cleanupReason)
    }

    @Test
    fun `deleteResultMessage reports Immich trash and phone deletion`() {
        assertEquals("Moved to Immich trash", deleteResultMessage(remoteCount = 1, localCount = 0))
        assertEquals("Moved 3 to Immich trash", deleteResultMessage(remoteCount = 3, localCount = 0))
        assertEquals(
            "Moved to Immich trash and deleted from phone",
            deleteResultMessage(remoteCount = 1, localCount = 1),
        )
        assertEquals(
            "Moved 3 to Immich trash and deleted 2 from phone",
            deleteResultMessage(remoteCount = 3, localCount = 2),
        )
    }
}
