package com.github.ljarka.picfort.ui.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.ljarka.picfort.core.model.SchoolMembership
import com.github.ljarka.picfort.core.ui.page.SwipeBack
import com.github.ljarka.picfort.core.ui.page.WhileVisible
import com.github.ljarka.picfort.core.ui.page.pageViewModel

/** Family on an iPhone: what `FamilySettingsScreen` is on Android. The sheet of [editUserId] opens at once. */
@Composable
fun FamilyScreen(
    repository: FamilyRepository,
    school: SchoolMembership,
    onBack: () -> Unit,
    editUserId: String? = null,
) {
    val viewModel = pageViewModel(repository) { FamilySettingsViewModel(repository, school, editUserId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    WhileVisible(viewModel) { viewModel.keepFresh() }
    SwipeBack(onBack)
    FamilySettings(state, viewModel, onBack)
}
