package com.github.ljarka.picfort.core.server

import com.github.ljarka.picfort.core.network.PicfortServerException

/**
 * The Picfort server, without saying how it is called: OkHttp on Android, Ktor on iOS (ADR 0028).
 * Shared code uses this; it never sees the Immich token or the Picfort key.
 */
interface PicfortServer {
    val isConfigured: Boolean

    /** The full address of a [path] the server returned (a photo), or null when no server is set. */
    fun resolve(path: String): String?

    /** 2xx and 304 come back as a [ServerReply]; everything else throws. [notFound] maps a 404. */
    suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply
}

/**
 * [path] is a list of segments, encoded when the request is sent. The body is [json] or [form], never both.
 * With [ifNoneMatch], an ETag, the server answers 304 when nothing has changed since.
 */
data class ServerRequest(
    val method: ServerMethod,
    val path: List<String>,
    val query: Map<String, String> = emptyMap(),
    val json: String? = null,
    val form: PhotoForm? = null,
    val ifNoneMatch: String? = null,
)

/** A form with a photo: [fields], then the [jpeg] as "photo". */
class PhotoForm(val fields: Map<String, String>, val jpeg: ByteArray)

/** What the photo of a [PhotoForm] is called; the server makes up its own name. */
const val PHOTO_FILE_NAME = "photo.jpg"

enum class ServerMethod { GET, POST, PUT, PATCH, DELETE }

data class ServerReply(val code: Int, val body: String, val etag: String?)
