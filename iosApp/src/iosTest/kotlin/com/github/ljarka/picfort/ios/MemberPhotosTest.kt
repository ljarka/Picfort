package com.github.ljarka.picfort.ios

import coil3.PlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

private const val PIXEL =
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="

/** Photos load with the login, and the login doesn't stay with them on the disk. */
class MemberPhotosTest {
    private val folder = NSTemporaryDirectory().toPath() / NSUUID().UUIDString
    private val authorizations = mutableListOf<String?>()
    private val connection =
        Connection("http://nas:2283", "http://nas:5000", "me", "me@example.com", "secret-token", "secret-key")
    private val photos = MemberPhotos(
        directory = folder,
        engine = MockEngine { request ->
            authorizations += request.headers["Authorization"]
            respond(Base64.decode(PIXEL))
        },
        connection = { connection },
    )

    private fun files() = FileSystem.SYSTEM.listRecursively(folder)
        .filter { FileSystem.SYSTEM.metadata(it).isRegularFile }.toList()

    private suspend fun load(url: String) =
        photos.loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(url).build())

    @Test
    fun `a photo is kept on disk without the token and the key and is gone after signing out`() = runTest {
        val url = "http://nas:5000/family/photo/a.jpg"
        assertIs<SuccessResult>(load(url))
        photos.loader.memoryCache?.clear()
        assertIs<SuccessResult>(load(url))
        assertEquals(listOf<String?>("Bearer secret-token"), authorizations, "the second time from the disk")

        val saved = files().map { path -> FileSystem.SYSTEM.read(path) { readByteString() }.utf8() }
        assertTrue(saved.isNotEmpty())
        assertFalse(saved.any { "secret" in it })

        photos.clear()
        assertTrue(files().none { it.name.endsWith(".0") || it.name.endsWith(".1") }, "${files()}")
    }
}
