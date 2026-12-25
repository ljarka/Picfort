package com.github.ljarka.picfort.ui.wall

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.Json

/** A place on a post (T-154). */
class PostPlaceTest {
    private val here = PostPlace(1.0, 2.0, "Zakopane")

    @Test
    fun `an exact place says when it is rough`() {
        assertEquals("Zakopane", PlaceState.Found(here).chipText())
        assertEquals("Zakopane, within about 2 km", PlaceState.Found(here, accuracyM = 1_960.0).chipText())
        assertEquals("Zakopane, within about 250 m", PlaceState.Found(here, accuracyM = 250.0).chipText())
    }

    @Test
    fun `a place without a name still has something to show`() {
        val nameless = here.copy(name = null)
        assertEquals("Location added", PlaceState.Found(nameless).chipText())
        assertEquals("On the map", nameless.label)
    }

    @Test
    fun `reads the place of a post`() {
        fun place(location: String) = Json.decodeFromString<WallPostDto>(
            """{"id":2,"author_id":"u2","author":"Tata","created":"2026-12-22T10:00:00Z","location":$location}""",
        ).toPost { it }.place
        assertEquals(PostPlace(1.5, 2.5, "Las"), place("""{"lat":1.5,"lon":2.5,"place":"Las"}"""))
        assertNull(place("null"))
    }
}
