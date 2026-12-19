package com.github.ljarka.picfort.videos

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.core.ui.R
import com.github.ljarka.picfort.ui.image.AssetDetailsSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

private const val FEED_SETTLE_DELAY_MS = 120L

/** How often the feed reads the playing card's position for its progress bar (T-127). */
private const val FEED_PROGRESS_POLL_MS = 250L

/** Blur of the thumbnail behind a playing FIT video (no-op below Android 12; the small decode stays soft). */
private val FEED_BACKDROP_BLUR = 24.dp

/** Inactive feed thumbnails are dimmed so the auto-playing card keeps the eye (T-124). */
private const val INACTIVE_THUMBNAIL_ALPHA = 0.6f

/** Gap between feed cards; two landscape slots plus one gap fill the list viewport (T-126). */
private val FEED_CARD_SPACING = 16.dp

/** Portrait cards reserve this share of the list viewport — more than landscape's half (T-129). */
private const val PORTRAIT_SLOT_FRACTION = 0.75f

/** The video area never collapses below this, even with a long text block (T-126). */
private val MIN_FEED_VIDEO_HEIGHT = 160.dp

@Composable
fun VideosScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: VideosViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val details by viewModel.details.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var detailsTarget by remember { mutableStateOf<VideoItem?>(null) }
    var confirmTrashTarget by remember { mutableStateOf<VideoItem?>(null) }

    val localTrashLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onLocalTrashResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is VideosEvent.Message -> snackbarHostState.showSnackbar(event.text)

                is VideosEvent.ConfirmLocalTrash -> localTrashLauncher.launch(
                    IntentSenderRequest.Builder(event.request).build(),
                )
            }
        }
    }

    val activeReel = state.activeReel
    if (activeReel != null && state.videos.isNotEmpty()) {
        BackHandler { viewModel.closeReel(activeReel.index) }
        VideoReelScreen(
            videos = state.videos,
            initialState = activeReel,
            okHttpClient = viewModel.okHttpClient,
            canTrash = viewModel::canTrash,
            snackbarHostState = snackbarHostState,
            onPlaybackChanged = viewModel::updateReelPlayback,
            onBack = viewModel::closeReel,
            onDetails = { video ->
                detailsTarget = video
                viewModel.loadDetails(video)
            },
            onTrashRequest = { video -> confirmTrashTarget = video },
            captionsOn = state.captionsOn,
            onToggleCaptions = viewModel::toggleCaptions,
            modifier = modifier,
        )
    } else {
        VideosFeedScreen(
            state = state,
            okHttpClient = viewModel.okHttpClient,
            snackbarHostState = snackbarHostState,
            onBack = onBack,
            onToggleMute = viewModel::toggleFeedMute,
            onOpenReel = viewModel::openReel,
            onFeedScrolledToTarget = viewModel::onFeedScrolledToTarget,
            onQueryChange = viewModel::setQuery,
            onBestOnlyChange = viewModel::setBestOnly,
            modifier = modifier,
        )
    }

    if (detailsTarget != null) {
        AssetDetailsSheet(
            state = details,
            onDismiss = { detailsTarget = null },
        )
    }

    confirmTrashTarget?.let { video ->
        AlertDialog(
            onDismissRequest = { confirmTrashTarget = null },
            title = { Text("Move video to trash?") },
            text = { Text("You can restore it later from Trash.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmTrashTarget = null
                        viewModel.trash(video)
                    },
                ) { Text("Move to trash") }
            },
            dismissButton = {
                TextButton(onClick = { confirmTrashTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideosFeedScreen(
    state: VideosUiState,
    okHttpClient: okhttp3.OkHttpClient,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenReel: (index: Int, positionMs: Long) -> Unit,
    onFeedScrolledToTarget: () -> Unit,
    onQueryChange: (String) -> Unit,
    onBestOnlyChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val player = rememberManagedExoPlayer(okHttpClient)
    var activeIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(state.scrollFeedToIndex, state.videos.size) {
        val target = state.scrollFeedToIndex ?: return@LaunchedEffect
        if (target in state.videos.indices) {
            listState.scrollToItem(target)
        }
        onFeedScrolledToTarget()
    }

    LaunchedEffect(listState, state.videos.size) {
        if (state.videos.isEmpty()) {
            activeIndex = null
            return@LaunchedEffect
        }
        snapshotFlow {
            val layout = listState.layoutInfo
            val visible = layout.visibleItemsInfo.map {
                VisibleFeedItem(index = it.index, offset = it.offset, size = it.size)
            }
            pickActiveFeedVideoIndex(visible, layout.viewportStartOffset, layout.viewportEndOffset)
        }.distinctUntilChanged().collectLatest { candidate ->
            if (activeIndex != null && candidate != null) delay(FEED_SETTLE_DELAY_MS)
            activeIndex = candidate
        }
    }

    val activeVideo = activeIndex?.let { state.videos.getOrNull(it) }
    LaunchedEffect(activeVideo?.videoUrl, state.feedMuted) {
        if (activeVideo != null) {
            player.playUrl(activeVideo.videoUrl, play = true, muted = state.feedMuted)
        } else {
            player.pause()
        }
    }

    // Progress of the playing card, for the hairline bar under its date/location (T-127).
    var feedPositionMs by remember { mutableLongStateOf(0L) }
    var feedDurationMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player, activeVideo?.key) {
        while (true) {
            feedPositionMs = player.currentPosition.coerceAtLeast(0L)
            feedDurationMs = player.duration.takeIf { it > 0L } ?: (activeVideo?.durationMs ?: 0L)
            delay(FEED_PROGRESS_POLL_MS)
        }
    }
    val feedFraction = if (feedDurationMs > 0L) {
        (feedPositionMs.toFloat() / feedDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    VideosFeedContent(
        isLoading = state.isLoading,
        videos = state.videos,
        query = state.query,
        onQueryChange = onQueryChange,
        bestOnly = state.bestOnly,
        hasBestVideos = state.hasBestVideos,
        onBestOnlyChange = onBestOnlyChange,
        activeIndex = activeIndex,
        muted = state.feedMuted,
        listState = listState,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onToggleMute = onToggleMute,
        onVideoClick = { index ->
            val positionMs = if (index == activeIndex) player.currentPosition.coerceAtLeast(0L) else 0L
            onOpenReel(index, positionMs)
        },
        activeFraction = feedFraction,
        onSeekActive = { fraction ->
            if (feedDurationMs > 0L) player.seekTo((fraction * feedDurationMs).toLong())
        },
        videoSurface = { video ->
            VideoPlayerSurface(
                player = player,
                // Crop to fill the reserved card: no blurred letterbox bars above/below (T-132).
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                modifier = Modifier.fillMaxSize(),
            )
        },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideosFeedContent(
    isLoading: Boolean,
    videos: List<VideoItem>,
    activeIndex: Int?,
    muted: Boolean,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    bestOnly: Boolean = false,
    hasBestVideos: Boolean = false,
    onBestOnlyChange: (Boolean) -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onBack: () -> Unit = {},
    onToggleMute: () -> Unit = {},
    onVideoClick: (Int) -> Unit = {},
    activeFraction: Float = 0f,
    onSeekActive: (Float) -> Unit = {},
    videoSurface: (@Composable (VideoItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            var searching by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
            TopAppBar(
                title = {
                    if (searching) {
                        VideoSearchField(query = query, onQueryChange = onQueryChange)
                    } else {
                        Text("Videos")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (searching) {
                        IconButton(
                            onClick = {
                                searching = false
                                onQueryChange("")
                            },
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close search")
                        }
                    } else {
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Default.Search, contentDescription = "Search videos")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            if (hasBestVideos || bestOnly) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !bestOnly,
                        onClick = { onBestOnlyChange(false) },
                        label = { Text("All") },
                    )
                    FilterChip(
                        selected = bestOnly,
                        onClick = { onBestOnlyChange(true) },
                        label = { Text("Best") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Star,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
            }
            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                videos.isEmpty() && query.isNotBlank() -> {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No videos match \"$query\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                videos.isEmpty() && bestOnly -> {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No best videos yet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                videos.isEmpty() -> {
                    VideosEmptyState(Modifier.fillMaxSize())
                }

                else -> {
                    // Landscape cards reserve half the list viewport (two per screen, T-126);
                    // portrait cards take three quarters of it — more space than horizontal (T-129).
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val landscapeSlot = (maxHeight - FEED_CARD_SPACING) / 2
                        val portraitSlot = maxHeight * PORTRAIT_SLOT_FRACTION
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(FEED_CARD_SPACING),
                        ) {
                            itemsIndexed(videos, key = { _, item -> item.key }) { index, video ->
                                VideoFeedCard(
                                    video = video,
                                    isPlaying = index == activeIndex,
                                    muted = muted,
                                    onToggleMute = onToggleMute,
                                    onClick = { onVideoClick(index) },
                                    videoSurface = if (index == activeIndex) videoSurface else null,
                                    slotHeight = if (video.isLandscape) landscapeSlot else portraitSlot,
                                    progressFraction = if (index == activeIndex) activeFraction else 0f,
                                    onSeekFraction = if (index == activeIndex) onSeekActive else { _ -> },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VideoFeedCard(
    video: VideoItem,
    isPlaying: Boolean,
    muted: Boolean,
    onToggleMute: () -> Unit,
    onClick: () -> Unit,
    videoSurface: (@Composable (VideoItem) -> Unit)?,
    slotHeight: Dp,
    progressFraction: Float = 0f,
    onSeekFraction: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // The slot reserves half the viewport for landscape (two per screen) and three quarters for
    // portrait (T-126/T-129). The video area is exactly the slot minus the text below, measured
    // in one pass (T-135): neither the thumbnail's intrinsic size nor the playing surface's video
    // aspect may decide it, so the card never jumps when playback starts. An expanded transcript
    // may still grow the card past the slot.
    SubcomposeLayout(modifier = modifier.fillMaxWidth()) { constraints ->
        val text = subcompose("text") {
            VideoCardText(video, progressFraction, onSeekFraction)
        }.map { it.measure(constraints.copy(minHeight = 0)) }
        val textHeight = text.maxOfOrNull { it.height } ?: 0
        val slotPx = slotHeight.roundToPx()
        val videoHeight = maxOf(slotPx - textHeight, MIN_FEED_VIDEO_HEIGHT.roundToPx())
        val width = constraints.maxWidth
        val surface = subcompose("video") {
            VideoFeedSurface(video, isPlaying, muted, onToggleMute, onClick, videoSurface)
        }.map { it.measure(Constraints.fixed(width, videoHeight)) }
        layout(width, maxOf(slotPx, videoHeight + textHeight)) {
            surface.forEach { it.place(0, 0) }
            var y = videoHeight
            text.forEach {
                it.place(0, y)
                y += it.height
            }
        }
    }
}

/** The reserved video area of a feed card: thumbnail or cropped playing surface, same size (T-135). */
@Composable
private fun VideoFeedSurface(
    video: VideoItem,
    isPlaying: Boolean,
    muted: Boolean,
    onToggleMute: () -> Unit,
    onClick: () -> Unit,
    videoSurface: (@Composable (VideoItem) -> Unit)?,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // The ZOOM surface measures itself past the card to crop; clip it to the reserved area.
            .clipToBounds()
            .background(Color.Black)
            .clickable(onClick = onClick),
    ) {
        // The thumbnail fills the reserved space; while playing it shows only until the
        // cropped video surface renders (T-132): small and blurred, never a sharp second
        // photo (T-124). Inactive cards stay dimmed so the playing one keeps the eye.
        val isBackdrop = isPlaying && videoSurface != null
        AsyncImage(
            model = if (isBackdrop) video.thumbnailUrl else video.previewUrl,
            contentDescription = "Video thumbnail",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .then(if (isBackdrop) Modifier.blur(FEED_BACKDROP_BLUR) else Modifier)
                .alpha(if (isPlaying) 1f else INACTIVE_THUMBNAIL_ALPHA),
        )

        if (isPlaying && videoSurface != null) {
            videoSurface(video)
        } else if (!isPlaying) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play video",
                    tint = Color.White,
                    modifier = Modifier.size(32.dp),
                )
            }
        }

        // Duration pill in top-right when playing
        formatVideoDuration(video.durationMs)?.let { duration ->
            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
            ) {
                Text(
                    text = duration,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // Mute/unmute button in bottom-right (Instagram-style)
        IconButton(
            onClick = onToggleMute,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.6f)),
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(
                    if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up,
                ),
                contentDescription = if (muted) "Unmute" else "Mute",
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Progress bar, date + location, title, description (tap for all of it) and the transcript pill under a feed card (T-123/T-124/T-127). */
@Composable
private fun VideoCardText(video: VideoItem, progressFraction: Float = 0f, onSeekFraction: (Float) -> Unit = {}) {
    var expanded by rememberSaveable(video.key) { mutableStateOf(false) }
    var showTranscript by rememberSaveable(video.key) { mutableStateOf(false) }
    val date = formatVideoDate(video.dateTaken)
    if (date.isEmpty() && video.summary == null && video.description.isNullOrBlank() &&
        !video.hasTranscript && video.location == null
    ) {
        return
    }
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Hairline progress like the reel's, above the date/location line (T-127).
        VideoScrubber(
            fraction = progressFraction,
            onSeekFraction = onSeekFraction,
            activeColor = MaterialTheme.colorScheme.primary,
            inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = date,
                style = MaterialTheme.typography.titleSmall,
            )
            if (video.isPartner) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_status_partner),
                    contentDescription = "Partner's video",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            // Location shares the date's line, flush right (T-127); long names ellipsize.
            video.location?.let { location ->
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_location),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = location,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
        video.summary?.let { summary ->
            Text(
                text = summary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!video.description.isNullOrBlank()) {
            Text(
                text = video.description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { expanded = !expanded },
            )
        }
        if (video.hasTranscript) {
            AssistChip(
                onClick = { showTranscript = !showTranscript },
                label = { Text(if (showTranscript) "Hide transcript" else "Transcript") },
                leadingIcon = {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_transcript),
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
            )
            if (showTranscript) {
                Text(
                    text = video.segments.joinToString(" ") { it.text },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun VideoSearchField(query: String, onQueryChange: (String) -> Unit) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text("Search titles and what is said") },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
    )
}

@Composable
private fun VideosEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = ImageVector.vectorResource(R.drawable.ic_video_library),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "No videos yet",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Videos from Immich and your phone will appear here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
