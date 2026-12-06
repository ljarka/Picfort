package com.github.ljarka.picfort.cleanup

import org.junit.Assert.assertEquals
import org.junit.Test

class CleanupSubtitleTest {

    @Test
    fun `sensitive photo says so first`() {
        val item = CleanupCandidateDto(assetId = "a", category = "document", quality = 4, isSensitive = true)
        assertEquals("Sensitive data · Quality 4/5 · document", cleanupSubtitle(item))
    }

    @Test
    fun `cleanup reason wins over the category`() {
        val item = CleanupCandidateDto(assetId = "a", category = "accidental", quality = 1, cleanupReason = "blurry")
        assertEquals("Quality 1/5 · blurry", cleanupSubtitle(item))
    }

    @Test
    fun `plain photo shows only its quality`() {
        assertEquals("Quality 2/5", cleanupSubtitle(CleanupCandidateDto(assetId = "a", quality = 2)))
    }

    @Test
    fun `corrupted file omits quality and shows reason`() {
        val item = CleanupCandidateDto(
            assetId = "a",
            scene = "Corrupted video",
            category = "corrupted",
            quality = 0,
            cleanupReason = "Corrupted or unreadable video",
            isVideo = true,
        )
        assertEquals("Corrupted or unreadable video", cleanupSubtitle(item))
    }
}
