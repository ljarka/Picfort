package com.github.ljarka.picfort.videos

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
