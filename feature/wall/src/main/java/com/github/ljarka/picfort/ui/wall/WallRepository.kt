package com.github.ljarka.picfort.ui.wall

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import com.github.ljarka.picfort.core.model.BirthDate
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.isTestAccount
import com.github.ljarka.picfort.core.model.meFirst
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.compressImageUri
import com.github.ljarka.picfort.core.ui.avatar.UNKNOWN_MEMBER_COLOR
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import com.github.ljarka.picfort.core.ui.avatar.initials
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class WallRepository @Inject constructor(
    private val api: WallApi,
    private val accessTokenStore: AccessTokenStore,
    @ApplicationContext private val context: Context,
) {
    val isConfigured: Boolean get() = api.isConfigured
    val myId: String get() = accessTokenStore.userId

    suspend fun posts(): List<WallPost> = api.posts()

    /** Full-colour photo currently shown on the frame (`/frame/photo`), or null (T-091). */
    suspend fun framePhoto(): FramePhoto? = runCatching { api.framePhoto() }.getOrNull()

    /**
     * [photo] is compressed before upload (longest edge 1920 px, JPEG 85%), except a GIF, which
     * goes as it is so the meme stays animated (T-147).
     */
    suspend fun create(text: String?, photo: Uri?, place: PostPlace? = null): WallPost {
        val gif = photo?.let { readGif(it) }
        return api.create(
            text?.trim()?.takeIf { it.isNotEmpty() },
            gif ?: photo?.let { compress(it) },
            gif = gif != null,
            place = place,
        )
    }

    /** The file's bytes when [uri] is a GIF no larger than the server takes, else null. */
    private suspend fun readGif(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val header = resolver.openInputStream(uri)?.use { it.readUpTo(4) } ?: return@withContext null
        if (!isGif(header)) return@withContext null
        resolver.openInputStream(uri)?.use { input ->
            val bytes = input.readUpTo(MAX_GIF_BYTES + 1)
            if (bytes.size > MAX_GIF_BYTES) throw IOException("The GIF is larger than 10 MB")
            bytes
        }
    }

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

    private suspend fun compress(uri: Uri): ByteArray =
        compressImageUri(context, uri, maxEdge = MAX_EDGE, jpegQuality = JPEG_QUALITY)

    private companion object {
        const val MAX_EDGE = 1920
        const val JPEG_QUALITY = 85
        const val MAX_GIF_BYTES = 10 * 1024 * 1024
    }
}
