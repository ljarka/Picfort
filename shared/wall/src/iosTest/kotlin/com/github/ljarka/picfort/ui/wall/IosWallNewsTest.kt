package com.github.ljarka.picfort.ui.wall

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import platform.Foundation.NSUserDefaults

class IosWallNewsTest {
    @Test
    fun `a tapped notification leads to its post`() {
        assertEquals(42, postOfNews("wall-reaction-42"))
        assertEquals(42, postOfNews("wall-comments-42"))
        assertNull(postOfNews("event-reminder-42"))
        assertNull(postOfNews("wall-comments-"))
    }

    @Test
    fun `signing out forgets where the news stopped`() {
        val suite = "wall-news-test"
        val settings = NSUserDefaults(suiteName = suite)
        settings.removePersistentDomainForName(suite)
        val cursor = IosWallNewsCursor(settings)
        cursor.save("mama", "2026-12-27T10:00:00Z")
        cursor.save(commentsCursor("mama"), "2026-12-27T10:01:00Z")
        assertEquals("2026-12-27T10:00:00Z", IosWallNewsCursor(settings).since("mama"))
        cursor.forget("mama")
        assertNull(cursor.since("mama"))
        assertNull(cursor.since(commentsCursor("mama")))
        settings.removePersistentDomainForName(suite)
    }
}
