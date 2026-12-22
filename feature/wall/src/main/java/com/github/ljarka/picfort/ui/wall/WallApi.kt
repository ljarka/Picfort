package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.picfortKey
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** A post as the Picfort server returns it (T-001). */
@Serializable
data class WallPostDto(
    val id: Int,
    @SerialName("author_id") val authorId: String,
    val author: String,
    val text: String? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("photo_width") val photoWidth: Int? = null,
    @SerialName("photo_height") val photoHeight: Int? = null,
    val pinned: Boolean = false,
    val created: String,
    val reactions: List<WallReactionDto> = emptyList(),
    @SerialName("comment_count") val commentCount: Int = 0,
    @SerialName("comments_preview") val commentsPreview: List<WallCommentDto> = emptyList(),
    val link: WallLinkDto? = null,
    val location: WallLocationDto? = null,
)

/** Where a post was written (T-154). */
@Serializable
class WallLocationDto(val lat: Double, val lon: Double, val place: String? = null)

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

internal fun parseMapNotes(json: Json, body: String, base: HttpUrl): List<MapNote> =
    json.decodeFromString<PlacedPostsDto>(body).items.map {
        MapNote(
            id = it.id,
            authorId = it.authorId,
            authorName = it.author,
            text = it.text,
            photoUrl = it.photoUrl?.let { u -> base.resolve(u)?.toString() },
            created = runCatching { Instant.parse(it.created) }.getOrDefault(Instant.EPOCH),
            lat = it.location.lat,
            lon = it.location.lon,
            place = it.location.place?.takeIf { p -> p.isNotBlank() },
        )
    }

/** The server's preview of the first link in a post (T-147). */
@Serializable
data class WallLinkDto(
    val url: String,
    val title: String? = null,
    val site: String? = null,
    val kind: String = "page",
    @SerialName("image_url") val imageUrl: String? = null,
)

/** A link card on a post (T-147): [isVideo] for reels, TikToks and YouTube (opened in their app). */
data class WallLink(
    val url: String,
    val title: String?,
    /** Site name, or the domain when the page gave none. */
    val site: String,
    val isVideo: Boolean,
    /** Absolute URL of the server's copy of the preview image, or null. */
    val imageUrl: String?,
) {
    /** A YouTube video (not a Short): its landscape thumbnail spans the card. */
    val isWideVideo: Boolean get() = isVideo && isWideVideoUrl(url)
}

/** A comment under a post (T-146). */
@Serializable
data class WallCommentDto(
    val id: Int,
    @SerialName("post_id") val postId: Int,
    @SerialName("author_id") val authorId: String,
    val author: String,
    val text: String,
    val created: String,
)

@Serializable
private data class WallCommentsDto(val items: List<WallCommentDto> = emptyList())

/** A comment by someone else on one of my posts (T-146), for a notification. */
@Serializable
data class NewCommentDto(
    val id: Int,
    @SerialName("post_id") val postId: Int,
    @SerialName("post_text") val postText: String? = null,
    @SerialName("has_photo") val hasPhoto: Boolean = false,
    val by: String,
    val text: String,
    val at: String,
)

@Serializable
private data class NewCommentsDto(val items: List<NewCommentDto> = emptyList())

/** One emoji on a post with everyone who chose it (T-084). */
@Serializable
data class WallReactionDto(
    val emoji: String,
    val count: Int = 0,
    @SerialName("user_ids") val userIds: List<String> = emptyList(),
    val names: List<String> = emptyList(),
)

/** A post of mine that got its first reaction from someone else (T-084), for a notification. */
@Serializable
data class FirstReactionDto(
    @SerialName("post_id") val postId: Int,
    val text: String? = null,
    @SerialName("has_photo") val hasPhoto: Boolean = false,
    val at: String,
    val by: String,
    val emoji: String,
)

@Serializable
private data class FirstReactionsDto(val items: List<FirstReactionDto> = emptyList())

/**
 * What the frame shows (T-091): [url] for the card, [fullUrl] full quality for the viewer,
 * [backdropUrl] a tiny copy for the Wall's background (T-106).
 */
data class FramePhoto(val url: String, val backdropUrl: String, val fullUrl: String = url)

/** The server rounds sizes up to 128 px: plenty for a blurred background. */
private const val BACKDROP_SIDE = 128

/** The server caps `/frame/photo` at 4096 px and never enlarges smaller photos. */
private const val FULL_PHOTO_SIDE = 4096

@Serializable
private data class FrameStateDto(val version: Int = 0, val shown: Boolean = false)

/** The quick reactions, in the order the server and the app show them (T-084). */
val WALL_REACTIONS =
    listOf("\u2764\uFE0F", "\uD83D\uDC4D", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83C\uDF89")

data class WallReaction(val emoji: String, val userIds: List<String>, val names: List<String>) {
    val count: Int get() = userIds.size

    fun isMine(myId: String) = myId in userIds
}

data class WallComment(
    /** Negative while it is being sent. */
    val id: Int,
    val postId: Int,
    val authorId: String,
    /** Name at the time of writing, for authors who aren't Immich users (any more). */
    val authorName: String,
    val text: String,
    val created: Instant,
)

internal fun WallCommentDto.toComment() = WallComment(
    id = id,
    postId = postId,
    authorId = authorId,
    authorName = author,
    text = text,
    created = runCatching { Instant.parse(created) }.getOrDefault(Instant.EPOCH),
)

data class WallPost(
    val id: Int,
    val authorId: String,
    /** Name at the time of posting; shown for authors who aren't Immich users (any more). */
    val authorName: String,
    val text: String?,
    /** Absolute URL on the Picfort server, or null. */
    val photoUrl: String?,
    val photoWidth: Int?,
    val photoHeight: Int?,
    val pinned: Boolean,
    val created: Instant,
    /** Emojis with people, in [WALL_REACTIONS] order; none until someone reacts (T-084). */
    val reactions: List<WallReaction> = emptyList(),
    /** All comments on the post (T-146); [latestComments] holds only the last few of them. */
    val commentCount: Int = 0,
    /** The newest comments, oldest first: the latest comment from the feed, all once the post was opened. */
    val latestComments: List<WallComment> = emptyList(),
    /** Preview of the first link in [text] (T-147), or null. */
    val link: WallLink? = null,
    /** Where it was written (T-154), or null. */
    val place: PostPlace? = null,
) {
    /** Width / height, or null when unknown. */
    val aspectRatio: Float?
        get() = if (photoWidth != null && photoHeight != null && photoWidth > 0 && photoHeight > 0) {
            photoWidth.toFloat() / photoHeight
        } else {
            null
        }
}

internal fun WallPostDto.toPost(base: HttpUrl) = WallPost(
    id = id,
    authorId = authorId,
    authorName = author,
    text = text,
    photoUrl = photoUrl?.let { base.resolve(it)?.toString() },
    photoWidth = photoWidth,
    photoHeight = photoHeight,
    pinned = pinned,
    created = runCatching { Instant.parse(created) }.getOrDefault(Instant.EPOCH),
    reactions = reactions.filter { it.userIds.isNotEmpty() }.map { WallReaction(it.emoji, it.userIds, it.names) },
    commentCount = commentCount,
    latestComments = commentsPreview.map { it.toComment() },
    link = link?.let {
        WallLink(
            url = it.url,
            title = it.title?.takeIf { t -> t.isNotBlank() },
            site = it.site?.takeIf { t -> t.isNotBlank() } ?: linkDomain(it.url),
            isVideo = it.kind == "video",
            imageUrl = it.imageUrl?.let { u -> base.resolve(u)?.toString() },
        )
    },
    place = location?.let { PostPlace(it.lat, it.lon, it.place?.takeIf { p -> p.isNotBlank() }) },
)

/** [post] with [myId]'s [emoji] added or removed, for an instant answer before the server's. */
internal fun WallPost.withReactionToggled(emoji: String, myId: String, myName: String): WallPost {
    val current = reactions.firstOrNull { it.emoji == emoji }
    val updated = when {
        current == null -> reactions + WallReaction(emoji, listOf(myId), listOf(myName))

        current.isMine(myId) -> {
            val index = current.userIds.indexOf(myId)
            val left = current.copy(
                userIds = current.userIds.filterIndexed { i, _ -> i != index },
                names = current.names.filterIndexed { i, _ -> i != index },
            )
            reactions.map { if (it.emoji == emoji) left else it }.filter { it.count > 0 }
        }

        else -> reactions.map {
            if (it.emoji == emoji) it.copy(userIds = it.userIds + myId, names = it.names + myName) else it
        }
    }
    return copy(
        reactions = updated.sortedBy {
            WALL_REACTIONS.indexOf(it.emoji).let { i ->
                if (i <
                    0
                ) {
                    Int.MAX_VALUE
                } else {
                    i
                }
            }
        },
    )
}

/** Family Wall calls to the Picfort server (T-001). */
@Singleton
class WallApi @Inject constructor(
    private val server: PicfortServerClient,
    private val settings: FrameSettingsStore,
    private val json: Json,
) {
    val isConfigured: Boolean get() = server.isConfigured

    /** [address] and [apiKey] other than the saved ones are for testing a server before saving it. */
    suspend fun posts(limit: Int = 100, address: String = settings.frameUrl, apiKey: String? = null): List<WallPost> {
        val base = base(address)
        val url = base.newBuilder().addPathSegment("wall").addQueryParameter("limit", "$limit").build()
        val text = execute(Request.Builder().url(url).apply { apiKey?.let { picfortKey(it) } }.build())
        return json.decodeFromString<List<WallPostDto>>(text).map { it.toPost(base) }
    }

    /** [photo] is a JPEG, or a GIF sent as it is ([gif]) so it stays animated (T-147). */
    suspend fun create(text: String?, photo: ByteArray?, gif: Boolean = false, place: PostPlace? = null): WallPost {
        val base = base()
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            text?.let { addFormDataPart("text", it) }
            place?.let {
                addFormDataPart("lat", it.lat.toString())
                addFormDataPart("lon", it.lon.toString())
                it.name?.let { name -> addFormDataPart("place", name) }
            }
            photo?.let {
                val (name, type) = if (gif) "photo.gif" to "image/gif" else "photo.jpg" to "image/jpeg"
                addFormDataPart("photo", name, it.toRequestBody(type.toMediaType()))
            }
        }.build()
        val url = base.newBuilder().addPathSegment("wall").build()
        return json.decodeFromString<WallPostDto>(execute(Request.Builder().url(url).post(body).build())).toPost(base)
    }

    /** One post, also one older than [posts] reaches (T-154). */
    suspend fun post(id: Int): WallPost {
        val base = base()
        val url = base.newBuilder().addPathSegment("wall").addPathSegment("$id").build()
        return json.decodeFromString<WallPostDto>(execute(Request.Builder().url(url).build())).toPost(base)
    }

    /** Every post with a place; null when the server is too old for them (T-154). */
    suspend fun places(): List<MapNote>? {
        val base = base()
        val url = base.newBuilder().addPathSegments("wall/places").build()
        val outdated = PicfortServerException.Outdated("places on posts")
        val body = try {
            server.execute(Request.Builder().url(url).build()) { outdated }.body
        } catch (e: PicfortServerException.Outdated) {
            return null
        }
        return parseMapNotes(json, body, base)
    }

    /** Takes the place off my post, which stays. */
    suspend fun removePlace(id: Int): WallPost {
        val base = base()
        val url = base.newBuilder().addPathSegment("wall").addPathSegment("$id").addPathSegment("place").build()
        return json.decodeFromString<WallPostDto>(execute(Request.Builder().url(url).delete().build())).toPost(base)
    }

    suspend fun delete(id: Int) {
        val url = base().newBuilder().addPathSegment("wall").addPathSegment("$id").build()
        execute(Request.Builder().url(url).delete().build())
    }

    suspend fun togglePin(id: Int): WallPost {
        val base = base()
        val url = base.newBuilder().addPathSegment("wall").addPathSegment("$id").addPathSegment("pin").build()
        val request = Request.Builder().url(url).put(ByteArray(0).toRequestBody()).build()
        return json.decodeFromString<WallPostDto>(execute(request)).toPost(base)
    }

    /** Adds ([add]) or removes the caller's [emoji] on post [id] (T-084); the post as it is now. */
    suspend fun react(id: Int, emoji: String, add: Boolean): WallPost {
        val base = base()
        val url = base.newBuilder().addPathSegment("wall").addPathSegment("$id").addPathSegment("reactions")
            .apply { if (!add) addQueryParameter("emoji", emoji) }
            .build()
        val request = if (add) {
            val body = buildJsonObject {
                put("emoji", emoji)
            }.toString().toRequestBody("application/json".toMediaType())
            Request.Builder().url(url).put(body).build()
        } else {
            Request.Builder().url(url).delete().build()
        }
        return json.decodeFromString<WallPostDto>(execute(request)).toPost(base)
    }

    /** My posts whose first reaction by someone else came after [since] (ISO time), oldest first. */
    suspend fun firstReactions(since: String): List<FirstReactionDto> {
        val url = base().newBuilder().addPathSegment("wall").addPathSegment("first-reactions")
            .addQueryParameter("since", since)
            .build()
        val text = server.execute(Request.Builder().url(url).build()) {
            PicfortServerException.Outdated("wall reactions")
        }.body
        return json.decodeFromString<FirstReactionsDto>(text).items
    }

    /** All comments on post [postId], oldest first (T-146). */
    suspend fun comments(postId: Int): List<WallComment> {
        val url = commentsUrl(postId).build()
        return json.decodeFromString<WallCommentsDto>(execute(Request.Builder().url(url).build())).items
            .map { it.toComment() }
    }

    suspend fun addComment(postId: Int, text: String): WallComment {
        val body = buildJsonObject { put("text", text) }.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url(commentsUrl(postId).build()).post(body).build()
        return json.decodeFromString<WallCommentDto>(execute(request)).toComment()
    }

    suspend fun deleteComment(postId: Int, commentId: Int) {
        val url = commentsUrl(postId).addPathSegment("$commentId").build()
        execute(Request.Builder().url(url).delete().build())
    }

    /** Comments by others on my posts after [since] (ISO time), oldest first (T-146). */
    suspend fun newComments(since: String): List<NewCommentDto> {
        val url = base().newBuilder().addPathSegment("wall").addPathSegment("new-comments")
            .addQueryParameter("since", since)
            .build()
        val text = server.execute(Request.Builder().url(url).build()) {
            PicfortServerException.Outdated("wall comments")
        }.body
        return json.decodeFromString<NewCommentsDto>(text).items
    }

    private fun commentsUrl(postId: Int) =
        base().newBuilder().addPathSegment("wall").addPathSegment("$postId").addPathSegment("comments")

    /**
     * Full-colour URL of what the frame currently shows (`/frame/photo`, T-091), versioned so
     * Coil reloads whenever the frame switches photo. Null when the browser frame is off or empty.
     */
    suspend fun framePhoto(): FramePhoto? {
        val base = base()
        val stateUrl = base.newBuilder().addPathSegment("frame").addPathSegment("state").build()
        val text = server.execute(Request.Builder().url(stateUrl).build()) {
            PicfortServerException.Other("Browser frame unavailable")
        }.body
        val state = json.decodeFromString<FrameStateDto>(text)
        if (!state.shown) return null
        fun sized(w: Int, h: Int) = base.newBuilder()
            .addPathSegment("frame")
            .addPathSegment("photo")
            .addQueryParameter("w", w.toString())
            .addQueryParameter("h", h.toString())
            .addQueryParameter("v", state.version.toString())
            .build()
            .toString()
        // Square bounding box so both landscape and portrait frame photos stay sharp.
        // The backdrop is drawn blurred over the whole Wall: a tiny copy is enough (T-106).
        return FramePhoto(
            url = sized(1080, 1080),
            backdropUrl = sized(BACKDROP_SIDE, BACKDROP_SIDE),
            fullUrl = sized(FULL_PHOTO_SIDE, FULL_PHOTO_SIDE),
        )
    }

    private fun base(address: String = settings.frameUrl) = server.base(address)

    private suspend fun execute(request: Request): String = server.execute(request) {
        if (request.url.pathSegments.last() == "wall") {
            PicfortServerException.NoWall()
        } else {
            PicfortServerException.Other("This post no longer exists")
        }
    }.body
}
