package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.ui.photo.PhotoException
import com.github.ljarka.picfort.core.ui.photo.PickedPhoto
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSTemporaryDirectory

/** A photo between choosing it and sending the post. */
class FileWallPhotosTest {
    private val folder = NSTemporaryDirectory().toPath() / "wall-test"
    private val photos = FileWallPhotos(folder)

    private class Chosen(private val jpeg: ByteArray, private val gif: ByteArray? = null) : PickedPhoto {
        override suspend fun jpeg(maxEdge: Double, quality: Double) = jpeg
        override suspend fun gif(maxBytes: Int) = gif
    }

    @AfterTest
    fun clean() = photos.delete()

    @Test
    fun `a photo is sent as a JPEG and a GIF as it is`() = runTest {
        val jpeg = byteArrayOf(-1, -40, -1, 0)
        val gif = "GIF89a, the rest of it".encodeToByteArray()

        val photo = photos.read(photos.save(Chosen(jpeg)))
        val moving = photos.read(photos.save(Chosen(jpeg, gif)))

        assertEquals("image/jpeg", photo.contentType)
        assertContentEquals(jpeg, photo.bytes)
        assertEquals("image/gif", moving.contentType)
        assertContentEquals(gif, moving.bytes)
    }

    @Test
    fun `a GIF too large for the server is refused at once`() = runTest {
        val gif = ByteArray(MAX_WALL_PHOTO_BYTES + 1)
        assertFailsWith<PhotoException> { photos.save(Chosen(byteArrayOf(1), gif)) }
    }

    @Test
    fun `signing out deletes the photos`() = runTest {
        val address = photos.save(Chosen(byteArrayOf(1)))
        photos.delete()
        assertFalse(FileSystem.SYSTEM.exists(folder))
        assertFailsWith<IOException> { photos.read(address) }
    }
}
