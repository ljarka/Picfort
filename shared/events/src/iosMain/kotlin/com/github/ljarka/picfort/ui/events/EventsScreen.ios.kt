package com.github.ljarka.picfort.ui.events

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.text.intl.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyEventsProvider
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.ui.page.SwipeBack
import com.github.ljarka.picfort.core.ui.page.WhileVisible
import com.github.ljarka.picfort.core.ui.page.pageViewModel
import com.github.ljarka.picfort.core.ui.time.is24HourClock
import com.github.ljarka.picfort.ui.events.reminders.EventReminderUi
import com.github.ljarka.picfort.ui.events.reminders.EventReminders
import com.github.ljarka.picfort.ui.events.reminders.ReminderChoice
import com.github.ljarka.picfort.ui.events.reminders.ReminderLine
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import platform.Foundation.NSCharacterSet
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.URLQueryAllowedCharacterSet
import platform.Foundation.stringByAddingPercentEncodingWithAllowedCharacters
import platform.UIKit.UIApplication

/** What is open over the list of events. */
internal sealed interface EventsPage {
    data class Detail(val eventId: Long) : EventsPage

    /** [eventId] is null for a new event. */
    data class Form(val eventId: Long?) : EventsPage
}

/**
 * The Events tab of someone signed in: the events and what is open, kept while another tab is on the screen.
 * An iPhone has no albums here, so the shared code gets none and an event keeps the one linked on Android.
 */
class EventsTab(server: PicfortServer, internal val family: FamilyMemberProvider) {
    internal val repository = EventsRepository(EventsApi(server, Json { ignoreUnknownKeys = true }))
    internal val list = EventsListViewModel(repository, family, eventAlbums = null, server)
    internal val pages = mutableStateListOf<EventsPage>()
    internal val reminders = EventReminders(repository, family).apply { start() }

    /** The tab bar shows only over the list, as on Android. */
    val isAtList: Boolean get() = pages.isEmpty()

    /** For the Wall's today panel. */
    val upcoming: FamilyEventsProvider get() = repository

    /** Opens an event tapped on the Wall. */
    fun show(eventId: Long) = open(EventsPage.Detail(eventId))

    /** A form can have changes, and another page over it would drop them. */
    val isFormOpen: Boolean get() = pages.lastOrNull() is EventsPage.Form

    /** Opens the event of a tapped reminder, unless it is on the screen already. */
    fun showReminded(eventId: Long) {
        if (pages.lastOrNull() != EventsPage.Detail(eventId)) show(eventId)
    }

    /** Back to the list, so that another tab can show. */
    fun closePages() = pages.clear()

    /** Each time the app opens, whatever the tab. */
    suspend fun refreshReminders() = reminders.refresh()

    /** Re-plans once notification permission is granted elsewhere (e.g. Shopping). */
    suspend fun replanReminders() = reminders.replan()

    internal fun open(page: EventsPage) {
        pages += page
    }

    internal fun back() {
        pages.removeLastOrNull()
    }

    fun close() {
        reminders.stop()
        list.viewModelScope.cancel()
    }

    /** After signing out. */
    fun forget() = reminders.forget()
}

/**
 * What `EventsListScreen`, `EventDetailScreen`, `EventFormScreen` and the navigation do on Android.
 * [onEditBirthday] gets the member whose birthday it is.
 */
@Composable
fun EventsScreen(tab: EventsTab, onSettingsClick: () -> Unit, onEditBirthday: (String) -> Unit) {
    val lists = rememberSaveableStateHolder()
    when (val page = tab.pages.lastOrNull()) {
        // The holder keeps how far the list was scrolled.
        null -> lists.SaveableStateProvider("list") { ListPage(tab, onSettingsClick) }

        is EventsPage.Detail -> DetailPage(tab, page.eventId, onEditBirthday)

        is EventsPage.Form -> FormPage(tab, page.eventId)
    }
}

@Composable
private fun ListPage(tab: EventsTab, onSettingsClick: () -> Unit) {
    val viewModel = tab.list
    val state by viewModel.state.collectAsStateWithLifecycle()
    WhileVisible(viewModel) { viewModel.keepFresh() }
    // Reminders are on by default: iOS asks about notifications once there is something to remind of.
    val upcoming by tab.repository.upcoming.collectAsStateWithLifecycle()
    val hasUpcoming = upcoming.isNotEmpty()
    LaunchedEffect(hasUpcoming) { if (hasUpcoming) tab.reminders.askToNotify() }
    EventsListContent(
        state = state,
        locale = Locale.current,
        onSegmentChange = viewModel::selectSegment,
        onOpenEvent = { tab.open(EventsPage.Detail(it.id)) },
        onAddClick = { tab.open(EventsPage.Form(eventId = null)) },
        onLoadMorePast = viewModel::loadMorePast,
        onRefresh = viewModel::refreshNow,
        onSettingsClick = onSettingsClick,
        onSetUpServer = onSettingsClick,
        onMessageShown = viewModel::messageShown,
        onSelectMember = viewModel::selectMember,
    )
}

@Composable
private fun DetailPage(tab: EventsTab, eventId: Long, onEditBirthday: (String) -> Unit) {
    val viewModel = pageViewModel(eventId) {
        EventDetailViewModel(tab.repository, tab.family, eventAlbums = null, eventId).apply { onGone = tab::back }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    WhileVisible(viewModel) { viewModel.load() }
    SwipeBack(tab::back)
    val defaults by tab.reminders.store.defaults.collectAsStateWithLifecycle()
    val choices by tab.reminders.store.choices.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val reminder = EventReminderUi(choices[eventId] ?: ReminderChoice.Default, defaults)
    EventDetailContent(
        state = state,
        locale = Locale.current,
        onBack = tab::back,
        onEdit = { tab.open(EventsPage.Form(eventId)) },
        onDelete = { viewModel.delete(onDeleted = tab::back) },
        onLocationClick = ::openInMaps,
        onRetry = viewModel::load,
        onMessageShown = viewModel::messageShown,
        onEditBirthday = { state.event?.birthdayOf?.let(onEditBirthday) },
        // Only an occurrence still ahead can be reminded of.
        reminderRow = if (state.event?.let { it.startDate >= state.today } == true) {
            { event ->
                ReminderLine(event, reminder) { choice ->
                    tab.reminders.store.setChoice(eventId, choice)
                    if (choice != ReminderChoice.Off) scope.launch { tab.reminders.askToNotify() }
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun FormPage(tab: EventsTab, eventId: Long?) {
    val viewModel = pageViewModel(eventId) {
        EventFormViewModel(tab.repository, tab.family, eventAlbums = null, eventId)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    EventFormContent(
        state = state,
        locale = Locale.current,
        is24Hour = is24HourClock(),
        onTitleChange = viewModel::onTitleChange,
        onStartDateChange = viewModel::onStartDateChange,
        onEndDateChange = viewModel::onEndDateChange,
        onStartTimeChange = viewModel::onStartTimeChange,
        onLocationChange = viewModel::onLocationChange,
        onNoteChange = viewModel::onNoteChange,
        onRepeatChange = viewModel::onRepeatChange,
        onRepeatUntilChange = viewModel::onRepeatUntilChange,
        onToggleMember = viewModel::onToggleMember,
        // A new event returns to the list, an edit to the detail, which loads it again.
        onSave = { viewModel.save(onSaved = { tab.back() }, onGone = tab.pages::clear) },
        onClose = tab::back,
        onMessageShown = viewModel::messageShown,
        systemBack = { onBack -> SwipeBack(onBack) },
    )
}

private fun openInMaps(place: String) {
    val url = NSURL.URLWithString(mapsAddress(place)) ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}

/** Apple Maps opens links to its own site. "&", "+" and "=" mean something in a link, but not in a place's name. */
internal fun mapsAddress(place: String): String {
    @Suppress("CAST_NEVER_SUCCEEDS")
    val query = (place as NSString)
        .stringByAddingPercentEncodingWithAllowedCharacters(NSCharacterSet.URLQueryAllowedCharacterSet)
        .orEmpty()
        .replace("&", "%26")
        .replace("+", "%2B")
        .replace("=", "%3D")
    return "https://maps.apple.com/?q=$query"
}
