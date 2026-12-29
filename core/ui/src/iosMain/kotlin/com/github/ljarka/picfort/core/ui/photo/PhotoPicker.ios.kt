package com.github.ljarka.picfort.core.ui.photo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSItemProvider
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIColor
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIViewController
import platform.darwin.NSObject
import platform.posix.memcpy

/** A GIF, as iOS names file types. */
private const val GIF = "com.compuserve.gif"

/** Says on the screen why there is no photo. */
class PhotoException(message: String) : Exception(message)

/** A photo someone took or chose. Reading it can take a while (iCloud) and throws a [PhotoException]. */
interface PickedPhoto {
    /** Upright whatever its EXIF says, and at most [maxEdge] pixels long. */
    suspend fun jpeg(maxEdge: Double, quality: Double): ByteArray

    /**
     * The file itself when it is a GIF, which would stand still as a JPEG; null for every other photo.
     * Throws [PhotoException] when larger than [maxBytes], without loading it into memory first.
     */
    suspend fun gif(maxBytes: Int = Int.MAX_VALUE): ByteArray? = null
}

/** The two ways to a photo; [onPhoto] gets the one taken or chosen. */
@Composable
fun rememberPhotoPicker(onPhoto: (PickedPhoto) -> Unit): PhotoPicker {
    val screen = LocalUIViewController.current
    val current by rememberUpdatedState(onPhoto)
    return remember(screen) { PhotoPicker(screen) { current(it) } }
}

/** iOS's camera and photo picker over [screen]. They hold their delegates weakly, so this keeps them. */
class PhotoPicker internal constructor(
    private val screen: UIViewController,
    private val onPhoto: (PickedPhoto) -> Unit,
) {
    private val cameraDelegate = CameraDelegate { image -> onPhoto(CameraPhoto(image)) }
    private val libraryDelegate = LibraryDelegate { photo -> onPhoto(LibraryPhoto(photo)) }

    fun take() {
        val camera = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
        // Only the simulator has none.
        if (!UIImagePickerController.isSourceTypeAvailable(camera)) return choose()
        // Without the permission the camera would open black. iOS asks for it the first time by itself.
        val allowed = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
        if (allowed == AVAuthorizationStatusDenied || allowed == AVAuthorizationStatusRestricted) {
            onPhoto(NoCamera)
            return
        }
        val picker = UIImagePickerController().apply {
            sourceType = camera
            delegate = cameraDelegate
        }
        screen.presentViewController(picker, animated = true, completion = null)
    }

    /** The picker runs outside the app: it needs no permission and gives only the chosen photo. */
    fun choose() {
        val configuration = PHPickerConfiguration().apply {
            filter = PHPickerFilter.imagesFilter
            selectionLimit = 1
        }
        val picker = PHPickerViewController(configuration).apply { delegate = libraryDelegate }
        screen.presentViewController(picker, animated = true, completion = null)
    }
}

private class CameraDelegate(private val onImage: (UIImage?) -> Unit) :
    NSObject(),
    UIImagePickerControllerDelegateProtocol,
    UINavigationControllerDelegateProtocol {

    override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        onImage(didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage)
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) =
        picker.dismissViewControllerAnimated(true, completion = null)
}

private class LibraryDelegate(private val onChosen: (NSItemProvider) -> Unit) :
    NSObject(),
    PHPickerViewControllerDelegateProtocol {

    /** Nothing is chosen when the picker was cancelled. */
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        (didFinishPicking.firstOrNull() as? PHPickerResult)?.let { onChosen(it.itemProvider) }
    }
}

private object NoCamera : PickedPhoto {
    override suspend fun jpeg(maxEdge: Double, quality: Double): ByteArray =
        throw PhotoException("Picfort may not use the camera. Allow it in Settings.")
}

private class CameraPhoto(private val image: UIImage?) : PickedPhoto {
    override suspend fun jpeg(maxEdge: Double, quality: Double) = jpegOf(image, maxEdge, quality)
}

private class LibraryPhoto(private val file: NSItemProvider) : PickedPhoto {
    /** The photo as it is stored, HEIC too. */
    override suspend fun jpeg(maxEdge: Double, quality: Double) =
        jpegOf(file.load("public.image")?.let { UIImage(data = it) }, maxEdge, quality)

    override suspend fun gif(maxBytes: Int): ByteArray? {
        if (!file.hasItemConformingToTypeIdentifier(GIF)) return null
        return file.loadFile(GIF, maxBytes) ?: throw unreadable()
    }
}

private fun unreadable() = PhotoException("Couldn't read the photo")

private fun tooLarge(maxBytes: Int): PhotoException {
    val mb = maxBytes / (1024 * 1024)
    return PhotoException(if (mb > 0) "The GIF is larger than $mb MB" else "The GIF is too large")
}

/** The file as [type]. One that is only in iCloud is downloaded first. */
private suspend fun NSItemProvider.load(type: String): NSData? = suspendCancellableCoroutine { waiting ->
    val loading = loadDataRepresentationForTypeIdentifier(type) { data, _ ->
        if (waiting.isActive) waiting.resume(data)
    }
    waiting.invokeOnCancellation { loading.cancel() }
}

/** Reads the file as [type] only if its size is at most [maxBytes]. */
private suspend fun NSItemProvider.loadFile(type: String, maxBytes: Int): ByteArray? =
    suspendCancellableCoroutine { waiting ->
        val loading = loadFileRepresentationForTypeIdentifier(type) { url, _ ->
            if (!waiting.isActive) return@loadFileRepresentationForTypeIdentifier
            waiting.resumeWith(runCatching { url?.let { readFileUpTo(it, maxBytes) } })
        }
        waiting.invokeOnCancellation { loading.cancel() }
    }

/** Checks file size on disk before loading into memory. */
@OptIn(ExperimentalForeignApi::class)
internal fun readFileUpTo(url: NSURL, maxBytes: Int): ByteArray? {
    val path = url.path ?: return null
    val size = (NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)?.get(NSFileSize) as? NSNumber)
        ?.longLongValue
    if (size != null && size > maxBytes.toLong()) throw tooLarge(maxBytes)
    val data = NSData.dataWithContentsOfURL(url) ?: return null
    if (data.length > maxBytes.toULong()) throw tooLarge(maxBytes)
    return data.toByteArray()
}

private suspend fun jpegOf(image: UIImage?, maxEdge: Double, quality: Double): ByteArray =
    withContext(Dispatchers.Default) { image?.let { uprightJpeg(it, maxEdge, quality) } ?: throw unreadable() }

/** Drawn again, so upright whatever its EXIF says, and at most [maxEdge] pixels long. */
@OptIn(ExperimentalForeignApi::class)
internal fun uprightJpeg(image: UIImage, maxEdge: Double, quality: Double): ByteArray? {
    val (width, height) = image.size.useContents { width * image.scale to height * image.scale }
    val longest = max(width, height)
    if (longest <= 0.0) return null
    val scale = min(1.0, maxEdge / longest)
    val newWidth = max(1.0, round(width * scale))
    val newHeight = max(1.0, round(height * scale))
    val rect = CGRectMake(0.0, 0.0, newWidth, newHeight)
    val format = UIGraphicsImageRendererFormat().apply {
        this.scale = 1.0
        opaque = true
    }
    return UIGraphicsImageRenderer(size = CGSizeMake(newWidth, newHeight), format = format)
        .JPEGDataWithCompressionQuality(quality) { context ->
            UIColor.whiteColor.setFill()
            context?.fillRect(rect)
            image.drawInRect(rect)
        }
        .toByteArray()
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray? {
    if (length == 0uL) return null
    return ByteArray(length.toInt()).also { copy -> copy.usePinned { memcpy(it.addressOf(0), bytes, length) } }
}
