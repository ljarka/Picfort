package com.github.ljarka.picfort.core.server

import com.github.ljarka.picfort.core.network.NEEDS_API_KEY
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerCheck
import com.github.ljarka.picfort.core.network.isLocalNetworkHost
import com.github.ljarka.picfort.core.network.notPicfortMessage
import com.github.ljarka.picfort.core.network.picfortImmichProblem
import com.github.ljarka.picfort.core.network.picfortUnreachableMessage
import com.github.ljarka.picfort.core.network.picfortWallProblem
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.appendPathSegments
import kotlinx.io.IOException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** iOS asks about the local network once, at the first connection, and that connection fails. Later only Settings help. */
const val LOCAL_NETWORK_HINT =
    "If iOS asked about the local network, allow it and try again. " +
        "The switch is in Settings → Privacy & Security → Local Network."

/**
 * Checks a typed Picfort address and key as `PicfortServerCheck` does on Android, which has to change with it:
 * `/status`, then the Family Wall with my Immich login. Only an address that answers as Picfort gets the login.
 */
suspend fun checkPicfortServer(client: HttpClient, access: ServerAccess): ServerCheck {
    val base = serverUrl(access.address) ?: return ServerCheck.Failed("Invalid address")
    val problem = try {
        val response = client.get(base) {
            url.appendPathSegments("status")
            if (access.key.isNotEmpty()) header(PICFORT_KEY, access.key)
        }
        if (response.isPicfortKeyRejected()) return ServerCheck.Failed(NEEDS_API_KEY)
        val body = response.bodyAsText()
        val status = jsonObject(body)
        fun text(name: String) = (status?.get(name) as? JsonPrimitive)?.contentOrNull
        val code = response.status.value
        if (code != 200 || text("status") != "ok") {
            val server = response.headers[HttpHeaders.Server]
            return ServerCheck.Failed(notPicfortMessage(base.host, base.port, code, server, body))
        }
        picfortImmichProblem(text("immich"))
    } catch (e: CleartextNotAllowedException) {
        return ServerCheck.Failed(e.message.orEmpty())
    } catch (_: IOException) {
        val hint = LOCAL_NETWORK_HINT.takeIf { isLocalNetworkHost(base.host) }
        return ServerCheck.Failed(
            listOfNotNull(picfortUnreachableMessage(base.host, base.port), hint).joinToString(" "),
        )
    }
    // The server can't use Immich: the Wall would fail too, and this says how to fix it.
    if (problem != null) return ServerCheck.Problem(problem)
    val wall = ServerRequest(ServerMethod.GET, listOf("wall"), mapOf("limit" to "1"))
    return try {
        KtorPicfortServer(client) { access }.call(wall) { PicfortServerException.NoWall() }
        ServerCheck.Works
    } catch (e: PicfortServerException) {
        ServerCheck.Problem(picfortWallProblem(e))
    }
}
