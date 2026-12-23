package com.github.ljarka.picfort.ui.school

import android.text.format.DateFormat
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.intl.Locale
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/** The School tab (T-029): one child's timetable, today's summary, the week day by day. */
@Composable
fun SchoolScreen(
    onSettingsClick: () -> Unit,
    onOpenFamily: () -> Unit,
    onSetUpServer: () -> Unit = onSettingsClick,
    /** Extra top bar icons from `:app`, before Settings; this screen doesn't know what they are. */
    topBarActions: @Composable RowScope.() -> Unit = {},
) {
    val viewModel = hiltViewModel<SchoolHiltViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { viewModel.tick() }
            viewModel.keepFresh()
        }
    }
    val context = LocalContext.current
    SchoolContent(
        state = state,
        locale = Locale(LocalConfiguration.current.locales[0]),
        is24Hour = DateFormat.is24HourFormat(context),
        topBarActions = topBarActions,
        actions = SchoolActions(
            onSelectChild = viewModel::selectChild,
            onSelectDay = viewModel::selectDay,
            onToggleEditing = viewModel::toggleEditing,
            onRefresh = viewModel::refreshNow,
            onMessageShown = viewModel::messageShown,
            onSettingsClick = onSettingsClick,
            onSetUpServer = onSetUpServer,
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
