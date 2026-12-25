package com.github.ljarka.picfort.ui.init

import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.ui.join.InviteServerDto
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.JoinedFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the setup page suggests, and what an invite fills in (T-058, T-148). */
class SetupUiTest {

    @Test
    fun `Picfort is suggested next to an Immich at home`() {
        assertEquals("192.168.0.10:5000", picfortSuggestion("http://192.168.0.10:2283"))
        assertEquals("nas:5000", picfortSuggestion("http://me@nas/photos"))
        assertEquals("[fd00::1]:5000", picfortSuggestion("http://[fd00::1]:2283"))
        assertNull(picfortSuggestion("https://photos.example.com"))
        assertNull(picfortSuggestion(null))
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
}
