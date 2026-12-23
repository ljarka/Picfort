package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import java.time.Instant
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Comments under wall posts (T-146): parsing, optimistic changes, permissions, notifications. */
class WallCommentsTest {

    private val post = WallPost(
        id = 7, authorId = "mama", authorName = "Mama", text = "Obiad", photoUrl = null,
        photoWidth = null, photoHeight = null, pinned = false, created = Instant.EPOCH,
    )

    private fun comment(id: Int, author: String = "tata", text: String = "c$id") =
        WallComment(id, postId = 7, authorId = author, authorName = author, text = text, created = Instant.EPOCH)

    @Test
    fun `parses the comment count and preview, and posts from an older server have none`() {
        val dto = Json { ignoreUnknownKeys = true }.decodeFromString<WallPostDto>(
            """{"id":7,"author_id":"mama","author":"Mama","text":"Obiad","created":"2026-11-10T12:00:00Z",
               "comment_count":3,"comments_preview":[
                 {"id":2,"post_id":7,"author_id":"tata","author":"Tata","text":"Już idę","created":"2026-11-10T12:05:00Z"},
                 {"id":3,"post_id":7,"author_id":"ola","author":"Ola","text":"Ja też","created":"2026-11-10T12:06:00Z"}]}""",
        )
        val p = dto.toPost("http://server".toHttpUrl())
        assertEquals(3, p.commentCount)
        assertEquals(listOf("Już idę", "Ja też"), p.latestComments.map { it.text })
        assertEquals(Instant.parse("2026-11-10T12:05:00Z"), p.latestComments[0].created)
        val old = Json.decodeFromString<WallPostDto>(
            """{"id":1,"author_id":"mama","author":"Mama","created":"2026-11-10T12:00:00Z"}""",
        ).toPost("http://server".toHttpUrl())
        assertEquals(0 to emptyList<WallComment>(), old.commentCount to old.latestComments)
    }

    @Test
    fun `sending shows the comment at once, then the server's copy, or takes it back`() {
        val loaded = post.withComments(listOf(comment(1), comment(2)))
        val sending = loaded.withComment(comment(-1, author = "mama", text = "Smacznego"))
        assertEquals(3, sending.commentCount)
        assertEquals(listOf(1, 2, -1), sending.latestComments.map { it.id })

        val sent = sending.withCommentReplaced(-1, comment(9, author = "mama", text = "Smacznego"))
        assertEquals(3, sent.commentCount)
        assertEquals(listOf(1, 2, 9), sent.latestComments.map { it.id })

        val failed = sending.withoutComment(-1)
        assertEquals(loaded, failed)
        assertSame(loaded, loaded.withoutComment(42))
    }

    @Test
    fun `the card shows only the latest comment and offers the rest`() {
        val five = post.copy(commentCount = 5, latestComments = listOf(comment(4), comment(5)))
        assertEquals(listOf(5), five.previewComments().map { it.id })
        assertEquals("View all 5 comments", moreCommentsText(five, shown = 1))
        assertNull(moreCommentsText(post.withComments(listOf(comment(1))), shown = 1))
    }

    @Test
    fun `comment and post authors delete sent comments, others don't`() {
        val state = FamilyWallUiState(myId = "tata")
        assertTrue(state.canDelete(comment(1, author = "tata"), post))
        assertFalse(state.canDelete(comment(1, author = "ola"), post))
        assertFalse(state.canDelete(comment(-1, author = "tata"), post))
        assertTrue(state.copy(myId = "mama").canDelete(comment(1, author = "ola"), post))
    }

    @Test
    fun `the open post is found by id and comment authors fall back to their saved name`() {
        val tata = FamilyMember("tata", "Tata", avatarUrl = null, color = avatarColor("blue"))
        val state = FamilyWallUiState(members = listOf(tata), posts = listOf(post), openPostId = 7)
        assertEquals(post, state.openPost)
        assertEquals("Tata", state.authorOf(comment(1)).name)
        assertEquals("Gość", state.authorOf(comment(2, author = "guest").copy(authorName = "Gość")).name)
        assertNull(state.copy(openPostId = 8).openPost)
    }

    @Test
    fun `an opened post stays on the Wall once the feed has it, and only an older one goes when closed`() {
        val known = post.copy(id = 6)
        val opened = FamilyWallUiState(posts = listOf(known, post), openPostId = 7, olderPostId = 7)

        val inFeed = opened.withFeed(listOf(post, known))
        assertEquals(listOf(7, 6), inFeed.posts.map { it.id })
        assertNull("closing the comments would remove it", inFeed.olderPostId)

        val tooOld = opened.withFeed(listOf(known))
        assertEquals(listOf(6, 7), tooOld.posts.map { it.id })
        assertEquals(7, tooOld.olderPostId)
    }

    @Test
    fun `a refresh keeps the open post's comments and posts being sent`() {
        val loaded = post.withComments(listOf(comment(1), comment(2), comment(3)))
        val state = FamilyWallUiState(posts = listOf(post.copy(id = -1), loaded), openPostId = 7, isLoading = true)

        val fresh = state.withFeed(listOf(loaded.copy(latestComments = listOf(comment(2), comment(3)))))
        assertEquals(listOf(7, -1), fresh.posts.map { it.id })
        assertEquals(listOf(1, 2, 3), fresh.openPost?.latestComments?.map { it.id })
        assertFalse(fresh.isLoading)
    }

    @Test
    fun `one notification per post, quoting the newest comment`() {
        fun new(id: Int, postId: Int, by: String, text: String, postText: String? = "Pierwsze pomidory") =
            NewCommentDto(
                id,
                postId,
                postText,
                hasPhoto = postText == null,
                by = by,
                text = text,
                at = "2026-11-10T12:0$id:00Z",
            )
        val items = listOf(
            new(1, 1, "Tata", "Piękne!"),
            new(2, 2, "Ola", "Super", postText = null),
            new(3, 2, "Babcia", "Wspaniałe zdjęcie, " + "bardzo ".repeat(20)),
            new(4, 2, "Ola", "Zgadzam się"),
        )
        val notifications = planCommentNotifications(items)
        assertEquals(
            ReactionNotification(1, "Tata commented on „Pierwsze pomidory”", "„Piękne!”"),
            notifications[0],
        )
        assertEquals(2, notifications[1].postId)
        assertEquals("3 new comments on your photo", notifications[1].title)
        assertEquals("Ola, Babcia · Ola: „Zgadzam się”", notifications[1].text)
        val long = planCommentNotifications(listOf(items[2])).single().text
        assertTrue(long, long.length <= 82 && long.endsWith("…”"))
    }
}
