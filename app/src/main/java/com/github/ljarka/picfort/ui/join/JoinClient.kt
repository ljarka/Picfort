package com.github.ljarka.picfort.ui.join

import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.picfortKey
import javax.inject.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class InviteServerDto(val url: String, val key: String = "")

@Serializable
private data class CreateInviteBody(
    @SerialName("immich_url") val immichUrl: String,
    @SerialName("immich_home_url") val immichHomeUrl: String = "",
    val servers: Map<String, InviteServerDto>,
)

@Serializable
data class CreatedInvite(val code: String, @SerialName("ttl_seconds") val ttlSeconds: Int = 15 * 60)

@Serializable
private data class JoinBody(val code: String)

/** What a redeemed invite gives the new phone (`POST /join`). */
@Serializable
data class JoinedFamily(
    @SerialName("immich_url") val immichUrl: String,
    @SerialName("immich_home_url") val immichHomeUrl: String = "",
    @SerialName("api_key") val apiKey: String = "",
    val servers: Map<String, InviteServerDto> = emptyMap(),
)

/** `/invites` and `/join` on the Picfort server (T-148, ADR 0026). */
class JoinClient @Inject constructor(private val server: PicfortServerClient, private val json: Json) {
    private val jsonType = "application/json".toMediaType()

    /** A new invite for the saved Picfort server with what this phone knows. */
    suspend fun createInvite(
        immichUrl: String,
        servers: Map<String, JoinServerConfig>,
        immichHomeUrl: String = "",
    ): CreatedInvite {
        val body = CreateInviteBody(
            immichUrl = immichUrl,
            immichHomeUrl = immichHomeUrl,
            servers = servers.mapValues { (_, s) -> InviteServerDto(s.url, s.key) },
        )
        val request = Request.Builder()
            .url(server.base().newBuilder().addPathSegment("invites").build())
            .post(json.encodeToString(CreateInviteBody.serializer(), body).toRequestBody(jsonType))
            .build()
        val reply = server.execute(request) { PicfortServerException.Other("Update the Picfort server to invite") }
        return json.decodeFromString(CreatedInvite.serializer(), reply.body)
    }

    /** Withdraws this user's open invite (the QR is gone from the screen). */
    suspend fun withdrawInvite() {
        val request = Request.Builder()
            .url(server.base().newBuilder().addPathSegment("invites").build())
            .delete()
            .build()
        server.execute(request) { PicfortServerException.Other("No invite") }
    }

    /** Redeems [link] once; no API key and no Immich token are needed (the server's `/join` is open). */
    suspend fun join(link: JoinLink): JoinedFamily {
        val request = Request.Builder()
            .url(server.base(link.server).newBuilder().addPathSegment("join").build())
            .post(json.encodeToString(JoinBody.serializer(), JoinBody(link.code)).toRequestBody(jsonType))
            .picfortKey("")
            .build()
        val reply = server.execute(request) {
            PicfortServerException.Other("This QR code was already used or has expired. Ask for a new one.")
        }
        return json.decodeFromString(JoinedFamily.serializer(), reply.body)
    }
}
