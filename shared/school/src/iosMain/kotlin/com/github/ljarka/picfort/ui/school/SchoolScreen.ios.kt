package com.github.ljarka.picfort.ui.school

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.intl.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.server.PicfortServer
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

/** [SchoolViewModel] with what Hilt gives it on Android. The offline copy belongs to [address] and [userId]. */
fun schoolViewModel(
    server: PicfortServer,
    address: String,
    userId: String,
    familyMembers: FamilyMemberProvider,
): SchoolViewModel {
    val api = SchoolApi(server, Json { ignoreUnknownKeys = true })
    val repository = SchoolRepository(api, FileSchoolOfflineCopy(address, userId))
    return SchoolViewModel(repository, server, familyMembers, SavedSelectedChild())
}

/** The School tab on an iPhone: what `SchoolScreen` in `:feature:school` is on Android. */
@Composable
fun SchoolScreen(viewModel: SchoolViewModel, onSettingsClick: () -> Unit, onOpenFamily: () -> Unit) {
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
        is24Hour = is24Hour(),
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

/** The iPhone's own setting: "j" becomes a pattern with "a" (AM/PM) when it shows 12 hours. */
private fun is24Hour(): Boolean =
    NSDateFormatter.dateFormatFromTemplate("j", options = 0u, locale = NSLocale.currentLocale)?.contains('a') != true
