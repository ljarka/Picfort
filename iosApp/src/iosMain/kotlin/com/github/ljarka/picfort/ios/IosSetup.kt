package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerCheck
import com.github.ljarka.picfort.core.network.immichUnreachableMessage
import com.github.ljarka.picfort.core.network.isLocalNetworkHost
import com.github.ljarka.picfort.core.network.notImmichMessage
import com.github.ljarka.picfort.core.server.CleartextNotAllowedException
import com.github.ljarka.picfort.core.server.KtorPicfortServer
import com.github.ljarka.picfort.core.server.ServerAccess
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerRequest
import com.github.ljarka.picfort.core.server.checkPicfortServer
import com.github.ljarka.picfort.core.server.serverUrl
import com.github.ljarka.picfort.ui.init.SetupAddresses
import com.github.ljarka.picfort.ui.init.SetupSystem
import com.github.ljarka.picfort.ui.init.SetupUi
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.JoinedFamily
import com.github.ljarka.picfort.ui.join.joinBody
import com.github.ljarka.picfort.ui.join.joinedFamily
import com.github.ljarka.picfort.ui.join.usedInvite
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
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
import platform.Foundation.NSProcessInfo

/** iOS asks about the local network once, at the first connection, and that connection fails. Later only Settings help. */
private const val ALLOW_NETWORK =
    "If iOS asked about the local network, allow it and try again. " +
        "The switch is in Settings → Privacy & Security → Local Network."

/** Typed addresses as Ktor reads them. */
internal object TypedAddresses : SetupAddresses {
    override fun immichTarget(address: String): String? =
        picfortTarget(address.trim().trimEnd('/').removeSuffix("/api"))

    override fun picfortTarget(address: String): String? =
        address.takeIf { it.isNotBlank() }?.let(::serverUrl)?.toString()?.trimEnd('/')
}

/** The setup page's iPhone side: signs in to Immich, then checks the Picfort server with that login and keeps both. */
internal class IosSetup(private val http: HttpClient, private val save: (Connection) -> Boolean = Connection::save) :
    SetupSystem,
    SetupAddresses by TypedAddresses {

    private class Login(val immich: String, val token: String, val userId: String, val email: String)

    /** Only in memory until there is a Picfort server to go with it: the app does nothing without one. */
    private var login: Login? = null

    /** Who is signed in once the page is done. */
    var connection: Connection? = null
        private set

    override fun start() = SetupUi(
        immichAddress = fromLaunch("IMMICH_URL") ?: Connection.lastImmich.orEmpty(),
        email = fromLaunch("IMMICH_EMAIL").orEmpty(),
        password = fromLaunch("IMMICH_PASSWORD").orEmpty(),
        picfortAddress = fromLaunch("SERVER_URL") ?: Connection.lastPicfort.orEmpty(),
        familyOnly = true,
    )

    override suspend fun join(link: JoinLink): JoinedFamily {
        val request = ServerRequest(ServerMethod.POST, listOf("join"), json = joinBody(link))
        val answer = try {
            KtorPicfortServer(http) { ServerAccess(link.server, token = "") }.call(request, ::usedInvite)
        } catch (e: PicfortServerException.Unreachable) {
            val host = serverUrl(link.server)?.host.orEmpty()
            throw if (isLocalNetworkHost(host)) PicfortServerException.Unreachable(host, ALLOW_NETWORK) else e
        }
        // Immich's address at home is for the backup, which the iPhone doesn't have.
        return joinedFamily(answer.body).copy(immichHomeUrl = "")
    }

    override suspend fun checkImmich(url: String): String? = immich(url) { immich ->
        val ping = http.get(immich) { this.url.appendPathSegments("api", "server", "ping") }
        if (ping.status.isSuccess() && "pong" in ping.bodyAsText()) {
            null
        } else {
            notImmichMessage(url, ping.status.value, ping.headers[HttpHeaders.Server], immich.port)
        }
    }

    override suspend fun signIn(url: String, email: String, password: String): String? = immich(url) { immich ->
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        val answer = http.post(immich) {
            this.url.appendPathSegments("api", "auth", "login")
            setBody(TextContent(body.toString(), ContentType.Application.Json))
        }
        val json = runCatching { Json.parseToJsonElement(answer.bodyAsText()) }.getOrNull() as? JsonObject
        fun text(name: String) = (json?.get(name) as? JsonPrimitive)?.contentOrNull
        val token = text("accessToken")
        when {
            answer.status.value == 400 || answer.status.value == 401 -> "Wrong email or password"

            !answer.status.isSuccess() || token.isNullOrEmpty() -> "Server error (HTTP ${answer.status.value})"

            else -> {
                login = Login(url, token, text("userId").orEmpty(), text("userEmail") ?: email)
                null
            }
        }
    }

    override fun signOut() {
        login = null
        connection = null
        Connection.clear()
    }

    /** Also keeps what works: when the Keychain refuses, the page has to say so instead of going on. */
    override suspend fun checkPicfort(address: String, apiKey: String): ServerCheck {
        val login = login ?: return ServerCheck.Failed("Sign in to Immich first")
        val picfort = picfortTarget(address)
            ?: return ServerCheck.Failed("The Picfort address doesn't look like a server address")
        val checked = Connection(login.immich, picfort, login.userId, login.email, login.token, apiKey.trim())
        val result = checkPicfortServer(http, checked.access())
        if (result is ServerCheck.Failed) return result
        if (!save(checked)) return ServerCheck.Failed("The iPhone couldn't save the login. Try again.")
        connection = checked
        return result
    }

    /** Done in [checkPicfort]. */
    override fun savePicfort(address: String, apiKey: String) = Unit

    /** Runs [call] with [url]; a connection that fails becomes words for the page. */
    private suspend fun immich(url: String, call: suspend (Url) -> String?): String? = try {
        call(Url(url))
    } catch (e: CleartextNotAllowedException) {
        e.message
    } catch (_: IOException) {
        val hint = ALLOW_NETWORK.takeIf { isLocalNetworkHost(Url(url).host) }
        listOfNotNull(immichUnreachableMessage(url), hint).joinToString(" ")
    }
}

/** Saves typing on a test phone: a Mac with the phone paired can start the app with these set (see AGENTS.md). */
private fun fromLaunch(name: String): String? = NSProcessInfo.processInfo.environment["PICFORT_TEST_$name"] as? String
