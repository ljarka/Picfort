package com.github.ljarka.picfort.backup.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareUploadTest {

    @Test
    fun `only photos and videos are uploaded`() {
        assertTrue(isShareableMime("image/jpeg"))
        assertTrue(isShareableMime("video/mp4"))
        assertFalse(isShareableMime("application/pdf"))
        assertFalse(isShareableMime(null))
    }

    @Test
    fun `shared names become safe cache file names`() {
        assertEquals("IMG_1.jpg", safeFileName("IMG_1.jpg", "x"))
        assertEquals("a_b.jpg", safeFileName("a:b.jpg", "x"))
        assertEquals("evil.jpg", safeFileName("../../evil.jpg", "x"))
        assertEquals("x", safeFileName("..", "x"))
        assertEquals("x", safeFileName("  ", "x"))
        assertEquals("x", safeFileName(null, "x"))
    }

    @Test
    fun `summary says what happened to the shared files`() {
        assertEquals("Uploaded 2", shareSummary(ShareOutcome.Done(2, 0, 0)))
        assertEquals("Uploaded 1 · 1 already in Immich", shareSummary(ShareOutcome.Done(1, 1, 0)))
        assertEquals("2 already in Immich", shareSummary(ShareOutcome.Done(0, 2, 0)))
        assertEquals(
            "1 in Immich's trash: restore from Trash · 1 not accepted by the server",
            shareSummary(ShareOutcome.Done(0, 0, 1, inTrash = 1)),
        )
        assertEquals("Uploaded 0", shareSummary(ShareOutcome.Done(0, 0, 0)))
    }
}
