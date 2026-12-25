package com.github.ljarka.picfort.ui.wall

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.github.ljarka.picfort.core.model.FamilyEventsProvider
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** [FamilyWallViewModel] with what Hilt gives it on Android. */
@HiltViewModel
class FamilyWallHiltViewModel @Inject constructor(
    repository: WallRepository,
    family: FamilyMemberProvider,
    events: FamilyEventsProvider,
) : FamilyWallViewModel(repository, family, events)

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
    val viewModel = hiltViewModel<FamilyWallHiltViewModel>()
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
        composePhoto = rememberComposePhoto(),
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

/**
 * Looks up the place for a post, asking first for the permission to use the position while the app is
 * open. When Android no longer shows its question, opens Picfort's page in the system settings.
 */
@Composable
internal fun rememberPlaceRequest(viewModel: ComposePlaceViewModel, exact: Boolean): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val asksAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, coarse)
        // An empty result is Android's answer to a question that was interrupted, not a refusal.
        if (!viewModel.isAllowed && !asksAgain && it.isNotEmpty()) {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                ),
            )
        }
        viewModel.findPlace(exact)
    }
    return {
        if (viewModel.isAllowed) {
            viewModel.findPlace(exact)
        } else {
            ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, coarse))
        }
    }
}

/**
 * Adds a note to the family map (T-154): a Family Wall post at the exact place where the phone is now.
 * `:app` shows it over the map.
 */
@Composable
fun WallNoteSheet(onDismiss: () -> Unit, onPosted: (Int) -> Unit) {
    val viewModel = hiltViewModel<ComposePlaceViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val findPlace = rememberPlaceRequest(viewModel, exact = true)
    val photo = rememberComposePhoto()
    // Once per sheet; after turning the phone the place is still there.
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!started || state.place == PlaceState.None) findPlace()
        started = true
    }
    LaunchedEffect(state.postedId) {
        state.postedId?.let {
            viewModel.reset()
            onPosted(it)
        }
    }
    ComposeSheet(
        compose = state,
        photo = photo,
        onAddPlace = findPlace,
        onRemovePlace = {},
        onDismiss = {
            viewModel.reset()
            onDismiss()
        },
        note = true,
        onSend = { viewModel.sendNote(it, photo.address) },
    )
}
