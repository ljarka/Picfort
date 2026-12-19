package com.github.ljarka.picfort.videos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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
                location = "Zakopane, małopolskie, Polska",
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
                        onDetails = {},
                        onTrash = {},
                    )
                }
            }
        }
    }

    private val captions = listOf(
        TranscriptSegment(0L, 5_210L, "Cześć babciu!"),
        TranscriptSegment(5_210L, 11_010L, "Zobacz, jak jeżdżę na rowerze."),
        TranscriptSegment(11_010L, 16_850L, "A teraz bez trzymanki!"),
        TranscriptSegment(20_200L, 26_000L, "Jutro jedziemy nad morze."),
    )

    private fun analyzedVideo(ratio: Float) = VideoItem(
        id = "v1",
        type = AssetType.REMOTE,
        dateTaken = 1_796_378_400_000L,
        ratio = ratio,
        durationMs = 26_000L,
        thumbhash = null,
        isPartner = false,
        thumbnailUrl = "",
        previewUrl = "",
        videoUrl = "",
        summary = "Ola na rowerze",
        description = "Ola jedzie na rowerze po parku i woła babcię, żeby zobaczyła, jak jeździ bez trzymanki.",
        location = "Kraków, Polska",
        segments = captions,
    )

    @Test
    fun videosFeedWithAiDescription() {
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                VideosFeedContent(
                    isLoading = false,
                    videos = listOf(analyzedVideo(16f / 9f)),
                    activeIndex = null,
                    muted = true,
                )
            }
        }
    }

    @Test
    fun videoFeedCardKeepsItsSlotWhenPlaybackStarts() {
        // T-135: the portrait card's video area is the reserved slot minus the text, identical
        // before and during playback — the surface stub stands in for the cropped player.
        val video = analyzedVideo(9f / 16f)
        val slot = 480.dp
        paparazzi.snapshot(name = "thumbnail") {
            PicfortTheme(dynamicColor = false) {
                VideoFeedCard(
                    video = video,
                    isPlaying = false,
                    muted = true,
                    onToggleMute = {},
                    onClick = {},
                    videoSurface = null,
                    slotHeight = slot,
                )
            }
        }
        paparazzi.snapshot(name = "playing") {
            PicfortTheme(dynamicColor = false) {
                VideoFeedCard(
                    video = video,
                    isPlaying = true,
                    muted = true,
                    onToggleMute = {},
                    onClick = {},
                    videoSurface = { Box(Modifier.fillMaxSize().background(Color(0xFF2E7D32))) },
                    slotHeight = slot,
                )
            }
        }
    }

    @Test
    fun videosFeedSearchNoMatch() {
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                VideosFeedContent(
                    isLoading = false,
                    videos = emptyList(),
                    activeIndex = null,
                    muted = true,
                    query = "morze",
                )
            }
        }
    }

    @Test
    fun videoReelWithLiveCaptions() {
        val video = analyzedVideo(9f / 16f)
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                Box(Modifier.fillMaxSize().background(Color(0xFF1A1A1A))) {
                    VideoReelOverlay(
                        video = video,
                        isPaused = false,
                        isLandscapeScreen = false,
                        positionMs = 7_000L,
                        durationMs = 26_000L,
                        canTrash = true,
                        onBack = {},
                        onTogglePlayPause = {},
                        onSeek = {},
                        onToggleOrientation = {},
                        onDetails = {},
                        onTrash = {},
                        captionsOn = true,
                    )
                    LiveCaption(
                        text = video.segments[activeCaptionAt(video.segments, 7_000L)!!].text,
                        isLandscapeScreen = false,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }

    @Test
    fun videosFeedBestFilter() {
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                VideosFeedContent(
                    isLoading = false,
                    videos = listOf(analyzedVideo(16f / 9f).copy(isBest = true)),
                    activeIndex = null,
                    muted = true,
                    bestOnly = true,
                    hasBestVideos = true,
                )
            }
        }
    }

    @Test
    fun videoTranscriptList() {
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                Surface {
                    TranscriptList(segments = captions, activeIndex = 1, onSeek = {})
                }
            }
        }
    }
}
