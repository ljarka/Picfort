package com.github.ljarka.picfort.ios

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Color
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image

/** Moving GIFs on the Wall. */
class GifDecoderTest {
    /** Two pixels, two frames of 20 ms without an end: red, then blue. */
    private val gif = Base64.decode(
        "R0lGODlhAgABAIEAAP8AAAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQAAgAAACwAAAAAAgABAAAIBQABAAgIACH5BAECAAEA" +
            "LAAAAAACAAEAgQAA/wAAAAAAAAAAAAgFAAEACAgAOw==",
    )

    private fun frames() = GifFrames(Codec.makeFromData(Data.makeFromBytes(gif)))

    private fun color(draw: (Canvas) -> Unit): Int {
        val bitmap = Bitmap().apply { allocN32Pixels(2, 1) }
        draw(Canvas(bitmap))
        return bitmap.getColor(0, 0)
    }

    private fun color(image: Image) = color { it.drawImage(image, 0f, 0f) }

    @Test
    fun `every frame is read also after starting again`() {
        val frames = frames()
        assertEquals(2, frames.count)
        assertEquals(20, frames.pauseMillis(0))
        assertEquals(listOf(Color.RED, Color.BLUE, Color.RED), listOf(0, 1, 0).map { color(frames.read(it)) })
    }

    @Test
    fun `it moves while it is drawn`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val image = GifImage(frames(), scope, standsStill = { false })
        val seen = mutableSetOf<Int>()
        withTimeout(10.seconds) {
            while (seen.size < 2) {
                seen += color(image::draw)
                delay(5.milliseconds)
            }
        }
        scope.cancel()
        assertEquals(setOf(Color.RED, Color.BLUE), seen)
    }

    @Test
    fun `with Reduce Motion it stands still`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val image = GifImage(frames(), scope, standsStill = { true })
        assertEquals(Color.RED, color(image::draw))
        assertTrue(scope.coroutineContext[Job]!!.children.none())
        scope.cancel()
    }
}
