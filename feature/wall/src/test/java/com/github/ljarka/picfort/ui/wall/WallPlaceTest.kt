package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.CurrentLocation
import com.github.ljarka.picfort.core.model.PhonePoint
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WallPlaceTest {
    private val phone = object : CurrentLocation {
        override var isAllowed = true
        var here: PhonePoint? = PhonePoint(10.123456, -20.987654, 12.0)

        override suspend fun current() = here
    }
    private val asked = mutableListOf<Pair<Double, Double>>()
    private var names = PlaceNames { lat, lon ->
        asked += lat to lon
        "Zakopane"
    }

    private suspend fun find(exact: Boolean) = PlaceFinder(phone, names).find(exact)

    @Test
    fun `on the Wall the place is rounded, also for the name lookup`() = runTest {
        assertEquals(PlaceState.Found(PostPlace(10.123, -20.988, "Zakopane")), find(exact = false))
        assertEquals(listOf(10.123 to -20.988), asked)
    }

    @Test
    fun `on the map the place is exact`() = runTest {
        assertEquals(PlaceState.Found(PostPlace(10.123456, -20.987654, "Zakopane")), find(exact = true))
    }

    @Test
    fun `without a name, or when Immich doesn't answer, the place is still added`() = runTest {
        val nameless = PlaceState.Found(PostPlace(10.123, -20.988, null))
        names = PlaceNames { _, _ -> null }
        assertEquals(nameless, find(exact = false))
        names = PlaceNames { _, _ -> throw IOException("offline") }
        assertEquals(nameless, find(exact = false))
        names = PlaceNames { _, _ -> awaitCancellation() }
        assertEquals(nameless, find(exact = false))
        assertEquals("Location added", nameless.chipText())
        assertEquals("On the map", nameless.place.label)
    }

    @Test
    fun `no position or no permission is no place`() = runTest {
        phone.here = null
        assertEquals(PlaceState.Failed(denied = false), find(exact = true))
        phone.isAllowed = false
        assertEquals(PlaceState.Failed(denied = true), find(exact = true))
    }

    @Test
    fun `an exact place says when it is rough`() = runTest {
        phone.here = PhonePoint(1.0, 2.0, 1_960.0)
        assertEquals("Zakopane, within about 2 km", (find(exact = true) as PlaceState.Found).chipText())
        assertEquals("Zakopane", (find(exact = false) as PlaceState.Found).chipText())
        phone.here = PhonePoint(1.0, 2.0, 250.0)
        assertEquals("Zakopane, within about 250 m", (find(exact = true) as PlaceState.Found).chipText())
    }

    @Test
    fun `reads Immich's place names`() {
        fun name(body: String) = parsePlaceName(Json { ignoreUnknownKeys = true }, body)
        assertEquals("Zakopane", name("""[{"city":"Zakopane","state":"Lesser Poland","country":"Poland"}]"""))
        assertEquals("Poland", name("""[{"city":null,"state":"","country":"Poland"}]"""))
        assertNull(name("""[{"city":null,"state":null,"country":null}]"""))
        assertNull(name("[]"))
    }

    @Test
    fun `reads places of posts and the map's notes`() {
        val base = "http://192.168.0.105:5000".toHttpUrl()
        val post = """{"id":2,"author_id":"u2","author":"Tata","text":"Las","photo_url":"/wall/photo/abc.jpg",
            "created":"2026-12-22T10:00:00Z","location":%s}"""
        fun place(location: String) = Json.decodeFromString<WallPostDto>(post.format(location)).toPost(base).place
        assertEquals(PostPlace(1.5, 2.5, "Las"), place("""{"lat":1.5,"lon":2.5,"place":"Las"}"""))
        assertNull(place("null"))

        val body = """{"items":[${post.format("""{"lat":1.5,"lon":2.5,"place":null}""")}]}"""
        val note = parseMapNotes(Json, body, base).single()
        assertEquals("http://192.168.0.105:5000/wall/photo/abc.jpg", note.photoUrl)
        assertEquals(Triple(1.5, 2.5, null), Triple(note.lat, note.lon, note.place))
    }
}
