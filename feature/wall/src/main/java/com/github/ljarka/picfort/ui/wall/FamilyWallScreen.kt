package com.github.ljarka.picfort.ui.wall

import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.R
import com.github.ljarka.picfort.core.ui.avatar.MemberAvatar
import com.github.ljarka.picfort.core.ui.avatar.MemberCarousel
import com.github.ljarka.picfort.core.ui.component.PhotoBackdrop
import com.github.ljarka.picfort.core.ui.component.ServerRequiredContent
import com.github.ljarka.picfort.core.ui.component.SettingsAction
import com.github.ljarka.picfort.core.ui.component.aboveFloatingTabBar
import java.io.File
import java.util.UUID

private val CARD_WIDTH = 200.dp

/** Room for the header, two lines of text and the reactions line (T-084). */
private val CARD_HEIGHT = 124.dp
private val HERO_HEIGHT = 220.dp
private val HERO_PORTRAIT_HEIGHT = 288.dp
private const val FRAME_BLUR_DECODE_PX = 64
private val FRAME_BLUR_RADIUS = 24.dp
private val GRID_GUTTER = 12.dp
private val SPACING = 4.dp

@Composable
fun FamilyWallScreen(
    onSettingsClick: () -> Unit,
    onEditMember: (String) -> Unit = {},
    onOpenFamily: () -> Unit = {},
    onOpenEvent: (Long) -> Unit = {},
    onOpenEvents: () -> Unit = {},
    onOpenFrame: (() -> Unit)? = null,
    onOpenMemories: (() -> Unit)? = null,
    onSetUpServer: () -> Unit = onSettingsClick,
    /** Extra top bar icons from `:app`, before Settings; this screen doesn't know what they are. */
    topBarActions: @Composable RowScope.() -> Unit = {},
) {
    val viewModel = hiltViewModel<FamilyWallViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() }
    }
    FamilyWallContent(
        state = state,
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
        onSetUpServer = onSetUpServer,
        onMessageShown = viewModel::messageShown,
        topBarActions = topBarActions,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyWallContent(
    state: FamilyWallUiState,
    onSettingsClick: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onSelect: (String?) -> Unit = {},
    onEditMember: (String) -> Unit = {},
    onOpenFamily: () -> Unit = {},
    onOpenEvent: (Long) -> Unit = {},
    onOpenEvents: () -> Unit = {},
    onOpenFrame: (() -> Unit)? = null,
    onOpenMemories: (() -> Unit)? = null,
    onPost: (String, Uri?) -> Unit = { _, _ -> },
    onDelete: (WallPost) -> Unit = {},
    onTogglePin: (WallPost) -> Unit = {},
    onToggleReaction: (WallPost, String) -> Unit = { _, _ -> },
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
    // Ids, so an open post shows reactions as they change.
    var openMessageId by remember { mutableStateOf<Int?>(null) }
    var openPhotoId by remember { mutableStateOf<Int?>(null) }
    val openMessage = openMessageId?.let { id -> state.posts.firstOrNull { it.id == id } }
    val openPhoto = openPhotoId?.let { id -> state.posts.firstOrNull { it.id == id } }
    var confirmDelete by remember { mutableStateOf<WallPost?>(null) }

    openMessage?.let { post ->
        val author = state.authorOf(post)
        AlertDialog(
            onDismissRequest = { openMessageId = null },
            icon = { MemberAvatar(author, size = 40.dp) },
            title = { Text(author.name) },
            text = {
                Column {
                    Text(post.text.orEmpty())
                    if (post.id > 0) {
                        ReactionBar(
                            post = post,
                            myId = state.myId,
                            onToggle = { onToggleReaction(post, it) },
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { openMessageId = null }) { Text("Close") } },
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
            onDismiss = { composing = false },
            onSend = { text, photo ->
                composing = false
                onPost(text, photo)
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
                            WallGrid(
                                state = state,
                                now = now,
                                onOpenEvent = onOpenEvent,
                                onOpenEvents = onOpenEvents,
                                onOpenFrame = onOpenFrame,
                                onOpenMemories = onOpenMemories,
                                onMessageClick = { openMessageId = it.id },
                                onPhotoClick = { openPhotoId = it.id },
                                onDelete = { confirmDelete = it },
                                onTogglePin = onTogglePin,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WallGrid(
    state: FamilyWallUiState,
    now: Long,
    onOpenEvent: (Long) -> Unit,
    onOpenEvents: () -> Unit,
    onOpenFrame: (() -> Unit)?,
    onOpenMemories: (() -> Unit)?,
    onMessageClick: (WallPost) -> Unit,
    onPhotoClick: (WallPost) -> Unit,
    onDelete: (WallPost) -> Unit,
    onTogglePin: (WallPost) -> Unit,
) {
    val messages = state.messages
    val photos = state.photos
    // One scrolling container (T-002): the carousel and the hero photo are full-line items.
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = GRID_GUTTER, end = GRID_GUTTER, top = 8.dp, bottom = 88.dp),
        verticalItemSpacing = SPACING,
        horizontalArrangement = Arrangement.spacedBy(SPACING),
    ) {
        state.panel?.let { panel ->
            item(key = "today", span = StaggeredGridItemSpan.FullLine) {
                TodayPanel(
                    panel = panel,
                    onEventClick = onOpenEvent,
                    onMoreClick = onOpenEvents,
                    modifier = Modifier.padding(bottom = 12.dp),
                    memberNames = remember(state.members) { state.members.associate { it.id to it.name } },
                )
            }
        }
        val framePhotoUrl = state.framePhotoUrl
        if (framePhotoUrl != null && state.selectedMemberId == null) {
            item(key = "frame-photo", span = StaggeredGridItemSpan.FullLine) {
                FramePhotoCard(
                    photoUrl = framePhotoUrl,
                    backdropUrl = state.frameBackdropUrl,
                    onClick = onOpenFrame,
                    onMemories = onOpenMemories,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
        if (messages.isNotEmpty()) {
            item(key = "messages", span = StaggeredGridItemSpan.FullLine) {
                MessageCarousel(
                    messages = messages,
                    state = state,
                    now = now,
                    onClick = onMessageClick,
                    onDelete = onDelete,
                    onTogglePin = onTogglePin,
                    modifier = Modifier
                        .bleed(GRID_GUTTER)
                        .padding(bottom = 12.dp),
                )
            }
        }
        if (messages.isEmpty() && photos.isEmpty()) {
            item(key = "empty", span = StaggeredGridItemSpan.FullLine) {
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
        itemsIndexed(
            photos,
            key = { _, post -> post.id },
            span = { index, _ -> if (index == 0) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane },
        ) { index, post ->
            PhotoTile(
                post = post,
                hero = index == 0,
                mine = state.isMine(post),
                onClick = { onPhotoClick(post) },
                onDelete = { onDelete(post) },
                onTogglePin = { onTogglePin(post) },
            )
        }
    }
}

/**
 * Full-colour photo currently shown on `/frame` (T-091); tapping opens the Frame screen. The
 * "Memories" button in the top-right corner opens Immich memories (T-096).
 * Portrait photos are framed uncropped over an ambient blurred background so heads/edges aren't
 * cut off by the horizontal hero card.
 */
@Composable
private fun FramePhotoCard(
    photoUrl: String,
    backdropUrl: String? = null,
    onClick: (() -> Unit)?,
    onMemories: (() -> Unit)?,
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
        if (onMemories != null) {
            Surface(
                onClick = onMemories,
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.5f),
                contentColor = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
            ) {
                Text(
                    "Memories",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** Lets a full-line item draw edge to edge through the grid's side padding. */
private fun Modifier.bleed(horizontal: Dp) = layout { measurable, constraints ->
    val extra = (horizontal * 2).roundToPx()
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

@Composable
private fun MessageCarousel(
    messages: List<WallPost>,
    state: FamilyWallUiState,
    now: Long,
    onClick: (WallPost) -> Unit,
    onDelete: (WallPost) -> Unit,
    onTogglePin: (WallPost) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(messages, key = { it.id }) { post ->
            MessageCard(
                post = post,
                author = state.authorOf(post),
                mine = state.isMine(post),
                now = now,
                onClick = { onClick(post) },
                onDelete = { onDelete(post) },
                onTogglePin = { onTogglePin(post) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageCard(
    post: WallPost,
    author: FamilyMember,
    mine: Boolean,
    now: Long,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier
                .size(CARD_WIDTH, CARD_HEIGHT)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .background(author.color.copy(alpha = 0.15f))
                .combinedClickable(onClick = onClick, onLongClick = { if (mine) menu = true })
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MemberAvatar(author, size = 32.dp, ring = 1.5.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    author.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (post.pinned) {
                    Icon(
                        ImageVector.vectorResource(R.drawable.ic_push_pin),
                        contentDescription = "Pinned",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    relativeTime(post, now),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                post.text.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ReactionSummary(post.reactions, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PostMenu(menu, post.pinned, onDismiss = { menu = false }, onDelete = onDelete, onTogglePin = onTogglePin)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoTile(
    post: WallPost,
    hero: Boolean,
    mine: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .then(if (hero) Modifier.height(HERO_HEIGHT) else Modifier.aspectRatio(post.aspectRatio ?: 1f))
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onClick, onLongClick = { if (mine) menu = true }),
    ) {
        AsyncImage(
            model = post.photoUrl,
            contentDescription = post.text,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (!post.text.isNullOrBlank()) {
            Text(
                post.text,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                    .padding(start = 10.dp, end = 10.dp, top = 16.dp, bottom = 8.dp),
            )
        }
        if (post.pinned) {
            Icon(
                ImageVector.vectorResource(R.drawable.ic_push_pin),
                contentDescription = "Pinned",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
                    .padding(4.dp)
                    .size(14.dp),
            )
        }
        if (post.reactions.isNotEmpty()) {
            ReactionSummary(
                post.reactions,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (post.id < 0) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Color.White)
        }
        PostMenu(menu, post.pinned, onDismiss = { menu = false }, onDelete = onDelete, onTogglePin = onTogglePin)
    }
}

@Composable
private fun PostMenu(
    expanded: Boolean,
    pinned: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(if (pinned) "Unpin" else "Pin") },
            leadingIcon = { Icon(ImageVector.vectorResource(R.drawable.ic_push_pin), null) },
            onClick = {
                onDismiss()
                onTogglePin()
            },
        )
        DropdownMenuItem(
            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
            onClick = {
                onDismiss()
                onDelete()
            },
        )
    }
}

private fun relativeTime(post: WallPost, now: Long): String = when {
    post.id < 0 -> "Sending…"
    now - post.created.toEpochMilli() < DateUtils.MINUTE_IN_MILLIS -> "Just now"
    else -> DateUtils.getRelativeTimeSpanString(post.created.toEpochMilli(), now, DateUtils.MINUTE_IN_MILLIS).toString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComposeSheet(onDismiss: () -> Unit, onSend: (String, Uri?) -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingCamera by rememberSaveable { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) photo = uri
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) photo = pendingCamera
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 16.dp),
        ) {
            Text("New post", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Write something to the family…") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            photo?.let { uri ->
                Spacer(Modifier.height(12.dp))
                Box {
                    AsyncImage(
                        model = uri,
                        contentDescription = "Attached photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(120.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                    IconButton(
                        onClick = { photo = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(28.dp)
                            .background(Color.Black.copy(alpha = 0.5f), CircleShape),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Remove photo", tint = Color.White)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Icon(ImageVector.vectorResource(R.drawable.ic_image), contentDescription = "Choose a photo")
                }
                IconButton(onClick = {
                    val dir = File(context.cacheDir, "wall").apply { mkdirs() }
                    val file = File(dir, "${UUID.randomUUID()}.jpg")
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                    pendingCamera = uri
                    camera.launch(uri)
                }) {
                    Icon(ImageVector.vectorResource(R.drawable.ic_photo_camera), contentDescription = "Take a photo")
                }
                Spacer(Modifier.weight(1f))
                Button(enabled = text.isNotBlank() || photo != null, onClick = { onSend(text, photo) }) {
                    Text("Post")
                }
            }
        }
    }
}

@Composable
private fun PhotoViewer(post: WallPost, myId: String, onToggleReaction: (String) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.clickable(onClick = onDismiss)) {
                AsyncImage(
                    model = post.photoUrl,
                    contentDescription = post.text,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .navigationBarsPadding()
                        .padding(16.dp),
                ) {
                    if (!post.text.isNullOrBlank()) {
                        Text(post.text, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (post.id > 0) {
                        ReactionBar(
                            post = post,
                            myId = myId,
                            onToggle = onToggleReaction,
                            onDark = true,
                            modifier = Modifier.padding(top = if (post.text.isNullOrBlank()) 0.dp else 12.dp),
                        )
                    }
                }
            }
        }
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
