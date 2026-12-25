package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.serialization.json.Json

/** Comments under wall posts (T-146): parsing, optimistic changes, permissions. */
class WallCommentsTest {

    private val post = WallPost(
        id = 7, authorId = "mama", authorName = "Mama", text = "Obiad", photoUrl = null,
        photoWidth = null, photoHeight = null, pinned = false, created = Instant.fromEpochMilliseconds(0),
    )

    private fun comment(id: Int, author: String = "tata", text: String = "c$id") = WallComment(
        id,
        postId = 7,
        authorId = author,
        authorName = author,
        text = text,
        created = Instant.fromEpochMilliseconds(0),
    )

    @Test
    fun `parses the comment count and preview and posts from an older server have none`() {
        val dto = Json { ignoreUnknownKeys = true }.decodeFromString<WallPostDto>(
            """{"id":7,"author_id":"mama","author":"Mama","text":"Obiad","created":"2026-11-10T12:00:00Z",
               "comment_count":3,"comments_preview":[
                 {"id":2,"post_id":7,"author_id":"tata","author":"Tata","text":"Już idę","created":"2026-11-10T12:05:00Z"},
                 {"id":3,"post_id":7,"author_id":"ola","author":"Ola","text":"Ja też","created":"2026-11-10T12:06:00Z"}]}""",
        )
        val p = dto.toPost { "http://server$it" }
        assertEquals(3, p.commentCount)
        assertEquals(listOf("Już idę", "Ja też"), p.latestComments.map { it.text })
        assertEquals(Instant.parse("2026-11-10T12:05:00Z"), p.latestComments[0].created)
        val old = Json.decodeFromString<WallPostDto>(
            """{"id":1,"author_id":"mama","author":"Mama","created":"2026-11-10T12:00:00Z"}""",
        ).toPost { "http://server$it" }
        assertEquals(0 to emptyList<WallComment>(), old.commentCount to old.latestComments)
    }

    @Test
    fun `sending shows the comment at once then the server copy or takes it back`() {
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
    fun `comment and post authors delete sent comments others do not`() {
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
    fun `an opened post stays on the Wall once the feed has it and only an older one goes when closed`() {
        val known = post.copy(id = 6)
        val opened = FamilyWallUiState(posts = listOf(known, post), openPostId = 7, olderPostId = 7)

        val inFeed = opened.withFeed(listOf(post, known))
        assertEquals(listOf(7, 6), inFeed.posts.map { it.id })
        assertNull(inFeed.olderPostId, "closing the comments would remove it")

        val tooOld = opened.withFeed(listOf(known))
        assertEquals(listOf(6, 7), tooOld.posts.map { it.id })
        assertEquals(7, tooOld.olderPostId)
    }

    @Test
    fun `a refresh keeps the open post comments and posts being sent`() {
        val loaded = post.withComments(listOf(comment(1), comment(2), comment(3)))
        val state = FamilyWallUiState(posts = listOf(post.copy(id = -1), loaded), openPostId = 7, isLoading = true)

        val fresh = state.withFeed(listOf(loaded.copy(latestComments = listOf(comment(2), comment(3)))))
        assertEquals(listOf(7, -1), fresh.posts.map { it.id })
        assertEquals(listOf(1, 2, 3), fresh.openPost?.latestComments?.map { it.id })
        assertFalse(fresh.isLoading)
    }
}
