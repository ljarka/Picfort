package com.github.ljarka.picfort.videos

import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.ui.timeline.TimelineAsset
import com.github.ljarka.picfort.ui.timeline.TimelineIndex
import com.github.ljarka.picfort.ui.timeline.TimelineMonth
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideosModelTest {

    @Test
    fun `extractVideos keeps only videos in newest-first order`() {
        val index = TimelineIndex(
            months = listOf(
                TimelineMonth(
                    key = 1_700_000_000_000L,
                    start = 0,
                    assets = listOf(
                        TimelineAsset("p1", AssetType.REMOTE, dateTaken = 300L, ratio = 1.5f, isVideo = false),
                        TimelineAsset(
                            "v1",
                            AssetType.REMOTE,
                            dateTaken = 200L,
                            ratio = 16f / 9f,
                            isVideo = true,
                            durationMs = 15_000L,
                            isPartner = true,
                        ),
                    ),
                ),
                TimelineMonth(
                    key = 1_690_000_000_000L,
                    start = 2,
                    assets = listOf(
                        TimelineAsset(
                            "42",
                            AssetType.LOCAL,
                            dateTaken = 100L,
                            ratio = 9f / 16f,
                            isVideo = true,
                            durationMs = 8_000L,
                        ),
                    ),
                ),
            ),
        )

        val videos = extractVideos(
            index = index,
            thumbnailUrl = { id, type -> "thumb://$type/$id" },
            previewUrl = { id, type -> "preview://$type/$id" },
            videoUrl = { id, type -> "video://$type/$id" },
        )

        assertEquals(2, videos.size)
        assertEquals("v1", videos[0].id)
        assertTrue(videos[0].isLandscape)
        assertTrue(videos[0].isPartner)
        assertEquals("video://REMOTE/v1", videos[0].videoUrl)

        assertEquals("42", videos[1].id)
        assertEquals(AssetType.LOCAL, videos[1].type)
        assertFalse(videos[1].isLandscape)
    }

    @Test
    fun `pickActiveFeedVideoIndex plays the topmost half-visible card`() {
        val items = listOf(
            VisibleFeedItem(index = 0, offset = -200, size = 500), // 300 px visible, >= half
            VisibleFeedItem(index = 1, offset = 320, size = 500), // fully visible, but lower
        )
        assertEquals(0, pickActiveFeedVideoIndex(items, viewportStart = 0, viewportEnd = 1000))
    }

    @Test
    fun `pickActiveFeedVideoIndex skips a top card that is mostly scrolled away`() {
        val items = listOf(
            VisibleFeedItem(index = 0, offset = -400, size = 500), // 100 px visible, < half
            VisibleFeedItem(index = 1, offset = 116, size = 500), // fully visible
        )
        assertEquals(1, pickActiveFeedVideoIndex(items, viewportStart = 0, viewportEnd = 1000))
    }

    @Test
    fun `pickActiveFeedVideoIndex falls back to the most visible when none is half visible`() {
        val items = listOf(
            VisibleFeedItem(index = 0, offset = -350, size = 600), // 250 px visible, < 300
            VisibleFeedItem(index = 1, offset = 266, size = 600), // 134 px visible, < 300
        )
        assertEquals(0, pickActiveFeedVideoIndex(items, viewportStart = 0, viewportEnd = 400))
    }

    @Test
    fun `pickActiveFeedVideoIndex returns null when nothing is visible`() {
        assertNull(pickActiveFeedVideoIndex(emptyList(), 0, 1000))
        assertNull(pickActiveFeedVideoIndex(listOf(VisibleFeedItem(0, 1200, 300)), 0, 1000))
    }

    @Test
    fun `formatVideoDuration formats seconds, minutes and hours`() {
        assertNull(formatVideoDuration(null))
        assertNull(formatVideoDuration(0L))
        assertEquals("0:01", formatVideoDuration(400L))
        assertEquals("0:09", formatVideoDuration(9_000L))
        assertEquals("1:05", formatVideoDuration(65_000L))
        assertEquals("1:02:03", formatVideoDuration(3_723_000L))
    }

    @Test
    fun `formatVideoDate formats UTC wall-clock millis`() {
        assertEquals("", formatVideoDate(0L, Locale.US))
        // 2026-12-04T10:00:00Z
        assertEquals("4 Dec 2026", formatVideoDate(1_796_378_400_000L, Locale.US))
    }

    @Test
    fun `formatVideoLocation joins place names, skipping blanks and repeats`() {
        assertEquals("Kraków, małopolskie, Polska", formatVideoLocation("Kraków", "małopolskie", "Polska"))
        assertEquals("Zakopane, Polska", formatVideoLocation("Zakopane", null, "Polska"))
        assertEquals("Polska", formatVideoLocation("  ", "", "Polska"))
        assertEquals("Kraków", formatVideoLocation("Kraków", "Kraków", null))
        assertNull(formatVideoLocation(null, null, null))
        assertNull(formatVideoLocation("", " ", null))
    }

    @Test
    fun `splitVideoDescription takes the first paragraph as the title`() {
        assertEquals("Rower" to "Ola jedzie.", splitVideoDescription("Rower\n\nOla jedzie."))
        assertEquals(
            "Rower" to "Ola jedzie.\n\nI woła babcię.",
            splitVideoDescription("Rower\n\nOla jedzie.\n\nI woła babcię."),
        )
        // A single paragraph (a family note, or the transcript fallback) is all description.
        assertEquals(null to "Napisała mama", splitVideoDescription("Napisała mama"))
        assertEquals(null to null, splitVideoDescription("   "))
        assertEquals(null to null, splitVideoDescription(null))
    }

    @Test
    fun `filterVideos with bestOnly keeps only best videos and combines with query`() {
        val best = VideoItem(
            id = "v-best",
            type = AssetType.REMOTE,
            dateTaken = 2000L,
            ratio = 16f / 9f,
            durationMs = 8000L,
            thumbhash = null,
            isPartner = false,
            thumbnailUrl = "",
            previewUrl = "",
            videoUrl = "",
            summary = "Urodziny Oli",
            isBest = true,
        )
        val other = best.copy(id = "v-other", summary = "Urodziny w parku", isBest = false)
        val bestOther = best.copy(id = "v-best2", summary = "Morze o zachodzie", isBest = true)

        assertEquals(
            listOf("v-best", "v-best2"),
            filterVideos(listOf(best, other, bestOther), "", bestOnly = true).map {
                it.id
            },
        )
        assertEquals(
            listOf("v-best"),
            filterVideos(listOf(best, other, bestOther), "urodziny", bestOnly = true).map {
                it.id
            },
        )
        assertEquals(
            listOf("v-best", "v-other"),
            filterVideos(listOf(best, other, bestOther), "urodziny", bestOnly = false).map {
                it.id
            },
        )
    }
}
