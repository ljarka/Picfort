package com.github.ljarka.picfort.ui.shopping

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.ui.page.SwipeBack
import com.github.ljarka.picfort.core.ui.page.WhileVisible
import com.github.ljarka.picfort.core.ui.page.pageViewModel
import com.github.ljarka.picfort.core.ui.time.is24HourClock
import com.github.ljarka.picfort.ui.shopping.reminders.ReminderListViewModel
import com.github.ljarka.picfort.ui.shopping.reminders.ReminderSlots
import com.github.ljarka.picfort.ui.shopping.reminders.plannedListReminders
import com.github.ljarka.picfort.ui.shopping.reminders.shoppingReminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** What is open over the lists. */
internal sealed interface ShoppingPage {
    /** [focusAdd] starts typing the first item of a list that was just made. */
    data class OneList(val id: Long, val focusAdd: Boolean = false) : ShoppingPage

    data object Archived : ShoppingPage

    data object Spending : ShoppingPage
}

/**
 * The Shopping tab of someone signed in: the lists and what is open, kept while another tab is on the screen.
 * The offline copy belongs to [address] and [userId].
 */
class ShoppingTab(
    internal val server: PicfortServer,
    internal val family: FamilyMemberProvider,
    address: String,
    userId: String,
    private val onNotificationsAllowed: suspend () -> Unit = {},
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val offlineCopy = FileShoppingOfflineCopy(address, userId)
    internal val repository =
        ShoppingRepository(ShoppingApi(server, Json { ignoreUnknownKeys = true }), offlineCopy, scope)
    internal val lists = ShoppingListsViewModel(repository, family, server)
    internal val pages = mutableStateListOf<ShoppingPage>()
    internal val reminders = plannedListReminders()

    init {
        scope.launch {
            var before = repository.lists.value
            repository.lists.collect { after ->
                if (after !== before) reminders.onListsChanged(before, after)
                before = after
            }
        }
    }

    /** The tab bar shows only over the lists, as on Android. */
    val isAtLists: Boolean get() = pages.isEmpty()

    /** Opens the list of a tapped reminder, unless it is on the screen already. */
    fun show(listId: Long) {
        if ((pages.lastOrNull() as? ShoppingPage.OneList)?.id != listId) open(ShoppingPage.OneList(listId))
    }

    /** Drops expired reminders synchronously, even offline, before any network refresh. */
    fun pruneExpiredReminders() = reminders.pruneExpired()

    internal fun notifyPermissionGranted() {
        scope.launch { onNotificationsAllowed() }
    }

    /** Each time the app opens, whatever the tab: others may have bought something. */
    suspend fun refreshReminders() {
        reminders.pruneExpired()
        if (shoppingReminders.value.isEmpty()) return
        // In the tab's scope: after signing out no late answer is saved.
        scope.launch {
            if (repository.refresh() == null) reminders.onListsLoaded(repository.lists.value)
        }.join()
    }

    internal fun open(page: ShoppingPage) {
        pages += page
    }

    internal fun back() {
        pages.removeLastOrNull()
    }

    fun close() {
        lists.viewModelScope.cancel()
        scope.cancel()
    }

    /** At sign-out, after [close]. */
    fun forget() {
        reminders.forget()
        offlineCopy.delete()
    }
}

/** What `ShoppingListsScreen`, `ShoppingListScreen`, `SpendingScreen` and the navigation do on Android. */
@Composable
fun ShoppingScreen(tab: ShoppingTab, onSettingsClick: () -> Unit) {
    val saved = rememberSaveableStateHolder()
    when (val page = tab.pages.lastOrNull()) {
        // The holder keeps how far the lists were scrolled.
        null -> saved.SaveableStateProvider("lists") { ListsPage(tab, onSettingsClick) }

        ShoppingPage.Archived -> ArchivedPage(tab)

        ShoppingPage.Spending -> SpendingPage(tab)

        is ShoppingPage.OneList -> OneListPage(tab, page)
    }
}

@Composable
private fun ListsPage(tab: ShoppingTab, onSettingsClick: () -> Unit) {
    val viewModel = tab.lists
    val state by viewModel.state.collectAsStateWithLifecycle()
    WhileVisible(viewModel) { viewModel.keepFresh() }
    var creating by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(creating) {
        creating?.let { title ->
            viewModel.create(title)?.let { tab.open(ShoppingPage.OneList(it.id, focusAdd = true)) }
            creating = null
        }
    }
    ShoppingListsContent(
        state = state,
        onOpen = { tab.open(ShoppingPage.OneList(it.id)) },
        onCreate = { creating = it },
        onArchivedClick = { tab.open(ShoppingPage.Archived) },
        onSpendingClick = { tab.open(ShoppingPage.Spending) },
        onSettingsClick = onSettingsClick,
        onRefresh = viewModel::refreshNow,
        onSetUpServer = onSettingsClick,
        onMessageShown = viewModel::messageShown,
    )
}

@Composable
private fun ArchivedPage(tab: ShoppingTab) {
    val viewModel = pageViewModel(tab) {
        ShoppingListsViewModel(tab.repository, tab.family, tab.server, archived = true)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    WhileVisible(viewModel) { viewModel.keepFresh() }
    SwipeBack(tab::back)
    ShoppingListsContent(
        state = state,
        archived = true,
        onOpen = { tab.open(ShoppingPage.OneList(it.id)) },
        onBack = tab::back,
        onRefresh = viewModel::refreshNow,
        onMessageShown = viewModel::messageShown,
    )
}

@Composable
private fun OneListPage(tab: ShoppingTab, page: ShoppingPage.OneList) {
    val viewModel = pageViewModel(page.id) {
        ReminderListViewModel(tab.repository, tab.family, page.id, tab.reminders, tab::notifyPermissionGranted)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    WhileVisible(viewModel) {
        tab.pruneExpiredReminders()
        viewModel.keepFresh()
    }
    SwipeBack(tab::back)
    val receiptPhoto = rememberReceiptPhoto(viewModel::addReceipt)
    val reminderAt by viewModel.reminderAt.collectAsStateWithLifecycle(initialValue = null)
    ReminderSlots(
        list = state.list,
        reminderAt = reminderAt,
        onSet = viewModel::setReminder,
        onRemove = viewModel::removeReminder,
        is24Hour = is24HourClock(),
    ) { bell, row ->
        ShoppingListContent(
            state = state,
            onBack = tab::back,
            onToggle = { viewModel.toggle(it) },
            onEdit = { item, text -> viewModel.edit(item, text) },
            onAdd = { viewModel.add(it) },
            onDelete = viewModel::delete,
            onUndo = viewModel::undo,
            canUndo = { viewModel.undoable != null },
            onRename = { viewModel.rename(it) },
            onUncheckAll = { viewModel.uncheckAll() },
            onDeleteChecked = { viewModel.deleteChecked() },
            onArchive = { viewModel.archive(it) },
            onDeleteList = {
                viewModel.deleteList()
                tab.back()
            },
            onRefresh = viewModel::refreshNow,
            onMessageShown = viewModel::messageShown,
            onTakeReceiptPhoto = receiptPhoto::take,
            onChooseReceiptPhoto = receiptPhoto::choose,
            onRetryReceiptUpload = viewModel::retryReceiptUpload,
            onOpenReceipt = viewModel::openReceipt,
            onCloseReceipt = viewModel::closeReceipt,
            onSaveReceipt = viewModel::saveReceipt,
            onDeleteReceipt = viewModel::deleteReceipt,
            focusAdd = page.focusAdd,
            reminderBell = bell,
            reminderRow = row,
        )
    }
}

@Composable
private fun SpendingPage(tab: ShoppingTab) {
    val viewModel = pageViewModel(tab) { SpendingViewModel(tab.repository, tab.family) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    SwipeBack(tab::back)
    val receiptPhoto = rememberReceiptPhoto(viewModel::addReceipt)
    SpendingContent(
        state = state,
        onBack = tab::back,
        onPreviousMonth = viewModel::previousMonth,
        onNextMonth = viewModel::nextMonth,
        onSelectMonth = viewModel::selectMonth,
        onRefresh = viewModel::refresh,
        onTakeReceiptPhoto = receiptPhoto::take,
        onChooseReceiptPhoto = receiptPhoto::choose,
        onRetryReceiptUpload = viewModel::retryReceiptUpload,
        onMessageShown = viewModel::messageShown,
        onOpenReceipt = viewModel::openReceipt,
        onCloseReceipt = viewModel::closeReceipt,
        onSaveReceipt = viewModel::saveReceipt,
        onDeleteReceipt = viewModel::deleteReceipt,
    )
}
