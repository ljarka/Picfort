package com.github.ljarka.picfort.collections

import com.github.ljarka.picfort.core.database.UserEntity
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class AlbumSharingTest {

    private fun album(
        id: String,
        ownerId: String = "me",
        shared: Boolean = false,
        hasSharedLink: Boolean = false,
        extraUsers: List<Pair<String, String>> = emptyList(),
    ) = AlbumDto(
        id = id,
        albumName = "Album $id",
        shared = shared,
        hasSharedLink = hasSharedLink,
        albumUsers = listOf(AlbumUserDto(AlbumUserRef(ownerId, name = "Owner $ownerId"), "owner")) +
            extraUsers.map { (uid, role) -> AlbumUserDto(AlbumUserRef(uid, name = "User $uid"), role) },
    )

    @Test
    fun `isShared detects shared flag, shared link, or non-owner members`() {
        assertFalse(album("private").isShared)
        assertTrue(album("flagged", shared = true).isShared)
        assertTrue(album("linked", hasSharedLink = true).isShared)
        assertTrue(album("members", extraUsers = listOf("u2" to "editor")).isShared)
    }

    @Test
    fun `filterAlbums filters All, Shared, and My albums`() {
        val minePrivate = album("1", ownerId = "me", shared = false)
        val mineShared = album("2", ownerId = "me", shared = true)
        val partnerShared = album("3", ownerId = "partner", shared = true, extraUsers = listOf("me" to "editor"))
        val all = listOf(minePrivate, mineShared, partnerShared)

        assertEquals(listOf("1", "2", "3"), filterAlbums(all, AlbumsFilter.All, "me").map { it.id })
        assertEquals(listOf("2", "3"), filterAlbums(all, AlbumsFilter.Shared, "me").map { it.id })
        assertEquals(listOf("1", "2"), filterAlbums(all, AlbumsFilter.Mine, "me").map { it.id })
    }

    @Test
    fun `buildShareUi puts owner first and excludes existing members and self from available users`() {
        val alb = album("a", ownerId = "me", shared = true, extraUsers = listOf("u2" to "viewer"))
        val users = listOf(
            UserEntity("me", "Me", "me@example.com", null, false, null),
            UserEntity("u2", "Anna", "anna@example.com", null, false, null),
            UserEntity("u3", "Piotr", "piotr@example.com", null, false, null),
        )
        val ui = buildShareUi(alb, users, myId = "me")
        assertTrue(ui.canManage)
        assertEquals(listOf("me", "u2"), ui.albumUsers.map { it.user.id })
        assertEquals(listOf("u3"), ui.availableUsers.map { it.id })
    }

    @Test
    fun `sharing, role change, and user removal emit updated album`() = runBlocking {
        var current = album("a", ownerId = "me", shared = false)
        val service = object : FakeCollectionsService() {
            override suspend fun album(albumId: String): AlbumDto = current
            override suspend fun shareAlbum(albumId: String, body: ShareAlbumUsersRequest): AlbumDto {
                current = album(
                    albumId,
                    ownerId = "me",
                    shared = true,
                    extraUsers = body.albumUsers.map { it.userId to it.role },
                )
                return current
            }

            override suspend fun updateAlbumUser(
                albumId: String,
                userId: String,
                body: UpdateAlbumUserRequest,
            ): Response<Unit> {
                current = album(albumId, ownerId = "me", shared = true, extraUsers = listOf(userId to body.role))
                return Response.success(204, Unit)
            }

            override suspend fun removeAlbumUser(albumId: String, userId: String): Response<Unit> {
                current = album(albumId, ownerId = "me", shared = false)
                return Response.success(204, Unit)
            }
        }
        val repo = CollectionsRepository({ service }, { error("unused") })

        val sharedEvent = async(start = CoroutineStart.UNDISPATCHED) { repo.updatedAlbums.first() }
        val shared = repo.shareAlbum("a", listOf(CreateAlbumUser("u2", "editor")))
        assertTrue(shared.isShared)
        assertEquals(shared, sharedEvent.await())

        val roleUpdated = repo.updateAlbumUserRole("a", "u2", "viewer")
        assertEquals("viewer", roleUpdated.albumUsers.first { it.user.id == "u2" }.role)

        val removed = repo.removeAlbumUser("a", "u2")
        assertFalse(removed.isShared)
    }
}
