package com.github.ljarka.picfort.ui.shopping

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import com.github.ljarka.picfort.core.network.PicfortServerException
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
import platform.Foundation.NSItemProvider
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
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

/** As on Android: receipts need readable small print. */
private const val MAX_EDGE = 2400.0
private const val JPEG_QUALITY = 0.9

/** The two ways to a receipt's photo; [onPhoto] gets what makes the JPEG. */
@Composable
internal fun rememberReceiptPhoto(onPhoto: (suspend () -> ByteArray) -> Unit): ReceiptPhoto {
    val screen = LocalUIViewController.current
    val current by rememberUpdatedState(onPhoto)
    return remember(screen) { ReceiptPhoto(screen) { current(it) } }
}

/** iOS's camera and photo picker over [screen]. They hold their delegates weakly, so this keeps them. */
internal class ReceiptPhoto(
    private val screen: UIViewController,
    private val onPhoto: (suspend () -> ByteArray) -> Unit,
) {
    private val cameraDelegate = CameraDelegate { image -> onPhoto { jpegOf(image) } }
    private val libraryDelegate = LibraryDelegate { photo -> onPhoto { jpegOf(photo.loadImage()) } }

    fun take() {
        val camera = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
        // Only the simulator has none.
        if (!UIImagePickerController.isSourceTypeAvailable(camera)) return choose()
        // Without the permission the camera would open black. iOS asks for it the first time by itself.
        val allowed = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
        if (allowed == AVAuthorizationStatusDenied || allowed == AVAuthorizationStatusRestricted) {
            onPhoto { throw PicfortServerException.Other("Picfort may not use the camera. Allow it in Settings.") }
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

/** The photo as it is stored, HEIC too. One that is only in iCloud is downloaded first. */
private suspend fun NSItemProvider.loadImage(): UIImage? = suspendCancellableCoroutine { waiting ->
    val loading = loadDataRepresentationForTypeIdentifier("public.image") { data, _ ->
        waiting.resume(data?.let { UIImage(data = it) })
    }
    waiting.invokeOnCancellation { loading.cancel() }
}

private suspend fun jpegOf(image: UIImage?): ByteArray = withContext(Dispatchers.Default) {
    image?.let(::uprightJpeg) ?: throw PicfortServerException.Other("Couldn't read the photo")
}

/** Drawn again, so upright whatever its EXIF says, and at most [MAX_EDGE] pixels long. */
@OptIn(ExperimentalForeignApi::class)
internal fun uprightJpeg(image: UIImage): ByteArray? {
    val (width, height) = image.size.useContents { width * image.scale to height * image.scale }
    val longest = max(width, height)
    if (longest <= 0.0) return null
    val scale = min(1.0, MAX_EDGE / longest)
    val (newWidth, newHeight) = round(width * scale) to round(height * scale)
    val format = UIGraphicsImageRendererFormat().apply {
        this.scale = 1.0
        opaque = true
    }
    return UIGraphicsImageRenderer(size = CGSizeMake(newWidth, newHeight), format = format)
        .JPEGDataWithCompressionQuality(JPEG_QUALITY) { _ ->
            image.drawInRect(CGRectMake(0.0, 0.0, newWidth, newHeight))
        }
        .toByteArray()
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray? {
    if (length == 0uL) return null
    return ByteArray(length.toInt()).also { copy -> copy.usePinned { memcpy(it.addressOf(0), bytes, length) } }
}
