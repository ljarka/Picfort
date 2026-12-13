package com.github.ljarka.picfort.ui.join

import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.ui.init.JoinServerChoice
import com.github.ljarka.picfort.ui.init.SetupUi
import com.github.ljarka.picfort.ui.init.joinedState
import com.github.ljarka.picfort.ui.settings.servers.scannedInviteFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The family QR code (T-148, ADR 0026). */
class JoinTest {

    @Test
    fun `join link round trip`() {
        val link = JoinLink("http://192.168.0.10:5000", "a-b_c+d/e=")
        assertEquals(link, JoinLink.parse(link.toString()))
        assertTrue(link.toString().startsWith("picfort://join?server=http%3A%2F%2F192.168.0.10%3A5000&code="))
    }

    @Test
    fun `join link accepts only picfort join with an http server and a code`() {
        assertEquals(
            JoinLink("https://picfort.example.com", "abc"),
            JoinLink.parse("  PICFORT://join?code=abc&server=https%3A%2F%2Fpicfort.example.com%2F "),
        )
        assertNull(JoinLink.parse(null))
        assertNull(JoinLink.parse("https://picfort.example.com/join?code=abc"))
        assertNull(JoinLink.parse("picfort://other?server=https%3A%2F%2Fx&code=abc"))
        assertNull(JoinLink.parse("picfort://join?server=https%3A%2F%2Fx"))
        assertNull(JoinLink.parse("picfort://join?server=ftp%3A%2F%2Fx&code=abc"))
        assertNull(JoinLink.parse("not a link"))
    }

    private val school = object : JoinableServer {
        override val id = "school"
        override val label = "School journal"
        override fun current(): JoinServerConfig? = null
        override suspend fun connect(config: JoinServerConfig): String? = null
    }

    @Test
    fun `a redeemed invite fills the addresses and offers only known servers`() {
        val joined = JoinedFamily(
            immichUrl = "https://photos.example.com",
            immichHomeUrl = "http://192.168.0.10:2283",
            apiKey = "key",
            servers = mapOf(
                "school" to InviteServerDto("https://school.example.com", "s-key"),
                "removed-feature" to InviteServerDto("https://x.example.com"),
            ),
        )
        val link = JoinLink("https://picfort.example.com", "code")
        val s = joinedState(SetupUi(joinError = "old", askPicfort = false), link, joined, setOf(school))
        assertEquals("https://photos.example.com", s.immichAddress)
        assertEquals("http://192.168.0.10:2283", s.invite?.immichHomeUrl)
        assertEquals("https://picfort.example.com", s.picfortAddress)
        assertEquals("key", s.picfortApiKey)
        assertTrue(s.askPicfort)
        assertNull(s.joinError)
        assertEquals(
            listOf(JoinServerChoice("school", "School journal", "https://school.example.com", "s-key")),
            s.invite?.servers,
        )
    }

    @Test
    fun `signed in already keeps the immich address`() {
        val joined = JoinedFamily(
            immichUrl = "https://other.example.com",
            immichHomeUrl = "http://192.168.0.10:2283",
        )
        val s = joinedState(
            SetupUi(immichAddress = "https://photos.example.com", signedIn = true),
            JoinLink("https://picfort.example.com", "code"),
            joined,
            emptySet(),
        )
        assertEquals("https://photos.example.com", s.immichAddress)
        assertEquals("", s.invite?.immichHomeUrl)
    }

    @Test
    fun `scanning in servers keeps home url when immich matches`() {
        val joined = JoinedFamily(
            immichUrl = "https://photos.example.com/",
            immichHomeUrl = "http://192.168.0.10:2283",
            apiKey = "key",
            servers = mapOf("school" to InviteServerDto("https://school.example.com", "s-key")),
        )
        val scanned = scannedInviteFrom(
            currentImmich = "https://photos.example.com",
            link = JoinLink("https://picfort.example.com", "code"),
            joined = joined,
            known = setOf(school),
        )
        assertEquals("https://picfort.example.com", scanned.picfortServer)
        assertEquals("key", scanned.picfortApiKey)
        assertEquals("http://192.168.0.10:2283", scanned.immichHomeUrl)
        assertNull(scanned.immichMismatch)
        assertEquals(
            listOf(JoinServerChoice("school", "School journal", "https://school.example.com", "s-key")),
            scanned.servers,
        )
    }

    @Test
    fun `scanning in servers warns on different immich and drops home url`() {
        val joined = JoinedFamily(
            immichUrl = "https://other.example.com",
            immichHomeUrl = "http://192.168.0.10:2283",
            apiKey = "key",
        )
        val scanned = scannedInviteFrom(
            currentImmich = "https://photos.example.com",
            link = JoinLink("https://picfort.example.com", "code"),
            joined = joined,
            known = emptySet(),
        )
        assertEquals("", scanned.immichHomeUrl)
        assertEquals("https://other.example.com", scanned.immichMismatch)
    }
}
