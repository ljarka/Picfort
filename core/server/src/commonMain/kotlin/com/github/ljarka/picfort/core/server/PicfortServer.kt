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

/** A form: [fields], then the [photo], if there is one, as "photo". */
class PhotoForm(val fields: Map<String, String>, val photo: FormPhoto?) {
    constructor(fields: Map<String, String>, jpeg: ByteArray) : this(fields, FormPhoto(jpeg))

    /** The bytes of a photo that is surely there. */
    val jpeg: ByteArray get() = checkNotNull(photo) { "This form has no photo" }.bytes
}

/** A JPEG, or with [gif] a GIF, which the server keeps as it is so that it still moves. */
class FormPhoto(val bytes: ByteArray, gif: Boolean = false) {
    val contentType: String = if (gif) "image/gif" else "image/jpeg"

    /** The server makes up its own name, but without one it wouldn't see a file. */
    val fileName: String = if (gif) "photo.gif" else "photo.jpg"
}

enum class ServerMethod { GET, POST, PUT, PATCH, DELETE }

data class ServerReply(val code: Int, val body: String, val etag: String?)
