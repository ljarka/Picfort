package com.github.ljarka.picfort.ui.family

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerUrlStore
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Reads recognised people and face thumbnails from the caller's Immich library (shared by T-032
 * and T-030). AuthInterceptor attaches the caller's Immich token to requests under [ServerUrlStore].
 */
@Singleton
class PeopleApi @Inject constructor(
    private val client: OkHttpClient,
    private val serverUrlStore: ServerUrlStore,
    private val json: Json,
) : PeopleSource {

    override suspend fun namedPeople(): List<ImmichPersonItem> = withContext(Dispatchers.IO) {
        val base = serverUrlStore.serverUrl.trimEnd('/')
        val url = "$base/api/people?withHidden=false".toHttpUrlOrNull()
            ?: throw PicfortServerException.Other("Invalid Immich server URL")
        val raw = getString(url.toString())
        parseNamedPeople(raw, base, json)
    }

    override suspend fun faceThumbnailJpeg(personId: String): ByteArray = withContext(Dispatchers.IO) {
        val base = serverUrlStore.serverUrl.trimEnd('/')
        val bytes = getBytes("$base/api/people/$personId/thumbnail")
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw PicfortServerException.Other("Couldn't decode the face thumbnail from Immich")
        val square = cropSquareAndResize(decoded, AVATAR_PX)
        ByteArrayOutputStream().use { out ->
            square.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
    }

    private fun getString(url: String): String {
        try {
            client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw PicfortServerException.Other("Immich returned HTTP ${resp.code}")
                }
                return resp.body.string()
            }
        } catch (e: IOException) {
            throw PicfortServerException.Other("Couldn't reach Immich: ${e.message}")
        }
    }

    private fun getBytes(url: String): ByteArray {
        try {
            client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw PicfortServerException.Other("Immich returned HTTP ${resp.code}")
                }
                return resp.body.bytes()
            }
        } catch (e: IOException) {
            throw PicfortServerException.Other("Couldn't reach Immich: ${e.message}")
        }
    }

    private companion object {
        const val JPEG_QUALITY = 90

        fun cropSquareAndResize(bitmap: Bitmap, sizePx: Int): Bitmap {
            val side = min(bitmap.width, bitmap.height)
            val x = (bitmap.width - side) / 2
            val y = (bitmap.height - side) / 2
            val square = if (x == 0 && y == 0 && bitmap.width == bitmap.height) {
                bitmap
            } else {
                Bitmap.createBitmap(bitmap, x, y, side, side)
            }
            return if (square.width == sizePx && square.height == sizePx) {
                square
            } else {
                Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
            }
        }
    }
}
