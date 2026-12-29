package com.github.ljarka.picfort.ui.school

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.intl.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.SchoolMembership
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.ui.time.is24HourClock
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * The School tab of someone signed in, with what Hilt makes on Android. The offline copy belongs to [address] and
 * [userId].
 */
class SchoolTab(server: PicfortServer, address: String, userId: String, familyMembers: FamilyMemberProvider) {
    private val offlineCopy = FileSchoolOfflineCopy(address, userId)
    private val selectedChild = SavedSelectedChild()
    private val repository = SchoolRepository(SchoolApi(server, Json { ignoreUnknownKeys = true }), offlineCopy)
    internal val viewModel = SchoolViewModel(repository, server, familyMembers, selectedChild)

    /** Family's "Goes to school": over the same children, so a change shows here at once. */
    val membership: SchoolMembership = SchoolMembershipImpl(repository)

    fun close() = viewModel.viewModelScope.cancel()

    /** At sign-out, after [close]. */
    fun forget() {
        offlineCopy.delete()
        selectedChild.clear()
    }
}

/** The School tab on an iPhone: what `SchoolScreen` in `:feature:school` is on Android. */
@Composable
fun SchoolScreen(tab: SchoolTab, onSettingsClick: () -> Unit, onOpenFamily: () -> Unit) {
    val viewModel = tab.viewModel
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { viewModel.tick() }
            viewModel.keepFresh()
        }
    }
    SchoolContent(
        state = state,
        locale = Locale.current,
        is24Hour = is24HourClock(),
        actions = SchoolActions(
            onSelectChild = viewModel::selectChild,
            onSelectDay = viewModel::selectDay,
            onToggleEditing = viewModel::toggleEditing,
            onRefresh = viewModel::refreshNow,
            onMessageShown = viewModel::messageShown,
            onSettingsClick = onSettingsClick,
            onSetUpServer = onSettingsClick,
            onOpenFamily = onOpenFamily,
            onDeleteChild = viewModel::deleteChild,
            onSavePeriods = viewModel::savePeriods,
            onCopyPeriods = viewModel::copyPeriods,
            onSaveEntry = viewModel::saveEntry,
            onDeleteEntry = viewModel::deleteEntry,
            onCopyDay = viewModel::copyDay,
        ),
    )
}
