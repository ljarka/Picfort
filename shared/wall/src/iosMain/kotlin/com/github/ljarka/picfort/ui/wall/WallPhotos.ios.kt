package com.github.ljarka.picfort.ui.wall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.github.ljarka.picfort.core.server.FormPhoto
import com.github.ljarka.picfort.core.ui.photo.PhotoException
import com.github.ljarka.picfort.core.ui.photo.PhotoPicker
import com.github.ljarka.picfort.core.ui.photo.PickedPhoto
import com.github.ljarka.picfort.core.ui.photo.rememberPhotoPicker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

/** As on Android. */
private const val MAX_EDGE = 1920.0
private const val JPEG_QUALITY = 0.85
private const val FILE = "file://"

/** Photos chosen for a post, as they will be sent, until the next start or sign-out. */
internal class FileWallPhotos(private val folder: Path = NSTemporaryDirectory().toPath() / "wall") : WallPhotos {
    private val files = FileSystem.SYSTEM

    init {
        delete()
    }

    /** A smaller JPEG, or a GIF as it is, so that it still moves. Returns the address it shows at. */
    suspend fun save(photo: PickedPhoto): String = withContext(Dispatchers.Default) {
        val gif = photo.gif(MAX_WALL_PHOTO_BYTES)
        if (gif != null && gif.size > MAX_WALL_PHOTO_BYTES) throw PhotoException("The GIF is larger than 10 MB")
        val bytes = gif ?: photo.jpeg(MAX_EDGE, JPEG_QUALITY)
        val file = folder / NSUUID().UUIDString
        try {
            files.createDirectories(folder)
            files.write(file) { write(bytes) }
        } catch (_: IOException) {
            throw PhotoException("Couldn't save the photo")
        }
        "$FILE$file"
    }

    override suspend fun read(address: String): FormPhoto = withContext(Dispatchers.Default) {
        val bytes = files.read(address.removePrefix(FILE).toPath()) { readByteArray() }
        FormPhoto(bytes, gif = isGif(bytes))
    }

    fun delete() {
        try {
            files.deleteRecursively(folder)
        } catch (_: IOException) {
            // iOS empties this folder by itself, too.
        }
    }
}

/** iOS's ways to a photo: its photo picker and the camera. */
@Composable
internal fun rememberComposePhoto(files: FileWallPhotos): ComposePhoto {
    val scope = rememberCoroutineScope()
    val chosen = remember(files, scope) { ChosenPhoto(files, scope) }
    val picker = rememberPhotoPicker(chosen::load)
    return remember(chosen, picker) { IosComposePhoto(chosen, picker) }
}

@Stable
internal class ChosenPhoto(private val files: FileWallPhotos, private val scope: CoroutineScope) {
    var address by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null

    /** The photo chosen before stays until the new one is here. */
    fun load(photo: PickedPhoto) {
        job?.cancel()
        loading = true
        error = null
        job = scope.launch {
            try {
                address = files.save(photo)
            } catch (e: PhotoException) {
                error = e.message
            }
            loading = false
        }
    }

    fun clear() {
        job?.cancel()
        address = null
        loading = false
        error = null
    }
}

private class IosComposePhoto(private val chosen: ChosenPhoto, private val picker: PhotoPicker) : ComposePhoto {
    override val address get() = chosen.address
    override val loading get() = chosen.loading
    override val error get() = chosen.error

    override fun choose() = picker.choose()

    override fun take() = picker.take()

    override fun remove() = chosen.clear()
}
