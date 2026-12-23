package com.github.ljarka.picfort.ui.events

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.intl.Locale
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.github.ljarka.picfort.core.model.DayPhoto
import com.github.ljarka.picfort.core.model.WishlistItem
import com.github.ljarka.picfort.ui.events.reminders.AskForNotificationsOnce
import com.github.ljarka.picfort.ui.events.reminders.EventReminderUi
import com.github.ljarka.picfort.ui.events.reminders.ReminderChoice
import com.github.ljarka.picfort.ui.events.reminders.ReminderLine
import com.github.ljarka.picfort.ui.events.reminders.rememberNotificationPermissionRequest
import java.time.LocalDate

/** What the event's detail has only on Android. */
data class EventDetailExtras(
    /** Photos from past birthdays (T-055); null for other events and birthdays without a year. */
    val birthdayPhotos: BirthdayPhotosUi? = null,
    /** This phone's reminder (T-039); null hides the row (an event that's over). */
    val reminder: EventReminderUi? = null,
    val wishlistItems: List<WishlistItem> = emptyList(),
)

/** The shared detail with [extras] in it. */
@Composable
fun EventDetailContent(
    state: EventDetailUi,
    extras: EventDetailExtras,
    locale: Locale = Locale("en"),
    onBack: () -> Unit = {},
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
    onLocationClick: (String) -> Unit = {},
    onRetry: () -> Unit = {},
    onMessageShown: () -> Unit = {},
    onEditBirthday: () -> Unit = {},
    /** A birthday photo was tapped: the photo and its position among all of them (T-055). */
    onOpenPhoto: (DayPhoto, Int) -> Unit = { _, _ -> },
    onOpenDay: (LocalDate) -> Unit = {},
    onReminderChange: (ReminderChoice) -> Unit = {},
    onToggleWishlistBought: (WishlistItem) -> Unit = {},
    onToggleWishlistReserve: (WishlistItem) -> Unit = {},
    onOpenAlbum: (String, String, Boolean) -> Unit = { _, _, _ -> },
) = EventDetailContent(
    state = state,
    locale = locale,
    onBack = onBack,
    onEdit = onEdit,
    onDelete = onDelete,
    onLocationClick = onLocationClick,
    onRetry = onRetry,
    onMessageShown = onMessageShown,
    onEditBirthday = onEditBirthday,
    onOpenAlbum = onOpenAlbum,
    reminderRow = extras.reminder?.let { reminder -> { event -> ReminderLine(event, reminder, onReminderChange) } },
) { modifier, header ->
    EventDetailList(
        photos = extras.birthdayPhotos,
        name = state.event?.let { it.birthdayOf?.let(state.memberNames::get) ?: it.title }.orEmpty(),
        onOpenPhoto = onOpenPhoto,
        onOpenDay = onOpenDay,
        wishlistSlot = if (extras.wishlistItems.isNotEmpty()) {
            {
                EventWishlistSection(
                    items = extras.wishlistItems,
                    memberNames = state.memberNames,
                    myId = state.myId,
                    onToggleBought = onToggleWishlistBought,
                    onToggleReserve = onToggleWishlistReserve,
                )
            }
        } else {
            null
        },
        modifier = modifier,
        header = header,
    )
}

@Composable
fun EventsListScreen(
    onOpenEvent: (Long) -> Unit,
    onAddEvent: () -> Unit,
    onSettingsClick: () -> Unit,
    onSetUpServer: () -> Unit = onSettingsClick,
) {
    val viewModel = hiltViewModel<EventsListHiltViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.keepFresh()
        }
    }
    // Reminders are on by default (T-039): they need the permission on Android 13+.
    if (state.configured) AskForNotificationsOnce()
    EventsListContent(
        state = state,
        locale = Locale(LocalConfiguration.current.locales[0]),
        onSegmentChange = viewModel::selectSegment,
        onOpenEvent = { onOpenEvent(it.id) },
        onAddClick = onAddEvent,
        onLoadMorePast = viewModel::loadMorePast,
        onRefresh = viewModel::refreshNow,
        onSettingsClick = onSettingsClick,
        onSetUpServer = onSetUpServer,
        onMessageShown = viewModel::messageShown,
        onSelectMember = viewModel::selectMember,
    )
}

@Composable
fun EventDetailScreen(
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    /** Opens the member (id) whose birthday this is in Family settings. */
    onEditBirthday: (String) -> Unit = {},
    /** Opens a birthday photo full screen: Immich asset id, its index in [source], the viewer's collection. */
    onOpenPhoto: (assetId: String, index: Int, source: String) -> Unit = { _, _, _ -> },
    /** A birthday year's title: that day in the Photos timeline (T-056). */
    onOpenDay: (LocalDate) -> Unit = {},
    onOpenAlbum: (albumId: String, albumName: String, canDelete: Boolean) -> Unit = { _, _, _ -> },
) {
    val viewModel = hiltViewModel<EventDetailHiltViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val extras by viewModel.extras.collectAsStateWithLifecycle()
    val askNotifications = rememberNotificationPermissionRequest()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel) {
        viewModel.onGone = onBack
    }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.load()
        }
    }
    EventDetailContent(
        state = state,
        // Only an occurrence still ahead can be reminded of.
        extras = extras.copy(
            reminder = extras.reminder.takeIf { state.event?.let { it.startDate >= state.today } == true },
        ),
        locale = Locale(LocalConfiguration.current.locales[0]),
        onBack = onBack,
        onEdit = { onEdit(viewModel.eventId) },
        onDelete = { viewModel.delete(onDeleted = onBack) },
        onLocationClick = { location ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(location)}"))
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
            }
        },
        onRetry = viewModel::load,
        onMessageShown = viewModel::messageShown,
        onEditBirthday = { state.event?.birthdayOf?.let(onEditBirthday) },
        onOpenPhoto = { photo, index -> onOpenPhoto(photo.id, index, viewModel.photoSource) },
        onOpenDay = onOpenDay,
        onReminderChange = { choice ->
            viewModel.setReminder(choice)
            if (choice != ReminderChoice.Off) askNotifications()
        },
        onToggleWishlistBought = viewModel::toggleWishlistBought,
        onToggleWishlistReserve = viewModel::toggleWishlistReserve,
        onOpenAlbum = onOpenAlbum,
    )
}

@Composable
fun EventFormScreen(onBack: () -> Unit, onSaved: (Long) -> Unit, onEventGone: () -> Unit) {
    val viewModel = hiltViewModel<EventFormHiltViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDiscardBack by remember { mutableStateOf(false) }

    BackHandler(enabled = state.hasUnsavedChanges && !state.isSaving) {
        confirmDiscardBack = true
    }

    if (confirmDiscardBack) {
        AlertDialog(
            onDismissRequest = { confirmDiscardBack = false },
            title = { Text("Discard changes?") },
            text = { Text("Your unsaved changes to this event will be lost.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscardBack = false
                    onBack()
                }) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscardBack = false }) {
                    Text("Keep editing")
                }
            },
        )
    }

    EventFormContent(
        state = state,
        locale = Locale(LocalConfiguration.current.locales[0]),
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
        onTitleChange = viewModel::onTitleChange,
        onStartDateChange = viewModel::onStartDateChange,
        onEndDateChange = viewModel::onEndDateChange,
        onStartTimeChange = viewModel::onStartTimeChange,
        onLocationChange = viewModel::onLocationChange,
        onNoteChange = viewModel::onNoteChange,
        onRepeatChange = viewModel::onRepeatChange,
        onRepeatUntilChange = viewModel::onRepeatUntilChange,
        onToggleMember = viewModel::onToggleMember,
        onSave = { viewModel.save(onSaved = onSaved, onGone = onEventGone) },
        onClose = onBack,
        onMessageShown = viewModel::messageShown,
        onSelectNoAlbum = viewModel::onSelectNoAlbum,
        onSelectCreateAlbum = viewModel::onSelectCreateAlbum,
        onSelectAlbum = viewModel::onSelectAlbum,
        onShareWithFamilyChange = viewModel::onShareWithFamilyChange,
        onRetryAlbums = viewModel::loadAlbums,
    )
}
