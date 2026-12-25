package com.github.ljarka.picfort.core.ui.photo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.create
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
}
