package com.github.ljarka.picfort.ui.wall

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.R as CoreR
import com.github.ljarka.picfort.core.ui.avatar.MemberAvatar
import com.github.ljarka.picfort.feature.wall.R

/** Photos keep their shape on the card, between a tall portrait (4:5) and a wide link-like 1.91:1. */
private const val MIN_PHOTO_RATIO = 0.8f
private const val MAX_PHOTO_RATIO = 1.91f
private const val CARD_TEXT_LINES = 8
private val FOOTER_HEIGHT = 40.dp

/**
 * One post on the Family Wall (T-146), after a social post card: author and time with a ⋮ menu
 * for own posts, the text and photo, a light footer with React and Comment, and the latest
 * comment (tapping the post opens all of them). No separator lines: spacing alone groups it, so the card stays light. Every post, with or without a photo, is one of these in a single feed.
 */
@Composable
internal fun WallPostCard(
    post: WallPost,
    author: FamilyMember,
    mine: Boolean,
    myId: String,
    now: Long,
    commentAuthor: (WallComment) -> FamilyMember,
    onPhotoClick: () -> Unit,
    onToggleReaction: (String) -> Unit,
    onOpenComments: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPlace: () -> Unit = {},
    onRemovePlace: () -> Unit = {},
) {
    val sent = post.id > 0
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            PostHeader(
                post = post,
                author = author,
                mine = mine,
                now = now,
                onClick = onOpenComments,
                enabled = sent,
                onDelete = onDelete,
                onTogglePin = onTogglePin,
                onRemovePlace = onRemovePlace,
            )
            if (!post.text.isNullOrBlank()) {
                Text(
                    linkified(post.text),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = CARD_TEXT_LINES,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = sent, onClick = onOpenComments)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            post.place?.let {
                PostPlaceRow(it, onOpenPlace, Modifier.padding(horizontal = 8.dp), enabled = sent)
            }
            post.link?.let { link ->
                WallLinkCard(link, Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp))
            }
            if (post.photoUrl != null) {
                Box(
                    Modifier
                        .padding(start = 12.dp, end = 12.dp, top = 8.dp)
                        .fillMaxWidth()
                        .aspectRatio((post.aspectRatio ?: 1f).coerceIn(MIN_PHOTO_RATIO, MAX_PHOTO_RATIO))
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = onPhotoClick),
                ) {
                    AsyncImage(
                        model = wallImage(post.photoUrl),
                        contentDescription = post.text ?: "Photo by ${author.name}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (!sent) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Color.White)
                    }
                }
            }
            PostFooter(
                post = post,
                myId = myId,
                enabled = sent,
                onToggleReaction = onToggleReaction,
                onOpenComments = onOpenComments,
            )
            val preview = post.previewComments()
            if (preview.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = sent, onClick = onOpenComments)
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    preview.forEach { comment ->
                        CommentLine(comment, commentAuthor(comment), now, compact = true)
                    }
                    moreCommentsText(post, preview.size)?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PostHeader(
    post: WallPost,
    author: FamilyMember,
    mine: Boolean,
    now: Long,
    onClick: () -> Unit,
    enabled: Boolean,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
    onRemovePlace: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
    ) {
        MemberAvatar(author, size = 40.dp, ring = 1.5.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                author.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                relativeTime(post.id, post.created.toEpochMilli(), now),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (post.pinned) {
            Icon(
                ImageVector.vectorResource(CoreR.drawable.ic_push_pin),
                contentDescription = "Pinned",
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (mine) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Post options")
                }
                PostMenu(
                    expanded = menu,
                    pinned = post.pinned,
                    onDismiss = { menu = false },
                    onDelete = onDelete,
                    onTogglePin = onTogglePin,
                    onRemovePlace = onRemovePlace.takeIf { post.place != null },
                )
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
    }
}

@Composable
private fun PostFooter(
    post: WallPost,
    myId: String,
    enabled: Boolean,
    onToggleReaction: (String) -> Unit,
    onOpenComments: () -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    val reacted = post.reactions.any { it.isMine(myId) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            FooterButton(
                label = if (post.reactions.isEmpty()) "React" else reactionSummaryText(post.reactions),
                description = if (post.reactions.isEmpty()) {
                    "React"
                } else {
                    "Reactions: ${reactionSummaryText(
                        post.reactions,
                    )}"
                },
                enabled = enabled,
                highlighted = reacted,
                onClick = { picking = true },
                icon = if (post.reactions.isEmpty()) R.drawable.ic_favorite else null,
            )
            DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                ReactionBar(
                    post = post,
                    myId = myId,
                    onToggle = {
                        picking = false
                        onToggleReaction(it)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).width(248.dp),
                )
            }
        }
        FooterButton(
            label = if (post.commentCount > 0) "${post.commentCount}" else "Comment",
            description = when (post.commentCount) {
                0 -> "Comment"
                1 -> "1 comment"
                else -> "${post.commentCount} comments"
            },
            enabled = enabled,
            onClick = onOpenComments,
            icon = R.drawable.ic_chat_bubble,
        )
    }
}

/** A quiet pill: icon and label, no background until pressed. */
@Composable
private fun FooterButton(
    label: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: Int?,
    highlighted: Boolean = false,
) {
    val color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(FOOTER_HEIGHT)
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                if (!enabled) disabled()
                onClick { onClick().let { true } }
            }
            .padding(horizontal = 10.dp),
    ) {
        if (icon != null) {
            Icon(ImageVector.vectorResource(icon), null, Modifier.size(18.dp), tint = color)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Where the post was written (T-154); a tap opens the family map there. */
@Composable
internal fun PostPlaceRow(
    place: PostPlace,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(FOOTER_HEIGHT)
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClickLabel = "Show on the map", role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp),
    ) {
        val color = MaterialTheme.colorScheme.primary
        Icon(ImageVector.vectorResource(CoreR.drawable.ic_location), null, Modifier.size(18.dp), tint = color)
        Spacer(Modifier.width(6.dp))
        Text(
            place.label,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One comment: avatar, name in bold before the text; [compact] on the card (2 lines). */
@Composable
internal fun CommentLine(
    comment: WallComment,
    author: FamilyMember,
    now: Long,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        MemberAvatar(author, size = if (compact) 24.dp else 32.dp)
        Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(author.name) }
                    append("  ")
                    append(comment.text)
                },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (compact) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
            if (!compact) {
                Text(
                    relativeTime(comment.id, comment.created.toEpochMilli(), now),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
internal fun PostMenu(
    expanded: Boolean,
    pinned: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
    /** Null for a post without a place. */
    onRemovePlace: (() -> Unit)?,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(if (pinned) "Unpin" else "Pin") },
            leadingIcon = { Icon(ImageVector.vectorResource(CoreR.drawable.ic_push_pin), null) },
            onClick = {
                onDismiss()
                onTogglePin()
            },
        )
        onRemovePlace?.let {
            DropdownMenuItem(
                text = { Text("Remove place") },
                leadingIcon = { Icon(ImageVector.vectorResource(CoreR.drawable.ic_location), null) },
                onClick = {
                    onDismiss()
                    it()
                },
            )
        }
        DropdownMenuItem(
            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
            onClick = {
                onDismiss()
                onDelete()
            },
        )
    }
}

/** "Sending…" for negative ids (not on the server yet), "Just now", else "25 minutes ago". */
internal fun relativeTime(id: Int, at: Long, now: Long): String = when {
    id < 0 -> "Sending…"
    now - at < DateUtils.MINUTE_IN_MILLIS -> "Just now"
    else -> DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}
