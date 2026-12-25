package com.github.ljarka.picfort.ui.wall

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.github.ljarka.picfort.core.network.compressImageUri
import com.github.ljarka.picfort.core.server.FormPhoto
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_EDGE = 1920
private const val JPEG_QUALITY = 85

/**
 * Compresses a photo before upload (longest edge 1920 px, JPEG 85%), except a GIF, which goes as it is so the
 * meme stays animated (T-147).
 */
class UriWallPhotos @Inject constructor(@ApplicationContext private val context: Context) : WallPhotos {
    override suspend fun read(address: String): FormPhoto {
        val uri = address.toUri()
        return readGif(uri)?.let { FormPhoto(it, gif = true) }
            ?: FormPhoto(compressImageUri(context, uri, maxEdge = MAX_EDGE, jpegQuality = JPEG_QUALITY))
    }

    /** The file's bytes when [uri] is a GIF no larger than the server takes, else null. */
    private suspend fun readGif(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val header = resolver.openInputStream(uri)?.use { it.readUpTo(4) } ?: return@withContext null
        if (!isGif(header)) return@withContext null
        resolver.openInputStream(uri)?.use { input ->
            val bytes = input.readUpTo(MAX_WALL_PHOTO_BYTES + 1)
            if (bytes.size > MAX_WALL_PHOTO_BYTES) throw IOException("The GIF is larger than 10 MB")
            bytes
        }
    }
}

/** At most [limit] bytes from the stream (`readNBytes` needs API 33). */
internal fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** Photos taken here and pictures from the keyboard; the system may clear it. */
private fun newFile(context: Context, extension: String): File =
    File(File(context.cacheDir, "wall").apply { mkdirs() }, "${UUID.randomUUID()}.$extension")

/**
 * Android's ways to a photo: the photo picker, the camera, and the keyboard, whose GIF or sticker (Gboard) becomes
 * the post's picture: memes (T-147).
 */
@Composable
internal fun rememberComposePhoto(): ComposePhoto {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val address = rememberSaveable { mutableStateOf<String?>(null) }
    val pendingCamera = rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) address.value = uri.toString()
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) address.value = pendingCamera.value
    }
    return remember(context, scope, picker, camera) {
        AndroidComposePhoto(context, scope, address, pendingCamera, picker, camera)
    }
}

private class AndroidComposePhoto(
    private val context: Context,
    private val scope: CoroutineScope,
    address: MutableState<String?>,
    pendingCamera: MutableState<String?>,
    private val picker: ActivityResultLauncher<PickVisualMediaRequest>,
    private val camera: ActivityResultLauncher<Uri>,
) : ComposePhoto {
    override var address by address
        private set
    private var pendingCamera by pendingCamera

    @OptIn(ExperimentalFoundationApi::class)
    override val textField = Modifier.contentReceiver { content ->
        if (!content.hasMediaType(MediaType.Image)) return@contentReceiver content
        content.consume { item ->
            val uri = item.uri ?: return@consume false
            scope.launch { keepKeyboardImage(context, uri)?.let { this@AndroidComposePhoto.address = it.toString() } }
            true
        }
    }

    override fun choose() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    override fun take() {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", newFile(context, "jpg"))
        pendingCamera = uri.toString()
        camera.launch(uri)
    }

    override fun remove() {
        address = null
    }
}

/**
 * Copies an image the keyboard sent (its permission lasts only a moment) into `cache/wall/`;
 * null when it can't be read.
 */
private suspend fun keepKeyboardImage(context: Context, uri: Uri): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readUpTo(MAX_WALL_PHOTO_BYTES + 1) }
        if (bytes == null || bytes.isEmpty() || bytes.size > MAX_WALL_PHOTO_BYTES) return@runCatching null
        val file = newFile(context, if (isGif(bytes)) "gif" else "img")
        file.writeBytes(bytes)
        Uri.fromFile(file)
    }.getOrNull()
}
