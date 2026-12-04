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
        assertEquals(MIN_FEED_ASPECT_RATIO, videos[1].feedAspectRatio, 0.001f)
    }

    @Test
    fun `feedAspectRatio preserves 16x9 landscape and clamps tall portrait`() {
        val landscape = sampleVideo(ratio = 16f / 9f)
        val portrait = sampleVideo(ratio = 9f / 16f)
        val ultrawide = sampleVideo(ratio = 2.4f)

        assertEquals(16f / 9f, landscape.feedAspectRatio, 0.001f)
        assertEquals(MIN_FEED_ASPECT_RATIO, portrait.feedAspectRatio, 0.001f)
        assertEquals(MAX_FEED_ASPECT_RATIO, ultrawide.feedAspectRatio, 0.001f)
    }

    @Test
    fun `pickActiveFeedVideoIndex chooses item with largest visible overlap`() {
        val items = listOf(
            VisibleFeedItem(index = 0, offset = -300, size = 500), // 200 px visible
            VisibleFeedItem(index = 1, offset = 220, size = 500), // 500 px visible
            VisibleFeedItem(index = 2, offset = 740, size = 500), // 260 px visible
        )
        assertEquals(1, pickActiveFeedVideoIndex(items, viewportStart = 0, viewportEnd = 1000))
    }

    @Test
    fun `pickActiveFeedVideoIndex breaks equal-visibility ties by center proximity`() {
        val items = listOf(
            VisibleFeedItem(index = 0, offset = 0, size = 300), // center 150, dist 350
            VisibleFeedItem(index = 1, offset = 350, size = 300), // center 500, dist 0
        )
        assertEquals(1, pickActiveFeedVideoIndex(items, viewportStart = 0, viewportEnd = 1000))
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

    private fun sampleVideo(ratio: Float?) = VideoItem(
        id = "1",
        type = AssetType.REMOTE,
        dateTaken = 1_796_378_400_000L,
        ratio = ratio,
        durationMs = 12_000L,
        thumbhash = null,
        isPartner = false,
        thumbnailUrl = "",
        previewUrl = "",
        videoUrl = "",
    )
}
