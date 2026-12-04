package com.github.ljarka.picfort.videos

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import okhttp3.OkHttpClient

/**
 * Creates a single shared [ExoPlayer] bound to the current Compose lifecycle: pauses on `ON_PAUSE`
 * and releases on dispose, so scrolling or paging never leaks MediaCodec slots.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun rememberManagedExoPlayer(
    okHttpClient: OkHttpClient,
    onPauseSnapshot: (ExoPlayer) -> Unit = {},
): ExoPlayer {
    val context = LocalContext.current
    val player = remember(okHttpClient) {
        val dataSource = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(okHttpClient))
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
            }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    onPauseSnapshot(player)
                    player.pause()
                }

                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            onPauseSnapshot(player)
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    return player
}

/** Switches [ExoPlayer] to [url] only if it differs from the currently loaded media item. */
internal fun ExoPlayer.playUrl(url: String, startPositionMs: Long = 0L, play: Boolean = true, muted: Boolean = false) {
    volume = if (muted) 0f else 1f
    val currentUri = currentMediaItem?.localConfiguration?.uri?.toString()
    if (currentUri != url) {
        setMediaItem(MediaItem.fromUri(url))
        if (startPositionMs > 0L) seekTo(startPositionMs)
        prepare()
    } else if (startPositionMs > 0L && kotlin.math.abs(currentPosition - startPositionMs) > 500L) {
        seekTo(startPositionMs)
    }
    playWhenReady = play
}

/**
 * A hairline progress bar (T-124): drag or tap to seek; the small thumb shows only while
 * dragging. No time labels — the bar stays symbolic. Shared by the reel and the feed cards
 * (T-127); colors come from the caller (white on the reel's black, theme roles on a card).
 */
@Composable
internal fun VideoScrubber(
    fraction: Float,
    onSeekFraction: (Float) -> Unit,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    val shown = (if (dragging) dragFraction else fraction).coerceIn(0f, 1f)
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
            color = activeColor,
            topLeft = Offset(0f, top),
            size = Size(size.width * shown, trackHeight),
            cornerRadius = corner,
        )
        if (dragging) {
            drawCircle(activeColor, radius = 5.dp.toPx(), center = Offset(size.width * shown, size.height / 2f))
        }
    }
}

/**
 * Chromeless video surface backed by [PlayerView] with configurable [resizeMode] (FIT for horizontal
 * videos so nothing is cropped, ZOOM when filling portrait).
 */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoPlayerSurface(
    player: ExoPlayer,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                this.resizeMode = resizeMode
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                this.player = player
            }
        },
        update = { view ->
            if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
            if (view.player !== player) view.player = player
        },
        onRelease = { view ->
            view.player = null
        },
    )
}
