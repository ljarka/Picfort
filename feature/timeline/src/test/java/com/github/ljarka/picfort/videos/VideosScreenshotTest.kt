package com.github.ljarka.picfort.videos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import org.junit.Rule
import org.junit.Test

class VideosScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6)

    @Test
    fun videosFeedPopulated() {
        val sampleVideos = listOf(
            VideoItem(
                id = "v1",
                type = AssetType.REMOTE,
                dateTaken = 1_796_378_400_000L,
                ratio = 16f / 9f,
                durationMs = 42_000L,
                thumbhash = null,
                isPartner = false,
                thumbnailUrl = "",
                previewUrl = "",
                videoUrl = "",
                description = "Weekend trip to the mountains with the whole family.",
            ),
            VideoItem(
                id = "v2",
                type = AssetType.REMOTE,
                dateTaken = 1_795_900_000_000L,
                ratio = 9f / 16f,
                durationMs = 15_000L,
                thumbhash = null,
                isPartner = true,
                thumbnailUrl = "",
                previewUrl = "",
                videoUrl = "",
            ),
        )
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                VideosFeedContent(
                    isLoading = false,
                    videos = sampleVideos,
                    activeIndex = 0,
                    muted = true,
                )
            }
        }
    }

    @Test
    fun videosFeedEmpty() {
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                VideosFeedContent(
                    isLoading = false,
                    videos = emptyList(),
                    activeIndex = null,
                    muted = true,
                )
            }
        }
    }

    @Test
    fun videoReelOverlayLandscapeVideo() {
        val video = VideoItem(
            id = "v1",
            type = AssetType.REMOTE,
            dateTaken = 1_796_378_400_000L,
            ratio = 16f / 9f,
            durationMs = 65_000L,
            thumbhash = null,
            isPartner = false,
            thumbnailUrl = "",
            previewUrl = "",
            videoUrl = "",
            description = "Birthday cake candles and singing together.",
        )
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize().background(Color(0xFF1A1A1A))) {
                    VideoReelOverlay(
                        video = video,
                        isPaused = true,
                        isLandscapeScreen = false,
                        positionMs = 18_000L,
                        durationMs = 65_000L,
                        canTrash = true,
                        onBack = {},
                        onTogglePlayPause = {},
                        onSeek = {},
                        onToggleOrientation = {},
                        onShare = {},
                        onDetails = {},
                        onTrash = {},
                    )
                }
            }
        }
    }
}
