package com.github.ljarka.picfort.ui.map

import com.github.ljarka.picfort.core.network.PicfortServerException
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocationReporterTest {
    private val calls = mutableListOf<String>()
    private val logs = mutableListOf<String>()
    private var account = Account("mama", "mama-token")

    private val backend = object : MyLocationBackend {
        override var isConfigured = true
        var offline = false
        var hangs = false
        var outdated = false

        override suspend fun put(fix: Fix) = call("put ${fix.lat}")

        override suspend fun delete() = call("delete")

        private suspend fun call(name: String) {
            if (hangs) awaitCancellation()
            if (offline) throw IOException("no route to 52.123")
            if (outdated) throw PicfortServerException.Outdated("family map")
            calls += name
        }
    }

    private val phone = object : PhoneLocation {
        var access = LocationAccess.Always
        var fix: suspend () -> Fix? = { fix(1.5) }

        override fun access() = access

        override suspend fun current() = fix()
    }

    private val store = object : LocationSharingStore {
        val sharing = mutableMapOf<String, Boolean>()
        val pending = mutableSetOf<String>()

        override fun isSharing(userId: String) = sharing[userId] ?: true

        override fun setSharing(userId: String, value: Boolean) {
            sharing[userId] = value
        }

        override fun isDeletePending(userId: String) = userId in pending

        override fun setDeletePending(userId: String, value: Boolean) {
            if (value) pending += userId else pending -= userId
        }
    }

    private var elapsed: () -> Long = { 0 }

    private val reporter = LocationReporter(
        backend,
        phone,
        store,
        { account },
        CoroutineScope(Dispatchers.Unconfined),
        { elapsed() },
        { logs += it },
    )

    @Test
    fun `sharing is on by default and sends the position`() = runTest {
        assertTrue(reporter.isEnabled())
        reporter.check()
        assertEquals(listOf("put 1.5"), calls)
        assertEquals(listOf("sent"), logs)
    }

    @Test
    fun `the background job needs a server, an account, the switch and the permission`() {
        phone.access = LocationAccess.WhileInUse
        assertFalse(reporter.isEnabled())
        phone.access = LocationAccess.None
        assertFalse(reporter.isEnabled())
        phone.access = LocationAccess.Always
        backend.isConfigured = false
        assertFalse(reporter.isEnabled())
        backend.isConfigured = true
        account = Account("mama", "")
        assertFalse(reporter.isEnabled())
        account = Account("", "token")
        assertFalse(reporter.isEnabled())
        account = Account("mama", "mama-token")
        store.setSharing("mama", false)
        assertFalse(reporter.isEnabled())
    }

    @Test
    fun `nothing is sent without a permission or a fix`() = runTest {
        phone.access = LocationAccess.None
        reporter.report()
        phone.access = LocationAccess.WhileInUse
        phone.fix = { null }
        reporter.report()
        assertEquals(emptyList<String>(), calls)
        assertEquals(listOf("no fix"), logs)
    }

    @Test
    fun `with the app open, while in use is enough`() = runTest {
        phone.access = LocationAccess.WhileInUse
        reporter.report()
        assertEquals(listOf("put 1.5"), calls)
    }

    @Test
    fun `turning off deletes the position and sends no more`() = runTest {
        reporter.setSharing(false)
        reporter.report()
        reporter.report()
        assertEquals(listOf("delete"), calls)
        assertFalse(reporter.isEnabled())
    }

    @Test
    fun `turned off while offline, the job keeps trying to delete`() = runTest {
        phone.access = LocationAccess.None // the permission may be gone too
        backend.offline = true
        reporter.setSharing(false)
        reporter.report()
        assertTrue(reporter.isEnabled())
        backend.offline = false
        reporter.check()
        assertEquals(listOf("delete"), calls)
        assertFalse(reporter.isEnabled())
    }

    @Test
    fun `turned on again before the delete got through, nothing is deleted`() = runTest {
        reporter.setSharing(false)
        reporter.setSharing(true)
        reporter.report()
        assertEquals(listOf("put 1.5"), calls)
    }

    @Test
    fun `turned off while the phone looks for its position, that position is not sent`() = runTest {
        val found = CompletableDeferred<Fix>()
        phone.fix = { found.await() }
        val job = launch { reporter.report() }
        runCurrent()
        reporter.setSharing(false)
        reporter.report()
        found.complete(fix(1.5))
        job.join()
        assertEquals(listOf("delete"), calls)
    }

    @Test
    fun `a server without the map has nothing to delete`() = runTest {
        backend.outdated = true
        reporter.setSharing(false)
        reporter.report()
        assertFalse(reporter.isEnabled())
    }

    @Test
    fun `while open, a position goes out every 15 minutes, also when reopened`() = runTest {
        elapsed = { currentTime }
        phone.access = LocationAccess.WhileInUse
        val first = launch { reporter.shareWhileOpen() }
        runCurrent()
        assertEquals(1, calls.size)
        first.cancel()
        advanceTimeBy(60_000)
        val second = launch { reporter.shareWhileOpen() }
        runCurrent()
        assertEquals(1, calls.size)
        advanceTimeBy(14 * 60_000L + 1)
        assertEquals(2, calls.size)
        second.cancel()
    }

    @Test
    fun `each account has its own switch`() = runTest {
        reporter.setSharing(false)
        account = Account("tata", "tata-token")
        assertTrue(reporter.isSharing)
        reporter.report()
        assertEquals(listOf("put 1.5"), calls)
    }

    @Test
    fun `signing out deletes the position and stops sending`() = runTest {
        reporter.onSignOut()
        reporter.report() // a job that starts before the token is cleared
        assertEquals(listOf("delete"), calls)
        account = Account("mama", "new-token")
        reporter.report()
        assertEquals(listOf("delete", "put 1.5"), calls)
    }

    @Test
    fun `signing out does not hang on a silent server`() = runTest {
        backend.hangs = true
        reporter.onSignOut()
        assertEquals(3_000L, currentTime)
    }

    @Test
    fun `a failure is logged without details`() = runTest {
        backend.offline = true
        reporter.check()
        assertEquals(listOf("failed: IOException"), logs)
    }

    @Test
    fun `the first provider that answers wins`() = runTest {
        val asked = mutableListOf<String>()
        val found = findFix(listOf("fused", "network", "gps"), { 0 }, { null }) {
            asked += it
            if (it == "network") fix(2.0) else null
        }
        assertEquals(2.0, found?.lat)
        assertEquals(listOf("fused", "network"), asked)
    }

    @Test
    fun `looking for a position ends after 30 seconds`() = runTest {
        val found = findFix(listOf("fused", "network", "gps"), { 0 }, { null }) { awaitCancellation() }
        assertNull(found)
        assertEquals(FIX_TIMEOUT_MS, currentTime)
    }

    @Test
    fun `a slow provider leaves time for the next one`() = runTest {
        val found = findFix(listOf("network", "gps"), { 0 }, { null }) {
            if (it == "gps") fix(3.0) else awaitCancellation()
        }
        assertEquals(3.0, found?.lat)
    }

    @Test
    fun `the newest known position is used only when younger than 15 minutes`() = runTest {
        val now = 100 * 60_000L
        val known = mapOf("network" to fix(1.0, now - 20 * 60_000), "gps" to fix(2.0, now - 14 * 60_000))
        assertEquals(2.0, findFix(listOf("network", "gps"), { now }, known::get) { null }?.lat)
        assertNull(findFix(listOf("network"), { now }, known::get) { null })
    }

    @Test
    fun `the request carries the time of the position`() {
        assertEquals(
            """{"lat":1.5,"lon":2.0,"accuracy_m":10.0,"recorded_at":"1970-01-01T00:01:01Z"}""",
            locationJson(fix(1.5, 61_900)),
        )
        assertTrue(""""accuracy_m":null""" in locationJson(Fix(1.0, 2.0, null, 0)))
    }

    private fun fix(lat: Double, timeMillis: Long = 0) = Fix(lat, 2.0, 10f, timeMillis)
}
