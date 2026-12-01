package com.github.ljarka.picfort.backup.share

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val TAG = "SharedFiles"
private const val MANIFEST = "batch.json"

/** A shared photo or video copied into the app's cache, waiting for upload. */
@Serializable
data class SharedFile(
    val path: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    /** Epoch ms; 0 when unknown. Immich prefers the file's own EXIF date anyway. */
    val takenAt: Long,
    val modifiedAt: Long,
)

@Serializable
data class ShareBatch(val files: List<SharedFile>)

/** Only photos and videos go to Immich. */
fun isShareableMime(mime: String?): Boolean = mime != null && (mime.startsWith("image/") || mime.startsWith("video/"))

/** A display name safe as a file name in the cache; never empty. */
fun safeFileName(name: String?, fallback: String): String =
    name?.substringAfterLast('/')?.replace(Regex("[\\\\:*?\"<>|\\u0000-\\u001f]"), "_")?.trim()
        ?.takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: fallback

/**
 * "Share → Upload to Picfort" (T-119). Read access to shared content:// files ends with the
 * receiving activity, so they are copied into the cache first; the upload worker reads the copies.
 */
class SharedFiles @Inject constructor(@ApplicationContext private val context: Context) {

    private val root get() = File(context.cacheDir, "share-upload")

    /** Copies [uris] into a new batch folder. Null when none of them is a photo or video. */
    suspend fun stage(uris: List<Uri>, intentType: String?): File? = withContext(Dispatchers.IO) {
        val dir = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        val files = uris.distinct().mapIndexedNotNull { i, uri ->
            try {
                copy(uri, intentType, dir, i)
            } catch (e: IOException) {
                Log.w(TAG, "Can't read a shared file", e)
                null
            } catch (e: SecurityException) {
                Log.w(TAG, "No access to a shared file", e)
                null
            }
        }
        if (files.isEmpty()) {
            dir.deleteRecursively()
            return@withContext null
        }
        File(dir, MANIFEST).writeText(Json.encodeToString(ShareBatch(files)))
        dir
    }

    fun read(dir: File): ShareBatch? = File(dir, MANIFEST).takeIf { it.isFile }
        ?.let { runCatching { Json.decodeFromString<ShareBatch>(it.readText()) }.getOrNull() }

    fun delete(dir: File) {
        if (dir.parentFile == root) dir.deleteRecursively()
    }

    private fun copy(uri: Uri, intentType: String?, dir: File, index: Int): SharedFile? {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: intentType
        if (mime == null || !isShareableMime(mime)) return null
        val meta = Meta.of(context, uri)
        val name = safeFileName(meta.name ?: uri.lastPathSegment, "shared-$index")
        val target = File(dir, "$index-$name")
        val input = resolver.openInputStream(uri) ?: return null
        input.use { inp -> target.outputStream().use { inp.copyTo(it, 64 * 1024) } }
        return SharedFile(
            path = target.absolutePath,
            name = name,
            mimeType = mime,
            size = target.length(),
            takenAt = meta.takenAt,
            modifiedAt = meta.modifiedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
        )
    }

    private data class Meta(val name: String?, val takenAt: Long, val modifiedAt: Long) {
        companion object {
            /** What the sending app tells about the file; the columns differ between providers. */
            fun of(context: Context, uri: Uri): Meta = try {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    fun long(column: String) = c.getColumnIndex(column).takeIf { it >= 0 && !c.isNull(it) }
                        ?.let(c::getLong)
                    val name = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(c::getString)
                    val taken = long(MediaStore.MediaColumns.DATE_TAKEN) ?: 0L
                    val modified = long(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        ?: long(MediaStore.MediaColumns.DATE_MODIFIED)?.times(1000) // seconds in MediaStore
                        ?: 0L
                    Meta(name, taken, modified)
                }
            } catch (e: Exception) {
                Log.w(TAG, "No metadata for a shared file", e)
                null
            } ?: Meta(null, 0, 0)
        }
    }
}
