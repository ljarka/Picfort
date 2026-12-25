package com.github.ljarka.picfort.ui.family

import com.github.ljarka.picfort.core.model.FamilyProfile
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PhotoForm
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

@Serializable
data class FamilyProfileDto(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    val hidden: Boolean? = null,
    val manual: Boolean = false,
    @SerialName("birth_date") val birthDate: String? = null,
    @SerialName("no_photo") val noPhoto: Boolean = false,
    @SerialName("updated_by") val updatedBy: String = "",
    val updated: String = "",
)

@Serializable
data class MyPeopleDto(val people: Map<String, String> = emptyMap())

@Serializable
data class FamilyProfilesResponseDto(val profiles: List<FamilyProfileDto> = emptyList())

/** [resolve] gives a photo's path on the server its full address. */
fun FamilyProfileDto.toProfile(resolve: (String) -> String?) = FamilyProfile(
    userId = userId,
    displayName = displayName?.trim()?.takeIf { it.isNotEmpty() },
    photoUrl = photoUrl?.let(resolve),
    hidden = hidden,
    manual = manual,
    birthDate = birthDate,
    noPhoto = noPhoto,
)

interface FamilyBackend {
    val isConfigured: Boolean

    /** Returns `(profiles, rawJson)`. */
    suspend fun profiles(): Pair<List<FamilyProfile>, String>

    fun decodeProfiles(raw: String): List<FamilyProfile>

    /**
     * Updates a user's profile (`PATCH /family/<userId>`).
     * When [includeHidden] is false, `hidden` is omitted from the JSON body so an unset default stays unset.
     */
    suspend fun update(
        userId: String,
        displayName: String?,
        hidden: Boolean? = null,
        includeHidden: Boolean = false,
        birthDate: String? = null,
        includeBirthDate: Boolean = false,
        today: String? = null,
        /** Sent when not null. */
        noPhoto: Boolean? = null,
    ): FamilyProfile

    suspend fun addMember(displayName: String, birthDate: String? = null, today: String? = null): FamilyProfile

    suspend fun deleteMember(userId: String)

    suspend fun uploadPhoto(userId: String, photoJpeg: ByteArray): FamilyProfile

    suspend fun deletePhoto(userId: String)

    /** My links from members to my Immich people (T-052): member id → person id. */
    suspend fun myPeople(): Map<String, String> = emptyMap()

    suspend fun linkPerson(memberId: String, personId: String) = Unit

    suspend fun unlinkPerson(memberId: String) = Unit
}

class FamilyApi(private val server: PicfortServer, private val json: Json) : FamilyBackend {

    override val isConfigured: Boolean get() = server.isConfigured

    override suspend fun profiles(): Pair<List<FamilyProfile>, String> {
        val raw = call(ServerMethod.GET, listOf("family"))
        return reading { decodeProfiles(raw) } to raw
    }

    override fun decodeProfiles(raw: String): List<FamilyProfile> =
        json.decodeFromString<FamilyProfilesResponseDto>(raw).profiles.map { it.toProfile(server::resolve) }

    override suspend fun update(
        userId: String,
        displayName: String?,
        hidden: Boolean?,
        includeHidden: Boolean,
        birthDate: String?,
        includeBirthDate: Boolean,
        today: String?,
        noPhoto: Boolean?,
    ): FamilyProfile = profile(
        call(
            ServerMethod.PATCH,
            listOf("family", userId),
            buildJsonObject {
                put("display_name", displayName?.trim()?.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: JsonNull)
                if (includeHidden) {
                    put("hidden", hidden?.let(::JsonPrimitive) ?: JsonNull)
                }
                if (includeBirthDate) {
                    put("birth_date", birthDate?.let(::JsonPrimitive) ?: JsonNull)
                }
                if (today != null) {
                    put("today", JsonPrimitive(today))
                }
                if (noPhoto != null) {
                    put("no_photo", JsonPrimitive(noPhoto))
                }
            },
        ),
    )

    override suspend fun addMember(displayName: String, birthDate: String?, today: String?): FamilyProfile = profile(
        call(
            ServerMethod.POST,
            listOf("family", "members"),
            buildJsonObject {
                put("display_name", JsonPrimitive(displayName.trim()))
                if (birthDate != null) {
                    put("birth_date", JsonPrimitive(birthDate))
                }
                if (today != null) {
                    put("today", JsonPrimitive(today))
                }
            },
        ),
    )

    override suspend fun deleteMember(userId: String) {
        call(ServerMethod.DELETE, listOf("family", userId))
    }

    override suspend fun uploadPhoto(userId: String, photoJpeg: ByteArray): FamilyProfile = profile(
        call(ServerMethod.PUT, listOf("family", userId, "photo"), form = PhotoForm(emptyMap(), photoJpeg)),
    )

    override suspend fun deletePhoto(userId: String) {
        call(ServerMethod.DELETE, listOf("family", userId, "photo"))
    }

    override suspend fun myPeople(): Map<String, String> {
        val raw = call(ServerMethod.GET, listOf("family", "people"))
        return reading { json.decodeFromString<MyPeopleDto>(raw).people }
    }

    override suspend fun linkPerson(memberId: String, personId: String) {
        val body = buildJsonObject { put("person_id", JsonPrimitive(personId)) }
        call(ServerMethod.PUT, listOf("family", memberId, "person"), body)
    }

    override suspend fun unlinkPerson(memberId: String) {
        call(ServerMethod.DELETE, listOf("family", memberId, "person"))
    }

    private suspend fun call(
        method: ServerMethod,
        path: List<String>,
        body: JsonElement? = null,
        form: PhotoForm? = null,
    ): String = server.call(ServerRequest(method, path, json = body?.toString(), form = form)) {
        PicfortServerException.Outdated("family profiles")
    }.body

    private fun profile(raw: String): FamilyProfile =
        reading { json.decodeFromString<FamilyProfileDto>(raw).toProfile(server::resolve) }

    /** A page of something else on the way (a hotel's Wi-Fi) also answers 200: an error to show, not a crash. */
    private inline fun <T> reading(decode: () -> T): T = try {
        decode()
    } catch (_: IllegalArgumentException) {
        throw PicfortServerException.Other("The Picfort server sent something else than the family")
    }
}
