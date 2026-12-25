package com.github.ljarka.picfort.ios

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureMetadataOutput
import platform.AVFoundation.AVCaptureMetadataOutputObjectsDelegateProtocol
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMetadataMachineReadableCodeObject
import platform.AVFoundation.AVMetadataObjectTypeQRCode
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.UIKit.UIAction
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIBarButtonSystemItem
import platform.UIKit.UIColor
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UINavigationController
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.navigationItem
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create

private const val NO_PERMISSION =
    "Picfort may not use the camera. Allow it in Settings, or scan the code with the Camera app."

/** Reads the family's QR code over [screen]: what the Google code scanner does on Android (ADR 0026). */
internal class QrScanner(private val screen: UIViewController) {
    /** One of them runs, on the main thread; neither does when the person cancels. */
    fun scan(onScanned: (String?) -> Unit, onFailed: (String) -> Unit) {
        val status = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
        if (status == AVAuthorizationStatusDenied || status == AVAuthorizationStatusRestricted) {
            return onFailed(NO_PERMISSION)
        }
        // Asks only the first time. The answer comes on a thread of its own.
        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { allowed ->
            dispatch_async(dispatch_get_main_queue()) {
                if (allowed) open(onScanned, onFailed) else onFailed(NO_PERMISSION)
            }
        }
    }

    private fun open(onScanned: (String?) -> Unit, onFailed: (String) -> Unit) {
        val session = AVCaptureSession()
        val codes = AVCaptureMetadataOutput()
        if (!session.addCameraAnd(codes)) return onFailed("This device has no camera to scan with")
        val page = ScannerPage(session, codes, onScanned)
        val navigation = UINavigationController(rootViewController = page).apply {
            modalPresentationStyle = UIModalPresentationFullScreen
            // Light buttons over the camera's picture.
            overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
            // Held weakly; the page lives as long as it is in here.
            delegate = page.portrait
        }
        screen.presentViewController(navigation, animated = true, completion = null)
    }
}

/** False without a camera: only the simulator has none. */
@OptIn(ExperimentalForeignApi::class)
private fun AVCaptureSession.addCameraAnd(codes: AVCaptureMetadataOutput): Boolean {
    val camera = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) ?: return false
    val input = AVCaptureDeviceInput.deviceInputWithDevice(camera, error = null) ?: return false
    if (!canAddInput(input) || !canAddOutput(codes)) return false
    addInput(input)
    addOutput(codes)
    // Known only once the output has a camera.
    if (AVMetadataObjectTypeQRCode !in codes.availableMetadataObjectTypes) return false
    codes.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)
    return true
}

/** The camera's picture, until it sees a QR code or the person cancels. */
@OptIn(ExperimentalForeignApi::class)
private class ScannerPage(
    private val session: AVCaptureSession,
    codes: AVCaptureMetadataOutput,
    private val onScanned: (String?) -> Unit,
) : UIViewController(nibName = null, bundle = null) {
    val portrait = PortraitOnly()
    private val picture = AVCaptureVideoPreviewLayer(session = session)

    /** Starting and stopping the camera blocks, so never on the main thread, and always in order. */
    private val camera = dispatch_queue_create("picfort.qr-scanner", null)
    private val reader = QrReader(::close)

    init {
        codes.setMetadataObjectsDelegate(reader, queue = dispatch_get_main_queue())
        navigationItem.title = "Scan the family's QR code"
        navigationItem.leftBarButtonItem = UIBarButtonItem(
            barButtonSystemItem = UIBarButtonSystemItem.UIBarButtonSystemItemCancel,
            primaryAction = UIAction.actionWithHandler { close(code = null) },
        )
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.blackColor
        picture.videoGravity = AVLayerVideoGravityResizeAspectFill
        view.layer.addSublayer(picture)
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        picture.frame = view.bounds
    }

    override fun viewWillAppear(animated: Boolean) {
        super.viewWillAppear(animated)
        dispatch_async(camera) { session.startRunning() }
    }

    override fun viewDidDisappear(animated: Boolean) {
        super.viewDidDisappear(animated)
        dispatch_async(camera) { session.stopRunning() }
    }

    /** With the [code] that was read, or null when cancelled. */
    private fun close(code: String?) {
        reader.stop()
        // Its action holds this page, and neither Kotlin nor iOS frees a circle that goes through both.
        navigationItem.leftBarButtonItem = null
        dismissViewControllerAnimated(true) { if (code != null) onScanned(code) }
    }
}

/** The camera's picture doesn't turn with the phone, so neither does its page. */
private class PortraitOnly :
    NSObject(),
    UINavigationControllerDelegateProtocol {
    override fun navigationControllerSupportedInterfaceOrientations(
        navigationController: UINavigationController,
    ): UIInterfaceOrientationMask = UIInterfaceOrientationMaskPortrait
}

/** The same code comes many times a second: only the first one counts. */
private class QrReader(private var onCode: ((String?) -> Unit)?) :
    NSObject(),
    AVCaptureMetadataOutputObjectsDelegateProtocol {

    override fun captureOutput(
        output: AVCaptureOutput,
        didOutputMetadataObjects: List<*>,
        fromConnection: AVCaptureConnection,
    ) {
        val code = didOutputMetadataObjects.firstNotNullOfOrNull {
            (it as? AVMetadataMachineReadableCodeObject)?.stringValue
        }
        if (code != null) onCode?.invoke(code)
    }

    fun stop() {
        onCode = null
    }
}
