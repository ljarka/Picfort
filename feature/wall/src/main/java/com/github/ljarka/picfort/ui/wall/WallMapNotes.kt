package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.model.MapNotes
import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerRequest
import java.time.Instant
import javax.inject.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A post in `GET /wall/places`: only what the map shows. */
@Serializable
private class PlacedPostDto(
    val id: Int,
    @SerialName("author_id") val authorId: String,
    val author: String,
    val text: String? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    val created: String,
    val location: WallLocationDto,
)

@Serializable
private class PlacedPostsDto(val items: List<PlacedPostDto> = emptyList())

internal fun parseMapNotes(json: Json, body: String, resolve: (String) -> String?): List<MapNote> =
    json.decodeFromString<PlacedPostsDto>(body).items.map {
        MapNote(
            id = it.id,
            authorId = it.authorId,
            authorName = it.author,
            text = it.text,
            photoUrl = it.photoUrl?.let(resolve),
            created = runCatching { Instant.parse(it.created) }.getOrDefault(Instant.EPOCH),
            lat = it.location.lat,
            lon = it.location.lon,
            place = it.location.place?.takeIf { p -> p.isNotBlank() },
        )
    }

/** Wall posts with a place, for the family map (T-154). */
class WallMapNotes @Inject constructor(private val server: PicfortServerClient, private val json: Json) : MapNotes {
    /** Null when the server is too old for places. */
    override suspend fun all(): List<MapNote>? {
        val reply = try {
            server.call(ServerRequest(ServerMethod.GET, listOf("wall", "places"))) {
                PicfortServerException.Outdated("places on posts")
            }
        } catch (_: PicfortServerException.Outdated) {
            return null
        }
        return parseMapNotes(json, reply.body, server::resolve)
    }
}
