package com.github.ljarka.picfort.ui.family

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** Width and height of a member's shared photo. */
const val AVATAR_PX = 256

@Serializable
data class ImmichPersonDto(val id: String, val name: String = "", val isHidden: Boolean = false)

@Serializable
data class ImmichPeopleResponseDto(val people: List<ImmichPersonDto> = emptyList())

/** People recognised in the caller's Immich library (T-032). Each system asks Immich with its own client. */
interface PeopleSource {
    /** Named, non-hidden people from the caller's Immich library, sorted by name. */
    suspend fun namedPeople(): List<ImmichPersonItem>

    /** Downloads a person's face thumbnail from Immich, crops square, and resizes to [AVATAR_PX] as JPEG. */
    suspend fun faceThumbnailJpeg(personId: String): ByteArray
}

/** Immich's answer to `GET /api/people` as the picker shows it. */
fun parseNamedPeople(raw: String, immichBaseUrl: String, json: Json): List<ImmichPersonItem> {
    val base = immichBaseUrl.trimEnd('/')
    val dtos: List<ImmichPersonDto> = when (val element = json.parseToJsonElement(raw)) {
        is JsonObject -> json.decodeFromJsonElement<ImmichPeopleResponseDto>(element).people

        is JsonArray -> json.decodeFromJsonElement<List<ImmichPersonDto>>(element)

        // "<html>" is read as a bare word, not as broken JSON.
        else -> throw IllegalArgumentException("Immich sent something else than people")
    }
    return dtos
        .filter { !it.isHidden && it.name.isNotBlank() }
        .map { dto ->
            ImmichPersonItem(
                id = dto.id,
                name = dto.name.trim(),
                thumbnailUrl = "$base/api/people/${dto.id}/thumbnail",
            )
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}
