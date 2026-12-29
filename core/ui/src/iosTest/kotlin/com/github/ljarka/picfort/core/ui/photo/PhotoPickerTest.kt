package com.github.ljarka.picfort.core.ui.photo

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.writeToURL
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageOrientation

/** A photo on its way to the server. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class PhotoPickerTest {

    private fun photo(width: Double, height: Double): UIImage {
        val format = UIGraphicsImageRendererFormat().apply { scale = 1.0 }
        return UIGraphicsImageRenderer(size = CGSizeMake(width, height), format = format).imageWithActions { }
    }

    /** Width and height of the JPEG, and whether it still has to be turned. */
    private fun sent(image: UIImage): Triple<Double, Double, UIImageOrientation> {
        val bytes = assertNotNull(uprightJpeg(image, maxEdge = 2400.0, quality = 0.9))
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        val jpeg = UIImage(data = data)
        return jpeg.size.useContents { Triple(width, height, jpeg.imageOrientation) }
    }

    @Test
    fun `a long photo gets smaller and a small one stays`() {
        val up = UIImageOrientation.UIImageOrientationUp
        assertEquals(Triple(1800.0, 2400.0, up), sent(photo(3000.0, 4000.0)))
        assertEquals(Triple(300.0, 400.0, up), sent(photo(300.0, 400.0)))
    }

    @Test
    fun `a sideways photo is sent upright`() {
        val sideways = UIImage(
            cGImage = assertNotNull(photo(400.0, 300.0).CGImage),
            scale = 1.0,
            orientation = UIImageOrientation.UIImageOrientationRight,
        )
        assertEquals(Triple(300.0, 400.0, UIImageOrientation.UIImageOrientationUp), sent(sideways))
    }

    @Test
    fun `a very thin photo keeps at least one pixel on the short edge`() {
        val bytes = assertNotNull(uprightJpeg(photo(10_000.0, 1.0), maxEdge = 1920.0, quality = 0.85))
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        val jpeg = UIImage(data = data)
        val (w, h) = jpeg.size.useContents { width to height }
        assertEquals(1920.0 to 1.0, w to h)
    }

    @Test
    fun `a transparent photo gets a white background instead of black`() {
        val format = UIGraphicsImageRendererFormat().apply {
            scale = 1.0
            opaque = false
        }
        val transparent = UIGraphicsImageRenderer(size = CGSizeMake(16.0, 16.0), format = format).imageWithActions { }
        val bytes = assertNotNull(uprightJpeg(transparent, maxEdge = 100.0, quality = 1.0))
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        val cgImage = assertNotNull(UIImage(data = data).CGImage)
        val pixel = ByteArray(4)
        val colorSpace = assertNotNull(CGColorSpaceCreateDeviceRGB())
        try {
            pixel.usePinned { pinned ->
                val context = assertNotNull(
                    CGBitmapContextCreate(
                        data = pinned.addressOf(0),
                        width = 1u,
                        height = 1u,
                        bitsPerComponent = 8u,
                        bytesPerRow = 4u,
                        space = colorSpace,
                        bitmapInfo = CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
                    ),
                )
                try {
                    CGContextDrawImage(context, CGRectMake(0.0, 0.0, 1.0, 1.0), cgImage)
                } finally {
                    CGContextRelease(context)
                }
            }
        } finally {
            CGColorSpaceRelease(colorSpace)
        }
        val r = pixel[0].toInt() and 0xFF
        val g = pixel[1].toInt() and 0xFF
        val b = pixel[2].toInt() and 0xFF
        assertTrue(r > 240 && g > 240 && b > 240, "expected white background, got ($r, $g, $b)")
    }

    @Test
    fun `an oversized file is rejected before loading into memory`() {
        val url = NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString + ".gif")
        try {
            val content = ByteArray(100) { it.toByte() }
            val data = content.usePinned { NSData.create(bytes = it.addressOf(0), length = content.size.toULong()) }
            assertTrue(data.writeToURL(url, atomically = true))
            assertContentEquals(content, readFileUpTo(url, maxBytes = 100))
            assertFailsWith<PhotoException> { readFileUpTo(url, maxBytes = 99) }
        } finally {
            NSFileManager.defaultManager.removeItemAtURL(url, error = null)
        }
    }
}
