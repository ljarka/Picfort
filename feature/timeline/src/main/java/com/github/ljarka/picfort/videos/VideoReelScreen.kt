package com.github.ljarka.picfort.videos

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.core.ui.R
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

private const val PROGRESS_POLL_MS = 250L

/** Blur of the thumbnail behind a FIT video (no-op below Android 12; the small decode stays soft). */
private val REEL_BACKDROP_BLUR = 24.dp

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun VideoReelScreen(
    videos: List<VideoItem>,
    initialState: ActiveReelState,
    okHttpClient: OkHttpClient,
    canTrash: (VideoItem) -> Boolean,
    snackbarHostState: SnackbarHostState,
    onPlaybackChanged: (index: Int, positionMs: Long, isPaused: Boolean) -> Unit,
    onBack: (lastIndex: Int) -> Unit,
    onDetails: (VideoItem) -> Unit,
    onTrashRequest: (VideoItem) -> Unit,
    captionsOn: Boolean = false,
    onToggleCaptions: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val configuration = LocalConfiguration.current
    val isLandscapeScreen = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val activity = LocalContext.current.findActivity()

    // Always restore sensor/default orientation when leaving the full-screen video viewer.
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Hide system bars in landscape so horizontal videos fill the whole display.
    DisposableEffect(activity, isLandscapeScreen) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isLandscapeScreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val pagerState = rememberPagerState(
        initialPage = initialState.index.coerceIn(0, videos.lastIndex),
        pageCount = { videos.size },
    )
    var isPaused by remember { mutableStateOf(initialState.isPaused) }
    var showChromeInLandscape by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(initialState.positionMs) }
    var durationMs by remember { mutableLongStateOf(videos.getOrNull(pagerState.currentPage)?.durationMs ?: 0L) }
    var pendingSeekMs by remember { mutableLongStateOf(initialState.positionMs) }
    var transcriptOpen by remember { mutableStateOf(false) }

    val player = rememberManagedExoPlayer(
        okHttpClient = okHttpClient,
        onPauseSnapshot = { exo ->
            onPlaybackChanged(pagerState.currentPage, exo.currentPosition.coerceAtLeast(0L), isPaused)
        },
    )

    val currentVideo = videos.getOrNull(pagerState.settledPage) ?: videos[pagerState.currentPage]
    LaunchedEffect(currentVideo.videoUrl, pagerState.settledPage) {
        val startAt = if (pagerState.settledPage == initialState.index) pendingSeekMs else 0L
        pendingSeekMs = 0L
        isPaused = if (pagerState.settledPage == initialState.index) initialState.isPaused else false
        player.playUrl(
            url = currentVideo.videoUrl,
            startPositionMs = startAt,
            play = !isPaused,
            muted = false,
        )
        durationMs = currentVideo.durationMs ?: 0L
        positionMs = startAt
        onPlaybackChanged(pagerState.settledPage, startAt, isPaused)
    }

    LaunchedEffect(isPaused) {
        player.playWhenReady = !isPaused
        onPlaybackChanged(pagerState.currentPage, player.currentPosition.coerceAtLeast(0L), isPaused)
    }

    LaunchedEffect(player, currentVideo.key) {
        while (true) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.takeIf { it > 0L } ?: (currentVideo.durationMs ?: 0L)
            positionMs = pos
            durationMs = dur
            if (!isPaused) {
                onPlaybackChanged(pagerState.currentPage, pos, false)
            }
            delay(PROGRESS_POLL_MS)
        }
    }

    val toggleOrientation: () -> Unit = {
        activity?.let { act ->
            act.requestedOrientation = if (isLandscapeScreen) {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        VerticalPager(
            state = pagerState,
            key = { page -> videos[page].key },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val video = videos[page]
            val isCurrentPage = page == pagerState.settledPage
            val fitVideo = video.isLandscape || isLandscapeScreen
            val resizeMode = if (fitVideo) {
                AspectRatioFrameLayout.RESIZE_MODE_FIT
            } else {
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (isLandscapeScreen) {
                            showChromeInLandscape = !showChromeInLandscape
                        } else {
                            isPaused = !isPaused
                        }
                    },
            ) {
                // A FIT video leaves the thumbnail visible (letterbox, or the sides of a portrait
                // video on a landscape screen): small and blurred, not a sharp photo (T-124).
                AsyncImage(
                    model = if (fitVideo) video.thumbnailUrl else video.previewUrl,
                    contentDescription = null,
                    contentScale = if (fitVideo) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (fitVideo) Modifier.blur(REEL_BACKDROP_BLUR) else Modifier),
                )

                if (isCurrentPage) {
                    VideoPlayerSurface(
                        player = player,
                        resizeMode = resizeMode,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (!isLandscapeScreen || showChromeInLandscape) {
                    VideoReelOverlay(
                        video = video,
                        isPaused = isPaused,
                        isLandscapeScreen = isLandscapeScreen,
                        positionMs = if (isCurrentPage) positionMs else 0L,
                        durationMs = if (isCurrentPage) durationMs else (video.durationMs ?: 0L),
                        canTrash = canTrash(video),
                        onBack = { onBack(pagerState.currentPage) },
                        onTogglePlayPause = { isPaused = !isPaused },
                        onSeek = { targetMs ->
                            positionMs = targetMs
                            player.seekTo(targetMs)
                            onPlaybackChanged(pagerState.currentPage, targetMs, isPaused)
                        },
                        onToggleOrientation = toggleOrientation,
                        onDetails = { onDetails(video) },
                        onTrash = { onTrashRequest(video) },
                        captionsOn = captionsOn,
                        onToggleCaptions = onToggleCaptions,
                        onOpenTranscript = { transcriptOpen = true },
                    )
                }

                if (isCurrentPage && captionsOn) {
                    activeCaptionAt(video.segments, positionMs)?.let { i ->
                        LiveCaption(
                            text = video.segments[i].text,
                            isLandscapeScreen = isLandscapeScreen,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }

        if (transcriptOpen && currentVideo.hasTranscript) {
            TranscriptSheet(
                segments = currentVideo.segments,
                activeIndex = activeCaptionAt(currentVideo.segments, positionMs),
                onSeek = { targetMs ->
                    positionMs = targetMs
                    player.seekTo(targetMs)
                    isPaused = false
                    onPlaybackChanged(pagerState.currentPage, targetMs, false)
                },
                onDismiss = { transcriptOpen = false },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 72.dp),
        )
    }
}

@Composable
internal fun VideoReelOverlay(
    video: VideoItem,
    isPaused: Boolean,
    isLandscapeScreen: Boolean,
    positionMs: Long,
    durationMs: Long,
    canTrash: Boolean,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleOrientation: () -> Unit,
    onDetails: () -> Unit,
    onTrash: () -> Unit,
    captionsOn: Boolean = false,
    onToggleCaptions: () -> Unit = {},
    onOpenTranscript: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var descriptionExpanded by remember(video.key) { mutableStateOf(false) }
    Box(modifier = modifier.fillMaxSize()) {
        // Top scrim + Back button (+ rotate button in landscape)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent)),
                )
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                )
            }
            if (isLandscapeScreen) {
                IconButton(onClick = onToggleOrientation) {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_screen_rotation),
                        contentDescription = "Exit landscape",
                        tint = Color.White,
                    )
                }
            }
        }

        // Center Play/Pause indicator (shown when paused in portrait, or always when chrome is visible in landscape)
        if (isPaused || isLandscapeScreen) {
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = if (isPaused) {
                        Icons.Default.PlayArrow
                    } else {
                        ImageVector.vectorResource(R.drawable.ic_pause)
                    },
                    contentDescription = if (isPaused) "Play" else "Pause",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
            }
        }

        // Right-side TikTok-style action rail (portrait mode)
        if (!isLandscapeScreen) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 92.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (video.isLandscape) {
                    ReelActionButton(
                        icon = ImageVector.vectorResource(R.drawable.ic_screen_rotation),
                        label = "Rotate",
                        onClick = onToggleOrientation,
                    )
                }
                if (video.hasTranscript) {
                    ReelActionButton(
                        icon = ImageVector.vectorResource(R.drawable.ic_closed_caption),
                        label = if (captionsOn) "CC on" else "CC",
                        onClick = onToggleCaptions,
                        selected = captionsOn,
                    )
                    ReelActionButton(
                        icon = ImageVector.vectorResource(R.drawable.ic_transcript),
                        label = "Transcript",
                        onClick = onOpenTranscript,
                    )
                }
                ReelActionButton(
                    icon = Icons.Default.Info,
                    label = "Details",
                    onClick = onDetails,
                )
                if (canTrash) {
                    ReelActionButton(
                        icon = Icons.Default.Delete,
                        label = "Trash",
                        onClick = onTrash,
                    )
                }
            }
        }

        // Bottom metadata + progress scrubber
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))),
                )
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp),
        ) {
            if (!isLandscapeScreen) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 64.dp),
                ) {
                    Text(
                        text = formatVideoDate(video.dateTaken),
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (video.isPartner) {
                        Spacer(Modifier.size(8.dp))
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_status_partner),
                            contentDescription = "Partner's video",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                video.summary?.let { summary ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = summary,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 64.dp),
                    )
                }
                if (!video.description.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = video.description,
                        color = Color.White.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (descriptionExpanded) 10 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(end = 64.dp)
                            .clickable { descriptionExpanded = !descriptionExpanded },
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            if (durationMs > 0L) {
                val fraction = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                ReelScrubber(
                    fraction = fraction,
                    onSeekFraction = { value -> onSeek((value * durationMs).toLong()) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * A hairline progress bar (T-124): drag or tap to seek; the small thumb shows only while
 * dragging. No time labels — the bar stays symbolic.
 */
@Composable
private fun ReelScrubber(fraction: Float, onSeekFraction: (Float) -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    val shown = (if (dragging) dragFraction else fraction).coerceIn(0f, 1f)
    val inactiveColor = Color.White.copy(alpha = 0.3f)
    Canvas(
        modifier = modifier
            .height(16.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onSeekFraction((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        onSeekFraction(dragFraction)
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, _ ->
                    change.consume()
                    dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    onSeekFraction(dragFraction)
                }
            },
    ) {
        val trackHeight = 2.dp.toPx()
        val top = (size.height - trackHeight) / 2f
        val corner = CornerRadius(trackHeight / 2f)
        drawRoundRect(
            color = inactiveColor,
            topLeft = Offset(0f, top),
            size = Size(size.width, trackHeight),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(0f, top),
            size = Size(size.width * shown, trackHeight),
            cornerRadius = corner,
        )
        if (dragging) {
            drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(size.width * shown, size.height / 2f))
        }
    }
}

@Composable
private fun ReelActionButton(icon: ImageVector, label: String, onClick: () -> Unit, selected: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (selected) Color.White else Color.Black.copy(alpha = 0.45f)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) Color.Black else Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** The caption spoken now, high-contrast above the bottom overlay (or low on the screen in landscape). */
@Composable
internal fun LiveCaption(text: String, isLandscapeScreen: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(
                start = 24.dp,
                end = if (isLandscapeScreen) 24.dp else 72.dp,
                bottom = if (isLandscapeScreen) 32.dp else 168.dp,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Every caption with its time; the one spoken now is highlighted, a tap jumps there (T-123). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranscriptSheet(
    segments: List<TranscriptSegment>,
    activeIndex: Int?,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        TranscriptList(segments = segments, activeIndex = activeIndex, onSeek = onSeek)
    }
}

@Composable
internal fun TranscriptList(
    segments: List<TranscriptSegment>,
    activeIndex: Int?,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex) {
        if (activeIndex != null) listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Transcript",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(segments) { i, segment ->
                val active = i == activeIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSeek(segment.startMs) }
                        .background(
                            if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        )
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = formatCaptionTime(segment.startMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(56.dp),
                    )
                    Text(
                        text = segment.text,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
