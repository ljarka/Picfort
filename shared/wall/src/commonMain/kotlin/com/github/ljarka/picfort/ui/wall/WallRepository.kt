package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.server.FormPhoto
import kotlinx.coroutines.CancellationException

/** The server takes no larger photo. */
const val MAX_WALL_PHOTO_BYTES = 10 * 1024 * 1024

/** A chosen photo, by the address the app shows it at, as it goes to the server: small enough, or a GIF unchanged. */
fun interface WallPhotos {
    suspend fun read(address: String): FormPhoto
}

class WallRepository(
    private val api: WallApi,
    private val photos: WallPhotos,
    private val currentUserId: () -> String,
) {
    val isConfigured: Boolean get() = api.isConfigured
    val myId: String get() = currentUserId()

    suspend fun posts(): List<WallPost> = api.posts()

    /** Full-colour photo currently shown on the frame (`/frame/photo`), or null (T-091). */
    suspend fun framePhoto(): FramePhoto? = try {
        api.framePhoto()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    suspend fun create(text: String?, photo: String?, place: PostPlace? = null): WallPost =
        api.create(text?.trim()?.takeIf { it.isNotEmpty() }, photo?.let { photos.read(it) }, place)

    suspend fun post(id: Int): WallPost = api.post(id)

    suspend fun removePlace(id: Int): WallPost = api.removePlace(id)

    suspend fun delete(id: Int) = api.delete(id)

    suspend fun togglePin(id: Int): WallPost = api.togglePin(id)

    /** Adds my [emoji] to [post], or removes it when it is already mine (T-084). */
    suspend fun toggleReaction(post: WallPost, emoji: String): WallPost {
        val mine = post.reactions.any { it.emoji == emoji && it.isMine(myId) }
        return api.react(post.id, emoji, add = !mine)
    }

    suspend fun comments(postId: Int): List<WallComment> = api.comments(postId)

    suspend fun addComment(postId: Int, text: String): WallComment = api.addComment(postId, text.trim())

    suspend fun deleteComment(comment: WallComment) = api.deleteComment(comment.postId, comment.id)
}
