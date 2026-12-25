package com.github.ljarka.picfort.core.network

import com.github.ljarka.picfort.core.server.PHOTO_FILE_NAME
import com.github.ljarka.picfort.core.server.PhotoForm
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerReply
import com.github.ljarka.picfort.core.server.ServerRequest
import java.io.IOException
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PicfortHttpClient

@Serializable
private data class ErrorBody(val message: String? = null)

/**
 * Calls to the family features of the Picfort server (ADR 0006, 0008): the Immich token, the
 * Picfort key and the error mapping in one place. The address can change at runtime, so this
 * is plain OkHttp rather than Retrofit.
 */
@Singleton
class PicfortServerClient @Inject constructor(
    @PicfortHttpClient private val client: OkHttpClient,
    private val settings: FrameSettingsStore,
    private val tokens: AccessTokenStore,
    private val json: Json,
) : PicfortServer {
    override val isConfigured: Boolean get() = normalizeFrameUrl(settings.frameUrl) != null

    override fun resolve(path: String): String? = normalizeFrameUrl(settings.frameUrl)?.resolve(path)?.toString()

    override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply =
        execute(request.toOkHttp(base()), notFound)

    fun base(address: String = settings.frameUrl): HttpUrl =
        normalizeFrameUrl(address) ?: throw PicfortServerException.NotConfigured()

    /** Tests whether the Family Wall endpoint responds on the server. */
    suspend fun pingWall(address: String = settings.frameUrl, apiKey: String = settings.apiKey) {
        val base = base(address)
        val url = base.newBuilder().addPathSegment("wall").addQueryParameter("limit", "1").build()
        val request = Request.Builder().url(url).picfortKey(apiKey).build()
        execute(request) { PicfortServerException.NoWall() }
    }

    /** 2xx and 304 come back as a [ServerReply]; everything else throws. [notFound] maps a 404. */
    suspend fun execute(unsigned: Request, notFound: () -> PicfortServerException): ServerReply =
        withContext(Dispatchers.IO) {
            // Signed here too (not only by PicfortAuthInterceptor), so an address that isn't saved
            // yet can be tested. Only ever for family features (ADR 0006).
            val request = unsigned.newBuilder().header("Authorization", "Bearer ${tokens.accessToken}").build()
            try {
                client.newCall(request).execute().use { response ->
                    val body = response.readParsedBody<ErrorBody>(json)
                    if (response.isPicfortKeyRejected()) throw PicfortServerException.WrongApiKey()
                    when (response.code) {
                        in 200..299, 304 -> ServerReply(response.code, body.text, response.header("ETag"))

                        401 -> throw PicfortServerException.NotAccepted()

                        403 -> throw PicfortServerException.Forbidden(body.value?.message ?: "Not allowed")

                        404 -> throw notFound()

                        502 -> throw PicfortServerException.ImmichUnreachable()

                        else -> throw PicfortServerException.Other(
                            body.value?.message ?: "The Picfort server returned HTTP ${response.code}",
                            httpCode = response.code,
                        )
                    }
                }
            } catch (e: CleartextNotAllowedException) {
                throw PicfortServerException.Other(e.message ?: "Use https:// for servers outside your network")
            } catch (e: IOException) {
                throw PicfortServerException.Unreachable(request.url.host)
            }
        }

    /** Downloads raw bytes (e.g. a receipt photo) with the caller's Immich token and Picfort key handling. */
    suspend fun executeBytes(unsigned: Request, notFound: () -> PicfortServerException): ByteArray =
        withContext(Dispatchers.IO) {
            val request = unsigned.newBuilder().header("Authorization", "Bearer ${tokens.accessToken}").build()
            try {
                client.newCall(request).execute().use { response ->
                    if (response.isPicfortKeyRejected()) throw PicfortServerException.WrongApiKey()
                    when (response.code) {
                        in 200..299 -> response.body.bytes()
                        401 -> throw PicfortServerException.NotAccepted()
                        403 -> throw PicfortServerException.Forbidden("Not allowed")
                        404 -> throw notFound()
                        502 -> throw PicfortServerException.ImmichUnreachable()
                        else -> throw PicfortServerException.Other("The Picfort server returned HTTP ${response.code}")
                    }
                }
            } catch (e: CleartextNotAllowedException) {
                throw PicfortServerException.Other(e.message ?: "Use https:// for servers outside your network")
            } catch (e: IOException) {
                throw PicfortServerException.Unreachable(request.url.host)
            }
        }
}

/** The request for the server at [base]. A change without a body sends an empty one, a GET sends none. */
internal fun ServerRequest.toOkHttp(base: HttpUrl): Request {
    val url = base.newBuilder()
    path.forEach { url.addPathSegment(it) }
    query.forEach { (name, value) -> url.addQueryParameter(name, value) }
    val body = when {
        method == ServerMethod.GET -> null

        else -> form?.toOkHttp() ?: json?.toRequestBody("application/json".toMediaType())
            ?: ByteArray(0).toRequestBody()
    }
    return Request.Builder().url(url.build()).method(method.name, body)
        .apply { ifNoneMatch?.let { header("If-None-Match", it) } }
        .build()
}

private fun PhotoForm.toOkHttp(): MultipartBody = MultipartBody.Builder().setType(MultipartBody.FORM)
    .apply { fields.forEach { (name, value) -> addFormDataPart(name, value) } }
    .addFormDataPart("photo", PHOTO_FILE_NAME, jpeg.toRequestBody("image/jpeg".toMediaType()))
    .build()
