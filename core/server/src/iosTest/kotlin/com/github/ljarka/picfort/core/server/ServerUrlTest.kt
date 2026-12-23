package com.github.ljarka.picfort.core.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The addresses of `ServerUrlTest` in `:app`: an iPhone accepts what Android accepts. */
class ServerUrlTest {
    private fun url(typed: String) = serverUrl(typed)?.toString()?.trimEnd('/')

    @Test
    fun `without a scheme only the local network gets http`() {
        assertEquals("http://192.168.0.105:5000", url("192.168.0.105:5000"))
        assertEquals("http://frame.local:5000", url(" frame.local:5000/ "))
        assertEquals("http://nas:5000", url("nas:5000"))
        assertEquals("http://[fd00::5]:5000", url("[fd00::5]:5000"))
        assertEquals("https://picfort.example.com", url("picfort.example.com"))
        assertEquals("https://picfort.example.com:8443", url("picfort.example.com:8443/"))
        assertEquals("https://8.8.8.8:5000", url("8.8.8.8:5000"))
        assertEquals("https://example.com/picfort", url("example.com/picfort/"))
    }

    @Test
    fun `a typed scheme stays`() {
        assertEquals("http://picfort.example.com", url("http://picfort.example.com"))
        assertEquals("https://192.168.0.105", url("https://192.168.0.105/"))
    }

    @Test
    fun `rejects garbage`() {
        listOf("", "  ", "/", "http://", "ftp://host", "not an address", "192.168.0.10:port", "http://me:pw@nas")
            .forEach { assertNull(url(it), it) }
    }
}
