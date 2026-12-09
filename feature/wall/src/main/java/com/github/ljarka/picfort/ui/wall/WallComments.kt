package com.github.ljarka.picfort.ui.wall

/** [post] showing exactly [comments], as loaded when it was opened (T-146). */
internal fun WallPost.withComments(comments: List<WallComment>): WallPost =
    copy(latestComments = comments, commentCount = comments.size)

/** [comment] added at the end, counted. */
internal fun WallPost.withComment(comment: WallComment): WallPost =
    copy(latestComments = latestComments + comment, commentCount = commentCount + 1)

/** The sending comment [tempId] swapped for the server's [sent] copy; the count stays. */
internal fun WallPost.withCommentReplaced(tempId: Int, sent: WallComment): WallPost =
    copy(latestComments = latestComments.map { if (it.id == tempId) sent else it })

/** Comment [id] left out and no longer counted; nothing changes when it isn't there. */
internal fun WallPost.withoutComment(id: Int): WallPost {
    if (latestComments.none { it.id == id }) return this
    return copy(
        latestComments = latestComments.filterNot {
            it.id == id
        },
        commentCount = (commentCount - 1).coerceAtLeast(0),
    )
}

/** What the card shows under the footer: the last [count] comments. */
internal fun WallPost.previewComments(count: Int = CARD_COMMENTS): List<WallComment> = latestComments.takeLast(count)

/** "View all 5 comments" when the card can't show them all, else null. */
internal fun moreCommentsText(post: WallPost, shown: Int): String? =
    if (post.commentCount > shown) "View all ${post.commentCount} comments" else null

internal const val CARD_COMMENTS = 2
