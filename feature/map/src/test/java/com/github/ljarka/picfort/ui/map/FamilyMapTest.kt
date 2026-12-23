package com.github.ljarka.picfort.ui.map

import androidx.compose.ui.graphics.Color
import com.github.ljarka.picfort.core.model.CurrentLocation
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.model.MapNotes
import com.github.ljarka.picfort.core.model.MapPhoto
import com.github.ljarka.picfort.core.model.MapPhotos
import com.github.ljarka.picfort.core.model.PhonePoint
import com.github.ljarka.picfort.core.network.PicfortServerException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyMapTest {
    private val now = Instant.parse("2026-12-22T12:00:00Z")

    private fun at(age: Duration, accuracy: Double? = 25.0) = Position(10.0, 20.0, accuracy, now - age)

    private val backend = object : FamilyPositionsBackend {
        override var isConfigured = true
        var answer: () -> Map<String, Position> = { mapOf("mama" to at(Duration.ofMinutes(12))) }
        var calls = 0

        override suspend fun all(): Map<String, Position> {
            calls++
            return answer()
        }
    }

    private val family = object : FamilyMemberProvider {
        override val myId = "mama"
        override val hiddenIds = MutableStateFlow(setOf("test"))
        override val members = MutableStateFlow(listOf(member("mama"), member("tata")))
        override val allMembers =
            MutableStateFlow(members.value + member("kuba").copy(isImmichUser = false) + member("ola"))
        override val myPersonIds = MutableStateFlow(mapOf("mama" to "p-mama", "kuba" to "p-kuba"))

        override suspend fun refresh() = null
    }

    private var notes: () -> List<MapNote>? = { listOf(note(1), note(2), note(3, lat = 11.0)) }
    private val preferences = object : MapPreferences {
        override var showNotes = true
        override var showPhotos = false
    }

    private fun photo(id: String, lat: Double) = MapPhoto(id, lat, 20.0, "thumb/$id")

    private val photos = object : MapPhotos {
        var answer: () -> List<MapPhoto> = { listOf(photo("a", 40.0), photo("b", 41.0), photo("c", 42.0)) }
        val calls = mutableListOf<String>()

        override suspend fun best(): List<MapPhoto> {
            calls += "best"
            return answer()
        }

        override suspend fun bestIdsOf(personId: String): Set<String> {
            calls += personId
            return if (personId == "p-kuba") setOf("b", "no location") else emptySet()
        }

        override fun viewerSource(ids: List<String>) = "map"
    }

    private fun note(id: Int, lat: Double = 10.0, author: String = "tata") =
        MapNote(id, author, author, "n$id", null, now, lat, 20.0, null)

    private val phone = object : CurrentLocation {
        override var isAllowed = true
        var answer: suspend () -> PhonePoint? = { PhonePoint(50.0, 20.0, 30.0) }

        override suspend fun current() = answer()
    }

    private val sent = mutableListOf<String>()
    private var access = LocationAccess.Always

    private val reporter = LocationReporter(
        backend = object : MyLocationBackend {
            override val isConfigured = true

            override suspend fun put(fix: Fix) {
                sent += "put"
            }

            override suspend fun delete() = Unit
        },
        phone = object : PhoneLocation {
            override fun access() = access

            override suspend fun current() = Fix(1.0, 2.0, null, 0)
        },
        store = object : LocationSharingStore {
            var sharing = true

            override fun isSharing(userId: String) = sharing

            override fun setSharing(userId: String, value: Boolean) {
                sharing = value
            }

            override fun isDeletePending(userId: String) = false

            override fun setDeletePending(userId: String, value: Boolean) = Unit
        },
        account = { Account("mama", "token") },
        scope = CoroutineScope(Dispatchers.Unconfined),
        elapsed = { 0 },
        log = {},
    )

    private fun member(id: String) = FamilyMember(id, id.replaceFirstChar(Char::uppercase), null, Color.Red)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.open(): FamilyMapViewModel {
        val mapNotes = object : MapNotes {
            override suspend fun all() = notes()
        }
        val clock = Clock.fixed(now, ZoneOffset.UTC)
        val vm = FamilyMapViewModel(backend, family, reporter, {}, mapNotes, photos, preferences, phone, clock)
        backgroundScope.launch { vm.state.collect {} }
        backgroundScope.launch { vm.keepFresh() }
        runCurrent()
        return vm
    }

    @Test
    fun `members are joined with their positions`() = runTest {
        val state = open().state.value
        assertTrue(state.loaded)
        assertEquals(
            listOf("mama" to true, "tata" to false),
            state.members.map {
                it.member.id to (it.position != null)
            },
        )
        assertFalse(state.nobodyShares)
    }

    @Test
    fun `opening the map sends my position, and refreshes every minute`() = runTest {
        open()
        assertEquals(listOf("put"), sent)
        val before = backend.calls
        advanceTimeBy(60_001)
        assertEquals(before + 1, backend.calls)
    }

    @Test
    fun `offline keeps the last positions`() = runTest {
        val vm = open()
        backend.answer = { throw PicfortServerException.Unreachable("example.com") }
        advanceTimeBy(60_001)
        assertEquals("Can't reach the Picfort server at example.com", vm.state.value.error)
        assertEquals(1, vm.state.value.onMap.size)
        backend.answer = { emptyMap() }
        advanceTimeBy(60_001)
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.nobodyShares)
    }

    @Test
    fun `without a server nothing is asked`() = runTest {
        backend.isConfigured = false
        assertFalse(open().state.value.configured)
        assertEquals(0, backend.calls)
    }

    @Test
    fun `tapping the selected person shows everyone`() = runTest {
        val vm = open()
        vm.select("tata")
        assertEquals("tata", vm.state.value.selected?.member?.id)
        vm.select("mama")
        assertEquals("mama", vm.state.value.selectedId)
        vm.select("mama")
        assertNull(vm.state.value.selected)
    }

    @Test
    fun `the banner shows while I don't share`() = runTest {
        access = LocationAccess.None
        val vm = open()
        assertTrue(vm.state.value.notSharing)
        access = LocationAccess.WhileInUse
        vm.turnSharingOn()
        assertFalse(vm.state.value.notSharing)
        assertEquals(listOf("put"), sent)
    }

    @Test
    fun `ages and the old rule`() {
        fun short(age: Duration) = at(age).shortAge(now)
        assertEquals("Now", short(Duration.ofSeconds(-30)))
        assertEquals("Now", short(Duration.ofSeconds(119)))
        assertEquals("12 min", short(Duration.ofMinutes(12)))
        assertEquals("3 h", short(Duration.ofHours(3)))
        assertEquals("1 day", short(Duration.ofHours(30)))
        assertEquals("5 days", short(Duration.ofDays(5)))
        assertFalse(at(Duration.ofMinutes(59)).isOld(now))
        assertTrue(at(Duration.ofMinutes(60)).isOld(now))
        assertEquals("12 min ago", at(Duration.ofMinutes(12)).ageLine(now))
        assertEquals("Last seen here 3 h ago", at(Duration.ofHours(3)).ageLine(now))
    }

    @Test
    fun `accuracy in meters or kilometers`() {
        assertEquals("Accurate to about 25 m", at(Duration.ZERO, 25.4).accuracyLine())
        assertEquals("Accurate to about 2 km", at(Duration.ZERO, 2_000.0).accuracyLine())
        assertNull(at(Duration.ZERO, null).accuracyLine())
    }

    @Test
    fun `the view fits everyone, and one person at street level`() {
        assertNull(boundsOf(emptyList()))
        val one = checkNotNull(boundsOf(listOf(at(Duration.ZERO))))
        assertEquals(600.0, (one.north - one.south) * 111_320, 1.0)
        val rough = checkNotNull(boundsOf(listOf(at(Duration.ZERO, 5_000.0))))
        assertEquals(10_000.0, (rough.north - rough.south) * 111_320, 1.0)
        val two = checkNotNull(boundsOf(listOf(at(Duration.ZERO), Position(12.0, 25.0, null, now))))
        assertTrue(two.south < 10 && two.north > 12 && two.west < 20 && two.east > 25)
    }

    @Test
    fun `the accuracy circle is closed and has the right size`() {
        val points = circle(at(Duration.ZERO, 1_113.2))
        assertEquals(points.first(), points.last())
        assertEquals(10.01, points.maxOf { it.second }, 1e-6)
    }

    @Test
    fun `notes at one place open together and leave the map where it is`() = runTest {
        val vm = open()
        val camera = vm.state.value.camera()?.key
        vm.selectNotes(listOf(1, 2))
        assertEquals(1, vm.state.value.selectedNote?.id)
        assertEquals(listOf(2, 3), vm.state.value.otherNotes.map { it.id })
        vm.nextNote()
        assertEquals(2, vm.state.value.selectedNote?.id)
        vm.nextNote()
        assertEquals(1, vm.state.value.selectedNote?.id)
        vm.closeNote()
        assertNull(vm.state.value.selectedNote)
        assertEquals(camera, vm.state.value.camera()?.key)
    }

    @Test
    fun `a person and a note are never selected together, and Show everyone moves the map again`() = runTest {
        val vm = open()
        val start = vm.state.value.camera()?.key
        vm.select("mama")
        vm.selectNotes(listOf(3))
        assertNull(vm.state.value.selected)
        vm.select(null)
        assertNull(vm.state.value.selectedNote)
        assertNotEquals(start, vm.state.value.camera()?.key)
    }

    @Test
    fun `opened from a post the map waits for its place, also with notes off`() = runTest {
        preferences.showNotes = false
        val loadedNotes = notes
        notes = { null }
        val vm = open()
        vm.openAt(3)
        assertNull(vm.state.value.camera())
        notes = loadedNotes
        advanceTimeBy(60_001)
        val state = vm.state.value
        assertEquals(3, state.selectedNote?.id)
        assertEquals(emptyList<MapNote>(), state.otherNotes)
        val bounds = checkNotNull(state.camera()).bounds
        assertTrue(bounds.south < 11 && bounds.north > 11)
        vm.closeNote()
        vm.openAt(3) // back from another screen
        assertNull(vm.state.value.selectedNote)
    }

    @Test
    fun `a deleted note closes its card, and failing notes keep the last ones`() = runTest {
        val vm = open()
        vm.selectNotes(listOf(1))
        notes = { throw PicfortServerException.Unreachable("example.com") }
        advanceTimeBy(60_001)
        assertTrue(vm.state.value.notesFailed)
        assertEquals(1, vm.state.value.selectedNote?.id)
        notes = { listOf(note(2)) }
        advanceTimeBy(60_001)
        assertFalse(vm.state.value.notesFailed)
        assertNull(vm.state.value.selectedNote)
    }

    @Test
    fun `my new note is shown, posts of hidden accounts aren't`() = runTest {
        val vm = open()
        notes = { listOf(note(9, author = "mama"), note(10, author = "test")) }
        vm.onNotePosted(9)
        runCurrent()
        assertEquals(9, vm.state.value.selectedNote?.id)
        assertEquals("Mama", vm.state.value.authorOf(checkNotNull(vm.state.value.selectedNote)).name)
        assertEquals(listOf(9), vm.state.value.notes?.map { it.id })
    }

    @Test
    fun `the Notes switch is remembered`() = runTest {
        val vm = open()
        vm.showNotes(false)
        assertFalse(preferences.showNotes)
        assertEquals(emptyList<MapNote>(), vm.state.value.otherNotes)
    }

    @Test
    fun `photos are loaded only while the switch is on, and it is remembered`() = runTest {
        val vm = open()
        assertEquals(emptyList<String>(), photos.calls)
        assertEquals(listOf("mama", "tata"), vm.state.value.members.map { it.member.id })
        val camera = vm.state.value.camera()?.key
        vm.showPhotos(true)
        runCurrent()
        assertTrue(preferences.showPhotos)
        assertEquals(listOf("a", "b", "c"), vm.state.value.photos?.map { it.id })
        assertEquals(listOf("mama", "tata", "kuba", "ola"), vm.state.value.members.map { it.member.id })
        assertEquals(setOf("tata", "ola"), vm.state.value.dimmedIds)
        assertEquals(camera, vm.state.value.camera()?.key)
        vm.showPhotos(false)
        runCurrent()
        assertNull(vm.state.value.photos)
        vm.showPhotos(true)
        runCurrent()
        assertEquals(listOf("best"), photos.calls)
    }

    @Test
    fun `a selected person filters the photos to those they are in`() = runTest {
        preferences.showPhotos = true
        val vm = open()
        vm.select("kuba")
        runCurrent()
        assertEquals(listOf("b"), vm.state.value.photos?.map { it.id })
        assertEquals("1 best photo on the map", vm.state.value.photoLine())
        // No phone here: the map shows their photos.
        val bounds = checkNotNull(vm.state.value.camera()).bounds
        assertTrue(bounds.south > 40.9 && bounds.north < 41.1)
        vm.select("mama")
        runCurrent()
        assertEquals("No best photos with a location", vm.state.value.photoLine())
        assertTrue(checkNotNull(vm.state.value.camera()).bounds.north < 11)
        vm.select(null)
        runCurrent()
        assertEquals(3, vm.state.value.photos?.size)
        assertEquals(listOf("best", "p-kuba", "p-mama"), photos.calls)
    }

    @Test
    fun `someone not linked has no photos until they are`() = runTest {
        preferences.showPhotos = true
        val vm = open()
        vm.select("ola")
        runCurrent()
        assertEquals("Not linked to your Immich people", vm.state.value.photoLine())
        assertEquals(emptyList<MapPhoto>(), vm.state.value.photos)
        assertNull(vm.state.value.camera())
        family.myPersonIds.value += "ola" to "p-kuba"
        runCurrent()
        assertEquals("1 best photo on the map", vm.state.value.photoLine())
    }

    @Test
    fun `turning photos off leaves nobody selected who is only there for photos`() = runTest {
        preferences.showPhotos = true
        val vm = open()
        vm.select("kuba")
        runCurrent()
        vm.showPhotos(false)
        runCurrent()
        assertNull(vm.state.value.selectedId)
        vm.select("tata")
        runCurrent()
        vm.showPhotos(true)
        runCurrent()
        vm.showPhotos(false)
        runCurrent()
        assertEquals("tata", vm.state.value.selectedId)
    }

    @Test
    fun `failing photos say so and can be tried again, the people stay`() = runTest {
        val working = photos.answer
        photos.answer = { error("offline") }
        preferences.showPhotos = true
        val vm = open()
        assertTrue(vm.state.value.photosFailed)
        assertFalse(vm.state.value.photosLoading)
        assertEquals(1, vm.state.value.onMap.size)
        photos.answer = working
        vm.retryPhotos()
        runCurrent()
        assertFalse(vm.state.value.photosFailed)
        assertEquals(3, vm.state.value.photos?.size)
    }

    @Test
    fun `no best photo with a location is said, also when nothing is on the map`() = runTest {
        photos.answer = { emptyList() }
        preferences.showPhotos = true
        val vm = open()
        assertTrue(vm.state.value.noPhotos)
        vm.select("kuba")
        runCurrent()
        assertFalse(vm.state.value.noPhotos) // the card says it
    }

    @Test
    fun `one spot is about twenty meters`() {
        assertTrue(sameSpot(listOf(note(1), note(2, lat = 10.0001))))
        assertFalse(sameSpot(listOf(note(1), note(2, lat = 10.0003))))
    }

    @Test
    fun `taps on a member's drop, not on the empty corners around it`() {
        assertTrue(hitsPin(0f, -37f)) // the picture
        assertTrue(hitsPin(0f, -5f)) // the tip
        assertTrue(hitsPin(10f, 15f)) // the age
        assertFalse(hitsPin(20f, -5f))
        assertFalse(hitsPin(38f, -60f))
    }

    @Test
    fun `My location moves the map to the phone, sends nothing, and the dot then follows it`() = runTest {
        access = LocationAccess.None // not shared with the family
        val vm = open()
        vm.locate()
        runCurrent()
        val bounds = checkNotNull(vm.state.value.camera()).bounds
        assertTrue(bounds.south > 49.9 && bounds.north < 50.1)
        assertEquals(emptyList<String>(), sent)
        val key = vm.state.value.camera()?.key
        phone.answer = { PhonePoint(51.0, 20.0, 30.0) }
        advanceTimeBy(60_001)
        assertEquals(51.0, checkNotNull(vm.state.value.here).lat, 0.0)
        assertEquals("the map stays where I dragged it", key, vm.state.value.camera()?.key)
        vm.locate()
        runCurrent()
        assertNotEquals(key, vm.state.value.camera()?.key)
    }

    @Test
    fun `someone tapped while my location is being found stays on the map`() = runTest {
        phone.answer = {
            delay(5_000)
            PhonePoint(50.0, 20.0, 30.0)
        }
        val vm = open()
        vm.locate()
        assertTrue(vm.state.value.locating)
        vm.select("mama")
        val key = vm.state.value.camera()?.key
        advanceTimeBy(5_001)
        assertFalse(vm.state.value.locating)
        assertEquals(key, vm.state.value.camera()?.key)
    }

    @Test
    fun `when the phone can't tell where it is, a notice says so for a moment`() = runTest {
        phone.answer = { null }
        val vm = open()
        val key = vm.state.value.camera()?.key
        vm.locate()
        runCurrent()
        assertTrue(vm.state.value.hereFailed)
        assertEquals(key, vm.state.value.camera()?.key)
        advanceTimeBy(6_001)
        assertFalse(vm.state.value.hereFailed)
    }

    @Test
    fun `dates of notes`() {
        fun date(at: String) = noteDate(Instant.parse(at), now, ZoneOffset.UTC)
        assertEquals("Today, 9:05", date("2026-12-22T09:05:00Z"))
        assertEquals("Yesterday, 23:59", date("2026-12-21T23:59:00Z"))
        assertEquals("3 Oct 2025", date("2025-10-03T12:00:00Z"))
    }

    @Test
    fun `reads the server's answer`() {
        val body = """{"locations":[{"user_id":"mama","lat":1.5,"lon":2.5,"accuracy_m":null,
            "recorded_at":"2026-12-22T11:00:00Z"}]}"""
        val position = parsePositions(Json, body).getValue("mama")
        assertEquals(1.5, position.lat, 0.0)
        assertNull(position.accuracyM)
        assertEquals(Instant.parse("2026-12-22T11:00:00Z"), position.recordedAt)
    }
}
