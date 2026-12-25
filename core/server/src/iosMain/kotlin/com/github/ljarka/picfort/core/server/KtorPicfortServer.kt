package com.github.ljarka.picfort.core.server

import com.github.ljarka.picfort.core.network.PicfortServerException
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.http.takeFrom
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val PICFORT_KEY = "X-Picfort-Key"

/**
 * Where the Picfort server is and what it lets us in with: the Immich token and, when it has one, its key.
 * The token is empty before signing in: `/join` needs none (ADR 0026). Not a data class, so that neither can end up in a log through `toString()`.
 */
class ServerAccess(val address: String, val token: String, val key: String = "")

/**
 * The Picfort server on iOS: the same requests and the same errors as `PicfortServerClient` on Android, which
 * has to change with it.
 */
class KtorPicfortServer(private val client: HttpClient, private val access: () -> ServerAccess?) : PicfortServer {
    override val isConfigured: Boolean get() = base() != null

    override fun resolve(path: String): String? = base()?.let { URLBuilder(it).takeFrom(path).buildString() }

    override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply {
        val access = access()
        val base = access?.let { serverUrl(it.address) } ?: throw PicfortServerException.NotConfigured()
        try {
            val response = client.request(base) {
                method = HttpMethod(request.method.name)
                url.appendPathSegments(request.path, encodeSlash = true)
                request.query.forEach { (name, value) -> url.parameters.append(name, value) }
                if (access.token.isNotEmpty()) bearerAuth(access.token)
                if (access.key.isNotEmpty()) header(PICFORT_KEY, access.key)
                request.ifNoneMatch?.let { header(HttpHeaders.IfNoneMatch, it) }
                if (request.method != ServerMethod.GET) {
                    request.json?.let { setBody(TextContent(it, ContentType.Application.Json)) }
                    request.form?.let { setBody(it.toKtor()) }
                }
            }
            return response.toReply(notFound)
        } catch (e: CleartextNotAllowedException) {
            throw PicfortServerException.Other(e.message ?: "Use https:// for servers outside your network")
        } catch (e: IOException) {
            throw PicfortServerException.Unreachable(base.host)
        }
    }

    private fun base(): Url? = access()?.let { serverUrl(it.address) }
}

private fun PhotoForm.toKtor() = MultiPartFormDataContent(
    formData {
        fields.forEach { (name, value) -> append(name, value) }
        photo?.let {
            val headers = headersOf(
                HttpHeaders.ContentType to listOf(it.contentType),
                HttpHeaders.ContentDisposition to listOf("filename=\"${it.fileName}\""),
            )
            append("photo", it.bytes, headers)
        }
    },
)

private suspend fun HttpResponse.toReply(notFound: () -> PicfortServerException): ServerReply {
    val body = bodyAsText()
    val code = status.value
    if (isPicfortKeyRejected()) throw PicfortServerException.WrongApiKey()
    when (code) {
        in 200..299, 304 -> return ServerReply(code, body, headers[HttpHeaders.ETag])

        401 -> throw PicfortServerException.NotAccepted()

        403 -> throw PicfortServerException.Forbidden(errorMessage(body) ?: "Not allowed")

        404 -> throw notFound()

        502 -> throw PicfortServerException.ImmichUnreachable()

        else -> throw PicfortServerException.Other(
            errorMessage(body) ?: "The Picfort server returned HTTP $code",
            httpCode = code,
        )
    }
}

/** 401 from the server's own key check, not from Immich. */
internal fun HttpResponse.isPicfortKeyRejected(): Boolean =
    status.value == 401 && headers[HttpHeaders.WWWAuthenticate].orEmpty().startsWith("Picfort-Key")

internal fun jsonObject(body: String): JsonObject? =
    runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject

/** The server's own words: `{"message": "…"}`. */
private fun errorMessage(body: String): String? =
    (jsonObject(body)?.get("message") as? JsonPrimitive)?.takeIf { it.isString }?.content
