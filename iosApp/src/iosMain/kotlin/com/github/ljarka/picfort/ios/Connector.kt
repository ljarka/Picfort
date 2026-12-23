package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.isLocalNetworkHost
import com.github.ljarka.picfort.core.server.CleartextNotAllowedException
import com.github.ljarka.picfort.core.server.KtorPicfortServer
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerRequest
import com.github.ljarka.picfort.core.server.serverUrl
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** iOS asks about the local network once, at the first connection, and that connection fails. Later only Settings help. */
private const val ALLOW_NETWORK =
    "Allow Picfort in Settings → Privacy & Security → Local Network, then try again."

/** What the form has. The password is only in it: used once, never saved. */
internal data class ConnectForm(
    val immich: String = "",
    val email: String = "",
    val password: String = "",
    val picfort: String = "",
    val key: String = "",
) {
    val isComplete: Boolean get() = listOf(immich, email, password, picfort).all { it.isNotBlank() }
}

/** Why connecting failed, in words for the person at the form. */
internal class ConnectException(message: String) : Exception(message)

/** Signs in to Immich, then checks the Picfort server with that login. */
internal class Connector(private val http: HttpClient) {
    /** Trying again after a wrong Picfort address must not leave another session in Immich each time. */
    private var signedIn: Pair<ConnectForm, Login>? = null

    private class Login(val token: String, val userId: String, val email: String)

    suspend fun connect(form: ConnectForm): Connection {
        val immich = serverUrl(form.immich.trim().trimEnd('/').removeSuffix("/api"))
            ?: throw ConnectException("The Immich address doesn't look like a server address")
        val picfort = serverUrl(form.picfort)
            ?: throw ConnectException("The Picfort address doesn't look like a server address")
        val account = ConnectForm(immich.toString(), form.email.trim(), form.password)
        val login = signedIn?.takeIf { it.first == account }?.second
            ?: signIn(immich, account).also { signedIn = account to it }
        val connection = Connection(
            immich = immich.toString(),
            picfort = picfort.toString(),
            userId = login.userId,
            email = login.email,
            token = login.token,
            key = form.key.trim(),
        )
        try {
            KtorPicfortServer(http) { connection.access() }.call(ServerRequest(ServerMethod.GET, listOf("school"))) {
                PicfortServerException.Outdated("school timetables")
            }
        } catch (e: PicfortServerException) {
            val hint = ALLOW_NETWORK.takeIf { e is PicfortServerException.Unreachable }
            throw ConnectException(listOfNotNull(e.message, hint).joinToString(". "))
        }
        return connection
    }

    private suspend fun signIn(immich: Url, account: ConnectForm): Login {
        val ping = immich(immich) { get(immich) { url.appendPathSegments("api", "server", "ping") } }
        if (!ping.status.isSuccess() || "pong" !in ping.bodyAsText()) {
            throw ConnectException("No Immich server found at $immich (HTTP ${ping.status.value})")
        }
        val body = buildJsonObject {
            put("email", account.email)
            put("password", account.password)
        }
        val answer = immich(immich) {
            post(immich) {
                url.appendPathSegments("api", "auth", "login")
                setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
        }
        if (answer.status.value == 400 || answer.status.value == 401) {
            throw ConnectException("Wrong email or password")
        }
        val json = runCatching { Json.parseToJsonElement(answer.bodyAsText()) }.getOrNull() as? JsonObject
        fun text(name: String) = (json?.get(name) as? JsonPrimitive)?.contentOrNull
        return Login(
            token = text("accessToken") ?: throw ConnectException("Immich answered HTTP ${answer.status.value}"),
            userId = text("userId").orEmpty(),
            email = text("userEmail") ?: account.email,
        )
    }

    private suspend fun immich(address: Url, call: suspend HttpClient.() -> HttpResponse): HttpResponse = try {
        http.call()
    } catch (e: CleartextNotAllowedException) {
        throw ConnectException(e.message.orEmpty())
    } catch (e: IOException) {
        val hint = ALLOW_NETWORK.takeIf { isLocalNetworkHost(address.host) }
        throw ConnectException(listOfNotNull("Can't connect to $address", hint).joinToString(". "))
    }
}
