package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.model.ImmichUser
import com.github.ljarka.picfort.core.server.ServerAccess
import com.github.ljarka.picfort.core.server.serverUrl
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.appendPathSegments
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlin.time.Instant
import kotlinx.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

private const val RESET = "SyncResetV1"

@Serializable
private data class SyncLine(val type: String, val data: JsonObject = JsonObject(emptyMap()))

/** `UserV1`. Only the id is certain, as in Android's `SyncUserDto`. */
@Serializable
private data class SyncUser(
    val id: String,
    val name: String? = null,
    val email: String? = null,
    val avatarColor: String? = null,
    val hasProfileImage: Boolean = false,
    val profileChangedAt: String? = null,
    val deletedAt: String? = null,
)

/**
 * The people of the Immich server, from the sync stream like on Android and not from `GET /api/users`: the
 * stream says when nobody picked a color, and only then do both phones hand out the same one.
 */
internal class ImmichUsers(private val http: HttpClient, private val access: () -> ServerAccess) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Nothing is ever acknowledged, so each call gets everyone. Null when Immich couldn't say. */
    suspend fun all(): List<ImmichUser>? = try {
        var lines = stream(reset = false)
        // Immich wants this login's sync to start over first.
        if (lines?.any { it.type == RESET } == true) lines = stream(reset = true)
        lines?.takeIf { all -> all.none { it.type == RESET } }
            ?.filter { it.type == "UserV1" }
            ?.map { json.decodeFromJsonElement<SyncUser>(it.data) }
            ?.filter { it.deletedAt == null }
            ?.map { it.toUser() }
            // The order of Android's database.
            ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, ImmichUser::name).thenBy { it.id })
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) { // not the JSON we know
        null
    }

    private suspend fun stream(reset: Boolean): List<SyncLine>? {
        val access = access()
        val base = serverUrl(access.address) ?: return null
        val answer = http.post(base) {
            url.appendPathSegments("api", "sync", "stream")
            bearerAuth(access.token)
            val body = if (reset) """{"types":["UsersV1"],"reset":true}""" else """{"types":["UsersV1"]}"""
            setBody(TextContent(body, ContentType.Application.Json))
        }
        if (!answer.status.isSuccess()) return null
        return answer.bodyAsText().lineSequence().filter { it.isNotBlank() }
            .map { json.decodeFromString<SyncLine>(it) }
            .toList()
    }

    private fun SyncUser.toUser() = ImmichUser(
        id = id,
        name = name?.takeIf { it.isNotBlank() } ?: email ?: id,
        avatarColor = avatarColor,
        hasProfileImage = hasProfileImage,
        profileChangedAt = profileChangedAt?.let { Instant.parseOrNull(it) }?.toEpochMilliseconds(),
    )
}
