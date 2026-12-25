package com.github.ljarka.picfort.ui.wall

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyEventsProvider
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.ui.page.WhileVisible
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json

/** The Wall tab of someone signed in, kept while another tab is on the screen. [events] fill the today panel. */
class WallTab(server: PicfortServer, family: FamilyMemberProvider, events: FamilyEventsProvider, userId: String) {
    internal val photos = FileWallPhotos()
    private val repository =
        WallRepository(WallApi(server, Json { ignoreUnknownKeys = true }), photos, currentUserId = { userId })
    internal val viewModel = FamilyWallViewModel(repository, family, events)

    fun close() = viewModel.viewModelScope.cancel()

    /** At sign-out, after [close]. */
    fun forget() = photos.delete()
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
        onPost = viewModel::post,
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
