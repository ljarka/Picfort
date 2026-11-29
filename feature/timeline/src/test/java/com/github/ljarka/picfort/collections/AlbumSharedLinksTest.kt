package com.github.ljarka.picfort.collections

import com.github.ljarka.picfort.formatSharedLinkUrl
import java.time.Instant
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class AlbumSharedLinksTest {

    @Test
    fun `formatSharedLinkUrl builds share key and custom slug URLs`() {
        assertEquals(
            "https://photos.example.com/share/abc123",
            formatSharedLinkUrl("https://photos.example.com/", key = "abc123"),
        )
        assertEquals(
            "https://photos.example.com/s/krakow-2026",
            formatSharedLinkUrl("https://photos.example.com", key = "abc123", slug = "krakow-2026"),
        )
        assertEquals(
            "https://photos.example.com/share/abc123",
            formatSharedLinkUrl("https://photos.example.com", key = "abc123", slug = "  "),
        )
    }

    @Test
    fun `hasPassword handles string, boolean and null JSON values`() {
        val base = SharedLinkDto(id = "1", key = "k")
        assertFalse(base.hasPassword)
        assertFalse(base.copy(password = JsonNull).hasPassword)
        assertFalse(base.copy(password = JsonPrimitive(false)).hasPassword)
        assertFalse(base.copy(password = JsonPrimitive("")).hasPassword)
        assertTrue(base.copy(password = JsonPrimitive(true)).hasPassword)
        assertTrue(base.copy(password = JsonPrimitive("secret")).hasPassword)
    }

    @Test
    fun `expiryIsoTimestamp offsets from now in UTC`() {
        val fixed = Instant.parse("2026-11-29T10:30:00Z")
        assertNull(expiryIsoTimestamp(null, fixed))
        assertEquals("2026-11-30T10:30:00Z", expiryIsoTimestamp(1, fixed))
        assertEquals("2026-12-06T10:30:00Z", expiryIsoTimestamp(7, fixed))
    }

    @Test
    fun `formatSharedLinkMeta summarizes link flags and expiry`() {
        val full = SharedLinkDto(
            id = "1",
            key = "k",
            allowDownload = true,
            allowUpload = true,
            showMetadata = false,
            password = JsonPrimitive(true),
            expiresAt = "2026-12-06T10:30:00.000Z",
        )
        assertEquals("Download · Upload · Password · Expires 2026-12-06", formatSharedLinkMeta(full))

        val viewOnly = SharedLinkDto(
            id = "2",
            key = "k2",
            allowDownload = false,
            allowUpload = false,
            showMetadata = false,
        )
        assertEquals("View only", formatSharedLinkMeta(viewOnly))
    }

    @Test
    fun `CreateSharedLinkRequest always encodes required fields when encodeDefaults is false`() {
        val json = Json { encodeDefaults = false }
        val encoded = json.encodeToString(
            CreateSharedLinkRequest.serializer(),
            CreateSharedLinkRequest(
                type = "ALBUM",
                albumId = "album-1",
                allowDownload = true,
                allowUpload = false,
                showMetadata = true,
            ),
        )
        assertTrue(encoded.contains("\"type\":\"ALBUM\""))
        assertTrue(encoded.contains("\"albumId\":\"album-1\""))
        assertTrue(encoded.contains("\"allowDownload\":true"))
        assertTrue(encoded.contains("\"allowUpload\":false"))
        assertTrue(encoded.contains("\"showMetadata\":true"))
        assertFalse(encoded.contains("expiresAt"))
        assertFalse(encoded.contains("password"))
    }

    @Test
    fun `creating and deleting a shared link updates the album stream`() = runBlocking {
        var hasLink = false
        val createdRequests = mutableListOf<CreateSharedLinkRequest>()
        val deletedIds = mutableListOf<String>()
        val service = object : FakeCollectionsService() {
            override suspend fun album(albumId: String): AlbumDto =
                AlbumDto(id = albumId, albumName = "Trip", hasSharedLink = hasLink)

            override suspend fun createSharedLink(body: CreateSharedLinkRequest): SharedLinkDto {
                createdRequests += body
                hasLink = true
                return SharedLinkDto(
                    id = "link-1",
                    key = "secretKey",
                    allowDownload = body.allowDownload,
                    allowUpload = body.allowUpload,
                    showMetadata = body.showMetadata,
                    expiresAt = body.expiresAt,
                )
            }

            override suspend fun deleteSharedLink(linkId: String): Response<Unit> {
                deletedIds += linkId
                hasLink = false
                return Response.success(204, Unit)
            }
        }
        val repo = CollectionsRepository({ service }, { error("unused") })

        val onCreate = async(start = CoroutineStart.UNDISPATCHED) { repo.updatedAlbums.first() }
        val link = repo.createAlbumSharedLink(
            albumId = "album-1",
            allowDownload = true,
            allowUpload = false,
            showMetadata = true,
            expiresAt = null,
            password = "",
        )
        assertEquals("link-1", link.id)
        assertEquals(1, createdRequests.size)
        assertNull(createdRequests.single().password)
        assertTrue(onCreate.await().isShared)

        val onDelete = async(start = CoroutineStart.UNDISPATCHED) { repo.updatedAlbums.first() }
        repo.deleteSharedLink("album-1", "link-1")
        assertEquals(listOf("link-1"), deletedIds)
        assertFalse(onDelete.await().isShared)
    }
}
