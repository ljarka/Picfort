package com.github.ljarka.picfort.ui.wall

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyEventsProvider
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.pollEvery
import com.github.ljarka.picfort.core.ui.avatar.UNKNOWN_MEMBER_COLOR
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** How often the open wall asks for new posts. */
private const val POLL_MILLIS = 60_000L

data class FamilyWallUiState(
    val configured: Boolean = true,
    val members: List<FamilyMember> = emptyList(),
    /** Authors whose posts are hidden: test accounts ([isTestAccount]). */
    val hiddenAuthorIds: Set<String> = emptySet(),
    val selectedMemberId: String? = null,
    /** All posts as last loaded (plus optimistic ones), server order. */
    val posts: List<WallPost> = emptyList(),
    val myId: String = "",
    val isLoading: Boolean = true,
    /** Set when nothing could be loaded; with posts on screen, errors go to [message]. */
    val loadError: String? = null,
    /** One-off snackbar text. */
    val message: String? = null,
    /** Today panel (T-027); null when there is no server address. */
    val panel: TodayPanelState? = null,
    /** Current full-colour photo shown on `/frame` (T-091); null when none or unavailable. */
    val framePhotoUrl: String? = null,
    /** Full-quality URL of the frame's current photo for the enlarged viewer. */
    val frameFullPhotoUrl: String? = null,
    /** A tiny copy of the frame's photo, drawn blurred behind the whole Wall (T-106). */
    val frameBackdropUrl: String? = null,
    /** The post whose comments are open (T-146), or null. */
    val openPostId: Int? = null,
    /** True while the open post's comments are being loaded. */
    val commentsLoading: Boolean = false,
    /** The open post when it is older than the feed reaches (T-154); it leaves [posts] when closed. */
    val olderPostId: Int? = null,
) {
    /** All posts in one feed of cards (T-146): pinned first, then newest. */
    val feed: List<WallPost>
        get() = posts.filter { it.authorId !in hiddenAuthorIds }
            .let { all -> if (selectedMemberId == null) all else all.filter { it.authorId == selectedMemberId } }
            .ordered()

    val openPost: WallPost? get() = openPostId?.let { id -> posts.firstOrNull { it.id == id } }

    /** The member who wrote [comment], or a stand-in like [authorOf]. */
    fun authorOf(comment: WallComment): FamilyMember = members.firstOrNull { it.id == comment.authorId }
        ?: FamilyMember(comment.authorId, comment.authorName, avatarUrl = null, color = UNKNOWN_MEMBER_COLOR)

    /** The comment's author or the post's author may delete a sent comment (as the server allows). */
    fun canDelete(comment: WallComment, post: WallPost) = comment.id > 0 && myId.isNotEmpty() &&
        (comment.authorId == myId || post.authorId == myId)

    /** The member who wrote [post], or a stand-in for authors who aren't Immich users. */
    fun authorOf(post: WallPost): FamilyMember = members.firstOrNull { it.id == post.authorId }
        ?: FamilyMember(post.authorId, post.authorName, avatarUrl = null, color = UNKNOWN_MEMBER_COLOR)

    fun isMine(post: WallPost) = post.authorId == myId && post.id > 0
}

private fun List<WallPost>.updated(id: Int, change: (WallPost) -> WallPost) = map {
    if (it.id ==
        id
    ) {
        change(it)
    } else {
        it
    }
}

/** The posts just loaded, with what only the phone has: posts being sent and an open post older than the feed. */
internal fun FamilyWallUiState.withFeed(feed: List<WallPost>): FamilyWallUiState {
    val open = openPost
    // The open post keeps all its loaded comments, not just the feed's last two.
    val merged = feed.map { fresh ->
        if (open != null && fresh.id == open.id && fresh.commentCount == open.commentCount) {
            fresh.copy(latestComments = open.latestComments)
        } else {
            fresh
        }
    }
    // A new note opened from the map can arrive before the feed that has it. It isn't "older" then, and
    // closing its comments must not take it off the Wall.
    val older = olderPostId?.takeIf { id -> feed.none { it.id == id } }
    val kept = posts.filter { it.id < 0 || it.id == older }
    return copy(posts = merged + kept, olderPostId = older, isLoading = false, loadError = null)
}

private fun List<WallPost>.ordered() =
    sortedWith(compareByDescending<WallPost> { it.pinned }.thenByDescending { it.created }.thenByDescending { it.id })

/** `open`: Android extends it for Hilt. */
open class FamilyWallViewModel(
    private val repository: WallRepository,
    private val family: FamilyMemberProvider,
    private val events: FamilyEventsProvider,
) : ViewModel() {

    private val _state = MutableStateFlow(FamilyWallUiState(myId = repository.myId))
    val state: StateFlow<FamilyWallUiState> = _state.asStateFlow()

    /** Ids for optimistic posts and comments; negative so they never clash with the server's. */
    private var nextTempId = -1

    init {
        viewModelScope.launch {
            family.allMembers.collect { members ->
                _state.update { s ->
                    val selected = s.selectedMemberId?.takeIf { id -> members.any { it.id == id } }
                    s.copy(members = members, selectedMemberId = selected)
                }
            }
        }
        viewModelScope.launch {
            events.upcoming.collect { updatePanel() }
        }
        viewModelScope.launch {
            family.hiddenIds.collect { ids -> _state.update { it.copy(hiddenAuthorIds = ids) } }
        }
    }

    /** Loads now and then every minute; call while the screen is visible. */
    suspend fun keepFresh() {
        pollEvery(intervalMillis = POLL_MILLIS) {
            refresh()
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refresh() }
    }

    /** Recomputes the today panel from the cached events and the current date and time. */
    private fun updatePanel() {
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        _state.update { s ->
            val panel = if (s.configured) todayPanel(events.upcoming.value, now.date, now.time) else null
            s.copy(panel = panel)
        }
    }

    private suspend fun refresh() {
        if (!repository.isConfigured) {
            _state.update {
                it.copy(
                    configured = false,
                    isLoading = false,
                    posts = emptyList(),
                    loadError = null,
                    panel = null,
                    framePhotoUrl = null,
                    frameFullPhotoUrl = null,
                    frameBackdropUrl = null,
                )
            }
            return
        }
        _state.update { it.copy(configured = true, isLoading = it.posts.isEmpty()) }
        updatePanel()
        // Independent of the posts: a slow or failing /events or /frame/state must not delay the wall.
        viewModelScope.launch { refreshEvents() }
        viewModelScope.launch { refreshFramePhoto() }
        // Not awaited: on a fresh database (an update that wiped it) the family refresh first syncs
        // the Immich users through the whole timeline, which can take minutes; names and avatars
        // arrive through family.allMembers whenever it's done.
        viewModelScope.launch { family.refresh() }
        try {
            val posts = repository.posts()
            val open = _state.value.openPost
            val reloadComments =
                open != null && posts.firstOrNull { it.id == open.id }?.commentCount != open.commentCount
            _state.update { it.withFeed(posts) }
            // Asked for before the posts were here (a tapped notification or note).
            if (open == null) _state.value.openPostId?.let { showOpenPost(it) }
            // Someone else commented (or deleted) while the post is open: show their change too.
            if (reloadComments && open != null) loadComments(open.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // e.g. unexpected JSON or an unreadable photo, not only server errors
            _state.update { s ->
                if (s.posts.isEmpty()) {
                    s.copy(isLoading = false, loadError = e.message)
                } else {
                    s.copy(isLoading = false, message = e.message)
                }
            }
        }
    }

    /** An events failure (old server, offline) never reaches the wall: the panel just keeps what it has. */
    private suspend fun refreshEvents() {
        try {
            events.refreshUpcoming()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        updatePanel()
    }

    private suspend fun refreshFramePhoto() {
        val photo = repository.framePhoto()
        _state.update {
            it.copy(
                framePhotoUrl = photo?.url,
                frameFullPhotoUrl = photo?.fullUrl,
                frameBackdropUrl = photo?.backdropUrl,
            )
        }
    }

    fun select(memberId: String?) {
        _state.update { it.copy(selectedMemberId = if (it.selectedMemberId == memberId) null else memberId) }
    }

    /** [photo] is the address the chosen photo shows at. */
    fun post(text: String, photo: String?, place: PostPlace? = null) {
        val me = _state.value.members.firstOrNull { it.id == repository.myId }
        val temp = WallPost(
            id = nextTempId--,
            authorId = repository.myId,
            authorName = me?.name.orEmpty(),
            text = text.trim().takeIf { it.isNotEmpty() },
            photoUrl = photo,
            photoWidth = null,
            photoHeight = null,
            pinned = false,
            created = Clock.System.now(),
            place = place,
        )
        _state.update { it.copy(posts = listOf(temp) + it.posts, loadError = null) }
        viewModelScope.launch {
            try {
                val created = repository.create(text, photo, place)
                _state.update { s ->
                    s.copy(
                        posts = s.posts.map { if (it.id == temp.id) created else it },
                        message = if (place != null && created.place == null) {
                            "Posted without the place: update your Picfort server"
                        } else {
                            s.message
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // e.g. unexpected JSON or an unreadable photo, not only server errors
                _state.update { s ->
                    s.copy(posts = s.posts.filterNot { it.id == temp.id }, message = "Couldn't post: ${e.message}")
                }
            }
        }
    }

    fun delete(post: WallPost) {
        _state.update { s -> s.copy(posts = s.posts.filterNot { it.id == post.id }) }
        viewModelScope.launch {
            try {
                repository.delete(post.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // e.g. unexpected JSON or an unreadable photo, not only server errors
                _state.update { s -> s.copy(posts = (s.posts + post), message = "Couldn't delete: ${e.message}") }
            }
        }
    }

    /** Takes the place off my post (T-154); the post stays. */
    fun removePlace(post: WallPost) {
        _state.update { s -> s.copy(posts = s.posts.updated(post.id) { it.copy(place = null) }) }
        viewModelScope.launch {
            try {
                repository.removePlace(post.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { s ->
                    s.copy(
                        posts = s.posts.updated(post.id) { it.copy(place = post.place) },
                        message = "Couldn't remove the place: ${e.message}",
                    )
                }
            }
        }
    }

    fun togglePin(post: WallPost) {
        _state.update { s ->
            s.copy(
                posts = s.posts.map {
                    if (it.id ==
                        post.id
                    ) {
                        it.copy(pinned = !it.pinned)
                    } else {
                        it
                    }
                },
            )
        }
        viewModelScope.launch {
            try {
                val updated = repository.togglePin(post.id)
                _state.update { s -> s.copy(posts = s.posts.map { if (it.id == post.id) updated else it }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // e.g. unexpected JSON or an unreadable photo, not only server errors
                _state.update { s ->
                    s.copy(
                        posts = s.posts.map {
                            if (it.id ==
                                post.id
                            ) {
                                post
                            } else {
                                it
                            }
                        },
                        message = "Couldn't pin: ${e.message}",
                    )
                }
            }
        }
    }

    /**
     * Adds or removes my [emoji] on [post] (T-084): shown at once, then the server's answer;
     * the post as it was, with a message, when that fails.
     */
    fun toggleReaction(post: WallPost, emoji: String) {
        if (post.id < 0) return
        val myId = repository.myId
        val myName = _state.value.members.firstOrNull { it.id == myId }?.name.orEmpty()
        val current = _state.value.posts.firstOrNull { it.id == post.id } ?: post
        _state.update { s ->
            s.copy(
                posts = s.posts.map {
                    if (it.id ==
                        post.id
                    ) {
                        current.withReactionToggled(emoji, myId, myName)
                    } else {
                        it
                    }
                },
            )
        }
        viewModelScope.launch {
            try {
                val updated = repository.toggleReaction(current, emoji)
                _state.update { s -> s.copy(posts = s.posts.map { if (it.id == post.id) updated else it }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { s ->
                    s.copy(
                        posts = s.posts.map { if (it.id == post.id) current else it },
                        message = "Couldn't react: ${e.message}",
                    )
                }
            }
        }
    }

    /** Opens [post]'s comments (T-146) and loads all of them. */
    fun openComments(post: WallPost) = openComments(post.id)

    /** Also for a post not loaded yet (a tapped notification): the sheet shows once it is. */
    fun openComments(postId: Int) {
        if (postId < 0) return
        _state.update { it.copy(openPostId = postId, commentsLoading = true) }
        // Before the first refresh there is nothing to show; refresh() goes on from there.
        if (_state.value.posts.any { it.id > 0 }) viewModelScope.launch { showOpenPost(postId) }
    }

    /** Fetches the post when the feed doesn't reach that far back, then all its comments. */
    private suspend fun showOpenPost(postId: Int) {
        if (_state.value.posts.none { it.id == postId }) {
            try {
                val older = repository.post(postId)
                _state.update { s ->
                    if (s.openPostId != postId || s.posts.any { it.id == postId }) return@update s
                    s.copy(posts = s.posts + older, olderPostId = postId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { s ->
                    if (s.openPostId != postId) return@update s
                    s.copy(openPostId = null, commentsLoading = false, message = "Couldn't open the post: ${e.message}")
                }
                return
            }
        }
        loadComments(postId)
    }

    private suspend fun loadComments(postId: Int) {
        try {
            val comments = repository.comments(postId)
            _state.update { s ->
                // Comments being sent stay until the server answers for them.
                val sending = s.posts.firstOrNull { it.id == postId }?.latestComments.orEmpty().filter { it.id < 0 }
                s.copy(
                    posts = s.posts.updated(postId) { it.withComments(comments + sending) },
                    commentsLoading = false,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(commentsLoading = false, message = "Couldn't load comments: ${e.message}") }
        }
    }

    fun closeComments() {
        _state.update { s ->
            s.copy(
                posts = s.posts.filterNot { it.id == s.olderPostId },
                openPostId = null,
                olderPostId = null,
                commentsLoading = false,
            )
        }
    }

    /** Shows my comment at once, then the server's copy; takes it back with a message when that fails. */
    fun addComment(post: WallPost, text: String) {
        val trimmed = text.trim()
        if (post.id < 0 || trimmed.isEmpty()) return
        val myId = repository.myId
        val temp = WallComment(
            id = nextTempId--,
            postId = post.id,
            authorId = myId,
            authorName = _state.value.members.firstOrNull { it.id == myId }?.name.orEmpty(),
            text = trimmed,
            created = Clock.System.now(),
        )
        _state.update { s -> s.copy(posts = s.posts.updated(post.id) { it.withComment(temp) }) }
        viewModelScope.launch {
            try {
                val sent = repository.addComment(post.id, trimmed)
                _state.update { s ->
                    s.copy(posts = s.posts.updated(post.id) { it.withCommentReplaced(temp.id, sent) })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { s ->
                    s.copy(
                        posts = s.posts.updated(post.id) { it.withoutComment(temp.id) },
                        message = "Couldn't comment: ${e.message}",
                    )
                }
            }
        }
    }

    fun deleteComment(comment: WallComment) {
        val before = _state.value.posts.firstOrNull { it.id == comment.postId } ?: return
        _state.update { s -> s.copy(posts = s.posts.updated(comment.postId) { it.withoutComment(comment.id) }) }
        viewModelScope.launch {
            try {
                repository.deleteComment(comment)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { s ->
                    s.copy(
                        posts = s.posts.updated(comment.postId) { before },
                        message = "Couldn't delete the comment: ${e.message}",
                    )
                }
            }
        }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }
}
