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
import androidx.compose.foundation.lazy.LazyColumn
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
    // Ids, so an open photo shows reactions as they change.
    var openPhotoId by remember { mutableStateOf<Int?>(null) }
    val openPhoto = openPhotoId?.let { id -> state.posts.firstOrNull { it.id == id } }
    var confirmDelete by remember { mutableStateOf<WallPost?>(null) }

    state.openPost?.let { post ->
        WallPostWindow(
            post = post,
            state = state,
            now = now,
            onToggleReaction = { onToggleReaction(post, it) },
            onSend = { onAddComment(post, it) },
            onDeleteComment = onDeleteComment,
            onPhotoClick = { openPhotoId = post.id },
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
                            WallFeed(
                                state = state,
                                now = now,
                                onOpenEvent = onOpenEvent,
                                onOpenEvents = onOpenEvents,
                                onOpenFrame = onOpenFrame,
                                onOpenMemories = onOpenMemories,
                                onPhotoClick = { openPhotoId = it.id },
                                onToggleReaction = onToggleReaction,
                                onOpenComments = onOpenComments,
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
private fun WallFeed(
    state: FamilyWallUiState,
    now: Long,
    onOpenEvent: (Long) -> Unit,
    onOpenEvents: () -> Unit,
    onOpenFrame: (() -> Unit)?,
    onOpenMemories: (() -> Unit)?,
    onPhotoClick: (WallPost) -> Unit,
    onToggleReaction: (WallPost, String) -> Unit,
    onOpenComments: (WallPost) -> Unit,
    onDelete: (WallPost) -> Unit,
    onTogglePin: (WallPost) -> Unit,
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
                    onClick = onOpenFrame,
                    onMemories = onOpenMemories,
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
