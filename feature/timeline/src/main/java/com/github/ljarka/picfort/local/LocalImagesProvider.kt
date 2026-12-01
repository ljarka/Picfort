package com.github.ljarka.picfort.local

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.github.ljarka.picfort.core.model.localImageUri
import com.github.ljarka.picfort.core.model.localVideoUri
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun localImageUri(id: Long): Uri = com.github.ljarka.picfort.core.model.localImageUri(id)
fun localVideoUri(id: Long): Uri = com.github.ljarka.picfort.core.model.localVideoUri(id)

data class ImageData(
    val id: Long,
    val uri: Uri,
    val fileName: String,
    val dateTaken: Long,
    val width: Int?,
    val height: Int?,
    val isVideo: Boolean = false,
    val durationMs: Long? = null,
    val bucketName: String? = null,
)

private val FILES_URI: Uri get() = MediaStore.Files.getContentUri("external")

private val ALL_SELECTION =
    "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (" +
        "${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"

/**
 * When the photo was taken, in epoch ms. Downloaded or edited files (e.g. a Photoshop export) often
 * have no EXIF date taken, so MediaStore leaves DATE_TAKEN empty; they fall back to the file's
 * DATE_MODIFIED (seconds) instead of disappearing from the timeline.
 */
internal fun effectiveDateTaken(dateTakenMs: Long?, dateModifiedSec: Long?): Long =
    dateTakenMs?.takeIf { it > 0 } ?: ((dateModifiedSec ?: 0L) * 1000L)

/** Reads the phone's photos and videos. Returns nothing if media access isn't granted. */
class LocalImagesProvider {

    /** Every photo and video, newest first (see [effectiveDateTaken]). One query for the whole timeline. */
    suspend fun getAll(context: Context): List<ImageData> {
        if (!hasMediaAccess(context)) return emptyList()
        return withContext(Dispatchers.IO) {
            context.contentResolver.query(
                FILES_URI,
                PROJECTION,
                ALL_SELECTION,
                null,
                null,
            )?.use(::readAll).orEmpty().sortedByDescending { it.dateTaken }
        }
    }

    private fun readAll(cursor: Cursor): List<ImageData> {
        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val nameColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
        val dateColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
        val modifiedColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
        val widthColumn = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
        val heightColumn = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
        val orientationColumn = cursor.getColumnIndex(ORIENTATION)
        val typeColumn = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
        val durationColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
        val bucketColumn = cursor.getColumnIndex(BUCKET_DISPLAY_NAME)
        val items = ArrayList<ImageData>(cursor.count)
        while (cursor.moveToNext()) {
            val id = cursor.getLong(idColumn)
            val isVideo = cursor.getInt(typeColumn) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
            val width = if (widthColumn != -1) cursor.getInt(widthColumn) else 0
            val height = if (heightColumn != -1) cursor.getInt(heightColumn) else 0
            // MediaStore stores the sensor's size; a photo rotated 90° or 270° shows the other way round.
            val sideways = orientationColumn != -1 && cursor.getInt(orientationColumn).let { it == 90 || it == 270 }
            items += ImageData(
                id = id,
                uri = if (isVideo) localVideoUri(id) else localImageUri(id),
                fileName = if (nameColumn != -1) cursor.getString(nameColumn) ?: "" else "",
                dateTaken = effectiveDateTaken(
                    dateTakenMs = cursor.longOrNull(dateColumn),
                    dateModifiedSec = cursor.longOrNull(modifiedColumn),
                ),
                width = if (sideways) height else width,
                height = if (sideways) width else height,
                isVideo = isVideo,
                durationMs = if (durationColumn != -1 &&
                    !cursor.isNull(durationColumn)
                ) {
                    cursor.getLong(durationColumn)
                } else {
                    null
                },
                bucketName = if (bucketColumn != -1) cursor.getString(bucketColumn) else null,
            )
        }
        return items
    }
}

private fun Cursor.longOrNull(column: Int): Long? = if (column == -1 || isNull(column)) null else getLong(column)

/** Images only; `orientation` exists in the Files table on all supported versions. */
@Suppress("DEPRECATION")
private const val ORIENTATION = MediaStore.Images.ImageColumns.ORIENTATION

@Suppress("DEPRECATION")
private const val BUCKET_DISPLAY_NAME = MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME

private val PROJECTION: Array<String> = buildList {
    add(MediaStore.MediaColumns._ID)
    add(MediaStore.MediaColumns.DISPLAY_NAME)
    add(MediaStore.MediaColumns.DATE_TAKEN)
    add(MediaStore.MediaColumns.DATE_MODIFIED)
    add(MediaStore.MediaColumns.WIDTH)
    add(MediaStore.MediaColumns.HEIGHT)
    add(ORIENTATION)
    add(MediaStore.Files.FileColumns.MEDIA_TYPE)
    add(BUCKET_DISPLAY_NAME)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(MediaStore.MediaColumns.DURATION)
}.toTypedArray()
