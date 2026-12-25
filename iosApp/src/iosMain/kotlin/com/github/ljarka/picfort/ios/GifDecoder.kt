package com.github.ljarka.picfort.ios

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.Canvas
import coil3.Image
import coil3.ImageLoader
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.encodeUtf8
import okio.use
import org.jetbrains.skia.AnimationDisposalMode
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

private val GIF_HEADER = "GIF8".encodeUtf8()

/** Browsers slow down GIFs that ask for (almost) no pause; people make them for browsers. */
private const val SHORTEST_PAUSE_MILLIS = 11
private const val DEFAULT_PAUSE_MILLIS = 100

/** Moving GIFs: Coil has them only on Android and would show the first frame here. */
internal class GifDecoder(private val source: ImageSource) : Decoder {
    override suspend fun decode(): DecodeResult {
        val bytes = source.source().use { it.readByteArray() }
        val image = GifImage(GifFrames(Codec.makeFromData(Data.makeFromBytes(bytes))))
        return DecodeResult(image, isSampled = false)
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? =
            if (result.source.source().rangeEquals(0, GIF_HEADER)) GifDecoder(result.source) else null
    }
}

/**
 * A GIF that moves while something draws it: each drawing prepares the next frame, and showing that one makes Compose
 * draw again. Off the screen nothing draws, so nothing runs. With "Reduce Motion" on, it stands still.
 */
internal class GifImage(
    private val frames: GifFrames,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val standsStill: () -> Boolean = { UIAccessibilityIsReduceMotionEnabled() },
) : Image {
    private var shown by mutableStateOf(frames.read(0))
    private var next: Job? = null
    private var roundsLeft = frames.rounds

    /** The frame on the screen. */
    var frame = 0
        private set

    override val width = frames.width
    override val height = frames.height

    /** The frame shown and the one being prepared. */
    override val size = 2 * 4L * width * height

    /** Two views of one GIF show the same frame. */
    override val shareable = true

    override fun draw(canvas: Canvas) {
        canvas.drawImage(shown, 0f, 0f)
        if (frames.count > 1 && next?.isActive != true && !standsStill()) next = scope.launch { showNext() }
    }

    private suspend fun showNext() {
        val following = (frame + 1) % frames.count
        if (following == 0 && roundsLeft == 0) return
        val drawn = TimeSource.Monotonic.markNow()
        // A damaged GIF stops at its last good frame.
        val image = withContext(Dispatchers.Default) { runCatching { frames.read(following) }.getOrNull() } ?: return
        delay(frames.pauseMillis(frame).milliseconds - drawn.elapsedNow())
        if (following == 0 && roundsLeft > 0) roundsLeft--
        val before = shown
        frame = following
        shown = image
        // Freed now: Kotlin doesn't see how large the pixels are and would let them pile up.
        before.close()
    }
}

/** Reads the frames of a GIF; most of them change only a part of the one before. */
internal class GifFrames(private val codec: Codec) {
    val width = codec.width
    val height = codec.height
    val count = codec.frameCount

    /** How many times it starts again; negative is without an end. */
    val rounds = codec.repetitionCount

    private val pixels = Bitmap().apply { allocPixels(ImageInfo.makeN32Premul(codec.width, codec.height)) }
    private var last = -1

    fun pauseMillis(frame: Int): Int =
        codec.getFrameInfo(frame).duration.let { if (it < SHORTEST_PAUSE_MILLIS) DEFAULT_PAUSE_MILLIS else it }

    fun read(frame: Int): SkiaImage {
        if (count > 1) codec.readPixels(pixels, frame, startingPoint(frame)) else codec.readPixels(pixels)
        last = frame
        return SkiaImage.makeFromBitmap(pixels)
    }

    /** The frame [pixels] hold when Skia can draw [frame] over it, else -1: Skia then draws the ones it needs. */
    private fun startingPoint(frame: Int): Int {
        val needed = codec.getFrameInfo(frame).requiredFrame
        val usable = needed >= 0 && last in needed until frame &&
            codec.getFrameInfo(last).disposalMethod != AnimationDisposalMode.RESTORE_PREVIOUS
        return if (usable) last else -1
    }
}
