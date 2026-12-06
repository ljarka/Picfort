package com.github.ljarka.picfort.cleanup

import com.github.ljarka.picfort.assets.AssetBulkDeleteRequest
import com.github.ljarka.picfort.assets.AssetBulkUpdateRequest
import com.github.ljarka.picfort.assets.AssetInfo
import com.github.ljarka.picfort.assets.AssetsService
import com.github.ljarka.picfort.assets.AuthStatusDto
import com.github.ljarka.picfort.assets.SessionUnlockRequest
import com.github.ljarka.picfort.assets.deleteRemoteAssetsIgnoringGone
import com.github.ljarka.picfort.core.database.LargeRemoteAsset
import com.github.ljarka.picfort.core.network.PicfortServerException
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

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
        assertEquals("Already deleted — removed from list", deleteResultMessage(remoteCount = 0, localCount = 0))
        assertEquals("Deleted from phone", deleteResultMessage(remoteCount = 0, localCount = 1))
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

    @Test
    fun `deleteRecordsWithFallback falls back to one-by-one delete on 404 and 405`() = runBlocking {
        for (code in listOf(404, 405)) {
            val deletedOneByOne = mutableListOf<String>()
            deleteRecordsWithFallback(
                assetIds = listOf("a1", "a2", "a1"),
                deleteBatch = { throw PicfortServerException.Other("HTTP $code", httpCode = code) },
                deleteOne = { deletedOneByOne += it },
            )
            assertEquals(listOf("a1", "a2"), deletedOneByOne)
        }
    }

    @Test
    fun `deleteRecordsWithFallback rethrows non-404 non-405 errors`() = runBlocking {
        try {
            deleteRecordsWithFallback(
                assetIds = listOf("a1"),
                deleteBatch = { throw PicfortServerException.Other("HTTP 500", httpCode = 500) },
                deleteOne = { fail("should not fall back on 500") },
            )
            fail("expected 500 to rethrow")
        } catch (e: PicfortServerException.Other) {
            assertEquals(500, e.httpCode)
        }
    }

    @Test
    fun `deleteRemoteAssetsIgnoringGone skips already-deleted assets and trashes the rest`() = runBlocking {
        val existing = mutableSetOf("a2")
        val service = object : AssetsService {
            override suspend fun getAssetInfo(id: String): AssetInfo {
                if (id !in existing) throw HttpException(Response.error<Unit>(404, "{}".toResponseBody()))
                return AssetInfo(id = id)
            }

            override suspend fun deleteAssets(body: AssetBulkDeleteRequest) {
                if (body.ids.any { it !in existing }) {
                    throw HttpException(Response.error<Unit>(400, "{}".toResponseBody()))
                }
                existing -= body.ids.toSet()
            }

            override suspend fun updateAssets(body: AssetBulkUpdateRequest): Response<Unit> = Response.success(Unit)

            override suspend fun authStatus(): AuthStatusDto = AuthStatusDto(pinCode = true, isElevated = false)

            override suspend fun setupPinCode(body: SessionUnlockRequest): Response<Unit> = Response.success(Unit)

            override suspend fun unlockSession(body: SessionUnlockRequest): Response<Unit> = Response.success(Unit)

            override suspend fun lockSession(): Response<Unit> = Response.success(Unit)
        }

        // Mixed batch: a1 is already permanently deleted, a2 still exists.
        assertEquals(1, deleteRemoteAssetsIgnoringGone(service, listOf("a1", "a2")))
        assertTrue(existing.isEmpty())

        // Already gone single asset returns 0 without throwing.
        assertEquals(0, deleteRemoteAssetsIgnoringGone(service, listOf("a1")))
    }
}
