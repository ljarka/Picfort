package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.ServerAccess
import com.github.ljarka.picfort.core.server.serverUrl
import com.github.ljarka.picfort.ui.family.AVATAR_PX
import com.github.ljarka.picfort.ui.family.ImmichPersonItem
import com.github.ljarka.picfort.ui.family.PeopleSource
import com.github.ljarka.picfort.ui.family.parseNamedPeople
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.appendPathSegments
import io.ktor.http.isSuccess
import kotlin.math.min
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.posix.memcpy

private const val JPEG_QUALITY = 0.9

/** The people recognised in my Immich photos: what `PeopleApi` is on Android. Immich never gets the Picfort key. */
internal class ImmichPeople(private val http: HttpClient, private val access: () -> ServerAccess) : PeopleSource {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun namedPeople(): List<ImmichPersonItem> {
        val answer = ask("people", query = "withHidden" to "false").bodyAsText()
        return try {
            parseNamedPeople(answer, access().address, json)
        } catch (_: IllegalArgumentException) {
            throw PicfortServerException.Other("Immich sent something else than people")
        }
    }

    override suspend fun faceThumbnailJpeg(personId: String): ByteArray {
        val photo = ask("people", personId, "thumbnail").bodyAsBytes()
        return withContext(Dispatchers.Default) { avatarJpeg(photo) }
            ?: throw PicfortServerException.Other("Couldn't decode the face thumbnail from Immich")
    }

    private suspend fun ask(vararg path: String, query: Pair<String, String>? = null): HttpResponse {
        val access = access()
        val base = serverUrl(access.address) ?: throw PicfortServerException.Other("Invalid Immich server URL")
        val answer = try {
            http.get(base) {
                url.appendPathSegments("api", *path)
                query?.let { (name, value) -> url.parameters.append(name, value) }
                bearerAuth(access.token)
            }
        } catch (e: IOException) {
            throw PicfortServerException.Other("Couldn't reach Immich: ${e.message}")
        }
        if (!answer.status.isSuccess()) {
            throw PicfortServerException.Other("Immich returned HTTP ${answer.status.value}")
        }
        return answer
    }
}

/** The middle square of [photo], [AVATAR_PX] wide, or null when it isn't one. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal fun avatarJpeg(photo: ByteArray): ByteArray? {
    if (photo.isEmpty()) return null
    val data = photo.usePinned { NSData.create(bytes = it.addressOf(0), length = photo.size.toULong()) }
    val image = UIImage.imageWithData(data) ?: return null
    val (width, height) = image.size.useContents { width to height }
    val shorter = min(width, height)
    if (shorter <= 0.0) return null
    val side = AVATAR_PX.toDouble()
    val (drawnWidth, drawnHeight) = width * side / shorter to height * side / shorter
    val format = UIGraphicsImageRendererFormat().apply {
        scale = 1.0
        opaque = true
    }
    val jpeg = UIGraphicsImageRenderer(size = CGSizeMake(side, side), format = format)
        .JPEGDataWithCompressionQuality(JPEG_QUALITY) { _ ->
            image.drawInRect(
                CGRectMake((side - drawnWidth) / 2, (side - drawnHeight) / 2, drawnWidth, drawnHeight),
            )
        }
    if (jpeg.length == 0uL) return null
    return ByteArray(jpeg.length.toInt()).also { copy ->
        copy.usePinned { memcpy(it.addressOf(0), jpeg.bytes, jpeg.length) }
    }
}
