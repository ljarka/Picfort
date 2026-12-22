package com.github.ljarka.picfort.ui.wall

import android.net.Uri
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.github.ljarka.picfort.core.ui.avatar.MemberCarousel
import com.github.ljarka.picfort.core.ui.component.PhotoBackdrop
import com.github.ljarka.picfort.core.ui.component.ServerRequiredContent
import com.github.ljarka.picfort.core.ui.component.SettingsAction
import com.github.ljarka.picfort.core.ui.component.aboveFloatingTabBar

private val HERO_HEIGHT = 220.dp
private val HERO_PORTRAIT_HEIGHT = 288.dp
private const val FRAME_BLUR_DECODE_PX = 64
private val FRAME_BLUR_RADIUS = 24.dp
private val FEED_GUTTER = 12.dp
private val CARD_SPACING = 12.dp

@Composable
fun FamilyWallScreen(
    /** A post to open with its comments, from a tapped notification (T-146); [onPostOpened] clears it. */
    openPostId: Int? = null,
    onPostOpened: () -> Unit = {},
    onSettingsClick: () -> Unit,
    onEditMember: (String) -> Unit = {},
    onOpenFamily: () -> Unit = {},
    onOpenEvent: (Long) -> Unit = {},
    onOpenEvents: () -> Unit = {},
    onOpenFrame: (() -> Unit)? = null,
    onOpenMemories: (() -> Unit)? = null,
    onSetUpServer: () -> Unit = onSettingsClick,
    /** Opens the family map at a post's place (T-154), by the post's id. */
    onOpenPlace: (Int) -> Unit = {},
    /** Extra top bar icons from `:app`, before Settings; this screen doesn't know what they are. */
    topBarActions: @Composable RowScope.() -> Unit = {},
) {
    val viewModel = hiltViewModel<FamilyWallViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() }
    }
    LaunchedEffect(openPostId) {
        openPostId?.let {
            viewModel.openComments(it)
            onPostOpened()
        }
    }
    val composer = hiltViewModel<ComposePlaceViewModel>()
    val compose by composer.state.collectAsStateWithLifecycle()
    FamilyWallContent(
        state = state,
        compose = compose,
        onAddPlace = rememberPlaceRequest(composer, exact = false),
        onRemoveComposedPlace = composer::removePlace,
        onComposeClosed = composer::reset,
        onOpenPlace = { onOpenPlace(it.id) },
        onRemovePlace = viewModel::removePlace,
        onSettingsClick = onSettingsClick,
        onRefresh = viewModel::refreshNow,
        onSelect = viewModel::select,
        onEditMember = onEditMember,
        onOpenFamily = onOpenFamily,
        onOpenEvent = onOpenEvent,
        onOpenEvents = onOpenEvents,
        onOpenFrame = onOpenFrame,
        onOpenMemories = onOpenMemories,
        onPost = viewModel::post,
        onDelete = viewModel::delete,
        onTogglePin = viewModel::togglePin,
        onToggleReaction = viewModel::toggleReaction,
        onOpenComments = viewModel::openComments,
        onCloseComments = viewModel::closeComments,
        onAddComment = viewModel::addComment,
        onDeleteComment = viewModel::deleteComment,
        onSetUpServer = onSetUpServer,
        onMessageShown = viewModel::messageShown,
        topBarActions = topBarActions,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyWallContent(
    state: FamilyWallUiState,
    /** The new post's place (T-154). */
    compose: ComposeState = ComposeState(),
    onAddPlace: () -> Unit = {},
    onRemoveComposedPlace: () -> Unit = {},
    onComposeClosed: () -> Unit = {},
    onOpenPlace: (WallPost) -> Unit = {},
    onRemovePlace: (WallPost) -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onSelect: (String?) -> Unit = {},
    onEditMember: (String) -> Unit = {},
    onOpenFamily: () -> Unit = {},
    onOpenEvent: (Long) -> Unit = {},
    onOpenEvents: () -> Unit = {},
    onOpenFrame: (() -> Unit)? = null,
    onOpenMemories: (() -> Unit)? = null,
    onPost: (String, Uri?, PostPlace?) -> Unit = { _, _, _ -> },
    onDelete: (WallPost) -> Unit = {},
    onTogglePin: (WallPost) -> Unit = {},
    onToggleReaction: (WallPost, String) -> Unit = { _, _ -> },
    onOpenComments: (WallPost) -> Unit = {},
    onCloseComments: () -> Unit = {},
    onAddComment: (WallPost, String) -> Unit = { _, _ -> },
    onDeleteComment: (WallComment) -> Unit = {},
    onSetUpServer: () -> Unit = {},
    onMessageShown: () -> Unit = {},
    /** Fixed "now" for screenshot tests. */
    now: Long = System.currentTimeMillis(),
    topBarActions: @Composable RowScope.() -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    var composing by rememberSaveable { mutableStateOf(false) }
    var showFramePhoto by rememberSaveable { mutableStateOf(false) }
    // Ids, so an open photo shows reactions as they change.
    var openPhotoId by remember { mutableStateOf<Int?>(null) }
    val openPhoto = openPhotoId?.let { id -> state.posts.firstOrNull { it.id == id } }
    var confirmDelete by remember { mutableStateOf<WallPost?>(null) }

    val framePhotoUrl = state.framePhotoUrl
    if (showFramePhoto && framePhotoUrl != null) {
        FramePhotoViewer(
            photoUrl = state.frameFullPhotoUrl ?: framePhotoUrl,
            onDismiss = { showFramePhoto = false },
            onOpenMemories = onOpenMemories?.let { open ->
                {
                    showFramePhoto = false
                    open()
                }
            },
            onOpenFrame = onOpenFrame?.let { open ->
                {
                    showFramePhoto = false
                    open()
                }
            },
        )
    }

    state.openPost?.let { post ->
        WallPostWindow(
            post = post,
            state = state,
            now = now,
            onToggleReaction = { onToggleReaction(post, it) },
            onSend = { onAddComment(post, it) },
            onDeleteComment = onDeleteComment,
            onPhotoClick = { openPhotoId = post.id },
            onOpenPlace = { onOpenPlace(post) },
            onDismiss = onCloseComments,
        )
    }
    openPhoto?.let { post ->
        PhotoViewer(
            post,
            myId = state.myId,
            onToggleReaction = { onToggleReaction(post, it) },
            onDismiss = { openPhotoId = null },
        )
    }
    confirmDelete?.let { post ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this post?") },
            text = { Text("It disappears from the wall for the whole family.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    onDelete(post)
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
    if (composing) {
        ComposeSheet(
            compose = compose,
            onAddPlace = onAddPlace,
            onRemovePlace = onRemoveComposedPlace,
            onDismiss = {
                composing = false
                onComposeClosed()
            },
            onSend = { text, photo ->
                composing = false
                onPost(text, photo, (compose.place as? PlaceState.Found)?.place)
                onComposeClosed()
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        // The frame's photo, blurred, tints the whole Wall like album art in a music player (T-106).
        PhotoBackdrop(state.frameBackdropUrl)
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                TopAppBar(
                    title = { Text("Family Wall") },
                    actions = {
                        topBarActions()
                        SettingsAction(onSettingsClick)
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (state.frameBackdropUrl !=
                            null
                        ) {
                            Color.Transparent
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                    ),
                )
            },
            floatingActionButton = {
                if (state.configured) {
                    FloatingActionButton(
                        onClick = { composing = true },
                        modifier = Modifier.aboveFloatingTabBar(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "New post")
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                when {
                    !state.configured -> ServerRequiredContent(
                        "Connect your Picfort server to use the Family Wall.",
                        onSetUpServer,
                    )

                    state.isLoading && state.posts.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        CircularProgressIndicator()
                    }

                    state.loadError != null && state.posts.isEmpty() -> Centered(state.loadError, "Retry", onRefresh)

                    else -> {
                        if (state.members.isNotEmpty()) {
                            MemberCarousel(
                                state.members,
                                state.selectedMemberId,
                                onSelect,
                                onEditMember = onEditMember,
                                onOpenFamily = onOpenFamily,
                            )
                        }
                        PullToRefreshBox(isRefreshing = false, onRefresh = onRefresh, modifier = Modifier.weight(1f)) {
                            WallFeed(
                                state = state,
                                now = now,
                                onOpenEvent = onOpenEvent,
                                onOpenEvents = onOpenEvents,
                                onFramePhotoClick = { showFramePhoto = true },
                                onPhotoClick = { openPhotoId = it.id },
                                onToggleReaction = onToggleReaction,
                                onOpenComments = onOpenComments,
                                onDelete = { confirmDelete = it },
                                onTogglePin = onTogglePin,
                                onOpenPlace = onOpenPlace,
                                onRemovePlace = onRemovePlace,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WallFeed(
    state: FamilyWallUiState,
    now: Long,
    onOpenEvent: (Long) -> Unit,
    onOpenEvents: () -> Unit,
    onFramePhotoClick: () -> Unit,
    onPhotoClick: (WallPost) -> Unit,
    onToggleReaction: (WallPost, String) -> Unit,
    onOpenComments: (WallPost) -> Unit,
    onDelete: (WallPost) -> Unit,
    onTogglePin: (WallPost) -> Unit,
    onOpenPlace: (WallPost) -> Unit,
    onRemovePlace: (WallPost) -> Unit,
) {
    val feed = state.feed
    // One scrolling list of cards (T-146): today panel, the frame's photo, then every post.
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = FEED_GUTTER, end = FEED_GUTTER, top = 8.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(CARD_SPACING),
    ) {
        state.panel?.let { panel ->
            item(key = "today") {
                TodayPanel(
                    panel = panel,
                    onEventClick = onOpenEvent,
                    onMoreClick = onOpenEvents,
                    memberNames = remember(state.members) { state.members.associate { it.id to it.name } },
                )
            }
        }
        val framePhotoUrl = state.framePhotoUrl
        if (framePhotoUrl != null && state.selectedMemberId == null) {
            item(key = "frame-photo") {
                FramePhotoCard(
                    photoUrl = framePhotoUrl,
                    backdropUrl = state.frameBackdropUrl,
                    onClick = onFramePhotoClick,
                )
            }
        }
        if (feed.isEmpty()) {
            item(key = "empty") {
                Text(
                    if (state.selectedMemberId == null) {
                        "No posts yet. Write the first one!"
                    } else {
                        "No posts from ${state.members.firstOrNull {
                            it.id == state.selectedMemberId
                        }?.name ?: "them"} yet."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 64.dp, horizontal = 16.dp),
                )
            }
        }
        items(feed, key = { it.id }) { post ->
            WallPostCard(
                post = post,
                author = state.authorOf(post),
                mine = state.isMine(post),
                myId = state.myId,
                now = now,
                commentAuthor = state::authorOf,
                onPhotoClick = { onPhotoClick(post) },
                onToggleReaction = { onToggleReaction(post, it) },
                onOpenComments = { onOpenComments(post) },
                onDelete = { onDelete(post) },
                onTogglePin = { onTogglePin(post) },
                onOpenPlace = { onOpenPlace(post) },
                onRemovePlace = { onRemovePlace(post) },
            )
        }
    }
}

/**
 * Full-colour photo currently shown on `/frame` (T-091); tapping opens it full-screen in full
 * quality with actions for Memories and Frame settings.
 * Portrait photos are framed uncropped over an ambient blurred background so heads/edges aren't
 * cut off by the horizontal hero card.
 */
@Composable
private fun FramePhotoCard(
    photoUrl: String,
    backdropUrl: String? = null,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val context = LocalContext.current
    var photoRatio by remember(photoUrl) { mutableStateOf<Float?>(null) }
    val isPortrait = photoRatio != null && (photoRatio ?: 1f) < 1f
    val cardHeight by animateDpAsState(
        targetValue = if (isPortrait) HERO_PORTRAIT_HEIGHT else HERO_HEIGHT,
        label = "frameCardHeight",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(cardHeight)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        if (isPortrait) {
            val ratio = (photoRatio ?: 0.75f).coerceAtLeast(0.45f)
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(backdropUrl ?: photoUrl)
                    .size(FRAME_BLUR_DECODE_PX)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(FRAME_BLUR_RADIUS, BlurredEdgeTreatment.Rectangle),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
            AsyncImage(
                model = photoUrl,
                contentDescription = "On the frame",
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    val img = state.result.image
                    if (img.width > 0 && img.height > 0) {
                        photoRatio = img.width.toFloat() / img.height.toFloat()
                    }
                },
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(vertical = 10.dp)
                    .fillMaxHeight()
                    .aspectRatio(ratio)
                    .shadow(8.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp)),
            )
        } else {
            AsyncImage(
                model = photoUrl,
                contentDescription = "On the frame",
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    val img = state.result.image
                    if (img.width > 0 && img.height > 0) {
                        photoRatio = img.width.toFloat() / img.height.toFloat()
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(64.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
        )
        Text(
            text = "On the frame",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun Centered(text: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAction) { Text(action) }
    }
}
