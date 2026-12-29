package com.github.ljarka.picfort.ios

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDefaults

/** Writing credentials atomically: secrets in Keychain first, then NSUserDefaults. */
class ConnectionTest {
    private val suite = "com.github.ljarka.picfort.test.${NSUUID().UUIDString}"
    private val defaults = NSUserDefaults(suiteName = suite)
    private val connection = Connection(
        immich = "http://192.168.0.10:2283",
        picfort = "http://192.168.0.10:5000",
        userId = "u1",
        email = "me@example.com",
        token = "secret-token",
        key = "secret-key",
    )

    @AfterTest
    fun tearDown() {
        defaults.removePersistentDomainForName(suite)
    }

    @Test
    fun `writes keychain before defaults and succeeds when both write`() {
        val secrets = mutableMapOf<String, String>()
        val ok = connection.save(
            writeSecret = { name, value ->
                assertNull(defaults.stringForKey("picfort"), "defaults must not be written before Keychain")
                secrets[name] = value
                true
            },
            deleteSecret = { secrets -= it },
            settings = defaults,
        )
        assertTrue(ok)
        assertEquals(mapOf("immich_token" to "secret-token", "picfort_key" to "secret-key"), secrets)
        assertEquals("http://192.168.0.10:5000", defaults.stringForKey("picfort"))
        assertEquals("me@example.com", defaults.stringForKey("email"))
    }

    @Test
    fun `does not write defaults when token fails`() {
        val writes = mutableListOf<String>()
        val ok = connection.save(
            writeSecret = { name, _ ->
                writes += name
                false
            },
            deleteSecret = {},
            settings = defaults,
        )
        assertFalse(ok)
        assertEquals(listOf("immich_token"), writes)
        assertNull(defaults.stringForKey("picfort"))
        assertNull(defaults.stringForKey("last_picfort"))
    }

    @Test
    fun `rolls back token and leaves defaults untouched when key fails`() {
        val secrets = mutableMapOf<String, String>()
        val ok = connection.save(
            writeSecret = { name, value ->
                if (name == "picfort_key") return@save false
                secrets[name] = value
                true
            },
            deleteSecret = { secrets -= it },
            settings = defaults,
        )
        assertFalse(ok)
        assertTrue(secrets.isEmpty(), "token should be rolled back when key write fails")
        assertNull(defaults.stringForKey("picfort"))
        assertNull(defaults.stringForKey("last_picfort"))
    }
}
