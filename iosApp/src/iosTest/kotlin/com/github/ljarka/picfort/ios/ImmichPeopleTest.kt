package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.ServerAccess
import com.github.ljarka.picfort.core.server.serverHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.posix.memcpy

/** Faces for the family from my Immich photos. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class ImmichPeopleTest {
    private val sent = mutableListOf<HttpRequestData>()
    private var answer = """{"people":[{"id":"1","name":"Zosia"},{"id":"2","name":" "},{"id":"3","name":"Ola"}]}"""
    private var status = HttpStatusCode.OK
    private var online = true
    private val people = ImmichPeople(
        serverHttpClient(
            MockEngine { request ->
                sent += request
                if (!online) throw IOException("no connection")
                respond(answer, status)
            },
        ),
    ) { ServerAccess("http://nas:2283", "t") }

    @Test
    fun `named people come sorted with their faces`() = runTest {
        assertEquals(listOf("Ola", "Zosia"), people.namedPeople().map { it.name })
        assertEquals("http://nas:2283/api/people/3/thumbnail", people.namedPeople().first().thumbnailUrl)
        val request = sent.first()
        assertEquals("http://nas:2283/api/people?withHidden=false", request.url.toString())
        assertEquals("Bearer t", request.headers["Authorization"])
        assertNull(request.headers["X-Picfort-Key"])
    }

    @Test
    fun `whatever goes wrong is an error to show`() = runTest {
        answer = "<html>"
        assertFailsWith<PicfortServerException.Other> { people.namedPeople() }
        assertFailsWith<PicfortServerException.Other> { people.faceThumbnailJpeg("1") }
        status = HttpStatusCode.NotFound
        assertFailsWith<PicfortServerException.Other> { people.faceThumbnailJpeg("1") }
        online = false
        assertFailsWith<PicfortServerException.Other> { people.namedPeople() }
    }

    @Test
    fun `a face becomes a square of 256 pixels`() {
        val jpeg = assertNotNull(avatarJpeg(photo(400.0, 300.0)))
        assertEquals(256.0 to 256.0, UIImage(data = jpeg.toData()).size.useContents { width to height })
    }

    private fun photo(width: Double, height: Double): ByteArray {
        val format = UIGraphicsImageRendererFormat().apply { scale = 1.0 }
        val data = UIGraphicsImageRenderer(size = CGSizeMake(width, height), format = format)
            .JPEGDataWithCompressionQuality(1.0) { }
        return ByteArray(data.length.toInt()).also { copy ->
            copy.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        }
    }

    private fun ByteArray.toData() = usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
}
