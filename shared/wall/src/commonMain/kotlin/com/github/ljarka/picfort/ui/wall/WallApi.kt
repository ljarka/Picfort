package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.FormPhoto
import com.github.ljarka.picfort.core.server.PhotoForm
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerMethod
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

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

private const val CARD_SIDE = 1080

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

/** The server's time; one that can't be read counts as long ago. */
private fun instantOf(text: String): Instant = Instant.parseOrNull(text) ?: Instant.fromEpochMilliseconds(0)

internal fun WallCommentDto.toComment() = WallComment(
    id = id,
    postId = postId,
    authorId = authorId,
    authorName = author,
    text = text,
    created = instantOf(created),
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

/** [resolve] makes a photo's path its full address. */
internal fun WallPostDto.toPost(resolve: (String) -> String?) = WallPost(
    id = id,
    authorId = authorId,
    authorName = author,
    text = text,
    photoUrl = photoUrl?.let(resolve),
    photoWidth = photoWidth,
    photoHeight = photoHeight,
    pinned = pinned,
    created = instantOf(created),
    reactions = reactions.filter { it.userIds.isNotEmpty() }.map { WallReaction(it.emoji, it.userIds, it.names) },
    commentCount = commentCount,
    latestComments = commentsPreview.map { it.toComment() },
    link = link?.let {
        WallLink(
            url = it.url,
            title = it.title?.takeIf { t -> t.isNotBlank() },
            site = it.site?.takeIf { t -> t.isNotBlank() } ?: linkDomain(it.url),
            isVideo = it.kind == "video",
            imageUrl = it.imageUrl?.let(resolve),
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
            WALL_REACTIONS.indexOf(it.emoji).let { i -> if (i < 0) Int.MAX_VALUE else i }
        },
    )
}

/** Family Wall calls to the Picfort server (T-001). */
class WallApi(private val server: PicfortServer, private val json: Json) {
    val isConfigured: Boolean get() = server.isConfigured

    suspend fun posts(limit: Int = 100): List<WallPost> {
        val body = call(ServerMethod.GET, listOf(WALL), mapOf("limit" to "$limit"))
        return json.decodeFromString<List<WallPostDto>>(body).map { it.toPost(server::resolve) }
    }

    suspend fun create(text: String?, photo: FormPhoto?, place: PostPlace? = null): WallPost {
        val fields = buildMap {
            text?.let { put("text", it) }
            place?.let {
                put("lat", it.lat.toString())
                put("lon", it.lon.toString())
                it.name?.let { name -> put("place", name) }
            }
        }
        return post(call(ServerMethod.POST, listOf(WALL), form = PhotoForm(fields, photo)))
    }

    /** One post, also one older than [posts] reaches (T-154). */
    suspend fun post(id: Int): WallPost = post(call(ServerMethod.GET, listOf(WALL, "$id")))

    /** Takes the place off my post, which stays. */
    suspend fun removePlace(id: Int): WallPost = post(call(ServerMethod.DELETE, listOf(WALL, "$id", "place")))

    suspend fun delete(id: Int) {
        call(ServerMethod.DELETE, listOf(WALL, "$id"))
    }

    suspend fun togglePin(id: Int): WallPost = post(call(ServerMethod.PUT, listOf(WALL, "$id", "pin")))

    /** Adds ([add]) or removes the caller's [emoji] on post [id] (T-084); the post as it is now. */
    suspend fun react(id: Int, emoji: String, add: Boolean): WallPost {
        val path = listOf(WALL, "$id", "reactions")
        return post(
            if (add) {
                call(ServerMethod.PUT, path, body = buildJsonObject { put("emoji", emoji) }.toString())
            } else {
                call(ServerMethod.DELETE, path, mapOf("emoji" to emoji))
            },
        )
    }

    /** My posts whose first reaction by someone else came after [since] (ISO time), oldest first. */
    suspend fun firstReactions(since: String): List<FirstReactionDto> =
        json.decodeFromString<FirstReactionsDto>(news("first-reactions", since, "wall reactions")).items

    /** All comments on post [postId], oldest first (T-146). */
    suspend fun comments(postId: Int): List<WallComment> =
        json.decodeFromString<WallCommentsDto>(call(ServerMethod.GET, listOf(WALL, "$postId", "comments"))).items
            .map { it.toComment() }

    suspend fun addComment(postId: Int, text: String): WallComment {
        val body = buildJsonObject { put("text", text) }.toString()
        val sent = call(ServerMethod.POST, listOf(WALL, "$postId", "comments"), body = body)
        return json.decodeFromString<WallCommentDto>(sent).toComment()
    }

    suspend fun deleteComment(postId: Int, commentId: Int) {
        call(ServerMethod.DELETE, listOf(WALL, "$postId", "comments", "$commentId"))
    }

    /** Comments by others on my posts after [since] (ISO time), oldest first (T-146). */
    suspend fun newComments(since: String): List<NewCommentDto> =
        json.decodeFromString<NewCommentsDto>(news("new-comments", since, "wall comments")).items

    /**
     * Full-colour URL of what the frame currently shows (`/frame/photo`, T-091), versioned so
     * Coil reloads whenever the frame switches photo. Null when the browser frame is off or empty.
     */
    suspend fun framePhoto(): FramePhoto? {
        val reply = server.call(ServerRequest(ServerMethod.GET, listOf("frame", "state"))) {
            PicfortServerException.Other("Browser frame unavailable")
        }
        val state = json.decodeFromString<FrameStateDto>(reply.body)
        // The server's own address: unlike the paths it answers with, "/frame" is below it.
        val base = server.resolve("")?.trimEnd('/')
        if (!state.shown || base == null) return null
        fun sized(side: Int) = "$base/frame/photo?w=$side&h=$side&v=${state.version}"
        // Square bounding box so both landscape and portrait frame photos stay sharp.
        // The backdrop is drawn blurred over the whole Wall: a tiny copy is enough (T-106).
        return FramePhoto(url = sized(CARD_SIDE), backdropUrl = sized(BACKDROP_SIDE), fullUrl = sized(FULL_PHOTO_SIDE))
    }

    private fun post(body: String): WallPost = json.decodeFromString<WallPostDto>(body).toPost(server::resolve)

    /** [feature] is what a server without it is too old for. */
    private suspend fun news(path: String, since: String, feature: String): String =
        server.call(ServerRequest(ServerMethod.GET, listOf(WALL, path), mapOf("since" to since))) {
            PicfortServerException.Outdated(feature)
        }.body

    private suspend fun call(
        method: ServerMethod,
        path: List<String>,
        query: Map<String, String> = emptyMap(),
        body: String? = null,
        form: PhotoForm? = null,
    ): String = server.call(ServerRequest(method, path, query, json = body, form = form)) {
        if (path.size == 1) {
            PicfortServerException.NoWall()
        } else {
            PicfortServerException.Other("This post no longer exists")
        }
    }.body
}

private const val WALL = "wall"
