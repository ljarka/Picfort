package com.github.ljarka.picfort.ui.join

import com.github.ljarka.picfort.core.network.PicfortServerException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
data class InviteServerDto(val url: String, val key: String = "")

/** What a redeemed invite gives the new phone (`POST /join`). */
@Serializable
data class JoinedFamily(
    @SerialName("immich_url") val immichUrl: String,
    @SerialName("immich_home_url") val immichHomeUrl: String = "",
    @SerialName("api_key") val apiKey: String = "",
    val servers: Map<String, InviteServerDto> = emptyMap(),
)

@Serializable
private data class JoinBody(val code: String)

private val json = Json { ignoreUnknownKeys = true }

/** What `POST /join` gets. It is open: the new phone has no API key and no Immich token yet (ADR 0026). */
fun joinBody(link: JoinLink): String = json.encodeToString(JoinBody.serializer(), JoinBody(link.code))

/** What `POST /join` answered. */
fun joinedFamily(body: String): JoinedFamily = try {
    json.decodeFromString(JoinedFamily.serializer(), body)
} catch (_: SerializationException) {
    throw PicfortServerException.Other("The address in this QR code didn't answer as a Picfort server")
}

/** 404 on `/join`. */
fun usedInvite() = PicfortServerException.Other("This QR code was already used or has expired. Ask for a new one.")
