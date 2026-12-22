package com.github.ljarka.picfort.ui.map

import androidx.compose.ui.graphics.Color
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.network.PicfortServerException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
        override val members = MutableStateFlow(listOf(member("mama"), member("tata")))

        override suspend fun refresh() = null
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
        val vm = FamilyMapViewModel(backend, family, reporter, {}, Clock.fixed(now, ZoneOffset.UTC))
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
    fun `reads the server's answer`() {
        val body = """{"locations":[{"user_id":"mama","lat":1.5,"lon":2.5,"accuracy_m":null,
            "recorded_at":"2026-12-22T11:00:00Z"}]}"""
        val position = parsePositions(Json, body).getValue("mama")
        assertEquals(1.5, position.lat, 0.0)
        assertNull(position.accuracyM)
        assertEquals(Instant.parse("2026-12-22T11:00:00Z"), position.recordedAt)
    }
}
