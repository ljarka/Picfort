package com.github.ljarka.picfort.ui.wall

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.avatar.MemberAvatar

private const val MAX_COMMENT_LENGTH = 1000

/**
 * The post opened from its card (T-146), in its own full-screen window: the whole post, its
 * reactions, all comments and, at the bottom above the keyboard, a field to write one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WallPostWindow(
    post: WallPost,
    state: FamilyWallUiState,
    now: Long,
    onToggleReaction: (String) -> Unit,
    onSend: (String) -> Unit,
    onDeleteComment: (WallComment) -> Unit,
    onPhotoClick: () -> Unit,
    onOpenPlace: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        // Edge to edge, so imePadding sees the keyboard and the field stays above it.
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Comments") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { padding ->
            WallPostDetail(
                post = post,
                state = state,
                now = now,
                onToggleReaction = onToggleReaction,
                onSend = onSend,
                onDeleteComment = onDeleteComment,
                onPhotoClick = onPhotoClick,
                onOpenPlace = onOpenPlace,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding(),
            )
        }
    }
}

/** The window's content, apart from the window itself so screenshot tests can draw it. */
@Composable
internal fun WallPostDetail(
    post: WallPost,
    state: FamilyWallUiState,
    now: Long,
    onToggleReaction: (String) -> Unit,
    onSend: (String) -> Unit,
    onDeleteComment: (WallComment) -> Unit,
    onPhotoClick: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPlace: () -> Unit = {},
) {
    var draft by rememberSaveable(post.id) { mutableStateOf("") }
    val author = state.authorOf(post)
    Column(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "post") {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MemberAvatar(author, size = 40.dp, ring = 1.5.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(author.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                relativeTime(post.id, post.created.toEpochMilli(), now),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!post.text.isNullOrBlank()) {
                        Text(
                            linkified(post.text),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                    post.place?.let { PostPlaceRow(it, onOpenPlace, Modifier.offset(x = (-8).dp).padding(top = 4.dp)) }
                    post.link?.let { WallLinkCard(it, Modifier.padding(top = 12.dp)) }
                    if (post.photoUrl != null) {
                        AsyncImage(
                            model = wallImage(post.photoUrl),
                            contentDescription = post.text ?: "Photo by ${author.name}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .fillMaxWidth()
                                .aspectRatio((post.aspectRatio ?: 1f).coerceIn(1f, 1.91f))
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable(onClick = onPhotoClick),
                        )
                    }
                    ReactionBar(
                        post = post,
                        myId = state.myId,
                        onToggle = onToggleReaction,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
            item(key = "divider") {
                HorizontalDivider()
                Text(
                    if (post.commentCount > 0) "Comments (${post.commentCount})" else "Comments",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
            }
            when {
                state.commentsLoading && post.latestComments.isEmpty() -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(28.dp))
                    }
                }

                post.latestComments.isEmpty() -> item(key = "empty") {
                    Text(
                        "No comments yet. Be the first!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }

                else -> items(post.latestComments, key = { "comment-${it.id}" }) { comment ->
                    CommentRow(
                        comment = comment,
                        author = state.authorOf(comment),
                        now = now,
                        canDelete = state.canDelete(comment, post),
                        onDelete = { onDeleteComment(comment) },
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 12.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(MAX_COMMENT_LENGTH) },
                placeholder = { Text("Write a comment…") },
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
            IconButton(
                enabled = draft.isNotBlank() && post.id > 0,
                onClick = {
                    onSend(draft)
                    draft = ""
                },
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send comment")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommentRow(
    comment: WallComment,
    author: FamilyMember,
    now: Long,
    canDelete: Boolean,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        CommentLine(
            comment = comment,
            author = author,
            now = now,
            compact = false,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    enabled = canDelete,
                    onLongClickLabel = "Comment options",
                    onLongClick = { menu = true },
                    onClick = {},
                )
                .padding(horizontal = 16.dp, vertical = 4.dp),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Delete comment", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    menu = false
                    onDelete()
                },
            )
        }
    }
}
