package com.github.ljarka.picfort.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.ljarka.picfort.core.ui.page.pageViewModel
import com.github.ljarka.picfort.ui.init.SetupPage
import com.github.ljarka.picfort.ui.init.SetupStep
import com.github.ljarka.picfort.ui.init.SetupViewModel
import com.github.ljarka.picfort.ui.join.PendingJoinLink
import io.ktor.client.HttpClient
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import org.jetbrains.skia.Image
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation

/** Android's setup page (T-058) with the family's QR code (T-148) on an iPhone. */
@Composable
internal fun SetupScreen(http: HttpClient, links: PendingJoinLink, onConnected: (Connection) -> Unit) {
    val setup = remember { IosSetup(http) }
    val viewModel = pageViewModel(setup) { SetupViewModel(setup, links) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.step) { if (state.step == SetupStep.Done) setup.connection?.let(onConnected) }
    val link by viewModel.pendingLink.collectAsStateWithLifecycle()
    LaunchedEffect(link) { if (link != null) viewModel.takePendingLink() }
    val screen = LocalUIViewController.current
    val scanner = remember(screen) { QrScanner(screen) }
    val logo = remember { BitmapPainter(logo()) }
    SetupPage(
        state = state,
        viewModel = viewModel,
        logo = logo,
        addresses = TypedAddresses,
        onScanQr = { scanner.scan(viewModel::onScanned, viewModel::onScanFailed) },
    )
}

/** From `Assets.xcassets`: shared code can't read Android's drawables. */
@OptIn(ExperimentalForeignApi::class)
private fun logo(): ImageBitmap {
    val png = UIImage.imageNamed("Logo")?.let(::UIImagePNGRepresentation)
    val bytes = png?.bytes?.readBytes(png.length.toInt()) ?: return ImageBitmap(1, 1)
    return Image.makeFromEncoded(bytes).toComposeImageBitmap()
}
