package com.github.ljarka.picfort.collections

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class DeleteAlbumTest {
    private val deleted = mutableListOf<String>()
    private val removed = mutableListOf<Pair<String, List<String>>>()
    private var refuse: Int? = null
    private val service = object : FakeCollectionsService() {
        override suspend fun deleteAlbum(albumId: String): Response<Unit> {
            refuse?.let { return Response.error(it, "{}".toResponseBody()) }
            deleted += albumId
            return Response.success(204, Unit)
        }

        override suspend fun removeFromAlbum(albumId: String, body: BulkIdsRequest): List<BulkIdResult> {
            removed += albumId to body.ids
            return body.ids.map { BulkIdResult(it, success = true) }
        }
    }
    private val repository = CollectionsRepository({ service }, { error("unused") })

    private fun album(owner: String?) = AlbumDto(
        id = "a",
        albumUsers = listOfNotNull(
            owner?.let { AlbumUserDto(AlbumUserRef(it), "owner") },
            AlbumUserDto(AlbumUserRef("guest"), "editor"),
        ),
    )

    @Test
    fun `only the owner gets the delete menu, unless we can't tell`() {
        assertTrue(album("me").canDelete("me"))
        assertFalse(album("someone").canDelete("me"))
        assertFalse(album("someone").canDelete("guest"))
        assertTrue(album("someone").canDelete(""))
        assertTrue(album(null).canDelete("me"))
    }

    @Test
    fun `deleting tells the albums list`() = runBlocking {
        val told = async(start = CoroutineStart.UNDISPATCHED) { repository.deletedAlbums.first() }
        repository.deleteAlbum("a")
        assertEquals(listOf("a"), deleted)
        assertEquals("a", told.await())
    }

    @Test
    fun `a refusal says why`() = runBlocking {
        refuse = 403
        try {
            repository.deleteAlbum("a")
            fail("expected a refusal")
        } catch (e: HttpException) {
            assertEquals("Only the album's owner can delete it", deleteError(e))
        }
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `removing assets from an album sends their ids and counts successes`() = runBlocking {
        val count = repository.removeFromAlbum("album-1", listOf("p1", "p2"))
        assertEquals(2, count)
        assertEquals(listOf("album-1" to listOf("p1", "p2")), removed)
    }
}
