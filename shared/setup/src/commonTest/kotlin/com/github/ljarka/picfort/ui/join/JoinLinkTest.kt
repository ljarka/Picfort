package com.github.ljarka.picfort.ui.join

import com.github.ljarka.picfort.core.network.PicfortServerException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The family QR code (T-148, ADR 0026), the same on Android and iOS. */
class JoinLinkTest {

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

    @Test
    fun `any characters survive the link`() {
        val link = JoinLink("https://rodzina.example.com/ż ó%41", "a+b &=#?ł")
        assertEquals(link, JoinLink.parse(link.toString()))
        assertEquals("a b", JoinLink.parse("picfort://join/?server=http%3a%2f%2fnas&code=a+b")?.code)
        assertNull(JoinLink.parse("picfort://joined?server=http%3A%2F%2Fnas&code=abc"))
    }

    @Test
    fun `what the server gets and answers`() {
        assertEquals("""{"code":"a\"b"}""", joinBody(JoinLink("http://nas:5000", "a\"b")))
        assertEquals(
            JoinedFamily(
                "https://photos.example.com",
                apiKey = "k",
                servers = mapOf("s" to InviteServerDto("http://s")),
            ),
            joinedFamily(
                """{"immich_url":"https://photos.example.com","api_key":"k","servers":{"s":{"url":"http://s"}},"new":1}""",
            ),
        )
        assertFailsWith<PicfortServerException.Other> { joinedFamily("<html>") }
    }
}
