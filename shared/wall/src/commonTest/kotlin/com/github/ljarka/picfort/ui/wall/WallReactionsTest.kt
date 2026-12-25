package com.github.ljarka.picfort.ui.wall

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.serialization.json.Json

class WallReactionsTest {
    private val heart = WALL_REACTIONS[0]
    private val thumb = WALL_REACTIONS[1]

    private val post = WallPost(
        id = 1, authorId = "mama", authorName = "Mama", text = "Obiad", photoUrl = null,
        photoWidth = null, photoHeight = null, pinned = false, created = Instant.fromEpochMilliseconds(0),
    )

    @Test
    fun `parses reactions and drops empty ones`() {
        val dto = Json.decodeFromString<WallPostDto>(
            """{"id":1,"author_id":"mama","author":"Mama","created":"2026-11-10T12:00:00Z","reactions":[
               {"emoji":"$heart","count":2,"user_ids":["tata","ola"],"names":["Tata","Ola"]},
               {"emoji":"$thumb","count":0,"user_ids":[],"names":[]}]}""",
        )
        val p = dto.toPost { "http://frame:5000$it" }
        assertEquals(listOf(WallReaction(heart, listOf("tata", "ola"), listOf("Tata", "Ola"))), p.reactions)
        assertTrue(p.reactions[0].isMine("ola"))
    }

    @Test
    fun `posts from an older server have no reactions`() {
        val dto = Json.decodeFromString<WallPostDto>(
            """{"id":1,"author_id":"mama","author":"Mama","created":"2026-11-10T12:00:00Z"}""",
        )
        assertEquals(emptyList<WallReaction>(), dto.toPost { "http://frame:5000$it" }.reactions)
    }

    @Test
    fun `toggling adds mine in the fixed order and removes it again`() {
        val withThumb = post.withReactionToggled(thumb, "tata", "Tata")
        val withBoth = withThumb.withReactionToggled(heart, "ola", "Ola")
        assertEquals(listOf(heart, thumb), withBoth.reactions.map { it.emoji })
        val twoHearts = withBoth.withReactionToggled(heart, "tata", "Tata")
        assertEquals(listOf("Ola", "Tata"), twoHearts.reactions[0].names)
        val back = twoHearts.withReactionToggled(heart, "ola", "Ola").withReactionToggled(heart, "tata", "Tata")
        assertEquals(listOf(thumb), back.reactions.map { it.emoji })
    }

    @Test
    fun `summary and who reacted`() {
        val p = post.withReactionToggled(heart, "tata", "Tata").withReactionToggled(heart, "ola", "Ola")
            .withReactionToggled(thumb, "babcia", "Babcia")
        assertEquals("$heart 2  $thumb 1", reactionSummaryText(p.reactions))
        assertEquals("$heart Tata, Ola · $thumb Babcia", reactedText(p.reactions))
        assertEquals(null, reactedText(emptyList()))
    }
}
