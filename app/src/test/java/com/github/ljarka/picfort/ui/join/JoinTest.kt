package com.github.ljarka.picfort.ui.join

import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.ui.init.JoinServerChoice
import com.github.ljarka.picfort.ui.settings.servers.scannedInviteFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The family QR code scanned in Settings (T-148, ADR 0026); the setup page's tests are in `:shared:setup`. */
class JoinTest {

    private val school = object : JoinableServer {
        override val id = "school"
        override val label = "School journal"
        override fun current(): JoinServerConfig? = null
        override suspend fun connect(config: JoinServerConfig): String? = null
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
