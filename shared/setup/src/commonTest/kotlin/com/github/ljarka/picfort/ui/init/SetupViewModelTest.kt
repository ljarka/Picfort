package com.github.ljarka.picfort.ui.init

import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerCheck
import com.github.ljarka.picfort.ui.join.InviteServerDto
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.JoinedFamily
import com.github.ljarka.picfort.ui.join.PendingJoinLink
import com.github.ljarka.picfort.ui.join.usedInvite
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

private class FakeSystem(private val start: SetupUi) : SetupSystem {
    val calls = mutableListOf<String>()
    var immich: String? = null
    var login: String? = null
    var picfort: ServerCheck = ServerCheck.Works
    var invite: () -> JoinedFamily = { JoinedFamily("https://photos.example.com", "http://nas:2283", "k") }

    override fun immichTarget(address: String) = address.takeIf { " " !in it }?.let { "http://$it" }
    override fun picfortTarget(address: String) = immichTarget(address)
    override fun start() = start
    override suspend fun join(link: JoinLink) = invite().also { calls += "join ${link.code}" }
    override suspend fun checkImmich(url: String) = immich.also { calls += "ping $url" }
    override suspend fun signIn(url: String, email: String, password: String) =
        login.also { calls += "login $email $password" }
    override fun signOut() {
        calls += "sign out"
    }
    override suspend fun checkPicfort(address: String, apiKey: String) = picfort.also { calls += "check $address" }
    override fun savePicfort(address: String, apiKey: String) {
        calls += "save $address $apiKey"
    }
    override fun onPicfortAnswered() {
        calls += "answered"
    }
    override fun saveHomeAddress(url: String) {
        calls += "home $url"
    }
}

/** The one-page setup's order of steps and where its errors go (T-058, T-086, T-148). */
@OptIn(ExperimentalCoroutinesApi::class)
class SetupViewModelTest {
    private val filled = SetupUi("nas", " me@example.com ", "pass", picfortAddress = "nas:5000", picfortApiKey = "k")
    private val link = JoinLink("https://picfort.example.com", "abc")

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun reset() = Dispatchers.resetMain()

    private fun page(system: SetupSystem, vararg servers: JoinableServer) =
        SetupViewModel(system, PendingJoinLink(), servers.toSet())

    @Test
    fun `Immich then the login then Picfort`() {
        val system = FakeSystem(filled)
        val page = page(system)
        page.connect()
        assertEquals(
            listOf("ping http://nas", "login me@example.com pass", "check nas:5000", "save nas:5000 k", "answered"),
            system.calls,
        )
        assertEquals(SetupStep.Done, page.state.value.step)
        assertEquals("", page.state.value.password)
    }

    @Test
    fun `errors land on their field`() {
        val system = FakeSystem(filled)
        val page = page(system)
        page.onImmichAddress("my nas")
        page.connect()
        assertNotNull(page.state.value.immichError)
        assertTrue(system.calls.isEmpty())

        page.onImmichAddress("nas")
        system.immich = "No Immich"
        page.connect()
        assertEquals("No Immich", page.state.value.immichError)

        system.immich = null
        system.login = "Wrong email or password"
        page.connect()
        assertEquals("Wrong email or password", page.state.value.loginError)
        assertEquals("pass", page.state.value.password)
        assertFalse(page.state.value.busy || page.state.value.signedIn)
    }

    @Test
    fun `trying Picfort again does not sign in twice and skipping goes on without it`() {
        val system = FakeSystem(filled).apply { picfort = ServerCheck.Failed("Can't reach it") }
        val page = page(system)
        page.connect()
        page.connect()
        assertEquals(1, system.calls.count { it.startsWith("login") })
        assertEquals("Can't reach it", page.state.value.picfortError)
        page.skipPicfort()
        assertEquals(SetupStep.Done, page.state.value.step)
        assertTrue(system.calls.none { it.startsWith("save") })
    }

    @Test
    fun `a server with a problem is saved and forgotten when another address then fails`() {
        val system = FakeSystem(filled).apply { picfort = ServerCheck.Problem("No Immich key") }
        val page = page(system)
        page.connect()
        assertTrue(page.state.value.picfortSavedWithProblem)
        assertTrue("save nas:5000 k" in system.calls)

        page.onPicfortAddress("other")
        system.picfort = ServerCheck.Failed("Can't reach it")
        page.connect()
        page.skipPicfort()
        assertEquals(listOf("save  ", "answered"), system.calls.takeLast(2))
    }

    @Test
    fun `an iPhone needs the Picfort server`() {
        val state = filled.copy(familyOnly = true)
        assertTrue(state.canConnect)
        assertFalse(state.copy(picfortAddress = "").canConnect)
        assertTrue(filled.copy(picfortAddress = "").canConnect, "Android can do without")
    }

    @Test
    fun `an invite leaves only the login to type and its servers connect last`() {
        val connected = mutableListOf<JoinServerConfig>()
        val school = object : JoinableServer {
            override val id = "school"
            override val label = "School journal"
            override fun current(): JoinServerConfig? = null
            override suspend fun connect(config: JoinServerConfig): String? {
                connected += config
                return "Wrong key".takeIf { connected.size == 1 }
            }
        }
        val system = FakeSystem(SetupUi())
        system.invite = {
            JoinedFamily("photos", "http://nas:2283", "k", mapOf("school" to InviteServerDto("http://school", "s")))
        }
        val page = page(system, school)
        page.join(link)
        page.onEmail("ola@example.com")
        page.onPassword("pass")
        page.connect()
        assertEquals(
            listOf("home http://nas:2283", "check ${link.server}", "save ${link.server} k", "answered"),
            system.calls.drop(3),
        )
        assertEquals("School journal: Wrong key", page.state.value.serverError)

        page.connect()
        assertEquals(List(2) { JoinServerConfig("http://school", "s") }, connected)
        assertEquals(SetupStep.Done, page.state.value.step)
    }

    @Test
    fun `an unanswered QR code can be tried again without scanning`() {
        val system = FakeSystem(SetupUi())
        val invite = system.invite
        system.invite = { throw PicfortServerException.Unreachable("picfort.example.com") }
        val page = page(system)
        page.onScanned(link.toString())
        assertEquals(link, page.state.value.unansweredLink)

        system.invite = invite
        page.joinAgain()
        assertEquals(link.server, page.state.value.invite?.picfortServer)
        assertNull(page.state.value.unansweredLink)
        assertNull(page.state.value.joinError)
    }

    @Test
    fun `a used or a foreign QR code can not be tried again`() {
        val system = FakeSystem(SetupUi())
        system.invite = { throw usedInvite() }
        val page = page(system)
        page.join(link)
        assertEquals(usedInvite().message, page.state.value.joinError)
        assertNull(page.state.value.unansweredLink)
        page.onScanned("https://example.com")
        assertEquals("This isn't a Picfort family QR code", page.state.value.joinError)
    }
}
