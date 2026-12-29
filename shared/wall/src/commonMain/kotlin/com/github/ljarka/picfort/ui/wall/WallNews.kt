package com.github.ljarka.picfort.ui.wall

import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val COMMENT_PREVIEW_CHARS = 80

/** A notification for the first reaction on one of my posts (T-084), or for new comments on it (T-146). */
data class ReactionNotification(val postId: Int, val title: String, val text: String)

/**
 * One notification per post (T-146): "Tata commented on Pierwsze pomidory" / "„Piękne!”", or for
 * several comments "3 new comments on …" with who wrote them and the newest text.
 */
fun planCommentNotifications(items: List<NewCommentDto>): List<ReactionNotification> =
    items.groupBy { it.postId }.map { (postId, comments) ->
        val first = comments.first()
        val about = first.postText?.trim()?.takeIf { it.isNotEmpty() }?.let { "„${it.shorten(40)}”" }
            ?: if (first.hasPhoto) "your photo" else "your post"
        val last = comments.last()
        val quote = "„${last.text.trim().shorten(COMMENT_PREVIEW_CHARS)}”"
        if (comments.size == 1) {
            ReactionNotification(postId, "${last.by.ifBlank { "Someone" }} commented on $about", quote)
        } else {
            val who = comments.map { it.by.ifBlank { "Someone" } }.distinct().joinToString(", ")
            ReactionNotification(postId, "${comments.size} new comments on $about", "$who · ${last.by}: $quote")
        }
    }

private fun String.shorten(max: Int) = if (length <= max) this else take(max - 1).trimEnd() + "…"

/** "Tata reacted ❤️" / the post's text, or "your photo" for a photo without text. */
fun planReactionNotifications(items: List<FirstReactionDto>): List<ReactionNotification> =
    items.distinctBy { it.postId }.map { item ->
        val about = item.text?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (item.hasPhoto) "Your photo" else "Your post"
        ReactionNotification(
            postId = item.postId,
            title = "${item.by.ifBlank { "Someone" }} reacted ${item.emoji}",
            text = about,
        )
    }

/** ISO time the server compares as text: `2026-11-18T12:00:00Z`. */
fun isoSeconds(at: Instant): String = Instant.fromEpochSeconds(at.epochSeconds).toString()

/**
 * Reads my posts' first reactions after the saved cursor and moves the cursor to the newest one
 * (T-084). The first run only starts the cursor and notifies nothing.
 */
suspend fun checkFirstReactions(
    api: WallApi,
    cursor: WallNewsCursor,
    userId: String,
    now: Instant = Clock.System.now(),
): List<ReactionNotification> {
    val since = cursor.since(userId)
    if (since == null) {
        cursor.save(userId, isoSeconds(now))
        return emptyList()
    }
    val items = api.firstReactions(since)
    if (items.isEmpty()) return emptyList()
    cursor.save(userId, items.maxOf { it.at })
    return planReactionNotifications(items)
}

/** Comments have their own cursor, beside the reactions'. */
internal fun commentsCursor(userId: String) = "comments:$userId"

/** Like [checkFirstReactions], for comments by others on my posts (T-146), with its own cursor. */
suspend fun checkNewComments(
    api: WallApi,
    cursor: WallNewsCursor,
    userId: String,
    now: Instant = Clock.System.now(),
): List<ReactionNotification> {
    val key = commentsCursor(userId)
    val since = cursor.since(key)
    if (since == null) {
        cursor.save(key, isoSeconds(now))
        return emptyList()
    }
    val items = api.newComments(since)
    if (items.isEmpty()) return emptyList()
    cursor.save(key, items.maxOf { it.at })
    return planCommentNotifications(items)
}

/**
 * Where this phone stopped reading the news, per Immich user (T-084). Starts at "now" the first time, so reactions
 * from before the app knew about them never notify.
 */
interface WallNewsCursor {
    fun since(userId: String): String?
    fun save(userId: String, since: String)
}

/** What a system does with the news of my posts. */
interface WallNewsAlerts {
    fun showReaction(item: ReactionNotification)
    fun showComments(item: ReactionNotification)
}

/** Asks for reactions and comments on my posts and shows them (T-174). Android's `WallNotificationChecker` does the same. */
class WallNews(
    private val api: WallApi,
    private val cursor: WallNewsCursor,
    private val alerts: WallNewsAlerts,
    private val userId: String,
) {
    private val lock = Mutex()

    /** Nothing about the posts in [onScreen] is shown: whoever looks at them sees it there. */
    suspend fun check(onScreen: Set<Int> = emptySet(), now: Instant = Clock.System.now()) = lock.withLock {
        ask {
            checkFirstReactions(api, cursor, userId, now)
        }.filter { it.postId !in onScreen }.forEach(alerts::showReaction)
        ask {
            checkNewComments(api, cursor, userId, now)
        }.filter { it.postId !in onScreen }.forEach(alerts::showComments)
    }

    /** Offline or an older server: the cursor stays, and the next time asks for the same. */
    private suspend fun ask(news: suspend () -> List<ReactionNotification>): List<ReactionNotification> = try {
        news()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
}
