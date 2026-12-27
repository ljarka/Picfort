package com.github.ljarka.picfort.ui.wall

import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Notifications of reactions (T-084) and comments (T-146) on my posts. */
class WallNotificationsTest {
    private val heart = WALL_REACTIONS[0]
    private val thumb = WALL_REACTIONS[1]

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

    @Test
    fun `first reaction notifications name who and what`() {
        val items = listOf(
            FirstReactionDto(
                postId = 1,
                text = "Pierwsze pomidory",
                at = "2026-11-10T12:03:00Z",
                by = "Tata",
                emoji = heart,
            ),
            FirstReactionDto(
                postId = 2,
                text = null,
                hasPhoto = true,
                at = "2026-11-10T12:04:00Z",
                by = "Ola",
                emoji = thumb,
            ),
            FirstReactionDto(
                postId = 2,
                text = null,
                hasPhoto = true,
                at = "2026-11-10T12:05:00Z",
                by = "Ola",
                emoji = thumb,
            ),
        )
        assertEquals(
            listOf(
                ReactionNotification(1, "Tata reacted $heart", "Pierwsze pomidory"),
                ReactionNotification(2, "Ola reacted $thumb", "Your photo"),
            ),
            planReactionNotifications(items),
        )
    }

    @Test
    fun `cursor times have whole seconds like the server's`() {
        assertEquals("2026-11-10T12:03:04Z", isoSeconds(Instant.parse("2026-11-10T12:03:04.567Z")))
    }
}
