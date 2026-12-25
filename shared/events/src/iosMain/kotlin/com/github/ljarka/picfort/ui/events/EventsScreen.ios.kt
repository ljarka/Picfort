package com.github.ljarka.picfort.ui.events

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.intl.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.ui.time.is24HourClock
import kotlinx.coroutines.cancel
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

    /** The tab bar shows only over the list, as on Android. */
    val isAtList: Boolean get() = pages.isEmpty()

    internal fun open(page: EventsPage) {
        pages += page
    }

    internal fun back() {
        pages.removeLastOrNull()
    }

    fun close() = list.viewModelScope.cancel()
}

/** What `EventsListScreen`, `EventDetailScreen`, `EventFormScreen` and the navigation do on Android. */
@Composable
fun EventsScreen(tab: EventsTab, onSettingsClick: () -> Unit, onEditBirthday: () -> Unit) {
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
private fun DetailPage(tab: EventsTab, eventId: Long, onEditBirthday: () -> Unit) {
    val viewModel = pageViewModel(eventId) {
        EventDetailViewModel(tab.repository, tab.family, eventAlbums = null, eventId).apply { onGone = tab::back }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    WhileVisible(viewModel) { viewModel.load() }
    SwipeBack(tab::back)
    EventDetailContent(
        state = state,
        locale = Locale.current,
        onBack = tab::back,
        onEdit = { tab.open(EventsPage.Form(eventId)) },
        onDelete = { viewModel.delete(onDeleted = tab::back) },
        onLocationClick = ::openInMaps,
        onRetry = viewModel::load,
        onMessageShown = viewModel::messageShown,
        onEditBirthday = onEditBirthday,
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

/** A view model that lives as long as its page. */
@Composable
private fun <T : ViewModel> pageViewModel(key: Any?, create: () -> T): T {
    val viewModel = remember(key) { create() }
    DisposableEffect(viewModel) { onDispose { viewModel.viewModelScope.cancel() } }
    return viewModel
}

/** Runs [block] each time the page or the app comes back to the screen. */
@Composable
private fun WhileVisible(key: Any, block: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(key, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { block() } }
}

/** The swipe from the edge. Its replacement, `NavigationEventHandler`, does nothing more for us. */
@Suppress("DEPRECATION")
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SwipeBack(onBack: () -> Unit) = BackHandler(onBack = onBack)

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
