package com.github.ljarka.picfort.ui.family

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.github.ljarka.picfort.core.model.SchoolMembership
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** [FamilySettingsViewModel] with what Hilt gives it on Android. */
@HiltViewModel
class FamilySettingsHiltViewModel @Inject constructor(
    repository: FamilyRepository,
    school: SchoolMembership,
    savedState: SavedStateHandle,
) : FamilySettingsViewModel(repository, school, editUserId = savedState.get<String>("editUserId"))

@Composable
fun FamilySettingsScreen(onBack: () -> Unit) {
    val viewModel = hiltViewModel<FamilySettingsHiltViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() }
    }
    FamilySettings(state, viewModel, onBack)
}
