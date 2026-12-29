package com.github.ljarka.picfort.ui.wall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyEventsProvider
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.ui.notifications.NotificationPermission
import com.github.ljarka.picfort.core.ui.page.WhileVisible
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** The Wall tab of someone signed in, kept while another tab is on the screen. [events] fill the today panel. */
class WallTab(
    server: PicfortServer,
    family: FamilyMemberProvider,
    events: FamilyEventsProvider,
    private val userId: String,
    /** iOS just got a yes to notifications, asked for after a post. */
    private val onNotificationsAllowed: suspend () -> Unit,
) {
    internal val photos = FileWallPhotos()
    private val api = WallApi(server, Json { ignoreUnknownKeys = true })
    private val repository = WallRepository(api, photos, currentUserId = { userId })
    private val cursor = IosWallNewsCursor()
    private val news = WallNews(api, cursor, IosWallNewsAlerts, userId)
    internal val viewModel = FamilyWallViewModel(repository, family, events)

    /** True while the Wall is the tab on the screen, also when another app covers Picfort. */
    var isShown = false
        internal set

    /** Shows what is new on my posts as notifications. The Wall on the screen asks by itself, see [WallScreen]. */
    suspend fun checkNews() = checkNews(onScreen = emptySet())

    // In the tab's scope: after signing out no late answer is shown or saved.
    internal suspend fun checkNews(onScreen: Set<Int>) = viewModel.viewModelScope.launch { news.check(onScreen) }.join()

    /** Someone with a post has something to be told about. iOS asks only once. */
    internal fun askToNotify() {
        viewModel.viewModelScope.launch { if (NotificationPermission.ask()) onNotificationsAllowed() }
    }

    /** Opens the post of a tapped notification. */
    fun show(postId: Int) = viewModel.openComments(postId)

    fun close() = viewModel.viewModelScope.cancel()

    /** At sign-out, after [close]. */
    fun forget() {
        photos.delete()
        cursor.forget(userId)
    }
}

/**
 * What `FamilyWallScreen` does on Android. The family map, Memories and the frame's settings aren't on the iPhone:
 * a post shows its place but can't get one, and the frame's photo only opens.
 */
@Composable
fun WallScreen(
    tab: WallTab,
    onSettingsClick: () -> Unit,
    onEditMember: (String) -> Unit,
    onOpenFamily: () -> Unit,
    onOpenEvent: (Long) -> Unit,
    onOpenEvents: () -> Unit,
) {
    val viewModel = tab.viewModel
    val state by viewModel.state.collectAsStateWithLifecycle()
    WhileVisible(viewModel) { viewModel.keepFresh() }
    DisposableEffect(tab) {
        tab.isShown = true
        onDispose { tab.isShown = false }
    }
    // What the Wall just showed must not come as a notification later.
    WhileVisible(tab) {
        viewModel.state
            .filter { !it.isLoading && it.loadError == null }
            .map { s ->
                s.posts.filter(s::isMine).map { Triple(it.id, it.commentCount, it.reactions) } to
                    s.posts.mapTo(HashSet()) { it.id }
            }
            .distinctUntilChangedBy { it.first }
            .collect { (_, onScreen) -> tab.checkNews(onScreen = onScreen) }
    }
    FamilyWallContent(
        state = state,
        onAddPlace = null,
        composePhoto = rememberComposePhoto(tab.photos),
        onOpenPlace = null,
        onRemovePlace = viewModel::removePlace,
        onSettingsClick = onSettingsClick,
        onRefresh = viewModel::refreshNow,
        onSelect = viewModel::select,
        onEditMember = onEditMember,
        onOpenFamily = onOpenFamily,
        onOpenEvent = onOpenEvent,
        onOpenEvents = onOpenEvents,
        onPost = { text, photo, place ->
            viewModel.post(text, photo, place)
            tab.askToNotify()
        },
        onDelete = viewModel::delete,
        onTogglePin = viewModel::togglePin,
        onToggleReaction = viewModel::toggleReaction,
        onOpenComments = viewModel::openComments,
        onCloseComments = viewModel::closeComments,
        onAddComment = viewModel::addComment,
        onDeleteComment = viewModel::deleteComment,
        onSetUpServer = onSettingsClick,
        onMessageShown = viewModel::messageShown,
    )
}
